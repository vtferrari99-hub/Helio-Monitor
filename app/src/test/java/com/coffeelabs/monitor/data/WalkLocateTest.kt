package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10

class WalkLocateTest {
    /** Sinal de um aparelho em ([tx], [ty]) medido em ([x], [y]): −59 dBm a 1 m, n = 2,5, com um ruído fixo. */
    private fun rssi(x: Float, y: Float, tx: Float, ty: Float, noise: Float = 0f) =
        (-59f - 25f * log10(hypot(x - tx, y - ty).coerceAtLeast(0.3f)) + noise)

    private val noise = floatArrayOf(1.5f, -2f, 0.5f, -1f, 2.5f, -0.5f, 1f, -2.5f, 0f, 2f, -1.5f, 1f)

    /** Caminho em L: 8 passos para o norte, depois 8 para o leste (0,7 m cada). */
    private fun lPath(tx: Float, ty: Float, n: Boolean = true): List<WalkSample> {
        val t = WalkTrack()
        var k = 0
        fun hear() { repeat(3) { t.hear(rssi(t.x, t.y, tx, ty, if (n) noise[k++ % noise.size] else 0f).toInt()) } }
        hear()
        repeat(8) { t.step(0f); hear() }
        repeat(8) { t.step(90f); hear() }
        t.flush()
        return t.samples()
    }

    @Test
    fun passosPeloAcelerometro() {
        val d = StepDetect()
        var steps = 0
        var t = 0L
        // 6 passos: sobe para 12 m/s² e volta para 8,5, a cada 500 ms
        repeat(6) {
            repeat(5) { t += 20; if (d.feed(t, 12f)) steps++ }
            repeat(20) { t += 20; if (d.feed(t, 8.5f)) steps++ }
        }
        assertEquals(6, steps)
        // parado (gravidade) não conta passo
        val still = StepDetect()
        assertFalse((0 until 200).any { still.feed(it * 20L, 9.81f) })
    }

    @Test
    fun caminhoPelaBussola() {
        val t = WalkTrack(stepLen = 1f)
        t.hear(-60); t.step(0f); t.hear(-61); t.step(90f); t.hear(-62); t.flush()
        val s = t.samples()
        assertEquals(3, s.size)
        assertEquals(0f, s[1].x, 0.01f); assertEquals(1f, s[1].y, 0.01f)
        assertEquals(1f, s[2].x, 0.01f); assertEquals(1f, s[2].y, 0.01f)
        assertEquals(2, t.steps)
    }

    @Test
    fun achaOAparelhoNoCaminhoEmL() {
        // aparelho a 3 m a leste e 2 m ao norte do começo; o caminho termina em (5,6; 5,6)
        val s = lPath(3f, 2f)
        val (fix, miss) = WalkLocate.locate(s)
        assertNull(miss)
        val f = fix!!
        val end = s.last()
        val realDist = hypot(3f - end.x, 2f - end.y)
        assertTrue("distância ${f.meters} x real $realDist", abs(f.meters - realDist) < 1.5f)
        // de (5,6; 5,6) para (3; 2): sudoeste
        val realAz = HeadingLogic.norm((Math.toDegrees(kotlin.math.atan2((3f - end.x).toDouble(), (2f - end.y).toDouble()))).toFloat())
        assertTrue("direção ${f.azimuth} x real $realAz", abs(HeadingLogic.rel(f.azimuth, realAz)) < 30f)
        assertFalse(f.mirror)
        assertTrue(f.radius in 0.5f..10f)
    }

    @Test
    fun caminhoRetoAvisaDosDoisLados() {
        val t = WalkTrack()
        repeat(14) { t.hear(rssi(t.x, t.y, 2f, 4f).toInt()); t.step(0f) }
        t.flush()
        val (fix, _) = WalkLocate.locate(t.samples())
        assertTrue(fix!!.mirror)
        assertTrue(WalkLocate.straight(t.samples()))
    }

    @Test
    fun motivosDeNaoDar() {
        assertEquals(WalkMiss.FEW, WalkLocate.locate(listOf(WalkSample(0f, 0f, -60f))).second)
        val short = (0 until 10).map { WalkSample(it * 0.1f, 0f, -60f - it) }
        assertEquals(WalkMiss.SHORT, WalkLocate.locate(short).second)
        val flat = (0 until 10).map { WalkSample(it * 0.7f, (it % 2) * 0.7f, -80f - (it % 2)) }
        assertEquals(WalkMiss.FLAT, WalkLocate.locate(flat).second)
    }

    @Test
    fun paraSozinhoQuandoBasta() {
        // aparelho perto do caminho: o sinal varia bastante, a curva tira a dúvida dos lados
        val s = lPath(0.5f, 3f, n = false)
        assertTrue(WalkLocate.enough(s, 18))
        assertFalse("poucos passos ainda", WalkLocate.enough(s, 10))
        assertFalse(WalkLocate.enough(s.take(5), 4))
        assertNotNull(WalkLocate.locate(s).first)
    }
}
