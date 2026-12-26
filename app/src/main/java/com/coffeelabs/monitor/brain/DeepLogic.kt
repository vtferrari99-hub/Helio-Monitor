package com.coffeelabs.monitor.brain

import java.net.URLDecoder
import java.text.Normalizer

/** Um resultado de busca. */
data class DeepHit(val title: String, val url: String)

/** Uma página lida: [text] já é só texto (sem código da página). */
data class DeepPage(val title: String, val url: String, val text: String)

/** Um trecho escolhido, com o número da fonte de onde veio. */
data class DeepQuote(val text: String, val source: Int)

data class DeepSource(val n: Int, val title: String, val site: String, val url: String)

/** [tried] = páginas que o Hélio tentou ler; [sources] = as que tinham algo sobre o tema. */
data class DeepReport(val query: String, val quotes: List<DeepQuote>, val sources: List<DeepSource>, val tried: Int, val note: String? = null)

/**
 * Pesquisa profunda sem IA: o Hélio não "entende" as páginas, ele escolhe as frases que mais falam
 * do tema em cada fonte, tira as repetidas e mostra de onde veio cada uma.
 * Lógica pura (sem Android nem internet), para dar para testar.
 * O texto das páginas é tratado só como texto: nada do que está escrito nelas vira comando.
 */
object DeepLogic {
    const val MAX_PAGES = 6
    const val MAX_QUOTES = 7
    const val PER_SOURCE = 2
    /** Frase inteira: acima disso a frase fica de fora (em vez de ser cortada no meio, como antes). */
    const val QUOTE_MAX = 400
    const val MAX_QUERY = 120

    fun norm(s: String): String = com.coffeelabs.monitor.util.HelioText.plain(s)

    private val stop = setOf(
        "a", "o", "as", "os", "um", "uma", "uns", "umas", "de", "do", "da", "dos", "das", "em", "no", "na", "nos", "nas", "por", "para", "pra", "com", "sem", "sobre",
        "e", "ou", "que", "como", "qual", "quais", "quem", "quando", "onde", "porque", "se", "ao", "aos", "the", "of", "and", "in", "on", "for", "to", "is", "what", "how",
        "foi", "sao", "ser", "tem", "mais", "menos", "entre", "ate", "seu", "sua", "meu", "minha", "isso", "esse", "essa", "este", "esta",
    )

    /** Palavras do tema que contam (sem "de", "o", "sobre"...). */
    fun terms(query: String): List<String> = norm(query).split(Regex("[^a-z0-9]+")).filter { it.length >= 2 && it !in stop }.distinct()

    // ---------- endereços ----------

    /** Só o site ("pt.wikipedia.org"), sem "www.". */
    fun site(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').lowercase().removePrefix("www.")

    private val badEnd = Regex("(?i)\\.(pdf|zip|rar|7z|exe|apk|dmg|msi|iso|mp3|mp4|avi|mov|mkv|jpg|jpeg|png|gif|webp|svg|doc|docx|xls|xlsx|ppt|pptx)(?:[?#].*)?$")

    /**
     * Endereço que o Hélio aceita abrir numa pesquisa: só HTTPS, site com nome (nada de número de IP),
     * nada de rede interna, sem usuário/senha, porta padrão e só página (não baixa arquivo).
     */
    fun safeUrl(url: String, files: Boolean = false): Boolean {
        if (!url.startsWith("https://") || url.length > 600 || url.any { it.isWhitespace() || it < ' ' }) return false
        val auth = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in auth || ':' in auth || '[' in auth) return false
        val host = auth.lowercase()
        if (!Regex("^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?$").matches(host) || '.' !in host || ".." in host) return false
        if (Regex("^[0-9.]+$").matches(host) || Regex("^0x[0-9a-f]+", RegexOption.IGNORE_CASE).containsMatchIn(host)) return false
        val tld = host.substringAfterLast('.')
        if (tld.any { it.isDigit() } || tld in setOf("local", "lan", "internal", "localhost", "home", "corp", "intranet", "test", "invalid", "onion")) return false
        if (host == "localhost" || host.endsWith(".localhost")) return false
        // [files] = download de arquivo pedido por você (APK para análise): a extensão deixa de ser barreira, o resto das regras vale igual
        return files || !badEnd.containsMatchIn(url.substringBefore('?').substringBefore('#'))
    }

