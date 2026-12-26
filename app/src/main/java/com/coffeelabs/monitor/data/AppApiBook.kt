package com.coffeelabs.monitor.data

/**
 * "APIs dos apps": portas de apps que você mandou o Hélio chamar e que funcionaram ("Spotify · Tocar por busca").
 * Ficam na aba APIs, com "Chamar de novo" e "Tirar". Lógica pura (sem Android), para dar para testar.
 * Guarda só pacote, nome, a porta e quando deu certo: nada do conteúdo do app.
 */
object AppApiBook {
    const val MAX = 40

    data class Entry(val pkg: String, val label: String, val door: String, val time: Long) {
        val key get() = "$pkg|$door"
    }

    private val pkgRx = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    private fun clean(s: String, max: Int) = s.replace(Regex("[\\t\\n\\r]"), " ").trim().take(max)

    /** Junta (ou atualiza a hora de) uma porta que funcionou. A mais nova fica no topo. */
    fun add(list: List<Entry>, e: Entry): List<Entry> {
        if (!pkgRx.matches(e.pkg) || e.door.isBlank()) return list
        val fixed = e.copy(label = clean(e.label, 60).ifBlank { e.pkg }, door = clean(e.door, 80))
        return (listOf(fixed) + list.filter { it.key != fixed.key }).take(MAX)
    }

    fun remove(list: List<Entry>, key: String): List<Entry> = list.filter { it.key != key }

    fun encode(list: List<Entry>): String = list.take(MAX).joinToString("\n") { "${it.pkg}\t${clean(it.label, 60)}\t${clean(it.door, 80)}\t${it.time}" }

    fun decode(s: String?): List<Entry> = s.orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t')
        if (p.size != 4 || !pkgRx.matches(p[0]) || p[2].isBlank()) null else Entry(p[0], p[1], p[2], p[3].toLongOrNull() ?: 0L)
    }.distinctBy { it.key }.take(MAX)
}
