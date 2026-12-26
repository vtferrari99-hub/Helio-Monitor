package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.CamMicLogic.Kind
import com.coffeelabs.monitor.data.CamMicLogic.Level
import com.coffeelabs.monitor.data.CamMicLogic.Moment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CamMicLogicTest {
    @Test fun quandoAvisar() {
        assertEquals(Level.BAD, CamMicLogic.judge(Moment(screenOn = false, inCall = false, fgLabel = null, fgHasPerm = null)))
        assertEquals(Level.NORMAL, CamMicLogic.judge(Moment(screenOn = false, inCall = true, fgLabel = null, fgHasPerm = null)))
        assertEquals(Level.WARN, CamMicLogic.judge(Moment(screenOn = true, inCall = false, fgLabel = "Calculadora", fgHasPerm = false)))
        assertEquals(Level.NORMAL, CamMicLogic.judge(Moment(screenOn = true, inCall = false, fgLabel = "Câmera", fgHasPerm = true)))
        assertEquals(Level.NORMAL, CamMicLogic.judge(Moment(screenOn = true, inCall = false, fgLabel = null, fgHasPerm = null)))
        assertTrue(CamMicLogic.text(Kind.MIC, Level.WARN, Moment(true, false, "Calculadora", false)).contains("Calculadora"))
        assertEquals("🚨 Câmera ligou com a tela apagada", CamMicLogic.title(Kind.CAMERA, Level.BAD))
    }

    @Test fun gravacoesDosOutros() {
        assertEquals(0, CamMicLogic.foreignRecordings(1, 0, helioListening = true))
        assertEquals(1, CamMicLogic.foreignRecordings(2, 0, helioListening = true))
        assertEquals(0, CamMicLogic.foreignRecordings(1, 1, helioListening = false))
        assertEquals(0, CamMicLogic.foreignRecordings(0, 0, helioListening = true))
    }

    @Test fun esperaEHistorico() {
        assertFalse(CamMicLogic.cooled(1000, 1000 + 60_000))
        assertTrue(CamMicLogic.cooled(1000, 1000 + CamMicLogic.COOLDOWN_MS))
        val now = 10 * 86_400_000L
        val list = listOf(CamMicLogic.Event(now - 1000, Kind.CAMERA, Level.BAD, null), CamMicLogic.Event(now - 8 * 86_400_000L, Kind.MIC, Level.WARN, "X\ty"))
        val back = CamMicLogic.decode(CamMicLogic.encode(list), now)
        assertEquals(1, back.size) // o de 8 dias saiu
        assertEquals(Kind.CAMERA, back[0].kind)
    }
}
