package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotStrategyTest {
    private val h = 3_600_000L
    private fun base(kind: StratKind) = BotStrategy.fromDraft(StratDraft(kind), "x", 100.0, 0L)!!

    @Test fun conversaVirouEstrategia() {
        val q = BotStrategy.parse("cria um bot que compra 20 usdc de sol quando cair 7%")!!
        assertEquals(StratKind.QUEDA, q.kind); assertEquals(20.0, q.buyUsdc!!, 1e-9); assertEquals(7.0, q.dropPct!!, 1e-9)

        val p = BotStrategy.parse("Bot: comprar 15 dólares de SOL toda semana, até 8 compras")!!
        assertEquals(StratKind.PARTES, p.kind); assertEquals(168, p.everyHours); assertEquals(8, p.maxBuys); assertEquals(15.0, p.buyUsdc!!, 1e-9)
        assertEquals(12, BotStrategy.parse("bot compra 5 usdc a cada 12 horas")!!.everyHours)
        assertEquals(72, BotStrategy.parse("bot compra 5 usdc a cada 3 dias")!!.everyHours)
        assertEquals(24, BotStrategy.parse("estratégia de comprar 5 usdc todo dia")!!.everyHours)

        val r = BotStrategy.parse("bot rsi compra abaixo de 25 vende acima de 75 com 10 usdc")!!
        assertEquals(StratKind.RSI, r.kind); assertEquals(25.0, r.rsiBuy!!, 1e-9); assertEquals(75.0, r.rsiSell!!, 1e-9)
        val rd = BotStrategy.parse("bot de rsi")!!
        assertEquals(30.0, rd.rsiBuy!!, 1e-9); assertEquals(70.0, rd.rsiSell!!, 1e-9)

        val m = BotStrategy.parse("robô das médias 50 e 9")!!
        assertEquals(StratKind.MEDIAS, m.kind); assertEquals(9, m.fast); assertEquals(50, m.slow)

        val f = BotStrategy.parse("bot faixa entre 120 e 150, 25 usdc por compra, stop 8%")!!
        assertEquals(StratKind.FAIXA, f.kind); assertEquals(120.0, f.buyBelow!!, 1e-9); assertEquals(150.0, f.sellAbove!!, 1e-9); assertEquals(8.0, f.stopPct!!, 1e-9)

        val g = BotStrategy.parse("bot compra na queda de 5% e vende com lucro de 12%")!!
        assertEquals(5.0, g.dropPct!!, 1e-9); assertEquals(12.0, g.takeProfitPct!!, 1e-9)

        // proteger o que já tem (só vende) continua sendo o bot antigo
        assertFalse(BotStrategy.wants("bot ganho 8 perda 4"))
        assertFalse(BotStrategy.wants("pausa o bot"))
        assertNull(BotStrategy.parse("qual o saldo?"))
        // pediu bot que compra, sem dizer como: a tela pergunta o tipo
        val any = BotStrategy.parse("quero um bot que compra sol")!!
        assertNull(any.kind); assertNull(BotStrategy.fromDraft(any, "y", 100.0, 0))
    }

    @Test fun padroesENasceEmTreino() {
        val s = BotStrategy.fromDraft(StratDraft(StratKind.QUEDA), "a", 140.0, 5L)!!
        assertTrue(s.paper); assertEquals(10.0, s.buyUsdc, 1e-9); assertEquals(5.0, s.dropPct!!, 1e-9); assertEquals(140.0, s.refUsd!!, 1e-9)
        assertNull(BotStrategy.problem(s))
        assertEquals(168, base(StratKind.PARTES).everyHours)
        // faixa sem preços: precisa perguntar
        assertNotNull(BotStrategy.problem(base(StratKind.FAIXA)))
        assertNotNull(BotStrategy.problem(s.copy(buyUsdc = 0.5)))
        assertNotNull(BotStrategy.problem(base(StratKind.RSI).copy(rsiBuy = 70.0, rsiSell = 30.0)))
        assertNotNull(BotStrategy.problem(base(StratKind.MEDIAS).copy(fast = 50, slow = 20)))
        assertTrue(BotStrategy.describe(s).startsWith("Compra 10,00 USDC de SOL se cair 5%"))
    }

    @Test fun quedaCompraEVendeNoLucro() {
        var s = base(StratKind.QUEDA).copy(takeProfitPct = 10.0, refUsd = 100.0)
        val c = List(5) { 100.0 }
        assertNull(BotStrategy.decide(s, c, 96.0, 10 * h))
        val buy = BotStrategy.decide(s, c, 94.0, 10 * h)!!
        assertTrue(buy.buy); assertEquals(10_000_000L, buy.amount)
        s = BotStrategy.paperFill(s, buy)
        assertEquals(1, s.buys); assertTrue(s.position.lamports > 0)
        // espera uma hora entre decisões
        assertNull(BotStrategy.decide(s, c, 200.0, 10 * h + 1))
        // só 1 compra na queda; com +10% sobre o médio, vende
        val avg = s.position.avgUsd!!
        assertNull(BotStrategy.decide(s, c, avg * 1.05, 12 * h))
        val sell = BotStrategy.decide(s, c, avg * 1.11, 12 * h)!!
        assertFalse(sell.buy); assertEquals(s.position.lamports, sell.amount)
        s = BotStrategy.paperFill(s, sell)
        assertEquals(0L, s.position.lamports); assertEquals(0, s.buys)
        assertTrue(s.paperProfitUsd > 0)
        // a referência vira o preço da venda
        assertEquals(avg * 1.11, s.refUsd!!, 1e-9)
    }

    @Test fun partesRespeitaIntervaloEMaximo() {
        var s = base(StratKind.PARTES).copy(everyHours = 24, maxBuys = 2)
        val c = listOf(100.0)
        var t = 30 * h
        val a = BotStrategy.decide(s, c, 100.0, t)!!; s = BotStrategy.paperFill(s, a)
        assertNull(BotStrategy.decide(s, c, 100.0, t + 23 * h))
        val b = BotStrategy.decide(s, c, 100.0, t + 24 * h)!!; s = BotStrategy.paperFill(s, b)
        t += 24 * h
        assertNull(BotStrategy.decide(s, c, 100.0, t + 48 * h)) // chegou ao máximo
        assertEquals(2, s.buys)
    }

    @Test fun rsiCruzaAsLinhas() {
        val s = base(StratKind.RSI)
        // sobe devagar e despenca: o RSI cruza para baixo de 30 na última vela
        val down = (0 until 30).map { 100.0 + it * 0.1 } + listOf(98.0, 95.0, 91.0, 86.0)
        val r = WalletLogic.rsi(down, 14)
        val cross = (1 until r.size).first { r[it - 1] != null && r[it - 1]!! >= 30 && r[it]!! < 30 }
        val sig = BotStrategy.decide(s, down.subList(0, cross + 1), down[cross], 100 * h)
        assertNotNull(sig); assertTrue(sig!!.buy)
        // sem cruzar (já estava embaixo): não compra de novo na mesma vela
        assertNull(BotStrategy.decide(s, down.subList(0, cross + 2).let { if (r[cross + 1]!! < 30) it else down.subList(0, 3) }, 80.0, 100 * h))
        // sem velas suficientes: espera
        assertNull(BotStrategy.decide(s, down.subList(0, 10), 50.0, 100 * h))
    }

    @Test fun mediasCruzam() {
        val s = base(StratKind.MEDIAS).copy(fast = 3, slow = 6)
        val c = listOf(10.0, 9.0, 8.0, 7.0, 6.0, 5.0, 5.0, 5.0, 9.0, 12.0)
        val up = (7 until c.size).firstOrNull { BotStrategy.decide(s, c.subList(0, it + 1), c[it], 100 * h)?.buy == true }
        assertNotNull(up)
        var held = BotStrategy.paperFill(s, BotStrategy.decide(s, c.subList(0, up!! + 1), c[up], 100 * h)!!)
        val fall = c.subList(0, up + 1) + listOf(4.0, 2.0, 1.0)
        val sell = (up + 1 until fall.size).firstNotNullOfOrNull { BotStrategy.decide(held, fall.subList(0, it + 1), fall[it], 200 * h)?.takeIf { s -> !s.buy } }
        assertNotNull(sell)
    }

    @Test fun faixaEStop() {
        var s = base(StratKind.FAIXA).copy(buyBelow = 90.0, sellAbove = 110.0, stopPct = 10.0)
        val c = listOf(100.0)
        assertNull(BotStrategy.decide(s, c, 95.0, 10 * h))
        s = BotStrategy.paperFill(s, BotStrategy.decide(s, c, 89.0, 10 * h)!!)
        val stop = BotStrategy.decide(s, c, 75.0, 12 * h)!!
        assertFalse(stop.buy); assertTrue(stop.why.contains("caiu"))
        val s2 = BotStrategy.paperFill(base(StratKind.FAIXA).copy(buyBelow = 90.0, sellAbove = 110.0), StratSignal(true, 10_000_000, 89.0, 0, ""))
        assertTrue(BotStrategy.decide(s2, c, 111.0, 12 * h)!!.why.contains("passou"))
    }

    @Test fun sinalValendoEsperaDigitalEVence() {
        val s = base(StratKind.QUEDA).copy(paper = false)
        val sig = BotStrategy.decide(s, listOf(100.0), 90.0, 10 * h)!!
        val waiting = s.copy(pending = sig, lastSignalAt = sig.at)
        assertNull(BotStrategy.decide(waiting, listOf(100.0), 80.0, 20 * h))
        assertFalse(BotStrategy.expired(waiting, 11 * h))
        assertTrue(BotStrategy.expired(waiting, 13 * h))
        // pausada não decide
        assertNull(BotStrategy.decide(s.copy(active = false), listOf(100.0), 50.0, 10 * h))
        assertNull(BotStrategy.decide(s, listOf(100.0), Double.NaN, 10 * h))
    }

    @Test fun testeNoPassado() {
        val n = 400
        val times = (0 until n).map { 1_700_000_000L + it * 3600L }
        // cai de 100 a 80 e volta a 110
        val closes = (0 until n).map { i -> if (i < 200) 100.0 - i * 0.1 else 80.0 + (i - 200) * 0.15 }
        val q = base(StratKind.QUEDA).copy(dropPct = 10.0, takeProfitPct = 20.0)
        val b = BotStrategy.backtest(q, times, closes)!!
        assertEquals(1, b.buys); assertEquals(1, b.sells)
        assertTrue(b.botPct > 15); assertTrue(b.worstPct < 0)
        assertEquals((closes.last() / closes.first() - 1) * 100, b.holdPct, 1e-6)
        assertTrue(BotStrategy.speakBacktest(b).contains("não garante o futuro"))
        val p = BotStrategy.backtest(base(StratKind.PARTES).copy(everyHours = 24, maxBuys = 10), times, closes)!!
        assertEquals(10, p.buys)
        assertNull(BotStrategy.backtest(q, times.take(1), closes.take(1)))
    }

    @Test fun guardaELeDeVolta() {
        val s = BotStrategy.paperFill(base(StratKind.FAIXA).copy(buyBelow = 90.0, sellAbove = 110.0, takeProfitPct = 5.0), StratSignal(true, 10_000_000, 89.0, 7L, "x"))
            .copy(pending = StratSignal(false, 123, 111.0, 9L, "passou"))
        val back = BotStrategy.decode(BotStrategy.encode(listOf(s, base(StratKind.RSI))))
        assertEquals(2, back.size)
        assertEquals(s, back[0])
        assertEquals(StratKind.RSI, back[1].kind)
        assertTrue(BotStrategy.decode("lixo").isEmpty())
    }

    @Test fun criteriosParaSubirParaAWallet() {
        val day = 86_400_000L
        // bot de 10 USDC × 3 compras = 30 de dinheiro; começa sem nada: nenhum critério de resultado passa
        val s0 = base(StratKind.QUEDA).copy(buyUsdc = 10.0, maxBuys = 3, createdAt = 0)
        val g0 = BotStrategy.gate(s0, 0L, null)
        assertFalse(g0.ready)
        assertEquals(6, g0.checks.size)
        assertEquals(listOf(false, false, false, true, true, false), g0.checks.map { it.ok })
        // 6 compras e vendas de mentira com +3% cada (já com o custo): lucro realizado de 1,8 em 30 = +6%
        var s = s0
        repeat(6) { i ->
            s = BotStrategy.paperFill(s, StratSignal(true, 10_000_000, 100.0, i * day, "t"))
            val sol = s.position.lamports
            s = BotStrategy.paperFill(s, StratSignal(false, sol, 100.0 * 1.03 / (1 - BotStrategy.FEE) / (1 - BotStrategy.FEE), i * day + 1, "t"))
        }
        assertEquals(6, s.paperSells)
        assertEquals(0.0, s.paperWorstSellPct, 1e-9)
        assertEquals(6.0, s.paperProfitUsd / BotStrategy.capital(s) * 100, 0.05)
        val good = Backtest(18.0, 4, 4, 3.0, 1.0, -1.5)
        // ainda faltam os 14 dias
        assertFalse(BotStrategy.gate(s, 13 * day, good).ready)
        assertTrue(BotStrategy.gate(s, 14 * day, good).ready)
        assertTrue(BotStrategy.liveGateOk(s, 14 * day))
        // teste no passado ruim, ou ainda não feito: não sobe
        assertFalse(BotStrategy.gate(s, 14 * day, null).ready)
        assertFalse(BotStrategy.gate(s, 14 * day, good.copy(botPct = -0.1)).ready)
        assertFalse(BotStrategy.gate(s, 14 * day, good.copy(worstPct = -3.5)).ready)
        // uma venda com perda de 2%: barra, mesmo com lucro no total
        val lost = s.copy(paperWorstSellPct = -2.0)
        assertFalse(BotStrategy.gate(lost, 14 * day, good).ready)
        // queda de 2,5 pontos no caminho: barra
        assertFalse(BotStrategy.gate(s.copy(paperWorstDdPct = -2.5), 14 * day, good).ready)
        // quem já subiu não "passa" de novo; voltar ao treino recomeça do zero
        assertFalse(BotStrategy.gate(s.copy(promoted = true, paper = false), 14 * day, good).ready)
        val again = BotStrategy.restartTraining(s.copy(promoted = true, paper = false), 20 * day)
        assertTrue(again.paper && !again.promoted)
        assertEquals(0, again.paperSells); assertEquals(0.0, again.paperProfitUsd, 1e-9); assertEquals(20 * day, again.trainSince)
        assertFalse(BotStrategy.gate(again, 30 * day, good).ready)
    }

    @Test fun quedaNoCaminhoDoTreino() {
        // comprou 10 USDC a 100 (30 de dinheiro): o preço cai 10% → a posição perde ~1 dólar = ~3,3 pontos
        var s = BotStrategy.paperFill(base(StratKind.QUEDA).copy(buyUsdc = 10.0, maxBuys = 3), StratSignal(true, 10_000_000, 100.0, 1L, "t"))
        s = BotStrategy.trackPaper(s, 100.0)
        s = BotStrategy.trackPaper(s, 90.0)
        assertTrue(s.paperWorstDdPct < -3.0 && s.paperWorstDdPct > -4.0)
        // subir depois não apaga a pior queda
        val up = BotStrategy.trackPaper(s, 120.0)
        assertEquals(s.paperWorstDdPct, up.paperWorstDdPct, 1e-9)
        assertTrue(up.paperPeakPct > 5.0)
        // valendo não anota treino
        val real = s.copy(paper = false)
        assertEquals(real, BotStrategy.trackPaper(real, 50.0))
        // guarda e lê de volta os campos novos; arquivo da 1.7.0 valendo conta como já subido
        val back = BotStrategy.decode(BotStrategy.encode(listOf(up.copy(promoted = true, gateNotified = true, trainSince = 9L)))).single()
        assertEquals(up.copy(promoted = true, gateNotified = true, trainSince = 9L), back)
        val old = org.json.JSONArray(BotStrategy.encode(listOf(real))).also { it.getJSONObject(0).remove("pm") }.toString()
        assertTrue(BotStrategy.decode(old).single().promoted)
    }
}
