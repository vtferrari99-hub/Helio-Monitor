package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.36.0: como o Hélio te chama (uma pergunta só, "me chama de X") e as saudações com o nome. */
class NameGreetTest {

    /** Guarda o nome em memória, como o celular guarda em preferências. */
    private class Fake(var name: String? = null, var waiting: Boolean = false) {
        var saved: String? = null
        fun access() = NameSkill.Access(name, waiting, { saved = it; name = it }, { waiting = it })
    }

    @Test fun primeiraRespostaViraONome() {
        val f = Fake(waiting = true)
        val r = NameSkill.reply("Ana", f.access())
        assertEquals("Ana", f.saved)
        assertFalse(f.waiting)
        assertTrue(r!!.text.startsWith("Prazer, Ana!"))
    }

    @Test fun aPerguntaValeUmaVez() {
        val f = Fake(waiting = true)
        NameSkill.reply("Ana", f.access())
        // depois da primeira resposta, uma palavra solta não vira nome
        assertNull(NameSkill.reply("Bia", f.access()))
        assertEquals("Ana", f.saved)
    }

    @Test fun respostaQueNaoEhNomeSaiDaEsperaESegueOPedido() {
        val f = Fake(waiting = true)
        assertNull(NameSkill.reply("como está a bateria?", f.access()))
        assertFalse(f.waiting)
        assertNull(f.saved)
    }

    @Test fun meChamaDeTrocaONomeAQualquerHora() {
        val f = Fake(name = "Ana", waiting = false)
        val r = NameSkill.reply("me chama de Bia", f.access())
        assertEquals("Bia", f.saved)
        assertEquals("Pronto, Bia. Daqui para frente eu te chamo assim.", r!!.text)
    }

    @Test fun semPerguntaNaoSalvaUmaPalavraSolta() {
        val f = Fake(name = "Ana", waiting = false)
        assertNull(NameSkill.reply("Bia", f.access()))
        assertNull(f.saved)
    }

    @Test fun nomeTemSoLetrasEAteDuasPalavras() {
        assertEquals("Maria João", NameSkill.clean("  maria JOÃO "))
        assertEquals("Ana Paula", NameSkill.clean("ana paula."))
        assertNull(NameSkill.clean("oi"))
        assertNull(NameSkill.clean("não sei"))
        assertNull(NameSkill.clean("quero ver a bateria agora"))
        assertNull(NameSkill.clean("Ana1"))
        assertNull(NameSkill.clean("a"))
    }

    @Test fun souOAnaSoValeNaPergunta() {
        assertEquals("Marcos", NameSkill.nameIn("sou o Marcos", afterQuestion = true))
        assertNull(NameSkill.nameIn("sou o Marcos", afterQuestion = false))
        assertEquals("Ana Paula", NameSkill.nameIn("meu nome é Ana Paula", afterQuestion = false))
    }

    @Test fun aberturaComNomeSaudaPeloNome() {
        assertEquals("Bom dia, Ana! Tô de vigia desde cedo.", Persona.opening(8, "Ana"))
        assertEquals("Bom dia! Tô de vigia desde cedo.", Persona.opening(8))
        assertEquals("Boa noite, Ana. Sigo de vigia.", Persona.opening(20, "Ana"))
        assertEquals("Bom dia, Ana! Tô de vigia desde cedo.", Assistant.greeting(8, "Ana").text)
    }

    @Test fun oiGanhaONomeSemMexerNoResto() {
        assertEquals("Oi, Ana!", Persona.greetWith("Oi!", "Ana"))
        assertEquals("Salve, Ana! 👊", Persona.greetWith("Salve! 👊", "Ana"))
        assertEquals("E aí, beleza?", Persona.greetWith("E aí, beleza?", "Ana"))
        assertEquals("Oi!", Persona.greetWith("Oi!", null))
    }
}
