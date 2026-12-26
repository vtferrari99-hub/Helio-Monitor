package com.coffeelabs.monitor.data

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * O jeito de cada bot (1.9.0). Poseidon e Hades têm sempre estilos opostos: um segue a tendência, o outro compra na queda.
 * O estilo vem do personagem e não muda, nem quando você troca a estratégia pela conversa.
 */
enum class BotStyle(
    val label: String, val hint: String,
    /** Tempo mínimo entre duas decisões. */
    val cooldownMs: Long = 3_600_000L,
    /** O alvo de ganho precisa ser pelo menos isto vezes o custo de ida e volta. */
    val costMargin: Double = 2.5,
) {
    TENDENCIA("segue a tendência", "compra quando o SOL já está subindo nos três tempos e sai quando a alta perde força"),
    REVERSAO("compra na queda", "compra quando o SOL caiu demais e tende a voltar, só com o mercado calmo, e sai na volta"),
    /** 1.11.0 (Hélio): sem crenças. Nenhuma métrica é a preferida, não há trava de clima nem de tempos; ele aprende errando. */
    LIVRE("autodidata, sem crenças", "opera rápido e várias vezes, começa pequeno e aumenta a aposta conforme ganha, e estuda os acertos e erros dos outros", cooldownMs = 900_000L, costMargin = 1.2),
    /** 1.11.0 (Athenas): guardiã. Usa todas as leituras com o mesmo peso e só entra com tudo a favor. */
    /** 1.13.0 (Dionísio): ousado. Compra cada queda em pedaços pequenos e vende cada pedaço que dá lucro depois do custo. */
    OUSADO("ousado, compra cada queda", "compra em pedaços pequenos a cada queda, vende cada pedaço assim que dá lucro depois dos custos da rede e do pool, e ensina os outros quando erra", cooldownMs = 900_000L, costMargin = 1.0),
    /** 1.15.0 (Apolo): faz previsões. Sem métricas prontas: aprende sozinho, com o preço cru, a prever a próxima hora. */
    PREVISAO("faz previsões", "aprende sozinho, só com o preço das últimas horas, a prever a próxima hora; compra quando prevê alta, sai rápido e troca lições com os outros", cooldownMs = 900_000L, costMargin = 1.0),
    /** 1.66.0 (Fanes): lê o mundo. Sem métrica pronta nem crença: aprende quanto cada leitura do mundo pesa e cria o próprio método. */
    MUNDO("lê o mundo", "olha o BTC, o ETH, o ouro, o dólar, o dinheiro nas stablecoins e o Fed, aprende sozinho quanto cada um pesa e cria o próprio método; opera BTC", cooldownMs = 3_600_000L, costMargin = 1.0),
    GUARDIA("conservadora", "só compra com o mercado calmo, todos os tempos sem queda e a nota bem alta; prefere ficar de fora a perder");

    /** As métricas que são do jeito dele (as outras ainda votam, com peso pequeno). */
    val own: Set<MetricKind>
        get() = when (this) {
            TENDENCIA -> BotMind.TREND
            REVERSAO -> BotMind.REVERSAL
            else -> MetricKind.entries.toSet()
        }
}

/** O clima do mercado agora. */
enum class Climate(val label: String) { ALTA("de alta"), BAIXA("de baixa"), LATERAL("lateral"), NERVOSO("nervoso") }

/**
 * Leitura do clima: [strength] = quanto o preço andou numa direção só nas últimas 48 h (0 = vai e volta, 1 = linha reta),
 * [movePct] = quanto andou nas 48 h, [volRatio] = agitação das últimas 24 h comparada ao normal dos dias anteriores.
 */
data class ClimateRead(val climate: Climate, val strength: Double, val movePct: Double, val volRatio: Double)

/** A tendência em cada tempo, de −1 (caindo) a +1 (subindo). null = faltam velas para aquele tempo. */
data class Frames(val h1: Double?, val h4: Double?, val d1: Double?)

