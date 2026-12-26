package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.brain.ManualLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoomLogicTest {
    @Test fun quaisChats() {
        assertTrue(RoomLogic.has("casa", true))
        assertFalse(RoomLogic.has("casa", false))
        for (id in listOf("geral", "wallet", "campo", "x1", null)) assertFalse(RoomLogic.has(id, true))
    }

    @Test fun todaLinhaLevaAAlgumLugar() {
        for (id in RoomLogic.IDS) {
            for (l in RoomLogic.lines(id)) {
                assertTrue("$id: ${l.title}", l.ask.isNotBlank() != l.draft.isNotBlank())
                if (l.draft.isNotEmpty()) assertTrue("$id: ${l.title}", l.draft.endsWith(" "))
            }
            if (id != "firewall") assertTrue(id, RoomLogic.cta(id).first.isNotEmpty())
        }
    }

    /** Nenhuma linha pede sozinha algo que solta uma trava: isso só com a digital, na tela ou na conversa. */
    @Test fun nenhumaLinhaSoltaTrava() {
        val open = Regex("\\b(liberar|desligar|encerrar|destrancar|pausar|limpar|apagar|esquecer)\\b")
        for (id in RoomLogic.IDS) {
            for (l in RoomLogic.lines(id)) assertFalse("$id: ${l.ask}", open.containsMatchIn(l.ask + " " + l.draft))
            assertFalse(id, open.containsMatchIn(RoomLogic.cta(id).second))
        }
    }

    @Test fun novidadesExistemNoManual() {
        val m = ManualLogic.parse(File("src/main/assets/helio/manual.md").readText())
        assertTrue(m.sections.any { it.title == ManualLogic.NEWS })
        assertTrue(RoomLogic.cta("manual").second.contains(ManualLogic.NEWS, ignoreCase = true))
    }

    @Test fun textos() {
        assertEquals("Conferindo…", RoomLogic.safety(0, 0, false))
        assertEquals("Tudo certo", RoomLogic.safety(0, 0, true))
        assertEquals("1 risco", RoomLogic.safety(1, 4, true))
        assertEquals("2 pontos de atenção", RoomLogic.safety(0, 2, true))
        assertEquals("", RoomLogic.paste(null))
        assertEquals(RoomLogic.MAX_PASTE, RoomLogic.paste("a".repeat(RoomLogic.MAX_PASTE + 5)).length)
    }

    @Test fun `aba por cima nao mostra a mensagem do chat de baixo`() {
        for (locked in listOf(true, false)) {
            val t = RoomLogic.strip(tabOver = true, locked = locked, room = "API", last = "segredo do chat")
            assertEquals("Voltar para API", t)
        }
        assertEquals("Trancado: abra com a digital.", RoomLogic.strip(false, true, "API", "segredo do chat"))
        assertEquals("oi", RoomLogic.strip(false, false, "Casa", "oi"))
    }

    @Test fun `rascunho da linha sai ao trocar de chat e o escrito fica`() {
        assertEquals(false, RoomLogic.keepDraft("pesquisar ", "pesquisar "))
        assertEquals(true, RoomLogic.keepDraft("pesquisar golpes do pix", "pesquisar "))
        assertEquals(true, RoomLogic.keepDraft("minha frase", null))
    }
}
