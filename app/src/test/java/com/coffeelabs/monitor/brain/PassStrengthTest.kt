package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.SecureRandom

class PassStrengthTest {
    private val words: List<String> = listOf("src/main/assets/helio/bip39-en.txt", "app/src/main/assets/helio/bip39-en.txt")
        .map { File(it) }.first { it.exists() }.readLines().map { it.trim() }.filter { it.isNotEmpty() }
    private val set = words.toSet()

    @Test fun senhasDoRelatorioSaoFracas() {
        // as três que o app aceitava antes da 1.3.2
        for (p in listOf("abcdef123456", "senha1234567", "qwertyuiop12")) {
            assertNotNull(p, PassStrength.problem(p, 12, set))
            assertTrue("$p = ${PassStrength.bits(p, set)}", PassStrength.bits(p, set) < 30)
        }
    }

    @Test fun padroesComunsSaoFracos() {
        for (p in listOf(
            "cafe-com-leite-42", "cavalo azul 2026", "Brasil@2026!", "aaaaaaaaaaaaaa", "123456789012345", "s3nh4s3gur4helio",
            "Flamengo123456", "minhasenhaforte", "asdfghjklqwer", "zyxwvutsrqpo99", "abcabcabcabc", "iloveyou2026!!",
        )) {
            assertNotNull("$p deveria ser fraca (${PassStrength.bits(p, set)} bits)", PassStrength.problem(p, 12, set))
        }
    }

    @Test fun cincoPalavrasSorteadasPassam() {
        val rnd = SecureRandom()
        repeat(200) {
            val g = PassStrength.generate(words, rnd = rnd)
            val parts = g.split(" ")
            assertEquals(5, parts.size)
            assertEquals(5, parts.toSet().size)
            assertTrue(parts.all { it in set })
            assertNull(g, PassStrength.problem(g, 12, set))
            assertEquals(55.0, PassStrength.bits(g, set), 0.001)
        }
        // com hífen também conta como as mesmas palavras
        assertNull(PassStrength.problem("orbit-pencil-glory-faint-kitchen", 12, set))
    }

    @Test fun senhaAleatoriaLongaPassa() {
        for (p in listOf("Xk9#mP2\$qL7!vR4&", "kqzvbtrmwplxhgfdsnjc", "t7#Rq9!wZ2@xV5\$p")) {
            assertNull("$p (${PassStrength.bits(p, set)} bits)", PassStrength.problem(p, 12, set))
        }
    }

    @Test fun tamanhoMinimo() {
        assertNotNull(PassStrength.problem("Xk9#mP2", 12, set))
        assertTrue(PassStrength.problem("Xk9#mP2", 12, set)!!.contains("12"))
        assertEquals(0.0, PassStrength.bits(""), 0.0)
    }
}
