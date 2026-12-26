package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs

/**
 * Estratégias do bot (1.7.0): bots que você cria pela conversa ("compra 10 usdc de sol quando cair 5%") e que
 * COMPRAM e VENDEM SOL com o seu USDC, sempre dentro dos seus limites em reais. Lógica pura (sem Android), testada.
 *
 * Como cada uma decide (velas de 1 hora da Coinbase, as mesmas do gráfico):
 *  - QUEDA: compra quando o preço cai X% da referência; vendida a posição, a referência vira o preço da venda e ela recomeça.
 *  - PARTES: compra um valor fixo de tempos em tempos (todo dia, toda semana, a cada N horas), até o máximo de compras.
 *  - RSI: compra quando o RSI (14) cruza para baixo da linha de compra; vende quando cruza para cima da de venda.
 *  - MEDIAS: compra quando a média curta cruza para cima da longa; vende quando cruza para baixo.
 *  - FAIXA: compra abaixo de um preço; vende acima de outro; repete.
 * Em todas, a venda também sai no % de ganho ou de perda sobre o preço médio das compras, se você pôr.
 *
 * Segurança: a estratégia nasce em TREINO (dinheiro de mentira, só anota no diário). Valendo, ela só PREPARA a troca
 * e avisa: quem troca é você, com a digital, e a troca passa pelas mesmas conferências da aba Trocar.
 * O passado (o teste nas velas) não garante o futuro.
 */
enum class StratKind(val label: String, val hint: String) {
    QUEDA("Comprar na queda", "compra quando o preço cai"),
    PARTES("Comprar em partes", "compra um pouco de tempos em tempos"),
    RSI("RSI", "compra com o RSI baixo, vende com ele alto"),
    MEDIAS("Médias", "segue o cruzamento das médias"),
    FAIXA("Faixa de preço", "compra embaixo, vende em cima"),
    /** 1.8.2: lê o gráfico (médias, RSI, MACD, Bollinger, momento, suporte) e as métricas que o próprio bot cria. */
    ANALISE("Análise do gráfico", "lê médias, RSI, MACD e Bollinger, aprende e cria métricas"),
}

/** O que a estratégia já comprou e ainda tem. [usdcSpent] em dólar (USDC). */
data class StratPosition(val lamports: Long = 0, val usdcSpent: Double = 0.0) {
    val sol: Double get() = lamports / 1e9
    /** Preço médio das compras, em dólar. null = sem posição. */
    val avgUsd: Double? get() = if (lamports > 0) usdcSpent / sol else null
}

/** Hora de comprar ou vender. [amount] = unidades de USDC (compra) ou lamports (venda). */
data class StratSignal(val buy: Boolean, val amount: Long, val priceUsd: Double, val at: Long, val why: String)

data class Strategy(
    val id: String,
    val kind: StratKind,
    /** Quanto USDC cada compra gasta. */
    val buyUsdc: Double,
    val dropPct: Double? = null,
    val refUsd: Double? = null,
    val everyHours: Int? = null,
    val rsiBuy: Double? = null,
    val rsiSell: Double? = null,
    val fast: Int? = null,
    val slow: Int? = null,
    val buyBelow: Double? = null,
    val sellAbove: Double? = null,
    /** Vende a posição se subir X% sobre o preço médio. */
    val takeProfitPct: Double? = null,
    /** Vende a posição se cair X% sobre o preço médio. */
    val stopPct: Double? = null,
    val maxBuys: Int = 3,
    /** true = treino (dinheiro de mentira). Valendo pede a digital. */
    val paper: Boolean = true,
    val active: Boolean = true,
    val createdAt: Long = 0,
    val position: StratPosition = StratPosition(),
    val buys: Int = 0,
    val lastBuyAt: Long = 0,
    val lastSignalAt: Long = 0,
    /** Valendo: sinal esperando a sua digital. */
    val pending: StratSignal? = null,
    /** Treino: resultado acumulado das vendas, em dólar. */
    val paperProfitUsd: Double = 0.0,
    // ---- 1.8.0: chat Bots training. O bot só sobe para a Wallet depois de passar nos critérios do treino ----
    /** Desde quando está no treino atual (0 = desde [createdAt]). */
    val trainSince: Long = 0,
    /** Vendas fechadas no treino atual. */
    val paperSells: Int = 0,
    /** Pior venda do treino, em % sobre o que ela custou (0 = nenhuma perda). */
    val paperWorstSellPct: Double = 0.0,
    /** Maior alta do valor do treino, em % do dinheiro do bot. */
    val paperPeakPct: Double = 0.0,
    /** Maior queda do valor do treino a partir de uma alta, em pontos de % do dinheiro do bot (0 ou negativo). */
    val paperWorstDdPct: Double = 0.0,
    /** true = passou no treino e foi subido para a Wallet (com a digital). Só estes aparecem na Wallet. */
    val promoted: Boolean = false,
    /** Já avisou que passou nos critérios (um aviso por treino). */
    val gateNotified: Boolean = false,
    /** 1.8.2: o que o bot de análise do gráfico aprendeu (pesos das métricas e as que ele criou). null nos outros tipos. */
    val brain: Brain? = null,
    /**
     * 1.9.0: o jeito do bot (Poseidon segue a tendência; Hades compra na queda). Com ele, a compra só sai com o clima,
     * os três tempos (1 h, 4 h, 1 dia) e o custo real a favor ([BotMind.check]). null = bot sem jeito (os de antes).
     */
    val style: BotStyle? = null,
    /** 1.9.0: quando o bot aprendeu o jeito. A posição aberta antes disso sai pelas regras antigas, sem mudar nada nela. */
    val styleSince: Long = 0,
)

