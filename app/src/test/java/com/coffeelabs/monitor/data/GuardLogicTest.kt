package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardLogicTest {
    private val min = 60_000L
    private val hour = 60 * min

    // ---------- DNS ----------

    @Test fun dnsSoMudaQuandoNenhumDosNovosEraDosAntigos() {
        assertTrue(GuardLogic.dnsChanged(listOf("192.168.0.1"), listOf("45.90.28.1")))
        assertTrue(GuardLogic.dnsChanged(listOf("192.168.0.1", "8.8.8.8"), listOf("10.0.0.5", "10.0.0.6")))
        // mesma lista em outra ordem, ou um reserva a mais: não é troca
        assertFalse(GuardLogic.dnsChanged(listOf("192.168.0.1", "8.8.8.8"), listOf("8.8.8.8", "192.168.0.1")))
        assertFalse(GuardLogic.dnsChanged(listOf("192.168.0.1"), listOf("192.168.0.1", "1.1.1.1")))
        // sem DNS guardado (primeira vez) ou sem DNS agora: nada a comparar
        assertFalse(GuardLogic.dnsChanged(emptyList(), listOf("192.168.0.1")))
        assertFalse(GuardLogic.dnsChanged(listOf("192.168.0.1"), emptyList()))
        // IPv6 muda sozinho com a operadora: fica de fora
        assertFalse(GuardLogic.dnsChanged(listOf("192.168.0.1", "2804:14d::1"), listOf("192.168.0.1", "2804:99::7")))
        assertFalse(GuardLogic.dnsChanged(listOf("2804:14d::1"), listOf("2804:99::7")))
        assertEquals(listOf("1.1.1.1", "192.168.0.1"), GuardLogic.ipv4(listOf(" 192.168.0.1 ", "fe80::1", "1.1.1.1", "192.168.0.1")))
    }

    // ---------- tentativas ----------

    private fun att(addr: String, kind: BtAttempt.Kind, at: Long, name: String = "Fone X") = BtAttempt(addr, name, "fone/caixa de som", kind, at)

    @Test fun tentativasNaoRepetemNemPassamDeSeteDias() {
        val t0 = 100 * 24 * hour
        var list = GuardLogic.addAttempt(emptyList(), att("AA:01", BtAttempt.Kind.PAIR_ASK, t0))
        // o mesmo aparelho pedindo de novo em 1 min é a mesma tentativa; outro tipo de evento entra
        list = GuardLogic.addAttempt(list, att("AA:01", BtAttempt.Kind.PAIR_ASK, t0 + min))
        assertEquals(1, list.size)
        list = GuardLogic.addAttempt(list, att("AA:01", BtAttempt.Kind.PAIR_FAIL, t0 + min))
        list = GuardLogic.addAttempt(list, att("AA:01", BtAttempt.Kind.PAIR_ASK, t0 + 5 * min))
        assertEquals(3, list.size)
        assertEquals(t0 + 5 * min, list.first().at) // mais recente primeiro
        // 8 dias depois: as antigas saem
        list = GuardLogic.addAttempt(list, att("BB:02", BtAttempt.Kind.CONNECT_UNPAIRED, t0 + 8 * 24 * hour))
        assertEquals(listOf("BB:02"), list.map { it.addr })
        assertTrue(GuardLogic.recentAttempts(list, t0 + 16 * 24 * hour).isEmpty())
        // nunca passa de 40
        var many = emptyList<BtAttempt>()
        for (i in 0 until 60) many = GuardLogic.addAttempt(many, att("CC:%02d".format(i), BtAttempt.Kind.PAIR_DONE, t0 + i * 3 * min))
        assertEquals(40, many.size)
    }

    @Test fun tentativaVaiEVoltaDoTexto() {
        // nome com "|" e quebra de linha não pode estragar o registro
        val a = BtAttempt("AA:BB:CC:DD:EE:FF", "Caixa | da\nsala", "fone/caixa de som", BtAttempt.Kind.CONNECT_UNPAIRED, 1234L)
        val back = GuardLogic.decodeAttempt(GuardLogic.encodeAttempt(a))!!
        assertEquals("Caixa   da sala", back.name)
        assertEquals(a.copy(name = back.name), back)
        assertNull(GuardLogic.decodeAttempt("lixo"))
        assertNull(GuardLogic.decodeAttempt("AA|NAO_EXISTE|1|tipo|nome"))
        assertNull(GuardLogic.decodeAttempt("AA|PAIR_ASK|x|tipo|nome"))
        assertEquals("agora", GuardLogic.ago(1000, 1000)); assertEquals("há 5 min", GuardLogic.ago(0, 5 * min))
        assertEquals("há 3 h", GuardLogic.ago(0, 3 * hour)); assertEquals("há 3 dias", GuardLogic.ago(0, 72 * hour))
    }

    // ---------- guarda de rastreadores ----------

    private fun tag(addr: String = "T1", rssi: Int = -60, mine: Boolean = false, near: Boolean? = false) =
        RadarHit(addr, null, rssi, "Apple", Tracker.APPLE, near, mine)

    @Test fun rastreadorSoViraAvisoSeSeguirEmMaisDeUmLugar() {
        val casa = GuardLogic.placeKey("Casa")
        val rua = GuardLogic.placeKey(null)
        assertEquals("movel", rua); assertTrue(casa.startsWith("w")); assertFalse("Casa" in casa)
        assertEquals(casa, GuardLogic.placeKey(" Casa ")); assertFalse(casa == GuardLogic.placeKey("Trabalho"))

        // parado em casa ao lado do rastreador do vizinho: muitas conferências, um lugar só → não avisa
        var s = emptyList<GuardSight>()
        for (i in 0..5) s = GuardLogic.mergeSights(s, listOf(tag()), casa, i * 15 * min)
        assertEquals(6, s.single().count); assertEquals(setOf(casa), s.single().places)
        assertTrue(GuardLogic.followers(s, listOf(tag())).isEmpty())

        // saiu de casa e ele veio junto: segundo lugar → avisa
        s = GuardLogic.mergeSights(s, listOf(tag()), rua, 6 * 15 * min)
        val f = GuardLogic.followers(s, listOf(tag())).single()
        assertEquals("T1", f.first.addr); assertEquals(7, f.second.count); assertEquals(2, f.second.places.size)

        // longe (sinal fraco) agora: não é com você
        assertTrue(GuardLogic.followers(s, listOf(tag(rssi = -90))).isEmpty())
        // seu, ou com o dono por perto: nunca
        assertTrue(GuardLogic.followers(s, listOf(tag(mine = true))).isEmpty())
        assertTrue(GuardLogic.followers(s, listOf(tag(near = true))).isEmpty())
    }

    @Test fun poucasConferenciasOuPoucoTempoNaoAvisam() {
        val a = GuardLogic.placeKey("Casa"); val b = GuardLogic.placeKey(null)
        // duas conferências em dois lugares: ainda é pouco
        var s = GuardLogic.mergeSights(emptyList(), listOf(tag()), a, 0)
        s = GuardLogic.mergeSights(s, listOf(tag()), b, 30 * min)
        assertTrue(GuardLogic.followers(s, listOf(tag())).isEmpty())
        // três conferências, mas em 10 min: cruzou com alguém na rua
        var q = GuardLogic.mergeSights(emptyList(), listOf(tag()), a, 0)
        q = GuardLogic.mergeSights(q, listOf(tag()), b, 5 * min)
        q = GuardLogic.mergeSights(q, listOf(tag()), b, 10 * min)
        assertTrue(GuardLogic.followers(q, listOf(tag())).isEmpty())
        // aparelho comum e rastreador seu não entram na memória da guarda
        val none = GuardLogic.mergeSights(emptyList(), listOf(RadarHit("X", "Fone", -50), tag("T2", mine = true)), a, 0)
        assertTrue(none.isEmpty())
        // some depois de 48 h sem aparecer
        assertTrue(GuardLogic.mergeSights(s, emptyList(), a, 30 * min + 49 * hour).isEmpty())
    }

    @Test fun vistoVaiEVoltaDoTexto() {
        val g = GuardSight("AA:BB", Tracker.SAMSUNG, 10L, 99L, 4, setOf("w1a2b", "movel"), -58)
        assertEquals(g, GuardLogic.decodeSight(GuardLogic.encodeSight(g)))
        assertNull(GuardLogic.decodeSight("AA|APPLE|1|2|3"))
        assertNull(GuardLogic.decodeSight("AA|NADA|1|2|3|-50|w1"))
    }

    // ---------- modo discreto ----------

    @Test fun nomeDoAparelhoQueDizDeQuemE() {
        for (n in listOf("Galaxy S25 FE de Ana", "Ana's S25", "Celular do João", "iPhone da Maria", "Ana")) assertTrue(n, GuardLogic.nameReveals(n))
        for (n in listOf("Galaxy S25 FE", "SM-S731B", "Samsung", "S25 FE", "Android", "", null)) assertFalse(n.toString(), GuardLogic.nameReveals(n))
    }

    @Test fun pontosDoModoDiscreto() {
        val open = DiscreetState(btOn = true, btVisible = true, name = "Galaxy de Ana", nfcOn = true, hotspotOn = true, wifiOn = true, wifiScanAlways = true)
        val e = GuardLogic.exposures(open)
        assertEquals(6, e.size)
        assertEquals(3 to 3, GuardLogic.counts(e)) // Bluetooth, visível e roteador escancarados; nome, NFC e Wi-Fi pedem atenção
        assertEquals(2, e.first().level) // o mais exposto vem primeiro
        assertEquals(listOf("Bluetooth", "NFC"), GuardLogic.canCut(open))

        val closed = DiscreetState(btOn = false, btVisible = null, name = "Galaxy S25 FE", nfcOn = false, hotspotOn = false, wifiOn = false, wifiScanAlways = false)
        val c = GuardLogic.exposures(closed)
        assertEquals(0 to 0, GuardLogic.counts(c))
        assertTrue(c.all { it.level == 0 }) // Bluetooth desligado: "visível para parear" é não, mesmo sem ter lido
        assertTrue(GuardLogic.canCut(closed).isEmpty())

        // o que o Android não deixou ler nunca vira "está tudo certo"
        val blind = DiscreetState(null, null, null, null, null, null, null)
        assertTrue(GuardLogic.exposures(blind).all { it.level == -1 })
        assertEquals(listOf("Bluetooth"), GuardLogic.canCut(blind)) // sem saber, tenta desligar o Bluetooth
        // Wi-Fi desligado, mas a busca por Wi-Fi da localização continua
        val scan = closed.copy(wifiScanAlways = true)
        assertEquals(1, GuardLogic.exposures(scan).single { it.id == "wifi" }.level)
    }
}
