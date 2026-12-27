package com.coffeelabs.monitor.ui.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * A sua foto como fundo do Hélio (2.10.0), escolhida em Configurações → Fundos.
 *
 * Segurança:
 * - quem abre a galeria é o seletor de fotos do Android: o Hélio só recebe a imagem que você escolher e não pede
 *   permissão nenhuma de fotos;
 * - a imagem é copiada para a pasta fechada do Hélio, reduzida e gravada de novo. Gravar de novo joga fora tudo o que
 *   a câmera anota junto (local, data, aparelho);
 * - ela não sai do celular: a cópia do Drive leva só as conversas, e o Android não faz backup do Hélio;
 * - com risco no aparelho a foto some e o fundo vermelho de alerta aparece.
 */
object PhotoBack {
    /** A imagem pronta para desenhar; null = sem foto (ou ainda abrindo). */
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    /** Tem uma imagem guardada. */
    var has by mutableStateOf(false)
        private set
    /** Abrindo ou guardando uma imagem. */
    var busy by mutableStateOf(false)
        private set
    /** A última escolha não deu certo (imagem que o Android não conseguiu abrir). */
    var failed by mutableStateOf(false)
        private set
    private val dimState = mutableIntStateOf(PhotoLogic.DIM_DEFAULT)

    /** Quanto escurecer (0 a 80, em %). */
    val dimPercent: Int get() = dimState.intValue
    val dim: Float get() = dimState.intValue / 100f

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private fun file(ctx: Context) = File(File(ctx.applicationContext.filesDir, "fundo"), "foto.jpg")

    fun exists(ctx: Context): Boolean = runCatching { file(ctx).let { it.isFile && it.length() > 0 } }.getOrDefault(false)

    /** No começo do app: lê o quanto escurecer e, se tiver imagem, abre fora da linha da tela. */
    fun load(ctx: Context) {
        dimState.intValue = PhotoLogic.clampDim(prefs(ctx).getInt("foto_escurecer", PhotoLogic.DIM_DEFAULT))
        has = exists(ctx)
        if (has) scope.launch { open(ctx.applicationContext) }
    }

    fun setDim(ctx: Context, percent: Int, save: Boolean = true) {
        val v = PhotoLogic.clampDim(percent)
        dimState.intValue = v
        if (save) prefs(ctx).edit().putInt("foto_escurecer", v).apply()
    }

    /** Guarda a imagem escolhida e avisa em [done] se deu certo (na linha da tela). */
    fun choose(ctx: Context, uri: Uri, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        scope.launch {
            busy = true
            failed = false
            val ok = withContext(Dispatchers.IO) { runCatching { copyIn(app, uri) }.getOrDefault(false) }
            if (ok) open(app)
            has = exists(app)
            busy = false
            failed = !ok
            done(ok && image != null)
        }
    }

    /** Tira a foto do Hélio (apaga a cópia). */
    fun remove(ctx: Context) {
        runCatching { file(ctx).delete() }
        image = null
        has = false
        failed = false
    }

    private suspend fun open(app: Context) {
        val bmp = withContext(Dispatchers.IO) {
            try {
                val f = file(app)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
                else BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = PhotoLogic.sample(bounds.outWidth, bounds.outHeight) })
            } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
        }
        image = bmp?.asImageBitmap()
    }

    /** Abre reduzida, endireita pela orientação da câmera e grava de novo (sem os dados da câmera) na pasta do Hélio. */
    private fun copyIn(app: Context, uri: Uri): Boolean {
        val cr = app.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // só as medidas (com inJustDecodeBounds a leitura devolve nulo de propósito)
        val first = cr.openInputStream(uri) ?: return false
        first.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        val turn = runCatching {
            cr.openInputStream(uri)?.use {
                PhotoLogic.degrees(android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL))
            } ?: 0
        }.getOrDefault(0)
        val opened: Bitmap? = try {
            cr.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = PhotoLogic.sample(bounds.outWidth, bounds.outHeight) })
            }
        } catch (e: OutOfMemoryError) { null }
        var bmp: Bitmap = opened ?: return false
        val k = PhotoLogic.scale(bmp.width, bmp.height)
        if (turn != 0 || k < 1f) {
            val m = Matrix().apply { postScale(k, k); postRotate(turn.toFloat()) }
            val out = try { Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true) } catch (e: OutOfMemoryError) { return false }
            if (out !== bmp) bmp.recycle()
            bmp = out
        }
        val to = file(app)
        to.parentFile?.mkdirs()
        val tmp = File(to.parentFile, "foto.tmp")
        val wrote = FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        if (!wrote) { tmp.delete(); return false }
        if (to.exists()) to.delete()
        return tmp.renameTo(to)
    }
}

/** Desenha a foto cobrindo a área toda (corta as sobras), com o escurecido por cima. [mix] = quanto dela aparece. */
fun DrawScope.drawPhotoBack(img: ImageBitmap, mix: Float, dim: Float) {
    val c = PhotoLogic.crop(img.width, img.height, size.width, size.height)
    drawImage(
        img, srcOffset = IntOffset(c[0], c[1]), srcSize = IntSize(c[2], c[3]),
        dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = mix.coerceIn(0f, 1f), filterQuality = FilterQuality.Medium,
    )
    if (dim > 0f) drawRect(Color.Black.copy(alpha = (dim * mix).coerceIn(0f, 1f)))
}
