package com.coffeelabs.monitor.guard

import android.Manifest
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Process
import androidx.core.app.NotificationManagerCompat
import com.coffeelabs.monitor.MonitorApp

/**
 * Avisos de conexões, mesmo com o Hélio fechado:
 * - Bluetooth: aparelho NOVO conectado ("foi você?"). Os que você já conhece ficam em silêncio.
 * - VPN: quando a VPN de OUTRO app liga (pode ser um app espionando a internet). A do próprio firewall do Hélio,
 *   que é local e nada leva para fora, fica em silêncio (1.67.0).
 * - USB: pendrive, teclado ou outro aparelho ligado na porta do celular.
 * Aparelho que conecta SEM estar pareado vira aviso mais forte e entra no registro de tentativas ([BtGuard]).
 */
object ConnWatch {
    const val ACTION_KNOWN_BT = "com.coffeelabs.monitor.BT_KNOWN"
    private const val ACTION_VPN = "com.coffeelabs.monitor.VPN_UP"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_conn", Context.MODE_PRIVATE)

    fun btOn(ctx: Context) = prefs(ctx).getBoolean("bt", true)
    fun connOn(ctx: Context) = prefs(ctx).getBoolean("conn", true)
    fun setBt(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("bt", on).apply()
    fun setConn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("conn", on).apply()
        if (on) register(ctx) else runCatching { ctx.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(vpnPending(ctx)) }
    }

