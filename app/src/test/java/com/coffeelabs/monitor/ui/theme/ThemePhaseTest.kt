package com.coffeelabs.monitor.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.36.0: dia, anoitecer e noite. */
class ThemePhaseTest {

    @Test fun oBotaoAndaSempreNaMesmaOrdem() {
        assertEquals(ThemePhase.DUSK, ThemePhase.DAY.next())
        assertEquals(ThemePhase.NIGHT, ThemePhase.DUSK.next())
        assertEquals(ThemePhase.DAY, ThemePhase.NIGHT.next())
        // três toques voltam para onde estava
        ThemePhase.values().forEach { assertEquals(it, it.next().next().next()) }
    }

    @Test fun anoitecerEhEscuroPorBaixo() {
        assertFalse(ThemePhase.DAY.dark)
        assertTrue(ThemePhase.DUSK.dark && ThemePhase.DUSK.dusk)
        assertTrue(ThemePhase.NIGHT.dark && !ThemePhase.NIGHT.dusk)
    }

    @Test fun leOQueEstavaGuardado() {
        // quem já usava o Hélio só tinha "claro" ou "escuro": continua igual
        assertEquals(ThemePhase.NIGHT, ThemePhase.of(dark = true, dusk = false))
        assertEquals(ThemePhase.DAY, ThemePhase.of(dark = false, dusk = false))
        assertEquals(ThemePhase.DUSK, ThemePhase.of(dark = true, dusk = true))
        // claro com a marca de anoitecer (não deveria existir) é dia
        assertEquals(ThemePhase.DAY, ThemePhase.of(dark = false, dusk = true))
        ThemePhase.values().forEach { assertEquals(it, ThemePhase.of(it.dark, it.dusk)) }
    }
}
