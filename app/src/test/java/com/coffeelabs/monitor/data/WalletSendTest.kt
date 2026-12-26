package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class WalletSendTest {
    private val me = "9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj"
    private val to = "Gvwz67eYCF4yjHWmvXWnHZQGvXGL4z1Z5kgVfwHhUeXZ"
    private val wallet = DestInfo(exists = true, owner = WalletTx.SYSTEM_PROGRAM, onCurve = true)
    private val newWallet = DestInfo(exists = false, owner = null, onCurve = true)

    private fun plan(asset: SendAsset, units: Long, sol: Long = 100_000_000, usdc: List<TokenAccount> = emptyList(), dest: DestInfo = wallet, ata: Boolean = true, known: Set<String> = emptySet(), dst: String = to) =
        WalletSend.plan(asset, me, dst, units, sol, usdc, dest, ata, 10.0, known)

    @Test fun valorDigitado() {
        assertEquals(30_000_000L, WalletSend.parseAmount(SendAsset.SOL, "0,03").first)
        assertEquals(30_000_000L, WalletSend.parseAmount(SendAsset.SOL, "0.03").first)
        assertEquals(1_234_500_000L, WalletSend.parseAmount(SendAsset.USDC, "1.234,5").first)
        assertNotNull(WalletSend.parseAmount(SendAsset.USDC, "0,0000001").second)
        assertNotNull(WalletSend.parseAmount(SendAsset.SOL, "abc").second)
        assertNotNull(WalletSend.parseAmount(SendAsset.SOL, "0").second)
        assertEquals(null to null, WalletSend.parseAmount(SendAsset.SOL, ""))
        assertEquals(12.5, WalletSend.parseBrl("R$ 12,50")!!, 1e-9)
    }

    @Test fun limites() {
        assertNotNull(WalletSend.limitsProblem(null, 100.0))
        assertNotNull(WalletSend.limitsProblem(200.0, 100.0))
        assertNull(WalletSend.limitsProblem(50.0, 100.0))
        val l = SendLimits(50.0, 100.0)
        assertNull(WalletSend.overLimit(50.0, l, 0.0))
        assertTrue(WalletSend.overLimit(50.01, l, 0.0)!!.contains("por envio"))
        assertTrue(WalletSend.overLimit(30.0, l, 80.0)!!.contains("do dia"))
        assertNotNull(WalletSend.overLimit(10.0, null, 0.0))
        assertTrue(WalletSend.overLimit(null, l, 0.0)!!.contains("cotação"))
    }

    @Test fun gastoDoDiaZeraNaMeiaNoite() {
        val z = ZoneId.of("America/Sao_Paulo")
        fun t(h: Int, d: Int = 27) = LocalDateTime.of(2026, 11, d, h, 0).atZone(z).toInstant().toEpochMilli()
        val log = listOf(SentRecord(t(23, 26), to, 40.0), SentRecord(t(9), to, 10.0), SentRecord(t(12), to, 5.0))
        assertEquals(15.0, WalletSend.spentToday(log, t(13), z), 1e-9)
    }

    @Test fun golpeDoEnderecoParecido() {
        val fake = to.take(4) + "x".repeat(to.length - 8) + to.takeLast(4)
        assertEquals(to, WalletSend.lookAlike(fake, setOf(to)))
        assertNull(WalletSend.lookAlike(to, setOf(to)))
        // você já mandou para "fake"; agora o destino é outro que começa e termina igual: barrado
        val (p, why) = plan(SendAsset.SOL, 10_000_000, known = setOf(fake))
        assertNull(p)
        assertTrue(why!!.contains("golpe"))
        assertTrue(plan(SendAsset.SOL, 10_000_000, known = setOf(to.take(4) + "zzzz"))!!.first!!.partlyLike != null)
        // conferência do endereço novo: letras exatas, maiúsculas importam
        assertTrue(WalletSend.codeOk(to, "Gvwz", "UeXZ"))
        assertFalse(WalletSend.codeOk(to, "gvwz", "UeXZ"))
        assertFalse(WalletSend.codeOk(to, "Gvwz", "UeX"))
    }

    @Test fun enviarSol() {
        val (p, why) = plan(SendAsset.SOL, 30_000_000)
        assertNull(why)
        assertEquals(30_005_000L, p!!.solOutLamports)
        assertTrue(p.newAddress)
        assertFalse(plan(SendAsset.SOL, 30_000_000, known = setOf(to)).first!!.newAddress)
        // saldo: guarda o mínimo da rede
        assertTrue(plan(SendAsset.SOL, 30_000_000, sol = 30_005_000).second!!.contains("insuficiente"))
        val max = WalletSend.maxSol(100_000_000)
        assertNull(plan(SendAsset.SOL, max).second)
        assertNotNull(plan(SendAsset.SOL, max + 1).second)
        // carteira nova na rede: mínimo de 0,00089 SOL
        assertNotNull(plan(SendAsset.SOL, 100_000, dest = newWallet).second)
        assertNull(plan(SendAsset.SOL, 1_000_000, dest = newWallet).second)
    }

    @Test fun destinoQueNaoECarteira() {
        assertTrue(plan(SendAsset.SOL, 1_000_000, dest = DestInfo(true, WalletTx.TOKEN_PROGRAM, true)).second!!.contains("não é de uma carteira"))
        assertTrue(plan(SendAsset.SOL, 1_000_000, dest = DestInfo(false, null, false)).second!!.contains("programa"))
        assertNotNull(plan(SendAsset.SOL, 1_000_000, dst = me).second)
        assertNotNull(plan(SendAsset.SOL, 1_000_000, dst = WalletLogic.USDC_MINT).second)
        assertNotNull(plan(SendAsset.SOL, 1_000_000, dst = "abc").second)
    }

    @Test fun enviarUsdc() {
        val accs = listOf(TokenAccount("A1", 1_000_000), TokenAccount("A2", 5_000_000))
        val (p, why) = plan(SendAsset.USDC, 2_500_000, usdc = accs, ata = false)
        assertNull(why)
        assertEquals("A2", p!!.source)
        assertTrue(p.createsAta)
        assertEquals(WalletTx.FEE_LAMPORTS + WalletTx.TOKEN_ACCOUNT_RENT, p.solOutLamports)
        assertTrue(plan(SendAsset.USDC, 9_000_000, usdc = accs).second!!.contains("insuficiente"))
        // sem SOL para a taxa e a conta nova
        assertTrue(plan(SendAsset.USDC, 1_000_000, usdc = accs, ata = false, sol = 2_000_000).second!!.contains("Falta SOL"))
        assertNull(plan(SendAsset.USDC, 1_000_000, usdc = accs, ata = true, sol = 2_000_000).second)
    }

    @Test fun respostasDaRede() {
        assertEquals("EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N",
            WalletSend.parseBlockhash("""{"jsonrpc":"2.0","result":{"context":{"slot":1},"value":{"blockhash":"EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N","lastValidBlockHeight":3090}},"id":4}"""))
        val none = WalletSend.parseAccountInfo("""{"jsonrpc":"2.0","result":{"context":{"slot":1},"value":null},"id":3}""", to)
        assertFalse(none.exists); assertTrue(none.onCurve)
        val sys = WalletSend.parseAccountInfo("""{"jsonrpc":"2.0","result":{"context":{"slot":1},"value":{"data":["","base64"],"executable":false,"lamports":5000000,"owner":"11111111111111111111111111111111","rentEpoch":0}},"id":3}""", to)
        assertTrue(sys.exists); assertEquals(WalletTx.SYSTEM_PROGRAM, sys.owner)
        val accs = WalletSend.parseUsdcAccounts("""{"result":{"value":[{"pubkey":"FjCjyojZLVYVQ2dEdDKQx76msks96TdH9xqvc8BQ9UUx","account":{"data":{"parsed":{"info":{"mint":"EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v","tokenAmount":{"amount":"2500000","decimals":6,"uiAmountString":"2.5"}}}}}}]}}""")
        assertEquals(listOf(TokenAccount("FjCjyojZLVYVQ2dEdDKQx76msks96TdH9xqvc8BQ9UUx", 2_500_000)), accs)
        assertEquals("5abc" to null, WalletSend.parseSend("""{"jsonrpc":"2.0","result":"5abc","id":5}"""))
        val err = WalletSend.parseSend("""{"jsonrpc":"2.0","error":{"code":-32002,"message":"Transaction simulation failed: Error processing Instruction 0","data":{"logs":["Program 111 invoke [1]","Transfer: insufficient lamports 100, need 200"]}},"id":5}""")
        assertNull(err.first); assertTrue(err.second!!.contains("insufficient lamports"))
        assertEquals(WalletSend.TxState.PENDING, WalletSend.parseStatus("""{"result":{"value":[null]}}"""))
        assertEquals(WalletSend.TxState.CONFIRMED, WalletSend.parseStatus("""{"result":{"value":[{"slot":1,"confirmations":0,"err":null,"confirmationStatus":"confirmed"}]}}"""))
        assertEquals(WalletSend.TxState.FAILED, WalletSend.parseStatus("""{"result":{"value":[{"slot":1,"err":{"InstructionError":[0,"Custom"]},"confirmationStatus":"confirmed"}]}}"""))
    }

    @Test fun guardarIdaEVolta() {
        val l = SendLimits(50.0, 200.0)
        assertEquals(l, WalletSend.decodeLimits(WalletSend.encodeLimits(l)))
        val log = listOf(SentRecord(1L, to, 10.5))
        assertEquals(log, WalletSend.decodeLog(WalletSend.encodeLog(log)))
        val now = 500L * 86_400_000
        assertEquals(1, WalletSend.trim(listOf(SentRecord(0, to, 1.0), SentRecord(now - 1, to, 1.0)), now).size)
    }
}
