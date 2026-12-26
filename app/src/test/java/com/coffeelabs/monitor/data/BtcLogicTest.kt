package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal
import java.time.ZoneOffset

class BtcLogicTest {

    @Test fun enderecoDaApi() {
        assertEquals("https://api.suawallet.com/", BtcLogic.cleanBase("https://api.suawallet.com"))
        assertEquals("https://api.suawallet.com/", BtcLogic.cleanBase(" https://API.suawallet.com/ "))
        assertEquals("https://api.x.com/carteira/", BtcLogic.cleanBase("https://api.x.com/carteira"))
        // só HTTPS de site de verdade
        for (bad in listOf(
            "http://api.x.com", "api.x.com", "https://192.168.0.10", "https://user:senha@api.x.com", "https://api.x.com:8443",
            "https://wallet.local", "https://api.x.com/?token=1", "https://api.x.com/#a", "https://api.x.com/../admin", "https://localhost",
            "https://api", "https://api.x.com/a b",
        )) assertNull(bad, BtcLogic.cleanBase(bad))
    }

    @Test fun carteiraETokenEEnderecos() {
        assertTrue(BtcLogic.validWalletId("ID_DA_WALLET"))
        assertTrue(BtcLogic.validWalletId("a1b2-c3.d4~e5"))
        assertFalse(BtcLogic.validWalletId("../admin"))
        assertFalse(BtcLogic.validWalletId("a/b"))
        assertFalse(BtcLogic.validWalletId(""))
        assertFalse(BtcLogic.validWalletId(".."))
        assertTrue(BtcLogic.validToken("ro_abcdefgh1234"))
        assertFalse(BtcLogic.validToken("curto"))
        assertFalse(BtcLogic.validToken("tem espaco no meio"))
        assertFalse(BtcLogic.validToken("quebra\nlinha123"))
        val base = BtcLogic.cleanBase("https://api.suawallet.com")!!
        assertEquals("https://api.suawallet.com/v1/wallets/ID_DA_WALLET/btc/balance", BtcLogic.balanceUrl(base, "ID_DA_WALLET"))
        assertEquals("https://api.suawallet.com/v1/wallets/w1/btc/transactions?limit=20", BtcLogic.transactionsUrl(base, "w1"))
        // limite de 1 a 50
        assertTrue(BtcLogic.transactionsUrl(base, "w1", 999).endsWith("limit=50"))
        assertTrue(BtcLogic.transactionsUrl(base, "w1", 0).endsWith("limit=1"))
        // o token nunca aparece quando a configuração vira texto (log, erro)
        val cfg = BtcConfig(base, "ID_DA_WALLET", "ro_segredo_123456")
        assertFalse(cfg.toString().contains("segredo"))
        assertEquals("api.suawallet.com", cfg.host)
    }

