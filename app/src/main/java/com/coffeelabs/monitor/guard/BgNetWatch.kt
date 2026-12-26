package com.coffeelabs.monitor.guard

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.os.Process
import com.coffeelabs.monitor.data.BgNetLogic
import com.coffeelabs.monitor.data.Perms
import java.util.Calendar

/**
 * Vigia de internet em segundo plano: a cada rodada do monitor (~15 min) lê, nos contadores do próprio Android,
 * quanto cada app gastou com o app FORA da tela (Wi-Fi + dados móveis) e avisa no chat Firewall e na barra
 * quando passa do limite ou do normal dele. Nada passa pelo firewall e nada sai do celular.
 * Limite: o Android junta essas contas em blocos, então o aviso pode chegar com 1 a 2 h de atraso.
 */
object BgNetWatch {

    private const val PREFIX = "bgnet:"
    private const val ALERT_VALID_MS = 24 * 3600_000L

    internal fun prefs(ctx: Context) = ctx.getSharedPreferences("bgnet", Context.MODE_PRIVATE)

    fun ignored(ctx: Context): Set<String> = prefs(ctx).getStringSet("ignored", emptySet()).orEmpty()

    fun setIgnored(ctx: Context, pkg: String, on: Boolean) {
        val s = ignored(ctx)
        prefs(ctx).edit().putStringSet("ignored", if (on) s + pkg else s - pkg).apply()
    }

