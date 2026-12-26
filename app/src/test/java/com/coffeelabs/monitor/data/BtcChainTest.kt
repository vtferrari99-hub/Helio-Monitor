package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BtcChainTest {

    private val me = "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu"

    private fun body(addr: String = me, cf: Long = 150_000, cs: Long = 30_000, cc: Int = 3, mf: Long = 0, ms: Long = 0, mc: Int = 0) =
        """{"address":"$addr","chain_stats":{"funded_txo_count":2,"funded_txo_sum":$cf,"spent_txo_count":1,"spent_txo_sum":$cs,"tx_count":$cc},""" +
            """"mempool_stats":{"funded_txo_count":0,"funded_txo_sum":$mf,"spent_txo_count":0,"spent_txo_sum":$ms,"tx_count":$mc}}"""

    @Test fun saldoConfirmadoEChegando() {
        val b = BtcChain.parse(me, body())
        assertEquals(120_000L, b.confirmedSats)
        assertEquals(0L, b.pendingSats)
        assertEquals(3, b.txCount)
        assertEquals("0,00120000 BTC", BtcChain.show(b))
        assertEquals("", BtcChain.pendingNote(b))
        val p = BtcChain.parse(me, body(mf = 50_000, mc = 1))
        assertEquals(50_000L, p.pendingSats)
        assertEquals("+0,00050000 BTC chegando", BtcChain.pendingNote(p))
        assertEquals(4, p.txCount)
        // endereço vazio, nunca usado
        assertEquals(0L, BtcChain.parse(me, body(cf = 0, cs = 0, cc = 0)).confirmedSats)
    }

    @Test fun respostaEstranhaNaoViraSaldo() {
        val bad = listOf(
            body(addr = "bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g"), // outro endereço
            body(cs = 200_000), // gastou mais do que recebeu
            body(cf = -1), // negativo
            body(cf = BtcLogic.MAX_SATS + 1), // acima de 21 milhões de BTC
            body(ms = 999_999), // mempool tirando mais do que existe
            """{"address":"$me"}""",
            "<html>erro</html>",
            "",
        )
        for (b in bad) try { BtcChain.parse(me, b); fail("aceitou: $b") } catch (e: Exception) { assertTrue(e is IllegalArgumentException || e is IllegalStateException) }
    }

    @Test fun soSaiEnderecoValido() {
        assertEquals("https://mempool.space/api/address/$me", BtcChain.balanceUrl(me))
        assertEquals("https://mempool.space/api/address/$me", BtcChain.balanceUrl(me.uppercase()))
        assertEquals("https://mempool.space/address/$me", BtcChain.explorer(me))
        for (x in listOf("", "bc1q", "0x9858EfFD232B4033E47d90003D41EC34EcaEda94", "$me/../../x", "$me?x=1")) {
            try { BtcChain.balanceUrl(x); fail("aceitou: $x") } catch (e: IllegalArgumentException) { }
        }
    }
}
