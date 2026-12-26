package com.coffeelabs.monitor.guard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import com.coffeelabs.monitor.data.WifiRadarLogic
import com.coffeelabs.monitor.data.WifiRadarView
import com.coffeelabs.monitor.data.WifiSeen

/**
 * Radar de redes Wi-Fi: pede uma varredura ao Android e lê a lista de redes ao redor.
 * Só escuta o que os pontos de acesso anunciam: não conecta em rede nenhuma, não tenta senha, nada sai do celular.
 * O Android exige a localização precisa (e a localização do celular ligada) para entregar a lista.
 */
object WifiRadar {
    fun allowed(ctx: Context): Boolean = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Varre e espera [waitMs] pela lista nova (bloqueia: chame fora da tela). O Android limita a 4 varreduras a cada 2 minutos; além disso vem a lista mais recente. */
    @Suppress("DEPRECATION")
    fun scan(ctx: Context, waitMs: Long = 3_500): WifiRadarView {
        val app = ctx.applicationContext
        val wm = app.getSystemService(WifiManager::class.java)
        val on = runCatching { wm?.isWifiEnabled == true }.getOrDefault(false)
        val ok = allowed(app)
        val loc = runCatching { app.getSystemService(LocationManager::class.java)?.isLocationEnabled == true }.getOrDefault(false)
        if (wm == null || !on || !ok) return WifiRadarView(on, ok, loc, emptyList())
        val started = runCatching { wm.startScan() }.getOrDefault(false)
        if (started) try { Thread.sleep(waitMs) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        val seen = runCatching { wm.scanResults }.getOrNull().orEmpty().map {
            WifiSeen(it.SSID.orEmpty().trim('"'), it.BSSID.orEmpty(), it.capabilities.orEmpty(), it.level, it.frequency)
        }
        val current = runCatching { wm.connectionInfo?.bssid }.getOrNull()?.takeIf { it != "02:00:00:00:00:00" }
        val (spots, hidden) = WifiRadarLogic.spots(seen, current)
        return WifiRadarView(true, true, loc, spots, hidden)
    }
}
