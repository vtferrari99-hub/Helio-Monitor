package com.coffeelabs.monitor.ui

/**
 * Rolagem do chat inicial em conversa (1.35.0). Só a regra (sem tela), para poder ser testada:
 * fala nova desce a conversa sozinha, a não ser que você tenha subido para ler o começo.
 */
object TalkScroll {
    /**
     * A conversa deve descer até a fala nova?
     * [pinned] = você está no fim da conversa; [lastFromUser] = a fala nova é sua (aí desce sempre).
     */
    fun follow(pinned: Boolean, lastFromUser: Boolean): Boolean = pinned || lastFromUser

    /** Quantas falas novas ficaram lá embaixo sem você ver. Desceu ([follow]) zera; [added] negativo (chat limpo) também. */
    fun unseen(before: Int, added: Int, follow: Boolean): Int = if (follow || added < 0) 0 else before + added

    /** Texto do botão que volta para o fim. */
    fun label(unseen: Int): String = when {
        unseen <= 0 -> "Ir para o fim"
        unseen == 1 -> "1 fala nova"
        else -> "$unseen falas novas"
    }
}
