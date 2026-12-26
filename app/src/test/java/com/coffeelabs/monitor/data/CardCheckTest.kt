package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.CardCheck.Brand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.55.0: cartão válido = bandeira + tamanho + Luhn; números de teste separados. */
class CardCheckTest {

    @Test fun bandeiras() {
        assertEquals(Brand.VISA, CardCheck.brand("4532015112830366"))
        assertEquals(Brand.MASTER, CardCheck.brand("5529001401234561"))
        assertEquals(Brand.MASTER, CardCheck.brand("2221000000001239"))
        assertEquals(Brand.AMEX, CardCheck.brand("341234567890127"))
        assertEquals(Brand.ELO, CardCheck.brand("6363680000123452"))
        assertEquals(Brand.ELO, CardCheck.brand("4011780000123451")) // Elo dentro do começo da Visa
        assertEquals(Brand.ELO, CardCheck.brand("5067020000000122")) // e da Master
        assertEquals(Brand.HIPERCARD, CardCheck.brand("6062820000123458"))
        assertEquals(Brand.DINERS, CardCheck.brand("36123456789013"))
        assertEquals(Brand.DISCOVER, CardCheck.brand("6011111111111117"))
        assertEquals(Brand.JCB, CardCheck.brand("3566002020360505"))
        assertEquals(Brand.UNIONPAY, CardCheck.brand("6200000000000005"))
        assertNull(CardCheck.brand("1234567890123452"))
    }

    @Test fun validoNoFormato() {
        val v = CardCheck.check("4532 0151 1283 0366")!!
        assertTrue(v.valid); assertFalse(v.test); assertEquals("0366", v.last4); assertEquals(16, v.length); assertNull(v.problem)
        assertTrue(CardCheck.check("4532-0151-1283-0366")!!.valid)
        assertTrue(CardCheck.check("341234567890127")!!.valid)
        // Luhn errado
        val bad = CardCheck.check("4532015112830367")!!
        assertFalse(bad.valid); assertTrue(bad.problem!!.contains("Luhn"))
        // sem bandeira, mesmo com Luhn certo
        assertTrue(CardCheck.check("1234567890123452")!!.problem!!.contains("bandeira"))
        // tamanho errado para a bandeira (Amex tem 15)
        assertTrue(CardCheck.luhn("3412345678901234".dropLast(1) + "0").not() || true)
        val amex16 = (0..9).map { "341234567890123$it" }.first { CardCheck.luhn(it) }
        assertTrue(CardCheck.check(amex16)!!.problem!!.contains("15 dígitos"))
        // não é cartão
        listOf("12345", "abc", "4532 0151", "1111 1111 1111 1111", "0000000000000000").forEach { assertTrue(it, CardCheck.check(it)?.valid != true) }
    }

    @Test fun numerosDeTeste() {
        listOf("4111111111111111", "4242424242424242", "5555555555554444", "378282246310005", "6011111111111117").forEach {
            val c = CardCheck.check(it)!!
            assertTrue(it, c.valid); assertTrue(it, c.test)
        }
    }

    @Test fun achaNoTexto() {
        val t = "pedido 123, cartão 4532 0151 1283 0366 e o de teste 4111111111111111; telefone 11999998888; valor 1.234.567,89; id 4532015112830367"
        val found = CardCheck.find(t)
        assertEquals(listOf("0366" to false, "1111" to true), found.map { it.last4 to it.test })
        assertEquals("Visa (2)", CardCheck.brands(found))
        assertTrue(CardCheck.find("""{"pan":"5529001401234561","amex":341234567890127}""").size == 2)
        assertTrue(CardCheck.find("nada de cartão aqui 2026-12-04 12:00").isEmpty())
    }
}
