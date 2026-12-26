package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.50.0: temas de segurança do Bitcoin. */
class BtcSegurancaTest {
    private fun id(q: String) = BtcSeguranca.pick(q)?.id

    @Test fun escolheOTema() {
        assertEquals("frase", id("o que é seed?"))
        assertEquals("frase", id("onde guardo minhas 24 palavras"))
        assertEquals("golpes", id("golpes de bitcoin"))
        assertEquals("confirmacoes", id("quantas confirmações no bitcoin?"))
        assertEquals("taxas", id("taxas do bitcoin"))
        assertEquals("hardware", id("vale a pena uma ledger?"))
        assertEquals("custodia", id("deixar bitcoin na corretora é seguro?"))
        assertEquals("endereco", id("segurança do bitcoin: endereço"))
        assertEquals("tipos", id("bitcoin legado segwit taproot"))
        assertEquals("lightning", id("lightning é seguro?"))
        assertEquals("celular", id("2fa e sim swap no bitcoin"))
        assertEquals("heranca", id("heranca do bitcoin"))
        assertEquals("privacidade", id("privacidade do bitcoin"))
        // fora: preço, wallet do Hélio, outros assuntos
        listOf("preço do bitcoin", "quanto está o btc", "taxa da carteira", "como está a ram", "minha corretora caiu").forEach { assertNull(it, id(it)) }
    }

    @Test fun visaoGeral() {
        assertTrue(BtcSeguranca.overview("segurança do bitcoin"))
        assertTrue(BtcSeguranca.overview("o bitcoin é seguro?"))
        assertTrue(BtcSeguranca.overview("como proteger meu btc"))
        assertFalse(BtcSeguranca.overview("preço do bitcoin"))
        assertFalse(BtcSeguranca.overview("você é seguro?"))
        assertEquals(12, BtcSeguranca.topics.map { it.id }.toSet().size)
        assertTrue(BtcSeguranca.topics.all { it.todo.isNotEmpty() && it.answer.length < 420 })
    }
}
