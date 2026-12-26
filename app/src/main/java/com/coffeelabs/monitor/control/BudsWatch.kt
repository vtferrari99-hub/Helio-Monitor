package com.coffeelabs.monitor.control

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.coffeelabs.monitor.guard.HelioNotices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Bateria dos fones Bluetooth (1.69.0), para o cartão "Baterias" da barra do Hélio e o aviso de bateria baixa.
 *
 * Só lê o que o próprio Android já sabe dos fones conectados: o número que o fone manda (o mesmo da tela de
 * Bluetooth) e, quando o sistema libera, os lados esquerdo e direito e o estojo. Não conecta em nada, não procura
 * aparelhos e nada é guardado: tudo fica na memória enquanto o Hélio roda. Precisa da permissão de Bluetooth
 * (dispositivos por perto) que o Hélio já pede; sem ela, o cartão mostra só o celular.
 *
 * Os avisos do Android sobre a bateria dos fones são protegidos (só o sistema consegue mandar): nenhum app consegue
 * fingir uma leitura.
 */
object BudsWatch {

    private const val ACTION_LEVEL = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private const val EXTRA_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    private val _buds = MutableStateFlow<List<BudsLogic.Bud>>(emptyList())
    /** Os fones conectados agora (com o que cada um informou). */
    val buds: StateFlow<List<BudsLogic.Bud>> = _buds

    @Volatile private var started = false
    private val armed = mutableSetOf<String>()

