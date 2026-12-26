package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BgLogicTest {
    private val now = 100 * BgLogic.DAY
    private val MB = BgLogic.MB
    private fun app(
        label: String = "App", bgToday: Long = 0, bgAvg: Long = 0, night: Long = 0, fgs: Long = 0, nightFgs: Long = 0,
        lastUsed: Long = now - BgLogic.DAY, boot: Boolean = false, noLimit: Boolean = false, ports: List<Int> = emptyList(), system: Boolean = false, cut: Boolean = false,
    ) = BgLogic.App("com.x.${label.lowercase()}", label, system, bgToday, bgAvg, night, fgs, nightFgs, lastUsed, boot, noLimit, ports, cut)

    @Test fun calmoFicaOk() {
        val v = BgLogic.verdict(app(bgToday = 2 * MB, bgAvg = 2 * MB), now)
        assertEquals(BgLogic.Level.OK, v.level)
        assertTrue(v.reasons.isEmpty())
    }

    @Test fun portaDeRastreioEPerigo() {
        val v = BgLogic.verdict(app(ports = listOf(12387)), now)
        assertEquals(BgLogic.Level.BAD, v.level)
        assertTrue(v.reasons.first().contains("12387"))
        assertEquals(BgLogic.Level.WARN, BgLogic.verdict(app(ports = listOf(40000)), now).level)
    }

    @Test fun internetEscondidaEMadrugada() {
        assertEquals(BgLogic.Level.BAD, BgLogic.verdict(app(bgToday = 60 * MB), now).level)
        assertEquals(BgLogic.Level.OK, BgLogic.verdict(app(bgToday = 60 * MB, system = true), now).level.let { if (it == BgLogic.Level.WARN) BgLogic.Level.OK else it })
        assertEquals(BgLogic.Level.WARN, BgLogic.verdict(app(bgToday = 12 * MB), now).level)
        assertEquals(BgLogic.Level.BAD, BgLogic.verdict(app(night = 25 * MB), now).level)
        assertEquals(BgLogic.Level.WARN, BgLogic.verdict(app(night = 2 * MB), now).level)
        // já sem internet fora da tela: os contadores não acusam
        assertEquals(BgLogic.Level.OK, BgLogic.verdict(app(bgToday = 60 * MB, cut = true), now).level)
        // o dobro do normal
        assertTrue(BgLogic.verdict(app(bgToday = 8 * MB, bgAvg = 2 * MB), now).reasons.any { "dobro" in it })
    }

    @Test fun esquecidoQueAindaMexe() {
        val old = now - 45 * BgLogic.DAY
        assertTrue(BgLogic.forgotten(app(bgToday = MB, lastUsed = old), now))
        assertFalse(BgLogic.forgotten(app(lastUsed = old), now)) // parado de verdade
        assertFalse(BgLogic.forgotten(app(bgToday = MB, lastUsed = 0), now)) // não sabe quando abriu
        assertEquals(BgLogic.Level.BAD, BgLogic.verdict(app(bgToday = 6 * MB, lastUsed = old), now).level)
        assertTrue(BgLogic.verdict(app(bgToday = MB, lastUsed = old), now).reasons.single().contains("45 dias"))
    }

    @Test fun ordemDoMaisSuspeito() {
        val list = listOf(app("Calmo", bgToday = MB), app("Porta", ports = listOf(29009)), app("Gasta", bgToday = 15 * MB))
        assertEquals(listOf("Porta", "Gasta", "Calmo"), BgLogic.sorted(list, now).map { it.first.label })
    }

    @Test fun relatorioDaMadrugada() {
        assertNull(BgLogic.nightReport(listOf(app(night = 100)), 0, emptyList()))
        val r = BgLogic.nightReport(listOf(app("Insta", night = 30 * MB), app("Musica", nightFgs = 90 * BgLogic.MIN)), 1, listOf(12387))!!
        assertTrue(r.startsWith("Enquanto você dormia"))
        assertTrue("câmera ou microfone" in r && "12387" in r && "Insta 30 MB" in r && "Musica 1 h 30 min" in r)
    }

    @Test fun textos() {
        assertEquals("0", BgLogic.mb(0))
        assertEquals("5 MB", BgLogic.mb(5 * MB))
        assertEquals("1,5 GB", BgLogic.mb(1536 * MB))
        assertEquals("menos de 1 min", BgLogic.dur(10_000))
        assertEquals("2 h", BgLogic.dur(120 * BgLogic.MIN))
        assertEquals("3 MB fora da tela hoje · 2 min escondido · liga com o celular", BgLogic.line(app(bgToday = 3 * MB, fgs = 2 * BgLogic.MIN, boot = true)))
    }

    /** 23/11: as portas abertas de cada app aparecem na aba Segundo plano; porta 🔴 vira atenção. */
    @Test fun portaSeriaViraAtencao() {
        val high = PortsLogic.Port("Provedor de dados", "Dados abertos a outros apps", "content://x", PortsLogic.Risk.HIGH, "w")
        val a = BgLogic.App("p", "App", false, 0, 0, 0, 0, 0, 0, false, false, openPorts = listOf(high))
        val v = BgLogic.verdict(a, 1L)
        assertEquals(BgLogic.Level.WARN, v.level)
        assertEquals(listOf("Tem 1 porta(s) séria(s): dados abertos a outros apps"), v.reasons)
        assertTrue(BgLogic.line(a).endsWith("🔴 porta séria"))
    }
}
