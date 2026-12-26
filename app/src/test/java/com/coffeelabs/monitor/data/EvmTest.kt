package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class EvmTest {

    private fun seed(words: List<String>): ByteArray = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512")
        .generateSecret(PBEKeySpec(words.joinToString(" ").toCharArray(), "mnemonic".toByteArray(), 2048, 512)).encoded

    private val abandon = seed(List(11) { "abandon" } + "about")
    private val me = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"

    @Test fun mesmaFraseMesmoEnderecoDasOutrasCarteiras() {
        // frases de teste públicas; endereços conhecidos (MetaMask, Hardhat) e recalculados em Python puro
        assertEquals(me, EvmKeys.address(abandon))
        assertEquals("0x6Fac4D18c912343BF86fa7049364Dd4E424Ab9C0", EvmKeys.address(abandon, 1))
        assertEquals("0xf39Fd6e51aad88F6F4ce6aB8827279cffFb92266", EvmKeys.address(seed(List(11) { "test" } + "junk")))
        // a chave da conta de teste do Hardhat também é pública
        assertEquals("ac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80",
            EvmKeys.derive(seed(List(11) { "test" } + "junk")).joinToString("") { "%02x".format(it) })
        try { EvmKeys.derive(abandon, -1); fail() } catch (e: IllegalArgumentException) { }
    }

    @Test fun maiusculasDeConferencia() {
        // exemplos do próprio EIP-55
        for (a in listOf("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359", "0xdbF03B407c01E7cD3CBea99509d93f8DDDC8C6FB", "0xD1220A0cf47c7B9Be7A2E6BA89F429762e7b9aDb")) {
            assertEquals(a, EvmKeys.checksum(a.substring(2).lowercase()))
            assertTrue(EvmKeys.valid(a))
        }
        assertTrue(EvmKeys.valid(me.lowercase()))
        assertTrue(EvmKeys.valid(" $me "))
        // uma letra com a caixa trocada: recusa
        assertFalse(EvmKeys.valid(me.replace("EfFD", "effD")))
        assertFalse(EvmKeys.valid(me.dropLast(1)))
        assertFalse(EvmKeys.valid(me.substring(2)))
        assertFalse(EvmKeys.valid("HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"))
        assertFalse(EvmKeys.valid("0x" + "g".repeat(40)))
    }

    @Test fun contratosDoUsdcSaoEnderecosValidosEAsRedesNaoSeMisturam() {
        for (n in EvmNet.values()) {
            assertTrue(EvmKeys.valid(n.usdc))
            assertTrue(n.rpc.startsWith("https://"))
            assertTrue(EvmLogic.explorer(n, me).endsWith(me))
            assertTrue(EvmLogic.receiveNote(n).contains(n.label))
        }
        assertEquals(1L, EvmNet.ETHEREUM.chainId); assertEquals(8453L, EvmNet.BASE.chainId)
        assertTrue(EvmNet.ETHEREUM.usdc != EvmNet.BASE.usdc)
        assertTrue(EvmLogic.chainOk(EvmNet.ETHEREUM, """{"jsonrpc":"2.0","id":1,"result":"0x1"}"""))
        assertTrue(EvmLogic.chainOk(EvmNet.BASE, """{"jsonrpc":"2.0","id":1,"result":"0x2105"}"""))
        // servidor de outra rede, erro ou lixo: não confia
        assertFalse(EvmLogic.chainOk(EvmNet.BASE, """{"jsonrpc":"2.0","id":1,"result":"0x1"}"""))
        assertFalse(EvmLogic.chainOk(EvmNet.ETHEREUM, """{"jsonrpc":"2.0","id":1,"error":{"code":-32000,"message":"x"}}"""))
        assertFalse(EvmLogic.chainOk(EvmNet.ETHEREUM, "<html>"))
    }

    @Test fun pedidosLevamSoOEnderecoEOContratoCerto() {
        val b = EvmLogic.balanceBody(me)
        assertTrue(b.contains("eth_getBalance") && b.contains(me) && b.contains("latest"))
        val u = EvmLogic.usdcBody(EvmNet.BASE, me)
        assertTrue(u.contains("eth_call") && u.contains(EvmNet.BASE.usdc))
        assertTrue(u.contains("0x70a08231" + "0".repeat(24) + me.substring(2).lowercase()))
        assertFalse(u.contains(EvmNet.ETHEREUM.usdc))
        try { EvmLogic.balanceBody("0x123"); fail() } catch (e: IllegalArgumentException) { }
    }

    @Test fun leSaldoEMostraSemArredondarParaCima() {
        assertEquals(BigInteger.ZERO, EvmLogic.quantity("0x"))
        assertEquals(BigInteger.ZERO, EvmLogic.quantity("0x0"))
        val wei = EvmLogic.quantity(EvmLogic.result("""{"jsonrpc":"2.0","id":2,"result":"0x16345785d8a0000"}"""))
        assertEquals("0,1 ETH", EvmLogic.eth(wei))
        assertEquals("0,123456 ETH", EvmLogic.eth(BigInteger("123456999999999999")))
        assertEquals("0 ETH", EvmLogic.eth(BigInteger.ZERO))
        // resposta do contrato: 32 bytes
        assertEquals("25,99 USDC", EvmLogic.usdc(EvmLogic.quantity("0x" + "0".repeat(57) + "18c9567")))
        assertEquals("1500 USDC", EvmLogic.usdc(BigInteger("1500000000")))
        for (bad in listOf("123", "0xzz", "0x" + "f".repeat(65), "0x" + "f".repeat(64))) {
            try { EvmLogic.quantity(bad); fail(bad) } catch (e: IllegalArgumentException) { }
        }
        try { EvmLogic.result("""{"jsonrpc":"2.0","id":2,"error":{"code":-32602,"message":"invalid"}}"""); fail() } catch (e: IllegalStateException) { }
        try { EvmLogic.result("""{"jsonrpc":"2.0","id":2,"result":null}"""); fail() } catch (e: IllegalStateException) { }
    }
}
