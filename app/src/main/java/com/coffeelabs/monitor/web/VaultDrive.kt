package com.coffeelabs.monitor.web

import com.coffeelabs.monitor.store.VaultBackupPlan
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URLEncoder

/**
 * Drive para o backup das Gavetas: só a pasta escondida do Hélio ("appDataFolder"), sempre pelo portão de internet
 * (conector "Backup das Gavetas"). Arquivo grande sobe em partes de 16 MB e continua de onde parou se cair;
 * nada é montado inteiro na memória.
 */
class VaultDrive(private val token: () -> String) {
    private val gate = NetGate.Conn.GAVETAS

    // o token do Google vale 1 hora: quem cria passa um que se renova (envio ou download longo não cai no meio)
    private fun open(url: String, readMs: Int = 60_000) = NetGate.open(gate, url, token(), "*/*", 15_000, readMs)

    private fun err(c: HttpURLConnection): String =
        runCatching { c.errorStream?.use { String(it.readBytes().let { b -> if (b.size > 4000) b.copyOf(4000) else b }, Charsets.UTF_8) } }.getOrNull().orEmpty()

    private fun fail(what: String, code: Int, body: String = ""): Nothing {
        val reason = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrDefault("").take(160)
        throw DriveClient.DriveError(
            code,
            when (code) {
                401 -> "a autorização do Google venceu ou foi retirada"
                403 -> if ("storage" in reason.lowercase() || "quota" in reason.lowercase()) "o seu Drive está cheio" else "o Google recusou o acesso" + if (reason.isNotBlank()) " ($reason)" else ""
                404 -> "o arquivo não existe mais no Drive"
                429 -> "muitas chamadas seguidas; tento daqui a pouco"
                in 500..599 -> "o Drive está fora do ar agora ($code)"
                else -> "não consegui $what ($code)"
            },
        )
    }

