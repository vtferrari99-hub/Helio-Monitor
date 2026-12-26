package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.web.DriveClient
import java.security.MessageDigest

/**
 * O que o backup faz, sem Android (para dar para testar no computador):
 *  - só envia quando há algo guardado e algo mudou desde a última cópia;
 *  - cada envio é um arquivo NOVO; ficam as 3 últimas cópias (uma cópia ruim nunca apaga a boa);
 *  - o que sobe é sempre o texto cifrado com a senha do backup.
 */
object BackupPlan {
    const val KEEP = 3

    sealed class Outcome {
        /** Nada guardado nos chats: não há o que copiar. */
        object Empty : Outcome()
        /** Igual à última cópia: não enviou nada. */
        object Same : Outcome()
        data class Sent(val digest: String, val bytes: Int, val kept: Int, val removed: Int) : Outcome()
    }

    /** Tem alguma fala ou lembrança guardada? */
    fun worth(book: ChatBook): Boolean = book.rooms.any { it.id != ChatBook.GERAL && (it.facts.isNotEmpty() || it.log.isNotEmpty()) }

    fun digest(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun run(drive: DriveClient, book: ChatBook, key: ByteArray, salt: ByteArray, lastDigest: String?, now: Long, iterations: Int = BackupCrypto.ITERATIONS): Outcome {
        if (!worth(book)) return Outcome.Empty
        val json = book.toJson()
        val d = digest(json)
        if (d == lastDigest) return Outcome.Same
        val data = BackupCrypto.seal(json, key, salt, iterations)
        // confere antes de enviar: o que vai subir abre de volta com a mesma chave?
        check(BackupCrypto.open(data, key) == json) { "a cópia não abriu de volta" }
        val sent = drive.upload(data, now)
        // só depois do envio dar certo é que as cópias antigas saem
        val all = drive.list()
        var removed = 0
        all.filter { it.id != sent.id }.drop(KEEP - 1).forEach { if (runCatching { drive.delete(it.id) }.isSuccess) removed++ }
        return Outcome.Sent(d, data.size, maxOf(1, all.size - removed), removed)
    }

    /** Baixa a cópia mais nova e abre com a senha. Devolve os chats, a chave e o sal. */
    fun restore(drive: DriveClient, pass: CharArray): Restored {
        val newest = drive.list().firstOrNull() ?: throw BackupCrypto.BadBackup("Não há nenhuma cópia do Hélio no seu Drive.")
        val data = drive.download(newest.id)
        val (json, key, salt) = BackupCrypto.openWithPass(data, pass)
        val book = runCatching { ChatBook.fromJson(json) }.getOrElse { throw BackupCrypto.BadBackup("A cópia abriu, mas o conteúdo está estranho.") }
        return Restored(book, key, salt, BackupCrypto.params(data).second, newest.created, digest(book.toJson()))
    }

    class Restored(val book: ChatBook, val key: ByteArray, val salt: ByteArray, val iterations: Int, val created: String, val digest: String)
}
