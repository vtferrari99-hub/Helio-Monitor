package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.optimize.RoutineBook
import com.coffeelabs.monitor.optimize.RoutineOdd
import com.coffeelabs.monitor.optimize.RoutineSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitSkillTest {
    private val t0 = 1_800_000_000_000L
    private val q = 15 * 60_000L
    private var book = RoutineBook()
    private var on = true
    private var now = t0
    private fun access() = HabitAccess({ book }, on, { on = it }, { book = RoutineBook() }, { now })
    private fun ask(s: String) = HabitSkill.answer(s, access())
    private fun fill(days: Int) {
        for (i in 0 until days * 96) { val h = (i % 96) / 4; book = book.recorded(RoutineSample(t0 + i * q, h, false, h in 8..22, if (h in 8..22) 30.0 else 1.0, 15)) }
        now = t0 + days * RoutineBook.DAY_MS
    }

    @Test fun reconhece() {
        listOf("minha rotina", "qual e a minha rotina", "o que voce aprendeu da minha rotina", "algo fora da rotina", "tem algo fora da rotina", "o que fugiu da rotina", "parar de aprender minha rotina", "esquecer minha rotina")
            .forEach { assertTrue(it, HabitSkill.matches(it)) }
        listOf("rotina de casa", "modo casa", "corrotinas no kotlin", "tem algo suspeito", "minha rotina de treino na academia", "como esta a bateria").forEach { assertFalse(it, HabitSkill.matches(it)) }
    }

    @Test fun aprendendoDepoisMostra() {
        assertTrue("faltam 7 dias" in ask("minha rotina").text)
        fill(3)
        assertTrue("faltam 4 dias" in ask("algo fora da rotina").text)
        fill(10)
        val r = ask("minha rotina")
        assertTrue(r.text, r.text.startsWith("Isto é o que eu aprendi do seu normal.") && "nada de conteúdo" in r.text)
        assertEquals("Em uso (dias úteis)" to "8h–23h", r.card!!.rows.first())
        assertTrue("Nada fugiu" in ask("algo fora da rotina").text)
        book = book.copy(odd = listOf(RoutineOdd(now - 2 * 3600_000L, "trafego", 3, 310.0, 1.0), RoutineOdd(now - 50 * 3600_000L, "uso", 4)))
        val o = ask("tem algo fora da rotina")
        assertEquals(listOf("Internet alta, tela apagada · 3h" to "há 2 h · 310 MB", "Em uso numa hora rara · 4h" to "há 2 dias"), o.card!!.rows)
        assertEquals(Tone.BAD, o.card!!.tone)
    }

    @Test fun desligaEApagaComConfirmacao() {
        fill(10)
        assertTrue("parei de observar" in ask("parar de aprender minha rotina").text)
        assertFalse(on)
        assertTrue("observação desligada" in ask("minha rotina").text)
        ask("voltar a aprender minha rotina")
        assertTrue(on)
        val c = ask("esquecer minha rotina")
        assertTrue(book.samples() > 0)
        ask(c.actions.single().query!!)
        assertEquals(0, book.samples())
    }
}
