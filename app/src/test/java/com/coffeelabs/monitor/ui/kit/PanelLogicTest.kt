package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanelLogicTest {
    @Test fun cabecalhoFechaEAbre() {
        assertEquals(40f, PanelLogic.fold(0f, -40f, 100f))
        assertEquals(100f, PanelLogic.fold(80f, -90f, 100f))
        assertEquals(0f, PanelLogic.fold(30f, 90f, 100f))
        assertEquals(0f, PanelLogic.fold(30f, -10f, 0f))
        assertEquals(30f, PanelLogic.fold(30f, Float.NaN, 100f))
        assertEquals(0f, PanelLogic.part(30f, 0f))
        assertEquals(0.5f, PanelLogic.part(50f, 100f))
    }

    @Test fun soltarNoMeio() {
        assertNull(PanelLogic.rest(0f))
        assertNull(PanelLogic.rest(1f))
        assertEquals(0f, PanelLogic.rest(0.3f))
        assertEquals(1f, PanelLogic.rest(0.6f))
        assertEquals(1f, PanelLogic.ink(0f))
        assertEquals(0f, PanelLogic.ink(0.7f))
    }

    @Test fun abas() {
        assertEquals(0f, PanelLogic.tabX(-0.2f, 4, 400f))
        assertEquals(150f, PanelLogic.tabX(1.5f, 4, 400f))
        assertEquals(300f, PanelLogic.tabX(3.4f, 4, 400f))
        assertEquals(0f, PanelLogic.tabX(1f, 0, 400f))
        assertEquals("1 app", PanelLogic.count(1, "app", "apps"))
        assertEquals("0 apps", PanelLogic.count(0, "app", "apps"))
    }
}
