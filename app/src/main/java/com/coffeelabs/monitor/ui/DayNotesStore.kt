package com.coffeelabs.monitor.ui

import android.content.Context
import android.util.AtomicFile
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.ui.DayNotesLogic.Note
import java.io.File
import java.time.LocalDate

/**
 * Onde as notas do calendário ficam (1.82.0): um arquivo só deste app, cifrado com AES-256-GCM por uma chave do
 * cofre do Android (Keystore) que nunca sai do chip de segurança. O app já não entra em backup do Android, e este
 * arquivo não entra no backup do Drive do Hélio. Se a chave sumir (ex.: celular restaurado), as notas antigas não
 * abrem mais e a lista começa vazia: nada é mostrado pela metade.
 */
object DayNotesStore {
    private const val FILE = "notas_calendario.bin"
    private val AAD = "helio-notas-calendario-v1".toByteArray()
    private val sealer by lazy { KeystoreSealer("helio_notas_calendario") }
    private val LOCK = Any()

    private fun file(ctx: Context) = AtomicFile(File(ctx.applicationContext.filesDir, FILE))

    /** Lê e já tira os dias antigos com tudo feito. Chamar fora da linha da tela. */
    fun load(ctx: Context): Map<String, List<Note>> = synchronized(LOCK) {
        val f = file(ctx)
        if (!f.baseFile.exists()) return emptyMap()
        val plain = runCatching { sealer.open(f.readFully(), AAD) }.getOrNull() ?: return emptyMap()
        DayNotesLogic.prune(DayNotesLogic.decode(String(plain, Charsets.UTF_8)), LocalDate.now())
    }

    /** Guarda tudo de novo (o arquivo é pequeno: no máximo uns poucos KB). Chamar fora da linha da tela. */
    fun save(ctx: Context, all: Map<String, List<Note>>) = synchronized(LOCK) {
        val f = file(ctx)
        if (all.isEmpty()) { f.delete(); return }
        val sealed = sealer.seal(DayNotesLogic.encode(all).toByteArray(Charsets.UTF_8), AAD)
        val out = f.startWrite()
        try {
            out.write(sealed)
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }
}
