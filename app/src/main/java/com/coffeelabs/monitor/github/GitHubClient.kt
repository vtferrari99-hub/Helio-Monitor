package com.coffeelabs.monitor.github

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Uma atividade do GitHub já em português. */
data class GhActivity(
    val id: String,
    val kind: GhKind,
    val repo: String,
    val title: String,
    val detail: String,
    val time: Long,
    val important: Boolean = false,
)

data class GhRun(val repo: String, val id: Long, val name: String, val status: String, val conclusion: String?, val branch: String, val time: Long, val url: String)
data class GhRepo(val fullName: String, val name: String, val private: Boolean, val stars: Int, val forks: Int, val pushedAt: Long)

data class GhCommit(val message: String, val author: String, val time: Long)
data class GhRepoDetail(
    val repo: GhRepo,
    val description: String,
    val language: String,
    val branch: String,
    val openIssues: Int,
    val watchers: Int,
    val sizeKb: Int,
    val created: Long,
    val commits: List<GhCommit>,
    val release: String?,
    val run: GhRun?,
    val url: String,
)
/** Visitas dos últimos 14 dias (o GitHub só dá números, nunca quem visitou). */
data class GhTraffic(
    val repo: String,
    val views: Int,
    val uniques: Int,
    val clones: Int,
    val cloners: Int,
    val todayUniques: Int,
    val daily: List<Int>,
    val referrers: List<Pair<String, Int>>,
    /** Downloads do código por dia (UTC): "2026-11-19" → quantos. */
    val cloneDays: List<Pair<String, Int>> = emptyList(),
)
data class GhSecret(val name: String, val updated: Long, val scope: String)

class GitHubException(msg: String, val code: Int) : Exception(msg)

/**
 * Conversa com a API do GitHub (somente leitura). Sem token, vê só o que é público;
 * com token, vê também os repositórios privados.
 */
class GitHubClient(private val user: String, private val token: String?) {

    private data class Resp(val code: Int, val body: String?, val etag: String?, val location: String? = null) {
        /** Corpo da resposta; vazio vira um erro claro em vez de quebrar a leitura. */
        val text: String get() = body?.takeIf { it.isNotBlank() } ?: throw GitHubException("O GitHub respondeu vazio. Tento de novo mais tarde.", code)
    }

    private fun get(path: String, etag: String? = null, redirects: Boolean = false): Resp {
        val gate = com.coffeelabs.monitor.web.NetGate
        val conn = com.coffeelabs.monitor.web.NetGate.Conn.GITHUB
        // sai pelo portão de internet do Hélio: só api.github.com, só HTTPS, token só para lá
        val c = try {
            gate.open(conn, "https://api.github.com$path", token, "application/vnd.github+json", 15_000, 20_000)
        } catch (e: com.coffeelabs.monitor.web.NetGate.Blocked) {
            throw GitHubException(e.message ?: "Internet do Hélio bloqueada.", 0)
        }
        try {
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            etag?.let { c.setRequestProperty("If-None-Match", it) }
            val code = c.responseCode
            if (code == 304) return Resp(304, null, etag)
            // repositório que mudou de nome ou de dono: devolve para quem pediu ler o endereço novo (1.32.1)
            if (redirects && code in 300..399) return Resp(code, null, null, c.getHeaderField("Location"))
            if (code == 401) throw GitHubException("O token não foi aceito (pode ter vencido).", code)
            if (code == 429 || (code == 403 && c.getHeaderField("X-RateLimit-Remaining") == "0")) throw GitHubException("O GitHub pediu uma pausa (limite de consultas). Tento de novo mais tarde.", code)
            if (code == 403) throw GitHubException("O token não tem permissão para isso.", code)
            if (code == 404) throw GitHubException(if (path.startsWith("/users/")) "Não encontrei \"$user\" no GitHub." else "Não encontrei isso no GitHub (ou o token não tem permissão).", code)
            if (code !in 200..299) throw GitHubException("O GitHub respondeu com erro $code.", code)
            val body = gate.read(conn, c)
            return Resp(code, body, c.getHeaderField("ETag"))
        } finally {
            c.disconnect()
        }
    }

