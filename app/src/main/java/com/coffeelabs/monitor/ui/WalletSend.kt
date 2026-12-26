package com.coffeelabs.monitor.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.assistant.WalletBus
import com.coffeelabs.monitor.data.QrPay
import com.coffeelabs.monitor.data.SendAsset
import com.coffeelabs.monitor.data.SendLimits
import com.coffeelabs.monitor.data.SendPlan
import com.coffeelabs.monitor.data.SentRecord
import com.coffeelabs.monitor.data.TokenAccount
import com.coffeelabs.monitor.data.WalletKeys
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletSend
import com.coffeelabs.monitor.data.WalletTx
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.SeedVault
import com.coffeelabs.monitor.store.WalletSendStore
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val sxShape = RoundedCornerShape(20.dp)
private val segShape = RoundedCornerShape(14.dp)
private val SxGold get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFFE9C46A) else Color(0xFF7A5600)

/** Passos da aba Enviar. Nada da frase fica guardado aqui: ela só existe durante a assinatura. */
private sealed interface Sx {
    data object Form : Sx
    data object Limits : Sx
    class Review(val plan: SendPlan, val spent: Double) : Sx
    class Sending(val plan: SendPlan, val stage: String) : Sx
    class Done(val plan: SendPlan, val sig: String, val confirmed: Boolean) : Sx
}

private fun SendAsset.fmt(units: Long): String = show(units)

/**
 * Aba Enviar (fase 3, 1.3.0). Ordem fixa: limites definidos por você → formulário → revisão conferida na rede
 * (endereço novo pede as 4 primeiras e as 4 últimas letras; parecido com um já usado é barrado) → digital → assina
 * no celular → envia → confirma. A conversa e a voz só preenchem: assinar é sempre aqui, com a digital.
 */
