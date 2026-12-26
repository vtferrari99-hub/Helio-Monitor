package com.coffeelabs.monitor.control

import android.app.NotificationManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.provider.Settings

/**
 * Ajustes que o Android deixa um app mudar direto, sem você abrir as Configurações:
 * brilho e tempo para apagar a tela (permissão "alterar configurações", dada uma vez),
 * lanterna e volume (livres) e Não perturbe (permissão dada uma vez).
 */
class DeviceControl(private val ctx: Context) {

    fun canWrite() = Settings.System.canWrite(ctx)

    // ---------- brilho ----------
    fun brightness(): Int = runCatching {
        Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255
    }.getOrDefault(-1)

    fun autoBrightness(): Boolean = runCatching {
        Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    }.getOrDefault(false)

    fun setBrightness(pct: Int): Boolean = canWrite() && runCatching {
        val cr = ctx.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (pct.coerceIn(1, 100) * 255 / 100).coerceAtLeast(3))
    }.getOrDefault(false)

    fun setAutoBrightness(on: Boolean): Boolean = canWrite() && runCatching {
        Settings.System.putInt(
            ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        )
    }.getOrDefault(false)

    // ---------- tempo para apagar a tela ----------
    fun timeoutMs(): Int = runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) }.getOrDefault(-1)

    fun setTimeout(ms: Int): Boolean = canWrite() && runCatching {
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms.coerceIn(15_000, 30 * 60_000))
    }.getOrDefault(false)

    // ---------- lanterna ----------
    fun torch(on: Boolean): Boolean = runCatching {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return false
        cm.setTorchMode(id, on)
        true
    }.getOrDefault(false)

    // ---------- volume ----------
    enum class Stream(val id: Int, val nome: String) {
        MEDIA(AudioManager.STREAM_MUSIC, "mídia"),
        RING(AudioManager.STREAM_RING, "toque"),
        ALARM(AudioManager.STREAM_ALARM, "alarme"),
        NOTIF(AudioManager.STREAM_NOTIFICATION, "notificações"),
    }

    fun volume(s: Stream): Int {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(s.id).coerceAtLeast(1)
        return am.getStreamVolume(s.id) * 100 / max
    }

    /** [showUi] = mostrar a barra de volume do Android (o pop-up do som do Hélio já mostra a dele, então lá fica falso). */
    fun setVolume(s: Stream, pct: Int, showUi: Boolean = true): Boolean = runCatching {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(s.id)
        am.setStreamVolume(s.id, (pct.coerceIn(0, 100) * max + 50) / 100, if (showUi) AudioManager.FLAG_SHOW_UI else 0)
        true
    }.getOrDefault(false)

    fun vibrate(on: Boolean): Boolean = runCatching {
        ctx.getSystemService(AudioManager::class.java).ringerMode = if (on) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
        true
    }.getOrDefault(false)

    // ---------- Wi-Fi e Bluetooth (só leitura: ligar/desligar é pelo pop-up do Android) ----------
    fun wifiOn(): Boolean? = runCatching { ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled }.getOrNull()

    fun btOn(): Boolean? = runCatching { ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled }.getOrNull()

    /** Android 12+: ligar/desligar Bluetooth pede "Dispositivos próximos". */
    /** Hélio Toque: cortina do Hélio por cima enquanto ele toca em outro app. */
    fun touchCurtain(): Boolean = com.coffeelabs.monitor.guard.HelioTouch.curtainOn(ctx)
    fun setTouchCurtain(on: Boolean) = com.coffeelabs.monitor.guard.HelioTouch.setCurtainOn(ctx, on)

    fun btAllowed(): Boolean = android.os.Build.VERSION.SDK_INT < 31 ||
        ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED

    // ---------- Não perturbe ----------
    fun dndAllowed() = ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun dnd(): Boolean = ctx.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

    fun setDnd(on: Boolean): Boolean = dndAllowed() && runCatching {
        ctx.getSystemService(NotificationManager::class.java)
            .setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        true
    }.getOrDefault(false)
}
