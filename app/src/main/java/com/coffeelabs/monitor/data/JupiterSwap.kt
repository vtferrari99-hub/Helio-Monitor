package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

/** Cotação da Jupiter com a transação pronta para assinar (ainda sem a sua assinatura). */
data class SwapQuote(
    val inputMint: String,
    val outputMint: String,
    val inAmount: Long,
    val outAmount: Long,
    /** O mínimo que chega com a derrapagem máxima (a troca falha se vier menos). */
    val minOut: Long,
    val slippageBps: Int,
    val priceImpactPct: Double?,
    val feeBps: Int,
    val router: String,
    val taker: String,
    val gasless: Boolean,
    val transaction: ByteArray,
    val lastValidBlockHeight: Long?,
    val at: Long,
    /** Id da cotação na Jupiter (para mandar a transação assinada pelo /execute). */
    val requestId: String = "",
)

/** Resposta do /execute da Jupiter: entrou ou não, o id e a frase do problema. */
data class ExecResult(val ok: Boolean, val signature: String?, val why: String?)

/** Conta de token sua, como a rede guarda (165 bytes). */
data class TokenState(val mint: String, val owner: String, val amount: Long, val delegate: String?, val closeAuthority: String?)

/** Estado de uma conta depois da simulação. null no campo [lamports] = a conta não existe depois. */
data class SimAccount(val lamports: Long?, val owner: String?, val data: ByteArray?)

data class SimResult(val err: String?, val logs: List<String>, val accounts: List<SimAccount?>)

/** O que existe antes da troca: o seu SOL, a sua conta USDC (se já existe) e as suas outras contas de token. */
data class SwapBefore(val lamports: Long, val usdcAta: String, val usdcUnits: Long, val others: Map<String, TokenState>)

/**
 * O que a simulação da rede mostrou: quanto o seu SOL e o seu USDC mudam (depois − antes).
 * Vender SOL: [solOut] > 0 e [usdcIn] > 0. Comprar SOL: [solIn] > 0 e [usdcOut] > 0.
 */
data class SwapEffect(val solDelta: Long, val usdcDelta: Long) {
    val solOut: Long get() = -solDelta
    val usdcIn: Long get() = usdcDelta
    val solIn: Long get() = solDelta
    val usdcOut: Long get() = -usdcDelta
}

/** Sentido da troca. */
enum class SwapSide(val inMint: String, val outMint: String, val inDecimals: Int, val outDecimals: Int, val inLabel: String, val outLabel: String) {
    /** Vender SOL por USDC (o bot e "Vender SOL" na aba Trocar). */
    SELL_SOL(JupiterSwap.WSOL_MINT, WalletLogic.USDC_MINT, 9, 6, "SOL", "USDC"),
    /** Comprar SOL com USDC (aba Trocar, 1.5.0). */
    BUY_SOL(WalletLogic.USDC_MINT, JupiterSwap.WSOL_MINT, 6, 9, "USDC", "SOL"),
}

/**
 * Troca SOL ⇄ USDC pela Jupiter (fase 4, 1.4.0; comprar SOL na 1.5.0), conferida antes da digital. Lógica pura, testada.
 *
 * A Jupiter monta a transação; o Hélio não confia nela de olhos fechados:
 *  1. a cotação tem de ser exatamente o que foi pedido (moedas, valor, quem assina, derrapagem);
 *  2. a transação só pode ter uma assinatura (a sua), com você pagando a taxa, e só programas conhecidos
 *     (Jupiter, orçamento de computação, System, Token e conta associada), cada um só com as instruções esperadas;
 *  3. a rede simula a transação e o Hélio confere o resultado: sai no máximo o SOL pedido + taxas, entra pelo menos
 *     o mínimo de USDC, nenhuma outra conta de token sua perde nada nem ganha "delegado", e a sua carteira continua sua.
 * Só depois disso a tela pede a digital. Assinar é Ed25519 sobre a mensagem, igual ao envio.
 */
