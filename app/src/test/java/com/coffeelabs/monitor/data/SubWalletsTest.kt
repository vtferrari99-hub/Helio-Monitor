package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * Subcarteiras (1.16.0). Os endereços foram gerados com a biblioteca oficial da Solana em Python (solders) pela
 * frase de teste "abandon ... about" (sem dinheiro), caminho m/44'/501'/(2000+i)'/0'. Se mudar, a frase deixaria de
 * recuperar as subcarteiras.
 */
class SubWalletsTest {
    private val words = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about".split(" ")
    private val main = "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"
    private val utc = ZoneId.of("UTC")

    private fun bot(mode: SubMode = SubMode.SOZINHO, max: Double = 25.0, loss: Double = 3.0) =
        SubWallet("s1", "Hades", 0, "21BmQ5LTZq4TqiJH12uup3b5dJLL9Awq2goWyx4XWKXE", botId = "b1", mode = mode, maxTradeUsdc = max, dayLossPct = loss)

    @Test fun enderecosDaMesmaFrase() {
        val seed = WalletKeys.seed(words)
        assertEquals("21BmQ5LTZq4TqiJH12uup3b5dJLL9Awq2goWyx4XWKXE", SubWallets.address(seed, 0))
        assertEquals("F18ueARF3NxPxXyFnc2cfqxj7WWaHMB68WZk4GujJ3Kh", SubWallets.address(seed, 1))
        assertEquals("ABrWKtSBNWbseieynGyvSMtHmzLsSfe1Dr6MQsKfYyZa", SubWallets.address(seed, 49))
        // nenhuma subcarteira é a carteira principal
        assertFalse(SubWallets.address(seed, 0) == WalletKeys.base58(WalletKeys.publicKey(WalletKeys.derive(seed))))
        assertEquals("m/44'/501'/2000'/0'", SubWallets.pathText(0))
    }

    @Test fun faixaDeIndices() {
        assertTrue(runCatching { SubWallets.path(50) }.isFailure)
        assertTrue(runCatching { SubWallets.path(-2) }.isFailure)
        val list = listOf(bot(), bot().copy(id = "s2", index = 1))
        assertEquals(2, SubWallets.nextIndex(list))
        assertEquals(0, SubWallets.nextIndex(listOf(bot().copy(index = 3))))
    }

    @Test fun nomeELimites() {
        assertNotNull(SubWallets.nameProblem("  ", emptyList()))
        assertNotNull(SubWallets.nameProblem("hades", listOf(bot())))
        assertNull(SubWallets.nameProblem("hades", listOf(bot()), editing = "s1"))
        assertNull(SubWallets.nameProblem("Reserva", listOf(bot())))
        assertNull(SubWallets.limitsProblem(100.0, 3.0))
        assertNotNull(SubWallets.limitsProblem(0.5, 3.0))
        assertNotNull(SubWallets.limitsProblem(null, 3.0))
        assertNotNull(SubWallets.limitsProblem(100.0, 0.1))
        assertNotNull(SubWallets.limitsProblem(100.0, 80.0))
    }

    @Test fun travaDoBotSozinho() {
        assertNull(SubWallets.alone(bot(), 20.0, -1.0))
        assertNull(SubWallets.alone(bot(), 25.0, 0.0))
        assertNotNull(SubWallets.alone(bot(), 25.1, 0.0))            // passou do teto
        assertNotNull(SubWallets.alone(bot(), 10.0, -3.0))           // bateu a perda do dia
        assertNotNull(SubWallets.alone(bot(SubMode.PAUSADO), 10.0, 0.0))
        assertNotNull(SubWallets.alone(bot(SubMode.MANUAL), 10.0, 0.0))
        assertNotNull(SubWallets.alone(bot().copy(botId = null), 10.0, 0.0))
        assertNotNull(SubWallets.alone(bot(), Double.NaN, 0.0))
        assertNotNull(SubWallets.alone(bot(), 0.0, 0.0))
    }

