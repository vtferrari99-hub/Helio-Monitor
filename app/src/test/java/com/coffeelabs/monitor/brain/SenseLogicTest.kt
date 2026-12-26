package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SenseLogicTest {
    private fun v(vararg x: Float) = floatArrayOf(*x)

    @Test fun vetores() {
        assertEquals(1f, SenseLogic.cosine(v(1f, 0f), v(2f, 0f)), 1e-6f)
        assertEquals(0f, SenseLogic.cosine(v(1f, 0f), v(0f, 3f)), 1e-6f)
        assertEquals(0f, SenseLogic.cosine(v(1f, 0f), v(1f, 0f, 0f)), 1e-6f) // tamanhos diferentes não comparam
        assertEquals(0f, SenseLogic.cosine(v(0f, 0f), v(1f, 0f)), 1e-6f)
        // corta no tamanho pedido (Matryoshka) e normaliza
        val f = SenseLogic.fit(v(3f, 4f, 99f), dim = 2)
        assertEquals(2, f.size); assertEquals(0.6f, f[0], 1e-6f); assertEquals(0.8f, f[1], 1e-6f)
        assertEquals(SenseLogic.CLASSIFY + "oi tudo", SenseLogic.key(SenseLogic.CLASSIFY, "  oi \n tudo "))
    }

    @Test fun exemplosJuntamFabricaESuasFrases() {
        val fixes = listOf(Fix("energia do cel", "Como está a bateria?", 1))
        val train = listOf(
            TrainPair("quanto de bateria tem", "Bateria", "joinha", 1),
            TrainPair("frase que ele não entendeu", null, "sem_resposta", 1),
            TrainPair("e o grafico?", "RAM", "seguiu", 1), // depende do assunto: não vira exemplo
            TrainPair("minha senha é 123456", "x", "entendeu", 1),
        )
        val built = listOf("Como está a bateria?" to "Como está a bateria?", "bateria carga" to "Como está a bateria?", "Sistema" to "Sistema")
        val all = SenseLogic.examples(built, fixes, train, locked = false)
        assertEquals(setOf("Como está a bateria?", "bateria carga", "Sistema", "energia do cel", "quanto de bateria tem"), all.map { it.text }.toSet())
        assertEquals("Como está a bateria?", all.single { it.text == "energia do cel" }.target)
        assertEquals("quanto de bateria tem", all.single { it.text == "quanto de bateria tem" }.target) // ela mesma é o pedido
        assertTrue(all.single { it.text == "energia do cel" }.mine)
        // trancado pela trava de pânico: só os de fábrica
        assertEquals(3, SenseLogic.examples(built, fixes, train, locked = true).size)
        assertTrue(SenseLogic.examples(built, fixes, train, locked = true).none { it.mine })
        // a sua correção vence o exemplo de fábrica com a mesma frase
        val over = SenseLogic.examples(listOf("Sistema" to "Sistema"), listOf(Fix("sistema", "Resumo do celular", 1)), emptyList(), false)
        assertEquals("Resumo do celular", over.single().target)
    }

    private fun g(vararg x: Pair<String, Float>) = x.map { SenseGuess(it.first, it.second, it.first) }

    @Test fun decide() {
        assertEquals(SenseDecision.Run("A", 0.9f), SenseLogic.decide(g("A" to 0.9f, "B" to 0.8f)))
        // perto demais do segundo: vira palpite
        assertEquals(SenseDecision.Offer(listOf("A", "B")), SenseLogic.decide(g("A" to 0.9f, "B" to 0.88f)))
        assertEquals(SenseDecision.Offer(listOf("A", "B", "C")), SenseLogic.decide(g("A" to 0.8f, "B" to 0.79f, "C" to 0.75f, "D" to 0.74f)))
        assertEquals(SenseDecision.Offer(listOf("A")), SenseLogic.decide(g("A" to 0.75f, "B" to 0.5f)))
        assertEquals(SenseDecision.Nothing, SenseLogic.decide(g("A" to 0.6f)))
        assertEquals(SenseDecision.Nothing, SenseLogic.decide(emptyList()))
    }

    @Test fun rankUmPorPedido() {
        val ex = listOf(
            SenseExample("bateria", "Bateria", false) to v(1f, 0f),
            SenseExample("carga", "Bateria", false) to v(0.9f, 0.1f),
            SenseExample("ram", "RAM", false) to v(0f, 1f),
        )
        val r = SenseLogic.rank(v(1f, 0f), ex)
        assertEquals(listOf("Bateria", "RAM"), r.map { it.target })
        assertEquals("bateria", r.first().via)
        assertEquals(1f, r.first().score, 1e-6f)
    }

    @Test fun cacheVaiEVolta() {
        val a = FloatArray(SenseLogic.DIM) { it / 100f }
        val m = mapOf("${SenseLogic.CLASSIFY}oi" to a, "curto" to v(1f, 2f)) // vetor de outro tamanho não entra
        val back = SenseLogic.unpack(SenseLogic.pack(m))
        assertEquals(setOf("${SenseLogic.CLASSIFY}oi"), back.keys)
        assertTrue(a.contentEquals(back.values.single()))
        assertTrue(SenseLogic.unpack(byteArrayOf(1, 2, 3)).isEmpty())
        assertTrue(a.contentEquals(SenseLogic.fromBytes(SenseLogic.toBytes(a))))
    }
}
