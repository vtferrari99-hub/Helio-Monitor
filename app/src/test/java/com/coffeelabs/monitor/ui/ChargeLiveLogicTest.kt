package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.ChargeLiveLogic.Now
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeLiveLogicTest {

    private val charging = Now(charging = true, ma = 4125, watts = 16.22, level = 26, capMah = 4687.5, fullInMs = 3_840_000)

    @Test fun linhasCarregando() {
        val r = ChargeLiveLogic.rows(charging).toMap()
        assertEquals("4125 mA", r["Entrando agora"])
        assertEquals("16,22 W", r["Potência"])
        assertEquals("88,0 %/h", r["Subindo"])
        assertEquals("26%", r["Bateria"])
        assertTrue(r.containsKey("Cheia em"))
    }

    @Test fun cheiaEmPeloRitmo() {
        // sem a conta do Android: (100 - 50) / 100 %/h = 30 min
        val n = Now(true, 5000, null, 50, 5000.0, null)
        assertEquals(1_800_000L, ChargeLiveLogic.fullIn(n))
        assertNull(ChargeLiveLogic.fullIn(Now(true, null, null, 50, null, null)))
        assertEquals("já está cheia", ChargeLiveLogic.rows(Now(true, 100, null, 100, 5000.0, null)).toMap()["Cheia em"])
    }

    @Test fun desconectado() {
        val r = ChargeLiveLogic.rows(Now(false, -380, 1.5, 70, 5000.0, null)).toMap()
        assertEquals("desconectado", r["Carregador"])
        assertEquals("380 mA", r["Saindo agora"])
        assertEquals(0f, ChargeLiveLogic.speed(Now(false, -380, null, 70, null, null)))
    }

    @Test fun velocidadeDaEnergia() {
        assertTrue(ChargeLiveLogic.speed(charging) > ChargeLiveLogic.speed(Now(true, 500, null, 50, null, null)))
        assertEquals(2.2f, ChargeLiveLogic.speed(Now(true, 20000, null, 50, null, null)))
        assertEquals(0.25f, ChargeLiveLogic.speed(Now(true, null, null, 50, null, null)))
    }

    @Test fun ultimoMinuto() {
        var h = emptyList<Int>()
        repeat(70) { h = ChargeLiveLogic.push(h, it) }
        assertEquals(60, h.size)
        assertEquals(69, h.last())
        assertEquals(0, ChargeLiveLogic.push(emptyList(), -200).single())
    }
}
