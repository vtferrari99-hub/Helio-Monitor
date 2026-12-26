package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.53.0: a transição do seletor de visual como água (gota, três ondas que freiam e somem). */
class RippleTest {

    @Test fun ondasSaemUmaAtrasDaOutraEFreiam() {
        val far = 1000f
        // no começo nada andou; no fim, a primeira onda cobre a tela
        for (i in 0 until Ripple.RINGS) assertEquals(0f, Ripple.radius(0f, i, far), 0.001f)
        assertEquals(far, Ripple.radius(1f, 0, far), 0.5f)
        // a segunda e a terceira saem depois e ficam atrás da primeira
        for (t in listOf(0.2f, 0.5f, 0.8f)) {
            assertTrue(Ripple.radius(t, 0, far) > Ripple.radius(t, 1, far))
            assertTrue(Ripple.radius(t, 1, far) > Ripple.radius(t, 2, far))
        }
        // como água: anda mais rápido no começo do que no fim
        val early = Ripple.radius(0.2f, 0, far) - Ripple.radius(0.1f, 0, far)
        val late = Ripple.radius(0.9f, 0, far) - Ripple.radius(0.8f, 0, far)
        assertTrue(early > late * 3f)
        // nunca anda para trás
        var last = -1f
        var t = 0f
        while (t <= 1f) { val r = Ripple.radius(t, 0, far); assertTrue(r >= last); last = r; t += 0.01f }
    }

    @Test fun somemNoFimEAGotaAfundaLogo() {
        for (i in 0 until Ripple.RINGS) {
            assertEquals(0f, Ripple.fade(1f, i), 0.001f)
            assertEquals(0f, Ripple.wobble(1f, i), 0.001f)
        }
        // antes de sair, a onda de trás não aparece
        assertEquals(0f, Ripple.fade(0.05f, 2), 0.001f)
        assertTrue(Ripple.fade(0.3f, 0) > Ripple.fade(0.3f, 2))
        assertEquals(1f, Ripple.drop(0f), 0.001f)
        assertEquals(0f, Ripple.drop(0.3f), 0.001f)
        assertTrue(Ripple.width(0) > Ripple.width(2) && Ripple.width(2) > 0f)
        assertTrue(Ripple.DURATION_MS in 1200..2600)
    }
}
