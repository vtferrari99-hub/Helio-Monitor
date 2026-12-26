package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.102.0: velocidade das animações (Configurações → Animações), numa barra livre de 0,5x a 2x. */
class AnimSpeedLogicTest {

    @Test fun barraVaiDeMeioAoDobroDeCincoEmCinco() {
        assertEquals(50, AnimSpeedLogic.clamp(10))
        assertEquals(200, AnimSpeedLogic.clamp(999))
        assertEquals(125, AnimSpeedLogic.clamp(123))
        assertEquals(100, AnimSpeedLogic.clamp(100))
        // pontas e o Normal a 1/3 da barra
        assertEquals(50, AnimSpeedLogic.fromSlider(0f))
        assertEquals(200, AnimSpeedLogic.fromSlider(1f))
        assertEquals(100, AnimSpeedLogic.fromSlider(AnimSpeedLogic.toSlider(100)))
        assertEquals(1f / 3f, AnimSpeedLogic.toSlider(100), 0.0001f)
        // todo valor da barra volta igual
        for (p in 50..200 step 5) assertEquals(p, AnimSpeedLogic.fromSlider(AnimSpeedLogic.toSlider(p)))
        assertEquals(29, AnimSpeedLogic.SLIDER_STEPS)
    }

    @Test fun tempoSegueAVelocidade() {
        assertEquals(4500, AnimSpeedLogic.ms(4500, 100))
        assertEquals(2250, AnimSpeedLogic.ms(4500, 50))
        assertEquals(9000, AnimSpeedLogic.ms(4500, 200))
        assertEquals(255, AnimSpeedLogic.ms(340, 75))
        // nunca vira 0 (tween com 0 não anima) e 0 continua 0 (já era "na hora")
        assertEquals(1, AnimSpeedLogic.ms(1, 50))
        assertEquals(0, AnimSpeedLogic.ms(0, 200))
    }

    @Test fun molaMaisLentaTemRigidezMenor() {
        assertEquals(320f, AnimSpeedLogic.stiffness(320f, 100), 0.001f)
        assertEquals(80f, AnimSpeedLogic.stiffness(320f, 200), 0.001f)
        assertEquals(1280f, AnimSpeedLogic.stiffness(320f, 50), 0.001f)
        assertTrue(AnimSpeedLogic.stiffness(320f, 150) < 320f)
    }

    @Test fun barraGeralSoTemValorQuandoAsPartesSaoIguais() {
        assertEquals(50, AnimSpeedLogic.allValue(listOf(50, 50, 50, 50)))
        assertNull(AnimSpeedLogic.allValue(listOf(50, 100, 50, 50)))
        // valores fora da barra contam como a ponta mais perto
        assertEquals(200, AnimSpeedLogic.allValue(listOf(200, 900, 200, 200)))
    }

    @Test fun rotuloEJeito() {
        assertEquals("1x", AnimSpeedLogic.label(100))
        assertEquals("0,5x", AnimSpeedLogic.label(50))
        assertEquals("0,75x", AnimSpeedLogic.label(75))
        assertEquals("1,25x", AnimSpeedLogic.label(125))
        assertEquals("2x", AnimSpeedLogic.label(200))
        assertEquals("bem rápida", AnimSpeedLogic.feel(50))
        assertEquals("rápida", AnimSpeedLogic.feel(80))
        assertEquals("normal", AnimSpeedLogic.feel(100))
        assertEquals("calma", AnimSpeedLogic.feel(130))
        assertEquals("lenta", AnimSpeedLogic.feel(200))
        for (p in 50..200 step 5) assertTrue(AnimSpeedLogic.feel(p).isNotEmpty())
    }

    @Test fun segundosComVirgula() {
        assertEquals("4,5 s", AnimSpeedLogic.seconds(4500))
        assertEquals("2,25 s", AnimSpeedLogic.seconds(2250))
        assertEquals("9,0 s", AnimSpeedLogic.seconds(9000))
    }
}
