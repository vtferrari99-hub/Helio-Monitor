package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/** 1.9.0: estilos opostos, vários tempos, clima, custo real e diário explicado. */
class BotMindTest {
    private val h = 3_600_000L

    private fun rising(n: Int = 300) = (0 until n).map { 100.0 * Math.pow(1.002, it.toDouble()) * (1 + 0.001 * sin(it / 2.0)) }
    private fun falling(n: Int = 300) = (0 until n).map { 100.0 * Math.pow(0.998, it.toDouble()) * (1 + 0.001 * sin(it / 2.0)) }
    private fun sideways(n: Int = 300) = (0 until n).map { 100.0 + 1.5 * sin(it / 3.0) }
    private fun nervous(n: Int = 300) = sideways(n - 24) + (0 until 24).map { if (it % 2 == 0) 106.0 else 94.0 }

    /** Bot de faixa que sempre "quer" comprar (preço sempre abaixo de 1 milhão), com o jeito [st]. */
    private fun eager(st: BotStyle?, tp: Double = 5.0) =
        BotStrategy.fromDraft(StratDraft(StratKind.FAIXA, buyUsdc = 300.0, buyBelow = 1e6, sellAbove = 2e6, takeProfitPct = tp, stopPct = 2.0, maxBuys = 1), "t", 100.0, 0L)!!
            .copy(style = st, styleSince = if (st == null) 0 else 1L)

    @Test fun tempos() {
        val c = (1..48).map { it.toDouble() }
        assertEquals(listOf(4.0, 8.0, 12.0, 16.0, 20.0, 24.0, 28.0, 32.0, 36.0, 40.0, 44.0, 48.0), BotMind.resample(c, 4))
        assertEquals(listOf(24.0, 48.0), BotMind.resample(c, 24))
        val up = BotMind.frames(rising())
        assertTrue(up.h1!! > 0 && up.h4!! > 0 && up.d1!! > 0)
        val down = BotMind.frames(falling())
        assertTrue(down.h1!! < 0 && down.h4!! < 0 && down.d1!! < 0)
        // poucas velas: o tempo de 1 dia fica sem leitura
        assertNull(BotMind.frames(rising(100)).d1)
    }

    @Test fun clima() {
        assertEquals(Climate.ALTA, BotMind.climate(rising())!!.climate)
        assertEquals(Climate.BAIXA, BotMind.climate(falling())!!.climate)
        assertEquals(Climate.LATERAL, BotMind.climate(sideways())!!.climate)
        assertEquals(Climate.NERVOSO, BotMind.climate(nervous())!!.climate)
        assertNull(BotMind.climate(rising(50)))
        assertTrue(BotMind.speak("Poseidon", BotStyle.TENDENCIA, rising()).contains("clima de alta"))
    }

    @Test fun testeNoPassadoUsaOJeito() {
        val c = falling(450)
        val times = (0 until c.size).map { it * 3_600L }
        val styled = BotStrategy.backtest(eager(BotStyle.TENDENCIA).copy(styleSince = 999_999_999L), times, c)!!
        val plain = BotStrategy.backtest(eager(null), times, c)!!
        // na queda, o que segue a tendência fica de fora; o bot sem jeito compra e perde
        assertEquals(0, styled.buys)
        assertTrue(plain.buys > 0)
        assertTrue(styled.botPct > plain.botPct)
        assertFalse(BotStrategy.legacy(eager(BotStyle.TENDENCIA)))
    }
}
