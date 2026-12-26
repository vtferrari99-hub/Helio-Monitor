package com.coffeelabs.monitor.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import com.coffeelabs.monitor.assistant.WalletBus
import com.coffeelabs.monitor.data.BotLimits
import com.coffeelabs.monitor.data.BotRule
import com.coffeelabs.monitor.data.BotSide
import com.coffeelabs.monitor.data.SendAsset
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val bxShape = RoundedCornerShape(20.dp)
private val chipShape = RoundedCornerShape(14.dp)
internal val BxGold get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFFE9C46A) else Color(0xFF7A5600)
internal val BxGreen get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFF5BD69A) else Color(0xFF0E6B46)
internal val BxRed get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFFFF6B6B) else Color(0xFFB3261E)
private const val MASK = "•••••"

private sealed interface Bx {
    data object Status : Bx
    data object Limits : Bx
    class Form(val edit: BotRule?) : Bx
    class Review(val pr: SwapProposal) : Bx
}

private val hm = DateTimeFormatter.ofPattern("dd/MM HH:mm")
private fun hour(at: Long) = hm.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
private fun sol(l: Long) = WalletLogic.sol(l / 1e9)
private fun fmtPct(v: Double): String = (if (v == Math.floor(v)) "%.0f" else "%.1f").format(v).replace('.', ',') + "%"
private fun fmtNum(v: Double): String =
    if (v == Math.floor(v)) "%.0f".format(v) else "%.2f".format(v).replace('.', ',').trimEnd('0').trimEnd(',')

/**
 * Aba Bot (1.6.0, tela simples): proteger o SOL que você já tem.
 * - Sem regra: três passos numa tela só. 1) quanto proteger (25%, 50%, 75%, tudo); 2) quando vender (Cauteloso,
 *   Equilibrado, Ousado ou "Meu jeito"); 3) os seus limites em reais, se ainda não tem. Referência e derrapagem ficam
 *   em "Mais opções". Um botão: ligar com a digital.
 * - Com regra: o estado em uma frase, a régua do preço (perda · agora · ganho) e um botão principal que muda com o
 *   momento (vender agora, retomar, proteger de novo). Diário fechado até você abrir.
 * A troca continua igual: conferida (cotação, transação e simulação) e só com a sua digital.
 */
@Composable
internal fun BotTab(visible: Boolean, ready: Boolean, hide: Boolean, onChanged: () -> Unit) {
    // Hélio Monitor: só a proteção do SOL que você já tem (os bots de estratégia e o treino deles não vieram para cá)
    ProtectTab(visible, ready, hide, onChanged)
}

