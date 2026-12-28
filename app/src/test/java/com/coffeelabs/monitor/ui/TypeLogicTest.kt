package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypeLogicTest {
    @Test fun aFalaApareceAosPoucosEChegaAoFim() {
        val text = "Boa noite. Sigo de vigia."
        val total = TypeLogic.duration(text.length)
        assertEquals(0, TypeLogic.count(text, 0))
        var last = 0
        for (ms in 0..total step 5) { val n = TypeLogic.count(text, ms.toLong()); assertTrue(n >= last && n <= text.length); last = n }
        assertTrue(TypeLogic.count(text, (total / 2).toLong()) in 8..17)
        assertEquals(text.length, TypeLogic.count(text, total.toLong()))
        assertEquals(text.length, TypeLogic.count(text, 60_000))
    }

    @Test fun falaCurtaNaoPiscaELongaNaoFazEsperar() {
        assertEquals(0, TypeLogic.duration(0))
        assertEquals(TypeLogic.MIN_MS, TypeLogic.duration(3))
        assertEquals(1000, TypeLogic.duration(85))
        assertEquals(TypeLogic.MAX_MS, TypeLogic.duration(5000))
        assertEquals(0, TypeLogic.count("", 100))
    }

    @Test fun nuncaCortaUmEmojiNoMeio() {
        val text = "ok 🚨 risco 🚨 fim"
        val total = TypeLogic.duration(text.length)
        for (ms in 0..total) {
            val n = TypeLogic.count(text, ms.toLong())
            if (n in 1 until text.length) assertTrue("cortou em $n", !Character.isHighSurrogate(text[n - 1]))
        }
    }

    private fun msgs(vararg m: Pair<Long, Boolean>) = m.toList()

    @Test fun soAFalaQueAcabouDeChegarEEscrita() {
        val t = TypeTrack()
        // o chat abre com o histórico: nada é escrito de novo
        assertNull(t.see("geral", msgs(1L to false, 2L to true, 3L to false)))
        // você fala: nada a escrever
        assertNull(t.see("geral", msgs(1L to false, 2L to true, 3L to false, 4L to true)))
        // o Hélio responde: essa é escrita
        assertEquals(5L, t.see("geral", msgs(1L to false, 2L to true, 3L to false, 4L to true, 5L to false)))
        // a mesma lista de novo: já é conhecida
        assertNull(t.see("geral", msgs(1L to false, 2L to true, 3L to false, 4L to true, 5L to false)))
    }

    @Test fun suaFalaEARespostaChegandoJuntasAindaEscreve() {
        val t = TypeTrack()
        t.see("geral", msgs(1L to false))
        assertEquals(3L, t.see("geral", msgs(1L to false, 2L to true, 3L to false)))
    }

    @Test fun trocaDeChatEHistoricoGrandeAparecemInteiros() {
        val t = TypeTrack()
        t.see("geral", msgs(1L to false))
        // mudou de chat: as falas de lá não são novas
        assertNull(t.see("casa", msgs(10L to false, 11L to true, 12L to false)))
        // o histórico chega depois da troca, de uma vez
        assertNull(t.see("casa", msgs(7L to false, 8L to true, 9L to false, 10L to false, 11L to true, 12L to false)))
        // e a resposta nova de lá é escrita
        assertEquals(14L, t.see("casa", msgs(7L to false, 8L to true, 9L to false, 10L to false, 11L to true, 12L to false, 13L to true, 14L to false)))
        // voltar para o primeiro chat também não escreve nada
        assertNull(t.see("geral", msgs(1L to false, 2L to false)))
    }

    @Test fun avisoDoHelioSemPerguntaTambemEEscrito() {
        val t = TypeTrack()
        t.see(null, msgs(1L to false))
        assertEquals(2L, t.see(null, msgs(1L to false, 2L to false)))
        // conversa vazia não quebra
        assertNull(TypeTrack().see("x", emptyList()))
    }
}
