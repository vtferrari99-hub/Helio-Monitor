package com.coffeelabs.monitor.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Respostas no formato do getTransaction "jsonParsed" da rede Solana (encurtadas ao que o extrato lê). */
class WalletHistoryTest {
    private val me = "Gvwz67eYCF4yjHWmvXWnHZQGvXGL4z1Z5kgVfwHhUeXZ"
    private val other = "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"
    private val mint = WalletLogic.USDC_MINT

    private fun key(k: String, signer: Boolean = false) = """{"pubkey":"$k","signer":$signer,"source":"transaction","writable":true}"""

    private fun solTx(keys: List<String>, pre: List<Long>, post: List<Long>, fee: Long, ix: String, err: String = "null", inner: String = "[]") = JSONObject(
        """{"blockTime":1764250000,"slot":1,"meta":{"err":$err,"fee":$fee,"preBalances":${pre},"postBalances":${post},"preTokenBalances":[],"postTokenBalances":[],"innerInstructions":$inner},
        "transaction":{"message":{"accountKeys":[${keys.mapIndexed { i, k -> key(k, i == 0) }.joinToString(",")}],"instructions":[$ix]},"signatures":["s"]},"version":"legacy"}""",
    )

    private fun transfer(from: String, to: String, lamports: Long) =
        """{"parsed":{"info":{"destination":"$to","lamports":$lamports,"source":"$from"},"type":"transfer"},"program":"system","programId":"11111111111111111111111111111111","stackHeight":null}"""

    @Test fun recebiSol() {
        val tx = solTx(listOf(other, me, WalletTx.SYSTEM_PROGRAM), listOf(1_000_000_000, 0, 1), listOf(969_995_000, 30_000_000, 1), 5_000, transfer(other, me, 30_000_000))
        val m = WalletHistory.solMovement("s1", tx, me)!!
        assertEquals(FlowDir.IN, m.dir)
        assertEquals(30_000_000L, m.units)
        assertEquals(other, m.counterpart)
        assertEquals(0L, m.feeLamports)
        assertEquals(1_764_250_000_000L, m.at)
        assertTrue(WalletHistory.title(m).startsWith("Recebido de HAgk"))
        // quem mandou não vê essa transação no USDC
        assertNull(WalletHistory.usdcMovement("s1", tx, me))
    }

    @Test fun envieiSolSemContarATaxaNoValor() {
        val tx = solTx(listOf(me, other, WalletTx.SYSTEM_PROGRAM), listOf(100_000_000, 5, 1), listOf(89_995_000, 10_000_005, 1), 5_000, transfer(me, other, 10_000_000))
        val m = WalletHistory.solMovement("s2", tx, me)!!
        assertEquals(FlowDir.OUT, m.dir)
        assertEquals(10_000_000L, m.units)
        assertEquals(5_000L, m.feeLamports)
        assertEquals(other, m.counterpart)
        assertEquals(MoveKind.TRANSFER, m.kind)
    }

    @Test fun envioQueFalhouSoCobraATaxa() {
        val tx = solTx(listOf(me, other), listOf(100_000_000, 5), listOf(99_995_000, 5), 5_000, transfer(me, other, 10_000_000), err = """{"InstructionError":[0,{"Custom":1}]}""")
        val m = WalletHistory.solMovement("s3", tx, me)!!
        assertTrue(m.failed)
        assertEquals(5_000L, m.units)
    }

