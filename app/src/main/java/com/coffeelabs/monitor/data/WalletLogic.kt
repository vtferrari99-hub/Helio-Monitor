package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Uma vela do gráfico (preço em dólar). [time] = começo da vela, em segundos (UNIX). */
data class Candle(val time: Long, val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double)

/** Períodos do gráfico da Wallet: o nome que aparece, o nome da Coinbase e quantos segundos cada vela cobre. */
enum class WalletPeriod(val label: String, val granularity: String, val seconds: Long) {
    H1("1 h", "ONE_HOUR", 3_600),
    H4("4 h", "FOUR_HOUR", 14_400),
    D1("1 d", "ONE_DAY", 86_400),
}

enum class WalletTrend { ALTA, BAIXA, LATERAL }

/** O que o gráfico diz agora: último preço, médias de 20 e 50 velas, RSI de 14 e a variação no período mostrado. */
data class WalletReading(
    val last: Double,
    val sma20: Double?,
    val sma50: Double?,
    val rsi: Double?,
    val changePct: Double,
    val trend: WalletTrend,
)

/** Um endereço Solana que a Wallet olha (só leitura). [nick] = o apelido que você deu. */
data class WatchedAddress(val address: String, val nick: String)

/** Saldo de um endereço: SOL, USDC e (1.85.0) USDT. */
data class WalletBalance(val sol: Double, val usdc: Double, val usdt: Double = 0.0)

/**
 * Wallet, fase 1 (1.1.0): só olhar. Gráfico do SOL com os candles públicos da Coinbase (sem chave) e
 * saldo de endereços Solana pela rede pública (SOL e USDC). Nada de semente, assinatura ou envio.
 * Sem Android: tudo aqui dá para testar.
 */
object WalletLogic {
    /** Par do gráfico na Coinbase. O USDC segue o dólar (1 para 1): o gráfico dele seria uma linha reta. */
    const val PAIR = "SOL-USD"
    const val CANDLES_HOST = "api.coinbase.com"
    const val RPC_URL = "https://api.mainnet-beta.solana.com"
    /** Moeda USDC na rede Solana (endereço oficial da Circle). */
    const val USDC_MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    /**
     * 1.85.0: USDT na rede Solana (endereço oficial da Tether, 6 casas, programa de tokens clássico). Existem cópias com
     * o mesmo nome e símbolo em outros endereços: só este conta.
     */
    const val USDT_MINT = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
    const val LAMPORTS = 1_000_000_000.0
    /** Velas pedidas por vez (a Coinbase manda até 350): sobra para a média de 50 e o RSI. */
    const val CANDLES = 150
    const val MAX_WATCHED = 10
    const val MAX_NICK = 20

    // ---------- gráfico ----------

    /** Endereço dos candles públicos (sem login). Só sai o par e o período. */
    fun candlesUrl(period: WalletPeriod, nowSec: Long, pair: String = PAIR): String {
        val end = nowSec
        val start = end - period.seconds * CANDLES
        return "https://$CANDLES_HOST/api/v3/brokerage/market/products/$pair/candles?start=$start&end=$end&granularity=${period.granularity}"
    }

