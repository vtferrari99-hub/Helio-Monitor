package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/**
 * Como a subcarteira opera:
 *  - [MANUAL]: só guarda; nada sai dela sem a sua digital (é para você separar saldo);
 *  - [SOZINHO]: o bot dela troca SOL ↔ USDC sozinho, dentro dos limites;
 *  - [PAUSADO]: bot parado (pânico, modo seguro, perda do dia, recusa da trava ou você).
 */
enum class SubMode { MANUAL, SOZINHO, PAUSADO }

/**
 * Uma subcarteira interna (1.16.0). É um endereço Solana de verdade, tirado da MESMA frase da Wallet pelo caminho
 * m/44'/501'/(2000+index)'/0': o backup continua um só e a frase recupera tudo. [botId] = bot aprovado que opera nela.
 */
data class SubWallet(
    val id: String,
    val name: String,
    val index: Int,
    val address: String,
    val botId: String? = null,
    val mode: SubMode = SubMode.MANUAL,
    /** Teto de cada troca do bot, em USDC. */
    val maxTradeUsdc: Double = 25.0,
    /** Perdeu isso no dia (valor da subcarteira) → o bot para sozinho. */
    val dayLossPct: Double = 3.0,
    val createdAt: Long = 0,
    /** Valor da subcarteira (em dólar) no começo do dia [dayKey], para medir a perda do dia. */
    val dayStartUsd: Double? = null,
    val dayKey: Long = 0,
    /** Trocas que o bot fez sozinho. */
    val autoTrades: Int = 0,
    val pausedWhy: String? = null,
    /**
     * 1.17.0: bot do treino reservado para esta subcarteira (nome do lutador, ex. "HADES"). Enquanto ele treina, nada
     * acontece; no dia em que você o promove, ele vira o [botId] daqui e já opera sozinho (se o modo for sozinho).
     */
    val fighter: String? = null,
) {
    /** Tem bot ligado: aprovado ([botId]) ou reservado no treino ([fighter]). */
    val hasBot: Boolean get() = botId != null || fighter != null

    /** O Estoque (1.16.0): a subcarteira secreta dos seus ativos, na conta 2 da frase. Nunca tem bot. */
    val estoque: Boolean get() = index == SubWallets.ESTOQUE_INDEX
}

/** Recolher: o que vai para a sua carteira principal numa transação só. */
data class SweepPlan(val usdcUnits: Long, val createAta: Boolean, val solLamports: Long)

/**
 * Subcarteiras da Wallet e a trava do bot que troca sozinho. Lógica pura, testável sem Android.
 *
 * A trava ([alone]) é o que deixa o bot assinar sem a sua digital. Ela só libera quando:
 *  - a subcarteira está no modo [SubMode.SOZINHO] e tem um bot;
 *  - o valor da troca cabe no teto que você definiu;
 *  - a perda do dia ainda não chegou no limite.
 * O resto (transação só da Jupiter, só com os programas permitidos, simulação mexendo só no SOL e no USDC da
 * subcarteira, preço perto da corretora) é conferido pelo mesmo caminho da aba Trocar antes de chegar aqui.
 * Recolher e mandar saldo sempre pedem a digital; o destino do recolher é sempre a sua carteira principal.
 */
object SubWallets {

    const val BASE = 2000
    const val MAX = 50
    /** SOL que fica na subcarteira para as taxas das trocas do bot. */
    const val RESERVE_LAMPORTS = 10_000_000L
    const val MIN_TRADE_USDC = 1.0
    const val MAX_TRADE_USDC = 10_000.0

    /** Índice do Estoque: caminho m/44'/501'/1'/0' (a "conta 2" da Phantom), fora da faixa das outras. */
    const val ESTOQUE_INDEX = -1

    fun path(index: Int): IntArray {
        if (index == ESTOQUE_INDEX) return WalletAccounts.path(WalletRole.ESTOQUE)
        require(index in 0 until MAX) { "subcarteira fora da faixa" }
        return intArrayOf(44, 501, BASE + index, 0)
    }

    fun pathText(index: Int): String = path(index).joinToString("/", prefix = "m/") { "$it'" }

    /** Chave privada da subcarteira (32 bytes). Quem chama apaga depois de usar. */
    fun key(seed: ByteArray, index: Int): ByteArray = WalletKeys.derive(seed, path(index))

    /** Endereço da subcarteira, a partir da semente. Apaga a chave na hora. */
    fun address(seed: ByteArray, index: Int): String {
        val k = key(seed, index)
        return try { WalletKeys.base58(WalletKeys.publicKey(k)) } finally { k.fill(0) }
    }

