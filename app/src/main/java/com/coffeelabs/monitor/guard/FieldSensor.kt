package com.coffeelabs.monitor.guard

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.coffeelabs.monitor.data.FieldLogic

/**
 * Magnetômetro do chat Campo. Só lê enquanto o chat Campo está na tela (start/stop) e nada sai do celular.
 * Lê o mais rápido que o aparelho deixa (o Android 12+ libera acima de 200 Hz com a permissão
 * HIGH_SAMPLING_RATE_SENSORS, que é automática) para dar para ver o 60 Hz de fio com corrente.
 */
class FieldSensor(ctx: Context) : SensorEventListener {
    private val sm = ctx.applicationContext.getSystemService(SensorManager::class.java)
    private val mag: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    val available: Boolean get() = mag != null

    /** Última leitura, em µT, no eixo do aparelho. */
    @Volatile var x = 0f; private set
    @Volatile var y = 0f; private set
    @Volatile var z = 0f; private set
    @Volatile var count = 0L; private set
    /** true = o próprio Android acha a leitura pouco confiável (pede o "8 no ar" para calibrar a bússola). */
    @Volatile var unreliable = false; private set

    // janela curta (~0,5 s) da força do campo, para o 60 Hz
    private val win = FloatArray(WINDOW)
    private val winT = LongArray(WINDOW)
    private var head = 0
    private var filledWin = 0
    private val lock = Any()

    @Volatile private var running = false

    fun start(): Boolean {
        val s = mag ?: return false
        if (running) return true
        running = runCatching { sm?.registerListener(this, s, SensorManager.SENSOR_DELAY_FASTEST) == true }.getOrDefault(false)
        return running
    }

    fun stop() {
        if (!running) return
        runCatching { sm?.unregisterListener(this) }
        running = false
        synchronized(lock) { head = 0; filledWin = 0 }
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.values.size < 3) return
        x = e.values[0]; y = e.values[1]; z = e.values[2]
        count++
        val m = FieldLogic.magnitude(x, y, z)
        synchronized(lock) {
            win[head] = m
            winT[head] = e.timestamp
            head = (head + 1) % WINDOW
            if (filledWin < WINDOW) filledWin++
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        unreliable = accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
    }

    fun magnitude(): Float = FieldLogic.magnitude(x, y, z)

    /** Leituras por segundo que o aparelho está entregando agora. */
    fun rate(): Float {
        synchronized(lock) {
            if (filledWin < 2) return 0f
            val last = (head - 1 + WINDOW) % WINDOW
            val first = (head - filledWin + WINDOW) % WINDOW
            return FieldLogic.rate(filledWin, winT[first], winT[last])
        }
    }

    /** Força do 60 Hz agora (µT), ou null quando o celular lê devagar demais para ver isso. */
    fun hum(): Float? {
        val vals: FloatArray
        val rate: Float
        synchronized(lock) {
            if (filledWin < 32) return null
            val n = filledWin
            vals = FloatArray(n)
            val start = (head - n + WINDOW) % WINDOW
            for (i in 0 until n) vals[i] = win[(start + i) % WINDOW]
            rate = FieldLogic.rate(n, winT[start], winT[(head - 1 + WINDOW) % WINDOW])
        }
        return FieldLogic.hum(vals, rate)
    }

    companion object {
        private const val WINDOW = 256
    }
}
