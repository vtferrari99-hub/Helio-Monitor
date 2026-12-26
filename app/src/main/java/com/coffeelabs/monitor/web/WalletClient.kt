package com.coffeelabs.monitor.web

import com.coffeelabs.monitor.data.Candle
import com.coffeelabs.monitor.data.EvmBalance
import com.coffeelabs.monitor.data.EvmLogic
import com.coffeelabs.monitor.data.EvmNet
import com.coffeelabs.monitor.data.OnchainMarket
import com.coffeelabs.monitor.data.WalletBalance
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletPeriod
import com.coffeelabs.monitor.data.WalletSend
import com.coffeelabs.monitor.data.TokenAccount
import com.coffeelabs.monitor.data.DestInfo
import com.coffeelabs.monitor.data.Movement
import com.coffeelabs.monitor.data.SendAsset
import com.coffeelabs.monitor.data.WalletHistory
import com.coffeelabs.monitor.data.WalletBot
import com.coffeelabs.monitor.data.WalletKeys
import com.coffeelabs.monitor.data.WalletTx
import com.coffeelabs.monitor.data.JupiterSwap
import com.coffeelabs.monitor.data.SwapQuote
import com.coffeelabs.monitor.data.SwapBefore
import com.coffeelabs.monitor.data.SimResult

/**
 * Internet da Wallet (1.1.0, só olhar). Tudo passa pelo portão [NetGate]:
 *  - Mercado: velas públicas do SOL na Coinbase (vai só o par e o período, sem login);
 *  - Rede Solana: saldo de SOL e USDC dos endereços da lista (vai o endereço, nada mais);
 *  - Cotações (o conector que já existia): preço do SOL e do USDC em reais, no CoinGecko.
 * Chamar fora da thread principal. Erros sobem com a frase pronta para a tela.
 */
object WalletClient {

    fun candles(period: WalletPeriod, nowSec: Long = System.currentTimeMillis() / 1000): List<Candle> {
        val body = NetGate.fetch(NetGate.Conn.MERCADO, WalletLogic.candlesUrl(period, nowSec), timeoutMs = 9_000)
        return WalletLogic.parseCandles(body).also { if (it.isEmpty()) error("a Coinbase não mandou velas") }
    }

    fun balance(address: String): WalletBalance {
        require(WalletLogic.validAddress(address)) { "endereço inválido" }
        val solJson = NetGate.postJson(NetGate.Conn.SOLANA, WalletLogic.RPC_URL, WalletLogic.balanceBody(address))
        WalletLogic.rpcError(solJson)?.let { error("a rede Solana recusou: $it") }
        // 1.85.0: todas as contas de token numa chamada só (USDC e USDT da mesma resposta)
        val tokJson = NetGate.postJson(NetGate.Conn.SOLANA, WalletLogic.RPC_URL, WalletLogic.tokensBody(address))
        WalletLogic.rpcError(tokJson)?.let { error("a rede Solana recusou: $it") }
        val sol = WalletLogic.parseSol(solJson) ?: error("resposta estranha da rede Solana")
        val usdc = WalletLogic.parseUsdc(tokJson) ?: error("resposta estranha da rede Solana")
        val usdt = WalletLogic.parseUsdt(tokJson) ?: 0.0
        return WalletBalance(sol, usdc, usdt)
    }

    // ---------- envio (fase 3, 1.3.0) ----------

    private fun rpc(body: String): String {
        val j = NetGate.postJson(NetGate.Conn.SOLANA, WalletLogic.RPC_URL, body)
        WalletLogic.rpcError(j)?.let { error("a rede Solana recusou: $it") }
        return j
    }

    // ---------- saldo em lote (1.17.0) ----------
    private val batchCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, com.coffeelabs.monitor.data.BatchBal>>()