    @Test fun envioDeUsdc() {
        // 2,5 USDC saem da sua conta (índice 1) para a conta do outro (índice 2), criada nessa transação (sem "antes")
        val tx = JSONObject(
            """{"blockTime":1764250100,"meta":{"err":null,"fee":5000,"preBalances":[100000000,0,0],"postBalances":[97955720,2039280,2039280],
            "preTokenBalances":[{"accountIndex":1,"mint":"$mint","owner":"$me","uiTokenAmount":{"amount":"5000000","decimals":6,"uiAmountString":"5"}}],
            "postTokenBalances":[{"accountIndex":1,"mint":"$mint","owner":"$me","uiTokenAmount":{"amount":"2500000","decimals":6,"uiAmountString":"2.5"}},
                                 {"accountIndex":2,"mint":"$mint","owner":"$other","uiTokenAmount":{"amount":"2500000","decimals":6,"uiAmountString":"2.5"}}],
            "innerInstructions":[{"index":0,"instructions":[{"parsed":{"info":{"lamports":2039280,"newAccount":"Ata111","owner":"TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA","source":"$me","space":165},"type":"createAccount"},"program":"system","programId":"11111111111111111111111111111111"}]}]},
            "transaction":{"message":{"accountKeys":[${key(me, true)},${key("Src111")},${key("Ata111")}],"instructions":[]}}}""",
        )
        val u = WalletHistory.usdcMovement("s4", tx, me)!!
        assertEquals(FlowDir.OUT, u.dir)
        assertEquals(2_500_000L, u.units)
        assertEquals(other, u.counterpart)
        assertEquals(5_000L, u.feeLamports)
        // no extrato de SOL a mesma transação aparece como a conta aberta para o destino
        val s = WalletHistory.solMovement("s4", tx, me)!!
        assertEquals(MoveKind.ACCOUNT_RENT, s.kind)
        assertEquals(2_039_280L, s.units)
    }

    @Test fun recebiUsdc() {
        val tx = JSONObject(
            """{"blockTime":1764250200,"meta":{"err":null,"fee":5000,"preBalances":[1,2,3],"postBalances":[1,2,3],
            "preTokenBalances":[{"accountIndex":1,"mint":"$mint","owner":"$other","uiTokenAmount":{"amount":"9000000"}},{"accountIndex":2,"mint":"$mint","owner":"$me","uiTokenAmount":{"amount":"0"}}],
            "postTokenBalances":[{"accountIndex":1,"mint":"$mint","owner":"$other","uiTokenAmount":{"amount":"4000000"}},{"accountIndex":2,"mint":"$mint","owner":"$me","uiTokenAmount":{"amount":"5000000"}}],
            "innerInstructions":[]},"transaction":{"message":{"accountKeys":[${key(other, true)},${key("A1")},${key("A2")}],"instructions":[]}}}""",
        )
        val u = WalletHistory.usdcMovement("s5", tx, me)!!
        assertEquals(FlowDir.IN, u.dir)
        assertEquals(5_000_000L, u.units)
        assertEquals(other, u.counterpart)
        assertEquals(0L, u.feeLamports)
        // seu SOL não mexeu (não está nas contas da transação)
        assertNull(WalletHistory.solMovement("s5", tx, me))
    }

    @Test fun loteEAssinaturas() {
        val sigs = WalletHistory.parseSignatures("""{"jsonrpc":"2.0","result":[{"signature":"aaa","slot":2,"err":null,"blockTime":1764250000,"confirmationStatus":"finalized"},{"signature":"bbb","slot":1,"err":{"x":1},"blockTime":null}],"id":7}""")
        assertEquals(listOf("aaa", "bbb"), sigs.map { it.sig })
        assertTrue(sigs[1].failed)
        assertEquals(1_764_250_000_000L, sigs[0].at)
        val body = WalletHistory.txBatchBody(listOf("aaa", "bbb"))
        assertTrue(body.startsWith("[") && body.contains("getTransaction") && body.contains("jsonParsed"))
        val map = WalletHistory.parseTxBatch("""[{"jsonrpc":"2.0","id":1,"result":{"blockTime":5}},{"jsonrpc":"2.0","id":0,"result":null}]""", listOf("aaa", "bbb"))
        assertEquals(setOf("bbb"), map.keys)
        assertTrue(WalletHistory.signaturesBody(me, 15, "aaa").contains("\"before\""))
    }

    @Test fun totais() {
        val a = Movement("1", 0, SendAsset.SOL, 10, FlowDir.IN, null, 0, false, MoveKind.TRANSFER)
        val b = Movement("2", 0, SendAsset.SOL, 4, FlowDir.OUT, null, 0, false, MoveKind.TRANSFER)
        assertEquals(10L to 4L, WalletHistory.totals(listOf(a, b, a.copy(sig = "3"))).let { (i, o) -> (i - 10) to o })
    }
}
