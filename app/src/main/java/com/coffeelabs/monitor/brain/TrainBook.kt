package com.coffeelabs.monitor.brain

import org.json.JSONArray
import org.json.JSONObject

/**
 * Uma frase sua e o comando que ela queria dizer.
 * [cmd] = a pergunta que o Hélio sabe responder (ex.: "quais apps usam mais ram"); null = ele não entendeu.
 */
data class TrainPair(val phrase: String, val cmd: String?, val source: String, val time: Long)

/**
 * Dados de treino do Hélio (Fase 1 do modelo no celular): frases → comandos, no mesmo formato da Kimera
 * (várias formas de dizer → uma coisa só). Fica só no celular até você exportar. Lógica pura (sem Android).
 *
 * Origem de cada par, da mais confiável para a menos:
 *  - "correcao": você disse o que queria (botão "não era isso");
 *  - "joinha": você aprovou a resposta (👍);
 *  - "conversa": você confirmou que a frase era conversa, não pedido (👍 numa resposta de conversa, ou "isso era conversa").
 *    Não tem comando: serve para o Hélio aprender a diferença entre mandar e conversar ([SpeechAct]);
 *  - "pedido": você disse que a frase era um pedido, não conversa ("era um pedido"), sem dizer qual. Também sem comando;
 *  - "seguiu": pergunta curta que seguiu o assunto ("quem mais usou?" depois da RAM);
 *  - "entendeu": o Hélio entendeu e você não corrigiu;
 *  - "sem_resposta": ele não entendeu (fica para você rotular depois).
 */
data class TrainBook(val pairs: List<TrainPair> = emptyList()) {

    /** Guarda (ou melhora) um par. Frase perigosa, longa ou vazia não entra. */
    fun add(phrase: String, cmd: String?, source: String, now: Long): TrainBook {
        val p = phrase.replace(Regex("\\s+"), " ").trim()
        val key = ChatBook.norm(p)
        if (key.length < 2 || p.length > PhraseFix.MAX_LEN || PhraseFix.unsafe(p) || source !in RANK) return this
        val c0 = cmd?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() && it.length <= PhraseFix.MAX_LEN && !PhraseFix.unsafe(it) }
        // "conversa" e "pedido" são só o rótulo da frase: nunca têm comando
        val c = if (source in LABELS) null else c0
        if (source != "sem_resposta" && source !in LABELS && c == null) return this
        // frase igual ao comando só vale como exemplo quando você aprovou ou quando ele entendeu sozinho
        if (c != null && ChatBook.norm(c) == key && source !in setOf("entendeu", "joinha")) return this
        val old = pairs.firstOrNull { ChatBook.norm(it.phrase) == key }
        // uma origem mais fraca não apaga uma mais forte (ex.: "entendeu" não desfaz a sua correção)
        if (old != null && RANK.getValue(old.source) > RANK.getValue(source)) return this
        return TrainBook((pairs.filter { ChatBook.norm(it.phrase) != key } + TrainPair(p, c, source, now)).takeLast(MAX_PAIRS))
    }

    /** Você tocou em "não era isso": o que o Hélio achou que era deixa de valer (vira "sem resposta" até você dizer). */
    fun doubt(phrase: String, now: Long): TrainBook {
        val key = ChatBook.norm(phrase)
        val old = pairs.firstOrNull { ChatBook.norm(it.phrase) == key } ?: return add(phrase, null, "sem_resposta", now)
        if (old.source == "correcao") return this
        return TrainBook(pairs.map { if (it === old) it.copy(cmd = null, source = "sem_resposta", time = now) else it })
    }

    fun count(source: String) = pairs.count { it.source == source }

    /**
     * Arquivo para treinar fora do celular, no formato da Kimera: {"p": [formas de dizer], "cmd": comando}.
     * Separado por confiança, para você revisar antes de usar.
     */
    fun export(version: String, nowIso: String): String {
        fun groups(src: Set<String>): JSONArray {
            val a = JSONArray()
            pairs.filter { it.source in src && it.cmd != null }.groupBy { ChatBook.norm(it.cmd!!) }.values
                .sortedByDescending { it.size }
                .forEach { g -> a.put(JSONObject().put("p", JSONArray(g.map { it.phrase }.distinct())).put("cmd", g.last().cmd)) }
            return a
        }
        val none = JSONArray()
        pairs.filter { it.cmd == null && it.source !in LABELS }.forEach { none.put(it.phrase) }
        val chats = JSONArray()
        pairs.filter { it.source == CHAT }.forEach { chats.put(it.phrase) }
        val asks = JSONArray()
        pairs.filter { it.source == ASK }.forEach { asks.put(it.phrase) }
        return JSONObject()
            .put("formato", "pares-kimera-v1")
            .put("origem", "helio")
            .put("versao_helio", version)
            .put("gerado", nowIso)
            .put("aviso", "Frases suas, em texto legivel. Revise antes de compartilhar ou treinar.")
            .put("confirmados", groups(setOf("correcao", "joinha")))
            .put("provaveis", groups(setOf("seguiu", "entendeu")))
            .put("sem_resposta", JSONObject().put("p", none))
            .put("conversas", JSONObject().put("p", chats))
            .put("pedidos_sem_comando", JSONObject().put("p", asks))
            .toString(1)
    }

    fun toJson(): String {
        val a = JSONArray()
        pairs.forEach { a.put(JSONObject().put("p", it.phrase).put("c", it.cmd ?: JSONObject.NULL).put("s", it.source).put("t", it.time)) }
        return JSONObject().put("v", 1).put("pairs", a).toString()
    }

    companion object {
        const val MAX_PAIRS = 1000
        /** Origem das frases que você confirmou como conversa. */
        const val CHAT = "conversa"
        /** Origem das frases que você disse que eram pedido, sem dizer qual. */
        const val ASK = "pedido"
        private val LABELS = setOf(CHAT, ASK)
        private val RANK = mapOf("sem_resposta" to 0, "entendeu" to 1, "seguiu" to 2, "joinha" to 3, "correcao" to 3, CHAT to 3, ASK to 3)

        fun fromJson(text: String): TrainBook = runCatching {
            val a = JSONObject(text).getJSONArray("pairs")
            var b = TrainBook()
            (0 until a.length()).map { a.getJSONObject(it) }.forEach { o ->
                b = b.add(o.getString("p"), if (o.isNull("c")) null else o.optString("c"), o.optString("s"), o.optLong("t"))
            }
            b
        }.getOrDefault(TrainBook())
    }
}
