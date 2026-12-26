package com.coffeelabs.monitor.work

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.coffeelabs.monitor.MainActivity
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.data.HistoryDb
import com.coffeelabs.monitor.data.Perms
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.util.HOUR

/** Registra eventos no histórico e, quando faz sentido, notifica. */
class Alerts(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val db = HistoryDb.get(ctx)

    /**
     * @param key identifica o alerta (ex.: "temp", "install:com.x"); o prefixo antes de ":" vira o tipo.
     * @param cooldownMs não repete o mesmo alerta dentro desse intervalo (0 = sempre).
     */
    fun raise(
        key: String,
        severity: Severity,
        title: String,
        message: String,
        cooldownMs: Long = 6 * HOUR,
        notify: Boolean = true,
        channel: String? = null,
    ) {
        val now = System.currentTimeMillis()
        if (cooldownMs > 0) {
            val last = prefs.getLong("cd_$key", 0L)
            if (now - last < cooldownMs) return
            prefs.edit().putLong("cd_$key", now).apply()
        }
        db.addEvent(now, severity, key.substringBefore(':'), title, message)
        if (notify) {
            // 1.56.0: o cartão "Notificações do Hélio" guarda todo aviso, até você apagar (com ou sem permissão de notificação)
            val tone = when (severity) { Severity.HIGH -> 2; Severity.MEDIUM -> 1; else -> 0 }
            if (!Perms.hasNotifications(ctx)) com.coffeelabs.monitor.guard.HelioNotices.add(ctx, key, title, message, tone)
            val ch = channel ?: if (severity == Severity.INFO) MonitorApp.CHANNEL_HEALTH else MonitorApp.CHANNEL_ALERTS
            // invasão possível (acessibilidade, administrador, certificado, assinatura trocada, root): botão de trava
            val panic = severity == Severity.HIGH && listOf("acc:", "adm:", "cert:", "sig:", "root", "spot:").any { key.startsWith(it) }
            post(key.hashCode(), ch, title, message, severity, panic, key)
        }
        // modo guarda dos óculos: aviso médio ou grave vira uma frase curta no ouvido (só com o som saindo pelos óculos)
        if (severity == Severity.HIGH || severity == Severity.MEDIUM) runCatching { com.coffeelabs.monitor.guard.GlassesEyes.guardSay(ctx, title) }
    }

    @SuppressLint("MissingPermission")
    private fun post(id: Int, channel: String, title: String, text: String, severity: Severity, panic: Boolean = false, key: String = "") {
        if (!Perms.hasNotifications(ctx)) return
        // o toque no aviso abre a aba Notificações já com os dados dele (a notificação leva só o número do aviso)
        val alertId = com.coffeelabs.monitor.guard.AlertLog.add(ctx, key, title, text, when (severity) { Severity.HIGH -> 2; Severity.MEDIUM -> 1; else -> 0 })
        com.coffeelabs.monitor.guard.HelioNotices.add(ctx, key, title, text, when (severity) { Severity.HIGH -> 2; Severity.MEDIUM -> 1; else -> 0 }, alertId)
        val open = PendingIntent.getActivity(
            ctx, id, // um por aviso: senão o último aviso trocaria os dados dos anteriores
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .apply { if (alertId > 0) putExtra(com.coffeelabs.monitor.guard.AlertLog.EXTRA, alertId) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_monitor)
            .apply {
                // visual do Hélio em todos os avisos
                com.coffeelabs.monitor.guard.HelioPopup.style(
                    ctx, this, title, text,
                    when (severity) {
                        Severity.HIGH -> com.coffeelabs.monitor.guard.HelioPopup.Tone.BAD
                        Severity.MEDIUM -> com.coffeelabs.monitor.guard.HelioPopup.Tone.WARN
                        else -> com.coffeelabs.monitor.guard.HelioPopup.Tone.INFO
                    },
                )
            }
            .setPriority(
                if (severity == Severity.HIGH) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply { if (panic) addAction(com.coffeelabs.monitor.guard.Panic.lockAction(ctx)) }
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            // Permissão revogada entre a checagem e o envio.
        }
    }
}
