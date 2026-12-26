package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.assistant.LanAccess
import com.coffeelabs.monitor.assistant.LanSkill
import com.coffeelabs.monitor.assistant.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterPortsLogicTest {
    private val gw = "192.168.68.1"

    private val desc = """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
 <device><deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
  <deviceList><device><deviceList><device>
   <serviceList>
    <service><serviceType>urn:schemas-upnp-org:service:WANCommonInterfaceConfig:1</serviceType><controlURL>/ctl/CmnIfCfg</controlURL></service>
    <service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>/ctl/IPConn</controlURL></service>
   </serviceList>
  </device></deviceList></device></deviceList>
 </device>
</root>"""

    private fun entry(ext: Int, client: String, int: Int, desc: String, proto: String = "TCP", enabled: String = "1") = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:GetGenericPortMappingEntryResponse xmlns:u="urn:schemas-upnp-org:service:WANIPConnection:1">
<NewRemoteHost></NewRemoteHost><NewExternalPort>$ext</NewExternalPort><NewProtocol>$proto</NewProtocol><NewInternalPort>$int</NewInternalPort>
<NewInternalClient>$client</NewInternalClient><NewEnabled>$enabled</NewEnabled><NewPortMappingDescription>$desc</NewPortMappingDescription><NewLeaseDuration>0</NewLeaseDuration>
</u:GetGenericPortMappingEntryResponse></s:Body></s:Envelope>"""

    @Test fun achaOServicoDePortas() {
        val ssdp = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=120\r\nLOCATION: http://192.168.68.1:1900/rootDesc.xml\r\nST: urn:schemas-upnp-org:service:WANIPConnection:1\r\n\r\n"
        val loc = RouterPortsLogic.location(ssdp)!!
        assertEquals("http://192.168.68.1:1900/rootDesc.xml", loc)
        assertTrue(RouterPortsLogic.trusted(loc, gw))
        val (ctrl, service) = RouterPortsLogic.controlUrl(desc, loc)!!
        assertEquals("http://192.168.68.1:1900/ctl/IPConn", ctrl)
        assertEquals("urn:schemas-upnp-org:service:WANIPConnection:1", service)
        assertTrue(RouterPortsLogic.soapGet(3, service).contains("<NewPortMappingIndex>3</NewPortMappingIndex>"))
    }

    @Test fun soConversaComOProprioRoteador() {
        // outro aparelho da rede se passando pelo roteador, endereço público, https e lixo: recusados
        assertFalse(RouterPortsLogic.trusted("http://192.168.68.55:5000/desc.xml", gw))
        assertFalse(RouterPortsLogic.trusted("http://8.8.8.8/desc.xml", "8.8.8.8"))
        assertFalse(RouterPortsLogic.trusted("https://192.168.68.1/desc.xml", gw))
        assertFalse(RouterPortsLogic.trusted("http://192.168.68.1:99999/x", gw))
        assertFalse(RouterPortsLogic.trusted("nada", gw))
        assertFalse(RouterPortsLogic.trusted("http://192.168.68.1/x", null))
        // URLBase apontando para fora não vale: o controle precisa ser do roteador
        val evil = desc.replace("<device>", "<URLBase>http://192.168.68.77:80</URLBase><device>")
        val (ctrl) = RouterPortsLogic.controlUrl(evil, "http://192.168.68.1:1900/rootDesc.xml")!!
        assertFalse(RouterPortsLogic.trusted(ctrl, gw))
    }

    @Test fun leAsPortasAbertasParaAInternet() {
        val m = RouterPortsLogic.parseMapping(entry(8554, "192.168.68.20", 554, "IPCam RTSP"))!!
        assertEquals(8554, m.externalPort)
        assertEquals("192.168.68.20", m.internalClient)
        assertEquals(554, m.internalPort)
        assertTrue(m.enabled)
        assertEquals("", m.remoteHost)
        assertEquals("TCP:8554>192.168.68.20:554", m.key)
        // fim da lista e acesso negado
        val fault = "<s:Envelope><s:Body><s:Fault><detail><UPnPError><errorCode>713</errorCode></UPnPError></detail></s:Fault></s:Body></s:Envelope>"
        assertNull(RouterPortsLogic.parseMapping(fault))
        assertFalse(RouterPortsLogic.refused(fault))
        assertTrue(RouterPortsLogic.refused(fault.replace("713", "606")))
    }

    @Test fun achadosEFrase() {
        val cam = RouterPortsLogic.Mapping(8554, "TCP", "192.168.68.20", 554, "IPCam RTSP", true, "", 0)
        val rdp = RouterPortsLogic.Mapping(3389, "TCP", "192.168.68.30", 3389, "", true, "", 0)
        val game = RouterPortsLogic.Mapping(3074, "UDP", "192.168.68.40", 3074, "Xbox", false, "", 0)
        val r = RouterPortsLogic.Report(true, gateway = gw, open = listOf(53, 80, 443, 23), upnp = RouterPortsLogic.Upnp.READ, mappings = listOf(cam, rdp, game), fresh = setOf(rdp.key))
        val f = RouterPortsLogic.findings(r, mapOf("192.168.68.20" to "Câmera da garagem"))
        // pior primeiro; a porta desligada (Xbox) não aparece
        assertEquals(LanLogic.Level.BAD, f.first().level)
        assertTrue(f.any { "3389/TCP para a internet (nova)" in it.text && "tela remota" in it.text })
        assertTrue(f.any { "Câmera da garagem (192.168.68.20)" in it.text && "câmera" in it.text })
        assertTrue(f.any { it.text.startsWith("23 · Telnet") && it.level == LanLogic.Level.BAD })
        assertFalse(f.any { "3074" in it.text })
        // 80 junto com 443: só leva para a página segura
        assertTrue(f.any { it.text.startsWith("80 · página comum") && it.level == LanLogic.Level.GOOD })
        val head = RouterPortsLogic.headline(r, f)
        assertTrue(head, head.startsWith("🚨 4 porta(s) aberta(s) no roteador, 2 abertas para a internet."))
        // tudo calmo
        val calm = RouterPortsLogic.Report(true, gateway = gw, open = listOf(53, 443, 20001), upnp = RouterPortsLogic.Upnp.OFF)
        val f2 = RouterPortsLogic.findings(calm, emptyMap())
        assertTrue(f2.all { it.level == LanLogic.Level.GOOD })
        assertTrue(RouterPortsLogic.headline(calm, f2).startsWith("✓ 3 porta(s)"))
    }

    @Test fun portaNovaSoDepoisDaPrimeiraLeitura() {
        val a = RouterPortsLogic.Mapping(1, "TCP", "192.168.68.2", 1, "", true, "", 0)
        val b = RouterPortsLogic.Mapping(2, "TCP", "192.168.68.3", 2, "", true, "", 0)
        assertEquals(emptySet<String>(), RouterPortsLogic.newKeys(listOf(a, b), null))
        assertEquals(setOf(b.key), RouterPortsLogic.newKeys(listOf(a, b), setOf(a.key)))
        assertEquals(emptySet<String>(), RouterPortsLogic.newKeys(listOf(b.copy(enabled = false)), setOf(a.key)))
    }

    @Test fun listaDePortasSemRepetir() {
        assertEquals(RouterPortsLogic.PORTS.size, RouterPortsLogic.PORTS.toSet().size)
        assertTrue(RouterPortsLogic.PORTS.size in 40..80)
        assertEquals(LanLogic.Level.INFO, RouterPortsLogic.port(12345).level)
    }

    private fun lan(r: RouterPortsLogic.Report) = LanAccess(
        scan = { LanLogic.View(false) }, watch = { LanLogic.View(false) }, stopWatch = {}, update = { _, _, _ -> emptyList() },
        forget = {}, hasLocation = true, router = { gw to "TP-Link Deco" }, routerPorts = { r },
    )

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    @Test fun conversa() {
        for (q in listOf("portas do roteador", "quais portas o roteador tem abertas?", "testar portas do roteador", "o que está aberto para a internet?", "upnp", "tem porta aberta para a internet?")) {
            assertTrue(q, LanSkill.isRouterPorts(norm(q)))
        }
        for (q in listOf("testar portas do celular", "portas do instagram", "checar roteador", "meu roteador é seguro?")) {
            assertFalse(q, LanSkill.isRouterPorts(norm(q)))
        }
        val cam = RouterPortsLogic.Mapping(8554, "TCP", "192.168.68.20", 554, "IPCam", true, "", 0)
        val reply = LanSkill.answer(norm("portas do roteador"), "portas do roteador",
            lan(RouterPortsLogic.Report(true, gateway = gw, open = listOf(53, 443), upnp = RouterPortsLogic.Upnp.READ, mappings = listOf(cam))), false)
        assertTrue(reply.text, reply.text.startsWith("⚠️ 2 porta(s) aberta(s) no roteador, 1 aberta para a internet."))
        assertTrue(reply.card!!.stacked)
        assertEquals(Tone.NEUTRAL, reply.card!!.tone)
        assertTrue(reply.card!!.rows.first().first.contains("8554/TCP para a internet"))
        assertTrue(reply.actions.any { it.query == "checar roteador" })
        // fora do Wi-Fi
        val off = LanSkill.answer(norm("portas do roteador"), "portas do roteador", lan(RouterPortsLogic.Report(false, "o celular não está num Wi-Fi de casa agora")), false)
        assertTrue(off.failed)
        // "checar roteador" ganha o botão das portas
        assertFalse(LanSkill.isRouterPorts(norm("checar roteador")))
    }
}
