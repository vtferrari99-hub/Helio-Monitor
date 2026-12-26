package com.coffeelabs.monitor.web

import org.json.JSONObject
import java.net.URLEncoder

/**
 * As duas únicas consultas à internet da busca do Hélio (sem chave, sem conta, sem dados seus):
 *  - cotações: CoinGecko (vai só o nome da moeda);
 *  - "quem é / o que é": resumo da Wikipédia em português (vai só o termo).
 * Tudo por HTTPS. Se falhar, o Hélio cai nos botões de busca.
 */
object WebClient {

    private fun get(conn: NetGate.Conn, url: String): JSONObject = JSONObject(NetGate.fetch(conn, url, timeoutMs = 7_000))

    /** Preço das moedas pedidas em real, dólar e euro + variação de 24 h em real. id → (campo → valor). */
    fun prices(ids: List<String>): Map<String, Map<String, Double>>? = runCatching {
        val safe = ids.filter { Regex("^[a-z0-9-]{2,30}$").matches(it) }.distinct().take(6)
        if (safe.isEmpty()) return null
        val o = get(NetGate.Conn.COTACAO, "https://api.coingecko.com/api/v3/simple/price?ids=${safe.joinToString(",")}&vs_currencies=brl,usd,eur&include_24hr_change=true")
        safe.mapNotNull { id ->
            val c = o.optJSONObject(id) ?: return@mapNotNull null
            id to c.keys().asSequence().mapNotNull { k -> c.optDouble(k).takeIf { !it.isNaN() }?.let { k to it } }.toMap()
        }.toMap().takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** Resumo da Wikipédia: (título, texto, link) ou null. */
    fun wiki(term: String): Triple<String, String, String>? = runCatching {
        val t = term.trim().take(80)
        if (t.length < 2) return null
        val o = get(NetGate.Conn.WIKIPEDIA, "https://pt.wikipedia.org/api/rest_v1/page/summary/" + URLEncoder.encode(t.replace(' ', '_'), "UTF-8") + "?redirect=true")
        if (o.optString("type") == "disambiguation") return null
        val text = o.optString("extract").trim()
        if (text.length < 30) return null
        val link = o.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page").orEmpty()
            .takeIf { it.startsWith("https://pt.m.wikipedia.org/") || it.startsWith("https://pt.wikipedia.org/") } ?: "https://pt.wikipedia.org/wiki/" + URLEncoder.encode(t.replace(' ', '_'), "UTF-8")
        Triple(o.optString("title", t), text, link)
    }.getOrNull()
}
