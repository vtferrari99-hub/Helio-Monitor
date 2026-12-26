package com.coffeelabs.monitor.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysLogicTest {
    private val t = KeysLogic.Target("com.nu.production", 42, 1_000L)

    @Test fun soEscreveNoMesmoAppCampoETempo() {
        assertTrue(KeysLogic.fits(t, "com.nu.production", 42, 5_000L))
        // páginas da web costumam não dizer qual é o campo
        assertTrue(KeysLogic.fits(t, "com.nu.production", 0, 5_000L))
        assertFalse(KeysLogic.fits(t, "com.golpe.app", 42, 5_000L))
        assertFalse(KeysLogic.fits(t, "com.nu.production", 7, 5_000L))
        assertFalse(KeysLogic.fits(t, "com.nu.production", 42, 1_000L + KeysLogic.HANDOFF_MS + 1))
        assertFalse(KeysLogic.fits(null, "com.nu.production", 42, 5_000L))
        assertFalse(KeysLogic.fits(t, null, 42, 5_000L))
        assertTrue(KeysLogic.expired(t, 1_000L + KeysLogic.HANDOFF_MS + 1) && !KeysLogic.expired(t, 2_000L))
    }

    @Test fun campoDeSenha() {
        assertTrue(KeysLogic.isPasswordField(0x81))   // texto + senha
        assertTrue(KeysLogic.isPasswordField(0x91))   // texto + senha visível
        assertTrue(KeysLogic.isPasswordField(0xe1))   // texto + senha da web
        assertTrue(KeysLogic.isPasswordField(0x12))   // número + PIN
        assertFalse(KeysLogic.isPasswordField(0x21))  // e-mail
        assertFalse(KeysLogic.isPasswordField(0x01))  // texto comum
        assertTrue("Campo de senha no Nubank" in KeysLogic.guide(true, "Nubank", null))
        assertTrue(KeysLogic.guide(false, null, null).startsWith("Este campo não parece de senha"))
        assertTrue("vazia" in KeysLogic.guide(true, "Nubank", false))
    }
}