/**
 * Custo real de uma troca no par SOL/USDC da rede Solana: a taxa do pool (lida do próprio pool quando o serviço informa),
 * o impacto no preço pelo tamanho da troca diante da liquidez do pool, a taxa da rede (em SOL) e uma folga para o preço
 * andar entre a decisão e a troca. Valores em % de cada lado (compra ou venda).
 */
data class TradeCost(
    val poolFeePct: Double = BotMind.DEFAULT_POOL_FEE_PCT,
    /** Liquidez do pool em dólar (null = o serviço não informou: uso um impacto fixo de [BotMind.UNKNOWN_IMPACT_PCT]). */
    val reserveUsd: Double? = null,
    val networkSol: Double = BotMind.NETWORK_SOL,
    val bufferPct: Double = BotMind.BUFFER_PCT,
    /** true = taxa e liquidez lidas do pool agora; false = estimativa padrão. */
    val fromPool: Boolean = false,
) {
    fun impactPct(sizeUsd: Double): Double = reserveUsd?.takeIf { it > 0 }?.let { sizeUsd / (it / 2) * 100 } ?: BotMind.UNKNOWN_IMPACT_PCT

    /** Custo de um lado (compra ou venda), em %. */
    fun sidePct(sizeUsd: Double, priceUsd: Double): Double {
        val net = if (sizeUsd > 0 && priceUsd > 0) networkSol * priceUsd / sizeUsd * 100 else 0.0
        return poolFeePct + impactPct(sizeUsd) + bufferPct + net
    }

    /** Custo de ida e volta (comprar e vender), em %. */
    fun roundTripPct(sizeUsd: Double, priceUsd: Double): Double = 2 * sidePct(sizeUsd, priceUsd)
}

/** Pode entrar? [block] = por que esperou (null = pode). [why] = a explicação para o diário. */
data class EntryCheck(val ok: Boolean, val block: String?, val why: String)

/**
 * A cabeça dos bots da arena (1.9.0). Lógica pura, testada. Só lê fechamentos de velas de 1 h.
 *
 * - Estilos opostos: Poseidon segue a tendência; Hades compra na queda. As métricas do jeito de cada um pesam inteiro;
 *   as do jeito oposto pesam [OTHER_W]. As métricas próprias que cada um cria são só do jeito dele.
 * - Vários tempos: 1 h, 4 h (velas de 1 h juntadas de 4 em 4) e 1 dia (de 24 em 24). Poseidon só compra com o 4 h a favor
 *   e o 1 dia sem estar de baixa; Hades não compra com o 4 h ou o 1 dia caindo forte.
 * - Clima: de alta, de baixa, lateral ou nervoso. Poseidon só compra com clima de alta e sai se virar de baixa; Hades
 *   compra em clima lateral ou de alta, e espera no de baixa e no nervoso. Ficar parado também é decisão.
 * - Custo real: só entra se o alvo de ganho pagar o custo de ida e volta com folga ([COST_MARGIN] vezes).
 * - Diário: cada compra, venda e espera vira uma frase com o porquê.
 * Isto é treino com dinheiro fictício. Acertar no passado não garante o futuro.
 */
object BotMind {
    val TREND = setOf(MetricKind.TENDENCIA, MetricKind.EMA, MetricKind.MACD, MetricKind.MOMENTO)
    val REVERSAL = setOf(MetricKind.RSI, MetricKind.BOLLINGER, MetricKind.SUPORTE)

    /** Peso das métricas do jeito oposto. */
    const val OTHER_W = 0.25

    /** Taxa padrão do pool quando o serviço não informa (a do pool padrão da Raydium). */
    const val DEFAULT_POOL_FEE_PCT = 0.25
    /** Impacto no preço quando a liquidez do pool não veio. */
    const val UNKNOWN_IMPACT_PCT = 0.10
    /** Taxa da rede por troca: 5.000 lamports da assinatura + prioridade estimada. */
    const val NETWORK_SOL = 0.00002
    /** Folga para o preço andar entre a decisão e a troca. */
    const val BUFFER_PCT = 0.05
    /** O alvo de ganho precisa ser pelo menos isto vezes o custo de ida e volta. */
    const val COST_MARGIN = 2.5

