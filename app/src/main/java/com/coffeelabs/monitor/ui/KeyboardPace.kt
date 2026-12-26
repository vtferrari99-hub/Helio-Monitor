package com.coffeelabs.monitor.ui

/**
 * 1.47.0: velocidade do que o Hélio move quando o teclado abre e fecha, ajustada nas Configurações.
 *
 * O teclado em si é desenhado pelo Android (o teclado da Samsung), e nenhum app consegue deixá-lo mais lento. O que o
 * Hélio controla é tudo o que acompanha ele: o botão dourado que se funde no Enviar, o Hélio que encolhe e cresce, e a
 * barra de escrever na hora de descer (ela desce no seu tempo, em vez de cair junto com o teclado). Na subida a barra
 * fica colada no teclado, para o campo nunca sumir atrás dele.
 *
 * Aqui fica só a conta (sem tela), para poder ser testada.
 */
object KeyboardPace {
    /** Limites e passo (ms). */
    const val MIN = 200
    const val MAX = 2000
    const val STEP = 50

    /** Padrão: um pouco mais calmo do que era (o Hélio levava 0,52 s e o Enviar ~0,4 s). */
    const val OPEN_DEFAULT = 650
    const val CLOSE_DEFAULT = 700

    data class Pace(val openMs: Int = OPEN_DEFAULT, val closeMs: Int = CLOSE_DEFAULT)

    /** Valor guardado (ou arrastado no controle) dentro dos limites e no passo de 50 ms. */
    fun clamp(ms: Int): Int = (((ms.coerceIn(MIN, MAX) + STEP / 2) / STEP) * STEP).coerceIn(MIN, MAX)

    /** Do controle deslizante (0..1) para milissegundos, e de volta. */
    fun fromSlider(f: Float): Int = clamp((MIN + (MAX - MIN) * f.coerceIn(0f, 1f)).toInt())
    fun toSlider(ms: Int): Float = (clamp(ms) - MIN).toFloat() / (MAX - MIN)

    /** "0,65 s" */
    fun label(ms: Int): String {
        val c = clamp(ms)
        return "${c / 1000},${((c % 1000) / 10).toString().padStart(2, '0')} s"
    }

    /** Em palavras, para quem não pensa em segundos. */
    fun feel(ms: Int): String = when (clamp(ms)) {
        in MIN..349 -> "rápido"
        in 350..599 -> "normal"
        in 600..999 -> "calmo"
        in 1000..1499 -> "bem calmo"
        else -> "câmera lenta"
    }

    /**
     * Quanto a barra de escrever fica acima do pé da tela agora (px). [imeNow] = o teclado neste quadro; [glide] = a
     * descida no tempo do Hélio; [closing] = a descida dele ainda está acontecendo. Subindo, a barra segue o teclado;
     * descendo, ela vem no tempo escolhido (nunca abaixo do teclado, para não ficar escondida atrás dele).
     */
    fun barLift(imeNow: Float, glide: Float, closing: Boolean): Float = if (closing) maxOf(imeNow, glide) else imeNow
}
