package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.sin

/**
 * A Lua da noite (1.96.0), sem Android, para dar para testar. Ela aparece na noite com o chão em grade e na noite
 * chuvosa (atrás das nuvens); fica fora do dia, do anoitecer, do espaço, do buraco negro, dos cenários dos chats e do
 * alerta. É sempre cheia (no dia em que ela foi feita era Lua nova: a de verdade nem apareceria).
 */
object MoonLogic {

    /** Centro da Lua, em fração da largura e da altura da tela: no alto, à direita, longe da esfera do Hélio. */
    const val X = 0.80f
    const val Y = 0.178f
    /** Raio, em fração da largura. */
    const val R = 0.08f

    /** Uma cratera: centro em fração do raio (−1..1, a partir do centro), raio em fração do raio e quanto escurece. */
    data class Crater(val x: Float, val y: Float, val r: Float, val a: Float)

    val CRATERS = listOf(
        Crater(-0.35f, -0.29f, 0.19f, 0.22f), Crater(0.21f, -0.52f, 0.11f, 0.18f), Crater(0.29f, 0.19f, 0.23f, 0.16f),
        Crater(-0.29f, 0.29f, 0.13f, 0.20f), Crater(0.03f, 0.56f, 0.08f, 0.18f), Crater(-0.61f, 0.0f, 0.08f, 0.14f),
    )

    /**
     * Quanto da Lua aparece na noite com grade ([first]) e na chuva ([second]), de 0 a 1.
     * [night] = quanto é noite (escuro), [dusk] = anoitecer, [plain] = fora dos cenários de fogo, cofre e tempestade,
     * [space], [rain] e [hole] = quanto cada fundo aparece, [special] = ondas, radar, malha e outros por cima, [alarm] = alerta.
     */
    fun mix(night: Float, dusk: Float, plain: Float, space: Float, rain: Float, hole: Float, special: Float, alarm: Boolean): Pair<Float, Float> {
        if (alarm) return 0f to 0f
        fun c(v: Float) = v.coerceIn(0f, 1f)
        val base = c(night) * c(1f - dusk) * c(plain) * c(1f - hole) * c(1f - 0.7f * special)
        val grid = base * c(1f - space) * c(1f - rain)
        val wet = c(rain) * c(1f - hole)
        return grid to wet
    }

    /** O brilho da Lua respira devagar (0,85..1), num ciclo do tempo [t] (0..1). */
    fun breath(t: Float): Float = 0.925f + 0.075f * sin(2f * PI.toFloat() * t)

    /**
     * Os tracinhos que cintilam no reflexo do chão: [n] tracinhos, de cima (0) a baixo (1). Para o tracinho [i] no
     * tempo [t]: a altura (0..1 do chão), a largura (fração da largura do reflexo naquela altura) e a força.
     */
    fun shimmer(i: Int, n: Int, t: Float): Triple<Float, Float, Float> {
        val tau = 2f * PI.toFloat()
        val y = ((i + 0.5f) / n + 0.012f * sin(tau * (t * 2f + i * 0.37f))).coerceIn(0f, 1f)
        val w = 0.55f + 0.45f * (0.5f + 0.5f * sin(tau * (t * 3f + i * 0.61f)))
        val a = (1f - 0.75f * y) * (0.6f + 0.4f * (0.5f + 0.5f * sin(tau * (t * 4f + i * 0.29f))))
        return Triple(y, w, a)
    }
}
