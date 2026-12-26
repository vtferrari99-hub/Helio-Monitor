package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.LanLogic.Found
import com.coffeelabs.monitor.data.LanLogic.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regras da vigilância da rede de casa. */
class LanLogicTest {

    @Test
    fun soVarreARedeDeCasa() {
        val h = LanLogic.hosts("192.168.0.10", 24)
        assertEquals(253, h.size)
        assertTrue(h.all { it.startsWith("192.168.0.") })
        assertFalse("192.168.0.10" in h)
        assertFalse("192.168.0.0" in h || "192.168.0.255" in h)
        // rede grande: só a /24 em volta do celular
        assertEquals(253, LanLogic.hosts("10.0.5.7", 16).size)
        assertTrue(LanLogic.hosts("10.0.5.7", 16).all { it.startsWith("10.0.5.") })
        // endereço da internet: nunca varre
        assertTrue(LanLogic.hosts("8.8.8.8", 24).isEmpty())
        assertTrue(LanLogic.hosts("lixo", 24).isEmpty())
    }

    @Test
    fun linkDoRoteadorSoNaRedeDeCasa() {
        assertTrue(LanLogic.isPrivateUrl("http://192.168.0.1"))
        assertTrue(LanLogic.isPrivateUrl("http://10.0.0.1:8080/"))
        assertFalse(LanLogic.isPrivateUrl("http://8.8.8.8"))
        assertFalse(LanLogic.isPrivateUrl("http://192.168.0.1/login?x=1"))
        assertFalse(LanLogic.isPrivateUrl("javascript:alert(1)"))
        assertFalse(LanLogic.isPrivateUrl("http://172.32.0.1"))
    }

    @Test
    fun tipoDoAparelho() {
        assertEquals(Kind.APPLE, Found("192.168.0.2", ports = setOf(62078)).kind)
        assertEquals(Kind.TV, Found("192.168.0.3", services = setOf("_googlecast._tcp")).kind)
        assertEquals(Kind.CAMERA, Found("192.168.0.4", ports = setOf(554)).kind)
        assertEquals(Kind.PRINTER, Found("192.168.0.5", ports = setOf(9100)).kind)
        assertEquals(Kind.PHONE, Found("192.168.0.6", name = "Galaxy-S25").kind)
        assertEquals(Kind.COMPUTER, Found("192.168.0.7", ports = setOf(445)).kind)
        assertEquals(Kind.ROUTER, Found("192.168.0.1", gateway = true).kind)
        assertEquals(Kind.UNKNOWN, Found("192.168.0.8").kind)
        assertEquals("Galaxy-S25", LanLogic.cleanName("Galaxy-S25.lan.", "192.168.0.6"))
        assertNull(LanLogic.cleanName("192.168.0.6", "192.168.0.6"))
        assertNull(LanLogic.cleanName("fc3676c0-66d0-5973-8c63-e5", "192.168.0.6"))
        assertNull(LanLogic.cleanName("SpotifyConnect", "192.168.0.6"))
        assertEquals("Sala", LanLogic.cleanName("A1B2C3D4E5F6@Sala", "192.168.0.6"))
        assertEquals(Kind.CAMERA, Found("192.168.0.9", title = "Intelbras · webserver").kind)
        assertEquals("TP-Link Deco", LanLogic.routerBrand(Found("192.168.68.1", gateway = true)))
    }

    @Test
    fun avisaSoDeQuemENovo() {
        val store = mutableListOf<LanLogic.Known>()
        val casa = listOf(
            Found("192.168.0.1", gateway = true), Found("192.168.0.10", self = true),
            Found("192.168.0.20", name = "TV-Sala"), Found("192.168.0.30", ports = setOf(80, 443)),
        )
        // primeira vez: tudo vira "de casa", ninguém é novo
        val (first, firstTime) = LanLogic.merge(store, casa, 1000)
        assertTrue(firstTime)
        assertTrue(first.none { it.isNew })
        assertTrue(first.all { it.known })
        assertEquals(Kind.SELF, first.first().kind)
        // depois: entra um desconhecido, e o aparelho sem nome trocou de endereço (mesmas portas)
        val depois = listOf(
            Found("192.168.0.1", gateway = true), Found("192.168.0.10", self = true),
            Found("192.168.0.20", name = "TV-Sala"), Found("192.168.0.31", ports = setOf(80, 443)),
            Found("192.168.0.99", name = "Notebook-Estranho"),
        )
        val (items, again) = LanLogic.merge(store, depois, 2000)
        assertFalse(again)
        val novos = items.filter { it.isNew }
        assertEquals(listOf("Notebook-Estranho"), novos.map { it.display })
        assertFalse(novos.first().known)
        // o celular e o roteador nunca são "novos"
        assertTrue(items.first { it.kind == Kind.SELF }.known)
    }

