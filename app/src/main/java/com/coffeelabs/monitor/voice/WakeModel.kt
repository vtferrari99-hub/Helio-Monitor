package com.coffeelabs.monitor.voice

import android.content.Context
import android.os.Environment
import com.coffeelabs.monitor.web.NetGate
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * "Ouvido" do Hélio: o pacote de reconhecimento em português (Vosk, small-pt-0.3, ~32 MB, Apache 2.0)
 * que fica SÓ na pasta privada do Hélio e roda offline. Ele é que ouve a palavra "Hélio" com o app fechado.
 *
 * - O pacote não vem no APK: entra uma vez, por um destes caminhos:
 *   1. você baixa o arquivo vosk-model-small-pt-0.3.zip e deixa na pasta Download (o Hélio acha sozinho), ou
 *   2. "baixar ouvido do Hélio": liga o conector "Ouvido do Hélio" só para esse download e desliga no fim.
 * - Nos dois casos o arquivo só é aceito se o SHA-256 bater com o fixado aqui. Diferente: recusa e apaga.
 * - Depois de instalado, o Hélio guarda a "digital" (SHA-256) dos arquivos e confere toda vez que a escuta liga.
 */
object WakeModel {
    const val NAME = "vosk-model-small-pt-0.3"
    const val ZIP = "$NAME.zip"
    const val URL = "https://alphacephei.com/vosk/models/$ZIP"
    /** SHA-256 do zip oficial (o mesmo publicado no espelho do Rhasspy no Hugging Face). */
    const val SHA256 = "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7"

    /** Limites da extração (o pacote real tem ~50 MB e poucas dezenas de arquivos). */
    const val MAX_FILES = 200
    const val MAX_TOTAL = 150L * 1024 * 1024
    /** O zip oficial tem ~32 MB: maior que isso nem é copiado. */
    const val MAX_ZIP = 100L * 1024 * 1024

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_ouvido", Context.MODE_PRIVATE)
    private fun root(ctx: Context) = File(ctx.filesDir, "ouvido")
    fun dir(ctx: Context) = File(root(ctx), NAME)

    /** O pacote está instalado (a conferência completa é feita ao ligar a escuta). */
    fun installed(ctx: Context): Boolean = prefs(ctx).getString("digital", null) != null && dir(ctx).isDirectory

