package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.NowLogic.Go
import com.coffeelabs.monitor.ui.NowLogic.Locks
import com.coffeelabs.monitor.ui.NowLogic.Now
import com.coffeelabs.monitor.ui.NowLogic.Tone
import com.coffeelabs.monitor.ui.HelioBarLogic.Net
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class NowLogicTest {

    private val sp = TimeZone.getTimeZone("America/Sao_Paulo")
    private val agora = 1_798_252_000_000L // 25/12/2026, 23h26 em São Paulo

    private fun tile(n: Now, go: Go) = NowLogic.tiles(n, agora, sp).first { it.go == go }

    @Test fun firewallNuncaDizQueProtegeParado() {
        val on = Now(ready = true, fwRunning = true, fwBlocked = 14)
        assertEquals("Ligado", tile(on, Go.FIREWALL).value)
        assertEquals("14 apps barrados", tile(on, Go.FIREWALL).note)
        assertEquals("1 app barrado", NowLogic.apps(1))
        val parado = Now(ready = true, fwRunning = false, fwBlocked = 14)
        assertEquals("Desligado", tile(parado, Go.FIREWALL).value)
        assertEquals(Tone.BAD, tile(parado, Go.FIREWALL).tone)
        assertTrue("barrados" !in tile(parado, Go.FIREWALL).note)
        assertEquals("desligado: sem proteção", NowLogic.line("chat:firewall", parado, Locks())?.text)
        assertEquals("Geral", tile(Now(ready = true, fwRunning = true, fwTotal = true), Go.FIREWALL).value)
        assertEquals("Lendo…", tile(Now(), Go.FIREWALL).value)
    }

    @Test fun alertas() {
        val dois = Now(ready = true, alerts = 2, alertAt = agora - 2 * 3_600_000L)
        assertEquals("2 para ver", tile(dois, Go.ALERTAS).value)
        assertEquals("o último às 21h26", tile(dois, Go.ALERTAS).note)
        assertEquals("2", NowLogic.badge("chat:alertas", dois))
        assertNull(NowLogic.badge("chat:firewall", dois))
        assertEquals("9+", NowLogic.badge("chat:alertas", dois.copy(alerts = 30)))
        assertEquals("nada suspeito", tile(dois.copy(alerts = 0), Go.ALERTAS).note)
        // memórias trancadas: nem a quantidade aparece
        val trancado = dois.copy(locked = true)
        assertEquals("Trancado", tile(trancado, Go.ALERTAS).value)
        assertNull(NowLogic.badge("chat:alertas", trancado))
        assertNull(NowLogic.line("chat:alertas", trancado, Locks()))
    }

    @Test fun quando() {
        assertEquals("o último foi ontem", NowLogic.whenText(agora - 24 * 3_600_000L, agora, sp))
        assertEquals("o último faz 5 dias", NowLogic.whenText(agora - 5 * 86_400_000L, agora, sp))
        assertEquals("", NowLogic.whenText(0L, agora, sp))
        assertEquals("", NowLogic.whenText(agora + 3_600_000L, agora, sp))
    }

    @Test fun bateriaERede() {
        assertEquals(Tone.BAD, tile(Now(ready = true, battery = 14), Go.BATERIA).tone)
        assertEquals("hora de carregar", tile(Now(ready = true, battery = 14), Go.BATERIA).note)
        assertEquals("carregando", tile(Now(ready = true, battery = 14, charging = true), Go.BATERIA).note)
        assertEquals("economia ligada", tile(Now(ready = true, battery = 60, saving = true), Go.BATERIA).note)
        assertEquals("Wi-Fi desligado", tile(Now(ready = true, net = Net.DADOS, wifiOn = false), Go.REDE).note)
        assertEquals("Wi-Fi", tile(Now(ready = true, net = Net.WIFI, wifiOn = true), Go.REDE).value)
        assertEquals("fora do Wi-Fi", NowLogic.line("chat:casa", Now(ready = true, net = Net.DADOS), Locks())?.text)
    }

    @Test fun cofresSoDizemSeEstaoAbertos() {
        val n = Now(ready = true)
        assertEquals("trancada", NowLogic.line("chat:wallet", n, Locks())?.text)
        assertEquals("valores escondidos", NowLogic.line("chat:wallet", n, Locks(wallet = true))?.text)
        assertEquals("trancadas", NowLogic.line("vault", n, Locks())?.text)
        assertEquals("abre com a digital", NowLogic.line("apis", n, Locks())?.text)
        assertNull("chat criado por você: só o nome", NowLogic.line("chat:viagem", n, Locks()))
    }

    @Test fun estadoDoHelio() {
        assertEquals("bateria em 14%", NowLogic.mood("atento: bateria em 14%"))
        assertEquals("aparelho em risco", NowLogic.mood("atenção: aparelho em risco"))
        assertEquals("monitorando ao vivo", NowLogic.mood("monitorando ao vivo"))
        assertEquals(true, NowLogic.line("chat:geral", Now(), Locks(), "bateria em 14%", true)?.warn)
    }

    @Test fun textoCurtoDoCartaoCompacto() {
        // 2.9.0: o cartão tem 98 dp; o valor cabe em 10 letras e a linha de baixo em 12
        val casos = listOf(
            Now(), Now(ready = true), Now(ready = true, fwRunning = true, fwBlocked = 1), Now(ready = true, fwRunning = true, fwTotal = true),
            Now(ready = true, fwBlocked = 3), Now(ready = true, locked = true), Now(ready = true, alerts = 0), Now(ready = true, alerts = 4),
            Now(ready = true, alerts = 2, alertAt = agora - 3_600_000L), Now(ready = true, alerts = 2, alertAt = agora - 86_400_000L * 40),
            Now(ready = true, battery = 12), Now(ready = true, battery = 80, saving = true), Now(ready = true, battery = 100, charging = true),
            Now(ready = true, net = HelioBarLogic.Net.DADOS, wifiOn = false), Now(ready = true, net = HelioBarLogic.Net.NADA), Now(ready = true, net = HelioBarLogic.Net.WIFI),
            Now(ready = true, fwRunning = true, fwBlocked = 120),
        )
        for (n in casos) for (t in NowLogic.tiles(n, agora, sp)) {
            assertTrue(NowLogic.compact(t.value), NowLogic.compact(t.value).length <= 10)
            assertTrue(NowLogic.compact(t.note), NowLogic.compact(t.note).length <= 12)
        }
        assertEquals("2 barrados", NowLogic.compact(NowLogic.apps(2)))
        assertEquals("1 barrado", NowLogic.compact(NowLogic.apps(1)))
        assertEquals("nada barrado", NowLogic.compact(NowLogic.apps(0)))
        assertEquals("ontem", NowLogic.compact("o último foi ontem"))
        assertEquals("faz 5 dias", NowLogic.compact("o último faz 5 dias"))
        // o que não tem forma curta fica como está
        assertEquals("conectado", NowLogic.compact("conectado"))
    }

    @Test fun cabeNoCartao() {
        val casos = listOf(Now(), Now(ready = true), Now(ready = true, fwRunning = true, fwBlocked = 120, alerts = 99, alertAt = agora - 86_400_000L * 40, battery = 100, charging = true))
        for (n in casos) for (t in NowLogic.tiles(n, agora, sp)) {
            assertTrue(t.value, t.value.length <= 11)
            assertTrue(t.note, t.note.length <= 28)
            assertTrue(t.short, t.short.length <= 9)
        }
    }
}
