package com.coffeelabs.monitor.guard

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import com.coffeelabs.monitor.data.DiscreetState

/**
 * Modo discreto: o que o celular está mostrando para fora agora (Bluetooth, visibilidade para parear, nome do aparelho,
 * NFC, roteador do celular, Wi-Fi). Só LÊ o estado; quem desliga é o Hélio Toque, depois da sua digital.
 * O que o Android não deixa ler vem como null ("não deu para ler"), nunca como "está tudo certo".
 */
object Discreet {
    private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private val apName = Regex("^(?:swlan|softap|ap)\\d*$")

    private fun apInterfaceUp(): Boolean = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { n ->
            apName.matches(n.name.orEmpty()) && n.isUp && n.inetAddresses.toList().any { it is java.net.Inet4Address }
        }
    }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    fun state(ctx: Context): DiscreetState {
        val app = ctx.applicationContext
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
        val btOn = adapter?.let { a -> runCatching { a.isEnabled }.getOrNull() }
        // "visível para parear": o Android 12+ só conta com a permissão "Dispositivos próximos"
        val canScan = Build.VERSION.SDK_INT < 31 || granted(app, Manifest.permission.BLUETOOTH_SCAN)
        val btVisible = if (adapter == null || !canScan) null
        else runCatching { adapter.scanMode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE }.getOrNull()
        val canConnect = Build.VERSION.SDK_INT < 31 || granted(app, Manifest.permission.BLUETOOTH_CONNECT)
        val name = runCatching { Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: (if (adapter != null && canConnect) runCatching { adapter.name }.getOrNull() else null)?.takeIf { it.isNotBlank() }
        val nfcOn = runCatching { NfcAdapter.getDefaultAdapter(app)?.isEnabled }.getOrNull()
        val wm = app.getSystemService(WifiManager::class.java)
        val wifiOn = wm?.let { w -> runCatching { w.isWifiEnabled }.getOrNull() }
        @Suppress("DEPRECATION")
        val scanAlways = wm?.let { w -> runCatching { w.isScanAlwaysAvailable }.getOrNull() }
        // roteador do celular: o Android não tem leitura oficial para apps. Tenta a interna; se ele negar, procura a interface
        // de rede que o roteador do celular cria (swlan/ap/softap). Achou = ligado; não achou = "não deu para ler" (nunca "desligado" no chute).
        val hotspotOn = wm?.let { w -> runCatching { WifiManager::class.java.getMethod("isWifiApEnabled").invoke(w) as? Boolean }.getOrNull() }
            ?: if (apInterfaceUp()) true else null
        return DiscreetState(btOn, btVisible, name, nfcOn, hotspotOn, wifiOn, scanAlways)
    }
}