    @Test fun saldo() {
        val b = BtcLogic.parseBalance("""{ "confirmed_sats": 12345678, "unconfirmed_sats": 50000, "brl_per_btc": 550000.0, "extra": 1 }""")
        assertEquals(BtcBalance(12_345_678, 50_000, 550_000.0), b)
        // sem pendente e sem cotação
        assertEquals(BtcBalance(1, 0, null), BtcLogic.parseBalance("""{"confirmed_sats":1}"""))
        assertNull(BtcLogic.parseBalance("""{"confirmed_sats":1,"brl_per_btc":null}""").brlPerBtc)
        assertNull(BtcLogic.parseBalance("""{"confirmed_sats":1,"brl_per_btc":-3}""").brlPerBtc)
        // fora do combinado: erro, nada de saldo inventado
        for (bad in listOf("""{}""", """{"confirmed_sats":-1}""", """{"confirmed_sats":"10"}""", """{"confirmed_sats":1.5}""", """[1]""", "oi", """{"confirmed_sats":2100000000000000001}""")) {
            try { BtcLogic.parseBalance(bad); fail(bad) } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun transacoes() {
        val body = """[
          { "txid": "a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6", "direction": "in", "amount_sats": 50000, "fee_sats": null, "confirmations": 0, "timestamp": null },
          { "txid": "f0e1d2c3b4a5968778695a4b3c2d1e0f", "direction": "OUT", "amount_sats": 1200000, "fee_sats": 1400, "confirmations": 12, "timestamp": 1764900000 },
          { "txid": "<script>", "direction": "in", "amount_sats": 1, "confirmations": 1 },
          { "txid": "0123456789abcdef", "direction": "lado", "amount_sats": 1, "confirmations": 1 },
          { "txid": "0123456789abcdef", "direction": "in", "amount_sats": -5, "confirmations": 1 },
          { "txid": "0123456789abcdef", "direction": "in", "amount_sats": 5, "confirmations": -1 },
          "texto"
        ]"""
        val (list, skipped) = BtcLogic.parseTransactions(body)
        assertEquals(2, list.size)
        assertEquals(5, skipped)
        assertTrue(list[0].isIncoming && list[0].isPending && list[0].feeSats == null && list[0].timeSec == null)
        assertFalse(list[1].isIncoming)
        assertEquals(1400L, list[1].feeSats)
        assertEquals(1764900000L, list[1].timeSec)
        // no máximo 50; o resto conta como "de fora"
        val many = (1..60).joinToString(",", "[", "]") { """{"txid":"tx${it}abcdefgh","direction":"in","amount_sats":1,"confirmations":3}""" }
        BtcLogic.parseTransactions(many).let { assertEquals(50, it.first.size); assertEquals(10, it.second) }
        try { BtcLogic.parseTransactions("""{"a":1}"""); fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun estadosDaTela() {
        val snap = BtcLogic.snapshot(BtcBalance(100, 0, null), emptyList<BtcTransaction>() to 0)
        // primeira carga
        assertEquals(BtcUi.Loading, BtcLogic.starting(BtcUi.Loading))
        val err = BtcLogic.finished(BtcUi.Loading, Result.failure(java.io.IOException()), { "Sem conexão com a API da wallet." })
        assertEquals(BtcUi.Error("Sem conexão com a API da wallet."), err)
        val ready = BtcLogic.finished(BtcUi.Loading, Result.success(snap), { "x" })
        assertEquals(BtcUi.Ready(snap), ready)
        // atualizar com dados na tela: os dados ficam, com o aviso do erro
        val refreshing = BtcLogic.starting(ready)
        assertEquals(BtcUi.Ready(snap, refreshing = true), refreshing)
        assertEquals(BtcUi.Ready(snap, false, "falhou"), BtcLogic.finished(refreshing, Result.failure(RuntimeException()), { "falhou" }))
        assertEquals("A API da wallet recusou o acesso. Confira o token.", BtcLogic.httpMessage(401))
        assertEquals("Wallet não encontrada na API.", BtcLogic.httpMessage(404))
        assertTrue(BtcLogic.httpMessage(302).contains("redirecionamento"))
        assertEquals("A API da wallet respondeu com erro 500.", BtcLogic.httpMessage(500))
    }

    @Test fun formatos() {
        assertEquals("0,12345678 BTC", BtcLogic.btc(12_345_678))
        assertEquals("1.000,00000000 BTC", BtcLogic.btc(100_000_000_000))
        assertEquals("12.345.678 sats", BtcLogic.sats(12_345_678))
        val snap = BtcWalletSnapshot(12_345_678, 0, 550_000.0, emptyList())
        assertEquals(0, BigDecimal("67901.229000000").compareTo(snap.brlValue))
        assertEquals("R$ 67.901,23", BtcLogic.brl(snap.brlValue!!))
        assertEquals("a1b2c3d4…a3b4c5d6", BtcLogic.shortTxid("a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6"))
        assertEquals("abc", BtcLogic.shortTxid("abc"))
        val t = BtcTransaction("abcdefgh", false, 1_200_000, 1_400, 12, 1_764_900_000)
        assertEquals("−0,01200000 BTC", BtcLogic.amount(t, hidden = false))
        assertEquals(BtcLogic.MASK, BtcLogic.amount(t, hidden = true))
        assertEquals("05/12/2025 02:00", BtcLogic.status(t, ZoneOffset.UTC))
        assertEquals("Pendente", BtcLogic.status(t.copy(confirmations = 0), ZoneOffset.UTC))
        assertEquals("3 conf.", BtcLogic.status(t.copy(confirmations = 3, timeSec = null), ZoneOffset.UTC))
    }

    @Test fun certificado() {
        val p1 = BtcLogic.pinOf(byteArrayOf(1, 2, 3))
        val p2 = BtcLogic.pinOf(byteArrayOf(4, 5, 6))
        assertTrue(p1.startsWith("sha256/") && p1 != p2)
        assertEquals(p1, BtcLogic.pinOf(byteArrayOf(1, 2, 3)))
        // primeira vez: passa (e o Hélio anota); depois, só a mesma chave (de qualquer ponto da cadeia)
        assertTrue(BtcLogic.pinOk(emptySet(), listOf(p1)))
        assertTrue(BtcLogic.pinOk(setOf(p1), listOf(p2, p1)))
        assertFalse(BtcLogic.pinOk(setOf(p1), listOf(p2)))
        assertFalse(BtcLogic.pinOk(setOf(p1), emptyList()))
        assertEquals(13, BtcLogic.shortPin(p1).length)
    }
}
