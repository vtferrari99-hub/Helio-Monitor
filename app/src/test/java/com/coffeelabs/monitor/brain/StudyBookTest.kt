package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyBookTest {
    private val t0 = 1_800_000_000_000L
    private val day = 24 * 3600_000L
    private fun rep(topic: String, vararg texts: String) = DeepReport(
        topic, texts.mapIndexed { i, x -> DeepQuote(x, i % 2 + 1) },
        listOf(DeepSource(1, "Wikipédia", "pt.wikipedia.org", "https://pt.wikipedia.org/wiki/X"), DeepSource(2, "Guia", "exemplo.com.br", "https://www.exemplo.com.br/x")), 4,
    )
    private val a = "A energia solar é a energia proveniente da luz e do calor do Sol aproveitada por tecnologias."
    private val b = "Um sistema residencial de energia solar costuma se pagar entre quatro e seis anos de uso."
    private val c = "Em 2026 a capacidade instalada de energia solar no Brasil passou de sessenta gigawatts no total."

    @Test fun guardaEAchaSemInternet() {
        val (book, news) = StudyBook().saved(rep("Energia Solar", a, b), t0)
        assertEquals(2, news)
        val s = book.find("energia solar")!!
        assertEquals("Energia Solar", s.topic)
        assertEquals(listOf("pt.wikipedia.org", "exemplo.com.br"), s.quotes.map { it.site })
        // acha por tema parecido, nos dois sentidos, e não inventa
        assertEquals(s.id, book.find("a energia solar?")!!.id)
        assertEquals(s.id, book.find("energia solar no brasil")!!.id)
        assertEquals(s.id, book.find("solar")!!.id)
        assertNull(book.find("energia nuclear"))
        assertNull(book.find("de o a"))
        // pesquisa sem trecho não entra
        assertEquals(book to 0, book.saved(DeepReport("vazio", emptyList(), emptyList(), 3), t0))
    }

    @Test fun atualizarContaSoONovo() {
        val (b1, _) = StudyBook().saved(rep("energia solar", a, b), t0)
        val (b2, news) = b1.saved(rep("energia solar", a, c), t0 + 8 * day)
        assertEquals(1, news)
        val s = b2.find("energia solar")!!
        assertEquals(1, b2.items.size)
        assertEquals(t0 + 8 * day, s.time)
        assertEquals(1, s.lastNew)
        // o novo vem na frente, o antigo que não se repetiu continua
        assertEquals(listOf(a, c, b), s.quotes.map { it.text })
        val (b3, none) = b2.saved(rep("energia solar", a), t0 + 9 * day)
        assertEquals(0, none)
        assertEquals(3, b3.find("energia solar")!!.quotes.size)
    }

    @Test fun estudoSemanal() {
        var book = StudyBook().weekly("golpes no WhatsApp", true, t0)!!
        assertEquals(listOf("golpes no WhatsApp"), book.due(t0).map { it.topic })           // nunca estudado: já está na vez
        book = book.saved(rep("golpes no whatsapp", a), t0).first
        assertTrue(book.find("golpes no whatsapp")!!.weekly)
        assertTrue(book.due(t0 + 6 * day).isEmpty())
        assertEquals(1, book.due(t0 + 7 * day).size)
        // tema já pesquisado vira estudo sem perder o que tinha
        book = book.saved(rep("energia solar", a, b), t0).first.weekly("energia solar", true, t0)!!
        assertEquals(2, book.find("energia solar")!!.quotes.size)
        assertEquals(2, book.weekly.size)
        book = book.weekly("energia solar", false, t0)!!
        assertEquals(1, book.weekly.size)
        // limite de temas
        var full = StudyBook()
        repeat(StudyBook.MAX_WEEKLY) { full = full.weekly("tema numero$it", true, t0)!! }
        assertNull(full.weekly("mais um tema", true, t0))
    }

    @Test fun limiteNaoApagaEstudoNemFixado() {
        var book = StudyBook().saved(rep("fixado aqui", a), t0).first.pinned("fixado aqui", true).weekly("estudo aqui", true, t0)!!
        repeat(StudyBook.MAX_ITEMS + 10) { book = book.saved(rep("tema numero$it", a), t0 + 1 + it).first }
        assertEquals(StudyBook.MAX_ITEMS, book.items.size)
        assertTrue(book.find("fixado aqui")!!.pinned)
        assertTrue(book.find("estudo aqui")!!.weekly)
        assertNull(book.find("tema numero0"))
        assertTrue(book.removed("fixado aqui").find("fixado aqui") == null)
        assertTrue(book.cleared().items.isEmpty())
    }

    @Test fun gravaLeEIdade() {
        val book = StudyBook().saved(rep("Energia \"solar\"", a, b), t0).first.weekly("golpes", true, t0)!!.pinned("energia solar", true)
        assertEquals(book, StudyBook.fromJson(book.toJson()))
        assertEquals("hoje", StudyBook.age(t0, t0 + 3600_000))
        assertEquals("ontem", StudyBook.age(t0, t0 + day + 5))
        assertEquals("há 12 dias", StudyBook.age(t0, t0 + 12 * day))
        assertEquals("ainda não estudado", StudyBook.age(0, t0))
        val s = book.find("energia solar")!!
        assertFalse(StudyBook.stale(s, t0 + 29 * day))
        assertTrue(StudyBook.stale(s, t0 + 31 * day))
    }

    @Test fun tudoQueMudaViraRegistro() {
        fun titles(o: StudyBook, n: StudyBook) = StudyBook.changes(o, n).map { it.first }
        val b0 = StudyBook()
        val b1 = b0.saved(rep("energia solar", a, b), t0).first
        assertEquals(listOf("Pesquisei e guardei: energia solar"), titles(b0, b1))
        assertEquals("pt.wikipedia.org, exemplo.com.br", StudyBook.changes(b0, b1).single().second["fontes"])
        val b2 = b1.saved(rep("energia solar", a, c), t0 + 8 * day).first
        assertEquals(listOf("Estudei de novo: energia solar (1 novidade)"), titles(b1, b2))
        assertEquals(listOf("Estudei de novo: energia solar (nada novo)"), titles(b2, b2.saved(rep("energia solar", a), t0 + 9 * day).first))
        val b3 = b2.weekly("golpes", true, t0)!!.weekly("energia solar", true, t0)!!
        assertEquals(setOf("Novo tema de estudo semanal: golpes", "Novo tema de estudo semanal: energia solar"), titles(b2, b3).toSet())
        assertEquals(listOf("Parei de estudar: golpes"), titles(b3, b3.weekly("golpes", false, t0)!!))
        assertEquals(listOf("Pesquisa fixada: energia solar"), titles(b3, b3.pinned("energia solar", true)))
        assertEquals(listOf("Esqueci a pesquisa: golpes"), titles(b3, b3.removed("golpes")))
        assertTrue(titles(b3, b3).isEmpty())
        var many = StudyBook()
        repeat(5) { many = many.saved(rep("tema numero$it", a), t0 + it).first }
        assertEquals(listOf("Esqueci 5 pesquisas"), titles(many, many.cleared()))
    }
}
