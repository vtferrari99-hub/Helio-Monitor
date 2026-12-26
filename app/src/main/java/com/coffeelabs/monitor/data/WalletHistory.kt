package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject

enum class FlowDir { IN, OUT }

/** Tipo do movimento no extrato. */
enum class MoveKind { TRANSFER, FEE_ONLY, ACCOUNT_RENT, OTHER }

/** Uma linha do extrato. [units] sempre positivo; [dir] diz se entrou ou saiu. */
data class Movement(
    val sig: String,
    val at: Long?,
    val asset: SendAsset,
    val units: Long,
    val dir: FlowDir,
    val counterpart: String?,
    /** Taxa paga por você nessa transação (só quando foi você quem pagou). */
    val feeLamports: Long,
    val failed: Boolean,
    val kind: MoveKind,
)

/**
 * Extrato da sua carteira (1.3.1), lido da própria rede Solana: as últimas transações do endereço
 * (SOL) ou das suas contas de USDC, e o quanto cada uma mudou o seu saldo. Lógica pura.
 * O valor vem da diferença de saldo antes/depois que a rede registra; a contraparte, das instruções da transação.
 */
object WalletHistory {

    private fun rpc(id: Int, method: String, params: JSONArray) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params)

    fun signaturesBody(address: String, limit: Int, before: String?): String {
        val cfg = JSONObject().put("limit", limit).put("commitment", "confirmed")
        before?.let { cfg.put("before", it) }
        return rpc(7, "getSignaturesForAddress", JSONArray().put(address).put(cfg)).toString()
    }

    data class Sig(val sig: String, val at: Long?, val failed: Boolean)

    fun parseSignatures(json: String): List<Sig> {
        val a = runCatching { JSONObject(json).getJSONArray("result") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val err = o.opt("err")
            Sig(o.optString("signature"), o.opt("blockTime")?.toString()?.toLongOrNull()?.let { it * 1000 }, err != null && err != JSONObject.NULL)
        }.filter { it.sig.isNotBlank() }
    }

    /** Pedido em lote (uma chamada só) das transações, já lidas pela rede. */
    fun txBatchBody(sigs: List<String>): String = JSONArray().apply {
        sigs.forEachIndexed { i, s ->
            put(rpc(i, "getTransaction", JSONArray().put(s).put(JSONObject().put("encoding", "jsonParsed").put("maxSupportedTransactionVersion", 0).put("commitment", "confirmed"))))
        }
    }.toString()

    /** Resposta do lote → transação de cada assinatura (pela ordem do pedido). */
    fun parseTxBatch(json: String, sigs: List<String>): Map<String, JSONObject> {
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyMap()
        val out = HashMap<String, JSONObject>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.opt("id")?.toString()?.toIntOrNull() ?: continue
            val r = o.opt("result") as? JSONObject ?: continue
            sigs.getOrNull(id)?.let { out[it] = r }
        }
        return out
    }

    private fun keys(tx: JSONObject): List<String> {
        val a = tx.optJSONObject("transaction")?.optJSONObject("message")?.optJSONArray("accountKeys") ?: return emptyList()
        return (0 until a.length()).map { i -> (a.opt(i) as? JSONObject)?.optString("pubkey") ?: a.opt(i)?.toString().orEmpty() }
    }

    private fun longs(a: JSONArray?): List<Long> = if (a == null) emptyList() else (0 until a.length()).map { a.opt(it)?.toString()?.toLongOrNull() ?: 0L }

    /** Instruções lidas pela rede (as do topo e as internas). */
    private fun parsedIxs(tx: JSONObject): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        tx.optJSONObject("transaction")?.optJSONObject("message")?.optJSONArray("instructions")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(out::add) }
        tx.optJSONObject("meta")?.optJSONArray("innerInstructions")?.let { inner ->
            for (i in 0 until inner.length()) inner.optJSONObject(i)?.optJSONArray("instructions")?.let { a -> for (j in 0 until a.length()) a.optJSONObject(j)?.let(out::add) }
        }
        return out
    }

    private fun failed(tx: JSONObject): Boolean = tx.optJSONObject("meta")?.opt("err").let { it != null && it != JSONObject.NULL }
    private fun time(tx: JSONObject, fallback: Long?): Long? = tx.opt("blockTime")?.toString()?.toLongOrNull()?.let { it * 1000 } ?: fallback

    /** Quanto o SOL da sua carteira mudou nessa transação. null = não mexeu no seu SOL. */
    fun solMovement(sig: String, tx: JSONObject, me: String, fallbackAt: Long? = null): Movement? {
        val ks = keys(tx)
        val i = ks.indexOf(me)
        if (i < 0) return null
        val meta = tx.optJSONObject("meta") ?: return null
        val pre = longs(meta.optJSONArray("preBalances")).getOrNull(i) ?: return null
        val post = longs(meta.optJSONArray("postBalances")).getOrNull(i) ?: return null
        val delta = post - pre
        val payer = i == 0
        val fee = if (payer) meta.opt("fee")?.toString()?.toLongOrNull() ?: 0L else 0L
        val bad = failed(tx)
        val at = time(tx, fallbackAt)
        if (bad) return if (payer && fee > 0) Movement(sig, at, SendAsset.SOL, fee, FlowDir.OUT, null, fee, true, MoveKind.FEE_ONLY) else null
        val move = delta + fee
        if (delta == 0L) return null
        // contraparte e tipo pelas instruções do System Program
        val sys = parsedIxs(tx).filter { it.optString("program") == "system" }.mapNotNull { ix ->
            val p = ix.optJSONObject("parsed") ?: return@mapNotNull null
            val info = p.optJSONObject("info") ?: return@mapNotNull null
            Triple(p.optString("type"), info.optString("source"), info.optString("destination").ifBlank { info.optString("newAccount") })
        }
        if (move == 0L) return Movement(sig, at, SendAsset.SOL, -delta, FlowDir.OUT, null, fee, false, MoveKind.FEE_ONLY)
        val dir = if (move > 0) FlowDir.IN else FlowDir.OUT
        val hit = if (dir == FlowDir.IN) sys.firstOrNull { it.third == me } else sys.firstOrNull { it.second == me && it.third != me }
        val kind = when {
            hit == null -> MoveKind.OTHER
            hit.first.startsWith("createAccount") -> MoveKind.ACCOUNT_RENT
            else -> MoveKind.TRANSFER
        }
        val other = if (dir == FlowDir.IN) hit?.second else hit?.third
        return Movement(sig, at, SendAsset.SOL, kotlin.math.abs(move), dir, other?.ifBlank { null }, if (dir == FlowDir.OUT) fee else 0L, false, kind)
    }

    private fun tokenUnits(a: JSONArray?, mint: String = WalletLogic.USDC_MINT, ownerIs: (String) -> Boolean): Map<Int, Pair<String, Long>> {
        if (a == null) return emptyMap()
        val out = HashMap<Int, Pair<String, Long>>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("mint") != mint) continue
            val owner = o.optString("owner")
            if (!ownerIs(owner)) continue
            val idx = o.opt("accountIndex")?.toString()?.toIntOrNull() ?: continue
            val units = o.optJSONObject("uiTokenAmount")?.optString("amount")?.toLongOrNull() ?: continue
            out[idx] = owner to units
        }
        return out
    }

    /** Quanto o seu USDC mudou nessa transação. null = não mexeu no seu USDC. */
    fun usdcMovement(sig: String, tx: JSONObject, me: String, fallbackAt: Long? = null): Movement? = tokenMovement(sig, tx, me, SendAsset.USDC, fallbackAt)

    /** 1.85.0: quanto uma moeda ([asset], USDC ou USDT) mudou nessa transação. null = não mexeu nela. */
    fun tokenMovement(sig: String, tx: JSONObject, me: String, asset: SendAsset, fallbackAt: Long? = null): Movement? {
        val mint = asset.mint ?: return null
        val meta = tx.optJSONObject("meta") ?: return null
        if (failed(tx)) return null
        val preAll = tokenUnits(meta.optJSONArray("preTokenBalances"), mint) { true }
        val postAll = tokenUnits(meta.optJSONArray("postTokenBalances"), mint) { true }
        // conta criada na própria transação não aparece no "antes": vale 0
        val idx = preAll.keys + postAll.keys
        fun change(i: Int) = (postAll[i]?.second ?: 0L) - (preAll[i]?.second ?: 0L)
        fun owner(i: Int) = postAll[i]?.first ?: preAll[i]?.first.orEmpty()
        val mine = idx.filter { owner(it) == me }
        val delta = mine.sumOf { change(it) }
        if (delta == 0L) return null
        val dir = if (delta > 0) FlowDir.IN else FlowDir.OUT
        val other = idx.filter { owner(it) != me && (change(it) > 0) == (dir == FlowDir.OUT) && change(it) != 0L }
            .maxByOrNull { kotlin.math.abs(change(it)) }?.let { owner(it) }
        val payerIsMe = keys(tx).firstOrNull() == me
        val fee = if (payerIsMe && dir == FlowDir.OUT) meta.opt("fee")?.toString()?.toLongOrNull() ?: 0L else 0L
        return Movement(sig, time(tx, fallbackAt), asset, kotlin.math.abs(delta), dir, other?.ifBlank { null }, fee, false, MoveKind.TRANSFER)
    }

    /** Título da linha do extrato. */
    fun title(m: Movement): String = when {
        m.failed -> "Transação que falhou (só a taxa)"
        m.kind == MoveKind.FEE_ONLY -> "Taxa da rede (envio de token)"
        m.kind == MoveKind.ACCOUNT_RENT -> m.counterpart?.let { "Conta aberta na rede (${WalletLogic.short(it)})" } ?: "Conta aberta na rede"
        m.dir == FlowDir.IN -> m.counterpart?.let { "Recebido de ${WalletLogic.short(it)}" } ?: "Entrada"
        else -> m.counterpart?.let { "Enviado para ${WalletLogic.short(it)}" } ?: "Saída"
    }

    /** Totais do que aparece no extrato: entrou, saiu. */
    fun totals(list: List<Movement>): Pair<Long, Long> =
        list.filter { it.dir == FlowDir.IN }.sumOf { it.units } to list.filter { it.dir == FlowDir.OUT }.sumOf { it.units }
}
