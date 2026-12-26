package com.coffeelabs.monitor.guard

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.coffeelabs.monitor.brain.NoticeBook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * O cartão "Notificações do Hélio" (1.56.0): todo aviso que o Hélio dá fica aqui até você apagar.
 * - Arquivo cifrado (AES-GCM) com uma chave do chip de segurança. Nunca sai do aparelho (fora do backup do Google
 *   e da cópia para celular novo; não vai para o Drive).
 * - Com a trava acionada ([com.coffeelabs.monitor.brain.ChatVault.locked]) os avisos continuam chegando, mas a tela
 *   não mostra nada até a digital destrancar as memórias.
 * - Quem avisa chama [add] de qualquer lugar (serviço, alarme, tela). [version] muda a cada mudança, para a tela atualizar.
 */
object HelioNotices {
    private const val ALIAS = "helio_avisos_cartao"
    private fun file(ctx: Context) = File(File(ctx.filesDir, "helio").apply { mkdirs() }, "avisos.bin")

    private var cache: NoticeBook? = null

    private val _version = MutableStateFlow(0L)
    /** Muda a cada aviso novo, apagado ou visto, e quando a trava tranca ou destranca. */
    val version: StateFlow<Long> = _version

    /** A trava trancou ou destrancou: a tela lê de novo. */
    fun poke() { _version.value = _version.value + 1 }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    /** Lê o cartão. Arquivo ilegível: guarda uma cópia (.ruim) e recomeça vazio, sem travar o app. */
    @Synchronized fun load(ctx: Context): NoticeBook {
        cache?.let { return it }
        val f = file(ctx)
        val book = if (!f.exists()) NoticeBook() else runCatching {
            val all = f.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            NoticeBook.fromJson(String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8))
        }.getOrElse {
            runCatching { f.copyTo(File(f.parentFile, "avisos.ruim"), overwrite = true) }
            NoticeBook()
        }
        cache = book
        return book
    }

    /** Muda o cartão e grava (arquivo temporário + troca, para nunca ficar pela metade). Só grava se mudou. */
    @Synchronized fun update(ctx: Context, change: (NoticeBook) -> NoticeBook): NoticeBook {
        val old = load(ctx)
        val next = runCatching { change(old) }.getOrDefault(old)
        if (next == old) return old
        val saved = runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val data = c.iv + c.doFinal(next.toJson().toByteArray(Charsets.UTF_8))
            val f = file(ctx)
            val tmp = File(f.parentFile, "avisos.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(f)) { f.writeBytes(data); tmp.delete() }
        }.isSuccess
        // sem gravar, nada vai para a tela (ela mostraria um aviso que some ao reabrir o app)
        if (!saved) return old
        cache = next
        poke()
        return next
    }

    /** Um aviso novo do Hélio. [tone]: 0 informação, 1 atenção, 2 risco. Nunca derruba quem avisou. */
    fun add(ctx: Context, key: String, title: String, text: String, tone: Int, alertId: Long = 0) {
        // 1.106.0: silenciado por você no chat Alertas ("Conheço")
        if (AlertasBus.muted(ctx, key)) return
        runCatching { update(ctx.applicationContext) { it.added(key, title, text, tone, System.currentTimeMillis(), alertId) } }
    }

    /** Aviso de uma linha só (sem título), com o tom pelo emoji. */
    fun note(ctx: Context, key: String, text: String) = add(ctx, key, "", text, NoticeBook.toneOf(text))

    fun remove(ctx: Context, id: Long) { runCatching { update(ctx) { it.removed(id) } } }

    fun clear(ctx: Context) { runCatching { update(ctx) { it.cleared() } } }

    fun markSeen(ctx: Context, ids: Set<Long>) { if (ids.isNotEmpty()) runCatching { update(ctx) { it.seen(ids) } } }
}
