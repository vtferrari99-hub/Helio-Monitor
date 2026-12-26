package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.Sample
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt
import com.coffeelabs.monitor.util.HOUR
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Skill do Hélio: gráficos sob demanda a partir do histórico gravado no celular.
 * "uso da RAM nas últimas 6 horas", "bateria de ontem", "temperatura da semana",
 * "abra RAM", "gráfico do espaço no mês", "internet dos últimos 7 dias".
 */
object ChartSkill {

    private data class Range(val start: Long, val end: Long, val label: String)

    fun metricOf(q: String): String? = when {
        Regex("\\bram\\b").containsMatchIn(q) -> "ram"
        listOf("temperatura", "calor", "aquec").any { it in q } -> "temp"
        listOf("descarga", "consumo de bateria", "gasto de bateria", "%/h").any { it in q } -> "taxa"
        listOf("bateria", "carga").any { it in q } -> "bateria"
        listOf("memoria", "armazen", "espaco", "disco").any { it in q } -> "espaco"
        listOf("internet", "dados", "rede", "wifi", "wi-fi").any { it in q } -> "internet"
        listOf("cpu", "processador").any { it in q } -> "cpu"
        else -> null
    }

    /** Pede um gráfico? "abra RAM", "gráfico da bateria", "RAM nas últimas 3 horas"... */
    fun matches(q: String): Boolean {
        val metric = metricOf(q) ?: return false
        val open = Regex("\\b(abr[aei]r?|abre|mostr[ae]r?|ver|veja|exib[ae]|grafico|graficos|historico|evolucao)\\b").containsMatchIn(q)
        val time = Regex("\\b(ultim[ao]s?|hoje|ontem|semana|mes|dias?|horas?|minutos)\\b").containsMatchIn(q) || Regex("\\d+\\s*h\\b").containsMatchIn(q)
        val usage = ("uso d" in q || "consumo d" in q) && metric in setOf("ram", "temp", "espaco")
        val words = q.trim().split(Regex("\\s+"))
        // só a palavra: "RAM", "memória", "a bateria"
        val alone = words.size == 1 || (words.size == 2 && words[0] in setOf("a", "o"))
        return open || time || (usage && metric != "bateria") || alone
    }