object JupiterSwap {
    const val HOST = "api.jup.ag"
    const val BASE = "https://api.jup.ag/swap/v2"
    const val WSOL_MINT = "So11111111111111111111111111111111111111112"
    const val JUP_PROGRAM = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
    const val COMPUTE_BUDGET = "ComputeBudget111111111111111111111111111111"
    const val TOKEN_2022 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
    /** Só o roteador da própria Jupiter (programa conhecido, uma assinatura só, você paga a taxa). */
    const val EXCLUDE = "jupiterz,dflow,okx"

    /** Taxa de prioridade máxima aceita: 0,002 SOL. */
    const val MAX_PRIORITY_LAMPORTS = 2_000_000L
    /** Além do SOL trocado, o máximo que pode sair: taxas, prioridade e contas novas (aluguel). 0,005 SOL. */
    const val MAX_EXTRA_LAMPORTS = 5_000_000L
    /** Cotação abaixo do preço de mercado além da derrapagem + isso: barrada. */
    const val MAX_GAP_PCT = 2.0

    private val b64e = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    // ---------- 1. cotação ----------

    fun orderUrl(lamports: Long, taker: String, slippageBps: Int): String = orderUrl(SwapSide.SELL_SOL, lamports, taker, slippageBps)

    fun orderUrl(side: SwapSide, amount: Long, taker: String, slippageBps: Int): String {
        require(amount > 0 && WalletLogic.validAddress(taker))
        return "$BASE/order?inputMint=${side.inMint}&outputMint=${side.outMint}&amount=$amount&taker=$taker" +
            "&slippageBps=$slippageBps&swapMode=ExactIn&excludeRouters=$EXCLUDE"
    }

    /** Comprar SOL: o mínimo de SOL na carteira antes, para a taxa da rede e a conta temporária de wSOL (0,003 SOL). */
    const val BUY_MIN_LAMPORTS = 3_000_000L

    private fun JSONObject.long(k: String): Long? = opt(k)?.toString()?.toLongOrNull()

    /** Lê a resposta de /order. Devolve a cotação ou a frase do problema. */
    fun parseOrder(json: String, now: Long): Pair<SwapQuote?, String?> {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null to "a Jupiter mandou uma resposta estranha"
        val tx = o.optString("transaction", "")
        if (tx.isBlank() || tx == "null") {
            val why = o.optString("errorMessage").ifBlank { o.optString("error") }.ifBlank { "sem transação" }
            return null to "a Jupiter não montou a troca: ${why.take(160)}"
        }
        val bytes = runCatching { b64d.decode(tx) }.getOrNull() ?: return null to "a transação da Jupiter não abriu"
        val q = SwapQuote(
            inputMint = o.optString("inputMint"),
            outputMint = o.optString("outputMint"),
            inAmount = o.long("inAmount") ?: return null to "a cotação veio sem o valor de entrada",
            outAmount = o.long("outAmount") ?: return null to "a cotação veio sem o valor de saída",
            minOut = o.long("otherAmountThreshold") ?: return null to "a cotação veio sem o mínimo",
            slippageBps = o.optInt("slippageBps", -1),
            priceImpactPct = o.opt("priceImpact")?.toString()?.toDoubleOrNull()?.let { it * 100 },
            feeBps = o.optInt("feeBps", 0),
            router = o.optString("router"),
            taker = o.optString("taker"),
            gasless = o.optBoolean("gasless", false),
            transaction = bytes,
            lastValidBlockHeight = o.long("lastValidBlockHeight"),
            at = now,
            requestId = o.optString("requestId"),
        )
        return q to null
    }

    /** A cotação é o que foi pedido? [usdPrice] = preço do SOL no mercado (Coinbase), para pegar cotação muito baixa. */
    fun quoteProblem(q: SwapQuote, lamports: Long, taker: String, slippageBps: Int, usdPrice: Double?): String? =
        quoteProblem(SwapSide.SELL_SOL, q, lamports, taker, slippageBps, usdPrice)

    /** Quanto deveria vir, em unidades da moeda de saída, pelo preço do SOL em dólar (o USDC vale 1 dólar). */
    fun fairOut(side: SwapSide, amount: Long, usdPrice: Double): Double = when (side) {
        SwapSide.SELL_SOL -> amount / 1e9 * usdPrice * 1e6
        SwapSide.BUY_SOL -> amount / 1e6 / usdPrice * 1e9
    }

