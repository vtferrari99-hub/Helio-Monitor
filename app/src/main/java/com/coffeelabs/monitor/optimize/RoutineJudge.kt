package com.coffeelabs.monitor.optimize

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.expm1
import kotlin.math.ln1p
import kotlin.math.sqrt

/** Uma leitura da rotina (a cada ~15 min). [mb] = internet usada desde a leitura anterior; null = não deu para medir. */
data class RoutineSample(val ts: Long, val hour: Int, val weekend: Boolean, val screenOn: Boolean, val mb: Double?, val minutes: Int)

/** Algo fora da rotina. [kind]: "trafego" (internet alta com a tela apagada) ou "uso" (celular em uso numa hora em que quase nunca é usado). */
data class RoutineOdd(val ts: Long, val kind: String, val hour: Int, val mb: Double = 0.0, val usualMb: Double = 0.0)

/**
 * Aprender a sua rotina para achar o estranho. O Hélio guarda só contagens por hora do dia
 * (dia útil e fim de semana separados): quantas vezes a tela estava ligada e quanta internet
 * passou com a tela apagada. Nenhum conteúdo, nenhum site, nenhum app.
 * Depois de [MIN_DAYS] dias, avisa quando a internet com a tela apagada foge muito do normal daquela hora.
 * Lógica pura (sem Android), para dar para testar.
 */
data class RoutineBook(
    val buckets: List<Bucket> = List(48) { Bucket() },
    val first: Long = 0,
    val odd: List<RoutineOdd> = emptyList(),
) {
    /** [n] leituras; [on] com a tela ligada; [off] leituras de internet com a tela apagada; [sum]/[sq] = soma e soma dos quadrados de ln(1+MB). */
    data class Bucket(val n: Int = 0, val on: Int = 0, val off: Int = 0, val sum: Double = 0.0, val sq: Double = 0.0)

    private fun index(hour: Int, weekend: Boolean) = (if (weekend) 24 else 0) + hour.coerceIn(0, 23)

    /** A hora e as duas vizinhas juntas (mesmo tipo de dia): mais leituras, menos alarme falso. */
    private fun pooled(hour: Int, weekend: Boolean): Bucket = listOf(hour - 1, hour, hour + 1).map { buckets[index(Math.floorMod(it, 24), weekend)] }
        .reduce { a, b -> Bucket(a.n + b.n, a.on + b.on, a.off + b.off, a.sum + b.sum, a.sq + b.sq) }

    fun days(now: Long): Int = if (first <= 0) 0 else ((now - first) / DAY_MS).toInt()
    fun ready(now: Long): Boolean = days(now) >= MIN_DAYS

    /** Internet por 15 min, para comparar leituras com intervalos diferentes. null = intervalo estranho (celular desligado, primeira leitura). */
    private fun rate(s: RoutineSample): Double? = s.mb?.takeIf { it >= 0 && s.minutes in 5..45 }?.let { it * 15.0 / s.minutes }

    /** Esta leitura foge da rotina? Confere ANTES de somar a leitura. null = dentro do normal, ou ainda aprendendo. */
    fun judge(s: RoutineSample): RoutineOdd? {
        if (!ready(s.ts)) return null
        val b = pooled(s.hour, s.weekend)
        val mb = rate(s)
        if (!s.screenOn && mb != null && mb >= MIN_MB && b.off >= MIN_SAMPLES) {
            val mean = b.sum / b.off
            val sd = sqrt((b.sq / b.off - mean * mean).coerceAtLeast(0.0)).coerceAtLeast(MIN_SD)
            if (ln1p(mb) > mean + SIGMAS * sd) return RoutineOdd(s.ts, "trafego", s.hour, mb, expm1(mean).coerceAtLeast(0.0))
        }
        if (s.screenOn && b.n >= MIN_SAMPLES * 3 && b.on.toDouble() / b.n < RARE_USE) return RoutineOdd(s.ts, "uso", s.hour)
        return null
    }

    /** Soma a leitura à rotina (e guarda o estranho, se houver). */
    fun recorded(s: RoutineSample, found: RoutineOdd? = null): RoutineBook {
        val i = index(s.hour, s.weekend)
        val mb = if (s.screenOn) null else rate(s)
        val l = mb?.let { ln1p(it) }
        val next = buckets.toMutableList()
        next[i] = buckets[i].let { b -> Bucket(b.n + 1, b.on + (if (s.screenOn) 1 else 0), b.off + (if (l != null) 1 else 0), b.sum + (l ?: 0.0), b.sq + (l?.let { it * it } ?: 0.0)) }
        return copy(buckets = next, first = if (first <= 0) s.ts else first, odd = if (found == null) odd else (listOf(found) + odd).take(MAX_ODD))
    }

    /** Horas em que o celular costuma estar em uso (tela ligada em pelo menos 30% das leituras). */
    fun activeHours(weekend: Boolean): List<Int> = (0..23).filter { h -> buckets[index(h, weekend)].let { it.n >= 4 && it.on.toDouble() / it.n >= 0.3 } }

    /** Internet típica com a tela apagada naquela hora (MB por 15 min). null = sem dados. */
    fun usualMb(hour: Int, weekend: Boolean): Double? = pooled(hour, weekend).takeIf { it.off >= 4 }?.let { expm1(it.sum / it.off).coerceAtLeast(0.0) }

    fun samples(): Int = buckets.sumOf { it.n }

    fun toJson(): String = JSONObject().apply {
        put("first", first)
        put("b", JSONArray().apply { buckets.forEach { put(JSONArray().put(it.n).put(it.on).put(it.off).put(it.sum).put(it.sq)) } })
        put("odd", JSONArray().apply { odd.forEach { put(JSONObject().put("t", it.ts).put("k", it.kind).put("h", it.hour).put("mb", it.mb).put("u", it.usualMb)) } })
    }.toString()

    companion object {
        const val DAY_MS = 24 * 3600_000L
        /** Dias aprendendo antes do primeiro aviso. */
        const val MIN_DAYS = 7
        const val MIN_SAMPLES = 12
        /** Abaixo disso (MB em 15 min) nunca é alerta, por mais calma que seja a hora. */
        const val MIN_MB = 40.0
        const val SIGMAS = 4.0
        const val MIN_SD = 0.5
        const val RARE_USE = 0.02
        const val MAX_ODD = 20

        /** "8h–12h, 14h–23h" a partir das horas soltas. */
        fun ranges(hours: List<Int>): String {
            if (hours.isEmpty()) return "ainda não sei"
            val out = ArrayList<String>()
            var start = hours.first(); var prev = start
            for (h in hours.drop(1) + listOf(-9)) {
                if (h != prev + 1) { out += if (start == prev) "${start}h" else "${start}h–${prev + 1}h"; start = h }
                prev = h
            }
            return out.joinToString(", ")
        }

        fun fromJson(s: String): RoutineBook = runCatching {
            val o = JSONObject(s)
            val arr = o.getJSONArray("b")
            val bs = (0 until 48).map { i -> arr.optJSONArray(i)?.let { Bucket(it.optInt(0), it.optInt(1), it.optInt(2), it.optDouble(3, 0.0), it.optDouble(4, 0.0)) } ?: Bucket() }
            val od = o.optJSONArray("odd") ?: JSONArray()
            RoutineBook(bs, o.optLong("first"), (0 until od.length()).mapNotNull { i -> od.optJSONObject(i)?.let { RoutineOdd(it.optLong("t"), it.optString("k"), it.optInt("h"), it.optDouble("mb", 0.0), it.optDouble("u", 0.0)) } })
        }.getOrDefault(RoutineBook())
    }
}
