package com.coffeelabs.monitor.brain

import org.json.JSONArray
import org.json.JSONObject

/** Um aviso que o Hélio mandou para a barra do celular. [tone]: 0 informação, 1 atenção, 2 risco. */
data class HelioAlert(val id: Long, val key: String, val title: String, val text: String, val tone: Int, val time: Long)

/**
 * Os últimos avisos do Hélio, para o toque na notificação abrir o aviso certo com os dados dele.
 * A notificação leva só o número do aviso: o texto vem daqui, de dentro do Hélio, então outro app
 * não consegue fazer o Hélio mostrar um "alerta" inventado.
 * Lógica pura (sem Android), para dar para testar.
 */
data class AlertBook(val items: List<HelioAlert> = emptyList(), val nextId: Long = 1) {

    /** Guarda um aviso novo e devolve o livro e o número dele. Mesmo aviso repetido em seguida só atualiza a hora. */
    fun added(key: String, title: String, text: String, tone: Int, now: Long): Pair<AlertBook, Long> {
        val t = title.trim().take(MAX_TITLE)
        val x = text.trim().take(MAX_TEXT)
        val live = items.filter { now - it.time <= KEEP_MS }
        val same = live.firstOrNull { it.key == key && it.title == t && it.text == x && now - it.time < SAME_MS }
        if (same != null) return copy(items = listOf(same.copy(time = now)) + live.filter { it.id != same.id }) to same.id
        return copy(items = (listOf(HelioAlert(nextId, key, t, x, tone.coerceIn(0, 2), now)) + live).take(MAX_ITEMS), nextId = nextId + 1) to nextId
    }

    fun find(id: Long): HelioAlert? = items.firstOrNull { it.id == id }

    /** Os avisos das últimas 24 h, do mais novo para o mais antigo. */
    fun recent(now: Long): List<HelioAlert> = items.filter { now - it.time <= DAY_MS }.sortedByDescending { it.time }

    fun toJson(): String = JSONObject().apply {
        put("next", nextId)
        put("items", JSONArray().apply { items.forEach { put(JSONObject().put("i", it.id).put("k", it.key).put("t", it.title).put("x", it.text).put("o", it.tone).put("d", it.time)) } })
    }.toString()

    companion object {
        const val MAX_ITEMS = 40
        const val MAX_TITLE = 120
        const val MAX_TEXT = 700
        const val DAY_MS = 24 * 3600_000L
        const val KEEP_MS = 7 * DAY_MS
        const val SAME_MS = 60_000L

        fun toneLabel(tone: Int) = when (tone) { 2 -> "Risco"; 1 -> "Atenção"; else -> "Informação" }

        fun fromJson(s: String): AlertBook = runCatching {
            val o = JSONObject(s)
            val a = o.optJSONArray("items") ?: JSONArray()
            val list = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { HelioAlert(it.optLong("i"), it.optString("k"), it.optString("t"), it.optString("x"), it.optInt("o"), it.optLong("d")) } }.filter { it.id > 0 }
            AlertBook(list, maxOf(o.optLong("next", 1), (list.maxOfOrNull { it.id } ?: 0) + 1))
        }.getOrDefault(AlertBook())
    }
}
