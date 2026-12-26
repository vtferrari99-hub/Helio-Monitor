package com.coffeelabs.monitor.store

import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Motor de cifra do cofre, feito para arquivo grande (foto e vídeo):
 *  - AES-256-GCM em pedaços de 1 MB. Cada arquivo tem uma chave própria, guardada no começo dele
 *    embrulhada pela chave mestra do cofre.
 *  - Cada pedaço é conferido sozinho, e leva junto o número dele, o total de pedaços e o tamanho do arquivo.
 *    Trocar a ordem, cortar o final ou alterar um byte faz a leitura falhar em vez de devolver lixo.
 *  - Dá para ler qualquer pedaço direto ([Reader]): é o que deixa o vídeo tocar e avançar sem nunca
 *    existir uma cópia aberta no disco.
 * Só usa a biblioteca padrão de cifra (sem Android), para dar para testar.
 *
 * Formato: "ZVLT" | versão (1) | tamanho do pedaço (4) | tamanho do arquivo (8) | nonce (12) | chave do arquivo cifrada (48)
 *          | pedaços: cada um com até 1 MB + 16 bytes de conferência.
 */
object VaultCrypto {
    const val CHUNK = 1024 * 1024
    private const val TAG = 16
    private val MAGIC = byteArrayOf('Z'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())
    private const val VERSION: Byte = 1
    const val HEADER = 4 + 1 + 4 + 8 + 12 + 32 + TAG
    private val rng = SecureRandom()

    class Corrupt(msg: String) : Exception(msg)

    fun newKey(): ByteArray = ByteArray(32).also { rng.nextBytes(it) }

