package com.coffeelabs.monitor.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** Mesma cifra do celular (AES-GCM, IV de 12 bytes na frente), com a chave na memória em vez do Keystore. */
private class SoftSealer : Sealer {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    override fun seal(plain: ByteArray, aad: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        c.updateAAD(aad)
        return iv + c.doFinal(plain)
    }
    override fun open(sealed: ByteArray, aad: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
        c.updateAAD(aad)
        return c.doFinal(sealed, 12, sealed.size - 12)
    }
}

class QuarantineTest {
    private val tmp: File = Files.createTempDirectory("helio-q").toFile()
    private val storage = File(tmp, "sdcard").apply { mkdirs() }
    private var now = 1_700_000_000_000L
    private val sealer = SoftSealer()
    private val q = Quarantine(File(tmp, "quarentena"), sealer) { now }

    private fun file(rel: String, size: Int): Pair<File, ByteArray> {
        val bytes = ByteArray(size).also { SecureRandom().nextBytes(it) }
        val f = File(storage, rel).apply { parentFile?.mkdirs(); writeBytes(bytes) }
        return f to bytes
    }

    @Test fun apagaGuardaCifradoERestaura() {
        // tamanhos que pegam as bordas dos pedaços de 1 MB
        for (size in listOf(0, 1, Quarantine.CHUNK - 1, Quarantine.CHUNK, Quarantine.CHUNK + 1, 3 * Quarantine.CHUNK + 77)) {
            val (f, bytes) = file("Download/teste-$size.bin", size)
            val item = q.put(f, "Download/teste-$size.bin").getOrThrow()
            assertFalse("o original some depois da cópia conferida", f.exists())
            assertEquals(size.toLong(), item.size)
            assertEquals("teste-$size.bin", q.list().first { it.id == item.id }.name)
            // nada do nome nem do conteúdo fica legível na quarentena
            val raw = File(tmp, "quarentena/${item.id}").walkTopDown().filter { it.isFile }.map { it.readBytes() }.toList()
            assertTrue(raw.none { String(it, Charsets.ISO_8859_1).contains("teste-$size") })
            if (size >= 64) assertTrue(raw.none { r -> r.size >= 64 && String(r, Charsets.ISO_8859_1).contains(String(bytes, 0, 64, Charsets.ISO_8859_1)) })
            val back = q.restore(item.id, f).getOrThrow()
            assertEquals(f, back)
            assertArrayEquals(bytes, back.readBytes())
            assertTrue(q.list().none { it.id == item.id })
        }
    }

    @Test fun restauraSemPassarPorCimaDeOutro() {
        val (f, bytes) = file("Documents/contrato.pdf", 5000)
        val item = q.put(f, "Documents/contrato.pdf").getOrThrow()
        File(storage, "Documents/contrato.pdf").writeText("outro arquivo com o mesmo nome")
        val back = q.restore(item.id, f).getOrThrow()
        assertEquals("contrato (restaurado).pdf", back.name)
        assertArrayEquals(bytes, back.readBytes())
        assertEquals("outro arquivo com o mesmo nome", f.readText())
    }

    @Test fun copiaMexidaNaoVolta() {
        val (f, _) = file("Download/a.bin", 2 * Quarantine.CHUNK + 10)
        val item = q.put(f, "Download/a.bin").getOrThrow()
        val dados = File(tmp, "quarentena/${item.id}/dados")
        // corta o último pedaço: nenhum pedaço abre como "último"
        val full = dados.readBytes()
        dados.writeBytes(full.copyOf(3 + 4 + Quarantine.CHUNK + 16 + 12))
        assertTrue(q.restore(item.id, f).isFailure)
        assertFalse("não deixa arquivo pela metade", f.exists())
        assertTrue(storage.walkTopDown().none { it.name.startsWith(".helio-restaurando") })
        // um byte trocado no meio também não passa
        full[full.size / 2] = (full[full.size / 2].toInt() xor 1).toByte()
        dados.writeBytes(full)
        assertTrue(q.restore(item.id, f).isFailure)
    }

    @Test fun somemDepoisDeSeteDias() {
        val a = q.put(file("Download/velho.txt", 10).first, "Download/velho.txt").getOrThrow()
        now += 3 * 86_400_000L
        val b = q.put(file("Download/novo.txt", 20).first, "Download/novo.txt").getOrThrow()
        now += 5 * 86_400_000L // velho: 8 dias; novo: 5 dias
        assertEquals(1 to 10L, q.purge(Quarantine.DAYS * 86_400_000L))
        assertEquals(listOf(b.id), q.list().map { it.id })
        assertFalse(q.list().any { it.id == a.id })
        assertEquals(1 to 20L, q.purge(null))
        assertTrue(q.list().isEmpty())
    }

    @Test fun falhaNaoApagaOriginal() {
        val broken = object : Sealer {
            override fun seal(plain: ByteArray, aad: ByteArray): ByteArray = sealer.seal(plain, aad)
            // a conferência falha: o original tem que ficar
            override fun open(sealed: ByteArray, aad: ByteArray): ByteArray = throw javax.crypto.AEADBadTagException("x")
        }
        val (f, bytes) = file("Download/importante.pdf", 4000)
        val r = Quarantine(File(tmp, "q2"), broken) { now }.put(f, "Download/importante.pdf")
        assertTrue(r.isFailure)
        assertArrayEquals(bytes, f.readBytes())
        assertTrue(File(tmp, "q2").listFiles().orEmpty().isEmpty())
    }
}
