package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/** USDT na Wallet (1.85.0): Solana (ver, receber, enviar) e Ethereum (ver e receber). Só os contratos oficiais da Tether. */
class UsdtTest {
    private val me = "9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj"

    private fun acc(mint: String, amount: String, ui: String) =
        """{"pubkey":"3bAatouK1bGWuy5dKdiVW7MKDGFCLEeoa5Rtqc5fguCw","account":{"data":{"parsed":{"info":{"mint":"$mint","owner":"$me","tokenAmount":{"amount":"$amount","decimals":6,"uiAmountString":"$ui"}}}}}}"""

    @Test fun enderecosOficiais() {
        assertEquals("Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB", WalletLogic.USDT_MINT)
        assertTrue(WalletLogic.validAddress(WalletLogic.USDT_MINT))
        assertEquals(WalletLogic.USDT_MINT, SendAsset.USDT.mint)
        assertEquals(6, SendAsset.USDT.decimals)
        assertEquals("0xdAC17F958D2ee523a2206206994597C13D831ec7", EvmNet.ETHEREUM.usdt)
        assertTrue(EvmKeys.valid(EvmNet.ETHEREUM.usdt!!))
        // na Base não há USDT oficial da Tether: não aparece
        assertNull(EvmNet.BASE.usdt)
        assertEquals(listOf(EvmAsset.ETH, EvmAsset.USDC, EvmAsset.USDT), EvmLogic.assets(EvmNet.ETHEREUM))
        assertEquals(listOf(EvmAsset.ETH, EvmAsset.USDC), EvmLogic.assets(EvmNet.BASE))
    }

    @Test fun saldoDasDuasMoedasNumaResposta() {
        // a mesma resposta (todas as contas de token) dá o USDC e o USDT; cópia com outro endereço não conta
        val json = """{"result":{"value":[${acc(WalletLogic.USDC_MINT, "2500000", "2.5")},${acc(WalletLogic.USDT_MINT, "10000000", "10")},${acc("HBiHPHC6JFCE3cfCrERiFnJUVTzGErhZm9RmsTtzDJUb", "99000000", "99")}]}}"""
        assertEquals(2.5, WalletLogic.parseUsdc(json)!!, 1e-9)
        assertEquals(10.0, WalletLogic.parseUsdt(json)!!, 1e-9)
        assertEquals(listOf(10_000_000L), WalletSend.parseTokenAccounts(json, WalletLogic.USDT_MINT).map { it.units })
        assertEquals(listOf(2_500_000L), WalletSend.parseUsdcAccounts(json).map { it.units })
        assertTrue(WalletLogic.tokensBody(me).contains("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"))
    }

    @Test fun totalEAvisoDeChegada() {
        assertEquals(3.0 * 100 + (2.0 + 5.0) * 5.5, WalletLogic.totalBrl(listOf(WalletBalance(3.0, 2.0, 5.0)), 100.0, 5.5)!!, 1e-9)
        val before = WalletBalance(1.0, 0.0, 0.0)
        assertTrue(WalletLogic.arrived(before, WalletBalance(1.0, 0.0, 5.0))!!.contains("USDT"))
        assertTrue(WalletLogic.arrived(before, WalletBalance(2.0, 1.0, 5.0))!!.contains("SOL, USDC e USDT"))
        // leitura de antes do USDT (sem ele, -1) não avisa o USDT que já estava lá
        assertNull(WalletLogic.arrived(WalletBalance(1.0, 0.0, -1.0), WalletBalance(1.0, 0.0, 50.0)))
        assertNull(WalletLogic.arrived(before, WalletBalance(1.0, 0.0, 0.001)))
    }

    @Test fun envio() {
        val dest = DestInfo(true, WalletTx.SYSTEM_PROGRAM, true)
        val to = "GcQfK48DV9BzDuDeCyV2sShbAAY4vqmK8JSj1NBrwoVZ"
        val accs = listOf(TokenAccount("3bAatouK1bGWuy5dKdiVW7MKDGFCLEeoa5Rtqc5fguCw", 20_000_000))
        val (pl, why) = WalletSend.plan(SendAsset.USDT, me, to, 5_000_000, 50_000_000, accs, dest, false, 27.5, emptySet())
        assertNull(why)
        assertEquals(SendAsset.USDT, pl!!.asset)
        assertTrue(pl.createsAta)
        assertEquals("5,00 USDT", SendAsset.USDT.show(5_000_000).replace(' ', ' '))
        val (_, short) = WalletSend.plan(SendAsset.USDT, me, to, 50_000_000, 50_000_000, accs, dest, true, 27.5, emptySet())
        assertTrue(short!!.contains("USDT"))
        // o endereço da moeda não é carteira
        assertTrue(WalletSend.plan(SendAsset.USDT, me, WalletLogic.USDT_MINT, 1, 50_000_000, accs, dest, true, 1.0, emptySet()).first == null)
        assertTrue(AddressGuard.dustSol(SendAsset.USDT, 9_999))
        assertFalse(AddressGuard.dustSol(SendAsset.USDT, 10_000))
    }

    @Test fun qrDaSolanaComUsdt() {
        val (q, why) = QrPay.parse("solana:$me?amount=3.5&spl-token=${WalletLogic.USDT_MINT}")
        assertNull(why)
        assertEquals(SendAsset.USDT, q!!.asset)
        // cópia do USDT com outro endereço: recusa
        assertNull(QrPay.parse("solana:$me?amount=3.5&spl-token=HBiHPHC6JFCE3cfCrERiFnJUVTzGErhZm9RmsTtzDJUb").first)
    }

    @Test fun ethereum() {
        assertEquals("12,5 USDT", EvmLogic.show(EvmAsset.USDT, BigInteger.valueOf(12_500_000)))
        assertTrue(EvmLogic.tokenBody(EvmNet.ETHEREUM.usdt!!, "0x52908400098527886E0F7030069857D2E4169EE7").contains("dAC17F958D2ee523a2206206994597C13D831ec7"))
        assertTrue(EvmHistory.url(EvmNet.ETHEREUM, EvmAsset.USDT, "0x52908400098527886E0F7030069857D2E4169EE7").contains("token=0xdAC17F958D2ee523a2206206994597C13D831ec7"))
        assertTrue(EvmLogic.receiveNote(EvmNet.ETHEREUM).startsWith("Receba só ETH, USDC e USDT"))
        assertTrue(EvmLogic.receiveNote(EvmNet.BASE).startsWith("Receba só ETH e USDC"))
        // extrato: linha do contrato oficial do USDT entra; outro contrato com o mesmo nome, não
        val me = "0x52908400098527886E0F7030069857D2E4169EE7"
        fun item(contract: String) = """{"items":[{"transaction_hash":"0x${"a".repeat(64)}","token":{"address_hash":"$contract"},"total":{"decimals":"6","value":"7000000"},"from":{"hash":"0x8617E340B3D01FA5F11F306F4090FD50E238070D"},"to":{"hash":"$me"},"timestamp":"2026-12-01T10:00:00Z"}]}"""
        val (ok, _) = EvmHistory.parse(EvmNet.ETHEREUM, EvmAsset.USDT, me, item(EvmNet.ETHEREUM.usdt!!))
        assertEquals(1, ok.size); assertEquals(EvmAsset.USDT, ok[0].asset)
        assertEquals(0, EvmHistory.parse(EvmNet.ETHEREUM, EvmAsset.USDT, me, item(EvmNet.ETHEREUM.usdc)).first.size)
    }
}
