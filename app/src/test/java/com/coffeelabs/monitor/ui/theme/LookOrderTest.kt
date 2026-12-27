package com.coffeelabs.monitor.ui.theme

import com.coffeelabs.monitor.ui.theme.LookOrder.Cmd
import com.coffeelabs.monitor.ui.theme.LookOrder.State
import com.coffeelabs.monitor.ui.theme.ThemeLook.DAY
import com.coffeelabs.monitor.ui.theme.ThemeLook.DUSK
import com.coffeelabs.monitor.ui.theme.ThemeLook.HOLE
import com.coffeelabs.monitor.ui.theme.ThemeLook.NIGHT
import com.coffeelabs.monitor.ui.theme.ThemeLook.PHOTO
import com.coffeelabs.monitor.ui.theme.ThemeLook.RAIN
import com.coffeelabs.monitor.ui.theme.ThemeLook.SPACE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookOrderTest {

    @Test fun ordemDeSempre() {
        // sem imagem escolhida, a foto fica de fora
        val s = State(gone = setOf(PHOTO))
        var l = DAY
        val seen = mutableListOf<ThemeLook>()
        repeat(6) { seen += l; l = LookOrder.next(l, s) }
        assertEquals(listOf(DAY, DUSK, NIGHT, SPACE, RAIN, HOLE), seen)
        assertEquals(DAY, l)
        // 2.10.0: com imagem, ela é a sétima parada
        assertEquals(PHOTO, LookOrder.next(HOLE, State()))
        assertEquals(DAY, LookOrder.next(PHOTO, State()))
        // estando na foto e ela sumindo, o botão segue para o próximo
        assertEquals(DAY, LookOrder.next(PHOTO, s))
    }

    @Test fun pularEMudar() {
        var s = LookOrder.placeAfter(State(), HOLE, DAY)
        assertEquals(listOf(DAY, HOLE, DUSK, NIGHT, SPACE, RAIN, PHOTO), s.order)
        s = LookOrder.setOn(s, RAIN, false).copy(gone = setOf(PHOTO))
        assertEquals(DAY, LookOrder.next(SPACE, s))
        // estando num pulado, segue da posição dele
        assertEquals(DAY, LookOrder.next(RAIN, s))
        assertEquals(HOLE, LookOrder.next(DAY, s))
        s = LookOrder.move(s, HOLE, -1)
        assertEquals(listOf(HOLE, DAY, DUSK, NIGHT, SPACE, RAIN, PHOTO), s.order)
        assertEquals(s, LookOrder.move(s, HOLE, -1)) // já é o primeiro
    }

    @Test fun sempreDoisLigados() {
        var s = State(gone = setOf(PHOTO))
        for (l in listOf(DAY, DUSK, NIGHT, SPACE)) s = LookOrder.setOn(s, l, false)
        assertEquals(listOf(RAIN, HOLE), s.on)
        assertEquals(s, LookOrder.setOn(s, RAIN, false))
        assertEquals(HOLE, LookOrder.next(RAIN, s))
        assertEquals(RAIN, LookOrder.next(HOLE, s))
        // 2.10.0: a foto não conta para o mínimo: mesmo com ela, os dois últimos do Hélio não podem ser pulados
        val withPhoto = s.copy(gone = emptySet())
        assertEquals(listOf(RAIN, HOLE, PHOTO), withPhoto.on)
        assertEquals(withPhoto, LookOrder.setOn(withPhoto, HOLE, false))
        // a foto em si sempre pode ser pulada e voltar
        val noPhoto = LookOrder.setOn(withPhoto, PHOTO, false)
        assertEquals(listOf(RAIN, HOLE), noPhoto.on)
        assertEquals(withPhoto, LookOrder.setOn(noPhoto, PHOTO, true))
    }

    @Test fun guardarELer() {
        val s = LookOrder.setOn(LookOrder.placeAfter(State(), HOLE, DAY), RAIN, false)
        assertEquals("DAY,HOLE,DUSK,NIGHT,SPACE,-RAIN,PHOTO", LookOrder.encode(s))
        assertEquals(s, LookOrder.decode(LookOrder.encode(s)))
        // faltando, repetido e estranho
        val d = LookOrder.decode("HOLE,HOLE,xx,-DAY")
        assertEquals(listOf(HOLE, DAY, DUSK, NIGHT, SPACE, RAIN, PHOTO), d.order)
        assertEquals(setOf(DAY), d.off)
        // o guardado de antes da 2.10.0 (sem a foto) ganha a foto no fim
        assertEquals(listOf(DAY, HOLE, DUSK, NIGHT, SPACE, RAIN, PHOTO), LookOrder.decode("DAY,HOLE,DUSK,NIGHT,SPACE,-RAIN").order)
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
        assertEquals(listOf(DAY, HOLE, DUSK, NIGHT, SPACE, RAIN, PHOTO), s.order)
        assertTrue(msg, msg.startsWith("Feito: Buraco negro vem depois de Dia."))
        val (b, _) = LookOrder.apply(State(), LookOrder.BeforeMark(HOLE, NIGHT))
        assertEquals(listOf(DAY, DUSK, HOLE, NIGHT, SPACE, RAIN, PHOTO), b.order)
        val (f, _) = LookOrder.apply(State(), LookOrder.BeforeMark(HOLE, DAY))
        assertEquals(HOLE, f.order.first())
        assertEquals("Ordem: Dia → Anoitecer → Noite → Espaço → Noite chuvosa → Buraco negro.", LookOrder.describe(State(gone = setOf(PHOTO))))
        assertEquals("Ordem: Dia → Anoitecer → Noite → Espaço → Noite chuvosa → Buraco negro → Sua foto.", LookOrder.describe(State()))
        // 2.10.0: a foto pelo chat
        assertEquals(Cmd.Skip(PHOTO), LookOrder.parse("pular a foto"))
        assertEquals(Cmd.After(PHOTO, DAY), LookOrder.parse("minha foto depois do dia"))
        val none = State(gone = setOf(PHOTO))
        val (same, why) = LookOrder.apply(none, Cmd.Use(PHOTO))
        assertEquals(none, same)
        assertTrue(why, why.startsWith("Ainda não tem foto"))
        // voltar ao padrão não inventa uma foto que não existe
        assertEquals(none, LookOrder.apply(LookOrder.setOn(none, RAIN, false), Cmd.Reset).first)
    }
}
