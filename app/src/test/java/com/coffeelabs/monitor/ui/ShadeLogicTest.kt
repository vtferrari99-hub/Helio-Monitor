package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

class ShadeLogicTest {
    /** As sombras que o app usa: alcance, queda (dp) e escuro. Cartão "Agora", pop-up, som, tecla do som, Configurações. */
    private val used = listOf(Triple(8f, 6f, 0.55f), Triple(34f, 18f, 0.8f), Triple(28f, 16f, 0.8f), Triple(6f, 5f, 0.5f), Triple(6f, 5f, 0.7f), Triple(44f, 24f, 0.85f))
    private val densities = listOf(2f, 2.625f, 3f)

    /** Parte de uma curva normal que fica abaixo de [x] (aproximação de Abramowitz e Stegun, erro abaixo de 1e-7). */
    private fun below(x: Double): Double {
        val t = 1.0 / (1.0 + 0.2316419 * abs(x))
        val tail = exp(-x * x / 2) / sqrt(2 * Math.PI) * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
        return if (x >= 0) 1 - tail else tail
    }

    /** O escuro da sombra nova a [d] px para fora do lado da peça (longe dos cantos). */
    private fun side(s: ShadeLogic.Shade, d: Float): Double = s.alpha * below(((-s.left) - d).toDouble() / s.sigma)

    /** O escuro da pilha antiga de 12 camadas a [d] px para fora do lado da peça. */
    private fun oldSide(reach: Float, strength: Float, d: Float): Double {
        var through = 1.0
        for (i in 1..12) if (reach * i / 12f > d) through *= 1.0 - strength * 0.22 * (13 - i) / 12.0
        return 1 - through
    }

    /**
     * Uma linha aparece quando o escuro vem igual por vários pontos da tela e de repente pula: a queda de um ponto para
     * o vizinho muda de uma vez. Esta é a maior mudança de queda entre pontos vizinhos (0 = rampa perfeita).
     */
    private fun worstBreak(reach: Float, shade: (Float) -> Double): Double {
        var worst = 0.0
        var d = 0f
        while (d < reach * 1.3f) {
            worst = maxOf(worst, abs((shade(d) - shade(d + 1f)) - (shade(d + 1f) - shade(d + 2f))))
            d += 1f
        }
        return worst
    }

    @Test fun semLinhasNoDegrade() {
        for ((reach, drop, strength) in used) for (k in densities) {
            val s = ShadeLogic.of(300f * k, 200f * k, 18f * k, reach * k, drop * k, strength)
            var d = 0f
            while (d < reach * k * 1.3f) {
                assertTrue("a sombra só clareia para fora", side(s, d) >= side(s, d + 1f))
                d += 1f
            }
            val old = worstBreak(reach * k) { oldSide(reach * k, strength, it) }
            val new = worstBreak(reach * k) { side(s, it) }
            assertTrue("nova, alcance $reach em $k: $new", new < 0.02)
            // nas sombras grandes (pop-ups, som, Configurações) cada camada antiga tinha vários pontos de largura e
            // pulava 6% ou mais de uma vez (15 tons de 255): era a linha que aparecia. Nas curtas (6 a 8 dp) as
            // camadas tinham 1 ou 2 pontos e a linha quase não se via.
            if (reach >= 28f) {
                assertTrue("antiga, alcance $reach em $k: $old", old > 0.05)
                assertTrue("nova, alcance $reach em $k: $new", new < old / 10)
            }
        }
    }

    @Test fun mesmoEscuroEMesmoAlcanceDaAntiga() {
        for ((reach, drop, strength) in used) {
            val s = ShadeLogic.of(600f, 400f, 40f, reach * 2.625f, drop * 2.625f, strength)
            // o miolo: igual ao que as 12 camadas somavam
            assertEquals(oldSide(reach * 2.625f, strength, 0f), s.alpha.toDouble(), 0.001)
            // encostado na peça quase não muda; no fim do alcance já não se vê (menos de 1%)
            assertTrue(side(s, 0f) > s.alpha * 0.9)
            assertTrue(side(s, reach * 2.625f) < 0.01)
            // no meio do caminho fica perto da antiga
            assertEquals(oldSide(reach * 2.625f, strength, reach * 2.625f * 0.5f), side(s, reach * 2.625f * 0.5f), 0.08)
            // cai para baixo e quase não sobe: o retângulo começa abaixo do alto da peça e passa da base
            assertTrue(s.top > 0f && s.bottom > 400f - s.left)
        }
        assertEquals(0f, ShadeLogic.dark(0f), 0f)
        assertTrue(ShadeLogic.dark(0.55f) in 0.5f..0.6f)
    }

    @Test fun pecaBaixaNaoViraDoAvesso() {
        val s = ShadeLogic.of(120f, 20f, 10f, 100f, 50f, 0.8f)
        assertTrue(s.top <= 5f && s.bottom > s.top && s.right > s.left)
    }

    @Test fun placaDeVidro() {
        val s = ShadeLogic.tile(400f, 120f, 30f, 5f, 0.10f)
        // três camadas de 10% somavam 27,1%
        assertEquals(0.271f, s.alpha, 0.001f)
        assertTrue(s.top > 0f && s.bottom > 120f && s.left < 0f && s.right > 400f)
        assertEquals(0f, ShadeLogic.tile(400f, 120f, 30f, 5f, 0f).alpha, 0f)
    }

    @Test fun raioDoDesfoque() {
        // o Android faz sigma = 0,57735 × raio + 0,5
        assertEquals(10f, ShadeLogic.blurRadius(10f) * 0.57735f + 0.5f, 0.001f)
        assertTrue(ShadeLogic.blurRadius(0f) > 0f)
    }
}
