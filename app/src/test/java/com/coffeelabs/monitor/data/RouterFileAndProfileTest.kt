package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterFileAndProfileTest {
    private val R = RouterFileLogic

    @Test fun fichaMarcaConhecida() {
        val id = RouterFileLogic.RouterId(manufacturer = "TP-Link", model = "Archer AX55", server = "lighttpd/1.4.59", title = "Archer AX55")
        val f = R.file(id, null, listOf(53, 80, 443), upnpOn = false)
        assertEquals(RouterFileLogic.Origin.CONHECIDO, f.origin)
        assertEquals("TP-Link Archer AX55", f.name)
        assertTrue(f.findings.none { it.level == LanLogic.Level.BAD || it.level == LanLogic.Level.WARN })
        assertFalse(f.checklist.any { "UPnP" in it })
        assertFalse(f.checklist.any { "prefira um roteador de marca" in it })
    }

    @Test fun fichaGenericoPeloChip() {
        val id = RouterFileLogic.RouterId(manufacturer = "Realtek Semiconductor", model = "RTL8196E", title = "Wireless Router", server = "Boa/0.94.14rc21")
        val f = R.file(id, null, listOf(23, 80, 1900), upnpOn = true)
        assertEquals(RouterFileLogic.Origin.GENERICO, f.origin)
        assertEquals(LanLogic.Level.BAD, f.findings.first().level) // Telnet aberto
        assertTrue(f.findings.any { "Boa" in it.text && it.level == LanLogic.Level.WARN })
        assertTrue(f.findings.any { it.text.startsWith("Procedência: genérico") })
        assertTrue(f.checklist.any { "UPnP" in it })
        assertTrue(f.checklist.any { "Telnet" in it })
        assertTrue(f.checklist.any { "prefira um roteador de marca" in it })
    }

    @Test fun etiquetaDeMarcaEmGenerico() {
        // a página diz TP-Link, mas por dentro é só o chip
        val f = R.file(RouterFileLogic.RouterId(manufacturer = "MediaTek", title = "TP-LINK Wireless N Router"), null, emptyList(), false)
        assertEquals(RouterFileLogic.Origin.GENERICO, f.origin)
        assertTrue(f.findings.any { "só se apresenta pelo chip" in it.text })
        // marca da página diferente da declarada
        val g = R.file(RouterFileLogic.RouterId(manufacturer = "Tenda", model = "AC10", title = "TP-Link"), null, emptyList(), false)
        assertTrue(g.findings.any { "pode ser cópia" in it.text })
    }

    @Test fun fichaSemIdentificacao() {
        assertEquals(RouterFileLogic.Origin.DESCONHECIDO, R.file(null, null, emptyList(), false).origin)
        assertEquals(RouterFileLogic.Origin.CONHECIDO, R.file(null, "TP-Link Deco", emptyList(), false).origin)
        assertEquals("roteador sem nome", R.name(null, null))
    }

    @Test fun servidorDaPagina() {
        assertEquals(LanLogic.Level.BAD, R.serverRisk("RomPager/4.07 UPnP/1.0")!!.level)
        assertEquals(LanLogic.Level.INFO, R.serverRisk("RomPager/4.51")!!.level)
        assertEquals(LanLogic.Level.WARN, R.serverRisk("GoAhead-Webs")!!.level)
        assertEquals(LanLogic.Level.WARN, R.serverRisk("lighttpd/1.4.28")!!.level)
        assertNull(R.serverRisk("lighttpd/1.4.59"))
        assertEquals(LanLogic.Level.GOOD, R.serverRisk("uhttpd")!!.level)
        assertNull(R.serverRisk("nginx"))
        assertNull(R.serverRisk("Booster")) // "boa" só como palavra inteira
    }

    @Test fun leDescricaoEPagina() {
        val xml = "<root><device><deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType><friendlyName>Wireless Router</friendlyName>" +
            "<manufacturer>Realtek</manufacturer><modelName>RTL8xxx</modelName><modelNumber>v1.0</modelNumber><UDN>uuid:12345678-aaaa</UDN></device></root>"
        val id = R.fromDescription(xml)
        assertEquals("Realtek", id.manufacturer)
        assertEquals("uuid:12345678-aaaa", id.udn)
        val (server, title) = R.fromPage("HTTP/1.1 200 OK\r\nServer: Boa/0.94.14rc21\r\nContent-Type: text/html", "<html><head><title> Roteador\n Wi-Fi </title></head></html>")
        assertEquals("Boa/0.94.14rc21", server)
        assertEquals("Roteador Wi-Fi", title)
        assertTrue(R.swapped("uuid:a", "uuid:b"))
        assertFalse(R.swapped(null, "uuid:b"))
        assertFalse(R.swapped("UUID:A", "uuid:a"))
    }

    // ---------- perfil da rede ----------

    private val P = NetProfileLogic
    private val day = 24 * 3_600_000L

    @Test fun aprendizadoEExpediente() {
        val now = 1_800_000_000_000L
        assertEquals(7, P.learningLeft(0L, now))
        assertEquals(7, P.learningLeft(now, now))
        assertEquals(4, P.learningLeft(now - 3 * day, now))
        assertEquals(0, P.learningLeft(now - 9 * day, now))
        val sp = java.util.TimeZone.getTimeZone("GMT-03:00")
        // 2027-01-15 (sexta) 05:00 em Brasília: fora; 10:00: dentro; sábado 10:00: fora
        assertTrue(P.offHours(now, sp))
        assertFalse(P.offHours(now + 5 * 3_600_000L, sp))
        assertTrue(P.offHours(now + day + 5 * 3_600_000L, sp))
        assertEquals(22, P.minPrefix(NetProfileLogic.Profile.EMPRESA))
        assertEquals(24, P.minPrefix(NetProfileLogic.Profile.CASA))
        assertEquals(1022, LanLogic.hosts("10.0.4.20", 22, 22).size + 1)
        assertEquals(253, LanLogic.hosts("10.0.4.20", 22).size) // casa: no máximo /24
    }

    private fun item(i: Int, kind: LanLogic.Kind, ip: String, ports: Set<Int> = emptySet()) =
        LanLogic.Item(i, "ip:$ip", "Aparelho $i", kind, ip, false, true, ports)

    @Test fun portasPerigosasEVisitantes() {
        val items = listOf(
            item(1, LanLogic.Kind.SELF, "10.10.0.5", setOf(445)),
            item(2, LanLogic.Kind.ROUTER, "10.10.0.1", setOf(80, 23)),
            item(3, LanLogic.Kind.UNKNOWN, "10.10.0.20", setOf(3389, 445, 80)),
            item(4, LanLogic.Kind.UNKNOWN, "10.10.0.21", setOf(443)),
        )
        val risky = P.riskyDevices(items)
        assertEquals(1, risky.size)
        assertEquals(listOf(445, 3389), risky.single().second)
        assertTrue(P.describePorts(listOf(3389)).contains("área de trabalho remota"))
        // visitantes: enxerga outros e alcança a rede interna
        val bad = P.guestCheck(items, internalReach = true)
        assertEquals(LanLogic.Level.BAD, bad.first().level)
        assertTrue(bad.any { "alcança a rede interna" in it.text })
        assertTrue(bad.any { "Sem isolamento" in it.text })
        // isolada de verdade
        val ok = P.guestCheck(items.take(2), internalReach = false)
        assertTrue(ok.all { it.level == LanLogic.Level.GOOD })
        // alcance só dá para testar com roteador interno em outra faixa
        assertTrue(P.canTestReach("192.168.10.1", "192.168.20.1", "192.168.20.33"))
        assertFalse(P.canTestReach("192.168.20.1", "192.168.20.1", "192.168.20.33"))
        assertFalse(P.canTestReach("192.168.20.254", "192.168.20.1", "192.168.20.33"))
        assertFalse(P.canTestReach(null, "192.168.20.1", null))
        assertFalse(P.canTestReach("8.8.8.8", "192.168.20.1", null))
    }

    @Test fun frasesDoStatus() {
        assertTrue(P.statusLine(NetProfileLogic.Profile.EMPRESA, "Corp", 3, 40, 0).contains("faltam 3 dia(s)"))
        assertTrue(P.statusLine(NetProfileLogic.Profile.EMPRESA, "Corp", 0, 80, 2).contains("2 novo(s)"))
        assertTrue(P.statusLine(NetProfileLogic.Profile.VISITANTES, "Corp-Guest", 0, 0, 0).contains("visitantes"))
    }
}
