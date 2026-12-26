package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId

/** O que enviar. */
/** [mint] = a moeda na rede Solana (null = o próprio SOL). 1.85.0: USDT. */
enum class SendAsset(val label: String, val decimals: Int, val mint: String?) {
    SOL("SOL", 9, null), USDC("USDC", 6, WalletLogic.USDC_MINT), USDT("USDT", 6, WalletLogic.USDT_MINT);
    val token: Boolean get() = mint != null
    /** Valor em unidades (6 ou 9 casas) escrito do jeito brasileiro, com o nome da moeda. */
    fun show(units: Long): String = when (this) {
        SOL -> WalletLogic.sol(units / 1e9)
        USDC -> WalletLogic.usdc(units / 1e6)
        USDT -> WalletLogic.usdt(units / 1e6)
    }
}

/** Limites que VOCÊ define (em reais). Sem eles, a Wallet não envia. */
data class SendLimits(val perSendBrl: Double, val perDayBrl: Double)

/** Um envio feito (para o limite do dia e para saber quais endereços você já usou). */
data class SentRecord(val at: Long, val to: String, val brl: Double)

/** Como a conta do destino está na rede. */
data class DestInfo(val exists: Boolean, val owner: String?, val onCurve: Boolean)

/** Conta de USDC sua (de onde sai o envio). */
data class TokenAccount(val address: String, val units: Long)

/** Tudo conferido: o que vai ser assinado. */
data class SendPlan(
    val asset: SendAsset,
    val to: String,
    val units: Long,
    val feeLamports: Long,
    /** Cria a conta USDC do destino (quem envia paga o aluguel dela). */
    val createsAta: Boolean,
    /** Sai da sua carteira em SOL (valor, se for SOL, + taxa + aluguel da conta nova). */
    val solOutLamports: Long,
    val brl: Double?,
    val newAddress: Boolean,
    /** Endereço que você já usou e que começa ou termina igual (aviso, não bloqueio). */
    val partlyLike: String?,
    val source: String?,
)

/**
 * Regras do envio (fase 3, 1.3.0). Lógica pura.
 * - Limite por envio e por dia, em reais, que você define (mudar pede a digital).
 * - Endereço novo: você digita as 4 primeiras e as 4 últimas letras antes da digital.
 * - Endereço que começa E termina igual a um que você já usou, mas é outro: barrado (golpe do endereço parecido).
 *   1.14.0: compara com tudo o que você já usou e com quem já mandou valor para você ([AddressGuard]).
 * - A carteira guarda sempre o mínimo da rede (0,00089 SOL) para continuar existindo e pagar as próximas taxas.
 */
object WalletSend {
    const val CHECK = 4

    fun units(asset: SendAsset, amount: BigDecimal): Long = amount.movePointRight(asset.decimals).setScale(0, RoundingMode.DOWN).longValueExact()
    fun amount(asset: SendAsset, units: Long): BigDecimal = BigDecimal.valueOf(units, asset.decimals).stripTrailingZeros()

    /** "0,03", "0.03", "1.234,50" → unidades da moeda; ou a frase do problema. */
    fun parseAmount(asset: SendAsset, raw: String): Pair<Long?, String?> {
        var t = raw.trim().replace(" ", "")
        if (t.isEmpty()) return null to null
        if (',' in t && '.' in t) t = t.replace(".", "")
        t = t.replace(',', '.')
        if (!Regex("^\\d+(\\.\\d+)?$").matches(t)) return null to "Valor inválido. Use só números, ex.: 0,05."
        val bd = BigDecimal(t)
        if (bd.scale() > asset.decimals) return null to "O ${asset.label} tem no máximo ${asset.decimals} casas depois da vírgula."
        val u = runCatching { units(asset, bd) }.getOrNull() ?: return null to "Valor grande demais."
        if (u <= 0) return null to "O valor precisa ser maior que zero."
        return u to null
    }

    fun limitsProblem(perSend: Double?, perDay: Double?): String? = when {
        perSend == null || perDay == null -> "Preencha os dois limites."
        perSend <= 0 || perDay <= 0 -> "Os limites precisam ser maiores que zero."
        perSend > perDay -> "O limite por envio não pode passar o do dia."
        else -> null
    }

