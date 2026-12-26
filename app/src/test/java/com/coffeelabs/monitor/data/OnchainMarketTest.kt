package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnchainMarketTest {

    private val now = 1_780_000_000L
    private val h = 3_600L

    private fun body(base: String, quote: String, rows: String) =
        """{"data":{"id":"x","type":"ohlcv_request_response","attributes":{"ohlcv_list":[$rows]}},""" +
            """"meta":{"base":{"name":"a","symbol":"SOL","address":"$base"},"quote":{"name":"b","symbol":"USDC","address":"$quote"}}}"""

    private val rows = "[${now - h},151.0,153.0,150.0,152.5,9000.5],[${now - 2 * h},149.0,151.5,148.0,151.0,7000]"

    @Test fun leSolEmUsdcDaMaisVelhaParaAMaisNova() {
        val (c, why) = OnchainMarket.parse(body(OnchainMarket.SOL_MINT, OnchainMarket.USDC_MINT, rows), now)
        assertNull(why)
        assertEquals(2, c.size)
        assertEquals(now - 2 * h, c[0].time)
        assertEquals(151.0, c[0].close, 1e-9)
        assertEquals(152.5, OnchainMarket.last(c)!!, 1e-9)
        assertEquals(153.0, c[1].high, 1e-9)
    }

    @Test fun poolInvertidoEVirado() {
        // USDC/SOL: cada número é quanto SOL vale 1 USDC; o Hélio vira para SOL em USDC (máxima e mínima trocam de lugar)
        val inv = "[${now - h},0.0050,0.0052,0.0048,0.0040,10]"
        val (c, why) = OnchainMarket.parse(body(OnchainMarket.USDC_MINT, OnchainMarket.SOL_MINT, inv), now)
        assertNull(why)
        assertEquals(200.0, c[0].open, 1e-6)
        assertEquals(250.0, c[0].close, 1e-6)
        assertEquals(1 / 0.0048, c[0].high, 1e-6)
        assertEquals(1 / 0.0052, c[0].low, 1e-6)
        assertTrue(c[0].high >= c[0].low)
    }

    @Test fun recusaPoolQueNaoESolUsdcDeVerdade() {
        // mesmo nome, outra moeda: o que vale é o endereço
        val fake = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1x"
        assertNotNull(OnchainMarket.parse(body(OnchainMarket.SOL_MINT, fake, rows), now).second)
        assertNotNull(OnchainMarket.parse(body(fake, OnchainMarket.USDC_MINT, rows), now).second)
        assertNotNull(OnchainMarket.parse(body(OnchainMarket.SOL_MINT, OnchainMarket.SOL_MINT, rows), now).second)
        assertTrue(OnchainMarket.parse(body(OnchainMarket.SOL_MINT, fake, rows), now).first.isEmpty())
        // sem o bloco das moedas, sem velas ou lixo: recusa
        assertNotNull(OnchainMarket.parse("""{"data":{"attributes":{"ohlcv_list":[$rows]}}}""", now).second)
        assertNotNull(OnchainMarket.parse(body(OnchainMarket.SOL_MINT, OnchainMarket.USDC_MINT, ""), now).second)
        assertNotNull(OnchainMarket.parse("<html>", now).second)
    }

    @Test fun recusaPoolParadoEHoraDoFuturo() {
        val old = "[${now - 5 * h},151.0,153.0,150.0,152.5,1]"
        assertNotNull(OnchainMarket.parse(body(OnchainMarket.SOL_MINT, OnchainMarket.USDC_MINT, old), now).second)
        val future = "[${now + 3 * h},151.0,153.0,150.0,152.5,1]"
        assertNotNull(OnchainMarket.parse(body(OnchainMarket.SOL_MINT, OnchainMarket.USDC_MINT, future), now).second)
    }

    @Test fun pulaVelaEstragada() {
        val bad = "[${now - h},151.0,153.0,150.0,152.5,1],[${now - 2 * h},0,1,1,1,1],[${now - 3 * h},150,149,151,150,1],[${now - 4 * h},\"x\",1,1,1,1],[1,2]"
        val (c, why) = OnchainMarket.parse(body(OnchainMarket.SOL_MINT, OnchainMarket.USDC_MINT, bad), now)
        assertNull(why)
        assertEquals(1, c.size)
    }

    @Test fun precoLongeDaCorretoraFazOsBotsEsperarem() {
        assertFalse(OnchainMarket.diverges(150.0, 150.9))
        assertFalse(OnchainMarket.diverges(150.0, 146.0))
        assertTrue(OnchainMarket.diverges(150.0, 140.0))
        assertTrue(OnchainMarket.diverges(0.0066, 150.0))
        assertTrue(OnchainMarket.diverges(0.0, 150.0))
        assertTrue(OnchainMarket.gapNote(150.0, 140.0).contains("USDC"))
    }

    @Test fun enderecoSoLevaOPoolEOPeriodo() {
        val u = OnchainMarket.url(OnchainMarket.POOLS[0])
        assertTrue(u.startsWith("https://api.geckoterminal.com/api/v2/networks/solana/pools/${OnchainMarket.POOLS[0]}/ohlcv/hour?"))
        // 1.9.0: 21 dias de velas de 1 h, para os tempos de 4 h e de 1 dia (continua uma chamada só)
        assertTrue(u.contains("currency=token") && u.contains("limit=${OnchainMarket.LIVE}") && OnchainMarket.LIVE >= 24 * 20)
        assertTrue(OnchainMarket.url(OnchainMarket.POOLS[1], 99_999).contains("limit=1000"))
        assertEquals(2, OnchainMarket.POOLS.distinct().size)
    }

    @Test fun custoRealDoPool() {
        val ok = """{"data":{"attributes":{"name":"SOL / USDC","pool_fee_percentage":"0.25","reserve_in_usd":"12345678.9"}}}"""
        val c = OnchainMarket.parsePool(ok)!!
        assertEquals(0.25, c.poolFeePct, 1e-12); assertEquals(12345678.9, c.reserveUsd!!, 1e-6); assertTrue(c.fromPool)
        // taxa ausente: fica a padrão, com a liquidez lida
        val noFee = OnchainMarket.parsePool("""{"data":{"attributes":{"pool_fee_percentage":null,"reserve_in_usd":"1000000"}}}""")!!
        assertEquals(BotMind.DEFAULT_POOL_FEE_PCT, noFee.poolFeePct, 1e-12); assertFalse(noFee.fromPool)
        // valor absurdo é ignorado; resposta ilegível = estimativa padrão
        assertEquals(BotMind.DEFAULT_POOL_FEE_PCT, OnchainMarket.parsePool("""{"data":{"attributes":{"pool_fee_percentage":"80","reserve_in_usd":"5"}}}""")!!.poolFeePct, 1e-12)
        assertNull(OnchainMarket.parsePool("x"))
        assertNull(OnchainMarket.parsePool("""{"data":{"attributes":{}}}"""))
        assertTrue(OnchainMarket.poolUrl(OnchainMarket.POOLS[0]).endsWith("/networks/solana/pools/${OnchainMarket.POOLS[0]}"))
    }

    @Test fun testeNoPassadoSoUsaHoraFechada() {
        val (c, _) = OnchainMarket.parse(body(OnchainMarket.SOL_MINT, OnchainMarket.USDC_MINT, "[${now - h / 2},151.0,153.0,150.0,152.5,1],[${now - 2 * h},149.0,151.5,148.0,151.0,1]"), now)
        assertEquals(2, c.size)
        assertEquals(1, OnchainMarket.closed(c, now).size)
    }
}
