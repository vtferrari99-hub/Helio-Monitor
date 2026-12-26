package com.coffeelabs.monitor.guard

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.coffeelabs.monitor.data.RadarLogic
import com.coffeelabs.monitor.data.StepDetect
import com.coffeelabs.monitor.data.WalkLocate
import com.coffeelabs.monitor.data.WalkSample
import com.coffeelabs.monitor.data.WalkTrack
import kotlin.math.sqrt

/**
 * "Localizar andando" (1.65.0): enquanto você anda com o celular na mão, o Hélio ouve só aquele aparelho Bluetooth,
 * conta os passos pelo acelerômetro e lê a bússola. Cada passo vira um ponto do caminho com o sinal ouvido ali.
 * Não conecta no aparelho, não usa GPS e nada sai do celular; o caminho fica só na memória e some no fim.
 */
object WalkRadar {
    const val MAX_MS = 45_000L

    data class Walk(val samples: List<WalkSample>, val steps: Int, val heard: Boolean)

    /** Anda e ouve por até [MAX_MS] (para antes quando já basta). Bloqueia: chame fora da tela. null = não deu para começar. */
    @SuppressLint("MissingPermission")
    fun run(ctx: Context, addr: String, maxMs: Long = MAX_MS): Walk? {
        val app = ctx.applicationContext
        if (!BtRadar.allowed(app)) return null
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return null
        val scanner = runCatching { adapter.bluetoothLeScanner }.getOrNull() ?: return null
        val sm = app.getSystemService(SensorManager::class.java) ?: return null
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return null
        val heading = HeadingSensor(app)
        if (!heading.start()) return null
        val track = WalkTrack()
        val steps = StepDetect()
        var heard = false
        val lock = Any()
        val stepListener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                if (steps.feed(SystemClock.elapsedRealtime(), m) && heading.ready) synchronized(lock) { track.step(heading.heading) }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val r = RadarLogic.validRssi(result.rssi) ?: return
                heard = true
                synchronized(lock) { track.hear(r) }
            }
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { onScanResult(0, it) }
        }
        val filter = runCatching { listOf(ScanFilter.Builder().setDeviceAddress(addr).build()) }.getOrNull() ?: run { heading.stop(); return null }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        if (!runCatching { sm.registerListener(stepListener, acc, SensorManager.SENSOR_DELAY_GAME) }.getOrDefault(false)) { heading.stop(); return null }
        if (runCatching { scanner.startScan(filter, settings, cb) }.isFailure) { sm.unregisterListener(stepListener); heading.stop(); return null }
        val start = SystemClock.elapsedRealtime()
        try {
            while (SystemClock.elapsedRealtime() - start < maxMs) {
                Thread.sleep(400)
                val done = synchronized(lock) { WalkLocate.enough(track.samples(), track.steps) }
                if (done) break
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            runCatching { scanner.stopScan(cb) }
            runCatching { sm.unregisterListener(stepListener) }
            heading.stop()
        }
        return synchronized(lock) { track.flush(); Walk(track.samples(), track.steps, heard) }
    }
}
