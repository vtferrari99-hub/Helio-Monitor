package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/** Qual alvo bateu. */
enum class BotSide(val label: String) { GANHO("ganho"), PERDA("perda") }

/** Limites do bot que VOCÊ define (em reais): por troca e por dia. Sem eles, o bot não propõe troca. */
data class BotLimits(val perTradeBrl: Double, val perDayBrl: Double)

/** O alvo bateu e está esperando a sua digital. */
data class BotHit(val side: BotSide, val priceUsd: Double, val at: Long)

/**
 * Regra do bot (fase 4, 1.4.0): "proteger o que eu tenho". Uma quantidade de SOL, um preço de referência em dólar
 * e os seus % de ganho e de perda. Quando o preço passa de um dos dois alvos, o Hélio avisa e deixa pronta a troca de
 * SOL por USDC. Quem troca é você, com a digital: a chave da carteira nunca assina sozinha.
 */
data class BotRule(
    /** SOL protegido, em lamports. */
    val lamports: Long,
    /** Preço de referência do SOL, em dólar (por padrão, o de quando você ligou a regra). */
    val refUsd: Double,
    val gainPct: Double,
    val lossPct: Double,
    /** Derrapagem máxima na troca, em pontos-base (50 = 0,5%). */
    val slippageBps: Int,
    val createdAt: Long,
    /** false = pausada (por você ou pela trava). Retomar pede a digital. */
    val active: Boolean = true,
    val hit: BotHit? = null,
    /** Troca feita: a regra terminou. */
    val done: Boolean = false,
)

/** Jeito pronto de proteger (1.6.0): o % de ganho e de perda de um toque. */
data class BotPreset(val label: String, val hint: String, val gainPct: Double, val lossPct: Double)

/** Uma linha do diário do bot. */
data class BotEvent(val at: Long, val text: String)

/** Uma troca feita pelo bot (para o limite do dia). */
data class BotTrade(val at: Long, val brl: Double, val sig: String)

/**
 * Regras do bot. Lógica pura (sem Android), testada.
 * - Campos de % de ganho (0,5 a 100) e de % de perda (0,5 a 50).
 * - Só vende SOL por USDC (proteger o que você já tem). Não compra.
 * - A carteira guarda sempre [RESERVE_LAMPORTS] (0,01 SOL) para as taxas e para continuar existindo na rede.
 * - O alvo de perda é um gatilho, não um preço garantido: num tombo rápido a troca sai abaixo dele.
 */
object WalletBot {
    const val MIN_GAIN = 0.5
    const val MAX_GAIN = 100.0
    const val MIN_LOSS = 0.5
    const val MAX_LOSS = 50.0
    const val MIN_SLIPPAGE_BPS = 10
    const val MAX_SLIPPAGE_BPS = 300
    const val DEFAULT_SLIPPAGE_BPS = 50
    /** Fica sempre na carteira: taxas da troca, conta temporária de wSOL e o mínimo da rede. */
    const val RESERVE_LAMPORTS = 10_000_000L
    /** Menos que isso não vale a troca (as taxas comem). */
    const val MIN_LAMPORTS = 1_000_000L
    /** Cotação mais velha que isso não assina (a transação da Jupiter vence em ~1 minuto). */
    const val QUOTE_MAX_AGE_MS = 40_000L
    const val MAX_EVENTS = 60

    /** Os três jeitos prontos da tela simples (1.6.0). "Meu jeito" abre os dois campos. */
    val PRESETS = listOf(
        BotPreset("Cauteloso", "vende cedo", 5.0, 3.0),
        BotPreset("Equilibrado", "meio-termo", 10.0, 5.0),
        BotPreset("Ousado", "espera mais", 20.0, 10.0),
    )

    /** Qual jeito pronto bate com a regra (null = "Meu jeito"). */
    fun presetOf(gain: Double?, loss: Double?): BotPreset? = PRESETS.firstOrNull { it.gainPct == gain && it.lossPct == loss }

    /** Fatia do que dá para proteger: 25, 50, 75 ou 100%. Arredonda para baixo em 0,0001 SOL. */
    fun share(balanceLamports: Long, pct: Int): Long {
        val v = maxSell(balanceLamports) * pct.coerceIn(0, 100) / 100
        return v - v % 100_000
    }

