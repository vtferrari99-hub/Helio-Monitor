package com.coffeelabs.monitor.github

import org.json.JSONArray
import org.json.JSONObject

/** Um dia de um repositório: visitas, clones (repositório inteiro) e builds seus. */
data class GhDayStat(val day: String, val views: Int = 0, val visitors: Int = 0, val clones: Int = 0, val cloners: Int = 0, val builds: Int? = null)

/** Contador de um arquivo da release como o GitHub entrega agora (zera quando o build troca o arquivo). */
data class GhAssetCount(val name: String, val id: Long, val count: Int)

/** Histórico de downloads de um arquivo da release, somado ao longo do tempo. */
data class GhFileStat(val name: String, val total: Int, val lastId: Long, val lastCount: Int, val perDay: Map<String, Int>)

/** Quanto um arquivo subiu desde a última leitura. [first] = primeira vez que o Hélio vê o arquivo (não é alerta). */
data class GhFileDelta(val name: String, val added: Int, val first: Boolean)

/** Linha de um arquivo da release na aba Downloads. */
data class GhFileRow(val name: String, val total: Int, val added: Int, val today: Int, val first: Boolean)

/** O que o Hélio já guardou do repositório e como está a cópia fora do celular. */
data class GhKeep(val since: String?, val days: Int, val clones: Int, val views: Int, val copyOn: Boolean, val copyNote: String?)

data class GhRepoHistory(val days: Map<String, GhDayStat> = emptyMap(), val files: Map<String, GhFileStat> = emptyMap()) {
    val firstDay: String? get() = days.keys.minOrNull()
    val totalViews: Int get() = days.values.sumOf { it.views }
    val totalClones: Int get() = days.values.sumOf { it.clones }
}

/**
 * Memória da view do GitHub. O GitHub apaga visitas e clones depois de 14 dias e só dá o total
 * acumulado de cada arquivo da release; aqui o Hélio vai somando o que lê, e o histórico cresce.
 * Só números, dias e nomes (repositório e arquivo). Lógica pura, sem Android.
 */
data class GhHistory(val repos: Map<String, GhRepoHistory> = emptyMap(), val updated: Long = 0L) {

    fun repo(name: String): GhRepoHistory = repos[name] ?: GhRepoHistory()

    /**
     * Junta a leitura de agora (até 14 dias) ao que já estava guardado. O número de um dia no GitHub
     * só cresce, então fica o maior; dia que o GitHub já apagou continua como estava.
     */
    fun mergeDays(name: String, read: List<GhDayStat>, now: Long): GhHistory {
        val old = repo(name)
        val days = old.days.toMutableMap()
        for (d in read) {
            if (!dayRx.matches(d.day)) continue
            val o = days[d.day]
            days[d.day] = if (o == null) d else GhDayStat(
                d.day, maxOf(o.views, d.views), maxOf(o.visitors, d.visitors), maxOf(o.clones, d.clones), maxOf(o.cloners, d.cloners),
                listOfNotNull(o.builds, d.builds).maxOrNull(),
            )
        }
        return withRepo(name, old.copy(days = days.toSortedMap().entries.toList().takeLast(MAX_DAYS).associate { it.key to it.value }), now)
    }

    /**
     * Junta os contadores dos arquivos da release. Mesmo arquivo (mesmo id): soma a diferença.
     * Arquivo trocado por um build (id novo): o contador recomeçou do zero, então soma o valor inteiro.
     * Devolve também quanto cada arquivo subiu, para o alerta.
     */
    fun mergeFiles(name: String, read: List<GhAssetCount>, day: String, now: Long): Pair<GhHistory, List<GhFileDelta>> {
        val old = repo(name)
        val files = old.files.toMutableMap()
        val deltas = ArrayList<GhFileDelta>()
        for (a in read) {
            if (a.name.isBlank() || a.count < 0) continue
            val o = files[a.name]
            val added = when {
                o == null -> a.count
                o.lastId == a.id -> (a.count - o.lastCount).coerceAtLeast(0)
                else -> a.count
            }
            val perDay = (o?.perDay ?: emptyMap()).toMutableMap()
            if (added > 0 && dayRx.matches(day)) perDay[day] = (perDay[day] ?: 0) + added
            files[a.name] = GhFileStat(a.name, (o?.total ?: 0) + added, a.id, a.count, perDay.toSortedMap().entries.toList().takeLast(MAX_DAYS).associate { it.key to it.value })
            if (added > 0) deltas += GhFileDelta(a.name, added, first = o == null)
        }
        return withRepo(name, old.copy(files = files.entries.sortedByDescending { it.value.total }.take(MAX_FILES).associate { it.key to it.value }), now) to deltas
    }

    /** Linhas da aba Downloads: cada arquivo com o total guardado, quanto subiu nesta leitura e quanto foi hoje. */
    fun rows(name: String, deltas: List<GhFileDelta>, today: String): List<GhFileRow> =
        repo(name).files.values.sortedByDescending { it.total }.map { f ->
            val d = deltas.firstOrNull { it.name == f.name }
            GhFileRow(f.name, f.total, d?.added ?: 0, f.perDay[today] ?: 0, d?.first ?: false)
        }

