package com.coffeelabs.monitor.guard

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.coffeelabs.monitor.MainActivity
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.data.Perms
import com.coffeelabs.monitor.github.GitHubStore
import com.coffeelabs.monitor.github.VisitGuard

/**
 * Trava do Hélio (modo pânico), para quando parecer que o celular está sendo invadido:
 * 1. bloqueia a tela na hora (precisa ativar o Hélio como administrador, só com o poder de bloquear);
 * 2. tranca o GitHub deste celular (o token fica guardado e cifrado, sem uso, até a sua digital);
 * 3. abre o checklist do Hélio para você revisar com calma o que fazer.
 */
object Panic {
    const val EXTRA = "helio_panic"
    const val ACTION_LOCK = "com.coffeelabs.monitor.PANIC_LOCK"

    fun admin(ctx: Context) = ComponentName(ctx, HelioAdmin::class.java)

    fun isAdmin(ctx: Context): Boolean =
        ctx.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(admin(ctx)) == true

    /** Tela do Android que pede para ativar o bloqueio de tela do Hélio. */
    fun adminIntent(ctx: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(ctx))
        .putExtra(
            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            "O Hélio usa isto só para a TRAVA: bloquear a tela na hora se você achar que está sendo invadido. Ele não apaga nada e você pode desativar quando quiser.",
        )

    data class Result(val locked: Boolean, val githubCut: Boolean, val time: Long, val radiosOff: Boolean = false, val total: Boolean = false, val netCut: Boolean = false)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_panic", Context.MODE_PRIVATE)

