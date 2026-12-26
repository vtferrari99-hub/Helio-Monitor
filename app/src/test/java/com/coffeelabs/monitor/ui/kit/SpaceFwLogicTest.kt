package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

class SpaceFwLogicTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test fun solAPinoNaHoraCerta() {
        // véspera de Natal, 12h55 em São Paulo: sol sobre o Paraguai, no trópico de Capricórnio
        val (lat, lon) = SpaceFwLogic.subsolar(ms("2026-12-24T15:55:00Z"))
        assertEquals(-23.4, lat, 0.5)
        assertEquals(-58.8, lon, 1.0)
        // solstício de junho: sol no trópico de Câncer
        assertEquals(23.4, SpaceFwLogic.subsolar(ms("2026-06-21T12:00:00Z")).first, 0.5)
        // equinócio de março: sol no equador; ao meio-dia de Greenwich, perto do meridiano 0
        val (eqLat, eqLon) = SpaceFwLogic.subsolar(ms("2026-03-20T12:00:00Z"))
        assertEquals(0.0, eqLat, 0.6)
        assertEquals(0.0, eqLon, 3.0)
    }

    @Test fun cameraSemTorcer() {
        val (fwd, right, up) = SpaceFwLogic.basis()
        fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        assertEquals(1f, dot(fwd, fwd), 1e-4f)
        assertEquals(1f, dot(right, right), 1e-4f)
        assertEquals(1f, dot(up, up), 1e-4f)
        assertEquals(0f, dot(fwd, right), 1e-4f)
        assertEquals(0f, dot(fwd, up), 1e-4f)
        // o norte fica para cima na tela
        assertTrue(up[2] > 0.9f)
    }

    @Test fun telaLargaSoNoFoldAberto() {
        assertFalse(SpaceFwLogic.wide(411f, 891f)) // S25 FE
        assertFalse(SpaceFwLogic.wide(373f, 916f)) // Fold 6 fechado
        assertTrue(SpaceFwLogic.wide(884f, 1030f)) // Fold 6 aberto
        assertFalse(SpaceFwLogic.wide(400f, 0f))
    }

    @Test fun aberturaDoFold() {
        val a = SpaceFwLogic.unfold(0f)
        assertEquals(3.2f, a.globeScale, 1e-4f)
        assertEquals(0f, a.globeAlpha, 1e-4f)
        assertEquals(1f, a.closedAlpha, 1e-4f)
        val z = SpaceFwLogic.unfold(1f)
        assertEquals(1f, z.globeScale, 1e-4f)
        assertEquals(1f, z.globeAlpha, 1e-4f)
        assertEquals(0f, z.closedAlpha, 1e-4f)
        // a câmera só se afasta (o globo só diminui)
        var last = Float.MAX_VALUE
        for (i in 0..20) {
            val s = SpaceFwLogic.unfold(i / 20f).globeScale
            assertTrue(s <= last + 1e-5f)
            last = s
        }
    }

    @Test fun nuvensESolDentroDosLimites() {
        for (h in 0..96) assertTrue(SpaceFwLogic.cloudDrift(h * 3_600_000L) in 0f..1f)
        assertTrue(abs(SpaceFwLogic.cloudDrift(48 * 3_600_000L)) < 1e-4f)
        for (i in 0..20) assertTrue(SpaceFwLogic.sunBreath(i / 20f) in 0.54f..0.91f)
    }
}
