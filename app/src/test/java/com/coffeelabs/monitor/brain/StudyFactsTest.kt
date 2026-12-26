package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.assistant.StudyView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyFactsTest {
    private val t0 = 1_800_000_000_000L
    private val bit = "Bitcoin é uma criptomoeda descentralizada e de código aberto, um dinheiro eletrônico para transações financeiras ponto a ponto."
    private val bch = "Bitcoin Cash foi criado no dia 1 de agosto de 2017, em um processo de hard fork, separação da Bitcoin original."
    private val outro = "Em 2024 o preço de uma mineradora de energia mudou bastante nos mercados."
    private val cortado = "Bitcoin Cash (conhecido variavelmente como BCH ou BCC) é uma criptomoeda criada no dia 1 de agosto de 2017, às 00:20 UTC, em um processo de hard fork, separação, da Bit…"

    private fun q(text: String, n: Int) = StudyQuote(text, "Wiki $n", "pt.wikipedia.org", "https://pt.wikipedia.org/wiki/$n", t0)
    private fun study(vararg quotes: StudyQuote, topic: String = "bitcoin") = Study(1, topic, quotes.toList(), t0)

    @Test fun fraseCortadaOuDeMenuNaoEntra() {
        assertFalse(StudyFacts.whole(cortado))
        assertFalse(StudyFacts.whole("Início | Notícias | Economia | Esportes | Cultura | Contato e assinatura do jornal."))
        assertFalse(StudyFacts.whole("Curta demais."))
        assertTrue(StudyFacts.whole(bit))
    }

    @Test fun tiraMarcaDeReferenciaDaWikipedia() {
        assertEquals("Bitcoin é uma criptomoeda descentralizada.", StudyFacts.clean("Bitcoin é uma criptomoeda descentralizada.[1]"))
        assertEquals("Bitcoin é uma criptomoeda descentralizada e de código aberto.", StudyFacts.clean("Bitcoin  é uma criptomoeda descentralizada [ 12 ] e de código aberto."))
    }

    @Test fun definicaoEDoTemaVemPrimeiroSemRepetir() {
        val quase = bit.replace("ponto a ponto", "ponto a ponto, sem banco")
        val s = study(q(outro, 1), q(bch, 2), q(bit, 3), q(quase, 4))
        assertEquals(3, StudyFacts.count(s))
        assertEquals(listOf(bit, bch, outro), StudyFacts.of(s, 4).map { it.text })
        assertEquals(listOf(bit, bch), StudyFacts.of(s, 2).map { it.text })
    }

    @Test fun trechoCortadoPedeNovaPesquisa() {
        val r = StudyView.render(study(q(cortado, 1)), t0)
        assertTrue(r.text, r.text.startsWith("Tenho a pesquisa sobre \"bitcoin\"") && "Pesquise de novo" in r.text)
        assertFalse("•" in r.text)
        assertEquals("confirmar pesquisa profunda bitcoin", r.actions.single().query)
    }

    @Test fun mostraFrasesInteirasComOrigem() {
        val r = StudyView.render(study(q(bit, 1), q(bch, 2), topic = "Bitcoin"), t0)
        assertTrue(r.text, "• $bit [1]" in r.text && "• $bch [2]" in r.text)
        assertFalse("…" in r.text)
        assertTrue("não confirmo se é verdade" in r.text)
    }
}
