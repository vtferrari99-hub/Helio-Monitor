package com.coffeelabs.monitor.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.coffeelabs.monitor.MainActivity
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.R
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Escuta do Hélio: com o app fechado (e a tela apagada), espera só a palavra "Hélio".
 *
 * - Tudo offline: quem ouve é o "ouvido" (pacote Vosk) na pasta privada do Hélio. Nada vai para a internet.
 * - O áudio não é guardado: passa por um vigia que só reconhece "hélio"; o resto vira [unk] e é jogado fora.
 *   Só depois de ouvir "Hélio" o reconhecimento completo pega o pedido (até 12 s) e ele vira uma fala sua na conversa.
 * - Notificação fixa enquanto ouve (exigência do Android e aviso para você), com o botão "Desligar".
 * - O Android só deixa ligar com o app na tela: depois de reiniciar o celular, abra o Hélio uma vez.
 * - Pânico, apagar, destrancar, GitHub e outras travas não valem por voz com o app fechado (ver WakeText.refusal).
 */
class WakeService : Service() {

    companion object {
        private const val NOTIF_ID = 5401
        private const val ACTION_STOP = "com.coffeelabs.monitor.voice.WAKE_STOP"
        private const val RATE = 16_000
        /** Depois de "Hélio": espera o pedido por até 6 s e ouve no máximo 12 s. */
        private const val WAIT_MS = 6_000L
        private const val MAX_MS = 12_000L
        /** Texto parado por esse tempo = você terminou de falar o pedido. */
        private const val SETTLE_MS = 1_300L
        /** Áudio de antes do "Hélio" que vai junto para o reconhecimento ("Hélio, preciso…" dito de uma vez). */
        private const val BACK_SAMPLES = RATE * 3 / 2

        @Volatile var running = false
            private set
        /** Último problema da escuta (o Hélio conta na conversa). */
        @Volatile var problem: String? = null

        fun micGranted(ctx: Context) =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        /** Liga a escuta. Precisa do app na tela. Devolve null se ligou, ou o motivo. */
        fun start(ctx: Context): String? {
            if (!WakeModel.installed(ctx)) return "o ouvido do Hélio ainda não está instalado"
            if (!micGranted(ctx)) return "falta a permissão do microfone"
            return runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, WakeService::class.java)); null }
                .getOrElse { "o Android não deixou ligar a escuta agora (abra o Hélio e tente de novo)" }
        }

        fun stop(ctx: Context) { runCatching { ctx.stopService(Intent(ctx, WakeService::class.java)) } }
    }

    @Volatile private var alive = false
    private var worker: Thread? = null
    private var wake: android.os.PowerManager.WakeLock? = null
    private val main = Handler(Looper.getMainLooper())
    private var tone: ToneGenerator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            WakePrefs.setOn(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        val ok = runCatching {
            ServiceCompat.startForeground(
                this, NOTIF_ID, notification(),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
        }.isSuccess
        if (!ok) {
            problem = "o Android não deixou o microfone ficar ligado em segundo plano"
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker?.isAlive != true) {
            alive = true
            running = true
            problem = null
            WakeDiag.reset(System.currentTimeMillis())
            // com a tela apagada o processador não pode dormir no meio da escuta
            runCatching {
                wake = getSystemService(android.os.PowerManager::class.java)
                    ?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "helio:escuta")
                    ?.also { it.setReferenceCounted(false); it.acquire() }
            }
            worker = Thread({ listen() }, "helio-escuta").also { it.start() }
        }
        // o Android não pode religar sozinho (o microfone só liga com o app na tela): quem religa é você ao abrir o Hélio
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        alive = false
        running = false
        worker?.interrupt()
        worker = null
        runCatching { wake?.release() }
        wake = null
        runCatching { tone?.release() }
        tone = null
        super.onDestroy()
    }

    /** Troca o texto da notificação quando o Android silencia (ou devolve) o microfone. */
    private var shownSilenced = false
    @SuppressLint("MissingPermission") // sem a permissão de notificações o Android só ignora (runCatching)
    private fun showSilenced(on: Boolean) {
        if (on == shownSilenced) return
        shownSilenced = on
        runCatching { androidx.core.app.NotificationManagerCompat.from(this).notify(NOTIF_ID, notification(on)) }
    }

    private fun notification(silencedNow: Boolean = false): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WakeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, MonitorApp.CHANNEL_WAKE)
            .setSmallIcon(R.drawable.ic_stat_monitor)
            .setContentTitle("Hélio está ouvindo o chamado")
            .setContentText(
                if (silencedNow) "O Android está silenciando o microfone do Hélio agora. Tentando de novo…"
                else "Só a palavra \"Hélio\", sem internet. Nada é gravado.",
            )
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .addAction(0, "Desligar", stop)
            .build()
    }

    // ---------- sons curtos (saem pelo fone Bluetooth quando ele está conectado) ----------

    private fun beep(ok: Boolean) {
        runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 60).also { tone = it }
            t.startTone(if (ok) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 150)
        }
    }

    // ---------- música mais baixa enquanto ouve o pedido ----------

    private var focus: android.media.AudioFocusRequest? = null

    private fun holdFocus() {
        runCatching {
            val am = getSystemService(AudioManager::class.java) ?: return
            val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
            am.requestAudioFocus(req)
            focus = req
        }
    }

    private fun releaseFocus() {
        val f = focus ?: return
        focus = null
        runCatching { getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(f) }
    }

    // ---------- o ouvido ----------

    @SuppressLint("MissingPermission") // conferida antes de ligar (start) e de novo aqui
    private fun openMic(useMic: Boolean): AudioRecord? {
        if (!micGranted(this)) return null
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        // a fonte de "reconhecimento de voz" às vezes fica com o assistente do celular; a fonte comum é o plano B
        val src = if (useMic) MediaRecorder.AudioSource.MIC else MediaRecorder.AudioSource.VOICE_RECOGNITION
        WakeDiag.source = if (useMic) "microfone comum" else "reconhecimento de voz"
        val rec = runCatching {
            AudioRecord(src, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE / 2) * 2)
        }.getOrNull() ?: return null
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return null }
        return runCatching { rec.startRecording(); rec }.getOrElse { rec.release(); null }
    }

    private fun closeMic(rec: AudioRecord?) { runCatching { rec?.stop() }; runCatching { rec?.release() } }

    /** O Android está entregando silêncio para esta gravação (outro app ou a regra de segundo plano tomou o microfone)? */
    private fun silenced(rec: AudioRecord): Boolean = runCatching {
        val am = getSystemService(AudioManager::class.java) ?: return@runCatching false
        am.activeRecordingConfigurations.any { it.clientAudioSessionId == rec.audioSessionId && it.isClientSilenced }
    }.getOrDefault(false)

    private fun fail(why: String) {
        problem = why
        main.post { stopSelf() }
    }

    private fun listen() {
        WakeModel.verify(this)?.let { fail(it); return }
        val model = runCatching { Model(WakeModel.dir(this).absolutePath) }.getOrElse { fail("não consegui abrir o ouvido do Hélio"); return }
        val spot = runCatching { Recognizer(model, RATE.toFloat(), WakeText.GRAMMAR) }.getOrElse { model.close(); fail("o ouvido não aceitou a palavra Hélio"); return }
        val full = runCatching { Recognizer(model, RATE.toFloat()) }.getOrElse { spot.close(); model.close(); fail("não consegui abrir o ouvido do Hélio"); return }
        // ouvido guiado (0.98.0): ouve o mesmo pedido só com as palavras do Hélio e dos seus apps; o resto vira [unk].
        // Vale quando ele entende bem mais palavras de pedido que o ouvido livre (VoiceText.pickWake). Se não abrir, segue sem ele.
        val appLabels = runCatching {
            packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .mapNotNull { runCatching { it.loadLabel(packageManager).toString() }.getOrNull() }.distinct()
        }.getOrDefault(emptyList())
        val known = runCatching { com.coffeelabs.monitor.assistant.Lexicon.knownWords(appLabels) }.getOrDefault(emptySet())
        val guided: Recognizer? = runCatching { Recognizer(model, RATE.toFloat(), VoiceText.grammar(VoiceText.VOICE_WORDS + appLabels)) }.getOrNull()
        WakeDiag.guided = guided != null
        val frame = ShortArray(RATE / 10) // 100 ms
        val back = ShortArray(BACK_SAMPLES)
        var backPos = 0
        var backFull = false
        var rec: AudioRecord? = null
        var useMic = false
        var openedAt = 0L
        var lastCheck = 0L
        var lastReopen = 0L
        var command = false
        var wakeAt = 0L
        var coolUntil = 0L
        var heard = StringBuilder()
        var guidedHeard = StringBuilder()
        var partial = ""
        var partialAt = 0L
        try {
            while (alive && !Thread.currentThread().isInterrupted) {
                // microfone do chat aberto: solta o microfone para ele
                if (WakeState.chatMic) {
                    if (rec != null) { closeMic(rec); rec = null; spot.reset(); full.reset(); guided?.reset(); command = false; releaseFocus() }
                    Thread.sleep(200)
                    continue
                }
                if (rec == null) {
                    rec = openMic(useMic) ?: run { Thread.sleep(1_000); null }
                    if (rec == null) continue
                    openedAt = System.currentTimeMillis()
                }
                val n = rec.read(frame, 0, frame.size)
                if (n <= 0) { Thread.sleep(50); continue }
                val now = System.currentTimeMillis()
                WakeDiag.frames++
                var peak = 0
                for (i in 0 until n) { val a = kotlin.math.abs(frame[i].toInt()); if (a > peak) peak = a }
                // silêncio "de verdade" do Android vem como zeros; qualquer ruído da sala já passa de 3
                if (peak > 3) {
                    WakeDiag.lastSoundAt = now
                    if (!com.coffeelabs.monitor.guard.HelioPopup.appVisible) WakeDiag.hiddenSoundAt = now
                }
                // a cada 5 s: o Android está mandando silêncio? Então reabre o microfone (e alterna a fonte)
                if (now - lastCheck > 5_000) {
                    lastCheck = now
                    val muted = silenced(rec) || WakeDiag.quiet(now, opened = openedAt)
                    WakeDiag.silencedNow = muted
                    main.post { showSilenced(muted) }
                    if (muted && now - lastReopen > 15_000) {
                        WakeDiag.silencedSeen++
                        WakeDiag.reopens++
                        lastReopen = now
                        closeMic(rec); rec = null
                        useMic = !useMic
                        spot.reset(); full.reset(); guided?.reset(); command = false; releaseFocus()
                        continue
                    }
                }
                // guarda o último 1,5 s (só na memória, nunca em arquivo)
                for (i in 0 until n) { back[backPos] = frame[i]; backPos = (backPos + 1) % back.size; if (backPos == 0) backFull = true }

                if (!command) {
                    val end = spot.acceptWaveForm(frame, n)
                    val text = if (end) WakeText.field(spot.result, "text") else WakeText.field(spot.partialResult, "partial")
                    if (!WakeText.hasWake(text)) continue
                    spot.reset()
                    // o próprio Hélio falando, ou acabou de responder: não é chamado
                    if (WakeState.muted(now) || now < coolUntil) continue
                    beep(true)
                    // abaixa a música enquanto você fala o pedido (ela volta sozinha no fim)
                    holdFocus()
                    WakeDiag.lastWakeAt = now
                    full.reset()
                    guided?.reset()
                    heard = StringBuilder()
                    guidedHeard = StringBuilder()
                    partial = ""
                    partialAt = now
                    val past = if (backFull) back.copyOfRange(backPos, back.size) + back.copyOfRange(0, backPos) else back.copyOfRange(0, backPos)
                    full.acceptWaveForm(past, past.size)
                    guided?.let { g -> runCatching { if (g.acceptWaveForm(past, past.size)) guidedHeard.append(' ').append(WakeText.field(g.result, "text")) } }
                    command = true
                    wakeAt = now
                    continue
                }

                // ouvindo o pedido
                val end = full.acceptWaveForm(frame, n)
                guided?.let { g -> runCatching { if (g.acceptWaveForm(frame, n)) guidedHeard.append(' ').append(WakeText.field(g.result, "text")) } }
                val elapsed = now - wakeAt
                if (end) { heard.append(' ').append(WakeText.field(full.result, "text")); partial = ""; partialAt = now }
                else {
                    // com música tocando o ouvido às vezes não percebe o fim da fala: se o texto parou de mudar, acabou
                    val p = WakeText.field(full.partialResult, "partial")
                    if (p != partial) { partial = p; partialAt = now }
                }
                val cmd = WakeText.command("$heard $partial")
                val finished = when {
                    elapsed >= MAX_MS -> true
                    end && WakeText.command(heard.toString()) != null -> true
                    cmd != null && now - partialAt >= SETTLE_MS -> true
                    elapsed >= WAIT_MS && cmd == null && (end || now - partialAt >= SETTLE_MS) -> true
                    else -> false
                }
                if (!finished) continue
                if (!end) heard.append(' ').append(WakeText.field(full.finalResult, "text"))
                guided?.let { g -> runCatching { guidedHeard.append(' ').append(WakeText.field(g.finalResult, "text")) } }
                val free = WakeText.command(heard.toString())
                val said = runCatching { VoiceText.pickWake(free, guidedHeard.toString().takeIf { guided != null }, known) }.getOrDefault(free)
                WakeDiag.lastGuided = guidedHeard.toString().replace(Regex("\\s+"), " ").trim().take(120)
                WakeDiag.usedGuided = said != null && said != free
                command = false
                full.reset(); spot.reset(); guided?.reset()
                releaseFocus()
                coolUntil = now + 1_500
                WakeDiag.lastHeard = heard.toString().replace("[unk]", "").replace(Regex("\\s+"), " ").trim().take(120)
                if (said == null) { WakeDiag.lastOutcome = "descartado (não parecia um pedido)"; beep(false); continue }
                WakeDiag.lastOutcome = "entregue: $said"
                WakeDiag.lastDeliverAt = now
                main.post { VoiceBridge.deliver(application, said) }
            }
        } catch (_: InterruptedException) {
        } finally {
            releaseFocus()
            closeMic(rec)
            runCatching { full.close() }; runCatching { spot.close() }; runCatching { guided?.close() }; runCatching { model.close() }
        }
    }
}

/** Se a escuta deve ficar ligada (vale entre aberturas do app). */
object WakePrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("helio_escuta", Context.MODE_PRIVATE)
    fun on(ctx: Context) = p(ctx).getBoolean("on", false)
    fun setOn(ctx: Context, on: Boolean) { p(ctx).edit().putBoolean("on", on).apply() }
}
