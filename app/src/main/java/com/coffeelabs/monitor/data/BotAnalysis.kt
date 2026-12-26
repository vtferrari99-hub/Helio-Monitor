package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

/** As leituras de gráfico que os bots conhecem. Cada uma vira um voto de −1 (contra comprar) a +1 (a favor). */
enum class MetricKind(val label: String) {
    /** Média curta contra média longa: curta acima = tendência de alta. */
    TENDENCIA("Tendência das médias"),
    /** Preço contra a média exponencial: acima = força. */
    EMA("Preço × média exponencial"),
    /** RSI: baixo = vendido demais (a favor de comprar); alto = comprado demais. */
    RSI("RSI"),
    /** MACD: histograma positivo = impulso de alta. */
    MACD("MACD"),
    /** Bandas de Bollinger: perto da banda de baixo = a favor de comprar. */
    BOLLINGER("Bandas de Bollinger"),
    /** Momento: quanto o preço andou nas últimas velas. */
    MOMENTO("Momento"),
    /** Suporte e resistência: onde o preço está entre a mínima e a máxima recentes. */
    SUPORTE("Suporte e resistência"),
}

/**
 * Uma métrica: o tipo e os períodos dela (em velas de 1 h). [custom] = criada pelo próprio bot.
 * [mix] = segunda leitura combinada (só vota quando as duas concordam).
 */
data class Metric(val kind: MetricKind, val a: Int, val b: Int = 0, val custom: Boolean = false, val mix: Metric? = null) {
    val id: String get() = "${kind.name}:$a:$b" + (mix?.let { "+${it.id}" } ?: "")
    val label: String
        get() {
            val own = when (kind) {
                MetricKind.TENDENCIA -> "médias $a e $b"
                MetricKind.EMA -> "média exponencial $a"
                MetricKind.RSI -> "RSI $a"
                MetricKind.MACD -> "MACD $a/$b"
                MetricKind.BOLLINGER -> "Bollinger $a"
                MetricKind.MOMENTO -> "momento $a h"
                MetricKind.SUPORTE -> "suporte e resistência $a h"
            }
            return own + (mix?.let { " + ${it.label}" } ?: "")
        }
}

/**
 * O que o bot aprendeu a olhar: o peso de cada métrica (sobe quando ela acerta, desce quando erra), as métricas que
 * ele mesmo criou, as notas de compra e de venda e os votos da última entrada (para aprender quando a troca fechar).
 */
data class Brain(
    val weights: Map<String, Double> = emptyMap(),
    val custom: List<Metric> = emptyList(),
    /** Compra quando a nota (−1 a +1) chega aqui. */
    val buyAt: Double = 0.25,
    /** Vende quando a nota cai até aqui. */
    val sellAt: Double = -0.20,
    val entry: Map<String, Double> = emptyMap(),
    /** Última vez que tentou criar métricas próprias. */
    val inventedAt: Long = 0,
)

/** O voto de uma métrica agora, com o peso que o bot dá a ela. */
data class MetricVote(val metric: Metric, val vote: Double, val weight: Double)

/**
 * Análise de gráfico dos bots (1.8.2). Lógica pura, testada. Só lê preços de fechamento de velas de 1 h.
 *
 * - Métricas convencionais: tendência das médias (20/50), média exponencial (21), RSI (14), MACD (12/26/9),
 *   Bollinger (20, 2 desvios), momento (12 h) e suporte e resistência (48 h).
 * - Nota = média dos votos com os pesos. Compra quando a nota passa de [Brain.buyAt]; vende quando cai a [Brain.sellAt].
 * - Estudar: uma vez por dia, mede nas velas passadas quais métricas vêm apontando para o lado certo e ajusta os pesos.
 * - Aprender: quando uma troca do treino fecha, as métricas que votaram certo ganham peso e as que votaram errado perdem.
 * - Criar: uma vez por dia o bot sorteia métricas novas (outros períodos, ou duas leituras combinadas), testa cada uma
 *   nas velas passadas (ela aponta para o lado em que o preço andou nas 6 horas seguintes?) e guarda as melhores,
 *   até [MAX_CUSTOM]. Uma métrica própria que para de funcionar é descartada.
 * Isto é treino com dinheiro fictício. Acertar no passado não garante o futuro.
 */
