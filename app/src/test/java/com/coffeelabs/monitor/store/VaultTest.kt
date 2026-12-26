package com.coffeelabs.monitor.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Random
import javax.crypto.spec.SecretKeySpec

class VaultTest {
    private val master = SecretKeySpec(ByteArray(32) { (it * 7 + 1).toByte() }, "AES")
    private fun bytes(n: Int, seed: Long = 1) = ByteArray(n).also { Random(seed).nextBytes(it) }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun sealed(data: ByteArray): File = File.createTempFile("vault", ".bin").apply {
        deleteOnExit()
        outputStream().use { assertEquals(sha(data), VaultCrypto.seal(ByteArrayInputStream(data), data.size.toLong(), it, master)) }
    }
    private fun expectCorrupt(block: () -> Unit) { try { block(); fail("devia ter recusado") } catch (e: VaultCrypto.Corrupt) { } }

    @Test fun guardaEDevolveIgualEmVariosTamanhos() {
        for (n in listOf(0, 1, 1000, VaultCrypto.CHUNK - 1, VaultCrypto.CHUNK, VaultCrypto.CHUNK + 1, 3 * VaultCrypto.CHUNK + 12345)) {
            val data = bytes(n, n.toLong())
            val f = sealed(data)
            assertEquals(VaultCrypto.sealedSize(n.toLong()), f.length())
            VaultCrypto.Reader(f, master).use { r ->
                assertEquals(n.toLong(), r.size)
                val out = ByteArrayOutputStream()
                assertEquals(sha(data), r.copyTo(out))
                assertTrue(data.contentEquals(out.toByteArray()))
                assertEquals(sha(data), r.sha256())
            }
            // o arquivo cifrado não contém o original
            if (n >= 1000) assertFalse(String(f.readBytes(), Charsets.ISO_8859_1).contains(String(data.copyOfRange(100, 140), Charsets.ISO_8859_1)))
        }
    }

    @Test fun leQualquerTrechoParaOVideoAvancar() {
        val data = bytes(2 * VaultCrypto.CHUNK + 5000, 9)
        VaultCrypto.Reader(sealed(data), master).use { r ->
            val rnd = Random(3)
            repeat(200) {
                val pos = rnd.nextInt(data.size)
                val buf = ByteArray(1 + rnd.nextInt(70_000))
                val n = r.readAt(pos.toLong(), buf, 0, buf.size)
                assertTrue(n in 1..buf.size)
                assertTrue(data.copyOfRange(pos, pos + n).contentEquals(buf.copyOfRange(0, n)))
            }
            assertEquals(-1, r.readAt(data.size.toLong(), ByteArray(10), 0, 10))
            assertEquals(0, r.readAt(0, ByteArray(10), 0, 0))
        }
    }