    /** Velas de 1 h para ler o clima (48 h em velas de 4 h, mais folga). */
    const val CLIMATE_MIN = 72
    /** Força mínima para dizer que há tendência. */
    const val TREND_STRENGTH = 0.30
    /** Quanto o preço precisa ter andado em 48 h para contar como alta ou baixa: 1%. */
    const val TREND_MOVE = 0.01
    /** Agitação de 24 h acima disto vezes o normal = nervoso. */
    const val NERVOUS = 1.8
    /** Velas de 1 h que os bots usavam antes da 1.9.0 (a posição aberta antes dela sai do jeito antigo). */
    const val LEGACY_CANDLES = 150

    // ---------- 1.11.0: Hélio aumenta a aposta com a confiança ----------

    /** Hélio começa apostando 2% do que tem. */
    const val FREE_START = 0.02
    /** Cada +1% de lucro já fechado soma 2 pontos à aposta; no prejuízo, volta ao começo. */
    const val FREE_STEP = 0.02
    /** Três erros seguidos cortam a aposta pela metade. */
    const val FREE_COOL = 3

    /**
     * Quanto Hélio aposta na próxima compra: uma fatia do que ele tem ([equity]) que cresce com o lucro já fechado
     * ([realizedPct], em % do dinheiro inicial) e encolhe depois de [FREE_COOL] erros seguidos ([streak] negativo).
     * Sem teto fixo: o limite é o caixa dele.
     */
    fun freeSize(equity: Double, realizedPct: Double, streak: Int): Double {
        var share = (FREE_START + FREE_STEP * realizedPct.coerceAtLeast(0.0)).coerceAtMost(1.0)
        if (streak <= -FREE_COOL) share /= 2
        return (equity * share).coerceAtLeast(BotStrategy.MIN_BUY_USDC)
    }

    /** Meta da Athenas: pelo menos 1% ao mês. */
    const val MONTH_GOAL_PCT = 1.0

    /** Peso extra de uma métrica no estilo [style] (1 = do jeito dele). */
    fun styleWeight(style: BotStyle?, m: Metric): Double = if (style == null || m.kind in style.own) 1.0 else OTHER_W

    // ---------- tempos ----------

    /** Fechamentos em velas de [k] horas, montados de trás para frente (a última vela maior termina na última de 1 h). */
    fun resample(closes: List<Double>, k: Int): List<Double> {
        if (k <= 1) return closes
        val n = closes.size / k
        return (0 until n).map { g -> closes[closes.size - 1 - (n - 1 - g) * k] }
    }

    private fun trend(c: List<Double>, fast: Int, slow: Int, scale: Double): Double? {
        val f = BotAnalysis.sma(c, fast) ?: return null
        val s = BotAnalysis.sma(c, slow) ?: return null
        if (s <= 0) return null
        return ((f - s) / s / scale).coerceIn(-1.0, 1.0)
    }

    /** Tendência em 1 h (médias 20/50), 4 h (6/18 velas de 4 h) e 1 dia (3/10 velas de 1 dia). */
    fun frames(closes: List<Double>): Frames = Frames(
        h1 = trend(closes, 20, 50, 0.03),
        h4 = trend(resample(closes, 4), 6, 18, 0.04),
        d1 = trend(resample(closes, 24), 3, 10, 0.06),
    )

    // ---------- clima ----------

    private fun stdevReturns(c: List<Double>): Double? {
        if (c.size < 3) return null
        val r = (1 until c.size).map { ln(c[it] / c[it - 1]) }
        val m = r.average()
        return sqrt(r.sumOf { (it - m) * (it - m) } / r.size)
    }

