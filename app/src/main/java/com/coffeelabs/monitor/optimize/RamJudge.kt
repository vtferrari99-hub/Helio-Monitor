package com.coffeelabs.monitor.optimize

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * Uma leitura: quanta RAM estava ocupada e quais apps estiveram ativos nos minutos anteriores.
 * [fg] = você usou na tela; [bg] = ficou trabalhando em segundo plano sem aparecer na tela.
 */
data class RamSample(val time: Long, val usedMb: Int, val totalMb: Int, val fg: Set<String>, val bg: Set<String>) {
    val active: Set<String> get() = fg + bg
}

/** App que pesa na memória, pela estimativa. */
data class RamSuspect(
    val pkg: String,
    /** Quanto a RAM ocupada fica maior, em média, quando ele está ativo. */
    val extraMb: Int,
    /** Em quantas leituras ele estava ativo. */
    val seen: Int,
    /** Em quantas dessas ele estava só em segundo plano (você não abriu). */
    val backgroundOnly: Int,
    /** Diferença bem acima do ruído das leituras. */
    val strong: Boolean,
    /** Passou no teste de 3 desvios. false = só uma pista fraca (pode ser ruído). */
    val sure: Boolean = true,
)

/**
 * [suspects] = os que passaram no teste (podem virar alerta).
 * [ranking] = os que passaram primeiro e depois as pistas fracas, do mais pesado ao mais leve (até [RamJudge.MAX_RANKING]).
 */
data class RamReport(
    val samples: Int,
    val hours: Int,
    val ready: Boolean,
    val typicalUsedMb: Int,
    val suspects: List<RamSuspect>,
    val ranking: List<RamSuspect> = suspects,
)

/**
 * Quais apps pesam na RAM, por comportamento. O Android não deixa um app ver a RAM dos outros,
 * então o Hélio compara: RAM ocupada nas leituras em que o app estava ativo x nas que não estava.
 * É uma estimativa (correlação), não medição. Lógica pura, sem Android.
 */
object RamJudge {
    /** Leituras guardadas: uma a cada ~15 min, uns 7 dias. */
    const val MAX_SAMPLES = 700
    /** Antes disso (~12 h) ainda não dá para dizer nada. */
    const val MIN_SAMPLES = 48
    /** O app precisa aparecer ativo, e também ausente, pelo menos nisso de leituras. */
    const val MIN_SIDE = 6
    /** Diferença menor que isso não é notícia. */
    const val MIN_EXTRA_MB = 120
    const val MAX_APPS_PER_SAMPLE = 30
    /** Quantos apps no ranking completo ("ver todos"). */
    const val MAX_RANKING = 15
    /** Pista fraca menor que isso nem entra no ranking. */
    const val MIN_HINT_MB = 20

    /** A pergunta é sobre quais apps pesam na RAM? ("quais apps usam mais ram", "quem está comendo a memória") */
    fun asks(q: String): Boolean {
        val ram = Regex("\\bram\\b").containsMatchIn(q)
        val mem = "memoria" in q
        if (!ram && !mem) return false
        // "memória" no dia a dia também quer dizer espaço; chats e lembranças são outro assunto
        if (listOf("espaco", "armazen", "ocup", "chat", "lembr", "tranc", "alert", "avis", "grafico", "historico").any { it in q }) return false
        val who = Regex("\\b(apps?|aplicativos?|programas?|quem|qual|quais)\\b").containsMatchIn(q)
        val verb = listOf("usa", "usou", "usando", "gasta", "gastou", "consom", "consum", "come", "pesa", "pesad", "mais", "puxa").any { it in q }
        return who && verb
    }

