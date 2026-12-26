package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertBookTest {
    private val t0 = 1_800_000_000_000L

    @Test fun guardaEAchaPeloNumero() {
        val (b1, id1) = AlertBook().added("wifi:casa", "Wi-Fi seguro", "Rede Casa conferida.", 0, t0)
        val (b2, id2) = b1.added("rotina:trafego", "Internet fora da rotina", "Passaram 300 MB…", 1, t0 + 1000)
        assertEquals(1L, id1); assertEquals(2L, id2)
        assertEquals("Internet fora da rotina", b2.find(id2)!!.title)
        assertNull(b2.find(99))
        assertEquals(listOf(id2, id1), b2.recent(t0 + 2000).map { it.id })
        // o mesmo aviso repetido em seguida não duplica: mantém o número
        val (b3, again) = b2.added("rotina:trafego", "Internet fora da rotina", "Passaram 300 MB…", 1, t0 + 5000)
        assertEquals(id2, again)
        assertEquals(2, b3.items.size)
        assertEquals("Risco", AlertBook.toneLabel(2))
    }

    @Test fun limiteValidadeEGravacao() {
        var b = AlertBook()
        repeat(AlertBook.MAX_ITEMS + 5) { b = b.added("k$it", "t$it", "x", 9, t0 + it * 120_000L).first }
        assertEquals(AlertBook.MAX_ITEMS, b.items.size)
        assertTrue(b.items.all { it.tone == 2 })
        assertEquals(b, AlertBook.fromJson(b.toJson()))
        assertTrue(AlertBook.fromJson("lixo").items.isEmpty())
        // depois de 24 h sai da lista recente; depois de 7 dias sai de vez
        val later = t0 + 2 * AlertBook.DAY_MS + 60 * 120_000L
        assertTrue(b.recent(later).isEmpty())
        assertEquals(1, b.added("novo", "n", "x", 0, t0 + 9 * AlertBook.DAY_MS).first.items.size)
        assertEquals(AlertBook.MAX_TEXT, AlertBook().added("k", "t", "y".repeat(2000), 0, t0).first.items.single().text.length)
    }
}
