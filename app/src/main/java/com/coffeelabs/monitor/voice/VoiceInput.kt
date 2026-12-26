package com.coffeelabs.monitor.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Ouvido do Hélio: transforma o que você fala em texto, só com o reconhecimento DENTRO do aparelho.
 * Não existe caminho pela internet aqui: se o celular não tiver o reconhecimento offline, o Hélio avisa e não ouve.
 * O microfone só liga depois do seu toque no botão e desliga sozinho quando você para de falar.
 * O áudio não é guardado: só o texto reconhecido volta, e vira uma fala sua na conversa.
 * Tudo aqui roda na thread principal (exigência do Android).
 */
class VoiceInput(private val ctx: Context, private val onText: (String) -> Unit, private val onProblem: (VoiceProblem) -> Unit) {
    /** Está ouvindo agora (o botão fica aceso). */
    var listening by mutableStateOf(false)
        private set
    /** O que já entendeu enquanto você ainda fala. */
    var partial by mutableStateOf("")
        private set

    private var recognizer: SpeechRecognizer? = null

    /** Nomes dos apps do celular (para o ouvido preferir "Nubank" a "no banco"). Lidos uma vez, fora da tela. */
    @Volatile private var appLabels: List<String> = emptyList()
    /** Palavras de pedido do Hélio + as dos apps: escolhem a melhor entre as transcrições. */
    @Volatile private var known: Set<String> = emptySet()

    init {
        Thread({
            val labels = runCatching {
                val pm = ctx.packageManager
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .mapNotNull { runCatching { it.loadLabel(pm).toString() }.getOrNull() }.distinct()
            }.getOrDefault(emptyList())
            appLabels = labels
            known = runCatching { com.coffeelabs.monitor.assistant.Lexicon.knownWords(labels) }.getOrDefault(emptySet())
        }, "helio-ouvido-apps").apply { isDaemon = true }.start()
    }

    /** As palavras de pedido, mesmo antes de os nomes dos apps chegarem. */
    private fun knownNow(): Set<String> = known.ifEmpty { runCatching { com.coffeelabs.monitor.assistant.Lexicon.knownWords() }.getOrDefault(emptySet()) }

    /** Este celular tem reconhecimento de voz offline que o Hélio pode usar? */
    fun offlineAvailable(): Boolean =
        Build.VERSION.SDK_INT >= 31 && runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) }.getOrDefault(false)

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        // até 5 jeitos de ter ouvido: o Hélio fica com o que fala a língua dele (VoiceText.best)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        // Android 13+: puxa o reconhecimento para os pedidos do Hélio e os nomes dos seus apps (fica tudo no celular)
        if (Build.VERSION.SDK_INT >= 33) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, VoiceText.biasWords(appLabels))
    }

    private fun texts(b: Bundle?): List<String>? = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) { VoiceText.pick(texts(partialResults))?.let { partial = it } }
        override fun onResults(results: Bundle?) {
            val all = texts(results)
            val said = runCatching { VoiceText.best(all, knownNow()) }.getOrNull() ?: VoiceText.pick(all)
            close()
            if (said != null) onText(said) else onProblem(VoiceText.problem(SpeechRecognizer.ERROR_NO_MATCH))
        }
        override fun onError(error: Int) {
            val wasListening = listening
            close()
            if (wasListening) onProblem(VoiceText.problem(error))
        }
    }

    /** Começa a ouvir. Chame só com a permissão do microfone já concedida. */
    fun start() {
        if (listening) return
        if (Build.VERSION.SDK_INT < 31 || !offlineAvailable()) { onProblem(VoiceProblem(VoiceText.NO_OFFLINE)); return }
        // a escuta "Hélio" (se estiver ligada) solta o microfone para o chat enquanto você fala aqui
        WakeState.chatMic = true
        runCatching {
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            recognizer = r
            r.setRecognitionListener(listener)
            partial = ""
            listening = true
            // dá ~0,3 s para a escuta largar o microfone antes de começar
            if (WakeService.running) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (recognizer === r && listening) runCatching { r.startListening(intent()) }.onFailure { close(); onProblem(VoiceProblem(VoiceText.NO_OFFLINE)) }
            }, 300)
            else r.startListening(intent())
        }.onFailure {
            close()
            onProblem(VoiceProblem(VoiceText.NO_OFFLINE))
        }
    }

    /** Você tocou de novo no botão: para de ouvir e usa o que já entendeu. */
    fun finish() { runCatching { recognizer?.stopListening() } }

    /** Desliga o microfone na hora, sem usar nada (app saiu da tela, tela travada). */
    fun cancel() {
        if (!listening && recognizer == null) return
        listening = false // para o onError do cancelamento não virar fala
        runCatching { recognizer?.cancel() }
        close()
    }

    private fun close() {
        WakeState.chatMic = false
        listening = false
        partial = ""
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    /** Pede ao Android para baixar o pacote de português da voz offline (o sistema mostra a própria tela). */
    fun downloadPack(): Boolean {
        if (Build.VERSION.SDK_INT < 33 || !offlineAvailable()) return false
        return runCatching {
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            r.triggerModelDownload(intent())
            r.destroy()
            true
        }.getOrDefault(false)
    }
}
