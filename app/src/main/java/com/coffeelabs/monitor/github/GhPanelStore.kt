package com.coffeelabs.monitor.github

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Aba GitHub ↔ texto, para guardar a última leitura (e mostrar sem internet). */
object GhPanelJson {
    private fun <T> arr(list: List<T>, f: (T) -> JSONObject) = JSONArray().apply { list.forEach { put(f(it)) } }
    private fun <T> list(a: JSONArray?, f: (JSONObject) -> T): List<T> = if (a == null) emptyList() else (0 until a.length()).map { f(a.getJSONObject(it)) }
    private fun day(d: GhDay) = JSONObject().put("d", d.day).put("v", d.views).put("p", d.people)
    private fun day(o: JSONObject) = GhDay(o.optString("d"), o.optInt("v"), o.optInt("p"))

    fun encode(d: GhPanelData): String = JSONObject()
        .put("repo", d.repo).put("full", d.fullName).put("private", d.isPrivate).put("owner", d.owner).put("trafficOk", d.trafficOk)
        .put("views", d.views).put("people", d.people).put("clones", d.clones)
        .put("forks", d.forks).put("stars", d.stars).put("watchers", d.watchers).put("time", d.time)
        .put("days", arr(d.days) { day(it) })
        .put("kept", arr(d.kept) { day(it) })
        .put("refs", arr(d.refs) { JSONObject().put("n", it.name).put("v", it.views).put("p", it.people) })
        .put("pages", arr(d.pages) { JSONObject().put("l", it.label).put("v", it.views) })
        .put("cloneDays", arr(d.cloneDays) { c ->
            JSONObject().put("d", c.day).put("c", c.clones).put("a", c.added).put("b", c.builds ?: -1).put("m", c.commits)
        })
        .put("commits", arr(d.commits) { JSONObject().put("m", it.message).put("l", it.login).put("t", it.time) })
        .put("forced", arr(d.forced) { JSONObject().put("l", it.login).put("t", it.time) })
        .put("forkList", arr(d.forkList) { JSONObject().put("l", it.login).put("t", it.time) })
        .toString()

    fun decode(text: String?): GhPanelData? = try {
        if (text.isNullOrBlank()) null else JSONObject(text).let { o ->
            GhPanelData(
                repo = o.getString("repo"), fullName = o.getString("full"), isPrivate = o.optBoolean("private"), owner = o.optString("owner"),
                trafficOk = o.optBoolean("trafficOk", true), views = o.optInt("views"), people = o.optInt("people"),
                days = list(o.optJSONArray("days")) { day(it) },
                refs = list(o.optJSONArray("refs")) { GhRef(it.optString("n"), it.optInt("v"), it.optInt("p")) },
                pages = list(o.optJSONArray("pages")) { GhPage(it.optString("l"), it.optInt("v")) },
                clones = o.optInt("clones"),
                cloneDays = list(o.optJSONArray("cloneDays")) { CloneDay(it.optString("d"), it.optInt("c"), it.optInt("a"), it.optInt("b", -1).takeIf { b -> b >= 0 }, it.optBoolean("m")) },
                commits = list(o.optJSONArray("commits")) { GhCommitLine(it.optString("m"), it.optString("l"), it.optLong("t")) },
                forced = list(o.optJSONArray("forced")) { GhPush(it.optString("l"), it.optLong("t")) },
                forks = o.optInt("forks"),
                forkList = list(o.optJSONArray("forkList")) { GhFork(it.optString("l"), it.optLong("t")) },
                stars = o.optInt("stars"), watchers = o.optInt("watchers"), time = o.optLong("time"),
                kept = list(o.optJSONArray("kept")) { day(it) },
            )
        }
    } catch (e: Exception) {
        null
    }
}

/**
 * Última leitura da aba GitHub de cada repositório, só no celular.
 * Serve para abrir a aba sem internet e para o histórico de visitas além dos 14 dias do GitHub.
 */
object GhPanelStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("gh_panel", Context.MODE_PRIVATE)
    private fun key(repo: String) = "last_" + repo.lowercase()

    /** Guarda a leitura nova, juntando as visitas por dia que já estavam guardadas. Devolve o que ficou. */
    fun save(ctx: Context, d: GhPanelData): GhPanelData {
        val old = load(ctx, d.repo)
        val merged = d.copy(kept = GhPanelLogic.mergeKept(old?.kept.orEmpty(), d.days))
        prefs(ctx).edit().putString(key(d.repo), GhPanelJson.encode(merged)).putString("repo", d.repo).apply()
        return merged
    }

    /** [repo] null = o último que você abriu. */
    fun load(ctx: Context, repo: String?): GhPanelData? {
        val p = prefs(ctx)
        val name = repo ?: p.getString("repo", null) ?: return null
        return GhPanelJson.decode(p.getString(key(name), null))
    }

    /** "desconectar github": apaga o que estava guardado. */
    fun clear(ctx: Context) = prefs(ctx).edit().clear().apply()
}
