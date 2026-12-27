package com.coffeelabs.monitor.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.52.0: um botão só para dia, anoitecer, noite e espaço. */
class ThemeLookTest {

    @Test fun andaSempreNaMesmaOrdem() {
        assertEquals(ThemeLook.DUSK, ThemeLook.DAY.next())
        assertEquals(ThemeLook.NIGHT, ThemeLook.DUSK.next())
        assertEquals(ThemeLook.SPACE, ThemeLook.NIGHT.next())
        assertEquals(ThemeLook.RAIN, ThemeLook.SPACE.next())
        assertEquals(ThemeLook.HOLE, ThemeLook.RAIN.next())
        assertEquals(ThemeLook.DAY, ThemeLook.HOLE.next())
        // seis toques voltam ao começo, passando por todos (1.80.0: chuva depois do espaço; 1.87.0: buraco negro depois da chuva)
        var l = ThemeLook.DAY
        val seen = mutableSetOf<ThemeLook>()
        repeat(6) { seen += l; l = l.next() }
        assertEquals(ThemeLook.DAY, l)
        // 2.10.0: a foto fica fora desta volta (só entra na ordem com uma imagem escolhida) e, saindo dela, volta ao dia
        assertEquals(ThemeLook.values().toSet() - ThemeLook.PHOTO, seen)
        assertEquals(ThemeLook.DAY, ThemeLook.PHOTO.next())
    }

    @Test fun espacoEhUmaNoiteComOutroCeu() {
        assertTrue(ThemeLook.SPACE.space)
        assertEquals(ThemePhase.NIGHT, ThemeLook.SPACE.phase)
        assertTrue(ThemeLook.SPACE.phase.dark)
        assertFalse(ThemeLook.NIGHT.space)
        assertFalse(ThemeLook.DAY.space || ThemeLook.DUSK.space)
    }

    @Test fun leOQueEstavaGuardado() {
        // quem usava a noite com o espaço (padrão desde a 1.37.0) continua no espaço
        assertEquals(ThemeLook.SPACE, ThemeLook.of(ThemePhase.NIGHT, space = true))
        assertEquals(ThemeLook.NIGHT, ThemeLook.of(ThemePhase.NIGHT, space = false))
        // de dia e no anoitecer o fundo guardado não muda nada
        assertEquals(ThemeLook.DAY, ThemeLook.of(ThemePhase.DAY, space = true))
        assertEquals(ThemeLook.DUSK, ThemeLook.of(ThemePhase.DUSK, space = true))
        // 1.80.0: a noite chuvosa guardada volta como chuva (e só de noite)
        assertEquals(ThemeLook.RAIN, ThemeLook.of(ThemePhase.NIGHT, space = false, rain = true))
        assertEquals(ThemeLook.DAY, ThemeLook.of(ThemePhase.DAY, space = false, rain = true))
        assertTrue(ThemeLook.RAIN.rain && ThemeLook.RAIN.phase.dark && !ThemeLook.RAIN.space)
        // 1.87.0: o buraco negro guardado volta como buraco negro (e só de noite)
        assertEquals(ThemeLook.HOLE, ThemeLook.of(ThemePhase.NIGHT, space = false, rain = false, hole = true))
        assertEquals(ThemeLook.DUSK, ThemeLook.of(ThemePhase.DUSK, space = false, rain = false, hole = true))
        assertTrue(ThemeLook.HOLE.hole && ThemeLook.HOLE.phase.dark && !ThemeLook.HOLE.rain)
        // 2.10.0: a sua foto é um fundo de noite; de dia e no anoitecer vale o céu deles
        assertEquals(ThemeLook.PHOTO, ThemeLook.of(ThemePhase.NIGHT, space = false, rain = false, hole = false, photo = true))
        assertEquals(ThemeLook.DAY, ThemeLook.of(ThemePhase.DAY, space = false, photo = true))
        assertTrue(ThemeLook.PHOTO.photo && ThemeLook.PHOTO.phase.dark && !ThemeLook.PHOTO.hole && !ThemeLook.PHOTO.space)
        assertEquals("Sua foto", ThemeLook.DAY.goingTo(ThemeLook.PHOTO))
    }

    @Test fun botaoDizParaOndeLeva() {
        assertEquals("Anoitecer", ThemeLook.DAY.buttonLabel())
        assertEquals("Modo escuro", ThemeLook.DUSK.buttonLabel())
        assertEquals("Espaço", ThemeLook.NIGHT.buttonLabel())
        assertEquals("Noite chuvosa", ThemeLook.SPACE.buttonLabel())
        assertEquals("Buraco negro", ThemeLook.RAIN.buttonLabel())
        assertEquals("Modo claro", ThemeLook.HOLE.buttonLabel())
    }
}
