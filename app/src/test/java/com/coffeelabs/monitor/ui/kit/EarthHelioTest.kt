package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class EarthHelioTest {
    private val r0 = 500f
    private val dt = 1f / 120f
    private fun cam(lat: Double, lon: Double, z: Double = 1.0) = EarthLogic.Cam(lat, lon, z)

    /** Gira a Terra a [degPerSec] por [seconds] e devolve onde a câmera ficou. */
    private fun turn(h: EarthHelio, from: EarthLogic.Cam, degPerSec: Double, seconds: Float, seen: MutableSet<EarthHelio.Mode>? = null): EarthLogic.Cam {
        var c = from
        repeat((seconds / dt).toInt()) { c = EarthLogic.tidy(c.copy(lon = c.lon + degPerSec * dt)); h.step(dt, c, null, r0); seen?.add(h.mode) }
        return c
    }

    private fun rest(h: EarthHelio, c: EarthLogic.Cam, seconds: Float, seen: MutableSet<EarthHelio.Mode>? = null) {
        repeat((seconds / dt).toInt()) { h.step(dt, c, null, r0); seen?.add(h.mode) }
    }

    @Test fun paradoElePairaEDepoisSenta() {
        val h = EarthHelio(Random(1))
        val c = cam(-12.0, -48.0)
        rest(h, c, 2f)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
        assertEquals(HelioBody.Act.GLIDE, h.actor.act)
        assertTrue("paira acima do chão", h.actor.alt > 20f)
        rest(h, c, EarthHelio.SIT_AFTER + 2f)
        assertEquals(EarthHelio.Mode.SIT, h.mode)
        assertEquals(HelioBody.Act.SIT, h.actor.act)
        assertEquals(0f, h.actor.alt, 1f)
    }

    @Test fun aTerraGirandoDevagarEleAndaEMaisRapidoEleCorre() {
        val h = EarthHelio(Random(2))
        var c = cam(0.0, 0.0)
        rest(h, c, 0.5f)
        c = turn(h, c, 6.0, 2f) // o giro sozinho do chat: 6 graus por segundo
        assertEquals(EarthHelio.Mode.WALK, h.mode)
        assertEquals(HelioBody.Act.WALK, h.actor.act)
        assertEquals(0f, h.actor.alt, 2f)
        c = turn(h, c, 45.0, 2f)
        assertEquals(EarthHelio.Mode.RUN, h.mode)
        assertEquals(HelioBody.Act.RUN, h.actor.act)
        rest(h, c, 1.5f)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
    }

    @Test fun empurraoForteEleVoaEDepoisPousa() {
        val h = EarthHelio(Random(3))
        var c = cam(0.0, 0.0)
        rest(h, c, 0.5f)
        c = turn(h, c, 300.0, 1.2f)
        assertEquals(EarthHelio.Mode.FLY, h.mode)
        assertEquals(HelioBody.Act.DASH, h.actor.act)
        assertTrue(h.actor.alt > 60f)
        assertTrue("rastro de faíscas", h.sparks.dots.isNotEmpty())
        rest(h, c, 3f)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
    }

    @Test fun olhaParaOndeVai() {
        val h = EarthHelio(Random(4))
        var c = cam(0.0, 0.0)
        rest(h, c, 0.3f)
        c = turn(h, c, -20.0, 1.5f) // a câmera indo para oeste: ele anda para a esquerda
        assertEquals(-1f, h.actor.face, 0f)
        c = turn(h, c, 20.0, 1.5f)
        assertEquals(1f, h.actor.face, 0f)
        // subindo para o norte ele não fica virando de lado
        val before = h.actor.face
        repeat(180) { c = EarthLogic.tidy(c.copy(lat = c.lat + 15.0 * dt)); h.step(dt, c, null, r0) }
        assertEquals(before, h.actor.face, 0f)
    }

    @Test fun viagemLongaVaiVoandoEComemoraNaChegada() {
        val h = EarthHelio(Random(5))
        val from = cam(-12.0, -48.0)
        val to = cam(36.0, 138.0, 4.2)
        rest(h, from, 1f)
        val seen = HashSet<EarthHelio.Mode>()
        val acts = HashSet<HelioBody.Act>()
        val n = (1.9f / dt).toInt()
        for (i in 1..n) { h.step(dt, EarthLogic.fly(from, to, i / n.toDouble()), to, r0); seen += h.mode; acts += h.actor.act }
        assertTrue(EarthHelio.Mode.FLY in seen)
        assertTrue(HelioBody.Act.DASH in acts)
        assertEquals("voa a viagem inteira", EarthHelio.Mode.FLY, h.mode)
        repeat((4f / dt).toInt()) { h.step(dt, to, null, r0); seen += h.mode; acts += h.actor.act }
        assertTrue(EarthHelio.Mode.PARTY in seen)
        assertTrue("viagem longa: dois pulos", HelioBody.Act.JOY in acts)
        assertEquals(EarthHelio.Mode.HOVER, h.mode)
        assertEquals(1f, h.actor.face, 0f)
    }

    @Test fun viagemMediaTemUmPuloSoECurtaNaoTemFesta() {
        val h = EarthHelio(Random(6))
        val from = cam(-12.0, -48.0)
        val mid = cam(-23.5, -46.6) // uns 12 graus
        val acts = HashSet<HelioBody.Act>()
        rest(h, from, 1f)
        val n = (1.9f / dt).toInt()
        for (i in 1..n) h.step(dt, EarthLogic.fly(from, mid, i / n.toDouble()), mid, r0)
        repeat((3f / dt).toInt()) { h.step(dt, mid, null, r0); acts += h.actor.act }
        assertTrue(HelioBody.Act.HOP in acts)
        assertTrue(HelioBody.Act.JOY !in acts)

        val near = cam(-23.0, -46.0) // menos de 1 grau: só chega mais perto
        val seen = HashSet<EarthHelio.Mode>()
        val m = (0.8f / dt).toInt()
        for (i in 1..m) { h.step(dt, EarthLogic.fly(mid, near, i / m.toDouble()), near, r0); seen += h.mode }
        repeat((3f / dt).toInt()) { h.step(dt, near, null, r0); seen += h.mode }
        assertTrue(EarthHelio.Mode.PARTY !in seen)
        assertTrue(EarthHelio.Mode.FLY !in seen)
    }

    @Test fun soZoomNaoFazEleAndar() {
        val h = EarthHelio(Random(7))
        val c = cam(10.0, 20.0)
        rest(h, c, 1f)
        val seen = HashSet<EarthHelio.Mode>()
        val to = c.copy(z = 6.0)
        val n = (0.7f / dt).toInt()
        for (i in 1..n) { h.step(dt, EarthLogic.fly(c, to, i / n.toDouble()), to, r0); seen += h.mode }
        rest(h, to, 1f, seen)
        assertEquals(setOf(EarthHelio.Mode.HOVER), seen)
        // de perto ele fica menor na tela do que com a Terra inteira
        val far = EarthHelio(Random(8)).also { rest(it, c, 0.2f) }
        assertTrue(h.s < far.s)
    }

    @Test fun sentadoEleLevantaQuandoATerraMexe() {
        val h = EarthHelio(Random(9))
        var c = cam(0.0, 0.0)
        rest(h, c, EarthHelio.SIT_AFTER + 2f)
        assertEquals(EarthHelio.Mode.SIT, h.mode)
        val seen = LinkedHashSet<EarthHelio.Mode>()
        c = turn(h, c, 8.0, 1.5f, seen)
        assertTrue(EarthHelio.Mode.RISE in seen)
        assertEquals(EarthHelio.Mode.WALK, h.mode)
    }

    @Test fun oTamanhoAcompanhaATelaETemTeto() {
        val small = EarthHelio(Random(10))
        val big = EarthHelio(Random(11))
        val huge = EarthHelio(Random(12))
        val c = cam(0.0, 0.0)
        small.step(dt, c, null, 183f); big.step(dt, c, null, 500f); huge.step(dt, c, null, 5000f)
        assertEquals(0.30f, small.s, 0.001f)
        assertEquals(0.30f * 500f / 183f, big.s, 0.001f)
        assertEquals(EarthHelio.MAX_S, huge.s, 0.001f)
        // sem a Terra na tela (raio zero) ele não faz nada
        val none = EarthHelio(Random(13))
        none.step(dt, c, null, 0f)
        assertEquals(EarthHelio.Mode.HOVER, none.mode)
    }

    @Test fun anguloEntreDoisLugares() {
        assertEquals(0.0, EarthHelio.angle(cam(10.0, 20.0), cam(10.0, 20.0)), 1e-9)
        assertEquals(90.0, EarthHelio.angle(cam(0.0, 0.0), cam(0.0, 90.0)), 1e-6)
        assertEquals(180.0, EarthHelio.angle(cam(0.0, 0.0), cam(0.0, 180.0)), 1e-6)
        // cruzando a linha de data: 170 leste a 170 oeste são 20 graus
        assertEquals(20.0, EarthHelio.angle(cam(0.0, 170.0), cam(0.0, -170.0)), 1e-6)
    }
}