    /** O clima agora. null = faltam velas ([CLIMATE_MIN]). */
    fun climate(closes: List<Double>): ClimateRead? {
        if (closes.size < CLIMATE_MIN || closes.any { it <= 0 }) return null
        val h4 = resample(closes, 4).takeLast(13)
        val path = (1 until h4.size).sumOf { abs(h4[it] - h4[it - 1]) }
        val move = h4.last() / h4.first() - 1
        val strength = if (path == 0.0) 0.0 else abs(h4.last() - h4.first()) / path
        // agitação: desvio dos retornos das últimas 24 h contra a mediana dos dias anteriores
        val now = stdevReturns(closes.takeLast(25)) ?: 0.0
        val past = ArrayList<Double>()
        var end = closes.size - 24
        while (end - 25 >= 0) { stdevReturns(closes.subList(end - 25, end))?.let { past.add(it) }; end -= 24 }
        val normal = past.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
        val ratio = if (past.size < 3 || normal <= 0) 1.0 else now / normal
        val c = when {
            ratio >= NERVOUS -> Climate.NERVOSO
            strength >= TREND_STRENGTH && move >= TREND_MOVE -> Climate.ALTA
            strength >= TREND_STRENGTH && move <= -TREND_MOVE -> Climate.BAIXA
            else -> Climate.LATERAL
        }
        return ClimateRead(c, strength, move * 100, ratio)
    }

    // ---------- entrar e sair ----------

    /**
     * Pode comprar agora no estilo [style]? Confere o clima, os três tempos e o custo contra o alvo de ganho [tpPct].
     * [sizeUsd] = quanto a compra gasta.
     */
    fun check(style: BotStyle, closes: List<Double>, priceUsd: Double, tpPct: Double?, sizeUsd: Double, cost: TradeCost): EntryCheck {
        val cl = climate(closes) ?: return EntryCheck(false, "faltam velas para ler o clima (precisa de $CLIMATE_MIN horas)", "")
        val fr = frames(closes)
        val rt = cost.roundTripPct(sizeUsd, priceUsd)
        val block = when (style) {
            BotStyle.TENDENCIA -> when {
                cl.climate != Climate.ALTA -> "o clima está ${cl.climate.label} e ele só entra em alta"
                fr.h4 == null -> "faltam velas para o gráfico de 4 h"
                fr.h4 <= 0 -> "o gráfico de 4 h não confirma a alta"
                fr.d1 != null && fr.d1 < -0.2 -> "o gráfico de 1 dia está de baixa"
                else -> null
            }
            BotStyle.REVERSAO -> when {
                cl.climate == Climate.NERVOSO -> "o mercado está nervoso e ele espera acalmar"
                cl.climate == Climate.BAIXA -> "o clima está de baixa (comprar queda numa queda forte é pegar faca caindo)"
                fr.h4 != null && fr.h4 < -0.5 -> "o gráfico de 4 h está caindo forte"
                fr.d1 != null && fr.d1 < -0.5 -> "o gráfico de 1 dia está caindo forte"
                else -> null
            }
            // Hélio não tem crença nenhuma sobre clima ou tempos: só não entra em troca que já nasce perdendo para o custo
            BotStyle.LIVRE -> null
            // Dionísio decide pelas quedas e pelos pedaços dele (regra própria), não por aqui
            BotStyle.OUSADO -> null
            // Apolo decide pelas previsões dele (regra própria), não por aqui
            BotStyle.PREVISAO -> null
            // Fanes decide pela leitura do mundo (regra própria), não por aqui
            BotStyle.MUNDO -> null
            BotStyle.GUARDIA -> when {
                cl.climate == Climate.NERVOSO -> "o mercado está nervoso e ela não arrisca"
                cl.climate == Climate.BAIXA -> "o clima está de baixa e ela protege o caixa"
                fr.h4 == null -> "faltam velas para o gráfico de 4 h"
                fr.h4 < -0.15 -> "o gráfico de 4 h está caindo"
                fr.d1 != null && fr.d1 < 0 -> "o gráfico de 1 dia não está a favor"
                else -> null
            }
        } ?: if (tpPct != null && tpPct < style.costMargin * rt) "o alvo de +${pct(tpPct)} não paga o custo de ida e volta (${pct(rt)}) com folga" else null
        val why = "estilo ${style.label}; clima ${cl.climate.label}; ${speakFrames(fr)}; custo de ida e volta ~${pct(rt)}" +
            (tpPct?.let { " contra o alvo de +${pct(it)}" } ?: "")
        return EntryCheck(block == null, block, why)
    }

