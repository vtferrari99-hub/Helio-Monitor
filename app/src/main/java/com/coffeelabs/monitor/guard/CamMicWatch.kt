package com.coffeelabs.monitor.guard

import android.Manifest
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.CamMicLogic
import com.coffeelabs.monitor.data.CamSuspects
import com.coffeelabs.monitor.data.Perms

/**
 * Vigia de câmera e microfone. O Android avisa quando a câmera fica ocupada e quando há gravação de áudio
 * (sem dizer quem). Com a tela apagada e sem ligação → aviso vermelho. O resto vai para o histórico da aba Segundo plano.
 * Funciona enquanto o Hélio estiver ativo no celular (firewall, notificações ou "Ei, Hélio" mantêm ele de pé).
 * O Hélio não usa a câmera; o microfone dele ("Ei, Hélio") é descontado.
 */
object CamMicWatch {
    // fonte de áudio da escuta de palavra de ativação do sistema ("Ok Google", "Oi Bixby")
    private const val SOURCE_HOTWORD = 1999

    @Volatile private var started = false
    private val busyCams = HashSet<String>()
    @Volatile private var micOn = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cammic", Context.MODE_PRIVATE)

    fun events(ctx: Context, now: Long = System.currentTimeMillis()): List<CamMicLogic.Event> =
        CamMicLogic.decode(prefs(ctx).getString("events", null), now)

    /** Hora do último uso de câmera com a tela apagada (7 dias), ou null. */
    fun lastBadCamera(ctx: Context, now: Long = System.currentTimeMillis()): Long? =
        events(ctx, now).lastOrNull { it.kind == CamMicLogic.Kind.CAMERA && it.level == CamMicLogic.Level.BAD }?.time

    /**
     * 1.98.0: vasculha quem rodava escondido perto de [at] (± 2 min) com o que o Android anota: serviço em primeiro
     * plano e a permissão de câmera de cada app. Null = sem acesso ao uso (o Hélio não consegue ver).
     */
    fun suspects(ctx: Context, at: Long): CamSuspects.Result? {
        if (!Perms.hasUsageAccess(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        val from = at - CamSuspects.LOOKBACK_MS
        val to = at + CamSuspects.WINDOW_MS
        val ev = runCatching { usm.queryEvents(from, to) }.getOrNull() ?: return null
        val raw = ArrayList<CamSuspects.Raw>()
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == CamSuspects.FGS_START || e.eventType == CamSuspects.FGS_STOP) raw += CamSuspects.Raw(e.eventType, e.packageName, e.timeStamp)
        }
        val pm = ctx.packageManager
        return CamSuspects.judge(
            at, CamSuspects.spans(raw, from, to), ctx.packageName,
            perms = { p ->
                (pm.checkPermission(Manifest.permission.CAMERA, p) == PackageManager.PERMISSION_GRANTED) to
                    (pm.checkPermission("android.permission.FOREGROUND_SERVICE_CAMERA", p) == PackageManager.PERMISSION_GRANTED)
            },
            label = { p -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) },
        )
    }

    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        val h = Handler(Looper.getMainLooper())
        runCatching {
            app.getSystemService(CameraManager::class.java)?.registerAvailabilityCallback(object : CameraManager.AvailabilityCallback() {
                override fun onCameraUnavailable(cameraId: String) {
                    val was = busyCams.isNotEmpty()
                    busyCams += cameraId
                    if (!was) seen(app, CamMicLogic.Kind.CAMERA)
                }
                override fun onCameraAvailable(cameraId: String) { busyCams -= cameraId }
            }, h)
        }
        runCatching {
            app.getSystemService(AudioManager::class.java)?.registerAudioRecordingCallback(object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    val live = configs.filter { !(android.os.Build.VERSION.SDK_INT >= 29 && it.isClientSilenced) }
                    val hot = live.count { it.clientAudioSource == SOURCE_HOTWORD }
                    val n = CamMicLogic.foreignRecordings(live.size, hot, com.coffeelabs.monitor.voice.WakeService.running)
                    val was = micOn
                    micOn = n > 0
                    if (micOn && !was) seen(app, CamMicLogic.Kind.MIC)
                }
            }, h)
        }
    }

    /** App que está na tela agora (pelo acesso ao uso, últimos 10 min). */
    private fun foreground(ctx: Context): String? {
        if (!Perms.hasUsageAccess(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val ev = runCatching { usm.queryEvents(now - 10 * 60_000L, now) }.getOrNull() ?: return null
        var last: String? = null
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        return last
    }

    private fun seen(ctx: Context, kind: CamMicLogic.Kind) {
        // o callback chega na linha principal: a leitura do uso vai para outra
        Thread {
            runCatching {
                val pm = ctx.packageManager
                val screenOn = ctx.getSystemService(PowerManager::class.java)?.isInteractive != false
                val locked = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
                val mode = ctx.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
                val inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
                val fg = if (screenOn && !locked) foreground(ctx) else null
                val perm = if (kind == CamMicLogic.Kind.CAMERA) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO
                val m = CamMicLogic.Moment(
                    screenOn = screenOn,
                    // tela acesa e bloqueada: desbloqueio pelo rosto usa a câmera (uso normal)
                    inCall = inCall || (screenOn && locked),
                    fgLabel = fg?.let { p -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) },
                    fgHasPerm = fg?.let { p -> pm.checkPermission(perm, p) == PackageManager.PERMISSION_GRANTED },
                )
                val level = CamMicLogic.judge(m)
                val now = System.currentTimeMillis()
                val p = prefs(ctx)
                synchronized(this) {
                    val list = events(ctx, now) + CamMicLogic.Event(now, kind, level, m.fgLabel)
                    p.edit().putString("events", CamMicLogic.encode(list)).apply()
                }
                // aviso na hora só no vermelho (tela apagada, sem ligação); o amarelo fica no histórico da aba
                if (level == CamMicLogic.Level.BAD && CamMicLogic.cooled(p.getLong("last:${kind.name}", 0L), now)) {
                    p.edit().putLong("last:${kind.name}", now).apply()
                    // 1.98.0: a câmera com a tela apagada já vem com os suspeitos da hora (quem rodava escondido por perto)
                    val who = if (kind == CamMicLogic.Kind.CAMERA) suspects(ctx, now)?.let { " " + CamSuspects.text(it) } else null
                    val text = CamMicLogic.text(kind, level, m) + (who ?: "")
                    HelioFirewall.noteRoom(ctx, "${CamMicLogic.title(kind, level)}. $text")
                    HelioPopup.show(
                        ctx, "cammic:${kind.name}", CamMicLogic.title(kind, level), text, HelioPopup.Tone.BAD,
                        listOf(HelioPopup.Btn.Ask("Ver segundo plano", BgScan.ASK_OPEN), HelioPopup.Btn.Panic("Trava de pânico")),
                        force = true, channel = MonitorApp.CHANNEL_CONN,
                    )
                }
            }
        }.start()
    }
}
