package com.coffeelabs.monitor.guard

import android.content.Context
import com.coffeelabs.monitor.brain.AlertBook
import com.coffeelabs.monitor.brain.HelioAlert

/**
 * Os últimos avisos que o Hélio mandou para a barra do celular (7 dias, até 40).
 * O toque na notificação leva só o número do aviso; o título e o texto vêm daqui.
 */
object AlertLog {
    /** Extra do toque na notificação: o número do aviso a abrir. */
    const val EXTRA = "helio_alert_id"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_avisos", Context.MODE_PRIVATE)

    @Synchronized fun load(ctx: Context): AlertBook = prefs(ctx).getString("book", null)?.let { AlertBook.fromJson(it) } ?: AlertBook()

    /** Guarda o aviso e devolve o número dele (0 = não deu para guardar; a notificação abre o Hélio sem o aviso). */
    @Synchronized fun add(ctx: Context, key: String, title: String, text: String, tone: Int): Long = runCatching {
        val (next, id) = load(ctx).added(key, title, text, tone, System.currentTimeMillis())
        prefs(ctx).edit().putString("book", next.toJson()).apply()
        id
    }.getOrDefault(0L)

    fun find(ctx: Context, id: Long): HelioAlert? = runCatching { load(ctx).find(id) }.getOrNull()

    fun recent(ctx: Context): List<HelioAlert> = runCatching { load(ctx).recent(System.currentTimeMillis()) }.getOrDefault(emptyList())
}
