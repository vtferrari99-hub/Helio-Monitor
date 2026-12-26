package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ThreadLogicTest {
    private val labels = listOf("Instagram", "TikTok", "WhatsApp", "Kwai", "Câmera", "Hélio")

    @Test fun simENao() {
        listOf("sim", "Sim!", "manda outra", "bora", "👍", "claro que sim", "sim helio").forEach { assertEquals(it, ThreadLogic.Answer.YES, ThreadLogic.classify(it)) }
        listOf("não", "agora não", "chega", "deixa pra lá").forEach { assertEquals(it, ThreadLogic.Answer.NO, ThreadLogic.classify(it)) }
        assertNull(ThreadLogic.classify("sim, bloqueia o instagram"))
        assertNotNull(ThreadLogic.live(Expect("outra piada", 0), 119_000))
        assertNull(ThreadLogic.live(Expect("outra piada", 0), 121_000))
    }

    @Test fun lembraDoApp() {
        assertEquals("Instagram", ThreadLogic.findApp("bloquear instagram em segundo plano", labels))
        assertNull(ThreadLogic.findApp("abrir a câmera", labels))
        val f = Focus("Instagram", "bloquear instagram em segundo plano", 0)
        assertEquals("bloquear tiktok em segundo plano", ThreadLogic.rewrite("e o tiktok também?", f, labels, 1000))
        assertEquals("bloquear kwai em segundo plano", ThreadLogic.rewrite("o kwai tbm", f, labels, 1000))
        assertEquals("libera instagram", ThreadLogic.rewrite("libera ele", f, labels, 1000))
        assertNull(ThreadLogic.rewrite("ele", f, labels, 1000))
        assertNull(ThreadLogic.rewrite("e a bateria?", f, labels, 1000))
        assertNull(ThreadLogic.rewrite("e o tiktok?", f, labels, 11 * 60_000L))
        assertNull(ThreadLogic.rewrite("e o tiktok?", f.copy(turns = 4), labels, 1000))
    }

    @Test fun naoRepete() {
        val said = listOf("Kkk boa! Quer outra?")
        assertNotEquals("Kkk boa! Quer outra?", ThreadLogic.vary("Kkk boa! Quer outra?", said, 1))
        assertEquals("Kkk boa! Quer outra?", ThreadLogic.vary("Kkk boa! Quer outra?", emptyList(), 1))
        assertEquals("Resposta comum", ThreadLogic.vary("Resposta comum", listOf("Resposta comum"), 1))
        val a = ThreadLogic.reaction("aff", 0, emptyList())!!
        assertNotEquals(a, ThreadLogic.reaction("aff", 0, listOf(a)))
        assertNull(ThreadLogic.reaction("bloquear instagram", 0, emptyList()))
    }

    @Test fun ganchos() {
        val facts = listOf(HookFact("bateria", "b", "q", 1), HookFact("firewall", "f", "q", 4))
        assertEquals("firewall", ThreadLogic.pickHook(facts, Convo(sinceHook = 4), false)?.kind)
        assertNull(ThreadLogic.pickHook(facts, Convo(sinceHook = 3), false))
        assertEquals("bateria", ThreadLogic.pickHook(facts, Convo(sinceHook = 9, hooksToday = setOf("firewall")), false)?.kind)
        assertEquals("bateria", ThreadLogic.pickHook(facts, Convo(sinceHook = 9, muted = setOf("firewall")), false)?.kind)
        assertNull(ThreadLogic.pickHook(facts, Convo(sinceHook = 9), true))
        assertNull(ThreadLogic.pickHook(facts, Convo(sinceHook = 9, quiet = true), false))
    }

    @Test fun perguntaQueRepeteAOferta() {
        val wifi = "Opa! Hoje 2 aparelho(s) passaram pelo seu Wi-Fi. Sei dizer quem e a que horas."
        assertEquals(true, ThreadLogic.echoes("quem são e que horas?", wifi))
        assertEquals(true, ThreadLogic.echoes("quem?", wifi))
        assertEquals(true, ThreadLogic.echoes("quais aparelhos?", wifi))
        assertEquals(false, ThreadLogic.echoes("que horas são?", "O firewall barrou 3 conexões hoje. Quer ver quais?"))
        assertEquals(false, ThreadLogic.echoes("quem é você?", wifi))
        assertEquals(false, ThreadLogic.echoes("e aí", wifi))
        assertEquals(false, ThreadLogic.echoes("quem são", null))
        assertEquals(false, ThreadLogic.echoes("quem entrou na minha rede ontem de madrugada depois das duas horas da manhã", wifi))
    }
}
