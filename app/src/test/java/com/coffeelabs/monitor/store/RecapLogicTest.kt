package com.coffeelabs.monitor.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class RecapLogicTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val zone = java.util.TimeZone.getTimeZone("GMT-03:00")
    // 2027-01-15 05:00 em Brasília
    private val now = 1_800_000_000_000L

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    private fun ask(s: String) = RecapLogic.parse(norm(s))

    @Test fun pedidosDeResumo() {
        assertEquals(RecapSpan.SINCE_LEFT, ask("boa noite, me de um resumo do que aconteceu desde que eu sai")?.span)
        assertEquals(RecapSpan.SINCE_LEFT, ask("O que rolou enquanto eu estava fora?")?.span)
        assertEquals(RecapSpan.SINCE_LEFT, ask("o que eu perdi?")?.span)
        assertEquals(RecapSpan.SINCE_LEFT, ask("resumo do que aconteceu")?.span)
        assertEquals(RecapSpan.SINCE_LEFT, ask("teve algum alerta enquanto eu dormia?")?.span)
        assertEquals(RecapSpan.TODAY, ask("resumo de hoje")?.span)
        assertEquals(RecapSpan.TODAY, ask("resumo do dia")?.span)
        assertEquals(RecapSpan.TODAY, ask("o que aconteceu hoje?")?.span)
        assertEquals(RecapSpan.YESTERDAY, ask("o que aconteceu ontem")?.span)
        assertEquals(RecapSpan.WEEK, ask("resumo da semana")?.span)
        assertEquals(RecapAsk(RecapSpan.HOURS, 3), ask("resumo das últimas 3 horas"))
        assertEquals(RecapAsk(RecapSpan.HOURS, 2), ask("o que rolou nas últimas duas horas?"))
        assertEquals(RecapAsk(RecapSpan.HOURS, 1), ask("o que aconteceu na última hora"))
    }

    @Test fun naoEhResumo() {
        // "resumo" sozinho é o check-up do celular; "o que aconteceu?" sozinho é o "qual o alerta"
        assertNull(ask("resumo"))
        assertNull(ask("resumo do celular"))
        assertNull(ask("o que aconteceu?"))
        assertNull(ask("o que aconteceu no github"))
        assertNull(ask("o que mudou nos arquivos hoje"))
        assertNull(ask("o wifi caiu desde que eu sai"))
        assertNull(ask("saí de casa, o que mudou desde que eu sai de casa"))
        assertNull(ask("travar acesso a internet do Instagram quando em segundo plano"))
        assertNull(ask("perdi o celular"))
        assertNull(ask("storage hoje"))
    }

    @Test fun periodoDesdeQueSaiu() {
        val (from, to, head) = RecapLogic.window(RecapAsk(RecapSpan.SINCE_LEFT), now, now - 2 * hour - 15 * min, zone)
        assertEquals(now - 2 * hour - 15 * min, from)
        assertEquals(now, to)
        assertTrue(head, head.startsWith("Desde que você saiu (às 02:45, há 2 h 15 min)"))
        // sem saber quando saiu: últimas 12 horas, e diz isso
        val (f2, _, h2) = RecapLogic.window(RecapAsk(RecapSpan.SINCE_LEFT), now, null, zone)
        assertEquals(now - 12 * hour, f2)
        assertTrue(h2.contains("12 horas"))
        // saiu ontem à noite
        assertTrue(RecapLogic.clock(now - 7 * hour, now, zone).startsWith("ontem às 22:00"))
    }

    @Test fun periodoOntem() {
        val (from, to, _) = RecapLogic.window(RecapAsk(RecapSpan.YESTERDAY), now, null, zone)
        assertEquals(now - 5 * hour, to)
        assertEquals(now - 29 * hour, from)
    }

    @Test fun resumoComAvisos() {
        val ev = listOf(
            StoreRow(1, now - 90 * min, StoreLogic.FIREWALL, "fw", 2, "Instagram tentou sair em segundo plano"),
            StoreRow(2, now - 60 * min, StoreLogic.REDE, "wifi", 1, "Wi-Fi novo: Cafe"),
            StoreRow(3, now - 30 * min, StoreLogic.REDE, "vpn", 0, "VPN ligada"),
            StoreRow(4, now - 20 * min, StoreLogic.APRENDIZADO, StoreLogic.KIND_LEARN, 0, "Aprendi uma frase sua"),
            // rotina não conta
            StoreRow(5, now - 10 * min, StoreLogic.TREINO, StoreLogic.KIND_TRAIN, 0, "par"),
        )
        val samples = listOf(
            StoreRow(10, now - 100 * min, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE, 0, "", mapOf("bat" to "80", "temp" to "33.0", "carga" to "0")),
            StoreRow(11, now - 5 * min, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE, 0, "", mapOf("bat" to "72", "temp" to "41.5", "carga" to "0")),
        )
        val r = RecapLogic.build("Desde que você saiu", ev, samples, zone, now)
        assertEquals(4, r.events)
        assertEquals(2, r.level)
        assertTrue(r.text, r.text.contains("4 registros"))
        assertTrue(r.text, r.text.contains("1 de risco 🔴 e 1 de atenção 🟡"))
        assertTrue(r.text, r.text.contains("Rede 2"))
        assertTrue(r.text, r.text.contains("Bateria caiu de 80% para 72%"))
        assertTrue(r.text, r.text.contains("41,5 °C"))
        // o de risco vem primeiro no cartão
        assertTrue(r.rows.first().second.startsWith("🔴 Instagram"))
        assertEquals(listOf(StoreLogic.REDE, StoreLogic.FIREWALL, StoreLogic.APRENDIZADO).toSet(), r.sources.toSet())
    }

    @Test fun resumoCalmo() {
        val samples = listOf(
            StoreRow(10, now - 100 * min, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE, 0, "", mapOf("bat" to "40", "carga" to "1")),
            StoreRow(11, now - 5 * min, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE, 0, "", mapOf("bat" to "100", "carga" to "1")),
        )
        val r = RecapLogic.build("Hoje", emptyList(), samples, zone, now)
        assertEquals(0, r.level)
        assertTrue(r.rows.isEmpty())
        assertTrue(r.text, r.text.startsWith("Hoje: tudo calmo"))
        assertTrue(r.text, r.text.contains("de 40% para 100% (carregou)"))
        assertFalse(r.text.contains("°C"))
    }

    @Test fun soAprendizado() {
        val ev = listOf(StoreRow(1, now - 60 * min, StoreLogic.APRENDIZADO, StoreLogic.KIND_LEARN, 0, "Estudo da semana"))
        val r = RecapLogic.build("Ontem", ev, emptyList(), zone, now)
        assertTrue(r.text, r.text.contains("só aprendizado"))
        assertTrue(r.text, r.text.contains("Nenhum aviso de segurança"))
    }

    @Test fun tempo() {
        assertEquals("5 min", RecapLogic.span(5 * min))
        assertEquals("2 h", RecapLogic.span(2 * hour))
        assertEquals("1 h 30 min", RecapLogic.span(90 * min))
        assertEquals("3 dias", RecapLogic.span(72 * hour))
    }
}
