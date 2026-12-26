package com.coffeelabs.monitor.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Transações no formato da Jupiter (v0, com tabela de endereços), geradas com a biblioteca oficial da Solana em Python
 * (solders 0.29). A boa tem o que uma troca SOL → USDC tem; as outras têm um golpe cada. A assinatura confere byte a byte.
 */
class JupiterSwapTest {
    private val b64 = Base64.getDecoder()
    private val seed = ByteArray(32) { (it + 1).toByte() } // chave de teste fixa (0x01..0x20), sem dinheiro
    private val me = "9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj"
    private val usdcAta = "FjCjyojZLVYVQ2dEdDKQx76msks96TdH9xqvc8BQ9UUx"
    private val other = "GmaDrppBC7P5ARKV8g3djiwP89vz1jLK23V2GBjuAEGB"
    private val GOOD_UNSIGNED = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQAGCXm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAwZGb+UhFzL/7K26csOb57yM5bvF9xJrLEObOkAAAAAEedVb8jHAbu50xW7OaBUH/bGy3qP0jlECsc2iVrwTjwabiFf+q4GE+2h/Y0YYwDXaxDncGus7VZig8AAAAAABBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKmMlyWPTiSJ8bs9ECkUjg2DC1oTmdr/EIQEjnvY2+n4WTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DBwQABQKAGgYABAAJA6CGAQAAAAAACAYAAQAGAwcBAQMCAAEMAgAAAADh9QUAAAAABwEBAREFBgABAgkKBxDlF8uXeuOtKgDh9QUAAAAABwMBAAABCQEgyCG2UQg0rhxHCExvYf2Xhk1fEtcx+V9LBv5Hex77RQEAAQE="
    private val GOOD_SIGNED = "Ad3/nY7NDcbfTnm78bKTN9K+SvemMsEHUAuHPacojHoRC3eeXNzGSxaJpPZvtB8QIKYaHgEimOtGfI7cI5fApwaAAQAGCXm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAwZGb+UhFzL/7K26csOb57yM5bvF9xJrLEObOkAAAAAEedVb8jHAbu50xW7OaBUH/bGy3qP0jlECsc2iVrwTjwabiFf+q4GE+2h/Y0YYwDXaxDncGus7VZig8AAAAAABBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKmMlyWPTiSJ8bs9ECkUjg2DC1oTmdr/EIQEjnvY2+n4WTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DBwQABQKAGgYABAAJA6CGAQAAAAAACAYAAQAGAwcBAQMCAAEMAgAAAADh9QUAAAAABwEBAREFBgABAgkKBxDlF8uXeuOtKgDh9QUAAAAABwMBAAABCQEgyCG2UQg0rhxHCExvYf2Xhk1fEtcx+V9LBv5Hex77RQEAAQE="
    private val ASSIGN = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQADBnm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABHnVW/IxwG7udMVuzmgVB/2xst6j9I5RArHNola8E48G3fbh12Whk9nL4UbO63msHLSF7V9bN5E6jPWFfv8AqTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DAgMBACQBAAAA7LFB+IuU04zX/jYbJnmkbfBreEzFOgg0kfgLSfUqMlgEBgABAgYHBRDlF8uXeuOtKgDh9QUAAAAAASDIIbZRCDSuHEcITG9h/ZeGTV8S1zH5X0sG/kd7HvtFAQABAQ=="
    private val UNKNOWN = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQADBnm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQR51VvyMcBu7nTFbs5oFQf9sbLeo/SOUQKxzaJWvBOPBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKnwNidiRqdbneM0ntQrFeIy9lGPwg9fzU8dZOgfm9JY9zlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DAgUBAAEBAwYAAQIGBQQQ5RfLl3rjrSoA4fUFAAAAAAEgyCG2UQg0rhxHCExvYf2Xhk1fEtcx+V9LBv5Hex77RQEAAA=="
    private val CLOSE_OTHER = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQACBnm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUepKbGPinFIKvvVQexMuxfmVR3auvr57kkIe6mkURtIsBHnVW/IxwG7udMVuzmgVB/2xst6j9I5RArHNola8E48G3fbh12Whk9nL4UbO63msHLSF7V9bN5E6jPWFfv8AqTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DAgQGAAECBgcFEOUXy5d6460qAOH1BQAAAAAFAwEDAAEJASDIIbZRCDSuHEcITG9h/ZeGTV8S1zH5X0sG/kd7HvtFAQABAQ=="
    private val NOJUP = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQACBHm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAbd9uHXZaGT2cvhRs7reawctIXtX1s3kTqM9YV+/wCpOXPjMMKbgx8/yw5JN07Y0DiPQQoj5OvyMyhQUDbvvQMCAgIAAQwCAAAAAOH1BQAAAAADAQEBEQA="
    private val HIGHPRIO = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQADBnm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQMGRm/lIRcy/+ytunLDm+e8jOW7xfcSayxDmzpAAAAABHnVW/IxwG7udMVuzmgVB/2xst6j9I5RArHNola8E48G3fbh12Whk9nL4UbO63msHLSF7V9bN5E6jPWFfv8AqTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DAwMABQLAXBUAAwAJA0BLTAAAAAAABAYAAQIGBwUQ5RfLl3rjrSoA4fUFAAAAAAEgyCG2UQg0rhxHCExvYf2Xhk1fEtcx+V9LBv5Hex77RQEAAQE="
    private val TWOSIG = "AgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAIBAgZ5tVYuj+ZU+UB4sRLoqYunkB+FOuaVvtfg45ELrQSWZP0XJDhaoMdbZPt4zWAvodmR/ev3axPFjtcC6sg16fYYQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQR51VvyMcBu7nTFbs5oFQf9sbLeo/SOUQKxzaJWvBOPBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKk5c+MwwpuDHz/LDkk3TtjQOI9BCiPk6/IzKFBQNu+9AwIEBgACAwYHBRDlF8uXeuOtKgDh9QUAAAAABAEBAQABIMghtlEINK4cRwhMb2H9l4ZNXxLXMflfSwb+R3se+0UBAAEB"
    private val APPROVE = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQADBnm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQR51VvyMcBu7nTFbs5oFQf9sbLeo/SOUQKxzaJWvBOPBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKnqSmxj4pxSCr71UHsTLsX5lUd2rr6+e5JCHuppFEbSLDlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DAgQDAgUACQQFAAAAAAAAAAMGAAECBgcEEOUXy5d6460qAOH1BQAAAAABIMghtlEINK4cRwhMb2H9l4ZNXxLXMflfSwb+R3se+0UBAAEB"
    private val TOK_OK = "xvp6877brTo9ZfNqq8l0MbG75MLS9uDkfKYCA0UvXWF5tVYuj+ZU+UB4sRLoqYunkB+FOuaVvtfg45ELrQSWZIfWEgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    private val TOK_DELEG = "xvp6877brTo9ZfNqq8l0MbG75MLS9uDkfKYCA0UvXWF5tVYuj+ZU+UB4sRLoqYunkB+FOuaVvtfg45ELrQSWZIfWEgAAAAAAAQAAAOpKbGPinFIKvvVQexMuxfmVR3auvr57kkIe6mkURtIsAQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    private val BUY_UNSIGNED = "AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAQAGCXm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAwZGb+UhFzL/7K26csOb57yM5bvF9xJrLEObOkAAAAAEedVb8jHAbu50xW7OaBUH/bGy3qP0jlECsc2iVrwTjwabiFf+q4GE+2h/Y0YYwDXaxDncGus7VZig8AAAAAABBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKmMlyWPTiSJ8bs9ECkUjg2DC1oTmdr/EIQEjnvY2+n4WTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DBQQABQKAGgYABAAJA6CGAQAAAAAACAYAAQAGAwcBAQUGAAIBCQoHEOUXy5d6460qgJaYAAAAAAAHAwEAAAEJASDIIbZRCDSuHEcITG9h/ZeGTV8S1zH5X0sG/kd7HvtFAQABAQ=="
    private val BUY_SIGNED = "AT+4JD1hy3I0ZjqxQBOF8EGE6j8J0Jgn59pbfjtBPCMiPvEdQ7E4+LWfsx03YmPSNGclicsoxYmi7/KylG0W9QCAAQAGCXm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkQVQFnXL4loXmN1HnBxkQNDsDX4ufHdsi/Kn5EdQd+tDa00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAwZGb+UhFzL/7K26csOb57yM5bvF9xJrLEObOkAAAAAEedVb8jHAbu50xW7OaBUH/bGy3qP0jlECsc2iVrwTjwabiFf+q4GE+2h/Y0YYwDXaxDncGus7VZig8AAAAAABBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKmMlyWPTiSJ8bs9ECkUjg2DC1oTmdr/EIQEjnvY2+n4WTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DBQQABQKAGgYABAAJA6CGAQAAAAAACAYAAQAGAwcBAQUGAAIBCQoHEOUXy5d6460qgJaYAAAAAAAHAwEAAAEJASDIIbZRCDSuHEcITG9h/ZeGTV8S1zH5X0sG/kd7HvtFAQABAQ=="

