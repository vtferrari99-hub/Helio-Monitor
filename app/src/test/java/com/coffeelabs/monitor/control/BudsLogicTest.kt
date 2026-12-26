package com.coffeelabs.monitor.control

import com.coffeelabs.monitor.control.BudsLogic.Bud
import com.coffeelabs.monitor.control.BudsLogic.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsLogicTest {

    @Test fun leituras() {
        assertEquals(80, BudsLogic.level(80))
        assertEquals(-1, BudsLogic.level(-1))
        assertEquals(-1, BudsLogic.level(140))
        assertEquals(75, BudsLogic.meta("75".toByteArray()))
        assertEquals(-1, BudsLogic.meta("-1".toByteArray()))
        assertEquals(-1, BudsLogic.meta("abc".toByteArray()))
        assertEquals(-1, BudsLogic.meta(null))
        assertEquals("Fone", BudsLogic.name(null))
        assertEquals("Galaxy Buds FE", BudsLogic.name("  Galaxy\nBuds   FE "))
        assertEquals(24, BudsLogic.name("x".repeat(60)).length)
    }

    @Test fun linhasDoCartao() {
        // lados e estojo: uma linha só para o fone, com os dois lados, e o estojo à parte
        val r = BudsLogic.rows(63, false, listOf(Bud("a", "Buds", left = 80, right = 75, case = 60)))
        assertEquals(listOf("Celular", "Buds", "Estojo"), r.map { it.name })
        assertEquals(listOf(Kind.PHONE, Kind.BUD, Kind.CASE), r.map { it.kind })
        assertEquals("E 80% · D 75%", r[1].text)
        assertEquals(0.8f to 0.75f, r[1].halves)
        assertEquals(75, r[1].percent) // o lado mais fraco
        // um lado no estojo (não manda nada enquanto o outro manda)
        val e = BudsLogic.rows(63, false, listOf(Bud("a", "Buds", left = 85, right = -1)))
        assertEquals("E 85% · D estojo", e[1].text)
        assertEquals(0.85f to 0f, e[1].halves)
        assertFalse(e[1].low)
        assertEquals(2, e.size) // sem estojo informado
        // número único: o nome do fone, as duas metades iguais
        val one = BudsLogic.rows(63, false, listOf(Bud("b", "OnePlus Buds Pro 2", level = 100)))
        assertEquals(listOf("Celular", "OnePlus Buds Pro 2"), one.map { it.name })
        assertEquals("100%", one[1].text)
        assertEquals(1f to 1f, one[1].halves)
        // dois fones: o estojo leva o nome
        val two = BudsLogic.rows(-1, false, listOf(Bud("a", "Buds", left = 80, right = 75, case = 50), Bud("b", "Caixa", level = 40)))
        assertEquals(listOf("Buds", "Estojo · Buds", "Caixa"), two.map { it.name })
        // sem fone: só o celular
        assertEquals(listOf("Celular"), BudsLogic.rows(50, false, emptyList()).map { it.name })
    }

    @Test fun bateriaBaixa() {
        val r = BudsLogic.rows(9, false, listOf(Bud("a", "Buds", left = 12, right = 70, case = 10)))
        assertEquals(listOf("celular com 9%", "fone esquerdo com 12%", "estojo com 10%"), BudsLogic.lows(r))
        assertTrue(r[1].low)
        // carregando: o celular não conta como baixo
        assertTrue(BudsLogic.lows(BudsLogic.rows(9, true, emptyList())).isEmpty())
        val items = BudsLogic.items(r)
        assertEquals("🔋 Fone esquerdo com 12%. Bom guardar no estojo para carregar.", BudsLogic.warning(items.first { it.key == "a|E" }))
        assertEquals("🔋 Estojo com 10%. Bom carregar o estojo.", BudsLogic.warning(items.first { it.kind == Kind.CASE }))
        assertEquals("🔋 Celular com 9%. Bom ligar no carregador.", BudsLogic.warning(items.first { it.kind == Kind.PHONE }))
    }

    @Test fun avisaUmaVezAteRecarregar() {
        val low = BudsLogic.rows(-1, false, listOf(Bud("a", "Buds", left = 12, right = 70)))
        val (first, armed) = BudsLogic.alerts(emptySet(), low)
        assertEquals(listOf("a|E"), first.map { it.key })
        // continua baixo (ou desce mais): não avisa de novo
        val lower = BudsLogic.rows(-1, false, listOf(Bud("a", "Buds", left = 8, right = 70)))
        val (second, armed2) = BudsLogic.alerts(armed, lower)
        assertTrue(second.isEmpty())
        // o outro lado também cai: avisa só ele
        val both = BudsLogic.rows(-1, false, listOf(Bud("a", "Buds", left = 8, right = 14)))
        val (third, armed3) = BudsLogic.alerts(armed2, both)
        assertEquals(listOf("a|D"), third.map { it.key })
        // subiu um pouco (ainda até 25%): continua avisado
        val (fourth, armed4) = BudsLogic.alerts(armed3, BudsLogic.rows(-1, false, listOf(Bud("a", "Buds", left = 20, right = 20))))
        assertTrue(fourth.isEmpty())
        assertTrue("a|E" in armed4)
        // recarregou: depois, se cair de novo, avisa de novo
        val (_, armed5) = BudsLogic.alerts(armed4, BudsLogic.rows(-1, false, listOf(Bud("a", "Buds", left = 90, right = 90))))
        assertTrue(armed5.isEmpty())
        val (again, _) = BudsLogic.alerts(armed5, low)
        assertEquals(1, again.size)
        // desconectou: sai da lista
        val (_, gone) = BudsLogic.alerts(armed, emptyList())
        assertTrue(gone.isEmpty())
    }

    @Test fun cadaLadoComNome() {
        val r = BudsLogic.rows(-1, false, listOf(Bud("a", "Buds", left = 80, right = -1)))[0]
        assertEquals("80%", r.sideText(true))
        assertEquals("no estojo", r.sideText(false))
        assertFalse(r.single)
        val one = BudsLogic.rows(-1, false, listOf(Bud("b", "OnePlus Buds Pro 2", level = 60)))[0]
        assertEquals("60%", one.sideText(true))
        assertEquals("60%", one.sideText(false))
        assertTrue(one.single)
    }

    @Test fun leitorDeTela() {
        val r = BudsLogic.rows(63, false, listOf(Bud("a", "Buds", left = 12, right = 70)))
        val s = BudsLogic.spoken(r, false)
        assertTrue("Buds esquerdo 12%, direito 70%" in s)
        assertTrue(s.startsWith("Baterias. Celular 63%"))
        assertTrue("atenção: fone esquerdo com 12%" in s)
        assertTrue(s.endsWith("toque para abrir"))
        assertNull(BudsLogic.lows(BudsLogic.rows(63, false, emptyList())).firstOrNull())
    }
}