    /** Lê a resposta da Coinbase ({"candles":[{"start":"…","low":"…",…}]}). Volta da mais velha para a mais nova. */
    fun parseCandles(json: String): List<Candle> {
        val a = JSONObject(json).optJSONArray("candles") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optString("start").toLongOrNull() ?: return@mapNotNull null
            val open = o.optString("open").toDoubleOrNull() ?: return@mapNotNull null
            val high = o.optString("high").toDoubleOrNull() ?: return@mapNotNull null
            val low = o.optString("low").toDoubleOrNull() ?: return@mapNotNull null
            val close = o.optString("close").toDoubleOrNull() ?: return@mapNotNull null
            if (listOf(open, high, low, close).any { it <= 0.0 || it.isNaN() } || high < low) return@mapNotNull null
            Candle(t, open, high, low, close, o.optString("volume").toDoubleOrNull() ?: 0.0)
        }.distinctBy { it.time }.sortedBy { it.time }
    }

    /** Média simples de [n] velas, alinhada com [values] (null até ter [n] valores). */
    fun sma(values: List<Double>, n: Int): List<Double?> {
        require(n > 0)
        var sum = 0.0
        return values.mapIndexed { i, v ->
            sum += v
            if (i >= n) sum -= values[i - n]
            if (i >= n - 1) sum / n else null
        }
    }

    /** RSI de [n] velas pela suavização de Wilder, alinhado com [closes] (null até ter [n] variações). */
    fun rsi(closes: List<Double>, n: Int = 14): List<Double?> {
        require(n > 0)
        val out = MutableList<Double?>(closes.size) { null }
        if (closes.size <= n) return out
        var gain = 0.0
        var loss = 0.0
        for (i in 1..n) {
            val d = closes[i] - closes[i - 1]
            if (d > 0) gain += d else loss -= d
        }
        gain /= n
        loss /= n
        out[n] = rsiOf(gain, loss)
        for (i in n + 1 until closes.size) {
            val d = closes[i] - closes[i - 1]
            gain = (gain * (n - 1) + maxOf(d, 0.0)) / n
            loss = (loss * (n - 1) + maxOf(-d, 0.0)) / n
            out[i] = rsiOf(gain, loss)
        }
        return out
    }

    private fun rsiOf(gain: Double, loss: Double): Double = when {
        loss == 0.0 && gain == 0.0 -> 50.0
        loss == 0.0 -> 100.0
        else -> 100.0 - 100.0 / (1.0 + gain / loss)
    }

    /**
     * Leitura do gráfico. Tendência: média de 20 acima da de 50 (com folga de 0,3%) = alta; abaixo = baixa;
     * coladas ou sem velas para a média de 50 = lateral. Nada aqui é previsão: só o que já aconteceu.
     */
    fun read(candles: List<Candle>): WalletReading? {
        if (candles.size < 2) return null
        val closes = candles.map { it.close }
        val s20 = sma(closes, 20).last()
        val s50 = sma(closes, 50).last()
        val r = rsi(closes).last()
        val first = closes.first()
        val last = closes.last()
        val trend = when {
            s20 == null || s50 == null -> WalletTrend.LATERAL
            s20 > s50 * 1.003 -> WalletTrend.ALTA
            s20 < s50 * 0.997 -> WalletTrend.BAIXA
            else -> WalletTrend.LATERAL
        }
        return WalletReading(last, s20, s50, r, (last - first) / first * 100.0, trend)
    }

    /** A fala do Hélio sobre o gráfico: curta, com a fonte. */
    fun speak(period: WalletPeriod, r: WalletReading): String {
        val trend = when (r.trend) {
            WalletTrend.ALTA -> "tendência de alta (média de 20 acima da de 50)"
            WalletTrend.BAIXA -> "tendência de baixa (média de 20 abaixo da de 50)"
            WalletTrend.LATERAL -> "andando de lado (médias coladas)"
        }
        val rsi = r.rsi?.let {
            when {
                it >= 70 -> " RSI ${one(it)}: esticado para cima, cuidado com correção."
                it <= 30 -> " RSI ${one(it)}: esticado para baixo."
                else -> " RSI ${one(it)}."
            }
        } ?: ""
        return "SOL a ${usd(r.last)}, ${signed(r.changePct)} nas velas de ${period.label}: $trend.$rsi Fonte: Coinbase."
    }

    // ---------- endereços e saldo ----------

    private const val B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val addrRx = Regex("(?<![1-9A-HJ-NP-Za-km-z])[1-9A-HJ-NP-Za-km-z]{32,44}(?![1-9A-HJ-NP-Za-km-z])")

    /** Decodifica base58 (o formato dos endereços Solana). null = tem letra fora do alfabeto. */
    fun base58(s: String): ByteArray? {
        if (s.isEmpty()) return null
        var n = BigInteger.ZERO
        for (c in s) {
            val d = B58.indexOf(c)
            if (d < 0) return null
            n = n.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(d.toLong()))
        }
        val raw = n.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
        val zeros = s.takeWhile { it == '1' }.length
        val body = if (n == BigInteger.ZERO) ByteArray(0) else raw
        return ByteArray(zeros) + body
    }

    /** É um endereço Solana? (base58 que vira exatamente 32 bytes) */
    fun validAddress(s: String): Boolean {
        val t = s.trim()
        return t.length in 32..44 && base58(t)?.size == 32
    }

    /** Acha um endereço Solana no meio de um texto (letras maiúsculas e minúsculas importam). */
    fun findAddress(raw: String): String? = addrRx.findAll(raw).map { it.value }.firstOrNull { validAddress(it) }

    /** Parece uma frase secreta (12 a 24 palavras)? A Wallet nunca guarda isso nesta fase. */
    fun looksLikeSeed(s: String): Boolean {
        val words = s.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.size >= 12 && words.all { Regex("^[a-zA-Z]{3,10}$").matches(it) }
    }

    fun short(address: String): String = if (address.length <= 10) address else address.take(4) + "…" + address.takeLast(4)

    /** Corpo do pedido de saldo em SOL (JSON-RPC). */
    fun balanceBody(address: String): String =
        JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "getBalance")
            .put("params", JSONArray().put(address).put(JSONObject().put("commitment", "confirmed"))).toString()

    /** Corpo do pedido das contas de USDC do endereço (JSON-RPC, já lido). */
    fun usdcBody(address: String): String =
        JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "getTokenAccountsByOwner")
            .put(
                "params",
                JSONArray().put(address).put(JSONObject().put("mint", USDC_MINT))
                    .put(JSONObject().put("encoding", "jsonParsed").put("commitment", "confirmed")),
            ).toString()

    /** Erro devolvido pela rede (ou null). */
    fun rpcError(json: String): String? =
        runCatching { JSONObject(json).optJSONObject("error")?.optString("message")?.ifBlank { null } }.getOrNull()

    /** Saldo em SOL da resposta do getBalance (null = resposta estranha). */
    fun parseSol(json: String): Double? {
        val v = runCatching { JSONObject(json).optJSONObject("result")?.opt("value") }.getOrNull() ?: return null
        val lamports = (v as? Number)?.toLong() ?: v.toString().toLongOrNull() ?: return null
        return if (lamports < 0) null else lamports / LAMPORTS
    }

    /**
     * 1.85.0: todas as contas de token do endereço numa chamada só (o USDC e o USDT saem da mesma resposta, sem
     * gastar mais uma chamada da Rede Solana por moeda).
     */
    fun tokensBody(address: String): String =
        JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "getTokenAccountsByOwner")
            .put(
                "params",
                JSONArray().put(address).put(JSONObject().put("programId", "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"))
                    .put(JSONObject().put("encoding", "jsonParsed").put("commitment", "confirmed")),
            ).toString()

    /** Contas de UMA moeda do endereço (o envio e o extrato precisam saber de qual conta sai). */
    fun tokenBody(address: String, mint: String): String =
        JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "getTokenAccountsByOwner")
            .put(
                "params",
                JSONArray().put(address).put(JSONObject().put("mint", mint))
                    .put(JSONObject().put("encoding", "jsonParsed").put("commitment", "confirmed")),
            ).toString()

    /** Soma o USDC de todas as contas do endereço (null = resposta estranha; nenhuma conta = 0). */
    fun parseUsdc(json: String): Double? = parseToken(json, USDC_MINT)

    /** Soma o USDT de todas as contas do endereço. */
    fun parseUsdt(json: String): Double? = parseToken(json, USDT_MINT)

    /** Soma uma moeda ([mint]) de todas as contas da resposta; contas de outras moedas são ignoradas. */
    fun parseToken(json: String, mint: String): Double? {
        val accounts = runCatching { JSONObject(json).optJSONObject("result")?.optJSONArray("value") }.getOrNull() ?: return null
        var total = 0.0
        for (i in 0 until accounts.length()) {
            val info = accounts.optJSONObject(i)?.optJSONObject("account")?.optJSONObject("data")
                ?.optJSONObject("parsed")?.optJSONObject("info") ?: continue
            if (info.optString("mint") != mint) continue
            val amount = info.optJSONObject("tokenAmount") ?: continue
            total += amount.optString("uiAmountString").toDoubleOrNull() ?: continue
        }
        return total
    }

    /** Menor entrada que vira aviso (abaixo disso é poeira, comum em golpe de endereço parecido). */
    const val MIN_SOL_IN = 0.0001
    const val MIN_USDC_IN = 0.01

    /**
     * Chegou cripto na sua carteira desde a última olhada? Devolve a frase do aviso (sem o valor, que só
     * aparece com a Wallet aberta) ou null. Sem leitura anterior = só marca o ponto de partida.
     */
    fun arrived(before: WalletBalance?, now: WalletBalance): String? {
        if (before == null) return null
        val sol = now.sol - before.sol >= MIN_SOL_IN
        val usdc = now.usdc - before.usdc >= MIN_USDC_IN
        // USDT negativo no "antes" = leitura de antes do USDT existir na Wallet (não avisa o que já estava lá)
        val usdt = before.usdt >= 0 && now.usdt - before.usdt >= MIN_USDC_IN
        val coins = listOfNotNull("SOL".takeIf { sol }, "USDC".takeIf { usdc }, "USDT".takeIf { usdt })
        if (coins.isEmpty()) return null
        val what = if (coins.size == 1) coins[0] else coins.dropLast(1).joinToString(", ") + " e " + coins.last()
        return "Chegou $what na sua Wallet. Abra a Wallet para ver o valor. Fonte: rede Solana."
    }

    /** Apelido limpo: sem quebra de linha, até [MAX_NICK] letras. Vazio vira "Endereço N". */
    fun cleanNick(nick: String, index: Int): String =
        nick.replace(Regex("[\\r\\n\\t]"), " ").replace(Regex("\\s+"), " ").trim().take(MAX_NICK).ifBlank { "Endereço $index" }

    /** Põe um endereço na lista. Devolve a lista nova ou o motivo de não pôr. */
    fun add(list: List<WatchedAddress>, address: String, nick: String): Pair<List<WatchedAddress>?, String?> {
        val a = address.trim()
        if (looksLikeSeed(a)) return null to "Isso parece a frase secreta. Ela nunca entra aqui: a Wallet só olha endereços públicos."
        if (!validAddress(a)) return null to "Isso não é um endereço Solana. Ele tem de 32 a 44 letras e números (sem 0, O, I e l)."
        if (list.any { it.address == a }) return null to "Esse endereço já está na lista."
        if (list.size >= MAX_WATCHED) return null to "A lista já tem $MAX_WATCHED endereços. Tira um antes."
        return list + WatchedAddress(a, cleanNick(nick, list.size + 1)) to null
    }

    fun encode(list: List<WatchedAddress>): String =
        JSONArray().also { a -> list.forEach { a.put(JSONObject().put("a", it.address).put("n", it.nick)) } }.toString()

    /** Lê a lista guardada; o que não for endereço válido fica de fora. */
    fun decode(s: String?): List<WatchedAddress> {
        if (s.isNullOrBlank()) return emptyList()
        val a = runCatching { JSONArray(s) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val addr = o.optString("a")
            if (validAddress(addr)) WatchedAddress(addr, cleanNick(o.optString("n"), i + 1)) else null
        }.distinctBy { it.address }.take(MAX_WATCHED)
    }

    /**
     * Total em reais. [solBrl] e [usdcBrl] = preço de 1 SOL e de 1 USDC em R$ (null = sem cotação). O USDT vale o
     * mesmo dólar do USDC (as duas seguem o dólar 1 para 1; a diferença do dia é de centavos).
     */
    fun totalBrl(balances: List<WalletBalance>, solBrl: Double?, usdcBrl: Double?): Double? {
        if (balances.isEmpty() || solBrl == null || usdcBrl == null) return null
        return balances.sumOf { it.sol * solBrl + (it.usdc + it.usdt) * usdcBrl }
    }

    // ---------- números do jeito brasileiro ----------

    private val br = Locale.forLanguageTag("pt-BR")

    fun usd(v: Double): String = "US$ " + String.format(br, if (abs(v) >= 100) "%,.2f" else "%,.3f", v)
    fun brl(v: Double): String = "R$ " + String.format(br, "%,.2f", v)
    fun sol(v: Double): String = String.format(br, if (v == 0.0) "%.0f" else if (abs(v) < 1) "%.4f" else "%,.3f", v) + " SOL"
    fun usdc(v: Double): String = String.format(br, "%,.2f", v) + " USDC"
    fun usdt(v: Double): String = String.format(br, "%,.2f", v) + " USDT"
    fun one(v: Double): String = String.format(br, "%.0f", v)
    fun signed(pct: Double): String {
        val r = (pct * 10).roundToLong() / 10.0
        return (if (r > 0) "+" else if (r < 0) "−" else "") + String.format(br, "%.1f", abs(r)) + "%"
    }
}