@Composable
private fun ProtectTab(visible: Boolean, ready: Boolean, hide: Boolean, onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val address = remember(tick) { SeedVault.address() }
    if (address == null) {
        BxCard {
            Text("Ainda não há carteira neste celular", style = T.bodyStrong, color = p.text)
            Text("Crie, importe ou restaure a carteira na aba Receber. O bot protege o SOL que estiver nela.", style = T.small, color = p.muted)
        }
        return
    }
    val limits = remember(tick) { WalletBotStore.limits() }
    val rule = remember(tick) { WalletBotStore.rule() }
    val events = remember(tick) { WalletBotStore.events() }
    var step by remember { mutableStateOf<Bx>(if (rule == null) Bx.Form(null) else Bx.Status) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // preço e saldo: aba à vista, a cada 30 s. Bateu um alvo? A regra fica esperando a digital (sem aviso: você está vendo).
    var price by remember { mutableStateOf<Double?>(null) }
    var balance by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(visible, ready, tick) {
        if (!visible || !ready) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching { WalletClient.solUsd() }.onSuccess { px ->
                    price = px
                    if (WalletBotStore.evaluate(px, null) != null) tick++
                }
                runCatching { WalletClient.lamports(address) }.onSuccess { balance = it }
            }
            delay(30_000)
        }
    }

    val draft by WalletBus.botDraft.collectAsState()
    // pedido da conversa chegou com a regra já existindo: abre o "Mudar" preenchido
    LaunchedEffect(draft) { if (draft != null && step is Bx.Status) step = Bx.Form(rule) }

    fun withFinger(title: String, ok: () -> Unit) {
        val a = ctx.walletActivity()
        if (a == null) { note = "Não consegui pedir a digital agora."; return }
        AppLock.promptBiometric(a, title, onOk = ok, onFail = { why -> note = if (why == AppLock.CANCELED) "A digital foi cancelada." else "Não guardei: $why" })
    }

    fun propose(r: BotRule) {
        busy = true; note = null
        scope.launch {
            val got = withContext(Dispatchers.IO) { runCatching { buildBotSwap(r, address, price) } }
            busy = false
            got.onSuccess { step = Bx.Review(it) }.onFailure { note = it.message?.removePrefix("Internet do Hélio: ")?.replaceFirstChar { c -> c.uppercase() } }
        }
    }

    when (val s = step) {
        Bx.Limits -> BotLimitsForm(limits, onCancel = { step = if (rule == null) Bx.Form(null) else Bx.Status }) { l ->
            withFinger("Limites de troca") {
                runCatching { WalletBotStore.setLimits(l) }
                    .onSuccess { note = null; tick++; step = if (WalletBotStore.rule() == null) Bx.Form(null) else Bx.Status }
                    .onFailure { note = "Não guardei: ${it.message}" }
            }
        }

        is Bx.Form -> SimpleSetup(
            edit = s.edit, price = price, balance = balance, hide = hide, limits = limits,
            draft = draft, onDraftUsed = { WalletBus.botDraft.value = null },
            onCancel = if (rule != null) ({ step = Bx.Status }) else null,
        ) { r, newLimits ->
            withFinger(if (s.edit == null) "Ligar a proteção" else "Mudar a proteção") {
                runCatching {
                    newLimits?.let { WalletBotStore.setLimits(it) }
                    WalletBotStore.setRule(r)
                    val (g, l) = WalletBot.targets(r)
                    WalletBotStore.event(
                        (if (s.edit == null) "Proteção ligada" else "Proteção mudada") +
                            ": ${sol(r.lamports)}; vende se subir a ${WalletLogic.usd(g)} (+${fmtPct(r.gainPct)}) ou cair a ${WalletLogic.usd(l)} (−${fmtPct(r.lossPct)}).",
                    )
                }.onSuccess { note = null; tick++; step = Bx.Status }.onFailure { note = "Não guardei: ${it.message}" }
            }
        }

        Bx.Status -> {
            val r = rule ?: run { step = Bx.Form(null); return }
            StatusCard(r, price, hide)
            // um botão principal, que muda com o momento
            when {
                r.done -> PrimaryButton("Proteger de novo", Modifier.fillMaxWidth()) { WalletBotStore.setRule(null); tick++; step = Bx.Form(null) }
                r.hit != null -> PrimaryButton(if (busy) "Conferindo a troca…" else "Vender agora por USDC", Modifier.fillMaxWidth(), enabled = !busy && ready) { propose(r) }
                !r.active -> PrimaryButton("Retomar com a digital", Modifier.fillMaxWidth()) {
                    withFinger("Retomar a proteção") {
                        WalletBotStore.rule()?.let { WalletBotStore.setRule(it.copy(active = true)); WalletBotStore.event("Retomado.") }; tick++
                    }
                }
                else -> GhostButton(if (busy) "Conferindo a troca…" else "Vender agora, sem esperar", Modifier.fillMaxWidth()) { if (!busy && ready) propose(r) }
            }
            // ações pequenas, numa linha
            var ending by remember { mutableStateOf(false) }
            if (!r.done) {
                if (!ending) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (r.active) BxAction("Pausar", Modifier.weight(1f)) { runCatching { WalletBotStore.pause("por você") }; tick++ }
                    BxAction("Mudar", Modifier.weight(1f)) { step = Bx.Form(r) }
                    BxAction("Encerrar", Modifier.weight(1f), color = p.bad) { ending = true }
                } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Encerrar a proteção? O SOL fica na carteira, sem vigia.", style = T.small, color = p.text, modifier = Modifier.weight(1f))
                    GhostButton("Não") { ending = false }
                    GhostButton("Encerrar", color = p.bad) {
                        ending = false
                        WalletBotStore.setRule(null); WalletBotStore.event("Proteção encerrada por você."); tick++; step = Bx.Form(null)
                    }
                }
            }
            limits?.let { l ->
                val spent = WalletBot.spentToday(WalletBotStore.trades(), System.currentTimeMillis())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Limites: ${WalletLogic.brl(l.perTradeBrl)} por troca · ${WalletLogic.brl(l.perDayBrl)} por dia · hoje ${WalletLogic.brl(spent)}", style = T.small, color = p.muted, modifier = Modifier.weight(1f))
                    GhostButton("Mudar") { step = Bx.Limits }
                }
            }
        }

        is Bx.Review -> SwapConfirm(
            start = s.pr, address = address, hide = hide,
            rebuild = { buildBotSwap(rule ?: error("a regra sumiu"), address, price) },
            onBack = { step = Bx.Status; note = null },
            onFinished = { pr, sig, state -> finish(pr, sig, state) },
            onDone = { tick++; onChanged(); step = Bx.Status },
        )
    }
    if (step !is Bx.Review) note?.let { Text(it, style = T.small, color = p.warn) }

    // diário: fechado até você abrir
    if (events.isNotEmpty() && step is Bx.Status) {
        var open by remember { mutableStateOf(false) }
        GhostButton(if (open) "Fechar o diário" else "Diário do bot (${events.size})", Modifier.fillMaxWidth()) { open = !open }
        if (open) BxCard {
            events.takeLast(15).reversed().forEach { e ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hour(e.at), style = T.small, color = p.muted)
                    Text(if (hide) e.text.replace(Regex("[\\d.,]+ (SOL|USDC)"), MASK) else e.text, style = T.small, color = p.text, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** O estado em uma frase, a régua do preço e quanto está protegido. */
@Composable
private fun StatusCard(r: BotRule, price: Double?, hide: Boolean) {
    val p = LocalPalette.current
    val (g, l) = WalletBot.targets(r)
    val hit = r.hit
    val (dot, head, sub) = when {
        r.done -> Triple(BxGreen, "Proteção concluída", "A troca foi feita. O USDC está na sua carteira.")
        hit != null && hit.side == BotSide.GANHO -> Triple(BxGreen, "SOL subiu até o seu alvo", "Desde ${hour(hit.at)}. Venda agora para garantir o ganho.")
        hit != null -> Triple(BxRed, "SOL caiu até o seu limite", "Desde ${hour(hit.at)}. Venda agora para parar a perda.")
        !r.active -> Triple(Depth.muted, "Proteção pausada", "O Hélio não está olhando o preço.")
        else -> Triple(BxGold, "Vigiando o seu SOL", "Se o preço chegar a um dos lados, o Hélio avisa e a troca espera a sua digital.")
    }
    BxCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
            Text(head, style = T.title, color = p.text, modifier = Modifier.weight(1f))
        }
        Text(sub, style = T.small, color = p.muted)
        PriceRuler(r, price)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Vende se cair a", style = T.label, color = p.muted)
                Text(WalletLogic.usd(l), style = T.bodyStrong, color = BxRed)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Agora", style = T.label, color = p.muted)
                Text(price?.let { WalletLogic.usd(it) } ?: "…", style = T.bodyStrong, color = p.text)
                price?.let { Text(WalletLogic.signed(WalletBot.movePct(r, it)), style = T.small, color = if (it >= r.refUsd) p.good else p.bad) }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("Vende se subir a", style = T.label, color = p.muted)
                Text(WalletLogic.usd(g), style = T.bodyStrong, color = BxGreen)
            }
        }
        Text("Protegendo ${if (hide) MASK else sol(r.lamports)} · troca por USDC", style = T.small, color = p.muted)
    }
}

