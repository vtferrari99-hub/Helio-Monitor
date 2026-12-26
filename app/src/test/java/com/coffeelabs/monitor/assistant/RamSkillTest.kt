package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.optimize.RamReport
import com.coffeelabs.monitor.optimize.RamSuspect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RamSkillTest {
    private fun access(rep: RamReport, usage: Boolean = true) = RamAccess({ rep }, 7000, 12000, usage, { mapOf("com.a" to "Jogo", "com.b" to "Vídeos")[it] ?: it })

    @Test fun semAcessoAoUsoExplica() {
        val r = RamSkill.answer(access(RamReport(0, 0, false, 0, emptyList()), usage = false))
        assertTrue("acesso ao uso" in r.text)
        assertEquals(1, r.actions.size)
    }

    @Test fun aprendendoDizQuantoFalta() {
        val r = RamSkill.answer(access(RamReport(8, 2, false, 6800, emptyList())))
        assertTrue(r.text, "8 de 48" in r.text && "umas 10 horas" in r.text)
        assertNull(r.card)
    }

    @Test fun nenhumSeDestacou() {
        val r = RamSkill.answer(access(RamReport(300, 75, true, 6800, emptyList())))
        assertTrue("nenhum app se destacou" in r.text && "3 dias" in r.text)
    }

    @Test fun listaOsPesadosEAvisaDoSegundoPlano() {
        val rep = RamReport(480, 120, true, 6800, listOf(RamSuspect("com.a", 1536, 140, 0, true), RamSuspect("com.b", 400, 90, 80, true), RamSuspect("com.c", 150, 20, 0, false)))
        val r = RamSkill.answer(access(rep))
        assertEquals(listOf("1. Jogo" to "+1,5 GB", "2. Vídeos · em segundo plano" to "+400 MB", "3. com.c" to "+150 MB (?)"), r.card!!.rows.take(3))
        assertTrue(r.text, "Vídeos pesa mesmo sem você abrir" in r.text)
        assertFalse("Jogo pesa mesmo" in r.text)
        assertTrue("estimativa" in r.text)
        assertEquals(Tone.BAD, r.card!!.tone)
    }

    @Test fun aPerguntaChegaNaHabilidade() {
        assertTrue(RamSkill.matches("quais apps usaram mais ram"))
        assertFalse(RamSkill.matches("como esta a ram"))
    }

    @Test fun top5EVerTodos() {
        val sure = listOf(RamSuspect("com.a", 900, 100, 0, true))
        val hints = (1..7).map { RamSuspect("com.h$it", 200 - it * 10, 30, 0, strong = false, sure = false) }
        val r = RamSkill.answer(access(RamReport(480, 120, true, 6800, sure, sure + hints)))
        val card = r.card!!
        assertEquals(8, card.rows.size)
        assertEquals(RamSkill.TOP, card.limit)
        assertEquals("1. Jogo" to "+900 MB", card.rows[0])
        assertEquals("2. com.h1" to "≈ +190 MB", card.rows[1])
        assertTrue(r.text, "pistas fracas" in r.text && "Ver todos" in r.text && "Uso típico: 6,6 GB" in r.text)
        assertEquals(Tone.NEUTRAL, card.tone)
    }

    @Test fun soPistasFracasNaoAcusaNinguem() {
        val hints = (1..3).map { RamSuspect("com.h$it", 100, 30, 25, strong = false, sure = false) }
        val r = RamSkill.answer(access(RamReport(480, 120, true, 6800, emptyList(), hints)))
        assertTrue(r.text, "Nenhum passou" in r.text && "pesa mesmo sem você abrir" !in r.text && "Ver todos" !in r.text)
        assertEquals(3, r.card!!.rows.size)
        assertEquals(Tone.NEUTRAL, r.card!!.tone)
    }
}
