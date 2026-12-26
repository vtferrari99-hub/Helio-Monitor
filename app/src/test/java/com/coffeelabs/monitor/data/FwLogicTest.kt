package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FwLogicTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** Pacote IPv4 de [src] para [dst] com o corpo [body] (TCP/UDP já com as portas). */
    private fun v4(proto: Int, src: IntArray, dst: IntArray, body: ByteArray, frag: Int = 0): ByteArray =
        b(0x45, 0, 0, 0, 0, 0, frag shr 8, frag and 0xFF, 64, proto, 0, 0, *src, *dst) + body

    private fun ports(sport: Int, dport: Int, rest: Int = 16) = b(sport shr 8, sport and 0xFF, dport shr 8, dport and 0xFF) + ByteArray(rest)

    private fun dns(name: String): ByteArray {
        val q = name.split('.').flatMap { listOf(it.length) + it.map { c -> c.code } } + 0
        // UDP: portas + tamanho + soma (8 bytes), depois 12 de cabeçalho DNS, o nome e tipo/classe
        return b(0xC0, 0x01, 0, 53, 0, 0, 0, 0) + ByteArray(12) + ByteArray(q.size) { q[it].toByte() } + b(0, 1, 0, 1)
    }

    @Test fun leIPv4ComTcp() {
        val p = v4(6, intArrayOf(10, 111, 222, 1), intArrayOf(157, 240, 12, 35), ports(40000, 443))
        val r = FwLogic.parse(p, p.size)!!
        assertFalse(r.v6); assertEquals(6, r.proto); assertEquals(40000, r.srcPort); assertEquals(443, r.dstPort)
        assertEquals("157.240.12.35", FwLogic.ip(r.dst)); assertEquals("10.111.222.1", FwLogic.ip(r.src))
        assertEquals("157.240.12.35", FwLogic.target(r))
        assertNull(r.dnsName)
    }

    @Test fun leONomeDoSiteNoDns() {
        val p = v4(17, intArrayOf(10, 111, 222, 1), intArrayOf(8, 8, 8, 8), dns("graph.Instagram.com"))
        val r = FwLogic.parse(p, p.size)!!
        assertEquals(17, r.proto); assertEquals(53, r.dstPort)
        assertEquals("graph.instagram.com", r.dnsName); assertEquals("graph.instagram.com", FwLogic.target(r))
        // pacote cortado no meio do nome: não inventa
        assertNull(FwLogic.parse(p, p.size - 12)!!.dnsName)
        // UDP para outra porta não é lido como DNS
        val other = v4(17, intArrayOf(10, 0, 0, 1), intArrayOf(8, 8, 8, 8), b(0xC0, 0x01, 0x01, 0xBB, 0, 0, 0, 0) + ByteArray(30))
        assertNull(FwLogic.parse(other, other.size)!!.dnsName)
    }

    @Test fun leIPv6() {
        val src = ByteArray(16).also { it[0] = 0xFD.toByte(); it[15] = 1 }
        val dst = b(0x2A, 0x03, 0x28, 0x80, 0xF1, 0x0C, 0, 0x83, 0xFA, 0xCE, 0xB0, 0x0C, 0, 0, 0x25, 0xDE)
        val p = b(0x60, 0, 0, 0, 0, 20, 6, 64) + src + dst + ports(50000, 443)
        val r = FwLogic.parse(p, p.size)!!
        assertTrue(r.v6); assertEquals(6, r.proto); assertEquals(443, r.dstPort)
        assertEquals("2a03:2880:f10c:83:face:b00c:0:25de", FwLogic.ip(r.dst))
        // com um cabeçalho extra (opções de destino, 8 bytes) antes do UDP
        val ext = b(0x60, 0, 0, 0, 0, 28, 60, 64) + src + dst + b(17, 0, 0, 0, 0, 0, 0, 0) + ports(50000, 853)
        FwLogic.parse(ext, ext.size)!!.let { assertEquals(17, it.proto); assertEquals(853, it.dstPort) }
    }

    @Test fun pacoteEstranhoNaoQuebra() {
        assertNull(FwLogic.parse(ByteArray(10), 10))
        assertNull(FwLogic.parse(ByteArray(40), 40)) // versão 0
        assertNull(FwLogic.parse(b(0x41) + ByteArray(30), 31)) // cabeçalho menor que o mínimo
        assertNull(FwLogic.parse(ByteArray(20), 99)) // tamanho maior que o que veio
        // ping (ICMP) e pedaço do meio de um pacote partido: sem portas, mas com o destino
        val ping = v4(1, intArrayOf(10, 0, 0, 1), intArrayOf(1, 1, 1, 1), ByteArray(8))
        FwLogic.parse(ping, ping.size)!!.let { assertEquals(0, it.dstPort); assertEquals("1.1.1.1", FwLogic.ip(it.dst)) }
        val frag = v4(6, intArrayOf(10, 0, 0, 1), intArrayOf(1, 1, 1, 1), ports(1, 443), frag = 185)
        assertEquals(0, FwLogic.parse(frag, frag.size)!!.dstPort)
        // lixo no lugar do nome do DNS
        val bad = v4(17, intArrayOf(10, 0, 0, 1), intArrayOf(8, 8, 8, 8), b(0, 1, 0, 53, 0, 0, 0, 0) + ByteArray(12) + b(3, 0x20, 0x00, 0xFF, 0))
        assertNull(FwLogic.parse(bad, bad.size)!!.dnsName)
        assertNull(FwLogic.dnsName(ByteArray(8), 0, 8))
    }

    @Test fun registroEAvisos() {
        val h = FwHit(1000, "com.instagram.android", "Instagram", "graph.instagram.com", 53)
        var log = FwLogic.addHit(emptyList(), h)
        // repetição seguida para o mesmo lugar só soma
        log = FwLogic.addHit(log, h.copy(time = 2000)); log = FwLogic.addHit(log, h.copy(time = 3000))
        assertEquals(1, log.size); assertEquals(3, log.single().count); assertEquals(3000L, log.single().time)
        log = FwLogic.addHit(log, h.copy(time = 4000, host = "157.240.12.35", port = 443))
        assertEquals(2, log.size)
        // o registro não cresce sem fim
        var big = emptyList<FwHit>()
        repeat(FwLogic.MAX_LOG + 50) { big = FwLogic.addHit(big, h.copy(time = it.toLong(), host = "h$it.com")) }
        assertEquals(FwLogic.MAX_LOG, big.size); assertEquals("h${FwLogic.MAX_LOG + 49}.com", big.last().host)
        // primeiro aviso na hora; depois só passado o intervalo
        assertTrue(FwLogic.due(null, 0))
        assertFalse(FwLogic.due(1000, 1000 + FwLogic.NOTIFY_GAP_MS - 1))
        assertTrue(FwLogic.due(1000, 1000 + FwLogic.NOTIFY_GAP_MS))
        // vai e volta do texto guardado (nome de app com barra não quebra)
        val odd = h.copy(label = "Meu|App", count = 7)
        assertEquals(odd.copy(label = "Meu App"), FwLogic.decode(FwLogic.encode(odd)))
        assertNull(FwLogic.decode("lixo")); assertNull(FwLogic.decode("x|a|b|c|1|1"))
        assertEquals("site seguro", FwLogic.portName(443)); assertEquals("porta 8080", FwLogic.portName(8080)); assertEquals("", FwLogic.portName(0))
    }

    @Test fun soEmPrimeiroPlanoCadaAppComSeuRelogio() {
        val bg = setOf("ig", "tt")
        // sem hora de saída (o Hélio acabou de subir): fora da tela corta
        assertEquals(setOf("tt"), FwLogic.gate(emptySet(), bg, "ig", emptyMap(), 1000))
        // cada um no seu tempo: o Instagram saiu em 0, o TikTok em 5 s
        assertEquals(setOf("ig"), FwLogic.gate(emptySet(), bg, null, mapOf("ig" to 0L, "tt" to 5_000L), 10_000))
        assertEquals(setOf("ig", "tt"), FwLogic.gate(emptySet(), bg, null, mapOf("ig" to 0L, "tt" to 5_000L), 15_000))
        assertEquals(setOf("fb", "tt"), FwLogic.gate(setOf("fb"), bg, "ig", mapOf("tt" to 0L), 20_000))
        assertEquals(mapOf("ig" to 6_000L, "tt" to 11_000L), FwLogic.countdown(bg, null, mapOf("ig" to 0L, "tt" to 5_000L), 4_000))
        // saiu: o relógio começa; voltou antes dos 10 s: o relógio é cancelado (nada é cortado)
        var m = FwLogic.onSwitch("ig", "launcher", bg, emptyMap(), 100)
        assertEquals(mapOf("ig" to 100L), m)
        m = FwLogic.onSwitch("launcher", "ig", bg, m, 5_000)
        assertTrue(m.isEmpty())
        assertFalse("ig" in FwLogic.gate(emptySet(), bg, "ig", m, 50_000))
        // tela apagada conta como fora da tela
        assertEquals(mapOf("ig" to 7L), FwLogic.onSwitch("ig", null, bg, emptyMap(), 7))
        val log = listOf(FwHit(10, "ig", "Instagram", "a", 443, 3), FwHit(20, "x", "Outro", "b", 443), FwHit(30, "ig", "Instagram", "c", 443), FwHit(1, "ig", "Instagram", "d", 443))
        assertEquals(listOf("Instagram" to 4), FwLogic.bgSummary(log, bg, 5))
    }
}