    /** Bluetooth no Android 12+ precisa da permissão "Dispositivos próximos". */
    fun btAllowed(ctx: Context) = Build.VERSION.SDK_INT < 31 ||
        ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun vpnPending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 4343, Intent(ctx, ConnReceiver::class.java).setAction(ACTION_VPN),
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
    )

    /** O Android acorda o Hélio quando uma VPN conecta. */
    fun register(ctx: Context) {
        if (!connOn(ctx)) return
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { ctx.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(req, vpnPending(ctx)) }
    }

    fun knownDevices(ctx: Context): Set<String> = prefs(ctx).getStringSet("known", emptySet()).orEmpty()

    fun unmarkKnown(ctx: Context, addr: String) {
        prefs(ctx).edit().putStringSet("known", knownDevices(ctx) - addr).apply()
    }

    // ---------- quem está conectado agora (o Android avisa quando conecta e quando desconecta) ----------
    private fun connectedMap(ctx: Context): Map<String, Long> =
        prefs(ctx).getStringSet("btConn", emptySet()).orEmpty().mapNotNull { s -> s.split('|').takeIf { it.size == 2 }?.let { it[0] to (it[1].toLongOrNull() ?: 0L) } }.toMap()

    private fun saveConnected(ctx: Context, m: Map<String, Long>) {
        prefs(ctx).edit().putStringSet("btConn", m.map { "${it.key}|${it.value}" }.toSet()).apply()
    }

    fun onBtConnected(ctx: Context, addr: String) = saveConnected(ctx, connectedMap(ctx) + (addr to System.currentTimeMillis()))

    /** 1.70.0: quando o último aparelho Bluetooth conectou (0 = nenhum). A guarda USB usa para não confundir teclado Bluetooth com teclado no cabo. */
    fun lastBtConnect(ctx: Context): Long = connectedMap(ctx).values.maxOrNull() ?: 0L
    fun onBtDisconnected(ctx: Context, addr: String) = saveConnected(ctx, connectedMap(ctx) - addr)

    /** Retrato do Bluetooth: pareados, conectados agora e quais você já confirmou. */
    @Suppress("MissingPermission")
    fun btView(ctx: Context): com.coffeelabs.monitor.data.BtView {
        val allowed = btAllowed(ctx)
        val mgr = ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)
        val adapter = mgr?.adapter
        val enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        if (!allowed || adapter == null) return com.coffeelabs.monitor.data.BtView(enabled, allowed, emptyList(), btOn(ctx))
        if (!enabled) saveConnected(ctx, emptyMap()) // desligado: nada pode estar conectado
        val tracked = if (enabled) connectedMap(ctx) else emptyMap()
        val gatt = runCatching { mgr.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT) }.getOrNull().orEmpty()
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        val known = knownDevices(ctx)
        val all = (bonded + gatt).distinctBy { it.address }
        val items = all.mapNotNull { d ->
            val addr = d.address ?: return@mapNotNull null
            val connected = enabled && (addr in tracked || gatt.any { it.address == addr })
            com.coffeelabs.monitor.data.BtDev(
                addr,
                runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Aparelho sem nome",
                kind(runCatching { d.bluetoothClass }.getOrNull()),
                bonded = bonded.any { it.address == addr },
                connected = connected,
                known = addr in known,
                since = if (connected) tracked[addr] ?: 0L else 0L,
            )
        }
        return com.coffeelabs.monitor.data.BtView(enabled, true, items, btOn(ctx))
    }

    fun markKnown(ctx: Context, addr: String) {
        prefs(ctx).edit().putStringSet("known", knownDevices(ctx) + addr).apply()
    }

    private fun kind(c: BluetoothClass?): String = when (c?.majorDeviceClass) {
        BluetoothClass.Device.Major.AUDIO_VIDEO -> if (c.deviceClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO) "som do carro" else "fone/caixa de som"
        BluetoothClass.Device.Major.COMPUTER -> "computador"
        BluetoothClass.Device.Major.PHONE -> "celular"
        BluetoothClass.Device.Major.WEARABLE -> "relógio/pulseira"
        BluetoothClass.Device.Major.PERIPHERAL -> "teclado/mouse"
        BluetoothClass.Device.Major.HEALTH -> "aparelho de saúde"
        else -> "aparelho"
    }

    /** (nome, tipo) do aparelho, do jeito que o Hélio mostra. Só lê o que o Android já sabe: não conecta. */
    @Suppress("MissingPermission")
    internal fun describe(device: BluetoothDevice): Pair<String, String> =
        (runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Aparelho sem nome") to kind(runCatching { device.bluetoothClass }.getOrNull())

    @Suppress("MissingPermission")
    fun onBluetooth(ctx: Context, device: BluetoothDevice) {
        device.address?.let { onBtConnected(ctx, it) }
        // o Hélio acabou de ser acordado por esta conexão: a guarda passa a ouvir os pareamentos que vierem em seguida
        BtGuard.listen(ctx.applicationContext)
        if (!btAllowed(ctx)) return
        val addr = device.address ?: return
        if (addr in knownDevices(ctx)) return // conhecido: silêncio
        val (name, type) = describe(device)
        // aparelho que NÃO está pareado abrindo conexão: acessório novo sendo configurado, ou alguém tentando chegar no celular
        val unpaired = runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_BONDED) != BluetoothDevice.BOND_BONDED
        if (unpaired) BtGuard.log(ctx, com.coffeelabs.monitor.data.BtAttempt(addr, name, type, com.coffeelabs.monitor.data.BtAttempt.Kind.CONNECT_UNPAIRED, System.currentTimeMillis()))
        if (!btOn(ctx)) return
        // computador ou celular desconhecido conectado é mais sensível (pode trocar arquivos)
        val sensitive = type == "computador" || type == "celular" || type == "teclado/mouse"
        HelioPopup.show(
            ctx, "bt:$addr",
            when {
                unpaired -> "🔶 Conexão sem pareamento: $name"
                sensitive -> "🔷 $type novo conectado: $name"
                else -> "🔷 Bluetooth novo: $name"
            },
            when {
                unpaired -> "Um $type que não está pareado com o celular abriu uma conexão Bluetooth agora. Pode ser um acessório seu sendo configurado. " +
                    "Se não foi você, recuse qualquer pedido de pareamento e desligue o Bluetooth."
                sensitive -> "Um $type que eu ainda não conhecia conectou agora. Se não foi você, desligue o Bluetooth e remova o pareamento."
                else -> "Um $type que eu ainda não conhecia conectou agora. Foi você? Se sim, eu não aviso mais dele."
            },
            if (sensitive || unpaired) HelioPopup.Tone.WARN else HelioPopup.Tone.INFO,
            listOf(HelioPopup.Btn.KnownBt("Fui eu", addr), HelioPopup.Btn.BtSettings("Abrir Bluetooth")),
            force = true, channel = MonitorApp.CHANNEL_CONN,
        )
    }

    /**
     * Dono de cada VPN: a [net] que avisou ou, se ela já sumiu, todas as VPNs de pé agora.
     * O Android só mostra o dono ao próprio dono: a do Hélio vem com o número do Hélio, a de outro app vem -1.
     */
    @Suppress("DEPRECATION") // allNetworks: o único jeito de ver todas as VPNs de pé sem registrar outro vigia
    fun vpnOwners(ctx: Context, net: Network? = null): List<Int> {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        fun ownerOf(n: Network): Int? = runCatching { cm.getNetworkCapabilities(n) }.getOrNull()
            ?.takeIf { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }?.ownerUid
        net?.let { n -> ownerOf(n)?.let { return listOf(it) } }
        return runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList()).mapNotNull { ownerOf(it) }
    }

    /** Há VPN de outro app de pé agora? A do firewall do Hélio não conta: ela não esconde nada, só barra apps. */
    fun foreignVpn(ctx: Context): Boolean = com.coffeelabs.monitor.data.VpnLogic.foreign(vpnOwners(ctx), Process.myUid())

    fun onVpn(ctx: Context, net: Network? = null) {
        if (!connOn(ctx)) return
        val owner = com.coffeelabs.monitor.data.VpnLogic.owner(vpnOwners(ctx, net), Process.myUid(), HelioFirewall.running)
        // a VPN do próprio Hélio (o portão do firewall sendo montado ou refeito): silêncio, e não gasta a espera de 10 min
        val alert = com.coffeelabs.monitor.data.VpnLogic.alert(owner, HelioFirewall.on(ctx) || HelioFirewall.total(ctx)) ?: return
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - p.getLong("vpnAt", 0L) < 10 * 60_000L) return
        p.edit().putLong("vpnAt", now).apply()
        if (alert.strong) HelioFirewall.noteRoom(ctx, "${alert.title}. ${alert.text}")
        HelioPopup.show(
            ctx, "vpn", alert.title, alert.text,
            if (alert.strong) HelioPopup.Tone.BAD else HelioPopup.Tone.INFO,
            listOf(HelioPopup.Btn.VpnSettings("Ver VPN"), HelioPopup.Btn.OpenHelio("Abrir Hélio")),
            force = true, channel = if (alert.strong) MonitorApp.CHANNEL_ALERTS else MonitorApp.CHANNEL_CONN,
        )
    }

    /** 1.70.0: USB ligado na porta vai para a guarda do chat USBc (um card por aparelho; o seu e o conhecido ficam em silêncio). */
    fun onUsb(ctx: Context, d: UsbDevice?) = UsbGuard.onDevice(ctx, d)

    fun receiverAction(): String = ACTION_VPN
}

/** Recebe do Android: Bluetooth conectou, VPN ligou, USB ligado, e o botão "Fui eu". */
class ConnReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                d?.let { ConnWatch.onBluetooth(app, it) }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                d?.address?.let { ConnWatch.onBtDisconnected(app, it) }
            }
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                ConnWatch.onUsb(app, d)
            }
            ConnWatch.ACTION_KNOWN_BT -> {
                intent.getStringExtra("addr")?.let { ConnWatch.markKnown(app, it) }
                runCatching { NotificationManagerCompat.from(app).cancel(intent.getIntExtra("id", 0)) }
            }
            ConnWatch.receiverAction() -> {
                val net = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(ConnectivityManager.EXTRA_NETWORK, Network::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<Network>(ConnectivityManager.EXTRA_NETWORK)
                ConnWatch.onVpn(app, net)
            }
        }
    }
}
