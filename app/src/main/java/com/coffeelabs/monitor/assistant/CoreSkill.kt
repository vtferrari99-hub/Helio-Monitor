package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.CoreLogic

/** O que o Raio-X do núcleo precisa do resto do Hélio. */
class CoreAccess(val run: () -> CoreLogic.Report?)

/**
 * Raio-X do núcleo (1.21.0): "como está o núcleo?", "integridade do Hélio", "raio-x do núcleo", "o celular foi mexido?",
 * "meu celular tem root?". Confere na hora (app, aparelho e chip) e responde com a nota e o cartão.
 */
object CoreSkill {
    private fun has(q: String, vararg w: String) = w.any { it in q }

    fun matches(q: String): Boolean = !has(q, "processador", "cpu") && has(
        q, "integridade do helio", "integridade do nucleo", "integridade do celular", "integridade do aparelho", "raio-x do nucleo", "raio x do nucleo",
        "raiox do nucleo", "nucleo do helio", "como esta o nucleo", "como ta o nucleo", "como anda o nucleo", "conferir o nucleo", "confere o nucleo",
        "celular foi mexido", "aparelho foi mexido", "celular foi rooteado", "celular tem root", "celular esta rooteado", "bootloader",
    )

    fun answer(a: CoreAccess): Reply {
        val r = a.run() ?: return Reply("Não consegui conferir o núcleo agora. Tente de novo em instantes.")
        return Reply(CoreLogic.speak(r), card(r))
    }

    fun card(r: CoreLogic.Report) = ChatCard(
        "Raio-X do núcleo · Hélio ${r.version}",
        r.items.sortedByDescending { it.mark.ordinal }.map { "${icon(it.mark)} ${it.area}" to it.text },
        when (r.mark) { CoreLogic.Mark.BAD -> Tone.BAD; CoreLogic.Mark.WARN -> Tone.NEUTRAL; else -> Tone.GOOD },
        stacked = true,
    )

    private fun icon(m: CoreLogic.Mark) = when (m) { CoreLogic.Mark.BAD -> "🚨"; CoreLogic.Mark.WARN -> "⚠️"; CoreLogic.Mark.INFO -> "ℹ️"; CoreLogic.Mark.OK -> "✓" }
}