    private fun aes(mode: Int, key: SecretKey, nonce: ByteArray, aad: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG * 8, nonce)); updateAAD(aad) }

    private fun chunkNonce(index: Long): ByteArray = ByteBuffer.allocate(12).putInt(0).putLong(index).array()
    private fun chunkAad(index: Long, chunks: Long, size: Long): ByteArray = ByteBuffer.allocate(24).putLong(index).putLong(chunks).putLong(size).array()
    private fun headAad(chunk: Int, size: Long): ByteArray = ByteBuffer.allocate(17).put(MAGIC).put(VERSION).putInt(chunk).putLong(size).array()

    fun chunks(size: Long): Long = if (size == 0L) 0 else (size + CHUNK - 1) / CHUNK

    /** Tamanho do arquivo cifrado para um original de [size] bytes. */
    fun sealedSize(size: Long): Long = HEADER + size + chunks(size) * TAG

    private fun readFully(input: InputStream, buf: ByteArray, len: Int): Int {
        var got = 0
        while (got < len) { val n = input.read(buf, got, len - got); if (n < 0) break; got += n }
        return got
    }

    /**
     * Cifra [input] (que precisa ter exatamente [size] bytes) em [out]. Devolve o SHA-256 do original.
     * [onBytes] recebe quanto já foi (para a barra de progresso).
     */
    fun seal(input: InputStream, size: Long, out: OutputStream, master: SecretKey, onBytes: (Long) -> Unit = {}): String {
        require(size >= 0) { "tamanho inválido" }
        val fileKey = newKey()
        val key = SecretKeySpec(fileKey, "AES")
        val nonce = ByteArray(12).also { rng.nextBytes(it) }
        val wrapped = aes(Cipher.ENCRYPT_MODE, master, nonce, headAad(CHUNK, size)).doFinal(fileKey)
        out.write(ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION).putInt(CHUNK).putLong(size).put(nonce).put(wrapped).array())
        val sha = MessageDigest.getInstance("SHA-256")
        val total = chunks(size)
        val buf = ByteArray(CHUNK)
        var done = 0L
        for (i in 0 until total) {
            val want = minOf(CHUNK.toLong(), size - done).toInt()
            if (readFully(input, buf, want) != want) throw EOFException("o arquivo acabou antes do tamanho informado")
            sha.update(buf, 0, want)
            out.write(aes(Cipher.ENCRYPT_MODE, key, chunkNonce(i), chunkAad(i, total, size)).doFinal(buf, 0, want))
            done += want
            onBytes(done)
        }
        if (input.read() >= 0) throw Corrupt("o arquivo é maior do que o tamanho informado")
        fileKey.fill(0)
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    /** Lê um arquivo cifrado, pedaço a pedaço, em qualquer ordem. Feche depois de usar. */
    class Reader(file: File, master: SecretKey) : AutoCloseable {
        private val raf = RandomAccessFile(file, "r")
        val size: Long
        private val key: SecretKey
        private val total: Long
        private var cachedIndex = -1L
        private var cached = ByteArray(0)

        init {
            try {
                val head = ByteArray(HEADER)
                if (raf.length() < HEADER) throw Corrupt("arquivo incompleto")
                raf.readFully(head)
                val b = ByteBuffer.wrap(head)
                val magic = ByteArray(4).also { b.get(it) }
                if (!magic.contentEquals(MAGIC) || b.get() != VERSION) throw Corrupt("não é um arquivo do cofre")
                val chunk = b.int
                size = b.long
                if (chunk != CHUNK || size < 0) throw Corrupt("formato desconhecido")
                val nonce = ByteArray(12).also { b.get(it) }
                val wrapped = ByteArray(32 + TAG).also { b.get(it) }
                key = try { SecretKeySpec(aes(Cipher.DECRYPT_MODE, master, nonce, headAad(chunk, size)).doFinal(wrapped), "AES") }
                catch (e: Exception) { throw Corrupt("a chave do cofre não abre este arquivo") }
                total = chunks(size)
                if (raf.length() != sealedSize(size)) throw Corrupt("arquivo cortado ou alterado")
            } catch (e: Exception) {
                raf.close()
                throw e
            }
        }

        /** O pedaço [index] decifrado e conferido. */
        @Synchronized fun chunk(index: Long): ByteArray {
            if (index == cachedIndex) return cached
            if (index < 0 || index >= total) throw Corrupt("pedaço fora do arquivo")
            val plain = minOf(CHUNK.toLong(), size - index * CHUNK).toInt()
            val enc = ByteArray(plain + TAG)
            raf.seek(HEADER + index * (CHUNK + TAG))
            raf.readFully(enc)
            val out = try { aes(Cipher.DECRYPT_MODE, key, chunkNonce(index), chunkAad(index, total, size)).doFinal(enc) }
            catch (e: Exception) { throw Corrupt("pedaço $index alterado ou danificado") }
            cachedIndex = index; cached = out
            return out
        }

        /** Como ler de um arquivo comum: copia até [len] bytes a partir de [position]. -1 = fim. */
        @Synchronized fun readAt(position: Long, buffer: ByteArray, offset: Int, len: Int): Int {
            if (position >= size) return -1
            if (len == 0) return 0
            val c = chunk(position / CHUNK)
            val from = (position % CHUNK).toInt()
            val n = minOf(len, c.size - from)
            System.arraycopy(c, from, buffer, offset, n)
            return n
        }

        /** O arquivo inteiro, em ordem, para [out]. */
        fun copyTo(out: OutputStream, onBytes: (Long) -> Unit = {}): String {
            val sha = MessageDigest.getInstance("SHA-256")
            var done = 0L
            for (i in 0 until total) { val c = chunk(i); sha.update(c); out.write(c); done += c.size; onBytes(done) }
            return sha.digest().joinToString("") { "%02x".format(it) }
        }

        /** Confere o arquivo inteiro e devolve o SHA-256 do conteúdo (sem gravar nada). */
        fun sha256(): String = copyTo(object : OutputStream() { override fun write(b: Int) {}; override fun write(b: ByteArray, off: Int, len: Int) {} })

        override fun close() { runCatching { raf.close() } }
    }

    /** Coisa pequena (índice, miniatura): cifra tudo de uma vez. */
    fun sealSmall(data: ByteArray, master: SecretKey, label: String): ByteArray {
        val nonce = ByteArray(12).also { rng.nextBytes(it) }
        return nonce + aes(Cipher.ENCRYPT_MODE, master, nonce, label.toByteArray(Charsets.UTF_8)).doFinal(data)
    }

    fun openSmall(data: ByteArray, master: SecretKey, label: String): ByteArray {
        if (data.size < 12 + TAG) throw Corrupt("arquivo incompleto")
        return try { aes(Cipher.DECRYPT_MODE, master, data.copyOfRange(0, 12), label.toByteArray(Charsets.UTF_8)).doFinal(data, 12, data.size - 12) }
        catch (e: Exception) { throw Corrupt("conteúdo alterado ou chave errada") }
    }
}
