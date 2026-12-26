package com.coffeelabs.monitor.brain

import org.json.JSONArray
import org.json.JSONObject

/** Um trecho guardado, já com a fonte dele (cada trecho leva a própria origem). */
data class StudyQuote(val text: String, val title: String, val site: String, val url: String, val time: Long)

/**
 * Um tema que o Hélio pesquisou e guardou.
 * [weekly] = tema de estudo: ele refaz a pesquisa toda semana e avisa das novidades.
 * [pinned] = fixado com 👍: o limite de tamanho não apaga.
 */
data class Study(
    val id: Long,
    val topic: String,
    val quotes: List<StudyQuote>,
    val time: Long,
    val weekly: Boolean = false,
    val pinned: Boolean = false,
    /** Quantos trechos novos a última pesquisa trouxe. */
    val lastNew: Int = 0,
) {
    val key get() = StudyBook.key(topic)
}

/**
 * Biblioteca do Hélio: o que ele já pesquisou, para consultar sem internet, e os temas que ele estuda sozinho.
 * Lógica pura (sem Android nem internet), para dar para testar.
 * Regras: o que está aqui veio de sites, então sempre é mostrado com fonte e data, e nunca vira ação.
 */
data class StudyBook(val items: List<Study> = emptyList(), val nextId: Long = 1) {

    val weekly get() = items.filter { it.weekly }

    /** O que eu tenho guardado sobre [topic] (mesmo tema, ou um que cobre todas as palavras pedidas). */
    fun find(topic: String): Study? {
        val k = key(topic)
        items.firstOrNull { it.key == k }?.let { return it }
        val want = DeepLogic.terms(topic).toSet()
        if (want.isEmpty()) return null
        return items.filter { s -> DeepLogic.terms(s.topic).toSet().let { have -> have.isNotEmpty() && (have.containsAll(want) || want.containsAll(have)) } }
            .maxByOrNull { s -> DeepLogic.terms(s.topic).toSet().intersect(want).size * 1000 - DeepLogic.terms(s.topic).size }
    }

    /**
     * Guarda uma pesquisa. Tema que já existe é atualizado: os trechos novos entram na frente e os antigos que
     * não se repetem continuam (até [MAX_QUOTES]). Devolve o livro novo e quantos trechos eram novidade.
     */
    fun saved(report: DeepReport, now: Long, topic: String = report.query): Pair<StudyBook, Int> {
        val fresh = report.quotes.mapNotNull { q ->
            val s = report.sources.firstOrNull { it.n == q.source } ?: return@mapNotNull null
            StudyQuote(q.text, s.title, s.site, s.url, now)
        }
        if (fresh.isEmpty() || key(topic).isEmpty()) return this to 0
        val old = items.firstOrNull { it.key == key(topic) }
        if (old == null) {
            val added = Study(nextId, topic.trim().take(DeepLogic.MAX_QUERY), fresh.take(MAX_QUOTES), now, lastNew = fresh.size)
            return copy(items = trim(listOf(added) + items), nextId = nextId + 1) to fresh.size
        }
        val news = fresh.filter { f -> old.quotes.none { DeepLogic.similar(it.text, f.text) } }
        val kept = old.quotes.filter { o -> fresh.none { DeepLogic.similar(it.text, o.text) } }
        val merged = old.copy(quotes = (fresh + kept).take(MAX_QUOTES), time = now, lastNew = news.size)
        return copy(items = listOf(merged) + items.filter { it.id != old.id }) to news.size
    }

    /** Liga ou desliga o estudo semanal de um tema (cria o tema vazio se ainda não foi pesquisado). null = já tem [MAX_WEEKLY] temas. */
    fun weekly(topic: String, on: Boolean, now: Long): StudyBook? {
        val old = find(topic)?.takeIf { it.key == key(topic) }
        if (old != null) return if (old.weekly == on) this else copy(items = items.map { if (it.id == old.id) it.copy(weekly = on) else it })
        if (!on) return this
        if (weekly.size >= MAX_WEEKLY) return null
        if (key(topic).isEmpty()) return this
        // tempo 0 = nunca estudado: o primeiro estudo acontece assim que der
        return copy(items = trim(listOf(Study(nextId, topic.trim().take(DeepLogic.MAX_QUERY), emptyList(), 0L, weekly = true)) + items), nextId = nextId + 1)
    }

    fun pinned(topic: String, on: Boolean): StudyBook {
        val old = find(topic) ?: return this
        return copy(items = items.map { if (it.id == old.id) it.copy(pinned = on) else it })
    }

    fun removed(topic: String): StudyBook {
        val old = find(topic) ?: return this
        return copy(items = items.filter { it.id != old.id })
    }

    fun cleared(): StudyBook = copy(items = emptyList())

    /** Temas de estudo que já passaram de uma semana (ou nunca foram estudados). */
    fun due(now: Long): List<Study> = weekly.filter { now - it.time >= WEEK_MS }

