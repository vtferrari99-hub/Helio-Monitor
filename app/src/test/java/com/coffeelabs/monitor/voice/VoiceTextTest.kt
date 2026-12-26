package com.coffeelabs.monitor.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextTest {
    @Test fun escolheAPrimeiraOpcaoLimpa() {
        assertEquals("como está a bateria", VoiceText.pick(listOf("  como   está a\nbateria ", "como esta bateria")))
        assertEquals("segunda", VoiceText.pick(listOf("   ", "", "segunda")))
        assertNull(VoiceText.pick(emptyList()))
        assertNull(VoiceText.pick(null))
        assertNull(VoiceText.pick(listOf(" ", "\n")))
        assertEquals(VoiceText.MAX_LEN, VoiceText.pick(listOf("a".repeat(900)))!!.length)
    }

    @Test fun textoParaAVoz() {
        assertEquals(
            "Agora em Cotia: 24 graus, nublado. Umidade 80 por cento e vento de 14 quilômetros por hora. Leve guarda-chuva.",
            VoiceText.forSpeech("Agora em Cotia: ☁️ 24 °C, nublado. Umidade 80% e vento de 14 km/h. ☔ Leve guarda-chuva."),
        )
        assertEquals("Memórias destrancadas. Seus chats estão de volta.", VoiceText.forSpeech("Memórias destrancadas. ✓ Seus chats estão de volta."))
        assertEquals("Descarga de 3 por cento por hora.", VoiceText.forSpeech("Descarga de 3 %/h."))
        assertEquals("Agora: 4,4 gigas de 7,0 gigas em uso.", VoiceText.forSpeech("Agora: 4,4 GB de 7,0 GB em uso."))
        val long = VoiceText.forSpeech(("Frase de teste bem comprida para a voz. ").repeat(30))
        assertTrue(long.length <= VoiceText.MAX_SPEECH && long.endsWith("."))
    }

    @Test fun vozesOfflineEmPortugues() {
        val all = listOf(
            VoiceInfo("pt-pt-x-jmn-local", "pt", "PT", 400, false),
            VoiceInfo("pt-br-x-afs-network", "pt", "BR", 500, true),
            VoiceInfo("pt-br-x-ptd-local", "pt", "BR", 300, false),
            VoiceInfo("pt-br-x-afs-local", "pt", "BR", 400, false),
            VoiceInfo("en-us-x-sfg-local", "en", "US", 500, false),
        )
        val c = VoiceText.choices(all)
        assertEquals(listOf("pt-br-x-afs-local", "pt-br-x-ptd-local", "pt-pt-x-jmn-local"), c.map { it.name })
        assertEquals("Voz 1 · Brasil · qualidade muito alta", VoiceText.label(1, c[0]))
        assertEquals("Voz 3 · Portugal · qualidade muito alta", VoiceText.label(3, c[2]))
        assertEquals(0.6f, VoiceText.clampRate(0.2f))
        assertEquals(1.2f, VoiceText.clampRate(1.19f))
    }

    @Test fun errosViramFalaClara() {
        assertEquals("", VoiceText.problem(5).text)                 // cancelou: silêncio
        assertTrue("Não ouvi" in VoiceText.problem(7).text)
        assertTrue("Não ouvi" in VoiceText.problem(6).text)
        assertTrue("permissão" in VoiceText.problem(9).text)
        assertTrue(VoiceText.problem(12).pack && VoiceText.problem(13).pack)
        assertFalse(VoiceText.problem(7).pack)
        assertTrue("erro 99" in VoiceText.problem(99).text)
        // nenhum erro manda usar a internet
        (1..15).forEach { assertFalse("erro $it", "online" in VoiceText.problem(it).text.lowercase()) }
    }
}
