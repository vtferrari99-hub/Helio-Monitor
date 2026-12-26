package com.coffeelabs.monitor.data

import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer

/**
 * Câmeras da casa pelo padrão RTSP (vídeo ao vivo direto da câmera para o celular, sem nuvem).
 * Aqui fica a parte sem Android: endereços de vídeo das marcas comuns, a "senha com desafio" (Digest)
 * e como achar a câmera pelo nome que você fala.
 */
object CamLogic {

    data class Cam(val id: String, val name: String, val ip: String, val port: Int, val user: String, val pass: String, val path: String)

    /** Caminhos de vídeo mais comuns (primeiro o fluxo leve, que abre mais rápido). */
    val paths = listOf(
        "/cam/realmonitor?channel=1&subtype=1", // Intelbras, Dahua
        "/Streaming/Channels/102",              // Hikvision
        "/stream2",                             // Tapo
        "/onvif1",                              // Yoosee e genéricas
        "/live/ch00_1",
        "/h264Preview_01_sub",                  // Reolink
        "/12",
        "/stream1",
        "/cam/realmonitor?channel=1&subtype=0",
        "/Streaming/Channels/101",
        "/live/ch00_0",
        "/11",
        "/live",
        "/",
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Endereço para o player (com usuário e senha). Nunca é mostrado nem guardado em texto. */
    fun url(c: Cam): String = "rtsp://${enc(c.user)}:${enc(c.pass)}@${c.ip}:${c.port}${c.path}"

    /** MD5 só porque o login "Digest" das câmeras exige (é o protocolo delas); não é usado para guardar nada. */
    fun md5(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun digest(user: String, pass: String, realm: String, nonce: String, method: String, uri: String): String =
        md5("${md5("$user:$realm:$pass")}:$nonce:${md5("$method:$uri")}")

    /** Monta o cabeçalho de senha a partir do pedido da câmera (Digest ou Basic). */
    fun authHeader(response: String, user: String, pass: String, method: String, uri: String): String? {
        val lines = response.lines().filter { it.startsWith("WWW-Authenticate", ignoreCase = true) }
        val dig = lines.firstOrNull { "digest" in it.lowercase() }
        if (dig != null) {
            val realm = Regex("realm=\"([^\"]*)\"").find(dig)?.groupValues?.get(1) ?: return null
            val nonce = Regex("nonce=\"([^\"]*)\"").find(dig)?.groupValues?.get(1) ?: return null
            return "Authorization: Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"${digest(user, pass, realm, nonce, method, uri)}\""
        }
        if (lines.any { "basic" in it.lowercase() }) {
            return "Authorization: Basic " + java.util.Base64.getEncoder().encodeToString("$user:$pass".toByteArray())
        }
        return null
    }

    fun status(response: String): Int = Regex("^RTSP/\\d\\.\\d (\\d{3})").find(response)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    sealed class Probe {
        class Ok(val path: String) : Probe()
        object BadPassword : Probe()
        class NoVideo(val why: String) : Probe()
    }

    private fun ask(ip: String, port: Int, request: String): String? = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, port), 1500)
            s.soTimeout = 2500
            s.getOutputStream().write(request.toByteArray())
            val buf = ByteArray(4096)
            var n = 0
            val input = s.getInputStream()
            while (n < buf.size) {
                val r = input.read(buf, n, buf.size - n)
                if (r <= 0) break
                n += r
                if (String(buf, 0, n, Charsets.ISO_8859_1).contains("\r\n\r\n")) break
            }
            String(buf, 0, n, Charsets.ISO_8859_1)
        }
    }.getOrNull()

    /**
     * Descobre o endereço de vídeo da câmera. Só fala com endereço da rede de casa.
     * Senha recusada: para na PRIMEIRA recusa (não fica tentando, para a câmera não se bloquear).
     */
    fun probe(ip: String, port: Int, user: String, pass: String): Probe {
        if (!LanLogic.isPrivate(ip)) return Probe.NoVideo("esse endereço não é da rede de casa")
        var answered = false
        for (path in paths) {
            val uri = "rtsp://$ip:$port$path"
            fun req(cseq: Int, auth: String?) = "DESCRIBE $uri RTSP/1.0\r\nCSeq: $cseq\r\nAccept: application/sdp\r\nUser-Agent: Helio\r\n" + (auth?.let { "$it\r\n" } ?: "") + "\r\n"
            val first = ask(ip, port, req(1, null)) ?: if (answered) continue else return Probe.NoVideo("a câmera não respondeu na porta de vídeo ($port)")
            answered = true
            when (status(first)) {
                200 -> return Probe.Ok(path)
                401 -> {
                    val auth = authHeader(first, user, pass, "DESCRIBE", uri) ?: return Probe.NoVideo("a câmera pediu um tipo de senha que eu não conheço")
                    val second = ask(ip, port, req(2, auth)) ?: continue
                    when (status(second)) {
                        200 -> return Probe.Ok(path)
                        401, 403 -> return Probe.BadPassword
                    }
                }
            }
        }
        return Probe.NoVideo("ela respondeu, mas não achei o endereço do vídeo (modelo fora da minha lista)")
    }

    // ---------- achar pelo nome ----------

    fun norm(s: String): String = com.coffeelabs.monitor.util.HelioText.plain(s)
        .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private val filler = setOf(
        "mostrar", "mostra", "mostre", "ver", "veja", "abrir", "abre", "abra", "exibir", "exibe", "exiba", "assistir", "olhar", "olha", "ligar", "liga",
        "a", "o", "as", "os", "da", "de", "do", "na", "no", "camera", "cameras", "cam", "ao", "vivo", "me", "helio", "minha", "meu", "imagem", "video",
        "remover", "remove", "remova", "apagar", "apaga", "apague", "esquecer", "esquece", "esqueca", "excluir", "exclui", "exclua", "numero", "agora", "por", "favor", "quero", "para", "pra",
    )

    /** O que sobrou da frase depois de tirar "mostrar a câmera da…": "garagem", "2", "". */
    fun wanted(q: String): String = norm(q).split(' ').filter { it.isNotBlank() && it !in filler }.joinToString(" ")

    /** Câmera pelo nome falado ("garagem") ou pelo número ("2"). */
    fun find(cams: List<Cam>, want: String): Cam? {
        if (want.isBlank()) return null
        want.toIntOrNull()?.let { return cams.getOrNull(it - 1) }
        val w = want.split(' ')
        return cams.firstOrNull { norm(it.name) == want }
            ?: cams.firstOrNull { c -> val n = norm(c.name); want in n || n in want }
            ?: cams.firstOrNull { c -> val n = norm(c.name).split(' '); w.any { it.length >= 3 && it in n } }
    }

    fun next(cams: List<Cam>, lastId: String?, step: Int): Cam? {
        if (cams.isEmpty()) return null
        val i = cams.indexOfFirst { it.id == lastId }
        return cams[((if (i < 0) (if (step > 0) -1 else 0) else i) + step + cams.size) % cams.size]
    }
}
