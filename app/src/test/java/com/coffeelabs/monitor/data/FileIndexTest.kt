package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.FileIndex.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileIndexTest {
    private val day = 86_400_000L
    private val now = 1_700_000_000_000L

    @Test fun comparaFotos() {
        val old = listOf(Entry("DCIM/Camera/a.jpg", 100, 1), Entry("Download/b.pdf", 200, 2), Entry("Music/c.mp3", 300, 3))
        val new = listOf(Entry("DCIM/Camera/a.jpg", 100, 1), Entry("Download/b.pdf", 250, 9), Entry("Download/d.apk", 50, 10))
        val d = FileIndex.diff(old, new)
        assertEquals(listOf("Download/d.apk"), d.added.map { it.rel })
        assertEquals(listOf("Download/b.pdf"), d.changed.map { it.rel })
        assertEquals(listOf("Music/c.mp3"), d.removed.map { it.rel })
        assertTrue(FileIndex.diff(old, old).isEmpty)
    }

    @Test fun guardaEDevolveNomesEstranhos() {
        val list = listOf(Entry("Download/com\ttab.txt", 1, 2), Entry("Download/linha\nnova.txt", 3, 4), Entry("Documents/barra\\invertida.pdf", 5, 6), Entry("WhatsApp/ação é ü.jpg", 7, 8))
        assertEquals(list, FileIndex.decode(FileIndex.encode(list)))
        assertTrue(FileIndex.decode("lixo").isEmpty())
    }

    @Test fun avisaProgramaForaDosDownloads() {
        val apkNoDownload = FileIndex.Diff(listOf(Entry("Download/app.apk", 1, 1)), emptyList(), emptyList())
        assertTrue("o vigia de downloads já avisa desse", FileIndex.alerts(apkNoDownload).isEmpty())
        val escondido = FileIndex.Diff(listOf(Entry("Android/media/com.x/.cache/payload.dex", 1, 1)), emptyList(), emptyList())
        val a = FileIndex.alerts(escondido).single()
        assertEquals(2, a.level)
        assertTrue(a.title, "escondido" in a.title)
        val solto = FileIndex.Diff(listOf(Entry("Documents/coisa.apk", 1, 1)), emptyList(), emptyList())
        assertEquals(1, FileIndex.alerts(solto).single().level)
        // foto nova não é aviso
        assertTrue(FileIndex.alerts(FileIndex.Diff(listOf(Entry("DCIM/Camera/x.jpg", 1, 1)), emptyList(), emptyList())).isEmpty())
    }

    @Test fun avisaQuandoMuitaCoisaSome() {
        val gone = (1..120).map { Entry("Pictures/f$it.jpg", 1000, 1) }
        val a = FileIndex.alerts(FileIndex.Diff(emptyList(), emptyList(), gone)).single()
        assertEquals("removed", a.key)
        assertTrue(a.text, "Pictures" in a.text)
        // o que o próprio Hélio mandou para a quarentena não conta
        assertTrue(FileIndex.alerts(FileIndex.Diff(emptyList(), emptyList(), gone), gone.map { it.rel }.toSet()).isEmpty())
        // um vídeo enorme apagado também conta
        assertEquals(1, FileIndex.alerts(FileIndex.Diff(emptyList(), emptyList(), listOf(Entry("Movies/filme.mkv", 3L * 1024 * 1024 * 1024, 1)))).size)
    }

    @Test fun pareceSequestroDeArquivos() {
        val gone = (1..60).map { Entry("Documents/doc$it.docx", 1000, 1) }
        val back = (1..60).map { Entry("Documents/doc$it.docx.lockd", 1010, 2) }
        val a = FileIndex.alerts(FileIndex.Diff(back, emptyList(), gone))
        assertEquals(listOf("ransom"), a.map { it.key })
        assertEquals(2, a.single().level)
        assertTrue(a.single().text, ".lockd" in a.single().text)
        // backup do WhatsApp trocando de nome não é sequestro
        val wa = (1..60).map { Entry("WhatsApp/Databases/msgstore-$it.db.crypt14", 1, 2) }
        assertTrue(FileIndex.alerts(FileIndex.Diff(wa, emptyList(), gone)).none { it.key == "ransom" })
    }

    @Test fun buscaPorNomeTipoPastaEIdade() {
        val es = listOf(
            Entry("Download/Boleto Luz Outubro.pdf", 120_000, now - 10 * day),
            Entry("Download/boleto-agua.pdf", 80_000, now - 400 * day),
            Entry("Download/jogo_mod.apk", 50_000_000, now - 200 * day),
            Entry("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/Boleto.pdf", 90_000, now - 2 * day),
            Entry("DCIM/Camera/IMG_0001.jpg", 3_000_000, now - 30 * day),
        )
        fun names(q: FileIndex.Query) = FileIndex.search(es, q, now).map { it.name }
        assertEquals(setOf("Boleto Luz Outubro.pdf", "boleto-agua.pdf", "Boleto.pdf"), names(FileIndex.Query(words = listOf("boleto"))).toSet())
        // nome exato primeiro
        assertEquals("Boleto.pdf", names(FileIndex.Query(words = listOf("boleto"))).first())
        assertEquals(listOf("Boleto.pdf"), names(FileIndex.Query(words = listOf("boleto"), folder = "whatsapp")))
        assertEquals(listOf("jogo_mod.apk"), names(FileIndex.Query(kinds = setOf(FileKind.APK))))
        assertEquals(listOf("jogo_mod.apk", "boleto-agua.pdf"), names(FileIndex.Query(folder = "Download", olderThanMs = 180 * day)))
        assertEquals(3, names(FileIndex.Query(exts = setOf("pdf"))).size)
        assertEquals("jogo_mod.apk", FileIndex.biggest(es, "download", 1).single().name)
    }

    @Test fun repetidosESemUso() {
        val es = listOf(
            Entry("DCIM/Camera/a.jpg", 2_000_000, now - 400 * day),
            Entry("Download/a.jpg", 2_000_000, now - 2 * day),
            Entry("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/A.JPG", 2_000_000, now - 3 * day),
            Entry("Download/a.jpg.bak", 2_000_000, now), // outro nome: não é repetido
            Entry("Download/icone.png", 2_000, now), Entry("Pictures/icone.png", 2_000, now), // pequeno demais
            Entry("Documents/velho.pdf", 300_000, now - 200 * day),
        )
        val d = FileIndex.duplicates(es).single()
        assertEquals("DCIM/Camera/a.jpg", d.keep.rel)
        assertEquals(2, d.copies.size)
        assertEquals(4_000_000L, d.wasted)
        // foto antiga da câmera não conta como "sem uso"
        assertEquals(listOf("Documents/velho.pdf"), FileIndex.unused(es, now).map { it.rel })
        val t = FileIndex.tidy(es, now)
        assertEquals(FileIndex.Tidy(1, 2, 4_000_000L, 1, 300_000L), t)
        assertTrue(!t.worth)
        assertTrue(FileIndex.tidy(es + Entry("Movies/x.mkv", 200_000_000, now - 300 * day), now).worth)
    }
}
