package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Régua do cérebro (0.98.0): mede os acertos e sugere os cortes, sem mudar nada. */
class SenseRulerTest {
    private fun g(t: String, s: Float) = SenseGuess(t, s, "teste")

    @Test
    fun frasesDeProvaFicamForaDosExemplos() {
        val examples = SenseExamples.phrases.map { ChatBook.norm(it.first) }.toSet()
        assertTrue(SenseRuler.probes.size >= 30)
        val inside = SenseRuler.probes.filter { ChatBook.norm(it.first) in examples }
        assertTrue("frases de prova repetem exemplos: $inside", inside.isEmpty())
        // todo pedido esperado é um pedido que o cérebro conhece
        val targets = SenseExamples.phrases.map { ChatBook.norm(it.second) }.toSet()
        val unknown = SenseRuler.probes.map { it.second }.filter { ChatBook.norm(it) !in targets }
        assertTrue("pedidos que o cérebro não conhece: $unknown", unknown.isEmpty())
    }

    @Test
    fun medeESugereOsCortes() {
        val r = SenseRuler.measure(
            listOf(
                SenseRuler.Result("A", listOf(g("A", 0.9f))),
                SenseRuler.Result("B", listOf(g("B", 0.8f))),
                SenseRuler.Result("C", listOf(g("D", 0.78f), g("C", 0.7f))),
                SenseRuler.Result("E", listOf(g("E", 0.74f))),
            ),
        )
        assertEquals(4, r.total)
        assertEquals(3, r.right)
        assertEquals(0.74f, r.rightMin!!, 0.001f)
        assertEquals(0.78f, r.wrongMax!!, 0.001f)
        // de 0,80 para cima não há erro
        assertEquals(0.80f, r.runAt, 0.001f)
        // o pedido certo apareceu com 0,70 no pior caso: palpites a partir de 0,69
        assertEquals(0.69f, r.offerAt, 0.001f)
        val text = SenseRuler.text(r, pending = 0)
        assertTrue(text, "3 de 4" in text && "não mudam sozinhos" in text)
        assertTrue(SenseRuler.text(r, pending = 12).contains("12 exemplo"))
    }

    @Test
    fun semErrosNemAcertos() {
        val perfect = SenseRuler.measure(listOf(SenseRuler.Result("A", listOf(g("A", 0.97f)))))
        assertNull(perfect.wrongMax)
        assertEquals(0.95f, perfect.runAt, 0.001f) // nunca acima de 0,95
        val empty = SenseRuler.measure(emptyList())
        assertEquals(SenseLogic.RUN_AT, empty.runAt, 0.001f)
        assertTrue(SenseRuler.text(empty, 0).startsWith("Não consegui medir"))
    }
}
