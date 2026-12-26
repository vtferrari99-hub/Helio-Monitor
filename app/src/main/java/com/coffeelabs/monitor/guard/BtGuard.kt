package com.coffeelabs.monitor.guard

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.BtAttempt
import com.coffeelabs.monitor.data.GuardLogic
import com.coffeelabs.monitor.data.GuardSight
import com.coffeelabs.monitor.data.RadarLogic
import com.coffeelabs.monitor.data.WifiCheck

/**
 * Guarda do Bluetooth: o que tenta chegar no celular e o que continua por perto.
 * - pedido de pareamento, pareamento novo e pareamento que não se completou (o Android avisa enquanto o Hélio está de pé;
 *   a conexão de um aparelho acorda o Hélio antes do pareamento, pelo [ConnReceiver]);
 * - registro das tentativas ("tentativas de conexão"), só neste celular, por 7 dias;
 * - guarda de rastreadores: a cada ~15 min, com o Hélio fechado, escuta só os anúncios de rastreador e avisa
 *   quando um que não é seu continua com você em mais de um lugar. Desligada até você pedir.
 * Só escuta: não conecta, não pareia e não transmite nada. Quem só ESCUTA o seu sinal não deixa rastro: isso nenhum celular vê.
 */
object BtGuard {
    /** Pergunta fixa do botão "Abrir radar" do aviso (o MainActivity só aceita perguntas desta lista). */
    const val ASK_RADAR = "radar"
    /** Pedido do botão "Caçar agora": só este formato, com um endereço Bluetooth (o aviso não aceita outro texto). */
    fun huntAsk(addr: String) = "caçar rastreador ${addr.uppercase()}"
    private val huntAskRx = Regex("^caçar rastreador [0-9A-F]{2}(?::[0-9A-F]{2}){5}$")
    fun isHuntAsk(q: String) = huntAskRx.matches(q)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_btguard", Context.MODE_PRIVATE)

    // ---------- pareamentos ----------

    @Volatile private var listening = false

