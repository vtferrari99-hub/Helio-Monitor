package com.coffeelabs.monitor.data

/**
 * Aba "Segundo plano": o que cada app faz fora da tela. Lógica pura (sem Android), para dar para testar.
 *
 * O Android não deixa um app ver a lista do que está rodando agora; o Hélio junta o que o próprio Android anota:
 * internet fora da tela (contadores de rede), tempo rodando escondido (serviços em primeiro plano, pelo acesso ao uso),
 * madrugada (0–6 h), porta aberta no celular, quem liga junto com o celular e quem está sem limite de bateria.
 */
object BgLogic {
    const val MB = 1_048_576L
    const val MIN = 60_000L
    const val DAY = 86_400_000L

    /** Sem abrir há tanto tempo e ainda mexendo = "esquecido". */
    const val FORGOTTEN_MS = 30 * DAY

    enum class Level { OK, WARN, BAD }

    data class App(
        val pkg: String,
        val label: String,
        val system: Boolean,
        /** Internet fora da tela hoje. */
        val bgToday: Long,
        /** Média por dia fora da tela nos dias anteriores (0 = ainda sem histórico). */
        val bgAvg: Long,
        /** Internet fora da tela de madrugada (0–6 h de hoje). */
        val night: Long,
        /** Tempo rodando escondido hoje (serviço em primeiro plano). */
        val fgsMs: Long,
        /** Parte disso de madrugada. */
        val nightFgsMs: Long,
        /** Última vez que você abriu (0 = não sabe). */
        val lastUsed: Long,
        /** Liga junto com o celular. */
        val boot: Boolean,
        /** Sem limite de bateria (pode rodar sem freio). */
        val noLimit: Boolean,
        /** Portas abertas no celular que são dele (só as conhecidas dá para dizer o dono). */
        val ports: List<Int> = emptyList(),
        /** Já está sem internet fora da tela (bloqueado ou "só com o app na tela"). */
        val cut: Boolean = false,
        /** Portas que outros apps conseguem chamar nele (manifesto), com o risco de cada uma. */
        val openPorts: List<PortsLogic.Port> = emptyList(),
    )

    data class Verdict(val level: Level, val reasons: List<String>)

    fun mb(b: Long): String = when {
        b >= 1024 * MB -> String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.1f GB", b / (1024.0 * MB))
        b >= MB -> "${b / MB} MB"
        b > 0 -> "${maxOf(1, b / 1024)} KB"
        else -> "0"
    }

    fun dur(ms: Long): String {
        val m = ms / MIN
        return when {
            m < 1 -> "menos de 1 min"
            m < 60 -> "$m min"
            else -> "${m / 60} h" + if (m % 60 > 0) " ${m % 60} min" else ""
        }
    }

    fun forgotten(a: App, now: Long): Boolean =
        a.lastUsed in 1 until (now - FORGOTTEN_MS) && (a.bgToday > 0 || a.bgAvg > 0 || a.fgsMs > 0)