    fun parseBrl(raw: String): Double? {
        var t = raw.trim().removePrefix("R$").replace(" ", "")
        if (',' in t && '.' in t) t = t.replace(".", "")
        return t.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun spentToday(log: List<SentRecord>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Double {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return log.filter { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }.sumOf { it.brl }
    }

    /** Passa dos limites? null = cabe. */
    fun overLimit(brl: Double?, limits: SendLimits?, spent: Double): String? = when {
        limits == null -> "Defina antes os seus limites de envio."
        brl == null -> "Sem a cotação em reais agora, não dá para conferir o seu limite. Ligue o conector Cotações e tente de novo."
        brl > limits.perSendBrl + 0.005 -> "Passa do seu limite por envio (${WalletLogic.brl(limits.perSendBrl)})."
        spent + brl > limits.perDayBrl + 0.005 -> "Passa do seu limite do dia: já foram ${WalletLogic.brl(spent)} de ${WalletLogic.brl(limits.perDayBrl)}."
        else -> null
    }

    /** Endereço que começa e termina igual a um conhecido, mas é outro (golpe). 1.14.0: régua do [AddressGuard]. */
    fun lookAlike(to: String, known: Collection<String>): String? = AddressGuard.lookAlike(to, known)

    /** Parecido só no começo ou só no fim: vira aviso na revisão. */
    fun partlyLike(to: String, known: Collection<String>): String? = AddressGuard.partlyLike(to, known)

    /** Conferência do endereço novo (maiúsculas e minúsculas importam). */
    fun codeOk(to: String, start: String, end: String): Boolean = start.trim() == to.take(CHECK) && end.trim() == to.takeLast(CHECK)

    /**
     * Confere tudo e monta o plano. [solLamports] = seu saldo em SOL; [usdc] = suas contas de USDC;
     * [destAta] = a conta USDC do destino já existe? (só para USDC).
     */
    fun plan(
        asset: SendAsset, from: String, to: String, units: Long,
        solLamports: Long, usdc: List<TokenAccount>, dest: DestInfo, destAtaExists: Boolean,
        brl: Double?, known: Collection<String>,
        /** 1.14.0: endereços que o extrato marcou como golpe (mandaram poeira ou "zero" imitando um seu). */
        poison: Collection<String> = emptySet(),
        /** 1.14.0: com quem comparar para pegar o parecido (o que você usou + quem já te pagou). Padrão: [known]. */
        compare: Collection<String> = known,
    ): Pair<SendPlan?, String?> {
        if (!WalletLogic.validAddress(to)) return null to "Esse endereço não é da rede Solana."
        if (to == from) return null to "Esse é o endereço da própria carteira."
        if (to == WalletLogic.USDC_MINT || to == WalletLogic.USDT_MINT || to in setOf(WalletTx.SYSTEM_PROGRAM, WalletTx.TOKEN_PROGRAM, WalletTx.ATA_PROGRAM))
            return null to "Esse endereço é de um programa da rede, não de uma carteira."
        if (AddressGuard.contains(poison, to) && !AddressGuard.contains(known, to)) return null to AddressGuard.blockText(to, null, WalletLogic::short)
        lookAlike(to, compare)?.let { return null to AddressGuard.blockText(to, it, WalletLogic::short) }
        if (dest.exists && dest.owner != WalletTx.SYSTEM_PROGRAM) return null to "Esse endereço não é de uma carteira (é uma conta de programa ou de token). Peça o endereço da carteira."
        if (!dest.onCurve) return null to "Esse endereço é de um programa, não de uma carteira."
        val fee = WalletTx.FEE_LAMPORTS
        return when (asset) {
            SendAsset.SOL -> {
                if (!dest.exists && units < WalletTx.RENT_MIN_LAMPORTS) return null to "Para uma carteira que ainda não existe na rede, o mínimo é 0,00089 SOL."
                val out = units + fee
                if (solLamports - out < WalletTx.RENT_MIN_LAMPORTS) return null to "Saldo insuficiente: a carteira precisa guardar 0,00089 SOL e pagar a taxa. Máximo agora: ${WalletLogic.sol(maxSol(solLamports) / 1e9)}."
                SendPlan(asset, to, units, fee, false, out, brl, to !in known, partlyLike(to, compare), null) to null
            }
            SendAsset.USDC, SendAsset.USDT -> {
                // [usdc] = as suas contas DESTA moeda (o nome ficou do tempo em que só havia USDC)
                val src = usdc.filter { it.units >= units }.maxByOrNull { it.units }
                    ?: return null to "Saldo de ${asset.label} insuficiente (você tem ${asset.show(usdc.sumOf { it.units })})."
                val create = !destAtaExists
                val out = fee + if (create) WalletTx.TOKEN_ACCOUNT_RENT else 0
                if (solLamports - out < WalletTx.RENT_MIN_LAMPORTS) return null to
                    "Falta SOL para a taxa${if (create) " e para abrir a conta ${asset.label} do destino (0,00204 SOL)" else ""}. Mande um pouco de SOL para a carteira antes."
                SendPlan(asset, to, units, fee, create, out, brl, to !in known, partlyLike(to, compare), src.address) to null
            }
        }
    }

    /** Máximo de SOL que dá para enviar: saldo menos a taxa e o mínimo que fica. */
    fun maxSol(solLamports: Long): Long = (solLamports - WalletTx.FEE_LAMPORTS - WalletTx.RENT_MIN_LAMPORTS).coerceAtLeast(0)

    // ---------- conversa com a rede (JSON-RPC) ----------

    private fun rpc(id: Int, method: String, params: JSONArray) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString()

    fun accountInfoBody(address: String) = rpc(3, "getAccountInfo", JSONArray().put(address).put(JSONObject().put("encoding", "base64").put("commitment", "confirmed")))

    fun parseAccountInfo(json: String, address: String): DestInfo {
        val v = JSONObject(json).optJSONObject("result")?.opt("value")
        val onCurve = runCatching { WalletTx.onCurve(WalletTx.key(address)) }.getOrDefault(false)
        if (v == null || v == JSONObject.NULL || v !is JSONObject) return DestInfo(false, null, onCurve)
        return DestInfo(true, v.optString("owner").ifBlank { null }, onCurve)
    }

    fun blockhashBody() = rpc(4, "getLatestBlockhash", JSONArray().put(JSONObject().put("commitment", "confirmed")))
    fun parseBlockhash(json: String): String? = runCatching { JSONObject(json).getJSONObject("result").getJSONObject("value").getString("blockhash") }.getOrNull()

    /** Suas contas de USDC com o saldo em unidades (6 casas). */
    fun parseUsdcAccounts(json: String): List<TokenAccount> = parseTokenAccounts(json, WalletLogic.USDC_MINT)

    /** Suas contas de uma moeda ([mint]) com o saldo em unidades; contas de outra moeda ficam de fora. */
    fun parseTokenAccounts(json: String, mint: String): List<TokenAccount> {
        val a = runCatching { JSONObject(json).optJSONObject("result")?.optJSONArray("value") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val info = o.optJSONObject("account")?.optJSONObject("data")?.optJSONObject("parsed")?.optJSONObject("info") ?: return@mapNotNull null
            if (info.optString("mint") != mint) return@mapNotNull null
            val units = info.optJSONObject("tokenAmount")?.optString("amount")?.toLongOrNull() ?: return@mapNotNull null
            TokenAccount(o.optString("pubkey"), units)
        }
    }

    fun parseLamports(json: String): Long? = runCatching { JSONObject(json).getJSONObject("result").getLong("value") }.getOrNull()

    fun sendBody(txBase64: String) = rpc(5, "sendTransaction", JSONArray().put(txBase64).put(JSONObject().put("encoding", "base64").put("preflightCommitment", "confirmed").put("maxRetries", 5)))

    /** Resposta do envio: a assinatura (id) ou a frase do erro da rede. */
    fun parseSend(json: String): Pair<String?, String?> {
        val o = JSONObject(json)
        o.optJSONObject("error")?.let { e ->
            val msg = e.optString("message").ifBlank { "erro da rede" }
            val logs = e.optJSONObject("data")?.optJSONArray("logs")
            val hint = logs?.let { l -> (0 until l.length()).map { l.optString(it) }.lastOrNull { "insufficient" in it.lowercase() || "error" in it.lowercase() } }
            return null to (msg + (hint?.let { " ($it)" } ?: "")).take(300)
        }
        return o.optString("result").ifBlank { null } to null
    }

    fun statusBody(sig: String) = rpc(6, "getSignatureStatuses", JSONArray().put(JSONArray().put(sig)).put(JSONObject().put("searchTransactionHistory", false)))

    enum class TxState { PENDING, CONFIRMED, FAILED }

    fun parseStatus(json: String): TxState {
        val v = runCatching { JSONObject(json).getJSONObject("result").getJSONArray("value").opt(0) }.getOrNull()
        if (v == null || v == JSONObject.NULL || v !is JSONObject) return TxState.PENDING
        if (v.opt("err") != null && v.opt("err") != JSONObject.NULL) return TxState.FAILED
        return when (v.optString("confirmationStatus")) { "confirmed", "finalized" -> TxState.CONFIRMED; else -> TxState.PENDING }
    }

    // ---------- guardar (texto simples, quem cifra é o cofre) ----------

    fun encodeLimits(l: SendLimits) = JSONObject().put("s", l.perSendBrl).put("d", l.perDayBrl).toString()
    fun decodeLimits(s: String): SendLimits? = runCatching { JSONObject(s).let { SendLimits(it.getDouble("s"), it.getDouble("d")) } }.getOrNull()

    fun encodeLog(log: List<SentRecord>) = JSONArray().apply { log.forEach { put(JSONObject().put("t", it.at).put("a", it.to).put("b", it.brl)) } }.toString()
    fun decodeLog(s: String): List<SentRecord> = runCatching {
        val a = JSONArray(s)
        (0 until a.length()).map { a.getJSONObject(it) }.map { SentRecord(it.getLong("t"), it.getString("a"), it.getDouble("b")) }
    }.getOrDefault(emptyList())

    /** Guarda só o necessário: envios dos últimos 400 dias (endereços usados) e no máximo 500. */
    fun trim(log: List<SentRecord>, now: Long): List<SentRecord> = log.filter { now - it.at < 400L * 86_400_000 }.takeLast(500)
}