    /** Arquivo deixado na pasta Download (caminho sem internet). */
    fun inDownloads(): File? = runCatching {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), ZIP).takeIf { it.isFile }
    }.getOrNull()

    // ---------- regras sem Android (testáveis) ----------

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        return hex(md.digest())
    }

    /**
     * Caminho seguro dentro do pacote: tira a pasta de cima ("vosk-model-small-pt-0.3/") e recusa
     * qualquer coisa que tente sair da pasta (../, caminho absoluto, barra invertida). null = recusado.
     */
    fun safeEntry(name: String): String? {
        if (name.isBlank() || '\\' in name || name.startsWith("/") || '\u0000' in name) return null
        val parts = name.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == ".." || it == "." }) return null
        if (parts.size < 2 || parts.first() != NAME) return null
        return parts.drop(1).joinToString("/")
    }

    /** "Digital" da pasta instalada: SHA-256 de (caminho + conteúdo) de cada arquivo, em ordem. */
    fun fingerprint(dir: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath to it }.sortedBy { it.first }.forEach { (rel, f) ->
            md.update(rel.toByteArray()); md.update(0)
            f.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
            }
        }
        return hex(md.digest())
    }

    // ---------- instalar ----------

    /** Instala a partir do zip (já baixado ou da pasta Download). Devolve null se deu certo, ou o motivo. */
    fun installFrom(ctx: Context, zip: File): String? {
        // 0.91.0: zip de fora da pasta do Hélio (ex.: Download) entra primeiro na pasta privada; a conferência e a extração
        // usam só essa cópia. Antes o zip era conferido e depois aberto de novo na pasta pública (dava para trocar no meio).
        if (com.coffeelabs.monitor.brain.TalkLogic.insideApp(zip, ctx.filesDir, ctx.cacheDir)) return installChecked(ctx, zip)
        if (zip.length() > MAX_ZIP) return "o arquivo é grande demais para ser o pacote oficial, então não usei"
        val copy = File(ctx.cacheDir, "$ZIP.chk")
        return try {
            runCatching { zip.copyTo(copy, overwrite = true) }.getOrElse { return "não consegui copiar o arquivo para a pasta do Hélio" }
            installChecked(ctx, copy)
        } finally { copy.delete() }
    }

    /** O zip já está na pasta privada do Hélio: confere a digital e extrai desta mesma cópia. */
    private fun installChecked(ctx: Context, zip: File): String? {
        val got = runCatching { zip.inputStream().use { sha256(it) } }.getOrElse { return "não consegui ler o arquivo" }
        if (got != SHA256) return "o arquivo não é o pacote oficial (a digital SHA-256 não bate), então não usei"
        val tmp = File(root(ctx), "$NAME.tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        var files = 0
        var total = 0L
        val ok = runCatching {
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    val rel = safeEntry(e.name) ?: error("caminho recusado no pacote: ${e.name.take(60)}")
                    if (++files > MAX_FILES) error("arquivos demais no pacote")
                    val out = File(tmp, rel)
                    if (!out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) error("caminho recusado no pacote")
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = z.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_TOTAL) error("pacote grande demais depois de aberto")
                            o.write(buf, 0, n)
                        }
                    }
                }
            }
        }
        ok.exceptionOrNull()?.let { tmp.deleteRecursively(); return it.message ?: "falha ao abrir o pacote" }
        if (!File(tmp, "am/final.mdl").isFile && !File(tmp, "final.mdl").isFile) { tmp.deleteRecursively(); return "o pacote veio incompleto" }
        val dest = dir(ctx)
        dest.deleteRecursively()
        if (!tmp.renameTo(dest)) { tmp.deleteRecursively(); return "não consegui guardar o pacote" }
        prefs(ctx).edit().putString("digital", fingerprint(dest)).apply()
        return null
    }

    /**
     * Baixa pelo conector "Ouvido do Hélio" (liga só para isto e desliga no fim) e instala.
     * Bloqueante: chame fora da thread principal. Devolve null se deu certo, ou o motivo.
     */
    fun download(ctx: Context): String? {
        val tmp = File(ctx.cacheDir, "$ZIP.part")
        val was = NetGate.enabled(NetGate.Conn.OUVIDO)
        NetGate.setEnabled(NetGate.Conn.OUVIDO, true)
        return try {
            var u = URL
            var done = false
            repeat(4) {
                if (done) return@repeat
                val conn = NetGate.open(NetGate.Conn.OUVIDO, u, connectMs = 15_000, readMs = 60_000)
                try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        // cada redirecionamento passa de novo pelo portão (só os sites da lista do conector)
                        u = java.net.URL(java.net.URL(u), conn.getHeaderField("Location") ?: error("redirecionamento vazio")).toString()
                    } else {
                        if (code != 200) error("o site respondeu $code")
                        tmp.outputStream().use { NetGate.copy(NetGate.Conn.OUVIDO, conn, it) }
                        done = true
                    }
                } finally { conn.disconnect() }
            }
            if (!done) error("redirecionamentos demais")
            installFrom(ctx, tmp)
        } catch (e: Exception) {
            e.message ?: "o download falhou"
        } finally {
            tmp.delete()
            NetGate.setEnabled(NetGate.Conn.OUVIDO, was)
        }
    }

    /** Confere a digital da pasta antes de usar. Devolve null se está igual à da instalação. */
    fun verify(ctx: Context): String? {
        val want = prefs(ctx).getString("digital", null) ?: return "o ouvido do Hélio não está instalado"
        val got = runCatching { fingerprint(dir(ctx)) }.getOrElse { return "não consegui conferir o ouvido do Hélio" }
        return if (got == want) null else "os arquivos do ouvido mudaram depois da instalação, então não liguei a escuta. Diga \"remover ouvido do Hélio\" e instale de novo"
    }

    fun remove(ctx: Context) {
        prefs(ctx).edit().remove("digital").apply()
        root(ctx).deleteRecursively()
    }
}
