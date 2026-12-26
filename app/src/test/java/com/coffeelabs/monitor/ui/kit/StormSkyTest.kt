package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StormSkyTest {
    @Test fun intervaloFicaDentroDosLimites() {
        val rnd = Random(7)
        val calm = (1..2000).map { StormSky.nextGapMs(rnd) }
        assertTrue(calm.all { it in StormSky.GAP_MIN_MS..StormSky.GAP_MAX_MS })
        // é sorteado de verdade: muitos valores diferentes, com pausas curtas e longas
        assertTrue(calm.toSet().size > 500)
        assertTrue(calm.min() < 800 && calm.max() > 2_400)
        // em alerta acelera, mas nunca abaixo do piso (clarão rápido demais faz mal)
        val alert = (1..2000).map { StormSky.nextGapMs(rnd, 0.25f) }
        assertTrue(alert.all { it >= StormSky.GAP_FLOOR_MS })
        assertTrue(alert.average() < calm.average())
        assertEquals(StormSky.GAP_FLOOR_MS, StormSky.nextGapMs(rnd, 0f))
    }

    @Test fun raioDesceDoCeuAteOHorizonte() {
        val rnd = Random(11)
        repeat(500) {
            val b = StormSky.bolt(rnd)
            assertTrue(b.main.size in 10..14)
            assertTrue(b.main.first().second < 0f) // nasce acima da tela
            val (ex, ey) = b.main.last()
            assertTrue(ex in 0.08f..0.92f)
            assertTrue(ey in (StormSky.HORIZON - 0.03f)..(StormSky.HORIZON + 0.05f))
            // sempre desce e nunca sai da tela
            assertTrue(b.main.zipWithNext().all { (a, c) -> c.second > a.second })
            assertTrue((b.main + b.branches.flatten()).all { it.first in 0.01f..0.99f })
            assertTrue(b.branches.size <= 2)
            // cada galho sai de um ponto do raio e não passa do fim dele
            b.branches.forEach { g ->
                assertTrue(g.first() in b.main)
                assertTrue(g.size in 4..6)
                assertTrue(g.all { it.second <= ey + 0.0001f })
            }
        }
    }

    @Test fun descargaTemDeUmAQuatroRaios() {
        val rnd = Random(5)
        val helio = 0.5f to 0.3f
        val all = (1..3000).map { StormSky.strike(rnd, helio) }
        assertEquals(setOf(1, 2, 3, 4), all.map { it.size }.toSet())
        // 1.0.0: mais raios — dois juntos é o mais comum; quatro juntos é raro
        assertTrue(all.count { it.size == 2 } > all.count { it.size == 1 })
        assertTrue(all.count { it.size == 2 } > all.count { it.size == 4 } * 3)
        // só o primeiro pode cair no Hélio, e isso acontece às vezes, não sempre
        val onHelio = all.count { it.first().main.last() == helio }
        assertTrue(onHelio in 600..1400)
        assertTrue(all.all { s -> s.drop(1).none { it.main.last() == helio } })
        // sem saber onde o Hélio está, todos caem no horizonte
        assertTrue((1..200).all { StormSky.strike(rnd).all { b -> b.main.last().second > 0.4f } })
        // ritmo: mesmo no pior caso (alerta) fica bem abaixo de três clarões por segundo
        val worstMsPerStrike = StormSky.GAP_FLOOR_MS + 110 + 480
        assertTrue(2 * 1000.0 / worstMsPerStrike < 3.0)
    }

    @Test fun raioCaiNoAlvoECadaUmEDiferente() {
        val rnd = Random(3)
        val hit = StormSky.bolt(rnd, 0.5f to 0.3f)
        assertEquals(0.5f, hit.main.last().first, 0.0001f)
        assertEquals(0.3f, hit.main.last().second, 0.0001f)
        // alvo fora da área útil é trazido para dentro
        assertEquals(0.12f, StormSky.bolt(rnd, 0.5f to 0.01f).main.last().second, 0.0001f)
        assertNotEquals(StormSky.bolt(rnd), StormSky.bolt(rnd))
    }
}
