package com.coffeelabs.monitor.guard

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.ApkScanner.Verdict as V
import com.coffeelabs.monitor.data.DocCheck
import com.coffeelabs.monitor.data.SafeCheck
import com.coffeelabs.monitor.data.StorageAccess
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Vigia dos arquivos recebidos: quando chega um APK, HTML ou PDF na pasta Downloads
 * (ou nos documentos do WhatsApp), o Hélio confere e avisa ANTES de você abrir.
 * Precisa do "acesso a todos os arquivos" (o mesmo da limpeza). Só lê; nunca apaga nem move
 * (quem tira um arquivo é você, pelo chat Alertas, com a digital).
 */
object DownloadWatch {
    private const val WORK = "helio-downloads"
    const val EXTRA_SCAN = "helio_scan"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_downloads", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", true)
    fun allowed(ctx: Context) = StorageAccess.granted(ctx)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        if (on) { prefs(ctx).edit().putLong("since", System.currentTimeMillis()).apply(); arm(ctx) }
        else WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    /** Pede ao Android para acordar o Hélio quando um arquivo novo aparecer. */
    fun arm(ctx: Context) {
        if (!enabled(ctx)) return
        val c = Constraints.Builder()
            .addContentUriTrigger(MediaStore.Files.getContentUri("external"), true)
            .setTriggerContentUpdateDelay(4, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(30, TimeUnit.SECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<DownloadWorker>().setConstraints(c).build())
        }
    }

    fun folders(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        return listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"),
            File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents"),
            File(root, "Telegram/Telegram Documents"),
            File(root, "Download/Telegram"),
        )
    }

    private val watched = setOf("apk", "xapk", "apks", "apkm", "html", "htm", "pdf")

    data class Hit(val file: File, val level: Int, val title: String, val text: String)

    /** Confere um arquivo. level: 0 ok, 1 atenção, 2 perigo. */
    fun inspect(ctx: Context, f: File): Hit? = runCatching {
        val ext = f.extension.lowercase()
        when (ext) {
            "apk" -> {
                val r = com.coffeelabs.monitor.data.ApkScanner.analyze(ctx, f)
                when {
                    r == null -> Hit(f, 1, "⚠️ APK que não consegui ler: ${f.name}", "Pode estar corrompido ou disfarçado. Não instale sem saber a origem.")
                    r.verdict == V.DANGER -> Hit(f, 2, "🚨 APK perigoso baixado: ${r.label}", r.risks.take(2).joinToString(". ") + ". Não instale.")
                    r.verdict == V.CAUTION -> Hit(f, 1, "⚠️ APK baixado: ${r.label}", r.risks.take(2).joinToString(". ") + ". Abra no Hélio antes de instalar.")
                    else -> Hit(f, 0, "📦 APK baixado: ${r.label}", "Não achei nada grave. Toque para ver a análise antes de instalar.")
                }
            }
            "xapk", "apks", "apkm" -> Hit(f, 1, "⚠️ Pacote de app baixado: ${f.name}", "É um instalador fora da loja que eu não consigo abrir por dentro. Só instale se confia na origem.")
            "html", "htm", "pdf" -> {
                if (f.length() > 12L * 1024 * 1024) return@runCatching null
                val bytes = f.readBytes()
                val pdf = bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "%PDF"
                val r = if (pdf) SafeCheck.pdf(f.name, bytes, f.length()) else DocCheck.analyze(f.name, String(bytes, 0, minOf(bytes.size, 3_000_000), Charsets.UTF_8), f.length())
                val first = r.findings.firstOrNull()?.text.orEmpty()
                when (r.level) {
                    DocCheck.Level.BAD -> Hit(f, 2, "🚨 Arquivo perigoso recebido: ${f.name}", "$first Não abra.")
                    DocCheck.Level.WARN -> Hit(f, 1, "⚠️ Arquivo recebido pede atenção: ${f.name}", first)
                    else -> Hit(f, 0, "✓ ${f.name}", "Conferido: nada perigoso.")
                }
            }
            else -> null
        }
    }.getOrNull()

    /** Procura arquivos novos desde a última conferência e avisa. Devolve o que achou. */
    @Synchronized fun scan(ctx: Context, notify: Boolean = true): List<Hit> {
        if (!enabled(ctx) || !allowed(ctx)) return emptyList()
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        // primeira vez: só marca a hora (não avisa de arquivo antigo)
        val since = p.getLong("since", 0L).takeIf { it > 0 } ?: run { p.edit().putLong("since", now).apply(); return emptyList() }
        val fresh = folders().flatMap { d -> runCatching { d.listFiles()?.toList() }.getOrNull().orEmpty() }
            .filter { it.isFile && it.extension.lowercase() in watched && it.lastModified() > since && now - it.lastModified() > 1500 && it.length() > 0 }
            .sortedBy { it.lastModified() }.take(6)
        if (fresh.isEmpty()) return emptyList()
        p.edit().putLong("since", fresh.maxOf { it.lastModified() }).apply()
        val hits = fresh.mapNotNull { inspect(ctx, it) }
        // 1.106.0: o que pede atenção entra na lista do chat Alertas (conheço / não conheço), mesmo com o aviso desligado
        hits.filter { it.level > 0 }.forEach { AlertasBus.flag(ctx, it.file, it.level, it.title, it.text) }
        if (notify) hits.filter { it.level > 0 || it.file.extension.equals("apk", true) }.take(3).forEach { h ->
            HelioPopup.show(
                ctx, "dl:${h.file.name}", h.title, h.text,
                when (h.level) { 2 -> HelioPopup.Tone.BAD; 1 -> HelioPopup.Tone.WARN; else -> HelioPopup.Tone.INFO },
                listOf(HelioPopup.Btn.Scan("Ver análise", h.file.absolutePath)),
                force = true, channel = if (h.level > 0) MonitorApp.CHANNEL_ALERTS else MonitorApp.CHANNEL_HELIO,
            )
        }
        p.edit().putInt("count", p.getInt("count", 0) + hits.size).putString("last", hits.lastOrNull()?.let { "${it.file.name}|${it.level}|$now" }).apply()
        return hits
    }

    /** Arquivo só pode ser analisado pelo aviso se estiver numa das pastas vigiadas. */
    fun safePath(path: String): File? = runCatching {
        val f = File(path).canonicalFile
        f.takeIf { it.isFile && folders().any { d -> f.path.startsWith(d.canonicalPath + File.separator) } }
    }.getOrNull()

    fun summary(ctx: Context): String {
        val p = prefs(ctx)
        val n = p.getInt("count", 0)
        val last = p.getString("last", null)?.split('|')
        return "Já conferi $n arquivo(s) recebido(s)." + (last?.let { " Último: ${it[0]} (${when (it.getOrNull(1)) { "2" -> "perigoso"; "1" -> "atenção"; else -> "ok" }})." } ?: "")
    }
}

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { DownloadWatch.scan(applicationContext) }
        DownloadWatch.arm(applicationContext) // fica de olho no próximo
        return Result.success()
    }
}
