package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.SiteReport.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSheetTest {
    private val tv = LanLogic.Item(5, "n:amzn.dmgr:b4c1", "Amazon Fire TV", LanLogic.Kind.TV, "192.168.1.187", isNew = true, known = false,
        ports = setOf(8009, 23), services = setOf("_amzn-wplay._tcp"), first = 1_764_000_000_000L, name = "amzn.dmgr:B4C1")

    @Test fun fichaComoOPdf() {
        val l = DeviceSheet.lines(tv, "IB Corretora-5G", "🆕 Acabou de entrar.", "Parece TV.", 1_764_000_060_000L)
        assertEquals(Style.TITLE, l.first().style)
        assertEquals("Ficha do aparelho", l.first().text)
        assertTrue(l[1].text.startsWith("Amazon Fire TV · 192.168.1.187 · Wi-Fi \"IB Corretora-5G\" · gerada em"))
        assertEquals(listOf("Situação", "Identificação", "O que ele abre na rede", "O que parece", "Como confirmar"), l.filter { it.style == Style.H }.map { it.text })
        assertTrue(l.any { it.style == Style.BAD && it.text == "Ainda não confirmado como de casa" })
        assertTrue(l.any { it.style == Style.WARN && it.text.startsWith("🆕 Nunca") })
        // Telnet aberto é vermelho; Chromecast é só informação
        assertTrue(l.any { it.style == Style.BAD && it.text == "Porta aberta: Telnet (23)" })
        assertTrue(l.any { it.style == Style.ITEM && it.text == "Porta aberta: Chromecast (8009)" })
        assertTrue(l.any { it.text == "Anuncia: Amazon (Alexa/Fire TV)" })
        assertTrue(l.last().style == Style.SMALL && l.last().text.contains("fica só no Hélio"))
    }

    @Test fun deCasaSemPortas() {
        val l = DeviceSheet.lines(tv.copy(isNew = false, known = true, ports = emptySet(), services = emptySet()), null, null, "x", 0L)
        assertTrue(l.any { it.text == "De casa ✓" })
        assertTrue(l.any { it.text.startsWith("Nenhuma porta conhecida") })
        assertFalse(l.any { it.text.startsWith("Não reconhece?") })
        assertFalse(l[1].text.contains("Wi-Fi"))
    }
}