/** Um critério do treino: o que é pedido, se já passou e como está agora. */
data class GateCheck(val label: String, val ok: Boolean, val now: String)

/** Os critérios do treino juntos. [ready] = pode subir para a Wallet. */
data class Gate(val ready: Boolean, val checks: List<GateCheck>)

/** Resultado do teste nas velas passadas. */
data class Backtest(
    val days: Double,
    val buys: Int,
    val sells: Int,
    /** Resultado da estratégia sobre o dinheiro que ela usaria, em %. */
    val botPct: Double,
    /** O que teria acontecido só segurando SOL no mesmo tempo, em %. */
    val holdPct: Double,
    /** Maior queda do valor no caminho, em %. */
    val worstPct: Double,
)

/** Rascunho vindo da conversa (qualquer campo pode faltar). */
data class StratDraft(
    val kind: StratKind?,
    val buyUsdc: Double? = null,
    val dropPct: Double? = null,
    val everyHours: Int? = null,
    val rsiBuy: Double? = null,
    val rsiSell: Double? = null,
    val fast: Int? = null,
    val slow: Int? = null,
    val buyBelow: Double? = null,
    val sellAbove: Double? = null,
    val takeProfitPct: Double? = null,
    val stopPct: Double? = null,
    val maxBuys: Int? = null,
)

object BotStrategy {
    const val MAX_STRATEGIES = 3
    /** Uma decisão por hora, no máximo (a vela de 1 h fecha uma vez por hora). */
    const val COOLDOWN_MS = 3_600_000L
    /** Sinal valendo que você não confirmou em 2 h perde a validade: o preço já é outro. */
    const val PENDING_MAX_MS = 2 * 3_600_000L
    /** Custo estimado por troca no treino e no teste (taxa da Jupiter/rota + derrapagem). */
    const val FEE = 0.003
    const val MIN_BUY_USDC = 1.0
    const val MAX_BUY_USDC = 10_000.0
    const val RSI_N = 14

    /** Velas de que cada uma precisa antes da primeira decisão. */
    fun warmup(s: Strategy): Int = when (s.kind) {
        StratKind.ANALISE -> BotAnalysis.WARMUP
        StratKind.RSI -> RSI_N + 2
        StratKind.MEDIAS -> (s.slow ?: 50) + 2
        else -> 1
    }

    /** Confere os campos. null = tudo certo. */
    fun problem(s: Strategy): String? {
        if (s.buyUsdc < MIN_BUY_USDC || s.buyUsdc > MAX_BUY_USDC) return "O valor de cada compra vai de 1 a 10.000 USDC."
        if (s.maxBuys !in 1..50) return "O máximo de compras vai de 1 a 50."
        s.takeProfitPct?.let { if (it < 0.5 || it > 100) return "O % de ganho vai de 0,5 a 100." }
        s.stopPct?.let { if (it < 0.5 || it > 50) return "O % de perda vai de 0,5 a 50." }
        return when (s.kind) {
            StratKind.QUEDA -> when {
                s.dropPct == null || s.dropPct < 0.5 || s.dropPct > 50 -> "Diga quanto o preço precisa cair (0,5 a 50%)."
                s.refUsd == null || s.refUsd <= 0 -> "Falta o preço de referência (o de agora serve)."
                else -> null
            }
            StratKind.ANALISE -> if (s.brain == null) "Falta o cérebro da análise do gráfico." else null
            StratKind.PARTES -> if (s.everyHours == null || s.everyHours < 1 || s.everyHours > 24 * 31) "Diga de quanto em quanto tempo comprar (de 1 hora a 31 dias)." else null
            StratKind.RSI -> when {
                s.rsiBuy == null || s.rsiSell == null -> "Faltam as linhas do RSI (ex.: compra abaixo de 30, vende acima de 70)."
                s.rsiBuy < 5 || s.rsiSell > 95 || s.rsiBuy >= s.rsiSell -> "A linha de compra do RSI precisa ficar abaixo da de venda (entre 5 e 95)."
                else -> null
            }
            StratKind.MEDIAS -> when {
                s.fast == null || s.slow == null -> "Faltam as duas médias (ex.: 20 e 50)."
                s.fast < 2 || s.slow > 100 || s.fast >= s.slow -> "A média curta precisa ser menor que a longa (de 2 a 100 velas)."
                else -> null
            }
            StratKind.FAIXA -> when {
                s.buyBelow == null || s.sellAbove == null -> "Faltam os dois preços (compra abaixo de X, vende acima de Y)."
                s.buyBelow <= 0 || s.buyBelow >= s.sellAbove -> "O preço de compra precisa ficar abaixo do de venda."
                else -> null
            }
        }
    }