    /** A permissão de Bluetooth foi dada (sem ela não dá para ler nada dos fones). */
    fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Começa a acompanhar (uma vez por processo). Sem permissão não começa, e tenta de novo na próxima chamada. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (started || !allowed(app)) return
        synchronized(this) {
            if (started) return
            val filter = IntentFilter().apply {
                addAction(ACTION_LEVEL)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
            // avisos protegidos do sistema de Bluetooth: só chegam dele
            val ok = runCatching { ContextCompat.registerReceiver(app, rx, filter, ContextCompat.RECEIVER_EXPORTED) }.isSuccess
            if (!ok) return
            started = true
        }
        scan(app)
    }

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val app = c.applicationContext
            when (i.action) {
                ACTION_LEVEL -> {
                    val d = device(i) ?: return
                    val lvl = BudsLogic.level(i.getIntExtra(EXTRA_LEVEL, -1))
                    // o fone mandou bateria: está conectado (entra na lista se ainda não estava)
                    synchronized(devices) { devices[d.address] = d; connected += d.address }
                    levels[d.address] = lvl
                    publish(app)
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val d = device(i) ?: return
                    synchronized(devices) { connected -= d.address; byProfile.replaceAll { _, v -> v - d.address } }
                    levels.remove(d.address)
                    publish(app)
                }
                BluetoothAdapter.ACTION_STATE_CHANGED ->
                    if (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) != BluetoothAdapter.STATE_ON) { clear(); publish(app) } else scan(app)
                else -> scan(app)
            }
        }
    }

    private fun device(i: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    // quem está conectado: pelos perfis de áudio (público) e por quem mandou bateria
    private val devices = mutableMapOf<String, BluetoothDevice>()
    private val connected = mutableSetOf<String>()
    private val byProfile = mutableMapOf<Int, Set<String>>()
    private val levels = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun clear() = synchronized(devices) { devices.clear(); connected.clear(); byProfile.clear(); levels.clear() }

    /** Relê os fones conectados (ao começar, ao ligar o Bluetooth e quando um fone conecta ou desconecta). */
    @SuppressLint("MissingPermission")
    fun scan(ctx: Context) {
        val app = ctx.applicationContext
        if (!allowed(app)) { clear(); _buds.value = emptyList(); return }
        val adapter = runCatching { app.getSystemService(BluetoothManager::class.java)?.adapter }.getOrNull()
        if (adapter == null || runCatching { adapter.isEnabled }.getOrDefault(false).not()) { clear(); publish(app); return }
        listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP).forEach { profile ->
            runCatching {
                adapter.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                        val now = runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
                        runCatching { adapter.closeProfileProxy(p, proxy) }
                        synchronized(devices) {
                            now.forEach { devices[it.address] = it }
                            byProfile[p] = now.map { it.address }.toSet()
                        }
                        publish(app)
                    }
                    override fun onServiceDisconnected(p: Int) = Unit
                }, profile)
            }
        }
    }

    /** Monta a lista dos fones conectados com o que cada um informou e confere os avisos. */
    @SuppressLint("MissingPermission")
    private fun publish(app: Context) {
        val list = synchronized(devices) {
            val ids = byProfile.values.flatten().toSet() + connected
            ids.mapNotNull { id -> devices[id] }.filter { audio(it) }.map { d ->
                val heard = levels[d.address] ?: -1
                val lvl = if (heard >= 0) heard else (hidden(d, "getBatteryLevel") as? Int)?.let(BudsLogic::level) ?: -1
                read(d, BudsLogic.Bud(d.address, BudsLogic.name(runCatching { d.name }.getOrNull()), lvl))
            }.filter { it.level >= 0 || it.split } // sem bateria informada (carro, caixa ligada na tomada) não entra
        }
        _buds.value = list
        check(app)
    }

    /** Fone, headset ou caixinha de som (áudio que não é do carro). */
    @SuppressLint("MissingPermission")
    private fun audio(d: BluetoothDevice): Boolean {
        val cls = runCatching { d.bluetoothClass }.getOrNull() ?: return true
        if (cls.deviceClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO) return false
        return cls.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO
    }

    /** Lados e estojo, quando o sistema libera (em muitos celulares não libera: aí fica o número único). */
    private fun read(d: BluetoothDevice, base: BudsLogic.Bud): BudsLogic.Bud =
        base.copy(left = meta(d, "METADATA_UNTETHERED_LEFT_BATTERY"), right = meta(d, "METADATA_UNTETHERED_RIGHT_BATTERY"), case = meta(d, "METADATA_UNTETHERED_CASE_BATTERY"))

    private fun meta(d: BluetoothDevice, field: String): Int = runCatching {
        val key = BluetoothDevice::class.java.getField(field).getInt(null)
        BudsLogic.meta(BluetoothDevice::class.java.getMethod("getMetadata", Int::class.javaPrimitiveType).invoke(d, key) as? ByteArray)
    }.getOrDefault(-1)

    /** Leitura que o Android tem mas não deixa pública; se o sistema não deixar, fica sem (nada quebra). */
    private fun hidden(d: BluetoothDevice, method: String): Any? = runCatching { BluetoothDevice::class.java.getMethod(method).invoke(d) }.getOrNull()

    /** O celular agora (do aviso fixo do Android). */
    fun phone(ctx: Context): Pair<Int, Boolean> {
        val i = runCatching { ContextCompat.registerReceiver(ctx.applicationContext, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED) }.getOrNull()
            ?: return -1 to false
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pct = if (level < 0 || scale <= 0) -1 else (level * 100 / scale).coerceIn(0, 100)
        return pct to (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
    }

    /** Avisa (uma vez por item, até recarregar) o fone ou estojo que ficou baixo. O celular baixo o Hélio já mostra no estado. */
    private fun check(app: Context) {
        val rows = BudsLogic.rows(-1, false, _buds.value)
        val fresh = synchronized(armed) {
            val (warn, keep) = BudsLogic.alerts(armed, rows)
            armed.clear(); armed.addAll(keep)
            warn
        }
        fresh.forEach { HelioNotices.note(app, "bateria", BudsLogic.warning(it)) }
    }

    /** Para o estado do Hélio ("atento: fone esquerdo com 12%"); null quando os fones estão bem. */
    fun lowNote(): String? = BudsLogic.lows(BudsLogic.rows(-1, false, _buds.value)).firstOrNull()
}
