package com.coffeelabs.monitor.guard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.coffeelabs.monitor.data.GlassesLogic
import com.coffeelabs.monitor.data.GlassesProblem
import com.coffeelabs.monitor.data.GlassesResult
import com.coffeelabs.monitor.data.GlassesView
import com.meta.wearable.dat.camera.Stream
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.types.PhotoData
import com.meta.wearable.dat.camera.types.StreamConfiguration
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.camera.types.VideoQuality
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.SpecificDeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.Device
import com.meta.wearable.dat.core.types.DeviceCompatibility
import com.meta.wearable.dat.core.types.DeviceIdentifier
import com.meta.wearable.dat.core.types.DeviceSessionError
import com.meta.wearable.dat.core.types.LinkState
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.RegistrationState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Ligação do Hélio com os óculos Ray-Ban Meta pelo kit oficial da Meta (Device Access Toolkit 1.1).
 *
 * Regras (tese de 25/11/2026):
 * - conector "Óculos" desligado de fábrica (aba APIs, ligar pede a digital);
 * - cada pedido abre uma sessão, liga a câmera, faz o trabalho e fecha tudo: a câmera nunca fica ligada sozinha;
 * - a foto chega aqui como bytes, vira JPEG sem EXIF/GPS e vai direto para o Cofre;
 * - a telemetria do kit está desligada no manifesto (ANALYTICS_OPT_OUT);
 * - a trava (pânico) encerra a sessão na hora.
 */
