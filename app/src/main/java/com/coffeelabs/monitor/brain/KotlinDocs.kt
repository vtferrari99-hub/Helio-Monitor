package com.coffeelabs.monitor.brain

import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Uma seção do manual oficial do Kotlin (página › título), com o primeiro exemplo de código. */
data class DocSection(
    val id: Int,
    val url: String,
    val page: String,
    val heading: String,
    val text: String,
    val code: String,
) {
    /** "Collections › List", ou só "Classes" quando é a abertura da página. */
    val label: String get() = if (heading == page) page else "$page › $heading"
    val isTour: Boolean get() = "/kotlin-tour-" in url
}

/**
 * Manual do Kotlin que o Hélio consulta SEM internet.
 * O arquivo (assets/helio/kotlin-docs.bin) é gerado por tools/gerar-docs-kotlin.main.kts
 * a partir da documentação oficial. Aqui só tem leitura e busca: nada de Android,
 * para o teste automático conseguir conferir a busca com o manual de verdade.
 */
object KotlinDocs {
    const val ASSET = "helio/kotlin-docs.bin"
    private const val RS = '\u001e'
    private const val US = '\u001f'

    /** Lê o arquivo compactado. Arquivo estragado ou vazio → lista vazia (o Hélio avisa em vez de travar). */
    fun read(input: InputStream): List<DocSection> = try {
        parse(GZIPInputStream(input).bufferedReader(Charsets.UTF_8).use { it.readText() })
    } catch (e: Exception) {
        emptyList()
    }

    fun parse(raw: String): List<DocSection> {
        if (!raw.startsWith("#ZEUSDOCS 1")) return emptyList()
        val out = ArrayList<DocSection>()
        raw.split("$RS\n").drop(1).forEach { block ->
            val head = block.substringBefore('\n').split('\t')
            if (head.size < 3 || !head[0].startsWith("https://kotlinlang.org/")) return@forEach
            val rest = block.substringAfter('\n', "")
            val text = rest.substringBefore("$US\n").trim()
            val code = if ("$US\n" in rest) rest.substringAfter("$US\n").trimEnd() else ""
            out += DocSection(out.size, head[0], head[1], head[2], text, code)
        }
        return out
    }

    /** Data e origem do manual (primeira linha do arquivo), ex.: "2026-11-20". */
    fun dateOf(raw: String): String = raw.substringBefore('\n').split(' ').getOrElse(2) { "" }

    private fun count(hay: String, needle: String, cap: Int): Int {
        var n = 0
        var i = hay.indexOf(needle, 0, ignoreCase = true)
        while (i >= 0 && n < cap) {
            n++
            i = hay.indexOf(needle, i + needle.length, ignoreCase = true)
        }
        return n
    }

    /** "exceptions" → "exception", "classes" → "class", "properties" → "propert": acha singular e plural. */
    fun stem(t: String): String = when {
        t.length <= 4 -> t
        t.endsWith("ies") -> t.dropLast(3)
        t.endsWith("sses") -> t.dropLast(2)
        t.endsWith("s") && !t.endsWith("ss") -> t.dropLast(1)
        else -> t
    }

    private fun starts(p: String) = Regex("(?<![a-z0-9-])" + Regex.escape(p), RegexOption.IGNORE_CASE)

    private fun same(a: String, b: String): Boolean {
        val x = a.lowercase().trim()
        return x == b || x == b + "s" || x + "s" == b || x == b + "es"
    }

    /** Pontos de UM termo numa seção (título da seção vale mais que título da página, que vale mais que o texto). */
    private fun points(s: DocSection, t: String): Double {
        val st = stem(t)
        val rx = starts(st)
        var pts = 0.0
        if (rx.containsMatchIn(s.heading)) pts += 12
        if (same(s.heading, t)) pts += 8
        if (rx.containsMatchIn(s.page)) pts += 7
        if (same(s.page, t)) pts += 3
        pts += count(s.text, st, 5)
        pts += count(s.code, st, 3) * 0.5
        return pts
    }

