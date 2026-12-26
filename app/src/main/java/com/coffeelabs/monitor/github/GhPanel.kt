package com.coffeelabs.monitor.github

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Blocos da aba GitHub. */
enum class GhTab(val id: String, val label: String) {
    RESUMO("resumo", "Resumo"),
    VISITAS("visitas", "Visitas"),
    DOWNLOADS("downloads", "Downloads"),
    COMMITS("commits", "Commits");

    companion object {
        fun of(id: String?): GhTab = values().firstOrNull { it.id == id } ?: RESUMO
    }
}

/** Visitas de um dia (UTC, "2026-11-19"). */
data class GhDay(val day: String, val views: Int, val people: Int) {
    val label: String get() = day.split('-').let { if (it.size == 3) "${it[2]}/${it[1]}" else day }
}

/** De onde vieram as visitas. */
data class GhRef(val name: String, val views: Int, val people: Int)

/** Página mais vista. */
data class GhPage(val label: String, val views: Int)

/** Um commit: [login] = usuário do GitHub que fez (ou o nome escrito no commit, se o GitHub não ligou a ninguém). */
data class GhCommitLine(val message: String, val login: String, val time: Long)

/** Envio forçado (reescreve o histórico). */
data class GhPush(val login: String, val time: Long)

/** Cópia (fork) do repositório: quem e quando. */
data class GhFork(val login: String, val time: Long)

/** Tudo que a aba GitHub mostra de UM repositório. */
data class GhPanelData(
    val repo: String,
    val fullName: String,
    val isPrivate: Boolean,
    /** Dono do repositório (você). */
    val owner: String,
    /** false = o token não tem "Administration (leitura)": sem visitas nem downloads. */
    val trafficOk: Boolean,
    val views: Int,
    val people: Int,
    val days: List<GhDay>,
    val refs: List<GhRef>,
    val pages: List<GhPage>,
    val clones: Int,
    val cloneDays: List<CloneDay>,
    val commits: List<GhCommitLine>,
    val forced: List<GhPush>,
    val forks: Int,
    val forkList: List<GhFork>,
    val stars: Int,
    val watchers: Int,
    /** Quando o Hélio buscou isso. */
    val time: Long,
    /** Visitas por dia guardadas no Hélio (o GitHub só guarda 14 dias; aqui fica até 400). */
    val kept: List<GhDay> = emptyList(),
    /** Clones por dia como o GitHub devolveu agora (até 14 dias). Só para alimentar o histórico. */
    val cloneCounts: List<Pair<String, Int>> = emptyList(),
    /** Por que não deu para ler os builds (null = leu, ou nem precisou). */
    val buildsWhy: String? = null,
    /** Arquivos da release com os downloads somados pelo Hélio. */
    val files: List<GhFileRow> = emptyList(),
    /** Histórico guardado no celular e a cópia fora dele. */
    val keep: GhKeep? = null,
)

/** Regras da aba GitHub. Lógica pura (sem Android), para o teste automático conferir. */
object GhPanelLogic {
    const val KEEP_DAYS = 400

    private fun has(q: String, vararg w: String) = w.any { it in q }

    /**
     * A pergunta pede qual bloco? [q] já vem sem acento e em minúsculas. null = não é pedido de view.
     * Pedidos de configuração ("silenciar visitas", "avisar a cada visita") ficam com a conversa.
     */
    fun tabFor(q: String): GhTab? = when {
        has(q, "silencia", "deslig", "desativ", "nao quero", "avise", "avisar", "pare de", "para de", "liga o aviso", "ative") -> null
        has(q, "quem baixou", "baixou o codigo", "baixou meu codigo", "baixaram", "clonou", "clonaram", "clones", "downloads do codigo", "download do codigo") -> GhTab.DOWNLOADS
        has(q, "copiou", "copiaram", "fork", "copias do", "copia do meu") -> GhTab.COMMITS
        has(q, "commit", "comit", "envio forcado", "force push") -> GhTab.COMMITS
        has(q, "visita", "visualizac", "trafego", "quem visitou", "quem viu", "acessos de", "acessos do") -> GhTab.VISITAS
        has(q, "painel do github", "aba github", "aba do github", "view do github", "resumo do github", "abrir github", "abrir o github") -> GhTab.RESUMO
        else -> null
    }

    /** Fala curta do chat ao abrir a view. */
    fun opening(tab: GhTab): String = when (tab) {
        GhTab.RESUMO -> "Abri a aba GitHub."
        GhTab.VISITAS -> "Abri as visitas na aba GitHub."
        GhTab.DOWNLOADS -> "Abri os downloads do código na aba GitHub."
        GhTab.COMMITS -> "Abri os commits e as cópias na aba GitHub."
    }

    /** Dias com download que NÃO bate com o seu trabalho (build ou alteração). */
    fun strangeDays(d: GhPanelData): List<CloneDay> = d.cloneDays.filter { it.clones > 0 && !CloneJudge.explained(it) }

    /** O GitHub ainda não informou os downloads de hoje (eles chegam com atraso), mas já houve build. */
    fun waiting(day: CloneDay, today: String): Boolean = day.day == today && day.clones == 0

    /** Commits feitos por outra pessoa (não o dono). */
    fun others(d: GhPanelData): List<GhCommitLine> = d.commits.filter { it.login.isNotBlank() && !it.login.equals(d.owner, ignoreCase = true) }