    /** Bytes fora da tela (estado "padrão" = segundo plano) por UID no intervalo, Wi-Fi + dados móveis. */
    @Suppress("DEPRECATION")
    internal fun background(ctx: Context, start: Long, end: Long): Map<Int, Long> {
        val nsm = ctx.getSystemService(NetworkStatsManager::class.java) ?: return emptyMap()
        val out = HashMap<Int, Long>()
        for (type in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            runCatching {
                val stats = nsm.querySummary(type, null, start, end)
                val b = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    if (b.state == NetworkStats.Bucket.STATE_DEFAULT) out[b.uid] = (out[b.uid] ?: 0L) + b.rxBytes + b.txBytes
                }
                stats.close()
            }
        }
        return out
    }

    internal fun dayStart(now: Long) = Calendar.getInstance().apply {
        timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun dayKey(now: Long) = Calendar.getInstance().apply { timeInMillis = now }.let {
        it.get(Calendar.YEAR) * 10_000 + (it.get(Calendar.MONTH) + 1) * 100 + it.get(Calendar.DAY_OF_MONTH)
    }

    /** Apps com gasto fora da tela (última hora e hoje). Fica de fora: o próprio Hélio, o sistema base (UID < 10000). */
    private fun apps(ctx: Context, now: Long): List<BgNetLogic.App> {
        val hour = background(ctx, now - 3600_000L, now)
        val today = background(ctx, dayStart(now), now)
        val pm = ctx.packageManager
        return (hour.keys + today.keys).filter { it >= Process.FIRST_APPLICATION_UID }.mapNotNull { uid ->
            val pkg = pm.getPackagesForUid(uid)?.firstOrNull() ?: return@mapNotNull null
            if (pkg == ctx.packageName) return@mapNotNull null
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            val label = info?.let { pm.getApplicationLabel(it).toString() } ?: pkg
            val system = info != null && (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            BgNetLogic.App(pkg, label, system, hour[uid] ?: 0L, today[uid] ?: 0L)
        }
    }

    /**
     * Gasto fora da tela de um app nos últimos 7 dias, do mais antigo a hoje: (dia yyyyMMdd, bytes).
     * Os dias anteriores vêm do que a vigia guardou; hoje é lido na hora. Vazio sem acesso ao uso.
     */
    fun week(ctx: Context, pkg: String, now: Long = System.currentTimeMillis()): List<Pair<Int, Long>> {
        if (!Perms.hasUsageAccess(ctx)) return emptyList()
        val days = BgNetLogic.decode(prefs(ctx).getString("days", null))
        val todayKey = dayKey(now)
        val keys = (0 until 7).map { dayKey(now - (6 - it) * 86_400_000L) }
        val uid = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull() ?: return emptyList()
        val today = background(ctx, dayStart(now), now)[uid] ?: 0L
        val known = days.values.flatMap { it.keys }.toSet()
        return keys.mapNotNull { k ->
            when {
                k == todayKey -> k to today
                k in known -> k to (days[pkg]?.get(k) ?: 0L)
                else -> null // dia em que a vigia ainda não olhava: fica de fora da média
            }
        }
    }

    /** Ranking de hoje: (pacote, nome, bytes fora da tela), do maior para o menor. Vazio sem acesso ao uso. */
    fun today(ctx: Context): List<Triple<String, String, Long>> {
        if (!Perms.hasUsageAccess(ctx)) return emptyList()
        return apps(ctx, System.currentTimeMillis()).filter { it.today > 0 }.sortedByDescending { it.today }.map { Triple(it.pkg, it.label, it.today) }
    }

    /** Rodada do monitor: aprende o normal de cada app e avisa o que fugiu dele. */
    fun record(ctx: Context, now: Long = System.currentTimeMillis()) {
        if (!Perms.hasUsageAccess(ctx)) return
        val list = apps(ctx, now)
        val key = dayKey(now)
        val p = prefs(ctx)
        val before = BgNetLogic.decode(p.getString("days", null))
        // o aviso compara com os dias anteriores; o de hoje é gravado depois
        val cut = HelioFirewall.blocked(ctx) + HelioFirewall.bgOnly(ctx) // já sem internet fora da tela: não precisa avisar
        val last = p.getString("last", "").orEmpty().split(',').filter { ':' in it }
            .associate { it.substringBefore(':') to (it.substringAfter(':').toLongOrNull() ?: 0L) }
        val found = BgNetLogic.check(list.filter { it.pkg !in cut }, before, key, ignored(ctx), last, now)
        p.edit().putString("days", BgNetLogic.encode(BgNetLogic.update(before, key, list.associate { it.pkg to it.today }))).apply()
        if (found.isEmpty()) return
        val night = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY) < 6
        val newLast = last.filterValues { now - it < 2 * BgNetLogic.COOLDOWN_MS } + found.associate { it.app.pkg to now }
        p.edit().putString("last", newLast.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
        found.take(3).forEach { f ->
            val text = BgNetLogic.text(f, night)
            HelioFirewall.noteRoom(ctx, "📶 $text")
            // 1.86.0: aviso do firewall fica só no chat Firewall (lá: "bloquear internet do X", "X só com o app aberto")
            HelioFirewall.alert(
                ctx, com.coffeelabs.monitor.data.FwAlert.Kind.GASTO_ESCONDIDO, "bgnet:${f.app.pkg}",
                "📶 ${f.app.label} gastando internet escondido", text, HelioPopup.Tone.WARN,
            )
        }
    }

    /**
     * Botão do aviso → pedido de verdade no chat. Só vale para app que gerou aviso nas últimas 24 h
     * (outro app não consegue injetar pedido pelo Hélio). null = não é botão daqui (ou venceu).
     */
    fun resolve(ctx: Context, q: String): String? {
        if (!q.startsWith(PREFIX)) return null
        val action = q.removePrefix(PREFIX).substringBefore(':')
        val pkg = q.substringAfter("$PREFIX$action:")
        val at = prefs(ctx).getString("last", "").orEmpty().split(',').firstOrNull { it.substringBefore(':') == pkg }
            ?.substringAfter(':')?.toLongOrNull() ?: return null
        if (System.currentTimeMillis() - at > ALERT_VALID_MS) return null
        val pm = ctx.packageManager
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() ?: return null
        return when (action) {
            "bg" -> "travar internet do $label em segundo plano"
            "block" -> "bloquear internet do $label"
            "ignore" -> "ignorar $label em segundo plano"
            else -> null
        }
    }
}