    fun quoteProblem(side: SwapSide, q: SwapQuote, amount: Long, taker: String, slippageBps: Int, usdPrice: Double?): String? {
        if (q.inputMint != side.inMint || q.outputMint != side.outMint) return "a cotação veio com outras moedas"
        if (q.inAmount != amount) return "a cotação veio com outro valor de ${side.inLabel}"
        if (q.taker.isNotBlank() && q.taker != taker) return "a cotação veio para outra carteira"
        if (q.gasless) return "a Jupiter mandou uma troca \"sem taxa\" (outra pessoa assinaria junto): recusei"
        if (q.slippageBps < 0 || q.slippageBps > slippageBps) return "a cotação veio com derrapagem maior que a sua"
        if (q.minOut <= 0 || q.minOut > q.outAmount) return "o mínimo da cotação não fecha"
        if (usdPrice != null && usdPrice > 0) {
            val fair = fairOut(side, amount, usdPrice)
            val floor = fair * (1 - slippageBps / 10_000.0 - MAX_GAP_PCT / 100)
            if (q.minOut < floor) return "a cotação está muito abaixo do preço de mercado (${WalletLogic.usd(usdPrice)}): recusei"
        }
        return null
    }

    // ---------- 2. a transação ----------

    class Ix(val program: Int, val accounts: IntArray, val data: ByteArray)
    class Lookup(val table: ByteArray, val writable: ByteArray, val readonly: ByteArray)
    class ParsedTx(
        val signatures: Int,
        val messageOffset: Int,
        val message: ByteArray,
        /** -1 = legado; 0 = v0. */
        val version: Int,
        val requiredSigs: Int,
        val readonlySigned: Int,
        val readonlyUnsigned: Int,
        val keys: List<ByteArray>,
        val blockhash: ByteArray,
        val ixs: List<Ix>,
        val lookups: List<Lookup>,
    )

    private class Reader(val b: ByteArray, var i: Int = 0) {
        fun u8(): Int { require(i < b.size) { "transação curta" }; return b[i++].toInt() and 0xff }
        fun bytes(n: Int): ByteArray { require(n >= 0 && i + n <= b.size) { "transação curta" }; return b.copyOfRange(i, i + n).also { i += n } }
        fun compact(): Int {
            var v = 0
            for (s in 0 until 3) {
                val x = u8()
                v = v or ((x and 0x7f) shl (7 * s))
                if (x and 0x80 == 0) return v
            }
            error("número compacto inválido")
        }
    }

    fun parse(tx: ByteArray): ParsedTx {
        val r = Reader(tx)
        val nSig = r.compact()
        require(nSig in 1..8) { "número de assinaturas estranho" }
        r.bytes(64 * nSig)
        val msgStart = r.i
        val first = r.b.getOrNull(r.i)?.toInt()?.and(0xff) ?: error("transação curta")
        val version = if (first and 0x80 != 0) { r.u8(); first and 0x7f } else -1
        require(version == -1 || version == 0) { "versão de transação desconhecida ($version)" }
        val req = r.u8(); val roS = r.u8(); val roU = r.u8()
        val nKeys = r.compact()
        require(nKeys in 1..256) { "contas demais" }
        val keys = (0 until nKeys).map { r.bytes(32) }
        val bh = r.bytes(32)
        val nIx = r.compact()
        require(nIx in 1..64) { "instruções demais" }
        val ixs = (0 until nIx).map {
            val prog = r.u8()
            val na = r.compact()
            val acc = IntArray(na) { r.u8() }
            val nd = r.compact()
            Ix(prog, acc, r.bytes(nd))
        }
        val lookups = if (version == 0) (0 until r.compact()).map {
            val t = r.bytes(32)
            val w = r.bytes(r.compact())
            val ro = r.bytes(r.compact())
            Lookup(t, w, ro)
        } else emptyList()
        require(r.i == tx.size) { "sobrou coisa no fim da transação" }
        return ParsedTx(nSig, msgStart, tx.copyOfRange(msgStart, tx.size), version, req, roS, roU, keys, bh, ixs, lookups)
    }

    private fun le(d: ByteArray, from: Int, n: Int): Long {
        var v = 0L
        for (k in 0 until n) v = v or ((d[from + k].toLong() and 0xff) shl (8 * k))
        return v
    }

