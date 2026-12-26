package com.coffeelabs.monitor.data

/**
 * Raio-X de rede de um app: por 30 min o app fica "só com o app na tela" e o Hélio anota cada destino que ele tenta
 * fora da tela. Aqui ficam as contas e o texto do resultado. Lógica pura (sem Android), para dar para testar.
 */
object XRayLogic {
    const val MINUTES = 30
    const val DURATION_MS = MINUTES * 60_000L

    /** Um destino: endereço, de quem é (null = não reconheço) e quantas tentativas. */
    data class Dest(val host: String, val owner: String?, val count: Int)

    /** Raio-X em andamento ou terminado. [prevBg] = o app já era "só com o app na tela" antes (aí continua assim no fim). */
    data class Run(
        val pkg: String,
        val label: String,
        val start: Long,
        val end: Long,
        val prevBg: Boolean,
        val hits: Map<String, Int>,
        val done: Boolean = false,
        val endedEarly: Boolean = false,
    ) {
        val tries: Int get() = hits.values.sum()
        fun dests(): List<Dest> = hits.entries.map { Dest(it.key, ApiScanLogic.owner(it.key), it.value) }
            .sortedWith(compareByDescending<Dest> { it.count }.thenBy { it.host })
        val unknown: Int get() = dests().count { it.owner == null }
    }

    fun minutesLeft(r: Run, now: Long): Int = (((r.end - now).coerceAtLeast(0) + 59_999) / 60_000).toInt()
    fun minutesDone(r: Run, now: Long): Int = (((minOf(now, r.end) - r.start).coerceAtLeast(0)) / 60_000).toInt()
    fun progress(r: Run, now: Long): Int = (((minOf(now, r.end) - r.start).coerceAtLeast(0) * 100) / (r.end - r.start).coerceAtLeast(1)).toInt()

    fun add(r: Run, host: String): Run = r.copy(hits = r.hits + (host to ((r.hits[host] ?: 0) + 1)))

    // ---------- guardar (texto simples nas preferências) ----------

    fun encode(r: Run): String = listOf(
        r.pkg, r.label.replace('|', ' ').replace('\n', ' '), r.start, r.end, if (r.prevBg) 1 else 0, if (r.done) 1 else 0, if (r.endedEarly) 1 else 0,
        r.hits.entries.joinToString(",") { "${it.key.replace(',', ' ').replace('=', ' ')}=${it.value}" },
    ).joinToString("|")

    fun decode(s: String?): Run? {
        val p = s?.split('|') ?: return null
        if (p.size < 8) return null
        return runCatching {
            Run(
                p[0], p[1], p[2].toLong(), p[3].toLong(), p[4] == "1",
                p[7].split(',').filter { '=' in it }.associate { it.substringBefore('=') to (it.substringAfter('=').toIntOrNull() ?: 0) },
                done = p[5] == "1", endedEarly = p[6] == "1",
            )
        }.getOrNull()
    }

    /** Resumo do resultado numa frase. */
    fun summary(r: Run): String {
        val d = r.dests()
        val mins = ((r.end - r.start) / 60_000).toInt().coerceAtLeast(1)
        val known = d.filter { it.owner != null }.map { it.owner!!.substringBefore(" (") }.distinct()
        return when {
            d.isEmpty() -> "Em $mins min fora da tela, o ${r.label} não tentou sair nenhuma vez. 👌"
            r.unknown == 0 -> "Em $mins min fora da tela, o ${r.label} tentou sair ${r.tries} vez(es), para ${d.size} destino(s). Todos eu reconheço: ${known.take(3).joinToString(", ")}."
            else -> "Em $mins min fora da tela, o ${r.label} tentou sair ${r.tries} vez(es), para ${d.size} destino(s)." +
                (if (known.isNotEmpty()) " Quase tudo é de ${known.take(2).joinToString(" e ")}; " else " ") +
                "${r.unknown} eu não reconheci."
        }
    }
}
