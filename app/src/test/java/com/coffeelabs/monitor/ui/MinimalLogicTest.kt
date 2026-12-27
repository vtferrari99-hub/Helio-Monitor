package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.MinimalLogic.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinimalLogicTest {

    @Test fun geralLigaEDesligaTudo() {
        val all = MinimalLogic.master(true)
        assertEquals(Part.values().size, all.size)
        assertTrue(MinimalLogic.allOn(all))
        assertTrue(MinimalLogic.master(false).isEmpty())
    }

    @Test fun cadaParteSozinha() {
        val one = MinimalLogic.set(emptySet(), Part.CALM, true)
        assertEquals(setOf(Part.CALM), one)
        assertFalse(MinimalLogic.allOn(one))
        // desligar uma parte apaga o geral
        val almost = MinimalLogic.set(MinimalLogic.master(true), Part.NO_FLOOR, false)
        assertFalse(MinimalLogic.allOn(almost))
        assertEquals("6 de 7 partes ligadas", MinimalLogic.countText(almost))
        assertEquals("Nenhuma parte ligada", MinimalLogic.countText(emptySet()))
        assertEquals("1 de 7 partes ligada", MinimalLogic.countText(one))
    }

    @Test fun chavesUnicas() {
        val keys = Part.values().map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }
}