    /** A estratégia em uma frase (para a tela, o diário e a fala do Hélio). */
    fun describe(s: Strategy): String {
        val buy = "compra ${WalletLogic.usdc(s.buyUsdc)} de SOL"
        val core = when (s.kind) {
            StratKind.QUEDA -> "$buy se cair ${pct(s.dropPct)} de ${s.refUsd?.let { WalletLogic.usdc(it) } ?: "agora"}"
            StratKind.ANALISE -> "$buy quando a análise do gráfico fica a favor (${BotAnalysis.CONVENTIONAL.size} métricas convencionais" +
                (s.brain?.custom?.size?.takeIf { it > 0 }?.let { " e $it ${if (it == 1) "própria" else "próprias"}" } ?: "") + ") e vende quando ela vira contra"
            StratKind.PARTES -> "$buy ${every(s.everyHours)}"
            StratKind.RSI -> "$buy com o RSI abaixo de ${num(s.rsiBuy)} e vende acima de ${num(s.rsiSell)}"
            StratKind.MEDIAS -> "$buy quando a média de ${s.fast} cruza para cima a de ${s.slow}, vende no cruzamento para baixo"
            StratKind.FAIXA -> "$buy abaixo de ${s.buyBelow?.let { WalletLogic.usdc(it) }} e vende acima de ${s.sellAbove?.let { WalletLogic.usdc(it) }}"
        }
        val exits = listOfNotNull(s.takeProfitPct?.let { "vende com +${pct(it)}" }, s.stopPct?.let { "ou com −${pct(it)}" }).joinToString(" ")
        val cap = "até ${s.maxBuys} ${if (s.maxBuys == 1) "compra" else "compras"}"
        return listOf(core, exits, cap).filter { it.isNotBlank() }.joinToString("; ").replaceFirstChar { it.uppercase() } + "."
    }

    fun every(h: Int?): String = when (h) {
        null -> "de tempos em tempos"
        24 -> "todo dia"
        168 -> "toda semana"
        else -> if (h % 24 == 0) "a cada ${h / 24} dias" else "a cada $h ${if (h == 1) "hora" else "horas"}"
    }

    private fun pct(v: Double?): String = v?.let { (if (it == Math.floor(it)) "%.0f" else "%.1f").format(it).replace('.', ',') + "%" } ?: "?"
    private fun num(v: Double?): String = v?.let { if (it == Math.floor(it)) "%.0f".format(it) else "%.1f".format(it).replace('.', ',') } ?: "?"

    /**
     * Decide agora. [closes] e [times] = velas de 1 hora fechadas (a mais nova no fim), [price] = preço de agora.
     * Devolve o sinal (ou null). Não muda nada: quem aplica é [afterBuy] / [afterSell].
     */
    fun decide(s: Strategy, closes: List<Double>, price: Double, now: Long, cost: TradeCost = TradeCost(), filters: Boolean = true): StratSignal? {
        if (!s.active || s.pending != null) return null
        if (price <= 0 || price.isNaN() || price.isInfinite()) return null
        if (now - s.lastSignalAt < (s.style?.cooldownMs ?: COOLDOWN_MS)) return null
        if (closes.size < warmup(s)) return null
        val pos = s.position
        // 1) vender o que a estratégia comprou
        if (pos.lamports > 0) {
            val avg = pos.avgUsd!!
            // 1.9.0: posição aberta antes de o bot aprender o jeito sai exatamente como sairia antes (mesmas velas, mesma nota)
            val legacy = legacy(s)
            val seen = if (legacy) closes.takeLast(BotMind.LEGACY_CANDLES) else closes
            val st = if (legacy) null else s.style
            val sc = if (s.kind == StratKind.ANALISE && s.brain != null) BotAnalysis.score(s.brain, seen, st) else null
            val why = when {
                s.takeProfitPct != null && price >= avg * (1 + s.takeProfitPct / 100) -> "subiu ${pct(s.takeProfitPct)} sobre o preço médio"
                s.stopPct != null && price <= avg * (1 - s.stopPct / 100) -> "caiu ${pct(s.stopPct)} sobre o preço médio"
                st != null && BotMind.exitWhy(st, closes) != null -> BotMind.exitWhy(st, closes)
                s.kind == StratKind.ANALISE && s.brain != null && (sc ?: 0.0) <= s.brain.sellAt ->
                    "a análise do gráfico virou contra (nota ${BotAnalysis.fmt(sc ?: 0.0)})"
                s.kind == StratKind.RSI && crossedUp(rsiPair(closes), s.rsiSell!!) -> "o RSI passou de ${num(s.rsiSell)}"
                s.kind == StratKind.MEDIAS && crossDown(closes, s.fast!!, s.slow!!) -> "a média de ${s.fast} cruzou para baixo a de ${s.slow}"
                s.kind == StratKind.FAIXA && price >= s.sellAbove!! -> "o preço passou de ${WalletLogic.usdc(s.sellAbove)}"
                else -> null
            }
            if (why != null) return StratSignal(false, pos.lamports, price, now, why)
        }
        // 2) comprar
        if (s.buys >= s.maxBuys) return null
        val usdcUnits = (s.buyUsdc * 1e6).toLong()
        val why = when (s.kind) {
            StratKind.QUEDA -> if (pos.lamports == 0L && s.refUsd != null && price <= s.refUsd * (1 - s.dropPct!! / 100)) "caiu ${pct(s.dropPct)} da referência" else null
            StratKind.ANALISE -> s.brain?.let { b -> BotAnalysis.score(b, closes, s.style)?.takeIf { (pos.lamports == 0L || s.style == BotStyle.LIVRE) && it >= b.buyAt }?.let { "a análise do gráfico ficou a favor (nota ${BotAnalysis.fmt(it)})" } }
            StratKind.PARTES -> if (now - s.lastBuyAt >= s.everyHours!! * 3_600_000L) "chegou a hora da compra (${every(s.everyHours)})" else null
            StratKind.RSI -> if (crossedDown(rsiPair(closes), s.rsiBuy!!)) "o RSI ficou abaixo de ${num(s.rsiBuy)}" else null
            StratKind.MEDIAS -> if (pos.lamports == 0L && crossUp(closes, s.fast!!, s.slow!!)) "a média de ${s.fast} cruzou para cima a de ${s.slow}" else null
            StratKind.FAIXA -> if (pos.lamports == 0L && price <= s.buyBelow!!) "o preço ficou abaixo de ${WalletLogic.usdc(s.buyBelow)}" else null
        }
        if (why == null) return null
        // 1.9.0: com jeito, a compra só sai com o clima, os três tempos e o custo a favor; senão ele espera
        if (filters && s.style != null && !BotMind.check(s.style, closes, price, s.takeProfitPct, s.buyUsdc, cost).ok) return null
        return StratSignal(true, usdcUnits, price, now, why)
    }

