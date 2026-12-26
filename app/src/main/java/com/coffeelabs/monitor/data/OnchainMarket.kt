package com.coffeelabs.monitor.data

import org.json.JSONObject
import kotlin.math.abs

/**
 * Preço dos bots (1.8.4): o par SOL/USDC negociado DENTRO da rede Solana (Web3), e não mais o SOL em dólar de corretora.
 * As velas vêm do GeckoTerminal (público, sem chave), lidas direto de um pool SOL/USDC. Vai só o endereço público do pool
 * e o tamanho do período: nada da sua carteira.
 *
 * Conferências antes de qualquer número chegar aos bots:
 *  - a resposta precisa dizer que os dois lados do pool são exatamente o SOL e o USDC de verdade (pelos endereços das
 *    moedas, nunca pelo nome); pool trocado ou moeda falsa com o mesmo nome é recusado;
 *  - se o pool vier invertido (USDC/SOL), as velas são viradas aqui;
 *  - a última vela tem de ser recente (pool parado não serve);
 *  - com o conector Mercado ligado, o preço é comparado com o da corretora: longe demais, os bots esperam.
 * Tudo aqui é conta pura: dá para testar sem Android.
 */
object OnchainMarket {

    const val HOST = "api.geckoterminal.com"
    const val SOL_MINT = JupiterSwap.WSOL_MINT
    const val USDC_MINT = WalletLogic.USDC_MINT

    /** Pools SOL/USDC, do mais usado para a reserva. Um endereço errado aqui não passa: [parse] confere as duas moedas. */
    val POOLS = listOf(
        "58oQChx4yWmvKdwLLZzBi4ChoCc2fqCUWBkwMihLYQo2", // Raydium
        "Czfq3xZZDmsdGdUyrNLtRhGc47cXcZtLG4crryfu44zE", // Orca
    )

    /**
     * Velas que os bots leem a cada rodada (1.9.0: 21 dias de 1 h, para os tempos de 4 h e de 1 dia e para o clima)
     * e no teste no passado (~18 dias de 1 h). Continua sendo uma chamada só.
     */
    const val LIVE = 504
    const val HISTORY = 450
    const val MAX = 1000

    /** A última vela não pode ser mais velha que isto (3 h): pool parado não dá preço. */
    const val STALE_SEC = 3 * 3_600L

    /** Distância máxima entre o preço on-chain e o da corretora (3%). Mais que isso, os bots não mexem. */
    const val MAX_GAP = 0.03

    /** Velas de 1 h do pool, preço de uma moeda na outra (currency=token). */
    fun url(pool: String, limit: Int = LIVE): String =
        "https://$HOST/api/v2/networks/solana/pools/$pool/ohlcv/hour?aggregate=1&limit=${limit.coerceIn(1, MAX)}&currency=token"