@Composable
internal fun SendTab(visible: Boolean, onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val address = remember(tick) { SeedVault.address() }
    if (address == null) {
        SxCard {
            Text("Ainda não há carteira neste celular", style = T.bodyStrong, color = p.text)
            Text("Crie, importe ou restaure a carteira na aba Receber. Depois o envio fica aqui.", style = T.small, color = p.muted)
        }
        return
    }
    val limits = remember(tick) { WalletSendStore.limits() }
    var step by remember { mutableStateOf<Sx>(if (limits == null) Sx.Limits else Sx.Form) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // formulário (sobrevive à revisão: "Voltar" mantém o que você digitou)
    var asset by remember { mutableStateOf(SendAsset.SOL) }
    var to by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    // leitor de QR (1.11.2): só preenche o formulário; as travas do envio continuam todas
    var scanning by remember { mutableStateOf(false) }
    var qrNote by remember { mutableStateOf<String?>(null) }
    var qrBad by remember { mutableStateOf(false) }
    // rascunho vindo da conversa: só preenche
    val draft by WalletBus.sendDraft.collectAsState()
    LaunchedEffect(draft) {
        draft?.let { d ->
            d.asset?.let { asset = it }; d.amount?.let { amount = it }; d.to?.let { to = it }
            WalletBus.sendDraft.value = null
            if (step !is Sx.Sending) step = if (limits == null) Sx.Limits else Sx.Form
        }
    }

    // saldo e cotação
    var sol by remember { mutableStateOf<Long?>(null) }
    // 1.85.0: contas de cada moeda (USDC e USDT)
    var tokens by remember { mutableStateOf<Map<SendAsset, List<TokenAccount>>>(emptyMap()) }
    var prices by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    LaunchedEffect(visible, tick) {
        if (!visible) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching { WalletClient.lamports(address) }.onSuccess { sol = it }
            tokens = SendAsset.values().filter { it.token }.associateWith { a -> runCatching { WalletClient.tokenAccounts(address, a) }.getOrDefault(emptyList()) }
            prices = runCatching { WalletClient.pricesBrl() }.getOrNull()
        }
    }
    fun brlOf(a: SendAsset, units: Long): Double? = prices?.let { (s, u) -> if (a == SendAsset.SOL) units / 1e9 * s else units / 1e6 * u }

    when (val s = step) {
        Sx.Limits -> LimitsForm(limits, onCancel = if (limits != null) ({ step = Sx.Form }) else null) { l ->
            val a = ctx.walletActivity()
            if (a == null) note = "Não consegui pedir a digital agora."
            else AppLock.promptBiometric(
                a, "Mudar limites de envio",
                onOk = { runCatching { WalletSendStore.setLimits(l) }.onSuccess { note = null; tick++; step = Sx.Form }.onFailure { note = "Não guardei: ${it.message}" } },
                onFail = { why -> if (why != AppLock.CANCELED) note = "Não guardei: $why" },
            )
        }

        Sx.Form -> {
            val lim = limits ?: return
            val spent = remember(tick) { WalletSend.spentToday(WalletSendStore.log(), System.currentTimeMillis()) }
            // moeda
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SendAsset.values().forEach { a ->
                    val on = a == asset
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp)
                            .then(if (on) Modifier.depthRow(segShape, open = true) else Modifier.depthKey(segShape))
                            .pressable(label = "Enviar ${a.label}") { asset = a; amount = "" }
                            .semantics { selected = on },
                        contentAlignment = Alignment.Center,
                    ) { Text(a.label, style = T.bodyStrong, color = if (on) Depth.text else Depth.muted) }
                }
            }
            SxCard {
                Text("Para", style = T.label, color = p.muted)
                SxField(to, "Endereço Solana de quem recebe", mono = true) { v -> to = v.trim() }
                if (scanning) QrScanner(
                    onRead = { text ->
                        scanning = false
                        val (q, why) = QrPay.parse(text)
                        if (q == null) { qrBad = true; qrNote = why } else {
                            to = q.to
                            q.asset?.let { asset = it }
                            amount = q.amount ?: if (q.asset != null) "" else amount
                            qrBad = false; qrNote = QrPay.summary(q)
                        }
                    },
                    onClose = { scanning = false },
                ) else GhostButton("Ler QR", Modifier.fillMaxWidth()) { qrNote = null; scanning = true }
                // qualquer QR: se for da rede Solana, preenche; se for outro pagamento (Pix, Ethereum, Bitcoin), só explica
                qrNote?.let { Text(it, style = T.small, color = if (qrBad) p.warn else p.muted) }
                if (to.isNotEmpty() && !WalletLogic.validAddress(to)) Text("Isso não é um endereço Solana.", style = T.small, color = p.bad)
                if (to == address) Text("Esse é o endereço da própria carteira.", style = T.small, color = p.bad)
                Text("Valor", style = T.label, color = p.muted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { SxField(amount, "0,00 ${asset.label}", number = true) { v -> amount = v } }
                    if (asset == SendAsset.SOL && (sol ?: 0L) > 0) GhostButton("Máx") { amount = WalletSend.amount(SendAsset.SOL, WalletSend.maxSol(sol ?: 0L)).toPlainString().replace('.', ',') }
                }
                val (units, why) = WalletSend.parseAmount(asset, amount)
                why?.let { Text(it, style = T.small, color = p.bad) }
                units?.let { u -> brlOf(asset, u)?.let { Text("≈ ${WalletLogic.brl(it)}", style = T.small, color = p.muted) } }
                Text(
                    // 2.1.0: com os valores escondidos, o disponível também se esconde
                    if (WalletBus.hideValues.collectAsState().value) "Disponível: ••••• (toque no olho para ver)" else "Disponível: " + when (asset) {
                        SendAsset.SOL -> sol?.let { "${SendAsset.SOL.fmt(WalletSend.maxSol(it))} (fica 0,00089 SOL para a carteira continuar na rede)" } ?: "lendo…"
                        SendAsset.USDC, SendAsset.USDT -> tokens[asset]?.let { l -> asset.fmt(l.sumOf { it.units }) } ?: "lendo…"
                    },
                    style = T.small, color = p.muted,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Limites: ${WalletLogic.brl(lim.perSendBrl)} por envio · ${WalletLogic.brl(lim.perDayBrl)} por dia · hoje ${WalletLogic.brl(spent)}", style = T.small, color = p.muted, modifier = Modifier.weight(1f))
                GhostButton("Mudar") { step = Sx.Limits }
            }
            val (units, _) = WalletSend.parseAmount(asset, amount)
            PrimaryButton(if (busy) "Conferindo na rede…" else "Revisar envio", Modifier.fillMaxWidth(), enabled = !busy && units != null && WalletLogic.validAddress(to) && to != address) {
                val u = units ?: return@PrimaryButton
                val dest = to
                val a = asset
                busy = true; note = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            val info = WalletClient.accountInfo(dest)
                            val bal = WalletClient.lamports(address)
                            val accs = WalletClient.tokenAccounts(address, a)
                            val ataExists = a.mint?.let { m -> if (info.onCurve) WalletClient.accountInfo(WalletKeys.base58(WalletTx.ata(WalletTx.key(dest), WalletTx.key(m)))).exists else true } ?: true
                            val px = WalletClient.pricesBrl()
                            prices = px
                            val brl = px?.let { (s, uu) -> if (a == SendAsset.SOL) u / 1e9 * s else u / 1e6 * uu }
                            val spentNow = WalletSend.spentToday(WalletSendStore.log(), System.currentTimeMillis())
                            WalletSend.overLimit(brl, WalletSendStore.limits(), spentNow)?.let { error(it) }
                            val (plan, why) = WalletSend.plan(a, address, dest, u, bal, accs, info, ataExists, brl, WalletSendStore.known(), poison = WalletSendStore.poison(), compare = WalletSendStore.compareSet())
                            plan?.let { it to spentNow } ?: error(why ?: "não deu para montar o envio")
                        }
                    }
                    busy = false
                    r.onSuccess { (plan, spentNow) -> step = Sx.Review(plan, spentNow) }.onFailure { note = it.message?.removePrefix("Internet do Hélio: ") }
                }
            }
        }

        is Sx.Review -> {
            val pl = s.plan
            var start by remember(s) { mutableStateOf("") }
            var end by remember(s) { mutableStateOf("") }
            SxCard {
                Text("Revise o envio", style = T.title, color = p.text)
                Line("Rede", "Solana")
                Line("Para", WalletKeys.groups(pl.to), mono = true)
                Line("Valor", pl.asset.fmt(pl.units), strong = true)
                pl.brl?.let { Line("Em reais", "≈ ${WalletLogic.brl(it)}") }
                Line("Taxa da rede", SendAsset.SOL.fmt(pl.feeLamports))
                if (pl.createsAta) Line("Conta ${pl.asset.label} do destino", "${SendAsset.SOL.fmt(WalletTx.TOKEN_ACCOUNT_RENT)} (ele ainda não tinha; fica com ele)")
                Line("Sai da sua carteira", if (pl.asset == SendAsset.SOL) SendAsset.SOL.fmt(pl.solOutLamports) else "${pl.asset.fmt(pl.units)} + ${SendAsset.SOL.fmt(pl.solOutLamports)}")
                Text("Cripto enviada não volta: confira o endereço com quem vai receber.", style = T.small, color = p.warn)
            }
            // 1.16.0: envio que liga a sua carteira ao Estoque (ou a um endereço de uso único) em público
            val linkWhy = remember(pl.to) {
                runCatching {
                    com.coffeelabs.monitor.data.WalletAccounts.linkWarning(
                        com.coffeelabs.monitor.data.WalletRole.TRANSACIONAL,
                        com.coffeelabs.monitor.data.WalletAccounts.roleOf(pl.to, null, com.coffeelabs.monitor.store.SubWalletStore.estoque()?.address, com.coffeelabs.monitor.store.ReceiveSlotStore.slots()),
                    )
                }.getOrNull()
            }
            linkWhy?.let { why ->
                SxCard {
                    Text("Atenção: isto liga as suas carteiras", style = T.bodyStrong, color = p.warn)
                    Text(why, style = T.small, color = p.muted)
                }
            }
            pl.partlyLike?.let {
                SxCard {
                    Text("Atenção: parecido com ${WalletLogic.short(it)}", style = T.bodyStrong, color = p.warn)
                    Text("Começa ou termina igual a um endereço que você já usou, mas é outro. Confira o meio do endereço.", style = T.small, color = p.muted)
                }
            }
            if (pl.newAddress) SxCard {
                Text("Endereço novo: confira com quem recebe", style = T.bodyStrong, color = p.text)
                Text("Digite as ${WalletSend.CHECK} primeiras e as ${WalletSend.CHECK} últimas letras, olhando o endereço que a pessoa te passou (maiúsculas importam).", style = T.small, color = p.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { SxField(start, "4 primeiras", mono = true) { v -> start = v.take(WalletSend.CHECK) } }
                    Box(Modifier.weight(1f)) { SxField(end, "4 últimas", mono = true) { v -> end = v.take(WalletSend.CHECK) } }
                }
                if (start.length == WalletSend.CHECK && end.length == WalletSend.CHECK && !WalletSend.codeOk(pl.to, start, end))
                    Text("Não bate com o endereço do resumo. Não envie: confira com a pessoa.", style = T.small, color = p.bad)
            }
            val ok = !pl.newAddress || WalletSend.codeOk(pl.to, start, end)
            PrimaryButton("Assinar com a digital", Modifier.fillMaxWidth(), enabled = ok && !busy) {
                val a = ctx.walletActivity()
                val c = runCatching { SeedVault.cipherToOpen() }
                if (a == null) { note = "Não consegui pedir a digital agora."; return@PrimaryButton }
                c.onFailure { note = it.message }.onSuccess { cipher ->
                    AppLock.promptBiometricCipher(
                        a, "Assinar o envio", "${pl.asset.fmt(pl.units)} para ${WalletLogic.short(pl.to)}", cipher,
                        onOk = { authed ->
                            val ent = runCatching { SeedVault.open(authed) }.getOrElse { note = "Não abri a carteira: ${it.message}"; return@promptBiometricCipher }
                            busy = true; note = null
                            step = Sx.Sending(pl, "Assinando no celular…")
                            scope.launch {
                                // assinar e mandar não para no meio, nem se você sair da tela
                                val sent = withContext(NonCancellable + Dispatchers.IO) { runCatching { signAndSend(pl, ent, address) } }
                                ent.fill(0)
                                sent.onFailure { busy = false; note = it.message?.removePrefix("Internet do Hélio: "); step = Sx.Review(pl, s.spent) }
                                sent.onSuccess { sig ->
                                    step = Sx.Sending(pl, "Enviado. Esperando a rede confirmar…")
                                    var state = WalletSend.TxState.PENDING
                                    for (i in 0 until 8) {
                                        delay(4_000)
                                        state = withContext(Dispatchers.IO) { runCatching { WalletClient.status(sig) }.getOrDefault(WalletSend.TxState.PENDING) }
                                        if (state != WalletSend.TxState.PENDING) break
                                    }
                                    busy = false
                                    if (state == WalletSend.TxState.FAILED) { note = "A rede recusou a transação depois de recebida. Nada saiu além da taxa."; step = Sx.Review(pl, s.spent) }
                                    else { step = Sx.Done(pl, sig, state == WalletSend.TxState.CONFIRMED); tick++; onChanged() }
                                }
                            }
                        },
                        onFail = { why -> if (why != AppLock.CANCELED) note = "Não assinei: $why" },
                    )
                }
            }
            GhostButton("Voltar e corrigir", Modifier.fillMaxWidth()) { step = Sx.Form; note = null }
        }

        is Sx.Sending -> SxCard {
            Text(s.stage, style = T.bodyStrong, color = p.text)
            Text("${s.plan.asset.fmt(s.plan.units)} para ${WalletLogic.short(s.plan.to)}", style = T.small, color = p.muted)
        }

        is Sx.Done -> {
            SxCard {
                Text(if (s.confirmed) "Enviado e confirmado ✓" else "Enviado ✓ (a rede ainda está confirmando)", style = T.title, color = p.good)
                Line("Valor", s.plan.asset.fmt(s.plan.units), strong = true)
                Line("Para", WalletKeys.groups(s.plan.to), mono = true)
                Line("Id do envio", s.sig.take(8) + "…" + s.sig.takeLast(8), mono = true)
            }
            GhostButton("Ver no explorador (Solscan)", Modifier.fillMaxWidth()) {
                ctx.startActivity(com.coffeelabs.monitor.guard.LinkOut.out(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://solscan.io/tx/${s.sig}"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PrimaryButton("Novo envio", Modifier.fillMaxWidth()) { to = ""; amount = ""; step = Sx.Form }
        }
    }
    note?.let { Text(it, style = T.small, color = p.warn) }
}

/** Monta, assina e manda. A chave privada existe só aqui dentro e é apagada no fim. Devolve o id do envio. */
private fun signAndSend(pl: SendPlan, entropy: ByteArray, address: String): String {
    val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
    val priv = WalletKeys.derive(seed)
    seed.fill(0)
    try {
        val from = WalletKeys.publicKey(priv)
        check(WalletKeys.base58(from) == address) { "a frase do chip não bate com o endereço da carteira" }
        val dest = WalletTx.key(pl.to)
        val ixs = when (pl.asset) {
            SendAsset.SOL -> listOf(WalletTx.transferSol(from, dest, pl.units))
            SendAsset.USDC, SendAsset.USDT -> {
                val mint = WalletTx.key(pl.asset.mint ?: error("moeda sem endereço"))
                val dstAta = WalletTx.ata(dest, mint)
                listOfNotNull(
                    if (pl.createsAta) WalletTx.createAtaIdempotent(from, dstAta, dest, mint) else null,
                    WalletTx.transferChecked(WalletTx.key(pl.source ?: error("sem conta da moeda")), mint, dstAta, from, pl.units, WalletTx.USDC_DECIMALS),
                )
            }
        }
        val msg = WalletTx.message(from, ixs, WalletTx.key(WalletClient.blockhash()))
        val (tx, sig) = WalletTx.signed(msg, priv)
        val sent = WalletClient.send(tx)
        // conta para o limite do dia e vira endereço conhecido assim que a rede aceitou
        WalletSendStore.record(SentRecord(System.currentTimeMillis(), pl.to, pl.brl ?: 0.0))
        return sent.ifBlank { sig }
    } finally {
        priv.fill(0)
    }
}

@Composable
private fun LimitsForm(current: SendLimits?, onCancel: (() -> Unit)?, onSave: (SendLimits) -> Unit) {
    val p = LocalPalette.current
    var per by remember { mutableStateOf(current?.perSendBrl?.let { "%.2f".format(it).replace('.', ',') } ?: "") }
    var day by remember { mutableStateOf(current?.perDayBrl?.let { "%.2f".format(it).replace('.', ',') } ?: "") }
    val why = WalletSend.limitsProblem(WalletSend.parseBrl(per), WalletSend.parseBrl(day))
    SxCard {
        Text("Seus limites de envio", style = T.title, color = p.text)
        Text("Você decide. Acima disso o Hélio não assina, nem com a digital. Mudar pede a digital.", style = T.small, color = p.muted)
        Text("Por envio (R$)", style = T.label, color = p.muted)
        SxField(per, "ex.: 200,00", number = true) { per = it }
        Text("Por dia (R$)", style = T.label, color = p.muted)
        SxField(day, "ex.: 500,00", number = true) { day = it }
        if (per.isNotEmpty() && day.isNotEmpty()) why?.let { Text(it, style = T.small, color = p.bad) }
    }
    PrimaryButton("Guardar com a digital", Modifier.fillMaxWidth(), enabled = why == null) {
        onSave(SendLimits(WalletSend.parseBrl(per)!!, WalletSend.parseBrl(day)!!))
    }
    onCancel?.let { GhostButton("Cancelar", Modifier.fillMaxWidth(), onClick = it) }
}

@Composable
private fun Line(label: String, value: String, mono: Boolean = false, strong: Boolean = false) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = T.small, color = p.muted, modifier = Modifier.weight(0.38f))
        Text(
            value,
            style = (if (strong) T.bodyStrong else T.body).let { if (mono) it.copy(fontFamily = FontFamily.Monospace) else it },
            color = if (strong) p.good else p.text,
            modifier = Modifier.weight(0.62f),
        )
    }
}

@Composable
private fun SxCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().glass(p, sxShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun SxField(value: String, hint: String, mono: Boolean = false, number: Boolean = false, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = (if (mono) T.body.copy(fontFamily = FontFamily.Monospace) else T.body).copy(color = p.text),
        cursorBrush = SolidColor(SxGold),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Ascii,
            imeAction = ImeAction.Done, autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).glass(p, RoundedCornerShape(14.dp), elevation = 2.dp).padding(horizontal = 12.dp, vertical = 12.dp),
        decorationBox = { inner -> if (value.isEmpty()) Text(hint, style = T.body, color = p.muted); inner() },
    )
}
