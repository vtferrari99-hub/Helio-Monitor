package com.coffeelabs.monitor.guard

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.SystemClock
import com.coffeelabs.monitor.data.RadarHit
import com.coffeelabs.monitor.data.RadarLogic
import java.util.concurrent.ConcurrentHashMap

/**
 * Escuta Bluetooth contínua para a caça ao rastreador e a varredura de quarto (chat Campo).
 * Fica ligada só com a tela aberta (start/stop). Só ouve anúncios: não conecta, não pareia, nada sai do celular.
 */
class BtLive(ctx: Context) {
    private val app = ctx.applicationContext
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter

    /** Último anúncio de cada aparelho: o que ele é e quando foi ouvido (relógio desde que o celular ligou, ms). */
    data class Heard(val hit: RadarHit, val at: Long, val smooth: Float)

    private val heard = ConcurrentHashMap<String, Heard>()
    @Volatile private var running = false
    @Volatile var failed = false
        private set

    fun allowed(): Boolean = BtRadar.allowed(app)
    fun enabled(): Boolean = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    private val mine: Set<String> by lazy {
        @SuppressLint("MissingPermission")
        val bonded = runCatching { adapter?.bondedDevices?.mapNotNull { it.address }.orEmpty().toSet() }.getOrDefault(emptySet())
        ConnWatch.knownDevices(app) + bonded
    }

    private val cb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = take(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { take(it) }
        override fun onScanFailed(errorCode: Int) { failed = true }
    }

    @SuppressLint("MissingPermission")
    private fun take(r: ScanResult) {
        val addr = r.device?.address ?: return
        val rssi = RadarLogic.validRssi(r.rssi) ?: return
        val rec = r.scanRecord
        val mfr = HashMap<Int, ByteArray>()
        rec?.manufacturerSpecificData?.let { sa -> for (i in 0 until sa.size()) sa.valueAt(i)?.let { mfr[sa.keyAt(i)] = it } }
        val uuids = rec?.serviceUuids.orEmpty().mapNotNull { RadarLogic.uuid16(it.uuid) }.toSet()
        val data = HashMap<Int, ByteArray>()
        rec?.serviceData?.forEach { (k, v) -> if (k != null && v != null) RadarLogic.uuid16(k.uuid)?.let { data[it] = v } }
        val (tracker, near) = RadarLogic.classify(mfr, uuids, data)
        val prev = heard[addr]
        val name = rec?.deviceName?.takeIf { it.isNotBlank() } ?: prev?.hit?.name
        // média que anda: o sinal Bluetooth pula vários dB de um anúncio para o outro
        val smooth = prev?.smooth?.let { it + (rssi - it) * 0.35f } ?: rssi.toFloat()
        heard[addr] = Heard(
            RadarHit(addr, name, rssi, RadarLogic.maker(mfr.keys) ?: prev?.hit?.maker, tracker ?: prev?.hit?.tracker, near ?: prev?.hit?.nearOwner, addr in mine),
            SystemClock.elapsedRealtime(),
            smooth,
        )
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        if (!allowed() || !enabled()) return false
        val scanner = runCatching { adapter?.bluetoothLeScanner }.getOrNull() ?: return false
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).build()
        failed = false
        running = runCatching { scanner.startScan(null, settings, cb) }.isSuccess
        return running
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!running) return
        runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
        running = false
    }

    /** Aparelhos ouvidos nos últimos [withinMs] ms, rastreadores para conferir primeiro e depois do mais forte. */
    fun devices(withinMs: Long = 15_000L): List<Heard> {
        val now = SystemClock.elapsedRealtime()
        return heard.values.filter { now - it.at <= withinMs }
            .sortedWith(compareByDescending<Heard> { it.hit.suspect }.thenByDescending { it.smooth })
    }

    /** Sinal (média que anda) do aparelho, se ouvido nos últimos [freshMs] ms. */
    fun rssi(addr: String, freshMs: Long): Float? {
        val h = heard[addr] ?: return null
        return h.smooth.takeIf { SystemClock.elapsedRealtime() - h.at <= freshMs }
    }

    fun clear() = heard.clear()
}