/** Régua: vermelho até o limite de perda, verde a partir do alvo de ganho, o ponto dourado é o preço de agora. */
@Composable
private fun PriceRuler(r: BotRule, price: Double?) {
    val track = Depth.muted.copy(alpha = 0.25f)
    val (loss, ref, gain, now) = WalletBot.ruler(r, price)
    Canvas(
        Modifier.fillMaxWidth().height(28.dp).semantics {
            contentDescription = "Régua do preço: perda à esquerda, ganho à direita, ponto no preço de agora"
        },
    ) {
        val h = 8.dp.toPx()
        val y = size.height / 2
        val w = size.width
        drawRoundRect(track, Offset(0f, y - h / 2), Size(w, h), CornerRadius(h / 2))
        drawRoundRect(BxRed.copy(alpha = 0.55f), Offset(0f, y - h / 2), Size(w * loss, h), CornerRadius(h / 2))
        drawRoundRect(BxGreen.copy(alpha = 0.55f), Offset(w * gain, y - h / 2), Size(w * (1 - gain), h), CornerRadius(h / 2))
        drawLine(Color.White.copy(alpha = 0.5f), Offset(w * ref, y - h), Offset(w * ref, y + h), strokeWidth = 2.dp.toPx())
        if (price != null) {
            drawCircle(Color.Black.copy(alpha = 0.35f), radius = 9.dp.toPx(), center = Offset(w * now, y + 1.dp.toPx()))
            drawCircle(BxGold, radius = 8.dp.toPx(), center = Offset(w * now, y))
        }
    }
}

