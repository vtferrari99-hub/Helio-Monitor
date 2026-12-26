package com.coffeelabs.monitor.guard

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.AppInventory
import com.coffeelabs.monitor.data.SecurityScanner
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.TrustStore
import com.coffeelabs.monitor.data.WifiCheck
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Status de segurança a cada 30 minutos: o Hélio varre o aparelho e deixa UM aviso atualizado
 * ("tudo seguro às 20:30"). Enquanto está tudo bem, o aviso é silencioso (não pula na tela);
 * se a situação piorar, vira pop-up com som.
 */
object StatusWatch {
    private const val WORK = "helio-status"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_status", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        if (on) schedule(ctx) else {
            WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
            HelioPopup.cancel(ctx, "status")
        }
    }

    fun schedule(ctx: Context) {
        if (!enabled(ctx)) return
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StatusWorker>(30, TimeUnit.MINUTES).build(),
        )
    }

    data class Status(val level: Int, val title: String, val text: String)

    /** Varre agora: apps, proteções do aparelho e o Wi-Fi atual. level: 0 seguro, 1 atenção, 2 risco. */
    fun check(ctx: Context): Status {
        val apps = AppInventory(ctx).load()
        val report = SecurityScanner(ctx).scan(apps)
        val findings = TrustStore.applyTo(ctx, report.findings)
        val high = findings.filter { it.severity == Severity.HIGH }
        val medium = findings.filter { it.severity == Severity.MEDIUM }
        val badChecks = report.checks.filter { !it.ok }
        val wifi = runCatching { WifiCheck.check(ctx) }.getOrNull()?.takeIf { it.connected }
        val wifiBad = wifi?.level == WifiCheck.Level.DANGER
        val hour = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())
        val wifiText = when (wifi?.level) {
            null -> "fora do Wi-Fi"
            WifiCheck.Level.SAFE -> "Wi-Fi seguro"
            WifiCheck.Level.CAUTION -> "Wi-Fi pede cuidado"
            WifiCheck.Level.DANGER -> "Wi-Fi perigoso"
        }
        return when {
            high.isNotEmpty() || wifiBad -> Status(
                2, "🚨 Hélio $hour: risco no aparelho",
                (high.take(2).map { it.title } + listOfNotNull("Wi-Fi perigoso".takeIf { wifiBad })).joinToString("; ") +
                    ". Se você não reconhece, toque em Travar agora.",
            )
            medium.isNotEmpty() || badChecks.isNotEmpty() -> Status(
                1, "⚠️ Hélio $hour: ${medium.size + badChecks.size} ponto(s) de atenção",
                (medium.map { it.title } + badChecks.map { it.title }).take(3).joinToString("; ") + " · $wifiText. Abra o Hélio para ver.",
            )
            else -> Status(0, "✓ Hélio $hour: tudo seguro", "${apps.size} apps e as proteções conferidos · $wifiText · próxima varredura em 30 min.")
        }
    }

    /** Varre e atualiza o aviso. Piorou desde a última vez → pop-up com som. */
    fun run(ctx: Context): Status {
        val s = check(ctx)
        val p = prefs(ctx)
        val last = p.getInt("level", 0)
        p.edit().putInt("level", s.level).putLong("t", System.currentTimeMillis()).apply()
        val tone = when (s.level) { 2 -> HelioPopup.Tone.BAD; 1 -> HelioPopup.Tone.WARN; else -> HelioPopup.Tone.GOOD }
        val buttons = buildList {
            if (s.level == 2) add(HelioPopup.Btn.Panic("Travar agora"))
            add(HelioPopup.Btn.OpenHelio("Abrir Hélio"))
        }
        val worse = s.level > last
        if (worse) HelioPopup.cancel(ctx, "status") // sai o aviso silencioso para o pop-up poder tocar
        HelioPopup.show(ctx, "status", s.title, s.text, tone, buttons, force = true, channel = if (worse) MonitorApp.CHANNEL_HELIO else MonitorApp.CHANNEL_STATUS)
        return s
    }
}

class StatusWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (StatusWatch.enabled(applicationContext)) runCatching { StatusWatch.run(applicationContext) }
        // reforço: confere os arquivos recebidos mesmo se o Android não avisou na hora
        runCatching { DownloadWatch.scan(applicationContext); DownloadWatch.arm(applicationContext) }
        return Result.success()
    }
}
