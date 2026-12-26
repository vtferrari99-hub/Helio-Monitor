package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Saldo em lote (1.17.0): uma chamada para vários endereços, sem gastar o limite da Rede Solana. */
class WalletBatchTest {
    private val a = "9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj"
    private val b = "GcQfK48DV9BzDuDeCyV2sShbAAY4vqmK8JSj1NBrwoVZ"

    private fun tok(owner: String, amount: String, mint: String = WalletLogic.USDC_MINT, program: String = WalletTx.TOKEN_PROGRAM) =
        """{"lamports":2039280,"owner":"$program","data":{"program":"spl-token","parsed":{"type":"account","info":{"mint":"$mint","owner":"$owner","tokenAmount":{"amount":"$amount","decimals":6}}}}}"""

    @Test fun contasDoLote() {
        val accs = WalletBatch.accounts(listOf(a, b))
        assertEquals(4, accs.size)
        assertEquals(a, accs[0])
        // a conta USDC padrão de b (a mesma do teste de duas assinaturas)
        assertEquals("3bAatouK1bGWuy5dKdiVW7MKDGFCLEeoa5Rtqc5fguCw", accs[3])
        assertTrue(WalletBatch.body(accs).contains("getMultipleAccounts"))
    }

    @Test fun lerALista() {
        val json = """{"jsonrpc":"2.0","result":{"context":{"slot":1},"value":[
            {"lamports":5000000,"owner":"11111111111111111111111111111111","data":["","base64"]},
            ${tok(a, "12500000")},
            null,
            ${tok(b, "999", mint = "So11111111111111111111111111111111111111112")}
        ]},"id":7}"""
        val m = WalletBatch.parse(json, listOf(a, b))!!
        assertEquals(BatchBal(5_000_000, 12_500_000), m[a])
        // conta que não existe = 0; token que não é USDC não conta
        assertEquals(BatchBal(0, 0), m[b])
        // conta USDC de outro dono não conta
        val other = json.replace(tok(a, "12500000"), tok(b, "12500000"))
        assertEquals(0L, WalletBatch.parse(other, listOf(a, b))!![a]!!.usdcUnits)
        // resposta estranha ou do tamanho errado: null (fica o que já sabia)
        assertNull(WalletBatch.parse("""{"error":{"code":429}}""", listOf(a)))
        assertNull(WalletBatch.parse(json, listOf(a)))
    }
}
