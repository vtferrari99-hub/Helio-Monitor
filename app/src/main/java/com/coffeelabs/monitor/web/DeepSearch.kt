package com.coffeelabs.monitor.web

import com.coffeelabs.monitor.brain.DeepHit
import com.coffeelabs.monitor.brain.DeepLogic
import com.coffeelabs.monitor.brain.DeepPage
import com.coffeelabs.monitor.brain.DeepReport
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Pesquisa profunda: busca o tema, lê várias páginas e entrega só o texto para o [DeepLogic] montar o relatório.
 * Tudo passa pelo portão ([NetGate], conector PESQUISA):
 *  - o tema vai só para o DuckDuckGo (busca sem conta e sem rastreio) e a Wikipédia em português;
 *  - as páginas dos resultados são só baixadas como texto: nenhum script delas roda, nada é instalado,
 *    nenhum cookie é guardado e nada seu é enviado a elas;
 *  - cada página tem limite de tamanho e de tempo; arquivo (PDF, APK...) não é baixado.
 */
object DeepSearch {
    private val C = NetGate.Conn.PESQUISA
    private const val PAGE_MS = 7_000
    private const val TOTAL_MS = 20_000L

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Roda a pesquisa inteira. Nunca lança erro: sem internet ou bloqueado, devolve o relatório vazio com o motivo em [DeepReport.note]. */
    fun run(query: String): DeepReport {
        val q = query.trim().replace(Regex("\\s+"), " ").take(DeepLogic.MAX_QUERY)
        var blocked: String? = null
        val pool = Executors.newFixedThreadPool(4)
        try {
            val hitsJob = pool.submit(Callable { runCatching { search(q) }.onFailure { if (it is NetGate.Blocked) blocked = it.message }.getOrDefault(emptyList()) })
            val wikiJob = pool.submit(Callable { runCatching { wiki(q) }.onFailure { if (it is NetGate.Blocked) blocked = it.message }.getOrDefault(emptyList()) })
            val wiki = runCatching { wikiJob.get(12, TimeUnit.SECONDS) }.getOrDefault(emptyList())
            val hits = runCatching { hitsJob.get(12, TimeUnit.SECONDS) }.getOrDefault(emptyList())
                .filter { !DeepLogic.site(it.url).endsWith("wikipedia.org") } // a Wikipédia já veio pelo caminho próprio
                .take((DeepLogic.MAX_PAGES - wiki.size).coerceAtLeast(0))
            val jobs = hits.map { h -> Callable { runCatching { page(h) }.getOrNull() } }
            val read = if (jobs.isEmpty()) emptyList() else
                pool.invokeAll(jobs, TOTAL_MS - 6_000, TimeUnit.MILLISECONDS).mapNotNull { f -> runCatching { if (f.isCancelled) null else f.get() }.getOrNull() }
            val pages = wiki + read
            val note = when {
                pages.isEmpty() && blocked != null -> blocked
                pages.isEmpty() -> "Não consegui ler nenhuma página agora. Confira a internet e tente de novo."
                hits.isEmpty() -> "A busca aberta não respondeu desta vez: usei só a Wikipédia."
                else -> null
            }
            return DeepLogic.report(q, pages, note).copy(tried = wiki.size + hits.size)
        } catch (e: Exception) {
            return DeepReport(q, emptyList(), emptyList(), 0, "Não consegui pesquisar agora. Tente de novo em instantes.")
        } finally {
            pool.shutdownNow()
        }
    }

    /** Resultados da busca (DuckDuckGo, versão sem JavaScript). */
    private fun search(q: String): List<DeepHit> =
        DeepLogic.parseResults(NetGate.fetch(C, "https://html.duckduckgo.com/html/?q=${enc(q)}&kl=br-pt", accept = "text/html", timeoutMs = PAGE_MS), max = 10)

    /** Até 2 artigos da Wikipédia em português sobre o tema, já como texto puro. */
    private fun wiki(q: String): List<DeepPage> {
        val found = JSONObject(NetGate.fetch(C, "https://pt.wikipedia.org/w/api.php?action=query&list=search&srsearch=${enc(q)}&srlimit=2&format=json&utf8=1", timeoutMs = PAGE_MS))
            .optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
        val titles = (0 until found.length()).mapNotNull { found.optJSONObject(it)?.optString("title")?.takeIf { t -> t.isNotBlank() } }
        return titles.mapNotNull { t ->
            runCatching {
                val pages = JSONObject(NetGate.fetch(C, "https://pt.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exsectionformat=plain&redirects=1&format=json&utf8=1&titles=${enc(t)}", timeoutMs = PAGE_MS))
                    .optJSONObject("query")?.optJSONObject("pages") ?: return@runCatching null
                val text = pages.keys().asSequence().mapNotNull { pages.optJSONObject(it)?.optString("extract") }.firstOrNull { it.isNotBlank() } ?: return@runCatching null
                DeepPage("$t – Wikipédia", "https://pt.wikipedia.org/wiki/" + enc(t.replace(' ', '_')), text.lines().filter { it.trim().length >= 40 }.joinToString("\n").take(60_000))
            }.getOrNull()
        }
    }

    /** Baixa uma página de resultado e devolve só o texto dela. null = não era página de texto, estava fora das regras ou falhou. */
    private fun page(h: DeepHit): DeepPage? {
        var u = h.url
        repeat(4) {
            val conn = NetGate.open(C, u, null, "text/html,application/xhtml+xml", PAGE_MS, PAGE_MS)
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    u = URL(URL(u), loc).toString() // o próximo endereço passa de novo pelo portão
                    return@repeat
                }
                if (code != 200) return null
                val type = conn.contentType.orEmpty().lowercase()
                if (type.isNotEmpty() && !type.startsWith("text/html") && !type.startsWith("application/xhtml")) return null
                val bytes = NetGate.readBytes(C, conn)
                val html = String(bytes, charset(type, bytes))
                val text = DeepLogic.pageText(html).take(60_000)
                if (text.length < 200) return null
                return DeepPage(DeepLogic.pageTitle(html).ifBlank { h.title }, u, text)
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    /** Codificação da página: a que o site informou, ou a escrita no começo da página; se nada disso, UTF-8. */
    private fun charset(contentType: String, bytes: ByteArray): Charset {
        val name = Regex("charset=\\s*\"?([A-Za-z0-9_.:-]+)").find(contentType)?.groupValues?.get(1)
            ?: Regex("(?i)<meta[^>]+charset\\s*=\\s*[\"']?([A-Za-z0-9_.:-]+)").find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
        return runCatching { Charset.forName(name ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
    }
}
