package com.coffeelabs.monitor.optimize

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.SystemReader
import com.coffeelabs.monitor.util.Fmt
import com.coffeelabs.monitor.util.HOUR
import com.coffeelabs.monitor.work.Alerts
import java.util.concurrent.TimeUnit

/**
 * Carga saudável: avisa quando a bateria chega no limite (80% por padrão)
 * e quando esquenta enquanto carrega. Parar perto de 80% ajuda a bateria a durar mais anos.
 */
object ChargeGuard {
    private const val PREFS = "charge"
    private const val WORK = "charge-watch"

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("enabled", true)
    fun limit(ctx: Context) = prefs(ctx).getInt("limit", 80)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("enabled", on).apply()
        if (on) start(ctx) else WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    fun setLimit(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt("limit", value.coerceIn(50, 100)).putBoolean("notified", false).putBoolean("enabled", true).apply()
        start(ctx)
    }

    /** Começa a vigiar a carga (chamado quando o celular é ligado na tomada). */
    fun start(ctx: Context, delayMin: Long = 0) {
        if (!enabled(ctx)) return
        val req = OneTimeWorkRequestBuilder<ChargeWorker>().setInitialDelay(delayMin, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
    }

    internal fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class ChargeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!ChargeGuard.enabled(ctx)) return Result.success()
        val prefs = ChargeGuard.prefs(ctx)
        val b = SystemReader(ctx).battery()
        if (!b.charging) {
            // tirou da tomada: o próximo carregamento pode avisar de novo
            prefs.edit().putBoolean("notified", false).apply()
            return Result.success()
        }
        val limit = ChargeGuard.limit(ctx)
        val alerts = Alerts(ctx)
        if (b.level >= limit && !prefs.getBoolean("notified", false)) {
            prefs.edit().putBoolean("notified", true).apply()
            alerts.raise(
                "charge", Severity.INFO, "Pode tirar da tomada",
                "Bateria em ${b.level}%. Parar perto de $limit% ajuda a bateria a durar mais.",
                cooldownMs = 0,
            )
        }
        if (b.temperatureC >= 40.0) {
            alerts.raise(
                "chargeheat", Severity.MEDIUM, "Esquentando na carga",
                "Bateria a ${Fmt.dec(b.temperatureC)} °C carregando. Tire a capinha ou use um carregador mais lento.",
                cooldownMs = HOUR,
            )
        }
        // continua vigiando enquanto carrega: mais de perto quando está chegando no limite
        val next = when {
            prefs.getBoolean("notified", false) -> 15L
            b.level >= limit - 10 -> 2L
            else -> 6L
        }
        ChargeGuard.start(ctx, next)
        return Result.success()
    }
}
