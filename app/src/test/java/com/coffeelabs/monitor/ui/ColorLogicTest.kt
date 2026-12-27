package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorLogicTest {
    private val white = 0xFFFFFFFF

    @Test fun nadaGuardadoEDourado() {
        assertEquals(ColorLogic.Balloon.DOURADO, ColorLogic.balloonOf(null))
        assertEquals(ColorLogic.Balloon.DOURADO, ColorLogic.balloonOf("cor-que-saiu"))
        assertEquals(ColorLogic.Balloon.MULTI, ColorLogic.balloonOf("multicor"))
        assertEquals(ColorLogic.Balloon.VIOLETA, ColorLogic.balloonOf("violeta"))
        assertEquals(ColorLogic.Bar.GRAFITE, ColorLogic.barOf(null))
        assertEquals(ColorLogic.Bar.VINHO, ColorLogic.barOf("vinho"))
    }

    @Test fun nomesGuardadosNaoSeRepetem() {
        assertEquals(ColorLogic.Balloon.values().size, ColorLogic.Balloon.values().map { it.key }.toSet().size)
        assertEquals(ColorLogic.Bar.values().size, ColorLogic.Bar.values().map { it.key }.toSet().size)
    }

    @Test fun multicorDaUmaCorPorFalaEmRoda() {
        val six = (0 until 6).map { ColorLogic.tint(ColorLogic.Balloon.MULTI, it) }
        assertEquals(6, six.toSet().size)
        assertEquals(six[0], ColorLogic.tint(ColorLogic.Balloon.MULTI, 6))
        assertEquals(six[5], ColorLogic.tint(ColorLogic.Balloon.MULTI, -1))
        // duas falas seguidas nunca saem na mesma cor
        (0 until 20).forEach { assertTrue(ColorLogic.tint(ColorLogic.Balloon.MULTI, it) != ColorLogic.tint(ColorLogic.Balloon.MULTI, it + 1)) }
    }

    @Test fun corFixaValeParaTodasAsFalas() {
        (0 until 8).forEach { assertEquals(ColorLogic.Balloon.VERDE.argb, ColorLogic.tint(ColorLogic.Balloon.VERDE, it)) }
    }

    @Test fun douradoEODouradoDeSempre() {
        assertEquals(0xFF7A5200, ColorLogic.Balloon.DOURADO.argb)
        assertEquals(ColorLogic.Balloon.DOURADO.argb, ColorLogic.tint(ColorLogic.Balloon.MULTI, 0))
        // o âmbar é vizinho do dourado: fica de fora da roda do Multicor
        assertTrue(ColorLogic.Balloon.AMBAR !in ColorLogic.cycle)
        assertEquals(0xFF0C0F16, ColorLogic.Bar.GRAFITE.bg)
    }

    @Test fun ordemContaSoAsFalasDoHelio() {
        val o = ColorLogic.order(listOf(10L to false, 11L to true, 12L to false, 13L to false, 14L to true, 15L to false))
        assertEquals(mapOf(10L to 0, 12L to 1, 13L to 2, 15L to 3), o)
        assertTrue(ColorLogic.order(emptyList()).isEmpty())
    }

    @Test fun letraBrancaLeBemEmTodosOsBaloes() {
        ColorLogic.Balloon.values().filter { it != ColorLogic.Balloon.MULTI }.forEach { assertTrue("${it.title}: ${ColorLogic.contrast(white, it.argb)}", ColorLogic.contrast(white, it.argb) >= 4.5) }
    }

    @Test fun textoDaListaLeBemEmTodasAsBarras() {
        // o nome do chat (branco) e a linha de situação (cinza-azulado) em cima de cada cor de barra
        ColorLogic.Bar.values().forEach {
            assertTrue(it.title, ColorLogic.contrast(white, it.bg) >= 7.0)
            assertTrue(it.title, ColorLogic.contrast(0xFFA9B1CC, it.bg) >= 4.5)
            assertTrue(it.title, ColorLogic.contrast(0xFF9AA2C0, it.bg) >= 4.5)
        }
    }

    @Test fun iconesDosChatsNumaCorSoEOAbertoNaOposta() {
        ColorLogic.Bar.entries.forEach { b ->
            // o desenho do ícone lê bem nas duas cores
            assertTrue(b.title, ColorLogic.contrast(ColorLogic.ICON_INK, b.icon) >= 4.5)
            assertTrue(b.title, ColorLogic.contrast(ColorLogic.PICK_INK, b.pick) >= 7.0)
            // a cor do chat aberto se destaca da cor única e do fundo da barra
            assertTrue(b.title, ColorLogic.contrast(b.pick, b.icon) >= 3.0)
            assertTrue(b.title, ColorLogic.contrast(b.pick, b.bg) >= 7.0)
            // e a cor única aparece em cima da barra
            assertTrue(b.title, ColorLogic.contrast(b.icon, b.bg) >= 1.6)
        }
    }

    @Test fun contrasteConhecido() {
        assertEquals(21.0, ColorLogic.contrast(white, 0xFF000000), 0.01)
        assertEquals(1.0, ColorLogic.contrast(white, white), 0.0001)
    }

    @Test fun frasesDasConfiguracoes() {
        assertEquals("Multicor: cada fala do Hélio sai numa cor.", ColorLogic.balloonNote(ColorLogic.Balloon.MULTI))
        assertEquals("Todas as falas do Hélio em petróleo.", ColorLogic.balloonNote(ColorLogic.Balloon.PETROLEO))
        assertEquals("Grafite: a cor de sempre.", ColorLogic.barNote(ColorLogic.Bar.GRAFITE))
        assertEquals("A barra e a lista de chats em âmbar.", ColorLogic.barNote(ColorLogic.Bar.AMBAR))
    }
}
