package com.coffeelabs.monitor.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.46.0: "está privado?" vira SIM ou NÃO. */
class PrivacyVerdictTest {

    @Test fun perguntaOuPedido() {
        listOf(
            "esta privado", "ele esta privado?", "meu github esta privado", "e publico?", "ta aberto?", "ficou publico",
            "meus repositorios estao privados", "o repositorio x esta mesmo privado", "continua privado?", "e visivel?",
        ).forEach { assertTrue(it, PrivacyVerdict.isQuestion(it)) }
        listOf(
            "deixa privado", "deixar o repositorio site privado", "como deixo privado", "trava o repositorio", "torne publico",
            "esta tudo bem", "meus repositorios", "privado", "o que aconteceu no github",
        ).forEach { assertFalse(it, PrivacyVerdict.isQuestion(it)) }
    }

    @Test fun umRepositorio() {
        val list = listOf("Hélio" to true, "Site" to false)
        PrivacyVerdict.of(list, "Hélio", true).let { assertEquals(true, it.yes); assertEquals("Hélio", it.subject); assertTrue(it.text.startsWith("Sim")) }
        PrivacyVerdict.of(list, "site", true).let { assertEquals(false, it.yes); assertEquals("Site", it.subject); assertTrue(it.text.startsWith("Não")) }
        PrivacyVerdict.of(list, "Outro", true).let { assertNull(it.yes); assertTrue(it.text.startsWith("Não achei")) }
        // sem token: o que não aparece pode ser privado, mas não dá para garantir
        PrivacyVerdict.of(listOf("Site" to false), "Hélio", false).let { assertNull(it.yes); assertTrue(it.text.startsWith("Não sei")) }
    }

    @Test fun oGitHubInteiro() {
        PrivacyVerdict.of(listOf("A" to true, "B" to true), null, true).let {
            assertEquals(true, it.yes); assertEquals("Seu GitHub", it.subject); assertEquals("Sim, os 2 estão privados. 🔒", it.text)
        }
        // os públicos vêm primeiro na lista
        PrivacyVerdict.of(listOf("A" to true, "B" to false), null, true).let {
            assertEquals(false, it.yes); assertEquals("Não: o B está público.", it.text); assertEquals("B" to "público", it.rows.first())
        }
        PrivacyVerdict.of(listOf("A" to false, "B" to false), null, false).let { assertEquals(false, it.yes); assertEquals("Não: 2 repositórios estão públicos.", it.text) }
        PrivacyVerdict.of(emptyList(), null, false).let { assertNull(it.yes) }
        PrivacyVerdict.of(listOf("A" to true), null, false).let { assertNull(it.yes) }
    }
}
