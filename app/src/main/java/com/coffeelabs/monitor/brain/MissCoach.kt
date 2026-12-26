package com.coffeelabs.monitor.brain

import org.json.JSONArray
import org.json.JSONObject

/**
 * Aprender com o que não entendeu: o Hélio conta quantas vezes a MESMA frase ficou sem resposta.
 * Na terceira, em vez de só dizer "não entendi", ele toma a iniciativa: pergunta o que você queria
 * (com um palpite, se tiver) e a sua resposta vira uma correção, pelo mesmo caminho do "não era isso".
 * Lógica pura (sem Android), para dar para testar. Nada aqui sai do celular.
 */
data class MissCoach(val items: List<Item> = emptyList()) {

    /** [asked] = o Hélio já perguntou sobre esta frase (não pergunta de novo a cada erro). */
    data class Item(val key: String, val phrase: String, val count: Int, val last: Long, val asked: Boolean = false)

    /** Mais uma vez sem resposta. Frase com número, "@", muito curta ou muito longa não entra (pode ser dado pessoal ou código). */
    fun missed(phrase: String, now: Long): MissCoach {
        val p = phrase.trim()
        val k = key(p)
        if (p.length !in 3..80 || k.length < 3 || p.any { it.isDigit() } || '@' in p || "http" in p.lowercase()) return this
        val live = items.filter { now - it.last <= KEEP_MS }
        val old = live.firstOrNull { it.key == k }
        val next = if (old == null) listOf(Item(k, p, 1, now)) + live else listOf(old.copy(count = old.count + 1, last = now, phrase = p)) + live.filter { it.key != k }
        return copy(items = next.take(MAX_ITEMS))
    }

    /** Chegou a hora de perguntar sobre esta frase? (3 vezes sem resposta e ainda não perguntei) */
    fun shouldAsk(phrase: String): Boolean = items.firstOrNull { it.key == key(phrase) }?.let { it.count >= ASK_AT && !it.asked } ?: false

    fun count(phrase: String): Int = items.firstOrNull { it.key == key(phrase) }?.count ?: 0

    fun asked(phrase: String): MissCoach = copy(items = items.map { if (it.key == key(phrase)) it.copy(asked = true) else it })

    /** Você ensinou (ou a frase passou a ser entendida): sai da lista. */
    fun solved(phrase: String): MissCoach = if (items.none { it.key == key(phrase) }) this else copy(items = items.filter { it.key != key(phrase) })

    /** As que mais se repetem e ainda estão sem resposta. */
    fun top(n: Int = 5): List<Item> = items.filter { it.count >= 2 }.sortedByDescending { it.count }.take(n)

    fun toJson(): String = JSONArray().apply {
        items.forEach { put(JSONObject().put("k", it.key).put("p", it.phrase).put("n", it.count).put("t", it.last).put("a", it.asked)) }
    }.toString()

    companion object {
        const val ASK_AT = 3
        const val MAX_ITEMS = 60
        const val KEEP_MS = 30 * 24 * 3600_000L
        const val GUESS_MIN = 0.5

        fun key(s: String): String = DeepLogic.norm(s).replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()

        fun fromJson(s: String): MissCoach = runCatching {
            val a = JSONArray(s)
            MissCoach((0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Item(it.optString("k"), it.optString("p"), it.optInt("n"), it.optLong("t"), it.optBoolean("a")) } }.filter { it.key.isNotEmpty() })
        }.getOrDefault(MissCoach())

        private val filler = setOf("o", "a", "os", "as", "um", "uma", "de", "do", "da", "no", "na", "em", "pra", "para", "meu", "minha", "me", "ai", "la", "que", "e", "helio", "por", "favor")
        private fun words(s: String) = key(s).split(' ').filter { it.length >= 2 && it !in filler }
        private fun grams(s: String) = key(s).replace(" ", "").let { t -> if (t.length < 3) setOf(t) else (0..t.length - 3).map { t.substring(it, it + 3) }.toSet() }

        /** Quão parecidas são duas frases (0 a 1): palavras em comum (com tolerância a final diferente) e pedaços de letras. */
        fun similarity(a: String, b: String): Double {
            val wa = words(a); val wb = words(b)
            if (wa.isEmpty() || wb.isEmpty()) return 0.0
            fun same(x: String, y: String) = x == y || (x.length >= 4 && y.length >= 4 && x.take(4) == y.take(4))
            val hit = wa.count { x -> wb.any { same(x, it) } }
            val word = hit.toDouble() / maxOf(wa.size, wb.size)
            val ga = grams(a); val gb = grams(b)
            val gram = ga.intersect(gb).size.toDouble() / (ga.size + gb.size - ga.intersect(gb).size).coerceAtLeast(1)
            return maxOf(word, gram)
        }

        /** Palpites: os comandos conhecidos mais parecidos com a frase (só os que passam de [GUESS_MIN]). */
        fun guess(phrase: String, known: List<String>, max: Int = 2): List<String> =
            known.distinctBy { key(it) }.filter { key(it) != key(phrase) }.map { it to similarity(phrase, it) }.filter { it.second >= GUESS_MIN }.sortedByDescending { it.second }.take(max).map { it.first }
    }
}
