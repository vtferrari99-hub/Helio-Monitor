package com.coffeelabs.monitor.brain

import org.json.JSONArray
import org.json.JSONObject

/** Uma correção: quando você disser [said], o Hélio entende como [meant]. */
data class Fix(val said: String, val meant: String, val time: Long)

/**
 * O que o Hélio aprendeu com os erros dele ("não era isso"). Fica só no celular.
 * Guarda a frase como você disse (normalizada para comparar) e o que você queria dizer.
 * Lógica pura (sem Android). Também é a base para um treino futuro do modelo no celular.
 */
data class PhraseFix(val fixes: List<Fix> = emptyList()) {

    /** A frase tem uma correção? Segue até 3 passos (A→B→C) e nunca volta para o começo. */
    fun resolve(question: String, blocked: (String) -> Boolean = { false }): String? {
        var key = ChatBook.norm(question)
        if (key.isEmpty() || blocked(key)) return null
        val seen = HashSet<String>()
        var out: String? = null
        repeat(3) {
            if (!seen.add(key)) return out
            val f = fixes.lastOrNull { it.said == key } ?: return out
            out = f.meant
            key = ChatBook.norm(f.meant)
        }
        return out
    }

    /**
     * Guarda uma correção. Devolve o livro novo ou o motivo de não guardar.
     * 1.14.2: [blocked] diz quais frases nunca viram correção ("sim", "não", "ok", "feito"…): elas respondem à última
     * pergunta do Hélio. Uma correção "sim" → outra coisa fazia todo "sim" ir para o lugar errado.
     */
    fun add(said: String, meant: String, now: Long, blocked: (String) -> Boolean = { false }): Pair<PhraseFix?, String?> {
        val k = ChatBook.norm(said)
        val m = meant.replace(Regex("\\s+"), " ").trim()
        if (k.isEmpty() || m.isEmpty()) return null to "Não entendi a correção."
        if (blocked(k)) return null to BLOCKED_TEXT
        if (k == ChatBook.norm(m)) return null to "É a mesma frase, então não há o que corrigir."
        if (said.length > MAX_LEN || m.length > MAX_LEN) return null to "A frase é longa demais para virar correção (até $MAX_LEN letras)."
        if (unsafe(said) || unsafe(m)) return null to "Essa frase tem link, número longo ou algo que parece senha, então não guardo como correção."
        val kept = fixes.filter { it.said != k } + Fix(k, m, now)
        return PhraseFix(kept.takeLast(MAX_FIXES)) to null
    }

    fun remove(n: Int): PhraseFix? = fixes.getOrNull(n - 1)?.let { f -> PhraseFix(fixes - f) }

    fun toJson(): String {
        val a = JSONArray()
        fixes.forEach { a.put(JSONObject().put("s", it.said).put("m", it.meant).put("t", it.time)) }
        return JSONObject().put("v", 1).put("fixes", a).toString()
    }

    companion object {
        const val MAX_FIXES = 200
        const val MAX_LEN = 120
        const val BLOCKED_TEXT = "Não guardo correção para respostas curtas como \"sim\", \"não\", \"ok\" ou \"feito\": elas respondem à última pergunta do Hélio."

        private val secret = Regex("(?i)(https?://|www\\.|ghp_|gho_|github_pat_|\\b[\\w.-]+\\.(?:com|br|net|org|io)\\b|(?:\\d[ .-]?){6,})")
        fun unsafe(s: String) = secret.containsMatchIn(s)

        /** "deixa pra lá", "cancelar", "nada": desiste da correção. */
        fun isCancel(s: String) = ChatBook.norm(s) in setOf("deixa", "deixa pra la", "deixa para la", "cancelar", "cancela", "nada", "esquece", "esqueca", "nao", "tanto faz", "deixa quieto", "cancelar correcao")

        fun fromJson(text: String): PhraseFix = runCatching {
            val a = JSONObject(text).getJSONArray("fixes")
            PhraseFix(
                (0 until a.length()).map { a.getJSONObject(it) }
                    .map { Fix(ChatBook.norm(it.getString("s")).take(MAX_LEN), it.getString("m").take(MAX_LEN), it.optLong("t")) }
                    .filter { it.said.isNotEmpty() && it.meant.isNotBlank() && !unsafe(it.meant) }
                    .takeLast(MAX_FIXES),
            )
        }.getOrDefault(PhraseFix())
    }
}
