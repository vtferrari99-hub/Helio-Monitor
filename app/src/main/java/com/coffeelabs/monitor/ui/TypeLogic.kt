package com.coffeelabs.monitor.ui

/**
 * A fala do Hélio escrita letra por letra (1.3.0), como se ele estivesse digitando. Aqui fica só a conta (sem tela),
 * para dar para testar: quantas letras já aparecem em cada instante e qual fala deve ser escrita agora.
 */
object TypeLogic {
    /** Letras por segundo. */
    const val CPS = 85
    /** Uma fala curta não pisca (mínimo) e uma longa não faz esperar (teto), em milésimos de segundo. */
    const val MIN_MS = 180
    const val MAX_MS = 2600

    /** Quanto tempo a fala de [len] letras leva para aparecer inteira. */
    fun duration(len: Int): Int = if (len <= 0) 0 else (len * 1000 / CPS).coerceIn(MIN_MS, MAX_MS)

    /** Quantas letras de [text] já aparecem depois de [elapsedMs]. Nunca corta um emoji no meio. */
    fun count(text: String, elapsedMs: Long): Int {
        val len = text.length
        val total = duration(len)
        if (len == 0 || elapsedMs >= total) return len
        if (elapsedMs <= 0) return 0
        var n = (len.toLong() * elapsedMs / total).toInt().coerceIn(0, len)
        if (n in 1 until len && Character.isHighSurrogate(text[n - 1])) n--
        return n
    }
}

/**
 * Qual fala do Hélio é nova de verdade (e deve ser escrita letra por letra). Só a última da conversa, só quando ela
 * acabou de chegar: o histórico que abre junto com o chat, e a troca de um chat para outro, aparecem inteiros.
 */
class TypeTrack {
    private var room: String? = null
    private var started = false
    private var known: Set<Long> = emptySet()

    /**
     * [room] = o chat na tela; [messages] = (id, é sua?) na ordem da conversa. Devolve o id da fala a escrever, ou null.
     */
    fun see(room: String?, messages: List<Pair<Long, Boolean>>): Long? {
        val ids = messages.map { it.first }.toSet()
        val sameRoom = started && room == this.room
        val fresh = ids - known
        val last = messages.lastOrNull()
        val pick = if (sameRoom && last != null && !last.second && last.first in fresh && fresh.size <= MAX_NEW) last.first else null
        this.room = room
        started = true
        known = ids
        return pick
    }

    companion object {
        /** Numa vez só chegam, no máximo, a sua fala e a resposta. Mais que isso é histórico abrindo. */
        const val MAX_NEW = 2
    }
}
