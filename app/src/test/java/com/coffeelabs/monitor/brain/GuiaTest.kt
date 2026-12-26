package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.assistant.GuiaSkill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.44.0: o Hélio como guia do app (onde fica cada coisa e os costumes que ele repara). */
class GuiaTest {

    private val day = 20_800

    @Test fun mostraOCaminho() {
        assertEquals("o firewall", Guia.asked("Onde fica o Firewall?"))
        assertEquals("na wallet", Guia.asked("como chego na wallet"))
        assertEquals("fica o radar", Guia.asked("em que chat fica o radar?"))
        assertEquals("o storm", Guia.asked("Hélio, onde fica o Storm?"))
        // perguntas que já são do Hélio não viram pergunta de caminho
        assertNull(Guia.asked("cadê meus alertas"))
        assertNull(Guia.asked("onde está o rastreador"))
        assertNull(Guia.asked("como está a bateria?"))
        assertEquals("firewall", Guia.find("o firewall")?.id)
        assertEquals("wallet", Guia.find("na wallet")?.id)
        assertEquals("seguranca", Guia.find("fica o radar")?.id)
        // vence a palavra mais comprida: "portas abertas" é o Segundo plano, não as portas do USBc
        assertEquals("segundo-plano", Guia.find("as portas abertas")?.id)
        assertNull(Guia.find("a padaria"))
        // chat: lista de chats ou "abrir chat X"; aba: só a lista
        assertTrue("abrir chat wallet" in Guia.where(Guia.place("wallet")!!))
        assertFalse("abrir chat" in Guia.where(Guia.place("notificacoes")!!))
        // todo lugar tem nome, explicação e pelo menos uma palavra, e nenhum id se repete
        assertEquals(Guia.places.size, Guia.places.map { it.id }.distinct().size)
        assertTrue(Guia.places.all { it.label.isNotBlank() && it.what.isNotBlank() && it.keys.isNotEmpty() })
    }

    @Test fun costumeSoComTresDiasDiferentesNaMesmaParteDoDia() {
        var s = Guia.State()
        // três vezes no mesmo dia contam como um dia só
        repeat(3) { s = Guia.record(s, "wallet", 9, day) }
        assertNull(Guia.habit(s, 9, day))
        s = Guia.record(s, "wallet", 8, day - 1)
        assertNull(Guia.habit(s, 9, day))
        s = Guia.record(s, "wallet", 10, day - 2)
        assertEquals("wallet", Guia.habit(s, 9, day)?.id)
        // é da manhã: à noite não vale
        assertNull(Guia.habit(s, 21, day))
        // costume velho (fora das duas semanas) deixa de valer
        assertNull(Guia.habit(s, 9, day + 20))
        // lugar desconhecido (e o chat inicial) não é anotado
        assertTrue(Guia.record(s, "geral", 9, day) === s)
        assertTrue(Guia.record(s, null, 9, day) === s)
        // vence o mais aberto
        for (d in 0..4) s = Guia.record(s, "firewall", 7, day - d)
        assertEquals("firewall", Guia.habit(s, 9, day)?.id)
        val lessons = Guia.lessons(s, day)
        assertEquals(1, lessons.size)
        assertTrue("De manhã" in lessons[0] && "Firewall" in lessons[0] && "5 dias" in lessons[0])
        assertTrue(Guia.hint(Guia.place("firewall")!!, Guia.Period.MANHA).startsWith("De manhã você costuma abrir o chat Firewall"))
    }

    @Test fun paradoNaoAnotaEOTextoVaiEVolta() {
        var s = Guia.State()
        for (d in 0..2) s = Guia.record(s, "casa", 20, day - d)
        val back = Guia.parse(Guia.text(s))
        assertTrue(back.on)
        assertEquals("casa", Guia.habit(back, 22, day)?.id)
        // parado: guarda o que já tinha, mas não anota mais
        val off = Guia.parse(Guia.text(Guia.State(false, s.seen)))
        assertFalse(off.on)
        assertTrue(Guia.record(off, "wallet", 9, day) === off)
        // texto estranho nunca quebra
        assertTrue(Guia.parse(null).seen.isEmpty())
        assertTrue(Guia.parse("lixo").seen.isEmpty())
        assertTrue(Guia.parse("1|naoexiste:1=5;wallet:9=3;wallet:x=1;=;wallet:1=a,b").seen.isEmpty())
        // guarda só os últimos 21 dias de cada lugar
        var many = Guia.State()
        for (d in 0..40) many = Guia.record(many, "wallet", 9, day + d)
        assertEquals(21, many.seen.values.first().size)
    }

    @Test fun conversaComOHelio() {
        var saved = Guia.State()
        for (d in 0..2) saved = Guia.record(saved, "wallet", 9, day - d)
        val a = GuiaSkill.Access({ saved }, { saved = it }, 9, day)
        // caminho, com ou sem chamar o Hélio
        assertTrue("Firewall" in GuiaSkill.reply("onde fica o firewall?", a)!!.text)
        assertTrue("Firewall" in GuiaSkill.reply("hélio, onde fica o firewall?", a)!!.text)
        // lugar que o guia não conhece segue para a conversa normal, com ou sem o nome
        assertNull(GuiaSkill.reply("hélio, onde fica a padaria?", a))
        assertNull(GuiaSkill.reply("onde fica a padaria?", a))
        assertNull(GuiaSkill.reply("como está a bateria?", a))
        assertNull(GuiaSkill.reply("oi", a))
        assertNull(GuiaSkill.reply("onde fica o firewall?", null))
        // agora o Hélio é o dono da conversa: chamar pelo nome não prende a fala no guia
        assertNull(GuiaSkill.reply("hélio, como está a bateria?", a))
        assertNull(GuiaSkill.reply("hélio", a))
        // "esquece tudo" é das lembranças do chat, não do guia
        assertNull(GuiaSkill.reply("hélio, esquece tudo", a))
        assertTrue(saved.seen.isNotEmpty())
        // o que reparou
        assertTrue("Wallet" in GuiaSkill.reply("Hélio, o que você reparou?", a)!!.text)
        assertTrue("Wallet" in GuiaSkill.reply("meus costumes", a)!!.text)
        // parar, voltar e esquecer
        GuiaSkill.reply("pare de observar", a)
        assertFalse(saved.on)
        assertTrue(saved.seen.isNotEmpty())
        GuiaSkill.reply("hélio, pode observar", a)
        assertTrue(saved.on)
        GuiaSkill.reply("esquece o que você reparou", a)
        assertTrue(saved.seen.isEmpty())
        // "o guia": ele explica o que faz
        assertTrue("caminho" in GuiaSkill.reply("o guia", a)!!.text)
    }
}
