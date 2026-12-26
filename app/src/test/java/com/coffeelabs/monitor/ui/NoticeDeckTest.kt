package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.36.0: fila de avisos do Hélio no chat inicial (balão ao lado dele, em vez de entrar na conversa). */
class NoticeDeckTest {

    @Test fun naoRepeteAvisoIgualENaoPassaDoLimite() {
        val q = NoticeDeck.add(listOf("a"), listOf("a", " b ", "", "c"))
        assertEquals(listOf("a", "b", "c"), q)
        val cheio = NoticeDeck.add(emptyList(), (1..30).map { "aviso $it" })
        assertEquals(NoticeDeck.MAX, cheio.size)
        assertEquals("aviso 30", cheio.last())
    }

    @Test fun navegacaoParaNasPontas() {
        assertEquals(0, NoticeDeck.prev(0, 3))
        assertEquals(1, NoticeDeck.next(0, 3))
        assertEquals(2, NoticeDeck.next(2, 3))
        // tirou o último aviso da fila: o índice volta para dentro
        assertEquals(1, NoticeDeck.clamp(2, 2))
        assertEquals(0, NoticeDeck.clamp(5, 0))
        assertEquals("2 de 3", NoticeDeck.counter(1, 3))
        assertEquals("", NoticeDeck.counter(0, 1))
    }

    @Test fun perigoVemPrimeiro() {
        val q = listOf("📶 ✓ Wi-Fi seguro: \"casa\"", "🆕 1 aparelho(s) novo(s) no Wi-Fi", "📶 🚨 Wi-Fi perigoso: \"x\"", "📶 ⚠️ Cuidado com \"y\"")
        assertEquals(NoticeDeck.Tone.INFO, NoticeDeck.tone(q[0]))
        assertEquals(NoticeDeck.Tone.BAD, NoticeDeck.tone(q[2]))
        assertEquals(NoticeDeck.Tone.WARN, NoticeDeck.tone(q[3]))
        val o = NoticeDeck.ordered(q)
        assertEquals(q[2], o.first())
        assertEquals(listOf(q[0], q[1], q[3]), o.drop(1))
    }
}