    fun nextIndex(list: List<SubWallet>): Int? = (0 until MAX).firstOrNull { i -> list.none { it.index == i } }

    fun nameProblem(name: String, list: List<SubWallet>, editing: String? = null): String? {
        val n = name.trim()
        return when {
            n.isEmpty() -> "Dê um nome para a subcarteira."
            n.length > 24 -> "Nome comprido demais (até 24 letras)."
            list.any { it.id != editing && it.name.equals(n, ignoreCase = true) } -> "Já existe uma subcarteira com esse nome."
            else -> null
        }
    }

    fun limitsProblem(maxTradeUsdc: Double?, dayLossPct: Double?): String? = when {
        maxTradeUsdc == null || maxTradeUsdc.isNaN() -> "Diga o teto de cada troca, em USDC."
        maxTradeUsdc < MIN_TRADE_USDC -> "O teto por troca precisa ser de pelo menos 1 USDC."
        maxTradeUsdc > MAX_TRADE_USDC -> "Teto por troca alto demais."
        dayLossPct == null || dayLossPct.isNaN() -> "Diga a perda máxima do dia, em %."
        dayLossPct < 0.5 || dayLossPct > 50.0 -> "A perda do dia precisa ficar entre 0,5% e 50%."
        else -> null
    }

    fun day(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()

    /** Começo de dia novo: anota o valor de agora como base da perda do dia. */
    fun roll(w: SubWallet, valueUsd: Double, now: Long, zone: ZoneId = ZoneId.systemDefault()): SubWallet {
        val d = day(now, zone)
        return if (w.dayKey == d && w.dayStartUsd != null && w.dayStartUsd > 0) w else w.copy(dayKey = d, dayStartUsd = valueUsd)
    }

    /** Resultado do dia em % (negativo = perdeu). */
    fun dayPct(w: SubWallet, valueUsd: Double): Double = w.dayStartUsd?.takeIf { it > 0 }?.let { (valueUsd / it - 1) * 100 } ?: 0.0

    fun valueUsd(lamports: Long, usdcUnits: Long, solUsd: Double): Double = lamports / 1e9 * solUsd + usdcUnits / 1e6

    /**
     * A trava do bot sozinho. null = pode assinar; texto = motivo (vira pausa e aviso).
     * [tradeUsd] = quanto a troca movimenta, em dólar.
     */
    fun alone(w: SubWallet, tradeUsd: Double, dayPct: Double): String? = when {
        w.estoque -> "o Estoque não tem bot"
        w.botId == null -> "a subcarteira não tem bot"
        w.mode != SubMode.SOZINHO -> "a subcarteira não está no modo sozinho"
        tradeUsd.isNaN() || tradeUsd <= 0 -> "valor da troca inválido"
        tradeUsd > w.maxTradeUsdc * 1.0001 -> "a troca passa do teto de ${WalletLogic.usdc(w.maxTradeUsdc)}"
        dayPct <= -w.dayLossPct -> "perdeu ${WalletLogic.signed(dayPct)} hoje (limite ${WalletLogic.signed(-w.dayLossPct)})"
        else -> null
    }

    /**
     * Quanto o bot pode pôr na troca: o que o sinal pediu, sem passar do teto nem do saldo.
     * Compra: unidades de USDC. Venda: lamports, deixando a reserva das taxas. null = pequeno demais.
     */
    fun tradeAmount(w: SubWallet, buy: Boolean, wanted: Long, lamports: Long, usdcUnits: Long, solUsd: Double): Long? {
        if (buy) {
            val cap = (w.maxTradeUsdc * 1e6).toLong()
            val a = minOf(wanted, cap, usdcUnits)
            return a.takeIf { it >= (MIN_TRADE_USDC * 1e6).toLong() && lamports >= JupiterSwap.BUY_MIN_LAMPORTS }
        }
        if (solUsd <= 0) return null
        val cap = (w.maxTradeUsdc / solUsd * 1e9).toLong()
        val a = minOf(wanted, cap, lamports - RESERVE_LAMPORTS)
        return a.takeIf { it > 0 && it / 1e9 * solUsd >= MIN_TRADE_USDC }
    }

    /**
     * Recolher tudo para a sua carteira principal numa transação. A subcarteira paga a taxa (e, se a sua carteira
     * ainda não tiver conta USDC, o aluguel dela). Sobra zero de SOL na subcarteira (ela some da rede, e a frase a traz
     * de volta quando precisar). Devolve o plano ou o motivo.
     */
    fun sweep(lamports: Long, usdcUnits: Long, mainAtaExists: Boolean): Pair<SweepPlan?, String?> {
        val create = usdcUnits > 0 && !mainAtaExists
        val sol = lamports - WalletTx.FEE_LAMPORTS - if (create) WalletTx.TOKEN_ACCOUNT_RENT else 0
        return when {
            usdcUnits <= 0 && lamports <= WalletTx.FEE_LAMPORTS -> null to "A subcarteira está vazia."
            // quem paga a taxa precisa continuar com o mínimo da rede depois dela
            sol < 0 || lamports - WalletTx.FEE_LAMPORTS < WalletTx.RENT_MIN_LAMPORTS -> null to "Falta SOL na subcarteira para pagar a taxa${if (create) " e abrir a sua conta USDC" else ""}. Mande uns 0,003 SOL para ela antes."
            else -> SweepPlan(usdcUnits, create, sol) to null
        }
    }

    /** As instruções do recolher (a subcarteira [from] paga e assina; o destino é sempre [main]). */
    fun sweepInstructions(plan: SweepPlan, from: String, main: String, usdcSource: String?): List<WalletTx.Instruction> {
        require(from != main) { "a subcarteira não pode recolher para ela mesma" }
        val f = WalletTx.key(from); val m = WalletTx.key(main); val mint = WalletTx.key(WalletLogic.USDC_MINT)
        val out = mutableListOf<WalletTx.Instruction>()
        if (plan.usdcUnits > 0) {
            val src = WalletTx.key(usdcSource ?: error("sem conta USDC na subcarteira"))
            val dst = WalletTx.ata(m)
            if (plan.createAta) out += WalletTx.createAtaIdempotent(f, dst, m, mint)
            out += WalletTx.transferChecked(src, mint, dst, f, plan.usdcUnits, WalletTx.USDC_DECIMALS)
        }
        if (plan.solLamports > 0) out += WalletTx.transferSol(f, m, plan.solLamports)
        return out
    }

    fun encode(list: List<SubWallet>): String = JSONArray().apply {
        list.forEach { w ->
            put(JSONObject().put("id", w.id).put("n", w.name).put("i", w.index).put("a", w.address).putOpt("b", w.botId)
                .put("m", w.mode.name).put("t", w.maxTradeUsdc).put("l", w.dayLossPct).put("c", w.createdAt)
                .putOpt("ds", w.dayStartUsd).put("dk", w.dayKey).put("at", w.autoTrades).putOpt("pw", w.pausedWhy).putOpt("fi", w.fighter))
        }
    }.toString()

    fun decode(raw: String): List<SubWallet> = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { k ->
            val o = a.optJSONObject(k) ?: return@mapNotNull null
            val idx = o.optInt("i", -1)
            val addr = o.optString("a")
            if ((idx !in 0 until MAX && idx != ESTOQUE_INDEX) || !WalletLogic.validAddress(addr)) return@mapNotNull null
            SubWallet(
                id = o.optString("id").ifEmpty { return@mapNotNull null },
                name = o.optString("n").ifEmpty { "Subcarteira ${idx + 1}" },
                index = idx, address = addr,
                // o Estoque nunca tem bot
                botId = o.optString("b").ifEmpty { null }?.takeIf { idx != ESTOQUE_INDEX },
                // modo desconhecido nunca vira "sozinho"
                mode = runCatching { SubMode.valueOf(o.optString("m")) }.getOrDefault(SubMode.PAUSADO).let { if (it == SubMode.SOZINHO && ((o.optString("b").isEmpty() && o.optString("fi").isEmpty()) || idx == ESTOQUE_INDEX)) SubMode.MANUAL else it },
                fighter = o.optString("fi").ifEmpty { null }?.takeIf { idx != ESTOQUE_INDEX && it.length <= 20 },
                maxTradeUsdc = o.optDouble("t", 25.0), dayLossPct = o.optDouble("l", 3.0),
                createdAt = o.optLong("c", 0L),
                dayStartUsd = if (o.has("ds") && !o.isNull("ds")) o.optDouble("ds") else null,
                dayKey = o.optLong("dk", 0L), autoTrades = o.optInt("at", 0),
                pausedWhy = o.optString("pw").ifEmpty { null },
            )
        }.distinctBy { it.index }.distinctBy { it.id }
    }.getOrDefault(emptyList())
}
