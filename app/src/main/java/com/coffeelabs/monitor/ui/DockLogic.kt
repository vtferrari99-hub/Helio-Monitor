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

    /** Ritmo dos átomos: dançando giram no triplo da velocidade calma (2.9.0; era o dobro). O alerta, 4x, continua mais rápido que isso. */
    const val DANCE_TEMPO = 0.34f

    /** 2.9.0: a dança ficou uma vez e meia mais rápida. Batida (sobe e desce), gingado (vai e volta) e ondas, em ms (eram 520, 1040 e 1560). */
    const val BEAT_MS = 350
    const val SWAY_MS = 700
    const val WAVE_MS = 1050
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

    /** Toque no Hélio (no alto): abre o som; com um pop-up aberto, fecha. */
    fun onTapHelio(card: Card): Card = onTapHelio(card, low = false, hasNotes = false)

    /**
     * 2.8.0, Hélio embaixo ([low]): o toque nele abre os avisos ao lado dele, se houver algum ([hasNotes]); sem avisos,
     * abre o som, como sempre. Com um pop-up aberto, fecha.
     */
    fun onTapHelio(card: Card, low: Boolean, hasNotes: Boolean): Card = when {
        card != Card.NONE -> Card.NONE
        low && hasNotes -> Card.NOTES
        else -> Card.SOUND
    }

    /** Com o Hélio embaixo, os dois pop-ups abrem perto dele (2.9.0: o som também), então ele não voa. No alto, voa como sempre. */
    fun stays(card: Card, low: Boolean): Boolean = low && card != Card.NONE

    /**
     * 2.9.0, com a fila de cartões à direita ([side]): os avisos moram no card do Hélio, então o toque nele abre
     * sempre o som. Sem a fila (outros chats, celular fechado), vale a regra da 2.8.0.
     */
    fun onTapHelio(card: Card, low: Boolean, hasNotes: Boolean, side: Boolean): Card =
        onTapHelio(card, low, hasNotes && !side)

    /** Toque no card do Hélio (na fila da direita): abre os avisos ali; abertos, fecha. Com o som aberto, troca para os avisos. */
    fun onTapCard(card: Card): Card = if (card == Card.NOTES) Card.NONE else Card.NOTES

    /**
     * 2.9.0: com o card à direita ([side]), aviso novo só acende o card; só aviso de risco ([risk]) ainda abre o
     * pop-up sozinho. Sem o card, todo aviso novo abre, como antes.
     */
    fun onQueue(card: Card, empty: Boolean, fresh: Boolean, side: Boolean, risk: Boolean): Card = when {
        !side -> onQueue(card, empty, fresh)
        card == Card.NONE && fresh && risk -> Card.NOTES
        // aberto pelo card, o pop-up fica até você fechar, mesmo vazio (aí ele diz que não há avisos)
        else -> card
    }

    /** O que o card do Hélio diz dos avisos: os novos, o total, ou nada. */
    fun cardNotes(fresh: Int, total: Int, locked: Boolean): String = when {
        locked -> "trancado"
        fresh == 1 -> "1 novo"
        fresh > 1 -> "$fresh novos"
        total == 1 -> "1 aviso"
        total > 1 -> "$total avisos"
        else -> "sem avisos"
    }

    /** O mesmo, para o card estreito (só ícone e uma palavra). */
    fun cardNotesShort(fresh: Int, total: Int, locked: Boolean): String = when {
        locked -> "—"
        fresh > 0 -> if (fresh > 9) "9+" else "+$fresh"
        else -> if (total > 99) "99+" else "$total"
    }

    /** O estado do Hélio em duas linhas curtas para o card: "atento: bateria em 15%" vira "atento" e "bateria em 15%". */
    fun cardState(label: String, thinking: Boolean = false, download: String? = null): Pair<String, String> {
        if (download != null) return "baixando" to download.substringAfterLast(" · ")
        if (thinking) return "pensando…" to ""
        val i = label.indexOf(": ")
        val (state, detail) = when {
            i > 0 -> label.substring(0, i) to label.substring(i + 2)
            label == "monitorando ao vivo" -> "vigiando" to "ao vivo"
            label == "vigiando a madrugada" -> "vigiando" to "madrugada"
            else -> label to ""
        }
        // "bateria em 15%" → "bateria 15%" (o card é estreito)
        return state to detail.replace(Regex(" em (?=\\d)"), " ")
    }

    // ---------- pop-up do som com a capa (2.9.0) ----------
    /** 2.9.1: o pop-up do som ficou menor. Largura máxima (dp) quando abre acima do Hélio (era 430). */
    const val SOUND_MAX_W = 340

    /** Abaixo desta largura (dp) o pop-up é estreito: as teclas e o volume ficam em duas linhas (era 380). */
    const val SOUND_NARROW = 308

    /**
     * Altura mínima (dp) do pop-up do som: 196 largo, 236 estreito (eram 280 e 332); com o teclado aberto, 156.
     * Sem o acesso a notificações ele tem o aviso e o botão: 8 a mais.
     */
    fun soundHeight(narrow: Boolean, compact: Boolean, access: Boolean = true): Int =
        (if (compact) 156 else if (narrow) 236 else 196) + (if (access) 0 else 8)

    /** Linhas de comando: 1 = teclas e volume lado a lado; 2 = uma embaixo da outra; 0 = só as teclas (estreito, com o teclado aberto). */
    fun soundRows(narrow: Boolean, compact: Boolean): Int = if (!narrow) 1 else if (compact) 0 else 2

    /** A linha embaixo do nome, no pop-up com capa: artista e app; sem o acesso a notificações, como ligar. */
    fun coverSub(artist: String, app: String, playing: Boolean, access: Boolean): String {
        val who = listOf(artist, app).filter { it.isNotBlank() }.joinToString(" · ")
        return when {
            who.isNotEmpty() -> who
            !access -> "Para ver o nome e a capa, ligue o acesso a notificações do Hélio."
            playing -> ""
            else -> "O tocar chama o último app de música"
        }
    }

    /** Título curto do cartão de avisos: as novas, ou o total. */
    fun slimHead(fresh: Int, total: Int): String = when {
        fresh == 1 -> "1 nova"
        fresh > 1 -> "$fresh novas"
        else -> countLabel(total)
    }

    /** Altura (dp) da lista do cartão pequeno: três linhas e o começo da quarta; com o teclado aberto, duas. Aviso aberto: mais [OPEN_ROOM]. */
    const val SLIM_LIST = 172
    const val SLIM_LIST_TYPING = 104
    const val OPEN_ROOM = 96
    fun slimList(typing: Boolean): Int = if (typing) SLIM_LIST_TYPING else SLIM_LIST

    /** O aviso numa linha só: quebras de linha viram espaço. */
    fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()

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

    /** Dedo na barra de volume deitada (2.9.0): esquerda = 0%, direita = 100%. [x] medido a partir do começo da barra. */
    fun volumeAtX(x: Float, width: Float): Int =
        if (width <= 0f) 0 else ((x / width).coerceIn(0f, 1f) * 100f).roundToInt()

    /** Dedo na barra de volume em pé: em cima = 100%, embaixo = 0%. [y] medido a partir do alto da barra. */
    fun volumeAt(y: Float, height: Float): Int =
        if (height <= 0f) 0 else ((1f - (y / height)).coerceIn(0f, 1f) * 100f).roundToInt()
}
