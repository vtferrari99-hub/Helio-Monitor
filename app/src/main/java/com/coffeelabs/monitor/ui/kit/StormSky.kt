package com.coffeelabs.monitor.ui.kit

import kotlin.random.Random

/**
 * Um relâmpago do fundo do chat Storm, em frações da tela (x e y de 0 a 1).
 * [main] é o raio principal, de cima para baixo; [branches] são os galhos que saem dele.
 */
data class Bolt(val main: List<Pair<Float, Float>>, val branches: List<List<Pair<Float, Float>>>)

/**
 * A tempestade do chat Storm. Lógica pura (sem Android), para dar para testar.
 * Os relâmpagos caem em horas sorteadas e cada um tem um desenho diferente.
 */
object StormSky {
    /** Menor e maior intervalo entre dois relâmpagos, com o Hélio calmo. */
    // 1.0.0: "tem que cair mais raios" — tempestade mais cheia (antes 900 a 4.200 ms)
    const val GAP_MIN_MS = 600L
    const val GAP_MAX_MS = 2_600L
    /** Em alerta o ritmo acelera, mas nunca passa disto (clarão rápido demais incomoda e faz mal a quem é sensível a luz piscando). */
    const val GAP_FLOOR_MS = 600L
    /** Quantos raios podem cair juntos. */
    const val MAX_AT_ONCE = 4
    /** Altura do horizonte da cena (mesma fração usada no chão em grade). */
    const val HORIZON = 0.47f

    /** Quanto esperar até o próximo relâmpago. [pace] = ritmo do Hélio (1 = calmo, 0.25 = alerta). */
    fun nextGapMs(rnd: Random, pace: Float = 1f): Long {
        // sorteio "ao quadrado": a maioria vem mais cedo e de vez em quando há uma pausa longa, como numa tempestade
        val t = rnd.nextFloat().let { it * it }
        val calm = GAP_MIN_MS + ((GAP_MAX_MS - GAP_MIN_MS) * t).toLong()
        return (calm * pace).toLong().coerceAtLeast(GAP_FLOOR_MS)
    }

    /**
     * Sorteia uma descarga: de um a [MAX_AT_ONCE] raios caindo juntos (um só é o mais comum).
     * [helio] = onde a esfera está, em frações da tela: de vez em quando o primeiro raio cai nela.
     */
    fun strike(rnd: Random, helio: Pair<Float, Float>? = null): List<Bolt> {
        // 1.0.0: dois juntos é o mais comum; três às vezes; quatro é raro
        val n = when (rnd.nextInt(20)) { in 0..5 -> 1; in 6..13 -> 2; in 14..18 -> 3; else -> MAX_AT_ONCE }
        return List(n) { i -> bolt(rnd, if (i == 0 && helio != null && rnd.nextInt(3) == 0) helio else null) }
    }

    /**
     * Sorteia um relâmpago. [target] = onde ele termina (ex.: a esfera do Hélio), em frações da tela;
     * sem alvo, cai em um ponto qualquer do horizonte.
     */
    fun bolt(rnd: Random, target: Pair<Float, Float>? = null): Bolt {
        val endX = target?.first ?: (0.08f + rnd.nextFloat() * 0.84f)
        val endY = (target?.second ?: (HORIZON - 0.02f + rnd.nextFloat() * 0.06f)).coerceIn(0.12f, 0.95f)
        // nasce acima da tela, perto da vertical do ponto de chegada
        val startX = (endX + (rnd.nextFloat() - 0.5f) * 0.36f).coerceIn(0.03f, 0.97f)
        val n = 9 + rnd.nextInt(5)
        val main = ArrayList<Pair<Float, Float>>(n + 1)
        for (i in 0..n) {
            val t = i / n.toFloat()
            // o zigue-zague é maior no meio e some nas pontas (para sair do céu e chegar no alvo)
            val jitter = if (i == 0 || i == n) 0f else (rnd.nextFloat() - 0.5f) * 0.11f * (1f - kotlin.math.abs(t - 0.5f))
            val x = (startX + (endX - startX) * t + jitter).coerceIn(0.01f, 0.99f)
            val y = -0.02f + (endY + 0.02f) * t
            main += x to y
        }
        val branches = ArrayList<List<Pair<Float, Float>>>()
        repeat(rnd.nextInt(3)) {
            val from = 2 + rnd.nextInt((n - 4).coerceAtLeast(1))
            val (bx, by) = main[from]
            val dir = if (rnd.nextBoolean()) 1f else -1f
            val steps = 3 + rnd.nextInt(3)
            val b = ArrayList<Pair<Float, Float>>(steps + 1)
            b += bx to by
            var x = bx
            var y = by
            repeat(steps) {
                x = (x + dir * (0.02f + rnd.nextFloat() * 0.05f)).coerceIn(0.01f, 0.99f)
                y = (y + 0.02f + rnd.nextFloat() * 0.04f).coerceAtMost(endY)
                b += x to y
            }
            branches += b
        }
        return Bolt(main, branches)
    }
}