/**
 * Montar a proteção em três passos, numa tela só: quanto, quando e (se faltar) os limites. O resto fica em "Mais opções".
 * [onSave] recebe a regra e os limites novos (null = já tinha).
 */
@Composable
private fun SimpleSetup(
    edit: BotRule?,
    price: Double?,
    balance: Long?,
    hide: Boolean,
    limits: BotLimits?,
    draft: com.coffeelabs.monitor.assistant.BotDraft?,
    onDraftUsed: () -> Unit,
    onCancel: (() -> Unit)?,
    onSave: (BotRule, BotLimits?) -> Unit,
) {
    val p = LocalPalette.current
    // 1) quanto
    var pct by remember { mutableStateOf<Int?>(if (edit == null) 50 else null) }
    var custom by remember { mutableStateOf(edit?.let { WalletSend.amount(SendAsset.SOL, it.lamports).toPlainString().replace('.', ',') } ?: "") }
    // 2) quando
    var preset by remember { mutableStateOf(if (edit == null) WalletBot.PRESETS[1] else WalletBot.presetOf(edit.gainPct, edit.lossPct)) }
    var gain by remember { mutableStateOf(edit?.gainPct?.let(::fmtNum) ?: "") }
    var loss by remember { mutableStateOf(edit?.lossPct?.let(::fmtNum) ?: "") }
    // 3) limites (só se faltar)
    var perTrade by remember { mutableStateOf("") }
    var perDay by remember { mutableStateOf("") }
    // mais opções
    var more by remember { mutableStateOf(false) }
    var ref by remember { mutableStateOf(edit?.refUsd?.let { "%.2f".format(it).replace('.', ',') } ?: "") }
    var slip by remember { mutableStateOf(fmtNum((edit?.slippageBps ?: WalletBot.DEFAULT_SLIPPAGE_BPS) / 100.0)) }
    LaunchedEffect(price) { if (ref.isBlank() && price != null) ref = "%.2f".format(price).replace('.', ',') }
    LaunchedEffect(draft) {
        draft?.let { d ->
            if (d.gain != null || d.loss != null) { preset = null; d.gain?.let { gain = it }; d.loss?.let { loss = it } }
            d.amount?.let { pct = null; custom = it }
            onDraftUsed()
        }
    }

    val lamports = pct?.let { pc -> balance?.let { WalletBot.share(it, pc) } } ?: WalletSend.parseAmount(SendAsset.SOL, custom).first
    val g = preset?.gainPct ?: WalletBot.parsePct(gain)
    val l = preset?.lossPct ?: WalletBot.parsePct(loss)
    val refUsd = WalletBot.parseUsd(ref)
    val bps = WalletBot.parsePct(slip)?.let { Math.round(it * 100).toInt() }
    val newLimits = if (limits == null) WalletSend.parseBrl(perTrade)?.let { t -> WalletSend.parseBrl(perDay)?.let { d -> BotLimits(t, d) } } else null
    val limitsWhy = if (limits == null) WalletBot.limitsProblem(WalletSend.parseBrl(perTrade), WalletSend.parseBrl(perDay)) else null
    val why = WalletBot.ruleProblem(lamports, balance, refUsd, g, l, bps) ?: limitsWhy

    Text(if (edit == null) "Proteger o seu SOL" else "Mudar a proteção", style = T.title, color = p.text)
    Text("O Hélio vigia o preço. Se subir até o seu ganho ou cair até o seu limite, ele avisa e você vende por USDC com a digital.", style = T.small, color = p.muted)

    // 1) quanto
    BxCard {
        BxStep("1", "Quanto proteger")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(25, 50, 75, 100).forEach { v ->
                BxChip(if (v == 100) "Tudo" else "$v%", pct == v, Modifier.weight(1f)) { pct = v }
            }
        }
        BxChip("Outro valor", pct == null, Modifier.fillMaxWidth()) { pct = null }
        if (pct == null) BxField(custom, "0,00 SOL", number = true) { custom = it }
        Text(
            when {
                balance == null -> "Lendo o saldo…"
                hide -> "Protege $MASK"
                lamports != null -> "Protege ${sol(lamports)}" + (price?.let { " ≈ ${WalletLogic.usd(lamports / 1e9 * it)}" } ?: "") + " · fica 0,01 SOL para as taxas"
                else -> "Diga quanto SOL proteger."
            },
            style = T.small, color = p.muted,
        )
    }

    // 2) quando
    BxCard {
        BxStep("2", "Quando vender")
        WalletBot.PRESETS.forEach { pr ->
            BxChoice(pr.label, "+${fmtPct(pr.gainPct)} ganho · −${fmtPct(pr.lossPct)} perda · ${pr.hint}", preset == pr) { preset = pr }
        }
        BxChoice("Meu jeito", "você escolhe os dois %", preset == null) {
            if (preset != null) { gain = fmtNum(preset!!.gainPct); loss = fmtNum(preset!!.lossPct) }
            preset = null
        }
        if (preset == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("% de ganho", style = T.label, color = p.muted)
                BxField(gain, "ex.: 8", number = true) { gain = it }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("% de perda", style = T.label, color = p.muted)
                BxField(loss, "ex.: 4", number = true) { loss = it }
            }
        }
        if (refUsd != null && g != null && l != null) {
            Text("Vende se cair a ${WalletLogic.usd(refUsd * (1 - l / 100))} ou subir a ${WalletLogic.usd(refUsd * (1 + g / 100))}.", style = T.bodyStrong, color = BxGold)
        }
    }

    // 3) limites, só na primeira vez
    if (limits == null) BxCard {
        BxStep("3", "Seus limites em reais")
        Text("Acima disso o Hélio não monta a troca. Valem também para a aba Trocar.", style = T.small, color = p.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Por troca (R$)", style = T.label, color = p.muted)
                BxField(perTrade, "ex.: 300", number = true) { perTrade = it }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Por dia (R$)", style = T.label, color = p.muted)
                BxField(perDay, "ex.: 600", number = true) { perDay = it }
            }
        }
    }

    // mais opções
    GhostButton(if (more) "Menos opções" else "Mais opções (preço de referência e derrapagem)", Modifier.fillMaxWidth()) { more = !more }
    if (more) BxCard {
        Text("Preço de referência (US$)", style = T.label, color = p.muted)
        BxField(ref, price?.let { "agora: ${WalletLogic.usd(it)}" } ?: "ex.: 180,00", number = true) { ref = it }
        Text("Os % contam a partir dele. Padrão: o preço de agora.", style = T.small, color = p.muted)
        Text("Derrapagem máxima na troca (%)", style = T.label, color = p.muted)
        BxField(slip, "0,5", number = true) { slip = it }
    }

    val touched = pct != null || custom.isNotEmpty() || gain.isNotEmpty() || loss.isNotEmpty() || perTrade.isNotEmpty()
    if (touched && balance != null) why?.let { Text(it, style = T.small, color = p.bad) }
    PrimaryButton(if (edit == null) "Ligar a proteção com a digital" else "Guardar com a digital", Modifier.fillMaxWidth(), enabled = why == null) {
        onSave(
            BotRule(
                lamports = lamports!!, refUsd = refUsd!!, gainPct = g!!, lossPct = l!!, slippageBps = bps!!,
                createdAt = edit?.createdAt ?: System.currentTimeMillis(), active = true, hit = null, done = false,
            ),
            newLimits,
        )
    }
    onCancel?.let { GhostButton("Cancelar", Modifier.fillMaxWidth(), onClick = it) }
}