    private fun tx(s: String) = JupiterSwap.parse(b64.decode(s))

    @Test fun leATransacaoV0EAssinaIgualAOficial() {
        val t = tx(GOOD_UNSIGNED)
        assertEquals(0, t.version)
        assertEquals(1, t.requiredSigs)
        assertEquals(9, t.keys.size)
        assertEquals(1, t.lookups.size)
        assertEquals(7, t.ixs.size)
        assertEquals(me, WalletKeys.base58(t.keys[0]))
        assertEquals(40_000L, JupiterSwap.priorityLamports(t))
        assertNull(JupiterSwap.txProblem(t, me))
        val (signed, sig) = JupiterSwap.sign(t, seed)
        assertArrayEquals(b64.decode(GOOD_SIGNED), signed)
        assertEquals(WalletKeys.base58(b64.decode(GOOD_SIGNED).copyOfRange(1, 65)), sig)
        // a conta USDC calculada pelo Hélio é a mesma da biblioteca oficial
        assertEquals(usdcAta, WalletKeys.base58(WalletTx.ata(WalletTx.key(me))))
    }

    @Test fun barraOsGolpes() {
        assertTrue(JupiterSwap.txProblem(tx(ASSIGN), me)!!.contains("não precisa"))
        assertTrue(JupiterSwap.txProblem(tx(UNKNOWN), me)!!.contains("desconhecido"))
        assertTrue(JupiterSwap.txProblem(tx(CLOSE_OTHER), me)!!.contains("outra carteira"))
        assertTrue(JupiterSwap.txProblem(tx(NOJUP), me)!!.contains("Jupiter"))
        assertTrue(JupiterSwap.txProblem(tx(HIGHPRIO), me)!!.contains("prioridade"))
        assertTrue(JupiterSwap.txProblem(tx(TWOSIG), me)!!.contains("2 assinaturas"))
        assertTrue(JupiterSwap.txProblem(tx(APPROVE), me)!!.contains("operação 4"))
        // a transação boa, mas para outra carteira
        assertTrue(JupiterSwap.txProblem(tx(GOOD_UNSIGNED), other)!!.contains("taxa"))
        // lixo no fim
        val junk = b64.decode(GOOD_UNSIGNED) + byteArrayOf(1)
        assertTrue(runCatching { JupiterSwap.parse(junk) }.isFailure)
    }