    /** 1.9.0: a posição aberta é de antes de o bot aprender o jeito? (sai pelas regras antigas) */
    fun legacy(s: Strategy): Boolean = s.style != null && s.styleSince > 0 && s.position.lamports > 0 && s.lastBuyAt < s.styleSince

    /** 1.9.0: custo de um lado da troca, em fração. Posição de antes do jeito (e bot sem jeito) usam o custo fixo [FEE]. */
    fun fee(s: Strategy, sizeUsd: Double, priceUsd: Double, cost: TradeCost): Double =
        if (s.style == null || legacy(s)) FEE else cost.sidePct(sizeUsd, priceUsd) / 100

    /**
     * 1.8.2: o bot de análise aprende com o treino. Na compra, guarda como cada métrica votou; na venda, as que votaram
     * certo ganham peso e as que erraram perdem. [after] = a estratégia já com a troca aplicada; [hit] = a venda deu lucro.
     */
    fun learn(after: Strategy, sig: StratSignal, closes: List<Double>, hit: Boolean): Strategy {
        val b = after.brain ?: return after
        return after.copy(brain = if (sig.buy) BotAnalysis.onBuy(b, closes) else BotAnalysis.onSell(b, hit))
    }

    /** Compra feita (de verdade ou no treino): soma na posição. */
    fun afterBuy(s: Strategy, solLamports: Long, usdcSpent: Double, at: Long): Strategy =
        s.copy(
            position = StratPosition(s.position.lamports + solLamports, s.position.usdcSpent + usdcSpent),
            buys = s.buys + 1, lastBuyAt = at, lastSignalAt = at, pending = null,
        )

    // ---------- 1.8.0: critérios para sair do treino ----------

    /** Treino mínimo: 14 dias. */
    const val GATE_DAYS = 14
    /** Pelo menos 6 vendas fechadas (6 idas e voltas). */
    const val GATE_SELLS = 6
    /** Lucro já realizado de pelo menos +5% sobre o dinheiro do bot. */
    const val GATE_PROFIT_PCT = 5.0
    /** Queda do valor no caminho de no máximo 2 pontos de %. */
    const val GATE_MAX_DD_PCT = 2.0
    /** Nenhuma venda com perda maior que 1%. */
    const val GATE_MAX_SELL_LOSS_PCT = 1.0
    /** No teste nas velas passadas: resultado positivo e queda no caminho de no máximo 3%. */
    const val GATE_BT_MAX_DD_PCT = 3.0

    /** O dinheiro do bot (todas as compras juntas), em dólar. */
    fun capital(s: Strategy): Double = s.buyUsdc * s.maxBuys

    /** Valor do treino agora, em % do dinheiro do bot: o já realizado + o que a posição aberta daria vendida agora. */
    fun paperValuePct(s: Strategy, priceUsd: Double): Double {
        val open = if (s.position.lamports > 0) s.position.sol * priceUsd * (1 - FEE) - s.position.usdcSpent else 0.0
        return (s.paperProfitUsd + open) / capital(s) * 100
    }

    /** Anota a maior alta e a maior queda do valor do treino com o preço de agora. Só mexe no treino. */
    fun trackPaper(s: Strategy, priceUsd: Double): Strategy {
        if (!s.paper || priceUsd.isNaN() || priceUsd <= 0) return s
        val v = paperValuePct(s, priceUsd)
        val peak = maxOf(s.paperPeakPct, v)
        val dd = minOf(s.paperWorstDdPct, v - peak)
        return if (peak == s.paperPeakPct && dd == s.paperWorstDdPct) s else s.copy(paperPeakPct = peak, paperWorstDdPct = dd)
    }

    /** Começa um treino do zero (bot novo ou que voltou da Wallet). */
    fun restartTraining(s: Strategy, now: Long): Strategy = s.copy(
        paper = true, promoted = false, pending = null, position = StratPosition(), buys = 0, lastBuyAt = 0,
        paperProfitUsd = 0.0, trainSince = now, paperSells = 0, paperWorstSellPct = 0.0, paperPeakPct = 0.0, paperWorstDdPct = 0.0,
        gateNotified = false,
    )

    private fun pctTxt(v: Double) = WalletLogic.signed(v)

