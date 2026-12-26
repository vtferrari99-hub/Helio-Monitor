package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/** 1.58.0: as contas do sol do chat Firewall (calor tremendo, esfera girando, olhar vigiando). */
class HeatSunTest {

    @Test fun calorTremeMaisPertoDoChaoESemEmenda() {
        var top = 0f
        var low = 0f
        var t = 0f
        while (t < 1f) {
            top = maxOf(top, abs(HeatSun.shimmer(0.05f, t)))
            low = maxOf(low, abs(HeatSun.shimmer(0.95f, t)))
            // nunca entorta demais (no máximo 4% do raio)
            for (y in listOf(0f, 0.3f, 0.6f, 1f)) assertTrue(abs(HeatSun.shimmer(y, t)) <= 0.04f)
            t += 0.01f
        }
        assertTrue(low > top * 3f)
        // o laço fecha: o fim é igual ao começo
        for (y in listOf(0.1f, 0.5f, 0.9f)) assertEquals(HeatSun.shimmer(y, 0f), HeatSun.shimmer(y, 1f), 0.0005f)
    }

    @Test fun esferaMostraSoODaFrenteEApagaNaBorda() {
        // de frente, no meio: mu = 1
        val front = HeatSun.project(0f, 0f, 0f)
        assertNotNull(front)
        assertEquals(0f, front!![0], 0.0001f)
        assertEquals(1f, front[2], 0.0001f)
        // do lado de trás não aparece
        assertNull(HeatSun.project(PI.toFloat(), 0f, 0f))
        // meia volta depois, o de trás vem para a frente
        assertNotNull(HeatSun.project(PI.toFloat(), 0f, 0.5f))
        // perto da borda o ponto fica de lado (mu pequeno) e a borda escurece
        val edge = HeatSun.project(1.45f, 0f, 0f)!!
        assertTrue(edge[2] < 0.2f && edge[0] > 0.95f)
        assertTrue(HeatSun.limb(edge[2]) < HeatSun.limb(1f))
        // tudo dentro do disco
        HeatSun.granules.forEach { g ->
            val p = HeatSun.project(g[0], g[1], 0.3f) ?: return@forEach
            assertTrue(p[0] * p[0] + p[1] * p[1] <= 1.0001f)
        }
    }

    @Test fun olharVaiDeUmLadoAoOutroEFicaUmPoucoNasPontas() {
        var min = 1f
        var max = -1f
        var ends = 0
        var t = 0f
        while (t < 1f) {
            val g = HeatSun.gaze(t)
            assertTrue(g in -1f..1f)
            min = minOf(min, g); max = maxOf(max, g)
            if (abs(g) > 0.8f) ends++
            t += 0.01f
        }
        assertTrue(min < -0.99f && max > 0.99f)
        // demora nas pontas: mais tempo perto delas do que um vai e vem comum (que passa ~41% do tempo acima de 0,8)
        assertTrue(ends > 46)
        assertEquals(HeatSun.gaze(0f), HeatSun.gaze(1f), 0.01f)
    }

    @Test fun granulosSempreIguais() {
        assertEquals(96, HeatSun.granules.size)
        assertEquals(HeatSun.granules.map { it.toList() }, HeatSun.granules.map { it.toList() })
        HeatSun.granules.forEach { assertTrue(it[2] in 0.4f..1f) }
    }
}
