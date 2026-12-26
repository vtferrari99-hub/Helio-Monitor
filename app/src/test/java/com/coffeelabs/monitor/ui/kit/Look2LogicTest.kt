package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Look2LogicTest {
    @Test fun ceuDeCadaVisual() {
        assertEquals(Look2Logic.Sky.DAY, Look2Logic.sky(night = false, dusk = false, space = true, rain = false, hole = false))
        assertEquals(Look2Logic.Sky.DUSK, Look2Logic.sky(true, true, false, false, false))
        assertEquals(Look2Logic.Sky.NIGHT, Look2Logic.sky(true, false, false, false, false))
        assertEquals(Look2Logic.Sky.SPACE, Look2Logic.sky(true, false, true, false, false))
        assertEquals(Look2Logic.Sky.RAIN, Look2Logic.sky(true, false, false, true, false))
        assertNull(Look2Logic.sky(true, false, false, false, true))
    }

    @Test fun relogioDaEsfera() {
        assertEquals(1.016f, Look2Logic.tick(1f, 16_000_000L, 1f), 0.0005f)
        // em alerta (ritmo 0,25) anda 4x mais
        assertEquals(1.064f, Look2Logic.tick(1f, 16_000_000L, 0.25f), 0.0005f)
        // app parado por um minuto: não pula
        assertTrue(Look2Logic.tick(1f, 60_000_000_000L, 1f) < 1.2f)
        assertTrue(Look2Logic.tick(3599.99f, 50_000_000L, 1f) < 1f)
    }

    @Test fun quadrosPorSegundo() {
        assertTrue(Look2Logic.fast(120, 4f, 4, saving = false))
        assertFalse(Look2Logic.fast(120, 6f, 4, saving = false))
        assertFalse(Look2Logic.fast(120, 4f, 1, saving = false))
        assertFalse(Look2Logic.fast(120, 4f, 4, saving = true))
        assertFalse(Look2Logic.fast(60, 1f, 4, saving = false))
        assertEquals(120, Look2Logic.fps(120, fast = true, saving = false))
        assertEquals(60, Look2Logic.fps(120, fast = false, saving = false))
        assertEquals(30, Look2Logic.fps(120, fast = true, saving = true))
        assertTrue(Look2Logic.due(8_333_333L, 120))
        assertFalse(Look2Logic.due(8_333_333L, 60))
    }

    @Test fun molaQuePassaDoPontoNaoQuebraORecorte() {
        assertEquals(10f, Look2Logic.grow(10f, 0f, -0.3f))
        assertEquals(0f, Look2Logic.grow(10f, 0f, 1.2f))
        assertEquals(0f, Look2Logic.grow(10f, 0f, Float.NaN))
    }

    @Test fun soltarAFolha() {
        assertTrue(Look2Logic.letGo(0.5f, 0f))
        assertFalse(Look2Logic.letGo(0.9f, 0f))
        assertTrue(Look2Logic.letGo(0.95f, 2f))
        // puxou longe, mas jogou de volta para cima: fica aberta
        assertFalse(Look2Logic.letGo(0.5f, -2f))
    }

    @Test fun abertura() {
        assertEquals(0f, Look2Logic.introHole(0f))
        assertEquals(1f, Look2Logic.introHole(1f))
        assertEquals(0f, Look2Logic.introSpark(0f))
        assertEquals(1f, Look2Logic.introSpark(0.22f), 0.01f)
        assertEquals(0f, Look2Logic.introSpark(0.6f))
    }

    @Test fun umProgramaPorCeu() {
        Look2Logic.Sky.values().forEach { k ->
            val src = SkyShaders.source(k)
            assertEquals("um main só em $k", 1, Regex("half4 main\\(").findAll(src).count())
            assertEquals("chaves em $k", src.count { it == '{' }, src.count { it == '}' })
            assertFalse("GLSL que o Android não lê em $k", Regex("\\b(vec[234]|mat2|gl_FragColor|precision)\\b").containsMatchIn(src))
        }
    }

    @Test fun parametrosNaoViramOMesmoNome() {
        // o Android põe um "u" na frente de cada parâmetro que não começa com "u": "D" e "uD" viravam o mesmo nome
        (Look2Logic.Sky.values().map { SkyShaders.source(it) } + OrbShader.SRC).forEach { src ->
            val names = Regex("uniform \\w+ (\\w+);").findAll(src).map { it.groupValues[1] }.toList()
            assertTrue(names.isNotEmpty())
            assertEquals(names.size, names.map { it.removePrefix("u") }.toSet().size)
        }
    }
}
