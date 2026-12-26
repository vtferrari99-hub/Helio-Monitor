package com.coffeelabs.monitor.ui

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Som e notificações no Hélio do chat inicial (1.43.0). O chat Orfeu saiu: com música tocando, o próprio Hélio dança.
 * Tocar nele faz ele flutuar até o canto de cima, encolhendo devagar, e abrir o pop-up do som. Aviso que chega no
 * meio da conversa usa o mesmo voo e abre as notificações, com botão de fechar, sem tirar o chat da sua mão.
 * Aqui fica só a conta (sem tela), para poder ser testada.
 */
object DockLogic {
    enum class Card { NONE, SOUND, NOTES }

    /** Tempo do voo: ida e volta (ms). */
    const val GO_MS = 1000
    const val BACK_MS = 800
    /** Tamanho do Hélio no canto do pop-up, em fração do Hélio inteiro. */
    const val CORNER = 0.30f

    // ---------- dança ----------
    /** Ele dança com música tocando. Aparelho em risco vence: em alerta ele não dança (vermelho e átomos correndo é sinal de perigo). */
    fun dances(playing: Boolean, alarm: Boolean): Boolean = playing && !alarm

    /** Ritmo dos átomos: dançando giram no dobro da velocidade calma (o alerta, 4x, continua mais rápido que isso). */
    const val DANCE_TEMPO = 0.5f
    fun tempo(dancing: Boolean): Float = if (dancing) DANCE_TEMPO else 1f

    // ---------- voo até o canto ----------
    /** Sai devagar, chega devagar. */
    fun ease(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }

    fun flyX(t: Float, home: Float, corner: Float): Float = home + (corner - home) * ease(t)

    /** No meio do caminho ele desce um pouco ([dip]) e sobe de novo: é o que dá o ar de flutuar. */
    fun flyY(t: Float, home: Float, corner: Float, dip: Float): Float =
        home + (corner - home) * ease(t) + dip * sin(PI.toFloat() * t.coerceIn(0f, 1f))

    fun flyScale(t: Float, home: Float, corner: Float = CORNER): Float = home + (corner - home) * ease(t)

    // ---------- pop-ups ----------
    /** Tem aviso que você ainda não viu? */
    fun fresh(queue: List<String>, seen: Set<String>): Boolean = queue.any { it !in seen }

    /**
     * A fila de avisos mudou (ou um pop-up fechou): qual pop-up fica. Aviso novo abre as notificações sozinho, mas
     * não passa por cima do pop-up do som. Notificações fechadas só reabrem com um aviso que você ainda não viu.
     * Fila vazia fecha as notificações.
     */
    fun onQueue(card: Card, queue: List<String>, seen: Set<String>): Card = onQueue(card, queue.isEmpty(), fresh(queue, seen))

    /** O mesmo, com os avisos guardados (1.56.0): [empty] cartão vazio (ou trancado), [fresh] tem aviso que você ainda não viu. */
    fun onQueue(card: Card, empty: Boolean, fresh: Boolean): Card = when {
        card == Card.NOTES && empty -> Card.NONE
        card == Card.NONE && fresh -> Card.NOTES
        else -> card
    }

    /** Toque no Hélio: abre o som; com um pop-up aberto, fecha. */
    fun onTapHelio(card: Card): Card = if (card == Card.NONE) Card.SOUND else Card.NONE

    fun countLabel(n: Int): String = if (n == 1) "1 notificação" else "$n notificações"

    /** Título do cartão no meio da conversa: as novas e o total ("2 novas · 15 no total"). */
    fun headline(fresh: Int, total: Int): String = when {
        fresh <= 0 || fresh == total -> countLabel(total)
        else -> (if (fresh == 1) "1 nova" else "$fresh novas") + " · $total no total"
    }

    /** "Apagar todas" pede um segundo toque: o primeiro arma, o segundo apaga. */
    fun clearLabel(armed: Boolean, n: Int): String = if (armed) "Toque de novo para apagar as $n" else "Apagar todas as notificações"

    /** "Apagar todas" só faz sentido com mais de uma. */
    fun clearVisible(n: Int): Boolean = n >= 2

    // ---------- som ----------
    /** Nome vindo de outro app: sem caracteres de controle, espaços juntos e no máximo [max] letras. */
    fun clean(s: String?, max: Int = 80): String =
        s.orEmpty().map { if (it.isISOControl()) ' ' else it }.joinToString("").replace(Regex("\\s+"), " ").trim().take(max).trim()

    fun label(playing: Boolean, known: Boolean): String = when {
        playing -> "Tocando agora"
        known -> "Pausado"
        else -> "Som do celular"
    }

    fun title(title: String, playing: Boolean): String = when {
        title.isNotBlank() -> title
        playing -> "Música tocando"
        else -> "Nada tocando"
    }

    /** Linha de baixo: artista e app. Sem o nome por falta do acesso a notificações, ele diz como resolver. */
    fun sub(artist: String, app: String, playing: Boolean, access: Boolean): String {
        val who = listOf(artist, app).filter { it.isNotBlank() }.joinToString(" · ")
        return when {
            who.isNotEmpty() -> who
            playing && !access -> "Para ver o nome, ligue o acesso a notificações do Hélio"
            playing -> ""
            else -> "O tocar chama o último app de música"
        }
    }

    /** 187000 ms → "3:07"; uma hora ou mais → "1:02:03". */
    fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0L) / 1000L)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val r = s % 60L
        return if (h > 0L) "$h:${m.toString().padStart(2, '0')}:${r.toString().padStart(2, '0')}" else "$m:${r.toString().padStart(2, '0')}"
    }

    /** Rádio e transmissão ao vivo não têm duração: sem barra de tempo. */
    fun hasProgress(durationMs: Long): Boolean = durationMs > 0L

    fun progress(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    /** Dedo na barra de volume em pé: em cima = 100%, embaixo = 0%. [y] medido a partir do alto da barra. */
    fun volumeAt(y: Float, height: Float): Int =
        if (height <= 0f) 0 else ((1f - (y / height)).coerceIn(0f, 1f) * 100f).roundToInt()
}
