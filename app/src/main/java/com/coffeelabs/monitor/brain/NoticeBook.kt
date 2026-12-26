package com.coffeelabs.monitor.brain

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Um aviso no cartão "Notificações do Hélio" (1.56.0). [tone]: 0 informação, 1 atenção, 2 risco.
 * [seen]: você já viu (o cartão não abre sozinho por causa dele). [alertId]: o aviso da barra do celular, quando houve.
 */
data class HelioNotice(
    val id: Long,
    val key: String,
    val title: String,
    val text: String,
    val tone: Int,
    val time: Long,
    val seen: Boolean = false,
    val alertId: Long = 0,
) {
    /** O aviso inteiro numa fala (título e texto). */
    val speech: String get() = when {
        title.isBlank() -> text
        text.isBlank() -> title
        else -> title.trimEnd('.', ' ') + ". " + text
    }
}

/**
 * Todas as notificações do Hélio, guardadas até você apagar (1.56.0). Antes ficavam só na memória do app,
 * só alguns avisos entravam e tudo sumia ao fechar o Hélio ou ao sair do chat inicial.
 * - Entra tudo o que o Hélio avisa: barra do celular, pop-ups, Wi-Fi, rede, Bluetooth, instalação, GitHub, trava, guia.
 * - Nada some com o tempo. Só sai pelo X, por "Apagar todas" ou, passando de [MAX_ITEMS], os mais antigos já vistos
 *   (o risco é o último a sair).
 * - Aviso igual ao que já está no cartão não repete: sobe para o topo com a hora nova e volta a contar como novo.
 * Lógica pura (sem Android), para dar para testar.
 */
data class NoticeBook(val items: List<HelioNotice> = emptyList(), val nextId: Long = 1) {

    /** Guarda um aviso novo (do mais novo para o mais antigo). Título e texto vazios: nada muda. */
    fun added(key: String, title: String, text: String, tone: Int, now: Long, alertId: Long = 0): NoticeBook {
        val t = tidy(title, MAX_TITLE)
        val x = tidy(text, MAX_TEXT)
        if (t.isEmpty() && x.isEmpty()) return this
        val k = key.trim().take(MAX_KEY)
        val same = items.firstOrNull { it.title == t && it.text == x }
        if (same != null) {
            val up = same.copy(time = now, seen = false, tone = maxOf(same.tone, tone.coerceIn(0, 2)), alertId = if (alertId > 0) alertId else same.alertId)
            return copy(items = listOf(up) + items.filter { it.id != same.id })
        }
        val fresh = HelioNotice(nextId, k, t, x, tone.coerceIn(0, 2), now, false, alertId.coerceAtLeast(0))
        return copy(items = trimmed(listOf(fresh) + items), nextId = nextId + 1)
    }

    /** Passou do limite: saem os mais antigos já vistos que não são risco; depois os mais antigos que não são risco; o risco por último. */
    private fun trimmed(list: List<HelioNotice>): List<HelioNotice> {
        if (list.size <= MAX_ITEMS) return list
        val out = list.toMutableList()
        val passes: List<(HelioNotice) -> Boolean> = listOf({ it.seen && it.tone < 2 }, { it.tone < 2 }, { it.seen }, { true })
        for (drop in passes) {
            while (out.size > MAX_ITEMS) {
                val i = out.indexOfLast(drop)
                if (i < 0) break
                out.removeAt(i)
            }
        }
        return out
    }

    fun removed(id: Long): NoticeBook = if (items.none { it.id == id }) this else copy(items = items.filter { it.id != id })

    fun cleared(): NoticeBook = if (items.isEmpty()) this else copy(items = emptyList())

    /** Marca como vistos (o cartão não abre mais sozinho por causa deles). */
    fun seen(ids: Set<Long>): NoticeBook =
        if (items.none { !it.seen && it.id in ids }) this else copy(items = items.map { if (!it.seen && it.id in ids) it.copy(seen = true) else it })

    fun find(id: Long): HelioNotice? = items.firstOrNull { it.id == id }

    /** Os que você ainda não viu. */
    fun unseen(): List<HelioNotice> = items.filter { !it.seen }

    /** Ordem do cartão: o risco ainda não visto no alto; depois, do mais novo para o mais antigo. */
    fun ordered(): List<HelioNotice> = items.sortedWith(compareByDescending<HelioNotice> { it.tone == 2 && !it.seen }.thenByDescending { it.time })

    fun toJson(): String = JSONObject().apply {
        put("next", nextId)
        put("items", JSONArray().apply {
            items.forEach {
                put(JSONObject().put("i", it.id).put("k", it.key).put("t", it.title).put("x", it.text).put("o", it.tone).put("d", it.time).put("v", it.seen).put("a", it.alertId))
            }
        })
    }.toString()

    companion object {
        const val MAX_ITEMS = 200
        const val MAX_KEY = 60
        const val MAX_TITLE = 140
        const val MAX_TEXT = 900

        private fun tidy(s: String, max: Int): String =
            s.map { if (it.isISOControl() && it != '\n') ' ' else it }.joinToString("").trim().take(max).trim()

        /** Tom pelo começo do texto, para os avisos que chegam sem tom (🚨 risco, ⚠️/🔶 atenção). */
        fun toneOf(text: String): Int = when {
            "🚨" in text -> 2
            "⚠" in text || "🔶" in text -> 1
            else -> 0
        }

        /** Quando chegou: "agora", "há 5 min", "11:05", "ontem 22:10", "02/12 09:00". */
        fun whenLabel(time: Long, now: Long, zone: ZoneId): String {
            val ago = now - time
            if (ago in 0 until 60_000L) return "agora"
            if (ago in 60_000L until 3_600_000L) return "há ${ago / 60_000L} min"
            val t = Instant.ofEpochMilli(time).atZone(zone)
            val days = ChronoUnit.DAYS.between(t.toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
            val hm = "%02d:%02d".format(t.hour, t.minute)
            return when (days) {
                0L -> hm
                1L -> "ontem $hm"
                else -> "%02d/%02d %s".format(t.dayOfMonth, t.monthValue, hm)
            }
        }

        fun fromJson(s: String): NoticeBook = runCatching {
            val o = JSONObject(s)
            val a = o.optJSONArray("items") ?: JSONArray()
            val list = (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let {
                    HelioNotice(it.optLong("i"), it.optString("k"), it.optString("t"), it.optString("x"), it.optInt("o").coerceIn(0, 2), it.optLong("d"), it.optBoolean("v"), it.optLong("a"))
                }
            }.filter { it.id > 0 }
            NoticeBook(list, maxOf(o.optLong("next", 1), (list.maxOfOrNull { it.id } ?: 0) + 1))
        }.getOrDefault(NoticeBook())
    }
}
