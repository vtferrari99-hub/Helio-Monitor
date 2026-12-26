package com.coffeelabs.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.assistant.WalletBus
import com.coffeelabs.monitor.data.JupiterSwap
import com.coffeelabs.monitor.data.SendAsset
import com.coffeelabs.monitor.data.SwapBefore
import com.coffeelabs.monitor.data.SwapSide
import com.coffeelabs.monitor.data.WalletBot
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletSend
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.SeedVault
import com.coffeelabs.monitor.store.WalletBotStore
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthRow
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.web.WalletClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val tradeShape = RoundedCornerShape(20.dp)
private val segShape2 = RoundedCornerShape(14.dp)
private val TrGold get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFFE9C46A) else Color(0xFF7A5600)

private sealed interface Tx {
    data object Limits : Tx
    data object Form : Tx
    class Review(val pr: SwapProposal) : Tx
}

private fun SwapSide.asset() = if (this == SwapSide.SELL_SOL) SendAsset.SOL else SendAsset.USDC

/**
 * Aba Trocar (1.5.0): comprar SOL com USDC ou vender SOL por USDC, na hora, pela Jupiter. Mesma conferência do bot
 * (cotação contra a Coinbase, transação com só a sua assinatura e programas conhecidos, simulação da rede) e os mesmos
 * limites em reais. A taxa da rede é paga em SOL: para comprar, a carteira precisa de um pouco de SOL antes (0,003).
 */
