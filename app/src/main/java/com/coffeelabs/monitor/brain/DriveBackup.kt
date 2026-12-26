package com.coffeelabs.monitor.brain

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.coffeelabs.monitor.web.DriveClient
import com.coffeelabs.monitor.web.NetGate
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Backup das memórias dos chats no Google Drive. A memória continua valendo no celular: o Drive é só a cópia.
 *
 * Segurança:
 *  - o Hélio pede ao Google só duas permissões: "drive.appdata" (uma pasta escondida que é só dele) e
 *    "drive.file" (só os arquivos que ele mesmo criar, para salvar um arquivo já conferido que você baixa depois);
 *    Ele não lê, não lista e não apaga nenhum outro arquivo do seu Drive;
 *  - o que sobe é sempre a cópia cifrada com a SENHA DO BACKUP (BackupCrypto). A senha não é guardada:
 *    fica só a chave tirada dela, fechada com uma chave do chip de segurança deste celular;
 *  - toda chamada passa pelo portão de internet (conector "Backup no Drive", que nasce desligado);
 *  - memórias trancadas (trava de pânico) ou modo offline: nada sobe e nada desce;
 *  - o Hélio não guarda nenhum token do Google: pede um na hora ao próprio Android, que vale 1 hora.
 */
object DriveBackup {
    private const val ALIAS = "helio_backup"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_backup", Context.MODE_PRIVATE)

    fun connected(ctx: Context): Boolean = prefs(ctx).getBoolean("on", false)
    fun hasPass(ctx: Context): Boolean = prefs(ctx).contains("key")
    fun last(ctx: Context): Long = prefs(ctx).getLong("last", 0L)
    fun lastError(ctx: Context): String? = prefs(ctx).getString("err", null)

