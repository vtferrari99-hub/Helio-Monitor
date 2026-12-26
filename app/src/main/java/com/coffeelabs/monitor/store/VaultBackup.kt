package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.brain.BackupCrypto
import com.coffeelabs.monitor.brain.ChatVault
import com.coffeelabs.monitor.brain.DriveBackup
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.VaultDrive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.spec.SecretKeySpec

/**
 * Backup das Gavetas no Drive (liga nas próprias Gavetas, com a digital).
 *
 * Segurança:
 *  - vai para a mesma pasta escondida do Hélio no seu Drive (permissão "drive.appdata", a do backup das memórias);
 *  - sobem os arquivos exatamente como estão no celular, já cifrados. A chave mestra sobe fechada com a SENHA DO
 *    BACKUP: sem a senha, nem o Google nem quem pegar a sua conta abre nada. Nomes e gavetas ficam no índice cifrado;
 *  - só no Wi-Fi (sozinho: Wi-Fi e carregando, uma vez por dia). Conector próprio, "Backup das Gavetas", que nasce desligado;
 *  - trava de pânico, modo offline ou conector desligado: nada sobe e nada desce;
 *  - nunca vai para o GitHub.
 */
object VaultBackup {
    private const val WORK = "helio_cofre_backup"
    private const val WORK_NOW = "helio_cofre_backup_agora"
    /** Sessão de envio guardada vale por até 6 dias (o Google aceita uma semana). */
    private const val SESSION_MS = 6 * 24 * 3600_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_cofre_backup", Context.MODE_PRIVATE)

    fun on(ctx: Context): Boolean = prefs(ctx).getBoolean("on", false)

    /** Como a tela vê: ligado, última cópia completa, último problema, por que não pode rodar e se está rodando. */
    data class State(val on: Boolean, val last: Long, val error: String?, val blocked: String?, val status: String?)

    fun state(ctx: Context) = State(on(ctx), prefs(ctx).getLong("last", 0L), prefs(ctx).getString("err", null), blocked(ctx, needOn = false), prefs(ctx).getString("status", null))

    /** Por que não pode rodar agora? null = pode. */
    fun blocked(ctx: Context, needOn: Boolean = true): String? {
        NetGate.init(ctx)
        return when {
            !DriveBackup.connected(ctx) -> "conecte o Drive primeiro (diga \"conectar drive\" na conversa)"
            !DriveBackup.hasPass(ctx) -> "falta criar a senha do backup (diga \"conectar drive\")"
            ChatVault.locked(ctx) -> "a trava de pânico está ligada"
            NetGate.offline() -> "o modo offline do Hélio está ligado"
            needOn && !NetGate.enabled(NetGate.Conn.GAVETAS) -> "o conector Backup das Gavetas está desligado"
            else -> null
        }
    }

