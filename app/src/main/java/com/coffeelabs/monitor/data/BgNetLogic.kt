package com.coffeelabs.monitor.data

/** Histórico da vigia de segundo plano: pacote → (dia yyyyMMdd → bytes fora da tela naquele dia). */
typealias BgDays = Map<String, Map<Int, Long>>

/**
 * Vigia de internet em segundo plano: quanto cada app gasta com o app FORA da tela (Wi-Fi + dados móveis), pelos
 * contadores do próprio Android. Decide quando avisar. Lógica pura (sem Android), para dar para testar.
 *
 * Avisa quando, na última hora, fora da tela:
 * - HOUR: o app passou de 50 MB (apps do sistema: 150 MB, por causa de atualizações e backups);
 * - ABOVE: gastou mais do que costuma gastar num dia inteiro (mínimo 10 MB; precisa de 3 dias aprendidos);
 * - NEW: um app que não usava internet escondido começou (mínimo 1 MB; precisa de 3 dias aprendidos; não vale para sistema).
 * Um aviso por app a cada 6 h. Apps que você mandou ignorar ficam de fora.
 */
object BgNetLogic {
    const val MB = 1_048_576L
    const val HOUR_LIMIT = 50 * MB
    const val SYSTEM_FACTOR = 3
    const val ABOVE_MIN = 10 * MB
    const val NEW_MIN = 1 * MB
    const val LEARN_DAYS = 3
    const val KEEP_DAYS = 8
    const val COOLDOWN_MS = 6 * 3600_000L

    enum class Why { HOUR, ABOVE, NEW }

    /** Um app com o que gastou fora da tela na última hora ([hour]) e hoje ([today]), em bytes. */
    data class App(val pkg: String, val label: String, val system: Boolean, val hour: Long, val today: Long)

    data class Finding(val app: App, val why: Why, val normalDay: Long?)

    // ---------- guardar o histórico (texto simples nas preferências) ----------

    fun encode(days: BgDays): String = days.entries.joinToString(";") { (p, m) -> p + "|" + m.entries.joinToString(",") { "${it.key}:${it.value}" } }

    fun decode(s: String?): BgDays = s.orEmpty().split(';').filter { '|' in it }.associate { e ->
        e.substringBefore('|') to e.substringAfter('|').split(',').mapNotNull { kv ->
            val d = kv.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
            val b = kv.substringAfter(':').toLongOrNull() ?: return@mapNotNull null
            d to b
        }.toMap()
    }.filterValues { it.isNotEmpty() }

    /** Dias já vistos (todos os apps juntos), do mais antigo ao mais novo. */
    private fun dayKeys(days: BgDays): List<Int> = days.values.flatMap { it.keys }.distinct().sorted()

    /**
     * Grava o total de hoje de cada app (sobrescreve o de hoje) e guarda só os últimos [KEEP_DAYS] dias.
     * O dia entra no histórico mesmo que nenhum app tenha gasto nada (conta como dia aprendido).
     */
    fun update(days: BgDays, today: Int, todayBytes: Map<String, Long>): BgDays {
        val m = days.mapValues { it.value.toMutableMap() }.toMutableMap()
        todayBytes.forEach { (p, b) -> if (b > 0) m.getOrPut(p) { mutableMapOf() }[today] = b }
        // marca o dia (pacote vazio "") para contar dias aprendidos mesmo sem gasto
        m.getOrPut("") { mutableMapOf() }[today] = 0L
        val keep = (dayKeys(m) + today).distinct().sorted().takeLast(KEEP_DAYS).toSet()
        return m.mapValues { (_, v) -> v.filterKeys { it in keep } }.filterValues { it.isNotEmpty() }
    }

    /** Quantos dias completos (antes de hoje) o Hélio já observou. */
    fun learned(days: BgDays, today: Int): Int = dayKeys(days).count { it < today }

    /** Quanto o app costuma gastar fora da tela num dia (média dos dias completos; dia sem gasto conta como zero). */
    fun normalDay(days: BgDays, pkg: String, today: Int): Long? {
        val n = learned(days, today)
        if (n < LEARN_DAYS) return null
        return (days[pkg].orEmpty().filterKeys { it < today }.values.sum()) / n
    }

    /** O que vira aviso agora. [lastAlert] = pacote → hora do último aviso. */
    fun check(apps: List<App>, days: BgDays, today: Int, ignored: Set<String>, lastAlert: Map<String, Long>, now: Long): List<Finding> =
        apps.asSequence()
            .filter { it.pkg !in ignored && it.hour > 0 }
            .filter { a -> lastAlert[a.pkg]?.let { now - it >= COOLDOWN_MS } ?: true }
            .mapNotNull { a ->
                val limit = if (a.system) HOUR_LIMIT * SYSTEM_FACTOR else HOUR_LIMIT
                val nd = normalDay(days, a.pkg, today)
                when {
                    a.hour >= limit -> Finding(a, Why.HOUR, nd)
                    nd == null -> null
                    nd == 0L && !a.system && a.hour >= NEW_MIN -> Finding(a, Why.NEW, nd)
                    nd > 0L && a.hour >= maxOf(if (a.system) ABOVE_MIN * SYSTEM_FACTOR else ABOVE_MIN, nd) -> Finding(a, Why.ABOVE, nd)
                    else -> null
                }
            }
            .sortedByDescending { it.app.hour }
            .toList()

    /** "1,2 GB", "72 MB", "850 KB". */
    fun size(bytes: Long): String = when {
        bytes >= 1024 * MB -> String.format(java.util.Locale("pt", "BR"), "%.1f GB", bytes / (1024.0 * MB))
        bytes >= MB -> "${(bytes + MB / 2) / MB} MB"
        else -> "${((bytes + 512) / 1024).coerceAtLeast(1)} KB"
    }

    /** Texto do aviso. [night] = entre meia-noite e 6 h. */
    fun text(f: Finding, night: Boolean): String {
        val a = f.app
        val base = when (f.why) {
            Why.HOUR -> "${a.label} gastou ${size(a.hour)} de internet em segundo plano na última hora."
            Why.ABOVE -> "${a.label} gastou ${size(a.hour)} em segundo plano na última hora: mais do que costuma gastar num dia inteiro (~${size(f.normalDay ?: 0)})."
            Why.NEW -> "${a.label} começou a usar a internet em segundo plano (${size(a.hour)} na última hora). Nos últimos dias ele não fazia isso."
        }
        return base + (if (night) " E foi de madrugada." else "") + " Hoje, fora da tela: ${size(a.today)}."
    }
}
