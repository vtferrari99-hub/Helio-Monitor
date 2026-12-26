package com.coffeelabs.monitor.guard

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.coffeelabs.monitor.data.HeadingLogic

/**
 * Bússola do Hélio (sensor de rotação do Android: magnetômetro + giroscópio + acelerômetro).
 * [heading] = para onde o celular aponta (deitado: o topo; em pé: a câmera de trás). [back] = sempre a câmera de trás.
 * Só lê com start(); nada sai do celular.
 */
class HeadingSensor(ctx: Context) : SensorEventListener {
    private val sm = ctx.applicationContext.getSystemService(SensorManager::class.java)
    private val rot: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val r = FloatArray(9)
    @Volatile private var running = false

    val available: Boolean get() = rot != null
    @Volatile var heading: Float = 0f; private set
    @Volatile var back: Float = 0f; private set
    @Volatile var ready: Boolean = false; private set

    fun start(): Boolean {
        val s = rot ?: return false
        if (running) return true
        running = runCatching { sm?.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME) == true }.getOrDefault(false)
        return running
    }

    fun stop() {
        if (!running) return
        runCatching { sm?.unregisterListener(this) }
        running = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        runCatching { SensorManager.getRotationMatrixFromVector(r, e.values) }.onFailure { return }
        val h = HeadingLogic.azimuth(r)
        val b = HeadingLogic.back(r)
        // suaviza sem dar a volta errada no 0°/360°
        heading = if (!ready) h else HeadingLogic.norm(heading + HeadingLogic.rel(h, heading) * 0.25f)
        back = if (!ready) b else HeadingLogic.norm(back + HeadingLogic.rel(b, back) * 0.25f)
        ready = true
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