    /**
     * Saldo de vários endereços em uma chamada por 50 (subcarteiras, Estoque, uso único). A mesma leitura serve a
     * todas as telas e à vigia por [maxAgeMs]. Se o limite de chamadas está quase no fim, não lê: devolve o que já
     * sabia e deixa a vaga para o que você pede (recolher, levar, enviar).
     */
    fun balances(owners: List<String>, maxAgeMs: Long = 55_000, now: Long = System.currentTimeMillis()): Map<String, com.coffeelabs.monitor.data.BatchBal> {
        val want = owners.distinct().filter { WalletLogic.validAddress(it) }
        val stale = want.filter { a -> batchCache[a]?.let { now - it.first > maxAgeMs } ?: true }
        if (stale.isNotEmpty() && NetGate.room(NetGate.Conn.SOLANA) > NetGate.SOLANA_RESERVE) {
            for (chunk in stale.chunked(com.coffeelabs.monitor.data.WalletBatch.MAX_OWNERS)) {
                val accs = com.coffeelabs.monitor.data.WalletBatch.accounts(chunk)
                val got = com.coffeelabs.monitor.data.WalletBatch.parse(rpc(com.coffeelabs.monitor.data.WalletBatch.body(accs)), chunk) ?: continue
                got.forEach { (a, b) -> batchCache[a] = now to b }
            }
        }
        return want.mapNotNull { a -> batchCache[a]?.let { a to it.second } }.toMap()
    }

    /** Depois de recolher/levar: esquece o saldo guardado desses endereços (a próxima leitura vem da rede). */
    fun forgetBalances(vararg owners: String) { owners.forEach { batchCache.remove(it) } }

    fun lamports(address: String): Long = WalletSend.parseLamports(rpc(WalletLogic.balanceBody(address))) ?: error("resposta estranha da rede Solana")
    fun usdcAccounts(owner: String): List<TokenAccount> = WalletSend.parseUsdcAccounts(rpc(WalletLogic.usdcBody(owner)))

    /** 1.85.0: as suas contas de uma moeda (USDC ou USDT). SOL não tem conta de token: lista vazia. */
    fun tokenAccounts(owner: String, asset: SendAsset): List<TokenAccount> {
        val mint = asset.mint ?: return emptyList()
        return WalletSend.parseTokenAccounts(rpc(WalletLogic.tokenBody(owner, mint)), mint)
    }
    fun accountInfo(address: String): DestInfo = WalletSend.parseAccountInfo(rpc(WalletSend.accountInfoBody(address)), address)
    fun blockhash(): String = WalletSend.parseBlockhash(rpc(WalletSend.blockhashBody())) ?: error("a rede Solana não mandou o blockhash")

    /** Manda a transação assinada. Devolve a assinatura (id do envio) ou lança a frase do erro da rede. */
    fun send(tx: ByteArray): String {
        val j = NetGate.postJson(NetGate.Conn.SOLANA, WalletLogic.RPC_URL, WalletSend.sendBody(java.util.Base64.getEncoder().encodeToString(tx)), timeoutMs = 15_000)
        val (sig, err) = WalletSend.parseSend(j)
        return sig ?: error("a rede recusou o envio: ${err ?: "sem motivo"}")
    }

    fun status(sig: String): WalletSend.TxState = WalletSend.parseStatus(rpc(WalletSend.statusBody(sig)))

    // ---------- extrato (1.3.1) ----------

    /**
     * Últimos movimentos da sua carteira numa moeda, lidos da rede: as assinaturas do endereço (SOL) ou das suas contas
     * de USDC e, numa chamada só, as transações. [before] = continuar depois desta assinatura ("ver mais").
     * Devolve os movimentos e o ponto para continuar (null = acabou).
     */
    fun history(owner: String, asset: SendAsset, before: String?, limit: Int = 15): Pair<List<Movement>, String?> {
        val targets = if (asset == SendAsset.SOL) listOf(owner) else tokenAccounts(owner, asset).map { it.address }
        if (targets.isEmpty()) return emptyList<Movement>() to null
        val sigs = targets.flatMap { WalletHistory.parseSignatures(rpc(WalletHistory.signaturesBody(it, limit, before))) }
            .distinctBy { it.sig }.sortedByDescending { it.at ?: 0L }.take(limit)
        if (sigs.isEmpty()) return emptyList<Movement>() to null
        val body = WalletHistory.txBatchBody(sigs.map { it.sig })
        val txs = WalletHistory.parseTxBatch(NetGate.postJson(NetGate.Conn.SOLANA, WalletLogic.RPC_URL, body, timeoutMs = 20_000), sigs.map { it.sig })
        val moves = sigs.mapNotNull { s ->
            val tx = txs[s.sig] ?: return@mapNotNull null
            if (asset == SendAsset.SOL) WalletHistory.solMovement(s.sig, tx, owner, s.at) else WalletHistory.tokenMovement(s.sig, tx, owner, asset, s.at)
        }
        return moves to (if (sigs.size == limit) sigs.last().sig else null)
    }

    // ---------- rede Ethereum e Base (1.12.0): só olhar ----------