@Composable
internal fun TradeTab(visible: Boolean, ready: Boolean, hide: Boolean, onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val address = remember(tick) { SeedVault.address() }
    if (address == null) {
        TrCard {
            Text("Ainda não há carteira neste celular", style = T.bodyStrong, color = p.text)
            Text("Crie, importe ou restaure a carteira na aba Receber. Depois as trocas ficam aqui.", style = T.small, color = p.muted)
        }
        return
    }
    val limits = remember(tick) { WalletBotStore.limits() }
    var step by remember { mutableStateOf<Tx>(if (limits == null) Tx.Limits else Tx.Form) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var side by remember { mutableStateOf(SwapSide.BUY_SOL) }
    var amount by remember { mutableStateOf("") }
    var slip by remember { mutableStateOf("0,5") }

    // rascunho da conversa ("comprar sol com 10 usdc"): só preenche
    val draft by WalletBus.swapDraft.collectAsState()
    LaunchedEffect(draft) {
        draft?.let { d ->
            side = if (d.buy) SwapSide.BUY_SOL else SwapSide.SELL_SOL
            d.amount?.let { amount = it }
            WalletBus.swapDraft.value = null
            if (step !is Tx.Review) step = if (WalletBotStore.limits() == null) Tx.Limits else Tx.Form
        }
    }

    // saldo e preço com a aba à vista (a cada 30 s)
    var before by remember { mutableStateOf<SwapBefore?>(null) }
    var price by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(visible, ready, tick) {
        if (!visible || !ready) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching { WalletClient.swapBefore(address) }.onSuccess { before = it }
                runCatching { WalletClient.solUsd() }.onSuccess { price = it }
            }
            delay(30_000)
        }
    }

    when (val s = step) {
        Tx.Limits -> BotLimitsForm(limits, onCancel = if (limits != null) ({ step = Tx.Form }) else null) { l ->
            val a = ctx.walletActivity()
            if (a == null) note = "Não consegui pedir a digital agora."
            else AppLock.promptBiometric(
                a, "Limites de troca",
                onOk = { runCatching { WalletBotStore.setLimits(l) }.onSuccess { note = null; tick++; step = Tx.Form }.onFailure { note = "Não guardei: ${it.message}" } },
                onFail = { why -> if (why != AppLock.CANCELED) note = "Não guardei: $why" },
            )
        }

        Tx.Form -> {
            // comprar ou vender
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(SwapSide.BUY_SOL to "Comprar SOL", SwapSide.SELL_SOL to "Vender SOL").forEach { (sd, label) ->
                    val on = sd == side
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp)
                            .then(if (on) Modifier.depthRow(segShape2, open = true) else Modifier.depthKey(segShape2))
                            .pressable(label = label) { side = sd; amount = "" }
                            .semantics { selected = on },
                        contentAlignment = Alignment.Center,
                    ) { Text(label, style = T.bodyStrong, color = if (on) Depth.text else Depth.muted) }
                }
            }
            val asset = side.asset()
            val (units, why) = WalletSend.parseAmount(asset, amount)
            val b = before
            val max = b?.let { if (side == SwapSide.SELL_SOL) WalletBot.maxSell(it.lamports) else it.usdcUnits }
            TrCard {
                Text(if (side == SwapSide.BUY_SOL) "Quanto USDC usar" else "Quanto SOL vender", style = T.label, color = p.muted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { TrField(amount, "0,00 ${asset.label}") { amount = it } }
                    if ((max ?: 0L) > 0) GhostButton("Máx") { amount = WalletSend.amount(asset, max ?: 0L).toPlainString().replace('.', ',') }
                }
                why?.let { Text(it, style = T.small, color = p.bad) }
                Text(
                    "Disponível: " + when {
                        b == null -> "lendo…"
                        hide -> "•••••"
                        side == SwapSide.SELL_SOL -> "${fmtUnits("SOL", WalletBot.maxSell(b.lamports))} (fica 0,01 SOL para as taxas)"
                        else -> fmtUnits("USDC", b.usdcUnits)
                    },
                    style = T.small, color = p.muted,
                )
                val px = price
                if (units != null && px != null) {
                    val est = JupiterSwap.fairOut(side, units, px).toLong()
                    Text("≈ ${fmtUnits(side.outLabel, est)} pelo preço de agora (${WalletLogic.usd(px)})", style = T.bodyStrong, color = TrGold)
                }
                Text("Derrapagem máxima (%)", style = T.label, color = p.muted)
                TrField(slip, "0,5") { slip = it }
            }
            if (side == SwapSide.BUY_SOL && b != null && b.lamports < JupiterSwap.BUY_MIN_LAMPORTS) TrCard {
                Text("Falta um pouco de SOL para a taxa", style = T.bodyStrong, color = p.warn)
                Text("Na Solana a taxa é paga em SOL. Mande uns 0,01 SOL para a carteira (de uma corretora ou da Phantom, pela aba Receber) e a compra libera.", style = T.small, color = p.muted)
            }
            limits?.let { l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val spent = WalletBot.spentToday(WalletBotStore.trades(), System.currentTimeMillis())
                    Text("Limites: ${WalletLogic.brl(l.perTradeBrl)} por troca · ${WalletLogic.brl(l.perDayBrl)} por dia · hoje ${WalletLogic.brl(spent)}", style = T.small, color = p.muted, modifier = Modifier.weight(1f))
                    GhostButton("Mudar") { step = Tx.Limits }
                }
            }
            val bps = WalletBot.parsePct(slip)?.let { Math.round(it * 100).toInt() }
            val bpsOk = bps != null && bps in WalletBot.MIN_SLIPPAGE_BPS..WalletBot.MAX_SLIPPAGE_BPS
            if (!bpsOk) Text("A derrapagem máxima vai de 0,1% a 3%.", style = T.small, color = p.bad)
            PrimaryButton(if (busy) "Conferindo a troca…" else "Ver a cotação", Modifier.fillMaxWidth(), enabled = !busy && ready && units != null && bpsOk) {
                val u = units ?: return@PrimaryButton
                val sd = side
                busy = true; note = null
                scope.launch {
                    val got = withContext(Dispatchers.IO) { runCatching { buildSwap(sd, u, address, bps!!, price) } }
                    busy = false
                    got.onSuccess { step = Tx.Review(it) }.onFailure { note = it.message?.removePrefix("Internet do Hélio: ")?.replaceFirstChar { c -> c.uppercase() } }
                }
            }
            Text("Troca na hora pela Jupiter, com a sua digital. O que você recebe fica na sua carteira.", style = T.small, color = p.muted)
        }

        is Tx.Review -> SwapConfirm(
            start = s.pr, address = address, hide = hide,
            rebuild = { buildSwap(s.pr.side, s.pr.amount, address, s.pr.quote.slippageBps.coerceAtLeast(WalletBot.MIN_SLIPPAGE_BPS), price) },
            onBack = { step = Tx.Form; note = null },
            onFinished = { _, _, _ -> },
            onDone = { amount = ""; tick++; onChanged(); step = Tx.Form },
        )
    }
    if (step !is Tx.Review) note?.let { Text(it, style = T.small, color = p.warn) }
}

@Composable
private fun TrCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().glass(p, tradeShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun TrField(value: String, hint: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = T.body.copy(color = p.text),
        cursorBrush = SolidColor(TrGold),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).glass(p, RoundedCornerShape(14.dp), elevation = 2.dp).padding(horizontal = 12.dp, vertical = 12.dp),
        decorationBox = { inner -> if (value.isEmpty()) Text(hint, style = T.body, color = p.muted); inner() },
    )
}