    /**
     * Lê a resposta ({"data":{"attributes":{"ohlcv_list":[[hora, abre, máx, mín, fecha, volume], …]}},
     * "meta":{"base":{"address":…},"quote":{"address":…}}}). Volta as velas do SOL em USDC, da mais velha para a mais
     * nova, ou o motivo da recusa.
     */
    fun parse(json: String, nowSec: Long): Pair<List<Candle>, String?> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList<Candle>() to "resposta ilegível do preço on-chain"
        val meta = root.optJSONObject("meta") ?: return emptyList<Candle>() to "o preço on-chain veio sem dizer quais são as moedas do pool"
        val base = meta.optJSONObject("base")?.optString("address").orEmpty()
        val quote = meta.optJSONObject("quote")?.optString("address").orEmpty()
        val inverted = when {
            base == SOL_MINT && quote == USDC_MINT -> false
            base == USDC_MINT && quote == SOL_MINT -> true
            else -> return emptyList<Candle>() to "o pool consultado não é SOL/USDC de verdade: recusei"
        }
        val a = root.optJSONObject("data")?.optJSONObject("attributes")?.optJSONArray("ohlcv_list")
            ?: return emptyList<Candle>() to "o preço on-chain veio sem velas"
        val out = (0 until a.length()).mapNotNull { i ->
            val r = a.optJSONArray(i) ?: return@mapNotNull null
            if (r.length() < 5) return@mapNotNull null
            val t = num(r.opt(0))?.toLong() ?: 0L
            val o = num(r.opt(1)) ?: Double.NaN
            val h = num(r.opt(2)) ?: Double.NaN
            val l = num(r.opt(3)) ?: Double.NaN
            val c = num(r.opt(4)) ?: Double.NaN
            val v = (if (r.length() > 5) num(r.opt(5)) else null)?.takeIf { !it.isNaN() && it >= 0 } ?: 0.0
            if (t <= 0 || listOf(o, h, l, c).any { it.isNaN() || it.isInfinite() || it <= 0.0 } || h < l) return@mapNotNull null
            if (inverted) Candle(t, 1 / o, 1 / l, 1 / h, 1 / c, v) else Candle(t, o, h, l, c, v)
        }.distinctBy { it.time }.sortedBy { it.time }
        if (out.isEmpty()) return emptyList<Candle>() to "o preço on-chain veio sem velas"
        if (nowSec - out.last().time > STALE_SEC) return emptyList<Candle>() to "o pool SOL/USDC está parado (última vela velha demais)"
        if (out.last().time > nowSec + 3_600) return emptyList<Candle>() to "o preço on-chain veio com hora do futuro: recusei"
        return out to null
    }

    /** 1.9.0: dados do pool (taxa e liquidez), para o custo real das trocas dos bots. */
    fun poolUrl(pool: String): String = "https://$HOST/api/v2/networks/solana/pools/$pool"

    /**
     * Lê a taxa do pool ("pool_fee_percentage", em %) e a liquidez ("reserve_in_usd") da resposta do pool.
     * Taxa ausente fica na padrão ([BotMind.DEFAULT_POOL_FEE_PCT]); valores fora do razoável são ignorados.
     * null = resposta ilegível (os bots usam a estimativa padrão).
     */
    fun parsePool(json: String): TradeCost? {
        val a = runCatching { JSONObject(json).getJSONObject("data").getJSONObject("attributes") }.getOrNull() ?: return null
        val fee = num(a.opt("pool_fee_percentage"))?.takeIf { it.isFinite() && it >= 0.0 && it <= 5.0 }
        val reserve = num(a.opt("reserve_in_usd"))?.takeIf { it.isFinite() && it > 0 }
        if (fee == null && reserve == null) return null
        return TradeCost(poolFeePct = fee ?: BotMind.DEFAULT_POOL_FEE_PCT, reserveUsd = reserve, fromPool = fee != null)
    }

    /** Número da resposta (o serviço manda número; texto com número também vale). */
    private fun num(v: Any?): Double? = when (v) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull(); else -> null }

    /** Preço de agora: o fechamento da vela mais nova. */
    fun last(candles: List<Candle>): Double? = candles.lastOrNull()?.close

    /** Só as velas de hora já fechada (para o teste no passado). */
    fun closed(candles: List<Candle>, nowSec: Long): List<Candle> = candles.filter { it.time + 3_600 <= nowSec }

    /** O preço on-chain está longe demais do da corretora? (pool manipulado, USDC fora do dólar ou resposta trocada) */
    fun diverges(onchain: Double, exchange: Double, maxGap: Double = MAX_GAP): Boolean =
        onchain <= 0 || exchange <= 0 || abs(onchain / exchange - 1) > maxGap

    fun gapNote(onchain: Double, exchange: Double): String =
        "o SOL/USDC on-chain (${WalletLogic.usdc(onchain)}) está longe do preço da corretora (${WalletLogic.usd(exchange)}): os bots esperam"
}
