package com.coffeelabs.monitor.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

/** Cifra e confere um pedaço (AES-GCM). [aad] amarra o pedaço ao lugar dele: trocar a ordem ou cortar o fim dá erro. */
interface Sealer {
    fun seal(plain: ByteArray, aad: ByteArray): ByteArray
    fun open(sealed: ByteArray, aad: ByteArray): ByteArray
}

/**
 * Quarentena do Hélio: quando você manda apagar um arquivo, ele não some na hora.
 * O Hélio guarda uma cópia cifrada na pasta privada dele (nenhum outro app enxerga),
 * confere a cópia e só então apaga o original. Dá para restaurar por [DAYS] dias; depois some de vez.
 *
 * Formato de cada item (pasta com o id):
 * - `dados`: "ZQ1" + pedaços de até 1 MB, cada um cifrado com AAD = id|número|último?;
 * - `nome`: caminho original, tamanho e SHA-256, cifrados;
 * - `quando`: data em que entrou e tamanho (sem nome), para limpar sem precisar abrir nada.
 */
class Quarantine(private val dir: File, private val sealer: Sealer, private val clock: () -> Long = System::currentTimeMillis) {

    data class Item(val id: String, val rel: String, val size: Long, val at: Long) {
        val name: String get() = rel.substringAfterLast('/')
    }

    class NoSpace(val need: Long, val free: Long) : Exception("sem espaço para a quarentena")

    fun list(): List<Item> = dirs().mapNotNull { d -> read(d) }.sortedByDescending { it.at }

    fun size(): Long = dirs().sumOf { stamp(it)?.second ?: 0L }

    /**
     * Cifra [src] para a quarentena, confere a cópia e apaga o original.
     * Se algo falhar no meio, o original fica intacto e a cópia é descartada.
     */
    fun put(src: File, rel: String): Result<Item> = runCatching {
        require(src.isFile) { "o arquivo não existe mais" }
        val size = src.length()
        dir.mkdirs()
        val free = dir.usableSpace
        if (free in 1 until size + MARGIN) throw NoSpace(size + MARGIN, free)
        val id = newId()
        val d = File(dir, id)
        try {
            d.mkdirs()
            val sha = encrypt(src, File(d, "dados"), id)
            // confere: abre tudo de novo e compara com o que foi lido do original
            check(decrypt(File(d, "dados"), id, null) == sha) { "a cópia cifrada não bateu com o original" }
            writeSealed(File(d, "nome"), "$rel\n$size\n$sha", "nome|$id")
            val at = clock()
            File(d, "quando").writeText("$at\n$size")
            check(src.delete() || !src.exists()) { "o Android não deixou apagar o original" }
            Item(id, rel, size, at)
        } catch (e: Throwable) {
            d.deleteRecursively()
            throw e
        }
    }

    /** Devolve o arquivo para [dest] (ou "nome (restaurado).ext" se já existir outro lá). */
    fun restore(id: String, dest: File): Result<File> = runCatching {
        val d = File(dir, id)
        val meta = openSealed(File(d, "nome"), "nome|$id").split('\n')
        val sha = meta.getOrNull(2) ?: error("item da quarentena ilegível")
        var target = dest
        if (target.exists()) {
            val ext = target.extension.let { if (it.isEmpty()) "" else ".$it" }
            target = File(target.parentFile, "${target.nameWithoutExtension} (restaurado)$ext")
            var n = 2
            while (target.exists()) { target = File(dest.parentFile, "${dest.nameWithoutExtension} (restaurado $n)$ext"); n++ }
        }
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".helio-restaurando-$id")
        try {
            check(decrypt(File(d, "dados"), id, tmp) == sha) { "a cópia da quarentena está danificada" }
            check(tmp.renameTo(target)) { "não consegui gravar em ${target.parent}" }
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
        d.deleteRecursively()
        target
    }

    /** Apaga de vez (tudo, ou só o que entrou há mais de [olderThanMs]). Devolve (quantos, bytes). */
    fun purge(olderThanMs: Long? = null): Pair<Int, Long> {
        val now = clock()
        var n = 0
        var bytes = 0L
        for (d in dirs()) {
            val (at, size) = stamp(d) ?: (0L to 0L)
            if (olderThanMs != null && at > 0 && now - at < olderThanMs) continue
            if (d.deleteRecursively()) { n++; bytes += size }
        }
        return n to bytes
    }