    /** Taxa de prioridade pedida pelas instruções de orçamento (limite × preço por unidade). */
    fun priorityLamports(t: ParsedTx): Long {
        var limit = 200_000L * t.ixs.count { WalletKeys.base58(t.keys[it.program]) != COMPUTE_BUDGET }.coerceAtLeast(1)
        var micro = 0L
        for (ix in t.ixs) {
            if (WalletKeys.base58(t.keys[ix.program]) != COMPUTE_BUDGET || ix.data.isEmpty()) continue
            when (ix.data[0].toInt()) {
                2 -> if (ix.data.size >= 5) limit = le(ix.data, 1, 4)
                3 -> if (ix.data.size >= 9) micro = le(ix.data, 1, 8)
            }
        }
        if (micro < 0) return Long.MAX_VALUE
        return runCatching { Math.multiplyExact(limit, micro) / 1_000_000 }.getOrDefault(Long.MAX_VALUE)
    }

    /** A transação tem só o que uma troca precisa? null = sim; senão, o motivo da recusa. */
    fun txProblem(t: ParsedTx, taker: String): String? {
        if (t.signatures != 1 || t.requiredSigs != 1) return "a transação pede ${t.requiredSigs} assinaturas (só aceito a sua)"
        if (WalletKeys.base58(t.keys[0]) != taker) return "quem paga a taxa não é a sua carteira"
        if (t.readonlySigned != 0) return "a sua carteira entraria só para leitura (estranho)"
        val allowed = setOf(JUP_PROGRAM, COMPUTE_BUDGET, WalletTx.SYSTEM_PROGRAM, WalletTx.TOKEN_PROGRAM, TOKEN_2022, WalletTx.ATA_PROGRAM)
        var jup = false
        for (ix in t.ixs) {
            if (ix.program >= t.keys.size || ix.program == 0) return "a transação chama um programa escondido"
            val prog = WalletKeys.base58(t.keys[ix.program])
            if (prog !in allowed) return "a transação chama um programa desconhecido (${WalletLogic.short(prog)})"
            when (prog) {
                JUP_PROGRAM -> jup = true
                WalletTx.SYSTEM_PROGRAM -> {
                    // só "transfer" (embrulhar SOL em wSOL). Nada de trocar o dono da sua conta.
                    if (ix.data.size < 4 || le(ix.data, 0, 4) != 2L) return "a transação mexe na sua conta de um jeito que uma troca não precisa"
                }
                WalletTx.TOKEN_PROGRAM, TOKEN_2022 -> {
                    val op = ix.data.firstOrNull()?.toInt() ?: return "instrução de token vazia"
                    when (op) {
                        17 -> Unit // SyncNative: atualiza o wSOL
                        9 -> if (ix.accounts.size < 3 || ix.accounts[1] != 0 || ix.accounts[2] != 0) return "a transação fecharia uma conta mandando o saldo para outra carteira"
                        else -> return "a transação faz com o seu token algo que uma troca não precisa (operação $op)"
                    }
                }
                WalletTx.ATA_PROGRAM -> if (ix.data.size > 1 || (ix.data.size == 1 && ix.data[0].toInt() !in 0..1)) return "instrução estranha de conta de token"
                COMPUTE_BUDGET -> Unit
            }
        }
        if (!jup) return "a transação não passa pela Jupiter"
        if (priorityLamports(t) > MAX_PRIORITY_LAMPORTS) return "taxa de prioridade alta demais"
        return null
    }

    /** Assina a mensagem e devolve a transação pronta e o id (assinatura). */
    fun sign(t: ParsedTx, privateKey: ByteArray): Pair<ByteArray, String> {
        check(t.signatures == 1) { "só assino transação de uma assinatura" }
        val sig = WalletTx.sign(t.message, privateKey)
        val out = ByteArrayOutputStream()
        out.write(WalletTx.compact(1)); out.write(sig); out.write(t.message)
        return out.toByteArray() to WalletKeys.base58(sig)
    }

    // ---------- 2b. mandar pela Jupiter (1.5.1) ----------

    const val EXECUTE_URL = "$BASE/execute"

