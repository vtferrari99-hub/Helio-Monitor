package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.store.RecapLogic
import com.coffeelabs.monitor.store.RecapSpan
import com.coffeelabs.monitor.store.StoreRow

/** O que o resumo precisa ler do Hélio. */
class RecapAccess(
    /** Memórias trancadas (trava de pânico)? Aí o resumo não mostra nada até a digital. */
    val locked: Boolean,
    /** Quando você saiu do app pela última vez (null = ainda não sei). */
    val left: Long?,
    /** Registros de um período (de, até), sem a rotina. */
    val events: (Long, Long) -> List<StoreRow>,
    /** Amostras do celular de um período (de, até): bateria, temperatura, carga. */
    val samples: (Long, Long) -> List<StoreRow> = { _, _ -> emptyList() },
    val now: () -> Long = { System.currentTimeMillis() },
    val zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
)

/**
 * Resumos: "resumo do que aconteceu desde que eu saí", "o que rolou enquanto eu estava fora", "o que eu perdi?",
 * "resumo de hoje", "o que aconteceu ontem", "resumo das últimas 3 horas", "resumo da semana".
 * Lê o Storage (avisos de todas as origens e as amostras do celular). "Resumo" sozinho continua sendo o check-up do celular.
 */
object RecapSkill {
    const val TOPIC = "Resumo do que aconteceu"

    fun matches(question: String): Boolean = RecapLogic.parse(HelioNorm.of(question)) != null

    /** null = a frase não pede resumo. */
    fun answer(question: String, a: RecapAccess): Reply? {
        val ask = RecapLogic.parse(HelioNorm.of(question)) ?: return null
        if (a.locked) return Reply(
            "Seus registros estão trancados junto com as memórias. Nada foi apagado e eu continuo de olho. Para ver o resumo, confirme com a digital ou o PIN.",
            null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)),
        )
        val now = a.now()
        val (from, to, head) = RecapLogic.window(ask, now, a.left, a.zone)
        val recap = RecapLogic.build(head, a.events(from, to), a.samples(from, to), a.zone, now)
        val tone = when (recap.level) { 2 -> Tone.BAD; 1 -> Tone.NEUTRAL; else -> Tone.GOOD }
        val card = if (recap.rows.isEmpty()) null else ChatCard("Resumo", recap.rows, tone, limit = RecapLogic.TOP)
        val actions = buildList {
            if (recap.level >= 1) add(ChatAction("Qual o alerta?", ChatAction.Kind.ASK, query = "qual o alerta?"))
            if (recap.sources.size >= 2) add(ChatAction("Cruzamentos", ChatAction.Kind.ASK, query = "storage cruzamentos"))
            when (ask.span) {
                RecapSpan.YESTERDAY -> add(ChatAction("Tudo de ontem", ChatAction.Kind.ASK, query = "storage ontem"))
                RecapSpan.TODAY -> add(ChatAction("Tudo de hoje", ChatAction.Kind.ASK, query = "storage hoje"))
                else -> add(ChatAction("Resumo de hoje", ChatAction.Kind.ASK, query = "resumo de hoje"))
            }
            if (recap.level == 0) add(ChatAction("Check-up agora", ChatAction.Kind.ASK, query = "Resumo do celular"))
        }
        return Reply(recap.text, card, actions)
    }
}
