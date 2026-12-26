package com.coffeelabs.monitor.web

import org.json.JSONObject
import java.net.URLEncoder

/**
 * Google Drive, só a pasta escondida do próprio Hélio ("appDataFolder"): o Hélio não enxerga
 * nenhum outro arquivo do seu Drive, e nenhum outro app enxerga os dele.
 * Lógica pura: quem faz a chamada de verdade é o [Http] (no app, o portão de internet).
 */
class DriveClient(private val http: Http, private val prefix: String = PREFIX) {

    fun interface Http { fun call(method: String, url: String, contentType: String?, body: ByteArray?): Resp }
    class Resp(val code: Int, val body: ByteArray)
    data class Remote(val id: String, val name: String, val created: String, val size: Long)
    class DriveError(val code: Int, message: String) : Exception(message)

    private fun fail(what: String, r: Resp): Nothing {
        val reason = runCatching { JSONObject(String(r.body, Charsets.UTF_8)).getJSONObject("error").optString("message") }.getOrDefault("").take(160)
        throw DriveError(
            r.code,
            when (r.code) {
                401 -> "a autorização do Google venceu ou foi retirada"
                403 -> if ("has not been used" in reason || "disabled" in reason) "a API do Drive não está ativada no projeto do Google Cloud" else "o Google recusou o acesso" + (if (reason.isNotBlank()) " ($reason)" else "")
                404 -> "o arquivo não existe mais no Drive"
                429 -> "muitas chamadas seguidas; tente daqui a pouco"
                in 500..599 -> "o Drive está fora do ar agora (${r.code})"
                else -> "não consegui $what (${r.code})"
            },
        )
    }

    /** Cópias do Hélio no Drive, da mais nova para a mais velha. */
    fun list(): List<Remote> {
        val r = http.call("GET", "$API/files?spaces=appDataFolder&orderBy=createdTime%20desc&pageSize=50&fields=" + enc("files(id,name,createdTime,size)"), null, null)
        if (r.code != 200) fail("listar as cópias", r)
        val a = JSONObject(String(r.body, Charsets.UTF_8)).optJSONArray("files") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Remote(it.getString("id"), it.optString("name"), it.optString("createdTime"), it.optString("size").toLongOrNull() ?: 0L) }
            .filter { it.name.startsWith(prefix) && idRx.matches(it.id) }
            .sortedByDescending { it.created }
    }

    /** Envia uma cópia nova (nunca escreve por cima de uma antiga). */
    fun upload(data: ByteArray, now: Long): Remote {
        val name = "$prefix$now.bak"
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put("appDataFolder")).toString()
        val b = "helio${now}x"
        val body = ("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: application/octet-stream\r\n\r\n").toByteArray(Charsets.UTF_8) +
            data + "\r\n--$b--\r\n".toByteArray(Charsets.UTF_8)
        val r = http.call("POST", "$UPLOAD/files?uploadType=multipart&fields=" + enc("id,name,createdTime,size"), "multipart/related; boundary=$b", body)
        if (r.code != 200) fail("enviar a cópia", r)
        val o = JSONObject(String(r.body, Charsets.UTF_8))
        return Remote(o.getString("id"), o.optString("name", name), o.optString("createdTime"), o.optString("size").toLongOrNull() ?: data.size.toLong())
    }

    /**
     * Envia um arquivo na raiz do seu Drive, para você baixar de lá. Permissão "drive.file": o Hélio só enxerga
     * os arquivos que ele mesmo criou. Só os tipos de texto e PDF que o Hélio confere.
     */
    fun uploadFile(name: String, mime: String, data: ByteArray): Remote {
        require(name.isNotBlank() && name.length <= 200 && '/' !in name) { "nome de arquivo inválido" }
        require(mime in FILE_TYPES) { "tipo de arquivo que o Hélio não envia ao Drive" }
        val meta = JSONObject().put("name", name).put("mimeType", mime).toString()
        val b = "helio" + java.util.UUID.randomUUID().toString().replace("-", "")
        val body = ("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: $mime\r\n\r\n").toByteArray(Charsets.UTF_8) +
            data + "\r\n--$b--\r\n".toByteArray(Charsets.UTF_8)
        val r = http.call("POST", "$UPLOAD/files?uploadType=multipart&fields=" + enc("id,name,createdTime,size"), "multipart/related; boundary=$b", body)
        if (r.code != 200) fail("salvar o arquivo", r)
        val o = JSONObject(String(r.body, Charsets.UTF_8))
        return Remote(o.getString("id"), o.optString("name", name), o.optString("createdTime"), o.optString("size").toLongOrNull() ?: data.size.toLong())
    }

    fun download(id: String): ByteArray {
        require(idRx.matches(id))
        val r = http.call("GET", "$API/files/$id?alt=media", null, null)
        if (r.code != 200) fail("baixar a cópia", r)
        return r.body
    }

    fun delete(id: String) {
        require(idRx.matches(id))
        val r = http.call("DELETE", "$API/files/$id", null, null)
        if (r.code !in 200..299 && r.code != 404) fail("apagar a cópia", r)
    }

    companion object {
        const val HOST = "www.googleapis.com"
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        /** Só os arquivos que o próprio Hélio criar (visíveis no seu Drive). */
        const val SCOPE_FILE = "https://www.googleapis.com/auth/drive.file"
        /** Tipos que o Hélio confere e pode mandar ao Drive. */
        val FILE_TYPES = setOf("text/html", "application/xhtml+xml", "application/pdf", "text/plain")
        const val PREFIX = "helio-chats-"
        private const val API = "https://$HOST/drive/v3"
        private const val UPLOAD = "https://$HOST/upload/drive/v3"
        private val idRx = Regex("^[A-Za-z0-9_-]{10,120}$")
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }
}
