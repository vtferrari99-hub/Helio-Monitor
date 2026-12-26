package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class NoticeBookTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test fun guardaTudoAteApagar() {
        var b = NoticeBook()
        b = b.added("wifi", "📶 Wi-Fi seguro: Casa", "WPA3 · sinal bom", 0, 1_000)
        b = b.added("bt:aa", "🔶 Pedido de pareamento: Fone", "Só aceite se foi você.", 1, 2_000)
        b = b.added("apk", "", "", 0, 3_000)
        assertEquals(2, b.items.size)
        // o mais novo primeiro
        assertEquals("bt:aa", b.ordered().first().key)
        val id = b.items.first { it.key == "wifi" }.id
        b = b.removed(id)
        assertEquals(1, b.items.size)
        assertNull(b.find(id))
        assertTrue(b.cleared().items.isEmpty())
    }

    @Test fun avisoIgualSobeEVoltaASerNovo() {
        var b = NoticeBook().added("wifi", "Wi-Fi", "ok", 0, 1_000).added("lan", "Rede", "novo", 1, 2_000)
        val wifi = b.items.first { it.key == "wifi" }
        b = b.seen(setOf(wifi.id))
        assertTrue(b.find(wifi.id)!!.seen)
        b = b.added("wifi", "Wi-Fi", "ok", 0, 5_000, alertId = 9)
        assertEquals(2, b.items.size)
        val up = b.find(wifi.id)!!
        assertFalse(up.seen)
        assertEquals(5_000, up.time)
        assertEquals(9, up.alertId)
        assertEquals(wifi.id, b.ordered().first().id)
    }

    @Test fun riscoNovoVemNoAlto() {
        val b = NoticeBook().added("x", "🚨 Risco", "a", 2, 1_000).added("y", "Info", "b", 0, 2_000)
        assertEquals("x", b.ordered().first().key)
        val seenRisk = b.seen(setOf(b.items.first { it.key == "x" }.id))
        assertEquals("y", seenRisk.ordered().first().key)
    }

    @Test fun passandoDoLimiteSaemOsVistosAntigosERiscoFica() {
        var b = NoticeBook().added("risco", "🚨 Risco antigo", "r", 2, 0)
        b = b.seen(b.items.map { it.id }.toSet())
        for (i in 1..NoticeBook.MAX_ITEMS) b = b.added("k$i", "Aviso $i", "t", 0, i.toLong())
        assertEquals(NoticeBook.MAX_ITEMS, b.items.size)
        assertTrue(b.items.any { it.key == "risco" })
        // o aviso 1, o mais antigo que não é risco, saiu
        assertTrue(b.items.none { it.key == "k1" })
        // vistos saem antes dos não vistos
        b = b.seen(setOf(b.items.first { it.key == "k100" }.id))
        b = b.added("novo", "Novo", "n", 0, 9_999)
        assertTrue(b.items.none { it.key == "k100" })
        assertTrue(b.items.any { it.key == "k2" })
    }

    @Test fun jsonIdaEVolta() {
        val b = NoticeBook().added("a", "T", "x", 1, 10, 5).added("b", "", "🚨 y", 2, 20)
        val back = NoticeBook.fromJson(b.seen(setOf(b.items.last().id)).toJson())
        assertEquals(b.seen(setOf(b.items.last().id)), back)
        assertEquals(NoticeBook(), NoticeBook.fromJson("lixo"))
    }

    @Test fun falaETom() {
        assertEquals("Wi-Fi seguro. WPA3", HelioNotice(1, "", "Wi-Fi seguro.", "WPA3", 0, 0).speech)
        assertEquals("só texto", HelioNotice(1, "", "", "só texto", 0, 0).speech)
        assertEquals(2, NoticeBook.toneOf("🚨 perigo"))
        assertEquals(1, NoticeBook.toneOf("🔶 Bluetooth"))
        assertEquals(1, NoticeBook.toneOf("⚠️ cuidado"))
        assertEquals(0, NoticeBook.toneOf("✓ Instalado."))
    }

    @Test fun hora() {
        val now = at(2026, 12, 4, 11, 30)
        assertEquals("agora", NoticeBook.whenLabel(now - 10_000, now, zone))
        assertEquals("há 5 min", NoticeBook.whenLabel(now - 5 * 60_000, now, zone))
        assertEquals("09:05", NoticeBook.whenLabel(at(2026, 12, 4, 9, 5), now, zone))
        assertEquals("ontem 22:10", NoticeBook.whenLabel(at(2026, 12, 3, 22, 10), now, zone))
        assertEquals("02/12 08:00", NoticeBook.whenLabel(at(2026, 12, 2, 8, 0), now, zone))
    }
}
