package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

class BearingLogicTest {

    @Test fun contasDeBussola() {
        assertEquals(350f, HeadingLogic.norm(-10f), 0.001f)
        assertEquals(20f, HeadingLogic.rel(10f, 350f), 0.001f)
        assertEquals(-20f, HeadingLogic.rel(350f, 10f), 0.001f)
        assertEquals(0f, HeadingLogic.rel(HeadingLogic.circMean(listOf(350f, 10f)), 0f), 0.01f)
        assertEquals("à sua frente", HeadingLogic.side(5f))
        assertEquals("à sua direita", HeadingLogic.side(90f))
        assertEquals("atrás de você", HeadingLogic.side(-175f))
        assertEquals("à frente, à esquerda", HeadingLogic.side(-40f))
        // ARCore: −Z é frente (0°), +X é direita (90°)
        assertEquals(0f, HeadingLogic.arYaw(0f, -1f), 0.01f)
        assertEquals(90f, HeadingLogic.arYaw(1f, 0f), 0.01f)
    }

    @Test fun azimutePelaMatrizDeRotacao() {
        // celular deitado, topo apontando para o leste: eixo Y do aparelho = leste
        val flatEast = floatArrayOf(
            0f, 1f, 0f,
            -1f, 0f, 0f,
            0f, 0f, 1f,
        )
        assertEquals(90f, HeadingLogic.azimuth(flatEast), 0.01f)
        // celular em pé, câmera de trás olhando para o norte: −Z do aparelho = norte, Y = para cima
        val upNorth = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f,
        )
        assertEquals(0f, HeadingLogic.azimuth(upNorth), 0.01f)
        assertEquals(0f, HeadingLogic.back(upNorth), 0.01f)
    }

    @Test fun giroAchaOLadoDoRastreador() {
        val spin = Spin()
        val tracker = 120f
        // de frente para o rastreador o sinal é mais forte; de costas, o corpo faz sombra
        for (i in 0 until 72) {
            val az = i * 5f
            val c = cos(Math.toRadians(HeadingLogic.rel(az, tracker).toDouble())).toFloat()
            spin.add(az, -70f + 8f * c)
        }
        assertEquals(360f, spin.coverage(), 0.01f)
        val r = spin.result()!!
        assertTrue("deu ${r.azimuth}", kotlin.math.abs(HeadingLogic.rel(r.azimuth, tracker)) <= 20f)
        assertTrue(r.contrast >= 10f)
        assertEquals(30f, r.spread, 0.01f)
        // meia volta: não dá resultado
        val half = Spin().apply { for (i in 0 until 36) add(i * 5f, -70f) }
        assertNull(half.result())
        // sem diferença entre os lados
        val flat = Spin().apply { for (i in 0 until 72) add(i * 5f, -70f) }
        assertNull(flat.result())
    }

    @Test fun distanciaCalibradaNoLugar() {
        // lugar que "come" mais sinal: n = 3,2, -62 dBm a 1 m
        val pts = listOf(0.3f, 0.5f, 0.8f, 1f, 1.5f, 2f, 3f).map { d -> d to (-62f - 32f * log10(d)) }
        val m = PathLoss.fit(pts)!!
        assertTrue(m.fitted)
        assertEquals(3.2f, m.n, 0.05f)
        assertEquals(-62f, m.a1m, 0.3f)
        assertEquals(2f, m.meters(-62f - 32f * log10(2f)), 0.05f)
        // poucos pontos ou distâncias iguais: fica o padrão
        assertNull(PathLoss.fit(pts.take(3)))
        assertNull(PathLoss.fit(List(8) { 1f to -60f }))
        assertEquals(1f, PathLoss.DEFAULT.meters(-59f), 0.01f)
        assertEquals("50 cm", PathLoss.fmt(0.5f))
        assertEquals("1,8 m", PathLoss.fmt(1.8f))
    }

    @Test fun imaEBluetoothNoMesmoLugar() {
        assertTrue(FusionLogic.samePlace(0f, 0f, 0f, 0.2f, 0.1f, 0f))
        assertFalse(FusionLogic.samePlace(0f, 0f, 0f, 0.5f, 0f, 0f))
        assertTrue(FusionLogic.magnetTag(300f, -58))
        assertFalse(FusionLogic.magnetTag(300f, -80))
        assertFalse(FusionLogic.magnetTag(30f, -50))
        assertFalse(FusionLogic.magnetTag(300f, null))
        // modo carro: o ponto com ímã forte e rastreador perto manda no resumo
        var s = CarSweep.fresh()
        s = s.measured(3f).measured(4f).measured(5f).measured(412f, -57).measured(2f).measured(2f).measured(2f)
        assertTrue(s.points[3].magnetTag)
        assertTrue(s.summary(), "rastreador com ímã" in s.summary() && "roda traseira esquerda" in s.summary())
    }

    @Test fun radarUsaADirecaoMedida() {
        val tag = RadarHit("AA:BB:CC:DD:EE:01", null, -70, tracker = Tracker.APPLE, nearOwner = false)
        val other = RadarHit("AA:BB:CC:DD:EE:02", "Fone", -50)
        BearingBook.clear()
        BearingBook.put(Bearing("aa:bb:cc:dd:ee:01", 200f, 30f, 2f, "giro", System.currentTimeMillis()))
        val blips = RadarLogic.blips(listOf(tag, other)) { BearingBook.get(it) }
        val b = blips.first { it.level == 2 }
        assertEquals(200f, b.bearing!!, 0.01f)
        assertTrue(b.r > RadarLogic.ring(-50)) // 2 m fica mais longe do centro que um sinal de -50
        assertNull(blips.first { it.level == 0 }.bearing)
        // velho demais: some
        BearingBook.put(Bearing("AA:BB:CC:DD:EE:01", 200f, 30f, 2f, "giro", 0L))
        assertNull(BearingBook.get("AA:BB:CC:DD:EE:01"))
        assertNotNull(RadarLogic.blips(listOf(tag)).firstOrNull())
        BearingBook.clear()
    }
}
