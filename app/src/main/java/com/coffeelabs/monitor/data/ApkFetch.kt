package com.coffeelabs.monitor.data

import android.content.Context
import com.coffeelabs.monitor.brain.ApkLink
import com.coffeelabs.monitor.web.NetGate
import java.io.File
import java.net.URL

/**
 * Baixa um APK por link SÓ para análise. O arquivo fica na pasta privada do Hélio (nenhum outro app lê),
 * nunca é aberto nem instalado aqui: quem analisa é o [ApkScanner], e instalar continua sendo um botão seu.
 * Tudo passa pelo portão ([NetGate], conector APK): só https, só site público, com limite de tamanho.
 */
object ApkFetch {
    data class Got(val file: File, val host: String, val bytes: Long, val name: String)

    private const val ACCEPT = "application/vnd.android.package-archive,application/octet-stream,*/*"

    /** [onProgress] recebe (baixado, total); total -1 = o site não informou. O erro vem com um motivo que dá para mostrar. */
    fun download(ctx: Context, url: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): Result<Got> = runCatching {
        val c = NetGate.Conn.APK
        var u = url
        repeat(6) {
            ApkLink.refuse(u)?.let { error(it) }
            val conn = NetGate.open(c, u, null, ACCEPT, 15_000, 30_000)
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    // o próximo endereço passa de novo por todas as regras
                    u = URL(URL(u), conn.getHeaderField("Location") ?: error("o site redirecionou sem dizer para onde")).toString()
                    return@repeat
                }
                if (code != 200) error("o site respondeu com erro $code")
                val len = conn.contentLengthLong
                if (len > ApkLink.MAX_BYTES) error("o arquivo tem ${ApkLink.mb(len)}; meu limite para análise é ${ApkLink.mb(ApkLink.MAX_BYTES)}")
                if (conn.contentType.orEmpty().lowercase().startsWith("text/html")) error("esse endereço abre uma página, não o arquivo. Me mande o link direto do APK")
                val dir = File(ctx.cacheDir, "apk-fetch").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() } // só guarda o último
                val out = File(dir, "baixado.apk")
                try {
                    out.outputStream().use { o -> NetGate.copy(c, conn, o) { got -> onProgress(got, len) } }
                    val head = ByteArray(4)
                    val read = out.inputStream().use { it.read(head) }
                    if (read < 4 || !ApkLink.isZip(head)) error("o que veio não é um APK (pode ser uma página de download ou um arquivo incompleto). Me mande o link direto do arquivo")
                } catch (e: Exception) {
                    out.delete()
                    throw e
                }
                return@runCatching Got(out, runCatching { URL(u).host.lowercase() }.getOrDefault("?"), out.length(), ApkLink.fileName(u))
            } finally {
                conn.disconnect()
            }
        }
        error("o site ficou redirecionando sem chegar ao arquivo")
    }
}
