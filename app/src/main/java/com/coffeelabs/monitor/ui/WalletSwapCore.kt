package com.coffeelabs.monitor.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.data.BotTrade
import com.coffeelabs.monitor.data.JupiterSwap
import com.coffeelabs.monitor.data.SwapEffect
import com.coffeelabs.monitor.data.SwapQuote
import com.coffeelabs.monitor.data.SwapSide
import com.coffeelabs.monitor.data.WalletBot
import com.coffeelabs.monitor.data.WalletKeys
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletSend
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.SeedVault
import com.coffeelabs.monitor.store.WalletBotStore
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.web.WalletClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val coreShape = RoundedCornerShape(20.dp)

/** Troca pronta, já conferida na cotação, na transação e na simulação da rede. Falta só a sua digital. */
internal class SwapProposal(
    val side: SwapSide,
    val quote: SwapQuote,
    val tx: JupiterSwap.ParsedTx,
    val effect: SwapEffect,
    /** Quanto entra na troca, em unidades da moeda de entrada. */
    val amount: Long,
    val brl: Double?,
    val usd: Double?,
)

internal fun fmtUnits(label: String, units: Long): String = if (label == "SOL") WalletLogic.sol(units / 1e9) else WalletLogic.usdc(units / 1e6)

internal fun fmtPctBr(v: Double): String = (if (v == Math.floor(v)) "%.0f" else "%.1f").format(v).replace('.', ',') + "%"

/**
 * Cotação → conferência da cotação → conferência da transação → simulação na rede. Lança a frase do problema.
 * Vale para o bot e para a aba Trocar. Os limites em reais (por troca e por dia) são os mesmos.
 */
internal fun buildSwap(side: SwapSide, amount: Long, address: String, slippageBps: Int, lastPrice: Double?): SwapProposal {
    val before = WalletClient.swapBefore(address)
    when (side) {
        SwapSide.SELL_SOL -> if (before.lamports - amount < WalletBot.RESERVE_LAMPORTS) error("saldo de SOL baixo demais para a troca (fica 0,01 SOL para as taxas)")
        SwapSide.BUY_SOL -> {
            if (before.lamports < JupiterSwap.BUY_MIN_LAMPORTS) error("a taxa da rede é paga em SOL: mande uns 0,01 SOL para a carteira antes (de uma corretora ou da Phantom)")
            if (before.usdcUnits < amount) error("saldo de USDC insuficiente na sua conta USDC (${WalletLogic.usdc(before.usdcUnits / 1e6)})")
        }
    }
    val px = WalletClient.pricesBrl()
    val brl = px?.let { (solBrl, usdcBrl) -> if (side == SwapSide.SELL_SOL) amount / 1e9 * solBrl else amount / 1e6 * usdcBrl }
    WalletBot.overLimit(brl, WalletBotStore.limits(), WalletBot.spentToday(WalletBotStore.trades(), System.currentTimeMillis()))?.let { error(it) }
    val usd = runCatching { WalletClient.solUsd() }.getOrNull() ?: lastPrice
    val q = WalletClient.swapQuote(side, amount, address, slippageBps)
    JupiterSwap.quoteProblem(side, q, amount, address, slippageBps, usd)?.let { error(it) }
    val t = runCatching { JupiterSwap.parse(q.transaction) }.getOrElse { error("a transação da Jupiter não abriu: ${it.message}") }
    JupiterSwap.txProblem(t, address)?.let { error(it) }
    val sim = WalletClient.simulate(q.transaction, JupiterSwap.simAddresses(address, before))
    val (eff, why) = JupiterSwap.effect(side, sim, address, before, amount, q.minOut)
    return SwapProposal(side, q, t, eff ?: error(why ?: "a simulação não fechou"), amount, brl, usd)
}

/** Assina e manda. A chave privada existe só aqui dentro e é apagada no fim. Devolve o id da troca. */
private fun signAndSwap(pr: SwapProposal, entropy: ByteArray, address: String): String {
    val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
    val priv = WalletKeys.derive(seed)
    seed.fill(0)
    try {
        check(WalletKeys.base58(WalletKeys.publicKey(priv)) == address) { "a frase do chip não bate com o endereço da carteira" }
        val (tx, sig) = JupiterSwap.sign(pr.tx, priv)
        priv.fill(0)
        // 1.5.1: a transação da cotação vai pelo /execute da Jupiter (é o caminho feito para ela). Se a Jupiter não
        // responder, a MESMA transação assinada vai pela rede Solana: ela não tem como entrar duas vezes.
        val viaJupiter = runCatching { WalletClient.swapExecute(tx, pr.quote) }.getOrNull()
        val sent = when {
            viaJupiter == null -> WalletClient.send(tx)
            viaJupiter.ok -> viaJupiter.signature ?: sig
            else -> error(viaJupiter.why ?: "a troca falhou")
        }
        // conta para o limite do dia assim que a rede aceitou
        WalletBotStore.recordTrade(BotTrade(System.currentTimeMillis(), pr.brl ?: 0.0, sent.ifBlank { sig }))
        return sent.ifBlank { sig }
    } finally {
        priv.fill(0)
    }
}