    fun byYou(c: GhCommitLine, d: GhPanelData): Boolean = c.login.equals(d.owner, ignoreCase = true)

    /** Tem algo para olhar com atenção? */
    fun alert(d: GhPanelData): Boolean = strangeDays(d).isNotEmpty() || d.forced.isNotEmpty() || others(d).isNotEmpty()

    private fun n(x: Int, one: String, many: String) = if (x == 1) "1 $one" else "$x $many"

    /** "hoje, 09:48" · "ontem, 22:10" · "18/11, 14:02" */
    fun whenText(time: Long, now: Long, zone: ZoneId): String {
        if (time <= 0L) return "sem data"
        val t = Instant.ofEpochMilli(time).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val hour = t.format(DateTimeFormatter.ofPattern("HH:mm"))
        return when (t.toLocalDate()) {
            today -> "hoje, $hour"
            today.minusDays(1) -> "ontem, $hour"
            else -> t.format(DateTimeFormatter.ofPattern("dd/MM")) + ", $hour"
        }
    }

    private fun copies(d: GhPanelData) = if (d.forks == 0) "ninguém copiou" else n(d.forks, "cópia", "cópias")

    /** A fala do Hélio na aba: uma linha só, com o principal do bloco aberto. */
    fun say(d: GhPanelData, tab: GhTab, now: Long, zone: ZoneId): String {
        val strange = strangeDays(d)
        return when (tab) {
            GhTab.RESUMO -> when {
                !d.trafficOk -> "Sem a permissão Administration no token eu não vejo visitas nem downloads. Commits e cópias estão aqui."
                else -> {
                    val down = when {
                        strange.isNotEmpty() -> "tem download sem explicação"
                        d.clones == 0 -> "ninguém baixou o código"
                        else -> "os downloads batem com os seus builds"
                    }
                    "${n(d.views, "visita", "visitas")} de ${n(d.people, "pessoa", "pessoas")}, ${copies(d)} e $down."
                }
            }
            GhTab.VISITAS -> when {
                !d.trafficOk -> "Para ver visitas, o token precisa da permissão Administration (leitura)."
                d.views == 0 -> "Nenhuma visita nos últimos 14 dias."
                else -> "${n(d.views, "visita", "visitas")} de ${n(d.people, "pessoa", "pessoas")} em 14 dias."
            }
            GhTab.DOWNLOADS -> when {
                !d.trafficOk -> "Para ver downloads, o token precisa da permissão Administration (leitura)."
                strange.isNotEmpty() -> "Atenção. " + CloneJudge.line(strange.last()) + " Se não foi você, revise colaboradores e tokens."
                d.clones == 0 -> "Ninguém baixou o código nos últimos 14 dias."
                else -> "${n(d.clones, "download", "downloads")}, todos em dia de trabalho seu."
            }
            GhTab.COMMITS -> {
                val last = d.commits.firstOrNull()
                val other = others(d).firstOrNull()
                when {
                    d.forced.isNotEmpty() -> "Atenção: envio forçado por ${d.forced.first().login}, ${whenText(d.forced.first().time, now, zone)}."
                    other != null -> "Atenção: commit de ${other.login}, ${whenText(other.time, now, zone)}."
                    last == null -> "Não achei commits. ${copies(d).replaceFirstChar { it.uppercase() }}."
                    else -> "Último commit ${whenText(last.time, now, zone)}, por você. ${copies(d).replaceFirstChar { it.uppercase() }}."
                }
            }
        }
    }

    /**
     * Junta as visitas guardadas com as de agora. Para o mesmo dia vale o maior número
     * (o do GitHub só cresce); dia que saiu dos 14 dias do GitHub continua guardado.
     */
    fun mergeKept(old: List<GhDay>, now: List<GhDay>, max: Int = KEEP_DAYS): List<GhDay> {
        val map = LinkedHashMap<String, GhDay>()
        old.forEach { map[it.day] = it }
        now.forEach { d -> map[d.day] = map[d.day]?.let { if (it.views > d.views) it else d } ?: d }
        return map.values.sortedBy { it.day }.takeLast(max)
    }

    /** Dias do gráfico: os guardados (até 30) quando já passam dos 14 do GitHub; senão os do GitHub. */
    fun chartDays(d: GhPanelData): List<GhDay> = if (d.kept.size > d.days.size) d.kept.takeLast(30) else d.days

    /** "/dono/repo/issues" → "Issues"; junta páginas parecidas e soma as visitas. */
    fun pages(fullName: String, raw: List<Pair<String, Int>>): List<GhPage> {
        val out = LinkedHashMap<String, Int>()
        raw.forEach { (path, views) ->
            val rest = path.removePrefix("/$fullName").trim('/')
            val head = rest.substringBefore('/')
            val label = when {
                rest.isEmpty() -> "Página inicial"
                head == "issues" -> "Issues"
                head == "pulls" || head == "pull" -> "Pull requests"
                head == "actions" -> "Builds (Actions)"
                head == "commits" || head == "commit" -> "Commits"
                head == "releases" -> "Releases"
                head == "settings" -> "Configurações"
                head == "security" -> "Segurança"
                head == "tree" || head == "blob" -> "Arquivo: " + rest.substringAfterLast('/')
                else -> head.replaceFirstChar { it.uppercase() }
            }
            out[label] = (out[label] ?: 0) + views
        }
        return out.map { GhPage(it.key, it.value) }.sortedByDescending { it.views }.take(5)
    }
}
