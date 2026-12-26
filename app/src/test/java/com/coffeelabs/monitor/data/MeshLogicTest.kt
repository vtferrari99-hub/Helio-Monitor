package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshLogicTest {
    private val wpa2 = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"
    private fun ap(b: String, f: Int, lvl: Int, caps: String = wpa2, ssid: String = "casa-teste", k: Boolean = true, v: Boolean = true, r: Boolean = true, m: Boolean = false) =
        MeshAp(b, ssid, caps, lvl, f, k, v, r, m)

    // 3 pontos (como o Deco do print): cada um com 2,4 e 5 GHz; o segundo rádio às vezes com o endereço "local" (0x02 no 1º byte)
    private val deco = listOf(
        ap("00:11:22:aa:10:40", 2412, -45), ap("02:11:22:aa:10:41", 5180, -50),
        ap("00:11:22:aa:22:80", 2437, -62), ap("00:11:22:aa:22:81", 5500, -70),
        ap("00:11:22:ab:05:08", 2462, -78), ap("06:11:22:ab:05:0a", 5745, -84),
        ap("aa:bb:cc:dd:ee:01", 2412, -60, ssid = "vizinho"),
    )

    @Test fun contaOsPontosComoODeco() {
        val v = MeshLogic.view("casa-teste", deco, "02:11:22:AA:10:41")!!
        assertTrue(v.mesh)
        assertEquals(3, v.nodes.size)
        assertTrue(v.nodes[0].current)
        assertEquals(listOf("2,4 GHz", "5 GHz"), v.nodes[0].bands)
        assertEquals(listOf("00:11:22:aa:10:40", "02:11:22:aa:10:41"), v.nodes[0].bssids)
        // do sinal mais forte ao mais fraco, depois do ponto em que você está
        assertEquals(listOf(-45, -62, -78), v.nodes.map { it.level })
        assertTrue(v.k && v.v && v.r && !v.easyMesh && v.roaming)
        assertTrue(v.weaker.isEmpty() && v.odd.isEmpty())
        assertTrue(MeshLogic.risks(v).isEmpty())
        assertEquals("\"casa-teste\" é uma rede em malha: ouço 3 pontos, você está no 1.", MeshLogic.headline(v))
        val rows = MeshLogic.rows(v)
        assertEquals("Rede em malha" to "sim · 3 pontos", rows[0])
        assertEquals("Ponto 1 · você está aqui" to "2,4 GHz + 5 GHz · sinal forte", rows[1])
        assertEquals("Troca de ponto sozinho" to "✓ 11k · 11v · 11r", rows.last())
    }

    @Test fun umPontoSo() {
        val v = MeshLogic.view("casa", listOf(ap("10:20:30:40:50:60", 2412, -50, ssid = "casa", k = false, v = false, r = false), ap("10:20:30:40:50:61", 5180, -55, ssid = "casa", k = false, v = false, r = false)), null)!!
        assertFalse(v.mesh)
        assertEquals(1, v.nodes.size)
        assertFalse(v.roaming)
        assertEquals("Rede em malha" to "não · 1 ponto só", MeshLogic.rows(v)[0])
        // sem malha e sem troca de ponto: não mostra a linha da troca
        assertEquals(2, MeshLogic.rows(v).size)
        assertTrue(MeshLogic.headline(v).contains("não é malha"))
        assertNull(MeshLogic.view("outra", deco, null))
    }

    @Test fun pontoComSenhaFracaEhClone() {
        val v = MeshLogic.view("casa-teste", deco + ap("de:ad:be:ef:00:01", 2412, -55, caps = "[ESS]", k = false, v = false, r = false), null)!!
        assertEquals(4, v.nodes.size)
        assertEquals(1, v.weaker.size)
        assertEquals(WifiSec.OPEN, v.weaker[0].sec)
        val risks = MeshLogic.risks(v)
        assertTrue(risks[0].second)
        assertTrue(risks[0].first.contains("senha mais fraca"))
        assertTrue(MeshLogic.rows(v).any { it.second.contains("⚠️ senha mais fraca") })
    }

    @Test fun pontoQueFalaDiferente() {
        // mesmo nome e mesma senha, mas sem 11k/v/r como os pontos do Deco: outro roteador imitando
        val v = MeshLogic.view("casa-teste", deco + ap("de:ad:be:ef:00:01", 2412, -55, k = false, v = false, r = false), null)!!
        assertEquals(1, v.odd.size)
        assertEquals(listOf("de:ad:be:ef:00:01"), v.odd[0].bssids)
        assertFalse(MeshLogic.risks(v)[0].second)
        // sem "língua" comum (cada um de um jeito, ou nenhum fala nada): ninguém destoa
        val plain = deco.map { it.copy(k = false, v = false, r = false) }
        assertTrue(MeshLogic.view("casa-teste", plain + ap("de:ad:be:ef:00:01", 2412, -55, k = false, v = false, r = false), null)!!.odd.isEmpty())
    }

    @Test fun pontoNovoELembranca() {
        val first = MeshLogic.view("casa-teste", deco, null)!!
        assertTrue(first.nodes.none { it.new })
        val known = MeshLogic.remember(emptySet(), first)
        assertEquals(3, known.size)
        val again = MeshLogic.view("casa-teste", deco + ap("00:11:22:ac:00:00", 2412, -80), null, known)!!
        assertEquals(1, again.nodes.count { it.new })
        assertTrue(MeshLogic.rows(again).any { it.second.endsWith(" · novo") })
        // ponto novo sozinho não é risco
        assertTrue(MeshLogic.risks(again).isEmpty())
        assertEquals(4, MeshLogic.remember(known, again).size)
    }

    @Test fun leituraDoAnuncio() {
        assertNotNull(MeshLogic.bytes("00:11:22:AA:10:40"))
        assertNull(MeshLogic.bytes("02:00:00:00:00"))
        assertNull(MeshLogic.unitKey("lixo"))
        assertEquals(MeshLogic.unitKey("00:11:22:aa:10:40"), MeshLogic.unitKey("02:11:22:aa:10:47"))
        assertFalse(MeshLogic.unitKey("00:11:22:aa:10:40") == MeshLogic.unitKey("00:11:22:aa:10:48"))
        assertTrue(MeshLogic.hasK(listOf(0, 1, 70)))
        assertTrue(MeshLogic.hasR(listOf(54)))
        assertTrue(MeshLogic.hasV(byteArrayOf(0, 0, 0x08)))
        assertFalse(MeshLogic.hasV(byteArrayOf(0, 0, 0x04)))
        assertFalse(MeshLogic.hasV(null))
        assertTrue(MeshLogic.isEasyMesh(byteArrayOf(0x50, 0x6f, 0x9a.toByte(), 0x1b, 0x06)))
        assertFalse(MeshLogic.isEasyMesh(byteArrayOf(0x50, 0x6f, 0x9a.toByte(), 0x09)))
        val m = MeshLogic.view("casa-teste", deco.map { it.copy(easyMesh = true) }, null)!!
        assertTrue(MeshLogic.rows(m).last().second.endsWith("· EasyMesh"))
    }
}
