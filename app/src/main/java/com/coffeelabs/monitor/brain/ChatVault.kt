package com.coffeelabs.monitor.brain

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cofre dos chats: falas e lembranças ficam num arquivo criptografado (AES-GCM) com uma chave
 * do chip de segurança do celular. Este arquivo e esta chave nunca saem do aparelho.
 * (O backup no Drive, se você ligar, é outra cópia: cifrada com a senha do backup. Ver DriveBackup.)
 * "Trancado" (depois da trava de pânico): o Hélio não lê nem mostra nada até você confirmar com a digital/PIN.
 */
object ChatVault {
    private const val ALIAS = "helio_chats"
    private fun file(ctx: Context) = File(File(ctx.filesDir, "helio").apply { mkdirs() }, "chats.bin")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_chats", Context.MODE_PRIVATE)

    fun locked(ctx: Context): Boolean = prefs(ctx).getBoolean("locked", false)
    fun setLocked(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("locked", on).commit()
        // o cartão "Notificações do Hélio" tranca e destranca junto (1.56.0)
        runCatching { com.coffeelabs.monitor.guard.HelioNotices.poke() }
    }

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

    /** Lê os chats. Sem arquivo: os chats de fábrica. Arquivo ilegível: guarda uma cópia (.ruim) e recomeça, sem travar o app. */
    @Synchronized fun load(ctx: Context): ChatBook {
        val f = file(ctx)
        if (!f.exists()) return ChatBook.fresh()
        return runCatching {
            val all = f.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            ChatBook.fromJson(String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8))
        }.getOrElse {
            runCatching { f.copyTo(File(f.parentFile, "chats.ruim"), overwrite = true) }
            ChatBook.fresh()
        }
    }

    /** Grava tudo de uma vez (arquivo temporário + troca), para nunca ficar pela metade. */
    @Synchronized fun save(ctx: Context, book: ChatBook): Boolean = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val data = c.iv + c.doFinal(book.toJson().toByteArray(Charsets.UTF_8))
        val f = file(ctx)
        val tmp = File(f.parentFile, "chats.tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(f)) { f.writeBytes(data); tmp.delete() }
        true
    }.getOrDefault(false)
}
