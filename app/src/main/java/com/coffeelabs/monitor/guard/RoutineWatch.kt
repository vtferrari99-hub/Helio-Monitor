package com.coffeelabs.monitor.guard

import android.content.Context
import android.net.TrafficStats
import android.os.PowerManager
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.optimize.RoutineBook
import com.coffeelabs.monitor.optimize.RoutineSample
import com.coffeelabs.monitor.util.Fmt
import com.coffeelabs.monitor.work.Alerts
import java.util.Calendar

/**
 * Rotina do celular: a cada leitura de fundo (~15 min) o Hélio anota só a hora, se a tela estava ligada
 * e quanta internet passou desde a leitura anterior (o total do aparelho, sem saber de qual app ou site).
 * Com isso ele aprende o seu normal e avisa quando a internet com a tela apagada foge muito dele.
 * Tudo fica no celular. Dá para desligar ("parar de aprender minha rotina") e apagar ("esquecer minha rotina").
 */
object RoutineWatch {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_rotina", Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("on", true)
    fun setEnabled(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("on", on).apply() }

    @Synchronized fun load(ctx: Context): RoutineBook = prefs(ctx).getString("book", null)?.let { RoutineBook.fromJson(it) } ?: RoutineBook()

    @Synchronized fun reset(ctx: Context) { prefs(ctx).edit().remove("book").remove("bytes").remove("ts").remove("told").remove("toldAt").apply() }

    /** Chamado pela leitura de fundo. Nunca lança erro. */
    @Synchronized fun record(ctx: Context, now: Long) {
        runCatching {
            val p = prefs(ctx)
            if (!enabled(ctx)) return
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            val bytes = if (rx < 0 || tx < 0) -1L else rx + tx
            val lastBytes = p.getLong("bytes", -1L)
            val lastTs = p.getLong("ts", 0L)
            val minutes = if (lastTs > 0) ((now - lastTs) / 60_000L).toInt() else 0
            // contador zerou (celular reiniciou) ou não existe: esta leitura não mede internet
            val mb = if (bytes < 0 || lastBytes < 0 || bytes < lastBytes) null else (bytes - lastBytes) / 1_048_576.0
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val screenOn = runCatching { ctx.getSystemService(PowerManager::class.java)?.isInteractive == true }.getOrDefault(false)
            val s = RoutineSample(now, cal.get(Calendar.HOUR_OF_DAY), dow == Calendar.SATURDAY || dow == Calendar.SUNDAY, screenOn, mb, minutes)
            val book = load(ctx)
            val odd = book.judge(s)
            val next = book.recorded(s, odd)
            p.edit().putString("book", next.toJson()).putLong("bytes", bytes).putLong("ts", now).apply()
            // Storage (origem "Aprendizado"): o dia em que a rotina ficou aprendida, e depois um retrato dela a cada 30 dias
            runCatching {
                val learned = next.ready(now) && (!p.getBoolean("told", false) || now - p.getLong("toldAt", 0L) >= 30 * RoutineBook.DAY_MS)
                if (learned) {
                    com.coffeelabs.monitor.store.HelioStore.record(
                        com.coffeelabs.monitor.store.StoreLogic.APRENDIZADO, com.coffeelabs.monitor.store.StoreLogic.KIND_LEARN, 0,
                        if (p.getBoolean("told", false)) "Rotina atualizada" else "Aprendi a sua rotina",
                        mapOf(
                            "uso em dia útil" to RoutineBook.ranges(next.activeHours(false)),
                            "uso no fim de semana" to RoutineBook.ranges(next.activeHours(true)),
                            "internet de madrugada (MB/15 min)" to (next.usualMb(3, false)?.let { Fmt.dec(it, 1) } ?: "sem dados"),
                            "dias aprendendo" to next.days(now).toString(), "leituras" to next.samples().toString(),
                        ),
                        now,
                    )
                    p.edit().putBoolean("told", true).putLong("toldAt", now).apply()
                }
            }
            // só o tráfego vira aviso; "em uso numa hora rara" fica só no relatório ("minha rotina"), para não te incomodar quando é você
            if (odd != null && odd.kind == "trafego") {
                Alerts(ctx).raise(
                    "rotina:trafego", Severity.MEDIUM, "Internet fora da rotina",
                    "Passaram ${Fmt.dec(odd.mb, 0)} MB em 15 min com a tela apagada, por volta das ${odd.hour}h. O normal nessa hora é perto de ${Fmt.dec(odd.usualMb, 0)} MB. " +
                        "Pode ser backup ou atualização. Para ver o histórico, diga ao Hélio: \"algo fora da rotina?\".",
                    cooldownMs = 12 * 3600_000L,
                )
            }
        }
    }
}
