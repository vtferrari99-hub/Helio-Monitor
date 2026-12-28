package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechLogicTest {
    private val w = 600f
    private val h = 200f
    private val t = 27f
    private val r = 66f

    @Test fun oCorpoDeixaAFaixaDoRabichoLivre() {
        assertArrayEquals(floatArrayOf(0f, 0f, w, h - t), SpeechLogic.body(w, h, t, SpeechLogic.Tail.DOWN_LEFT), 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, w, h - t), SpeechLogic.body(w, h, t, SpeechLogic.Tail.DOWN_RIGHT), 0f)
        assertArrayEquals(floatArrayOf(0f, t, w, h), SpeechLogic.body(w, h, t, SpeechLogic.Tail.UP_LEFT), 0f)
    }

    @Test fun oRabichoDoHelioFicaEmbaixoAEsquerdaEApontaParaFora() {
        val p = SpeechLogic.tail(w, h, t, r, 12f, 54f, SpeechLogic.Tail.DOWN_LEFT)
        // a base fica na borda de baixo do corpo, depois do canto
        assertEquals(h - t, p[1], 0f); assertEquals(h - t, p[3], 0f)
        assertTrue(p[0] >= r && p[2] > p[0] && p[2] < w / 2)
        // a ponta fica no fim do balão, para a esquerda da base
        assertEquals(h, p[5], 0f)
        assertTrue(p[4] < p[0] && p[4] > 0f)
    }

    @Test fun oSeuEOEspelhoEODoAltoApontaParaCima() {
        val left = SpeechLogic.tail(w, h, t, r, 12f, 54f, SpeechLogic.Tail.DOWN_LEFT)
        val right = SpeechLogic.tail(w, h, t, r, 12f, 54f, SpeechLogic.Tail.DOWN_RIGHT)
        for (i in intArrayOf(0, 2, 4)) assertEquals(w - left[i], right[i], 0.001f)
        for (i in intArrayOf(1, 3, 5)) assertEquals(left[i], right[i], 0f)
        val up = SpeechLogic.tail(w, h, t, r, 12f, 54f, SpeechLogic.Tail.UP_LEFT)
        assertEquals(t, up[1], 0f)
        assertEquals(0f, up[5], 0f)
        assertEquals(left[4], up[4], 0f)
    }

    @Test fun balaoEstreitoEncolheOCantoEABaseSemSairDoCorpo() {
        val nw = 150f
        val nh = 90f
        val nr = SpeechLogic.radius(nw, nh, t, r)
        assertEquals((nh - t) / 2f, nr, 0f)
        val p = SpeechLogic.tail(nw, nh, t, nr, 12f, 54f, SpeechLogic.Tail.DOWN_LEFT)
        assertTrue(p[0] >= nr && p[2] <= nw - nr)
        assertTrue(p[4] >= 0f && p[4] <= p[0])
        // sem espaço nenhum, não dá conta negativa
        val z = SpeechLogic.tail(40f, 60f, t, SpeechLogic.radius(40f, 60f, t, r), 12f, 54f, SpeechLogic.Tail.DOWN_RIGHT)
        assertTrue(z.all { it.isFinite() && it >= 0f })
        assertEquals(0f, SpeechLogic.radius(100f, 10f, t, r), 0f)
    }
}
