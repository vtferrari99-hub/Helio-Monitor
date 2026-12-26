package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.Raciocinar
import com.coffeelabs.monitor.brain.Raciocinio

/**
 * Raciocínio (1.25.0): contas resolvidas passo a passo pelo laço gerador → verificador → memória → controlador
 * (`brain/RaciocinioLaco.kt`). "quanto é 3 + 4 × 2?", "calcula 12 × (3 + 2)", "15% de 200", "10 dividido por 4".
 * Cada passo é conferido (conta e ordem das operações) e a resposta só sai se um segundo caminho der o mesmo número.
 * Tudo no celular, sem internet e sem modelo: nada de chute.
 */
object ReasonSkill {
    fun matches(raw: String): Boolean = Raciocinar.conta(raw) != null

    fun answer(raw: String): Reply? = Raciocinar.conta(raw)?.let { reply(it) }

    fun reply(r: Raciocinio): Reply {
        val rows = mutableListOf("Conta" to r.expressao)
        r.passos.forEachIndexed { i, p -> rows += "Passo ${i + 1}" to "$p ✅" }
        r.rejeicoes.take(3).forEach { rows += "Recusado" to "✗ $it" }
        r.contexto.firstOrNull()?.let { rows += "Regra" to it }
        if (r.resposta != null) {
            rows += "Conferência" to "✅ outro caminho de cálculo também deu ${r.resposta}"
            return Reply(
                "${r.expressao} = ${r.resposta}" + if (r.passos.size > 1) ". Fiz em ${r.passos.size} passos e conferi por outro caminho." else ".",
                ChatCard("Raciocínio", rows, Tone.GOOD, limit = 8),
            )
        }
        rows += "Resultado" to "sem resposta: ${r.problema ?: "não consegui fechar a conta"}"
        return Reply(
            "Não dá para fechar essa conta: ${r.problema?.substringAfter(": ") ?: "algum passo não passou na conferência"}.",
            ChatCard("Raciocínio", rows, Tone.BAD, limit = 8),
        )
    }
}