    /**
     * Saldo de ETH e USDC de um endereço numa rede. Antes, pergunta ao servidor qual é a rede dele: se não for a
     * pedida, recusa (saldo de uma rede nunca aparece como se fosse da outra).
     */
    fun evmBalance(net: EvmNet, address: String): EvmBalance {
        fun call(body: String) = NetGate.postJson(NetGate.Conn.ETHEREUM, net.rpc, body, timeoutMs = 9_000)
        if (!EvmLogic.chainOk(net, call(EvmLogic.chainIdBody()))) error("o servidor não confirmou que é a rede ${net.label}: não mostrei o saldo")
        val wei = EvmLogic.quantity(EvmLogic.result(call(EvmLogic.balanceBody(address))))
        val usdc = EvmLogic.quantity(EvmLogic.result(call(EvmLogic.usdcBody(net, address))))
        // 1.85.0: USDT oficial, só onde a Tether tem contrato (Ethereum)
        val usdt = net.usdt?.let { EvmLogic.quantity(EvmLogic.result(call(EvmLogic.tokenBody(it, address)))) } ?: java.math.BigInteger.ZERO
        return EvmBalance(net, wei, usdc, usdt)
    }

    /** 1.100.0: saldo do endereço Bitcoin da Wallet (mempool.space, sem chave). A resposta tem de ser deste endereço. */
    fun btcBalance(address: String): com.coffeelabs.monitor.data.BtcChainBalance {
        val C = com.coffeelabs.monitor.data.BtcChain
        return C.parse(address, NetGate.fetch(NetGate.Conn.BITCOIN, C.balanceUrl(address), timeoutMs = 10_000))
    }

    /** Uma página do extrato de ETH ou de USDC na Ethereum ou na Base (Blockscout, sem chave). */
    fun evmHistory(net: EvmNet, asset: com.coffeelabs.monitor.data.EvmAsset, address: String, page: String?): Pair<List<com.coffeelabs.monitor.data.EvmMove>, String?> {
        val H = com.coffeelabs.monitor.data.EvmHistory
        if (H.isRpcPage(page)) return evmLogsPage(net, address, page, asset)
        // 1.12.3: explorador que já bloqueou nesta abertura do Hélio não é chamado de novo
        if (net !in explorerBlocked) {
            val got = runCatching { NetGate.fetch(NetGate.Conn.ETHEREUM, H.url(net, asset, address, page), timeoutMs = 12_000) }
            val body = got.getOrNull()
            val err = got.exceptionOrNull()
            if (err is NetGate.Blocked) throw err
            if (body != null && !H.blocked(null, body)) return H.parse(net, asset, address, body)
            if (!H.blocked(err?.message, body)) throw err ?: IllegalStateException("resposta estranha do explorador")
            explorerBlocked += net
        }
        if (asset == com.coffeelabs.monitor.data.EvmAsset.ETH) throw com.coffeelabs.monitor.data.EvmHistory.ExplorerBlocked(net)
        return evmLogsPage(net, address, null, asset)
    }

    private val explorerBlocked: MutableSet<EvmNet> = java.util.Collections.synchronizedSet(mutableSetOf())

    /**
     * Plano B do extrato de USDC (1.12.3): registros de transferência do contrato oficial, direto da rede, do bloco
     * mais novo para trás. A janela encolhe sozinha se o servidor reclamar; janelas vazias seguidas são puladas.
     */
    private fun evmLogsPage(net: EvmNet, address: String, page: String?, asset: com.coffeelabs.monitor.data.EvmAsset = com.coffeelabs.monitor.data.EvmAsset.USDC): Pair<List<com.coffeelabs.monitor.data.EvmMove>, String?> {
        val H = com.coffeelabs.monitor.data.EvmHistory
        fun call(body: String) = NetGate.postJson(NetGate.Conn.ETHEREUM, net.rpc, body, timeoutMs = 15_000)
        if (!EvmLogic.chainOk(net, call(EvmLogic.chainIdBody()))) error("o servidor não confirmou que é a rede ${net.label}")
        val latest = H.parseLatest(call(H.latestBlockBody()))
        var (to, span) = page?.let { H.parseRpcPage(it) } ?: (latest.first to H.SPAN_START)
        val found = mutableListOf<com.coffeelabs.monitor.data.EvmMove>()
        var windows = 0
        while (to > 0 && windows < H.EMPTY_WINDOWS) {
            val from = (to - span + 1).coerceAtLeast(0)
            val bodies = listOf(true, false).map { call(H.logsBody(net, address, it, from, to, asset)) }
            if (bodies.any { H.tooWide(it) }) {
                if (span <= H.SPAN_MIN) error("o servidor da ${net.label} não aceita nem a menor janela de blocos")
                span = (span / 4).coerceAtLeast(H.SPAN_MIN); continue
            }
            bodies.forEach { found += H.parseLogs(net, address, it, latest, asset) }
            to = from - 1; windows++
            if (found.isNotEmpty()) break
        }
        val list = found.distinctBy { it.hash + it.dir + it.units }.sortedByDescending { it.at ?: 0L }
        return list to (if (to > 0) H.rpcPage(to, span) else null)
    }

