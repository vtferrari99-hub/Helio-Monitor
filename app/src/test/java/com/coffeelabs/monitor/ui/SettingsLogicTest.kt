package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.37.0: tela de configurações (nome e conta ativa do Drive). */
class SettingsLogicTest {

    @Test fun nomeSoComLetrasEAteDuasPalavras() {
        assertNull(SettingsLogic.nameProblem("Ana"))
        assertNull(SettingsLogic.nameProblem("ana paula"))
        assertNull(SettingsLogic.nameProblem("")) // vazio = tirar o nome
        assertNotNull(SettingsLogic.nameProblem("Ana 123"))
        assertNotNull(SettingsLogic.nameProblem("quero ver a bateria agora"))
        assertNotNull(SettingsLogic.nameProblem("oi"))
        assertEquals("Ana Paula", SettingsLogic.nameToSave(" ana PAULA "))
        assertNull(SettingsLogic.nameToSave("  "))
    }

    @Test fun soSalvaQuandoMudou() {
        assertTrue(SettingsLogic.canSaveName("Ana", null))
        assertTrue(SettingsLogic.canSaveName("Bia", "Ana"))
        assertFalse(SettingsLogic.canSaveName("ana", "Ana")) // é o mesmo nome
        assertTrue(SettingsLogic.canSaveName("", "Ana")) // tirar o nome
        assertFalse(SettingsLogic.canSaveName("", null))
        assertFalse(SettingsLogic.canSaveName("a1", "Ana"))
    }

    @Test fun emailApareceEscondidoAteMostrar() {
        assertEquals("vi***@gmail.com", SettingsLogic.mask("vitoria.exemplo@gmail.com"))
        assertEquals("a***@x.com", SettingsLogic.mask("a@x.com"))
        assertEquals("***", SettingsLogic.mask("semarroba"))
    }

    @Test fun comparaAContaDoDriveComODono() {
        assertEquals(SettingsLogic.Match.SAME, SettingsLogic.match("Ana@Gmail.com ", "ana@gmail.com"))
        assertEquals(SettingsLogic.Match.OTHER, SettingsLogic.match("outra@gmail.com", "ana@gmail.com"))
        assertEquals(SettingsLogic.Match.NO_OWNER, SettingsLogic.match("ana@gmail.com", null))
        assertTrue(SettingsLogic.matchLine(SettingsLogic.Match.OTHER).startsWith("⚠️"))
    }
}