    /** Termo composto que não apareceu inteiro: vale cada palavra, com peso menor. */
    private fun partial(s: DocSection, t: String): Double {
        if (' ' !in t) return 0.0
        var part = 0.0
        t.split(' ').filter { it.length >= 3 }.forEach { w ->
            val r = starts(stem(w))
            if (r.containsMatchIn(s.heading)) part += 5
            if (r.containsMatchIn(s.page)) part += 3
            part += count(s.text, stem(w), 3) * 0.5
        }
        return part
    }

    /**
     * Nota de uma seção para os termos pedidos (em inglês, minúsculos). 0 = não fala disso.
     * [weights] = peso de cada termo (termo raro no manual pesa mais que termo comum).
     */
    fun score(s: DocSection, terms: List<String>, weights: List<Double> = terms.map { 1.0 }): Double {
        if (terms.isEmpty()) return 0.0
        var total = 0.0
        var matched = 0.0
        terms.forEachIndexed { i, t ->
            val w = weights[i]
            var pts = points(s, t)
            if (pts > 0) matched += w
            else {
                pts = partial(s, t)
                if (pts > 0) matched += w * 0.5
            }
            total += pts * w
        }
        if (matched == 0.0) return 0.0
        total *= 0.4 + 0.6 * matched / weights.sum()
        // quem está aprendendo começa melhor pelo tour; seção com exemplo e com conteúdo vale mais
        if (s.isTour) total += 3
        if (s.code.isNotBlank()) total += 2
        total += minOf(s.text.length, 1500) / 500.0
        if (s.text.length < 60 && s.code.isBlank()) total -= 6
        return total
    }

    /** As seções que melhor respondem aos termos (nota mínima: precisa falar do assunto de verdade). */
    fun search(all: List<DocSection>, terms: List<String>, limit: Int = 3, min: Double = 10.0): List<DocSection> {
        val ts = terms.map { it.lowercase().trim() }.filter { it.isNotBlank() }.distinct()
        if (ts.isEmpty() || all.isEmpty()) return emptyList()
        // em "ordenar uma lista", "ordenar" é raro no manual e "lista" aparece em todo lugar: o raro decide
        // palavra que não existe em lugar nenhum do manual (sobra em português, erro de digitação) não conta
        val found = ts.map { t -> t to all.count { points(it, t) > 0 || partial(it, t) > 0 } }.filter { it.second > 0 }
        if (found.isEmpty()) return emptyList()
        val use = found.map { it.first }
        val idf = found.map { kotlin.math.ln(1.0 + all.size.toDouble() / (1 + it.second)) }
        val top = idf.max()
        val weights = idf.map { 0.35 + 0.65 * it / top }
        return all.asSequence().map { it to score(it, use, weights) }.filter { it.second >= min }
            .sortedWith(compareByDescending<Pair<DocSection, Double>> { it.second }.thenBy { it.first.id })
            .map { it.first }.distinctBy { it.label }.take(limit).toList()
    }

    /** Começo da seção, cortado em fim de frase, para caber num balão. */
    fun excerpt(text: String, max: Int = 520): String {
        val paras = text.split(Regex("\n\\s*\n")).map { it.replace(Regex("\\s*\n\\s*"), " ").trim() }
            .filter { it.isNotBlank() && !it.startsWith("|") }
        val sb = StringBuilder()
        for (p in paras) {
            if (sb.isNotEmpty() && sb.length + p.length > max) break
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(p)
            if (sb.length >= max * 2 / 3) break
        }
        if (sb.length <= max) return sb.toString()
        val cut = sb.substring(0, max)
        val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf(".\n"), cut.lastIndexOf(": "))
        return if (end > max / 3) cut.substring(0, end + 1) else cut.substringBeforeLast(' ') + "…"
    }
}
