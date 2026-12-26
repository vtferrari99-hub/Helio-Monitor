package com.coffeelabs.monitor.ui

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A animação do "Enviar pelo WhatsApp" das Gavetas (1.57.0), sem tela, para poder ser testada.
 * Quatro tempos em 1,6 s:
 * 1. Encolhe: o arquivo vira uma esfera (o Hélio pega o arquivo).
 * 2. Carga: a esfera troca do azul do Hélio para o verde do WhatsApp, com faíscas em volta.
 * 3. Raio: um relâmpago risca a tela até o canto de cima, e a esfera corre por ele deixando faíscas.
 * 4. Chegada: clarão no canto e o aviãozinho de papel aparece com um pulo.
 * Se o arquivo ainda não ficou pronto, a esfera fica pulsando no canto até ficar.
 */
object WhatsFxLogic {
    const val TOTAL_MS = 1600

    // fronteiras dos tempos, em fração de [TOTAL_MS]
    const val SHRINK_END = 0.28f
    const val CHARGE_END = 0.48f
    const val STRIKE_END = 0.80f

    fun clamp01(x: Float) = x.coerceIn(0f, 1f)

    /** Sai devagar, chega devagar. */
    fun ease(x: Float): Float { val t = clamp01(x); return t * t * (3f - 2f * t) }

    /** Passa um pouco do fim e volta: o "pulo" do aviãozinho. */
    fun overshoot(x: Float, k: Float = 2.2f): Float { val t = clamp01(x) - 1f; return 1f + (k + 1f) * t * t * t + k * t * t }

    /** Quanto de cada tempo já passou (0 a 1). */
    fun shrink(t: Float) = ease(t / SHRINK_END)
    fun charge(t: Float) = clamp01((t - SHRINK_END) / (CHARGE_END - SHRINK_END))
    fun strike(t: Float) = ease((t - CHARGE_END) / (STRIKE_END - CHARGE_END))
    fun arrive(t: Float) = clamp01((t - STRIKE_END) / (1f - STRIKE_END))

    /** Do azul do Hélio (0) para o verde do WhatsApp (1). */
    fun greenness(t: Float) = ease(charge(t))

    /** O fundo escurece no começo e clareia no fim. */
    fun dim(t: Float): Float = 0.6f * minOf(clamp01(t / 0.12f), 1f - arrive(t) * 0.5f)

    /**
     * Os pontos do relâmpago, de [from] até [to], em zigue-zague: [n] trechos, cada ponto do meio empurrado para
     * o lado até [jitter] px, alternando o lado. [seed] muda o desenho sem perder o formato. Pontas sempre exatas.
     */
    fun bolt(fromX: Float, fromY: Float, toX: Float, toY: Float, n: Int = 7, jitter: Float = 40f, seed: Int = 7): List<Pair<Float, Float>> {
        val dx = toX - fromX
        val dy = toY - fromY
        val len = hypot(dx, dy).takeIf { it > 0f } ?: return listOf(fromX to fromY, toX to toY)
        val nx = -dy / len
        val ny = dx / len
        val k = n.coerceAtLeast(1)
        return (0..k).map { i ->
            val f = i.toFloat() / k
            if (i == 0 || i == k) {
                (fromX + dx * f) to (fromY + dy * f)
            } else {
                // pseudoaleatório fixo pelo [seed]: mesmo desenho em todo quadro
                val r = abs(sin((i * 12.9898f + seed * 78.233f)) * 43758.547f) % 1f
                val side = if (i % 2 == 0) 1f else -1f
                // mais forte no meio, mais fraco perto das pontas
                val amp = jitter * (0.45f + 0.55f * r) * sin(Math.PI.toFloat() * f)
                (fromX + dx * f + nx * amp * side) to (fromY + dy * f + ny * amp * side)
            }
        }
    }
}