object BotAnalysis {
    const val MAX_CUSTOM = 3
    const val WARMUP = 60
    const val MIN_W = 0.2
    const val MAX_W = 3.0
    /** Quanto o peso anda a cada troca fechada. */
    const val LEARN = 0.15
    /** Horizonte do teste das métricas criadas: 6 velas de 1 h. */
    const val HORIZON = 6
    /** Vantagem mínima (retorno médio na direção do voto, em 6 h) para uma métrica própria ficar: 0,10%. */
    const val MIN_EDGE = 0.001
    const val MIN_SAMPLES = 20
    const val DAY_MS = 86_400_000L

    val CONVENTIONAL = listOf(
        Metric(MetricKind.TENDENCIA, 20, 50),
        Metric(MetricKind.EMA, 21),
        Metric(MetricKind.RSI, 14),
        Metric(MetricKind.MACD, 12, 26),
        Metric(MetricKind.BOLLINGER, 20),
        Metric(MetricKind.MOMENTO, 12),
        Metric(MetricKind.SUPORTE, 48),
    )

    fun metrics(b: Brain): List<Metric> = CONVENTIONAL + b.custom
    fun weight(b: Brain, m: Metric): Double = b.weights[m.id] ?: 1.0

    // ---------- indicadores ----------

    private fun clamp(v: Double) = v.coerceIn(-1.0, 1.0)

    fun sma(c: List<Double>, n: Int): Double? = if (n < 1 || c.size < n) null else c.subList(c.size - n, c.size).average()

    fun ema(c: List<Double>, n: Int): Double? {
        if (n < 1 || c.size < n) return null
        val k = 2.0 / (n + 1)
        var e = c.subList(0, n).average()
        for (i in n until c.size) e = c[i] * k + e * (1 - k)
        return e
    }

    /** RSI de Wilder. */
    fun rsi(c: List<Double>, n: Int): Double? {
        if (n < 2 || c.size < n + 1) return null
        var gain = 0.0; var loss = 0.0
        for (i in 1..n) { val d = c[i] - c[i - 1]; if (d > 0) gain += d else loss -= d }
        gain /= n; loss /= n
        for (i in n + 1 until c.size) {
            val d = c[i] - c[i - 1]
            gain = (gain * (n - 1) + maxOf(d, 0.0)) / n
            loss = (loss * (n - 1) + maxOf(-d, 0.0)) / n
        }
        return if (loss == 0.0) (if (gain == 0.0) 50.0 else 100.0) else 100 - 100 / (1 + gain / loss)
    }

    /** Histograma do MACD (linha − sinal de 9). */
    fun macdHist(c: List<Double>, fast: Int, slow: Int, signal: Int = 9): Double? {
        if (fast < 1 || slow <= fast || c.size < slow + signal) return null
        val kf = 2.0 / (fast + 1); val ks = 2.0 / (slow + 1); val kg = 2.0 / (signal + 1)
        var ef = c.subList(0, fast).average()
        var es = c.subList(0, slow).average()
        for (i in fast until slow) ef = c[i] * kf + ef * (1 - kf)
        val line = ArrayList<Double>()
        line.add(ef - es)
        for (i in slow until c.size) {
            ef = c[i] * kf + ef * (1 - kf)
            es = c[i] * ks + es * (1 - ks)
            line.add(ef - es)
        }
        if (line.size < signal) return null
        var sg = line.subList(0, signal).average()
        for (i in signal until line.size) sg = line[i] * kg + sg * (1 - kg)
        return line.last() - sg
    }

    /** Onde o preço está nas Bandas de Bollinger: 0 = banda de baixo, 1 = banda de cima. */
    fun bollingerPos(c: List<Double>, n: Int, devs: Double = 2.0): Double? {
        if (n < 2 || c.size < n) return null
        val w = c.subList(c.size - n, c.size)
        val mean = w.average()
        val sd = sqrt(w.sumOf { (it - mean) * (it - mean) } / n)
        if (sd == 0.0) return 0.5
        return (c.last() - (mean - devs * sd)) / (2 * devs * sd)
    }