    @Test fun recusaArquivoAlteradoCortadoOuDeOutraChave() {
        val data = bytes(2 * VaultCrypto.CHUNK + 777, 5)
        val good = sealed(data).readBytes()
        fun file(b: ByteArray) = File.createTempFile("vault", ".bad").apply { deleteOnExit(); writeBytes(b) }
        // um byte trocado no meio
        expectCorrupt { VaultCrypto.Reader(file(good.clone().also { it[VaultCrypto.HEADER + 5000] = (it[VaultCrypto.HEADER + 5000] + 1).toByte() }), master).use { it.sha256() } }
        // final cortado, e um pedaço inteiro a menos
        expectCorrupt { VaultCrypto.Reader(file(good.copyOf(good.size - 1)), master).use { it.sha256() } }
        expectCorrupt { VaultCrypto.Reader(file(good.copyOf(VaultCrypto.HEADER + VaultCrypto.CHUNK + 16)), master).use { it.sha256() } }
        // pedaços trocados de lugar
        val step = VaultCrypto.CHUNK + 16
        val swapped = good.clone().also { System.arraycopy(good, VaultCrypto.HEADER + step, it, VaultCrypto.HEADER, step); System.arraycopy(good, VaultCrypto.HEADER, it, VaultCrypto.HEADER + step, step) }
        expectCorrupt { VaultCrypto.Reader(file(swapped), master).use { it.sha256() } }
        // tamanho mexido no cabeçalho, chave errada, arquivo que não é do cofre
        expectCorrupt { VaultCrypto.Reader(file(good.clone().also { it[16] = (it[16] + 1).toByte() }), master) }
        expectCorrupt { VaultCrypto.Reader(file(good), SecretKeySpec(ByteArray(32) { 9 }, "AES")) }
        expectCorrupt { VaultCrypto.Reader(file("não é do cofre, é só um texto qualquer bem comprido para passar do tamanho do cabeçalho do arquivo".toByteArray()), master) }
        // origem que mente o tamanho
        expectCorrupt { VaultCrypto.seal(ByteArrayInputStream(data), data.size - 10L, ByteArrayOutputStream(), master) }
        try { VaultCrypto.seal(ByteArrayInputStream(data), data.size + 10L, ByteArrayOutputStream(), master); fail() } catch (e: java.io.EOFException) { }
    }

    @Test fun doisArquivosIguaisFicamDiferentesNoDisco() {
        val data = bytes(5000)
        assertFalse(sealed(data).readBytes().contentEquals(sealed(data).readBytes()))
        val small = VaultCrypto.sealSmall("índice".toByteArray(), master, "index")
        assertEquals("índice", String(VaultCrypto.openSmall(small, master, "index")))
        expectCorrupt { VaultCrypto.openSmall(small, master, "thumb") }                       // rótulo errado
        expectCorrupt { VaultCrypto.openSmall(small.clone().also { it[14] = (it[14] + 1).toByte() }, master, "index") }
        expectCorrupt { VaultCrypto.openSmall(ByteArray(5), master, "index") }
    }

    @Test fun gavetas() {
        var v = VaultIndex()
        assertEquals(listOf("Documentos", "Fotos", "Vídeos", "Outros", "Senhas"), v.drawers.map { it.name })
        v = v.withDrawer("  Viagem\n2026 ")!!
        val trip = v.drawers.last().id
        assertEquals("Viagem 2026", v.drawer(trip)!!.name)
        assertNull(v.withDrawer("viagem 2026"))                     // repetida
        assertNull(v.withDrawer("   "))
        assertNull(v.renamed(trip, "Fotos"))
        v = v.renamed(trip, "Japão")!!
        // arquivo vai para a gaveta do tipo quando a pedida não existe
        val blob = "0123456789abcdef0123456789abcdef"
        val (v1, photo) = v.added(999, "IMG_1.jpg", "image/jpeg", 2_000_000, 10, blob, "aa", true)
        assertEquals(VaultIndex.PHOTOS, photo.drawer); assertEquals(VaultKind.PHOTO, photo.kind)
        val (v2, again) = v1.added(VaultIndex.PHOTOS, "img_1.JPG", "image/jpeg", 1, 11, blob, "bb", false)
        assertEquals("img_1 (2).JPG", again.name)
        val (v3, vid) = v2.added(trip, "../../etc/passwd\n.mp4", "", 5_000_000_000, 12, blob, "cc", false)
        assertEquals("passwd .mp4", vid.name); assertEquals(VaultKind.VIDEO, vid.kind); assertEquals(trip, vid.drawer)
        assertEquals(2, v3.count(VaultIndex.PHOTOS)); assertEquals(2_000_001L, v3.bytes(VaultIndex.PHOTOS))
        assertEquals(listOf(again.id, photo.id), v3.inDrawer(VaultIndex.PHOTOS).map { it.id })   // mais novo primeiro
        assertNull(v3.withoutDrawer(trip))                          // tem arquivo: não some
        assertNull(v3.withoutDrawer(VaultIndex.DOCS))               // gaveta fixa
        val v4 = v3.moved(vid.id, VaultIndex.VIDEOS)!!
        assertEquals(VaultIndex.VIDEOS, v4.item(vid.id)!!.drawer)
        assertNull(v4.moved(vid.id, 12345))
        val v5 = v4.withoutDrawer(trip)!!
        assertNull(v5.drawer(trip))
        assertEquals(v5, VaultIndex.fromJson(v5.toJson()))
        assertEquals(2, v5.removed(photo.id).items.size)
        assertEquals("4.7 GB".replace('.', ','), VaultIndex.size(5_000_000_000))
        assertEquals(VaultKind.DOC, VaultIndex.kindOf("application/pdf", "x"))
        assertEquals(VaultKind.DOC, VaultIndex.kindOf("application/octet-stream", "contrato.PDF"))
        assertEquals(VaultKind.OTHER, VaultIndex.kindOf("", "arquivo.zip"))
        // índice com nome de arquivo malicioso é ignorado
        val bad = v5.toJson().replace(blob, "../../../databases/x")
        assertTrue(VaultIndex.fromJson(bad).items.isEmpty())
    }