    /** Liga ou desliga. Ligar: conector ligado, uma cópia já (no Wi-Fi) e depois uma por dia (Wi-Fi e carregando). */
    fun setOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        NetGate.init(ctx)
        NetGate.setEnabled(NetGate.Conn.GAVETAS, on)
        val wm = WorkManager.getInstance(ctx)
        if (on) {
            val daily = PeriodicWorkRequestBuilder<VaultBackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, daily)
            now(ctx)
        } else {
            wm.cancelUniqueWork(WORK)
            wm.cancelUniqueWork(WORK_NOW)
            prefs(ctx).edit().remove("status").apply()
        }
    }

    /** "Fazer agora": roda assim que houver Wi-Fi (não precisa estar carregando). */
    fun now(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<VaultBackupWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
            .build()
        prefs(ctx).edit().putString("status", "Na fila: começa quando houver Wi-Fi.").apply()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, req)
    }

    private fun status(ctx: Context, s: String?) { prefs(ctx).edit().apply { if (s == null) remove("status") else putString("status", s) }.apply() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    private fun sessions(ctx: Context) = object : VaultDrive.Sessions {
        override fun get(name: String): String? {
            val v = prefs(ctx).getString("s:$name", null) ?: return null
            val t = v.substringBefore('|').toLongOrNull() ?: 0L
            return if (System.currentTimeMillis() - t > SESSION_MS) null else v.substringAfter('|', "").ifBlank { null }
        }
        override fun put(name: String, url: String?) {
            prefs(ctx).edit().apply { if (url == null) remove("s:$name") else putString("s:$name", "${System.currentTimeMillis()}|$url") }.apply()
        }
    }

    /** Token que se renova a cada 30 min (o do Google vale 1 hora). */
    private fun tokens(ctx: Context, first: String): () -> String {
        var t = first
        var at = System.currentTimeMillis()
        return {
            if (System.currentTimeMillis() - at > 30 * 60_000L) { DriveBackup.freshToken(ctx)?.let { t = it }; at = System.currentTimeMillis() }
            t
        }
    }

    /** Muitos arquivos pequenos seguidos batem no limite por minuto do portão: espera e continua (não desiste). */
    private fun <T> paced(stop: () -> Boolean, call: () -> T): T {
        var tries = 0
        while (true) {
            try {
                return call()
            } catch (e: NetGate.Blocked) {
                if ("muitas chamadas" !in e.message.orEmpty() || ++tries > 6 || stop()) throw e
                Thread.sleep(15_000)
            }
        }
    }

    private fun clearOldSessions(ctx: Context) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        val old = p.all.keys.filter { it.startsWith("s:") && now - (p.getString(it, "")?.substringBefore('|')?.toLongOrNull() ?: 0L) > SESSION_MS }
        if (old.isNotEmpty()) p.edit().apply { old.forEach { remove(it) } }.apply()
    }

    /**
     * Uma rodada do backup. [stop] = o Android pediu para parar (o que já subiu fica; a próxima rodada continua).
     * Devolve a frase do resultado.
     */
    @Synchronized fun run(ctx: Context, stopAsked: () -> Boolean = { false }): String {
        if (!on(ctx)) return "O backup das gavetas está desligado."
        // desligou no meio: para também
        val stop = { stopAsked() || !on(ctx) }
        blocked(ctx)?.let { status(ctx, null); return "Não fiz o backup das gavetas: $it." }
        clearOldSessions(ctx)
        return try {
            val snap = HelioVault.snapshot(ctx)
            if (snap == null) { status(ctx, null); return "As gavetas estão vazias: nada para copiar." }
            val (key, salt, iter) = DriveBackup.backupKey(ctx) ?: return "Não fiz o backup das gavetas: falta a senha do backup."
            val token = DriveBackup.freshToken(ctx) ?: return "Não fiz o backup das gavetas: o Google pediu para confirmar o acesso de novo (diga \"conectar drive\")."
            val d = VaultDrive(tokens(ctx, token))
            status(ctx, "Conferindo o que já está no Drive…")
            val remote = d.list()
            val idxSha = sha(snap.indexBytes)
            val keyChanged = prefs(ctx).getString("keysalt", null) != b64(salt)
            val plan = VaultBackupPlan.plan(snap.index, remote, keyChanged, prefs(ctx).getString("idx", null) != idxSha)
            val total = plan.upload.sumOf { (if (it.thumb) HelioVault.thumbFile(ctx, it.blob) else HelioVault.blobFile(ctx, it.blob)).length() }
            var sent = 0L
            plan.upload.forEachIndexed { i, up ->
                if (stop()) { status(ctx, "Pausado: continuo na próxima vez que houver Wi-Fi."); return "Backup das gavetas pausado: continuo depois." }
                val f: File = if (up.thumb) HelioVault.thumbFile(ctx, up.blob) else HelioVault.blobFile(ctx, up.blob)
                // apagado das gavetas no meio do caminho: o índice desta rodada ficaria errado; para e tenta de novo depois
                if (!f.exists()) { status(ctx, null); return "As gavetas mudaram durante o backup; tento de novo daqui a pouco." }
                if (up.thumb) paced(stop) { d.uploadSmall(up.remote, f.readBytes()) }
                else {
                    val base = sent
                    val id = d.upload(up.remote, f, sessions(ctx), stop) { done, _ ->
                        val pct = if (total > 0) ((base + done) * 100 / total).toInt() else 0
                        status(ctx, "Enviando ${i + 1} de ${plan.upload.size}: $pct% (${VaultIndex.size(base + done)} de ${VaultIndex.size(total)})")
                    }
                    if (id == null) { status(ctx, "Pausado: continuo na próxima vez que houver Wi-Fi."); return "Backup das gavetas pausado: continuo depois." }
                }
                sent += f.length()
            }
            // a chave mestra só sobe fechada com a senha do backup
            if (plan.needKey) paced(stop) { d.uploadSmall(VaultBackupPlan.KEY, BackupCrypto.seal(b64(snap.master), key, salt, iter)) }
            if (plan.needIndex) paced(stop) { d.uploadSmall(VaultBackupPlan.INDEX, snap.indexBytes) }
            // só depois do índice novo no Drive: tira o que sobrou (chaves e índices antigos, arquivos que você apagou)
            val after = if (plan.needKey || plan.needIndex || plan.upload.isNotEmpty()) paced(stop) { d.list() } else remote
            var removed = 0
            VaultBackupPlan.leftovers(snap.index, after).forEach { r -> if (runCatching { paced(stop) { d.delete(r.id) } }.isSuccess) removed++ }
            val now = System.currentTimeMillis()
            prefs(ctx).edit().putString("idx", idxSha).putString("keysalt", b64(salt)).putLong("last", now).remove("err").remove("status").apply()
            val n = snap.index.items.size
            when {
                plan.upload.isEmpty() && !plan.needIndex -> "Backup das gavetas em dia ✓ ($n ${if (n == 1) "arquivo" else "arquivos"})."
                else -> "Backup das gavetas feito ✓ $n ${if (n == 1) "arquivo" else "arquivos"} no Drive, cifrados" + (if (sent > 0) " (subiram ${VaultIndex.size(sent)})" else "") + (if (removed > 0) "; tirei $removed que não valiam mais" else "") + "."
            }
        } catch (e: Exception) {
            val why = DriveBackup.explain(e)
            prefs(ctx).edit().putString("err", why).remove("status").apply()
            "Não terminei o backup das gavetas: $why. O que já subiu fica; continuo depois."
        }
    }

    /**
     * Traz as Gavetas do Drive para este celular. Pede a senha do backup.
     *  - gavetas vazias: instala a chave e o índice do backup e traz os arquivos;
     *  - gavetas com a MESMA chave (uma restauração que parou no meio): só completa o que falta;
     *  - gavetas com outros arquivos: recusa (não mistura dois cofres).
     * [progress] recebe a frase do andamento. Devolve a frase do resultado.
     */
    @Synchronized fun restore(ctx: Context, pass: CharArray, progress: (String) -> Unit): Result<String> = runCatching {
        try {
            blocked(ctx, needOn = false)?.let { error(it) }
            val token = DriveBackup.freshToken(ctx) ?: error("o Google pediu para confirmar o acesso de novo (diga \"conectar drive\")")
            // o conector liga para o download (e fica ligado: o backup continua deste celular)
            NetGate.setEnabled(NetGate.Conn.GAVETAS, true)
            val d = VaultDrive(tokens(ctx, token))
            progress("Procurando o backup no Drive…")
            val r = VaultBackupPlan.restore(d.list())
            val keyRemote = r.key ?: error("não achei backup das gavetas no Drive")
            val sealedKey = d.downloadSmall(keyRemote.id)
            val (text, k, salt) = BackupCrypto.openWithPass(sealedKey, pass)
            val raw = Base64.decode(text, Base64.NO_WRAP)
            if (raw.size != 32) error("a chave do backup está estranha")
            if (HelioVault.isEmpty(ctx)) {
                val idxRemote = r.index ?: error("o backup das gavetas está incompleto (sem índice)")
                HelioVault.install(ctx, raw, d.downloadSmall(idxRemote.id))
            } else if (!HelioVault.sameKey(ctx, raw)) error("as gavetas deste celular já têm outros arquivos; só trago o backup para gavetas vazias")
            DriveBackup.adoptKey(ctx, k, salt, BackupCrypto.params(sealedKey).second)
            val master = SecretKeySpec(raw, "AES")
            val index = HelioVault.index(ctx)
            val todo = index.items.filter { !HelioVault.blobFile(ctx, it.blob).exists() }.sortedBy { it.size }
            // não está no Drive de jeito nenhum: sai do índice (nada aparece quebrado)
            val gone = todo.filter { r.blob(it.blob) == null }
            if (gone.isNotEmpty()) HelioVault.edit(ctx) { v -> gone.fold(v) { acc, x -> acc.removed(x.id) } }
            val get = todo - gone.toSet()
            val total = get.sumOf { it.size }
            var got = 0L
            var failed = 0
            get.forEachIndexed { i, item ->
                val out = HelioVault.blobFile(ctx, item.blob)
                val tmp = File(out.parentFile, item.blob + ".tmp")
                val ok = runCatching {
                    tmp.outputStream().use { o ->
                        // o limite por minuto barra antes de vir qualquer byte: dá para tentar de novo com segurança
                        paced({ false }) { d.download(r.blob(item.blob)!!.id, o) { n -> progress("Trazendo ${i + 1} de ${get.size}: ${if (total > 0) ((got + n) * 100 / total) else 100}%") } }
                        o.fd.sync()
                    }
                    // confere com o original antes de aceitar
                    val back = VaultCrypto.Reader(tmp, master).use { it.sha256() }
                    if (item.sha256.isNotEmpty() && back != item.sha256) error("não bateu")
                    if (!tmp.renameTo(out)) error("não gravou")
                }.isSuccess
                tmp.delete()
                if (!ok) failed++
                got += item.size
                if (ok && item.hasThumb) r.thumb(item.blob)?.let { t -> runCatching { HelioVault.thumbFile(ctx, item.blob).writeBytes(paced({ false }) { d.downloadSmall(t.id) }) } }
            }
            prefs(ctx).edit().putString("idx", "").putString("keysalt", b64(salt)).apply()
            val n = get.size - failed
            when {
                todo.isEmpty() -> "As gavetas já estão completas: nada faltando ✓"
                else -> "Trouxe $n ${if (n == 1) "arquivo" else "arquivos"} do Drive, conferidos ✓" +
                    (if (failed > 0) " $failed não vieram (internet?): toque em \"Trazer do Drive\" de novo para completar." else "") +
                    (if (gone.isNotEmpty()) " ${gone.size} não estavam no backup e saíram da lista." else "")
            }
        } finally {
            pass.fill('\u0000')
        }
    }.recoverCatching { e -> throw IllegalStateException(if (e is IllegalStateException) e.message else DriveBackup.explain(e)) }

    /** Apaga do Drive tudo do backup das gavetas (as gavetas do celular não mudam). Desliga o backup antes. */
    @Synchronized fun wipe(ctx: Context): String {
        blocked(ctx, needOn = false)?.let { return "Não apaguei: $it." }
        return try {
            val token = DriveBackup.freshToken(ctx) ?: return "Não apaguei: o Google pediu para confirmar o acesso de novo (diga \"conectar drive\")."
            setOn(ctx, false)
            NetGate.setEnabled(NetGate.Conn.GAVETAS, true) // só para apagar
            val d = VaultDrive(tokens(ctx, token))
            val all = d.list()
            var n = 0
            all.forEach { if (runCatching { d.delete(it.id) }.isSuccess) n++ }
            NetGate.setEnabled(NetGate.Conn.GAVETAS, false)
            prefs(ctx).edit().remove("idx").remove("keysalt").remove("last").remove("err").apply()
            prefs(ctx).all.keys.filter { it.startsWith("s:") }.let { ks -> if (ks.isNotEmpty()) prefs(ctx).edit().apply { ks.forEach { remove(it) } }.apply() }
            if (all.isEmpty()) "Não havia backup das gavetas no Drive." else if (n == all.size) "Apaguei o backup das gavetas do Drive ✓ ($n arquivos cifrados). As gavetas do celular continuam aqui." else "Apaguei $n de ${all.size}; o resto fica para a próxima tentativa."
        } catch (e: Exception) {
            "Não consegui apagar: ${DriveBackup.explain(e)}."
        } finally {
            if (!on(ctx)) NetGate.setEnabled(NetGate.Conn.GAVETAS, false)
        }
    }
}

/** Roda o backup das Gavetas em segundo plano (o WorkManager escolhe a hora, conforme Wi-Fi e carregador). */
class VaultBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val msg = VaultBackup.run(applicationContext) { isStopped }
        // pausou (Android pediu) ou caiu no meio: tenta de novo mais tarde; o que já subiu fica
        if (msg.startsWith("Não terminei") || msg.contains("pausado") || msg.startsWith("As gavetas mudaram")) Result.retry() else Result.success()
    }
}