    @Test fun perdaDoDia() {
        val t0 = 1_795_177_800_000L
        val w = SubWallets.roll(bot(), 100.0, t0, utc)
        assertEquals(100.0, w.dayStartUsd!!, 1e-9)
        // mesmo dia: a base não muda
        assertEquals(100.0, SubWallets.roll(w, 90.0, t0 + 3_600_000, utc).dayStartUsd!!, 1e-9)
        // dia seguinte: base nova
        assertEquals(90.0, SubWallets.roll(w, 90.0, t0 + 86_400_000, utc).dayStartUsd!!, 1e-9)
        assertEquals(-4.0, SubWallets.dayPct(w, 96.0), 1e-9)
        assertEquals(0.0, SubWallets.dayPct(bot(), 96.0), 1e-9)
        assertEquals(105.0, SubWallets.valueUsd(500_000_000L, 5_000_000L, 200.0), 1e-9)
    }

    @Test fun quantoOBotPode() {
        val w = bot(max = 25.0)
        // compra: o menor entre o pedido, o teto e o saldo de USDC
        assertEquals(25_000_000L, SubWallets.tradeAmount(w, true, 80_000_000L, 20_000_000L, 100_000_000L, 200.0))
        assertEquals(7_000_000L, SubWallets.tradeAmount(w, true, 80_000_000L, 20_000_000L, 7_000_000L, 200.0))
        assertNull(SubWallets.tradeAmount(w, true, 80_000_000L, 20_000_000L, 500_000L, 200.0))   // menos de 1 USDC
        assertNull(SubWallets.tradeAmount(w, true, 80_000_000L, 1_000_000L, 100_000_000L, 200.0)) // sem SOL para a taxa
        // venda: teto em SOL (25 USDC a 200 = 0,125 SOL) e fica a reserva de 0,01 SOL
        assertEquals(125_000_000L, SubWallets.tradeAmount(w, false, 900_000_000L, 1_000_000_000L, 0L, 200.0))
        assertEquals(40_000_000L, SubWallets.tradeAmount(w, false, 900_000_000L, 50_000_000L, 0L, 200.0))
        assertNull(SubWallets.tradeAmount(w, false, 900_000_000L, 10_000_000L, 0L, 200.0))
        assertNull(SubWallets.tradeAmount(w, false, 900_000_000L, 1_000_000_000L, 0L, 0.0))
    }

    @Test fun recolher() {
        val (empty, why) = SubWallets.sweep(5_000L, 0L, true)
        assertNull(empty); assertNotNull(why)
        val (p1, _) = SubWallets.sweep(20_000_000L, 50_000_000L, true)
        assertEquals(SweepPlan(50_000_000L, false, 20_000_000L - WalletTx.FEE_LAMPORTS), p1)
        val (p2, _) = SubWallets.sweep(20_000_000L, 50_000_000L, false)
        assertEquals(SweepPlan(50_000_000L, true, 20_000_000L - WalletTx.FEE_LAMPORTS - WalletTx.TOKEN_ACCOUNT_RENT), p2)
        // tem USDC mas não tem SOL para a taxa
        val (p3, why3) = SubWallets.sweep(1_000L, 50_000_000L, true)
        assertNull(p3); assertNotNull(why3)
        // as instruções: abre a conta USDC da principal, manda o USDC e depois o SOL, sempre para a principal
        val ixs = SubWallets.sweepInstructions(p2!!, bot().address, main, "5N3f1tj9v1vc5TUZ8S7mCAnVmjVKrfnzXWhxLaxyZAgt")
        assertEquals(3, ixs.size)
        assertEquals(1, SubWallets.sweepInstructions(SweepPlan(0, false, 1_000L), bot().address, main, null).size)
        assertTrue(runCatching { SubWallets.sweepInstructions(p1!!, main, main, "x") }.isFailure)
        assertTrue(runCatching { SubWallets.sweepInstructions(p1!!, bot().address, main, null) }.isFailure)
    }