@Composable
internal fun BxStep(n: String, title: String) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(BxGold.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Text(n, style = T.label, color = BxGold, textAlign = TextAlign.Center)
        }
        Text(title, style = T.bodyStrong, color = p.text)
    }
}

@Composable
internal fun BxChip(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp)
            .then(if (on) Modifier.depthRow(chipShape, open = true) else Modifier.depthKey(chipShape))
            .pressable(label = label, onClick = onClick)
            .semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) { Text(label, style = T.bodyStrong, color = if (on) BxGold else Depth.muted) }
}

@Composable
internal fun BxChoice(title: String, detail: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .then(if (on) Modifier.depthRow(chipShape, open = true) else Modifier.depthKey(chipShape))
            .pressable(label = title, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .animateContentSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(if (on) BxGold else Depth.muted.copy(alpha = 0.3f)))
        Column(Modifier.weight(1f)) {
            Text(title, style = T.bodyStrong, color = if (on) Depth.text else Depth.muted)
            Text(detail, style = T.small, color = Depth.muted)
        }
    }
}

@Composable
internal fun BxAction(label: String, modifier: Modifier, color: Color? = null, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).depthKey(chipShape).pressable(label = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = T.bodyStrong, color = color ?: Depth.text) }
}

/** Troca do bot: o SOL da regra (ou menos, se o saldo baixou), com a derrapagem da regra. */
private fun buildBotSwap(r: BotRule, address: String, lastPrice: Double?): SwapProposal {
    val sell = WalletBot.sellNow(r, WalletClient.lamports(address)) ?: error("saldo de SOL baixo demais para a troca (fica 0,01 SOL para as taxas)")
    return buildSwap(com.coffeelabs.monitor.data.SwapSide.SELL_SOL, sell, address, r.slippageBps, lastPrice)
}

