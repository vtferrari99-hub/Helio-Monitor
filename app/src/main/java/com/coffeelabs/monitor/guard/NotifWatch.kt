package com.coffeelabs.monitor.guard

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.coffeelabs.monitor.data.NotifBook
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Notificações recentes do celular, guardadas por 24 h.
 * - Ficam num arquivo criptografado (AES-GCM) com chave do chip de segurança. Nunca saem do aparelho
 *   (não vão para o backup do Drive nem para a internet).
 * - Código de verificação (SMS, banco, 2FA): o Hélio guarda só o código, sem o app e sem o texto.
 * - Trava de pânico: a aba fica trancada junto com as memórias.
 */
object NotifStore {
    private const val ALIAS = "helio_notifs"
    private fun file(ctx: Context) = File(File(ctx.filesDir, "helio").apply { mkdirs() }, "notifs.bin")

    private var cache: NotifBook? = null

    /** Avisa a tela quando algo muda (a aba aberta atualiza na hora). */
    @Volatile var onChange: (() -> Unit)? = null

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

    /** Lê o caderno (já sem o que passou de 24 h). Arquivo ilegível: recomeça vazio, sem travar o app. */
    @Synchronized fun load(ctx: Context): NotifBook {
        val now = System.currentTimeMillis()
        cache?.let { return it.pruned(now).also { p -> cache = p } }
        val f = file(ctx)
        val book = if (!f.exists()) NotifBook() else runCatching {
            val all = f.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            NotifBook.fromJson(String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8))
        }.getOrElse { NotifBook() }
        return book.pruned(now).also { cache = it }
    }

    /** Muda o caderno e grava (arquivo temporário + troca, para nunca ficar pela metade). Só grava se mudou. */
    @Synchronized fun update(ctx: Context, change: (NotifBook) -> NotifBook): NotifBook {
        val old = load(ctx)
        val next = runCatching { change(old) }.getOrDefault(old)
        if (next == old) return old
        cache = next
        runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val data = c.iv + c.doFinal(next.toJson().toByteArray(Charsets.UTF_8))
            val f = file(ctx)
            val tmp = File(f.parentFile, "notifs.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(f)) { f.writeBytes(data); tmp.delete() }
        }
        runCatching { onChange?.invoke() }
        return next
    }

    /** Você deu ao Hélio o "Acesso a notificações" do Android? */
    fun granted(ctx: Context): Boolean = runCatching {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
        val me = ComponentName(ctx, NotifService::class.java)
        flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }.getOrDefault(false)

    /** Tela do Android onde se liga o acesso. */
    fun settingsIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** O Android entrega aqui cada notificação que chega ou sai da barra (só depois de você ligar o acesso). */
class NotifService : NotificationListenerService() {

    override fun onListenerConnected() {
        live = this
        // 1.60.0: a notificação de música do Hélio acerta com o que está tocando agora
        com.coffeelabs.monitor.control.MusicBar.refresh(applicationContext)
        // 1.63.0: a barrinha de volume da notificação acompanha os botões laterais
        com.coffeelabs.monitor.control.MusicBar.watchVolume(applicationContext)
        // 1.69.0: bateria dos fones (cartão Baterias da barra e aviso de bateria baixa)
        com.coffeelabs.monitor.control.BudsWatch.start(applicationContext)
        // acerta com o que está na barra agora
        runCatching {
            val now = activeNotifications.orEmpty().filter { wanted(it) }
            NotifStore.update(applicationContext) { b ->
                now.fold(b.synced(now.map { it.key }.toSet())) { acc, sbn -> add(acc, sbn) }
            }
        }
    }

    override fun onListenerDisconnected() { if (live === this) live = null; com.coffeelabs.monitor.control.MusicBar.stopVolume(applicationContext) }

    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // 1.60.0: o app de música mudou a notificação dele (outra música, tocou, pausou): a do Hélio acompanha
        if (sbn != null && com.coffeelabs.monitor.control.MusicBar.isMedia(sbn, packageName)) com.coffeelabs.monitor.control.MusicBar.refresh(applicationContext)
        if (sbn == null || !wanted(sbn)) return
        runCatching { NotifStore.update(applicationContext) { add(it, sbn) } }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && com.coffeelabs.monitor.control.MusicBar.isMedia(sbn, packageName)) com.coffeelabs.monitor.control.MusicBar.refresh(applicationContext)
        val key = sbn?.key ?: return
        runCatching { NotifStore.update(applicationContext) { it.gone(key) } }
    }

    /** Fora: as do próprio Hélio, as fixas (música, serviços) e o resumo de grupo (repete as outras). */
    private fun wanted(sbn: StatusBarNotification): Boolean =
        sbn.packageName != packageName && !sbn.isOngoing && (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0

    private fun add(b: NotifBook, sbn: StatusBarNotification): NotifBook {
        val x = sbn.notification.extras
        val title = x?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (x?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        return b.posted(sbn.key, sbn.packageName, app, title, text, sbn.postTime.takeIf { it > 0 } ?: System.currentTimeMillis())
    }

    companion object {
        @Volatile private var live: NotifService? = null

        /** Tira uma notificação da barra do celular. false = o serviço não está ligado agora. */
        fun dismiss(key: String): Boolean = live?.let { runCatching { it.cancelNotification(key) }.isSuccess } ?: false

        /** Tira da barra todas as que dá para dispensar. */
        fun dismissAll(): Boolean = live?.let { runCatching { it.cancelAllNotifications() }.isSuccess } ?: false
    }
}