    /** O endereço numérico de um site é público? (false = rede de casa, o próprio celular, rede interna de operadora...) */
    fun publicAddress(a: ByteArray): Boolean {
        val b = a.map { it.toInt() and 0xff }
        if (b.size == 4) return when {
            b[0] == 0 || b[0] == 10 || b[0] == 127 || b[0] >= 224 -> false
            b[0] == 100 && b[1] in 64..127 -> false
            b[0] == 169 && b[1] == 254 -> false
            b[0] == 172 && b[1] in 16..31 -> false
            b[0] == 192 && b[1] == 168 -> false
            b[0] == 192 && b[1] == 0 && b[2] == 0 -> false
            b[0] == 198 && b[1] in 18..19 -> false
            else -> true
        }
        if (b.size == 16) {
            if (b.all { it == 0 } || (b.take(15).all { it == 0 } && b[15] == 1)) return false          // :: e ::1
            if (b[0] and 0xfe == 0xfc) return false                                                     // fc00::/7
            if (b[0] == 0xfe && (b[1] and 0xc0) == 0x80) return false                                    // fe80::/10
            if (b[0] == 0xff) return false                                                               // multicast
            if (b.take(10).all { it == 0 } && b[10] == 0xff && b[11] == 0xff) return publicAddress(a.copyOfRange(12, 16)) // ::ffff:IPv4
            if (b[0] == 0x00 && b[1] == 0x64 && b[2] == 0xff && b[3] == 0x9b) return publicAddress(a.copyOfRange(12, 16)) // 64:ff9b::IPv4
            return true
        }
        return false
    }

    // ---------- resultados da busca ----------

    private val linkRx = Regex("(?is)<a\\b([^>]*)>(.*?)</a>")
    private val hrefRx = Regex("(?i)\\bhref\\s*=\\s*[\"']([^\"']+)[\"']")

    /** Lê a página de resultados do DuckDuckGo (versão sem JavaScript): título e endereço de cada resultado. */
    fun parseResults(html: String, max: Int = 10): List<DeepHit> {
        val out = ArrayList<DeepHit>()
        for (m in linkRx.findAll(html)) {
            val attrs = m.groupValues[1]
            if (!Regex("(?i)class\\s*=\\s*[\"'][^\"']*\\bresult__a\\b").containsMatchIn(attrs)) continue
            var href = entities(hrefRx.find(attrs)?.groupValues?.get(1) ?: continue)
            // o DuckDuckGo embrulha o endereço: //duckduckgo.com/l/?uddg=<endereço>&rut=...
            Regex("[?&]uddg=([^&]+)").find(href)?.let { href = runCatching { URLDecoder.decode(it.groupValues[1], "UTF-8") }.getOrDefault("") }
            if (href.startsWith("//")) href = "https:$href"
            val title = plain(m.groupValues[2]).take(140)
            if (title.isBlank() || !safeUrl(href) || site(href).endsWith("duckduckgo.com")) continue
            if (out.none { it.url == href || site(it.url) == site(href) }) out += DeepHit(title, href) // um resultado por site: fontes diferentes
            if (out.size >= max) break
        }
        return out
    }

    // ---------- página → texto ----------

