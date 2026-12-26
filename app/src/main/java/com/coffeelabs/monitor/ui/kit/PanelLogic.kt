package com.coffeelabs.monitor.ui.kit

/**
 * As contas do cabeçalho padrão dos chats (2.1.0), sem Android, para dar para testar: o alto com a cena encolhe quando
 * a lista sobe e volta quando você desce até o começo.
 */
object PanelLogic {
    /** Altura (dp) da parte com a cena e o texto grande. */
    const val HERO = 112f
    const val HERO_SMALL = 66f

    /** O dedo andou [dy] px (para cima = negativo). Quanto do alto fechado sobra depois, de 0 a [max]. */
    fun fold(now: Float, dy: Float, max: Float): Float = if (max <= 0f || dy.isNaN()) now.coerceIn(0f, maxOf(0f, max)) else (now - dy).coerceIn(0f, max)

    /** 0 = aberto, 1 = fechado. */
    fun part(px: Float, max: Float): Float = if (max <= 0f) 0f else (px / max).coerceIn(0f, 1f)

    /** Soltou no meio do caminho: para onde o alto vai (0 = abre, 1 = fecha); null = já está numa ponta. */
    fun rest(part: Float): Float? = when { part <= 0.001f || part >= 0.999f -> null; part < 0.5f -> 0f; else -> 1f }

    /** O texto grande some antes de o alto terminar de fechar. */
    fun ink(part: Float): Float = (1f - part * 1.7f).coerceIn(0f, 1f)

    /** Posição (px) da pílula das abas; [n] abas dividindo [width]. */
    fun tabX(index: Float, n: Int, width: Float): Float = if (n <= 0) 0f else width / n * index.coerceIn(0f, (n - 1).toFloat())

    /** Plural curto: 1 "aparelho", 2 "aparelhos". */
    fun count(n: Int, one: String, many: String): String = "$n ${if (n == 1) one else many}"
}