    /** O voto de uma métrica (−1 a +1) com as velas até agora. null = faltam velas. */
    fun vote(m: Metric, c: List<Double>): Double? {
        val price = c.lastOrNull() ?: return null
        if (price <= 0) return null
        val own = when (m.kind) {
            MetricKind.TENDENCIA -> { val f = sma(c, m.a) ?: return null; val s = sma(c, m.b) ?: return null; clamp((f - s) / s / 0.03) }
            MetricKind.EMA -> { val e = ema(c, m.a) ?: return null; clamp((price - e) / e / 0.03) }
            MetricKind.RSI -> { val r = rsi(c, m.a) ?: return null; clamp((50 - r) / 20) }
            MetricKind.MACD -> { val h = macdHist(c, m.a, m.b) ?: return null; clamp(h / price / 0.005) }
            MetricKind.BOLLINGER -> { val p = bollingerPos(c, m.a) ?: return null; clamp((0.5 - p) * 2) }
            MetricKind.MOMENTO -> { if (c.size <= m.a) return null; clamp((price / c[c.size - 1 - m.a] - 1) / 0.05) }
            MetricKind.SUPORTE -> {
                if (c.size < m.a) return null
                val w = c.subList(c.size - m.a, c.size)
                val lo = w.min(); val hi = w.max()
                if (hi == lo) 0.0 else clamp((0.5 - (price - lo) / (hi - lo)) * 2)
            }
        }
        val other = m.mix?.let { vote(it, c) ?: return null } ?: return own
        // combinada: só vota quando as duas leituras apontam para o mesmo lado
        return if (own * other > 0) (own + other) / 2 else 0.0
    }

    fun votes(b: Brain, c: List<Double>): List<MetricVote> = metrics(b).mapNotNull { m -> vote(m, c)?.let { MetricVote(m, it, weight(b, m)) } }

    /**
     * A nota do gráfico agora (−1 a +1). null = faltam velas (precisa de pelo menos 4 métricas votando).
     * 1.9.0: com [style], as métricas do jeito do bot pesam inteiro e as do jeito oposto pesam [BotMind.OTHER_W].
     */
    fun score(b: Brain, c: List<Double>, style: BotStyle? = null): Double? {
        val v = votes(b, c)
        if (v.size < 4) return null
        val w = v.sumOf { it.weight * BotMind.styleWeight(style, it.metric) }
        return if (w == 0.0) null else v.sumOf { it.vote * it.weight * BotMind.styleWeight(style, it.metric) } / w
    }

    // ---------- aprender ----------

    /** Entrou numa compra: guarda como cada métrica votou. */
    fun onBuy(b: Brain, c: List<Double>): Brain = b.copy(entry = votes(b, c).associate { it.metric.id to it.vote })

    /** A troca fechou. [hit] = deu lucro. Quem votou a favor de uma compra boa ganha peso; quem votou a favor de uma ruim, perde. */
    fun onSell(b: Brain, hit: Boolean, rate: Double = LEARN): Brain {
        if (b.entry.isEmpty()) return b
        val sign = if (hit) 1.0 else -1.0
        val known = metrics(b).map { it.id }.toSet()
        val w = b.weights.toMutableMap()
        for ((id, v) in b.entry) if (id in known) w[id] = ((w[id] ?: 1.0) * (1 + rate * v * sign)).coerceIn(MIN_W, MAX_W)
        return b.copy(weights = w, entry = emptyMap())
    }

    // ---------- criar métricas próprias ----------

    /**
     * Vantagem de uma métrica nas velas passadas: retorno médio das [HORIZON] horas seguintes na direção do voto.
     * Positivo = ela aponta para o lado certo. null = poucas amostras.
     */
    fun edge(m: Metric, c: List<Double>): Double? {
        var sum = 0.0; var wsum = 0.0; var n = 0
        var i = WARMUP
        while (i + HORIZON < c.size) {
            val v = vote(m, c.subList(0, i + 1))
            if (v != null && abs(v) >= 0.2) {
                sum += v * (c[i + HORIZON] / c[i] - 1)
                wsum += abs(v); n++
            }
            i++
        }
        return if (n < MIN_SAMPLES || wsum == 0.0) null else sum / wsum
    }

    /** Vantagem que leva o peso de uma métrica ao máximo no estudo: 0,8% em 6 h. */
    const val STUDY_SCALE = 0.004

