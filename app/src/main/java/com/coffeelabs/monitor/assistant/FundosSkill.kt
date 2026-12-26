package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.ui.theme.LookOrder
import com.coffeelabs.monitor.ui.theme.LookOrderNow
import kotlinx.coroutines.flow.MutableStateFlow

/** Recados entre a conversa e a tela do chat Fundos (1.88.0). */
object FundosBus {
    /** A conversa aberta por cima da tela (a faixa de chat embaixo abre; "Voltar para os Fundos" recolhe). */
    val showChat = MutableStateFlow(false)
}

/**
 * Chat Fundos (1.88.0): a ordem dos visuais do botão de visual (dia, anoitecer, noite, espaço, chuva e buraco negro).
 *
 * - Em qualquer chat: "fundos", "chat fundos", "ordem dos fundos" abrem o chat.
 * - Dentro do Fundos: "buraco negro depois do dia", "espaço primeiro", "chuva antes da noite", "pular a chuva",
 *   "usar a chuva", "voltar ao padrão", "qual a ordem", "ajuda".
 *
 * A ordem fica só no celular (preferências "ui").
 */
object FundosSkill {
    const val ROOM = ChatBook.FUNDOS

    private fun norm(s: String) = ChatBook.norm(s).removePrefix("helio ").trim()

    private val openRx = Regex(
        "^(?:(?:abrir|abre|abra|ir para|vai para|mostrar|mostra|ver)\\s+)?(?:o\\s+|os\\s+)?" +
            "(?:chat\\s+(?:dos\\s+|de\\s+)?fundos|fundos|ordem\\s+dos\\s+(?:fundos|visuais)|ordem\\s+do\\s+botao\\s+de\\s+visual)$",
    )
    private val helpRx = Regex("^(?:ajuda|como funciona|o que voce faz(?: aqui)?|para que serve|fundos ajuda)$")

    fun hello(): Reply = Reply(
        "Fundos. Aqui fica a ordem em que o botão de visual troca os fundos. Use as setas para mudar a posição e a chave para pular um. " +
            "Também dá para falar: \"buraco negro depois do dia\", \"pular a chuva\", \"voltar ao padrão\".",
        null,
        listOf(ChatAction("Qual a ordem?", ChatAction.Kind.ASK, query = "qual a ordem")),
    )

    private fun help(): Reply = Reply(
        "Cada toque no botão de visual vai para o próximo da lista, pulando os desligados (ficam pelo menos dois ligados). " +
            "\"Testar a ordem\" passa por todos e volta para onde estava. A velocidade da troca e o estilo do buraco negro ficam em Configurações → Fundo.",
    )

    fun matches(raw: String, inRoom: Boolean): Boolean = answer(raw, inRoom, dry = true) != null

    /** [dry] = só diz se a frase é daqui, sem mexer na ordem. */
    fun answer(raw: String, inRoom: Boolean, dry: Boolean = false): Reply? {
        val q = norm(raw).trimEnd('?', '!', '.')
        if (q.isEmpty()) return null
        val ok = Reply("")
        if (openRx.matches(q)) return if (dry) ok else if (inRoom) {
            FundosBus.showChat.value = false
            Reply("A ordem dos fundos está na tela. ${LookOrder.describe(LookOrderNow.state)}")
        } else Reply("Abrindo os Fundos.", room = ROOM).also { FundosBus.showChat.value = false }
        if (!inRoom) return null
        if (helpRx.matches(q)) return if (dry) ok else help()
        val cmd = LookOrder.parse(q) ?: return null
        if (dry) return ok
        val (next, msg) = LookOrder.apply(LookOrderNow.state, cmd)
        if (next != LookOrderNow.state) LookOrderNow.set(next)
        return Reply(msg)
    }
}