    /**
     * Repositório (ou conta) de OUTRA pessoa que um app usa (1.32.0): só os dados públicos dele — existe? é privado?
     * mudou de nome? Nunca baixa os arquivos. Use com `GitHubClient("", null)`: sem o seu token, a consulta não fica
     * ligada à sua conta.
     */
    fun look(ref: com.coffeelabs.monitor.data.GhRefs.Ref): com.coffeelabs.monitor.data.GhRefs.Visto {
        fun code(path: String): Triple<Int, String?, String?> = try {
            val r = get(path, redirects = true)
            Triple(r.code, r.body, r.location)
        } catch (e: GitHubException) {
            if (e.code == 404) Triple(404, null, null) else throw e
        }
        fun nome(body: String?) = body?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        return try {
            if (ref.repo == null) {
                com.coffeelabs.monitor.data.GhRefs.estado(ref, null, null, null, code("/users/${ref.owner}").first)
            } else {
                var (rc, body, loc) = code("/repos/${ref.owner}/${ref.repo}")
                // mudou: o endereço novo é api.github.com/repositories/<número>; leio só o nome dele
                if (rc in 300..399) {
                    rc = 301
                    body = loc?.takeIf { it.startsWith("https://api.github.com/repositories/") }
                        ?.let { runCatching { code(it.removePrefix("https://api.github.com")).takeIf { r -> r.first == 200 }?.second }.getOrNull() }
                }
                val o = nome(body)
                val full = o?.optString("full_name")?.takeIf { it.isNotBlank() }
                val mudou = rc == 301 || (full != null && !full.equals(ref.nome, ignoreCase = true))
                val uc = if (rc == 404 || mudou) code("/users/${ref.owner}").first else null
                com.coffeelabs.monitor.data.GhRefs.estado(ref, rc, o?.optBoolean("private"), full, uc)
            }
        } catch (e: GitHubException) {
            com.coffeelabs.monitor.data.GhRefs.estado(ref, null, null, null, null, e.message ?: "erro ${e.code}")
        }
    }

    private fun time(s: String?): Long = try {
        if (s.isNullOrBlank()) 0L else java.time.Instant.parse(s).toEpochMilli()
    } catch (e: Exception) {
        0L
    }

