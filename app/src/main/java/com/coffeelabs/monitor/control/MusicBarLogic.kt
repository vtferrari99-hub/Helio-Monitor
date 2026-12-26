package com.coffeelabs.monitor.control

/**
 * As regras da notificação de música do Hélio (1.60.0), sem Android, para dar para testar.
 * A notificação mostra o que está tocando e os botões ⏮ ⏯ ⏭ e o volume. Ela só cuida de música:
 * falar com o Hélio nunca passa por ela (a voz continua pedindo o celular destravado).
 */
object MusicBarLogic {

    /** O que a notificação faz quando um botão é tocado. */
    enum class Button { PREV, TOGGLE, NEXT, VOL_DOWN, VOL_UP }

    /**
     * Aparece? Só com ela ligada, com o Acesso a notificações (sem ele o Android não conta o que toca)
     * e com alguma música no celular. Se você tirou a notificação da barra com a música pausada, ela só volta
     * quando a música voltar a tocar ou trocar.
     */
    fun show(on: Boolean, granted: Boolean, hasTrack: Boolean, title: String, playing: Boolean, key: String, dismissed: String?): Boolean {
        if (!on || !granted || !hasTrack) return false
        if (title.isBlank() && !playing) return false
        return playing || dismissed != key
    }

    /** O que identifica a música, para lembrar que você tirou a notificação dela. Nada disso é guardado em disco. */
    fun key(title: String, app: String): String = "$title|$app"

    /** Primeira linha: o nome da música; sem nome, o app; sem nada, "Música". */
    fun title(title: String, app: String): String = title.trim().ifBlank { app.trim().ifBlank { "Música" } }

    /** Segunda linha: artista · app (o que tiver). */
    fun info(artist: String, app: String, playing: Boolean): String {
        val parts = listOf(artist.trim(), app.trim()).filter { it.isNotEmpty() }.distinct()
        val base = parts.joinToString(" · ")
        return if (playing) base else if (base.isEmpty()) "Pausada" else "$base · pausada"
    }

    /** O botão do meio: pausa se está tocando, toca se está pausada. */
    fun toggleKey(playing: Boolean): String = if (playing) "PAUSE" else "PLAY"

    /** 1.63.0: o volume da música em porcentagem (0 a 100), para a barrinha da notificação. */
    fun percent(volume: Int, max: Int): Int = if (max <= 0) 0 else (volume.coerceIn(0, max) * 100 + max / 2) / max

    /** O texto ao lado da barrinha: "60%", ou "Mudo" no zero. */
    fun volumeText(percent: Int): String = if (percent <= 0) "Mudo" else "$percent%"

    /** Fica presa na barra enquanto toca (como a dos apps de música); pausada, dá para arrastar para fora. */
    fun sticky(playing: Boolean): Boolean = playing
}