    fun executeBody(signed: ByteArray, q: SwapQuote): String = JSONObject()
        .put("signedTransaction", b64e.encodeToString(signed))
        .put("requestId", q.requestId)
        .apply { q.lastValidBlockHeight?.let { put("lastValidBlockHeight", it.toString()) } }
        .toString()

    /** Lê a resposta do /execute. "Success" = a troca entrou na rede; senão, a frase do motivo em português. */
    fun parseExecute(json: String): ExecResult {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return ExecResult(false, null, "a Jupiter mandou uma resposta estranha")
        val sig = o.optString("signature").ifBlank { null }
        if (o.optString("status") == "Success") return ExecResult(true, sig, null)
        val code = o.optInt("code", 0)
        val why = when (code) {
            -1, -2, -3 -> "a Jupiter não reconheceu a cotação (código $code). Atualize a cotação e tente de novo"
            -1004, -1005 -> "a cotação venceu antes de a troca entrar na rede (código $code). Atualize a cotação e tente de novo"
            -1003 -> "a Jupiter diz que faltou assinatura (código $code)"
            -1000, -2000 -> "a troca não entrou na rede a tempo (código $code). Nada saiu; tente de novo"
            else -> o.optString("error").ifBlank { "a troca falhou" }.take(160) + if (code != 0) " (código $code)" else ""
        }
        return ExecResult(false, sig, why)
    }

    // ---------- 3. simulação ----------

    private fun rpc(id: Int, method: String, params: JSONArray) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString()

    /** Suas contas de token (programa Token) com os bytes, para comparar com a simulação. */
    fun tokenAccountsBody(owner: String) = rpc(
        8, "getTokenAccountsByOwner",
        JSONArray().put(owner).put(JSONObject().put("programId", WalletTx.TOKEN_PROGRAM)).put(JSONObject().put("encoding", "base64").put("commitment", "confirmed")),
    )

