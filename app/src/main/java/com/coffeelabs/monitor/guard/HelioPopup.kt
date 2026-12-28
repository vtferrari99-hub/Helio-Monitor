package com.coffeelabs.monitor.guard

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.coffeelabs.monitor.MainActivity
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.data.AppInventory
import com.coffeelabs.monitor.data.Perms
import com.coffeelabs.monitor.data.SecurityScanner
import com.coffeelabs.monitor.data.TrustStore
import kotlin.concurrent.thread

/**
 * Pop-up do Hélio que aparece no topo da tela como os do Android (notificação flutuante),
 * mesmo com o Hélio fechado. Layout próprio: esfera do Hélio + título + texto + botões.
 * Responder "Conheço" funciona sem abrir o app.
 */
object HelioPopup {
    enum class Tone { INFO, GOOD, WARN, BAD }

    /** O Hélio está na tela? (aí a conversa já mostra, sem pop-up) */
    @Volatile var appVisible = false

    sealed class Btn(val label: String) {
        class Trust(label: String, val pkg: String) : Btn(label)
        class Uninstall(label: String, val pkg: String) : Btn(label)
        class Security(label: String) : Btn(label)
        class OpenHelio(label: String) : Btn(label)
        class Panic(label: String) : Btn(label)
        class WifiPanel(label: String) : Btn(label)
        class KnownBt(label: String, val address: String) : Btn(label)
        class BtSettings(label: String) : Btn(label)
        class VpnSettings(label: String) : Btn(label)
        /** Abre o Hélio e pede a digital para ele fazer a ação (Hélio Toque). */
        class Touch(label: String, val task: String) : Btn(label)
        /** Abre o Hélio para atualizar (pede a digital). */
        class Update(label: String) : Btn(label)
        /** Abre o Hélio já na análise de um arquivo recebido. */
        class Scan(label: String, val path: String) : Btn(label)
        /** "É de casa": marca o aparelho da rede como conhecido, sem abrir o Hélio. */
        class LanKnown(label: String, val key: String, val device: String) : Btn(label)
        /** Abre a página do roteador (só endereço da rede de casa). */
        class Router(label: String, val url: String) : Btn(label)
        /** Abre o Hélio e faz uma pergunta fixa (só as de [FileWatch.ASKS]). */
        class Ask(label: String, val query: String) : Btn(label)
    }

    const val EXTRA_ASK = "helio_ask"

    private const val ACTION_TRUST = "com.coffeelabs.monitor.POPUP_TRUST"
    const val EXTRA_TOUCH = "helio_touch"
    /** Chave que acompanha o [EXTRA_TOUCH] dos avisos do próprio Hélio (ver [HelioTouch.keyMatches]). */
    const val EXTRA_TOUCH_KEY = "helio_touch_key"

    /** A chave dos pedidos de Toque: sorteada uma vez no celular e guardada só na pasta privada do Hélio. */
    @Synchronized fun touchKey(ctx: Context): String {
        val p = ctx.getSharedPreferences("helio_touch_key", Context.MODE_PRIVATE)
        p.getString("k", null)?.takeIf { it.length >= 32 }?.let { return it }
        val k = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        p.edit().putString("k", k).commit()
        return k
    }

    fun idFor(key: String) = 0x2E05 + (key.hashCode() and 0x0FFF_FFFF)

