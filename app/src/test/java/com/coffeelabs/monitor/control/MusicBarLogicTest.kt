package com.coffeelabs.monitor.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.60.0: as regras da notificação de música do Hélio. */
class MusicBarLogicTest {

    private val k = MusicBarLogic.key("Evidências", "Spotify")

    @Test fun apareceSoComTudoCerto() {
        assertTrue(MusicBarLogic.show(on = true, granted = true, hasTrack = true, title = "Evidências", playing = true, key = k, dismissed = null))
        // desligada, sem o Acesso a notificações ou sem música: não aparece
        assertFalse(MusicBarLogic.show(false, true, true, "Evidências", true, k, null))
        assertFalse(MusicBarLogic.show(true, false, true, "Evidências", true, k, null))
        assertFalse(MusicBarLogic.show(true, true, false, "Evidências", true, k, null))
        // sessão parada sem nome: nada para mostrar
        assertFalse(MusicBarLogic.show(true, true, true, "", false, MusicBarLogic.key("", "Spotify"), null))
        // tocando sem nome (rádio, por exemplo): aparece
        assertTrue(MusicBarLogic.show(true, true, true, "", true, MusicBarLogic.key("", "Rádio"), null))
    }

    @Test fun tiradaDaBarraSoVoltaComOutraMusicaOuTocando() {
        // pausada e tirada da barra: não volta para a mesma música
        assertFalse(MusicBarLogic.show(true, true, true, "Evidências", false, k, dismissed = k))
        // outra música: volta
        assertTrue(MusicBarLogic.show(true, true, true, "Outra", false, MusicBarLogic.key("Outra", "Spotify"), dismissed = k))
        // voltou a tocar: volta
        assertTrue(MusicBarLogic.show(true, true, true, "Evidências", true, k, dismissed = k))
        // presa na barra só enquanto toca
        assertTrue(MusicBarLogic.sticky(true))
        assertFalse(MusicBarLogic.sticky(false))
    }

    @Test fun textos() {
        assertEquals("Evidências", MusicBarLogic.title("Evidências", "Spotify"))
        assertEquals("Spotify", MusicBarLogic.title("  ", "Spotify"))
        assertEquals("Música", MusicBarLogic.title("", ""))
        assertEquals("Chitãozinho & Xororó · Spotify", MusicBarLogic.info("Chitãozinho & Xororó", "Spotify", playing = true))
        assertEquals("Spotify · pausada", MusicBarLogic.info("", "Spotify", playing = false))
        assertEquals("Pausada", MusicBarLogic.info("", "", playing = false))
        assertEquals("Spotify", MusicBarLogic.info("Spotify", "Spotify", playing = true))
        assertEquals("PAUSE", MusicBarLogic.toggleKey(true))
        assertEquals("PLAY", MusicBarLogic.toggleKey(false))
    }

    @Test fun volumeNaBarrinha() {
        assertEquals(0, MusicBarLogic.percent(0, 15))
        assertEquals(100, MusicBarLogic.percent(15, 15))
        assertEquals(47, MusicBarLogic.percent(7, 15))
        assertEquals(100, MusicBarLogic.percent(20, 15))
        assertEquals(0, MusicBarLogic.percent(5, 0))
        assertEquals("Mudo", MusicBarLogic.volumeText(0))
        assertEquals("47%", MusicBarLogic.volumeText(47))
    }
}