    /** Todos os arquivos do cofre na pasta do Hélio (com várias páginas, se precisar). */
    fun list(): List<VaultBackupPlan.Remote> {
        val out = ArrayList<VaultBackupPlan.Remote>()
        var page: String? = null
        repeat(40) {
            val q = enc("name contains '${VaultBackupPlan.PREFIX}' and trashed = false")
            val url = "$API/files?spaces=appDataFolder&pageSize=1000&q=$q&fields=" + enc("nextPageToken,files(id,name,createdTime,size)") + (page?.let { "&pageToken=" + enc(it) } ?: "")
            val c = open(url, 30_000)
            try {
                if (c.responseCode != 200) fail("listar o backup das gavetas", c.responseCode, err(c))
                val o = JSONObject(NetGate.read(gate, c))
                val a = o.optJSONArray("files") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val f = a.getJSONObject(i)
                    val id = f.optString("id")
                    val name = f.optString("name")
                    if (idRx.matches(id) && VaultBackupPlan.ours(name)) out += VaultBackupPlan.Remote(id, name, f.optString("createdTime"), f.optString("size").toLongOrNull() ?: 0L)
                }
                page = o.optString("nextPageToken").ifBlank { null }
            } finally {
                c.disconnect()
            }
            if (page == null) return out
        }
        return out
    }

    /** Sobe um arquivo pequeno (chave, índice, miniatura) de uma vez. */
    fun uploadSmall(name: String, data: ByteArray): String {
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put("appDataFolder")).toString()
        val b = "heliocofre${System.nanoTime()}"
        val body = ("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: application/octet-stream\r\n\r\n").toByteArray(Charsets.UTF_8) +
            data + "\r\n--$b--\r\n".toByteArray(Charsets.UTF_8)
        val c = open("$UPLOAD/files?uploadType=multipart&fields=id")
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "multipart/related; boundary=$b")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            if (c.responseCode !in 200..201) fail("enviar", c.responseCode, err(c))
            return JSONObject(NetGate.read(gate, c)).getString("id")
        } finally {
            c.disconnect()
        }
    }

    /** Onde guardar a sessão de um envio grande (para continuar se o celular sair do Wi-Fi ou o Android parar o trabalho). */
    interface Sessions {
        fun get(name: String): String?
        fun put(name: String, url: String?)
    }

    /** Abre uma sessão de envio em partes. Devolve o endereço da sessão (sempre www.googleapis.com). */
    private fun start(name: String, total: Long): String {
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put("appDataFolder")).toString().toByteArray(Charsets.UTF_8)
        val c = open("$UPLOAD/files?uploadType=resumable&fields=id")
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            c.setRequestProperty("X-Upload-Content-Type", "application/octet-stream")
            c.setRequestProperty("X-Upload-Content-Length", total.toString())
            c.setFixedLengthStreamingMode(meta.size)
            c.outputStream.use { it.write(meta) }
            if (c.responseCode != 200) fail("começar o envio", c.responseCode, err(c))
            val loc = c.getHeaderField("Location") ?: fail("começar o envio", 0)
            // a sessão só vale se for no próprio Google (o portão confere de novo a cada parte)
            if (!loc.startsWith("$UPLOAD/files?") || "upload_id=" !in loc) fail("começar o envio", 0)
            return loc
        } finally {
            c.disconnect()
        }
    }

    private sealed class Step {
        class More(val next: Long) : Step()
        class Done(val id: String) : Step()
        object Gone : Step()
    }

    /** Manda [len] bytes a partir de [start] (len 0 = só pergunta onde parou). */
    private fun put(session: String, file: File, start: Long, len: Long, total: Long): Step {
        val c = open(session, 120_000)
        try {
            c.requestMethod = "PUT"
            c.doOutput = true
            c.setRequestProperty("Content-Range", VaultBackupPlan.contentRange(start, len, total))
            c.setFixedLengthStreamingMode(len)
            c.outputStream.use { out ->
                if (len > 0) RandomAccessFile(file, "r").use { raf ->
                    raf.seek(start)
                    val buf = ByteArray(256 * 1024)
                    var left = len
                    while (left > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) throw java.io.IOException("o arquivo mudou durante o envio")
                        out.write(buf, 0, n)
                        left -= n
                    }
                }
            }
            return when (val code = c.responseCode) {
                200, 201 -> Step.Done(JSONObject(NetGate.read(gate, c)).getString("id"))
                308 -> Step.More(VaultBackupPlan.nextOffset(c.getHeaderField("Range")))
                404, 410 -> Step.Gone
                else -> fail("enviar", code, err(c))
            }
        } finally {
            c.disconnect()
        }
    }

    /**
     * Sobe um arquivo grande em partes. Se uma parte cair, pergunta ao Drive onde parou e continua (até 3 vezes).
     * [stop] = o Android pediu para parar: guarda a sessão e para (a próxima vez continua dali).
     */
    fun upload(name: String, file: File, sessions: Sessions, stop: () -> Boolean, onBytes: (Long, Long) -> Unit): String? {
        val total = file.length()
        var session = sessions.get(name)
        var offset = 0L
        if (session != null) {
            offset = when (val s = runCatching { put(session, file, 0, 0, total) }.getOrNull()) {
                is Step.Done -> { sessions.put(name, null); return s.id }
                is Step.More -> s.next
                else -> { session = null; 0L }
            }
        }
        if (session == null) {
            session = start(name, total)
            sessions.put(name, session)
            offset = 0L
        }
        var tries = 0
        while (true) {
            if (stop()) return null
            val len = minOf(VaultBackupPlan.CHUNK, total - offset)
            val step = try {
                put(session!!, file, offset, len, total)
            } catch (e: java.io.IOException) {
                if (++tries > 3) throw e
                Thread.sleep(2_000L * tries)
                // caiu no meio: pergunta ao Drive onde parou
                runCatching { put(session!!, file, 0, 0, total) }.getOrNull() ?: continue
            } catch (e: NetGate.Blocked) {
                // limite de chamadas por minuto: espera e continua
                if ("muitas chamadas" !in e.message.orEmpty() || ++tries > 3) throw e
                Thread.sleep(20_000)
                continue
            }
            when (step) {
                is Step.Done -> { sessions.put(name, null); onBytes(total, total); return step.id }
                is Step.More -> { offset = step.next; tries = 0; onBytes(offset, total) }
                is Step.Gone -> { sessions.put(name, null); throw DriveClient.DriveError(410, "a sessão de envio venceu; recomeço da próxima vez") }
            }
        }
    }

    /** Baixa um arquivo para [out] (sem montar na memória). */
    fun download(id: String, out: OutputStream, onBytes: (Long) -> Unit = {}) {
        require(idRx.matches(id))
        val c = open("$API/files/$id?alt=media", 120_000)
        try {
            if (c.responseCode != 200) fail("baixar", c.responseCode, err(c))
            NetGate.copy(gate, c, out, onBytes)
        } finally {
            c.disconnect()
        }
    }

    fun downloadSmall(id: String): ByteArray {
        require(idRx.matches(id))
        val c = open("$API/files/$id?alt=media", 60_000)
        try {
            if (c.responseCode != 200) fail("baixar", c.responseCode, err(c))
            return NetGate.readBytes(gate, c).also { if (it.size > 50_000_000) error("arquivo grande demais") }
        } finally {
            c.disconnect()
        }
    }

    fun delete(id: String) {
        require(idRx.matches(id))
        val c = open("$API/files/$id", 30_000)
        try {
            c.requestMethod = "DELETE"
            val code = c.responseCode
            if (code !in 200..299 && code != 404) fail("apagar", code, err(c))
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val API = "https://${DriveClient.HOST}/drive/v3"
        private const val UPLOAD = "https://${DriveClient.HOST}/upload/drive/v3"
        private val idRx = Regex("^[A-Za-z0-9_-]{10,120}$")
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }
}