    @Test fun guardarELer() {
        val list = listOf(bot(), bot(SubMode.MANUAL).copy(id = "s2", name = "Reserva", index = 1, address = "F18ueARF3NxPxXyFnc2cfqxj7WWaHMB68WZk4GujJ3Kh", botId = null))
        assertEquals(list, SubWallets.decode(SubWallets.encode(list)))
        // modo estranho vira pausado; "sozinho" sem bot vira manual; endereço inválido some
        val raw = """[{"id":"a","n":"x","i":0,"a":"21BmQ5LTZq4TqiJH12uup3b5dJLL9Awq2goWyx4XWKXE","b":"b1","m":"TURBO"},
            {"id":"b","n":"y","i":1,"a":"F18ueARF3NxPxXyFnc2cfqxj7WWaHMB68WZk4GujJ3Kh","m":"SOZINHO"},
            {"id":"c","n":"z","i":2,"a":"nao-e-endereco","m":"MANUAL"}]"""
        val d = SubWallets.decode(raw)
        assertEquals(2, d.size)
        assertEquals(SubMode.PAUSADO, d[0].mode)
        assertEquals(SubMode.MANUAL, d[1].mode)
        assertTrue(SubWallets.decode("lixo").isEmpty())
    }

    @Test fun estoque() {
        val seed = WalletKeys.seed(words)
        // é a conta 2 da Phantom: o mesmo endereço do WalletAccounts
        assertEquals("Hh8QwFUA6MtVu1qAoq12ucvFHNwCcVTV7hpWjeY1Hztb", SubWallets.address(seed, SubWallets.ESTOQUE_INDEX))
        assertEquals("m/44'/501'/1'/0'", SubWallets.pathText(SubWallets.ESTOQUE_INDEX))
        val e = SubWallet("estoque", "Estoque", SubWallets.ESTOQUE_INDEX, "Hh8QwFUA6MtVu1qAoq12ucvFHNwCcVTV7hpWjeY1Hztb")
        assertTrue(e.estoque)
        assertFalse(bot().estoque)
        // nunca opera sozinho, nem se alguém mexer no que está guardado
        assertNotNull(SubWallets.alone(e.copy(botId = "b1", mode = SubMode.SOZINHO), 1.0, 0.0))
        val raw = """[{"id":"estoque","n":"Estoque","i":-1,"a":"Hh8QwFUA6MtVu1qAoq12ucvFHNwCcVTV7hpWjeY1Hztb","b":"b1","m":"SOZINHO"}]"""
        val d = SubWallets.decode(raw).single()
        assertTrue(d.estoque); assertNull(d.botId); assertEquals(SubMode.MANUAL, d.mode)
        assertEquals(listOf(e), SubWallets.decode(SubWallets.encode(listOf(e))))
        // não ocupa a vaga das outras
        assertEquals(0, SubWallets.nextIndex(listOf(e)))
    }

    @Test fun botDoTreinoReservado() {
        // 1.17.0: subcarteira reservada para um bot que ainda treina; sozinho vale, mas só opera quando tiver botId
        val r = bot().copy(botId = null, fighter = "HADES")
        assertTrue(r.hasBot)
        assertNotNull(SubWallets.alone(r, 10.0, 0.0))
        assertNull(SubWallets.alone(r.copy(botId = "b9", fighter = null), 10.0, 0.0))
        val d = SubWallets.decode(SubWallets.encode(listOf(r))).single()
        assertEquals(r, d)
        assertEquals(SubMode.SOZINHO, d.mode)
        // sem bot e sem treino, "sozinho" vira manual
        assertEquals(SubMode.MANUAL, SubWallets.decode(SubWallets.encode(listOf(r.copy(fighter = null)))).single().mode)
        assertFalse(bot().copy(botId = null).hasBot)
    }
}