    // ---------- bots (1.8.4): par SOL/USDC on-chain ----------

    /**
     * O que os bots leem a cada rodada: velas de 1 h do SOL em USDC (da rede Solana), o preço de agora e (1.9.0) o custo
     * real de uma troca no pool de onde as velas vieram.
     */
    data class BotFeed(val candles: List<Candle>, val price: Double, val cost: com.coffeelabs.monitor.data.TradeCost = com.coffeelabs.monitor.data.TradeCost())

    /** 1.9.0: taxa e liquidez do pool, lidas no máximo uma vez por hora (pool → custo, hora). */
    @Volatile private var poolCostCache: Triple<String, com.coffeelabs.monitor.data.TradeCost, Long>? = null

    /** Último pool que respondeu com velas válidas. */
    @Volatile private var lastPool: String? = null

    /** Custo real no pool [pool]. Sem resposta, a estimativa padrão (os bots não param por causa disso). */
    fun poolCost(pool: String?, nowMs: Long = System.currentTimeMillis()): com.coffeelabs.monitor.data.TradeCost {
        if (pool == null) return com.coffeelabs.monitor.data.TradeCost()
        poolCostCache?.let { (p, c, at) -> if (p == pool && nowMs - at < 3_600_000L) return c }
        val c = runCatching { OnchainMarket.parsePool(NetGate.fetch(NetGate.Conn.ONCHAIN, OnchainMarket.poolUrl(pool), timeoutMs = 9_000)) }.getOrNull()
            ?: return poolCostCache?.takeIf { it.first == pool }?.second ?: com.coffeelabs.monitor.data.TradeCost()
        poolCostCache = Triple(pool, c, nowMs)
        return c
    }

    /** Os bots conseguem ler o preço agora? (internet do Hélio e o conector Preço on-chain) */
    fun botFeedOn(): Boolean = !NetGate.offline() && NetGate.enabled(NetGate.Conn.ONCHAIN)

    /** Velas do pool SOL/USDC: tenta cada pool da lista; a resposta só vale se as duas moedas forem as de verdade. */
    fun onchainCandles(limit: Int = OnchainMarket.LIVE, nowSec: Long = System.currentTimeMillis() / 1000): List<Candle> {
        var why = "o preço on-chain não respondeu"
        for (pool in OnchainMarket.POOLS) {
            try {
                val (candles, problem) = OnchainMarket.parse(NetGate.fetch(NetGate.Conn.ONCHAIN, OnchainMarket.url(pool, limit), timeoutMs = 9_000), nowSec)
                if (problem == null) { lastPool = pool; return candles }
                why = problem
            } catch (e: NetGate.Blocked) {
                throw e
            } catch (e: Exception) {
                why = e.message ?: why
            }
        }
        error(why)
    }

    /**
     * Velas e preço do par SOL/USDC para os bots. Com o conector Mercado ligado, confere o preço com o da corretora:
     * longe demais (pool manipulado ou resposta trocada), devolve erro e os bots esperam.
     */
    fun botFeed(nowSec: Long = System.currentTimeMillis() / 1000): BotFeed {
        // 1.9.1: a mesma leitura serve a todas as telas por 50 s; se o serviço pedir para esperar ("429"),
        // os bots seguem com a última leitura boa de até 10 min (o preço vem de velas de 1 h)
        lastFeed?.let { (f, at) -> if (nowSec - at in 0..50) return f }
        val candles = try { onchainCandles(OnchainMarket.LIVE, nowSec) } catch (e: NetGate.Blocked) { throw e } catch (e: Exception) {
            lastFeed?.let { (f, at) -> if (nowSec - at in 0..600) return f }
            throw e
        }
        val price = OnchainMarket.last(candles) ?: error("o preço on-chain veio sem velas")
        if (NetGate.enabled(NetGate.Conn.MERCADO)) {
            val ex = runCatching { solUsd(nowSec) }.getOrNull()
            if (ex != null && OnchainMarket.diverges(price, ex)) error(OnchainMarket.gapNote(price, ex))
        }
        return BotFeed(candles, price, poolCost(lastPool)).also { lastFeed = it to nowSec }
    }

