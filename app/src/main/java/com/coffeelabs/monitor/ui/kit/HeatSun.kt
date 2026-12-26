package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sign

/**
 * As contas do cenário do chat Firewall (1.58.0): um sol grande ao fundo, com volume (uma esfera girando devagar),
 * o calor tremendo no ar e o sol sempre de olho, varrendo o chão. Só matemática, sem Android, para dar para testar.
 * Todos os tempos [t] vão de 0 a 1 em laço e só entram em voltas inteiras, para o laço não ter emenda.
 */
object HeatSun {
    private const val TAU = (2.0 * PI).toFloat()

    /** Tamanho do sol em fração da largura da tela. */
    const val RADIUS = 0.42f

    /** Quanto o centro do sol fica acima do horizonte, em raios: a parte de baixo some atrás das colinas e quase todo o disco aparece. */
    const val LIFT = 0.35f

    /** Em quantas faixas o sol é cortado para o calor entortar cada uma de um jeito. */
    const val STRIPS = 140

    /**
     * Quanto a faixa do sol anda de lado por causa do calor, em fração do raio. [yFrac] = 0 no alto do sol, 1 no horizonte:
     * perto do chão o ar treme mais. Duas ondas de tamanhos diferentes, para não parecer uma senoide só.
     */
    fun shimmer(yFrac: Float, t: Float): Float {
        val y = yFrac.coerceIn(0f, 1f)
        val amp = 0.004f + 0.020f * y * y
        val a = sin(TAU * (y * 5f - t * 3f))
        val b = sin(TAU * (y * 13f + t * 5f))
        return amp * (0.7f * a + 0.3f * b)
    }

    /**
     * Um ponto da superfície do sol (longitude e latitude em radianos) depois de o sol girar [spin] voltas.
     * Devolve (x, y, mu) com x e y em fração do raio (y para baixo) e mu = quanto ele está de frente (1 no meio, 0 na borda),
     * ou null quando ele está do lado de trás. É o que dá o volume: as manchas andam, encolhem e apagam perto da borda.
     */
    fun project(lon: Float, lat: Float, spin: Float): FloatArray? {
        val l = lon + spin * TAU
        val z = cos(lat) * cos(l)
        if (z <= 0f) return null
        return floatArrayOf(cos(lat) * sin(l), -sin(lat), z)
    }

    /** Escurecimento da borda (como num sol de verdade): 1 no meio, mais fraco perto da borda. */
    fun limb(mu: Float): Float = 1f - 0.6f * (1f - mu.coerceIn(0f, 1f))

    /**
     * Para onde o sol está olhando: -1 (esquerda) a 1 (direita). Vai devagar de um lado ao outro e demora um pouco
     * em cada ponta, como quem vigia.
     */
    fun gaze(t: Float): Float {
        val s = sin(TAU * t)
        return sign(s) * abs(s).pow(0.6f)
    }

    /** Os grânulos da superfície: (longitude, latitude, tamanho 0..1), sorteados uma vez e sempre iguais. */
    val granules: List<FloatArray> = buildList {
        var seed = 0x5EED_5u
        fun next(): Float {
            seed = seed * 1103515245u + 12345u
            return ((seed shr 8) and 0xFFFFu).toFloat() / 65535f
        }
        repeat(96) {
            val lon = next() * TAU
            // mais grânulos perto do equador, como numa esfera vista de frente
            val lat = (next() * 2f - 1f) * 1.25f
            add(floatArrayOf(lon, lat, 0.4f + 0.6f * next()))
        }
    }

    /** As manchas solares: (longitude, latitude, tamanho em fração do raio). Ajudam a ver o sol girando. */
    val spots: List<FloatArray> = listOf(
        floatArrayOf(0.4f, 0.28f, 0.085f),
        floatArrayOf(2.6f, -0.22f, 0.065f),
        floatArrayOf(4.4f, 0.12f, 0.050f),
    )

    /** As colinas no horizonte (na frente do sol): (x em fração da largura, altura em dp). Da esquerda para a direita. */
    val farHills: List<FloatArray> = listOf(
        floatArrayOf(-0.10f, 0f), floatArrayOf(0.04f, 14f), floatArrayOf(0.16f, 22f), floatArrayOf(0.26f, 12f),
        floatArrayOf(0.38f, 18f), floatArrayOf(0.52f, 9f), floatArrayOf(0.64f, 20f), floatArrayOf(0.74f, 28f),
        floatArrayOf(0.86f, 16f), floatArrayOf(0.97f, 24f), floatArrayOf(1.10f, 0f),
    )
    val nearHills: List<FloatArray> = listOf(
        floatArrayOf(-0.10f, 0f), floatArrayOf(0.02f, 10f), floatArrayOf(0.12f, 6f), floatArrayOf(0.22f, 3f),
        floatArrayOf(0.70f, 2f), floatArrayOf(0.82f, 8f), floatArrayOf(0.92f, 13f), floatArrayOf(1.10f, 0f),
    )
}
