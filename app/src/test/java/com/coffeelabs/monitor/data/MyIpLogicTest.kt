package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.LanLogic.Level
import com.coffeelabs.monitor.data.MyIpLogic.Report
import com.coffeelabs.monitor.data.MyIpLogic.Seen
import com.coffeelabs.monitor.data.MyIpLogic.Via
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyIpLogicTest {
    private fun texts(r: Report) = MyIpLogic.findings(r).map { it.level to it.text }

    @Test fun enderecos() {
        assertEquals("200.100.50.25", MyIpLogic.parseIp(" 200.100.50.25\n"))
        assertEquals("2804:14c:5b80::1", MyIpLogic.parseIp("2804:14C:5B80::1"))
        assertNull(MyIpLogic.parseIp("<html>erro</html>"))
        assertNull(MyIpLogic.parseIp("300.1.1.1"))
        assertTrue(MyIpLogic.isCgnat("100.64.0.1")); assertTrue(MyIpLogic.isCgnat("100.127.255.1")); assertFalse(MyIpLogic.isCgnat("100.128.0.1"))
        assertTrue(MyIpLogic.isGlobalV6("2804:14c:5b80::1")); assertFalse(MyIpLogic.isGlobalV6("fe80::1")); assertFalse(MyIpLogic.isGlobalV6("fd00::1"))
        assertEquals("2804:14c:5b80:…", MyIpLogic.shortV6("2804:14c:5b80:1234:5678::9"))
    }

    @Test fun internetDb() {
        val s = MyIpLogic.parseDb("""{"cpes":[],"hostnames":["200-100-50-25.dsl.telesp.net.br"],"ip":"200.100.50.25","ports":[443,80,80,3389],"tags":["self-signed"],"vulns":["CVE-2019-0708"]}""")
        assertEquals(listOf(80, 443, 3389), s.ports)
        assertEquals(listOf("CVE-2019-0708"), s.vulns)
        assertEquals(listOf("200-100-50-25.dsl.telesp.net.br"), s.hostnames)
        assertEquals(Seen(), MyIpLogic.parseDb("nada"))
    }

    @Test fun ipDaCasaComPortaPerigosa() {
        val r = Report(true, ip = "200.100.50.25", via = Via.WIFI, seen = Seen(listOf(80, 3389), listOf("CVE-2019-0708")), routerIp = "200.100.50.25", upnpPorts = listOf(3389), fresh = listOf(3389))
        val f = texts(r)
        assertEquals(Level.BAD, f.first().first)
        assertTrue(f.any { it.first == Level.BAD && it.second.startsWith("3389 · área de trabalho remota (nova)") })
        assertTrue(f.any { it.first == Level.BAD && it.second.startsWith("1 falha(s) conhecida(s)") })
        assertTrue(f.any { it.first == Level.WARN && it.second.startsWith("Vista de fora e não aberta por UPnP: 80.") })
        assertTrue(f.any { it.second.startsWith("IP só da sua casa") })
        assertTrue(MyIpLogic.headline(r, MyIpLogic.findings(r)).startsWith("🚨 Seu IP público no Wi-Fi: 200.100.50.25. 2 porta(s) vista(s) de fora."))
    }

    @Test fun cgnatNaoEhDaCasa() {
        val r = Report(true, ip = "177.1.2.3", via = Via.WIFI, seen = Seen(listOf(3389)), routerIp = "100.70.1.2", upnpPorts = emptyList())
        val f = texts(r)
        assertTrue(f.none { it.first == Level.BAD || it.first == Level.WARN })
        assertTrue(f.any { it.first == Level.GOOD && it.second.startsWith("IP compartilhado pela operadora (CGNAT): o roteador recebe 100.70.1.2") })
        assertTrue(f.any { it.second.contains("no IP compartilhado, não na sua casa") })
    }

    @Test fun modemNaFrenteNaoCompara() {
        val r = Report(true, ip = "200.1.1.1", via = Via.WIFI, seen = Seen(listOf(7547)), routerIp = "192.168.1.10", upnpPorts = emptyList())
        val f = texts(r)
        assertTrue(f.any { it.second.startsWith("Há outro aparelho na frente do seu roteador") })
        assertTrue(f.any { it.first == Level.WARN && it.second.startsWith("7547 · gerência da operadora (TR-069)") })
        assertTrue(f.none { it.second.startsWith("Vista de fora e não aberta por UPnP") })
    }

    @Test fun dadosMoveisEVpn() {
        val m = texts(Report(true, ip = "189.1.1.1", via = Via.MOBILE, seen = Seen(listOf(23), listOf("CVE-1")), phoneV6 = listOf("2804:14c:5b80::1")))
        assertTrue(m.none { it.first == Level.BAD || it.first == Level.WARN })
        assertTrue(m.any { it.second.startsWith("Este é o IP da operadora (dados móveis)") })
        assertTrue(m.any { it.second.startsWith("Este celular tem IPv6 público (2804:14c:5b80:…)") })
        val v = texts(Report(true, ip = "45.1.1.1", via = Via.VPN, seen = Seen()))
        assertTrue(v.any { it.second.startsWith("VPN ligada") })
        assertTrue(v.any { it.first == Level.GOOD && it.second.startsWith("O Shodan não viu nada aberto") })
    }

    @Test fun naoLeuOuDesligado() {
        val r = Report(true, ip = "200.1.1.1", via = Via.WIFI, seen = null)
        assertTrue(texts(r).any { it.second.startsWith("Não consegui ler agora o que o Shodan viu") })
        val off = Report(false, "ligue o conector")
        assertTrue(MyIpLogic.findings(off).isEmpty())
        assertEquals("ligue o conector", MyIpLogic.headline(off, emptyList()))
    }

    @Test fun portasNovasSoNoMesmoIp() {
        val saved = MyIpLogic.toJson("200.1.1.1", listOf(80))
        assertEquals(listOf(80), MyIpLogic.fromJson(saved, "200.1.1.1"))
        assertNull(MyIpLogic.fromJson(saved, "200.9.9.9"))
        assertEquals(listOf(3389), MyIpLogic.fresh(listOf(80, 3389), listOf(80)))
        assertEquals(emptyList<Int>(), MyIpLogic.fresh(listOf(80, 3389), null))
    }

    @Test fun ipDoRoteadorPeloUpnp() {
        assertEquals("200.1.2.3", RouterPortsLogic.parseExternal("<s:Envelope><s:Body><u:GetExternalIPAddressResponse><NewExternalIPAddress>200.1.2.3</NewExternalIPAddress></u:GetExternalIPAddressResponse></s:Body></s:Envelope>"))
        assertNull(RouterPortsLogic.parseExternal("<s:Fault><errorCode>401</errorCode></s:Fault>"))
        assertNull(RouterPortsLogic.parseExternal("<NewExternalIPAddress>0.0.0.0</NewExternalIPAddress>"))
        assertTrue(RouterPortsLogic.soapExternal("urn:schemas-upnp-org:service:WANIPConnection:1").contains("<u:GetExternalIPAddress xmlns:u=\"urn:schemas-upnp-org:service:WANIPConnection:1\">"))
    }
}