private fun cleanMsg(t: Throwable): String? = t.message?.removePrefix("Internet do Hélio: ")?.replaceFirstChar { it.uppercase() }

/**
 * Revisão, digital, envio e confirmação de uma troca (bot e aba Trocar). A cotação vale 40 s; depois, "Atualizar".
 * [rebuild] monta a troca de novo (fora da thread principal). [onFinished] roda depois da rede responder (diário etc.).
 */
@Composable
internal fun SwapConfirm(
    start: SwapProposal,
    address: String,
    hide: Boolean,
    rebuild: () -> SwapProposal,
    onBack: () -> Unit,
    onFinished: (SwapProposal, String, WalletSend.TxState) -> Unit,
    onDone: () -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pr by remember { mutableStateOf(start) }
    var stage by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var age by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pr) { while (true) { age = System.currentTimeMillis() - pr.quote.at; delay(1_000) } }
    val side = pr.side
    val q = pr.quote

    done?.let { (sig, confirmed) ->
        CoreCard {
            Text(if (confirmed) "Troca feita e confirmada ✓" else "Troca enviada ✓ (a rede ainda está confirmando)", style = T.title, color = p.good)
            CoreLine(if (side == SwapSide.SELL_SOL) "Vendeu" else "Pagou", fmtUnits(side.inLabel, pr.amount), strong = true)
            CoreLine("Recebeu", "≈ " + if (side == SwapSide.SELL_SOL) fmtUnits("USDC", pr.effect.usdcIn) else fmtUnits("SOL", pr.effect.solIn))
            CoreLine("Id da troca", sig.take(8) + "…" + sig.takeLast(8), mono = true)
        }
        GhostButton("Ver no explorador (Solscan)", Modifier.fillMaxWidth()) {
            ctx.startActivity(com.coffeelabs.monitor.guard.LinkOut.out(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://solscan.io/tx/$sig"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        PrimaryButton("Pronto", Modifier.fillMaxWidth(), onClick = onDone)
        return
    }
    stage?.let { st ->
        CoreCard {
            Text(st, style = T.bodyStrong, color = p.text)
            Text("${fmtUnits(side.inLabel, pr.amount)} por ${side.outLabel}", style = T.small, color = p.muted)
        }
        return
    }

    val stale = age > WalletBot.QUOTE_MAX_AGE_MS
    // 1.5.1: o motivo de a troca não ter saído aparece no alto (antes ficava embaixo, fora da tela)
    note?.let { n ->
        CoreCard {
            Text("A troca não saiu", style = T.bodyStrong, color = p.bad)
            Text(n, style = T.small, color = p.text)
        }
    }
    CoreCard {
        Text("Revise a troca", style = T.title, color = p.text)
        when (side) {
            SwapSide.SELL_SOL -> {
                CoreLine("Vende", fmtUnits("SOL", pr.amount), strong = true)
                CoreLine("Recebe", "≈ ${fmtUnits("USDC", q.outAmount)}")
                CoreLine("Mínimo garantido", "${fmtUnits("USDC", q.minOut)} (derrapagem até ${fmtPctBr(q.slippageBps / 100.0)})")
                CoreLine("Preço da troca", WalletLogic.usd(q.outAmount / 1e6 / (pr.amount / 1e9)))
            }
            SwapSide.BUY_SOL -> {
                CoreLine("Paga", fmtUnits("USDC", pr.amount), strong = true)
                CoreLine("Recebe", "≈ ${fmtUnits("SOL", q.outAmount)}")
                CoreLine("Mínimo garantido", "${fmtUnits("SOL", q.minOut)} (derrapagem até ${fmtPctBr(q.slippageBps / 100.0)})")
                CoreLine("Preço da troca", WalletLogic.usd(pr.amount / 1e6 / (q.outAmount / 1e9)))
            }
        }
        pr.usd?.let { CoreLine("Mercado (Coinbase)", WalletLogic.usd(it)) }
        q.priceImpactPct?.let { CoreLine("Impacto no preço", fmtPctBr(it)) }
        if (q.feeBps > 0) CoreLine("Taxa da Jupiter", fmtPctBr(q.feeBps / 100.0))
        when (side) {
            SwapSide.SELL_SOL -> CoreLine("Sai da carteira", "${fmtUnits("SOL", pr.effect.solOut)} (troca + taxas da rede)")
            SwapSide.BUY_SOL -> CoreLine("Entra na carteira", "≈ ${fmtUnits("SOL", pr.effect.solIn)} (já sem as taxas da rede)")
        }
        pr.brl?.let { CoreLine("Em reais", if (hide) "•••••" else "≈ ${WalletLogic.brl(it)}") }
        Text(
            "✓ Conferido antes da digital: só a Jupiter e programas da rede, uma assinatura (a sua), e a simulação da rede mostra sair só o ${side.inLabel} pedido e entrar pelo menos o mínimo de ${side.outLabel}.",
            style = T.small, color = p.good,
        )
        Text("Troca feita não volta. O ${side.outLabel} fica na sua carteira (aba Saldo).", style = T.small, color = p.warn)
    }
    if (stale) {
        Text("A cotação venceu (as transações da Jupiter valem cerca de 1 minuto).", style = T.small, color = p.warn)
        PrimaryButton(if (busy) "Conferindo a troca…" else "Atualizar a cotação", Modifier.fillMaxWidth(), enabled = !busy) {
            busy = true; note = null
            scope.launch {
                val got = withContext(Dispatchers.IO) { runCatching { rebuild() } }
                busy = false
                got.onSuccess { pr = it }.onFailure { note = cleanMsg(it) }
            }
        }
    } else PrimaryButton("Trocar com a digital (${(WalletBot.QUOTE_MAX_AGE_MS - age).coerceAtLeast(0) / 1000} s)", Modifier.fillMaxWidth(), enabled = !busy) {
        val a = ctx.walletActivity()
        val c = runCatching { SeedVault.cipherToOpen() }
        if (a == null) { note = "Não consegui pedir a digital agora."; return@PrimaryButton }
        val cur = pr
        c.onFailure { note = it.message }.onSuccess { cipher ->
            AppLock.promptBiometricCipher(
                a, "Assinar a troca", "${fmtUnits(cur.side.inLabel, cur.amount)} por ${cur.side.outLabel}", cipher,
                onOk = { authed ->
                    if (System.currentTimeMillis() - cur.quote.at > WalletBot.QUOTE_MAX_AGE_MS + 15_000) { note = "A cotação venceu enquanto a digital abria. Atualize e tente de novo."; return@promptBiometricCipher }
                    val ent = runCatching { SeedVault.open(authed) }.getOrElse { note = "Não abri a carteira: ${it.message}"; return@promptBiometricCipher }
                    busy = true; note = null
                    stage = "Assinando no celular…"
                    scope.launch {
                        val sent = withContext(NonCancellable + Dispatchers.IO) { runCatching { signAndSwap(cur, ent, address) } }
                        ent.fill(0)
                        sent.onFailure { e ->
                            busy = false; stage = null; note = cleanMsg(e)
                            // fica no diário, para dar para ver depois o que aconteceu
                            withContext(Dispatchers.IO) { runCatching { WalletBotStore.event("Troca não saiu (${fmtUnits(cur.side.inLabel, cur.amount)} por ${cur.side.outLabel}): ${cleanMsg(e)}") } }
                        }
                        sent.onSuccess { sig ->
                            stage = "Enviado. Esperando a rede confirmar…"
                            var state = WalletSend.TxState.PENDING
                            for (i in 0 until 8) {
                                delay(4_000)
                                state = withContext(Dispatchers.IO) { runCatching { WalletClient.status(sig) }.getOrDefault(WalletSend.TxState.PENDING) }
                                if (state != WalletSend.TxState.PENDING) break
                            }
                            withContext(Dispatchers.IO) { runCatching { onFinished(cur, sig, state) } }
                            busy = false; stage = null
                            if (state == WalletSend.TxState.FAILED) {
                                note = "A rede recusou a troca (o preço mudou além da sua derrapagem?). Nada saiu além da taxa."
                                withContext(Dispatchers.IO) { runCatching { WalletBotStore.event("A rede recusou a troca (id ${sig.take(6)}…).") } }
                            }
                            else done = sig to (state == WalletSend.TxState.CONFIRMED)
                        }
                    }
                },
                onFail = { why -> note = if (why == AppLock.CANCELED) "A digital foi cancelada. Toque em Trocar com a digital de novo." else "A digital não abriu a carteira: $why" },
            )
        }
    }
    GhostButton("Voltar", Modifier.fillMaxWidth(), onClick = onBack)
}

@Composable
private fun CoreLine(label: String, value: String, mono: Boolean = false, strong: Boolean = false) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = T.small, color = p.muted, modifier = Modifier.weight(0.4f))
        Text(
            value,
            style = (if (strong) T.bodyStrong else T.body).let { if (mono) it.copy(fontFamily = FontFamily.Monospace) else it },
            color = if (strong) p.good else p.text,
            modifier = Modifier.weight(0.6f),
        )
    }
}

@Composable
private fun CoreCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().glass(p, coreShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}
