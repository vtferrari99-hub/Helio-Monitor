package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.kit.FoldLogic

/**
 * As contas da tela em duas partes (2.6.0), sem Android, para dar para testar: no Fold aberto a lista de chats fica fixa
 * à esquerda e o chat ocupa o resto, com a largura de um celular comum. A lista encolhe para só os ícones.
 */
object SideLogic {
    /** Largura da lista com os nomes e da lista só com ícones (dp). */
    const val LIST = 272
    const val RAIL = 76
    /** O chat ao lado nunca fica mais estreito do que isto: sem espaço, a lista volta a abrir em folha. */
    const val MIN_CHAT = 340
    /** Quanto a barrinha precisa ser puxada para valer (dp). */
    const val PULL = 36f
    const val MOVE_MS = 320

    /** Cabem as duas partes? [smallestDp] = menor lado da tela; [widthDp] = largura de agora (a janela pode estar dividida). */
    fun fits(smallestDp: Int, widthDp: Int): Boolean = FoldLogic.big(smallestDp) && widthDp - LIST >= MIN_CHAT

    fun width(rail: Boolean): Int = if (rail) RAIL else LIST

    /** Soltou a barrinha depois de puxar [dx] dp: para a esquerda encolhe, para a direita abre. Puxão curto não muda nada. */
    fun drop(rail: Boolean, dx: Float): Boolean = when {
        dx <= -PULL -> true
        dx >= PULL -> false
        else -> rail
    }
}
