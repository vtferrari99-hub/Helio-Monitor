package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.Act
import com.coffeelabs.monitor.brain.Fix
import com.coffeelabs.monitor.brain.SpeechAct
import com.coffeelabs.monitor.brain.TrainBook
import com.coffeelabs.monitor.store.StoreLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Comando ou conversa? (1.105.0): as suas frases, os comandos da medida e os rótulos novos dos dados de treino. */
class SpeechActSkillTest {

    @Test
    fun comandosDaMedida() {
        for (q in listOf("comando ou conversa", "Comando ou conversa?", "régua da conversa", "como você separa comando de conversa?", "qual a diferença entre comando e conversa?")) {
            assertTrue(q, SpeechActSkill.matches(q)); assertTrue(q, SpeechActSkill.isStatus(q))
        }
        for (q in listOf("comando ou conversa: hoje tá quente", "classifique: abre o nubank", "isso é comando ou conversa: tô cansado")) {
            assertTrue(q, SpeechActSkill.matches(q)); assertTrue(q, SpeechActSkill.isStatus(q))
        }
        for (q in listOf("isso era conversa", "era só conversa", "foi só um comentário", "isso era conversa, não era pedido", "só tava conversando", "era um pedido", "isso era um comando, não era conversa")) {
            assertTrue(q, SpeechActSkill.matches(q)); assertFalse(q, SpeechActSkill.isStatus(q))
        }
        for (q in listOf("como está a bateria?", "conversa livre", "quero conversar", "isso é golpe?", "era isso", "comando de voz")) assertFalse(q, SpeechActSkill.matches(q))
    }

    @Test
    fun leituraDeUmaFrase() {
        val model = SpeechActSkill.factory
        SpeechActSkill.describe("como tá a bateria", model.read("como tá a bateria")).let { assertTrue(it, it.contains("pedido") && it.contains("certeza de que é pedido")) }
        SpeechActSkill.describe("minha bateria social acabou hoje", model.read("minha bateria social acabou hoje")).let { assertTrue(it, it.contains("conversa") && it.contains("certeza de que é conversa")) }
        SpeechActSkill.describe("giro 360", model.read("giro 360")).let { assertTrue(it, it.contains("Não tenho certeza")) }
        // sem a medida pronta, explica em vez de inventar números
        assertFalse(SpeechActSkill.statusText(null).any { it.isDigit() })
    }

    @Test
    fun medidaEmTexto() {
        val (model, status) = SpeechActSkill.build(emptyList(), emptyList())
        assertEquals(0, status.mine); assertNull(status.personal); assertFalse(status.usedMine)
        assertEquals(model.trained, status.trained)
        val text = SpeechActSkill.statusText(status)
        assertTrue(text, text.contains("${status.base.total} frases de prova") && text.contains("Ainda não tenho frases suas"))
        assertTrue(text, text.contains("isso era conversa"))
        // com frases suas aceitas
        val mine = SpeechActSkill.mine(TrainBook().add("o trem tá feio hoje", null, TrainBook.CHAT, 1L).pairs, emptyList(), locked = false)
        val withMine = SpeechActSkill.build(emptyList(), mine)
        assertEquals(1, withMine.second.mine); assertEquals(1, withMine.second.mineChat)
        assertTrue(withMine.first.read("o trem tá feio hoje").mine)
        assertTrue(SpeechActSkill.statusText(withMine.second).contains("1 frase(s) sua(s)"))
    }

