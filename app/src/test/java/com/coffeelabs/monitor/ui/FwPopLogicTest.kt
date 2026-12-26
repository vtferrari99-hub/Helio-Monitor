package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.FwPopLogic.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FwPopLogicTest {

    private val names = mapOf("a.insta" to "Instagram", "b.tiktok" to "TikTok", "c.banco" to "Banco", "d.jogo" to "Jogo", "z.helio" to "Hélio")
    private fun list(pinned: Set<String>, blocked: Set<String>, screen: Set<String> = emptySet(), installed: Set<String> = names.keys) =
        FwPopLogic.entries(pinned, blocked, screen, "z.helio", { it in installed }, { names[it] ?: it })

    @Test fun listaFixaComOnEOff() {
        // liberado continua na lista (fixo), com On; bloqueados primeiro, por nome
        val l = list(pinned = setOf("a.insta", "c.banco"), blocked = setOf("b.tiktok", "a.insta"))
        assertEquals(listOf("Instagram", "TikTok", "Banco"), l.map { it.label })
        assertEquals(listOf(State.OFF, State.OFF, State.ON), l.map { it.state })
        assertEquals("sem internet", l[0].note)
        assertEquals("com internet", l[2].note)
    }

    @Test fun soNaTelaContaComoOn() {
        val l = list(pinned = emptySet(), blocked = emptySet(), screen = setOf("d.jogo"))
        assertEquals(State.SCREEN, l.single().state)
        assertTrue(l.single().on)
        assertEquals("só com o app na tela", l.single().note)
    }

    @Test fun semOHelioESemAppDesinstalado() {
        val l = list(pinned = setOf("z.helio", "d.jogo"), blocked = setOf("x.sumiu"), installed = names.keys)
        assertEquals(listOf("Jogo"), l.map { it.label })
    }

    @Test fun titulo() {
        assertEquals("2 apps sem internet", FwPopLogic.title(list(setOf("c.banco"), setOf("a.insta", "b.tiktok")), total = false, running = true))
        assertEquals("1 app sem internet", FwPopLogic.title(list(emptySet(), setOf("a.insta")), total = false, running = true))
        assertEquals("Todos com internet", FwPopLogic.title(list(setOf("a.insta"), emptySet()), total = false, running = true))
        assertEquals("Bloqueio geral: todos sem internet, menos o Hélio", FwPopLogic.title(emptyList(), total = true, running = true))
        assertEquals("Firewall desligado", FwPopLogic.title(list(setOf("a.insta"), emptySet()), total = false, running = false))
    }

    @Test fun liberarPedeDigital() {
        assertTrue(FwPopLogic.needsFingerprint(turningOn = true))
        assertFalse(FwPopLogic.needsFingerprint(turningOn = false))
    }

    /** Firewall parado não protege: nenhuma tela pode dizer que um app está sem internet. */
    @Test fun `parado nunca promete bloqueio`() {
        val l = list(setOf("c.banco"), setOf("a.insta", "b.tiktok"))
        for (total in listOf(true, false)) {
            assertEquals("Firewall desligado", FwPopLogic.title(l, total, running = false))
            val (big, sub) = FwPopLogic.head(2, total, running = false)
            assertEquals("Sem proteção", big)
            assertTrue(sub, "sem internet" !in sub)
        }
        assertEquals(emptyList<String>(), l.map { FwPopLogic.note(it, running = false) }.filter { it == "sem internet" })
        assertEquals("2 apps" to "sem internet agora", FwPopLogic.head(2, total = false, running = true))
        assertEquals("Tudo travado", FwPopLogic.head(0, total = true, running = true).first)
        assertEquals("Desligado", FwPopLogic.head(0, total = false, running = false).first)
    }
}
