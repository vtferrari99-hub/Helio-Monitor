package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.41.0: o fundo Espaço calculado ponto por ponto (céu com galáxia, estrelas, planeta e lua). */
class SpaceRenderTest {

    private fun a(p: Int) = p ushr 24
    private fun r(p: Int) = (p shr 16) and 255
    private fun g(p: Int) = (p shr 8) and 255
    private fun b(p: Int) = p and 255
    private fun top(p: Int) = maxOf(r(p), g(p), b(p))

    @Test fun ceuEPretoComAGalaxiaSemEstourar() {
        val w = 120
        val h = 213
        val sky = SpaceRender.sky(w, h)
        assertEquals(w * h, sky.size)
        // o céu é todo cheio (sem transparência)
        assertTrue(sky.all { a(it) == 255 })
        // longe da galáxia é quase preto: nada de céu azul de desenho
        assertTrue(top(sky[2 * w + 2]) < 16)
        assertTrue(top(sky[(h - 3) * w + w - 3]) < 16)
        // a maior parte do céu é escura, e a galáxia aparece sem virar um clarão branco
        assertTrue(sky.count { top(it) < 20 } > sky.size / 2)
        val peak = sky.maxOf { top(it) }
        assertTrue("pico $peak", peak in 110..215)
    }

    @Test fun estrelasSaoSempreAsMesmasEQuaseTodasFracas() {
        val one = SpaceRender.stars(0.557f)
        val two = SpaceRender.stars(0.557f)
        assertEquals(2100, one.size)
        assertTrue(one.indices.all { one[it].fx == two[it].fx && one[it].fy == two[it].fy && one[it].level == two[it].level && one[it].tint == two[it].tint })
        assertTrue(one.all { it.fx in 0f..1f && it.fy in 0f..1f && it.level in 0 until SpaceRender.LEVELS && it.tint in SpaceRender.starTints.indices })
        // céu de verdade: mais da metade no nível mais fraco, menos de 1% no mais forte
        assertTrue(one.count { it.level == 0 } > one.size / 2)
        assertTrue(one.count { it.level == SpaceRender.LEVELS - 1 } in 1..(one.size / 100))
        // quanto mais forte, mais visível e um pouco maior; nenhuma vira bola
        for (l in 1 until SpaceRender.LEVELS) {
            assertTrue(SpaceRender.starAlpha(l) > SpaceRender.starAlpha(l - 1))
            assertTrue(SpaceRender.starRadius(l) > SpaceRender.starRadius(l - 1))
        }
        assertEquals(1f, SpaceRender.starAlpha(SpaceRender.LEVELS - 1), 0.001f)
        assertTrue(SpaceRender.starRadius(SpaceRender.LEVELS - 1) < 1.5f)
    }

    @Test fun planetaTapaOPeDaTelaEAcendeNoSol() {
        val w = 140
        val h = 100
        val px = SpaceRender.planet(w, h)
        // em cima da tira não tem nada (as estrelas aparecem); no pé, o planeta é cheio e escuro (lado da noite)
        assertTrue((0 until w).all { a(px[it]) == 0 })
        assertTrue((0 until w).all { a(px[(h - 1) * w + it]) == 255 && top(px[(h - 1) * w + it]) < 30 })
        // o sol fica em cima da borda, abaixo do ponto mais alto dela e dentro da tira
        assertTrue(SpaceRender.sunY > SpaceRender.LIMB_Y && SpaceRender.sunY < 0.80f)
        val full = h / (1f - SpaceRender.PLANET_TOP)
        val sx = (w / 2f + SpaceRender.SUN_X * full).toInt()
        val sy = ((SpaceRender.sunY - SpaceRender.PLANET_TOP) * full).toInt()
        // na borda, onde o sol nasce, a atmosfera está acesa
        assertTrue(a(px[sy * w + sx]) == 255 && top(px[sy * w + sx]) > 200)
        // um pouco acima dela a luz continua, já meio transparente; bem longe do sol a borda é só um fio fraco
        assertTrue(a(px[(sy - 2) * w + sx]) in 60..254)
        val leftEdge = (0 until h).first { a(px[it * w + 2]) == 255 }
        assertTrue(top(px[leftEdge * w + 2]) < top(px[sy * w + sx]) / 2)
    }

    @Test fun luaEmFaseFina() {
        val m = 40
        val px = SpaceRender.moon(m)
        // canto de fora transparente; o meio é o lado escuro (tapa as estrelas, quase preto)
        assertEquals(0, a(px[0]))
        assertEquals(255, a(px[20 * m + 20]))
        assertTrue(top(px[20 * m + 20]) < 24)
        // a luz vem de baixo e da direita, de onde o sol nasce
        assertTrue(top(px[31 * m + 31]) > 120)
        assertTrue(top(px[9 * m + 9]) < 24)
    }

    @Test fun ruidoFicaEntreZeroEUm() {
        var x = -7.3f
        while (x < 9f) {
            val n = SpaceRender.noise(x, x * 0.37f - 2f, 5)
            val f = SpaceRender.fbm(x, 3f - x * 0.61f, 9)
            assertTrue(n in 0f..1f && f in 0f..1f)
            x += 0.173f
        }
    }
}