    @Test fun buscaPeloNomeSemAcentoNemMaiuscula() {
        var v = VaultIndex()
        val b = "0123456789abcdef0123456789abcdef"
        v = v.added(VaultIndex.DOCS, "Contrato Aluguel 2026.pdf", "application/pdf", 10, 1, b, "", false).first
        v = v.added(VaultIndex.PHOTOS, "Férias na praia.jpg", "image/jpeg", 10, 2, b, "", false).first
        v = v.added(VaultIndex.PHOTOS, "praia_noite.jpg", "image/jpeg", 10, 3, b, "", false).first
        assertEquals(listOf("praia_noite.jpg", "Férias na praia.jpg"), v.search("PRAIA").map { it.name })
        assertEquals(listOf("Férias na praia.jpg"), v.search("ferias praia").map { it.name })
        assertEquals(listOf("Contrato Aluguel 2026.pdf"), v.search("aluguel 2026").map { it.name })
        assertTrue(v.search("praia", VaultIndex.DOCS).isEmpty())
        assertTrue(v.search("   ").isEmpty())
        assertTrue(v.search("carro").isEmpty())
    }

    @Test fun trancaSozinhaDepoisDeDoisMinutosParado() {
        val t0 = 1_000_000L
        assertFalse(VaultIndex.idle(t0 + 119_000, t0, busy = false, picking = false))
        assertTrue(VaultIndex.idle(t0 + 120_000, t0, busy = false, picking = false))
        // no meio de um trabalho ou com o seletor aberto, não tranca
        assertFalse(VaultIndex.idle(t0 + 600_000, t0, busy = true, picking = false))
        assertFalse(VaultIndex.idle(t0 + 600_000, t0, busy = false, picking = true))
    }

    @Test fun fotoEmTelaCheiaNaResolucaoInteira() {
        // 12 MP cabe inteira; 50 MP é reduzida só na tela, mantendo a proporção; nunca aumenta
        assertEquals(4000 to 3000, VaultIndex.fit(4000, 3000, VaultIndex.FULL_PX))
        assertEquals(4096 to 3072, VaultIndex.fit(8160, 6120, VaultIndex.FULL_PX))
        assertEquals(3072 to 4096, VaultIndex.fit(6120, 8160, VaultIndex.FULL_PX))
        assertEquals(640 to 480, VaultIndex.fit(640, 480, VaultIndex.FULL_PX))
        // panorama muito comprido: o lado menor nunca vira zero
        assertEquals(4096 to 1, VaultIndex.fit(40_000, 4, VaultIndex.FULL_PX))
        assertEquals(0 to 0, VaultIndex.fit(0, 0, VaultIndex.FULL_PX))
    }
}
