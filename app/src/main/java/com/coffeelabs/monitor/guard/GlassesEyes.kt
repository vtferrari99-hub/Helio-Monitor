package com.coffeelabs.monitor.guard

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import com.coffeelabs.monitor.data.GlassesLogic
import com.coffeelabs.monitor.data.GlassesProblem
import com.coffeelabs.monitor.data.GlassesResult
import com.coffeelabs.monitor.data.MetaMedia
import com.coffeelabs.monitor.data.StorageAccess
import com.coffeelabs.monitor.store.HelioVault
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * O que o Hélio faz com o que os óculos veem (0.99.0). Tudo no celular:
 * - foto → JPEG sem metadado → Cofre (nunca passa pela Galeria);
 * - "ler isso" → texto lido pelo ML Kit embutido no APK (sem internet);
 * - "ler QR" → ZXing, puro Java, sem internet;
 * - fotos do Meta AI → cópia cifrada no Cofre (o Hélio não apaga nada fora das Gavetas).
 * O quadro da câmera fica só na memória e some no fim do pedido.
 */
object GlassesEyes {

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd HH'h'mm'm'ss's'", Locale("pt", "BR")).format(Date())

    /** "tirar foto": a foto vai direto para o Cofre. Ok = nome do arquivo guardado. */
    fun photo(ctx: Context, delaySeconds: Int): GlassesResult<String> = runBlocking {
        GlassesLink.withSession(ctx, camera = true) { stream ->
            val bmp = stream?.let { GlassesLink.capture(it, GlassesLogic.clampDelay(delaySeconds)) }
                ?: return@withSession GlassesResult.Fail(GlassesProblem.TIMEOUT, "a foto não chegou")
            val name = GlassesLogic.photoName(stamp())
            HelioVault.keepBytes(ctx, GlassesLink.jpeg(bmp), name, "image/jpeg").fold(
                onSuccess = { GlassesResult.Ok(it.name) },
                onFailure = { GlassesResult.Fail(GlassesProblem.VAULT, it.message) },
            )
        }
    }

    /** Uma foto só para ler (não guarda). */
    private fun look(ctx: Context): GlassesResult<Bitmap> = runBlocking {
        GlassesLink.withSession(ctx, camera = true) { stream ->
            stream?.let { GlassesLink.capture(it) }?.let { GlassesResult.Ok(it) } ?: GlassesResult.Fail(GlassesProblem.TIMEOUT, "a foto não chegou")
        }
    }

    /** "ler isso": texto do que está à frente. */
    fun readText(ctx: Context): GlassesResult<String> = when (val r = look(ctx)) {
        is GlassesResult.Fail -> r
        is GlassesResult.Ok -> {
            val text = runCatching {
                val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try { Tasks.await(rec.process(InputImage.fromBitmap(r.value, 0)), 20, TimeUnit.SECONDS).text } finally { rec.close() }
            }
            text.fold(
                onSuccess = { if (it.isBlank()) GlassesResult.Fail(GlassesProblem.NOTHING_FOUND) else GlassesResult.Ok(it) },
                onFailure = { GlassesResult.Fail(GlassesProblem.FAILED, "a leitura do texto falhou") },
            )
        }
    }

    /** "ler QR": o conteúdo cru do QR (quem entende o que ele faz é o [GlassesLogic.readQr]). */
    fun readQr(ctx: Context): GlassesResult<String> = when (val r = look(ctx)) {
        is GlassesResult.Fail -> r
        is GlassesResult.Ok -> decodeQr(r.value)?.let { GlassesResult.Ok(it) } ?: GlassesResult.Fail(GlassesProblem.NOTHING_FOUND)
    }

    private fun scaled(src: Bitmap, max: Int): Bitmap {
        val big = maxOf(src.width, src.height)
        if (big <= max) return src
        val f = max.toFloat() / big
        return Bitmap.createScaledBitmap(src, (src.width * f).toInt().coerceAtLeast(1), (src.height * f).toInt().coerceAtLeast(1), true)
    }

