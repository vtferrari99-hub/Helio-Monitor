package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class WalletAccountsTest {

    /** Semente BIP-39 da frase de teste pública "abandon … about" (sem senha extra). */
    private val seed: ByteArray = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512")
        .generateSecret(PBEKeySpec((List(11) { "abandon" } + "about").joinToString(" ").toCharArray(), "mnemonic".toByteArray(), 2048, 512)).encoded

    @Test fun enderecosConferidosPorForaDoHelio() {
        // vetores calculados em Python (hmac + solders), independentes deste código
        assertEquals("HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk", WalletAccounts.address(seed, WalletRole.TRANSACIONAL))
        assertEquals("Hh8QwFUA6MtVu1qAoq12ucvFHNwCcVTV7hpWjeY1Hztb", WalletAccounts.address(seed, WalletRole.ESTOQUE))
        assertEquals("GTjBciJKUD8CMNxRfzh9qLKMXWjVSMGfcgayoYyn3Q4P", WalletAccounts.address(seed, WalletRole.RECEBIMENTO, 0))
        assertEquals("XbaysTjhG9GomrXwDmH1komAzr6a9Dhj1HWeqW28A39", WalletAccounts.address(seed, WalletRole.RECEBIMENTO, 1))
        assertEquals("5gtKnUJaBpmPqXAWL6zYLqbdrMsWwMuiwX8DVcWJsj7s", WalletAccounts.address(seed, WalletRole.RECEBIMENTO, 399))
    }

    @Test fun aTransacionalEOEnderecoDeHoje() {
        assertEquals(WalletKeys.PATH, WalletAccounts.pathText(WalletRole.TRANSACIONAL))
        assertEquals("m/44'/501'/1'/0'", WalletAccounts.pathText(WalletRole.ESTOQUE))
        assertEquals("m/44'/501'/1007'/0'", WalletAccounts.pathText(WalletRole.RECEBIMENTO, 7))
        try { WalletAccounts.path(WalletRole.RECEBIMENTO, WalletAccounts.MAX); fail() } catch (e: IllegalArgumentException) { }
        try { WalletAccounts.path(WalletRole.RECEBIMENTO, -1); fail() } catch (e: IllegalArgumentException) { }
    }

    @Test fun loteNaoRepeteEParaNoTeto() {
        val a = WalletAccounts.batch(seed, 0, 5)
        assertEquals(listOf(0, 1, 2, 3, 4), a.map { it.index })
        assertEquals(5, a.map { it.address }.distinct().size)
        assertTrue(a.all { it.state == SlotState.FREE && WalletLogic.validAddress(it.address) })
        val b = WalletAccounts.merge(a, WalletAccounts.batch(seed, 3, 5))
        assertEquals(8, b.size)
        assertEquals(8, WalletAccounts.nextIndex(b))
        assertEquals(2, WalletAccounts.batch(seed, WalletAccounts.MAX - 2, 20).size)
        assertTrue(WalletAccounts.batch(seed, WalletAccounts.MAX, 20).isEmpty())
    }

    @Test fun enderecoEntregueNuncaEEntregueDeNovo() {
        var slots = WalletAccounts.batch(seed, 0, 4)
        val seen = mutableSetOf<String>()
        repeat(4) { i ->
            val (next, got) = WalletAccounts.give(slots, " pagador $i ", 100L + i)
            assertNotNull(got)
            assertTrue(seen.add(got!!.address))
            assertEquals(i, got.index)
            assertEquals("pagador $i", got.label)
            assertEquals(SlotState.WAITING, got.state)
            slots = next
        }
        // acabou: não inventa nem reaproveita
        val (same, none) = WalletAccounts.give(slots, "mais um", 200L)
        assertNull(none)
        assertEquals(slots, same)
        assertTrue(WalletAccounts.needsBatch(slots))
        assertFalse(WalletAccounts.needsBatch(WalletAccounts.batch(seed, 0, 4)))
    }

    @Test fun saldoMoveOEstadoEPagamentoAtrasadoNaoSePerde() {
        val free = WalletAccounts.batch(seed, 0, 1)[0]
        val waiting = WalletAccounts.give(listOf(free), "x", 1L).second!!
        assertEquals(SlotState.WAITING, WalletAccounts.onBalance(waiting, 0, 0).state)
        val got = WalletAccounts.onBalance(waiting, 0, 5_000_000)
        assertEquals(SlotState.RECEIVED, got.state)
        val swept = WalletAccounts.onBalance(got, 0, 0)
        assertEquals(SlotState.SWEPT, swept.state)
        // já esvaziado e chegou mais: volta a "recebeu"
        assertEquals(SlotState.RECEIVED, WalletAccounts.onBalance(swept, 1_000_000, 0).state)
        // livre que recebeu sem ter sido entregue também aparece
        assertEquals(SlotState.RECEIVED, WalletAccounts.onBalance(free, 1_000_000, 0).state)
        // 1.17.2: poeira (golpe de envenenar o histórico) não conta como pagamento
        assertEquals(SlotState.WAITING, WalletAccounts.onBalance(waiting, 1, 0).state)
        assertEquals(SlotState.WAITING, WalletAccounts.onBalance(waiting, 0, 9_999).state)
        assertEquals(SlotState.RECEIVED, WalletAccounts.onBalance(waiting, 0, 10_000).state)
        assertEquals(listOf(swept), WalletAccounts.watched(listOf(free, swept)))
    }

    @Test fun avisaQuandoOEnvioLigaOEstoque() {
        assertNull(WalletAccounts.linkWarning(WalletRole.RECEBIMENTO, WalletRole.TRANSACIONAL))
        assertNull(WalletAccounts.linkWarning(WalletRole.TRANSACIONAL, null))
        assertNull(WalletAccounts.linkWarning(WalletRole.ESTOQUE, null))
        assertNotNull(WalletAccounts.linkWarning(WalletRole.TRANSACIONAL, WalletRole.ESTOQUE))
        assertNotNull(WalletAccounts.linkWarning(WalletRole.ESTOQUE, WalletRole.TRANSACIONAL))
        assertNull(WalletAccounts.linkWarning(WalletRole.RECEBIMENTO, WalletRole.ESTOQUE))
        assertNotNull(WalletAccounts.linkWarning(WalletRole.ESTOQUE, WalletRole.RECEBIMENTO))
        assertNotNull(WalletAccounts.linkWarning(WalletRole.TRANSACIONAL, WalletRole.RECEBIMENTO))
        assertEquals(WalletRole.TRANSACIONAL, WalletAccounts.sweepTarget())
        val slots = WalletAccounts.batch(seed, 0, 2)
        val t = WalletAccounts.address(seed, WalletRole.TRANSACIONAL)
        val r = WalletAccounts.address(seed, WalletRole.ESTOQUE)
        assertEquals(WalletRole.TRANSACIONAL, WalletAccounts.roleOf(t, t, r, slots))
        assertEquals(WalletRole.ESTOQUE, WalletAccounts.roleOf(r, t, r, slots))
        assertEquals(WalletRole.RECEBIMENTO, WalletAccounts.roleOf(slots[1].address, t, r, slots))
        assertNull(WalletAccounts.roleOf("11111111111111111111111111111111", t, r, slots))
    }

    @Test fun guardaELeDeVoltaERecusaLixo() {
        val slots = WalletAccounts.give(WalletAccounts.batch(seed, 0, 3), "aluguel", 42L).first
        assertEquals(slots, WalletAccounts.decode(WalletAccounts.encode(slots)))
        assertTrue(WalletAccounts.decode("lixo").isEmpty())
        assertTrue(WalletAccounts.decode("""[{"i":0,"a":"nao-e-endereco","s":"FREE"}]""").isEmpty())
        assertTrue(WalletAccounts.decode("""[{"i":9999,"a":"${slots[0].address}","s":"FREE"}]""").isEmpty())
        // estado desconhecido nunca vira "livre" (não arrisca entregar de novo)
        assertEquals(SlotState.WAITING, WalletAccounts.decode("""[{"i":0,"a":"${slots[0].address}","s":"???"}]""")[0].state)
    }

    @Test fun duasAssinaturasIgualAOficial() {
        // gerado com solders 0.29: Estoque paga a taxa, o recebimento manda 5 USDC e fecha a conta USDC dele
        val est = ByteArray(32) { (it + 1).toByte() }
        val rec = ByteArray(32) { (it + 33).toByte() }
        assertEquals("9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj", WalletKeys.base58(WalletKeys.publicKey(est)))
        assertEquals("GcQfK48DV9BzDuDeCyV2sShbAAY4vqmK8JSj1NBrwoVZ", WalletKeys.base58(WalletKeys.publicKey(rec)))
        val plan = WalletAccounts.Sweep(feePayerIsDest = true, usdcUnits = 5_000_000, createAta = false, solLamports = 0, closeUsdc = true)
        val ixs = WalletAccounts.sweepInstructions(plan, "GcQfK48DV9BzDuDeCyV2sShbAAY4vqmK8JSj1NBrwoVZ", "9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj", "3bAatouK1bGWuy5dKdiVW7MKDGFCLEeoa5Rtqc5fguCw")
        val msg = WalletTx.message(WalletTx.key("9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj"), ixs, WalletTx.key("4sGjMW1sUnHzSxGspuhpqLDx6wiyjNtZAMdL4VZHirAn"))
        val official = "AnGqWzy4LmfMloqdE39LttL0F01ctU/89rWce2E1bv56LerW0YnKOOSDLbr3/iesKYjMzr5R7syCfGzuQ4OE2Q3w/wpk4K99Lz+k4NQElqfLsji3QB+XmJw01BmK9wTxKTlFSOxBFc67TbBeVUJ45MFbKK3dSTkKa+hCjAMIXTQNAgECBnm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZk5/FioQvsVZr+oZXk3OhLaVaNXSywlj60RsBoXisX8vAmd/VcQNE9ibZqdTaPRyOov78mYh4DeTsSgwYhUCl+vNrTSVyPFwngGOHBRqYwtfgOla3lqdIGTJr2WeIf8WtRBt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKnG+nrzvtutOj1l82qryXQxsbvkwtL24OR8pgIDRS9dYTlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DAgQEAgUDAQoMQEtMAAAAAAAGBAMCAAEBCQ=="
        // a ordem das chaves passadas não importa: vale a ordem da mensagem
        assertEquals(official, java.util.Base64.getEncoder().encodeToString(WalletTx.signedAll(msg, listOf(rec, est)).first))
        assertEquals(official, java.util.Base64.getEncoder().encodeToString(WalletTx.signedAll(msg, listOf(est, rec)).first))
        // faltou uma chave: nada sai
        assertTrue(runCatching { WalletTx.signedAll(msg, listOf(est)) }.isFailure)
    }

    @Test fun levarParaOEstoque() {
        val rent = WalletTx.TOKEN_ACCOUNT_RENT; val min = WalletTx.RENT_MIN_LAMPORTS; val fee = WalletTx.FEE_LAMPORTS
        // nada chegou
        assertNull(WalletAccounts.sweepPlan(0, 0, false, 10_000_000, true).first)
        // só SOL: o próprio recebimento paga e fica zerado; o Estoque nem assina
        val (a, _) = WalletAccounts.sweepPlan(50_000_000, 0, false, 0, false)
        assertEquals(WalletAccounts.Sweep(false, 0, false, 50_000_000 - fee, false), a)
        // SOL pequeno demais para a taxa
        assertNotNull(WalletAccounts.sweepPlan(min, 0, false, 0, false).second)
        // só USDC (o comum): o Estoque paga a taxa (duas assinaturas) e a conta USDC do recebimento fecha
        val (b, _) = WalletAccounts.sweepPlan(0, 5_000_000, true, 10_000_000, true)
        assertEquals(WalletAccounts.Sweep(true, 5_000_000, false, 0, true), b)
        // Estoque sem conta USDC ainda: abre (aluguel pago por quem paga a taxa)
        assertTrue(WalletAccounts.sweepPlan(0, 5_000_000, true, 10_000_000, false).first!!.createAta)
        // Estoque sem SOL: diz o que fazer, sem mandar da carteira principal
        val (none, why) = WalletAccounts.sweepPlan(0, 5_000_000, true, 0, true)
        assertNull(none); assertTrue(why!!.contains("SOL"))
        // repasse automático: o destino não assina, então sem SOL no recebimento não sai
        assertNotNull(WalletAccounts.sweepPlan(0, 5_000_000, true, 10_000_000, true, destCanSign = false).second)
        // com os 0,003 SOL postos ao gerar, sai sozinho mesmo se o destino não tiver conta USDC
        val (auto, _) = WalletAccounts.sweepPlan(WalletAccounts.PREFUND_LAMPORTS, 5_000_000, true, 0, false, destCanSign = false)
        assertEquals(WalletAccounts.Sweep(false, 5_000_000, true, WalletAccounts.PREFUND_LAMPORTS - fee - rent, true), auto)
        assertNotNull(WalletAccounts.sweepPlan(0, 5_000_000, true, min + 2 * fee + rent - 1, false).second)
        // USDC e SOL suficiente no recebimento: ele mesmo paga
        val (c, _) = WalletAccounts.sweepPlan(20_000_000, 5_000_000, true, 0, true)
        assertEquals(WalletAccounts.Sweep(false, 5_000_000, false, 20_000_000 - fee, true), c)
        // instruções: só SOL → 1; USDC com conta nova e fechando → 3; nunca para ele mesmo
        val slot = "GcQfK48DV9BzDuDeCyV2sShbAAY4vqmK8JSj1NBrwoVZ"; val est = "9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj"
        assertEquals(1, WalletAccounts.sweepInstructions(a!!, slot, est, null).size)
        assertEquals(3, WalletAccounts.sweepInstructions(WalletAccounts.Sweep(true, 5_000_000, true, 0, true), slot, est, "3bAatouK1bGWuy5dKdiVW7MKDGFCLEeoa5Rtqc5fguCw").size)
        assertTrue(runCatching { WalletAccounts.sweepInstructions(a, slot, slot, null) }.isFailure)
    }

    @Test fun excluirQuemNaoPagou() {
        val w = ReceiveSlot(0, "GcQfK48DV9BzDuDeCyV2sShbAAY4vqmK8JSj1NBrwoVZ", SlotState.WAITING, "Ana", 10L)
        val r = w.copy(index = 1, state = SlotState.RECEIVED, givenAt = 20L)
        val f = w.copy(index = 2, state = SlotState.FREE, givenAt = 0L)
        // só esperando, só com a rede conferida agora, só vazio
        assertNull(WalletAccounts.cancelProblem(w, 0, 0))
        assertNotNull(WalletAccounts.cancelProblem(w, null, 0))
        assertNotNull(WalletAccounts.cancelProblem(w, 0, 1_000_000))
        assertNull(WalletAccounts.cancelProblem(w, 0, 1)) // poeira não impede excluir
        assertNotNull(WalletAccounts.cancelProblem(w, 1_000_000, 0))
        assertNotNull(WalletAccounts.cancelProblem(r, 0, 0))
        val after = WalletAccounts.cancel(listOf(w, r, f), 0)
        assertEquals(SlotState.CANCELED, after[0].state)
        assertEquals(after.drop(1), listOf(r, f))
        // sai da lista, nunca é entregue de novo, mas continua vigiado (depois dos que esperam)
        assertEquals(listOf(r), WalletAccounts.shown(after))
        assertEquals(2, WalletAccounts.give(after, "Bia", 30L).second!!.index)
        assertEquals(listOf(1, 0), WalletAccounts.watchOrder(after).map { it.index })
        // o SOL que a sua carteira pôs para a taxa não é pagamento
        val fw = w.copy(funded = WalletAccounts.PREFUND_LAMPORTS)
        assertNull(WalletAccounts.cancelProblem(fw, WalletAccounts.PREFUND_LAMPORTS, 0))
        assertEquals(SlotState.WAITING, WalletAccounts.onBalance(fw, WalletAccounts.PREFUND_LAMPORTS, 0).state)
        assertEquals(SlotState.WAITING, WalletAccounts.onBalance(fw, WalletAccounts.PREFUND_LAMPORTS + 1, 0).state)
        assertEquals(SlotState.RECEIVED, WalletAccounts.onBalance(fw, WalletAccounts.PREFUND_LAMPORTS + 1_000_000, 0).state)
        assertEquals(listOf(fw), WalletAccounts.decode(WalletAccounts.encode(listOf(fw))))
        // pagaram mesmo assim: volta como "recebeu"
        assertEquals(SlotState.RECEIVED, WalletAccounts.onBalance(after[0], 0, 5_000_000).state)
        assertEquals(SlotState.CANCELED, WalletAccounts.onBalance(after[0], 0, 0).state)
        // guardar e ler
        assertEquals(after, WalletAccounts.decode(WalletAccounts.encode(after)))
    }
}