    fun judge(samples: List<RamSample>): RamReport {
        val list = samples.filter { it.totalMb > 0 && it.usedMb in 1..it.totalMb }.sortedBy { it.time }
        val hours = if (list.size < 2) 0 else ((list.last().time - list.first().time) / 3_600_000L).toInt()
        val typical = if (list.isEmpty()) 0 else list.map { it.usedMb }.sorted()[list.size / 2]
        if (list.size < MIN_SAMPLES) return RamReport(list.size, hours, false, typical, emptyList())

        val resid = DoubleArray(list.size) { list[it].usedMb.toDouble() }
        val pkgs = list.flatMap { it.active }.toSet()
        val chosen = ArrayList<RamSuspect>()
        // passo a passo: escolhe o app com a maior diferença, desconta o peso dele das leituras e repete.
        // Assim um app que só anda junto com outro pesado não leva a culpa de carona.
        repeat(5) {
            var best: RamSuspect? = null
            for (p in pkgs) {
                if (chosen.any { it.pkg == p }) continue
                val with = ArrayList<Double>()
                val without = ArrayList<Double>()
                var bgOnly = 0
                list.forEachIndexed { i, s ->
                    if (p in s.active) { with += resid[i]; if (p !in s.fg) bgOnly++ } else without += resid[i]
                }
                if (with.size < MIN_SIDE || without.size < MIN_SIDE) continue
                val extra = with.average() - without.average()
                val se = sqrt(variance(with) / with.size + variance(without) / without.size)
                // 3 desvios: em simulação com ruído de ±600 MB e 20 apps inocentes, acusa um inocente em menos de 2% dos celulares
                if (extra < MIN_EXTRA_MB || extra < 3.0 * se) continue
                if (best == null || extra > best!!.extraMb) best = RamSuspect(p, extra.toInt(), with.size, bgOnly, extra >= 4.5 * se && with.size >= 12)
            }
            val b = best ?: return@repeat
            chosen += b
            list.forEachIndexed { i, s -> if (b.pkg in s.active) resid[i] -= b.extraMb }
        }
        val sure = chosen.sortedByDescending { it.extraMb }
        // o resto do ranking: com o peso dos que passaram já descontado, quem ainda deixa a RAM mais alta.
        // São pistas fracas (não passaram no teste): aparecem marcadas, nunca viram alerta.
        val hints = pkgs.filter { p -> chosen.none { it.pkg == p } }.mapNotNull { p ->
            val with = ArrayList<Double>()
            val without = ArrayList<Double>()
            var bgOnly = 0
            list.forEachIndexed { i, s -> if (p in s.active) { with += resid[i]; if (p !in s.fg) bgOnly++ } else without += resid[i] }
            if (with.size < MIN_SIDE || without.size < MIN_SIDE) return@mapNotNull null
            val extra = with.average() - without.average()
            if (extra < MIN_HINT_MB) null else RamSuspect(p, extra.toInt(), with.size, bgOnly, strong = false, sure = false)
        }.sortedByDescending { it.extraMb }
        return RamReport(list.size, hours, true, typical, sure, (sure + hints).take(MAX_RANKING))
    }

    private fun variance(v: List<Double>): Double {
        if (v.size < 2) return 0.0
        val m = v.average()
        return v.sumOf { (it - m) * (it - m) } / (v.size - 1)
    }

    /** Acrescenta uma leitura e mantém só as mais novas. */
    fun add(samples: List<RamSample>, s: RamSample): List<RamSample> =
        (samples + s.copy(fg = s.fg.take(MAX_APPS_PER_SAMPLE).toSet(), bg = (s.bg - s.fg).take(MAX_APPS_PER_SAMPLE).toSet())).takeLast(MAX_SAMPLES)

    fun toJson(samples: List<RamSample>): String {
        val a = JSONArray()
        samples.forEach { a.put(JSONObject().put("t", it.time).put("u", it.usedMb).put("m", it.totalMb).put("f", JSONArray(it.fg.toList())).put("b", JSONArray(it.bg.toList()))) }
        return JSONObject().put("v", 1).put("s", a).toString()
    }

    fun fromJson(text: String): List<RamSample> = runCatching {
        val a = JSONObject(text).getJSONArray("s")
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            fun set(k: String) = (o.optJSONArray(k) ?: JSONArray()).let { arr -> (0 until arr.length()).map { arr.getString(it) }.take(MAX_APPS_PER_SAMPLE).toSet() }
            RamSample(o.getLong("t"), o.getInt("u"), o.getInt("m"), set("f"), set("b"))
        }.takeLast(MAX_SAMPLES)
    }.getOrDefault(emptyList())
}
