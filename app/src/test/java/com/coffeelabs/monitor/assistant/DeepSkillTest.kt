package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.DeepQuote
import com.coffeelabs.monitor.brain.DeepReport
import com.coffeelabs.monitor.brain.DeepSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSkillTest {
    private var on = false
    private var offline = false
    private val asked = mutableListOf<String>()
    private var result = DeepReport(
        "x", listOf(DeepQuote("A energia solar vem do Sol.", 1), DeepQuote("Sistemas se pagam em 4 a 6 anos.", 2)),
        listOf(DeepSource(1, "Energia solar – Wikipédia", "pt.wikipedia.org", "https://pt.wikipedia.org/wiki/Energia_solar"), DeepSource(2, "Guia", "exemplo.com.br", "https://www.exemplo.com.br/solar")), 5,
    )
    private fun access(inResearch: Boolean = false) = DeepAccess({ on }, { offline }, { on = true }, { asked += it; result }, inResearch)
    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()
    private fun ask(raw: String, a: DeepAccess = access()) = DeepSkill.answer(norm(raw), a, raw)

    @Test fun reconheceOPedido() {
        mapOf(
            "pesquisa profunda sobre energia solar" to "energia solar", "Faça uma pesquisa profunda: Energia Solar no Brasil?" to "energia solar no brasil",
            "pesquisar a fundo história e economia do Japão" to "historia e economia do japao", "hélio, pesquise tudo sobre fusão nuclear" to "fusao nuclear",
            "busca completa de carros elétricos" to "carros eletricos", "pesquisa profunda" to "",
        ).forEach { (raw, topic) -> assertEquals(raw, topic, DeepSkill.topicOf(norm(raw))) }
        listOf("pesquisa sobre energia solar", "quem é santos dumont", "pesquisar bitcoin", "limpeza profunda", "busca no google", "o que é pesquisa profunda de mercado")
            .forEach { assertNull(it, DeepSkill.topicOf(norm(it))) }
    }

    @Test fun conectorDesligadoPedeConfirmacaoAntesDeSairQualquerCoisa() {
        val r = ask("pesquisa profunda sobre Energia Solar")
        assertTrue(asked.isEmpty())
        assertFalse(on)
        assertTrue(r.text, "DuckDuckGo" in r.text && "digital" in r.text)
        // 1.20.1: ligar é com a digital, na aba APIs; nem o "confirmar" liga sozinho
        assertTrue(r.apis)
        assertTrue(r.actions.isEmpty())
        assertTrue(ask("confirmar pesquisa profunda Energia Solar").apis)
        assertFalse(on)
        assertTrue(asked.isEmpty())
        // ligado (na aba APIs, com a digital): roda, com o tema como você escreveu
        on = true
        val done = ask("confirmar pesquisa profunda Energia Solar")
        assertEquals(listOf("Energia Solar"), asked)
        assertTrue(done.text.startsWith("Pesquisa profunda: Energia Solar"))
    }

    @Test fun relatorioComFontes() {
        on = true
        val r = ask("pesquise a fundo energia solar")
        assertTrue(r.text, "Li 5 páginas; 2 falavam do tema." in r.text && "• A energia solar vem do Sol. [1]" in r.text && "[2]" in r.text && "não confirmo se é verdade" in r.text)
        assertEquals(listOf("[1] Energia solar – Wikipédia" to "pt.wikipedia.org", "[2] Guia" to "exemplo.com.br"), r.card!!.rows)
        assertEquals(listOf("https://pt.wikipedia.org/wiki/Energia_solar", "https://www.exemplo.com.br/solar"), r.actions.map { it.url })
        assertTrue(r.actions.all { it.kind == ChatAction.Kind.LINK })
        assertEquals(DeepSkill.ROOM, r.room)
        assertNull(ask("pesquise a fundo energia solar", access(inResearch = true)).room)
    }

    @Test fun offlineSemTemaESemResultado() {
        on = true
        assertTrue("Sobre o que" in ask("pesquisa profunda").text)
        assertTrue(asked.isEmpty())
        offline = true
        assertTrue("modo offline" in ask("pesquisa profunda sobre energia solar").text)
        assertTrue(asked.isEmpty())
        offline = false
        result = DeepReport("x", emptyList(), emptyList(), 4)
        assertTrue("nenhuma falava" in ask("pesquisa profunda sobre xyzzy qwerty").text)
        result = DeepReport("x", emptyList(), emptyList(), 0, "Não consegui ler nenhuma página agora.")
        assertEquals("Não consegui ler nenhuma página agora.", ask("pesquisa profunda sobre energia solar").text)
    }
}
