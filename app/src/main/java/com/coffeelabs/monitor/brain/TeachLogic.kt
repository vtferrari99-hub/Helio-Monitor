package com.coffeelabs.monitor.brain

/** Uma frase para o professor revisar, com os pedidos mais parecidos que o Hélio conhece (lista fechada). */
data class LessonDraft(val phrase: String, val options: List<String>)

/** Sugestão do professor: [phrase] quer dizer [target] (um dos pedidos que o Hélio sabe fazer). */
data class Lesson(val phrase: String, val target: String)

/**
 * Gemma Professor (0.72.0): o Gemma revisa as frases que o Hélio não entendeu e sugere o pedido de cada uma.
 * Ele só ESCOLHE dentro de uma lista fechada (os pedidos mais parecidos, achados pelo EmbeddingGemma) ou diz "nenhum".
 * Nada vira aprendizado sem você aprovar. Lógica pura: dá para testar.
 */
object TeachLogic {
    /** Frases por chamada ao modelo (cada chamada leva alguns segundos). */
    const val BATCH = 6
    /** Frases por aula (o resto fica para a próxima). */
    const val MAX_PER_CLASS = 18
    /** Pedidos oferecidos ao modelo para cada frase. */
    const val OPTIONS = 5
    const val NONE = "nenhum"

    /**
     * As frases que ainda pedem aula: as "sem resposta" do treino, mais recentes primeiro, sem as que já têm correção
     * sua e sem as que você já recusou ou que o professor disse que eram conversa.
     */
    fun pending(train: List<TrainPair>, fixes: List<Fix>, done: Set<String>): List<String> {
        val fixed = fixes.mapTo(HashSet()) { ChatBook.norm(it.said) }
        return train.asSequence()
            .filter { it.source == "sem_resposta" }
            .sortedByDescending { it.time }
            .map { it.phrase.replace(Regex("\\s+"), " ").trim() }
            .filter { p -> val k = ChatBook.norm(p); k.length >= 3 && p.length <= 120 && k !in fixed && k !in done && !PhraseFix.unsafe(p) }
            .distinctBy { ChatBook.norm(it) }
            .take(MAX_PER_CLASS)
            .toList()
    }

    val SYSTEM = """
        Você ajuda o Hélio, um app de segurança do celular, a entender o dono. Para cada frase do dono, escolha qual dos pedidos da lista dela ele quis fazer.
        Responda só com JSON, sem texto antes ou depois, no formato {"1":"pedido","2":"nenhum"}.
        Use exatamente o texto de um dos pedidos da lista daquela frase. Se a frase for só conversa ou nenhum pedido servir, use "nenhum".
        Na dúvida, prefira "nenhum": um erro aqui ensina errado.
    """.trimIndent()

    /** O pedido ao modelo: cada frase numerada com as opções dela. */
    fun prompt(batch: List<LessonDraft>): String = buildString {
        batch.forEachIndexed { i, d ->
            append(i + 1).append(") Frase: \"").append(d.phrase.replace("\"", "'")).append("\"\n   Pedidos: ")
            append(d.options.joinToString(" | ") { "\"${it.replace("\"", "'")}\"" })
            append('\n')
        }
    }

    /**
     * Lê a resposta do modelo. Só aceita, para cada frase, um pedido que estava na lista DELA (comparando sem acento e
     * sem maiúscula). "nenhum" vira null; resposta fora da lista ou JSON estragado também (não ensina nada).
     */
    fun parse(raw: String?, batch: List<LessonDraft>): List<Lesson?> {
        val json = raw?.let { t -> val a = t.indexOf('{'); val b = t.lastIndexOf('}'); if (a >= 0 && b > a) t.substring(a, b + 1) else null }
        val obj = json?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        return batch.mapIndexed { i, d ->
            val v = obj?.optString((i + 1).toString(), "")?.trim()?.trim('"').orEmpty()
            if (v.isEmpty() || ChatBook.norm(v) == NONE) null
            else d.options.firstOrNull { ChatBook.norm(it) == ChatBook.norm(v) }?.let { Lesson(d.phrase, it) }
        }
    }
}