    /** Atividades recentes (do mais novo para o mais antigo). null = nada mudou desde o etag. */
    fun events(etag: String?): Pair<List<Pair<Long, GhActivity>>, String?>? {
        val r = get("/users/$user/events?per_page=40", etag)
        if (r.code == 304) return null
        val arr = JSONArray(r.text)
        val out = ArrayList<Pair<Long, GhActivity>>()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            val id = e.optString("id").toLongOrNull() ?: continue
            mapEvent(e)?.let { out += id to it }
        }
        return out to r.etag
    }

    private fun mapEvent(e: JSONObject): GhActivity? {
        val repo = e.optJSONObject("repo")?.optString("name")?.substringAfter('/') ?: "?"
        val p = e.optJSONObject("payload") ?: JSONObject()
        val t = time(e.optString("created_at"))
        val id = e.optString("id")
        return when (e.optString("type")) {
            "PushEvent" -> {
                val commits = p.optJSONArray("commits")
                val n = p.optInt("size", commits?.length() ?: 0)
                val msg = commits?.let { if (it.length() > 0) it.getJSONObject(it.length() - 1).optString("message").lineSequence().first() else null }
                val branch = p.optString("ref").substringAfterLast('/')
                GhActivity(id, GhKind.COMMITS, repo, "${if (n == 1) "1 commit" else "$n commits"} em $repo", (msg ?: "") + if (branch.isNotBlank() && branch != "main") " ($branch)" else "", t)
            }
            "CreateEvent" -> when (p.optString("ref_type")) {
                "repository" -> GhActivity(id, GhKind.REPOS, repo, "Repositório novo: $repo", "Criado agora há pouco.", t)
                "branch" -> GhActivity(id, GhKind.REPOS, repo, "Branch nova em $repo", p.optString("ref"), t)
                "tag" -> GhActivity(id, GhKind.RELEASES, repo, "Tag nova em $repo", p.optString("ref"), t)
                else -> null
            }
            "DeleteEvent" -> GhActivity(id, GhKind.REPOS, repo, "Apagado em $repo", "${p.optString("ref_type")} ${p.optString("ref")}", t)
            "ReleaseEvent" -> {
                val rel = p.optJSONObject("release")
                GhActivity(id, GhKind.RELEASES, repo, "Release publicada em $repo", rel?.optString("name")?.ifBlank { rel.optString("tag_name") } ?: "", t)
            }
            "IssuesEvent" -> GhActivity(id, GhKind.ISSUES, repo, "Issue ${acao(p.optString("action"))} em $repo", p.optJSONObject("issue")?.optString("title") ?: "", t)
            "IssueCommentEvent" -> GhActivity(id, GhKind.ISSUES, repo, "Comentário em $repo", p.optJSONObject("issue")?.optString("title") ?: "", t)
            "PullRequestEvent" -> GhActivity(id, GhKind.ISSUES, repo, "Pull request ${acao(p.optString("action"))} em $repo", p.optJSONObject("pull_request")?.optString("title") ?: "", t)
            "PublicEvent" -> GhActivity(id, GhKind.SECURITY, repo, "⚠️ $repo ficou PÚBLICO", "Qualquer pessoa pode ver o código agora. Se não foi você, mude para privado.", t, important = true)
            "MemberEvent" -> GhActivity(id, GhKind.SECURITY, repo, "⚠️ Colaborador ${acao(p.optString("action"))} em $repo", p.optJSONObject("member")?.optString("login") ?: "", t, important = true)
            "ForkEvent" -> GhActivity(id, GhKind.STARS, repo, "Fork de $repo", p.optJSONObject("forkee")?.optString("full_name") ?: "", t)
            else -> null
        }
    }

    private fun acao(a: String) = when (a) {
        "opened" -> "aberta"
        "closed" -> "fechada"
        "reopened" -> "reaberta"
        "added" -> "adicionado"
        "removed" -> "removido"
        "merged" -> "unida"
        else -> a
    }

    /** Seus repositórios, os mais recentes primeiro (com token inclui os privados). */
    fun repos(): List<GhRepo> {
        val path = if (token != null) "/user/repos?per_page=50&sort=pushed&affiliation=owner" else "/users/$user/repos?per_page=50&sort=pushed"
        val arr = JSONArray(get(path).text)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            GhRepo(o.getString("full_name"), o.getString("name"), o.optBoolean("private"), o.optInt("stargazers_count"), o.optInt("forks_count"), time(o.optString("pushed_at")))
        }
    }

    /** Última execução do GitHub Actions de um repositório (null se não usa Actions). */
    fun lastRun(fullName: String): GhRun? {
        val o = JSONObject(get("/repos/$fullName/actions/runs?per_page=1").text)
        val arr = o.optJSONArray("workflow_runs") ?: return null
        if (arr.length() == 0) return null
        val r = arr.getJSONObject(0)
        return GhRun(
            fullName.substringAfter('/'), r.getLong("id"), r.optString("name"), r.optString("status"),
            r.optString("conclusion").takeIf { it.isNotBlank() && it != "null" }, r.optString("head_branch"),
            time(r.optString("updated_at")), r.optString("html_url"),
        )
    }

    private fun repoFrom(o: JSONObject) = GhRepo(
        o.getString("full_name"), o.getString("name"), o.optBoolean("private"),
        o.optInt("stargazers_count"), o.optInt("forks_count"), time(o.optString("pushed_at")),
    )

    /** Tudo sobre um repositório: dados, últimos commits, release e build. */
    fun repoDetail(fullName: String): GhRepoDetail {
        val o = JSONObject(get("/repos/$fullName").text)
        val commits = try {
            val arr = JSONArray(get("/repos/$fullName/commits?per_page=3").text)
            (0 until arr.length()).map { i ->
                val c = arr.getJSONObject(i).getJSONObject("commit")
                GhCommit(c.optString("message").lineSequence().first(), c.optJSONObject("author")?.optString("name") ?: "", time(c.optJSONObject("author")?.optString("date")))
            }
        } catch (e: GitHubException) { emptyList() }
        val release = try { JSONObject(get("/repos/$fullName/releases/latest").text).let { it.optString("name").ifBlank { it.optString("tag_name") } } } catch (e: GitHubException) { null }
        val run = try { lastRun(fullName) } catch (e: GitHubException) { null }
        return GhRepoDetail(
            repoFrom(o), o.optString("description").takeIf { it != "null" } ?: "", o.optString("language").takeIf { it != "null" } ?: "—",
            o.optString("default_branch"), o.optInt("open_issues_count"), o.optInt("subscribers_count"), o.optInt("size"),
            time(o.optString("created_at")), commits, release, run, o.optString("html_url"),
        )
    }

    /** Busca repositórios públicos no GitHub inteiro. */
    fun search(query: String): List<Pair<GhRepo, String>> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val arr = JSONObject(get("/search/repositories?q=$q&per_page=5").text).optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).map { i -> arr.getJSONObject(i).let { repoFrom(it) to (it.optString("description").takeIf { d -> d != "null" } ?: "") } }
    }

    /** Visitas e clones dos últimos 14 dias (precisa de token com Administration: leitura). */
    fun traffic(fullName: String): GhTraffic {
        val v = JSONObject(get("/repos/$fullName/traffic/views").text)
        val c = JSONObject(get("/repos/$fullName/traffic/clones").text)
        val days = v.optJSONArray("views") ?: JSONArray()
        val daily = (0 until days.length()).map { days.getJSONObject(it).optInt("uniques") }
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        val todayU = (0 until days.length()).map { days.getJSONObject(it) }.firstOrNull { it.optString("timestamp").startsWith(today) }?.optInt("uniques") ?: 0
        val refs = try {
            val arr = JSONArray(get("/repos/$fullName/traffic/popular/referrers").text)
            (0 until arr.length()).map { arr.getJSONObject(it).let { r -> r.optString("referrer") to r.optInt("uniques") } }
        } catch (e: GitHubException) { emptyList() }
        val cl = c.optJSONArray("clones") ?: JSONArray()
        val cloneDays = (0 until cl.length()).map { cl.getJSONObject(it).let { d -> d.optString("timestamp").take(10) to d.optInt("count") } }
        return GhTraffic(fullName.substringAfter('/'), v.optInt("count"), v.optInt("uniques"), c.optInt("count"), c.optInt("uniques"), todayU, daily, refs, cloneDays)
    }

    /**
     * Tudo que a aba GitHub mostra de um repositório. Visitas e downloads precisam de token com
     * Administration (leitura); sem isso vem trafficOk = false e o resto continua.
     * Sem internet ou com o portão fechado, o erro sobe (a tela mostra a última leitura guardada).
     */
    fun panel(fullName: String): GhPanelData {
        val o = JSONObject(get("/repos/$fullName").text)
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        fun objs(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) }

        var trafficOk = true
        var views = 0
        var people = 0
        var days = emptyList<GhDay>()
        var refs = emptyList<GhRef>()
        var pages = emptyList<GhPage>()
        var clones = 0
        var counts = emptyList<Pair<String, Int>>()
        try {
            val v = JSONObject(get("/repos/$fullName/traffic/views").text)
            val c = JSONObject(get("/repos/$fullName/traffic/clones").text)
            views = v.optInt("count")
            people = v.optInt("uniques")
            days = objs(v.optJSONArray("views")).map { GhDay(it.optString("timestamp").take(10), it.optInt("count"), it.optInt("uniques")) }
            clones = c.optInt("count")
            counts = objs(c.optJSONArray("clones")).map { it.optString("timestamp").take(10) to it.optInt("count") }
            refs = try {
                objs(JSONArray(get("/repos/$fullName/traffic/popular/referrers").text)).map { GhRef(it.optString("referrer"), it.optInt("count"), it.optInt("uniques")) }.take(5)
            } catch (e: GitHubException) { emptyList() }
            pages = try {
                GhPanelLogic.pages(fullName, objs(JSONArray(get("/repos/$fullName/traffic/popular/paths").text)).map { it.optString("path") to it.optInt("count") })
            } catch (e: GitHubException) { emptyList() }
        } catch (e: GitHubException) {
            if (e.code != 403 && e.code != 404) throw e
            trafficOk = false
        }

        // downloads dos últimos dias ao lado dos seus builds; hoje entra mesmo sem número (o GitHub atrasa)
        val recent = counts.filter { it.second > 0 }.takeLast(4)
        val cloneDays = (recent + (if (trafficOk && recent.none { it.first == today }) listOf(today to 0) else emptyList()))
            .map { (day, n) -> cloneDay(fullName, day, n, n) }
            .filter { it.clones > 0 || (it.builds ?: 0) > 0 }

        val commits = try {
            objs(JSONArray(get("/repos/$fullName/commits?per_page=8").text)).map { item ->
                val c = item.getJSONObject("commit")
                val login = item.optJSONObject("author")?.optString("login").orEmpty().ifBlank { c.optJSONObject("author")?.optString("name").orEmpty() }
                GhCommitLine(c.optString("message").lineSequence().first().take(90), login, time(c.optJSONObject("author")?.optString("date")))
            }
        } catch (e: GitHubException) { emptyList() }
        val forced = try {
            objs(JSONArray(get("/repos/$fullName/activity?activity_type=force_push&per_page=5").text))
                .map { GhPush(it.optJSONObject("actor")?.optString("login").orEmpty().ifBlank { "alguém" }, time(it.optString("timestamp"))) }
        } catch (e: GitHubException) { emptyList() }
        val forks = o.optInt("forks_count")
        val forkList = if (forks == 0) emptyList() else try {
            objs(JSONArray(get("/repos/$fullName/forks?sort=newest&per_page=10").text))
                .map { GhFork(it.optJSONObject("owner")?.optString("login").orEmpty(), time(it.optString("created_at"))) }
        } catch (e: GitHubException) { emptyList() }

        return GhPanelData(
            repo = fullName.substringAfter('/'), fullName = fullName, isPrivate = o.optBoolean("private"),
            owner = o.optJSONObject("owner")?.optString("login").orEmpty().ifBlank { fullName.substringBefore('/') },
            trafficOk = trafficOk, views = views, people = people, days = days, refs = refs, pages = pages,
            clones = clones, cloneDays = cloneDays, commits = commits, forced = forced,
            cloneCounts = counts,
            buildsWhy = if (cloneDays.any { it.builds == null }) buildsProblem(fullName) else null,
            forks = forks, forkList = forkList, stars = o.optInt("stargazers_count"), watchers = o.optInt("subscribers_count"),
            time = System.currentTimeMillis(),
        )
    }

    /** Por que os builds não puderam ser lidos (para a tela dizer o motivo em vez de só "não consegui"). */
    fun buildsProblem(fullName: String): String? = try {
        get("/repos/$fullName/actions/runs?per_page=1")
        null
    } catch (e: GitHubException) {
        when (e.code) {
            403, 404 -> "o token não tem a permissão Actions (leitura)"
            0 -> e.message ?: "o portão de internet barrou"
            else -> "o GitHub respondeu erro ${e.code}"
        }
    } catch (e: Exception) {
        "sem conexão"
    }

    /**
     * Contador de downloads de cada arquivo das releases mais recentes (ex.: Helio.apk).
     * É o único número "por arquivo" que o GitHub entrega. Lista vazia = sem release ou sem permissão.
     */
    fun assets(fullName: String): List<GhAssetCount> = try {
        val rel = JSONArray(get("/repos/$fullName/releases?per_page=3").text)
        (0 until rel.length()).flatMap { i ->
            val r = rel.getJSONObject(i)
            val a = r.optJSONArray("assets") ?: JSONArray()
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                // release mais nova: só o nome do arquivo; as anteriores levam a etiqueta na frente
                GhAssetCount((if (i == 0) "" else r.optString("tag_name") + " / ") + it.optString("name"), it.optLong("id"), it.optInt("download_count"))
            }
        }
    } catch (e: GitHubException) { emptyList() }

    /** Quantos builds automáticos (Actions) começaram nesse dia (UTC, "2026-11-19"). */
    fun runsOn(fullName: String, day: String): Int =
        JSONObject(get("/repos/$fullName/actions/runs?created=$day&per_page=1").text).optInt("total_count")

    /** Teve alteração enviada nesse dia (UTC)? */
    fun commitsOn(fullName: String, day: String): Boolean =
        JSONArray(get("/repos/$fullName/commits?since=${day}T00:00:00Z&until=${day}T23:59:59Z&per_page=1").text).length() > 0

    /** Downloads de um dia + o que você fez no repositório nesse dia (para separar alarme falso). */
    fun cloneDay(fullName: String, day: String, clones: Int, added: Int): CloneDay = CloneDay(
        day, clones, added,
        builds = try { runsOn(fullName, day) } catch (e: Exception) { null },
        commits = try { commitsOn(fullName, day) } catch (e: Exception) { false },
    )

    /** Nomes dos segredos do Actions (o valor nunca aparece) e quando mudaram. */
    fun secrets(fullName: String): List<GhSecret> {
        val out = ArrayList<GhSecret>()
        fun read(path: String, scope: String) {
            val arr = JSONObject(get(path).text).optJSONArray("secrets") ?: return
            for (i in 0 until arr.length()) arr.getJSONObject(i).let { out += GhSecret(it.getString("name"), time(it.optString("updated_at")), scope) }
        }
        read("/repos/$fullName/actions/secrets?per_page=50", "repositório")
        try {
            val envs = JSONObject(get("/repos/$fullName/environments").text).optJSONArray("environments") ?: JSONArray()
            for (i in 0 until envs.length()) {
                val env = envs.getJSONObject(i).getString("name")
                read("/repos/$fullName/environments/${java.net.URLEncoder.encode(env, "UTF-8")}/secrets?per_page=50", "environment $env")
            }
        } catch (e: GitHubException) { }
        return out
    }

    /** Quantos alertas de segurança abertos (dependências e segredos vazados). null = sem permissão/desligado. */
    fun openAlerts(fullName: String, kind: String): Int? = try {
        JSONArray(get("/repos/$fullName/$kind/alerts?state=open&per_page=100").text).length()
    } catch (e: GitHubException) { null }

    /**
     * Alertas de segurança abertos com detalhes.
     * kind: "dependabot" (biblioteca com falha), "secret-scanning" (senha/chave no código)
     * ou "code-scanning" (CodeQL: falha no seu código). null = desligado ou sem permissão.
     * O valor do segredo vazado nunca é lido nem guardado.
     */
    fun securityAlerts(fullName: String, kind: String): List<GhAlert>? = try {
        val arr = JSONArray(get("/repos/$fullName/$kind/alerts?state=open&per_page=100").text)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val n = o.optInt("number")
            val url = o.optString("html_url").ifBlank { "https://github.com/$fullName/security" }
            val created = runCatching { java.time.Instant.parse(o.optString("created_at")).toEpochMilli() }.getOrDefault(0L)
            when (kind) {
                "dependabot" -> {
                    val v = o.optJSONObject("security_vulnerability")
                    val adv = o.optJSONObject("security_advisory")
                    GhAlert(
                        kind, n, v?.optString("severity").orEmpty().ifBlank { adv?.optString("severity").orEmpty() },
                        v?.optJSONObject("package")?.optString("name").orEmpty(),
                        adv?.optString("summary").orEmpty(),
                        v?.optJSONObject("first_patched_version")?.optString("identifier")?.ifBlank { null },
                        o.optJSONObject("dependency")?.optString("manifest_path")?.ifBlank { null },
                        url, created,
                    )
                }
                "secret-scanning" -> GhAlert(
                    kind, n, "critical",
                    o.optString("secret_type_display_name").ifBlank { o.optString("secret_type") },
                    "Senha ou chave exposta no código", null, null, url, created,
                )
                else -> {
                    val rule = o.optJSONObject("rule")
                    val loc = o.optJSONObject("most_recent_instance")?.optJSONObject("location")
                    val sev = rule?.optString("security_severity_level").orEmpty().ifBlank { rule?.optString("severity").orEmpty() }
                    GhAlert(
                        kind, n, sev,
                        rule?.optString("description").orEmpty().ifBlank { rule?.optString("id").orEmpty() },
                        rule?.optString("name").orEmpty(), null,
                        loc?.let { l -> l.optString("path") + (l.optInt("start_line", 0).takeIf { it > 0 }?.let { ":$it" } ?: "") },
                        url, created,
                    )
                }
            }
        }
    } catch (e: GitHubException) { null }

    /** Últimas pessoas que deram estrela. */
    fun stargazers(fullName: String): List<String> = try {
        val arr = JSONArray(get("/repos/$fullName/stargazers?per_page=100").text)
        (0 until arr.length()).map { arr.getJSONObject(it).optString("login") }.takeLast(5).reversed()
    } catch (e: GitHubException) { emptyList() }

    /** Página mais vista nos últimos 14 dias (ex.: README, um arquivo). */
    fun popularPath(fullName: String): String? = try {
        val arr = JSONArray(get("/repos/$fullName/traffic/popular/paths").text)
        if (arr.length() == 0) null else arr.getJSONObject(0).let { p ->
            val path = p.optString("path").substringAfter("/$fullName", p.optString("path")).ifBlank { "/" }
            if (path == "/") "página inicial" else path.removePrefix("/")
        }
    } catch (e: GitHubException) { null }
}

/** Um alerta de segurança do GitHub (sem nunca guardar o segredo em si). */
data class GhAlert(
    val kind: String,
    val number: Int,
    /** critical, high, medium, low (ou error/warning/note no CodeQL). */
    val severity: String,
    /** Biblioteca (Dependabot), tipo de segredo (Secret scanning) ou regra (CodeQL). */
    val subject: String,
    val summary: String,
    /** Versão que corrige (Dependabot). */
    val fixedIn: String?,
    /** Arquivo (e linha) onde está. */
    val where: String?,
    val url: String,
    val created: Long,
) {
    val key get() = "$kind#$number"
    val severityPt get() = when (severity.lowercase()) {
        "critical" -> "crítica"
        "high", "error" -> "alta"
        "medium", "moderate", "warning" -> "média"
        "low", "note" -> "baixa"
        else -> severity.ifBlank { "—" }
    }
    val serious get() = severity.lowercase() in setOf("critical", "high", "error")
}
