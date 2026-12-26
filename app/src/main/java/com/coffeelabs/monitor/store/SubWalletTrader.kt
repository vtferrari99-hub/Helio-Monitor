package com.coffeelabs.monitor.store

import android.content.Context
import com.coffeelabs.monitor.data.JupiterSwap
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.StratSignal
import com.coffeelabs.monitor.data.SubMode
import com.coffeelabs.monitor.data.SubWallet
import com.coffeelabs.monitor.data.SubWallets
import com.coffeelabs.monitor.data.SwapSide
import com.coffeelabs.monitor.data.WalletBot
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletSend
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import com.coffeelabs.monitor.work.Alerts

/**
 * O bot que troca sozinho na subcarteira dele (1.16.0). Roda na vigia do Hélio (~15 min) e com a aba Bot aberta.
 *
 * Caminho de cada troca, na ordem; qualquer "não" pausa o bot e avisa:
 *  1. modo seguro da Wallet desligado e conectores da Jupiter e da rede Solana ligados;
 *  2. valor ajustado ao teto e ao saldo da subcarteira; perda do dia dentro do limite ([SubWallets.alone]);
 *  3. cotação da Jupiter conferida (preço perto da corretora, derrapagem, quem recebe);
 *  4. transação conferida (só programas permitidos, uma assinatura, pagador = a subcarteira);
 *  5. simulação na rede mexendo só no SOL e no USDC da subcarteira, no tamanho certo;
 *  6. assina com a chave guardada do bot e manda; espera a confirmação; anota na posição do bot.
 * Nada aqui envia para fora: só troca SOL ↔ USDC dentro da própria subcarteira.
 */
object SubWalletTrader {

    @Volatile private var app: Context? = null
    fun init(ctx: Context) { app = ctx.applicationContext }

    /** Os bots com subcarteira no modo sozinho que têm sinal esperando: troca agora. */
    @Synchronized fun drain(alerts: Alerts?) {
        val subs = SubWalletStore.list().filter { it.mode == SubMode.SOZINHO && it.botId != null }
        if (subs.isEmpty()) return
        for (w in subs) {
            val s = BotStrategyStore.get(w.botId ?: continue) ?: continue
            val sig = s.pending ?: continue
            if (!s.active || !s.promoted) continue
            runCatching { trade(w, s.id, BotStrategyStore.name(s), sig, alerts) }
                .onFailure { e -> stop(w, BotStrategyStore.name(s), e.message ?: "erro na troca", alerts, dismiss = s.id) }
        }
    }

    private fun stop(w: SubWallet, who: String, why: String, alerts: Alerts?, dismiss: String?) {
        SubWalletStore.pause(w.id, why)
        dismiss?.let { BotStrategyStore.dismissQuiet(it) }
        alerts?.raise("wallet:sub:${w.id}", Severity.MEDIUM, "$who parou sozinho", "Motivo: $why. O saldo continua na subcarteira \"${w.name}\". Para voltar, ligue o modo sozinho de novo com a digital.", cooldownMs = 0)
    }

    private fun trade(w0: SubWallet, botId: String, who: String, sig: StratSignal, alerts: Alerts?) {
        app?.let { com.coffeelabs.monitor.guard.WalletShield.gate(it) }?.let { error("Wallet em modo seguro") }
        if (NetGate.offline() || !NetGate.enabled(NetGate.Conn.JUPITER) || !NetGate.enabled(NetGate.Conn.SOLANA)) {
            // sem internet ou conector desligado: o sinal espera (não é motivo para parar o bot)
            return
        }
        val address = w0.address
        val before = WalletClient.swapBefore(address)
        val usd = runCatching { WalletClient.solUsd() }.getOrNull() ?: sig.priceUsd
        val w = SubWallets.roll(w0, SubWallets.valueUsd(before.lamports, before.usdcUnits, usd), System.currentTimeMillis())
        if (w != w0) SubWalletStore.upsert(w)
        val dayPct = SubWallets.dayPct(w, SubWallets.valueUsd(before.lamports, before.usdcUnits, usd))

        val side = if (sig.buy) SwapSide.BUY_SOL else SwapSide.SELL_SOL
        val amount = SubWallets.tradeAmount(w, sig.buy, sig.amount, before.lamports, before.usdcUnits, usd)
        if (amount == null) {
            BotStrategyStore.dismissQuiet(botId)
            WalletBotStore.event("$who (\"${w.name}\"): sem saldo para ${if (sig.buy) "comprar" else "vender"} agora. Mande saldo para a subcarteira.")
            return
        }
        val tradeUsd = if (sig.buy) amount / 1e6 else amount / 1e9 * usd
        SubWallets.alone(w, tradeUsd, dayPct)?.let { error(it) }

        val slip = WalletBot.DEFAULT_SLIPPAGE_BPS
        val q = WalletClient.swapQuote(side, amount, address, slip)
        JupiterSwap.quoteProblem(side, q, amount, address, slip, usd)?.let { error(it) }
        val t = runCatching { JupiterSwap.parse(q.transaction) }.getOrElse { error("a transação da Jupiter não abriu") }
        JupiterSwap.txProblem(t, address)?.let { error(it) }
        val sim = WalletClient.simulate(q.transaction, JupiterSwap.simAddresses(address, before))
        val (eff, why) = JupiterSwap.effect(side, sim, address, before, amount, q.minOut)
        val effect = eff ?: error(why ?: "a simulação não fechou")

        val (tx, txSig) = SubWalletStore.withKey(w) { k -> JupiterSwap.sign(t, k) }
        val viaJupiter = runCatching { WalletClient.swapExecute(tx, q) }.getOrNull()
        val sent = when {
            viaJupiter == null -> WalletClient.send(tx)
            viaJupiter.ok -> viaJupiter.signature ?: txSig
            else -> error(viaJupiter.why ?: "a troca falhou")
        }.ifBlank { txSig }

        var state = WalletSend.TxState.PENDING
        repeat(10) {
            if (state != WalletSend.TxState.PENDING) return@repeat
            Thread.sleep(2_000)
            state = runCatching { WalletClient.status(sent) }.getOrDefault(WalletSend.TxState.PENDING)
        }
        if (state == WalletSend.TxState.FAILED) error("a rede recusou a troca (id ${sent.take(6)}…)")
        if (sig.buy) BotStrategyStore.applied(botId, sig, effect.solIn, amount) else BotStrategyStore.applied(botId, sig, amount, effect.usdcIn)
        SubWalletStore.upsert((SubWalletStore.get(w.id) ?: w).copy(autoTrades = w.autoTrades + 1))
        val what = if (sig.buy) "comprou ${WalletLogic.sol(effect.solIn / 1e9)} com ${WalletLogic.usdc(amount / 1e6)}" else "vendeu ${WalletLogic.sol(amount / 1e9)} por ${WalletLogic.usdc(effect.usdcIn / 1e6)}"
        WalletBotStore.event("$who $what sozinho na subcarteira \"${w.name}\" (${sig.why}). Conferido na simulação; id ${sent.take(6)}…${if (state == WalletSend.TxState.PENDING) " (ainda confirmando)" else ""}.")
        alerts?.raise("wallet:subtrade:${w.id}", Severity.INFO, "$who ${if (sig.buy) "comprou" else "vendeu"} sozinho", "${what.replaceFirstChar { it.uppercase() }} na subcarteira \"${w.name}\".", cooldownMs = 0)
    }
}
