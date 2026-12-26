package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearLogicTest {
    private fun bt(addr: String, name: String?, rssi: Int, tracker: Tracker? = null, near: Boolean? = null, mine: Boolean = false, maker: String? = null) =
        RadarHit(addr, name, rssi, maker, tracker, near, mine)

    private fun net(ssid: String, level: Int, bands: List<String> = listOf("2,4 GHz"), sec: WifiSec = WifiSec.WPA2, twin: Boolean = false, current: Boolean = false) =
        WifiSpot(ssid, sec, level, 1, bands, current, twin)

    @Test
    fun tipoPeloQueOAparelhoAnuncia() {
        assertEquals(NearKind.TRACKER, NearLogic.kind(bt("A", null, -60, Tracker.APPLE)))
        assertEquals(NearKind.HEADPHONE, NearLogic.kind(bt("B", "Galaxy Buds2 Pro", -60)))
        assertEquals(NearKind.HEADPHONE, NearLogic.kind(bt("C", "Moondrop Pill", -60)))
        assertEquals(NearKind.WATCH, NearLogic.kind(bt("D", "Galaxy Watch6", -60)))
        assertEquals(NearKind.TV, NearLogic.kind(bt("E", "[TV] Samsung 7 Series", -60)))
        assertEquals(NearKind.CAR, NearLogic.kind(bt("F", "BMW 12345", -60)))
        assertEquals(NearKind.PHONE, NearLogic.kind(bt("G", "iPhone de Ana", -60)))
        assertEquals(NearKind.CAMERA, NearLogic.kind(bt("H", "V380 camera", -60)))
        assertEquals(NearKind.OTHER, NearLogic.kind(bt("I", null, -60)))
        assertEquals(NearKind.HOTSPOT, NearLogic.kind(net("iPhone de Ana", -50)))
        assertEquals(NearKind.HOTSPOT, NearLogic.kind(net("AndroidAP_1234", -50)))
        assertEquals(NearKind.CAMERA, NearLogic.kind(net("IPC_8F2A", -50)))
        assertEquals(NearKind.ROUTER, NearLogic.kind(net("IB Corretora-5G", -50)))
    }

    @Test
    fun distanciaEFaixas() {
        assertEquals(1f, NearLogic.btMeters(-59), 0.01f)
        assertTrue(NearLogic.btMeters(-80) > 5f)
        assertEquals(30f, NearLogic.btMeters(RadarLogic.NO_RSSI), 0f)
        assertTrue(NearLogic.wifiMeters(-40) <= 1f)
        assertTrue(NearLogic.wifiMeters(-70) in 8f..12f)
        assertEquals(NearRing.TOUCH, NearLogic.ring(0.5f))
        assertEquals(NearRing.CLOSE, NearLogic.ring(2f))
        assertEquals(NearRing.ROOM, NearLogic.ring(5f))
        assertEquals(NearRing.FAR, NearLogic.ring(12f))
        assertEquals("~1,2 m", NearLogic.fmt(1.2f))
        assertEquals("~45 cm", NearLogic.fmt(0.45f))
        assertEquals("~12 m", NearLogic.fmt(12.4f))
        assertEquals("+30 m", NearLogic.fmt(30f))
    }

    @Test
    fun juntaBluetoothEWifiDaFaixa() {
        val (items, out) = NearLogic.merge(
            listOf(bt("AA", "Galaxy Buds", -50, mine = true), bt("BB", null, -75, Tracker.APPLE, near = false), bt("CC", "TV sala", -85)),
            listOf(net("Casa", -45, current = true), net("Vizinho 5G", -60, listOf("5 GHz")), net("Dual", -70, listOf("2,4 GHz", "5 GHz")), net("Casa", -80, sec = WifiSec.OPEN, twin = true)),
        )
        assertEquals("rede só de 5 GHz fica fora da faixa", 1, out)
        // atenção primeiro (rastreador e clone), depois do mais perto para o mais longe
        assertEquals(listOf("BB", "wifi:Casa"), items.take(2).map { it.id })
        assertTrue(items[0].suspect && items[1].suspect && items[1].wifi)
        val rest = items.drop(2)
        assertEquals(rest.sortedBy { it.meters }, rest)
        assertTrue(items.any { it.id == "wifi:Dual" })
        assertTrue(items.none { it.id == "wifi:Vizinho 5G" })
        // linhas do card
        val r = NearLogic.row(1, items[0])
        assertTrue(r.first, r.first.startsWith("1. ⚠️"))
        assertTrue(r.second, r.second.contains("rastreador para conferir") && r.second.endsWith("Bluetooth"))
        assertTrue(NearLogic.row(2, items[1]).second.contains("possível rede clonada"))
        assertTrue(NearLogic.row(3, items.first { it.id == "AA" }).second.contains("seu"))
    }

    @Test
    fun quemLocalizarAndando() {
        val (items, _) = NearLogic.merge(listOf(bt("AA", "Buds", -50, mine = true), bt("CC", "TV", -70), bt("BB", null, -80, Tracker.SAMSUNG)), listOf(net("Casa", -40)))
        assertEquals("BB", NearLogic.walkTarget(items)!!.id)
        val (calm, _) = NearLogic.merge(listOf(bt("AA", "Buds", -50, mine = true), bt("CC", "TV", -70)), emptyList())
        assertEquals("CC", NearLogic.walkTarget(calm)!!.id)
        assertNull(NearLogic.walkTarget(NearLogic.merge(emptyList(), listOf(net("Casa", -40))).first))
    }

    @Test
    fun pontosNoRadar() {
        val (items, _) = NearLogic.merge(listOf(bt("BB", null, -60, Tracker.APPLE), bt("CC", "TV", -90)), listOf(net("Casa", -50)))
        val b = NearLogic.blips(items) { if (it == "BB") Bearing("BB", 90f, 30f, 2f, "andando", 0L) else null }
        assertEquals(3, b.size)
        assertEquals(2, b[0].level)
        assertEquals(90f, b[0].bearing!!, 0f)
        assertTrue(b.all { it.r in 0.3f..0.97f })
    }
}
