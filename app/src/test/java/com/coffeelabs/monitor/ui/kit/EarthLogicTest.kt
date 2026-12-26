package com.coffeelabs.monitor.ui.kit

import com.coffeelabs.monitor.ui.kit.EarthLogic.Cam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** 2.5.0: as contas da Terra do chat Earth. */
class EarthLogicTest {

    @Test fun oLugarDebaixoDoDedo() {
        val c = Cam(-12.0, -48.0, 1.0)
        val mid = EarthLogic.place(c, 0f, 0f, 400f)!!
        assertEquals(-12.0, mid.first, 1e-6); assertEquals(-48.0, mid.second, 1e-6)
        // para cima é norte e para a direita é leste
        assertTrue(EarthLogic.place(c, 0f, -100f, 400f)!!.first > -12)
        assertTrue(EarthLogic.place(c, 100f, 0f, 400f)!!.second > -48)
        assertNull(EarthLogic.place(c, 410f, 0f, 400f))
    }

    @Test fun oZoomFicaDebaixoDosDedos() {
        val c = Cam(-12.0, -48.0, 2.0)
        val before = EarthLogic.place(c, 90f, -60f, 400f * 2)!!
        val z = EarthLogic.zoomAt(c, 1.6, 90f, -60f, 400f)
        assertEquals(3.2, z.z, 1e-6)
        val after = EarthLogic.place(z, 90f, -60f, (400 * z.z).toFloat())!!
        assertEquals(before.first, after.first, 0.05); assertEquals(before.second, after.second, 0.05)
        assertEquals(EarthLogic.MAX_Z, EarthLogic.zoomAt(c, 99.0, 0f, 0f, 400f).z, 0.0)
        assertEquals(EarthLogic.MIN_Z, EarthLogic.zoomAt(c, 0.001, 0f, 0f, 400f).z, 0.0)
    }

    @Test fun oDedoLevaATerraENaoPassaDosPolos() {
        val c = EarthLogic.drag(Cam(0.0, 179.5, 1.0), -100f, 0f, 400f)
        assertTrue(c.lon in -180.0..-160.0) // deu a volta
        assertEquals(85.0, EarthLogic.drag(Cam(80.0, 0.0, 1.0), 0f, 900f, 400f).lat, 0.0)
    }

    @Test fun oVooVaiPeloCaminhoCurtoEChegaNoLugar() {
        val a = Cam(0.0, 170.0, 1.0)
        val b = Cam(10.0, -170.0, 9.0)
        val m = EarthLogic.fly(a, b, 0.5)
        assertTrue(abs(m.lon) > 170)
        assertEquals(3.0, m.z, 0.01) // no meio do caminho, o meio do zoom (em vezes)
        val e = EarthMotion().apply { flyTo(b, 500) }
        var n = 0
        while (e.busy && n++ < 1000) e.step(0.016f)
        assertEquals(b.lat, e.cam.lat, 1e-9); assertEquals(b.z, e.cam.z, 1e-9)
        assertTrue(n in 25..40)
    }

    @Test fun oEmbaloParaEAMaoSegura() {
        val e = EarthMotion()
        e.grab(); assertTrue(e.busy)
        e.release(1500f, 0f, 400f)
        val lon = e.cam.lon
        var n = 0
        while (e.busy && n++ < 2000) e.step(0.016f)
        assertTrue("para sozinha", n < 600)
        assertTrue(e.cam.lon != lon)
        e.release(0f, 0f, 400f); assertFalse(e.busy)
        e.spin(6.0); assertTrue(e.busy); e.step(1f)
        e.grab(); e.release(0f, 0f, 400f); assertFalse(e.busy)
        e.wantReal = false
        repeat(200) { e.step(0.016f) }
        assertEquals(0f, e.real, 0f); assertFalse(e.busy)
    }

