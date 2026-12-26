package com.coffeelabs.monitor.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordLogicTest {
    private val rnd = java.security.SecureRandom()

    @Test fun senhaSorteadaTemTudoQueOsSitesPedem() {
        repeat(200) {
            val pw = PasswordLogic.generate(rnd, 24, symbols = true)
            assertEquals(24, pw.length)
            assertTrue(pw.any { it.isLowerCase() } && pw.any { it.isUpperCase() } && pw.any { it.isDigit() } && pw.any { !it.isLetterOrDigit() })
            assertTrue(pw.all { it in PasswordLogic.pool(true) })
        }
        // Wi-Fi: só letras e números
        repeat(200) { assertTrue(PasswordLogic.generate(rnd, 24, symbols = false).all { it.isLetterOrDigit() }) }
        // tamanho fora da faixa é ajustado
        assertEquals(12, PasswordLogic.generate(rnd, 4).length)
        assertEquals(64, PasswordLogic.generate(rnd, 500).length)
    }

    @Test fun base58EstiloBitcoin() {
        // 1.73.0: o alfabeto dos endereços de Bitcoin, sem 0, O, I e l
        assertEquals(58, PasswordLogic.BASE58.length)
        assertEquals(58, PasswordLogic.BASE58.toSet().size)
        assertTrue("0OIl".none { it in PasswordLogic.BASE58 })
        val rnd = java.security.SecureRandom()
        repeat(300) {
            val pw = PasswordLogic.generate(rnd, 22, PasswordLogic.Style.BASE58)
            assertEquals(22, pw.length)
            assertTrue(pw, pw.all { it in PasswordLogic.BASE58 })
            assertTrue(pw, pw.any { it.isLowerCase() } && pw.any { it.isUpperCase() } && pw.any { it.isDigit() })
        }
        // de 16 a 34
        assertEquals(16, PasswordLogic.generate(rnd, 8, PasswordLogic.Style.BASE58).length)
        assertEquals(34, PasswordLogic.generate(rnd, 99, PasswordLogic.Style.BASE58).length)
        assertEquals(128, PasswordLogic.generatedBits(22, PasswordLogic.Style.BASE58))
        assertEquals(93, PasswordLogic.generatedBits(16, PasswordLogic.Style.BASE58))
        assertEquals(199, PasswordLogic.generatedBits(34, PasswordLogic.Style.BASE58))
        // o botão gira os três estilos, e o tamanho segue o estilo
        assertEquals(PasswordLogic.Style.PLAIN, PasswordLogic.next(PasswordLogic.Style.SYMBOLS))
        assertEquals(PasswordLogic.Style.BASE58, PasswordLogic.next(PasswordLogic.Style.PLAIN))
        assertEquals(PasswordLogic.Style.SYMBOLS, PasswordLogic.next(PasswordLogic.Style.BASE58))
        assertEquals(22, PasswordLogic.defaultLength(PasswordLogic.Style.BASE58))
        assertTrue(PasswordLogic.lengths(PasswordLogic.Style.BASE58).all { it in 16..34 })
        // os estilos antigos continuam iguais
        assertEquals(PasswordLogic.generatedBits(24, true), PasswordLogic.generatedBits(24, PasswordLogic.Style.SYMBOLS))
        assertTrue(PasswordLogic.generate(rnd, 24, PasswordLogic.Style.PLAIN).all { it.isLetterOrDigit() })
    }

    @Test fun naoRepeteENaoVicia() {
        val seen = HashSet<String>()
        repeat(1_000) { assertTrue(seen.add(PasswordLogic.generate(rnd))) }
        // em 60 mil caracteres sorteados, todo caractere do conjunto aparece
        val all = (1..2_500).joinToString("") { PasswordLogic.generate(rnd, 24, true) }
        assertTrue(PasswordLogic.pool(true).all { it in all })
    }

    @Test fun forcaContraForcaBruta() {
        // padrão: 24 caracteres de 76 possíveis = ~150 bits; sem símbolos = ~142 bits
        assertTrue(PasswordLogic.generatedBits(24, true) >= 128)
        assertTrue(PasswordLogic.generatedBits(24, false) >= 128)
        assertEquals("muito forte", PasswordLogic.label(PasswordLogic.generatedBits(24, true)))
        assertEquals("mais que a idade do universo", PasswordLogic.crackTime(128))
        assertEquals("fraca", PasswordLogic.label(PasswordLogic.estimateBits("123456")))
        assertTrue(PasswordLogic.estimateBits("aaaaaaaaaaaaaaaa") < PasswordLogic.estimateBits("aZ3!kq9@Lm2#xV7p"))
        assertEquals(0, PasswordLogic.estimateBits(""))
    }

    @Test fun guardaSoASenha() {
        val pw = "aZ3!kq9@Lm2#xV7p\"\\"
        assertEquals(pw, PasswordLogic.decode(PasswordLogic.encode(pw)))
        assertNull(PasswordLogic.decode("lixo".toByteArray()))
        assertFalse(PasswordLogic.valid(""))
        assertFalse(PasswordLogic.valid("a\nb"))
        assertFalse(PasswordLogic.valid("x".repeat(PasswordLogic.MAX_SECRET + 1)))
    }

    @Test fun senhaSoMoraNaGavetaSenhas() {
        val b = "0123456789abcdef0123456789abcdef"
        var v = VaultIndex()
        val (v1, secret) = v.added(VaultIndex.DOCS, "Nubank", PasswordLogic.MIME, 40, 1, b, "", false)
        assertEquals(VaultIndex.SENHAS, secret.drawer)
        val (v2, doc) = v1.added(VaultIndex.SENHAS, "contrato.pdf", "application/pdf", 40, 2, b, "", false)
        assertEquals(VaultIndex.DOCS, doc.drawer)
        assertNull(v2.moved(secret.id, VaultIndex.DOCS))
        assertNull(v2.moved(doc.id, VaultIndex.SENHAS))
        assertTrue(PasswordLogic.isSecret(secret) && !PasswordLogic.isSecret(doc))
        v = VaultIndex.fromJson(v2.toJson())
        assertEquals(listOf("Nubank"), v.inDrawer(VaultIndex.SENHAS).map { it.name })
        // quem já tinha as gavetas (índice antigo, sem a gaveta Senhas) ganha ela
        val old = """{"next":100,"drawers":[{"i":1,"n":"Documentos"},{"i":2,"n":"Fotos"},{"i":3,"n":"Vídeos"},{"i":4,"n":"Outros"}],"items":[]}"""
        assertEquals("Senhas", VaultIndex.fromJson(old).drawer(VaultIndex.SENHAS)?.name)
    }
}