    /**
     * Régua do preço (1.6.0): onde cada ponto cai numa barra de 0 a 1. A barra vai um pouco além dos dois alvos
     * (e do preço de agora, se ele já passou de um deles). Devolve (perda, referência, ganho, agora).
     */
    fun ruler(r: BotRule, priceUsd: Double?): List<Float> {
        val (g, l) = targets(r)
        val lo0 = minOf(l, priceUsd ?: l)
        val hi0 = maxOf(g, priceUsd ?: g)
        val pad = (hi0 - lo0) * 0.12
        val lo = lo0 - pad
        val hi = hi0 + pad
        fun at(v: Double) = ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
        return listOf(at(l), at(r.refUsd), at(g), at(priceUsd ?: r.refUsd))
    }

    fun targets(r: BotRule): Pair<Double, Double> = r.refUsd * (1 + r.gainPct / 100) to r.refUsd * (1 - r.lossPct / 100)

    /** Bateu algum alvo? Só vale com a regra ligada, sem troca feita e sem alvo já esperando a digital. */
    fun check(r: BotRule?, priceUsd: Double?): BotSide? {
        if (r == null || !r.active || r.done || r.hit != null) return null
        if (priceUsd == null || priceUsd <= 0 || priceUsd.isNaN()) return null
        val (gain, loss) = targets(r)
        return when {
            priceUsd >= gain -> BotSide.GANHO
            priceUsd <= loss -> BotSide.PERDA
            else -> null
        }
    }

    /** Quanto o preço anda em relação à referência, em %. */
    fun movePct(r: BotRule, priceUsd: Double): Double = (priceUsd / r.refUsd - 1) * 100

    /** Máximo de SOL que dá para proteger: o saldo menos a reserva. */
    fun maxSell(balanceLamports: Long): Long = (balanceLamports - RESERVE_LAMPORTS).coerceAtLeast(0)

    /** Quanto vai na troca agora: o da regra, ou menos se o saldo baixou. null = não dá. */
    fun sellNow(r: BotRule, balanceLamports: Long): Long? = minOf(r.lamports, maxSell(balanceLamports)).takeIf { it >= MIN_LAMPORTS }

