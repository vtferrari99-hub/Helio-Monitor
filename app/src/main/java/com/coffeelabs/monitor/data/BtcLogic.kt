package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Locale

/*
 * Chat BTC (1.71.0): a wallet de BTC, SÓ LEITURA (saldo e transações recentes). Nada aqui envia, assina ou move fundos.
 * Veio dos arquivos BtcWalletModels/Api/Repository/ViewModel/Screen (pacote com.helio.wallet.btc) e foi trazido para
 * o jeito do Hélio: sem Retrofit nem OkHttp (toda chamada passa pelo portão NetGate, conector "Wallet BTC"), JSON lido
 * com org.json e conferido campo a campo, e as regras puras aqui (dá para testar sem Android).
 */

/** Saldo como a API manda (GET v1/wallets/{walletId}/btc/balance). */
data class BtcBalance(
    val confirmedSats: Long,
    val unconfirmedSats: Long = 0,
    /** Cotação opcional, em reais por 1 BTC. */
    val brlPerBtc: Double? = null,
)

/** Uma transação (GET v1/wallets/{walletId}/btc/transactions?limit=N). */
data class BtcTransaction(
    val txid: String,
    val isIncoming: Boolean,
    val amountSats: Long,
    val feeSats: Long?,
    val confirmations: Int,
    /** Epoch em segundos; null enquanto estiver só no mempool. */
    val timeSec: Long?,
) {
    val isPending: Boolean get() = confirmations == 0
}

/** O que a tela mostra. */
data class BtcWalletSnapshot(
    val confirmedSats: Long,
    val unconfirmedSats: Long,
    val brlPerBtc: Double?,
    val transactions: List<BtcTransaction>,
    /** Transações que vieram fora do combinado e ficaram de fora. */
    val skipped: Int = 0,
) {
    val brlValue: BigDecimal?
        get() = brlPerBtc?.let { BigDecimal(confirmedSats).movePointLeft(8).multiply(BigDecimal.valueOf(it)) }
}

/**
 * Onde a wallet mora. O token é SÓ DE LEITURA e fica cifrado no chip (BtcStore); nunca aparece em texto.
 * [pins] = impressões das chaves do certificado do servidor, anotadas na primeira conexão (o Hélio recusa outra).
 */
class BtcConfig(val baseUrl: String, val walletId: String, val token: String, val pins: Set<String> = emptySet()) {
    val host: String get() = baseUrl.substringAfter("://").substringBefore('/').lowercase()
    fun withPins(p: Set<String>) = BtcConfig(baseUrl, walletId, token, p)
    override fun toString() = "BtcConfig($host, wallet=${walletId.take(4)}…, token=•••, pins=${pins.size})"
}

/** Estados da tela (o antigo BtcWalletViewModel). */
sealed interface BtcUi {
    data object Loading : BtcUi
    data class Ready(
        val snapshot: BtcWalletSnapshot,
        val refreshing: Boolean = false,
        /** Erro de uma atualização; os dados anteriores continuam na tela. */
        val refreshError: String? = null,
    ) : BtcUi
    data class Error(val message: String) : BtcUi
}

object BtcLogic {
    /** 21 milhões de BTC em sats: nada acima disso existe. */
    const val MAX_SATS = 2_100_000_000_000_000L
    const val TX_LIMIT = 20
    const val MAX_TX = 50
    const val MASK = "••••••"

    // ---------- conexão ----------

    private val hostRx = Regex("^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?$")
    private val walletRx = Regex("^[A-Za-z0-9._~-]{1,80}$")

    /**
     * Endereço da API arrumado (com "/" no fim) ou null. Só HTTPS, nome de site de verdade (nada de número, porta,
     * usuário:senha, rede de casa), sem "?" nem "#". O caminho depois do site pode existir (ex.: https://api.x.com/carteira).
     */
    fun cleanBase(raw: String): String? {
        val u = raw.trim()
        if (!u.startsWith("https://") || u.length > 300 || u.any { it.isWhitespace() || it < ' ' } || '?' in u || '#' in u) return null
        val host = u.substringAfter("://").substringBefore('/')
        if ('@' in host || ':' in host || '[' in host) return null
        val h = host.lowercase()
        if (!hostRx.matches(h) || '.' !in h || ".." in h || Regex("^[0-9.]+$").matches(h)) return null
        val tld = h.substringAfterLast('.')
        if (tld.any { it.isDigit() } || tld in setOf("local", "lan", "internal", "localhost", "home", "corp", "intranet", "test", "invalid", "onion")) return null
        val path = u.substringAfter("://").substringAfter('/', "")
        if (".." in path || "//" in path) return null
        return "https://$h/" + path.trimEnd('/').let { if (it.isEmpty()) "" else "$it/" }
    }