    fun show(ctx: Context, key: String, title: String, text: String, tone: Tone, buttons: List<Btn>, force: Boolean = false, channel: String = MonitorApp.CHANNEL_HELIO) {
        // Storage: o aviso vira registro mesmo quando não aparece na tela (app aberto ou notificações desligadas)
        com.coffeelabs.monitor.store.HelioStore.recordNotice(key, when (tone) { Tone.BAD -> 2; Tone.WARN -> 1; else -> 0 }, title, text)
        // 1.56.0: e entra no cartão "Notificações do Hélio", mesmo com o Hélio aberto ou sem permissão de notificação
        val level = when (tone) { Tone.BAD -> 2; Tone.WARN -> 1; else -> 0 }
        // 1.106.0: você disse "Conheço" no chat Alertas para esta coisa (aquele aparelho, aquele cabo): sem aviso. O registro no Storage fica.
        if (AlertasBus.muted(ctx, key)) return
        if ((appVisible && !force) || !Perms.hasNotifications(ctx)) { HelioNotices.add(ctx, key, title, text, level); return }
        val id = idFor(key)
        // o toque no aviso abre a aba Notificações já com os dados dele
        val alertId = AlertLog.add(ctx, key, title, text, level)
        HelioNotices.add(ctx, key, title, text, level, alertId)
        val dot = when (tone) {
            Tone.INFO -> R.drawable.helio_dot
            Tone.GOOD -> R.drawable.helio_dot_good
            Tone.WARN -> R.drawable.helio_dot_warn
            Tone.BAD -> R.drawable.helio_dot_bad
        }
        // 1.64.0: o status "tudo seguro" (silencioso, de 30 em 30 min) ganha o cenário do Hélio; o resto fica como era
        val calm = com.coffeelabs.monitor.control.HelioCardLogic.statusCalm(tone == Tone.GOOD, channel == MonitorApp.CHANNEL_STATUS)
        fun view(maxLines: Int) = if (calm) com.coffeelabs.monitor.control.HelioCard.calm(ctx, title, text)
        else RemoteViews(ctx.packageName, R.layout.helio_popup).apply {
            setTextViewText(R.id.zp_title, title)
            setTextViewText(R.id.zp_text, text)
            setInt(R.id.zp_text, "setMaxLines", maxLines)
            setImageViewResource(R.id.zp_dot, dot)
        }
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_monitor)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            // fechado, o Android dá só 48dp: o aviso tranquilo tem um layout próprio para essa altura
            .setCustomContentView(if (calm) com.coffeelabs.monitor.control.HelioCard.calmShort(ctx, title, text) else view(2))
            .setCustomHeadsUpContentView(view(3))
            .setCustomBigContentView(view(8))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openHelio(ctx, id, alertId))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
        // o aviso tranquilo não leva botão: o toque nele já abre o Hélio, e a linha do botão vira cenário
        if (!calm) buttons.take(3).forEach { b.addAction(0, it.label, pending(ctx, it, id)) }
        runCatching { NotificationManagerCompat.from(ctx).notify(id, b.build()) }
    }

    /** Aplica o visual do Hélio (esfera + bolinha colorida) a qualquer notificação. */
    fun style(ctx: Context, b: NotificationCompat.Builder, title: String, text: String, tone: Tone): NotificationCompat.Builder {
        val dot = when (tone) {
            Tone.INFO -> R.drawable.helio_dot
            Tone.GOOD -> R.drawable.helio_dot_good
            Tone.WARN -> R.drawable.helio_dot_warn
            Tone.BAD -> R.drawable.helio_dot_bad
        }
        fun view(maxLines: Int) = RemoteViews(ctx.packageName, R.layout.helio_popup).apply {
            setTextViewText(R.id.zp_title, title)
            setTextViewText(R.id.zp_text, text)
            setInt(R.id.zp_text, "setMaxLines", maxLines)
            setImageViewResource(R.id.zp_dot, dot)
        }
        return b.setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(view(2))
            .setCustomHeadsUpContentView(view(3))
            .setCustomBigContentView(view(8))
    }

    fun cancel(ctx: Context, key: String) = runCatching { NotificationManagerCompat.from(ctx).cancel(idFor(key)) }

    /** [alertId] > 0: o Hélio abre na aba Notificações com esse aviso em destaque. */
    private fun openHelio(ctx: Context, req: Int, alertId: Long = 0L) = PendingIntent.getActivity(
        ctx, req,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply { if (alertId > 0) putExtra(AlertLog.EXTRA, alertId) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun pending(ctx: Context, b: Btn, id: Int): PendingIntent {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return when (b) {
            is Btn.Trust -> PendingIntent.getBroadcast(
                ctx, id + 1,
                Intent(ctx, HelioPopupReceiver::class.java).setAction(ACTION_TRUST).putExtra("pkg", b.pkg).putExtra("id", id),
                flags,
            )
            // telas do Android abrem direto (o Android não deixa abrir a partir de um receiver)
            is Btn.Uninstall -> PendingIntent.getActivity(
                ctx, id + 2, Intent(Intent.ACTION_DELETE, Uri.parse("package:${b.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags,
            )
            is Btn.Security -> PendingIntent.getActivity(
                ctx, id + 3, Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags,
            )
            is Btn.OpenHelio -> openHelio(ctx, id + 4)
            is Btn.WifiPanel -> PendingIntent.getActivity(
                ctx, id + 6, Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags,
            )
            is Btn.KnownBt -> PendingIntent.getBroadcast(
                ctx, id + 7,
                Intent(ctx, ConnReceiver::class.java).setAction(ConnWatch.ACTION_KNOWN_BT).putExtra("addr", b.address).putExtra("id", id),
                flags,
            )
            is Btn.BtSettings -> PendingIntent.getActivity(
                ctx, id + 8, Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags,
            )
            is Btn.VpnSettings -> PendingIntent.getActivity(
                ctx, id + 9, Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags,
            )
            is Btn.Touch -> PendingIntent.getActivity(
                ctx, id + 10,
                Intent(ctx, MainActivity::class.java).putExtra(EXTRA_TOUCH, b.task).putExtra(EXTRA_TOUCH_KEY, touchKey(ctx))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags,
            )
            is Btn.Update -> PendingIntent.getActivity(
                ctx, id + 11,
                Intent(ctx, MainActivity::class.java).putExtra(com.coffeelabs.monitor.github.SelfUpdate.EXTRA, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags,
            )
            is Btn.Scan -> PendingIntent.getActivity(
                ctx, id + 14,
                Intent(ctx, MainActivity::class.java).putExtra(DownloadWatch.EXTRA_SCAN, b.path)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags,
            )
            is Btn.LanKnown -> PendingIntent.getBroadcast(
                ctx, id + 12,
                Intent(ctx, LanReceiver::class.java).setAction(LanWatch.ACTION_KNOWN).putExtra("key", b.key).putExtra("dev", b.device).putExtra("id", id),
                flags,
            )
            is Btn.Router -> PendingIntent.getActivity(
                ctx, id + 13,
                if (com.coffeelabs.monitor.data.LanLogic.isPrivateUrl(b.url)) LinkOut.out(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(b.url))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                else Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                flags,
            )
            is Btn.Panic -> PendingIntent.getBroadcast(
                ctx, id + 5, Intent(ctx, PanicReceiver::class.java).setAction(Panic.ACTION_LOCK), flags,
            )
            is Btn.Ask -> PendingIntent.getActivity(
                ctx, id + 15 + (b.query.hashCode() and 0xFF),
                Intent(ctx, MainActivity::class.java).putExtra(EXTRA_ASK, b.query)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags,
            )
        }
    }

    /** Pergunta "você conhece?" em pop-up. */
    fun question(ctx: Context, q: TrustStore.Question) = show(
        ctx, "ask:${q.pkg}",
        if (q.trusted) "👀 ${q.label} mudou: foi você?" else "🤔 Você conhece o ${q.label}?",
        "Vi que ${q.reason}. " + if (q.trusted) "Se foi você, eu continuo só vigiando." else "Se for seu, eu paro de avisar e só fico vigiando.",
        Tone.WARN,
        listOf(
            Btn.Trust(if (q.trusted) "Fui eu" else "Conheço, manter", q.pkg),
            Btn.Uninstall(if (q.trusted) "Não fui eu" else "Não conheço", q.pkg),
            Btn.OpenHelio("Ver no Hélio"),
        ),
    )
}

/** Botão "Conheço" do pop-up: marca o app como conhecido sem abrir o Hélio. */
class HelioPopupReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pkg = intent.getStringExtra("pkg") ?: return
        val id = intent.getIntExtra("id", 0)
        val app = ctx.applicationContext
        val done = goAsync()
        thread {
            try {
                val pm = app.packageManager
                val label = runCatching { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() }.getOrDefault(pkg)
                val ids = runCatching {
                    SecurityScanner(app).scan(AppInventory(app).load()).findings.filter { it.packageName == pkg }.map { it.id }.toSet()
                }.getOrDefault(emptySet())
                TrustStore.trust(app, pkg, label, ids)
                TrustStore.dropQuestion(app, pkg)
                NotificationManagerCompat.from(app).cancel(id)
                HelioPopup.show(app, "ok:$pkg", "✓ $label fica como conhecido", "Não te incomodo com o que ele já tem. Se ganhar acesso novo ou trocar de assinatura, eu aviso.", HelioPopup.Tone.GOOD, emptyList(), force = true)
            } finally {
                done.finish()
            }
        }
    }
}
