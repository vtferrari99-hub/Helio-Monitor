package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class HelioBodyTest {
    private fun sum(p: HelioBody.Pose) = p.parts.sumOf { it.w.toDouble() }.toFloat()

    @Test fun todaPoseUsaQuadrosQueExistemEOsPesosSomamUm() {
        for (act in HelioBody.Act.entries) {
            var t = 0f
            while (t < 6f) {
                val p = HelioBody.poseOf(act, t)
                assertTrue("$act em $t: sem quadro", p.parts.isNotEmpty())
                for (x in p.parts) {
                    assertTrue("$act em $t: quadro ${x.frame}", x.frame in 0 until HelioBody.FRAMES)
                    assertTrue("$act em $t: peso ${x.w}", x.w >= 0f && x.w <= 1.0001f)
                }
                assertEquals("$act em $t", 1f, sum(p), 0.001f)
                t += 0.013f
            }
        }
    }

    @Test fun cadaAcaoFicaNaSuaSequencia() {
        fun frames(a: HelioBody.Act): Set<Int> { val out = HashSet<Int>(); var t = 0f; while (t < 5f) { HelioBody.poseOf(a, t).parts.filter { it.w > 0.01f }.forEach { out += it.frame }; t += 0.01f }; return out }
        assertTrue(frames(HelioBody.Act.WALK).all { it in 0..23 })
        assertEquals(24, frames(HelioBody.Act.WALK).size)
        assertTrue(frames(HelioBody.Act.RUN).all { it in 24..47 })
        assertEquals(24, frames(HelioBody.Act.RUN).size)
        assertTrue(frames(HelioBody.Act.TAKEOFF).all { it == 48 })
        assertTrue(frames(HelioBody.Act.DASH).all { it in 48..54 })
        assertTrue(frames(HelioBody.Act.GLIDE).all { it in 54..68 })
        assertTrue(frames(HelioBody.Act.SIT).all { it in 69..81 })
        assertTrue(frames(HelioBody.Act.STAND).all { it in 69..81 })
        assertTrue(frames(HelioBody.Act.JOY).all { it in 82..94 })
        assertTrue(frames(HelioBody.Act.HOP).all { it in 82..94 })
    }

    @Test fun oCicloDeAndarFechaSemPulo() {
        // o fim do ciclo emenda no começo: os dois lados da emenda usam quadros vizinhos
        val a = HelioBody.poseOf(HelioBody.Act.WALK, 0.92f - 0.001f).parts.maxBy { it.w }.frame
        val b = HelioBody.poseOf(HelioBody.Act.WALK, 0.92f + 0.001f).parts.maxBy { it.w }.frame
        assertTrue("$a e $b", (a == 23 && b == 0) || a == b)
    }

    @Test fun sentaELevantaChegamAoFim() {
        assertEquals(81, HelioBody.poseOf(HelioBody.Act.SIT, 2f).parts.maxBy { it.w }.frame)
        assertEquals(69, HelioBody.poseOf(HelioBody.Act.STAND, 1f).parts.maxBy { it.w }.frame)
        assertEquals(69, HelioBody.poseOf(HelioBody.Act.SIT, 0f).parts.maxBy { it.w }.frame)
    }

    @Test fun comemorarPulaDuasVezesEOPuloSimplesUma() {
        fun jumps(a: HelioBody.Act): Int { var n = 0; var up = false; var t = 0f; while (t < 3f) { val h = HelioBody.poseOf(a, t).alt > 20f; if (h && !up) n++; up = h; t += 0.01f }; return n }
        assertEquals(2, jumps(HelioBody.Act.JOY))
        assertEquals(1, jumps(HelioBody.Act.HOP))
        // no fim ele está no chão
        assertEquals(0f, HelioBody.poseOf(HelioBody.Act.JOY, HelioBody.length(HelioBody.Act.JOY)).alt, 0.001f)
        assertEquals(0f, HelioBody.poseOf(HelioBody.Act.HOP, HelioBody.length(HelioBody.Act.HOP)).alt, 0.001f)
    }

    @Test fun cadaQuadroTemCasaNaFolhaCerta() {
        val seen = HashSet<Triple<Int, Int, Int>>()
        for (i in 0 until HelioBody.FRAMES) {
            val (sheet, col, row) = HelioBody.cell(i)
            assertEquals(if (i < 48) 0 else 1, sheet)
            assertTrue(col in 0 until HelioBody.COLS && row in 0 until 6)
            assertTrue("quadro $i repetido", seen.add(Triple(sheet, col, row)))
        }
        assertEquals(Triple(0, 0, 0), HelioBody.cell(0))
        assertEquals(Triple(0, 7, 5), HelioBody.cell(47))
        assertEquals(Triple(1, 0, 0), HelioBody.cell(48))
        assertEquals(Triple(1, 6, 5), HelioBody.cell(94))
    }

    @Test fun aCoroaFicaNaAlturaDaCabeca() {
        for (i in 0 until HelioBody.FRAMES) {
            val c = HelioBody.crown(listOf(HelioBody.Part(i, 1f)))!!
            // acima dos pés, dentro do quadro, e mais larga que alta
            assertTrue("quadro $i: y ${c.y}", c.y < -200f && c.y > -HelioBody.GY)
            assertTrue("quadro $i: x ${c.x}", abs(c.x) < 20f)
            assertTrue(c.ry > c.rx)
        }
        val mid = HelioBody.crown(listOf(HelioBody.Part(69, 0.5f), HelioBody.Part(75, 0.5f)))!!
        val a = HelioBody.crown(listOf(HelioBody.Part(69, 1f)))!!
        val b = HelioBody.crown(listOf(HelioBody.Part(75, 1f)))!!
        assertEquals((a.y + b.y) / 2, mid.y, 0.01f)
        assertNull(HelioBody.crown(emptyList()))
        assertNull(HelioBody.crown(listOf(HelioBody.Part(3, 0f))))
    }

    @Test fun aTrocaDeAcaoMisturaAsDuasEOsPesosContinuamSomandoUm() {
        val a = HelioActor()
        a.set(HelioBody.Act.WALK, 0.2f)
        a.step(0.1f)
        val p = a.pose()
        assertEquals(1f, sum(p), 0.001f)
        assertTrue(p.parts.any { it.frame in 0..23 && it.w > 0.05f })
        assertTrue(p.parts.any { it.frame in 54..68 && it.w > 0.05f })
        repeat(20) { a.step(0.016f) }
        assertTrue(a.pose().parts.all { it.frame in 0..23 })
        // pedir a mesma ação não recomeça o movimento
        val t = a.t
        a.set(HelioBody.Act.WALK)
        assertEquals(t, a.t, 0f)
    }

    @Test fun viraDeLadoSemFicarFinoDemaisEOAmassadoSossega() {
        val a = HelioActor()
        a.face = -1f
        var min = 1f
        repeat(60) { a.step(0.008f); min = minOf(min, abs(a.flip())) }
        assertTrue(min >= 0.14f)
        assertEquals(-1f, a.flip(), 0.02f)
        a.bump(1.2f)
        a.step(0.016f)
        assertTrue(a.squash < 0f)
        repeat(400) { a.step(0.008f) }
        assertEquals(0f, a.squash, 0.01f)
    }

    @Test fun osEletronsGiramMaisRapidoQuandoEleVoa() {
        val a = HelioActor()
        repeat(200) { a.step(0.016f) }
        val calm = a.orbSpeed
        a.set(HelioBody.Act.DASH)
        repeat(200) { a.step(0.016f) }
        assertTrue(a.orbSpeed > calm * 2)
        assertTrue(a.orb >= 0f && a.orb < 6.2832f)
    }

    @Test fun asFaiscasNascemAndamESomem() {
        val s = HelioSparks(Random(7))
        s.burst(0f, 0f, 18, 150f, 8f)
        assertEquals(18, s.dots.size)
        s.step(0.1f)
        assertTrue(s.dots.any { abs(it.x) > 20f })
        repeat(40) { s.step(0.05f) }
        assertTrue(s.dots.isEmpty())
        repeat(400) { s.add(0f, 0f, 1f, 1f, 1f, 1f) }
        assertEquals(HelioSparks.MAX, s.dots.size)
        assertNotNull(s.dots.first())
    }
}