    private val entity = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—", "hellip" to "…",
        "aacute" to "á", "eacute" to "é", "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "atilde" to "ã", "otilde" to "õ", "acirc" to "â", "ecirc" to "ê", "ocirc" to "ô",
        "agrave" to "à", "ccedil" to "ç", "Aacute" to "Á", "Eacute" to "É", "Iacute" to "Í", "Oacute" to "Ó", "Uacute" to "Ú", "Atilde" to "Ã", "Otilde" to "Õ", "Ccedil" to "Ç",
        "ordm" to "º", "ordf" to "ª", "laquo" to "«", "raquo" to "»", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "deg" to "°")

    fun entities(s: String): String = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[A-Za-z]{2,8});").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.takeIf { it in 32..0x10FFFF }?.let { String(Character.toChars(it)) } ?: " "
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.takeIf { it in 32..0x10FFFF }?.let { String(Character.toChars(it)) } ?: " "
            else -> entity[e] ?: m.value
        }
    }

    private fun plain(html: String) = entities(html.replace(Regex("(?s)<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()

    private val dropBlocks = Regex("(?is)<(script|style|noscript|svg|nav|header|footer|aside|form|iframe|template|button|select|figure|menu)\\b.*?</\\1\\s*>")
    private val blockTag = Regex("(?i)</?(p|div|li|ul|ol|h[1-6]|br|tr|td|th|table|section|article|blockquote|main|dd|dt|pre)\\b[^>]*>")

    /** Título da página (do <title>). */
    fun pageTitle(html: String): String = plain(Regex("(?is)<title\\b[^>]*>(.*?)</title>").find(html.take(60_000))?.groupValues?.get(1).orEmpty()).take(140)

    /** Tira todo o código da página e devolve só o texto, um parágrafo por linha. Menus, rodapés e scripts ficam de fora. */
    fun pageText(html: String): String {
        var h = html.replace(Regex("(?s)<!--.*?-->"), " ")
        h = dropBlocks.replace(h, "\n")
        h = h.replace(Regex("(?is)<(script|style)\\b.*$"), " ") // bloco que não fechou: corta o resto
        h = blockTag.replace(h, "\n")
        h = h.replace(Regex("(?s)<[^>]*>"), " ")
        return entities(h).lines().map { it.replace(Regex("[\\s\\u00a0]+"), " ").trim() }.filter { it.length >= 40 }.joinToString("\n")
    }

    // ---------- escolha dos trechos ----------

    private fun sentences(text: String): List<String> =
        text.lines().flatMap { line -> line.split(Regex("(?<=[.!?…])\\s+(?=[\\p{Lu}\"“(\\d])")) }.map { it.trim() }

    private val junk = Regex("(?i)(cookie|javascript|inscreva-se|assine|newsletter|todos os direitos|all rights reserved|clique aqui|click here|fa[cç]a login|sign in|compartilh|pol[ií]tica de privacidade|privacy policy|aceitar|publicidade|an[uú]ncio|leia (mais|tamb[eé]m)|saiba mais|©)")

    private fun score(sentence: String, terms: List<String>, position: Int): Double {
        val n = norm(sentence)
        val words = n.split(Regex("[^a-z0-9]+")).toSet()
        val hit = terms.count { t -> t in words || (t.length >= 5 && words.any { it.startsWith(t.take(t.length - 1)) }) }
        if (hit == 0) return 0.0
        var s = hit.toDouble() / terms.size * 10
        if (terms.size > 1 && hit == terms.size) s += 3                                  // fala do tema inteiro
        if (Regex("\\d").containsMatchIn(sentence)) s += 0.8                              // tem dado concreto (ano, número)
        if (Regex("\\b(e|sao|foi|significa|consiste|refere|chama|define|conhecid[oa])\\b").containsMatchIn(n)) s += 0.7 // parece explicação
        s += (2.0 - position * 0.08).coerceAtLeast(0.0)                                   // o começo da página costuma resumir
        if (sentence.length < 70) s -= 1.5
        if (sentence.count { it == '|' || it == '•' || it == '›' || it == '»' } >= 2) s -= 4 // parece menu
        return s
    }

    fun similar(a: String, b: String): Boolean {
        val x = norm(a).split(Regex("[^a-z0-9]+")).filter { it.length > 3 }.toSet()
        val y = norm(b).split(Regex("[^a-z0-9]+")).filter { it.length > 3 }.toSet()
        if (x.isEmpty() || y.isEmpty()) return false
        return x.intersect(y).size.toDouble() / minOf(x.size, y.size) >= 0.7
    }

    private fun clip(s: String): String = if (s.length <= QUOTE_MAX) s else s.take(QUOTE_MAX).substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"

    /**
     * Monta o relatório: até [PER_SOURCE] trechos por fonte (para nenhuma dominar), sem repetição entre fontes,
     * os melhores primeiro. Fonte que não fala do tema fica de fora.
     */
    fun report(query: String, pages: List<DeepPage>, note: String? = null): DeepReport {
        val tm = terms(query)
        if (tm.isEmpty()) return DeepReport(query, emptyList(), emptyList(), pages.size, note)
        data class Cand(val text: String, val page: Int, val score: Double)
        val perPage = pages.mapIndexed { pi, p ->
            sentences(p.text).asSequence().filter { it.length in 50..QUOTE_MAX && !junk.containsMatchIn(it) }.take(400)
                .mapIndexed { i, s -> Cand(s, pi, score(s, tm, i)) }.filter { it.score >= 6.0 }.sortedByDescending { it.score }.toList()
        }
        // rodízio: o melhor de cada fonte, depois o segundo de cada, tirando o que repete
        val picked = ArrayList<Cand>()
        for (round in 0 until PER_SOURCE) {
            val row = perPage.mapNotNull { list -> list.firstOrNull { c -> picked.none { similar(it.text, c.text) } && picked.count { it.page == c.page } == round } }
            for (c in row.sortedByDescending { it.score }) if (picked.none { similar(it.text, c.text) } && picked.size < MAX_QUOTES) picked += c
        }
        val used = picked.map { it.page }.distinct().sorted() // fontes na ordem em que a busca trouxe
        val sources = used.mapIndexed { i, pi -> DeepSource(i + 1, pages[pi].title.ifBlank { site(pages[pi].url) }, site(pages[pi].url), pages[pi].url) }
        val quotes = picked.sortedWith(compareBy({ it.page.let(used::indexOf) }, { -it.score })).map { DeepQuote(clip(it.text), used.indexOf(it.page) + 1) }
        return DeepReport(query, quotes, sources, pages.size, note)
    }
}
