package com.coffeelabs.monitor.github

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.data.ApkScanner
import com.coffeelabs.monitor.guard.HelioPopup
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * O Hélio se atualiza sozinho (versão simples):
 * 1. confere a release "ultima" do repositório do Hélio (com o token que você já deu);
 * 2. lê o version.json; se for mais novo, avisa com pop-up;
 * 3. você toca em Atualizar e confirma com a digital;
 * 4. ele baixa, confere o SHA-256 e a ASSINATURA (tem que ser a mesma do Hélio instalado)
 *    e só então instala por dentro.
 */
object SelfUpdate {
    /** Repositório das atualizações de teste. Vazio na versão vitrine (lá quem atualiza é o app CoffeeLabs). */
    val REPO: String = com.coffeelabs.monitor.BuildConfig.UPDATE_REPO
    const val EXTRA = "helio_update"
    private const val WORK = "helio-self-update"

    data class Info(val code: Long, val name: String, val sha256: String, val size: Long, val notes: String, val apkAsset: Long)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_update", Context.MODE_PRIVATE)

    fun installedCode(ctx: Context): Long = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
    fun installedName(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    private fun open(url: String, token: String?, accept: String): HttpURLConnection {
        // pelo portão de internet do Hélio: api.github.com (com token) ou *.githubusercontent.com (download, sem token)
        return com.coffeelabs.monitor.web.NetGate.open(com.coffeelabs.monitor.web.NetGate.Conn.ATUALIZACAO, url, token, accept, 15_000, 60_000)
    }

    /** Baixa um arquivo da release (segue o redirecionamento sem o token). */
    private fun asset(id: Long, token: String, out: java.io.OutputStream) {
        var c = open("https://api.github.com/repos/$REPO/releases/assets/$id", token, "application/octet-stream")
        var code = c.responseCode
        if (code in 300..399) {
            val loc = c.getHeaderField("Location") ?: error("link de download vazio")
            c.disconnect()
            if (!loc.startsWith("https://")) error("link de download inseguro")
            c = open(loc, null, "application/octet-stream")
            code = c.responseCode
        }
        if (code != 200) error("o GitHub respondeu $code")
        com.coffeelabs.monitor.web.NetGate.copy(com.coffeelabs.monitor.web.NetGate.Conn.ATUALIZACAO, c, out)
        c.disconnect()
    }

    /** Procura versão nova. null = já está na última (ou não deu para ver). */
    fun check(ctx: Context): Result<Info?> = runCatching {
        if (REPO.isBlank()) error("nesta versão as atualizações chegam pelo app CoffeeLabs")
        val token = GitHubStore(ctx).token() ?: error("conecte o GitHub ao Hélio (token) para eu achar as versões novas")
        val c = open("https://api.github.com/repos/$REPO/releases/tags/ultima", token, "application/vnd.github+json")
        when (c.responseCode) {
            200 -> {}
            401 -> error("o token do GitHub expirou ou foi apagado")
            403, 404 -> error("o token não tem acesso ao repositório do Hélio (precisa de Contents: leitura nele)")
            else -> error("o GitHub respondeu ${c.responseCode}")
        }
        val rel = JSONObject(com.coffeelabs.monitor.web.NetGate.read(com.coffeelabs.monitor.web.NetGate.Conn.ATUALIZACAO, c))
        c.disconnect()
        val assets = rel.getJSONArray("assets")
        var apk = -1L
        var ver = -1L
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            when (a.getString("name")) { "Helio.apk" -> apk = a.getLong("id"); "version.json" -> ver = a.getLong("id") }
        }
        if (apk < 0 || ver < 0) error("a versão no GitHub ainda não tem o version.json")
        val bytes = java.io.ByteArrayOutputStream().also { asset(ver, token, it) }
        val j = JSONObject(bytes.toString("UTF-8"))
        prefs(ctx).edit().putLong("lastCheck", System.currentTimeMillis()).apply()
        val info = Info(j.getLong("versionCode"), j.getString("versionName"), j.getString("sha256"), j.optLong("size"), j.optString("notes"), apk)
        if (info.code > installedCode(ctx)) info else null
    }

    /** Uma atualização por vez (dois toques em "Atualizar" escreviam no mesmo arquivo ao mesmo tempo). */
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    fun busy(): Boolean = busy.get()

    /**
     * Pasta só da atualização, fora do cache: o Android pode limpar o cache sozinho e a análise de APK
     * limpa a pasta apk-check (1.28.3: a 1.28.2 falhou com "helio-update.apk: ENOENT" no meio do download).
     */
    fun dir(ctx: Context): File = File(ctx.noBackupFilesDir, "helio-update")

    /** Apaga o que sobrou de downloads anteriores. */
    fun clean(ctx: Context) { dir(ctx).listFiles()?.forEach { it.delete() } }

    /** Baixa e confere (SHA-256 + mesma assinatura + mesmo pacote). Devolve o arquivo pronto para instalar. */
    fun download(ctx: Context, info: Info): Result<File> {
        if (!busy.compareAndSet(false, true)) return Result.failure(IllegalStateException("já estou baixando esta atualização; espere terminar"))
        return try { downloadOnce(ctx, info) } finally { busy.set(false) }
    }

    private fun downloadOnce(ctx: Context, info: Info): Result<File> = runCatching {
        val token = GitHubStore(ctx).token() ?: error("sem token do GitHub")
        clean(ctx)
        val dir = dir(ctx).apply { mkdirs() }
        // baixa num arquivo próprio da versão e só depois de conferido vira o .apk
        val part = File(dir, "helio-${info.code}.part")
        part.outputStream().use { asset(info.apkAsset, token, it) }
        val f = File(dir, "helio-${info.code}.apk")
        if (!part.renameTo(f)) { part.delete(); error("não consegui guardar o arquivo baixado") }
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val b = ByteArray(65536); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (!sha.equals(info.sha256, ignoreCase = true)) { f.delete(); error("o arquivo baixado não bate com o código da versão (pode ter sido alterado)") }
        val r = ApkScanner.analyze(ctx, f) ?: run { f.delete(); error("não consegui ler o APK baixado") }
        if (r.pkg != ctx.packageName) { f.delete(); error("o arquivo não é o Hélio") }
        if (r.sameSigner != true) { f.delete(); error("a assinatura não é a do seu Hélio: recusei por segurança") }
        f
    }

    // ---------- conferência automática ----------

    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    /** Avisa (uma vez por versão) quando tiver versão nova. */
    fun checkAndNotify(ctx: Context) {
        val info = check(ctx).getOrNull() ?: return
        val p = prefs(ctx)
        if (p.getLong("notified", 0L) >= info.code) return
        p.edit().putLong("notified", info.code).apply()
        HelioPopup.show(
            ctx, "update", "Nova versão de teste: ${info.name}",
            "Toque em Atualizar e confirme com sua digital. Eu confiro a assinatura antes de instalar.",
            HelioPopup.Tone.INFO,
            listOf(HelioPopup.Btn.Update("Atualizar"), HelioPopup.Btn.OpenHelio("Depois")),
            force = true,
        )
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { SelfUpdate.checkAndNotify(applicationContext) }
        return Result.success()
    }
}
