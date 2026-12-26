package com.coffeelabs.monitor.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.security.SecureRandom

class WalletKeysTest {
    companion object {
        @BeforeClass @JvmStatic fun lista() {
            // roda tanto pelo Gradle (pasta app) quanto da raiz do projeto
            val f = listOf("src/main/assets/helio/bip39-en.txt", "app/src/main/assets/helio/bip39-en.txt").map(::File).first { it.exists() }
            WalletKeys.load(f.readText())
        }
        private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        private fun hexOf(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        private val abandon12 = (List(11) { "abandon" } + "about")
    }

    @Test fun listaAlteradaNaoEntra() {
        try { WalletKeys.load("abandon\nability\n"); fail() } catch (e: IllegalStateException) { }
        assertTrue(WalletKeys.loaded())
    }

    @Test fun vetoresBip39() {
        assertEquals(abandon12, WalletKeys.toWords(ByteArray(16)))
        assertEquals("legal winner thank year wave sausage worth useful legal winner thank yellow",
            WalletKeys.toWords(ByteArray(16) { 0x7f }).joinToString(" "))
        assertEquals(List(11) { "zoo" } + "wrong", WalletKeys.toWords(ByteArray(16) { -1 }))
        assertEquals(List(23) { "abandon" } + "art", WalletKeys.toWords(ByteArray(32)))
        assertEquals(24, WalletKeys.toWords(WalletKeys.newEntropy()).size)
        // ida e volta
        repeat(20) {
            val e = WalletKeys.newEntropy()
            assertArrayEquals(e, WalletKeys.toEntropy(WalletKeys.toWords(e)))
        }
    }

    @Test fun semente() {
        assertEquals(
            "5eb00bbddcf069084889a8ab9155568165f5c453ccb85e70811aaed6f6da5fc19a5ac40b389cd370d086206dec8aa6c43daea6690f20ad3d8d48b2d2ce9e38e4",
            hexOf(WalletKeys.seed(abandon12)),
        )
    }

    @Test fun slip10Oficial() {
        val s = hex("000102030405060708090a0b0c0d0e0f")
        assertEquals("2b4be7f19ee27bbf30c667b642d5f4aa69fd169872f8fc3059c08ebae2eb19e7", hexOf(WalletKeys.derive(s, intArrayOf())))
        val k = WalletKeys.derive(s, intArrayOf(0))
        assertEquals("68e0fe46dfb67e368c75379acec591dad19df3cde26e63b93a8e704f1dade7a3", hexOf(k))
        assertEquals("8c8a13df77a28f3445213a0f432fde644acaa215fc72dcdf300d5efaa85d350c", hexOf(WalletKeys.publicKey(k)))
        assertEquals("b1d0bad404bf35da785a64ca1ac54b2617211d2777696fbffaf208f746ae84f2", hexOf(WalletKeys.derive(s, intArrayOf(0, 1))))
    }

    @Test fun enderecoIgualAoDaPhantom() {
        assertEquals("HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk", WalletKeys.address(abandon12))
        assertEquals("3Cy3YNTFywCmxoxt8n7UH6hg6dLo5uACowX3CFceaSnx", WalletKeys.address(List(23) { "abandon" } + "art"))
        assertTrue(WalletLogic.validAddress(WalletKeys.address(abandon12)))
    }

    @Test fun base58IdaEVolta() {
        repeat(30) {
            val b = ByteArray(32).also { SecureRandom().nextBytes(it) }
            if (it % 5 == 0) b[0] = 0
            assertArrayEquals(b, WalletLogic.base58(WalletKeys.base58(b)))
        }
    }

    @Test fun fraseDigitadaDeQualquerJeito() {
        val typed = "1. Abandon, 2. abandon  3 abandon\nabandon abandon abandon abandon abandon abandon abandon abandon ABOUT"
        assertEquals(abandon12, WalletKeys.normalize(typed))
        assertArrayEquals(ByteArray(16), WalletKeys.toEntropy(WalletKeys.normalize(typed)))
    }

    @Test fun fraseErradaExplicaOProblema() {
        fun why(w: List<String>) = try { WalletKeys.toEntropy(w); null } catch (e: WalletKeys.BadWords) { e.message }
        assertTrue(why(List(11) { "abandon" })!!.contains("11 palavras"))
        assertTrue(why(List(11) { "abandon" } + "abaco")!!.contains("palavra 12"))
        assertTrue(why(List(12) { "abandon" })!!.contains("não fecha"))
        assertNull(why(abandon12))
    }

    @Test fun backupAbreSoComASenha() {
        val e = WalletKeys.newEntropy()
        val addr = WalletKeys.address(WalletKeys.toWords(e))
        val sealed = WalletKeys.seal(WalletKeys.Payload(e, addr, 123L), "senha boa do backup 1".toCharArray(), logN = 14)
        val back = WalletKeys.open(sealed, "senha boa do backup 1".toCharArray())
        assertArrayEquals(e, back.entropy)
        assertEquals(addr, back.address)
        assertEquals(123L, back.created)
        try { WalletKeys.open(sealed, "outra senha qualquer".toCharArray()); fail() } catch (x: WalletKeys.BadBackup) { assertTrue(x.message!!.contains("senha")) }
        // um byte mexido (no cabeçalho ou no corpo) e não abre
        for (pos in listOf(10, sealed.size - 1)) {
            val bad = sealed.copyOf().also { it[pos] = (it[pos].toInt() xor 1).toByte() }
            try { WalletKeys.open(bad, "senha boa do backup 1".toCharArray()); fail() } catch (x: WalletKeys.BadBackup) { }
        }
        // o texto do backup não carrega a frase em claro
        val text = String(sealed, Charsets.ISO_8859_1)
        assertFalse(WalletKeys.toWords(e).first() in text && WalletKeys.toWords(e)[1] in text)
        try { WalletKeys.open("ZEUSBK1\nqualquer coisa aqui dentro do arquivo".toByteArray(), "x".toCharArray()); fail() } catch (x: WalletKeys.BadBackup) { }
    }

    @Test fun custoDoScryptSegueAOwasp() {
        val e = ByteArray(32) { it.toByte() }
        val addr = WalletKeys.address(WalletKeys.toWords(e))
        // 1.3.2: cópia nova sai com N = 2^17, r = 8, p = 1
        assertEquals(17, WalletKeys.LOG_N)
        val novo = WalletKeys.seal(WalletKeys.Payload(e, addr, 1L), "Xk9#mP2\$qL7!vR4&".toCharArray())
        assertEquals(17, novo[8].toInt()); assertEquals(8, novo[9].toInt()); assertEquals(1, novo[10].toInt())
        assertEquals(addr, WalletKeys.open(novo, "Xk9#mP2\$qL7!vR4&".toCharArray()).address)
        // a cópia de antes (2^16) continua abrindo: o arquivo guarda o próprio custo
        val antigo = WalletKeys.seal(WalletKeys.Payload(e, addr, 1L), "senha boa do backup 1".toCharArray(), logN = 16)
        assertEquals(16, antigo[8].toInt())
        assertEquals(addr, WalletKeys.open(antigo, "senha boa do backup 1".toCharArray()).address)
    }

    @Test fun senhaDoBackup() {
        assertNotNull(WalletKeys.passProblem("curta"))
        assertNotNull(WalletKeys.passProblem("123456789012345"))
        assertNotNull(WalletKeys.passProblem("aaaaaaaaaaaaaa"))
        // 1.3.2: as três do relatório e frase com palavra comum + ano não passam mais
        for (fraca in listOf("abcdef123456", "senha1234567", "qwertyuiop12", "cavalo azul 2026")) assertNotNull(fraca, WalletKeys.passProblem(fraca, fraca))
        assertNotNull(WalletKeys.passProblem("orbit pencil glory faint kitchen", "orbit pencil glory faint kitche"))
        assertNull(WalletKeys.passProblem("orbit pencil glory faint kitchen", "orbit pencil glory faint kitchen"))
        assertNull(WalletKeys.passProblem("Xk9#mP2\$qL7!vR4&", "Xk9#mP2\$qL7!vR4&"))
    }

    @Test fun fraseColadaNaConversa() {
        assertTrue(WalletKeys.looksLikeMnemonic(WalletKeys.toWords(WalletKeys.newEntropy()).joinToString(" ")))
        assertTrue(WalletKeys.looksLikeMnemonic("1. abandon 2. abandon 3. abandon abandon abandon abandon abandon abandon abandon abandon abandon about"))
        assertFalse(WalletKeys.looksLikeMnemonic("quero saber se tudo esta seguro hoje porque minha rede parece bem estranha agora mesmo"))
        assertFalse(WalletKeys.looksLikeMnemonic("abandon ability able"))
    }

    @Test fun conferenciaEAjudas() {
        val q = WalletKeys.quiz(24)
        assertEquals(3, q.toSet().size)
        assertTrue(q.all { it in 0 until 24 })
        assertEquals(listOf("abandon", "ability", "able", "about"), WalletKeys.suggest("ab"))
        assertEquals("HAgk 14Jp", WalletKeys.groups("HAgk14Jp"))
    }
}