    /**
     * Os critérios para o bot sair do treino e subir para a Wallet: lucro bom com perdas quase nenhuma.
     * [bt] = teste nas velas passadas (null = ainda não testado; esse critério fica pendente).
     */
    fun gate(s: Strategy, now: Long, bt: Backtest?): Gate {
        val since = if (s.trainSince > 0) s.trainSince else s.createdAt
        val days = ((now - since).coerceAtLeast(0) / 86_400_000.0)
        val profit = s.paperProfitUsd / capital(s) * 100
        val checks = listOf(
            GateCheck("Treino de pelo menos $GATE_DAYS dias", days >= GATE_DAYS, "%.0f de $GATE_DAYS dias".format(Math.floor(days))),
            GateCheck("Pelo menos $GATE_SELLS vendas fechadas", s.paperSells >= GATE_SELLS, "${s.paperSells} de $GATE_SELLS"),
            GateCheck("Lucro do treino de +${GATE_PROFIT_PCT.toInt()}% ou mais", profit >= GATE_PROFIT_PCT, pctTxt(profit)),
            GateCheck("Queda no caminho de no máximo ${GATE_MAX_DD_PCT.toInt()}%", s.paperWorstDdPct >= -GATE_MAX_DD_PCT, pctTxt(s.paperWorstDdPct)),
            GateCheck("Nenhuma venda com perda maior que ${GATE_MAX_SELL_LOSS_PCT.toInt()}%", s.paperWorstSellPct >= -GATE_MAX_SELL_LOSS_PCT, if (s.paperSells == 0) "sem vendas ainda" else "pior: ${pctTxt(s.paperWorstSellPct)}"),
            GateCheck(
                "Teste no passado no lucro, queda de até ${GATE_BT_MAX_DD_PCT.toInt()}%",
                bt != null && bt.botPct > 0 && bt.worstPct >= -GATE_BT_MAX_DD_PCT,
                bt?.let { "${pctTxt(it.botPct)}, queda ${pctTxt(it.worstPct)}" } ?: "testando…",
            ),
        )
        return Gate(s.paper && !s.promoted && checks.all { it.ok }, checks)
    }

    /** Os critérios que não dependem do teste no passado (a vigia em segundo plano usa para avisar). */
    fun liveGateOk(s: Strategy, now: Long): Boolean = gate(s, now, Backtest(0.0, 0, 0, 1.0, 1.0, 0.0)).ready

    /** Venda feita: a posição zera. A QUEDA recomeça com a referência no preço da venda; as outras podem comprar de novo. */
    fun afterSell(s: Strategy, usdcReceived: Double, priceUsd: Double, at: Long): Strategy =
        s.copy(
            position = StratPosition(),
            buys = 0,
            lastSignalAt = at, pending = null,
            refUsd = if (s.kind == StratKind.QUEDA) priceUsd else s.refUsd,
            paperProfitUsd = if (s.paper) s.paperProfitUsd + (usdcReceived - s.position.usdcSpent) else s.paperProfitUsd,
            paperSells = if (s.paper) s.paperSells + 1 else s.paperSells,
            paperWorstSellPct = if (s.paper && s.position.usdcSpent > 0) minOf(s.paperWorstSellPct, (usdcReceived / s.position.usdcSpent - 1) * 100) else s.paperWorstSellPct,
        )

    /** Treino: faz a troca "de mentira" no preço de agora, com o custo estimado. */
    fun paperFill(s: Strategy, sig: StratSignal, fee: Double = FEE): Strategy =
        if (sig.buy) {
            val usdc = sig.amount / 1e6
            afterBuy(s, ((usdc * (1 - fee)) / sig.priceUsd * 1e9).toLong(), usdc, sig.at)
        } else {
            afterSell(s, sig.amount / 1e9 * sig.priceUsd * (1 - fee), sig.priceUsd, sig.at)
        }

    /** Sinal valendo velho demais? (Você não confirmou a tempo.) */
    fun expired(s: Strategy, now: Long): Boolean = s.pending != null && now - s.pending.at > PENDING_MAX_MS

    /**
     * Teste nas velas passadas: roda a estratégia vela por vela, em treino, a partir de um dinheiro de mentira
     * suficiente para todas as compras. [times] em segundos. Compara com "só segurar SOL" no mesmo período.
     */
    fun backtest(start: Strategy, times: List<Long>, closes: List<Double>, cost: TradeCost = TradeCost()): Backtest? {
        if (closes.size < warmup(start) + 2 || times.size != closes.size) return null
        val cash0 = start.buyUsdc * start.maxBuys
        var cash = cash0
        var s = start.copy(
            paper = true, active = true, pending = null, position = StratPosition(), buys = 0, lastBuyAt = 0, lastSignalAt = 0,
            refUsd = if (start.kind == StratKind.QUEDA) closes[warmup(start) - 1] else start.refUsd,
            // 1.9.0: no teste todas as posições são do jeito novo
            styleSince = 0,
        )
        var buys = 0
        var sells = 0
        var peak = cash0
        var worst = 0.0
        for (i in warmup(s) until closes.size) {
            val px = closes[i]
            val at = times[i] * 1000
            val sig = decide(s, closes.subList(0, i + 1), px, at, cost)
            if (sig != null) {
                if (sig.buy) {
                    if (cash + 1e-9 < sig.amount / 1e6) { s = s.copy(lastSignalAt = at) } else {
                        cash -= sig.amount / 1e6
                        s = paperFill(s, sig, fee(s, sig.amount / 1e6, px, cost)); buys++
                    }
                } else {
                    val f = fee(s, s.position.sol * px, px, cost)
                    cash += sig.amount / 1e9 * px * (1 - f)
                    s = paperFill(s, sig, f); sells++
                }
            }
            val value = cash + s.position.sol * px
            if (value > peak) peak = value
            worst = minOf(worst, (value / peak - 1) * 100)
        }
        val end = cash + s.position.sol * closes.last()
        val first = closes[warmup(start) - 1]
        return Backtest(
            days = (times.last() - times[warmup(start) - 1]) / 86_400.0,
            buys = buys, sells = sells,
            botPct = (end / cash0 - 1) * 100,
            holdPct = (closes.last() / first - 1) * 100,
            worstPct = worst,
        )
    }