    /** Dias de visitas e clones de uma leitura do GitHub, juntos por dia. */
    fun mergeReading(name: String, views: List<Triple<String, Int, Int>>, clones: List<Pair<String, Int>>, builds: Map<String, Int?>, now: Long): GhHistory {
        val days = LinkedHashMap<String, GhDayStat>()
        views.forEach { (day, v, u) -> days[day] = GhDayStat(day, views = v, visitors = u) }
        clones.forEach { (day, c) -> days[day] = (days[day] ?: GhDayStat(day)).copy(clones = c) }
        builds.forEach { (day, b) -> if (b != null) days[day] = (days[day] ?: GhDayStat(day)).copy(builds = b) }
        return mergeDays(name, days.values.toList(), now)
    }

    private fun withRepo(name: String, r: GhRepoHistory, now: Long) = copy(repos = repos + (name to r), updated = now)

    /** Junta dois históricos (ex.: o do celular com a cópia que estava no Drive): por dia e por arquivo fica o maior. */
    fun mergeWith(other: GhHistory): GhHistory {
        var out = this
        for ((name, r) in other.repos) {
            out = out.mergeDays(name, r.days.values.toList(), maxOf(updated, other.updated))
            val mine = out.repo(name)
            val files = mine.files.toMutableMap()
            for ((f, s) in r.files) {
                val o = files[f]
                if (o == null) { files[f] = s; continue }
                val perDay = (o.perDay.keys + s.perDay.keys).associateWith { maxOf(o.perDay[it] ?: 0, s.perDay[it] ?: 0) }.toSortedMap()
                val newer = if (s.total > o.total) s else o
                files[f] = GhFileStat(f, maxOf(o.total, s.total, perDay.values.sum()), newer.lastId, newer.lastCount, perDay)
            }
            out = out.copy(repos = out.repos + (name to mine.copy(files = files)))
        }
        return out.copy(updated = maxOf(updated, other.updated))
    }

    fun toJson(): String {
        val rs = JSONObject()
        for ((name, r) in repos) {
            val days = JSONArray()
            r.days.values.forEach { d ->
                days.put(JSONObject().put("d", d.day).put("v", d.views).put("u", d.visitors).put("c", d.clones).put("cu", d.cloners).apply { if (d.builds != null) put("b", d.builds) })
            }
            val files = JSONArray()
            r.files.values.forEach { f ->
                val pd = JSONObject()
                f.perDay.forEach { (k, v) -> pd.put(k, v) }
                files.put(JSONObject().put("n", f.name).put("t", f.total).put("id", f.lastId).put("lc", f.lastCount).put("pd", pd))
            }
            rs.put(name, JSONObject().put("days", days).put("files", files))
        }
        return JSONObject().put("helio", "github-historico").put("v", 1).put("updated", updated).put("repos", rs).toString(1)
    }

    companion object {
        /** Dois anos de dias e 40 arquivos por repositório: cabe em poucas centenas de KB. */
        const val MAX_DAYS = 730
        const val MAX_FILES = 40
        const val MAX_REPOS = 30
        private val dayRx = Regex("\\d{4}-\\d{2}-\\d{2}")

        /** Lê um histórico guardado (do celular ou do Drive). Nada do arquivo é executado: só números e nomes, cortados nos limites. */
        fun fromJson(s: String): GhHistory {
            val o = JSONObject(s)
            require(o.optString("helio") == "github-historico") { "não é um histórico do Hélio" }
            val rs = o.getJSONObject("repos")
            val repos = LinkedHashMap<String, GhRepoHistory>()
            for (name in rs.keys().asSequence().take(MAX_REPOS)) {
                if (!Regex("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}").matches(name)) continue
                val r = rs.getJSONObject(name)
                val da = r.optJSONArray("days") ?: JSONArray()
                val days = (0 until da.length()).map { da.getJSONObject(it) }.filter { dayRx.matches(it.optString("d")) }.map {
                    GhDayStat(it.getString("d"), it.optInt("v").coerceAtLeast(0), it.optInt("u").coerceAtLeast(0), it.optInt("c").coerceAtLeast(0), it.optInt("cu").coerceAtLeast(0), if (it.has("b")) it.optInt("b").coerceAtLeast(0) else null)
                }.sortedBy { it.day }.takeLast(MAX_DAYS).associateBy { it.day }
                val fa = r.optJSONArray("files") ?: JSONArray()
                val files = (0 until fa.length()).map { fa.getJSONObject(it) }.filter { it.optString("n").isNotBlank() }.take(MAX_FILES).associate { f ->
                    val pd = f.optJSONObject("pd") ?: JSONObject()
                    val perDay = pd.keys().asSequence().filter { dayRx.matches(it) }.associateWith { pd.optInt(it).coerceAtLeast(0) }.toSortedMap()
                    val n = f.getString("n").take(120)
                    n to GhFileStat(n, f.optInt("t").coerceAtLeast(0), f.optLong("id"), f.optInt("lc").coerceAtLeast(0), perDay)
                }
                repos[name] = GhRepoHistory(days, files)
            }
            return GhHistory(repos, o.optLong("updated"))
        }
    }
}
