package com.coffeelabs.monitor.github

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.MainActivity
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.data.HistoryDb
import com.coffeelabs.monitor.data.Perms
import com.coffeelabs.monitor.data.Severity
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Nível do aviso de visita: o pop-up muda de cor e de conselho. */
enum class VisitLevel { NORMAL, SPIKE, CLONE, SECURITY }

/** Visitas novas num repositório desde a última conferida. */
data class VisitEvent(
    val id: String,
    val repo: String,
    val fullName: String,
    val newViews: Int,
    val newPeople: Int,
    val newClones: Int,
    val origin: String?,
    val page: String?,
    val level: VisitLevel,
    val title: String,
    val advice: String,
    val time: Long,
    val isPublic: Boolean,
    /** Link e nome do botão principal (alertas de segurança abrem o próprio alerta). */
    val link: String? = null,
    val button: String? = null,
) {
    val settingsUrl get() = "https://github.com/$fullName/settings"
    /** Só abre links do próprio GitHub (nunca outro site). */
    val mainUrl get() = link?.takeIf { it.startsWith("https://github.com/") } ?: settingsUrl
    val mainLabel get() = button ?: if (isPublic) "Deixar privado" else "Ver acessos"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("repo", repo).put("full", fullName).put("v", newViews).put("p", newPeople).put("c", newClones)
        .put("o", origin ?: "").put("pg", page ?: "").put("lv", level.name).put("t", title).put("a", advice).put("ts", time).put("pub", isPublic)
        .put("ln", link ?: "").put("bt", button ?: "")

    companion object {
        fun from(o: JSONObject) = VisitEvent(
            o.getString("id"), o.getString("repo"), o.getString("full"), o.getInt("v"), o.getInt("p"), o.getInt("c"),
            o.optString("o").ifBlank { null }, o.optString("pg").ifBlank { null }, VisitLevel.valueOf(o.getString("lv")),
            o.getString("t"), o.getString("a"), o.getLong("ts"), o.optBoolean("pub", true),
            o.optString("ln").ifBlank { null }, o.optString("bt").ifBlank { null },
        )
    }
}

/**
 * Guarda de visitas: confere o "tráfego" dos seus repositórios a cada ~15 min
 * e avisa cada visita nova com um pop-up que explica o que significa.
 * O GitHub informa quantas pessoas viram, de onde vieram e que página abriram,
 * mas nunca o nome de quem visitou. Os números chegam com algum atraso.
 * Download do código só vira alerta quando não bate com os seus próprios builds (ver [CloneJudge]).
 */
