package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WhatsFxLogicTest {
    @Test fun temposEmOrdem() {
        val L = WhatsFxLogic
        assertTrue(L.SHRINK_END < L.CHARGE_END && L.CHARGE_END < L.STRIKE_END && L.STRIKE_END < 1f)
        assertEquals(0f, L.shrink(0f), 1e-4f)
        assertEquals(1f, L.shrink(L.SHRINK_END), 1e-4f)
        assertEquals(0f, L.strike(L.CHARGE_END), 1e-4f)
        assertEquals(1f, L.strike(L.STRIKE_END), 1e-4f)
        assertEquals(0f, L.arrive(L.STRIKE_END), 1e-4f)
        assertEquals(1f, L.arrive(1f), 1e-4f)
        // começa azul e termina verde
        assertEquals(0f, L.greenness(0.1f), 1e-4f)
        assertEquals(1f, L.greenness(0.6f), 1e-4f)
        // o pulo passa do fim e volta para 1
        assertTrue((0..20).map { L.overshoot(it / 20f) }.any { it > 1f })
        assertEquals(1f, L.overshoot(1f), 1e-4f)
        assertTrue(L.dim(0.5f) in 0.5f..0.61f)
    }

    @Test fun raioLigaAsPontasEmZigueZague() {
        val p = WhatsFxLogic.bolt(100f, 800f, 900f, 100f, n = 8, jitter = 40f, seed = 11)
        assertEquals(9, p.size)
        assertEquals(100f to 800f, p.first())
        assertEquals(900f to 100f, p.last())
        // pontos do meio saem da reta, para os dois lados, sem passar do limite
        val off = p.drop(1).dropLast(1).map { (x, y) ->
            // distância com sinal da reta (y = 800 - 0.875 (x - 100))
            ((x - 100f) * (100f - 800f) - (y - 800f) * (900f - 100f)) / Math.hypot(800.0, 700.0).toFloat()
        }
        assertTrue(off.any { it > 1f } && off.any { it < -1f })
        assertTrue(off.all { abs(it) <= 40.01f })
        // mesmo seed, mesmo desenho
        assertEquals(p, WhatsFxLogic.bolt(100f, 800f, 900f, 100f, n = 8, jitter = 40f, seed = 11))
        assertEquals(2, WhatsFxLogic.bolt(5f, 5f, 5f, 5f).size)
    }
}
