package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.63.0: a barra do Hélio no lugar da barra de cima do Android. */
class HelioBarLogicTest {

    @Test fun hora() {
        assertEquals("00:02", HelioBarLogic.clock(0, 2, h24 = true))
        assertEquals("23:30", HelioBarLogic.clock(23, 30, h24 = true))
        assertEquals("12:02 AM", HelioBarLogic.clock(0, 2, h24 = false))
        assertEquals("1:05 PM", HelioBarLogic.clock(13, 5, h24 = false))
    }

    @Test fun bateria() {
        assertEquals(9, HelioBarLogic.battery(9, 100))
        assertEquals(50, HelioBarLogic.battery(1, 2))
        assertEquals(-1, HelioBarLogic.battery(-1, 100))
        assertTrue(HelioBarLogic.low(9, charging = false))
        assertFalse(HelioBarLogic.low(9, charging = true))
        assertFalse(HelioBarLogic.low(16, charging = false))
        assertFalse(HelioBarLogic.low(-1, charging = false))
    }

    @Test fun firewall() {
        assertNull(HelioBarLogic.firewall(running = false, total = false, blocked = 7))
        assertEquals("", HelioBarLogic.firewall(running = true, total = false, blocked = 0))
        assertEquals("7", HelioBarLogic.firewall(running = true, total = false, blocked = 7))
        assertEquals("geral", HelioBarLogic.firewall(running = true, total = true, blocked = 0))
        assertEquals("geral", HelioBarLogic.firewall(running = false, total = true, blocked = 0))
    }

    @Test fun leitorDeTela() {
        assertEquals(
            "00:02, firewall: 7 apps sem internet, Wi-Fi, bateria 9%",
            HelioBarLogic.spoken("00:02", 9, false, HelioBarLogic.Net.WIFI, "7"),
        )
        assertEquals("08:00, dados móveis, bateria 80%, carregando", HelioBarLogic.spoken("08:00", 80, true, HelioBarLogic.Net.DADOS, null))
    }
}
