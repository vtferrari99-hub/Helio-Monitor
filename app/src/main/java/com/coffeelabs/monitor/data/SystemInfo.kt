package com.coffeelabs.monitor.data

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Raio-X do sistema: o que o Android deixa um app ver, sem permissão extra. */
data class SystemInfo(
    val sections: List<Section>,
) {
    data class Section(val id: String, val title: String, val rows: List<Pair<String, String>>, val warn: String? = null)
}

object SystemProbe {

    fun collect(ctx: Context): SystemInfo = SystemInfo(
        listOf(device(ctx), cpu(ctx), memory(ctx), battery(ctx), network(ctx), screen(ctx)),
    )

    private fun device(ctx: Context): SystemInfo.Section {
        val patch = Build.VERSION.SECURITY_PATCH
        val age = runCatching {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(patch)!!.time
            TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - d)
        }.getOrNull()
        val up = SystemClock.elapsedRealtime()
        val upTxt = "${TimeUnit.MILLISECONDS.toDays(up)} d ${TimeUnit.MILLISECONDS.toHours(up) % 24} h"
        val secure = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        val dev = Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        val adb = Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        val rows = listOf(
            "Modelo" to "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Patch de segurança" to patch + (age?.let { " · há $it dias" } ?: ""),
            "Ligado há" to upTxt,
            "Bloqueio de tela" to if (secure) "✓ ativo" else "⚠️ sem PIN/senha",
            "Opções do desenvolvedor" to if (dev) "ligadas" else "desligadas",
            "Depuração USB" to if (adb) "⚠️ ligada" else "desligada",
            "Kernel" to (System.getProperty("os.version") ?: "—").substringBefore('-'),
        )
        val warn = when {
            !secure -> "Seu celular está sem PIN/senha: qualquer pessoa abre."
            adb -> "Depuração USB ligada: desligue se não estiver programando."
            age != null && age > 90 -> "O patch de segurança tem mais de 3 meses: procure atualização do sistema."
            else -> null
        }
        return SystemInfo.Section("aparelho", "Aparelho", rows, warn)
    }

    private fun readFreq(i: Int): Long? = runCatching {
        File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
    }.getOrNull()

    private fun cpu(ctx: Context): SystemInfo.Section {
        val cores = Runtime.getRuntime().availableProcessors()
        val freqs = (0 until cores).mapNotNull { readFreq(it) }.distinct().sortedDescending()
        val pm = ctx.getSystemService(PowerManager::class.java)
        val thermal = when (pm?.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "✓ normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "morno"
            PowerManager.THERMAL_STATUS_MODERATE -> "⚠️ quente"
            PowerManager.THERMAL_STATUS_SEVERE -> "🔥 muito quente"
            PowerManager.THERMAL_STATUS_CRITICAL, PowerManager.THERMAL_STATUS_EMERGENCY, PowerManager.THERMAL_STATUS_SHUTDOWN -> "🔥 crítico"
            else -> "—"
        }
        val headroom = if (Build.VERSION.SDK_INT >= 30) runCatching { pm?.getThermalHeadroom(10) }.getOrNull() else null
        val rows = buildList {
            if (Build.VERSION.SDK_INT >= 31) add("Chip" to "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
            add("Núcleos" to "$cores")
            if (freqs.isNotEmpty()) add("Velocidade máx." to freqs.joinToString(" / ") { "%.2f GHz".format(it / 1_000_000.0) })
            add("Arquitetura" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "—"))
            add("Estado térmico" to thermal)
            headroom?.takeIf { !it.isNaN() }?.let { add("Folga até esquentar" to "${((1f - it).coerceIn(0f, 1f) * 100).toInt()}%") }
            add("Economia de energia" to if (pm?.isPowerSaveMode == true) "ligada" else "desligada")
        }
        val warn = if ((pm?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE) "O sistema está esquentando: feche jogos e tire da tomada." else null
        return SystemInfo.Section("processador", "Processador e temperatura", rows, warn)
    }

    private fun gb(b: Long) = "%.1f GB".format(b / 1_073_741_824.0)

    private fun meminfo(): Map<String, Long> = runCatching {
        File("/proc/meminfo").readLines().associate { l ->
            val k = l.substringBefore(':')
            k to (l.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L) * 1024
        }
    }.getOrDefault(emptyMap())

    private fun memory(ctx: Context): SystemInfo.Section {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val m = meminfo()
        val st = StatFs(Environment.getDataDirectory().path)
        val total = st.totalBytes
        val free = st.availableBytes
        val usedPct = if (total > 0) ((total - free) * 100 / total).toInt() else 0
        val rows = buildList {
            add("RAM" to "${gb(mi.totalMem - mi.availMem)} usados de ${gb(mi.totalMem)}")
            add("RAM livre" to gb(mi.availMem) + if (mi.lowMemory) " · ⚠️ baixa" else "")
            m["SwapTotal"]?.takeIf { it > 0 }?.let { add("RAM Plus (virtual)" to "${gb(it - (m["SwapFree"] ?: 0))} usados de ${gb(it)}") }
            add("Armazenamento" to "${gb(total - free)} usados de ${gb(total)} ($usedPct%)")
            add("Livre" to gb(free))
        }
        val warn = when {
            usedPct >= 90 -> "Armazenamento quase cheio: peça \"liberar espaço\"."
            mi.lowMemory -> "Memória baixa agora: feche apps pesados."
            else -> null
        }
        return SystemInfo.Section("memoria", "Memória e armazenamento", rows, warn)
    }

    private fun battery(ctx: Context): SystemInfo.Section {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val health = when (i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "✓ boa"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "🔥 superaquecida"
            BatteryManager.BATTERY_HEALTH_DEAD -> "⚠️ gasta"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "⚠️ sobretensão"
            BatteryManager.BATTERY_HEALTH_COLD -> "fria"
            else -> "—"
        }
        val cycles = if (Build.VERSION.SDK_INT >= 34) i?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 } else null
        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val volt = (i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000.0
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val counter = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 }
        val rows = buildList {
            add("Saúde" to health)
            cycles?.let { add("Ciclos de carga" to "$it") }
            add("Nível" to "$level%")
            counter?.let { add("Carga agora" to "${it / 1000} mAh") }
            add("Temperatura" to "%.1f °C".format(temp))
            add("Tensão" to "%.2f V".format(volt))
            add("Tecnologia" to (i?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "—"))
        }
        val warn = when {
            cycles != null && cycles >= 800 -> "Bateria com muitos ciclos: ela já segura menos carga que nova."
            temp >= 42 -> "Bateria quente: evite carregar e jogar ao mesmo tempo."
            else -> null
        }
        return SystemInfo.Section("bateria", "Bateria (saúde)", rows, warn)
    }

    private fun network(ctx: Context): SystemInfo.Section {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val type = when {
            caps == null -> "sem conexão"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados móveis"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Cabo"
            else -> "outra"
        }
        val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val dns = runCatching { Settings.Global.getString(ctx.contentResolver, "private_dns_mode") }.getOrNull()
        val nfc = runCatching { NfcAdapter.getDefaultAdapter(ctx)?.isEnabled }.getOrNull()
        val rows = buildList {
            add("Conexão" to type)
            caps?.let {
                add("Internet funcionando" to if (it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "✓ sim" else "⚠️ não confirmada")
                add("Velocidade estimada" to "↓ ${it.linkDownstreamBandwidthKbps / 1000} Mbps · ↑ ${it.linkUpstreamBandwidthKbps / 1000} Mbps")
                if (it.signalStrength != Int.MIN_VALUE && it.signalStrength != 0) add("Sinal" to "${it.signalStrength} dBm")
                add("Cobrada por uso" to if (it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) "não" else "sim")
            }
            add("VPN" to if (vpn) "ligada" else "desligada")
            add("DNS privado" to when (dns) { "hostname" -> "✓ servidor próprio"; "opportunistic" -> "automático"; "off" -> "desligado"; else -> "—" })
            nfc?.let { add("NFC" to if (it) "ligado" else "desligado") }
        }
        val warn = if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            "Esse Wi-Fi não confirmou acesso à internet: pode ser rede com login ou falsa." else null
        return SystemInfo.Section("rede", "Rede e conexões", rows, warn)
    }

    @Suppress("DEPRECATION")
    private fun screen(ctx: Context): SystemInfo.Section {
        val dm = ctx.resources.displayMetrics
        val wm = ctx.getSystemService(WindowManager::class.java)
        val hz = runCatching { ctx.display?.refreshRate }.getOrNull() ?: runCatching { wm?.defaultDisplay?.refreshRate }.getOrNull()
        val sm = ctx.getSystemService(SensorManager::class.java)
        val sensors = sm?.getSensorList(Sensor.TYPE_ALL).orEmpty()
        val bright = runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull()
        val rows = buildList {
            add("Resolução" to "${dm.widthPixels} × ${dm.heightPixels}")
            hz?.let { add("Atualização" to "${it.toInt()} Hz") }
            add("Densidade" to "${dm.densityDpi} dpi")
            bright?.let { add("Brilho" to "${it * 100 / 255}%") }
            add("Sensores" to "${sensors.size} (${listOfNotNull(
                "digital".takeIf { ctx.packageManager.hasSystemFeature("android.hardware.fingerprint") },
                "giroscópio".takeIf { sensors.any { s -> s.type == Sensor.TYPE_GYROSCOPE } },
                "proximidade".takeIf { sensors.any { s -> s.type == Sensor.TYPE_PROXIMITY } },
                "luz".takeIf { sensors.any { s -> s.type == Sensor.TYPE_LIGHT } },
            ).joinToString(", ")})")
        }
        return SystemInfo.Section("tela", "Tela e sensores", rows)
    }
}