    /** Última leitura boa dos bots e quando (segundos). */
    @Volatile private var lastFeed: Pair<BotFeed, Long>? = null

    /** ~18 dias de velas de 1 h já fechadas do SOL/USDC, para o teste no passado. */
    fun botHistory(nowSec: Long = System.currentTimeMillis() / 1000): List<Candle> =
        OnchainMarket.closed(onchainCandles(OnchainMarket.HISTORY, nowSec), nowSec)

    // ---------- bot (fase 4, 1.4.0) ----------

    /** Preço do SOL em dólar agora (última vela de 1 minuto da Coinbase, sem login). */
    fun solUsd(nowSec: Long = System.currentTimeMillis() / 1000): Double {
        val body = NetGate.fetch(NetGate.Conn.MERCADO, WalletBot.priceUrl(nowSec), timeoutMs = 9_000)
        return WalletBot.lastPrice(WalletLogic.parseCandles(body)) ?: error("a Coinbase não mandou o preço")
    }

    /** Cotação e transação da troca de [lamports] SOL por USDC na Jupiter (ainda sem assinatura). */
    fun swapQuote(lamports: Long, taker: String, slippageBps: Int): SwapQuote = swapQuote(com.coffeelabs.monitor.data.SwapSide.SELL_SOL, lamports, taker, slippageBps)

    /** Cotação nos dois sentidos (1.5.0): [amount] na moeda de entrada de [side]. */
    fun swapQuote(side: com.coffeelabs.monitor.data.SwapSide, amount: Long, taker: String, slippageBps: Int): SwapQuote {
        val body = runCatching { NetGate.fetch(NetGate.Conn.JUPITER, JupiterSwap.orderUrl(side, amount, taker, slippageBps), timeoutMs = 12_000) }
            .getOrElse { e ->
                val m = e.message.orEmpty()
                error(
                    when {
                        "429" in m -> "a Jupiter pediu para esperar um pouco (muitas cotações seguidas). Tente de novo em alguns segundos"
                        "400" in m -> "a Jupiter não aceitou esse valor de troca"
                        else -> m
                    },
                )
            }
        val (q, why) = JupiterSwap.parseOrder(body, System.currentTimeMillis())
        return q ?: error(why ?: "a Jupiter não mandou a cotação")
    }

    /** Manda a troca assinada pela Jupiter (/execute, que acompanha até entrar na rede). Lança se a Jupiter não respondeu. */
    fun swapExecute(signed: ByteArray, q: SwapQuote): com.coffeelabs.monitor.data.ExecResult =
        JupiterSwap.parseExecute(NetGate.postJson(NetGate.Conn.JUPITER, JupiterSwap.EXECUTE_URL, JupiterSwap.executeBody(signed, q), timeoutMs = 45_000))

    /** O que existe antes da troca: SOL, a conta USDC associada e as outras contas de token. */
    fun swapBefore(owner: String): SwapBefore {
        val lamports = lamports(owner)
        val accs = JupiterSwap.parseTokenAccounts(rpc(JupiterSwap.tokenAccountsBody(owner)))
        val ata = WalletKeys.base58(WalletTx.ata(WalletTx.key(owner)))
        return SwapBefore(lamports, ata, accs[ata]?.amount ?: 0L, accs)
    }

    fun simulate(tx: ByteArray, addresses: List<String>): SimResult =
        JupiterSwap.parseSimulate(NetGate.postJson(NetGate.Conn.SOLANA, WalletLogic.RPC_URL, JupiterSwap.simulateBody(tx, addresses), timeoutMs = 15_000))

    /** Preço de 1 SOL e de 1 USDC em reais (null = conector Cotações desligado ou sem resposta). */
    fun pricesBrl(): Pair<Double, Double>? {
        val p = WebClient.prices(listOf("solana", "usd-coin")) ?: return null
        val sol = p["solana"]?.get("brl") ?: return null
        val usdc = p["usd-coin"]?.get("brl") ?: return null
        return sol to usdc
    }
}
