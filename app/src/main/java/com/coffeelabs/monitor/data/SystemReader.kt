package com.coffeelabs.monitor.data

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.sys
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

data class BatteryInfo(
    val level: Int,
    val status: String,
    val charging: Boolean,
    val plugged: String,
    val health: String,
    val healthGood: Boolean,
    val temperatureC: Double,
    val voltageMv: Int,
    val technology: String,
    /** Positivo = entrando na bateria; negativo = saindo. */
    val currentMa: Int?,
    val powerW: Double?,
    val chargeCounterMah: Int?,
    val estimatedCapacityMah: Int?,
    val cycleCount: Int?,
    val chargeTimeRemainingMs: Long?,
)

data class MemoryInfo(
    val totalBytes: Long,
    val availBytes: Long,
    val thresholdBytes: Long,
    val lowMemory: Boolean,
) {
    val usedBytes: Long get() = totalBytes - availBytes
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

data class StorageInfo(val totalBytes: Long, val freeBytes: Long) {
    val usedBytes: Long get() = totalBytes - freeBytes
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

data class CpuInfo(
    val cores: Int,
    val currentFreqsMhz: List<Int?>,
    val maxFreqMhz: Int?,
    val abi: String,
    val soc: String,
)

data class ThermalInfo(val status: String, val level: Int, val headroom: Float?)

data class NetInfo(
    val type: String,
    val connected: Boolean,
    val metered: Boolean,
    val vpn: Boolean,
    val downKbps: Int?,
    val upKbps: Int?,
    val signalDbm: Int?,
    val rxSinceBoot: Long,
    val txSinceBoot: Long,
)

data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdk: Int,
    val securityPatch: String,
    val patchAgeDays: Long?,
    val uptimeMs: Long,
    val screenLockSecure: Boolean,
)

data class LiveSnapshot(
    val timestamp: Long,
    val battery: BatteryInfo,
    val memory: MemoryInfo,
    val storage: StorageInfo,
    val cpu: CpuInfo,
    val thermal: ThermalInfo,
    val network: NetInfo,
    val device: DeviceInfo,
    val rxBytesPerSec: Long,
    val txBytesPerSec: Long,
)

/** Lê o estado do aparelho usando apenas APIs públicas do Android. */
class SystemReader(private val context: Context) {

    fun battery(): BatteryInfo {
        val bm = context.sys<BatteryManager>()
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val rawLevel = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val level = if (rawLevel >= 0 && scale > 0) rawLevel * 100 / scale
        else bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val health = i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) ?: 0
        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val rawVolt = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        // Alguns fabricantes informam em volts em vez de milivolts.
        val voltageMv = if (rawVolt in 1..20) rawVolt * 1000 else rawVolt
        val tech = i?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "—"

        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
        val isDischarging = status == BatteryManager.BATTERY_STATUS_DISCHARGING ||
            status == BatteryManager.BATTERY_STATUS_NOT_CHARGING

        // Corrente: a unidade (µA ou mA) e o sinal variam por fabricante; normalizamos.
        val rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa: Int? = if (rawCurrent == Int.MIN_VALUE || rawCurrent == 0) null else {
            var ma = if (abs(rawCurrent) > 10_000) rawCurrent / 1000 else rawCurrent
            if (isCharging && ma < 0) ma = -ma
            if (isDischarging && ma > 0) ma = -ma
            ma
        }
        val powerW = if (currentMa != null && voltageMv > 0) {
            voltageMv / 1000.0 * abs(currentMa) / 1000.0
        } else null

        val rawCounter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val counterMah: Int? = when {
            rawCounter == Int.MIN_VALUE || rawCounter <= 0 -> null
            rawCounter > 100_000 -> rawCounter / 1000
            else -> rawCounter
        }
        val estimated = if (counterMah != null && level in 5..100) counterMah * 100 / level else null

        val cycles = if (Build.VERSION.SDK_INT >= 34) {
            (i?.getIntExtra("android.os.extra.CYCLE_COUNT", -1) ?: -1).takeIf { it >= 0 }
        } else null

        val remaining = bm.computeChargeTimeRemaining().takeIf { it > 0 }

        return BatteryInfo(
            level = level,
            status = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Carregando"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Descarregando"
                BatteryManager.BATTERY_STATUS_FULL -> "Carga completa"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Não está carregando"
                else -> "Desconhecido"
            },
            charging = isCharging || status == BatteryManager.BATTERY_STATUS_FULL,
            plugged = when (plugged) {
                BatteryManager.BATTERY_PLUGGED_AC -> "Tomada"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Sem fio"
                8 -> "Dock"
                else -> "Desconectado"
            },
            health = when (health) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Boa"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Superaquecida"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Esgotada"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Sobretensão"
                BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Falha"
                BatteryManager.BATTERY_HEALTH_COLD -> "Fria demais"
                else -> "Desconhecida"
            },
            healthGood = health == BatteryManager.BATTERY_HEALTH_GOOD,
            temperatureC = temp,
            voltageMv = voltageMv,
            technology = tech,
            currentMa = currentMa,
            powerW = powerW,
            chargeCounterMah = counterMah,
            estimatedCapacityMah = estimated,
            cycleCount = cycles,
            chargeTimeRemainingMs = remaining,
        )
    }

    fun memory(): MemoryInfo {
        val am = context.sys<ActivityManager>()
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return MemoryInfo(mi.totalMem, mi.availMem, mi.threshold, mi.lowMemory)
    }

    fun storage(): StorageInfo {
        return try {
            val ssm = context.sys<StorageStatsManager>()
            StorageInfo(
                ssm.getTotalBytes(StorageManager.UUID_DEFAULT),
                ssm.getFreeBytes(StorageManager.UUID_DEFAULT)
            )
        } catch (e: Exception) {
            val fs = StatFs(Environment.getDataDirectory().path)
            StorageInfo(fs.totalBytes, fs.availableBytes)
        }
    }

    fun cpu(): CpuInfo {
        val cores = Runtime.getRuntime().availableProcessors()
        val freqs = (0 until cores).map { core ->
            readLong("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq")?.let { (it / 1000).toInt() }
        }
        val max = (0 until cores)
            .mapNotNull { readLong("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq") }
            .maxOrNull()?.let { (it / 1000).toInt() }
        val soc = if (Build.VERSION.SDK_INT >= 31) {
            "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim()
        } else Build.HARDWARE
        return CpuInfo(cores, freqs, max, Build.SUPPORTED_ABIS.firstOrNull() ?: "?", soc)
    }

    fun thermal(): ThermalInfo {
        val pm = context.sys<PowerManager>()
        val s = pm.currentThermalStatus
        val headroom = if (Build.VERSION.SDK_INT >= 30) {
            try {
                pm.getThermalHeadroom(10).takeIf { !it.isNaN() }
            } catch (e: Exception) {
                null
            }
        } else null
        return ThermalInfo(thermalName(s), s, headroom)
    }

    fun network(): NetInfo {
        val cm = context.sys<ConnectivityManager>()
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val type = when {
            caps == null -> "Sem conexão"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados móveis"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Outra"
        }
        val signal = caps?.signalStrength?.takeIf { it != Int.MIN_VALUE }
        return NetInfo(
            type = type,
            connected = caps != null,
            metered = cm.isActiveNetworkMetered,
            vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
            downKbps = caps?.linkDownstreamBandwidthKbps,
            upKbps = caps?.linkUpstreamBandwidthKbps,
            signalDbm = signal,
            rxSinceBoot = TrafficStats.getTotalRxBytes(),
            txSinceBoot = TrafficStats.getTotalTxBytes(),
        )
    }

    fun device(): DeviceInfo {
        val km = context.getSystemService(KeyguardManager::class.java)
        return DeviceInfo(
            manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE,
            sdk = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            patchAgeDays = patchAgeDays(),
            uptimeMs = SystemClock.elapsedRealtime(),
            screenLockSecure = km?.isDeviceSecure == true,
        )
    }

    private fun readLong(path: String): Long? = try {
        File(path).readText().trim().toLong()
    } catch (e: Exception) {
        null
    }

    companion object {
        fun thermalName(s: Int): String = when (s) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Leve"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderado"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severo"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Crítico"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergência"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Desligando"
            else -> "Desconhecido"
        }

        fun patchAgeDays(): Long? {
            return try {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(Build.VERSION.SECURITY_PATCH)
                if (d == null) null else (System.currentTimeMillis() - d.time) / DAY
            } catch (e: Exception) {
                null
            }
        }
    }
}