    private fun order() = "{\"inputMint\":\"${JupiterSwap.WSOL_MINT}\",\"outputMint\":\"${WalletLogic.USDC_MINT}\",\"inAmount\":\"100000000\"," +
        "\"outAmount\":\"18000000\",\"otherAmountThreshold\":\"17910000\",\"slippageBps\":50,\"priceImpact\":\"0.0001\",\"feeBps\":0," +
        "\"router\":\"metis\",\"taker\":\"$me\",\"gasless\":false,\"transaction\":\"$GOOD_UNSIGNED\",\"lastValidBlockHeight\":\"300000000\",\"requestId\":\"x\"}"

    @Test fun conferenciaDaCotacao() {
        val (q, why) = JupiterSwap.parseOrder(order(), 1L)
        assertNull(why)
        q!!
        assertEquals(17_910_000L, q.minOut)
        assertNull(JupiterSwap.quoteProblem(q, 100_000_000, me, 50, 180.0))
        assertTrue(JupiterSwap.quoteProblem(q, 200_000_000, me, 50, 180.0)!!.contains("outro valor"))
        assertTrue(JupiterSwap.quoteProblem(q, 100_000_000, other, 50, 180.0)!!.contains("outra carteira"))
        assertTrue(JupiterSwap.quoteProblem(q, 100_000_000, me, 30, 180.0)!!.contains("derrapagem"))
        // mercado a US$ 200: 0,1 SOL vale 20 USDC; o mínimo de 17,91 está mais de 2,5% abaixo
        assertTrue(JupiterSwap.quoteProblem(q, 100_000_000, me, 50, 200.0)!!.contains("abaixo do preço"))
        assertTrue(JupiterSwap.quoteProblem(q.copy(gasless = true), 100_000_000, me, 50, 180.0)!!.contains("sem taxa"))
        assertTrue(JupiterSwap.quoteProblem(q.copy(outputMint = other), 100_000_000, me, 50, 180.0)!!.contains("outras moedas"))
        // sem transação: a frase da Jupiter
        val (none, err) = JupiterSwap.parseOrder("{\"transaction\":\"\",\"errorCode\":1,\"errorMessage\":\"Insufficient funds\"}", 1L)
        assertNull(none)
        assertTrue(err!!.contains("Insufficient funds"))
    }

