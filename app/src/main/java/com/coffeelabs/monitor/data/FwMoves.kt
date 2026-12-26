package com.coffeelabs.monitor.data

/**
 * Quais apps você mais bloqueia e libera pelo Hélio (o top 10 do pop-up do firewall). Lógica pura, sem Android.
 * Guarda só a contagem; na tela aparecem só os nomes, sem número. Guarda no máximo [KEEP] apps.
 */
object FwMoves {
    const val KEEP = 60

    /** Soma 1 no app (bloqueou ou liberou). */
    fun bump(s: String?, pkg: String): String {
        val m = decode(s).toMutableMap()
        m[pkg] = (m[pkg] ?: 0) + 1
        return encode(m)
    }

    /** Os [n] apps mais mexidos, do mais para o menos; empate por nome do pacote. */
    fun top(s: String?, n: Int = 10): List<String> =
        decode(s).entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(n).map { it.key }

    fun decode(s: String?): Map<String, Int> = s.orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t')
        if (p.size != 2 || p[0].isBlank()) return@mapNotNull null
        p[1].toIntOrNull()?.let { p[0] to it }
    }.toMap()

    fun encode(m: Map<String, Int>): String =
        m.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(KEEP)
            .joinToString("\n") { "${it.key}\t${it.value}" }
}
