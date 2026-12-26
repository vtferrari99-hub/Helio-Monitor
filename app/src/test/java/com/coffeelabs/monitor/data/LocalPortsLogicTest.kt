package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPortsLogicTest {
    @Test fun portasConhecidasEDono() {
        assertTrue(LocalPortsLogic.known(12387)!!.danger)
        assertTrue(LocalPortsLogic.known(5555)!!.danger)
        assertNull(LocalPortsLogic.known(40000))
        val installed = listOf("com.spotify.music", "com.instagram.android", "ru.yandex.searchplugin")
        assertEquals("com.instagram.android", LocalPortsLogic.owner(12388, installed))
        assertEquals("ru.yandex.searchplugin", LocalPortsLogic.owner(29010, installed))
        assertNull(LocalPortsLogic.owner(12388, listOf("com.spotify.music")))
        assertNull(LocalPortsLogic.owner(40000, installed))
    }

    @Test fun portaNovaEGuardar() {
        assertEquals(listOf(30102), LocalPortsLogic.fresh(listOf(8080), listOf(8080, 30102)))
        assertEquals(listOf(80, 8080).filter { it in LocalPortsLogic.RANGE }, LocalPortsLogic.decode("8080,80,x,8080"))
        assertEquals("12387,29009", LocalPortsLogic.encode(listOf(29009, 12387)))
        assertTrue(LocalPortsLogic.label(40000).contains("não identificado"))
    }
}
