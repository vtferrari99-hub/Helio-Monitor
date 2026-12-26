package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiRadarLogicTest {
    private val wpa2 = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"
    private fun n(ssid: String, bssid: String, caps: String, level: Int = -60, freq: Int = 2437) = WifiSeen(ssid, bssid, caps, level, freq)

    @Test fun segurancaPeloAnuncio() {
        assertEquals(WifiSec.OPEN, WifiRadarLogic.security("[ESS]"))
        assertEquals(WifiSec.WEP, WifiRadarLogic.security("[WEP][ESS]"))
        assertEquals(WifiSec.WPA, WifiRadarLogic.security("[WPA-PSK-TKIP][ESS]"))
        assertEquals(WifiSec.WPA2, WifiRadarLogic.security(wpa2))
        assertEquals(WifiSec.WPA2, WifiRadarLogic.security("[WPA-PSK-TKIP][RSN-PSK-CCMP][ESS]"))
        assertEquals(WifiSec.WPA3, WifiRadarLogic.security("[RSN-SAE-CCMP][ESS]"))
        assertEquals(WifiSec.WPA3, WifiRadarLogic.security("[RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals(WifiSec.ENTERPRISE, WifiRadarLogic.security("[WPA2-EAP-CCMP][RSN-EAP-CCMP][ESS]"))
        assertEquals(WifiSec.OWE, WifiRadarLogic.security("[RSN-OWE-CCMP][ESS]"))
        assertEquals("2,4 GHz", WifiRadarLogic.band(2412)); assertEquals("5 GHz", WifiRadarLogic.band(5180)); assertEquals("6 GHz", WifiRadarLogic.band(5955)); assertEquals("", WifiRadarLogic.band(900))
        assertEquals("sinal forte", WifiRadarLogic.signal(-50)); assertEquals("sinal muito fraco", WifiRadarLogic.signal(-90))
    }

    @Test fun redeEmMalhaNaoEClone() {
        // a mesma rede em três pontos (malha), duas faixas, uma delas já com WPA3: é uma rede só, normal
        val (spots, hidden) = WifiRadarLogic.spots(
            listOf(n("Casa", "AA:01", wpa2, -48), n("Casa", "AA:02", wpa2, -66, 5180), n("Casa", "AA:03", "[RSN-PSK+SAE-CCMP][ESS]", -74, 5180), n("", "BB:01", wpa2), n("", "BB:02", "[ESS]")),
            currentBssid = "aa:02",
        )
        assertEquals(2, hidden)
        val casa = spots.single()
        assertEquals(3, casa.points); assertEquals(-48, casa.level); assertEquals(listOf("2,4 GHz", "5 GHz"), casa.bands)
        assertEquals(WifiSec.WPA3, casa.sec)
        assertTrue(casa.current); assertFalse(casa.twin); assertFalse(casa.weak)
    }

    @Test fun mesmoNomeSemSenhaEClone() {
        val (spots, _) = WifiRadarLogic.spots(
            listOf(n("Casa", "AA:01", wpa2, -50), n("Casa", "EE:99", "[ESS]", -40), n("Padaria", "CC:01", "[ESS]", -70), n("Vizinho", "DD:01", wpa2, -80), n("Antiga", "FF:01", "[WEP][ESS]", -85)),
            currentBssid = "AA:01",
        )
        // a clonada da SUA rede vem primeiro, depois as fracas, depois o resto
        assertEquals(listOf("Casa", "Padaria", "Antiga", "Casa", "Vizinho"), spots.map { it.ssid })
        val clone = spots[0]
        assertTrue(clone.twin && clone.twinOfCurrent && !clone.current); assertEquals(WifiSec.OPEN, clone.sec)
        val real = spots[3]
        assertTrue(real.current && !real.twin); assertEquals(WifiSec.WPA2, real.sec)
        assertTrue(spots[1].weak && !spots[1].twin) // rede aberta comum: fraca, mas não é clone de ninguém
        // sem saber em qual rede você está: continua sendo clone, só não diz que é da sua
        val (anon, _) = WifiRadarLogic.spots(listOf(n("Casa", "AA:01", wpa2), n("Casa", "EE:99", "[ESS]")), null)
        assertTrue(anon[0].twin && !anon[0].twinOfCurrent)
        // duas redes abertas de mesmo nome (rede de loja): nenhuma é clone
        assertFalse(WifiRadarLogic.spots(listOf(n("Loja", "A1", "[ESS]"), n("Loja", "A2", "[ESS]")), null).first.single().twin)
    }

    @Test fun pontosDoRadar() {
        val (spots, _) = WifiRadarLogic.spots(listOf(n("Casa", "AA:01", wpa2, -50), n("Casa", "EE:99", "[ESS]", -40), n("Padaria", "CC:01", "[ESS]", -70)), "AA:01")
        val blips = WifiRadarLogic.blips(spots)
        assertEquals(listOf(2, 1, 0), blips.map { it.level })
        // a mesma rede cai sempre no mesmo lugar; a clonada fica em outro ponto que a verdadeira
        assertEquals(blips, WifiRadarLogic.blips(spots))
        assertTrue(blips[0].seed != blips[2].seed)
        val many = (1..30).map { n("Rede $it", "00:$it", wpa2, -40 - it) }
        assertEquals(RadarLogic.MAX_BLIPS, WifiRadarLogic.blips(WifiRadarLogic.spots(many, null).first).size)
    }
}
