package com.coffeelabs.monitor.guard

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.brain.ChatVault
import com.coffeelabs.monitor.brain.StudyBook
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.web.DeepSearch
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.work.Alerts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Biblioteca do Hélio no disco: arquivo criptografado (AES-GCM) com chave do chip de segurança.
 * Fica só no celular (não vai para o backup do Drive) e tranca junto com as memórias na trava de pânico.
 */
object StudyVault {
    private const val ALIAS = "helio_estudos"
    private fun file(ctx: Context) = File(File(ctx.filesDir, "helio").apply { mkdirs() }, "estudos.bin")
    private var cache: StudyBook? = null

    fun locked(ctx: Context): Boolean = runCatching { ChatVault.locked(ctx) }.getOrDefault(false)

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

    /** Lê a biblioteca. Arquivo ilegível: guarda uma cópia (.ruim) e recomeça vazia, sem travar o app. */
    @Synchronized fun load(ctx: Context): StudyBook {
        cache?.let { return it }
        val f = file(ctx)
        val book = if (!f.exists()) StudyBook() else runCatching {
            val all = f.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            StudyBook.fromJson(String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8))
        }.getOrElse {
            runCatching { f.copyTo(File(f.parentFile, "estudos.ruim"), overwrite = true) }
            StudyBook()
        }
        return book.also { cache = it }
    }

    /** Muda e grava (arquivo temporário + troca, para nunca ficar pela metade). Só grava se mudou. */
    @Synchronized fun update(ctx: Context, change: (StudyBook) -> StudyBook): StudyBook {
        val old = load(ctx)
        val next = runCatching { change(old) }.getOrDefault(old)
        if (next == old) return old
        val ok = runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val data = c.iv + c.doFinal(next.toJson().toByteArray(Charsets.UTF_8))
            val f = file(ctx)
            val tmp = File(f.parentFile, "estudos.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(f)) { f.writeBytes(data); tmp.delete() }
        }.isSuccess
        if (ok) {
            cache = next
            // tudo que o Hélio aprende vai para o Storage (origem "Aprendizado"), automaticamente
            runCatching {
                StudyBook.changes(old, next).forEach { (title, data) ->
                    com.coffeelabs.monitor.store.HelioStore.record(com.coffeelabs.monitor.store.StoreLogic.APRENDIZADO, com.coffeelabs.monitor.store.StoreLogic.KIND_LEARN, 0, title, data)
                }
            }
        }
        return if (ok) next else old
    }
}

/** Estudo semanal: o Hélio refaz a pesquisa dos temas que você deu e avisa quando aparece novidade. */
object StudyWatch {
    private const val PERIODIC = "helio_estudo"
    private const val NOW = "helio_estudo_agora"
    const val FORCE = "force"

    /** Com tema de estudo: confere uma vez por dia (só no Wi-Fi e carregando) se algum já fez uma semana. Sem tema: cancela. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        runCatching {
            val wm = WorkManager.getInstance(app)
            val has = !StudyVault.locked(app) && StudyVault.load(app).weekly.isNotEmpty()
            if (!has) { wm.cancelUniqueWork(PERIODIC); return }
            val rules = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build()
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<StudyWorker>(1, TimeUnit.DAYS).setConstraints(rules).build())
        }
    }

    /** Você pediu: estuda agora (precisa só de internet) os temas novos e os que já fizeram um dia. */
    fun runNow(ctx: Context) {
        runCatching {
            val rules = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val work = OneTimeWorkRequestBuilder<StudyWorker>().setConstraints(rules).setInputData(androidx.work.Data.Builder().putBoolean(FORCE, true).build()).build()
            WorkManager.getInstance(ctx.applicationContext).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, work)
        }
    }
}

class StudyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        runCatching {
            NetGate.init(app)
            // trancado, offline ou conector desligado: o Hélio não vai à internet por conta própria
            if (StudyVault.locked(app) || NetGate.offline() || !NetGate.enabled(NetGate.Conn.PESQUISA)) return@runCatching
            val now = System.currentTimeMillis()
            val force = inputData.getBoolean(StudyWatch.FORCE, false)
            val book = StudyVault.load(app)
            val turn = if (force) book.weekly.filter { now - it.time >= 24 * 3600_000L } else book.due(now)
            val news = ArrayList<Pair<String, Int>>()
            for (s in turn.take(StudyBook.MAX_WEEKLY)) {
                val report = DeepSearch.run(s.topic)
                if (report.quotes.isEmpty()) continue
                var added = 0
                // confere de novo na hora de gravar: você pode ter tirado o tema ou trancado enquanto eu estudava
                if (StudyVault.locked(app)) break
                StudyVault.update(app) { b -> if (b.find(s.topic)?.weekly != true) b else b.saved(report, System.currentTimeMillis(), s.topic).also { added = it.second }.first }
                if (added > 0) news += s.topic to added
            }
            if (news.isNotEmpty()) {
                val total = news.sumOf { it.second }
                val first = news.first().first
                Alerts(app).raise(
                    "estudo", Severity.INFO, "Hélio estudou",
                    "Aprendi $total ${if (total == 1) "coisa nova" else "coisas novas"} sobre ${news.joinToString(", ") { it.first }}. Diga: \"o que você sabe sobre $first\".",
                    cooldownMs = 0,
                )
            }
        }
        Result.success()
    }
}
