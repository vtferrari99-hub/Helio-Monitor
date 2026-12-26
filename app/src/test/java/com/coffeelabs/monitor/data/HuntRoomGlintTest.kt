package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HuntRoomGlintTest {

    @Test fun cacaAoRastreador() {
        assertEquals(2, HuntLogic.level(-50))
        assertEquals(1, HuntLogic.level(-70))
        assertEquals(0, HuntLogic.level(-90))
        assertTrue(HuntLogic.beepGapMs(-50) < HuntLogic.beepGapMs(-85))
        assertEquals(1, HuntLogic.trend(-60f, -66f))
        assertEquals(-1, HuntLogic.trend(-70f, -62f))
        assertEquals(0, HuntLogic.trend(-60f, -61f))
        assertEquals(0, HuntLogic.trend(null, -61f))
        assertTrue("menos de um palmo" in HuntLogic.tip(-50, 0, 30, true))
        assertTrue("Não estou ouvindo" in HuntLogic.tip(null, 0, 0, false))
    }

    @Test fun mapaDoSinalAchaOPontoQuente() {
        val m = HuntMap(cell = 0.15f, minCount = 3)
        // andando em linha: o sinal fica mais forte perto de x = 1 m
        for (step in 0..20) {
            val x = step * 0.1f
            val rssi = -80 + (20 - (kotlin.math.abs(x - 1f) * 20).toInt())
            repeat(3) { m.add(x, 0f, 0f, rssi) }
        }
        val (hot, lift) = m.hot()!!
        assertEquals(1f, hot.x, 0.16f)
        assertTrue(lift >= 4f)
        assertEquals(0.5f, m.distanceTo(hot, hot.x + 0.3f, 0.4f, 0f), 0.01f)
        // tudo igual: não inventa ponto quente
        val flat = HuntMap()
        for (step in 0..10) repeat(3) { flat.add(step * 0.2f, 0f, 0f, -70) }
        assertNull(flat.hot())
        flat.clear()
        assertEquals(0, flat.size)
    }

    @Test fun reflexoPequenoEIsolado() {
        val w = 64; val h = 48
        val img = ByteArray(w * h) { 40 }
        // pontinho brilhante 2x2 em (20, 20)
        for (y in 20..21) for (x in 20..21) img[y * w + x] = 250.toByte()
        // mancha grande (lâmpada) em (45..58, 10..22): não conta
        for (y in 10..22) for (x in 45..58) img[y * w + x] = 255.toByte()
        val g = GlintLogic.find(img, w, h, w)
        assertEquals(1, g.size)
        assertEquals(20f, g.first().x, 1.5f)
        assertEquals(20f, g.first().y, 1.5f)
        assertTrue(GlintLogic.find(ByteArray(w * h) { 40 }, w, h, w).isEmpty())
    }

    @Test fun reflexoParadoViraMarcador() {
        val t = GlintTriangulator()
        val lens = floatArrayOf(0.5f, 0.2f, -1.5f)
        // câmera andando de lado: os raios apontam sempre para o mesmo ponto
        for (i in 0..5) {
            val o = floatArrayOf(-0.3f + i * 0.12f, 0f, 0f)
            t.add(o[0], o[1], o[2], lens[0] - o[0], lens[1] - o[1], lens[2] - o[2])
        }
        val spots = t.spots()
        assertEquals(1, spots.size)
        assertEquals(lens[0], spots[0].x, 0.03f)
        assertEquals(lens[2], spots[0].z, 0.03f)
        // brilho que muda de lugar a cada passo (reflexo de vidro): não confirma
        val moving = GlintTriangulator()
        for (i in 0..5) {
            val o = floatArrayOf(i * 0.12f, 0f, 0f)
            moving.add(o[0], o[1], o[2], 0f, (i % 2) * 0.5f - 0.25f, -1f)
        }
        assertTrue(moving.spots().isEmpty())
    }

    @Test fun varreduraDeQuarto() {
        assertTrue(RoomScanLogic.cameraSsid("HDWIFICAM-1234"))
        assertTrue(RoomScanLogic.cameraSsid("V380-12AB"))
        assertTrue(RoomScanLogic.cameraSsid("IPC_8812"))
        assertFalse(RoomScanLogic.cameraSsid("Camila 5G"))
        assertFalse(RoomScanLogic.cameraSsid("Hotel Campinas"))
        assertFalse(RoomScanLogic.cameraSsid(""))
        assertTrue(RoomScanLogic.cameraBtName("Mini_Cam_01"))
        assertFalse(RoomScanLogic.cameraBtName("Microsoft Mouse"))
        val net = RoomScanLogic.netFindings(listOf("Hotel Guest", "V380-12AB"), listOf("IPC 192.168.0.40"), true)
        assertEquals(2, net.size)
        assertTrue(net.all { it.level == 2 })
        assertEquals(0, RoomScanLogic.netFindings(listOf("Hotel Guest"), emptyList(), false).single().level)
        val tag = RadarHit("AA:01", null, -62, tracker = Tracker.APPLE, nearOwner = false)
        val cam = RadarHit("AA:02", "SpyCam_X", -70)
        val bt = RoomScanLogic.btFindings(listOf(tag, cam, RadarHit("AA:03", "Fone JBL", -50, mine = true)))
        assertEquals(listOf(1, 2), bt.map { it.level })
        assertEquals(1, RoomScanLogic.camFindings(0, false, 0).single().level) // passada não feita
        assertEquals(2, RoomScanLogic.camFindings(2, true, 300).first().level)
        assertEquals(0, RoomScanLogic.camFindings(0, false, 300).single().level)
        val all = RoomScanLogic.spots.map { it.id }.toSet()
        assertEquals(0, RoomScanLogic.lookFindings(all, emptySet()).single().level)
        assertEquals(2, RoomScanLogic.lookFindings(all - "fumaca", setOf("fumaca")).first().level)
        val (worst, line) = RoomScanLogic.verdict(net + bt)
        assertEquals(2, worst)
        assertTrue("levar a sério" in line)
        assertNotNull(RoomScanLogic.report(net).lines().firstOrNull { it.startsWith("🚨") })
    }
}
