package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HoleIntroLogicTest {

    @Test fun quadrosEmSequencia() {
        assertEquals(HoleIntroLogic.FRAMES, HoleIntroLogic.HOLE.size)
        // em qualquer momento da sequência, algum quadro está à vista
        var t = 0f
        while (t < 2600f) {
            val shown = (0 until HoleIntroLogic.FRAMES).maxOf { HoleIntroLogic.alpha(it, t) }
            assertTrue("vazio em $t", shown > 0.4f || t < 5f)
            t += 10f
        }
        assertEquals(1f, HoleIntroLogic.alpha(0, 60f))
        assertEquals(0f, HoleIntroLogic.alpha(15, 100f))
        assertEquals(0f, HoleIntroLogic.alpha(15, 2900f))
    }

    @Test fun cresceGiraEAbre() {
        assertTrue(HoleIntroLogic.scale(0f) < HoleIntroLogic.scale(1100f))
        assertTrue(HoleIntroLogic.scale(2200f) > HoleIntroLogic.scale(2650f))
        assertTrue(HoleIntroLogic.turn(2650f) < HoleIntroLogic.turn(2000f))
        assertEquals(0f, HoleIntroLogic.flash(2000f))
        assertEquals(1f, HoleIntroLogic.flash(2450f))
        assertEquals(1f, HoleIntroLogic.cover(2000f))
        assertEquals(0f, HoleIntroLogic.cover(3000f))
        assertEquals(3000, HoleIntroLogic.TOTAL_MS)
    }

    @Test fun fundoEmParalaxe() {
        assertEquals(listOf(260, 120, 45), HoleIntroLogic.LAYERS.map { it.size })
        assertTrue(HoleIntroLogic.LAYERS.flatten().all { it.x in -1f..1f && it.y in -1f..1f && it.tint in 0..2 })
        // as de perto crescem mais que as de longe
        assertTrue(HoleIntroLogic.zoom(2, 2650f) > HoleIntroLogic.zoom(1, 2650f))
        assertTrue(HoleIntroLogic.zoom(1, 2650f) > HoleIntroLogic.zoom(0, 2650f))
        assertEquals(1f, HoleIntroLogic.zoom(2, 0f))
        assertEquals(HoleIntroLogic.zoom(2, 2650f), HoleIntroLogic.zoom(2, 3000f))
    }

    @Test fun jatosAteABorda() {
        // sem jato no começo e no fim; com jato quando os quadros 9 a 12 aparecem
        assertEquals(0f, HoleIntroLogic.jet(0f))
        assertEquals(0f, HoleIntroLogic.jet(2900f))
        val mid = (HoleIntroLogic.SEQ_MS.toFloat() / HoleIntroLogic.FRAMES) * 9.5f
        assertEquals(1f, HoleIntroLogic.jet(mid))
        for (t in 0..3000 step 50) {
            val w = HoleIntroLogic.jetWobble(t.toFloat(), 0)
            assertTrue(w in 0.85f..1.15f)
        }
        assertTrue(HoleIntroLogic.FEATHER in 0.05f..0.3f)
    }

    @Test fun quandoToca() {
        assertTrue(HoleIntroLogic.shouldPlay(true, fresh = true, userLeft = false))
        assertTrue(HoleIntroLogic.shouldPlay(true, fresh = false, userLeft = true))
        // girar a tela, escolher um arquivo, dar a digital: não é sair do Hélio
        assertTrue(!HoleIntroLogic.shouldPlay(true, fresh = false, userLeft = false))
        assertTrue(!HoleIntroLogic.shouldPlay(false, fresh = true, userLeft = true))
        assertEquals(4500, HoleIntroLogic.PLAY_MS)
    }
}
