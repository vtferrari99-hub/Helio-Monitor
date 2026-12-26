package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachLogicTest {
    @Test fun frasesPendentes() {
        val train = listOf(
            TrainPair("quanto ta a bateria do cel", null, "sem_resposta", 3),
            TrainPair("energia do aparelho", null, "sem_resposta", 5),
            TrainPair("ja corrigida", null, "sem_resposta", 4),
            TrainPair("recusada antes", null, "sem_resposta", 6),
            TrainPair("ok", null, "sem_resposta", 7), // curta demais
            TrainPair("minha senha é 123456", null, "sem_resposta", 8), // perigosa
            TrainPair("Como está a bateria?", "Bateria", "entendeu", 9), // entendida: não vai para a aula
            TrainPair("Energia do aparelho", null, "sem_resposta", 1), // repetida
        )
        val p = TeachLogic.pending(train, listOf(Fix("ja corrigida", "Bateria", 1)), setOf(ChatBook.norm("recusada antes")))
        assertEquals(listOf("energia do aparelho", "quanto ta a bateria do cel"), p)
    }

    private val batch = listOf(
        LessonDraft("energia do aparelho", listOf("Como está a bateria?", "Temperatura de hoje")),
        LessonDraft("voce gosta de pizza", listOf("Resumo do celular")),
        LessonDraft("liga o escudo", listOf("ligar firewall", "modo discreto")),
    )

    @Test fun soAceitaPedidoDaListaDaFrase() {
        val r = TeachLogic.parse("Claro! {\"1\":\"como esta a bateria?\",\"2\":\"nenhum\",\"3\":\"desligar firewall\"} pronto", batch)
        assertEquals(Lesson("energia do aparelho", "Como está a bateria?"), r[0]) // volta com o texto certo da lista
        assertNull(r[1]) // conversa
        assertNull(r[2]) // fora da lista da frase: não ensina
        assertTrue(TeachLogic.parse("não sei", batch).all { it == null })
        assertTrue(TeachLogic.parse(null, batch).all { it == null })
        assertEquals(3, TeachLogic.parse("{}", batch).size)
    }

    @Test fun pedidoAoModelo() {
        val p = TeachLogic.prompt(batch.take(1))
        assertTrue(p, p.startsWith("1) Frase: \"energia do aparelho\""))
        assertTrue(p, "\"Como está a bateria?\" | \"Temperatura de hoje\"" in p)
    }
}
