package com.coffeelabs.monitor.optimize

import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.coffeelabs.monitor.data.Perms
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.MINUTE
import java.io.File

/**
 * Anota, a cada leitura do monitor (~15 min), a RAM ocupada e quais apps estiveram ativos desde a leitura
 * anterior. Com isso o [RamJudge] estima quais apps pesam na memória. Fica só neste celular, num arquivo
 * do próprio Hélio; guarda nomes de pacote e números, nada do conteúdo dos apps.
 */
object RamWatch {
    private fun file(ctx: Context) = File(File(ctx.filesDir, "helio").apply { mkdirs() }, "ram-leituras.json")

    @Synchronized fun samples(ctx: Context): List<RamSample> {
        val f = file(ctx)
        return if (f.exists()) RamJudge.fromJson(runCatching { f.readText() }.getOrDefault("")) else emptyList()
    }

    fun report(ctx: Context): RamReport = RamJudge.judge(samples(ctx))

    /** Guarda uma leitura. Sem o "acesso ao uso" não há como saber quais apps estavam ativos: não guarda nada. */
    @Synchronized fun record(ctx: Context, usedBytes: Long, totalBytes: Long, now: Long = System.currentTimeMillis()) {
        if (totalBytes <= 0 || !Perms.hasUsageAccess(ctx)) return
        val old = samples(ctx)
        // janela: desde a leitura anterior (no máximo 20 min, para não misturar com o que aconteceu horas atrás)
        val start = maxOf(old.lastOrNull()?.time ?: 0L, now - 20 * MINUTE)
        val (fg, bg) = active(ctx, start, now)
        val next = RamJudge.add(old, RamSample(now, (usedBytes / 1_048_576L).toInt(), (totalBytes / 1_048_576L).toInt(), fg, bg))
        runCatching {
            val f = file(ctx)
            val tmp = File(f.parentFile, "ram-leituras.tmp")
            tmp.writeText(RamJudge.toJson(next))
            if (!tmp.renameTo(f)) { f.writeText(RamJudge.toJson(next)); tmp.delete() }
        }
    }

    /** Apps usados na tela e apps que só trabalharam em segundo plano (serviço ativo) no período. */
    private fun active(ctx: Context, start: Long, end: Long): Pair<Set<String>, Set<String>> = try {
        val self = ctx.packageName
        val stats = ctx.getSystemService(UsageStatsManager::class.java)?.queryAndAggregateUsageStats(end - DAY, end) ?: emptyMap()
        val fg = HashSet<String>()
        val bg = HashSet<String>()
        for ((pkg, u) in stats) {
            if (pkg == self || pkg == "android" || pkg == "com.android.systemui") continue
            val screen = maxOf(u.lastTimeUsed, if (Build.VERSION.SDK_INT >= 29) u.lastTimeVisible else 0L)
            val service = if (Build.VERSION.SDK_INT >= 29) u.lastTimeForegroundServiceUsed else 0L
            when {
                screen >= start -> fg += pkg
                service >= start -> bg += pkg
            }
        }
        Pair<Set<String>, Set<String>>(fg, bg)
    } catch (e: Exception) {
        Pair(emptySet(), emptySet())
    }
}
