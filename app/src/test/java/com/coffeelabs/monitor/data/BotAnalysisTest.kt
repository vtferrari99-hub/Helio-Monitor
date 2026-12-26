package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class BotAnalysisTest {
    private val h = 3_600_000L
    private val up = (0 until 120).map { 100.0 + it * 0.5 }
    private val down = (0 until 120).map { 160.0 - it * 0.5 }
    /** Onda: sobe e desce a cada ~40 velas, em volta de 100. */
    private val wave = (0 until 400).map { 100.0 + 8 * sin(it * 2 * Math.PI / 40) }

    @Test fun indicadoresConvencionais() {
        assertEquals(159.5 - 9.5 * 0.5, BotAnalysis.sma(up, 20)!!, 1e-9)
        assertNull(BotAnalysis.sma(up, 500))
        assertEquals(100.0, BotAnalysis.rsi(up, 14)!!, 1e-9)
        assertEquals(0.0, BotAnalysis.rsi(down, 14)!!, 1e-9)
        assertEquals(50.0, BotAnalysis.rsi(List(40) { 10.0 }, 14)!!, 1e-9)
        // subindo em linha reta: a média exponencial fica abaixo do preço e o MACD fica estável (histograma perto de zero)
        assertTrue(BotAnalysis.ema(up, 21)!! < up.last())
        assertEquals(0.0, BotAnalysis.macdHist(up, 12, 26)!!, 1e-6)
        // virou para cima depois de cair: histograma positivo
        assertTrue(BotAnalysis.macdHist(down + (0 until 20).map { 100.5 + it * 2 }, 12, 26)!! > 0)
        assertTrue(BotAnalysis.bollingerPos(up, 20)!! > 0.8)
        assertTrue(BotAnalysis.bollingerPos(down, 20)!! < 0.2)
        assertEquals(0.5, BotAnalysis.bollingerPos(List(30) { 5.0 }, 20)!!, 1e-9)
    }

    @Test fun votosENota() {
        val b = Brain()
        // tendência e momento a favor na alta; RSI, Bollinger e suporte contra (esticado)
        val v = BotAnalysis.votes(b, up).associate { it.metric.kind to it.vote }
        assertEquals(7, v.size)
        assertTrue(v[MetricKind.TENDENCIA]!! > 0 && v[MetricKind.MOMENTO]!! > 0 && v[MetricKind.EMA]!! > 0)
        assertTrue(v[MetricKind.RSI]!! < 0 && v[MetricKind.BOLLINGER]!! < 0 && v[MetricKind.SUPORTE]!! < 0)
        assertTrue(v.values.all { it in -1.0..1.0 })
        val s = BotAnalysis.score(b, up)!!
        assertTrue(s in -1.0..1.0)
        // poucas velas: sem nota
        assertNull(BotAnalysis.score(b, up.take(10)))
        // dar peso à tendência puxa a nota para cima; dar peso ao RSI puxa para baixo
        val trend = BotAnalysis.CONVENTIONAL.first { it.kind == MetricKind.TENDENCIA }.id
        val rsi = BotAnalysis.CONVENTIONAL.first { it.kind == MetricKind.RSI }.id
        assertTrue(BotAnalysis.score(b.copy(weights = mapOf(trend to 3.0)), up)!! > s)
        assertTrue(BotAnalysis.score(b.copy(weights = mapOf(rsi to 3.0)), up)!! < s)
        assertTrue(BotAnalysis.speak("Hades", b, up).contains("nota"))
        assertTrue(BotAnalysis.speak("Hades", b, up.take(5)).contains("ainda não tem velas"))
    }

    @Test fun aprendeComAcertoEErro() {
        val trend = BotAnalysis.CONVENTIONAL.first { it.kind == MetricKind.TENDENCIA }.id
        val rsi = BotAnalysis.CONVENTIONAL.first { it.kind == MetricKind.RSI }.id
        val in1 = BotAnalysis.onBuy(Brain(), up)
        assertEquals(7, in1.entry.size)
        // acertou: quem votou a favor (tendência) ganha peso; quem votou contra (RSI) perde
        val won = BotAnalysis.onSell(in1, hit = true)
        assertTrue(won.weights[trend]!! > 1.0 && won.weights[rsi]!! < 1.0)
        assertTrue(won.entry.isEmpty())
        // errou: o contrário
        val lost = BotAnalysis.onSell(in1, hit = false)
        assertTrue(lost.weights[trend]!! < 1.0 && lost.weights[rsi]!! > 1.0)
        // os pesos ficam entre o mínimo e o máximo, mesmo com muitas trocas
        var b = Brain()
        repeat(60) { b = BotAnalysis.onSell(BotAnalysis.onBuy(b, up), hit = true) }
        assertTrue(b.weights.values.all { it in BotAnalysis.MIN_W..BotAnalysis.MAX_W })
        assertEquals(BotAnalysis.MAX_W, b.weights[trend]!!, 1e-9)
        // sem entrada guardada, nada muda
        assertEquals(Brain(), BotAnalysis.onSell(Brain(), true))
    }

    @Test fun criaMetricasProprias() {
        // numa onda, comprar perto do fundo funciona: suporte e Bollinger têm vantagem; seguir o momento, não
        assertTrue(BotAnalysis.edge(Metric(MetricKind.SUPORTE, 40), wave)!! > 0)
        assertTrue(BotAnalysis.edge(Metric(MetricKind.MOMENTO, 20), wave)!! < 0)
        assertNull(BotAnalysis.edge(Metric(MetricKind.RSI, 14), wave.take(70)))
        var b = Brain()
        var said: String? = null
        // alguns dias de criação: fica com no máximo 3, todas com vantagem positiva nas velas
        for (d in 1..8) { val (nb, s) = BotAnalysis.evolve(b, wave, d * BotAnalysis.DAY_MS, 1000L + d); b = nb; if (s != null) said = s }
        assertNotNull(said)
        assertTrue(b.custom.isNotEmpty() && b.custom.size <= BotAnalysis.MAX_CUSTOM)
        assertTrue(b.custom.all { it.custom && (BotAnalysis.edge(it, wave) ?: 0.0) > 0.0 })
        assertEquals(b.custom.size, b.custom.map { it.id }.distinct().size)
        // no máximo uma rodada por dia
        assertEquals(b, BotAnalysis.evolve(b, wave, 8 * BotAnalysis.DAY_MS + h, 99L).first)
        // métrica própria que parou de funcionar é descartada
        val bad = b.copy(custom = listOf(Metric(MetricKind.MOMENTO, 20, custom = true)), inventedAt = 0)
        val (fixed, why) = BotAnalysis.evolve(bad, wave, 20 * BotAnalysis.DAY_MS, 5L)
        assertTrue(fixed.custom.none { it.id == "MOMENTO:20:0" })
        assertTrue(why!!.contains("descartou"))
        // combinada: só vota quando as duas concordam
        val mix = Metric(MetricKind.TENDENCIA, 20, 50, custom = true, mix = Metric(MetricKind.RSI, 14))
        assertEquals(0.0, BotAnalysis.vote(mix, up)!!, 1e-9)
        assertTrue(mix.label.contains("+"))
        // guarda e lê de volta
        val full = b.copy(custom = b.custom + mix, weights = mapOf("RSI:14:0" to 1.7), entry = mapOf("EMA:21:0" to -0.4), inventedAt = 7L).let { it.copy(custom = it.custom.take(3)) }
        assertEquals(full, BotAnalysis.decode(BotAnalysis.encode(full)))
    }

    @Test fun estrategiaDeAnaliseCompraEVende() {
        val s = BotStrategy.fromDraft(StratDraft(StratKind.ANALISE, buyUsdc = 100.0, takeProfitPct = 5.0, stopPct = 1.0), "a", 100.0, 0L)!!
        assertNotNull(s.brain); assertEquals(1, s.maxBuys)
        assertNull(BotStrategy.problem(s))
        assertTrue(BotStrategy.describe(s).contains("análise do gráfico"))
        // poucas velas: não decide
        assertNull(BotStrategy.decide(s, wave.take(30), 100.0, 10 * h))
        // roda a onda: compra com a nota a favor e vende (ganho, perda ou nota contra), aprendendo no caminho
        // primeiro estuda o gráfico (sem isso, tendência e reversão se anulam e a nota fica perto de zero)
        assertTrue(kotlin.math.abs(BotAnalysis.score(Brain(), wave.subList(0, 160))!!) < 0.25)
        val studied = BotAnalysis.evolve(Brain(), wave.subList(0, 150), 3 * BotAnalysis.DAY_MS, 7L).first
        assertTrue(studied.weights.values.any { it > 1.5 } && studied.weights.values.any { it < 0.8 })
        var cur = s.copy(brain = studied)
        var buys = 0; var sells = 0
        for (i in 150 until wave.size) {
            val closes = wave.subList(0, i + 1)
            val sig = BotStrategy.decide(cur, closes, wave[i], i * h) ?: continue
            val hit = !sig.buy && sig.amount / 1e9 * sig.priceUsd * (1 - BotStrategy.FEE) > cur.position.usdcSpent
            cur = BotStrategy.learn(BotStrategy.paperFill(cur, sig), sig, closes, hit)
            if (sig.buy) { buys++; assertTrue(sig.why.contains("análise do gráfico")); assertTrue(cur.brain!!.entry.isNotEmpty()) } else sells++
        }
        assertTrue(buys >= 3 && sells >= 3)
        assertTrue(cur.brain!!.weights.isNotEmpty())
        // o teste no passado funciona com este tipo, e a conversa entende o pedido
        assertNotNull(BotStrategy.backtest(s, wave.indices.map { it * 3600L }, wave))
        assertEquals(StratKind.ANALISE, BotStrategy.parse("bot que faz análise do gráfico com 50 usdc, lucro de 4% e stop 1%")!!.kind)
        assertEquals(StratKind.RSI, BotStrategy.parse("bot rsi")!!.kind)
        // guarda e lê de volta com o cérebro
        assertEquals(cur, BotStrategy.decode(BotStrategy.encode(listOf(cur))).single())
    }

}
