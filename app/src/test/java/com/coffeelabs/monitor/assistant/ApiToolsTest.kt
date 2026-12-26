package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiToolsTest {
    private val day = 86_400_000L
    private val now = 100 * day

    @Test fun trancaETolerancia() {
        assertFalse(ApiTools.idleLock(now, now - 119_000, busy = false))
        assertTrue(ApiTools.idleLock(now, now - 120_000, busy = false))
        assertFalse(ApiTools.idleLock(now, now - 600_000, busy = true))
        assertFalse(ApiTools.lockOnLeave(now, now - 30_000)) // acabou de chamar a porta de um app
        assertTrue(ApiTools.lockOnLeave(now, now - 61_000))
    }

    @Test fun faxinaSoDoQueEstaParadoHaTrintaDias() {
        val items = listOf(
            NetItem("CLIMA", "Clima", true, "", ""),
            NetItem("COTACAO", "Cotações", true, "", ""),
            NetItem("WIKIPEDIA", "Wikipédia", false, "", ""),
            NetItem("ATUALIZACAO", "Atualização do Hélio", true, "", ""),
            NetItem("GITHUB", "GitHub", true, "", ""),
        )
        val last = mapOf("CLIMA" to now - day, "COTACAO" to now - 40 * day, "ATUALIZACAO" to now - 90 * day)
        val base = mapOf("GITHUB" to now - 31 * day, "COTACAO" to now - 60 * day)
        // Clima foi usado ontem; Wikipédia já está desligada; Atualização nunca sai; GitHub ligado há 31 dias sem uso
        assertEquals(listOf("COTACAO", "GITHUB"), ApiTools.idle(items, last, base, now).map { it.id })
        // sem dado nenhum, não desliga
        assertTrue(ApiTools.idle(listOf(NetItem("X", "X", true, "", "")), emptyMap(), emptyMap(), now).isEmpty())
    }

    @Test fun diarioJuntaEOrdena() {
        val log = listOf(NetLog(now - 5000, "Clima", "api.open-meteo.com", null), NetLog(now - 1000, "Pesquisa profunda", "x.com", "aponta para rede interna"))
        val doors = listOf(ApiTools.DoorCall(now - 3000, "Spotify", "Tocar por busca", true, null))
        val d = ApiTools.diary(log, doors)
        assertEquals(listOf("Pesquisa profunda", "Spotify (porta do app)", "Clima"), d.map { it.title })
        assertFalse(d[0].ok)
        assertEquals("barrado: aponta para rede interna", d[0].detail)
    }

    @Test fun portasGuardadas() {
        var l = emptyList<ApiTools.DoorCall>()
        l = ApiTools.addDoor(l, ApiTools.DoorCall(now - 8 * day, "Velho", "x", true, null))
        l = ApiTools.addDoor(l, ApiTools.DoorCall(now, "Spo\ttify", "Tocar por busca", false, "o app não aceitou"))
        val back = ApiTools.decodeDoors(ApiTools.encodeDoors(l), now)
        assertEquals(1, back.size)
        assertEquals("Spo tify", back[0].app)
        assertEquals("o app não aceitou", back[0].why)
    }
}
