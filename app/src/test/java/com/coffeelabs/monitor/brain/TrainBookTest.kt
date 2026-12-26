package com.coffeelabs.monitor.brain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainBookTest {
    @Test fun guardaPorOrigemENaoDeixaAFracaApagarAForte() {
        var b = TrainBook()
            .add("quem mais usou", "quais apps usam mais ram", "seguiu", 1)
            .add("me mostra a máquina", "quais apps usam mais ram", "correcao", 2)
            .add("como está a bateria", "Como está a bateria?", "entendeu", 3)
            .add("xablau", null, "sem_resposta", 4)
        assertEquals(4, b.pairs.size)
        b = b.add("Me mostra a máquina!", "tempo de tela", "entendeu", 5) // mais fraca: ignora
        assertEquals("quais apps usam mais ram", b.pairs.first { it.source == "correcao" }.cmd)
        b = b.add("xablau", "quem esta no wifi", "correcao", 6)                 // mais forte: melhora
        assertEquals(0, b.count("sem_resposta"))
        assertEquals(2, b.count("correcao"))
    }

    @Test fun naoEraIssoTiraODaPalpite() {
        var b = TrainBook().add("como está a bateria", "Como está a bateria?", "entendeu", 1)
        b = b.doubt("como esta a bateria", 2)
        assertNull(b.pairs.single().cmd)
        assertEquals("sem_resposta", b.pairs.single().source)
        val c = TrainBook().add("oi helio", "olá", "correcao", 1).doubt("oi helio", 2)
        assertEquals("correcao", c.pairs.single().source) // a sua correção não é desfeita
    }

    @Test fun joinhaConfirma() {
        var b = TrainBook().add("como está o clima hoje", "Clima", "entendeu", 1)
        b = b.add("como está o clima hoje", "Clima", "joinha", 2)
        assertEquals("joinha", b.pairs.single().source)
        b = b.add("como está o clima hoje", "Outro", "entendeu", 3) // palpite depois não desfaz o seu 👍
        assertEquals("Clima", b.pairs.single().cmd)
        // 👍 numa frase que já é o próprio comando também vale como exemplo
        assertEquals(1, TrainBook().add("como esta a bateria", "como está a bateria", "joinha", 1).pairs.size)
        val o = org.json.JSONObject(b.export("x", "y"))
        assertEquals(1, o.getJSONArray("confirmados").length())
    }

    @Test fun recusaFraseQueNaoDeve() {
        val b = TrainBook()
            .add("abre https://site.com", "x", "entendeu", 1)
            .add("meu cartão 4111 1111 1111 1111", "x", "correcao", 1)
            .add("ghp_abcdef123456", "x", "correcao", 1)
            .add("x".repeat(200), "x", "correcao", 1)
            .add("ok", null, "inventada", 1)
            .add("algo", null, "seguiu", 1) // só "sem resposta" pode vir sem comando
        assertTrue(b.pairs.isEmpty())
    }

    @Test fun exportaNoFormatoDaKimera() {
        val b = TrainBook()
            .add("quem mais usou", "quais apps usam mais ram", "seguiu", 1)
            .add("quem come a memória", "quais apps usam mais ram", "entendeu", 2)
            .add("me mostra a máquina", "quais apps usam mais ram", "correcao", 3)
            .add("xablau", null, "sem_resposta", 4)
        val o = JSONObject(b.export("0.50.0", "2026-11-21T08:30:00-03:00"))
        assertEquals("pares-kimera-v1", o.getString("formato"))
        val conf = o.getJSONArray("confirmados").getJSONObject(0)
        assertEquals("quais apps usam mais ram", conf.getString("cmd"))
        assertEquals(listOf("me mostra a máquina"), (0 until conf.getJSONArray("p").length()).map { conf.getJSONArray("p").getString(it) })
        val prov = o.getJSONArray("provaveis").getJSONObject(0)
        assertEquals(2, prov.getJSONArray("p").length())
        assertEquals("xablau", o.getJSONObject("sem_resposta").getJSONArray("p").getString(0))
    }

    @Test fun limiteEGravaELe() {
        var b = TrainBook()
        repeat(TrainBook.MAX_PAIRS + 20) { b = b.add("frase $it a", "comando $it", "entendeu", it.toLong()) }
        assertEquals(TrainBook.MAX_PAIRS, b.pairs.size)
        assertEquals(b, TrainBook.fromJson(b.toJson()))
        assertTrue(TrainBook.fromJson("lixo").pairs.isEmpty())
    }
}
