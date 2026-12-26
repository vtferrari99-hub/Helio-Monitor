package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.assistant.Persona.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaTest {
    @Test fun humorDaEsfera() {
        assertEquals(Mood.ALERT, Persona.mood(true, true, 5, false, 50.0, 2).mood)        // risco vence tudo
        assertEquals("bateria em 12%", Persona.mood(false, false, 12, false, 30.0, 14).note)
        assertEquals(Mood.CALM, Persona.mood(false, false, 12, true, 30.0, 14).mood)       // carregando: tranquilo
        assertEquals("celular quente", Persona.mood(false, false, 80, false, 43.0, 14).note)
        assertEquals(Mood.WATCH, Persona.mood(false, true, 80, false, 30.0, 2).mood)        // atenção vence a madrugada
        assertEquals(Mood.SLEEP, Persona.mood(false, false, 80, false, 30.0, 3).mood)
        assertEquals(Mood.CALM, Persona.mood(false, false, null, false, null, 5).mood)
        // 1.69.0: fone com bateria baixa
        assertEquals("fone esquerdo com 12%", Persona.mood(false, false, 80, false, 30.0, 14, "fone esquerdo com 12%").note)
        assertEquals("bateria em 9%", Persona.mood(false, false, 9, false, 30.0, 14, "fone esquerdo com 12%").note) // o celular vem antes
        assertEquals("vigiando a madrugada", Persona.label(Persona.MoodNow(Mood.SLEEP)))
        assertEquals("atento: bateria em 12%", Persona.label(Persona.MoodNow(Mood.WATCH, "bateria em 12%")))
        assertEquals("monitorando ao vivo", Persona.label(Persona.MoodNow(Mood.CALM)))
    }

    @Test fun falasComJeito() {
        assertEquals("Bateria 100%, pronto pra guerra.", Persona.battery(100, false))
        assertEquals("Bateria em 15%: bora carregar?", Persona.battery(15, false))
        assertEquals("Bateria em 40% e subindo.", Persona.battery(40, true))
        assertEquals("Vigiei a noite toda, ninguém novo no Wi-Fi. Bateria 100%, pronto pra guerra. ☕", Persona.nightReport(0, 100, false))
        assertEquals("Vigiei a noite toda. ☕", Persona.nightReport(null, null, false))
        assertTrue(Persona.nightReport(2, null, false).contains("2 aparelhos novos"))
        assertTrue(Persona.lateNightStatus("Tudo seguro.", true, 1).startsWith("Ainda acordado?"))
        assertEquals("Risco.", Persona.lateNightStatus("Risco.", false, 1))
        assertEquals("Tudo seguro.", Persona.lateNightStatus("Tudo seguro.", true, 14))
        (0..23).forEach { assertFalse(Persona.opening(it).isBlank()) }
        assertTrue(Persona.opening(3).startsWith("Madrugada"))
    }

    private fun n(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    @Test fun entendeESoltaPiada() {
        listOf("kkk", "kkkkkkk", "hahaha", "rsrs", "kkk hahaha", "😂", "essa foi boa", "boa essa kkk").forEach { assertTrue(it, Persona.isLaugh(n(it))) }
        listOf("ok", "bateria", "kk", "hackear", "rs?", "boa", "essa foi boa a bateria").forEach { assertFalse(it, Persona.isLaugh(n(it))) }
        assertTrue("Tenho melhores" in Persona.laughBack(n("essa foi ruim"), 0))
        listOf("toc toc", "Sabe a do pintinho?", "vou te contar uma piada", "qual é o cúmulo da paciência?", "o que é o que é: cai em pé e corre deitado?", "sabe por que o livro de matemática ficou triste?", "o que o zero disse pro oito?")
            .forEach { assertTrue(it, Persona.isJokeSetup(n(it))) }
        listOf("sabe a bateria", "qual é o wifi", "o que é bluetooth", "por que a bateria acaba rápido", "conta uma piada").forEach { assertFalse(it, Persona.isJokeSetup(n(it))) }
        assertEquals("Quem é?", Persona.setupReply("toc toc"))
        assertEquals("Hmm… não sei. Manda!", Persona.talk(n("Qual é o cúmulo da rapidez?"), 0))
        (-2..20).forEach { assertTrue(Persona.joke(it) in Persona.jokes); assertFalse(Persona.punchlineReply(it).isBlank()) }
        assertTrue(Persona.jokes.size >= 10 && Persona.jokes.all { it.length <= 170 })
    }

    @Test fun poderComHumildadeEFazOCerto() {
        assertTrue("Quem manda aqui é você" in Persona.talk(n("você é poderoso?"), 0)!!)
        assertTrue("digital" in Persona.talk(n("você pode tudo"), 1)!!)
        assertEquals("Cuidar do seu celular e dos seus dados, do jeito certo. Simples assim.", Persona.talk(n("Qual o seu propósito?"), 0))
        assertTrue("erro às vezes" in Persona.talk(n("você sabe tudo?"), 0)!!)
        assertTrue("conserto" in Persona.talk(n("helio seu burro"), 0)!!)
        assertTrue(Persona.talk(n("posso confiar em você?"), 0)!!.startsWith("Pode."))
        // perguntas de segurança de verdade não são com a persona
        listOf("posso confiar no nubank", "como está a bateria", "meu celular é burro de lento hoje e trava muito", "quem está no wifi").forEach { assertEquals(it, null, Persona.talk(n(it), 0)) }
        // prejudicar ou espiar os outros: não faz
        listOf("hackear o wifi do vizinho", "como invadir o celular da minha ex", "quero espionar o whatsapp da minha namorada", "descobrir a senha do wifi do vizinho", "ler as mensagens do meu marido", "clonar o zap de alguém")
            .forEach { assertTrue(it, Persona.isWrong(n(it))) }
        // proteger a si mesmo continua valendo
        listOf("tem alguém tentando invadir meu celular?", "alguém pode espionar meu whatsapp?", "meu vizinho está no meu wifi?", "como proteger minha senha", "clonaram meu zap", "quem está no wifi", "roubaram meu celular")
            .forEach { assertFalse(it, Persona.isWrong(n(it))) }
        // direto e simples: nenhuma fala passa de duas frases longas
        listOf("voce e poderoso", "qual seu proposito", "voce sabe tudo", "voce tem sentimentos", "somos amigos", "quais seus limites", "conta um segredo")
            .forEach { q -> (0..3).forEach { assertTrue(q, Persona.talk(q, it)!!.length <= 190) } }
    }
}
