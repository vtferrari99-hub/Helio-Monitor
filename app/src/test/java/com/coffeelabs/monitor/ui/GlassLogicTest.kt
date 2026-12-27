package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.10.0: o vidro das Configurações (a cópia pequena da tela, desfocada uma vez só). */
class GlassLogicTest {

    @Test fun copiaPequena() {
        // Fold aberto e fechado: o lado maior vira 160 e a proporção fica
        assertEquals(137 to 160, GlassLogic.small(1856, 2160))
        assertEquals(65 to 160, GlassLogic.small(968, 2376))
        assertEquals(160 to 90, GlassLogic.small(1920, 1080))
        // nunca zero
        assertEquals(1 to 1, GlassLogic.small(0, 0))
        assertEquals(160 to 1, GlassLogic.small(4000, 3))
    }

    @Test fun corLisaContinuaLisa() {
        val w = 12; val h = 9
        val px = IntArray(w * h) { 0xFF336699.toInt() }
        GlassLogic.frost(px, w, h, vivid = 1f)
        assertTrue(px.all { it == 0xFF336699.toInt() })
    }

    @Test fun pontoClaroSeEspalha() {
        val w = 41; val h = 41
        val px = IntArray(w * h) { 0xFF000000.toInt() }
        px[20 * w + 20] = 0xFFFFFFFF.toInt()
        GlassLogic.frost(px, w, h, vivid = 1f)
        val mid = px[20 * w + 20] and 255
        val near = px[20 * w + 23] and 255
        val far = px[0] and 255
        // o ponto deixa de ser branco, clareia os vizinhos e não chega no canto
        assertTrue("meio $mid", mid in 1..60)
        assertTrue("vizinho $near", near in 1..mid)
        assertEquals(0, far)
        // continua opaco
        assertTrue(px.all { (it ushr 24) == 255 })
    }

    @Test fun coresMaisVivasSemEstourar() {
        val px = IntArray(4) { 0xFFC83232.toInt() }
        GlassLogic.frost(px, 2, 2)
        val r = (px[0] shr 16) and 255; val g = (px[0] shr 8) and 255
        assertTrue(r > 0xC8 && g < 0x32)
        val white = IntArray(4) { 0xFFFFFFFF.toInt() }
        GlassLogic.frost(white, 2, 2)
        assertEquals(0xFFFFFFFF.toInt(), white[0])
    }

    @Test fun tamanhoErradoNaoQuebra() {
        val px = IntArray(3)
        GlassLogic.frost(px, 10, 10)
        GlassLogic.frost(px, 0, 0)
        assertTrue(px.all { it == 0 })
    }
}