    @Test
    fun suasFrasesComRotulo() {
        var book = TrainBook()
        book = book.add("dá aquele confere maroto", "varredura agora", "correcao", 1L)
        book = book.add("como tá a bat", "Como está a bateria?", "joinha", 2L)
        book = book.add("o trem tá feio hoje", null, TrainBook.CHAT, 3L)
        book = book.add("vê o esquema aí", null, TrainBook.ASK, 4L)
        // o que o Hélio só "entendeu" sozinho, ou não entendeu, não vira exemplo (seria treinar com o próprio palpite)
        book = book.add("minha bateria social acabou hoje", "Como está a bateria?", "entendeu", 5L)
        book = book.add("quem mais usou?", "Quais apps usam mais RAM?", "seguiu", 6L)
        book = book.add("zorbleck", null, "sem_resposta", 7L)
        // 👍 antigo numa conversa (antes da 1.105.0 entrava como pedido): a própria frase como comando, e o modelo lê como conversa
        book = book.add("meu time perdeu pro palmeiras ontem", "meu time perdeu pro palmeiras ontem", "joinha", 8L)
        val mine = SpeechActSkill.mine(book.pairs, listOf(Fix("barra a net do insta", "bloquear internet do instagram", 9L)), locked = false)
        val byText = mine.associate { it.text to it.act }
        assertEquals(Act.COMMAND, byText["dá aquele confere maroto"])
        assertEquals(Act.COMMAND, byText["como tá a bat"])
        assertEquals(Act.CHAT, byText["o trem tá feio hoje"])
        assertEquals(Act.COMMAND, byText["vê o esquema aí"])
        assertEquals(Act.COMMAND, byText["barra a net do insta"])
        assertEquals(5, mine.size)
        assertTrue(mine.all { it.mine })
        // memórias trancadas pela trava: nenhuma frase sua entra no modelo
        assertTrue(SpeechActSkill.mine(book.pairs, emptyList(), locked = true).isEmpty())
    }

    @Test
    fun rotulosNosDadosDeTreino() {
        var book = TrainBook().add("o trem tá feio hoje", "qualquer coisa", TrainBook.CHAT, 1L)
        // conversa e pedido são só rótulo: nunca guardam comando
        assertNull(book.pairs.single().cmd); assertEquals(TrainBook.CHAT, book.pairs.single().source)
        assertEquals(1, book.count(TrainBook.CHAT))
        // "entendeu" (mais fraco) não desfaz o seu rótulo
        book = book.add("o trem tá feio hoje", "Como está o clima?", "entendeu", 2L)
        assertEquals(TrainBook.CHAT, book.pairs.single().source)
        // "era um pedido" troca o rótulo; a correção com o comando troca de novo
        book = book.add("o trem tá feio hoje", null, TrainBook.ASK, 3L)
        assertEquals(TrainBook.ASK, book.pairs.single().source); assertNull(book.pairs.single().cmd)
        book = book.add("o trem tá feio hoje", "Como está o clima?", "correcao", 4L)
        assertEquals("correcao", book.pairs.single().source); assertEquals("Como está o clima?", book.pairs.single().cmd)
        // "não era isso" numa frase marcada como conversa tira o rótulo
        val doubted = TrainBook().add("a pizza chegou fria", null, TrainBook.CHAT, 1L).doubt("a pizza chegou fria", 2L)
        assertEquals("sem_resposta", doubted.pairs.single().source)
        // guarda e lê de volta; frase perigosa não entra
        val saved = TrainBook().add("a pizza chegou fria", null, TrainBook.CHAT, 1L).add("vê o esquema aí", null, TrainBook.ASK, 2L)
        assertEquals(saved.pairs, TrainBook.fromJson(saved.toJson()).pairs)
        assertTrue(TrainBook().add("meu cartão 1234 5678 9012 3456", null, TrainBook.CHAT, 1L).pairs.isEmpty())
        // exportação: conversa e pedido sem comando em listas próprias, fora do "sem resposta"
        val json = org.json.JSONObject(saved.add("zorbleck nuxo", null, "sem_resposta", 3L).export("1.105.0", "2026-12-21"))
        assertEquals("a pizza chegou fria", json.getJSONObject("conversas").getJSONArray("p").getString(0))
        assertEquals("vê o esquema aí", json.getJSONObject("pedidos_sem_comando").getJSONArray("p").getString(0))
        assertEquals(1, json.getJSONObject("sem_resposta").getJSONArray("p").length())
        // no Storage cada rótulo aparece do seu jeito
        assertTrue(StoreLogic.trainTitle("a pizza chegou fria", null, TrainBook.CHAT).contains("conversa"))
        assertTrue(StoreLogic.trainTitle("vê o esquema aí", null, TrainBook.ASK).contains("pedido"))
        assertTrue(StoreLogic.trainTitle("zorbleck", null, "sem_resposta").contains("sem resposta"))
        // os exemplos do cérebro continuam só com o que é pedido confirmado (conversa não vira exemplo de comando)
        val sense = com.coffeelabs.monitor.brain.SenseLogic.examples(emptyList(), emptyList(), saved.pairs, locked = false)
        assertTrue(sense.isEmpty())
        assertEquals(SpeechAct.key("A pizza chegou fria!"), SpeechAct.key("a pizza chegou fria"))
    }
}
