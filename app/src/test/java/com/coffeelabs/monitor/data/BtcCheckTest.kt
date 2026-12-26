package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.BtcCheck.Net
import com.coffeelabs.monitor.data.BtcCheck.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** 1.50.0: conferência de Bitcoin (vetores dos BIPs 13, 173, 350 e BOLT-11). */
class BtcCheckTest {

    private fun ok(a: String, net: Net, type: Type) {
        val r = BtcCheck.address(a)
        assertTrue("$a: ${r.problem}", r.valid); assertEquals(a, net, r.net); assertEquals(a, type, r.type)
    }

    @Test fun enderecosValidos() {
        ok("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa", Net.MAIN, Type.P2PKH)
        ok("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy", Net.MAIN, Type.P2SH)
        ok("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", Net.MAIN, Type.P2WPKH)
        ok("BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4", Net.MAIN, Type.P2WPKH)
        ok("bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3", Net.MAIN, Type.P2WSH)
        ok("bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0", Net.MAIN, Type.TAPROOT)
        ok("tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx", Net.TEST, Type.P2WPKH)
    }

    @Test fun enderecosErrados() {
        listOf(
            "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t5", // uma letra trocada
            "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb",
            "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7KV8F3T4", // maiúscula e minúscula
            "1A1zP1eP5QGefi2DMPTfTL5SLmv7Div0Na", // 0 não existe
            "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3",
        ).forEach { val r = BtcCheck.address(it); assertFalse(it, r.valid); assertNotNull(it, r.problem) }
        assertTrue(BtcCheck.address("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t5").problem!!.contains("conferência não bate"))
    }

    @Test fun linkDePagamento() {
        val u = BtcCheck.uri("bitcoin:1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa?amount=0.5&message=Pagamento%20urgente&label=Loja")!!
        assertTrue(u.address.valid)
        assertEquals(BigDecimal("0.5"), u.amountBtc)
        assertEquals("Loja", u.label)
        assertEquals(2, u.warnings.size)
        val calm = BtcCheck.uri("bitcoin:bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4?amount=0.001")!!
        assertTrue(calm.warnings.isEmpty())
        assertTrue(BtcCheck.uri("bitcoin:1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa?req-coisa=1")!!.warnings.any { "req-" in it })
        assertNull(BtcCheck.uri("https://site.com"))
    }

    @Test fun faturaLightning() {
        val inv = "lnbc2500u1pvjluezpp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypqdq5xysxxatsyp3k7enxv4jsxqzpuaztrnwngzn3kdzw5hydlzf03qdgm2hdq27cqv3agm2awhz5se903vruatfhq77w3ls4evs3ch9zw97j25emudupq63nyw24cg27h2rspfj9srp"
        val i = BtcCheck.invoice(inv, 1_496_314_658L + 10)
        assertTrue(i.problem ?: "", i.valid)
        assertEquals(Net.MAIN, i.net)
        assertEquals(250_000L, i.amountSat)
        assertEquals(1_496_314_658L, i.created)
        assertEquals(1_496_314_658L + 60, i.expires)
        assertNull(i.problem)
        assertEquals("já venceu", BtcCheck.invoice(inv, 1_700_000_000L).problem)
        assertFalse(BtcCheck.invoice(inv.dropLast(1) + "q", 0).valid)
        assertNotNull(BtcCheck.invoiceRx.find("paga essa lightning:$inv"))
    }

    @Test fun enderecoParecido() {
        val a = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        assertEquals(BtcCheck.Same.SAME, BtcCheck.compare(a, a.uppercase()))
        assertEquals(BtcCheck.Same.LOOKALIKE, BtcCheck.compare(a, "bc1qwzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzv8f3t4"))
        assertEquals(BtcCheck.Same.DIFFERENT, BtcCheck.compare(a, "bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3"))
        assertEquals("bc1qw508…v8f3t4", BtcCheck.short(a))
        assertEquals(listOf(a), BtcCheck.addressRx.findAll("confere $a por favor").map { it.value }.toList())
    }
}
