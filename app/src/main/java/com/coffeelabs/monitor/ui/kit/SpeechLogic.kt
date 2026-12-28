package com.coffeelabs.monitor.ui.kit

/**
 * A conta do balão de fala (1.3.0), sem tela, para dar para testar: o corpo arredondado e o rabicho que aponta para
 * quem fala, como nos quadrinhos. O rabicho ocupa uma faixa de [tail] px embaixo (ou em cima) do balão.
 */
object SpeechLogic {
    /** Para onde o rabicho aponta: embaixo à esquerda (o Hélio embaixo), em cima à esquerda (o Hélio no alto), embaixo à direita (você). */
    enum class Tail { DOWN_LEFT, UP_LEFT, DOWN_RIGHT }

    /** O corpo do balão: (esquerda, cima, direita, baixo). */
    fun body(w: Float, h: Float, tail: Float, side: Tail): FloatArray =
        if (side == Tail.UP_LEFT) floatArrayOf(0f, tail, w, h) else floatArrayOf(0f, 0f, w, h - tail)

    /** O canto, que nunca passa da metade do corpo. */
    fun radius(w: Float, h: Float, tail: Float, want: Float): Float = minOf(want, w / 2f, (h - tail).coerceAtLeast(0f) / 2f)

    /**
     * Os três pontos do rabicho: os dois da base, na borda do corpo, e a ponta: (x1, y1, x2, y2, pontaX, pontaY).
     * [reach] = onde a base começa, a partir do canto; [base] = largura da base; [lean] = quanto a ponta foge para o
     * lado de quem fala (em larguras da base). Em balão estreito a base encolhe.
     */
    fun tail(w: Float, h: Float, tail: Float, r: Float, reach: Float, base: Float, side: Tail, lean: Float = 0.15f): FloatArray {
        val room = (w - 2 * r).coerceAtLeast(0f)
        val b = minOf(base, room)
        val x1 = r + minOf(reach, (room - b).coerceAtLeast(0f))
        val x2 = x1 + b
        val tip = (x1 - b * lean).coerceAtLeast(r * 0.2f)
        val edge = if (side == Tail.UP_LEFT) tail else h - tail
        val end = if (side == Tail.UP_LEFT) 0f else h
        return if (side == Tail.DOWN_RIGHT) floatArrayOf(w - x1, edge, w - x2, edge, w - tip, end) else floatArrayOf(x1, edge, x2, edge, tip, end)
    }
}
