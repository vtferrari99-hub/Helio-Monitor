package com.coffeelabs.monitor.ui.kit

/**
 * A sua foto como fundo (2.10.0): as contas, sem Android, para dar para testar.
 * - [sample] e [scale]: a imagem entra reduzida (o lado maior fica com no máximo [MAX_SIDE] pontos).
 * - [crop]: o pedaço da imagem que cobre a tela inteira sem esticar (corta as sobras, centralizado).
 * - [mix]: quanto da foto aparece. Ela some nos chats com cenário próprio e no alerta: com risco no aparelho,
 *   o fundo vermelho de alerta vence.
 */
object PhotoLogic {
    const val MAX_SIDE = 2000
    /** Escurecer a foto: de 0% a [DIM_MAX]%, de [DIM_STEP] em [DIM_STEP]. */
    const val DIM_MAX = 80
    const val DIM_STEP = 5
    const val DIM_DEFAULT = 40

    fun clampDim(percent: Int): Int = ((percent.coerceIn(0, DIM_MAX) + DIM_STEP / 2) / DIM_STEP * DIM_STEP).coerceIn(0, DIM_MAX)
    fun dimToSlider(percent: Int): Float = clampDim(percent).toFloat() / DIM_MAX
    fun dimFromSlider(f: Float): Int = clampDim(Math.round(f.coerceIn(0f, 1f) * DIM_MAX))

    /** Por quanto dividir ao abrir (potência de 2), sem deixar o lado maior abaixo de [max]. */
    fun sample(w: Int, h: Int, max: Int = MAX_SIDE): Int {
        var s = 1
        val long = maxOf(w, h)
        while (long / (s * 2) >= max) s *= 2
        return s
    }

    /** Quanto encolher depois de aberta (1 = já cabe). */
    fun scale(w: Int, h: Int, max: Int = MAX_SIDE): Float {
        val long = maxOf(w, h)
        return if (long <= max || long <= 0) 1f else max.toFloat() / long
    }

    /** Quantos graus girar, pela orientação gravada na foto (1 = normal, 3 = de cabeça para baixo, 6 e 8 = de lado). */
    fun degrees(orientation: Int): Int = when (orientation) { 3 -> 180; 6 -> 90; 8 -> 270; else -> 0 }

    /** O recorte [x, y, largura, altura] da imagem que cobre uma área de [dw] por [dh]. */
    fun crop(sw: Int, sh: Int, dw: Float, dh: Float): IntArray {
        if (sw <= 0 || sh <= 0 || dw <= 0f || dh <= 0f) return intArrayOf(0, 0, sw.coerceAtLeast(1), sh.coerceAtLeast(1))
        val want = dw / dh
        val have = sw.toFloat() / sh
        return if (have > want) {
            val w = (sh * want).toInt().coerceIn(1, sw)
            intArrayOf((sw - w) / 2, 0, w, sh)
        } else {
            val h = (sw / want).toInt().coerceIn(1, sh)
            intArrayOf(0, (sh - h) / 2, sw, h)
        }
    }

    /** Quanto da foto aparece (0..1): [on] = a troca de fundo, [special] = chat com cenário próprio, [calm] = 0 no alerta. */
    fun mix(on: Float, special: Float, calm: Float): Float = (on * (1f - special) * calm).coerceIn(0f, 1f)
}
