package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class EarthHelioTest {
    private val dt = 1f / 120f
    // o Fold aberto, mais ou menos: área de 1590 x 1600 px, corpo de 222 px
    private val field = EarthHelio.Field(1590f, 1600f, 222f, 36f, 10f, 458f)
    private fun cam(lat: Double, lon: Double, z: Double = 1.0) = EarthLogic.Cam(lat, lon, z)
    private val home = cam(-12.0, -48.0)

    private fun rest(h: EarthHelio, seconds: Float, c: EarthLogic.Cam = home, seen: MutableSet<EarthHelio.Mode>? = null, f: EarthHelio.Field = field) {
        repeat((seconds / dt).toInt()) { h.step(dt, c, null, f); seen?.add(h.mode) }
    }

    @Test fun comecaDeProntidaoNoCantoDeCimaADireitaOlhandoParaDentro() {
        val h = EarthHelio(Random(1))
        rest(h, 1.5f)
        assertEquals(EarthHelio.Corner.TOP_RIGHT, h.corner)
        val (x, y) = EarthHelio.spot(EarthHelio.Corner.TOP_RIGHT, field)
        assertEquals(x, h.x, 0.5f); assertEquals(y, h.y, 0.5f)
        assertTrue("fica do lado direito", h.x > field.w * 0.8f)
        assertTrue("fica em cima", h.y < field.h * 0.3f)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
        assertEquals(HelioBody.Act.GLIDE, h.actor.act)
        assertTrue("paira", h.actor.alt > field.body * 0.1f)
        assertEquals(-1f, h.actor.face, 0f)
        // a cabeça não sai por cima da área
        assertTrue(h.y - h.actor.alt - field.body >= 0f)
    }

    @Test fun osQuatroCantosFicamDentroDaAreaEForaDoTituloEDosBotoes() {
        for (c in EarthHelio.Corner.entries) {
            val (x, y) = EarthHelio.spot(c, field)
            val half = field.body * 0.46f
            assertTrue("$c x", x - half >= field.margin - 0.01f && x + half <= field.w - field.margin + 0.01f)
            assertTrue("$c em cima", y - field.body * (1 + EarthHelio.HOVER) >= field.top)
            assertTrue("$c embaixo", y <= field.h - field.bottom + 0.01f)
            assertEquals(c.right, x > field.w / 2)
            assertEquals(c.top, y < field.h / 2)
        }
        // área baixa demais (teclado aberto): os de baixo não passam por cima dos de cima
        val low = EarthHelio.Field(1000f, 300f, 200f, 30f, 10f, 400f)
        assertEquals(EarthHelio.spot(EarthHelio.Corner.TOP_LEFT, low).second, EarthHelio.spot(EarthHelio.Corner.BOTTOM_LEFT, low).second, 0f)
    }

    @Test fun umToqueLevaAoCantoSeguinteVoandoEElePousaComUmPulo() {
        val h = EarthHelio(Random(2))
        rest(h, 1f)
        assertTrue(h.tap())
        assertEquals(EarthHelio.Corner.TOP_LEFT, h.corner)
        assertEquals(EarthHelio.Mode.MOVE, h.mode)
        // um segundo toque no meio do voo não faz nada
        h.step(dt, home, null, field)
        assertFalse(h.tap())
        val acts = HashSet<HelioBody.Act>()
        val seen = HashSet<EarthHelio.Mode>()
        var minY = Float.MAX_VALUE; var maxY = 0f; var minX = Float.MAX_VALUE; var maxX = 0f; var trail = 0
        repeat((2.5f / dt).toInt()) {
            h.step(dt, home, null, field); acts += h.actor.act; seen += h.mode
            if (h.mode == EarthHelio.Mode.MOVE) { minY = minOf(minY, h.y); maxY = maxOf(maxY, h.y); minX = minOf(minX, h.x); maxX = maxOf(maxX, h.x); trail = maxOf(trail, h.sparks.dots.size) }
        }
        assertTrue(HelioBody.Act.DASH in acts)
        assertTrue(HelioBody.Act.HOP in acts)
        assertTrue(EarthHelio.Mode.PARTY in seen)
        assertTrue("rastro", trail > 5)
        // de cima à direita para cima à esquerda a curva desce: ele não sai pelo alto da tela
        assertTrue(minY >= EarthHelio.spot(EarthHelio.Corner.TOP_LEFT, field).second - field.body * (1 + EarthHelio.HOVER) + field.top - 1f)
        assertTrue("faz a curva", maxY > EarthHelio.spot(EarthHelio.Corner.TOP_LEFT, field).second + field.body * 0.3f)
        assertTrue(minX >= 0f && maxX <= field.w)
        // chegou, sossegou e olha para dentro
        val (x, y) = EarthHelio.spot(EarthHelio.Corner.TOP_LEFT, field)
        assertEquals(x, h.x, 1f); assertEquals(y, h.y, 1f)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
        assertEquals(1f, h.actor.face, 0f)
        assertEquals(0f, h.actor.rot, 0.02f)
    }

    @Test fun osToquesDaoAVoltaPelosQuatroCantos() {
        val h = EarthHelio(Random(3))
        rest(h, 0.5f)
        val order = ArrayList<EarthHelio.Corner>()
        repeat(4) { assertTrue(h.tap()); order += h.corner; rest(h, 2.5f); assertEquals(EarthHelio.Mode.HOVER, h.mode) }
        assertEquals(listOf(EarthHelio.Corner.TOP_LEFT, EarthHelio.Corner.BOTTOM_LEFT, EarthHelio.Corner.BOTTOM_RIGHT, EarthHelio.Corner.TOP_RIGHT), order)
        // na descida pela esquerda ele não sai pela borda
        val g = EarthHelio(Random(4)); rest(g, 0.5f); g.tap(); rest(g, 2.5f); g.tap()
        var minX = Float.MAX_VALUE
        repeat((1.2f / dt).toInt()) { g.step(dt, home, null, field); minX = minOf(minX, g.x) }
        assertTrue(minX >= field.margin)
    }

    @Test fun oCantoGuardadoVoltaSemVooENumeroEstranhoViraOPadrao() {
        assertEquals(EarthHelio.Corner.BOTTOM_LEFT, EarthHelio.Corner.of(2))
        assertEquals(EarthHelio.Corner.TOP_RIGHT, EarthHelio.Corner.of(-1))
        assertEquals(EarthHelio.Corner.TOP_RIGHT, EarthHelio.Corner.of(9))
        val h = EarthHelio(Random(5))
        h.put(EarthHelio.Corner.BOTTOM_LEFT)
        h.step(dt, home, null, field)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
        val (x, y) = EarthHelio.spot(EarthHelio.Corner.BOTTOM_LEFT, field)
        assertEquals(x, h.x, 0.01f); assertEquals(y, h.y, 0.01f)
        // sair e voltar ao chat não muda o canto
        h.reset(); h.step(dt, home, null, field)
        assertEquals(EarthHelio.Corner.BOTTOM_LEFT, h.corner)
    }

    @Test fun oToqueSoValeEmCimaDele() {
        val h = EarthHelio(Random(6))
        assertFalse("antes de aparecer não há onde tocar", h.hit(0f, 0f))
        assertFalse(h.tap())
        rest(h, 1f)
        assertTrue(h.hit(h.x, h.y - h.actor.alt - field.body * 0.5f))
        assertFalse(h.hit(field.w / 2, field.h / 2))
        assertFalse(h.hit(h.x - field.body, h.y - field.body * 0.5f))
    }

    @Test fun paradoHaUmTempoEleSentaEOToqueFazLevantarEIr() {
        val h = EarthHelio(Random(7))
        rest(h, EarthHelio.SIT_AFTER + 2f)
        assertEquals(EarthHelio.Mode.SIT, h.mode)
        assertEquals(HelioBody.Act.SIT, h.actor.act)
        assertEquals(0f, h.actor.alt, 1f)
        assertTrue(h.calm)
        assertTrue(h.tap())
        rest(h, 2.5f)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
        assertEquals(EarthHelio.Corner.TOP_LEFT, h.corner)
    }

    @Test fun girarATerraNaoTiraEleDoCanto() {
        val h = EarthHelio(Random(8))
        rest(h, 1f)
        val seen = HashSet<EarthHelio.Mode>()
        var c = home
        repeat((2f / dt).toInt()) { c = EarthLogic.tidy(c.copy(lon = c.lon + 60.0 * dt)); h.step(dt, c, null, field); seen += h.mode }
        assertEquals(setOf(EarthHelio.Mode.HOVER), seen)
        val (x, y) = EarthHelio.spot(EarthHelio.Corner.TOP_RIGHT, field)
        assertEquals(x, h.x, 0.5f); assertEquals(y, h.y, 0.5f)
    }

    @Test fun viagemLongaDaTerraEleVoaNoLugarEComemoraNaChegada() {
        val h = EarthHelio(Random(9))
        val to = cam(36.0, 138.0, 4.2)
        rest(h, 1f)
        val seen = HashSet<EarthHelio.Mode>(); val acts = HashSet<HelioBody.Act>()
        val n = (1.9f / dt).toInt()
        for (i in 1..n) { h.step(dt, EarthLogic.fly(home, to, i / n.toDouble()), to, field); seen += h.mode; acts += h.actor.act }
        assertTrue(EarthHelio.Mode.FLY in seen)
        assertTrue(HelioBody.Act.DASH in acts)
        assertTrue("rastro", h.sparks.dots.isNotEmpty())
        val (x, y) = EarthHelio.spot(EarthHelio.Corner.TOP_RIGHT, field)
        assertEquals("não sai do canto", x, h.x, 0.5f); assertEquals(y, h.y, 0.5f)
        repeat((4f / dt).toInt()) { h.step(dt, to, null, field); seen += h.mode; acts += h.actor.act }
        assertTrue(EarthHelio.Mode.PARTY in seen)
        assertTrue("viagem longa: dois pulos", HelioBody.Act.JOY in acts)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
        assertEquals(-1f, h.actor.face, 0f)
    }

    @Test fun viagemCurtaNaoTemFestaESoZoomTambemNao() {
        val h = EarthHelio(Random(10))
        rest(h, 1f)
        val near = cam(-12.5, -47.5)
        val seen = HashSet<EarthHelio.Mode>()
        val n = (0.8f / dt).toInt()
        for (i in 1..n) { h.step(dt, EarthLogic.fly(home, near, i / n.toDouble()), near, field); seen += h.mode }
        val zoom = near.copy(z = 6.0)
        for (i in 1..n) { h.step(dt, EarthLogic.fly(near, zoom, i / n.toDouble()), zoom, field); seen += h.mode }
        rest(h, 2f, zoom, seen)
        assertEquals(setOf(EarthHelio.Mode.HOVER), seen)
    }

    @Test fun acompanhaAAreaQuandoElaMudaETamanhoTemLimites() {
        val h = EarthHelio(Random(11))
        h.put(EarthHelio.Corner.BOTTOM_RIGHT)
        rest(h, 0.5f)
        // o teclado abriu: a área ficou mais baixa e ele sobe junto
        val small = EarthHelio.Field(1590f, 900f, 222f, 36f, 10f, 458f)
        rest(h, 1.5f, f = small)
        val (x, y) = EarthHelio.spot(EarthHelio.Corner.BOTTOM_RIGHT, small)
        assertEquals(x, h.x, 1f); assertEquals(y, h.y, 1f)
        assertEquals(200f, EarthHelio.body(1000f, 3000f, 200f, 300f), 0f)
        assertEquals(280f, EarthHelio.body(2000f, 3000f, 100f, 400f), 0.01f)
        assertEquals(300f, EarthHelio.body(4000f, 3000f, 100f, 300f), 0f)
        // sem área (ainda não mediu), ele não faz nada
        val none = EarthHelio(Random(12))
        none.step(dt, home, null, EarthHelio.Field(0f, 0f, 0f, 0f, 0f, 0f))
        assertFalse(none.tap())
    }

    @Test fun anguloEntreDoisLugares() {
        assertEquals(0.0, EarthHelio.angle(cam(10.0, 20.0), cam(10.0, 20.0)), 1e-9)
        assertEquals(90.0, EarthHelio.angle(cam(0.0, 0.0), cam(0.0, 90.0)), 1e-6)
        assertEquals(20.0, EarthHelio.angle(cam(0.0, 170.0), cam(0.0, -170.0)), 1e-6)
    }
}
