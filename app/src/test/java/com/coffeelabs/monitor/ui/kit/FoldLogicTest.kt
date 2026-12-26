package com.coffeelabs.monitor.ui.kit

import com.coffeelabs.monitor.ui.kit.FoldLogic.Sharp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldLogicTest {

    @Test fun medidaDosCeus() {
        assertEquals(390f, FoldLogic.skyDp(1080, 2.6f, false), 0f)
        assertEquals(884f, FoldLogic.skyDp(1856, 2.1f, true), 1f)
        assertEquals(390f, FoldLogic.skyDp(1856, 0f, true), 0f)
    }

    @Test fun baixaOsQuadrosAntesDaNitidez() {
        val full = FoldLogic.START
        assertEquals(full, FoldLogic.adjust(full, 6f, 4, false))
        val half = FoldLogic.adjust(full, 14f, 4, false)
        assertEquals(Sharp(4, true), half)
        // a 30 quadros cabe: continua nítido
        assertEquals(half, FoldLogic.adjust(half, 14f, 4, false))
        assertEquals(Sharp(3, true), FoldLogic.adjust(half, 25f, 4, false))
        // nunca abaixo de 70%
        assertEquals(Sharp(2, true), FoldLogic.adjust(Sharp(2, true), 90f, 2, false))
        // bateria fraca ou quente: vai para 70% e 30 quadros
        assertEquals(Sharp(2, true), FoldLogic.adjust(full, 3f, 4, true))
        // esfriou: volta a subir
        assertEquals(Sharp(3, true), FoldLogic.adjust(Sharp(2, true), 5f, 4, false))
    }

    @Test fun quandoAbre() {
        assertTrue(FoldLogic.opened(false, true, true, 99_999, false))
        assertTrue(FoldLogic.opened(false, true, false, 2_000, false))
        assertFalse(FoldLogic.opened(false, true, false, 60_000, false))
        assertFalse(FoldLogic.opened(null, true, true, 0, false))
        assertFalse(FoldLogic.opened(true, true, true, 0, false))
        assertFalse(FoldLogic.opened(false, false, true, 0, false))
        assertFalse(FoldLogic.opened(false, true, true, 0, true))
        assertFalse(FoldLogic.big(411))
        assertTrue(FoldLogic.big(884))
    }

    @Test fun comecaNaTelaFechadaETerminaNitida() {
        val a = FoldLogic.frame(0f)
        assertEquals(1f, a.closedAlpha, 0f); assertEquals(0f, a.closedBlur, 0f); assertEquals(1f, a.dark, 0f); assertEquals(0f, a.hinge, 0f)
        for (z in listOf(FoldLogic.frame(1f), FoldLogic.frame(Float.NaN))) {
            assertEquals(0f, z.closedAlpha, 0f); assertEquals(0f, z.openBlur, 0f); assertEquals(1f, z.openScale, 0f)
            assertEquals(0f, z.dark, 0f); assertEquals(0f, z.hinge, 0f); assertEquals(0f, z.orbAlpha, 0f)
        }
        // sem pulos entre um quadro e o seguinte
        var last = a
        for (i in 1..200) {
            val f = FoldLogic.frame(i / 200f)
            assertTrue(kotlin.math.abs(f.closedBlur - last.closedBlur) < 2f)
            assertTrue(kotlin.math.abs(f.closedDx - last.closedDx) < 0.02f)
            assertTrue(f.openBlur <= last.openBlur + 1e-4f)
            last = f
        }
    }
}
