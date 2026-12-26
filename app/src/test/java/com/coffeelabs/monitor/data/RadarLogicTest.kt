package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class RadarLogicTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private val none = emptyMap<Int, ByteArray>()

    @Test fun servicoCurto() {
        assertEquals(0xFD5A, RadarLogic.uuid16(UUID.fromString("0000fd5a-0000-1000-8000-00805f9b34fb")))
        assertEquals(0xFEED, RadarLogic.uuid16(UUID.fromString("0000feed-0000-1000-8000-00805f9b34fb")))
        // serviço próprio de 128 bits não tem número curto
        assertNull(RadarLogic.uuid16(UUID.fromString("adab1234-6e7d-4601-bda2-bffaa68956ba")))
        assertNull(RadarLogic.uuid16(UUID.fromString("1234fd5a-0000-1000-8000-00805f9b34fb")))
    }

    @Test fun reconheceRastreadores() {
        // Apple: longe do dono (0x19) e com o dono por perto (0x02)
        assertEquals(Tracker.APPLE to false, RadarLogic.classify(mapOf(0x004C to b(0x12, 0x19, 0x10, 0, 0)), emptySet(), none))
        assertEquals(Tracker.APPLE to true, RadarLogic.classify(mapOf(0x004C to b(0x12, 0x02, 0x10, 0)), emptySet(), none))
        // iPhone, relógio ou fone da Apple anunciando outra coisa (0x10, 0x07...) não é rastreador
        assertEquals(null to null, RadarLogic.classify(mapOf(0x004C to b(0x10, 0x05, 0x01)), emptySet(), none))
        assertEquals(null to null, RadarLogic.classify(mapOf(0x004C to b(0x12)), emptySet(), none))
        // SmartTag, Tile e Chipolo pelo serviço anunciado (na lista ou nos dados)
        assertEquals(Tracker.SAMSUNG to null, RadarLogic.classify(none, setOf(0xFD5A), none))
        assertEquals(Tracker.SAMSUNG to null, RadarLogic.classify(none, emptySet(), mapOf(0xFD5A to b(1, 2))))
        assertEquals(Tracker.TILE to null, RadarLogic.classify(none, setOf(0xFEED), none))
        assertEquals(Tracker.CHIPOLO to null, RadarLogic.classify(none, setOf(0xFE33), none))
        // rede do Google: quadro 0x40; 0x41 = longe do dono. Outro quadro Eddystone (URL, 0x10) não é rastreador
        assertEquals(Tracker.GOOGLE to null, RadarLogic.classify(none, setOf(0xFEAA), mapOf(0xFEAA to b(0x40, 1, 2))))
        assertEquals(Tracker.GOOGLE to false, RadarLogic.classify(none, setOf(0xFEAA), mapOf(0xFEAA to b(0x41, 1, 2))))
        assertEquals(null to null, RadarLogic.classify(none, setOf(0xFEAA), mapOf(0xFEAA to b(0x10, 1, 2))))
        // padrão contra rastreamento: rede no 1º byte, "dono por perto" no bit do 2º
        assertEquals(Tracker.APPLE to true, RadarLogic.classify(none, emptySet(), mapOf(0xFCB2 to b(1, 1))))
        assertEquals(Tracker.GOOGLE to false, RadarLogic.classify(none, emptySet(), mapOf(0xFCB2 to b(2, 0))))
        assertEquals(Tracker.OTHER to null, RadarLogic.classify(none, emptySet(), mapOf(0xFCB2 to b(9))))
        // fone, relógio, TV: nada
        assertEquals(null to null, RadarLogic.classify(mapOf(0x0075 to b(1, 2, 3)), setOf(0x180F), none))
    }

    @Test fun suspeitoSoQuandoNaoESeuNemEstaComODono() {
        val tag = RadarHit("AA:01", null, -60, tracker = Tracker.APPLE, nearOwner = false)
        assertTrue(tag.suspect)
        assertTrue(tag.copy(nearOwner = null).suspect)
        assertFalse(tag.copy(nearOwner = true).suspect)
        assertFalse(tag.copy(mine = true).suspect)
        assertFalse(RadarHit("AA:02", "Fone", -40).suspect)
    }

    @Test fun ordemNomeEDistancia() {
        val fone = RadarHit("AA:01", "Fone JBL", -48)
        val longe = RadarHit("AA:02", null, -92, maker = "Apple")
        val tag = RadarHit("AA:03", null, -75, tracker = Tracker.SAMSUNG)
        val meu = RadarHit("AA:04", null, -50, tracker = Tracker.TILE, mine = true)
        val semNada = RadarHit("AA:05", "  ", -80)
        assertEquals(listOf("AA:03", "AA:04", "AA:01", "AA:05", "AA:02"), RadarLogic.order(listOf(fone, longe, tag, meu, semNada)).map { it.addr })
        assertEquals("Fone JBL", RadarLogic.label(fone))
        assertEquals("Aparelho Apple", RadarLogic.label(longe))
        assertEquals("Galaxy SmartTag", RadarLogic.label(tag))
        assertEquals("Aparelho sem nome", RadarLogic.label(semNada))
        assertEquals("bem perto", RadarLogic.band(-48))
        assertEquals("perto", RadarLogic.band(-70))
        assertEquals("a alguns metros", RadarLogic.band(-80))
        assertEquals("longe", RadarLogic.band(-95))
        // o Android devolve 127 quando não mediu o sinal: não vira "bem perto"
        assertNull(RadarLogic.validRssi(127)); assertNull(RadarLogic.validRssi(-127)); assertEquals(-57, RadarLogic.validRssi(-57))
        assertEquals("distância não medida", RadarLogic.band(RadarLogic.NO_RSSI))
        assertFalse(RadarLogic.close(127)); assertFalse(RadarLogic.close(RadarLogic.NO_RSSI)); assertTrue(RadarLogic.close(-60))
        assertEquals(0.97f, RadarLogic.ring(RadarLogic.NO_RSSI), 0.001f)
        assertEquals("Samsung", RadarLogic.maker(setOf(0x9999, 0x0075)))
        assertNull(RadarLogic.maker(setOf(0x9999)))
    }

    @Test fun pontosDoRadar() {
        // sinal forte perto do centro (mas fora da esfera), fraco na borda; nunca sai do radar
        assertEquals(0.30f, RadarLogic.ring(-30), 0.001f)
        assertEquals(0.97f, RadarLogic.ring(-120), 0.001f)
        assertTrue(RadarLogic.ring(-50) < RadarLogic.ring(-70) && RadarLogic.ring(-70) < RadarLogic.ring(-90))
        // mesmo aparelho, mesmo lugar (o ponto fica fixo de uma varredura para a outra)
        assertEquals(RadarLogic.seed("AA:BB:CC:DD:EE:01"), RadarLogic.seed("AA:BB:CC:DD:EE:01"), 0f)
        assertTrue(RadarLogic.seed("AA:BB:CC:DD:EE:01") in 0f..1f)
        val many = (1..30).map { RadarHit("00:00:00:00:00:%02d".format(it), null, -40 - it) } + RadarHit("FF:01", null, -99, tracker = Tracker.APPLE)
        val blips = RadarLogic.blips(many)
        assertEquals(RadarLogic.MAX_BLIPS, blips.size)
        // o rastreador entra mesmo sendo o sinal mais fraco, e vem marcado
        assertEquals(2, blips.first().level)
        assertEquals(1, blips.count { it.level == 2 })
        assertEquals(1, RadarLogic.blips(listOf(RadarHit("AA:01", null, -50, tracker = Tracker.TILE, mine = true))).single().level)
        assertTrue(RadarLogic.blips(emptyList()).isEmpty())
    }

    @Test fun pontoSempreCabeNaTela() {
        // tela de celular em pé: o radar é mais largo que a tela, então o ponto gira até caber
        val w = 1080f; val h = 2340f; val ox = 540f; val oy = 1150f
        for (s in 0 until 100) for (r in listOf(250f, 500f, 820f)) {
            val deg = RadarLogic.place(s / 100f, r, ox, oy, w, h, 48f, 140f, 300f)
            val a = Math.toRadians(deg.toDouble())
            val x = ox + r * Math.cos(a); val y = oy + r * Math.sin(a)
            assertTrue("seed=$s r=$r x=$x y=$y", x >= 47.9 && x <= w - 47.9 && y >= 139.9 && y <= h - 299.9)
        }
        // cabe de primeira: fica onde o endereço mandou
        assertEquals(90f, RadarLogic.place(0.25f, 250f, ox, oy, w, h, 48f, 140f, 300f), 0.01f)
    }

    @Test fun ecoDoFeixe() {
        assertEquals(1f, RadarLogic.echo(40f, 40f), 0.001f)
        assertEquals(0.5f, RadarLogic.echo(100f, 40f), 0.001f)
        assertEquals(0f, RadarLogic.echo(200f, 40f), 0.001f)
        // o feixe ainda não chegou no ponto: apagado
        assertEquals(0f, RadarLogic.echo(30f, 40f), 0.001f)
        // passou pela volta (350 → 10)
        assertEquals(1f - 20f / 120f, RadarLogic.echo(10f, 350f), 0.001f)
    }

    @Test fun continuaComVoce() {
        val tag = RadarHit("AA:01", null, -60, tracker = Tracker.APPLE, nearOwner = false)
        val fone = RadarHit("AA:02", "Fone", -50)
        val min = 60_000L
        var s = RadarLogic.merge(emptyList(), listOf(tag, fone), 0)
        // só o rastreador é guardado; o fone não
        assertEquals(listOf("AA:01"), s.map { it.addr })
        assertTrue(RadarLogic.following(s, listOf(tag)).isEmpty())
        // três varreduras seguidas em 1 minuto não contam: pode ser alguém parado ao lado
        s = RadarLogic.merge(s, listOf(tag), 20_000); s = RadarLogic.merge(s, listOf(tag), 40_000)
        assertEquals(3, s.single().count)
        assertTrue(RadarLogic.following(s, listOf(tag)).isEmpty())
        // continua aparecendo 12 minutos depois: está com você
        s = RadarLogic.merge(s, listOf(tag), 12 * min)
        assertEquals(tag to 12, RadarLogic.following(s, listOf(tag, fone)).single())
        // se não está na varredura de agora, não acusa
        assertTrue(RadarLogic.following(s, listOf(fone)).isEmpty())
        // marcado como seu: sai do aviso e para de ser contado
        assertTrue(RadarLogic.following(s, listOf(tag.copy(mine = true))).isEmpty())
        assertEquals(4, RadarLogic.merge(s, listOf(tag.copy(mine = true)), 13 * min).single().count)
        // depois de 48 h sem aparecer, é esquecido
        assertTrue(RadarLogic.merge(s, emptyList(), 12 * min + 49 * 60 * min).isEmpty())
        // vai e volta do texto guardado
        assertEquals(s.single(), RadarLogic.decode(RadarLogic.encode(s.single())))
        assertNull(RadarLogic.decode("lixo")); assertNull(RadarLogic.decode("AA|NADA|1|2|3")); assertNull(RadarLogic.decode("AA|APPLE|x|2|3"))
    }
}
