package com.coffeelabs.monitor.brain

/**
 * Os fatos de um tema guardado: só frases inteiras que os próprios sites escreveram.
 * Sem IA: o Hélio não escreve frase nova. Ele tira as marcas de referência ("[1]", da Wikipédia),
 * deixa de fora as frases cortadas no meio, tira as repetidas e põe na frente as que falam do tema,
 * com definição ou data.
 * Lógica pura (sem Android nem internet), para dar para testar.
 */
object StudyFacts {
    private val reference = Regex("\\s*\\[\\s*\\d{1,3}\\s*]")
    private val definition = Regex("^.{0,80}?\\b(e|sao) (um|uma|o|a|os|as)\\b|\\b(consiste|refere|significa|define|chama|conhecid[oa])\\b")
    private val dated = Regex("\\b(19|20)\\d{2}\\b")
    private const val MIN = 40
    private const val MENU_MARKS = "|•›»"

    /** Tira as marcas de referência de página e os espaços sobrando. */
    fun clean(text: String): String = text.replace(reference, "").replace(Regex("\\s+"), " ").trim()

    /** Frase inteira: tem tamanho de frase, termina em pontuação, não foi cortada (…) e não é menu. */
    fun whole(text: String): Boolean {
        val t = clean(text)
        return t.length in MIN..DeepLogic.QUOTE_MAX && t.last() in ".!?" && '…' !in t && t.count { it in MENU_MARKS } < 2
    }

    /** Quantas frases inteiras o tema tem, sem repetição. */
    fun count(s: Study): Int = of(s, Int.MAX_VALUE).size

    /** Até [max] frases inteiras do tema, sem repetir; as que mais falam do tema vêm primeiro. Texto já limpo. */
    fun of(s: Study, max: Int): List<StudyQuote> {
        val terms = DeepLogic.terms(s.topic)
        val ranked = s.quotes.filter { whole(it.text) }
            .map { StudyQuote(clean(it.text), it.title, it.site, it.url, it.time) }
            .sortedByDescending { score(it.text, terms) }
        val out = ArrayList<StudyQuote>()
        for (q in ranked) {
            if (out.size >= max) break
            if (out.none { DeepLogic.similar(it.text, q.text) }) out += q
        }
        return out
    }

    private fun score(text: String, terms: List<String>): Double {
        val n = DeepLogic.norm(text)
        val words = n.split(Regex("[^a-z0-9]+")).toSet()
        var s = terms.count { it in words }.coerceAtMost(3).toDouble()
        if (definition.containsMatchIn(n.take(160))) s += 2.0
        if (dated.containsMatchIn(text)) s += 0.5
        return s
    }
}