    /** Poseidon sai se o clima virar de baixa (a alta quebrou). Hades sai pelo alvo, pela perda ou pela nota. */
    fun exitWhy(style: BotStyle, closes: List<Double>): String? {
        val cl = climate(closes)?.climate
        return when {
            style == BotStyle.TENDENCIA && cl == Climate.BAIXA -> "o clima virou de baixa (a alta quebrou)"
            // Athenas sai na frente: clima de baixa ou mercado nervoso
            style == BotStyle.GUARDIA && cl == Climate.BAIXA -> "o clima virou de baixa e ela protege o caixa"
            style == BotStyle.GUARDIA && cl == Climate.NERVOSO -> "o mercado ficou nervoso e ela protege o caixa"
            else -> null
        }
    }

    // ---------- falar ----------

    fun pct(v: Double): String = "%.2f".format(v).replace('.', ',') + "%"

    private fun arrow(v: Double?): String = when {
        v == null -> "?"
        v > 0.15 -> "subindo"
        v < -0.15 -> "caindo"
        else -> "de lado"
    }

    fun speakFrames(f: Frames): String = "1 h ${arrow(f.h1)}, 4 h ${arrow(f.h4)}, 1 dia ${arrow(f.d1)}"

    private fun sign(v: Double?): String = when {
        v == null -> "·"
        v > 0.15 -> "↑"
        v < -0.15 -> "↓"
        else -> "→"
    }

    /** 1.9.1: o clima e os tempos numa linha curta, para a tela limpa ("Clima de baixa · 1 h ↓ · 4 h ↓ · 1 d ↑"). */
    fun compact(closes: List<Double>): String? {
        val cl = climate(closes) ?: return null
        val f = frames(closes)
        return "Clima ${cl.climate.label} · 1 h ${sign(f.h1)} · 4 h ${sign(f.h4)} · 1 d ${sign(f.d1)}"
    }

    /** O que um bot vê agora, em uma frase (para a tela). */
    fun speak(name: String, style: BotStyle, closes: List<Double>): String {
        val cl = climate(closes) ?: return "$name (${style.label}) ainda não tem velas para ler o clima."
        val agit = if (cl.volRatio >= 1.3) ", agitação ${"%.1f".format(cl.volRatio).replace('.', ',')}× o normal" else ""
        return "$name (${style.label}): clima ${cl.climate.label} (48 h ${WalletLogic.signed(cl.movePct)}$agit); ${speakFrames(frames(closes))}."
    }

    /** O custo em uma frase, para [sizeUsd]. */
    fun speakCost(cost: TradeCost, sizeUsd: Double, priceUsd: Double): String {
        val pool = if (cost.fromPool) "taxa do pool ${pct(cost.poolFeePct)}" else "taxa do pool estimada em ${pct(cost.poolFeePct)}"
        val liq = cost.reserveUsd?.takeIf { it > 0 }?.let { "liquidez de ${WalletLogic.usdc(it)}" } ?: "liquidez não informada"
        return "Custo de ida e volta para ${WalletLogic.usdc(sizeUsd)}: ~${pct(cost.roundTripPct(sizeUsd, priceUsd))} ($pool, $liq, rede ~${"%.5f".format(cost.networkSol).replace('.', ',')} SOL por troca)."
    }
}
