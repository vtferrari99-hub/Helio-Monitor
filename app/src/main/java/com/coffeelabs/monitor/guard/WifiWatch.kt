package com.coffeelabs.monitor.guard

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.coffeelabs.monitor.data.WifiCheck
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Toda vez que o celular conecta num Wi-Fi, o Android acorda o Hélio (mesmo fechado),
 * ele faz a varredura de segurança da rede e avisa com pop-up.
 */
object WifiWatch {
    private const val ACTION = "com.coffeelabs.monitor.WIFI_CONNECTED"
    /** Pergunta fixa do botão "Bloqueio geral" do aviso de Wi-Fi perigoso (o MainActivity só aceita perguntas desta lista). */
    const val ASK_CUT = "bloqueio geral"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_wifi", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("watch", true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("watch", on).apply()
        if (on) register(ctx) else unregister(ctx)
    }

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 4242, Intent(ctx, WifiReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
    )

    /** Pede ao Android para chamar o Hélio a cada conexão Wi-Fi. */
    fun register(ctx: Context) {
        if (!enabled(ctx)) return
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        runCatching { cm.registerNetworkCallback(req, pending(ctx)) }
    }

    private fun unregister(ctx: Context) {
        runCatching { ctx.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(pending(ctx)) }
    }

    /** Varre e avisa (no máximo uma vez por rede a cada 30 min, para não repetir). */
    fun scanAndWarn(ctx: Context, network: Network?) {
        var r = WifiCheck.check(ctx, network)
        if (!r.connected) return
        // o Android ainda está confirmando a internet: espera um pouco antes de dar alarme falso
        if (!r.validated && !r.captive) { Thread.sleep(8000); r = WifiCheck.check(ctx, network) }
        if (!r.connected) return
        // rede com o mesmo nome desta por perto, mas mais fraca na senha: jeito clássico de clone tentando puxar o celular.
        // (com o Hélio fechado o Android só entrega a lista de redes se a localização estiver em "Permitir o tempo todo")
        val twin = runCatching { WifiRadar.scan(ctx, waitMs = 2_500).spots.any { it.twinOfCurrent } }.getOrDefault(false)
        if (twin) r = r.copy(
            risks = listOf("Há outra rede com o mesmo nome desta por perto, com segurança mais fraca: pode ser um clone. Não troque de rede sozinho") + r.risks,
            level = if (r.level == WifiCheck.Level.SAFE) WifiCheck.Level.CAUTION else r.level,
        )
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        // não repete o mesmo aviso da mesma rede em 30 min; se o resultado mudou (ex.: DNS trocado, clone por perto), avisa de novo
        val sig = "${r.key}|${r.level}|${r.risks.joinToString("|").hashCode()}"
        if (p.getString("lastKey", null) == sig && now - p.getLong("lastAt", 0L) < 30 * 60_000L) return
        p.edit().putString("lastKey", sig).putLong("lastAt", now).apply()
        val name = r.ssid?.let { "\"$it\"" } ?: "este Wi-Fi"
        val (title, tone) = when (r.level) {
            WifiCheck.Level.SAFE -> "✓ Wi-Fi seguro: $name" to HelioPopup.Tone.GOOD
            WifiCheck.Level.CAUTION -> "⚠️ Cuidado com $name" to HelioPopup.Tone.WARN
            WifiCheck.Level.DANGER -> "🚨 Wi-Fi perigoso: $name" to HelioPopup.Tone.BAD
        }
        val text = if (r.risks.isEmpty()) (r.goods + "sinal ${r.signal}").joinToString(" · ")
        else r.risks.take(2).joinToString(". ") + if (r.level == WifiCheck.Level.DANGER && !r.vpn) ". Evite banco e senhas aqui, ou ligue uma VPN." else "."
        val buttons = buildList {
            add(HelioPopup.Btn.OpenHelio("Ver detalhes"))
            if (r.level != WifiCheck.Level.SAFE) add(HelioPopup.Btn.WifiPanel("Trocar de rede"))
            // rede perigosa: um toque corta a internet de todos os apps pelo firewall (cortar nunca pede confirmação)
            if (r.level == WifiCheck.Level.DANGER) add(HelioPopup.Btn.Ask("Bloqueio geral", ASK_CUT))
        }
        // com o Hélio aberto, também aparece no cartão "Notificações do Hélio" (o HelioPopup.show guarda)
        HelioPopup.show(ctx, "wifi", title, text, tone, buttons, force = true, channel = com.coffeelabs.monitor.MonitorApp.CHANNEL_CONN)
    }
}

/**
 * Chamado pelo Android quando conecta num Wi-Fi (mesmo com o Hélio fechado).
 * A conferência demora (espera a internet confirmar e, em casa, varre a rede), e o Android dá só
 * alguns segundos a um receiver. Então aqui só se agenda o trabalho; quem confere é o [WifiCheckWorker].
 */
class WifiReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val net = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(ConnectivityManager.EXTRA_NETWORK, Network::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra<Network>(ConnectivityManager.EXTRA_NETWORK)
        runCatching {
            val work = OneTimeWorkRequestBuilder<WifiCheckWorker>()
                // espera o Android confirmar a internet / página de login
                .setInitialDelay(6, TimeUnit.SECONDS)
                .setInputData(Data.Builder().putLong(WifiCheckWorker.NET, net?.networkHandle ?: 0L).build())
                .build()
            // conectou de novo antes de terminar: vale a conferência da rede mais nova
            WorkManager.getInstance(app).enqueueUniqueWork(WifiCheckWorker.WORK, ExistingWorkPolicy.REPLACE, work)
        }
    }
}

/** Confere o Wi-Fi recém-conectado sem pressa (fora do limite de tempo do receiver). */
class WifiCheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val handle = inputData.getLong(NET, 0L)
        val net = if (handle == 0L) null else runCatching { Network.fromNetworkHandle(handle) }.getOrNull()
        runCatching { WifiWatch.scanAndWarn(app, net) }
        // rede de casa vigiada: vê quem está conectado e avisa de aparelho novo
        runCatching { LanWatch.checkAndWarn(app) }
        Result.success()
    }

    companion object {
        const val WORK = "helio_wifi_check"
        const val NET = "net"
    }
}
