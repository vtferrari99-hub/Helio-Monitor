package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.DayNotesLogic.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DayNotesLogicTest {

    private val day = DayNotesLogic.key(2026, 12, 7)

    @Test fun chaveDoDia() {
        assertEquals("2026-12-07", day)
        assertEquals("2027-01-31", DayNotesLogic.key(2027, 1, 31))
    }

    @Test fun anotarLimpaOTexto() {
        var m = DayNotesLogic.add(emptyMap(), day, "  Ligar   para o\tbanco\nàs 14h ", 1)
        assertEquals("Ligar para o banco às 14h", m[day]!!.single().text)
        // vazio não entra
        m = DayNotesLogic.add(m, day, "   \n ", 2)
        assertEquals(1, m[day]!!.size)
        // tamanho máximo
        val longo = DayNotesLogic.clean("a".repeat(500))
        assertEquals(DayNotesLogic.MAX_LEN, longo.length)
        // não corta emoji no meio
        val e = DayNotesLogic.clean("b".repeat(DayNotesLogic.MAX_LEN - 1) + "😀")
        assertTrue(!Character.isHighSurrogate(e.last()))
    }

    @Test fun limiteDeItens() {
        var m = emptyMap<String, List<Note>>()
        repeat(30) { m = DayNotesLogic.add(m, day, "item $it", it.toLong()) }
        assertEquals(DayNotesLogic.MAX_ITEMS, m[day]!!.size)
        // número repetido não sobrescreve
        val m2 = DayNotesLogic.add(mapOf(day to listOf(Note(5, "x"))), day, "y", 5)
        assertEquals(listOf(5L, 6L), m2[day]!!.map { it.id })
    }

    @Test fun feitoEApagar() {
        var m = DayNotesLogic.add(emptyMap(), day, "a", 1)
        m = DayNotesLogic.add(m, day, "b", 2)
        m = DayNotesLogic.add(m, day, "c", 3)
        m = DayNotesLogic.toggle(m, day, 1)
        assertEquals(listOf("b", "c", "a"), DayNotesLogic.ordered(m[day]!!).map { it.text })
        assertEquals("1 de 3 feitas", DayNotesLogic.countText(m[day]!!))
        m = DayNotesLogic.remove(m, day, 2)
        m = DayNotesLogic.remove(m, day, 3)
        m = DayNotesLogic.remove(m, day, 1)
        assertTrue(day !in m)
        assertEquals("", DayNotesLogic.countText(emptyList()))
    }

    @Test fun pontinhosDoMes() {
        var m = DayNotesLogic.add(emptyMap(), "2026-12-07", "a", 1)
        m = DayNotesLogic.add(m, "2026-12-24", "b", 2)
        m = DayNotesLogic.add(m, "2027-01-02", "c", 3)
        assertEquals(setOf(7, 24), DayNotesLogic.dots(m, 2026, 12))
        assertEquals(setOf(2), DayNotesLogic.dots(m, 2027, 1))
    }

    @Test fun limpezaDosAntigos() {
        val hoje = LocalDate.of(2026, 12, 7)
        val m = mapOf(
            "2026-09-01" to listOf(Note(1, "velho feito", true)),          // some
            "2026-09-02" to listOf(Note(2, "velho por fazer", false)),     // fica
            "2026-11-20" to listOf(Note(3, "recente feito", true)),        // fica
            "lixo" to listOf(Note(4, "x")),                                 // some
        )
        assertEquals(setOf("2026-09-02", "2026-11-20"), DayNotesLogic.prune(m, hoje).keys)
    }

    @Test fun guardarELerDeVolta() {
        var m = DayNotesLogic.add(emptyMap(), "2026-12-07", "Comprar ração", 1)
        m = DayNotesLogic.add(m, "2026-12-07", "Ligar: banco\t14h", 2)
        m = DayNotesLogic.toggle(m, "2026-12-07", 1)
        m = DayNotesLogic.add(m, "2026-12-24", "Ceia", 3)
        assertEquals(m, DayNotesLogic.decode(DayNotesLogic.encode(m)))
        // linhas quebradas são ignoradas
        assertEquals(emptyMap<String, List<Note>>(), DayNotesLogic.decode("lixo\n2026-13-40\t1\t0\tx\n2026-12-07\tx\t0\ty\n"))
        assertEquals(emptyMap<String, List<Note>>(), DayNotesLogic.decode(null))
    }
}