    @Test fun oSolNaHoraCerta() {
        // 25/12/2026 23:15 UTC: noite em São Paulo, dia em Tóquio
        val t = 1_798_240_500_000L
        assertTrue(EarthLogic.sun(-23.55, -46.63, t) < -0.1)
        assertTrue(EarthLogic.sun(35.7, 139.7, t) > 0.05)
    }

    @Test fun osBlocosCertosParaATela() {
        // globo inteiro num celular comum: o mapa do globo já basta
        assertEquals(0, EarthLogic.level(500.0, -12.0))
        assertNull(EarthLogic.window(EarthLogic.HOME, 500.0, 1080, 2340))
        assertEquals(0, EarthLogic.level(9000.0, 84.5))
        assertEquals(5, EarthLogic.level(900.0, 0.0)); assertEquals(7, EarthLogic.level(11_000.0, 0.0))
        for (z in listOf(1.8, 3.0, 5.0, 9.0, 14.0)) for (lat in listOf(-80.0, -23.0, 0.0, 46.0, 80.0)) {
            val w = EarthLogic.window(Cam(lat, 179.0, z), 500 * z, 1080, 2340)!!
            assertTrue(w.y0 >= 0 && w.y0 + w.rows <= w.world)
            assertTrue((0 until w.cols).all { w.x(it) in 0 until w.world })
            // nunca mais que o dobro da tela, nem menos da metade (fora o último nível)
            val m = EarthLogic.magnify(500 * z, lat, w.level)
            assertTrue("$z $lat $m", w.level == 5 || w.level == 7 || m in 0.85..1.9)
        }
    }

    @Test fun seAPesarDesenhaMenorEDepoisVolta() {
        assertTrue(EarthLogic.scale(1f, 40f) < 1f)
        assertEquals(0.55f, EarthLogic.scale(0.55f, 90f), 0f)
        assertEquals(1f, EarthLogic.scale(1f, 8f), 0f)
        assertEquals(0.7f, EarthLogic.scale(0.7f, 18f), 0f)
    }

    /** Os arquivos do mapa que vão no APK: o índice abre, o nível 5 é completo e cada bloco é um webp. */
    @Test fun osArquivosDoMapaEstaoInteiros() {
        val dir = listOf(File("src/main/assets/earth"), File("app/src/main/assets/earth")).first { it.exists() }
        for (k in listOf("d", "n")) for (z in 5..7) {
            val f = File(dir, "$k$z.bin")
            java.io.RandomAccessFile(f, "r").use { r ->
                val head = ByteArray(EarthIndex.HEAD).also { r.readFully(it) }
                val len = EarthIndex.length(head)
                r.seek(0)
                val ix = EarthIndex.read(ByteArray(len).also { r.readFully(it) })
                assertTrue(ix.size > 100)
                val world = 1 shl (z - 1)
                if (z == 5) for (y in 0 until world) for (x in 0 until world) assertNotNull("$k$z $x $y", ix.find(x, y))
                var end = 0L
                for (y in 0 until world) for (x in 0 until world) ix.find(x, y)?.let { (at, n) ->
                    end = maxOf(end, at + n)
                    if ((x + y) % 7 == 0) { r.seek(at); assertEquals(0x52494646, r.readInt()) }
                }
                assertEquals(f.length(), end)
                assertNull(ix.find(world, 0))
            }
        }
    }

    @Test fun oShaderEUmSo() {
        val s = EarthShader.SRC
        assertEquals(1, Regex("half4 main\\(").findAll(s).count())
        assertEquals(s.count { it == '{' }, s.count { it == '}' })
        assertFalse(Regex("\\b(vec[234]|mat2|texture|precision)\\b|\\$").containsMatchIn(s))
        // o Android põe um "u" na frente do nome dos parâmetros: dois nomes não podem virar o mesmo
        val names = Regex("uniform \\w+ (\\w+);").findAll(s).map { it.groupValues[1] }.toList()
        assertEquals(names.size, names.map { it.removePrefix("u") }.toSet().size)
    }
}