    /** Pede ao Android os avisos de pareamento. Chamado quando o Hélio sobe (inclusive acordado por uma conexão Bluetooth). */
    fun listen(app: Context) {
        if (listening) return
        listening = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                val prev = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                if (d != null) runCatching { onBond(ctx.applicationContext, d, state, prev) }
            }
        }
        // o aviso de pareamento é protegido: só o próprio Android consegue enviar (outro app não forja)
        runCatching {
            ContextCompat.registerReceiver(app, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        }.onFailure { listening = false }
    }

    @SuppressLint("MissingPermission")
    internal fun onBond(ctx: Context, device: BluetoothDevice, state: Int, prev: Int) {
        val addr = device.address ?: return
        if (!ConnWatch.btAllowed(ctx)) return
        val (name, type) = ConnWatch.describe(device)
        val now = System.currentTimeMillis()
        when {
            state == BluetoothDevice.BOND_BONDING -> {
                log(ctx, BtAttempt(addr, name, type, BtAttempt.Kind.PAIR_ASK, now))
                if (!ConnWatch.btOn(ctx) || addr in ConnWatch.knownDevices(ctx)) return
                HelioPopup.show(
                    ctx, "bt:$addr", "🔶 Pedido de pareamento: $name",
                    "Um $type está tentando parear com o celular agora. Só aceite se foi você que começou. Se não foi, toque em Cancelar no pedido do Android.",
                    HelioPopup.Tone.WARN, listOf(HelioPopup.Btn.BtSettings("Abrir Bluetooth")),
                    force = true, channel = MonitorApp.CHANNEL_CONN,
                )
            }
            state == BluetoothDevice.BOND_BONDED -> {
                log(ctx, BtAttempt(addr, name, type, BtAttempt.Kind.PAIR_DONE, now))
                if (!ConnWatch.btOn(ctx) || addr in ConnWatch.knownDevices(ctx)) return
                HelioPopup.show(
                    ctx, "bt:$addr", "🔷 Pareamento novo: $name",
                    "Este $type agora está pareado e pode reconectar sozinho. Foi você? Se não, abra o Bluetooth e remova o pareamento.",
                    HelioPopup.Tone.WARN, listOf(HelioPopup.Btn.KnownBt("Fui eu", addr), HelioPopup.Btn.BtSettings("Abrir Bluetooth")),
                    force = true, channel = MonitorApp.CHANNEL_CONN,
                )
            }
            state == BluetoothDevice.BOND_NONE && prev == BluetoothDevice.BOND_BONDING ->
                log(ctx, BtAttempt(addr, name, type, BtAttempt.Kind.PAIR_FAIL, now))
            // pareamento removido: deixa de ser "conhecido", para avisar se ele voltar
            state == BluetoothDevice.BOND_NONE && prev == BluetoothDevice.BOND_BONDED -> ConnWatch.unmarkKnown(ctx, addr)
        }
    }

    // ---------- registro das tentativas ----------

    fun attempts(ctx: Context): List<BtAttempt> =
        GuardLogic.recentAttempts(prefs(ctx).getStringSet("attempts", emptySet()).orEmpty().mapNotNull { GuardLogic.decodeAttempt(it) }, System.currentTimeMillis())

    @Synchronized
    fun log(ctx: Context, a: BtAttempt) {
        val all = GuardLogic.addAttempt(attempts(ctx), a)
        prefs(ctx).edit().putStringSet("attempts", all.map { GuardLogic.encodeAttempt(it) }.toSet()).apply()
    }

    fun clearAttempts(ctx: Context) { prefs(ctx).edit().remove("attempts").apply() }

    // ---------- guarda de rastreadores (com o Hélio fechado) ----------

    fun trackOn(ctx: Context) = prefs(ctx).getBoolean("track", false)
    fun setTrackOn(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("track", on).apply() }

    /** Com o Hélio fechado, o Android só entrega os anúncios se a localização estiver em "Permitir o tempo todo". */
    fun backgroundAllowed(ctx: Context): Boolean =
        BtRadar.allowed(ctx) && ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Quando foi a última conferência que conseguiu ouvir (0 = nunca). */
    fun lastSweep(ctx: Context) = prefs(ctx).getLong("sweepAt", 0L)

    private fun sights(ctx: Context): List<GuardSight> = prefs(ctx).getStringSet("sights", emptySet()).orEmpty().mapNotNull { GuardLogic.decodeSight(it) }

    /**
     * Uma conferência da guarda (chamada pelo trabalho de 15 em 15 min; bloqueia uns 6 s: nunca chame na tela).
     * Só roda se você ligou a guarda e o Android deixa ouvir em segundo plano.
     */
    fun sweep(ctx: Context) {
        if (!trackOn(ctx) || !backgroundAllowed(ctx)) return
        val hits = BtRadar.listenTrackers(ctx) ?: return
        val now = System.currentTimeMillis()
        // lugar: a rede em que o celular está (só um código dela é guardado); fora do Wi-Fi, "movel"
        val net = runCatching { WifiCheck.check(ctx) }.getOrNull()
        val place = GuardLogic.placeKey(if (net?.connected == true) (net.ssid ?: net.gateway ?: "wifi") else null)
        val all = GuardLogic.mergeSights(sights(ctx), hits, place, now)
        val p = prefs(ctx)
        p.edit().apply {
            putStringSet("sights", all.map { GuardLogic.encodeSight(it) }.toSet()).putLong("sweepAt", now)
            // marcas de "já avisei" de rastreadores que sumiram há mais de 2 dias não precisam ficar
            p.all.forEach { (k, v) -> if (k.startsWith("warn:") && v is Long && now - v > 48 * 3_600_000L) remove(k) }
        }.apply()
        for ((h, s) in GuardLogic.followers(all, hits)) {
            if (now - p.getLong("warn:${h.addr}", 0L) < GuardLogic.WARN_AGAIN_MS) continue
            p.edit().putLong("warn:${h.addr}", now).apply()
            val min = ((s.last - s.first) / 60_000L).toInt()
            HelioPopup.show(
                ctx, "track:${h.addr}", "🚨 Rastreador continua com você",
                "Um ${(h.tracker ?: s.kind).label} que não é seu apareceu em ${s.count} conferências, ao longo de $min min e em mais de um lugar, e está ${RadarLogic.band(h.rssi)}. " +
                    "Procure em bolsa, bolsos, mochila e carro. Se for seu, toque em \"É meu\".",
                // "Caçar agora" abre a caça ao rastreador (chat Campo) já com ele escolhido
                HelioPopup.Tone.BAD, listOf(HelioPopup.Btn.Ask("Caçar agora", huntAsk(h.addr)), HelioPopup.Btn.KnownBt("É meu", h.addr), HelioPopup.Btn.Ask("Abrir radar", ASK_RADAR)),
                force = true, channel = MonitorApp.CHANNEL_ALERTS,
            )
        }
    }
}
