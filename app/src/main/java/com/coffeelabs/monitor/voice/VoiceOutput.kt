package com.coffeelabs.monitor.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Voz do Hélio: lê a resposta em voz alta com a voz do próprio Android, só com vozes que não usam internet.
 * A voz e a velocidade são as que você escolheu no Hélio ("trocar voz", "falar mais devagar");
 * sem escolha, ele usa a melhor voz em português offline. Nada é gravado.
 */
class VoiceOutput(ctx: Context, private val onProblem: (String) -> Unit) {
    private val app = ctx.applicationContext
    private val prefs = ctx.getSharedPreferences("helio_voz", Context.MODE_PRIVATE)
    @Volatile private var ready = false
    private var warned = false
    private var pending: String? = null
    private val tts: TextToSpeech = TextToSpeech(ctx.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS && setup()
        pending?.let { p -> pending = null; speak(p) }
    }.also { t ->
        // a escuta "Hélio, …" fica surda enquanto ele fala (para não se chamar com a própria voz)
        runCatching {
            t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { WakeState.speaking(true) }
                override fun onDone(utteranceId: String?) { WakeState.speaking(false) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { WakeState.speaking(false) }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { WakeState.speaking(false) }
            })
        }
    }

    /** Escolha guardada (nome da voz do sistema) ou null = automática. */
    val chosen: String? get() = prefs.getString("voz", null)
    val rate: Float get() = prefs.getFloat("velocidade", 1f)

    private fun setup(): Boolean = runCatching {
        if (tts.setLanguage(Locale("pt", "BR")) < TextToSpeech.LANG_AVAILABLE) return@runCatching false
        val list = choices().orEmpty()
        val want = list.firstOrNull { it.name == chosen } ?: list.firstOrNull() ?: return@runCatching false
        tts.voices?.firstOrNull { it.name == want.name }?.let { tts.voice = it }
        tts.setSpeechRate(rate)
        tts.voice?.isNetworkConnectionRequired != true
    }.getOrDefault(false)

    /** Vozes que dá para escolher (null = a voz ainda está carregando). */
    fun choices(): List<VoiceInfo>? {
        if (!ready && runCatching { tts.voices }.getOrNull() == null) return null
        return VoiceText.choices(
            runCatching { tts.voices.orEmpty().map { VoiceInfo(it.name, it.locale.language, it.locale.country, it.quality, it.isNetworkConnectionRequired) } }.getOrDefault(emptyList()),
        )
    }

    /** Fala o texto (interrompe o que estava falando). */
    fun speak(text: String) {
        val t = VoiceText.forSpeech(text)
        if (t.isBlank()) return
        // modo silencioso dos óculos: com o som saindo por eles, a fala vira um bip (a resposta continua escrita)
        if (com.coffeelabs.monitor.guard.GlassesLink.quiet(app) && com.coffeelabs.monitor.guard.GlassesLink.audioOnGlasses(app)) {
            com.coffeelabs.monitor.guard.GlassesEyes.beep()
            return
        }
        // a voz ainda pode estar carregando: guarda e fala assim que ficar pronta
        if (!ready) { pending = t; return }
        WakeState.speaking(true)
        if (tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "helio") != TextToSpeech.SUCCESS) WakeState.speaking(false)
    }

    /** Toca uma amostra com a voz [name], sem trocar a escolhida. */
    fun preview(name: String) {
        if (!ready) return
        val keep = tts.voice
        tts.voices?.firstOrNull { it.name == name }?.let { tts.voice = it }
        tts.speak("Oi, eu sou o Hélio. É assim que eu vou falar com você.", TextToSpeech.QUEUE_FLUSH, null, "amostra")
        // volta para a escolhida para a próxima fala (a amostra já está na fila com a voz certa)
        if (keep != null) tts.voice = keep
    }

    /** Guarda a voz escolhida (null = automática). */
    fun choose(name: String?) {
        prefs.edit().apply { if (name == null) remove("voz") else putString("voz", name) }.apply()
        if (ready) setup()
    }

    fun setRate(r: Float) {
        prefs.edit().putFloat("velocidade", VoiceText.clampRate(r)).apply()
        if (ready) tts.setSpeechRate(rate)
    }

    /** Avisa (uma vez por abertura do app) quando não há voz offline em português. */
    fun checkAvailable() {
        if (!ready && !warned) {
            warned = true
            onProblem("Não achei uma voz em português que funcione sem internet neste celular, então respondo só por escrito. Dá para baixar em Configurações › Gerenciamento geral › Saída de conversão de texto em voz.")
        }
    }

    fun stop() { runCatching { tts.stop() }; WakeState.speaking(false) }

    fun shutdown() { runCatching { tts.stop(); tts.shutdown() }; WakeState.speaking(false) }
}
