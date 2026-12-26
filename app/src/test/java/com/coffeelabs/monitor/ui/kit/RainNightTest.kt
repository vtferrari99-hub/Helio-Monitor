package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 1.80.0: a noite chuvosa. */
class RainNightTest {

    @Test fun ceuEmCamadas() {
        assertEquals(150, RainNight.stars.size)
        assertEquals(setOf(0, 1, 2), RainNight.stars.map { it.layer }.toSet())
        assertTrue(RainNight.stars.all { it.x in 0f..1f && it.y in 0f..1f })
        // as de perto são maiores que as de longe
        val far = RainNight.stars.filter { it.layer == 0 }.map { it.size }.average()
        val near = RainNight.stars.filter { it.layer == 2 }.map { it.size }.average()
        assertTrue(near > far)
        // sempre o mesmo céu (semente fixa)
        assertEquals(RainNight.stars.first(), RainNight.stars.first())
    }

    @Test fun nuvensComBuracos() {
        assertEquals(3, RainNight.clouds.size)
        RainNight.clouds.forEach { layer ->
            val xs = layer.map { it.x }.sorted()
            // há pelo menos um vão maior que 8% da largura (por onde as estrelas aparecem)
            val gaps = xs.zipWithNext { a, b -> b - a } + (1f - xs.last() + xs.first())
            assertTrue(gaps.max() > 0.08f)
        }
    }

    @Test fun chuvaEmTresProfundidades() {
        assertEquals(listOf(90, 60, 30), RainNight.streaks.map { it.size })
        // a da frente cai mais rápido, em voltas inteiras (laço sem emenda)
        assertEquals(listOf(1, 2, 3), (0..2).map { RainNight.speed(it) })
        // o vento vai e volta, sempre inclinando para o mesmo lado
        (0..100).map { RainNight.wind(it / 100f) }.forEach { assertTrue(it in 0.08f..0.24f) }
        assertEquals(RainNight.wind(0f), RainNight.wind(1f), 1e-4f)
    }

    @Test fun relampagoETrovao() {
        val r = Random(1)
        repeat(200) {
            assertTrue(RainNight.gapMs(r) in RainNight.GAP_MIN_MS..RainNight.GAP_MAX_MS)
            assertTrue(RainNight.thunderMs(r) in RainNight.THUNDER_MIN_MS..RainNight.THUNDER_MAX_MS)
        }
        // o tremor some no fim e não existe fora do trovão
        assertEquals(0f, RainNight.rumble(0f))
        assertEquals(0f, RainNight.rumble(1f))
        assertTrue(kotlin.math.abs(RainNight.rumble(0.95f)) < 0.01f)
        assertTrue(RainNight.FLASH_MAX <= 0.4f)
    }

    @Test fun daAVolta() {
        assertEquals(0.25f, RainNight.wrap(1.25f), 1e-5f)
        assertEquals(0.75f, RainNight.wrap(-0.25f), 1e-5f)
    }
}
