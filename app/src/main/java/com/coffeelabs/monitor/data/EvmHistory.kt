package com.coffeelabs.monitor.data

import org.json.JSONObject
import java.math.BigInteger
import java.net.URLEncoder
import java.time.Instant

/** Moeda do extrato nas redes do tipo Ethereum. */
enum class EvmAsset(val label: String, val decimals: Int) { ETH("ETH", EvmLogic.ETH_DECIMALS), USDC("USDC", EvmLogic.USDC_DECIMALS), USDT("USDT", EvmLogic.USDC_DECIMALS) }

/**
 * Uma linha do extrato na Ethereum ou na Base. [units] sempre positivo; [dir] diz se entrou ou saiu.
 * [feeOnly] = transação sua que não mexeu no ETH (só pagou a taxa, ex.: um envio de USDC).
 */
data class EvmMove(
    val hash: String,
    val at: Long?,
    val asset: EvmAsset,
    val units: BigInteger,
    val dir: FlowDir,
    val counterpart: String?,
    val feeWei: BigInteger,
    val failed: Boolean,
    val feeOnly: Boolean,
)

/**
 * Extrato da Ethereum e da Base (1.12.2), lido do Blockscout (explorador público, sem chave) de cada rede.
 * Vai só o seu endereço público e, no USDC, o contrato oficial. Lógica pura, testável sem Android.
 *
 * Conferências: o USDC só entra se o contrato da linha for o oficial da rede (o filtro do pedido não basta: a
 * resposta é conferida de novo); toda linha precisa ter você como origem ou destino; hash e endereços fora do
 * formato são descartados; o "ver mais" só aceita parâmetros simples (número, hash, data), para a resposta não
 * conseguir montar um endereço estranho para a próxima chamada.
 *
 * Limite: no ETH entram as transações em que você é origem ou destino direto. ETH que chega por dentro de um
 * contrato (um saque de corretora feito por contrato, por exemplo) não aparece nesta lista.
 */
object EvmHistory {

    const val PAGE = 50
    private val hashRx = Regex("^0x[0-9a-fA-F]{64}$")
    private val keyRx = Regex("^[a-z_]{1,40}$")
    private val valRx = Regex("^[0-9A-Za-z:._+-]{1,80}$")

    fun base(net: EvmNet): String = when (net) {
        EvmNet.ETHEREUM -> "https://eth.blockscout.com/api/v2"
        EvmNet.BASE -> "https://base.blockscout.com/api/v2"
    }

    fun txLink(net: EvmNet, hash: String): String = when (net) {
        EvmNet.ETHEREUM -> "https://etherscan.io/tx/$hash"
        EvmNet.BASE -> "https://basescan.org/tx/$hash"
    }

    /** Endereço do pedido. [page] = os parâmetros do "ver mais" que a resposta anterior deu (já conferidos). */
    fun url(net: EvmNet, asset: EvmAsset, me: String, page: String? = null): String {
        require(EvmKeys.valid(me)) { "endereço Ethereum inválido" }
        val q = buildList {
            EvmLogic.contract(net, asset)?.let { add("type=ERC-20"); add("token=$it") }
            page?.let { add(it) }
        }.joinToString("&")
        val path = if (asset == EvmAsset.ETH) "transactions" else "token-transfers"
        return base(net) + "/addresses/" + me + "/" + path + if (q.isEmpty()) "" else "?$q"
    }

    /** "next_page_params" da resposta → texto pronto para o próximo pedido, ou null se acabou ou veio estranho. */
    fun nextPage(o: JSONObject?): String? {
        if (o == null) return null
        val parts = mutableListOf<String>()
        for (k in o.keys()) {
            val v = o.opt(k)
            if (v == null || v == JSONObject.NULL) continue
            val s = v.toString()
            if (!keyRx.matches(k) || !valRx.matches(s)) return null
            parts += k + "=" + URLEncoder.encode(s, "UTF-8")
        }
        return parts.takeIf { it.isNotEmpty() && it.size <= 12 }?.joinToString("&")
    }

