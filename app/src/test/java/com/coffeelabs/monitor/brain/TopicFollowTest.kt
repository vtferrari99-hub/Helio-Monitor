package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TopicFollowTest {
    private fun r(q: String, topic: String? = TopicFollow.RAM, turns: Int = 0) = TopicFollow.resolve(q, topic, turns)

    @Test fun quemMaisUsouSegueOAssunto() {
        for (q in listOf("quem mais usou", "quem mais usou?", "Quem mais usa?", "e quem mais usou?", "qual app mais gasta", "quais apps estão usando mais?", "quem tá comendo?", "quem foi o culpado?", "qual deles pesa mais"))
            assertEquals(q, "quais apps usam mais ram", r(q))
        assertEquals("por que a bateria esta acabando rapido", r("quem mais gastou?", TopicFollow.BATTERY))
        assertEquals("quais apps usam mais dados", r("quem mais consumiu", TopicFollow.NET))
        assertEquals("o que esta ocupando espaco", r("o que mais ocupa?", TopicFollow.STORAGE))
    }

    @Test fun graficoTempoEAgora() {
        for (q in listOf("gráfico", "e o gráfico?", "mostra o gráfico", "me mostra o histórico", "quero ver o gráfico disso")) assertEquals(q, "grafico da ram", r(q))
        assertEquals("grafico da bateria ontem", r("e ontem?", TopicFollow.BATTERY))
        assertEquals("grafico da ram ultimas 6 horas", r("últimas 6 horas"))
        assertEquals("grafico da temperatura na semana", r("e na semana?", TopicFollow.TEMP))
        assertEquals("como esta a ram", r("e agora?"))
        assertEquals("temperatura", r("melhorou?", TopicFollow.TEMP))
    }

    @Test fun pedidosDeMaisDaKimera() {
        for (q in listOf("me conta mais", "continua", "E depois?", "tem mais alguma coisa?", "ok, me explica mais sobre isso", "quero saber mais", "o que mais?", "pode continuar"))
            assertEquals(q, true, TopicFollow.asksMore(q))
        for (q in listOf("mais", "outra", "conta uma piada", "outra curiosidade", "me conta mais sobre o wifi da casa do vizinho", "continuar música"))
            assertEquals(q, false, TopicFollow.asksMore(q))
    }

    @Test fun naoInventaQuandoNaoDeve() {
        assertNull(r("quem mais usou", topic = null))                    // sem assunto: segue o caminho de sempre
        assertNull(r("quem mais usou", turns = TopicFollow.MAX_TURNS + 1)) // assunto velho
        assertNull(r("quem mais usou", topic = "Tem algo suspeito?"))     // assunto sem plano
        assertNull(r("quem mais usou", TopicFollow.TEMP))                  // temperatura não tem "quem"
        for (q in listOf("como está a bateria", "quem está no wifi", "quais apps usam mais bateria", "abrir instagram", "obrigado", "tocar musica", "quem é você", "o que é ram", "quem mais usou o carro ontem à noite lá em casa"))
            assertNull(q, r(q))
    }
}
