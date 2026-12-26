package com.coffeelabs.monitor.optimize

import android.app.usage.UsageStatsManager
import android.content.Context
import com.coffeelabs.monitor.data.HistoryDb
import com.coffeelabs.monitor.data.HistoryStats
import com.coffeelabs.monitor.data.dataByUid
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.HOUR
import com.coffeelabs.monitor.util.MINUTE
import kotlin.math.max

/** App que pode estar gastando bateria agora. */
data class DrainSuspect(val packageName: String, val label: String, val foregroundMs: Long, val bytes: Long)

data class DrainStatus(
    /** %/hora na última hora e meia (null = pouco histórico ou carregando). */
    val nowRate: Double?,
    /** %/hora típico dos últimos 7 dias. */
    val normalRate: Double?,
    val abnormal: Boolean,
    val suspects: List<DrainSuspect>,
    /** Acima do normal, mas sem chegar a anormal (ex.: 11,7 contra 6,8 %/h). */
    val elevated: Boolean = false,
)

/**
 * Detecta consumo de bateria fora do normal comparando a última hora e meia
 * com a média dos últimos 7 dias, e aponta os apps mais prováveis.
 */
object DrainWatch {

    /** [always] = procura os apps que mais usaram mesmo com o consumo normal (quando você pergunta "quem mais está usando?"). */
    fun status(ctx: Context, withSuspects: Boolean = true, always: Boolean = false): DrainStatus {
        val db = HistoryDb.get(ctx)
        val now = System.currentTimeMillis()
        val recent = HistoryStats.drainPerHour(db.samplesSince(now - 90 * MINUTE))
        val normal = HistoryStats.drainPerHour(db.samplesSince(now - 7 * DAY))
        val abnormal = recent != null && recent >= 6.0 &&
            (normal == null || recent >= max(normal * 1.8, normal + 3.0))
        val elevated = !abnormal && recent != null && normal != null && recent >= max(normal * 1.3, normal + 2.0)
        // quem mais usou: sempre que pedirem (antes só aparecia quando o consumo era anormal)
        val suspects = if (withSuspects && (abnormal || always)) suspects(ctx, now - HOUR, now) else emptyList()
        return DrainStatus(recent, normal, abnormal, suspects, elevated)
    }

    /** Apps que mais ficaram na tela ou usaram internet no período (precisa do acesso ao uso). */
    fun suspects(ctx: Context, start: Long, end: Long): List<DrainSuspect> = try {
        val pm = ctx.packageManager
        val self = ctx.packageName
        val usage = ctx.getSystemService(UsageStatsManager::class.java)
            ?.queryAndAggregateUsageStats(start, end) ?: emptyMap()
        val bytesByPkg = HashMap<String, Long>()
        for ((uid, bytes) in dataByUid(ctx, start, end)) {
            if (uid < 10000) continue // sistema
            pm.getPackagesForUid(uid)?.firstOrNull()?.let { bytesByPkg[it] = (bytesByPkg[it] ?: 0L) + bytes }
        }
        val pkgs = (usage.keys + bytesByPkg.keys).filter { it != self }.toSet()
        pkgs.map { pkg ->
            DrainSuspect(pkg, label(ctx, pkg), usage[pkg]?.totalTimeInForeground ?: 0L, bytesByPkg[pkg] ?: 0L)
        }
            // pontuação simples: 1 ponto por minuto na tela + 2 por MB de internet
            .sortedByDescending { it.foregroundMs / 60_000.0 + it.bytes / 1_048_576.0 * 2 }
            .filter { it.foregroundMs > 2 * MINUTE || it.bytes > 5L * 1024 * 1024 }
            .take(3)
    } catch (e: Exception) {
        emptyList()
    }

    private fun label(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }
}
