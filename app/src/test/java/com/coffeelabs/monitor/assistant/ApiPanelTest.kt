package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiPanelTest {
    private val now = 1_800_000_000_000L
    private val items = listOf(
        NetItem("CLIMA", "Clima", true, "cidade", "api.open-meteo.com"),
        NetItem("COTACAO", "Cotações", false, "moeda", "api.coingecko.com"),
        NetItem("CEREBRO", "Cérebro do Hélio", false, "nada seu", "huggingface.co"),
    )
    private val log = listOf(
        NetLog(now - 5 * 60_000, "Clima", "api.open-meteo.com", null),
        NetLog(now - 2 * 3600_000, "Clima", "api.open-meteo.com", null),
        NetLog(now - 30 * 3600_000, "Clima", "api.open-meteo.com", null), // mais de 24 h: não conta
        NetLog(now - 60_000, "Cotações", "evil.com", "o site evil.com não está na lista do conector Cotações"),
    )

    @Test fun estadoDeCadaUma() {
        val rows = ApiPanel.rows(items, offline = false, log = log, now = now)
        val clima = rows.first { it.id == "CLIMA" }
        assertTrue(clima.on && clima.live)
        assertEquals("ligada", clima.state)
        assertEquals(2, clima.calls24h)
        assertEquals(now - 5 * 60_000, clima.lastUse)
        assertNull(clima.lastBlocked)
        val cot = rows.first { it.id == "COTACAO" }
        assertFalse(cot.on || cot.live)
        assertEquals("desligada", cot.state)
        assertEquals(0, cot.calls24h)
        assertTrue(cot.lastBlocked!!.contains("evil.com"))
        // o cérebro avisa que liga sozinho só no download
        assertTrue(rows.first { it.id == "CEREBRO" }.note!!.contains("download"))
    }

    @Test fun modoOfflineCortaTodas() {
        val ui = ApisUi(true, ApiPanel.rows(items, offline = true, log = log, now = now))
        assertTrue(ui.rows.none { it.live })
        assertEquals("cortada pelo modo offline", ui.rows.first { it.id == "CLIMA" }.state)
        assertEquals("desligada", ui.rows.first { it.id == "COTACAO" }.state)
        assertTrue("offline" in ApiPanel.summary(ui))
        assertEquals("1 de 3 ligadas", ApiPanel.summary(ApisUi(false, ApiPanel.rows(items, false, log, now))))
    }

    @Test fun ligarPedeDigitalDesligarNao() {
        assertTrue(ApiPanel.needsFingerprint(turningOn = true))
        assertFalse(ApiPanel.needsFingerprint(turningOn = false))
    }

    @Test fun usoEmUmaLinha() {
        val rows = ApiPanel.rows(items, false, log, now)
        assertEquals("Último uso há 5 min · 2 chamadas em 24 h", ApiPanel.usage(rows.first { it.id == "CLIMA" }, now))
        assertEquals("Sem uso nas últimas 24 h", ApiPanel.usage(rows.first { it.id == "COTACAO" }, now))
        assertEquals("agora", ApiPanel.age(now - 10_000, now))
        assertEquals("há 3 h", ApiPanel.age(now - 3 * 3600_000, now))
    }

    @Test fun pedidosQueAbremAAba() {
        for (s in listOf("abrir APIs", "APIs do Hélio", "apis", "ver as apis", "painel de APIs", "aba APIs", "chaves das APIs", "quais APIs estão ligadas?", "quais são as apis do hélio", "Hélio, abre as apis", "abrir conectores", "aba Conectores", "ver os conectores do helio", "painel de conectores"))
            assertTrue(s, ApiPanel.isAsk(ChatBook.norm(s)))
    }

    @Test fun naoRoubaOutrosPedidos() {
        for (s in listOf("apps", "abrir apps", "api do spotify", "o spotify tem api aberta?", "conectores", "desligar conector clima", "quais apps usam mais ram"))
            assertFalse(s, ApiPanel.isAsk(ChatBook.norm(s)))
    }
}
