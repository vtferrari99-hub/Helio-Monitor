package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.DeepQuote
import com.coffeelabs.monitor.brain.DeepReport
import com.coffeelabs.monitor.brain.DeepSource
import com.coffeelabs.monitor.brain.StudyBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudySkillTest {
    private val t0 = 1_800_000_000_000L
    private val day = 24 * 3600_000L
    private var book = StudyBook()
    private var now = t0
    private var can = true
    private var scheduled = 0
    private var ran = 0
    private fun access(locked: Boolean = false) = StudyAccess({ book }, { f -> f(book).also { book = it } }, locked, { can }, { scheduled++ }, { ran++ }, { now }, { "@" in it })
    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()
    private fun ask(raw: String, a: StudyAccess = access()) = StudySkill.answer(norm(raw), a, raw)
    private fun mine(raw: String) = StudySkill.matches(norm(raw), access())
    private val solar = DeepReport(
        "Energia Solar",
        listOf(DeepQuote("A energia solar é a energia proveniente da luz e do calor do Sol aproveitada por tecnologias.", 1), DeepQuote("Um sistema residencial costuma se pagar entre quatro e seis anos de uso contínuo.", 2)),
        listOf(DeepSource(1, "Energia solar – Wikipédia", "pt.wikipedia.org", "https://pt.wikipedia.org/wiki/Energia_solar"), DeepSource(2, "Guia", "exemplo.com.br", "https://www.exemplo.com.br/solar")), 5,
    )

    @Test fun respondeDoQueGuardouSemInternet() {
        assertFalse(mine("o que você sabe sobre energia solar?"))           // nada guardado: segue o caminho de sempre
        book = book.saved(solar, t0).first
        assertTrue(mine("o que você sabe sobre energia solar?"))
        now = t0 + 3 * day
        val r = ask("O que você sabe sobre Energia Solar?")
        assertTrue(r.text, r.text.startsWith("O que eu guardei sobre \"Energia Solar\" (pesquisado há 3 dias):") && "proveniente da luz" in r.text && "[2]" in r.text && "não confirmo se é verdade" in r.text)
        assertFalse("desatualizado" in r.text)
        assertEquals(listOf("[1] Energia solar – Wikipédia" to "pt.wikipedia.org", "[2] Guia" to "exemplo.com.br"), r.card!!.rows)
        assertEquals("confirmar pesquisa profunda Energia Solar", r.actions.last().query)
        now = t0 + 40 * day
        assertTrue("pode estar desatualizado" in ask("lembra da pesquisa sobre energia solar").text)
        // pedido explícito de pesquisa que não existe: oferece pesquisar
        assertTrue(mine("lembra da pesquisa sobre vulcões"))
        assertEquals("pesquisa profunda sobre Vulcões", ask("lembra da pesquisa sobre Vulcões").actions.single().query)
        assertFalse(mine("o que você sabe"))
        assertFalse(mine("o que você sabe sobre o meu nome"))
    }

    @Test fun listaFixaEEsquece() {
        assertTrue("vazia" in ask("minhas pesquisas").text)
        book = book.saved(solar, t0).first
        val l = ask("o que você aprendeu?")
        assertTrue(l.text, l.text.startsWith("Tenho 1 pesquisa guardada."))
        assertEquals("Energia Solar" to "hoje", l.card!!.rows.single())
        assertTrue("Fixei" in ask("fixar pesquisa sobre energia solar").text)
        assertTrue(book.find("energia solar")!!.pinned)
        assertTrue("Não tenho pesquisa" in ask("esquecer pesquisa sobre vulcões").text)
        assertTrue("esqueci a pesquisa" in ask("esquecer pesquisa sobre energia solar").text)
        assertTrue(book.items.isEmpty())
        // apagar tudo pede confirmação
        book = book.saved(solar, t0).first
        val c = ask("apagar todas as pesquisas")
        assertEquals(1, book.items.size)
        ask(c.actions.single().query!!)
        assertTrue(book.items.isEmpty())
    }

    @Test fun estudaSoOsTemasQueVoceDa() {
        val r = ask("Estude golpes no WhatsApp toda semana")
        assertTrue(r.text, r.text.startsWith("Fechou! Vou estudar \"golpes no WhatsApp\" toda semana"))
        assertEquals(listOf("golpes no WhatsApp"), book.weekly.map { it.topic })
        assertEquals(1, scheduled); assertEquals(1, ran)
        assertTrue("Já estou estudando" in ask("estude golpes no whatsapp").text)
        val t = ask("meus temas")
        assertEquals("golpes no WhatsApp" to "na fila", t.card!!.rows.single())
        // dado pessoal não vira tema; tema vazio também não
        assertTrue("dado pessoal" in ask("estude fulano@gmail.com").text)
        assertTrue("Qual tema" in ask("estude o a").text)
        assertEquals(1, book.weekly.size)
        // conector desligado: anota, mas avisa que está parado
        can = false
        assertEquals("ligar conector pesquisa", ask("estudar segurança de Wi-Fi").actions.single().query)
        assertEquals(2, book.weekly.size); assertEquals(1, ran)
        assertTrue("conector" in ask("estudar agora").text)
        can = true
        assertTrue("comecei a estudar" in ask("estudar agora").text)
        assertEquals(2, ran)
        // limite
        repeat(StudyBook.MAX_WEEKLY - 2) { ask("estude tema numero$it") }
        assertTrue("meu limite" in ask("estude mais um assunto").text)
        assertTrue("parei de estudar" in ask("pare de estudar golpes no whatsapp").text)
        assertEquals(StudyBook.MAX_WEEKLY - 1, book.weekly.size)
        assertTrue("Não estou estudando" in ask("pare de estudar vulcões").text)
    }

    @Test fun trancadaNaoMostraNada() {
        book = book.saved(solar, t0).first
        val r = ask("minhas pesquisas", access(locked = true))
        assertTrue("trancada" in r.text && "Energia" !in r.text)
        assertFalse(StudySkill.matches(norm("o que você sabe sobre energia solar"), access(locked = true)))
    }

    @Test fun naoPegaOQueNaoEDele() {
        listOf("aprenda que meu nome é João", "estou estudando", "como está a bateria", "pesquisa profunda sobre energia solar", "o que você faz", "biblioteca de fotos do celular", "apagar conversa")
            .forEach { assertFalse(it, mine(it)) }
    }

    @Test fun pesquisaProfundaUsaABiblioteca() {
        var on = true
        val asked = mutableListOf<String>()
        val deep = DeepAccess({ on }, { false }, { on = true }, { asked += it; solar }, false, known = { book.find(it) }, save = { r, t -> book.saved(r, now, t).also { book = it.first }.second }, now = { now })
        val first = DeepSkill.answer(norm("pesquisa profunda sobre Energia Solar"), deep, "pesquisa profunda sobre Energia Solar")
        assertEquals(1, asked.size)
        assertTrue(first.text, "Guardei na biblioteca" in first.text)
        assertNull(first.subject)
        // de novo: responde do que guardou, sem ir à internet
        val again = DeepSkill.answer(norm("pesquisa profunda sobre energia solar"), deep, "pesquisa profunda sobre energia solar")
        assertEquals(1, asked.size)
        assertTrue(again.text, again.text.startsWith("Já pesquisei \"Energia Solar\" e guardei (pesquisado hoje)"))
        // "Pesquisar de novo" força
        DeepSkill.answer(norm(again.actions.last().query!!), deep, again.actions.last().query!!)
        assertEquals(2, asked.size)
        // velha demais: pesquisa de novo sozinho
        now = t0 + 40 * day
        DeepSkill.answer(norm("pesquisa profunda sobre energia solar"), deep, "pesquisa profunda sobre energia solar")
        assertEquals(3, asked.size)
    }
}
