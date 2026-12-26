package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.BotStrategy
import com.coffeelabs.monitor.data.Candle
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.StratSignal
import com.coffeelabs.monitor.data.Strategy
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import com.coffeelabs.monitor.work.Alerts

/**
 * Estratégias do bot (1.7.0): os bots que compram e vendem. Cifradas com a chave da Wallet no chip, só no celular.
 * A vigia do Hélio (~15 min) e a aba Bot aberta olham as velas de 1 h; o treino anota a troca de mentira; valendo,
 * a estratégia fica "esperando a digital" e o Hélio avisa. Nada aqui assina. O diário é o mesmo do bot de proteção.
 */
object BotStrategyStore {
    private const val PREFS = "helio_wallet_strat"
    private val aad = "helio-wallet-strat-v1".toByteArray()
    private val sealer by lazy { KeystoreSealer("helio_wallet") }
    @Volatile private var app: Context? = null

    fun init(ctx: Context) { app = ctx.applicationContext; WalletBotStore.init(ctx) }
    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(): List<Strategy> = runCatching {
        val b64 = prefs()?.getString("list", null) ?: return emptyList()
        BotStrategy.decode(String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), aad), Charsets.UTF_8))
    }.getOrDefault(emptyList())

    @Synchronized fun save(list: List<Strategy>) {
        val p = prefs() ?: return
        val sealed = sealer.seal(BotStrategy.encode(list).toByteArray(Charsets.UTF_8), aad)
        p.edit().putString("list", Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()
    }

    fun get(id: String): Strategy? = list().firstOrNull { it.id == id }

    @Synchronized fun upsert(s: Strategy) {
        val all = list()
        save(if (all.any { it.id == s.id }) all.map { if (it.id == s.id) s else it } else all + s)
    }

    @Synchronized fun remove(id: String) = save(list().filterNot { it.id == id })

    fun name(s: Strategy): String = "Bot ${s.kind.label.lowercase()}"

    /** Pausa todas (você ou a trava). Nada é apagado; sinais esperando a digital caem. */
    @Synchronized fun pauseAll(why: String) {
        val all = list()
        if (all.none { it.active }) return
        save(all.map { it.copy(active = false, pending = null) })
        WalletBotStore.event("Bots de estratégia pausados: $why.")
    }

    /** A compra/venda valendo saiu (depois da digital): soma na posição, a partir do que a rede mostrou. */
    @Synchronized fun applied(id: String, sig: StratSignal, solLamports: Long, usdcUnits: Long, at: Long = System.currentTimeMillis()) {
        val s = get(id) ?: return
        upsert(
            if (sig.buy) BotStrategy.afterBuy(s, solLamports, usdcUnits / 1e6, at)
            else BotStrategy.afterSell(s, usdcUnits / 1e6, sig.priceUsd, at),
        )
    }

    /** 1.16.0: o sinal cai sem anotar "você deixou passar" (o bot da subcarteira já explicou o motivo). */
    @Synchronized fun dismissQuiet(id: String) {
        val s = get(id) ?: return
        upsert(s.copy(pending = null, lastSignalAt = System.currentTimeMillis()))
    }

    /** Você recusou o sinal: ele cai, e a estratégia espera a próxima hora. */
    @Synchronized fun dismiss(id: String) {
        val s = get(id) ?: return
        upsert(s.copy(pending = null, lastSignalAt = System.currentTimeMillis()))
        WalletBotStore.event("${name(s)}: você deixou o sinal passar.")
    }

    /**
     * Uma rodada: para cada estratégia ligada, decide com as velas e o preço de agora. Treino: faz a troca de mentira.
     * Valendo: marca o sinal (esperando a digital), anota e avisa. Devolve true se algo mudou.
     */
    @Synchronized fun tick(candles: List<Candle>, price: Double, alerts: Alerts?, now: Long = System.currentTimeMillis()): Boolean {
        val all = list()
        if (all.isEmpty()) return false
        // só velas fechadas: a última da Coinbase ainda está se formando
        val closes = candles.filter { (it.time + 3_600) * 1000 <= now }.map { it.close }
        var changed = false
        val out = all.map { s0 ->
            // 1.9.1: o treino de outros bots saiu do chat Bots training (bots novos nascem por atualização). Os que ainda
            // estavam em treino ficam guardados como estão, parados; só os que já estão na Wallet seguem rodando.
            if (s0.paper && !s0.promoted) return@map s0
            var s = s0
            if (BotStrategy.expired(s, now)) {
                s = s.copy(pending = null); changed = true
                WalletBotStore.event("${name(s)}: o sinal venceu sem a sua digital (o preço já é outro).", now)
            }
            // 1.8.2: o bot de análise em treino estuda o gráfico e cria métricas próprias uma vez por dia (na Wallet, não muda)
            val b0 = s.brain
            if (s.paper && b0 != null && closes.isNotEmpty()) {
                val (nb, made) = com.coffeelabs.monitor.data.BotAnalysis.evolve(b0, closes, now, now / 86_400_000L * 31 + s.id.hashCode())
                if (nb != b0) { s = s.copy(brain = nb); changed = true }
                if (made != null) WalletBotStore.event("${name(s)} $made.", now)
            }
            val sig = BotStrategy.decide(s, closes, price, now)
            if (sig == null) {
                // 1.8.0: o treino anota a maior alta e a maior queda do valor, e avisa uma vez quando passa nos critérios
                val t = trainCheck(BotStrategy.trackPaper(s, price), alerts, now)
                if (t != s) changed = true
                return@map t
            }
            changed = true
            val what = if (sig.buy) "comprar ${WalletLogic.usdc(sig.amount / 1e6)} de SOL" else "vender ${WalletLogic.sol(sig.amount / 1e9)}"
            if (s.paper) {
                WalletBotStore.event("Treino · ${name(s)}: ${if (sig.buy) "comprou" else "vendeu"} ${if (sig.buy) WalletLogic.usdc(sig.amount / 1e6) + " de SOL" else WalletLogic.sol(sig.amount / 1e9)} a ${WalletLogic.usdc(price)} (${sig.why}). Dinheiro de mentira.", now)
                // 1.8.2: o bot de análise aprende com cada troca do treino (venda com lucro = acerto)
                val hit = !sig.buy && sig.amount / 1e9 * sig.priceUsd * (1 - BotStrategy.FEE) > s.position.usdcSpent
                trainCheck(BotStrategy.trackPaper(BotStrategy.learn(BotStrategy.paperFill(s, sig), sig, closes, hit), price), alerts, now)
            } else if (SubWalletStore.forBot(s.id)?.mode == com.coffeelabs.monitor.data.SubMode.SOZINHO) {
                // 1.16.0: bot com subcarteira no modo sozinho: troca já, sem esperar a digital (SubWalletTrader.drain)
                s.copy(pending = sig, lastSignalAt = now)
            } else {
                WalletBotStore.event("${name(s)} quer $what a ${WalletLogic.usdc(price)} (${sig.why}). Esperando a sua digital.", now)
                alerts?.raise("wallet:strat:${s.id}", Severity.INFO, "${name(s)} quer $what", "Motivo: ${sig.why}. Abra a aba Bot da Wallet para conferir e trocar com a digital. Vale por 2 horas.", cooldownMs = 0)
                s.copy(pending = sig, lastSignalAt = now)
            }
        }
        if (changed) save(out)
        // 1.16.0: os bots das subcarteiras no modo sozinho trocam aqui mesmo (fora da thread da tela)
        if (changed && android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) runCatching { SubWalletTrader.drain(alerts) }
        return changed
    }

    /**
     * 1.8.0: passou nos critérios do treino (menos o teste no passado, que a tela faz)? Avisa uma vez.
     * Subir para a Wallet é sempre na tela do chat Bots training, com a digital.
     */
    private fun trainCheck(s: Strategy, alerts: Alerts?, now: Long): Strategy {
        if (!s.paper || s.promoted || s.gateNotified || !BotStrategy.liveGateOk(s, now)) return s
        WalletBotStore.event("${name(s)} passou nos critérios do treino. Confira o teste no passado antes de subir para a Wallet com a digital.", now)
        alerts?.raise("wallet:train:${s.id}", Severity.INFO, "${name(s)} passou no treino", "Lucro bom com perdas pequenas. Confira antes de subir para a Wallet com a digital.", cooldownMs = 0)
        return s.copy(gateNotified = true)
    }

    /** Vigia em segundo plano (~15 min). Só lê velas e preço públicos; nunca assina. Nunca lança erro. */
    fun check(ctx: Context, alerts: Alerts) {
        runCatching {
            init(ctx)
            SeedVault.init(ctx)
            SubWalletStore.init(ctx); SubWalletTrader.init(ctx)
            // 1.16.0: sinal de bot sozinho que ficou para trás (sem internet na rodada anterior) tenta de novo
            NetGate.init(ctx)
            runCatching { SubWalletTrader.drain(alerts) }
            // 1.8.0: o treino (dinheiro de mentira) roda mesmo sem carteira; valendo só existe com ela
            if (list().none { it.active && it.pending == null && (it.promoted || !it.paper) }) {
                // ainda assim, sinal vencido cai
                if (list().any { BotStrategy.expired(it, System.currentTimeMillis()) }) tick(emptyList(), Double.NaN, alerts)
                return
            }
            NetGate.init(ctx)
            // 1.8.4: o par é o SOL/USDC da rede Solana (conector Preço on-chain)
            if (!WalletClient.botFeedOn()) return
            val feed = WalletClient.botFeed()
            tick(feed.candles, feed.price, alerts)
        }
    }

    /** Velas de 1 h para o teste no passado: ~18 dias do par SOL/USDC on-chain (1.8.4). Fora da thread principal. */
    fun history(now: Long = System.currentTimeMillis() / 1000): List<Candle> = WalletClient.botHistory(now)

    /** Carteira tirada do celular: os bots vão junto. */
    fun forget() { prefs()?.edit()?.clear()?.commit() }
}