    @Test
    fun entendeApelidos() {
        assertEquals("3" to 3, LanLogic.parseNick("o 3 e a tv da sala", afterList = true))
        assertNull(LanLogic.parseNick("o 3 e a tv da sala", afterList = false))
        assertEquals("3" to 3, LanLogic.parseNick("apelido 3 tv da sala", afterList = false))
        assertEquals("192.168.0.23" to 2, LanLogic.parseNick("chame o 192.168.0.23 de camera garagem", afterList = false))
        assertNull(LanLogic.parseNick("o 3 e de casa", afterList = true))
        assertEquals("TV da sala", LanLogic.nickFromRaw("o 3 é a TV da sala!", 3))
        val items = listOf(LanLogic.Item(3, "x", "TV", Kind.TV, "192.168.0.23", false, true))
        assertEquals("x", LanLogic.findItem("3", items)?.id)
        assertEquals("x", LanLogic.findItem("192.168.0.23", items)?.id)
        assertNull(LanLogic.findItem("4", items))
    }

    @Test
    fun historicoSoContaSaidaDepoisDeDuasFaltas() {
        fun item(id: String) = LanLogic.Item(1, id, id, Kind.PHONE, "192.168.0.5", false, true)
        val names = mapOf("a" to ("Celular A" to "192.168.0.5"), "b" to ("TV" to "192.168.0.6"))
        val st = mutableMapOf<String, Int>()
        assertTrue(LanLogic.diff(st, listOf(item("a"), item("b")), names, 1, first = true).isEmpty()) // linha de base
        assertTrue(LanLogic.diff(st, listOf(item("b")), names, 2, false).isEmpty())                  // 1 falta: ainda não saiu
        assertTrue(LanLogic.diff(st, listOf(item("a"), item("b")), names, 3, false).isEmpty())       // voltou: nada a anotar
        LanLogic.diff(st, listOf(item("b")), names, 4, false)
        val out = LanLogic.diff(st, listOf(item("b")), names, 5, false)                               // 2 faltas: saiu
        assertEquals(listOf(false to "Celular A"), out.map { it.joined to it.name })
        val back = LanLogic.diff(st, listOf(item("a"), item("b")), names, 6, false)
        assertEquals(listOf(true to "a"), back.map { it.joined to it.id })
    }

    @Test
    fun senhaDaCamera() {
        // Digest conferido com cálculo independente
        assertEquals("2451613d303ef6e1329cfd6dfd7f06b9", CamLogic.digest("admin", "senha123", "Login to ABC", "nonce42", "DESCRIBE", "rtsp://192.168.0.5:554/onvif1"))
        val resp = "RTSP/1.0 401 Unauthorized\r\nCSeq: 1\r\nWWW-Authenticate: Digest realm=\"Login to ABC\", nonce=\"nonce42\"\r\n\r\n"
        assertEquals(401, CamLogic.status(resp))
        assertTrue(CamLogic.authHeader(resp, "admin", "senha123", "DESCRIBE", "rtsp://192.168.0.5:554/onvif1")!!.contains("response=\"2451613d303ef6e1329cfd6dfd7f06b9\""))
        // senha com símbolos não quebra o endereço
        val c = CamLogic.Cam("c", "Garagem", "192.168.0.5", 554, "admin", "a@b:c/d", "/onvif1")
        assertEquals("rtsp://admin:a%40b%3Ac%2Fd@192.168.0.5:554/onvif1", CamLogic.url(c))
        // nunca fala com endereço de fora de casa
        assertTrue(CamLogic.probe("8.8.8.8", 554, "a", "b") is CamLogic.Probe.NoVideo)
    }

    @Test
    fun roteador() {
        val f = LanLogic.routerFindings(setOf(23, 80), upnp = true, devices = emptyList())
        assertTrue(f.any { it.level == LanLogic.Level.BAD && "Telnet" in it.text })
        assertTrue(f.any { "UPnP" in it.text })
        assertTrue(f.any { "HTTPS" in it.text })
        assertEquals(LanLogic.Level.GOOD, LanLogic.routerFindings(setOf(443), false, emptyList()).single().level)
    }

    @Test fun nomeDeMaquinaViraNomeDeGente() {
        assertEquals("Amazon Fire TV", LanLogic.pretty("amzn.dmgr:B4C159384FF95C2DF87AE9D5A29005"))
        assertEquals("Celular Android", LanLogic.pretty("android-3f2a9c1b7d4e5f60"))
        assertEquals("Galaxy-S25", LanLogic.pretty("Galaxy-S25"))
        assertNull(LanLogic.pretty(null))
        assertTrue(LanLogic.brandNote("amzn.dmgr:B4C1")!!.contains("Fire TV"))
        assertNull(LanLogic.brandNote("Galaxy-S25"))
        val f = LanLogic.Found("192.168.1.187", name = "amzn.dmgr:B4C159384FF95C2DF87AE9D5A29005")
        assertEquals(LanLogic.Kind.TV, f.kind)
        // a identidade continua o nome original: atualizar não faz o aparelho virar "novo" de novo
        assertEquals("n:amzn.dmgr:b4c159384ff95c2df87ae9d5a29005", f.id)
        val (items, _) = LanLogic.merge(mutableListOf(), listOf(f), 1L)
        assertEquals("Amazon Fire TV", items.single().display)
    }
}
