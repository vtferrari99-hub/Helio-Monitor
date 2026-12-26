package com.coffeelabs.monitor.optimize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class RamJudgeTest {
    /**
     * Celular de mentira: 12 GB, base de 5 GB ocupados com ruído de ±150 MB.
     * pesado (+700 MB, 30% do tempo), medio (+300 MB, 25%), leve (nada, 40%),
     * carona (nada, mas aparece sempre que o pesado aparece e mais algumas vezes),
     * fantasma (+500 MB, sempre em segundo plano, 20%).
     */
    private fun fake(n: Int, seed: Long = 7): List<RamSample> {
        val r = Random(seed)
        return (0 until n).map { i ->
            val pesado = r.nextDouble() < 0.30
            val medio = r.nextDouble() < 0.25
            val leve = r.nextDouble() < 0.40
            val carona = pesado || r.nextDouble() < 0.15
            val fantasma = r.nextDouble() < 0.20
            val used = 5000 + (r.nextGaussian() * 150).toInt() + (if (pesado) 700 else 0) + (if (medio) 300 else 0) + (if (fantasma) 500 else 0)
            RamSample(
                i * 900_000L, used, 12000,
                fg = setOfNotNull("pesado".takeIf { pesado }, "medio".takeIf { medio }, "leve".takeIf { leve }, "carona".takeIf { carona }),
                bg = setOfNotNull("fantasma".takeIf { fantasma }),
            )
        }
    }

    @Test fun poucasLeiturasAindaNaoDizNada() {
        val r = RamJudge.judge(fake(RamJudge.MIN_SAMPLES - 1))
        assertFalse(r.ready)
        assertTrue(r.suspects.isEmpty())
        assertEquals(RamJudge.MIN_SAMPLES - 1, r.samples)
    }

    @Test fun achaOsPesadosNaOrdemENaoCulpaOCarona() {
        for (seed in listOf(7L, 11L, 42L, 2026L)) {
            val r = RamJudge.judge(fake(480, seed)) // 5 dias
            assertTrue(r.ready)
            assertEquals("seed $seed: ${r.suspects}", listOf("pesado", "fantasma", "medio"), r.suspects.map { it.pkg })
            val by = r.suspects.associateBy { it.pkg }
            assertTrue("pesado ${by.getValue("pesado").extraMb}", by.getValue("pesado").extraMb in 600..800)
            assertTrue("fantasma ${by.getValue("fantasma").extraMb}", by.getValue("fantasma").extraMb in 420..580)
            assertTrue("medio ${by.getValue("medio").extraMb}", by.getValue("medio").extraMb in 230..370)
            assertTrue(by.getValue("pesado").strong)
            // o fantasma nunca foi aberto na tela
            assertEquals(by.getValue("fantasma").seen, by.getValue("fantasma").backgroundOnly)
            assertEquals(0, by.getValue("pesado").backgroundOnly)
        }
    }

    @Test fun semAppPesadoNaoInventaCulpado() {
        val r = Random(3)
        val calm = (0 until 400).map { i ->
            RamSample(i * 900_000L, 5000 + (r.nextGaussian() * 150).toInt(), 12000, setOfNotNull("a".takeIf { r.nextBoolean() }, "b".takeIf { r.nextDouble() < 0.3 }, "c".takeIf { r.nextDouble() < 0.6 }), emptySet())
        }
        assertTrue(RamJudge.judge(calm).suspects.isEmpty())
    }

    @Test fun appQueQuaseNuncaApareceOuEstaSempreNaoEntra() {
        val base = fake(300)
        val odd = base.mapIndexed { i, s -> s.copy(usedMb = s.usedMb + (if (i < 3) 2000 else 0), fg = s.fg + "sempre" + setOfNotNull("raro".takeIf { i < 3 })) }
        val names = RamJudge.judge(odd).suspects.map { it.pkg }
        assertFalse("raro" in names)   // só 3 leituras: pouco para afirmar
        assertFalse("sempre" in names) // nunca ausente: não há com o que comparar
    }

    @Test fun leituraEstragadaEIgnoradaEHorasContadas() {
        val r = RamJudge.judge(fake(100) + RamSample(1, 0, 12000, emptySet(), emptySet()) + RamSample(2, 99999, 12000, emptySet(), emptySet()) + RamSample(3, 100, 0, emptySet(), emptySet()))
        assertEquals(100, r.samples)
        assertEquals(24, r.hours) // 99 intervalos de 15 min
        assertTrue(r.typicalUsedMb in 4800..5800)
    }

    @Test fun guardaSoAsMaisNovasEGravaELe() {
        var list = emptyList<RamSample>()
        repeat(RamJudge.MAX_SAMPLES + 50) { list = RamJudge.add(list, RamSample(it.toLong(), 5000, 12000, setOf("a", "b"), setOf("b", "c"))) }
        assertEquals(RamJudge.MAX_SAMPLES, list.size)
        assertEquals(50L, list.first().time)
        assertEquals(setOf("c"), list.first().bg) // quem esteve na tela não conta como "só segundo plano"
        assertEquals(list, RamJudge.fromJson(RamJudge.toJson(list)))
        assertTrue(RamJudge.fromJson("lixo").isEmpty())
        val many = RamJudge.add(emptyList(), RamSample(1, 5000, 12000, (1..80).map { "p$it" }.toSet(), emptySet()))
        assertEquals(RamJudge.MAX_APPS_PER_SAMPLE, many.single().fg.size)
    }

    @Test fun entendeAPergunta() {
        for (q in listOf("quais apps usaram mais ram", "quais apps usam mais ram", "quem esta comendo a memoria", "qual app gasta mais memoria ram", "apps que mais consomem ram", "quem esta usando a ram", "qual aplicativo pesa mais na memoria"))
            assertTrue(q, RamJudge.asks(q))
        for (q in listOf("ram", "como esta a memoria", "quanta ram livre", "quais apps ocupam mais espaco", "quais apps ocupam mais memoria", "o que voce lembra neste chat", "memorias", "destrancar memorias",
            "me avise se a ram passar de 90", "grafico da ram", "quais apps usam mais bateria", "limpar memoria do chat", "quais apps usam mais internet"))
            assertFalse(q, RamJudge.asks(q))
    }

    @Test fun rankingCompletoComPistasFracasMarcadas() {
        for (seed in listOf(7L, 11L, 42L)) {
            val r = RamJudge.judge(fake(480, seed))
            // os que passaram vêm primeiro, na mesma ordem; depois as pistas fracas
            assertEquals(r.suspects, r.ranking.take(r.suspects.size))
            val hints = r.ranking.drop(r.suspects.size)
            assertTrue(hints.none { it.sure || it.strong })
            assertEquals(hints.sortedByDescending { it.extraMb }, hints)
            assertTrue(hints.all { it.extraMb >= RamJudge.MIN_HINT_MB })
            assertTrue(r.ranking.size <= RamJudge.MAX_RANKING)
            // o inocente e o carona nunca aparecem como certeza
            assertTrue(r.ranking.filter { it.pkg in setOf("leve", "carona") }.none { it.sure })
        }
    }
}
