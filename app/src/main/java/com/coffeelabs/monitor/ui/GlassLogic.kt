package com.coffeelabs.monitor.ui

/**
 * O vidro dos pop-ups (2.10.0), sem Android, para dar para testar.
 *
 * O vidro não desfoca a tela a cada quadro (isso derrubaria os 120 Hz). Ele usa uma cópia bem pequena da tela de trás,
 * desfocada uma vez só por estas contas, e esticada de volta na hora de desenhar.
 */
object GlassLogic {
    /** O lado maior da cópia pequena, em pontos. */
    const val SMALL_SIDE = 160
    const val RADIUS = 4
    const val PASSES = 3

    /** O tamanho da cópia pequena de uma tela de [w] por [h]. */
    fun small(w: Int, h: Int, side: Int = SMALL_SIDE): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 1 to 1
        if (maxOf(w, h) <= side) return w to h
        // conta com inteiros: o lado maior fica exatamente com [side]
        return if (w >= h) side to (h.toLong() * side / w).toInt().coerceAtLeast(1)
        else (w.toLong() * side / h).toInt().coerceAtLeast(1) to side
    }

    /** Desfoca [px] (cores ARGB de uma imagem de [w] por [h]) no lugar e aviva um pouco as cores. */
    fun frost(px: IntArray, w: Int, h: Int, radius: Int = RADIUS, passes: Int = PASSES, vivid: Float = 1.35f) {
        if (w <= 0 || h <= 0 || px.size < w * h) return
        val r = IntArray(w * h); val g = IntArray(w * h); val b = IntArray(w * h)
        for (i in 0 until w * h) { val c = px[i]; r[i] = (c shr 16) and 255; g[i] = (c shr 8) and 255; b[i] = c and 255 }
        val tmp = IntArray(w * h)
        repeat(passes) {
            for (ch in arrayOf(r, g, b)) {
                box(ch, tmp, w, h, radius, true)
                box(tmp, ch, w, h, radius, false)
            }
        }
        for (i in 0 until w * h) {
            // cinza do ponto; as cores se afastam dele
            val gray = (r[i] * 30 + g[i] * 59 + b[i] * 11) / 100f
            val rr = (gray + (r[i] - gray) * vivid).toInt().coerceIn(0, 255)
            val gg = (gray + (g[i] - gray) * vivid).toInt().coerceIn(0, 255)
            val bb = (gray + (b[i] - gray) * vivid).toInt().coerceIn(0, 255)
            px[i] = (255 shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
    }

    /** Média de [radius] vizinhos de cada lado, numa direção (as bordas repetem o último ponto). */
    private fun box(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, across: Boolean) {
        val lines = if (across) h else w
        val len = if (across) w else h
        val win = radius * 2 + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int { val k = i.coerceIn(0, len - 1); return if (across) src[line * w + k] else src[k * w + line] }
            var sum = 0
            for (i in -radius..radius) sum += at(i)
            for (i in 0 until len) {
                val v = (sum + win / 2) / win
                if (across) dst[line * w + i] = v else dst[i * w + line] = v
                sum += at(i + radius + 1) - at(i - radius)
            }
        }
    }
}
