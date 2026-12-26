package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.TrustLogic.Dns
import com.coffeelabs.monitor.data.TrustLogic.Kind
import com.coffeelabs.monitor.data.TrustLogic.Level
import com.coffeelabs.monitor.data.TrustLogic.Now
import com.coffeelabs.monitor.data.TrustLogic.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustLogicTest {
    private val casa = Spot("Casa", setOf("aa:bb:cc:dd:ee:ff"), 2)
    private fun level(n: Now) = TrustLogic.judge(n, listOf(casa)).level

    @Test fun casaEDadosSaoConfiaveis() {
        assertEquals(Level.CONFIAVEL, level(Now(Kind.WIFI, "\"Casa\"", "AA:BB:CC:DD:EE:FF", 2)))
        assertEquals(Level.DADOS, level(Now(Kind.CELL)))
        assertEquals(Level.SEM_REDE, level(Now(Kind.NONE)))
        // força da senha desconhecida (Android antigo) não derruba a confiança
        assertEquals(Level.CONFIAVEL, level(Now(Kind.WIFI, "Casa", "aa:bb:cc:dd:ee:ff", -1)))
    }

    @Test fun naDuvidaOWifiNaoEConfiavel() {
        // clone: mesmo nome, outro ponto de acesso
        assertEquals(Level.ESTRANHA, level(Now(Kind.WIFI, "Casa", "11:22:33:44:55:66", 2)))
        // clone com senha mais fraca que a de casa
        assertEquals(Level.ESTRANHA, level(Now(Kind.WIFI, "Casa", "aa:bb:cc:dd:ee:ff", 0)))
        // o Android escondeu o nome ou o ponto de acesso (falta a localização)
        assertEquals(Level.ESTRANHA, level(Now(Kind.WIFI, "Casa", "02:00:00:00:00:00", 2)))
        assertEquals(Level.ESTRANHA, level(Now(Kind.WIFI, "<unknown ssid>", "aa:bb:cc:dd:ee:ff", 2)))
        assertEquals(Level.ESTRANHA, level(Now(Kind.WIFI, "Shopping", "aa:bb:cc:dd:ee:ff", 2)))
    }

    @Test fun cortaSoForaDaRedeConfiavelESemLiberacao() {
        assertEquals(setOf("nu"), TrustLogic.cut(setOf("nu"), Level.ESTRANHA, 0L, 1_000L))
        assertTrue(TrustLogic.cut(setOf("nu"), Level.ESTRANHA, 5_000L, 1_000L).isEmpty())
        assertTrue(TrustLogic.cut(setOf("nu"), Level.CONFIAVEL, 0L, 1_000L).isEmpty())
        assertTrue(TrustLogic.cut(setOf("nu"), Level.DADOS, 0L, 1_000L).isEmpty())
        assertEquals(setOf("nu"), TrustLogic.cut(setOf("nu"), Level.SEM_REDE, 0L, 1_000L))
    }

    @Test fun redeDeAgora() {
        assertEquals(Kind.CELL, TrustLogic.pick(listOf(Kind.WIFI to false, Kind.CELL to true)))
        assertEquals(Kind.WIFI, TrustLogic.pick(listOf(Kind.WIFI to true, Kind.CELL to true)))
        assertEquals(Kind.WIFI, TrustLogic.pick(listOf(Kind.WIFI to false)))
        assertEquals(Kind.NONE, TrustLogic.pick(emptyList()))
    }

    @Test fun marcarGuardaPontosESenhaMaisForte() {
        val m = TrustLogic.mark(listOf(casa), Now(Kind.WIFI, "Casa", "11:22:33:44:55:66", 3))!!
        assertEquals(setOf("aa:bb:cc:dd:ee:ff", "11:22:33:44:55:66"), m.single().bssids)
        assertEquals(3, m.single().strength)
        assertEquals(m, TrustLogic.decode(TrustLogic.encode(m)))
        assertNull(TrustLogic.mark(emptyList(), Now(Kind.CELL)))
        assertNull(TrustLogic.mark(emptyList(), Now(Kind.WIFI, "Casa", "02:00:00:00:00:00", 2)))
        assertTrue(TrustLogic.forget(m, "Casa").isEmpty())
    }

    @Test fun dnsPrivado() {
        assertEquals(Dns.ATIVO, TrustLogic.dns(true, null))
        assertEquals(Dns.DESLIGADO, TrustLogic.dns(false, null))
        assertEquals(Dns.BLOQUEADO, TrustLogic.dns(false, "dns.google"))
        assertNull(TrustLogic.dnsNote(Dns.ATIVO))
        assertNotNull(TrustLogic.dnsNote(Dns.BLOQUEADO))
    }
}
