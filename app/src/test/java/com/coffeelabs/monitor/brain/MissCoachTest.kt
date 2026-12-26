package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MissCoachTest {
    private val t0 = 1_800_000_000_000L
    private val day = 24 * 3600_000L

    @Test fun perguntaNaTerceiraVezESoUmaVez() {
        var c = MissCoach().missed("dá um trato no cel", t0)
        assertFalse(c.shouldAsk("dá um trato no cel"))
        c = c.missed("Da um trato no cel!", t0 + 1)                    // mesma frase, escrita diferente
        assertFalse(c.shouldAsk("da um trato no cel"))
        c = c.missed("dá um trato no cel", t0 + 2)
        assertEquals(3, c.count("da um trato no cel"))
        assertTrue(c.shouldAsk("dá um trato no cel"))
        c = c.asked("dá um trato no cel").missed("dá um trato no cel", t0 + 3)
        assertFalse(c.shouldAsk("dá um trato no cel"))                 // já perguntei: não insisto
        assertEquals(listOf("dá um trato no cel"), c.top().map { it.phrase })
        assertTrue(c.solved("da um trato no cel").items.isEmpty())
    }

    @Test fun naoGuardaDadoPessoalNemLixo() {
        var c = MissCoach()
        listOf("meu cpf 12345678900", "fulano@gmail.com sumiu", "ok", "abra https://site.com/x", "?!", "x".repeat(81)).forEach { c = c.missed(it, t0) }
        assertTrue(c.items.isEmpty())
    }

    @Test fun esqueceOVelhoETemLimite() {
        var c = MissCoach().missed("frase antiga aqui", t0).missed("frase antiga aqui", t0 + 1)
        c = c.missed("outra frase", t0 + 31 * day)
        assertEquals(listOf("outra frase"), c.items.map { it.phrase })
        repeat(MissCoach.MAX_ITEMS + 10) { c = c.missed("frase numero ${"abcdefghij"[it % 10]}${"klmnopqrst"[it / 10 % 10]}", t0 + 31 * day + it) }
        assertTrue(c.items.size <= MissCoach.MAX_ITEMS)
        assertEquals(c, MissCoach.fromJson(c.toJson()))
        assertTrue(MissCoach.fromJson("lixo").items.isEmpty())
    }

    @Test fun palpiteSoQuandoParece() {
        val known = listOf("limpar o celular", "como está a bateria", "quem está no wifi", "resumo do celular", "tem algo suspeito")
        assertEquals("limpar o celular", MissCoach.guess("limpa meu celular ai", known).first())
        assertEquals("como está a bateria", MissCoach.guess("e a bateria como ta", known).first())
        assertEquals("quem está no wifi", MissCoach.guess("quem ta no uaifai wifi", known).first())
        assertTrue(MissCoach.guess("dá um trato no cel", known).isEmpty())          // não parece com nada: sem chute
        assertTrue(MissCoach.guess("qual o sentido da vida", known).isEmpty())
        assertTrue(MissCoach.guess("limpar o celular", known).none { it == "limpar o celular" })
    }
}
