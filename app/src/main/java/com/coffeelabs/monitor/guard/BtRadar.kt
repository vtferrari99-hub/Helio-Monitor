package com.coffeelabs.monitor.guard

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import com.coffeelabs.monitor.data.RadarHit
import com.coffeelabs.monitor.data.RadarLogic
import com.coffeelabs.monitor.data.RadarSight
import com.coffeelabs.monitor.data.RadarView
import java.util.concurrent.ConcurrentHashMap

/**
 * Radar Bluetooth: escuta por alguns segundos o que os aparelhos por perto anunciam para todo mundo.
 * Não conecta, não pareia e não transmite nada; nada sai do celular.
 * Só fica guardado (no próprio aparelho, por até 48 h) o endereço dos rastreadores para conferir,
 * para o Hélio saber dizer quando um deles continua com você.
 */
object BtRadar {
    const val SCAN_MS = 8_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_radar", Context.MODE_PRIVATE)
    private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** O que pedir ao Android: "Dispositivos próximos" (12+) e a localização, que ele exige para entregar os anúncios. */
    fun permissions(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
    }.toTypedArray()

    fun allowed(ctx: Context): Boolean =
        granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) && (Build.VERSION.SDK_INT < 31 || granted(ctx, Manifest.permission.BLUETOOTH_SCAN))

    private fun locationOn(ctx: Context): Boolean =
        runCatching { ctx.getSystemService(LocationManager::class.java)?.isLocationEnabled == true }.getOrDefault(false)

    /** Última lista, na ordem em que foi mostrada (para "o 2 é meu"). */
    @Volatile private var lastList: List<RadarHit> = emptyList()
    fun last(): List<RadarHit> = lastList

    private fun sights(ctx: Context): List<RadarSight> = prefs(ctx).getStringSet("sights", emptySet()).orEmpty().mapNotNull { RadarLogic.decode(it) }

    /**
     * Varre por [ms] (bloqueia: chame fora da tela). [onProgress] recebe a lista parcial enquanto os aparelhos vão aparecendo,
     * para os pontos acenderem no radar um a um.
     */
    @SuppressLint("MissingPermission")
    fun scan(ctx: Context, ms: Long = SCAN_MS, onProgress: (List<RadarHit>) -> Unit = {}): RadarView {
        val ok = allowed(ctx)
        val loc = locationOn(ctx)
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        val enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        if (!ok || !enabled || adapter == null) return RadarView(enabled, ok, loc, emptyList())
        val scanner = runCatching { adapter.bluetoothLeScanner }.getOrNull() ?: return RadarView(false, ok, loc, emptyList())
        val heard = listen(ctx, adapter, scanner, ms, null, onProgress) ?: return RadarView(enabled, ok, loc, emptyList())
        val hits = RadarLogic.order(heard)
        lastList = hits
        val all = RadarLogic.merge(sights(ctx), hits, System.currentTimeMillis())
        prefs(ctx).edit().putStringSet("sights", all.map { RadarLogic.encode(it) }.toSet()).apply()
        return RadarView(true, true, loc, hits, RadarLogic.following(all, hits))
    }

    /**
     * Guarda de rastreadores: escuta curta e FILTRADA (só anúncios de rastreador), feita para rodar com o Hélio fechado
     * (com filtro o Android deixa ouvir com a tela apagada). Não mexe na lista nem nos pontos do radar da tela.
     * null = não deu para ouvir (sem permissão, Bluetooth desligado ou o Android recusou a varredura).
     */
    @SuppressLint("MissingPermission")
    fun listenTrackers(ctx: Context, ms: Long = 6_000L): List<RadarHit>? {
        if (!allowed(ctx)) return null
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return null
        val scanner = runCatching { adapter.bluetoothLeScanner }.getOrNull() ?: return null
        return listen(ctx, adapter, scanner, ms, trackerFilters()) {}
    }

    private fun shortUuid(id: Int): ParcelUuid = ParcelUuid.fromString(String.format(java.util.Locale.US, "%08x-0000-1000-8000-00805f9b34fb", id))

    /** Só o que identifica rastreador: rede Buscar da Apple (dados do fabricante começando em 0x12) e os serviços dos outros. */
    private fun trackerFilters(): List<ScanFilter> = buildList {
        add(ScanFilter.Builder().setManufacturerData(RadarLogic.APPLE_ID, byteArrayOf(0x12), byteArrayOf(0xFF.toByte())).build())
        for (id in RadarLogic.TRACKER_SERVICES) {
            add(ScanFilter.Builder().setServiceUuid(shortUuid(id)).build())
            // serviço que vem só como "dados do serviço" (sem estar na lista de serviços): qualquer primeiro byte vale
            add(ScanFilter.Builder().setServiceData(shortUuid(id), byteArrayOf(0), byteArrayOf(0)).build())
        }
    }

    /**
     * Ouve os anúncios por [ms] e devolve o que apareceu. [filters] = null ouve tudo (radar da tela).
     * null = o Android não deixou começar a varredura.
     */
    @SuppressLint("MissingPermission")
    private fun listen(
        ctx: Context, adapter: BluetoothAdapter, scanner: BluetoothLeScanner, ms: Long,
        filters: List<ScanFilter>?, onProgress: (List<RadarHit>) -> Unit,
    ): List<RadarHit>? {
        // seus: pareados com este celular e os que você confirmou
        // pareados: o Android reconhece o aparelho mesmo quando ele troca de endereço, e já sabe o nome dele
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
            .mapNotNull { d -> d.address?.let { it to nameOf(d) } }.toMap()
        val mine = ConnWatch.knownDevices(ctx) + bonded.keys
        val found = ConcurrentHashMap<String, RadarHit>()
        var pushed = 0L
        var failed = false
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = take(result)
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { take(it) }
            override fun onScanFailed(errorCode: Int) { failed = true }

            private fun take(r: ScanResult) {
                val addr = r.device?.address ?: return
                val rec = r.scanRecord
                val mfr = HashMap<Int, ByteArray>()
                rec?.manufacturerSpecificData?.let { sa -> for (i in 0 until sa.size()) sa.valueAt(i)?.let { mfr[sa.keyAt(i)] = it } }
                val uuids = rec?.serviceUuids.orEmpty().mapNotNull { RadarLogic.uuid16(it.uuid) }.toSet()
                val data = HashMap<Int, ByteArray>()
                rec?.serviceData?.forEach { (k, v) -> if (k != null && v != null) RadarLogic.uuid16(k.uuid)?.let { data[it] = v } }
                val (tracker, near) = RadarLogic.classify(mfr, uuids, data)
                val prev = found[addr]
                found[addr] = RadarHit(
                    addr,
                    // nome: o que ele anuncia; senão o que o celular já conhece dele (pareado ou visto antes)
                    rec?.deviceName?.takeIf { it.isNotBlank() } ?: prev?.name ?: bonded[addr] ?: r.device?.let { nameOf(it) },
                    // fica a leitura mais forte da varredura; leitura que o Android não mediu (127) não conta
                    maxOf(RadarLogic.validRssi(r.rssi) ?: RadarLogic.NO_RSSI, prev?.rssi ?: RadarLogic.NO_RSSI),
                    RadarLogic.maker(mfr.keys) ?: prev?.maker,
                    tracker ?: prev?.tracker,
                    near ?: prev?.nearOwner,
                    mine = addr in mine,
                )
                val t = SystemClock.elapsedRealtime()
                if (t - pushed > 400) { pushed = t; onProgress(found.values.toList()) }
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        if (runCatching { scanner.startScan(filters, settings, cb) }.isFailure) return null
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            runCatching { scanner.stopScan(cb) }
        }
        return if (failed && found.isEmpty()) null else found.values.toList()
    }

    /** Nome que o celular já guarda do aparelho (o apelido que você deu vem primeiro). Só lê a memória do Android: não conecta. */
    @SuppressLint("MissingPermission")
    private fun nameOf(d: BluetoothDevice): String? =
        (if (Build.VERSION.SDK_INT >= 30) runCatching { d.alias }.getOrNull() else null)?.takeIf { it.isNotBlank() }
            ?: runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() }

    /** "o 2 é meu": não aparece mais como rastreador para conferir. */
    fun markMine(ctx: Context, addr: String) {
        ConnWatch.markKnown(ctx, addr)
        lastList = lastList.map { if (it.addr == addr) it.copy(mine = true) else it }
    }
}
