package com.coffeelabs.monitor.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Travas do Hélio Toque que dá para testar sem celular. */
class HelioTouchTest {

    @Test
    fun enderecoTemQueSerExato() {
        assertTrue(HelioTouch.showsIp("Endereço IP 192.168.68.104", "192.168.68.104"))
        // .10 não pode bater com .104 nem com .110 (bloquearia o aparelho errado)
        assertFalse(HelioTouch.showsIp("Endereço IP 192.168.68.104", "192.168.68.10"))
        assertFalse(HelioTouch.showsIp("IP 192.168.68.110", "192.168.68.10"))
        assertFalse(HelioTouch.showsIp("IP 1192.168.68.10", "192.168.68.10"))
        assertTrue(HelioTouch.showsIp("IP: 192.168.68.10 MAC", "192.168.68.10"))
    }

    @Test
    fun entendeTarefaComArgumentos() {
        val (t, args) = HelioTouch.parse("DECO_BLOCK|192.168.68.104|TV da sala")!!
        assertEquals(HelioTouch.Task.DECO_BLOCK, t)
        assertEquals(listOf("192.168.68.104", "TV da sala"), args)
        assertEquals(HelioTouch.Task.WIFI_OFF, HelioTouch.parse("WIFI_OFF")!!.first)
        assertNull(HelioTouch.parse("APAGAR_TUDO"))
        // cada ação só enxerga os apps dela
        assertEquals(setOf("com.tplink.tpm5"), HelioTouch.Task.DECO_BLOCK.packages)
        assertFalse("com.tplink.tpm5" in HelioTouch.Task.WIFI_OFF.packages)
        // Configurações da Samsung (Bloqueador automático) valem; outros apps nunca
        assertTrue(HelioTouch.Task.AUTO_BLOCKER_OFF.allows("com.samsung.android.rampart"))
        assertTrue(HelioTouch.Task.WIFI_OFF.allows("com.android.settings"))
        assertFalse(HelioTouch.Task.WIFI_OFF.allows("com.whatsapp"))
        assertFalse(HelioTouch.Task.WIFI_OFF.allows("com.samsung.android.messaging"))
        assertFalse(HelioTouch.Task.DECO_BLOCK.allows("com.android.settings"))
    }

    @Test
    fun travaSoCortaConexoes() {
        // sem corte total: Wi-Fi, Bluetooth e NFC, nessa ordem; a linha fica
        assertEquals(listOf(HelioTouch.Task.WIFI_OFF, HelioTouch.Task.BT_OFF, HelioTouch.Task.NFC_OFF), HelioTouch.panicTasks(false))
        // corte total: o modo avião vem por último (primeiro o que já é certo)
        assertEquals(HelioTouch.Task.AIRPLANE_ON, HelioTouch.panicTasks(true).last())
        assertEquals(HelioTouch.panicTasks(false), HelioTouch.panicTasks(true).dropLast(1))
        // a trava nunca liga Wi-Fi, Bluetooth ou NFC, nem mexe em permissões
        val never = setOf(HelioTouch.Task.WIFI_ON, HelioTouch.Task.BT_ON, HelioTouch.Task.NFC_ON, HelioTouch.Task.AUTO_BLOCKER_OFF, HelioTouch.Task.INSTALL_FROM_HELIO, HelioTouch.Task.WRITE_SETTINGS, HelioTouch.Task.DECO_BLOCK)
        assertTrue(HelioTouch.panicTasks(true).none { it in never })
        // o modo avião só é tocado nas Configurações
        assertTrue(HelioTouch.Task.AIRPLANE_ON.allows("com.android.settings"))
        assertFalse(HelioTouch.Task.AIRPLANE_ON.allows("com.whatsapp"))
    }

    @Test
    fun modoDiscretoSoCortaEPassaPelaAprovacao() {
        // uma aprovação, duas ações, e as duas só desligam
        assertEquals(listOf(HelioTouch.Task.BT_OFF, HelioTouch.Task.NFC_OFF), HelioTouch.discreetTasks)
        assertEquals(HelioTouch.Task.DISCREET, HelioTouch.parse("DISCREET")!!.first)
        // toca só nas Configurações, como as outras
        assertTrue(HelioTouch.Task.DISCREET.allows("com.android.settings"))
        assertFalse(HelioTouch.Task.DISCREET.allows("com.whatsapp"))
    }

    @Test
    fun pedidoDeForaSemAChaveNaoVale() {
        val key = "a".repeat(64)
        assertTrue(HelioTouch.keyMatches(key, key))
        // outro app não tem a chave: sem ela, com chave errada ou com chave curta demais, recusa
        assertFalse(HelioTouch.keyMatches(null, key))
        assertFalse(HelioTouch.keyMatches("", key))
        assertFalse(HelioTouch.keyMatches("b".repeat(64), key))
        assertFalse(HelioTouch.keyMatches("a".repeat(63), key))
        assertFalse(HelioTouch.keyMatches("abc", "abc"))
        assertFalse(HelioTouch.keyMatches(key, null))
    }
}