    /** Corte total: a trava também liga o modo avião (sem dados móveis, ligações e SMS). Você escolhe antes; o padrão é manter a linha. */
    fun total(ctx: Context): Boolean = prefs(ctx).getBoolean("total", false)
    fun setTotal(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("total", on).apply()

    private fun lockNow(ctx: Context): Boolean =
        isAdmin(ctx) && runCatching { ctx.getSystemService(DevicePolicyManager::class.java)?.lockNow(); true }.getOrDefault(false)

    /** 1.70.0: só tranca a tela (sem a trava inteira). Usado pela guarda USB quando um teclado estranho chega pelo cabo. */
    fun lockScreen(ctx: Context): Boolean = lockNow(ctx.applicationContext)

    /**
     * Aciona a trava. Pode ser chamado do chat, do aviso ou do botão nas Configurações rápidas.
     * Ordem: tranca o GitHub → desliga Wi-Fi, Bluetooth e NFC (com o Hélio Toque; no corte total, liga o modo avião) → bloqueia a tela.
     */
    fun engage(ctx: Context): Result {
        val app = ctx.applicationContext
        // 0. internet do próprio Hélio: nenhum conector fala mais com site nenhum
        runCatching { com.coffeelabs.monitor.web.NetGate.init(app); com.coffeelabs.monitor.web.NetGate.setOffline(true) }
        // 0a. firewall (se o Android já autorizou o Hélio como VPN): bloqueio geral na hora. Nenhum app usa a internet,
        //     nem pelos dados móveis; ligações e SMS continuam. Não depende do Hélio Toque.
        val netCut = runCatching { HelioFirewall.cutAll(app) }.getOrDefault(false)
        // 0b. memórias dos chats: ficam trancadas (não apagadas) até a digital/PIN
        runCatching { com.coffeelabs.monitor.brain.ChatVault.setLocked(app, true) }
        // 0c. óculos Ray-Ban Meta: encerra a sessão do Hélio com eles (câmera desliga) e tira a chave do Cofre da memória
        runCatching { GlassesLink.release() }
        runCatching { com.coffeelabs.monitor.store.HelioVault.lock() }
        // 0d. Wallet (1.1.0): tranca a tela dela (só a digital abre de novo). Com o modo offline, ela também para de ler a rede.
        runCatching { com.coffeelabs.monitor.assistant.WalletBus.lock() }
        // 0e. bot da Wallet (1.4.0): pausa a regra (nada é apagado). Só a digital, na aba Bot, retoma.
        runCatching { com.coffeelabs.monitor.store.WalletBotStore.init(app); com.coffeelabs.monitor.store.WalletBotStore.pause("trava acionada") }
        runCatching { com.coffeelabs.monitor.store.BotStrategyStore.init(app); com.coffeelabs.monitor.store.BotStrategyStore.pauseAll("trava acionada") }
        // 1.16.0: bots das subcarteiras param e as chaves guardadas somem (o dinheiro fica nas subcarteiras)
        runCatching { com.coffeelabs.monitor.store.SubWalletStore.init(app); com.coffeelabs.monitor.store.SubWalletStore.lockAll("trava acionada") }
        runCatching { com.coffeelabs.monitor.store.ReceiveSlotStore.init(app); com.coffeelabs.monitor.store.ReceiveSlotStore.dropKeys() }
        // 1. GitHub: tranca o token deste celular (nada é apagado) e para as checagens que usam ele.
        //    Só a sua digital destranca; trava acionada de novo com ele já trancado não muda nada.
        val gh = GitHubStore(app)
        val cut = gh.hasToken
        if (cut && !gh.panicLocked) {
            gh.lockForPanic(VisitGuard.enabled(app))
            VisitGuard.setEnabled(app, false)
        }
        // 2. Wi-Fi, Bluetooth e NFC (portas de entrada mais comuns): o Hélio Toque desliga os três
        //    (e liga o modo avião, se você escolheu o corte total), depois abre o checklist, bloqueia a tela e se desliga.
        val total = total(app)
        val chained = HelioTouch.enabled(app) && HelioTouch.runPanicChain(app, total) {
            runCatching { app.startActivity(openIntent(app)) }
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                lockNow(app)
                runCatching { HelioTouchService.instance?.disableSelf() }
            }, 900)
        }
        // segurança: se o Hélio Toque demorar (tela diferente), bloqueia mesmo assim (um pouco mais de prazo no corte total, que tem um passo a mais)
        if (chained) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ lockNow(app) }, if (total) 40_000 else 30_000)
        // 3. sem o Hélio Toque: bloqueia já (o checklist mostra os botões de Wi-Fi e Bluetooth)
        var locked = false
        if (!chained) {
            runCatching { HelioTouchService.instance?.disableSelf() }
            locked = lockNow(app)
        }
        val r = Result(locked || (chained && isAdmin(app)), cut, System.currentTimeMillis(), radiosOff = chained, total = total, netCut = netCut)
        prefs(app).edit()
            .putLong("t", r.time).putBoolean("locked", r.locked).putBoolean("gh", cut).putBoolean("radios", chained).putBoolean("wasTotal", total).putBoolean("netCut", netCut)
            .putBoolean("pending", true).apply()
        return r
    }

    /** O checklist ainda não foi mostrado no chat? (trava acionada fora do app) */
    fun takePending(ctx: Context): Result? {
        val p = ctx.getSharedPreferences("helio_panic", Context.MODE_PRIVATE)
        if (!p.getBoolean("pending", false)) return null
        p.edit().putBoolean("pending", false).apply()
        return Result(p.getBoolean("locked", false), p.getBoolean("gh", false), p.getLong("t", 0L), p.getBoolean("radios", false), p.getBoolean("wasTotal", false), p.getBoolean("netCut", false))
    }

    fun openIntent(ctx: Context): Intent = Intent(ctx, MainActivity::class.java)
        .putExtra(EXTRA, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Botão "🔒 Travar agora" para colocar nos avisos graves. */
    fun lockAction(ctx: Context): NotificationCompat.Action {
        val pi = PendingIntent.getBroadcast(
            ctx, 77, Intent(ctx, PanicReceiver::class.java).setAction(ACTION_LOCK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Action(0, "🔒 Travar agora", pi)
    }

    /** Aviso depois de travar por fora do app: toque para ver o checklist. */
    fun notifyEngaged(ctx: Context, r: Result) {
        if (!Perms.hasNotifications(ctx)) {
            HelioNotices.add(ctx, "panic", "🔒 Trava do Hélio ativada", "A trava foi acionada fora do app. Abra o Hélio para ver o que fazer agora.", 2)
            return
        }
        val open = PendingIntent.getActivity(ctx, 78, openIntent(ctx), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = buildList {
            if (r.radiosOff) add(if (r.total) "Desligando Wi-Fi, Bluetooth, NFC e ligando o modo avião." else "Desligando Wi-Fi, Bluetooth e NFC.")
            if (r.netCut) add("Internet de todos os apps cortada pelo firewall.")
            add(if (r.locked) "Tela bloqueada." else "Ative o bloqueio de tela do Hélio para travar na hora.")
            if (r.githubCut) add("GitHub trancado neste celular.")
            add("Toque para ver o que fazer agora.")
        }.joinToString(" ")
        val n = NotificationCompat.Builder(ctx, MonitorApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_monitor)
            .apply { HelioPopup.style(ctx, this, "🔒 Trava do Hélio ativada", text, HelioPopup.Tone.BAD) }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        HelioNotices.add(ctx, "panic", "🔒 Trava do Hélio ativada", text.removeSuffix(" Toque para ver o que fazer agora."), 2)
        runCatching { NotificationManagerCompat.from(ctx).notify(7700, n) }
    }
}

/** Administrador do Hélio: só bloquear a tela. */
class HelioAdmin : DeviceAdminReceiver()

/** Botão "Travar agora" dos avisos. */
class PanicReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Panic.ACTION_LOCK) return
        val r = Panic.engage(ctx)
        ctx.getSystemService(NotificationManager::class.java)?.cancelAll()
        Panic.notifyEngaged(ctx, r)
    }
}

/** Bloco "Trava Hélio" nas Configurações rápidas (puxe a barra de notificações e edite os blocos). */
class PanicTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            label = "Trava Hélio"
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (Panic.isAdmin(this@PanicTileService)) "Toque para travar" else "Ativar no Hélio"
            icon = Icon.createWithResource(this@PanicTileService, R.drawable.ic_stat_monitor)
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val r = Panic.engage(this)
        Panic.notifyEngaged(this, r)
        if (!r.locked) {
            // sem o bloqueio ativado: abre o Hélio direto no checklist
            val i = Panic.openIntent(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 79, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(i)
            }
        }
    }
}