    /** O teste em uma frase, com o aviso de que passado não garante futuro. */
    fun speakBacktest(b: Backtest): String {
        val d = "%.0f".format(b.days)
        val trades = if (b.buys + b.sells == 0) "não teria feito nenhuma troca" else "teria feito ${b.buys} ${if (b.buys == 1) "compra" else "compras"} e ${b.sells} ${if (b.sells == 1) "venda" else "vendas"}"
        return "Nos últimos $d dias, ela $trades: ${WalletLogic.signed(b.botPct)} no dinheiro dela (só segurar SOL: ${WalletLogic.signed(b.holdPct)}; " +
            "pior queda no caminho: ${WalletLogic.signed(b.worstPct)}). É o passado: não garante o futuro."
    }

    // ---------- indicadores ----------

    /** RSI da vela anterior e o de agora. */
    private fun rsiPair(closes: List<Double>): Pair<Double?, Double?> {
        val r = WalletLogic.rsi(closes, RSI_N)
        return r.getOrNull(r.size - 2) to r.lastOrNull()
    }

    private fun crossedDown(p: Pair<Double?, Double?>, line: Double): Boolean {
        val (a, b) = p
        return a != null && b != null && a >= line && b < line
    }

    private fun crossedUp(p: Pair<Double?, Double?>, line: Double): Boolean {
        val (a, b) = p
        return a != null && b != null && a <= line && b > line
    }

    private fun smaPair(closes: List<Double>, n: Int): Pair<Double?, Double?> {
        val m = WalletLogic.sma(closes, n)
        return m.getOrNull(m.size - 2) to m.lastOrNull()
    }

    private fun crossUp(closes: List<Double>, fast: Int, slow: Int): Boolean {
        val (f0, f1) = smaPair(closes, fast)
        val (s0, s1) = smaPair(closes, slow)
        if (f0 == null || f1 == null || s0 == null || s1 == null) return false
        return f0 <= s0 && f1 > s1
    }

    private fun crossDown(closes: List<Double>, fast: Int, slow: Int): Boolean {
        val (f0, f1) = smaPair(closes, fast)
        val (s0, s1) = smaPair(closes, slow)
        if (f0 == null || f1 == null || s0 == null || s1 == null) return false
        return f0 >= s0 && f1 < s1
    }

    // ---------- a conversa ----------

    private fun plain(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("\\s+"), " ").trim()

    /** A frase pede um bot que compra? (Proteger o que tem, com ganho/perda e sem comprar, continua na regra antiga.) */
    fun wants(raw: String): Boolean {
        val t = plain(raw)
        val bot = Regex("\\b(?:bot|robo|estrategia|estrategias)\\b").containsMatchIn(t) ||
            Regex("\\b(?:comprar|compra|compre)\\b.*\\b(?:na queda|quando cair|se cair|em partes|toda semana|todo dia|todos os dias|a cada|rsi|medias?|abaixo de)\\b").containsMatchIn(t)
        if (!bot) return false
        return kindOf(t) != null || Regex("\\b(?:compr\\w*|dca)\\b").containsMatchIn(t)
    }

    private fun kindOf(t: String): StratKind? = when {
        Regex("\\banalis[ae]\\w*\\b|\\bgrafico\\b|\\bmacd\\b|\\bbollinger\\b|analise tecnica").containsMatchIn(t) -> StratKind.ANALISE
        Regex("\\brsi\\b|indice de forca").containsMatchIn(t) -> StratKind.RSI
        Regex("\\bmedias?\\b|cruzament|\\bcruzar\\b|golden cross").containsMatchIn(t) -> StratKind.MEDIAS
        Regex("\\bfaixa\\b|\\bgrid\\b|\\bentre\\s*(?:us\\$|\\$)?\\s*\\d+[\\d.,]*\\s*e\\s*(?:us\\$|\\$)?\\s*\\d+|abaixo de .* acima de|acima de .* abaixo de").containsMatchIn(t) -> StratKind.FAIXA
        Regex("\\bdca\\b|em partes|aos poucos|toda (?:semana|segunda|terca|quarta|quinta|sexta|sabado|domingo)|todo dia|todos os dias|\\bdiari[oa]\\b|\\bsemanal\\b|a cada \\d+ ?(?:h\\b|hora|horas|dia|dias)").containsMatchIn(t) -> StratKind.PARTES
        Regex("\\bqueda\\b|\\bcair\\b|\\bcaiu\\b|\\bcaindo\\b|\\bbaixar\\b|\\bdesconto\\b|\\bdip\\b").containsMatchIn(t) -> StratKind.QUEDA
        else -> null
    }

    private fun n(s: String?): Double? = s?.replace(" ", "")?.let { v ->
        var x = v
        if (',' in x && '.' in x) x = x.replace(".", "")
        x.replace(',', '.').toDoubleOrNull()
    }?.takeIf { it.isFinite() }

    private const val NUM = "(\\d+(?:[.,]\\d+)?)"