    private fun addr(o: JSONObject?): String? = o?.optString("hash")?.takeIf { EvmKeys.valid(it) }
    private fun same(a: String?, b: String?) = a != null && b != null && a.equals(b, ignoreCase = true)
    private fun time(s: String?): Long? = s?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    private fun big(s: String?): BigInteger? = s?.takeIf { Regex("^\\d{1,40}$").matches(it) }?.let { BigInteger(it) }

    /** Lê a página e devolve as linhas (da mais nova para a mais velha) e o "ver mais". */
    fun parse(net: EvmNet, asset: EvmAsset, me: String, json: String): Pair<List<EvmMove>, String?> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: error("resposta ilegível do extrato")
        val items = root.optJSONArray("items") ?: error("o extrato veio sem a lista")
        val out = (0 until items.length()).mapNotNull { i ->
            val it = items.optJSONObject(i) ?: return@mapNotNull null
            if (asset == EvmAsset.ETH) eth(it, me) else usdc(net, it, me, asset)
        }.distinctBy { it.hash + it.dir + it.units }
        return out to nextPage(root.optJSONObject("next_page_params"))
    }

    private fun eth(o: JSONObject, me: String): EvmMove? {
        val hash = o.optString("hash").takeIf { hashRx.matches(it) } ?: return null
        val from = addr(o.optJSONObject("from"))
        val to = addr(o.optJSONObject("to"))
        val mine = same(from, me)
        if (!mine && !same(to, me)) return null
        val value = big(o.optString("value")) ?: BigInteger.ZERO
        val failed = o.optString("status").let { it.isNotEmpty() && it != "ok" } || o.optString("result").let { it.isNotEmpty() && it != "success" && it != "pending" }
        // a taxa só conta quando foi você quem mandou a transação
        val fee = if (mine) big(o.optJSONObject("fee")?.optString("value")) ?: BigInteger.ZERO else BigInteger.ZERO
        val at = time(o.optString("timestamp"))
        return when {
            // mandada por você para você mesmo: só a taxa
            mine && same(to, me) -> EvmMove(hash, at, EvmAsset.ETH, fee, FlowDir.OUT, to, fee, failed, feeOnly = true)
            failed && mine -> EvmMove(hash, at, EvmAsset.ETH, fee, FlowDir.OUT, to, fee, true, feeOnly = true)
            failed -> null
            mine && value.signum() == 0 -> if (fee.signum() > 0) EvmMove(hash, at, EvmAsset.ETH, fee, FlowDir.OUT, to, fee, false, feeOnly = true) else null
            mine -> EvmMove(hash, at, EvmAsset.ETH, value, FlowDir.OUT, to, fee, false, feeOnly = false)
            value.signum() > 0 -> EvmMove(hash, at, EvmAsset.ETH, value, FlowDir.IN, from, BigInteger.ZERO, false, feeOnly = false)
            else -> null
        }
    }

    /** Linha de token (USDC ou, 1.85.0, USDT): só do contrato oficial da rede. */
    private fun usdc(net: EvmNet, o: JSONObject, me: String, asset: EvmAsset = EvmAsset.USDC): EvmMove? {
        val official = EvmLogic.contract(net, asset) ?: return null
        val hash = (o.optString("transaction_hash").ifEmpty { o.optString("tx_hash") }).takeIf { hashRx.matches(it) } ?: return null
        val token = o.optJSONObject("token")
        val contract = token?.optString("address_hash")?.ifEmpty { null } ?: token?.optString("address")
        // o mesmo nome em outro contrato não é a moeda de verdade
        if (!same(contract, official)) return null
        val total = o.optJSONObject("total") ?: return null
        if (total.optString("decimals").ifEmpty { "6" } != EvmLogic.USDC_DECIMALS.toString()) return null
        val units = big(total.optString("value"))?.takeIf { it.signum() > 0 } ?: return null
        val from = addr(o.optJSONObject("from"))
        val to = addr(o.optJSONObject("to"))
        val at = time(o.optString("timestamp"))
        return when {
            same(from, me) && same(to, me) -> null
            same(to, me) -> EvmMove(hash, at, asset, units, FlowDir.IN, from, BigInteger.ZERO, false, feeOnly = false)
            same(from, me) -> EvmMove(hash, at, asset, units, FlowDir.OUT, to, BigInteger.ZERO, false, feeOnly = false)
            else -> null
        }
    }

    private fun short(a: String) = a.take(6) + "…" + a.takeLast(4)

    fun title(m: EvmMove): String = when {
        m.failed -> "Transação que falhou (só a taxa)"
        m.feeOnly -> m.counterpart?.let { "Taxa da rede (${short(it)})" } ?: "Taxa da rede"
        m.dir == FlowDir.IN -> m.counterpart?.let { "Recebido de ${short(it)}" } ?: "Entrada"
        else -> m.counterpart?.let { "Enviado para ${short(it)}" } ?: "Saída"
    }

    fun amount(m: EvmMove): String = EvmLogic.show(m.asset, m.units)

    /** Totais do que aparece no extrato: entrou, saiu (a taxa de cada saída entra no "saiu" do ETH). */
    fun totals(list: List<EvmMove>): Pair<BigInteger, BigInteger> {
        val inn = list.filter { it.dir == FlowDir.IN }.fold(BigInteger.ZERO) { a, m -> a + m.units }
        val out = list.filter { it.dir == FlowDir.OUT }.fold(BigInteger.ZERO) { a, m -> a + m.units + if (m.asset == EvmAsset.ETH && !m.feeOnly) m.feeWei else BigInteger.ZERO }
        return inn to out
    }

    // ---------- 1.12.3: plano B, direto da rede (quando o explorador bloqueia o Hélio) ----------
    // O explorador público da Base (e às vezes o da Ethereum) fica atrás de uma proteção contra robôs e responde 403.
    // O USDC então é lido direto da rede, pelos registros de transferência do contrato oficial (eth_getLogs), no
    // mesmo servidor do saldo. O ETH não deixa registro assim: sem explorador, o Hélio manda ver no Basescan/Etherscan.

    /** Assinatura do evento Transfer(address,address,uint256) do padrão ERC-20. */
    const val TRANSFER_TOPIC = "0xddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef"
    /** Janela de blocos de cada pedido; diminui sozinha se o servidor reclamar do tamanho. */
    const val SPAN_START = 20_000L
    const val SPAN_MIN = 500L
    /** Janelas vazias seguidas que o "ver mais" percorre antes de devolver a página. */
    const val EMPTY_WINDOWS = 4
    private const val RPC_PAGE = "rpc:"

    /** O explorador respondeu bloqueio (403 ou a página "Just a moment" da proteção contra robôs)? */
    fun blocked(message: String?, body: String? = null): Boolean =
        message?.contains("respondeu 403") == true || message?.contains("respondeu 429") == true ||
            body?.trimStart()?.startsWith("<") == true

    /** Exceção para o caso do ETH sem explorador: a tela mostra o atalho para o explorador da rede no navegador. */
    class ExplorerBlocked(val net: EvmNet) : Exception(
        "o explorador público da ${net.label} bloqueou o Hélio (proteção contra robôs). O extrato de ETH precisa dele; o USDC é lido direto da rede."
    )

    fun blockSeconds(net: EvmNet): Long = when (net) { EvmNet.ETHEREUM -> 12L; EvmNet.BASE -> 2L }

    fun addressLink(net: EvmNet, me: String): String = EvmLogic.explorer(net, me)

    private fun topic(addr: String) = "0x" + "0".repeat(24) + addr.substring(2).lowercase()
    private fun hex(n: Long) = "0x" + java.lang.Long.toHexString(n)

    fun latestBlockBody() = """{"jsonrpc":"2.0","id":7,"method":"eth_getBlockByNumber","params":["latest",false]}"""

    /** Número e hora (segundos) do bloco mais novo. */
    fun parseLatest(json: String): Pair<Long, Long> {
        val r = runCatching { JSONObject(json).optJSONObject("result") }.getOrNull() ?: error("a rede não disse qual é o bloco atual")
        val n = EvmLogic.quantity(r.optString("number")).toLong()
        val t = EvmLogic.quantity(r.optString("timestamp")).toLong()
        require(n > 0 && t > 1_500_000_000L) { "bloco atual inválido" }
        return n to t
    }

    /** Pedido dos registros de USDC entrando ([incoming]) ou saindo do seu endereço, de [from] até [to]. */
    fun logsBody(net: EvmNet, me: String, incoming: Boolean, from: Long, to: Long, asset: EvmAsset = EvmAsset.USDC): String {
        require(EvmKeys.valid(me) && from in 0..to)
        val contract = EvmLogic.contract(net, asset) ?: error("essa moeda não existe nesta rede")
        val topics = if (incoming) """["$TRANSFER_TOPIC",null,"${topic(me)}"]""" else """["$TRANSFER_TOPIC","${topic(me)}"]"""
        return """{"jsonrpc":"2.0","id":8,"method":"eth_getLogs","params":[{"address":"$contract","fromBlock":"${hex(from)}","toBlock":"${hex(to)}","topics":$topics}]}"""
    }

    /** O servidor recusou porque a janela de blocos (ou o resultado) era grande demais? */
    fun tooWide(json: String): Boolean {
        val e = runCatching { JSONObject(json).optJSONObject("error") }.getOrNull() ?: return false
        val m = e.optString("message").lowercase()
        return listOf("range", "limit", "too many", "too large", "exceed", "max", "block").any { it in m }
    }

    /**
     * Lê os registros de transferência. Confere: contrato oficial da rede, evento Transfer, você como origem ou destino,
     * hash no formato, registro não desfeito. A hora vem do próprio registro quando o servidor manda; senão é
     * calculada pelo número do bloco (exata na Base, aproximada na Ethereum).
     */
    fun parseLogs(net: EvmNet, me: String, json: String, latest: Pair<Long, Long>, asset: EvmAsset = EvmAsset.USDC): List<EvmMove> {
        val official = EvmLogic.contract(net, asset) ?: return emptyList()
        val root = runCatching { JSONObject(json) }.getOrNull() ?: error("resposta ilegível da rede")
        root.optJSONObject("error")?.let { error("a rede recusou: ${it.optString("message").take(100)}") }
        val a = root.optJSONArray("result") ?: error("a rede respondeu sem a lista")
        val mine = topic(me)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            if (o.optBoolean("removed", false)) return@mapNotNull null
            if (!same(o.optString("address"), official)) return@mapNotNull null
            val t = o.optJSONArray("topics") ?: return@mapNotNull null
            if (t.length() != 3 || !t.optString(0).equals(TRANSFER_TOPIC, ignoreCase = true)) return@mapNotNull null
            val fromT = t.optString(1).lowercase(); val toT = t.optString(2).lowercase()
            val hash = o.optString("transactionHash").takeIf { hashRx.matches(it) } ?: return@mapNotNull null
            val units = runCatching { EvmLogic.quantity(o.optString("data")) }.getOrNull()?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
            val block = runCatching { EvmLogic.quantity(o.optString("blockNumber")).toLong() }.getOrNull() ?: return@mapNotNull null
            val at = (o.optString("blockTimestamp").takeIf { it.startsWith("0x") }?.let { runCatching { EvmLogic.quantity(it).toLong() }.getOrNull() }
                ?: (latest.second - (latest.first - block) * blockSeconds(net))) * 1000
            fun peer(tp: String) = runCatching { EvmKeys.checksum(tp.takeLast(40)) }.getOrNull()
            when {
                fromT == mine && toT == mine -> null
                toT == mine -> EvmMove(hash, at, asset, units, FlowDir.IN, peer(fromT), BigInteger.ZERO, false, feeOnly = false)
                fromT == mine -> EvmMove(hash, at, asset, units, FlowDir.OUT, peer(toT), BigInteger.ZERO, false, feeOnly = false)
                else -> null
            }
        }
    }

    /** Página do plano B: "rpc:<último bloco ainda não lido>:<janela>". */
    fun rpcPage(to: Long, span: Long): String = "$RPC_PAGE$to:$span"
    fun isRpcPage(page: String?): Boolean = page?.startsWith(RPC_PAGE) == true
    fun parseRpcPage(page: String): Pair<Long, Long>? {
        val parts = page.removePrefix(RPC_PAGE).split(':')
        val to = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val span = parts.getOrNull(1)?.toLongOrNull()?.coerceIn(SPAN_MIN, SPAN_START) ?: return null
        return if (to >= 0) to to span else null
    }
}