    fun parseTokenAccounts(json: String): Map<String, TokenState> {
        val a = runCatching { JSONObject(json).getJSONObject("result").getJSONArray("value") }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, TokenState>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val data = o.optJSONObject("account")?.optJSONArray("data")?.optString(0)?.let { runCatching { b64d.decode(it) }.getOrNull() } ?: continue
            tokenState(data)?.let { out[o.optString("pubkey")] = it }
        }
        return out
    }

    fun tokenState(d: ByteArray): TokenState? {
        if (d.size < 165) return null
        fun key(from: Int) = WalletKeys.base58(d.copyOfRange(from, from + 32))
        fun opt(from: Int) = if (le(d, from, 4) == 1L) key(from + 4) else null
        return TokenState(key(0), key(32), le(d, 64, 8), opt(72), opt(129))
    }

    fun simulateBody(tx: ByteArray, addresses: List<String>) = rpc(
        9, "simulateTransaction",
        JSONArray().put(b64e.encodeToString(tx)).put(
            JSONObject().put("encoding", "base64").put("sigVerify", false).put("replaceRecentBlockhash", false).put("commitment", "confirmed")
                .put("accounts", JSONObject().put("encoding", "base64").put("addresses", JSONArray(addresses))),
        ),
    )

    fun parseSimulate(json: String): SimResult {
        val o = JSONObject(json)
        o.optJSONObject("error")?.let { return SimResult(it.optString("message").ifBlank { "erro da rede" }, emptyList(), emptyList()) }
        val v = o.optJSONObject("result")?.optJSONObject("value") ?: return SimResult("resposta estranha da simulação", emptyList(), emptyList())
        val err = v.opt("err")?.takeIf { it != JSONObject.NULL }?.toString()
        val logs = v.optJSONArray("logs")?.let { l -> (0 until l.length()).map { l.optString(it) } } ?: emptyList()
        val accs = v.optJSONArray("accounts")?.let { a ->
            (0 until a.length()).map { i ->
                val x = a.opt(i)
                if (x == null || x == JSONObject.NULL || x !is JSONObject) null
                else SimAccount(x.long("lamports"), x.optString("owner").ifBlank { null }, x.optJSONArray("data")?.optString(0)?.let { runCatching { b64d.decode(it) }.getOrNull() })
            }
        } ?: emptyList()
        return SimResult(err, logs, accs)
    }

    /** Quais contas pedir na simulação, nesta ordem: a carteira, a conta USDC e as outras contas de token (até 20). */
    fun simAddresses(taker: String, b: SwapBefore): List<String> = listOf(taker, b.usdcAta) + b.others.keys.filter { it != b.usdcAta }.take(20)

    /**
     * Confere o resultado da simulação. Devolve o efeito (o que sai e o que entra) ou o motivo da recusa.
     * [lamports] = SOL pedido na troca; [minOut] = mínimo de USDC da cotação.
     */
    fun effect(sim: SimResult, taker: String, b: SwapBefore, lamports: Long, minOut: Long): Pair<SwapEffect?, String?> =
        effect(SwapSide.SELL_SOL, sim, taker, b, lamports, minOut)

    /**
     * Confere o resultado da simulação nos dois sentidos. Vender: sai no máximo [amount] de SOL + taxas e entra pelo
     * menos [minOut] de USDC. Comprar: sai no máximo [amount] de USDC e entra pelo menos [minOut] de SOL, menos as taxas.
     */
    fun effect(side: SwapSide, sim: SimResult, taker: String, b: SwapBefore, amount: Long, minOut: Long): Pair<SwapEffect?, String?> {
        if (sim.err != null) {
            val hint = sim.logs.lastOrNull { "error" in it.lowercase() || "insufficient" in it.lowercase() || "slippage" in it.lowercase() }
            return null to "a simulação da rede falhou: ${sim.err.take(120)}${hint?.let { " ($it)".take(140) } ?: ""}"
        }
        val addrs = simAddresses(taker, b)
        if (sim.accounts.size != addrs.size) return null to "a simulação não devolveu as suas contas"
        val me = sim.accounts[0] ?: return null to "a simulação apagaria a sua carteira"
        if (me.owner != WalletTx.SYSTEM_PROGRAM) return null to "a simulação mostra a sua carteira mudando de dono: recusei"
        val after = me.lamports ?: return null to "a simulação não mostrou o seu SOL"
        val solDelta = after - b.lamports
        if (after < WalletTx.RENT_MIN_LAMPORTS) return null to "a carteira ficaria sem o mínimo da rede"
        when (side) {
            SwapSide.SELL_SOL -> if (-solDelta > amount + MAX_EXTRA_LAMPORTS) return null to "sairia mais SOL do que o pedido (${WalletLogic.sol(-solDelta / 1e9)}): recusei"
            SwapSide.BUY_SOL -> if (solDelta < minOut - MAX_EXTRA_LAMPORTS) return null to "chegaria menos SOL que o mínimo da cotação"
        }
        val usdc = sim.accounts[1]?.data?.let(::tokenState) ?: return null to "a simulação não mostrou o USDC chegando"
        if (usdc.owner != taker || usdc.mint != WalletLogic.USDC_MINT) return null to "o USDC iria para uma conta que não é sua: recusei"
        if (usdc.delegate != null || (usdc.closeAuthority != null && usdc.closeAuthority != taker)) return null to "a sua conta USDC ganharia outro dono parcial: recusei"
        val usdcDelta = usdc.amount - b.usdcUnits
        when (side) {
            SwapSide.SELL_SOL -> if (usdcDelta < minOut) return null to "chegaria menos USDC que o mínimo da cotação"
            SwapSide.BUY_SOL -> if (-usdcDelta > amount) return null to "sairia mais USDC do que o pedido: recusei"
        }
        for ((i, addr) in addrs.withIndex().drop(2)) {
            val before = b.others[addr] ?: continue
            val now = sim.accounts[i]?.data?.let(::tokenState) ?: return null to "uma conta de token sua sumiria (${WalletLogic.short(addr)}): recusei"
            if (now.owner != before.owner || now.amount < before.amount) return null to "uma conta de token sua perderia saldo (${WalletLogic.short(addr)}): recusei"
            if (now.delegate != before.delegate || now.closeAuthority != before.closeAuthority) return null to "uma conta de token sua ganharia outro dono parcial: recusei"
        }
        return SwapEffect(solDelta, usdcDelta) to null
    }
}
