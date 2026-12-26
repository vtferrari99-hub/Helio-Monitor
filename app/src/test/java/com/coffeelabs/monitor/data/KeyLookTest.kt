package com.coffeelabs.monitor.data

import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

/**
 * 1.29.0: o raio-X da chave privada. As chaves daqui são de teste, criadas só para estes testes
 * (o cabeçalho é montado em tempo de execução para nenhum scanner confundir com segredo de verdade).
 */
class KeyLookTest {
    private val dash = "-----"
    private fun pem(kind: String, der: ByteArray) =
        "${dash}BEGIN $kind$dash\n" + java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n${dash}END $kind$dash"
    private fun res(name: String) = javaClass.classLoader!!.getResource("xray/$name")!!.readText().trim()

    /** Chave RSA 2048 de teste e o certificado dela (CN=api.teste.local), feitos com o openssl para este teste. */
    private val testKey get() = "${dash}BEGIN PRIVATE KEY$dash\n" + res("chave-teste.b64").chunked(64).joinToString("\n") + "\n${dash}END PRIVATE KEY$dash"
    private val testCert get() = "${dash}BEGIN CERTIFICATE$dash\n" + res("cert-teste.b64").chunked(64).joinToString("\n") + "\n${dash}END CERTIFICATE$dash"

    @Test fun rsaComImpressaoDigital() {
        val k = KeyLook.inspect(testKey)!!
        assertEquals("RSA", k.type)
        assertEquals(2048, k.bits)
        assertNull(k.weak)
        // a mesma impressão digital que o openssl dá para a chave pública do certificado
        assertEquals("59e56549ebab5840a20739fac75b89e21aa591185fad298e05428b8069c10344", k.fingerprint)
        val c = KeyLook.certsIn(testCert).single()
        assertEquals("api.teste.local", c.subject)
        assertEquals(k.fingerprint, c.fingerprint)
        assertEquals("59e5:6549:ebab:5840…", KeyLook.short(k.fingerprint))
    }

    @Test fun rsaFracaPkcs1EcEEd25519() {
        val g = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pkcs1 = PrivateKeyInfo.getInstance(g.private.encoded).parsePrivateKey().toASN1Primitive().encoded
        val weak = KeyLook.inspect(pem("RSA PRIVATE KEY", pkcs1))!!
        assertEquals(1024, weak.bits)
        assertNotNull(weak.weak)
        assertEquals(KeyLook.sha256(g.public.encoded), weak.fingerprint)

        val ec = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val e = KeyLook.inspect(pem("PRIVATE KEY", ec.private.encoded))!!
        assertEquals("EC P-256", e.type)
        assertEquals(256, e.bits)
        assertEquals(KeyLook.sha256(ec.public.encoded), e.fingerprint)
        val sec1 = PrivateKeyInfo.getInstance(ec.private.encoded).parsePrivateKey().toASN1Primitive().encoded
        val e2 = KeyLook.inspect(pem("EC PRIVATE KEY", sec1))
        assertEquals("EC", e2!!.type.take(2))

        val ed = runCatching { KeyPairGenerator.getInstance("Ed25519").generateKeyPair() }.getOrNull()
        if (ed != null) {
            val x = KeyLook.inspect(pem("PRIVATE KEY", ed.private.encoded))!!
            assertEquals("Ed25519", x.type)
            assertEquals(KeyLook.sha256(ed.public.encoded), x.fingerprint)
        }
        val enc = KeyLook.inspect(pem("ENCRYPTED PRIVATE KEY", ByteArray(300) { it.toByte() }))!!
        assertTrue(enc.encrypted)
        assertNull(KeyLook.inspect("${dash}BEGIN PRIVATE KEY$dash"))
    }

    @Test fun ondeEstaETeste() {
        assertEquals(false, KeyLook.inLibrary("Lcom/acmepay/app/Config;", "com.acmepay.app"))
        assertEquals(true, KeyLook.inLibrary("Lorg/bouncycastle/util/test/Keys;", "com.acmepay.app"))
        assertEquals(true, KeyLook.inLibrary("Lio/sdk/Thing;", null))
        assertNull(KeyLook.inLibrary("Lcom/x/Y;", null))
        assertTrue(KeyLook.looksTest("org.example.SampleKeys"))
        assertFalse(KeyLook.looksTest("com.acmepay.app.Config"))
        assertEquals("com.acmepay.app.Config", KeyLook.javaName("Lcom/acmepay/app/Config;"))
    }
}