    @Test fun enderecoDaCotacaoSoComORoteadorDaJupiter() {
        val u = JupiterSwap.orderUrl(100_000_000, me, 50)
        assertTrue(u.startsWith("https://api.jup.ag/swap/v2/order?"))
        assertTrue("excludeRouters=jupiterz,dflow,okx" in u)
        assertTrue("taker=$me" in u && "amount=100000000" in u && "slippageBps=50" in u)
    }

    @Test fun contaDeToken() {
        val ok = JupiterSwap.tokenState(b64.decode(TOK_OK))!!
        assertEquals(WalletLogic.USDC_MINT, ok.mint)
        assertEquals(me, ok.owner)
        assertEquals(1_234_567L, ok.amount)
        assertNull(ok.delegate)
        assertNull(ok.closeAuthority)
        assertEquals(other, JupiterSwap.tokenState(b64.decode(TOK_DELEG))!!.delegate)
    }

    private fun acc(lamports: Long, owner: String, data: String) = "{\"lamports\":$lamports,\"owner\":\"$owner\",\"data\":[\"$data\",\"base64\"]}"
    private fun sim(err: String, vararg accounts: String?) =
        "{\"jsonrpc\":\"2.0\",\"id\":9,\"result\":{\"value\":{\"err\":$err,\"logs\":[\"Program log: ok\"],\"accounts\":[" +
            accounts.joinToString(",") { it ?: "null" } + "]}}}"

    @Test fun simulacaoConferida() {
        val sys = WalletTx.SYSTEM_PROGRAM
        val tok = WalletTx.TOKEN_PROGRAM
        val before = SwapBefore(lamports = 1_000_000_000, usdcAta = usdcAta, usdcUnits = 0, others = emptyMap())
        assertEquals(listOf(me, usdcAta), JupiterSwap.simAddresses(me, before))
        // sai 0,1 SOL + 0,00205 de taxas e aluguel; entram 1,234567 USDC (mínimo 1,2)
        val good = JupiterSwap.parseSimulate(sim("null", acc(897_950_000, sys, ""), acc(2_039_280, tok, TOK_OK)))
        val (eff, why) = JupiterSwap.effect(good, me, before, 100_000_000, 1_200_000)
        assertNull(why)
        assertEquals(102_050_000L, eff!!.solOut)
        assertEquals(1_234_567L, eff.usdcIn)
        // chega menos que o mínimo
        assertTrue(JupiterSwap.effect(good, me, before, 100_000_000, 1_300_000).second!!.contains("mínimo"))
        // sai SOL demais
        val drain = JupiterSwap.parseSimulate(sim("null", acc(500_000_000, sys, ""), acc(2_039_280, tok, TOK_OK)))
        assertTrue(JupiterSwap.effect(drain, me, before, 100_000_000, 1_200_000).second!!.contains("mais SOL"))
        // a carteira mudaria de dono
        val stolen = JupiterSwap.parseSimulate(sim("null", acc(897_950_000, JupiterSwap.JUP_PROGRAM, ""), acc(2_039_280, tok, TOK_OK)))
        assertTrue(JupiterSwap.effect(stolen, me, before, 100_000_000, 1_200_000).second!!.contains("dono"))
        // USDC com delegado
        val deleg = JupiterSwap.parseSimulate(sim("null", acc(897_950_000, sys, ""), acc(2_039_280, tok, TOK_DELEG)))
        assertTrue(JupiterSwap.effect(deleg, me, before, 100_000_000, 1_200_000).second!!.contains("dono parcial"))
        // a simulação falhou
        val fail = JupiterSwap.parseSimulate(sim("{\"InstructionError\":[5,{\"Custom\":6001}]}", acc(1, sys, ""), null))
        assertNotNull(fail.err)
        assertTrue(JupiterSwap.effect(fail, me, before, 100_000_000, 1_200_000).second!!.contains("simulação da rede falhou"))
        // a sua outra conta de token perderia saldo
        val st = JupiterSwap.tokenState(b64.decode(TOK_OK))!!
        val withOther = before.copy(others = mapOf(other to st.copy(amount = 5_000_000)))
        val s3 = JupiterSwap.parseSimulate(sim("null", acc(897_950_000, sys, ""), acc(1, tok, TOK_OK), acc(1, tok, TOK_OK)))
        assertTrue(JupiterSwap.effect(s3, me, withOther, 100_000_000, 1_200_000).second!!.contains("perderia saldo"))
        // faltou uma conta na resposta
        val short = JupiterSwap.parseSimulate(sim("null", acc(897_950_000, sys, "")))
        assertTrue(JupiterSwap.effect(short, me, before, 100_000_000, 1_200_000).second!!.contains("não devolveu"))
    }