    // ---------- por dentro ----------

    private fun dirs(): List<File> = dir.listFiles()?.filter { it.isDirectory && File(it, "quando").isFile }.orEmpty()

    private fun stamp(d: File): Pair<Long, Long>? = runCatching {
        val l = File(d, "quando").readText().split('\n')
        l[0].toLong() to l[1].toLong()
    }.getOrNull()

    private fun read(d: File): Item? {
        val (at, size) = stamp(d) ?: return null
        val rel = runCatching { openSealed(File(d, "nome"), "nome|${d.name}").substringBefore('\n') }.getOrDefault("(nome ilegível)")
        return Item(d.name, rel, size, at)
    }

    private fun newId(): String {
        val r = ByteArray(4).also { SecureRandom().nextBytes(it) }
        return "${clock()}-" + r.joinToString("") { "%02x".format(it) }
    }

    private fun aad(id: String, i: Int, last: Boolean) = "$id|$i|${if (last) 1 else 0}".toByteArray()

    /** Cifra em pedaços. Devolve o SHA-256 do original. */
    private fun encrypt(src: File, out: File, id: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(src).use { input ->
            DataOutputStream(FileOutputStream(out).buffered()).use { o ->
                o.write(MAGIC)
                var buf = ByteArray(CHUNK)
                var n = readFully(input, buf)
                var i = 0
                while (true) {
                    val next = ByteArray(CHUNK)
                    val m = if (n == CHUNK) readFully(input, next) else 0
                    val last = m <= 0
                    val plain = if (n == buf.size) buf else buf.copyOf(n.coerceAtLeast(0))
                    md.update(plain)
                    val sealed = sealer.seal(plain, aad(id, i, last))
                    o.writeInt(sealed.size)
                    o.write(sealed)
                    if (last) break
                    buf = next; n = m; i++
                }
            }
        }
        return hex(md.digest())
    }

    /** Abre os pedaços (conferindo cada um). Grava em [to] se não for null. Devolve o SHA-256. */
    private fun decrypt(file: File, id: String, to: File?): String {
        val md = MessageDigest.getInstance("SHA-256")
        DataInputStream(FileInputStream(file).buffered()).use { input ->
            val head = ByteArray(MAGIC.size)
            input.readFully(head)
            check(head.contentEquals(MAGIC)) { "não é um arquivo da quarentena" }
            val out = to?.let { FileOutputStream(it).buffered() }
            try {
                var i = 0
                var sawLast = false
                while (!sawLast) {
                    val len = try { input.readInt() } catch (e: EOFException) { error("a cópia está incompleta") }
                    check(len in 1..(CHUNK + 1024)) { "a cópia está danificada" }
                    val sealed = ByteArray(len).also { input.readFully(it) }
                    // o último pedaço é o único marcado como "último": se cortarem o fim, nenhum abre como último
                    val plain = runCatching { sealer.open(sealed, aad(id, i, false)) }.getOrNull()
                        ?: sealer.open(sealed, aad(id, i, true)).also { sawLast = true }
                    md.update(plain)
                    out?.write(plain)
                    i++
                }
                check(input.read() == -1) { "a cópia tem dados a mais" }
            } finally {
                out?.close()
            }
        }
        return hex(md.digest())
    }

    private fun writeSealed(f: File, text: String, aad: String) = f.writeBytes(sealer.seal(text.toByteArray(), aad.toByteArray()))
    private fun openSealed(f: File, aad: String) = String(sealer.open(f.readBytes(), aad.toByteArray()))

    private fun readFully(input: FileInputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val r = input.read(buf, off, buf.size - off)
            if (r < 0) break
            off += r
        }
        return off
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    companion object {
        const val DAYS = 7L
        const val CHUNK = 1 shl 20
        /** Folga de espaço que sempre sobra no celular depois de pôr algo na quarentena. */
        const val MARGIN = 300L * 1024 * 1024
        private val MAGIC = "ZQ1".toByteArray()
    }
}