    /**
     * Estudar o gráfico: mede a vantagem de cada métrica nas velas passadas e aproxima o peso dela disso (metade do
     * caminho por vez). Métrica que vem apontando para o lado certo pesa mais; a que vem errando pesa pouco.
     * Sem isso, as métricas de tendência e as de reversão se anulam e a nota nunca sai do zero.
     */
    fun study(b: Brain, c: List<Double>): Brain {
        val w = b.weights.toMutableMap()
        for (m in metrics(b)) {
            val e = edge(m, c) ?: continue
            val target = (1 + e / STUDY_SCALE).coerceIn(MIN_W, MAX_W)
            w[m.id] = (((w[m.id] ?: 1.0) + target) / 2).coerceIn(MIN_W, MAX_W)
        }
        return b.copy(weights = w)
    }

    private fun random(r: Random, allowed: Set<MetricKind>? = null): Metric {
        val kinds = allowed?.takeIf { it.isNotEmpty() }?.let { a -> MetricKind.entries.filter { it in a } } ?: MetricKind.entries
        fun base(): Metric = when (kinds[r.nextInt(kinds.size)]) {
            MetricKind.TENDENCIA -> { val f = 5 + r.nextInt(20); Metric(MetricKind.TENDENCIA, f, f + 10 + r.nextInt(30), custom = true) }
            MetricKind.EMA -> Metric(MetricKind.EMA, 8 + r.nextInt(40), custom = true)
            MetricKind.RSI -> Metric(MetricKind.RSI, 6 + r.nextInt(20), custom = true)
            MetricKind.MACD -> { val f = 6 + r.nextInt(10); Metric(MetricKind.MACD, f, f + 8 + r.nextInt(18), custom = true) }
            MetricKind.BOLLINGER -> Metric(MetricKind.BOLLINGER, 10 + r.nextInt(30), custom = true)
            MetricKind.MOMENTO -> Metric(MetricKind.MOMENTO, 3 + r.nextInt(30), custom = true)
            MetricKind.SUPORTE -> Metric(MetricKind.SUPORTE, 12 + r.nextInt(44), custom = true)
        }
        val m = base()
        return if (r.nextInt(3) == 0) m.copy(mix = base().copy(custom = false)) else m
    }

    /**
     * Uma rodada de estudo e criação (no máximo uma por dia): descarta as métricas próprias que pararam de funcionar, sorteia
     * 12 candidatas, testa nas velas e guarda a melhor, se ela for melhor que o mínimo e que a pior das atuais.
     * Devolve o cérebro e a frase do que mudou (null = nada).
     */
    fun evolve(b: Brain, c: List<Double>, now: Long, seed: Long, allowed: Set<MetricKind>? = null): Pair<Brain, String?> {
        if (now - b.inventedAt < DAY_MS || c.size < WARMUP + HORIZON + MIN_SAMPLES) return b to null
        val said = ArrayList<String>()
        // 1) as que pararam de funcionar saem
        val kept = b.custom.filter { m -> (edge(m, c) ?: 0.0) > 0.0 }
        (b.custom - kept.toSet()).forEach { said.add("descartou \"${it.label}\" (parou de acertar)") }
        // 2) candidatas novas
        val r = Random(seed)
        val have = (CONVENTIONAL + kept).map { it.id }.toSet()
        val best = (0 until 12).map { random(r, allowed) }.filter { it.id !in have }.distinctBy { it.id }
            .mapNotNull { m -> edge(m, c)?.let { m to it } }.maxByOrNull { it.second }
        var custom = kept
        if (best != null && best.second >= MIN_EDGE) {
            if (custom.size < MAX_CUSTOM) { custom = custom + best.first; said.add("criou a métrica própria \"${best.first.label}\"") }
            else {
                val worst = custom.map { it to (edge(it, c) ?: 0.0) }.minByOrNull { it.second }!!
                if (best.second > worst.second) {
                    custom = custom - worst.first + best.first
                    said.add("trocou \"${worst.first.label}\" pela métrica própria \"${best.first.label}\"")
                }
            }
        }
        val ids = (CONVENTIONAL + custom).map { it.id }.toSet()
        // 3) estuda o gráfico: os pesos acompanham o que vem funcionando
        val out = study(b.copy(custom = custom, weights = b.weights.filterKeys { it in ids }, entry = b.entry.filterKeys { it in ids }, inventedAt = now), c)
        return out to said.takeIf { it.isNotEmpty() }?.joinToString(" e ")
    }

    // ---------- falar ----------

