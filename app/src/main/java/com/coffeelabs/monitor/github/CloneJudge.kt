package com.coffeelabs.monitor.github

/**
 * Downloads do código (clones) de UM dia e o que você mesmo fez no repositório nesse dia.
 * [builds] = quantos builds automáticos (GitHub Actions) rodaram; null = não deu para ler.
 * [commits] = teve alteração enviada nesse dia.
 */
data class CloneDay(val day: String, val clones: Int, val added: Int, val builds: Int?, val commits: Boolean) {
    /** "2026-11-19" → "19/11" */
    val label: String get() = day.split('-').let { if (it.size == 3) "${it[2]}/${it[1]}" else day }
}

/**
 * Separa download de verdade de alarme falso.
 *
 * O GitHub conta como "clone" toda vez que o código é baixado, inclusive pelo seu próprio
 * build automático (cada build baixa o repositório para gerar o APK) e pelas ferramentas
 * que você autorizou. Ele só dá o número por dia, nunca quem foi. Então a regra é:
 *  - dia em que VOCÊ trabalhou no repositório (teve build ou alteração) e o número de
 *    downloads cabe nesse trabalho → explicado, sem alarme;
 *  - download em dia sem build e sem alteração, ou muito acima do seu trabalho → alerta.
 * Limite da regra: num dia em que você trabalhou, um download de outra pessoa se mistura
 * com os seus. Para isso existem os avisos de colaborador, chave e segredo.
 */
object CloneJudge {
    /** Cada build baixa o código 1 vez; a folga cobre repetições, ferramentas e o atraso do GitHub. */
    private const val PER_BUILD = 5
    private const val SLACK = 10

    fun explained(d: CloneDay): Boolean = when {
        d.builds == null -> false
        d.builds > 0 -> d.clones <= d.builds * PER_BUILD + SLACK
        d.commits -> d.clones <= SLACK
        else -> false
    }

    /** "2026-11-18=71;2026-11-19=48" ↔ mapa. null = ainda não guardei nada (versão antiga). */
    fun parse(s: String?): Map<String, Int>? = s?.split(';')?.filter { '=' in it }
        ?.associate { it.substringBefore('=') to (it.substringAfter('=').toIntOrNull() ?: 0) }

    fun format(days: List<Pair<String, Int>>): String = days.joinToString(";") { "${it.first}=${it.second}" }

    /**
     * Dias em que o número de downloads cresceu desde a última conferida → (dia, quanto cresceu).
     * Sem registro anterior por dia, olha só hoje e ontem (os números chegam com atraso).
     */
    fun grown(now: List<Pair<String, Int>>, before: Map<String, Int>?, today: String): List<Pair<String, Int>> {
        if (before == null) {
            val yesterday = runCatching { java.time.LocalDate.parse(today).minusDays(1).toString() }.getOrDefault(today)
            return now.filter { it.second > 0 && (it.first == today || it.first == yesterday) }
        }
        return now.mapNotNull { (day, n) -> (n - (before[day] ?: 0)).takeIf { it > 0 }?.let { day to it } }
    }

    private fun n(x: Int, one: String, many: String) = if (x == 1) "1 $one" else "$x $many"

    /** Uma linha por dia, para o aviso e para a conversa. */
    fun line(d: CloneDay): String {
        val what = n(d.clones, "download", "downloads")
        val mine = when {
            d.builds == null -> "não consegui ler os builds"
            d.builds > 0 -> n(d.builds, "build seu", "builds seus")
            d.commits -> "sem build, mas você enviou alteração"
            else -> "nenhum build nem alteração sua"
        }
        return "${d.label}: $what, $mine."
    }

    /** Texto do aviso sério (só os dias sem explicação). */
    fun alert(days: List<CloneDay>, isPrivate: Boolean): String = buildString {
        append("Clonar é copiar o repositório inteiro. ")
        days.take(3).forEach { append(line(it)).append(' ') }
        if (isPrivate) append("É privado: só você, quem você convidou e os apps que você autorizou conseguem baixar. Se não foi você, revise colaboradores e tokens.")
        else append("Se não esperava isso, deixe o repositório privado e confira os segredos.")
    }.trim()

    /** Texto do registro calmo (tudo explicado pelo seu próprio trabalho). */
    fun quiet(days: List<CloneDay>): String = buildString {
        days.take(3).forEach { append(line(it)).append(' ') }
        append("Cada build automático baixa o código para gerar o APK, e o GitHub conta isso como download. Nada estranho.")
    }.trim()
}
