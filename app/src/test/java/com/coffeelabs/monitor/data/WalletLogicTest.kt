package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletLogicTest {
    // endereços Solana de verdade (públicos): o programa de tokens e a moeda USDC
    private val tokenProgram = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    private val usdcMint = WalletLogic.USDC_MINT
    private val system = "11111111111111111111111111111111"

    private fun candle(t: Long, close: Double, open: Double = close) =
        Candle(t, open, maxOf(open, close) + 0.5, minOf(open, close) - 0.5, close, 10.0)

    @Test fun enderecoSolana() {
        assertTrue(WalletLogic.validAddress(tokenProgram))
        assertTrue(WalletLogic.validAddress(usdcMint))
        assertTrue(WalletLogic.validAddress(system)) // 32 bytes zerados
        assertEquals(32, WalletLogic.base58(tokenProgram)!!.size)
        // letra fora do alfabeto (0, O, I, l), curto demais ou um byte a mais
        assertFalse(WalletLogic.validAddress(tokenProgram.replace('k', '0')))
        assertFalse(WalletLogic.validAddress("TokenkegQfeZyiNwAJb"))
        assertFalse(WalletLogic.validAddress(tokenProgram + "zz"))
        assertFalse(WalletLogic.validAddress("0x742d35Cc6634C0532925a3b844Bc454e4438f44e"))
        assertEquals("Toke…Q5DA", WalletLogic.short(tokenProgram))
        // no meio da frase: maiúsculas e minúsculas importam
        assertEquals(tokenProgram, WalletLogic.findAddress("adicionar endereço $tokenProgram meu"))
        assertNull(WalletLogic.findAddress("adicionar endereço da minha carteira"))
    }

    @Test fun fraseSecretaNuncaEntra() {
        val seed = "abandon ability able about above absent absorb abstract absurd abuse access accident"
        assertTrue(WalletLogic.looksLikeSeed(seed))
        assertFalse(WalletLogic.looksLikeSeed(tokenProgram))
        val (list, why) = WalletLogic.add(emptyList(), seed, "x")
        assertNull(list)
        assertTrue(why!!.contains("frase secreta"))
    }

    @Test fun listaDeEnderecos() {
        val (a, _) = WalletLogic.add(emptyList(), tokenProgram, "  meu\nprincipal  ")
        assertEquals("meu principal", a!!.single().nick)
        val (b, _) = WalletLogic.add(a, usdcMint, "")
        assertEquals("Endereço 2", b!![1].nick)
        assertTrue(WalletLogic.add(b, tokenProgram, "de novo").second!!.contains("já está"))
        assertTrue(WalletLogic.add(b, "nada", "x").second!!.contains("não é um endereço"))
        val back = WalletLogic.decode(WalletLogic.encode(b))
        assertEquals(b, back)
        // o que não for endereço válido fica de fora ao ler
        assertEquals(1, WalletLogic.decode("""[{"a":"$tokenProgram","n":"ok"},{"a":"lixo","n":"x"}]""").size)
        assertTrue(WalletLogic.decode("não é json").isEmpty())
        // limite de 10
        var full = emptyList<WatchedAddress>()
        repeat(WalletLogic.MAX_WATCHED) { i -> full = full + WatchedAddress("x$i", "n") }
        assertTrue(WalletLogic.add(full, tokenProgram, "").second!!.contains("10"))
    }

    @Test fun mediasERsi() {
        assertEquals(listOf(null, null, 2.0, 3.0, 4.0), WalletLogic.sma(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 3))
        // só subindo: RSI 100; só caindo: RSI 0; parado: 50
        val up = (1..30).map { it.toDouble() }
        assertEquals(100.0, WalletLogic.rsi(up).last()!!, 1e-9)
        assertEquals(0.0, WalletLogic.rsi(up.reversed()).last()!!, 1e-9)
        assertEquals(50.0, WalletLogic.rsi(List(30) { 10.0 }).last()!!, 1e-9)
        assertNull(WalletLogic.rsi(up)[13])
        assertNotNull(WalletLogic.rsi(up)[14])
        // conta conhecida (Wilder, 14): ganhos 1 e perdas 0,5 alternando
        val zig = (0..40).map { if (it % 2 == 0) 100.0 + it * 0.25 else 100.0 + it * 0.25 + 0.75 }
        val r = WalletLogic.rsi(zig).last()!!
        assertTrue("RSI fora da faixa: $r", r in 50.0..100.0)
    }

    @Test fun leituraDoGrafico() {
        val rising = (0 until 80).map { candle(1_000L + it * 3600, 100.0 + it) }
        val r = WalletLogic.read(rising)!!
        assertEquals(WalletTrend.ALTA, r.trend)
        assertEquals(179.0, r.last, 1e-9)
        assertTrue(r.sma20!! > r.sma50!!)
        assertTrue(WalletLogic.speak(WalletPeriod.H1, r).contains("alta"))
        assertTrue(WalletLogic.speak(WalletPeriod.H1, r).contains("Fonte: Coinbase"))
        val falling = (0 until 80).map { candle(1_000L + it * 3600, 200.0 - it) }
        assertEquals(WalletTrend.BAIXA, WalletLogic.read(falling)!!.trend)
        // poucas velas: sem média de 50, fica "de lado"
        assertEquals(WalletTrend.LATERAL, WalletLogic.read(rising.take(30))!!.trend)
        assertNull(WalletLogic.read(rising.take(1)))
    }

    @Test fun lerVelasDaCoinbase() {
        // a Coinbase manda da mais nova para a mais velha, tudo em texto
        val json = """{"candles":[
            {"start":"1764252000","low":"139.1","high":"141.9","open":"140.0","close":"141.5","volume":"1200.5"},
            {"start":"1764248400","low":"138.0","high":"140.5","open":"139.0","close":"140.0","volume":"900"},
            {"start":"1764244800","low":"abc","high":"140","open":"139","close":"139","volume":"1"},
            {"start":"1764248400","low":"138.0","high":"140.5","open":"139.0","close":"140.0","volume":"900"}
        ]}"""
        val c = WalletLogic.parseCandles(json)
        assertEquals(listOf(1764248400L, 1764252000L), c.map { it.time })
        assertEquals(141.5, c.last().close, 1e-9)
        assertTrue(WalletLogic.parseCandles("""{"error":"x"}""").isEmpty())
    }

    @Test fun enderecoDasVelasSoLevaParEPeriodo() {
        val url = WalletLogic.candlesUrl(WalletPeriod.H4, 1_764_250_000L)
        assertEquals(
            "https://api.coinbase.com/api/v3/brokerage/market/products/SOL-USD/candles?start=${1_764_250_000L - 14_400L * 150}&end=1764250000&granularity=FOUR_HOUR",
            url,
        )
        assertTrue(WalletPeriod.values().all { WalletLogic.candlesUrl(it, 1L).contains(it.granularity) })
    }

    @Test fun saldoDaRedeSolana() {
        assertEquals(1.5, WalletLogic.parseSol("""{"jsonrpc":"2.0","result":{"context":{"slot":1},"value":1500000000},"id":1}""")!!, 1e-12)
        assertEquals(0.0, WalletLogic.parseSol("""{"result":{"value":0}}""")!!, 0.0)
        assertNull(WalletLogic.parseSol("""{"error":{"code":-32602,"message":"Invalid param"}}"""))
        assertEquals("Invalid param", WalletLogic.rpcError("""{"error":{"code":-32602,"message":"Invalid param"}}"""))
        assertNull(WalletLogic.rpcError("""{"result":{"value":0}}"""))
        val usdc = """{"result":{"value":[
            {"pubkey":"a","account":{"data":{"parsed":{"info":{"mint":"$usdcMint","tokenAmount":{"uiAmountString":"12.5","decimals":6}}}}}},
            {"pubkey":"b","account":{"data":{"parsed":{"info":{"mint":"$usdcMint","tokenAmount":{"uiAmountString":"0.25","decimals":6}}}}}},
            {"pubkey":"c","account":{"data":{"parsed":{"info":{"mint":"$tokenProgram","tokenAmount":{"uiAmountString":"999"}}}}}}
        ]}}"""
        assertEquals(12.75, WalletLogic.parseUsdc(usdc)!!, 1e-9)
        assertEquals(0.0, WalletLogic.parseUsdc("""{"result":{"value":[]}}""")!!, 0.0)
        assertNull(WalletLogic.parseUsdc("""{"error":{"message":"x"}}"""))
        // os pedidos levam só o endereço
        assertTrue(WalletLogic.balanceBody(tokenProgram).contains("\"getBalance\""))
        assertTrue(WalletLogic.usdcBody(tokenProgram).contains(usdcMint))
        assertTrue(WalletLogic.usdcBody(tokenProgram).contains("jsonParsed"))
    }

    @Test fun totalEmReais() {
        val b = listOf(WalletBalance(2.0, 10.0), WalletBalance(0.5, 0.0))
        assertEquals(2.5 * 800 + 10 * 5.5, WalletLogic.totalBrl(b, 800.0, 5.5)!!, 1e-9)
        assertNull(WalletLogic.totalBrl(b, null, 5.5))
        assertNull(WalletLogic.totalBrl(emptyList(), 800.0, 5.5))
        assertEquals("R$ 1.234,50", WalletLogic.brl(1234.5))
        assertEquals("+2,4%", WalletLogic.signed(2.44))
        assertEquals("−1,0%", WalletLogic.signed(-0.96))
        assertEquals("0,0%", WalletLogic.signed(0.01))
        assertEquals("0,2500 SOL", WalletLogic.sol(0.25))
    }

    @Test fun avisoDeRecebimento() {
        val a = WalletBalance(1.0, 10.0)
        assertNull(WalletLogic.arrived(null, a))
        assertNull(WalletLogic.arrived(a, a))
        assertNull(WalletLogic.arrived(a, WalletBalance(1.00005, 10.001)))
        assertNull(WalletLogic.arrived(a, WalletBalance(0.5, 10.0)))
        assertTrue(WalletLogic.arrived(a, WalletBalance(1.05, 10.0))!!.startsWith("Chegou SOL "))
        assertTrue(WalletLogic.arrived(a, WalletBalance(1.0, 20.0))!!.startsWith("Chegou USDC "))
        val both = WalletLogic.arrived(a, WalletBalance(2.0, 20.0))!!
        assertTrue(both.contains("SOL e USDC"))
        // o aviso não conta quanto chegou nem quanto você tem
        assertFalse(Regex("\\d").containsMatchIn(both))
    }
}