    /** Procura um QR: primeiro reduzido (mais rápido e tira ruído), depois no tamanho original. */
    fun decodeQr(bmp: Bitmap): String? {
        val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")
        for (img in listOf(scaled(bmp, 1280), bmp).distinct()) {
            val px = IntArray(img.width * img.height)
            img.getPixels(px, 0, img.width, 0, 0, img.width, img.height)
            val src = RGBLuminanceSource(img.width, img.height, px)
            for (lum in listOf(src, src.invert())) {
                runCatching { MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(lum)), hints).text }.getOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return null
    }

    // ---------- fotos que o Meta AI trouxe dos óculos ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_oculos", Context.MODE_PRIVATE)

    private fun findMeta(ctx: Context): List<MetaMedia> {
        val uri = MediaStore.Files.getContentUri("external")
        val cols = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE}=?"
        val args = arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(), MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
        val out = ArrayList<MetaMedia>()
        ctx.contentResolver.query(uri, cols, sel, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val owner = c.getString(6)
                val path = c.getString(5)
                if (!GlassesLogic.isMetaFile(owner, path)) continue
                out += MetaMedia(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getLong(3) * 1000, c.getInt(4) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)
            }
        }
        return out
    }

    /** Traz para o Cofre o que ainda não veio. Ok = (trazidos agora, já estavam). Os originais ficam onde estão. */
    fun importMeta(ctx: Context): GlassesResult<Pair<Int, Int>> {
        if (!StorageAccess.granted(ctx)) return GlassesResult.Fail(GlassesProblem.NO_FILES)
        val found = runCatching { findMeta(ctx) }.getOrElse { return GlassesResult.Fail(GlassesProblem.FAILED, "não consegui listar as fotos") }
        val done = GlassesLogic.decodeDone(prefs(ctx).getString("meta_done", null)).toMutableSet()
        val todo = GlassesLogic.toImport(found, done)
        var n = 0
        var lastError: String? = null
        for (m in todo) {
            val ok = if (m.video) {
                val u = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, m.id)
                HelioVault.keep(ctx, u, null).isSuccess
            } else {
                // foto: reabre só os pixels (sai sem localização e sem dados do aparelho)
                val u = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, m.id)
                val bmp = runCatching {
                    android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, u)) { d, _, _ ->
                        d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }.getOrNull()
                bmp != null && HelioVault.keepBytes(ctx, GlassesLink.jpeg(bmp, 95), m.name.substringBeforeLast('.') + ".jpg", "image/jpeg")
                    .onFailure { lastError = it.message }.isSuccess
            }
            if (ok) { n++; done += m.id }
        }
        prefs(ctx).edit().putString("meta_done", GlassesLogic.encodeDone(done)).apply()
        if (n == 0 && todo.isNotEmpty()) return GlassesResult.Fail(GlassesProblem.VAULT, lastError)
        return GlassesResult.Ok(n to found.count { it.id in done && todo.none { t -> t.id == it.id } })
    }

    // ---------- voz no ouvido ----------

    @Volatile private var lastSaid = 0L

    /** Bip curto (modo silencioso). */
    fun beep() {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 60)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 160)
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { tg.release() } }, 400)
        }
    }

    /**
     * Modo guarda: um aviso vira uma frase curta no ouvido, só se o som estiver saindo pelos óculos.
     * No máximo uma fala a cada 20 s (vários avisos juntos não viram falatório). Nada é gravado.
     */
    fun guardSay(ctx: Context, title: String) {
        val app = ctx.applicationContext
        if (!GlassesLink.guard(app) || !GlassesLink.audioOnGlasses(app)) return
        val now = System.currentTimeMillis()
        if (now - lastSaid < 20_000) return
        lastSaid = now
        if (GlassesLink.quiet(app)) { beep(); return }
        val text = "Aviso do Hélio: " + com.coffeelabs.monitor.voice.VoiceText.forSpeech(title).take(140)
        Handler(Looper.getMainLooper()).post {
            var tts: TextToSpeech? = null
            tts = TextToSpeech(app) { st ->
                val t = tts ?: return@TextToSpeech
                if (st != TextToSpeech.SUCCESS) { runCatching { t.shutdown() }; return@TextToSpeech }
                runCatching { t.setLanguage(Locale("pt", "BR")) }
                t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { runCatching { t.shutdown() } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { runCatching { t.shutdown() } }
                })
                t.speak(text, TextToSpeech.QUEUE_ADD, null, "helio_guarda")
            }
        }
    }
}