    fun parsePct(raw: String): Double? {
        val t = raw.trim().removeSuffix("%").trim().replace(',', '.')
        return t.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun parseUsd(raw: String): Double? {
        var t = raw.trim().removePrefix("US$").removePrefix("$").replace(" ", "")
        if (',' in t && '.' in t) t = t.replace(",", "")
        return t.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    }

    /** Confere os campos da regra. null = tudo certo. */
    fun ruleProblem(lamports: Long?, balanceLamports: Long?, refUsd: Double?, gain: Double?, loss: Double?, slippageBps: Int?): String? = when {
        lamports == null -> "Diga quanto SOL proteger."
        lamports < MIN_LAMPORTS -> "O mínimo é 0,001 SOL (menos que isso as taxas comem)."
        balanceLamports != null && lamports > maxSell(balanceLamports) ->
            "Passa do que dá para proteger agora: ${WalletLogic.sol(maxSell(balanceLamports) / 1e9)} (fica 0,01 SOL para as taxas)."
        refUsd == null -> "Preencha o preço de referência em dólar."
        gain == null || gain < MIN_GAIN || gain > MAX_GAIN -> "O % de ganho vai de 0,5 a 100."
        loss == null || loss < MIN_LOSS || loss > MAX_LOSS -> "O % de perda vai de 0,5 a 50."
        slippageBps == null || slippageBps < MIN_SLIPPAGE_BPS || slippageBps > MAX_SLIPPAGE_BPS -> "A derrapagem máxima vai de 0,1% a 3%."
        else -> null
    }

    fun limitsProblem(perTrade: Double?, perDay: Double?): String? = when {
        perTrade == null || perDay == null -> "Preencha os dois limites."
        perTrade <= 0 || perDay <= 0 -> "Os limites precisam ser maiores que zero."
        perTrade > perDay -> "O limite por troca não pode passar o do dia."
        else -> null
    }

    fun spentToday(log: List<BotTrade>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Double {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return log.filter { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }.sumOf { it.brl }
    }

    /** Passa dos seus limites? null = cabe. */
    fun overLimit(brl: Double?, limits: BotLimits?, spent: Double): String? = when {
        limits == null -> "Defina antes os limites do bot."
        brl == null -> "Sem a cotação em reais agora, não dá para conferir o seu limite. Ligue o conector Cotações e tente de novo."
        brl > limits.perTradeBrl + 0.005 -> "Passa do seu limite por troca (${WalletLogic.brl(limits.perTradeBrl)}). Diminua o SOL da regra ou mude o limite."
        spent + brl > limits.perDayBrl + 0.005 -> "Passa do seu limite do dia: já foram ${WalletLogic.brl(spent)} de ${WalletLogic.brl(limits.perDayBrl)}."
        else -> null
    }

    /** Aviso do alvo. Sem quanto você tem (a tela travada não conta): só o preço, que é público. */
    fun hitAlert(side: BotSide, priceUsd: Double, r: BotRule): Pair<String, String> {
        val move = WalletLogic.signed(movePct(r, priceUsd))
        return when (side) {
            BotSide.GANHO -> "SOL bateu o seu alvo de ganho" to "SOL a ${WalletLogic.usd(priceUsd)} ($move da referência). Abra a Wallet, aba Bot, para trocar por USDC com a digital."
            BotSide.PERDA -> "SOL bateu o seu alvo de perda" to "SOL a ${WalletLogic.usd(priceUsd)} ($move da referência). Abra a Wallet, aba Bot, para trocar por USDC com a digital. O preço pode seguir caindo."
        }
    }

    /** Endereço do preço agora: velas de 1 minuto dos últimos 5 minutos (Coinbase, sem login). */
    fun priceUrl(nowSec: Long): String =
        "https://${WalletLogic.CANDLES_HOST}/api/v3/brokerage/market/products/${WalletLogic.PAIR}/candles?start=${nowSec - 300}&end=$nowSec&granularity=ONE_MINUTE"

    fun lastPrice(candles: List<Candle>): Double? = candles.lastOrNull()?.close

    // ---------- guardar (texto simples, quem cifra é o cofre) ----------

    fun encodeLimits(l: BotLimits) = JSONObject().put("t", l.perTradeBrl).put("d", l.perDayBrl).toString()
    fun decodeLimits(s: String): BotLimits? = runCatching { JSONObject(s).let { BotLimits(it.getDouble("t"), it.getDouble("d")) } }.getOrNull()

    fun encodeRule(r: BotRule): String = JSONObject()
        .put("l", r.lamports).put("r", r.refUsd).put("g", r.gainPct).put("p", r.lossPct).put("s", r.slippageBps)
        .put("c", r.createdAt).put("a", r.active).put("d", r.done)
        .apply { r.hit?.let { put("h", JSONObject().put("s", it.side.name).put("u", it.priceUsd).put("t", it.at)) } }
        .toString()

    fun decodeRule(s: String): BotRule? = runCatching {
        val o = JSONObject(s)
        val h = o.optJSONObject("h")?.let { BotHit(BotSide.valueOf(it.getString("s")), it.getDouble("u"), it.getLong("t")) }
        BotRule(o.getLong("l"), o.getDouble("r"), o.getDouble("g"), o.getDouble("p"), o.getInt("s"), o.getLong("c"), o.optBoolean("a", true), h, o.optBoolean("d", false))
    }.getOrNull()

    fun encodeEvents(e: List<BotEvent>) = JSONArray().apply { e.forEach { put(JSONObject().put("t", it.at).put("x", it.text)) } }.toString()
    fun decodeEvents(s: String): List<BotEvent> = runCatching {
        val a = JSONArray(s)
        (0 until a.length()).map { a.getJSONObject(it) }.map { BotEvent(it.getLong("t"), it.getString("x")) }
    }.getOrDefault(emptyList())

    fun encodeTrades(e: List<BotTrade>) = JSONArray().apply { e.forEach { put(JSONObject().put("t", it.at).put("b", it.brl).put("s", it.sig)) } }.toString()
    fun decodeTrades(s: String): List<BotTrade> = runCatching {
        val a = JSONArray(s)
        (0 until a.length()).map { a.getJSONObject(it) }.map { BotTrade(it.getLong("t"), it.getDouble("b"), it.getString("s")) }
    }.getOrDefault(emptyList())
}