    /** Passou do limite: saem os mais antigos que não são tema de estudo nem estão fixados. */
    private fun trim(list: List<Study>): List<Study> {
        if (list.size <= MAX_ITEMS) return list
        val keep = list.toMutableList()
        while (keep.size > MAX_ITEMS) {
            val drop = keep.filter { !it.weekly && !it.pinned }.minByOrNull { it.time } ?: break
            keep.remove(drop)
        }
        return keep
    }

    fun toJson(): String = JSONObject().apply {
        put("next", nextId)
        put("items", JSONArray().apply {
            items.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id); put("topic", s.topic); put("time", s.time); put("weekly", s.weekly); put("pinned", s.pinned); put("new", s.lastNew)
                    put("quotes", JSONArray().apply {
                        s.quotes.forEach { q -> put(JSONObject().put("x", q.text).put("t", q.title).put("s", q.site).put("u", q.url).put("d", q.time)) }
                    })
                })
            }
        })
    }.toString()

    companion object {
        const val MAX_ITEMS = 50
        const val MAX_QUOTES = 10
        const val MAX_WEEKLY = 5
        const val WEEK_MS = 7 * 24 * 3600_000L
        const val STALE_MS = 30 * 24 * 3600_000L

        /**
         * O que mudou entre duas versões da biblioteca, em frases para o Storage: (título, detalhes).
         * Cada mudança da biblioteca passa por aqui, então nada que o Hélio aprende fica sem registro.
         */
        fun changes(old: StudyBook, new: StudyBook): List<Pair<String, Map<String, String>>> {
            val out = ArrayList<Pair<String, Map<String, String>>>()
            val before = old.items.associateBy { it.id }
            val after = new.items.associateBy { it.id }
            for (s in new.items) {
                val o = before[s.id]
                fun sites() = s.quotes.map { it.site }.distinct().take(6).joinToString(", ")
                when {
                    o == null && s.quotes.isNotEmpty() -> out += "Pesquisei e guardei: ${s.topic}" to mapOf("tema" to s.topic, "trechos" to s.quotes.size.toString(), "fontes" to sites())
                    o != null && s.time > o.time && s.quotes.isNotEmpty() ->
                        out += (if (s.lastNew > 0) "Estudei de novo: ${s.topic} (${s.lastNew} ${if (s.lastNew == 1) "novidade" else "novidades"})" else "Estudei de novo: ${s.topic} (nada novo)") to
                            mapOf("tema" to s.topic, "novidades" to s.lastNew.toString(), "trechos" to s.quotes.size.toString(), "fontes" to sites())
                }
                if (s.weekly && o?.weekly != true) out += "Novo tema de estudo semanal: ${s.topic}" to mapOf("tema" to s.topic)
                if (o != null && o.weekly && !s.weekly) out += "Parei de estudar: ${s.topic}" to mapOf("tema" to s.topic)
                if (o != null && s.pinned != o.pinned) out += (if (s.pinned) "Pesquisa fixada: ${s.topic}" else "Pesquisa desfixada: ${s.topic}") to mapOf("tema" to s.topic)
            }
            val gone = old.items.filter { it.id !in after }
            if (gone.size > 3) out += "Esqueci ${gone.size} pesquisas" to mapOf("temas" to gone.joinToString(", ") { it.topic }.take(380))
            else gone.forEach { out += "Esqueci a pesquisa: ${it.topic}" to mapOf("tema" to it.topic) }
            return out
        }

        /** Tema sem acento, pontuação nem maiúsculas, para comparar. */
        fun key(topic: String): String = DeepLogic.norm(topic).replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()

        fun stale(s: Study, now: Long) = s.time > 0 && now - s.time > STALE_MS

        /** "hoje", "ontem", "há 5 dias". */
        fun age(time: Long, now: Long): String {
            val days = ((now - time) / (24 * 3600_000L)).coerceAtLeast(0)
            return when { time <= 0 -> "ainda não estudado"; days == 0L -> "hoje"; days == 1L -> "ontem"; else -> "há $days dias" }
        }

        fun fromJson(s: String): StudyBook {
            val o = JSONObject(s)
            val arr = o.optJSONArray("items") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { i ->
                val it = arr.optJSONObject(i) ?: return@mapNotNull null
                val qs = it.optJSONArray("quotes") ?: JSONArray()
                Study(
                    it.optLong("id"), it.optString("topic"),
                    (0 until qs.length()).mapNotNull { j -> qs.optJSONObject(j)?.let { q -> StudyQuote(q.optString("x"), q.optString("t"), q.optString("s"), q.optString("u"), q.optLong("d")) } },
                    it.optLong("time"), it.optBoolean("weekly"), it.optBoolean("pinned"), it.optInt("new"),
                )
            }
            return StudyBook(list, maxOf(o.optLong("next", 1), (list.maxOfOrNull { it.id } ?: 0) + 1))
        }
    }
}