    /** Veredito de um app, com os motivos em frases curtas (o pior primeiro). */
    fun verdict(a: App, now: Long): Verdict {
        val bad = ArrayList<String>()
        val warn = ArrayList<String>()
        a.ports.forEach { p ->
            val k = LocalPortsLogic.known(p)
            if (k != null && k.danger) bad += "Escuta na porta $p do celular (${k.what})" else warn += "Escuta na porta $p do celular"
        }
        val big = if (a.system) 150 * MB else 50 * MB
        if (!a.cut) {
            if (a.bgToday >= big) bad += "Gastou ${mb(a.bgToday)} de internet escondido hoje"
            else if (a.bgToday >= 10 * MB) warn += "Gastou ${mb(a.bgToday)} de internet escondido hoje"
            if (a.bgAvg >= MB && a.bgToday >= 2 * a.bgAvg && a.bgToday >= 5 * MB) warn += "Hoje está gastando mais que o dobro do normal (${mb(a.bgAvg)}/dia)"
            if (a.night >= 20 * MB) bad += "Usou ${mb(a.night)} de internet de madrugada"
            else if (a.night >= MB) warn += "Usou ${mb(a.night)} de internet de madrugada"
        }
        if (a.nightFgsMs >= MIN) warn += "Rodou ${dur(a.nightFgsMs)} escondido de madrugada"
        if (a.fgsMs >= 60 * MIN) warn += "Rodou ${dur(a.fgsMs)} escondido hoje"
        if (forgotten(a, now)) {
            val days = (now - a.lastUsed) / DAY
            (if (a.bgToday + a.bgAvg >= 5 * MB) bad else warn) += "Você não abre há $days dias e ele continua mexendo"
        }
        if (a.boot && a.noLimit && !a.system) warn += "Liga junto com o celular e está sem limite de bateria"
        // porta séria (dados abertos a outros apps): não é o que ele fez, é por onde podem chegar nele
        a.openPorts.count { it.risk == PortsLogic.Risk.HIGH }.takeIf { it > 0 }?.let { warn += "Tem $it porta(s) séria(s): dados abertos a outros apps" }
        return when {
            bad.isNotEmpty() -> Verdict(Level.BAD, bad + warn)
            warn.isNotEmpty() -> Verdict(Level.WARN, warn)
            else -> Verdict(Level.OK, emptyList())
        }
    }

    /** Uma linha do que o app fez hoje ("12 MB fora da tela · 40 min escondido · liga com o celular"). */
    fun line(a: App): String = buildList {
        add(if (a.cut) "sem internet fora da tela" else "${mb(a.bgToday)} fora da tela hoje")
        if (a.fgsMs >= MIN) add("${dur(a.fgsMs)} escondido")
        if (a.boot) add("liga com o celular")
        if (a.noLimit) add("sem limite de bateria")
        if (a.openPorts.any { it.risk == PortsLogic.Risk.HIGH }) add("🔴 porta séria")
    }.joinToString(" · ")

    /** Do mais suspeito para o mais calmo; no empate, quem gastou mais. */
    fun sorted(apps: List<App>, now: Long): List<Pair<App, Verdict>> =
        apps.map { it to verdict(it, now) }.sortedWith(
            compareByDescending<Pair<App, Verdict>> { it.second.level.ordinal }
                .thenByDescending { it.second.reasons.size }
                .thenByDescending { it.first.bgToday + it.first.night }
                .thenByDescending { it.first.fgsMs },
        )

    /** Vale mostrar na aba? (algum sinal de vida fora da tela, ou porta, ou sem freio) */
    fun relevant(a: App): Boolean = a.bgToday > 0 || a.bgAvg > 0 || a.night > 0 || a.fgsMs > 0 || a.ports.isNotEmpty() || (a.noLimit && !a.system)

    /**
     * Relatório da madrugada (0–6 h). null = nada que valha avisar.
     * [camMic] = quantas vezes câmera/microfone ligaram com a tela apagada na madrugada.
     */
    fun nightReport(apps: List<App>, camMic: Int, newPorts: List<Int>): String? {
        val net = apps.filter { it.night >= MB && !it.cut }.sortedByDescending { it.night }
        val hidden = apps.filter { it.nightFgsMs >= MIN }.sortedByDescending { it.nightFgsMs }
        if (net.isEmpty() && hidden.isEmpty() && camMic == 0 && newPorts.isEmpty()) return null
        val parts = ArrayList<String>()
        if (camMic > 0) parts += "🚨 câmera ou microfone ligou $camMic vez(es) com a tela apagada"
        if (newPorts.isNotEmpty()) parts += "🚪 porta nova aberta no celular: ${newPorts.take(5).joinToString(", ")}"
        if (net.isNotEmpty()) parts += "🌐 internet: " + net.take(3).joinToString(", ") { "${it.label} ${mb(it.night)}" } + if (net.size > 3) " e mais ${net.size - 3}" else ""
        if (hidden.isNotEmpty()) parts += "⚙️ rodando escondido: " + hidden.take(3).joinToString(", ") { "${it.label} ${dur(it.nightFgsMs)}" }
        return "Enquanto você dormia (0–6 h): " + parts.joinToString("; ") + "."
    }
}