    fun validWalletId(id: String): Boolean = walletRx.matches(id.trim()) && id.trim() !in setOf(".", "..")

    /** Token de leitura: sem espaço nem caractere de controle, de 8 a 4096 letras. */
    fun validToken(t: String): Boolean = t.trim().length in 8..4096 && t.trim().none { it.isWhitespace() || it < ' ' || it.code == 127 }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun balanceUrl(base: String, walletId: String) = "${base}v1/wallets/${enc(walletId)}/btc/balance"

    fun transactionsUrl(base: String, walletId: String, limit: Int = TX_LIMIT) =
        "${base}v1/wallets/${enc(walletId)}/btc/transactions?limit=${limit.coerceIn(1, MAX_TX)}"

    // ---------- certificado (pin na primeira conexão) ----------

    /** "sha256/<base64>" da chave pública (SubjectPublicKeyInfo) de um certificado. */
    fun pinOf(spki: ByteArray): String =
        "sha256/" + java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(spki))

    /** Sem pin anotado (primeira vez) passa; senão, alguma chave da cadeia tem de ser uma das anotadas. */
    fun pinOk(stored: Set<String>, chain: Collection<String>): Boolean = stored.isEmpty() || chain.any { it in stored }

    /** Pedaço curto da impressão, para você comparar de olho ("AB12…EF90"). */
    fun shortPin(pin: String): String = pin.removePrefix("sha256/").let { if (it.length <= 12) it else it.take(6) + "…" + it.takeLast(6) }

    // ---------- respostas ----------

    private fun longOf(o: JSONObject, k: String): Long? {
        if (!o.has(k) || o.isNull(k)) return null
        val v = o.get(k)
        return when (v) {
            is Int -> v.toLong()
            is Long -> v
            is Number -> v.toDouble().takeIf { it == Math.floor(it) && !it.isInfinite() && kotlin.math.abs(it) < 9e15 }?.toLong()
            else -> null
        }
    }

    /** Saldo. Fora do combinado (campo faltando, negativo, acima de 21 milhões de BTC): erro. */
    fun parseBalance(body: String): BtcBalance {
        val o = runCatching { JSONObject(body.trim()) }.getOrNull() ?: throw IllegalArgumentException("o saldo não veio em JSON")
        val confirmed = longOf(o, "confirmed_sats") ?: throw IllegalArgumentException("faltou confirmed_sats")
        require(confirmed in 0..MAX_SATS) { "confirmed_sats fora do possível" }
        val pending = longOf(o, "unconfirmed_sats") ?: 0L
        require(pending in -MAX_SATS..MAX_SATS) { "unconfirmed_sats fora do possível" }
        val brl = if (o.has("brl_per_btc") && !o.isNull("brl_per_btc")) o.optDouble("brl_per_btc", Double.NaN) else Double.NaN
        return BtcBalance(confirmed, pending, brl.takeIf { it.isFinite() && it > 0.0 && it < 1e10 })
    }

    private val txidRx = Regex("^[0-9A-Za-z]{8,100}$")

    /** Transações. Cada uma fora do combinado fica de fora (conta em [Pair.second]); a lista toda fora: erro. */
    fun parseTransactions(body: String): Pair<List<BtcTransaction>, Int> {
        val a = runCatching { JSONArray(body.trim()) }.getOrNull() ?: throw IllegalArgumentException("as transações não vieram em lista JSON")
        var skipped = 0
        val out = ArrayList<BtcTransaction>()
        for (i in 0 until minOf(a.length(), MAX_TX)) {
            val o = a.optJSONObject(i)
            val t = o?.let { tx(it) }
            if (t == null) skipped++ else out += t
        }
        skipped += (a.length() - MAX_TX).coerceAtLeast(0)
        return out.distinctBy { it.txid to it.isIncoming } to skipped
    }

    private fun tx(o: JSONObject): BtcTransaction? {
        val txid = o.optString("txid", "").takeIf { txidRx.matches(it) } ?: return null
        val dir = o.optString("direction", "").lowercase()
        if (dir != "in" && dir != "out") return null
        val amount = longOf(o, "amount_sats")?.takeIf { it in 0..MAX_SATS } ?: return null
        val fee = if (o.has("fee_sats") && !o.isNull("fee_sats")) (longOf(o, "fee_sats")?.takeIf { it in 0..MAX_SATS } ?: return null) else null
        val conf = longOf(o, "confirmations")?.takeIf { it in 0..10_000_000 }?.toInt() ?: return null
        val time = if (o.has("timestamp") && !o.isNull("timestamp")) (longOf(o, "timestamp")?.takeIf { it in 1_230_000_000L..32_503_680_000L } ?: return null) else null
        return BtcTransaction(txid, dir == "in", amount, fee, conf, time)
    }

    fun snapshot(b: BtcBalance, txs: Pair<List<BtcTransaction>, Int>) =
        BtcWalletSnapshot(b.confirmedSats, b.unconfirmedSats, b.brlPerBtc, txs.first, txs.second)

    // ---------- estados (o antigo BtcWalletViewModel) ----------

    /** Começou a carregar: com dados na tela, fica "atualizando"; sem, "carregando". */
    fun starting(prev: BtcUi): BtcUi = (prev as? BtcUi.Ready)?.copy(refreshing = true, refreshError = null) ?: BtcUi.Loading

    /** Terminou: deu certo → dados novos; deu erro → mantém os anteriores com o aviso, ou tela de erro. */
    fun finished(prev: BtcUi, result: Result<BtcWalletSnapshot>, message: (Throwable) -> String): BtcUi =
        result.fold(
            { BtcUi.Ready(it) },
            { e -> (prev as? BtcUi.Ready)?.copy(refreshing = false, refreshError = message(e)) ?: BtcUi.Error(message(e)) },
        )

    /** Recado de um código HTTP. */
    fun httpMessage(code: Int): String = when (code) {
        401, 403 -> "A API da wallet recusou o acesso. Confira o token."
        404 -> "Wallet não encontrada na API."
        in 300..399 -> "A API mandou para outro endereço. O Hélio não segue redirecionamento."
        429 -> "A API da wallet pediu para esperar (muitas leituras). Tente daqui a pouco."
        else -> "A API da wallet respondeu com erro $code."
    }

    // ---------- formatação (pt-BR) ----------

    private val ptBr: Locale = Locale.forLanguageTag("pt-BR")

    /** "0,12345678 BTC" (sempre 8 casas). */
    fun btc(sats: Long): String {
        val v = BigDecimal(sats).movePointLeft(8).setScale(8, RoundingMode.UNNECESSARY)
        val f = java.text.DecimalFormat("#,##0.00000000", java.text.DecimalFormatSymbols(ptBr))
        return f.format(v) + " BTC"
    }

    /** "12.345.678 sats". */
    fun sats(sats: Long): String = String.format(ptBr, "%,d sats", sats)

    /** "R$ 67.901,23" (espaço comum, para não quebrar em telas estreitas). */
    fun brl(value: BigDecimal): String = NumberFormat.getCurrencyInstance(ptBr).format(value).replace(' ', ' ')

    fun shortTxid(txid: String): String = if (txid.length <= 16) txid else "${txid.take(8)}…${txid.takeLast(8)}"

    /** "05/12/2026 18:59" no fuso do celular. */
    fun date(sec: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
        java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone).format(java.time.Instant.ofEpochSecond(sec))

    /** Linha de status de uma transação: "Pendente", a data ou "N conf.". */
    fun status(t: BtcTransaction, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String = when {
        t.isPending -> "Pendente"
        t.timeSec != null -> date(t.timeSec, zone)
        else -> "${t.confirmations} conf."
    }

    /** Valor da linha: "+0,00050000 BTC" / "−0,01200000 BTC", ou a máscara. */
    fun amount(t: BtcTransaction, hidden: Boolean): String =
        if (hidden) MASK else (if (t.isIncoming) "+" else "−") + btc(t.amountSats)
}
