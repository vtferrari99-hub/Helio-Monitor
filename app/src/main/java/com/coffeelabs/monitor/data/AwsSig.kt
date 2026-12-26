package com.coffeelabs.monitor.data

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Assinatura de pedido da AWS (Signature Version 4), usada para conferir pedidos assinados (1.34.0).
 * A chave secreta nunca vai no pedido: só a assinatura feita com ela. Lógica pura (sem Android).
 */
object AwsSig {

    private fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hmac(key: ByteArray, data: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data.toByteArray(Charsets.UTF_8))
    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    /** Codificação da AWS (RFC 3986): só letras, números e -_.~ ficam como estão. */
    fun enc(s: String): String = buildString {
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            if ((c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) || (c in '0'.code..'9'.code) || c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code) append(c.toChar())
            else append('%').append("%02X".format(c))
        }
    }

    /** Corpo de formulário (a ordem não importa para a assinatura: ela vai pelo SHA-256 do corpo). */
    fun form(params: List<Pair<String, String>>): String = params.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }

    /**
     * Cabeçalhos assinados para um pedido. [headers] = os que vão no pedido além de host e x-amz-date
     * (ex.: content-type). [amzDate] = "20261202T221500Z". Devolve todos os cabeçalhos a pôr, com o Authorization.
     */
    fun sign(
        method: String, host: String, path: String, query: String, headers: Map<String, String>, payload: ByteArray,
        accessKey: String, secret: String, region: String, service: String, amzDate: String,
    ): Map<String, String> {
        val date = amzDate.take(8)
        val all = (headers.mapKeys { it.key.lowercase() } + mapOf("host" to host, "x-amz-date" to amzDate)).toSortedMap()
        val canonHeaders = all.entries.joinToString("") { (k, v) -> "$k:${v.trim().replace(Regex("\\s+"), " ")}\n" }
        val signed = all.keys.joinToString(";")
        val canonQuery = if (query.isBlank()) "" else query.split('&').map { it.substringBefore('=') to it.substringAfter('=', "") }
            .sortedWith(compareBy({ it.first }, { it.second })).joinToString("&") { "${it.first}=${it.second}" }
        val canonical = listOf(method, path.ifBlank { "/" }, canonQuery, canonHeaders, signed, hex(sha256(payload))).joinToString("\n")
        val scope = "$date/$region/$service/aws4_request"
        val toSign = listOf("AWS4-HMAC-SHA256", amzDate, scope, hex(sha256(canonical.toByteArray(Charsets.UTF_8)))).joinToString("\n")
        val kDate = hmac("AWS4$secret".toByteArray(Charsets.UTF_8), date)
        val kSigning = hmac(hmac(hmac(kDate, region), service), "aws4_request")
        val signature = hex(hmac(kSigning, toSign))
        return all.filterKeys { it != "host" } + ("Authorization" to "AWS4-HMAC-SHA256 Credential=$accessKey/$scope, SignedHeaders=$signed, Signature=$signature")
    }
}
