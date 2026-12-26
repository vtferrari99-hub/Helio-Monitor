package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarLogicTest {

    @Test fun diasDaSemana() {
        assertEquals(6, CalendarLogic.weekday(2026, 12, 5))   // sábado
        assertEquals(2, CalendarLogic.weekday(2026, 12, 1))   // terça
        assertEquals(5, CalendarLogic.weekday(2027, 1, 1))    // sexta
        assertEquals(2, CalendarLogic.weekday(2028, 2, 29))   // terça, ano bissexto
        assertEquals("sábado, 5 de dezembro", CalendarLogic.longDate(2026, 12, 5))
        assertEquals("sáb, 5 dez", CalendarLogic.shortDate(2026, 12, 5))
        assertEquals("seg, 7 dez", CalendarLogic.shortDate(2026, 12, 7))
    }

    @Test fun grade() {
        val g = CalendarLogic.grid(2026, 12)
        assertEquals(0, g.size % 7)
        assertNull(g[0]); assertNull(g[1])          // domingo e segunda vazios
        assertEquals(1, g[2])                        // 1º de dezembro é terça
        assertEquals(31, g.filterNotNull().last())
        assertEquals(35, g.size)
        assertEquals(29, CalendarLogic.grid(2028, 2).filterNotNull().size)
        assertEquals(28, CalendarLogic.grid(2027, 2).filterNotNull().size)
    }

    @Test fun anoBissexto() {
        assertTrue(CalendarLogic.leap(2028)); assertTrue(CalendarLogic.leap(2000))
        assertFalse(CalendarLogic.leap(1900)); assertFalse(CalendarLogic.leap(2026))
    }

    @Test fun andarDeMes() {
        assertEquals(2027 to 1, CalendarLogic.shift(2026, 12, 1))
        assertEquals(2025 to 12, CalendarLogic.shift(2026, 1, -1))
        assertEquals(2026 to 12, CalendarLogic.shift(2026, 12, 0))
        assertEquals("Dezembro de 2026", CalendarLogic.title(2026, 12))
        assertEquals("Março de 2027", CalendarLogic.title(2027, 3))
    }
}
