package com.coffeelabs.monitor.guard

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.data.AppInventory
import com.coffeelabs.monitor.data.SecurityScanner
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.TrustStore
import com.coffeelabs.monitor.work.Alerts
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Varreduras surpresa: em horários aleatórios (a cada 2 a 6 h, nunca no mesmo horário),
 * o Hélio faz uma varredura completa: apps, permissões, proteções do aparelho.
 * Só avisa se aparecer algo NOVO desde a última; senão fica quieto.
 */
object SpotCheck {
    private const val WORK = "helio-spot"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_spot", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        if (on) schedule(ctx, force = true) else WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    /** Agenda a próxima em um horário aleatório. */
    fun schedule(ctx: Context, force: Boolean = false) {
        if (!enabled(ctx)) return
        val minutes = Random.nextLong(120, 361)
        prefs(ctx).edit().putLong("next", System.currentTimeMillis() + minutes * 60_000L).apply()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            WORK,
            if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SpotWorker>()
                .setInitialDelay(minutes, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build(),
        )
    }

    data class Last(val time: Long, val summary: String, val next: Long, val count: Int)

    fun last(ctx: Context): Last? {
        val p = prefs(ctx)
        val t = p.getLong("t", 0L)
        if (t == 0L) return null
        return Last(t, p.getString("sum", "").orEmpty(), p.getLong("next", 0L), p.getInt("n", 0))
    }

    /** Faz a varredura agora. Devolve o resumo. [notify] = mandar aviso se achar algo novo. */
    fun run(ctx: Context, notify: Boolean): String {
        val p = prefs(ctx)
        val apps = AppInventory(ctx).load()
        val report = SecurityScanner(ctx).scan(apps)
        val serious = report.findings.filter { it.severity == Severity.HIGH || it.severity == Severity.MEDIUM }
        val badChecks = report.checks.filter { !it.ok }
        val seen = p.getStringSet("seen", null)
        val nowIds = (serious.map { it.id } + badChecks.map { "chk:" + it.id }).toSet()
        val fresh = if (seen == null) emptySet() else nowIds - seen // a primeira só anota
        val freshFindings = serious.filter { it.id in fresh }
        val freshChecks = badChecks.filter { "chk:" + it.id in fresh }

        val summary = when {
            fresh.isEmpty() && serious.isEmpty() && badChecks.isEmpty() -> "Tudo limpo: ${apps.size} apps e as proteções do aparelho conferidos."
            fresh.isEmpty() -> "Nada novo. Continua o que você já sabe (${serious.size} ponto(s) de atenção)."
            else -> "Achei ${fresh.size} coisa(s) nova(s): " +
                (freshFindings.map { it.title } + freshChecks.map { it.title }).take(3).joinToString("; ") + "."
        }
        p.edit().putStringSet("seen", nowIds).putLong("t", System.currentTimeMillis())
            .putString("sum", summary).putInt("n", p.getInt("n", 0) + 1).apply()

        if (notify && fresh.isNotEmpty()) {
            Alerts(ctx).raise(
                "spot:${fresh.hashCode()}",
                if (freshFindings.any { it.severity == Severity.HIGH }) Severity.HIGH else Severity.MEDIUM,
                if (freshFindings.any { it.severity == Severity.HIGH }) "🚨 Varredura do Hélio: risco encontrado" else "🔍 Varredura surpresa do Hélio",
                summary + if (freshFindings.any { it.severity == Severity.HIGH }) " Se não reconhece, toque em Travar agora: eu desconecto o GitHub, desligo Wi-Fi e Bluetooth e bloqueio a tela." else " Abra o Hélio para ver.",
                cooldownMs = 0,
            )
        }
        // app novo com algo estranho: o Hélio pergunta se você conhece
        freshFindings.mapNotNull { f -> f.packageName?.let { it to f } }.distinctBy { it.first }.take(3).forEach { (pkg, f) ->
            val label = apps.firstOrNull { it.packageName == pkg }?.label ?: pkg
            TrustStore.ask(ctx, TrustStore.Question(pkg, label, f.title.substringBefore(':').lowercase(), TrustStore.isTrusted(ctx, pkg)))
        }
        return summary
    }
}

class SpotWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { SpotCheck.run(applicationContext, notify = true) }
        SpotCheck.schedule(applicationContext, force = true) // próxima, em outro horário
        return Result.success()
    }
}
