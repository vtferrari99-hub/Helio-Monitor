package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoonLogicTest {

    @Test fun ondeApareceALua() {
        // noite com grade: aparece inteira
        assertEquals(1f to 0f, MoonLogic.mix(1f, 0f, 1f, 0f, 0f, 0f, 0f, false))
        // chuva: fica só a da chuva
        assertEquals(0f to 1f, MoonLogic.mix(1f, 0f, 1f, 0f, 1f, 0f, 0f, false))
        // dia, anoitecer, espaço, buraco negro e alerta: some
        assertEquals(0f, MoonLogic.mix(0f, 0f, 1f, 0f, 0f, 0f, 0f, false).first)
        assertEquals(0f, MoonLogic.mix(1f, 1f, 1f, 0f, 0f, 0f, 0f, false).first)
        assertEquals(0f, MoonLogic.mix(1f, 0f, 1f, 1f, 0f, 0f, 0f, false).first)
        assertEquals(0f to 0f, MoonLogic.mix(1f, 0f, 1f, 0f, 1f, 1f, 0f, false))
        assertEquals(0f to 0f, MoonLogic.mix(1f, 0f, 1f, 0f, 1f, 0f, 0f, true))
        // fogo, cofre ou tempestade (plain = 0): some
        assertEquals(0f, MoonLogic.mix(1f, 0f, 0f, 0f, 0f, 0f, 0f, false).first)
    }

    @Test fun craterasDentroDaLua() {
        for (c in MoonLogic.CRATERS) assertTrue(kotlin.math.hypot(c.x, c.y) + c.r <= 0.95f)
        assertTrue(MoonLogic.X + MoonLogic.R < 1f && MoonLogic.Y > 0.1f)
    }

    @Test fun cintilaDentroDosLimites() {
        for (i in 0 until 11) for (t in 0..20) {
            val (y, w, a) = MoonLogic.shimmer(i, 11, t / 20f)
            assertTrue(y in 0f..1f && w in 0.5f..1f && a in 0f..1f)
        }
        for (t in 0..20) assertTrue(MoonLogic.breath(t / 20f) in 0.84f..1f)
    }
}