    /** Pedido de permissão ao Google: só a pasta do próprio app. */
    fun request(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DriveClient.SCOPE))).build()

    /** Pedido de permissão ao Google: só os arquivos que o próprio Hélio criar (para salvar um arquivo conferido). */
    fun fileRequest(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DriveClient.SCOPE_FILE))).build()

    fun setConnected(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).commit()
        NetGate.init(ctx)
        NetGate.setEnabled(NetGate.Conn.DRIVE, on)
    }

    /** Desliga o backup neste celular: conector desligado e a chave do backup esquecida. As cópias do Drive ficam. */
    fun disconnect(ctx: Context) {
        setConnected(ctx, false)
        prefs(ctx).edit().clear().commit()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }

    // ---------- chave do backup (fechada com o chip de segurança) ----------

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private fun storeKey(ctx: Context, key: ByteArray, salt: ByteArray, iterations: Int, digest: String?) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, wrapKey())
        val e = prefs(ctx).edit().putString("key", b64(c.iv + c.doFinal(key))).putString("salt", b64(salt)).putInt("iter", iterations).remove("err")
        if (digest != null) e.putString("digest", digest) else e.remove("digest")
        e.commit()
    }

    private class Key(val key: ByteArray, val salt: ByteArray, val iterations: Int)

    private fun loadKey(ctx: Context): Key? = runCatching {
        val p = prefs(ctx)
        val all = unb64(p.getString("key", null) ?: return null)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, all, 0, 12))
        Key(c.doFinal(all, 12, all.size - 12), unb64(p.getString("salt", "") ?: ""), p.getInt("iter", BackupCrypto.LEGACY_ITERATIONS))
    }.getOrNull()

    /** Cria (ou troca) a senha do backup. Demora cerca de um segundo: chame fora da tela. */
    fun setPassphrase(ctx: Context, pass: CharArray) {
        val salt = BackupCrypto.newSalt()
        val key = BackupCrypto.deriveKey(pass, salt)
        pass.fill('\u0000')
        // sem "digest": a próxima cópia sai já com a senha nova
        storeKey(ctx, key, salt, BackupCrypto.ITERATIONS, null)
    }

    /** Para o backup das Gavetas: a chave do backup (tirada da senha), o sal e as voltas. null = sem senha. */
    internal fun backupKey(ctx: Context): Triple<ByteArray, ByteArray, Int>? = loadKey(ctx)?.let { Triple(it.key, it.salt, it.iterations) }

    /** Celular novo que trouxe as Gavetas antes dos chats: passa a usar a mesma senha do backup. Não troca uma senha que já existe. */
    internal fun adoptKey(ctx: Context, key: ByteArray, salt: ByteArray, iterations: Int) {
        if (!hasPass(ctx)) storeKey(ctx, key, salt, iterations, null)
    }

    /** Token de 1 hora do Google para o backup das Gavetas (o mesmo acesso só à pasta do Hélio). */
    internal fun freshToken(ctx: Context): String? = token(ctx)

    // ---------- Google ----------

    /** Token de 1 hora dado pelo Android (Google Play Services). null = precisa conectar de novo pela tela. */
    private fun token(ctx: Context, req: AuthorizationRequest = request()): String? {
        val r = Tasks.await(Identity.getAuthorizationClient(ctx.applicationContext).authorize(req), 25, TimeUnit.SECONDS)
        return if (r.hasResolution()) null else r.accessToken
    }

    /** Token só para salvar arquivos conferidos (permissão "drive.file"). null = precisa da sua permissão na tela do Google. */
    internal fun fileToken(ctx: Context): String? = token(ctx, fileRequest())

    private fun client(token: String) = DriveClient(http(NetGate.Conn.DRIVE, token))

    /** Chamada ao Google pelo portão de internet, com o conector indicado (Drive ou Login). */
    internal fun http(gate: NetGate.Conn, token: String) = DriveClient.Http { method, url, contentType, body ->
        val c = NetGate.open(gate, url, token, "*/*", 15_000, 30_000)
        try {
            c.requestMethod = method
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", contentType ?: "application/octet-stream")
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val bytes = if (code in 200..299) NetGate.readBytes(gate, c)
            else runCatching { c.errorStream?.use { it.readBytes() } }.getOrNull()?.let { if (it.size > 4000) it.copyOf(4000) else it } ?: ByteArray(0)
            DriveClient.Resp(code, bytes)
        } finally {
            c.disconnect()
        }
    }

    /**
     * Salva um arquivo já conferido na raiz do seu Drive (você baixa de lá depois).
     * Quem chama confere o arquivo e pede a sua digital antes. Passa pelo portão (conector "Backup no Drive").
     */
    fun saveFile(ctx: Context, name: String, mime: String, data: ByteArray): String {
        NetGate.init(ctx)
        if (NetGate.offline()) return "Não salvei no Drive: o modo offline do Hélio está ligado."
        if (!NetGate.enabled(NetGate.Conn.DRIVE)) return "Não salvei no Drive: ligue o conector \"Backup no Drive\" antes (pede a sua digital)."
        return try {
            val t = fileToken(ctx) ?: return "Não salvei no Drive: o Google pediu para confirmar o acesso de novo."
            val r = client(t).uploadFile(name, mime, data)
            "Salvei no seu Drive: ${r.name} (${maxOf(1L, r.size / 1024)} KB). Abra o Google Drive para baixar. ✓"
        } catch (e: Exception) {
            "Não consegui salvar no Drive: ${explain(e)}. O arquivo continua no celular."
        }
    }

    /** E-mail da conta do Drive que acabou de conectar (para conferir com o dono do Hélio). null = o Drive não disse. */
    fun accountEmail(ctx: Context): Result<String?> = runCatching {
        NetGate.init(ctx)
        val t = token(ctx) ?: error("o Google pediu para confirmar o acesso de novo")
        com.coffeelabs.monitor.web.GoogleAccount.driveEmail(http(NetGate.Conn.DRIVE, t))
    }

    /** Erro em frase simples (sem dados seus). */
    fun explain(e: Throwable): String {
        val x = (e as? java.util.concurrent.ExecutionException)?.cause ?: e
        return when (x) {
            is NetGate.Blocked -> x.message.orEmpty().removePrefix("Internet do Hélio: ").trimEnd('.')
            is DriveClient.DriveError -> x.message.orEmpty()
            is BackupCrypto.BadBackup -> x.message.orEmpty().trimEnd('.')
            is ApiException -> when (x.statusCode) {
                10 -> "o Google ainda não reconhece este app (falta cadastrar o Hélio no Google Cloud com o pacote e a assinatura)"
                7 -> "sem internet para falar com o Google"
                16, 12501 -> "você fechou a tela do Google"
                // o Google manda uma frase junto com o número: ela diz o que falta no cadastro
                else -> "o Google recusou (código ${x.statusCode}" +
                    (x.status.statusMessage ?: x.message?.substringAfter(": ", ""))?.trim()?.takeIf { it.isNotBlank() && it != x.statusCode.toString() }?.let { ": ${it.take(200)}" }.orEmpty() + ")" +
                    if (x.statusCode == 8) ". Confira no Google Cloud: Branding completo (página inicial, privacidade e termos), cliente Android e cliente Web no mesmo projeto, seu Gmail em usuários de teste" else ""
            }
            is java.util.concurrent.TimeoutException -> "o Google demorou demais para responder"
            is java.io.IOException -> "sem internet (ou o Drive não respondeu)"
            else -> "erro inesperado (${x.javaClass.simpleName})"
        }
    }

    /** Por que o backup não pode rodar agora? null = pode. */
    private fun blocked(ctx: Context): String? {
        NetGate.init(ctx)
        return when {
            !connected(ctx) -> "o Drive não está conectado"
            ChatVault.locked(ctx) -> "as memórias estão trancadas"
            NetGate.offline() -> "o modo offline do Hélio está ligado"
            !NetGate.enabled(NetGate.Conn.DRIVE) -> "o conector do Drive está desligado"
            else -> null
        }
    }

    private fun fail(ctx: Context, e: Throwable): String {
        val why = explain(e)
        prefs(ctx).edit().putString("err", why).apply()
        return why
    }

    // ---------- enviar ----------

    /**
     * Envia uma cópia se algo mudou. [book] = os chats como estão na tela (sem ele, lê o cofre).
     * Devolve a frase para a conversa.
     */
    @Synchronized fun backup(ctx: Context, book: ChatBook? = null): String {
        blocked(ctx)?.let { return "Não enviei: $it." }
        val k = loadKey(ctx) ?: return "Não enviei: falta criar a senha do backup."
        return try {
            val t = token(ctx) ?: return "Não enviei: o Google pediu para confirmar o acesso de novo. Diga \"conectar drive\"."
            val now = System.currentTimeMillis()
            when (val o = BackupPlan.run(client(t), book ?: ChatVault.load(ctx), k.key, k.salt, prefs(ctx).getString("digest", null), now, k.iterations)) {
                is BackupPlan.Outcome.Empty -> "Ainda não há nada guardado nos chats para copiar."
                is BackupPlan.Outcome.Same -> {
                    prefs(ctx).edit().remove("err").apply()
                    "Nada mudou desde a última cópia. O backup está em dia. ✓"
                }
                is BackupPlan.Outcome.Sent -> {
                    prefs(ctx).edit().putString("digest", o.digest).putLong("last", now).remove("err").apply()
                    "Backup enviado. ✓ Cópia cifrada de ${maxOf(1, o.bytes / 1024)} KB na pasta do Hélio no Drive (${o.kept} cópia(s) guardada(s))."
                }
            }
        } catch (e: Exception) {
            "Não consegui enviar o backup: ${fail(ctx, e)}. As memórias continuam salvas no celular."
        }
    }

    /** Chamado em segundo plano (a cada ~15 min): só fala com o Drive se algo mudou. Nunca avisa nem trava nada. */
    fun auto(ctx: Context) {
        if (blocked(ctx) != null || !hasPass(ctx)) return
        val book = ChatVault.load(ctx)
        if (!BackupPlan.worth(book) || BackupPlan.digest(book.toJson()) == prefs(ctx).getString("digest", null)) return
        backup(ctx, book)
    }

    // ---------- restaurar / apagar ----------

    /** Existe cópia no Drive? Devolve a data (texto do Google) da mais nova. */
    fun newest(ctx: Context): Result<String?> = runCatching {
        blocked(ctx)?.let { error(it) }
        val t = token(ctx) ?: error("o Google pediu para confirmar o acesso de novo")
        client(t).list().firstOrNull()?.created
    }

    /** Baixa a cópia mais nova e abre com a senha. Quem chama troca os chats e grava no cofre. */
    @Synchronized fun restore(ctx: Context, pass: CharArray): Result<ChatBook> = runCatching {
        blocked(ctx)?.let { throw BackupCrypto.BadBackup(it) }
        val t = token(ctx) ?: throw BackupCrypto.BadBackup("o Google pediu para confirmar o acesso de novo (diga \"conectar drive\")")
        val r = BackupPlan.restore(client(t), pass)
        pass.fill('\u0000')
        // este celular continua o mesmo backup, com a mesma senha
        storeKey(ctx, r.key, r.salt, r.iterations, r.digest)
        r.book
    }

    /** Apaga todas as cópias do Hélio no Drive (quem chama já confirmou com a digital/PIN). Trancado ou offline: não apaga. */
    @Synchronized fun wipe(ctx: Context): String {
        blocked(ctx)?.let { return "Não apaguei: $it." }
        return try {
            val t = token(ctx) ?: return "Não apaguei: o Google pediu para confirmar o acesso de novo. Diga \"conectar drive\"."
            val d = client(t)
            val all = d.list()
            all.forEach { d.delete(it.id) }
            prefs(ctx).edit().remove("digest").remove("last").apply()
            if (all.isEmpty()) "Não havia nenhuma cópia do Hélio no Drive." else "Apaguei ${all.size} cópia(s) do Drive. ✓ As memórias deste celular continuam aqui."
        } catch (e: Exception) {
            "Não consegui apagar: ${explain(e)}."
        }
    }
}
