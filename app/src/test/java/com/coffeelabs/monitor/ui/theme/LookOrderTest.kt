package com.coffeelabs.monitor.ui.theme

import com.coffeelabs.monitor.ui.theme.LookOrder.Cmd
import com.coffeelabs.monitor.ui.theme.LookOrder.State
import com.coffeelabs.monitor.ui.theme.ThemeLook.DAY
import com.coffeelabs.monitor.ui.theme.ThemeLook.DUSK
import com.coffeelabs.monitor.ui.theme.ThemeLook.HOLE
import com.coffeelabs.monitor.ui.theme.ThemeLook.NIGHT
import com.coffeelabs.monitor.ui.theme.ThemeLook.RAIN
import com.coffeelabs.monitor.ui.theme.ThemeLook.SPACE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookOrderTest {

    @Test fun ordemDeSempre() {
        val s = State()
        var l = DAY
        val seen = mutableListOf<ThemeLook>()
        repeat(6) { seen += l; l = LookOrder.next(l, s) }
        assertEquals(listOf(DAY, DUSK, NIGHT, SPACE, RAIN, HOLE), seen)
        assertEquals(DAY, l)
    }

    @Test fun pularEMudar() {
        var s = LookOrder.placeAfter(State(), HOLE, DAY)
        assertEquals(listOf(DAY, HOLE, DUSK, NIGHT, SPACE, RAIN), s.order)
        s = LookOrder.setOn(s, RAIN, false)
        assertEquals(DAY, LookOrder.next(SPACE, s))
        // estando num pulado, segue da posição dele
        assertEquals(DAY, LookOrder.next(RAIN, s))
        assertEquals(HOLE, LookOrder.next(DAY, s))
        s = LookOrder.move(s, HOLE, -1)
        assertEquals(listOf(HOLE, DAY, DUSK, NIGHT, SPACE, RAIN), s.order)
        assertEquals(s, LookOrder.move(s, HOLE, -1)) // já é o primeiro
    }

    @Test fun sempreDoisLigados() {
        var s = State()
        for (l in listOf(DAY, DUSK, NIGHT, SPACE)) s = LookOrder.setOn(s, l, false)
        assertEquals(listOf(RAIN, HOLE), s.on)
        assertEquals(s, LookOrder.setOn(s, RAIN, false))
        assertEquals(HOLE, LookOrder.next(RAIN, s))
        assertEquals(RAIN, LookOrder.next(HOLE, s))
    }

    @Test fun guardarELer() {
        val s = LookOrder.setOn(LookOrder.placeAfter(State(), HOLE, DAY), RAIN, false)
        assertEquals("DAY,HOLE,DUSK,NIGHT,SPACE,-RAIN", LookOrder.encode(s))
        assertEquals(s, LookOrder.decode(LookOrder.encode(s)))
        // faltando, repetido e estranho
        val d = LookOrder.decode("HOLE,HOLE,xx,-DAY")
        assertEquals(listOf(HOLE, DAY, DUSK, NIGHT, SPACE, RAIN), d.order)
        assertEquals(setOf(DAY), d.off)
        assertEquals(State(), LookOrder.decode(null))
        // guardado com menos de dois ligados volta tudo ligado
        assertTrue(LookOrder.decode("-DAY,-DUSK,-NIGHT,-SPACE,-RAIN,HOLE").off.isEmpty())
    }

    @Test fun frasesDoChat() {
        assertEquals(Cmd.After(HOLE, DAY), LookOrder.parse("buraco negro depois do dia"))
        assertEquals(Cmd.After(RAIN, SPACE), LookOrder.parse("colocar a noite chuvosa depois do espaco"))
        assertEquals(Cmd.Skip(RAIN), LookOrder.parse("pular a chuva"))
        assertEquals(Cmd.Use(RAIN), LookOrder.parse("usar a chuva de novo"))
        assertEquals(Cmd.First(SPACE), LookOrder.parse("espaco primeiro"))
        assertEquals(Cmd.Reset, LookOrder.parse("voltar ao padrao"))
        assertEquals(Cmd.Show, LookOrder.parse("qual a ordem?"))
        assertEquals(LookOrder.BeforeMark(HOLE, NIGHT), LookOrder.parse("buraco antes da noite"))
        assertEquals(null, LookOrder.parse("bom dia helio"))
        // aplicar
        val (s, msg) = LookOrder.apply(State(), Cmd.After(HOLE, DAY))
        assertEquals(listOf(DAY, HOLE, DUSK, NIGHT, SPACE, RAIN), s.order)
        assertTrue(msg, msg.startsWith("Feito: Buraco negro vem depois de Dia."))
        val (b, _) = LookOrder.apply(State(), LookOrder.BeforeMark(HOLE, NIGHT))
        assertEquals(listOf(DAY, DUSK, HOLE, NIGHT, SPACE, RAIN), b.order)
        val (f, _) = LookOrder.apply(State(), LookOrder.BeforeMark(HOLE, DAY))
        assertEquals(HOLE, f.order.first())
        assertEquals("Ordem: Dia → Anoitecer → Noite → Espaço → Noite chuvosa → Buraco negro.", LookOrder.describe(State()))
    }
}
