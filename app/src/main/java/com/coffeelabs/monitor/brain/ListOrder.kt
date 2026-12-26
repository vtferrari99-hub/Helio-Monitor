package com.coffeelabs.monitor.brain

/**
 * Ordem da lista de chats e abas, do jeito que você arrumou. Lógica pura (sem Android), para dar para testar.
 * Guarda só as chaves ("github", "chat:<id>"…), nunca nome nem conteúdo.
 */
object ListOrder {
    const val MAX = 64

    /** Coloca [keys] na ordem salva. O que não está na ordem salva (chat novo) vai para o fim, na ordem de sempre. */
    fun sorted(keys: List<String>, saved: List<String>): List<String> {
        val present = keys.toSet()
        val first = saved.filter { it in present }.distinct()
        return first + keys.filter { it !in first }
    }

    /** Sobe ([delta] < 0) ou desce ([delta] > 0) um item. Nas pontas, fica onde está. */
    fun moved(order: List<String>, key: String, delta: Int): List<String> {
        val i = order.indexOf(key)
        if (i < 0) return order
        val j = (i + delta).coerceIn(0, order.lastIndex)
        if (i == j) return order
        return order.toMutableList().apply { removeAt(i); add(j, key) }
    }

    fun parse(s: String?): List<String> =
        s.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() && it.length <= 80 }.distinct().take(MAX)

    fun join(order: List<String>): String = order.take(MAX).joinToString("\n")
}