    /** Lê a frase e devolve o rascunho (o que faltar a tela pergunta). */
    fun parse(raw: String): StratDraft? {
        val t = plain(raw)
        val kind = kindOf(t) ?: if (wants(raw)) null else return null
        val usdc = Regex("$NUM\\s*(?:usdc|dolares|dolar|us\\$)").find(t)?.groupValues?.get(1)?.let(::n)
            ?: Regex("(?:us\\$|\\$)\\s*$NUM\\s*(?:de sol|em sol)").find(t)?.groupValues?.get(1)?.let(::n)
        val gain = Regex("(?:ganho|lucro|subir|sobe|alta|vende(?:r)? com|vender a|take profit)\\D{0,12}$NUM\\s*%").find(t)?.groupValues?.get(1)?.let(::n)
        val loss = Regex("(?:perda|stop|prejuizo|cair mais|cai mais)\\D{0,12}$NUM\\s*%").find(t)?.groupValues?.get(1)?.let(::n)
        val maxBuys = Regex("(?:ate|no maximo|maximo de)\\s*(\\d+)\\s*compras?").find(t)?.groupValues?.get(1)?.toIntOrNull()
        return when (kind) {
            StratKind.QUEDA -> StratDraft(
                kind, buyUsdc = usdc,
                dropPct = Regex("(?:cair|caiu|queda de|caindo|baixar|desconto de)\\D{0,10}$NUM\\s*%").find(t)?.groupValues?.get(1)?.let(::n)
                    ?: Regex("$NUM\\s*%\\s*(?:de queda|abaixo|para baixo)").find(t)?.groupValues?.get(1)?.let(::n),
                takeProfitPct = gain, stopPct = loss, maxBuys = maxBuys,
            )
            StratKind.ANALISE -> StratDraft(kind, buyUsdc = usdc, takeProfitPct = gain, stopPct = loss, maxBuys = 1)
            StratKind.PARTES -> StratDraft(kind, buyUsdc = usdc, everyHours = everyOf(t), takeProfitPct = gain, stopPct = loss, maxBuys = maxBuys)
            StratKind.RSI -> StratDraft(
                kind, buyUsdc = usdc,
                rsiBuy = Regex("(?:abaixo de|menor que|<)\\s*$NUM").find(t)?.groupValues?.get(1)?.let(::n) ?: 30.0,
                rsiSell = Regex("(?:acima de|maior que|>)\\s*$NUM").find(t)?.groupValues?.get(1)?.let(::n) ?: 70.0,
                takeProfitPct = gain, stopPct = loss, maxBuys = maxBuys,
            )
            StratKind.MEDIAS -> {
                val m = Regex("medias?\\s*(?:de\\s*)?(\\d+)\\s*(?:e|x|/|com)\\s*(?:a\\s*de\\s*)?(\\d+)").find(t)
                val a = m?.groupValues?.get(1)?.toIntOrNull()
                val b = m?.groupValues?.get(2)?.toIntOrNull()
                StratDraft(kind, buyUsdc = usdc, fast = listOfNotNull(a, b).minOrNull() ?: 20, slow = listOfNotNull(a, b).maxOrNull() ?: 50, takeProfitPct = gain, stopPct = loss, maxBuys = maxBuys)
            }
            StratKind.FAIXA -> {
                val between = Regex("entre\\s*(?:us\\$|\\$)?\\s*$NUM\\s*e\\s*(?:us\\$|\\$)?\\s*$NUM").find(t)
                val lo = between?.groupValues?.get(1)?.let(::n) ?: Regex("abaixo de\\s*(?:us\\$|\\$)?\\s*$NUM").find(t)?.groupValues?.get(1)?.let(::n)
                val hi = between?.groupValues?.get(2)?.let(::n) ?: Regex("acima de\\s*(?:us\\$|\\$)?\\s*$NUM").find(t)?.groupValues?.get(1)?.let(::n)
                StratDraft(kind, buyUsdc = usdc, buyBelow = listOfNotNull(lo, hi).minOrNull(), sellAbove = listOfNotNull(lo, hi).maxOrNull()?.takeIf { lo != null && hi != null }, takeProfitPct = gain, stopPct = loss, maxBuys = maxBuys)
            }
            null -> StratDraft(null, buyUsdc = usdc, takeProfitPct = gain, stopPct = loss, maxBuys = maxBuys)
        }
    }

    private fun everyOf(t: String): Int? {
        Regex("a cada (\\d+) ?(h\\b|hora|horas|dia|dias|semana|semanas)").find(t)?.let { m ->
            val k = m.groupValues[1].toIntOrNull() ?: return null
            return when {
                m.groupValues[2].startsWith("semana") -> k * 168
                m.groupValues[2].startsWith("dia") -> k * 24
                else -> k
            }
        }
        return when {
            Regex("toda (?:semana|segunda|terca|quarta|quinta|sexta|sabado|domingo)|\\bsemanal\\b").containsMatchIn(t) -> 168
            Regex("todo dia|todos os dias|\\bdiari[oa]\\b").containsMatchIn(t) -> 24
            else -> null
        }
    }