    /** 1.9.0: as duas métricas que mais puxaram a favor e a que mais puxou contra (para o diário). */
    fun pull(b: Brain, c: List<Double>, style: BotStyle?): Pair<List<String>, String?> {
        val v = votes(b, c).map { it to it.vote * it.weight * BotMind.styleWeight(style, it.metric) }
        val pro = v.filter { it.first.vote > 0.2 }.sortedByDescending { it.second }.take(2).map { it.first.metric.label }
        val con = v.filter { it.first.vote < -0.2 }.minByOrNull { it.second }?.first?.metric?.label
        return pro to con
    }

    /** 1.9.0: a métrica que mais ganhou peso e a que mais perdeu entre dois cérebros (o que o bot aprendeu na venda). */
    fun learned(before: Brain, after: Brain): String? {
        val all = metrics(after)
        val d = all.map { it to (weight(after, it) - weight(before, it)) }.filter { abs(it.second) > 1e-6 }
        if (d.isEmpty()) return null
        val up = d.filter { it.second > 0 }.maxByOrNull { it.second }?.first?.label
        val down = d.filter { it.second < 0 }.minByOrNull { it.second }?.first?.label
        return listOfNotNull(up?.let { "$it ganhou peso" }, down?.let { "$it perdeu peso" }).joinToString(", ").ifEmpty { null }
    }

    fun fmt(v: Double): String = (if (v >= 0) "+" else "−") + "%.2f".format(abs(v)).replace('.', ',')

    /** A leitura do gráfico em uma frase: a nota, quem puxa para cada lado e as métricas próprias. */
    fun speak(name: String, b: Brain, c: List<Double>, style: BotStyle? = null): String {
        val v = votes(b, c)
        val s = score(b, c, style) ?: return "$name ainda não tem velas suficientes para ler o gráfico."
        val side = when { s >= b.buyAt -> "a favor de comprar"; s <= b.sellAt -> "contra (hora de sair)"; else -> "neutro" }
        val pro = v.filter { it.vote > 0.2 }.maxByOrNull { it.vote * it.weight * BotMind.styleWeight(style, it.metric) }?.metric?.label
        val con = v.filter { it.vote < -0.2 }.minByOrNull { it.vote * it.weight * BotMind.styleWeight(style, it.metric) }?.metric?.label
        val own = if (b.custom.isEmpty()) "Ainda não criou métricas próprias." else "Métricas próprias: ${b.custom.joinToString("; ") { it.label }}."
        return "$name lê o gráfico: nota ${fmt(s)} ($side; compra em ${fmt(b.buyAt)}, vende em ${fmt(b.sellAt)})." +
            (pro?.let { " A favor: $it." } ?: "") + (con?.let { " Contra: $it." } ?: "") + " $own"
    }

    // ---------- guardar ----------

    private fun encodeMetric(m: Metric): JSONObject = JSONObject().put("k", m.kind.name).put("a", m.a).put("b", m.b).put("c", m.custom)
        .apply { m.mix?.let { put("m", encodeMetric(it)) } }

    private fun decodeMetric(o: JSONObject): Metric =
        Metric(MetricKind.valueOf(o.getString("k")), o.getInt("a"), o.optInt("b", 0), o.optBoolean("c", false), o.optJSONObject("m")?.let(::decodeMetric))

    private fun encodeMap(m: Map<String, Double>): JSONObject = JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }
    private fun decodeMap(o: JSONObject?): Map<String, Double> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, Double>()
        val it = o.keys()
        while (it.hasNext()) { val k = it.next(); out[k] = o.getDouble(k) }
        return out
    }

    fun encode(b: Brain): JSONObject = JSONObject()
        .put("w", encodeMap(b.weights)).put("e", encodeMap(b.entry))
        .put("c", JSONArray().apply { b.custom.forEach { put(encodeMetric(it)) } })
        .put("ba", b.buyAt).put("sa", b.sellAt).put("i", b.inventedAt)

    fun decode(o: JSONObject): Brain {
        val a = o.optJSONArray("c") ?: JSONArray()
        return Brain(
            weights = decodeMap(o.optJSONObject("w")),
            custom = (0 until a.length()).mapNotNull { i -> runCatching { decodeMetric(a.getJSONObject(i)) }.getOrNull() }.take(MAX_CUSTOM),
            buyAt = o.optDouble("ba", 0.25), sellAt = o.optDouble("sa", -0.20),
            entry = decodeMap(o.optJSONObject("e")), inventedAt = o.optLong("i"),
        )
    }
}