    private fun range(q: String, now: Long): Range {
        val cal = Calendar.getInstance()
        fun midnight(daysAgo: Int): Long {
            cal.timeInMillis = now
            cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
        Regex("(\\d+)\\s*(?:horas?|h)\\b").find(q)?.let { val h = it.groupValues[1].toInt().coerceIn(1, 720); return Range(now - h * HOUR, now, if (h == 1) "na última hora" else "nas últimas $h horas") }
        Regex("(\\d+)\\s*minutos?").find(q)?.let { val m = it.groupValues[1].toInt().coerceIn(15, 600); return Range(now - m * 60_000L, now, "nos últimos $m minutos") }
        Regex("(\\d+)\\s*semanas?").find(q)?.let { val w = it.groupValues[1].toInt().coerceIn(1, 4); return Range(now - w * 7 * DAY, now, "nas últimas $w semanas") }
        Regex("(\\d+)\\s*dias?").find(q)?.let { val d = it.groupValues[1].toInt().coerceIn(1, 30); return Range(now - d * DAY, now, "nos últimos $d dias") }
        return when {
            "ultima hora" in q -> Range(now - HOUR, now, "na última hora")
            "ontem" in q -> Range(midnight(1), midnight(0), "ontem")
            "hoje" in q -> Range(midnight(0), now, "hoje")
            "semana" in q -> Range(now - 7 * DAY, now, "nos últimos 7 dias")
            "mes" in q -> Range(now - 30 * DAY, now, "nos últimos 30 dias")
            else -> Range(now - 24 * HOUR, now, "nas últimas 24 horas")
        }
    }

    private fun hhmm(t: Long, long: Boolean) =
        SimpleDateFormat(if (long) "dd/MM HH:mm" else "HH:mm", Locale("pt", "BR")).format(Date(t))

    /** Média por fatias, para o gráfico ficar leve (até [n] pontos). */
    private fun downsample(samples: List<Sample>, value: (Sample) -> Float, n: Int = 48): List<Float> {
        if (samples.size <= n) return samples.map(value)
        val step = samples.size / n.toDouble()
        return (0 until n).map { i ->
            val from = (i * step).toInt()
            val to = ((i + 1) * step).toInt().coerceAtMost(samples.size)
            samples.subList(from, to).map(value).average().toFloat()
        }
    }

    /** Mesma ideia do downsample, para uma lista de números. */
    private fun squeeze(values: List<Float>, n: Int = 48): List<Float> {
        if (values.size <= n) return values
        val step = values.size / n.toDouble()
        return (0 until n).map { i -> values.subList((i * step).toInt(), ((i + 1) * step).toInt().coerceAtMost(values.size)).average().toFloat() }
    }

    fun answer(q: String, c: AssistantContext): Reply {
        val metric = metricOf(q) ?: return Reply("De qual gráfico você precisa? RAM, bateria, temperatura, memória ou internet.")
        val now = System.currentTimeMillis()
        val r = range(q, now)
        val long = r.end - r.start > 30 * HOUR

        if (metric == "cpu") {
            val s = c.live
            return Reply(
                "Ainda não guardo histórico do processador (ele muda a cada segundo). Agora: ${s?.cpu?.let { "${it.cores} núcleos, estado térmico ${s.thermal.status}" } ?: "sem leitura"}.",
                null, listOf(ChatAction("Abrir Painel", ChatAction.Kind.TAB, tab = 0)),
            )
        }
        if (metric == "internet") {
            if (!c.hasUsage) return Reply("Para o gráfico de internet, libere o acesso ao uso.", null, listOf(ChatAction("Liberar acesso", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.USAGE_ACCESS)))
            val days = ((r.end - r.start) / DAY).toInt().coerceIn(2, 30)
            val per = c.dataPerDay(days)
            if (per.isEmpty()) return Reply("Não consegui ler o uso de internet agora.")
            val total = per.sumOf { it.second }
            val top = per.maxByOrNull { it.second }!!
            return Reply(
                "Internet nos últimos $days dias: ${Fmt.bytes(total)} no total. O dia que mais usou foi ${top.first} (${Fmt.bytes(top.second)}).",
                chart = ChatChart("Internet por dia", per.map { it.second / 1_048_576f }, 0f, (per.maxOf { it.second } / 1_048_576f) * 1.1f + 1f, " MB", listOf(per.first().first, per[per.size / 2].first, per.last().first)),
            )
        }

        val samples = c.history(r.start, r.end)
        if (samples.size < 2) {
            val what = mapOf("ram" to "da RAM", "temp" to "da temperatura", "taxa" to "da descarga", "bateria" to "da bateria", "espaco" to "do espaço")[metric] ?: ""
            return Reply("Ainda não tenho histórico $what ${r.label}. Eu gravo uma amostra a cada ~15 minutos; daqui a pouco o gráfico aparece.")
        }
        val labels = listOf(hhmm(samples.first().ts, long), hhmm(samples[samples.size / 2].ts, long), hhmm(samples.last().ts, long))
        return when (metric) {
            "taxa" -> {
                // %/h entre amostras seguidas, só fora da tomada
                val pts = samples.zipWithNext().filter { (a, b) -> !a.charging && !b.charging && b.ts > a.ts && a.battery >= b.battery }
                    .map { (a, b) -> b to ((a.battery - b.battery) * 3_600_000.0 / (b.ts - a.ts)).coerceIn(0.0, 60.0) }
                if (pts.size < 2) return Reply("Ainda não tenho trechos fora da tomada ${r.label} para medir a descarga.")
                val v = squeeze(pts.map { it.second.toFloat() })
                val peak = pts.maxByOrNull { it.second }!!
                val avg = pts.map { it.second }.average()
                Reply(
                    "Velocidade de descarga ${r.label}: média ${Fmt.dec(avg)} %/h, pico ${Fmt.dec(peak.second)} %/h às ${hhmm(peak.first.ts, long)}.",
                    chart = ChatChart("Descarga (%/h)", v, 0f, maxOf(10f, (peak.second * 1.15).toFloat()), " %/h", labels),
                )
            }
            "ram" -> {
                val v = downsample(samples, { it.ramPct })
                val peak = samples.maxByOrNull { it.ramPct }!!
                val avg = samples.map { it.ramPct }.average()
                Reply(
                    "RAM ${r.label}: média ${avg.toInt()}%, pico ${peak.ramPct.toInt()}% às ${hhmm(peak.ts, long)}, agora ${samples.last().ramPct.toInt()}%." +
                        if (avg < 85) " Está normal." else " Está alta: feche apps pesados que não usa.",
                    chart = ChatChart("RAM em uso", v, 0f, 100f, "%", labels, alert = if (avg < 85) null else "Média alta (${avg.toInt()}%): feche apps pesados que não usa."),
                )
            }
            "bateria" -> {
                val v = downsample(samples, { it.battery.toFloat() })
                val charges = samples.zipWithNext().count { (a, b) -> !a.charging && b.charging }
                Reply(
                    "Bateria ${r.label}: de ${samples.first().battery}% para ${samples.last().battery}%, mínimo ${samples.minOf { it.battery }}%" +
                        (if (charges > 0) ", carregou $charges vez(es)." else "."),
                    chart = ChatChart("Nível da bateria", v, 0f, 100f, "%", labels),
                )
            }
            "temp" -> {
                val v = downsample(samples, { it.tempC.toFloat() })
                val peak = samples.maxByOrNull { it.tempC }!!
                Reply(
                    "Temperatura ${r.label}: máxima ${Fmt.dec(peak.tempC)} °C às ${hhmm(peak.ts, long)}${if (peak.charging) " (carregando)" else ""}, agora ${Fmt.dec(samples.last().tempC)} °C. Seu limite de alerta é ${c.tempAlert} °C.",
                    chart = ChatChart("Temperatura", v, 20f, maxOf(46f, (peak.tempC + 2).toFloat()), " °C", labels, limit = c.tempAlert.toFloat()),
                )
            }
            else -> {
                val gb = { s: Sample -> s.storageFree / 1_073_741_824f }
                val v = downsample(samples, gb)
                val delta = gb(samples.first()) - gb(samples.last())
                Reply(
                    "Espaço livre ${r.label}: ${Fmt.bytes(samples.last().storageFree)} agora" +
                        when {
                            delta > 0.05f -> ", você gastou ${Fmt.dec(delta.toDouble())} GB no período."
                            delta < -0.05f -> ", liberou ${Fmt.dec(-delta.toDouble())} GB no período."
                            else -> ", praticamente igual."
                        },
                    chart = ChatChart("Espaço livre", v, 0f, (v.maxOrNull() ?: 1f) * 1.15f, " GB", labels),
                )
            }
        }
    }
}