    /** Monta a estratégia a partir do rascunho, com os padrões que faltarem. null = falta o tipo. */
    fun fromDraft(d: StratDraft, id: String, priceUsd: Double?, now: Long): Strategy? {
        val kind = d.kind ?: return null
        return Strategy(
            id = id, kind = kind, buyUsdc = d.buyUsdc ?: 10.0,
            dropPct = if (kind == StratKind.QUEDA) d.dropPct ?: 5.0 else null,
            refUsd = if (kind == StratKind.QUEDA) priceUsd else null,
            everyHours = if (kind == StratKind.PARTES) d.everyHours ?: 168 else null,
            rsiBuy = if (kind == StratKind.RSI) d.rsiBuy ?: 30.0 else null,
            rsiSell = if (kind == StratKind.RSI) d.rsiSell ?: 70.0 else null,
            fast = if (kind == StratKind.MEDIAS) d.fast ?: 20 else null,
            slow = if (kind == StratKind.MEDIAS) d.slow ?: 50 else null,
            buyBelow = if (kind == StratKind.FAIXA) d.buyBelow else null,
            sellAbove = if (kind == StratKind.FAIXA) d.sellAbove else null,
            takeProfitPct = d.takeProfitPct, stopPct = d.stopPct,
            maxBuys = if (kind == StratKind.ANALISE) 1 else d.maxBuys ?: if (kind == StratKind.PARTES) 10 else if (kind == StratKind.QUEDA) 1 else 3,
            paper = true, active = true, createdAt = now,
            brain = if (kind == StratKind.ANALISE) Brain() else null,
        )
    }

    // ---------- guardar (texto simples, quem cifra é o cofre) ----------

    fun encode(list: List<Strategy>): String = JSONArray().apply { list.forEach { put(encodeOne(it)) } }.toString()

    private fun encodeOne(s: Strategy): JSONObject = JSONObject()
        .put("id", s.id).put("k", s.kind.name).put("u", s.buyUsdc)
        .putOpt("dp", s.dropPct).putOpt("ref", s.refUsd).putOpt("eh", s.everyHours)
        .putOpt("rb", s.rsiBuy).putOpt("rs", s.rsiSell).putOpt("f", s.fast).putOpt("sl", s.slow)
        .putOpt("bb", s.buyBelow).putOpt("sa", s.sellAbove).putOpt("tp", s.takeProfitPct).putOpt("st", s.stopPct)
        .put("mb", s.maxBuys).put("pp", s.paper).put("a", s.active).put("c", s.createdAt)
        .put("pl", s.position.lamports).put("pu", s.position.usdcSpent)
        .put("b", s.buys).put("lb", s.lastBuyAt).put("ls", s.lastSignalAt).put("pr", s.paperProfitUsd)
        .put("ts", s.trainSince).put("ps", s.paperSells).put("pw", s.paperWorstSellPct).put("pk", s.paperPeakPct).put("pd", s.paperWorstDdPct)
        .put("pm", s.promoted).put("gn", s.gateNotified)
        .apply { s.brain?.let { put("br", BotAnalysis.encode(it)) } }
        .apply { s.style?.let { put("sy", it.name).put("ss", s.styleSince) } }
        .apply { s.pending?.let { put("sg", JSONObject().put("b", it.buy).put("m", it.amount).put("p", it.priceUsd).put("t", it.at).put("w", it.why)) } }

    fun decode(raw: String): List<Strategy> = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i -> runCatching { decodeOne(a.getJSONObject(i)) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun JSONObject.dbl(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null
    private fun JSONObject.int(k: String): Int? = if (has(k) && !isNull(k)) getInt(k) else null

    private fun decodeOne(o: JSONObject): Strategy {
        val sg = o.optJSONObject("sg")?.let { StratSignal(it.getBoolean("b"), it.getLong("m"), it.getDouble("p"), it.getLong("t"), it.optString("w")) }
        return Strategy(
            id = o.getString("id"), kind = StratKind.valueOf(o.getString("k")), buyUsdc = o.getDouble("u"),
            dropPct = o.dbl("dp"), refUsd = o.dbl("ref"), everyHours = o.int("eh"),
            rsiBuy = o.dbl("rb"), rsiSell = o.dbl("rs"), fast = o.int("f"), slow = o.int("sl"),
            buyBelow = o.dbl("bb"), sellAbove = o.dbl("sa"), takeProfitPct = o.dbl("tp"), stopPct = o.dbl("st"),
            maxBuys = o.optInt("mb", 3), paper = o.optBoolean("pp", true), active = o.optBoolean("a", true), createdAt = o.optLong("c"),
            position = StratPosition(o.optLong("pl"), o.optDouble("pu", 0.0)),
            buys = o.optInt("b"), lastBuyAt = o.optLong("lb"), lastSignalAt = o.optLong("ls"), pending = sg,
            paperProfitUsd = o.optDouble("pr", 0.0),
            trainSince = o.optLong("ts"), paperSells = o.optInt("ps"), paperWorstSellPct = o.optDouble("pw", 0.0),
            paperPeakPct = o.optDouble("pk", 0.0), paperWorstDdPct = o.optDouble("pd", 0.0),
            // 1.7.0 tinha "valendo" direto na Wallet: um bot que já valia continua na Wallet (conta como subido)
            promoted = o.optBoolean("pm", !o.optBoolean("pp", true)), gateNotified = o.optBoolean("gn", false),
            brain = o.optJSONObject("br")?.let { runCatching { BotAnalysis.decode(it) }.getOrNull() },
            style = o.optString("sy").takeIf { it.isNotEmpty() }?.let { runCatching { BotStyle.valueOf(it) }.getOrNull() },
            styleSince = o.optLong("ss"),
        )
    }

    /** Usado no teste: distância relativa entre dois preços. */
    internal fun close(a: Double, b: Double, tol: Double = 1e-9) = abs(a - b) <= tol * maxOf(1.0, abs(a), abs(b))
}
