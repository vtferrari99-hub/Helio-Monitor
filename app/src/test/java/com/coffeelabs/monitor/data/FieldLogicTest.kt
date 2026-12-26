package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class FieldLogicTest {

    @Test fun niveisEBarra() {
        assertEquals(0, FieldLogic.level(3f))
        assertEquals(1, FieldLogic.level(38f))
        assertEquals(2, FieldLogic.level(412f))
        assertEquals(0, FieldLogic.filled(0f))
        assertEquals(FieldLogic.SEGMENTS, FieldLogic.filled(5000f))
        // escala de log: os primeiros µT andam mais que os últimos
        assertTrue(FieldLogic.filled(38f) > FieldLogic.SEGMENTS / 2)
        assertTrue(FieldLogic.filled(10f) < FieldLogic.filled(38f))
        assertEquals(0, FieldLogic.segmentLevel(0))
        assertEquals(1, FieldLogic.segmentLevel(8))
        assertEquals(2, FieldLogic.segmentLevel(23))
    }

    @Test fun bipAceleraPerto() {
        assertNull(FieldLogic.beepGapMs(5f))
        val near = FieldLogic.beepGapMs(20f)!!
        val nearer = FieldLogic.beepGapMs(70f)!!
        assertTrue(nearer < near)
        assertEquals(120L, FieldLogic.beepGapMs(300f))
    }

    @Test fun baseEhAMedianaEConfereACampoDaTerra() {
        // um tranco no meio da calibração não estraga a base
        assertEquals(23f, FieldLogic.baseline(listOf(23f, 22.9f, 23.1f, 400f, 23f, 22.8f, 23.2f))!!, 0.01f)
        assertNull(FieldLogic.baseline(listOf(23f, 24f)))
        assertTrue(FieldLogic.baseOk(23f))
        assertFalse(FieldLogic.baseOk(140f))
        assertEquals(17f, FieldLogic.delta(40f, 23f), 0.001f)
        assertEquals(10f, FieldLogic.delta(13f, 23f), 0.001f) // ímã do outro lado também conta
    }

    @Test fun achaOs60HzDeFioLigado() {
        val rate = 400f
        val n = 200
        // 23 µT da Terra + 1,2 µT vibrando a 60 Hz
        val hum = FloatArray(n) { i -> 23f + 1.2f * sin(2 * PI * 60 * i / rate).toFloat() }
        val got = FieldLogic.hum(hum, rate)!!
        assertEquals(1.2f, got, 0.25f)
        // campo parado: quase nada em 60 Hz
        assertTrue(FieldLogic.hum(FloatArray(n) { 23f }, rate)!! < 0.05f)
        // celular que lê devagar (100 Hz) não consegue ver 60 Hz
        assertNull(FieldLogic.hum(hum, 100f))
        assertEquals(200f, FieldLogic.rate(201, 0L, 1_000_000_000L), 0.01f)
    }

    @Test fun varreduraDoCarro() {
        var s = CarSweep.fresh()
        assertEquals(7, s.points.size)
        assertEquals(1, s.now?.n)
        s = s.measured(4f).measured(6f).skip()
        assertEquals(4, s.now?.n)
        s = s.measured(412f).measured(20f).measured(3f).measured(2f)
        assertTrue(s.finished)
        assertEquals(listOf(4, 5), s.suspects().map { it.n })
        val text = s.summary()
        assertTrue(text, "ímã forte" in text && "roda traseira esquerda" in text && "sem medir" in text)
        // só variações leves (o aço do carro): não acusa ímã
        val light = CarSweep.fresh().let { var x = it; repeat(7) { x = x.measured(25f) }; x }
        assertTrue(light.summary(), "aço do carro" in light.summary())
        assertTrue("nada magnético" in CarSweep.fresh().let { var x = it; repeat(7) { x = x.measured(2f) }; x }.summary())
    }

    @Test fun mapaGuardaOMaiorPorCubinho() {
        val m = FieldMap(cell = 0.03f, max = 3)
        assertTrue(m.add(FieldCell(0f, 0f, 0f, 5f, null, 0f, 0f, 0f, 1)))
        assertFalse(m.add(FieldCell(0.01f, 0.01f, 0.01f, 300f, 0.8f, 1f, 0f, 0f, 2))) // mesmo cubinho
        assertFalse(m.add(FieldCell(0.02f, 0f, 0f, 10f, null, 0f, 0f, 0f, 3)))
        assertEquals(1, m.size)
        assertEquals(300f, m.peak(), 0.001f)
        assertNotNull(m.magnet())
        assertEquals(1, m.humCells().size)
        m.add(FieldCell(1f, 0f, 0f, 2f, null, 0f, 0f, 0f, 4))
        m.add(FieldCell(2f, 0f, 0f, 2f, null, 0f, 0f, 0f, 5))
        m.add(FieldCell(3f, 0f, 0f, 2f, null, 0f, 0f, 0f, 6)) // passou do limite: sai o mais antigo
        assertEquals(3, m.size)
        assertNull(m.magnet())
        assertTrue("3 ponto" in m.summary())
        m.clear()
        assertEquals(0, m.size)
    }
}