    @Test fun compraDeSolNosDoisSentidos() {
        // a transação de compra (USDC → SOL) passa nas mesmas regras e assina igual à oficial
        val t = tx(BUY_UNSIGNED)
        assertNull(JupiterSwap.txProblem(t, me))
        assertArrayEquals(b64.decode(BUY_SIGNED), JupiterSwap.sign(t, seed).first)
        // endereço da cotação com as moedas trocadas
        val u = JupiterSwap.orderUrl(SwapSide.BUY_SOL, 10_000_000, me, 50)
        assertTrue("inputMint=${WalletLogic.USDC_MINT}&outputMint=${JupiterSwap.WSOL_MINT}" in u)
        // 10 USDC a US$ 200 = 0,05 SOL
        assertEquals(50_000_000.0, JupiterSwap.fairOut(SwapSide.BUY_SOL, 10_000_000, 200.0), 1e-3)
        val q = SwapQuote(WalletLogic.USDC_MINT, JupiterSwap.WSOL_MINT, 10_000_000, 49_900_000, 49_650_000, 50, 0.01, 0, "metis", me, false, b64.decode(BUY_UNSIGNED), null, 1L)
        assertNull(JupiterSwap.quoteProblem(SwapSide.BUY_SOL, q, 10_000_000, me, 50, 200.0))
        // a cotação de compra não serve para venda
        assertTrue(JupiterSwap.quoteProblem(SwapSide.SELL_SOL, q, 10_000_000, me, 50, 200.0)!!.contains("outras moedas"))
        // SOL a US$ 180: 10 USDC deveriam dar ~0,0556 SOL; 0,04965 está bem abaixo
        assertTrue(JupiterSwap.quoteProblem(SwapSide.BUY_SOL, q, 10_000_000, me, 50, 180.0)!!.contains("abaixo do preço"))

        val sys = WalletTx.SYSTEM_PROGRAM
        val tok = WalletTx.TOKEN_PROGRAM
        // antes: 0,01 SOL e 1,234567 + 10 USDC; depois: entram 0,0497 SOL (já sem taxas) e saem 10 USDC
        val before = SwapBefore(lamports = 10_000_000, usdcAta = usdcAta, usdcUnits = 11_234_567, others = emptyMap())
        val good = JupiterSwap.parseSimulate(sim("null", acc(59_700_000, sys, ""), acc(2_039_280, tok, TOK_OK)))
        val (eff, why) = JupiterSwap.effect(SwapSide.BUY_SOL, good, me, before, 10_000_000, 49_650_000)
        assertNull(why)
        assertEquals(49_700_000L, eff!!.solIn)
        assertEquals(10_000_000L, eff.usdcOut)
        // sai USDC demais
        val drain = before.copy(usdcUnits = 21_234_567)
        assertTrue(JupiterSwap.effect(SwapSide.BUY_SOL, good, me, drain, 10_000_000, 49_650_000).second!!.contains("mais USDC"))
        // chega SOL de menos
        val little = JupiterSwap.parseSimulate(sim("null", acc(20_000_000, sys, ""), acc(2_039_280, tok, TOK_OK)))
        assertTrue(JupiterSwap.effect(SwapSide.BUY_SOL, little, me, before, 10_000_000, 49_650_000).second!!.contains("menos SOL"))
    }

    @Test fun respostaDoExecute() {
        val ok = JupiterSwap.parseExecute("{\"status\":\"Success\",\"signature\":\"abc\",\"slot\":\"1\",\"code\":0}")
        assertTrue(ok.ok); assertEquals("abc", ok.signature); assertNull(ok.why)
        val late = JupiterSwap.parseExecute("{\"status\":\"Failed\",\"signature\":\"abc\",\"code\":-1005,\"error\":\"expired\"}")
        assertTrue(!late.ok && late.why!!.contains("venceu"))
        val other = JupiterSwap.parseExecute("{\"status\":\"Failed\",\"code\":-1001,\"error\":\"Unknown error\"}")
        assertTrue(other.why!!.contains("Unknown error") && other.why!!.contains("-1001"))
        assertTrue(!JupiterSwap.parseExecute("lixo").ok)
        // o corpo leva a transação assinada e o id da cotação
        val q = JupiterSwap.parseOrder(order(), 1L).first!!
        assertEquals("x", q.requestId)
        val body = org.json.JSONObject(JupiterSwap.executeBody(byteArrayOf(1, 2, 3), q))
        assertEquals("AQID", body.getString("signedTransaction"))
        assertEquals("x", body.getString("requestId"))
        assertEquals("300000000", body.getString("lastValidBlockHeight"))
    }
}
