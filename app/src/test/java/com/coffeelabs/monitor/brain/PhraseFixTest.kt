package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhraseFixTest {
    @Test fun guardaEUsa() {
        val (f, why) = PhraseFix().add("Quem mais usou?", "quais apps usam mais ram", 1)
        assertNull(why)
        assertEquals("quais apps usam mais ram", f!!.resolve("quem mais usou"))
        assertEquals("quais apps usam mais ram", f.resolve("  QUEM mais usou!! "))
        assertNull(f.resolve("quem usou"))
    }

    @Test fun simNaoViraCorrecao() {
        val meta = { k: String -> k in setOf("sim", "nao", "ok", "feito") }
        val (f, why) = PhraseFix().add("Sim!", "quem está no meu wi-fi", 1, meta)
        assertNull(f); assertEquals(PhraseFix.BLOCKED_TEXT, why)
        // correção antiga já guardada deixa de valer
        val old = PhraseFix(listOf(Fix("sim", "quem esta no meu wi-fi", 1)))
        assertNull(old.resolve("sim", meta))
        assertEquals("quem esta no meu wi-fi", old.resolve("sim"))
        // frase comum continua
        assertEquals("brilho", PhraseFix().add("liga a tela", "brilho", 1, meta).first!!.resolve("liga a tela", meta))
    }

    @Test fun correcaoNovaSubstituiAAntiga() {
        var f = PhraseFix().add("liga a tela", "brilho maximo", 1).first!!
        f = f.add("Liga a tela!", "acender a lanterna", 2).first!!
        assertEquals(1, f.fixes.size)
        assertEquals("acender a lanterna", f.resolve("liga a tela"))
    }

    @Test fun cadeiaSemLaco() {
        var f = PhraseFix().add("a", "bb", 1).first!!
        f = f.add("bb", "ccc", 2).first!!
        assertEquals("ccc", f.resolve("a"))
        f = f.add("ccc", "a", 3).first!! // laço: a → bb → ccc → a
        assertTrue(f.resolve("a") in setOf("bb", "ccc", "a"))
    }

    @Test fun recusaOQueNaoDeve() {
        assertNull(PhraseFix().add("oi", "oi!", 1).first)
        assertNull(PhraseFix().add("abre", "https://site.com", 1).first)
        assertNull(PhraseFix().add("meu numero", "11987654321", 1).first)
        assertNull(PhraseFix().add("token", "ghp_abcdef123", 1).first)
        assertNull(PhraseFix().add("x".repeat(200), "bateria", 1).first)
        assertTrue(PhraseFix.isCancel("Deixa pra lá"))
    }

    @Test fun limiteRemoverEGravar() {
        var f = PhraseFix()
        repeat(PhraseFix.MAX_FIXES + 10) { f = f.add("frase $it a", "certo $it", it.toLong()).first!! }
        assertEquals(PhraseFix.MAX_FIXES, f.fixes.size)
        assertEquals("frase 10 a", f.fixes.first().said)
        val g = f.remove(1)!!
        assertEquals(PhraseFix.MAX_FIXES - 1, g.fixes.size)
        assertNull(f.remove(999))
        assertEquals(g, PhraseFix.fromJson(g.toJson()))
        assertTrue(PhraseFix.fromJson("lixo").fixes.isEmpty())
    }
}