/** Depois da rede: troca feita encerra a regra; recusada, a regra continua esperando. */
private fun finish(pr: SwapProposal, sig: String, state: WalletSend.TxState) {
    runCatching {
        if (state == WalletSend.TxState.FAILED) {
            WalletBotStore.event("A rede recusou a troca de ${sol(pr.amount)} (id ${sig.take(6)}…). Nada saiu além da taxa.")
            return
        }
        WalletBotStore.rule()?.let { WalletBotStore.setRule(it.copy(done = true)) }
        WalletBotStore.event("Trocou ${sol(pr.amount)} por ≈ ${WalletLogic.usdc(pr.effect.usdcIn / 1e6)} (id ${sig.take(6)}…). Proteção concluída.")
    }
}

@Composable
internal fun BotLimitsForm(current: BotLimits?, onCancel: (() -> Unit)?, onSave: (BotLimits) -> Unit) {
    val p = LocalPalette.current
    var per by remember { mutableStateOf(current?.perTradeBrl?.let { "%.2f".format(it).replace('.', ',') } ?: "") }
    var day by remember { mutableStateOf(current?.perDayBrl?.let { "%.2f".format(it).replace('.', ',') } ?: "") }
    val why = WalletBot.limitsProblem(WalletSend.parseBrl(per), WalletSend.parseBrl(day))
    BxCard {
        Text("Limites de troca", style = T.title, color = p.text)
        Text("Valem para o bot e para a aba Trocar. Você decide: acima disso o Hélio não monta a troca, nem com a digital. Mudar pede a digital.", style = T.small, color = p.muted)
        Text("Por troca (R$)", style = T.label, color = p.muted)
        BxField(per, "ex.: 300,00", number = true) { per = it }
        Text("Por dia (R$)", style = T.label, color = p.muted)
        BxField(day, "ex.: 600,00", number = true) { day = it }
        if (per.isNotEmpty() && day.isNotEmpty()) why?.let { Text(it, style = T.small, color = p.bad) }
    }
    PrimaryButton("Guardar com a digital", Modifier.fillMaxWidth(), enabled = why == null) {
        onSave(BotLimits(WalletSend.parseBrl(per)!!, WalletSend.parseBrl(day)!!))
    }
    onCancel?.let { GhostButton("Cancelar", Modifier.fillMaxWidth(), onClick = it) }
}

@Composable
internal fun BxCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().glass(p, bxShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
internal fun BxField(value: String, hint: String, number: Boolean = false, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = T.body.copy(color = p.text),
        cursorBrush = SolidColor(BxGold),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Ascii,
            imeAction = ImeAction.Done, autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).glass(p, RoundedCornerShape(14.dp), elevation = 2.dp).padding(horizontal = 12.dp, vertical = 12.dp),
        decorationBox = { inner -> if (value.isEmpty()) Text(hint, style = T.body, color = p.muted); inner() },
    )
}
