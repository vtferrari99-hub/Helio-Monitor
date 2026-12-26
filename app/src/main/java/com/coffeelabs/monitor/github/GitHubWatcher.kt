package com.coffeelabs.monitor.github

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.work.Alerts
import java.util.concurrent.TimeUnit

/**
 * Confere o GitHub (a cada ~15 min, com internet) e avisa o que mudou:
 * commits, builds, releases, issues, estrelas, repositórios novos e
 * mudanças de segurança (repositório ficou público, colaborador novo).
 * Na primeira vez só anota como está, para não avisar coisas antigas.
 */
object GitHubWatcher {
    private const val WORK = "github-watch"

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<GitHubWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork(WORK)

    fun client(store: GitHubStore): GitHubClient? = store.user?.let { GitHubClient(it, store.token()) }

    /** Faz uma checagem. Devolve o que é novo desde a última. */
    fun check(ctx: Context, notify: Boolean = true): List<GhActivity> {
        val store = GitHubStore(ctx)
        val gh = client(store) ?: return emptyList()
        val alerts = Alerts(ctx)
        val primed = store.primed
        val fresh = ArrayList<GhActivity>()
        fun tell(a: GhActivity, sev: Severity) {
            fresh += a
            if (primed && notify && store.isOn(a.kind)) {
                alerts.raise("gh:${a.id}", sev, a.title, a.detail.ifBlank { "GitHub · ${a.repo}" }, cooldownMs = 0, channel = MonitorApp.CHANNEL_GITHUB)
            }
        }
        try {
            // 1. atividades (commits, releases, issues, segurança...)
            gh.events(store.eventsEtag)?.let { (list, etag) ->
                val last = store.lastEventId
                list.filter { it.first > last }.sortedBy { it.first }.forEach { (_, a) ->
                    tell(a, if (a.important) Severity.HIGH else Severity.INFO)
                }
                list.maxOfOrNull { it.first }?.let { if (it > last) store.lastEventId = it }
                store.eventsEtag = etag
            }
            // 2. repositórios: estrelas, forks e visibilidade
            val repos = gh.repos()
            store.repoNames = repos.map { it.name }.toSet()
            for (r in repos) {
                val s0 = store.stars(r.fullName)
                if (s0 >= 0 && r.stars > s0) tell(GhActivity("star:${r.fullName}:${r.stars}", GhKind.STARS, r.name, "⭐ ${r.name} ganhou estrela", "Agora tem ${r.stars}.", System.currentTimeMillis()), Severity.INFO)
                store.setStars(r.fullName, r.stars)
                val f0 = store.forks(r.fullName)
                if (f0 >= 0 && r.forks > f0) tell(GhActivity("fork:${r.fullName}:${r.forks}", GhKind.STARS, r.name, "Fork novo de ${r.name}", "Agora tem ${r.forks} fork(s).", System.currentTimeMillis()), Severity.INFO)
                store.setForks(r.fullName, r.forks)
                val wasPriv = store.wasPrivate(r.fullName)
                if (wasPriv == true && !r.private) {
                    tell(GhActivity("public:${r.fullName}", GhKind.SECURITY, r.name, "⚠️ ${r.name} ficou PÚBLICO", "Qualquer pessoa pode ver o código agora. Se não foi você, mude para privado.", System.currentTimeMillis(), true), Severity.HIGH)
                }
                store.setPrivate(r.fullName, r.private)
            }
            // 3. builds (GitHub Actions) dos repositórios mexidos nos últimos 14 dias
            val recent = repos.filter { System.currentTimeMillis() - it.pushedAt < 14L * 24 * 3600_000 }.take(5)
            for (r in recent) {
                val run = try { gh.lastRun(r.fullName) } catch (e: GitHubException) { null } ?: continue
                if (run.status != "completed") continue
                val prevId = store.lastRun(r.fullName)
                val prevConcl = store.lastConclusion(r.fullName)
                if (run.id != prevId) {
                    when {
                        run.conclusion == "failure" -> tell(GhActivity("run:${run.id}", GhKind.BUILDS, r.name, "❌ Build falhou em ${r.name}", "${run.name} (${run.branch}). Peça ao Hélio \"status dos builds\".", run.time, true), Severity.MEDIUM)
                        run.conclusion == "success" && prevConcl == "failure" -> tell(GhActivity("run:${run.id}", GhKind.BUILDS, r.name, "✅ ${r.name} voltou a compilar", "${run.name} (${run.branch}) passou.", run.time), Severity.INFO)
                        run.conclusion == "success" -> tell(GhActivity("run:${run.id}", GhKind.BUILDS, r.name, "✅ Build ok em ${r.name}", "${run.name} (${run.branch}).", run.time), Severity.INFO)
                    }
                    store.setLastRun(r.fullName, run.id)
                    store.setLastConclusion(r.fullName, run.conclusion)
                }
            }
            // 4. a cada ~6 h, com token: visitas, segredos e alertas de segurança do GitHub
            if (store.hasToken && System.currentTimeMillis() - store.lastDeepCheck > 6 * 3600_000L) {
                deepCheck(gh, store, repos.filter { System.currentTimeMillis() - it.pushedAt < 60L * 24 * 3600_000 }.take(6), ::tell)
                store.lastDeepCheck = System.currentTimeMillis()
            }
            // 5. a cada ~1 h, com token: alertas de segurança (Dependabot, Secret scanning, CodeQL) com pop-up
            if (store.hasToken) runCatching { SecurityWatch.check(ctx, gh, repos, notify) }
            store.primed = true
            store.lastError = null
        } catch (e: GitHubException) {
            store.lastError = e.message
        } catch (e: Exception) {
            store.lastError = "Sem conexão com o GitHub agora."
        }
        store.lastCheck = System.currentTimeMillis()
        return fresh
    }
}

private fun deepCheck(gh: GitHubClient, store: GitHubStore, repos: List<GhRepo>, tell: (GhActivity, Severity) -> Unit) {
    val now = System.currentTimeMillis()
    for (r in repos) {
        // visitas: ficam com a VisitGuard (avisa cada visita nova)
        // segredos do Actions: novo, trocado ou apagado
        runCatching { gh.secrets(r.fullName) }.getOrNull()?.let { list ->
            val cur = list.sortedBy { it.name }.joinToString(";") { "${it.scope}|${it.name}=${it.updated}" }
            val old = store.seen("secrets_${r.fullName}")
            if (old != null && old != cur) {
                val before = old.split(";").filter { it.isNotBlank() }.toSet()
                val after = cur.split(";").filter { it.isNotBlank() }.toSet()
                val changed = (after - before).map { it.substringAfter('|').substringBefore('=') } + (before - after).map { it.substringAfter('|').substringBefore('=') }
                tell(GhActivity("secrets:${r.fullName}:${cur.hashCode()}", GhKind.SECURITY, r.name, "🔐 Segredo mudou em ${r.name}", "Mudou: ${changed.distinct().joinToString()}. Se não foi você, troque a senha do GitHub e os segredos.", now, true), Severity.HIGH)
            }
            store.setSeen("secrets_${r.fullName}", cur)
        }
        // alertas de segurança: ficam com a SecurityWatch (detalhes + pop-up)
    }
}

class GitHubWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (GitHubStore(applicationContext).user == null) return Result.success()
        GitHubWatcher.check(applicationContext)
        return Result.success()
    }
}
