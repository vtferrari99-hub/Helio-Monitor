package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class BtcKeysTest {

    private fun seed(words: List<String>): ByteArray = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512")
        .generateSecret(PBEKeySpec(words.joinToString(" ").toCharArray(), "mnemonic".toByteArray(), 2048, 512)).encoded

    private val abandon = seed(List(11) { "abandon" } + "about")

    @Test fun mesmaFraseMesmoEnderecoDasOutrasCarteiras() {
        // vetores de teste públicos do próprio BIP-84 (frase "abandon … about"), recalculados também em Python puro
        assertEquals("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", BtcKeys.address(abandon))
        assertEquals("bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g", BtcKeys.address(abandon, 1))
        assertEquals("0330d54fd0dd420a6e5f8d3624f5f3482cae350f79d5f0753bf5beef9c2d91af3c",
            org.bouncycastle.crypto.ec.CustomNamedCurves.getByName("secp256k1").g
                .multiply(java.math.BigInteger(1, BtcKeys.derive(abandon))).normalize().getEncoded(true).joinToString("") { "%02x".format(it) })
        try { BtcKeys.derive(abandon, -1); fail() } catch (e: IllegalArgumentException) { }
        // a mesma frase dá endereços diferentes na Bitcoin e na Ethereum (caminhos diferentes)
        assertTrue(BtcKeys.address(abandon) != EvmKeys.address(abandon))
    }

    @Test fun hash160EBech32() {
        // exemplo do BIP-173: P2WPKH da chave pública do gerador
        assertEquals("751e76e8199196d454941c45d1b3a323f1433bd6", BtcKeys.hash160(
            "0279be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798".chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
        ).joinToString("") { "%02x".format(it) })
        assertEquals("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4",
            BtcKeys.segwit("751e76e8199196d454941c45d1b3a323f1433bd6".chunked(2).map { it.toInt(16).toByte() }.toByteArray()))
    }

    @Test fun conferenciaDoEndereco() {
        val me = "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu"
        assertTrue(BtcKeys.valid(me))
        assertTrue(BtcKeys.valid(" $me "))
        assertTrue(BtcKeys.valid(me.uppercase()))
        assertTrue(BtcKeys.valid("BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4"))
        // letra trocada, caixa misturada, faltando letra
        assertFalse(BtcKeys.valid(me.replace("cr8te", "cr8ta")))
        assertFalse(BtcKeys.valid(me.replaceFirst("q", "Q")))
        assertFalse(BtcKeys.valid(me.dropLast(1)))
        // rede de teste, Taproot (v1, 32 bytes), endereços antigos e de outras redes: não é o tipo que o Hélio usa
        assertFalse(BtcKeys.valid("tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx"))
        assertFalse(BtcKeys.valid("bc1p5d7rjq7g6rdk2yhzks9smlaqtedr4dekq08ge8ztwac72sfr9rusxg3297"))
        assertFalse(BtcKeys.valid("1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2"))
        assertFalse(BtcKeys.valid("0x9858EfFD232B4033E47d90003D41EC34EcaEda94"))
        assertFalse(BtcKeys.valid("HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"))
        assertFalse(BtcKeys.valid(""))
    }
}
