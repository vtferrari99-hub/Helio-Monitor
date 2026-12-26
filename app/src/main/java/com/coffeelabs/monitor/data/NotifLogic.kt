package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Uma notificação vista pelo Hélio.
 * [code] != null = era um código de verificação: nesse caso [pkg], [app], [title] e [text] ficam vazios
 * (o Hélio não guarda de qual app veio nem o texto) e o código só aparece depois da digital.
 */
data class Notif(
    val id: Long,
    /** Chave do Android (para apagar da barra). Vazia nos códigos, para não ligar ao app. */
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String,
    val time: Long,
    /** Ainda está na barra do celular? */
    val active: Boolean,
    val code: String? = null,
) {
    val isCode get() = code != null
}

/** Caderno das notificações recentes. Lógica pura (sem Android), para dar para testar. */
data class NotifBook(val items: List<Notif> = emptyList(), val nextId: Long = 1) {

    /** Chegou (ou atualizou) uma notificação. Mesma chave = atualiza a que já estava, sem duplicar. */
    fun posted(key: String, pkg: String, app: String, title: String, text: String, now: Long): NotifBook {
        val code = NotifLogic.codeIn(title, text)
        val t = title.trim().take(NotifLogic.MAX_TITLE)
        val x = text.trim().take(NotifLogic.MAX_TEXT)
        if (code != null) {
            // código: sem app, sem texto, sem chave. O mesmo código repetido não entra duas vezes.
            if (items.any { it.code == code && now - it.time < NotifLogic.SAME_CODE_MS }) return this
            return copy(items = (listOf(Notif(nextId, "", "", "", "", "", now, false, code)) + items).take(NotifLogic.MAX_ITEMS), nextId = nextId + 1).pruned(now)
        }
        if (t.isEmpty() && x.isEmpty()) return this
        val old = items.firstOrNull { it.key == key && it.active }
        if (old != null) {
            if (old.title == t && old.text == x) return this
            return copy(items = listOf(old.copy(title = t, text = x, time = now)) + items.filter { it.id != old.id }).pruned(now)
        }
        return copy(items = (listOf(Notif(nextId, key, pkg, app, t, x, now, true)) + items).take(NotifLogic.MAX_ITEMS), nextId = nextId + 1).pruned(now)
    }

    /** Saiu da barra (você dispensou ou o app tirou): continua no histórico como "já saiu da barra". */
    fun gone(key: String): NotifBook =
        if (key.isEmpty() || items.none { it.key == key && it.active }) this else copy(items = items.map { if (it.key == key && it.active) it.copy(active = false) else it })

    /** Acertar com o que está na barra agora (ao ligar): o que não está mais lá vira "já saiu". */
    fun synced(activeKeys: Set<String>): NotifBook =
        if (items.none { it.active && it.key !in activeKeys }) this else copy(items = items.map { if (it.active && it.key !in activeKeys) it.copy(active = false) else it })

    fun removed(id: Long): NotifBook = if (items.none { it.id == id }) this else copy(items = items.filter { it.id != id })

    fun cleared(): NotifBook = copy(items = emptyList())

    /** Tira o que passou de 24 h. */
    fun pruned(now: Long): NotifBook =
        if (items.none { now - it.time > NotifLogic.KEEP_MS }) this else copy(items = items.filter { now - it.time <= NotifLogic.KEEP_MS })

    fun toJson(): String = JSONObject().apply {
        put("next", nextId)
        put("items", JSONArray().apply {
            items.forEach { n ->
                put(JSONObject().apply {
                    put("id", n.id); put("key", n.key); put("pkg", n.pkg); put("app", n.app); put("title", n.title); put("text", n.text)
                    put("time", n.time); put("active", n.active); n.code?.let { put("code", it) }
                })
            }
        })
    }.toString()

    companion object {
        fun fromJson(s: String): NotifBook {
            val o = JSONObject(s)
            val arr = o.optJSONArray("items") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { i ->
                val n = arr.optJSONObject(i) ?: return@mapNotNull null
                Notif(
                    n.optLong("id"), n.optString("key"), n.optString("pkg"), n.optString("app"), n.optString("title"), n.optString("text"),
                    n.optLong("time"), n.optBoolean("active"), if (n.has("code")) n.optString("code") else null,
                )
            }
            return NotifBook(list, maxOf(o.optLong("next", 1), (list.maxOfOrNull { it.id } ?: 0) + 1))
        }
    }
}

object NotifLogic {
    const val KEEP_MS = 24 * 3600_000L
    const val MAX_ITEMS = 300
    const val MAX_TITLE = 120
    const val MAX_TEXT = 400
    const val SAME_CODE_MS = 10 * 60_000L

    private val hint = Regex(
        "(?i)\\b(c[oó]digo|code|token|otp|2fa|pin|senha|verifica\\w*|verification|autentica\\w*|authenticat\\w*|confirma\\w*|valida\\w*|acesso|login|seguran[cç]a|security)\\b",
    )
    // 4 a 8 dígitos, juntos ou em dois grupos ("123 456", "123-456"); não pode estar grudado em outros números, R$ ou data
    private val digits = Regex("(?<![\\d.,/:$])(?<!\\d-)(\\d{3,4}[ -]\\d{3,4}|\\d{4,8})(?![\\d/:]|[.,]\\d)")
    private val money = Regex("(?i)(r\\$|us\\$|\\$|reais|pix)\\s*$")

    /**
     * Acha um código de verificação (SMS, banco, 2FA) no título ou no texto. null = não parece código.
     * Precisa de uma palavra que indique código E de um número de 4 a 8 dígitos.
     */
    fun codeIn(title: String, text: String): String? {
        val all = "$title\n$text"
        if (!hint.containsMatchIn(all)) return null
        for (m in digits.findAll(all)) {
            val before = all.substring(0, m.range.first)
            if (money.containsMatchIn(before.takeLast(8))) continue
            val code = m.value.filter { it.isDigit() }
            // ano sozinho ("2026") não é código
            if (code.length == 4 && code.toInt() in 1990..2099 && !Regex("(?i)(c[oó]digo|code|otp|token|pin)\\W{0,12}$").containsMatchIn(before.takeLast(24))) continue
            if (code.length in 4..8) return code
        }
        return null
    }

    /** "agora", "há 5 min", "há 3 h". */
    fun age(time: Long, now: Long): String {
        val min = ((now - time) / 60_000L).coerceAtLeast(0)
        return when {
            min < 1 -> "agora"
            min < 60 -> "há $min min"
            else -> "há ${min / 60} h"
        }
    }

    /** Linha do topo da aba. */
    fun summary(b: NotifBook): String {
        val on = b.items.count { it.active }
        val codes = b.items.count { it.isCode }
        val parts = mutableListOf(if (b.items.isEmpty()) "nenhuma nas últimas 24 h" else "${b.items.size} nas últimas 24 h")
        if (on > 0) parts += "$on na barra"
        if (codes > 0) parts += if (codes == 1) "1 código" else "$codes códigos"
        return parts.joinToString(" · ")
    }
}