object GlassesLink {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_oculos", Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("on", false)
    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        if (!on) release()
    }

    /** Modo silencioso: com o som saindo pelos óculos, a fala do Hélio vira um bip. */
    fun quiet(ctx: Context): Boolean = prefs(ctx).getBoolean("quiet", false)
    fun setQuiet(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("quiet", on).apply()

    /** Modo guarda: avisos médios e graves viram uma frase curta no ouvido (só com o som saindo pelos óculos). */
    fun guard(ctx: Context): Boolean = prefs(ctx).getBoolean("guard", false)
    fun setGuard(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("guard", on).apply()

    fun metaAiInstalled(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(GlassesLogic.META_AI_PKG, 0); true }.getOrDefault(false)

    fun btAllowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** O som do celular está saindo pelos óculos agora? (aparelho de áudio Bluetooth com nome de Ray-Ban/Meta) */
    fun audioOnGlasses(ctx: Context): Boolean = runCatching {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return@runCatching false
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { d ->
            (d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || d.type == 26 /* BLE headset */) &&
                GlassesLogic.isGlassesName(d.productName?.toString())
        }
    }.getOrDefault(false)

    @Volatile private var started = false
    @Volatile private var initError: String? = null

    /** Sobe o kit uma vez (precisa do conector ligado e de "Dispositivos próximos"). */
    @Synchronized fun ensureInit(ctx: Context): Boolean {
        if (started) return true
        if (!enabled(ctx) || !btAllowed(ctx)) return false
        var ok = true
        runCatching {
            Wearables.initialize(ctx.applicationContext).onFailure { e, _ -> ok = false; initError = e.description }
        }.onFailure { ok = false; initError = it.message }
        started = ok
        if (ok) initError = null
        return started
    }

    private fun registered(): Boolean = runCatching {
        runBlocking { withTimeoutOrNull(1_500) { Wearables.registrationState.first() } } == RegistrationState.REGISTERED
    }.getOrDefault(false)

    /** Os óculos no rosto e conectados primeiro, depois conectados, depois compatíveis (mesma ordem do exemplo da Meta). */
    private fun rank(d: Device): Int = when {
        d.linkState == LinkState.CONNECTED && d.donState.toString() == "DONNED" -> 0
        d.linkState == LinkState.CONNECTED -> 1
        d.compatibility == DeviceCompatibility.COMPATIBLE -> 2
        else -> 3
    }

    private fun preferred(): Pair<DeviceIdentifier, Device>? = runCatching {
        Wearables.devices.value.mapNotNull { id -> Wearables.devicesMetadata[id]?.value?.let { id to it } }.minByOrNull { rank(it.second) }
    }.getOrNull()

    /** Estado dos óculos agora, sem abrir a câmera. */
    fun view(ctx: Context): GlassesView {
        val on = enabled(ctx)
        val meta = metaAiInstalled(ctx)
        val bt = btAllowed(ctx)
        val audio = audioOnGlasses(ctx)
        if (!on || !meta || !bt || !ensureInit(ctx)) return GlassesView(on, meta, bt, ready = false, registered = false, audioOnGlasses = audio)
        val reg = registered()
        val d = preferred()?.second
        return GlassesView(
            on = true, metaAi = meta, btAllowed = true, ready = true, registered = reg,
            name = d?.name?.takeIf { it.isNotBlank() },
            connected = d?.linkState == LinkState.CONNECTED,
            worn = when (d?.donState?.toString()) { "DONNED" -> true; "DOFFED" -> false; else -> null },
            battery = d?.batteryLevel?.takeIf { it > 0 },
            charging = when (d?.chargingState?.toString()) { "CHARGING" -> true; "NOT_CHARGING" -> false; else -> null },
            hot = d?.thermalLevel?.toString() in setOf("SEVERE", "CRITICAL", "EMERGENCY", "SHUTDOWN"),
            update = d?.compatibility == DeviceCompatibility.DEVICE_UPDATE_REQUIRED,
            audioOnGlasses = audio,
        )
    }

    // ---------- sessão com a câmera ----------

    private val busy = Mutex()
    @Volatile private var session: DeviceSession? = null

    /** Encerra a sessão do Hélio com os óculos (soltar óculos, conector desligado, trava). */
    fun release() {
        runCatching { session?.stop() }
        session = null
    }

    private fun failOf(e: DeviceSessionError?): GlassesResult.Fail = when (e) {
        null -> GlassesResult.Fail(GlassesProblem.FAILED)
        DeviceSessionError.DAT_APP_ON_THE_GLASSES_UPDATE_REQUIRED -> GlassesResult.Fail(GlassesProblem.UPDATE)
        DeviceSessionError.NOT_REGISTERED -> GlassesResult.Fail(GlassesProblem.NOT_REGISTERED)
        else -> GlassesResult.Fail(GlassesProblem.FAILED, e.description)
    }

    /**
     * Abre uma sessão nos óculos preferidos, confere a permissão da câmera, liga o vídeo, roda [work] e fecha tudo.
     * [camera] = false: só abre e fecha a sessão (para "conectar óculos").
     */
    suspend fun <T> withSession(ctx: Context, camera: Boolean, work: suspend (Stream?) -> GlassesResult<T>): GlassesResult<T> {
        if (!busy.tryLock()) return GlassesResult.Fail(GlassesProblem.BUSY)
        try {
            if (!enabled(ctx)) return GlassesResult.Fail(GlassesProblem.OFF)
            if (!btAllowed(ctx)) return GlassesResult.Fail(GlassesProblem.NO_BLUETOOTH)
            if (!ensureInit(ctx)) return GlassesResult.Fail(GlassesProblem.NOT_READY, initError)
            if (!registered()) return GlassesResult.Fail(GlassesProblem.NOT_REGISTERED)
            val (id, dev) = preferred() ?: return GlassesResult.Fail(GlassesProblem.NO_GLASSES)
            if (dev.linkState != LinkState.CONNECTED) return GlassesResult.Fail(GlassesProblem.NO_GLASSES)
            if (dev.compatibility == DeviceCompatibility.DEVICE_UPDATE_REQUIRED) return GlassesResult.Fail(GlassesProblem.UPDATE)
            if (camera) {
                val status = runCatching { Wearables.checkPermissionStatus(Permission.CAMERA).getOrNull() }.getOrNull()
                if (status != PermissionStatus.Granted) return GlassesResult.Fail(GlassesProblem.CAMERA_PERMISSION)
            }
            val created = Wearables.createSession(SpecificDeviceSelector(id))
            val s = created.getOrNull() ?: return failOf(created.errorOrNull())
            session = s
            try {
                return coroutineScope {
                    var lastError: DeviceSessionError? = null
                    val errJob = launch { s.errors.collect { lastError = it } }
                    try {
                        s.start()
                        val st = withTimeoutOrNull(15_000) { s.state.first { it == DeviceSessionState.STARTED || it == DeviceSessionState.STOPPED } }
                        when {
                            st == null -> GlassesResult.Fail(GlassesProblem.TIMEOUT, "a sessão não abriu")
                            st == DeviceSessionState.STOPPED -> lastError?.let { failOf(it) } ?: GlassesResult.Fail(GlassesProblem.BUSY)
                            !camera -> work(null)
                            else -> streamAndWork(s, work)
                        }
                    } finally {
                        errJob.cancel()
                    }
                }
            } finally {
                runCatching { s.stop() }
                session = null
            }
        } finally {
            busy.unlock()
        }
    }

    private suspend fun <T> streamAndWork(s: DeviceSession, work: suspend (Stream?) -> GlassesResult<T>): GlassesResult<T> {
        // qualidade média e 15 quadros/s: ninguém olha o vídeo, ele só existe para a foto sair
        val cam = s.addCamera(StreamConfiguration(videoQuality = VideoQuality.MEDIUM, frameRate = 15)).getOrNull()
            ?: return GlassesResult.Fail(GlassesProblem.FAILED, "a câmera dos óculos não abriu")
        try {
            val stream = cam.stream
            if (stream.start().getOrNull() == null) return GlassesResult.Fail(GlassesProblem.FAILED, "o vídeo dos óculos não começou")
            var hot = false
            return coroutineScope {
                val errJob = launch { stream.errorStream.collect { e -> val n = e.toString().uppercase(); if ("THERMAL" in n || "PEAK_POWER" in n) hot = true } }
                try {
                    val live = withTimeoutOrNull(12_000) { stream.state.first { it == StreamState.STREAMING || it == StreamState.CLOSED } }
                    when {
                        hot -> GlassesResult.Fail(GlassesProblem.HOT)
                        live == null -> GlassesResult.Fail(GlassesProblem.TIMEOUT, "o vídeo não chegou")
                        live == StreamState.CLOSED -> GlassesResult.Fail(GlassesProblem.FAILED, "o vídeo fechou antes da foto")
                        else -> work(stream)
                    }
                } finally {
                    errJob.cancel()
                }
            }
        } finally {
            runCatching { cam.stop() }
        }
    }

    /** Foto dos óculos já em pé, sem metadado nenhum (só os pixels). null = não chegou. */
    suspend fun capture(stream: Stream, delaySeconds: Int = 0): Bitmap? {
        if (delaySeconds > 0) delay(delaySeconds * 1000L)
        val data = withTimeoutOrNull(20_000) { stream.capturePhoto().getOrNull() } ?: return null
        return when (data) {
            is PhotoData.Bitmap -> data.bitmap
            is PhotoData.HEIC -> decode(data.data)
            else -> null
        }
    }

    private fun decode(buf: java.nio.ByteBuffer): Bitmap? {
        val b = buf.duplicate().apply { rewind() }
        val bytes = ByteArray(b.remaining()).also { b.get(it) }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val turn = runCatching {
            when (android.media.ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (turn == 0f) return bmp
        return runCatching { Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(turn) }, true) }.getOrDefault(bmp)
    }

    /** JPEG só com os pixels: o Android não grava EXIF nem localização ao comprimir um Bitmap. */
    fun jpeg(bmp: Bitmap, quality: Int = 92): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
}