object VisitGuard {
    private const val WORK = "github-visits"
    private const val PREFS = "github_visits"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", true)
    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        if (on) schedule(ctx) else WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }
    fun mutedUntil(ctx: Context) = prefs(ctx).getLong("mute", 0L)
    fun muteFor(ctx: Context, ms: Long) = prefs(ctx).edit().putLong("mute", System.currentTimeMillis() + ms).apply()
    fun unmute(ctx: Context) = prefs(ctx).edit().remove("mute").apply()

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<VisitWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Pop-ups que ainda não apareceram dentro do app. */
    fun pending(ctx: Context): List<VisitEvent> = readList(ctx, "pending")
    fun history(ctx: Context): List<VisitEvent> = readList(ctx, "history")
    fun markShown(ctx: Context, id: String) = writeList(ctx, "pending", pending(ctx).filter { it.id != id })

    private fun readList(ctx: Context, key: String): List<VisitEvent> = try {
        val arr = JSONArray(prefs(ctx).getString(key, "[]"))
        (0 until arr.length()).map { VisitEvent.from(arr.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun writeList(ctx: Context, key: String, list: List<VisitEvent>) {
        val arr = JSONArray()
        list.takeLast(40).forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString(key, arr.toString()).apply()
    }

    /** Uma conferida. Devolve as visitas novas encontradas. */
    fun check(ctx: Context, notify: Boolean = true): List<VisitEvent> {
        val store = GitHubStore(ctx)
        if (!store.hasToken || store.user == null || !enabled(ctx)) return emptyList()
        val gh = GitHubWatcher.client(store) ?: return emptyList()
        val p = prefs(ctx)
        val first = !p.getBoolean("primed", false)
        val out = ArrayList<VisitEvent>()
        val quiet = ArrayList<VisitEvent>()
        val repos = try { gh.repos() } catch (e: Exception) { return emptyList() }
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        for (r in repos.take(10)) {
            val t = try { gh.traffic(r.fullName) } catch (e: Exception) { continue }
            // totais de 14 dias: qualquer aumento = visita nova (o GitHub não dá visita por visita)
            val key = r.fullName
            val oldViews = p.getInt("v_$key", -1)
            val oldPeople = p.getInt("u_$key", -1)
            val oldClones = p.getInt("c_$key", -1)
            val oldRefs = p.getString("r_$key", "") ?: ""
            val oldDays = CloneJudge.parse(p.getString("cd_$key", null))
            p.edit().putInt("v_$key", t.views).putInt("u_$key", t.uniques).putInt("c_$key", t.clones)
                .putString("r_$key", t.referrers.joinToString(";") { "${it.first}=${it.second}" })
                .putString("cd_$key", CloneJudge.format(t.cloneDays)).apply()
            if (first || oldViews < 0) continue
            val dv = t.views - oldViews
            val dp = (t.uniques - oldPeople).coerceAtLeast(0)
            // downloads: confere dia a dia (o total de 14 dias sobe e desce sozinho quando um dia antigo sai da conta)
            val grown = if (oldDays != null || t.clones > oldClones) CloneJudge.grown(t.cloneDays, oldDays, today) else emptyList()
            val dc = if (oldDays != null) grown.sumOf { it.second } else (t.clones - oldClones).coerceAtLeast(0)
            if (dv <= 0 && dc <= 0) continue
            // de quem foram: compara com os SEUS builds e alterações do mesmo dia (alarme falso mais comum)
            val days = if (dc > 0) grown.takeLast(4).map { (day, added) -> gh.cloneDay(r.fullName, day, t.cloneDays.firstOrNull { it.first == day }?.second ?: added, added) } else emptyList()
            val strange = days.filterNot { CloneJudge.explained(it) }
            val cloneAlert = dc > 0 && (days.isEmpty() || strange.isNotEmpty())
            if (dc > 0 && !cloneAlert && dv <= 0) {
                // só os seus próprios builds: fica no histórico, sem pop-up e sem notificação
                quiet += VisitEvent("$key:$today:${t.views}:${t.clones}", r.name, r.fullName, 0, 0, dc, null, null, VisitLevel.NORMAL,
                    "📥 Downloads de ${r.name}: eram os seus builds", CloneJudge.quiet(days), System.currentTimeMillis(), !r.private)
                continue
            }
            // de onde veio: a origem que mais cresceu
            val before = oldRefs.split(";").filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=').toIntOrNull().orZero() }
            val origin = t.referrers.maxByOrNull { it.second - (before[it.first] ?: 0) }?.takeIf { it.second > (before[it.first] ?: 0) }?.first
            val page = runCatching { gh.popularPath(r.fullName) }.getOrNull()
            val avg = t.daily.dropLast(1).let { if (it.isEmpty()) 0.0 else it.average() }
            val level = when {
                cloneAlert -> VisitLevel.CLONE
                t.todayUniques >= 3 && t.todayUniques > avg * 3 -> VisitLevel.SPIKE
                else -> VisitLevel.NORMAL
            }
            val who = when {
                dp > 1 -> "$dp pessoas novas"
                dp == 1 -> "1 pessoa nova"
                else -> "alguém que já tinha visitado"
            }
            val title = when (level) {
                VisitLevel.CLONE -> "📥 Alguém baixou o código de ${r.name}"
                VisitLevel.SPIKE -> "🚨 Pico de visitas em ${r.name}"
                else -> "👀 ${if (dv == 1) "1 visualização" else "$dv visualizações"} em ${r.name}"
            }
            val advice = if (level == VisitLevel.CLONE && strange.isNotEmpty()) CloneJudge.alert(strange, r.private) else buildString {
                when (level) {
                    VisitLevel.CLONE -> append("Clonar é copiar o repositório inteiro. ")
                    VisitLevel.SPIKE -> append("Hoje já foram ${t.todayUniques} pessoas, bem acima do normal (${"%.1f".format(avg)}/dia). ")
                    else -> append("De $who. ")
                }
                origin?.let { append("Vieram de $it. ") }
                page?.let { append("Página mais vista: $it. ") }
                if (!r.private) append(
                    when (level) {
                        VisitLevel.NORMAL -> "É público, então visitas são normais. Se não quer ninguém olhando, deixe privado."
                        else -> "Se não esperava isso, deixe o repositório privado e confira os segredos."
                    }
                ) else append("É privado: só quem você convidou consegue ver. Se não reconhece, revise os colaboradores.")
            }
            val ev = VisitEvent("$key:$today:${t.views}:${t.clones}", r.name, r.fullName, dv.coerceAtLeast(0), dp, if (cloneAlert) (strange.sumOf { it.added }.takeIf { it > 0 } ?: dc) else 0, origin, page, level, title, advice.trim(), System.currentTimeMillis(), !r.private)
            out += ev
        }
        p.edit().putBoolean("primed", true).apply()
        if (quiet.isNotEmpty()) {
            writeList(ctx, "history", history(ctx) + quiet)
            val db = HistoryDb.get(ctx)
            quiet.forEach { db.addEvent(it.time, Severity.INFO, "gh", it.title, it.advice) }
        }
        if (out.isNotEmpty()) {
            writeList(ctx, "pending", pending(ctx) + out)
            writeList(ctx, "history", history(ctx) + out)
            val db = HistoryDb.get(ctx)
            out.forEach { db.addEvent(it.time, if (it.level == VisitLevel.NORMAL) Severity.INFO else Severity.MEDIUM, "gh", it.title, it.advice) }
            if (notify && System.currentTimeMillis() > mutedUntil(ctx)) out.forEach { post(ctx, it) }
        }
        return out
    }

    private fun Int?.orZero() = this ?: 0

    /** Põe avisos de fora (ex.: alertas de segurança) na mesma fila do pop-up. Esses não são silenciados. */
    fun enqueue(ctx: Context, events: List<VisitEvent>, notify: Boolean) {
        if (events.isEmpty()) return
        writeList(ctx, "pending", pending(ctx) + events)
        writeList(ctx, "history", history(ctx) + events)
        val db = HistoryDb.get(ctx)
        events.forEach { db.addEvent(it.time, Severity.HIGH, "gh", it.title, it.advice) }
        // 1.56.0: cada aviso do GitHub também fica no cartão "Notificações do Hélio"
        events.forEach { com.coffeelabs.monitor.guard.HelioNotices.add(ctx, "gh:" + it.id, it.title, it.advice, if (it.level == VisitLevel.NORMAL) 0 else 2) }
        if (notify) events.forEach { post(ctx, it) }
    }

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, e: VisitEvent) {
        if (!Perms.hasNotifications(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, e.id.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_VISIT, e.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lock = PendingIntent.getActivity(
            ctx, e.id.hashCode() + 1,
            com.coffeelabs.monitor.guard.LinkOut.out(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(e.mainUrl))),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val mute = PendingIntent.getBroadcast(
            ctx, 77,
            Intent(ctx, VisitActionReceiver::class.java).setAction(ACTION_MUTE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, MonitorApp.CHANNEL_GITHUB)
            .setSmallIcon(R.drawable.ic_stat_monitor)
            .setContentTitle(e.title)
            .setContentText(e.advice)
            .apply {
                com.coffeelabs.monitor.guard.HelioPopup.style(
                    ctx, this, e.title, e.advice,
                    if (e.level == VisitLevel.NORMAL) com.coffeelabs.monitor.guard.HelioPopup.Tone.INFO else com.coffeelabs.monitor.guard.HelioPopup.Tone.BAD,
                )
            }
            // Tela bloqueada: só "Hélio · GitHub", sem nome de repositório nem detalhes
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(ctx, MonitorApp.CHANNEL_GITHUB)
                    .setSmallIcon(R.drawable.ic_stat_monitor)
                    .setContentTitle("Hélio · GitHub")
                    .setContentText("Novo aviso. Desbloqueie para ver.")
                    .build(),
            )
            .setPriority(if (e.level == VisitLevel.NORMAL) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .addAction(0, e.mainLabel, lock)
            .apply { if (e.level != VisitLevel.SECURITY) addAction(0, "Silenciar 24 h", mute) }
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(e.id.hashCode(), n)
        } catch (ex: SecurityException) {
        }
    }

    const val EXTRA_VISIT = "helio_visit"
    const val ACTION_MUTE = "com.coffeelabs.monitor.VISITS_MUTE"
}

/** Botão "Silenciar 24 h" da notificação. */
class VisitActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == VisitGuard.ACTION_MUTE) {
            VisitGuard.muteFor(context, 24 * 3600_000L)
            NotificationManagerCompat.from(context).cancelAll()
        }
    }
}

class VisitWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        VisitGuard.check(applicationContext)
        return Result.success()
    }
}
