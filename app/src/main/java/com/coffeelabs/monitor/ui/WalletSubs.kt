package com.coffeelabs.monitor.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.assistant.SendDraft
import com.coffeelabs.monitor.assistant.WalletBus
import com.coffeelabs.monitor.assistant.WalletTab
import com.coffeelabs.monitor.data.ReceiveSlot
import com.coffeelabs.monitor.data.SendAsset
import com.coffeelabs.monitor.data.SlotState
import com.coffeelabs.monitor.data.SubMode
import com.coffeelabs.monitor.data.SubWallet
import com.coffeelabs.monitor.data.SubWallets
import com.coffeelabs.monitor.data.WalletAccounts
import com.coffeelabs.monitor.data.WalletKeys
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletRole
import com.coffeelabs.monitor.data.WalletTx
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.BotStrategyStore
import com.coffeelabs.monitor.store.ReceiveAuto
import com.coffeelabs.monitor.store.ReceiveSlotStore
import com.coffeelabs.monitor.store.SeedVault
import com.coffeelabs.monitor.store.SubWalletStore
import com.coffeelabs.monitor.store.WalletBotStore
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun num(v: Double): String = if (v == Math.floor(v)) "%.0f".format(v) else "%.2f".format(v).trimEnd('0').trimEnd(',', '.').replace('.', ',')
private fun parseNum(s: String): Double? = s.trim().replace(" ", "").replace(",", ".").toDoubleOrNull()

/**
 * Abre a frase com a digital e entrega a entropia (quem recebe apaga). Mesmo caminho da rede Ethereum e do Enviar.
 */
private fun withSeed(ctx: android.content.Context, title: String, subtitle: String, onFail: (String) -> Unit, use: (ByteArray) -> Unit) {
    val a = ctx.walletActivity() ?: return onFail("Não consegui pedir a digital agora.")
    val c = runCatching { SeedVault.cipherToOpen() }.getOrElse { return onFail(it.message ?: "A Wallet está trancada.") }
    AppLock.promptBiometricCipher(
        a, title, subtitle, c,
        onOk = { authed ->
            val ent = runCatching { SeedVault.open(authed) }.getOrElse { onFail("Não abri a carteira: ${it.message}"); return@promptBiometricCipher }
            runCatching { SeedVault.words(ctx) }
            use(ent)
        },
        onFail = { why -> if (why != AppLock.CANCELED) onFail(why) },
    )
}

/** Saldo de uma subcarteira: lamports e USDC (a maior conta USDC dela). */
private data class SubBal(val lamports: Long, val usdc: Long, val usdcAcc: String?)

private fun readBal(address: String): SubBal {
    val lam = WalletClient.lamports(address)
    val accs = WalletClient.usdcAccounts(address)
    val top = accs.maxByOrNull { it.units }
    return SubBal(lam, top?.units ?: 0L, top?.address)
}

/** Recolher tudo para a carteira principal (assinado pela chave da subcarteira, tirada da frase). Devolve o id. */
private fun sweepNow(w: SubWallet, entropy: ByteArray): String {
    val main = SeedVault.address() ?: error("sem carteira principal")
    val bal = readBal(w.address)
    val mainAta = WalletKeys.base58(WalletTx.ata(WalletTx.key(main)))
    val ataExists = runCatching { WalletClient.accountInfo(mainAta).exists }.getOrDefault(false)
    val (plan, why) = SubWallets.sweep(bal.lamports, bal.usdc, ataExists)
    plan ?: error(why ?: "nada para recolher")
    val ixs = SubWallets.sweepInstructions(plan, w.address, main, bal.usdcAcc)
    val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
    val priv = try { SubWallets.key(seed, w.index) } finally { seed.fill(0) }
    try {
        check(WalletKeys.base58(WalletKeys.publicKey(priv)) == w.address) { "a frase não bate com a subcarteira" }
        val msg = WalletTx.message(WalletTx.key(w.address), ixs, WalletTx.key(WalletClient.blockhash()))
        val (tx, sig) = WalletTx.signed(msg, priv)
        return WalletClient.send(tx).ifBlank { sig }.also { WalletClient.forgetBalances(w.address, main) }
    } finally { priv.fill(0) }
}

/**
 * Levar com a digital (1.17.0: para a sua carteira), quando o repasse automático não pode: chave apagada pela trava ou
 * pelo modo seguro, ou endereço antigo sem SOL. Chaves tiradas da frase na hora; se o endereço não tem SOL, a sua
 * carteira paga a taxa (duas assinaturas). Devolve o id.
 */
private fun sweepSlotNow(slot: ReceiveSlot, entropy: ByteArray): String {
    val main = SeedVault.address() ?: error("sem carteira principal")
    val bal = readBal(slot.address)
    val mLam = runCatching { WalletClient.lamports(main) }.getOrDefault(0L)
    val mAta = WalletKeys.base58(WalletTx.ata(WalletTx.key(main)))
    val mAtaExists = runCatching { WalletClient.accountInfo(mAta).exists }.getOrDefault(false)
    val (plan, why) = WalletAccounts.sweepPlan(bal.lamports, bal.usdc, bal.usdcAcc != null, mLam, mAtaExists)
    plan ?: error(why ?: "nada para levar")
    val ixs = WalletAccounts.sweepInstructions(plan, slot.address, main, bal.usdcAcc)
    val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
    val keys = mutableListOf<ByteArray>()
    try {
        keys += WalletKeys.derive(seed, WalletAccounts.path(WalletRole.RECEBIMENTO, slot.index))
        if (plan.feePayerIsDest) keys += WalletKeys.derive(seed)
    } finally { seed.fill(0) }
    try {
        check(WalletKeys.base58(WalletKeys.publicKey(keys[0])) == slot.address) { "a frase não bate com o endereço de uso único" }
        if (plan.feePayerIsDest) check(WalletKeys.base58(WalletKeys.publicKey(keys[1])) == main) { "a frase não bate com a sua carteira" }
        val payer = if (plan.feePayerIsDest) main else slot.address
        val msg = WalletTx.message(WalletTx.key(payer), ixs, WalletTx.key(WalletClient.blockhash()))
        val (tx, sig) = WalletTx.signedAll(msg, keys)
        return WalletClient.send(tx).ifBlank { sig }.also { WalletClient.forgetBalances(slot.address, main) }
    } finally { keys.forEach { it.fill(0) } }
}

/**
 * Gerar um endereço de uso único com repasse automático (1.17.0), com a frase aberta pela digital: guarda a chave só
 * dele (sem digital) e a sua carteira põe 0,003 SOL nele para a taxa. Se o SOL não sair, o endereço é excluído e a
 * chave apagada (nada fica pela metade). Devolve o endereço pronto. Fora da thread principal.
 */
private fun prepareSlot(label: String, entropy: ByteArray): ReceiveSlot {
    val main = SeedVault.address() ?: error("sem carteira principal")
    val need = WalletAccounts.PREFUND_LAMPORTS + WalletTx.FEE_LAMPORTS + WalletTx.RENT_MIN_LAMPORTS
    if (WalletClient.lamports(main) < need) error("a sua carteira precisa de pelo menos ${WalletLogic.sol(need / 1e9)} para pôr a taxa no endereço")
    if (WalletAccounts.free(ReceiveSlotStore.slots()) == 0) ReceiveSlotStore.addBatch(entropy)
    val slot = ReceiveSlotStore.give(label) ?: error("acabaram os endereços de uso único")
    val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
    val sk: ByteArray; val mk: ByteArray
    try { sk = WalletKeys.derive(seed, WalletAccounts.path(WalletRole.RECEBIMENTO, slot.index)); mk = WalletKeys.derive(seed) } finally { seed.fill(0) }
    try {
        check(WalletKeys.base58(WalletKeys.publicKey(mk)) == main) { "a frase não bate com a sua carteira" }
        ReceiveSlotStore.storeKey(slot, sk)
        try {
            val ix = WalletTx.transferSol(WalletTx.key(main), WalletTx.key(slot.address), WalletAccounts.PREFUND_LAMPORTS)
            val (tx, sig) = WalletTx.signed(WalletTx.message(WalletTx.key(main), listOf(ix), WalletTx.key(WalletClient.blockhash())), mk)
            WalletClient.send(tx).ifBlank { sig }
        } catch (e: Exception) {
            ReceiveSlotStore.dropKey(slot.index); ReceiveSlotStore.cancel(slot.index)
            throw e
        }
        ReceiveSlotStore.setFunded(slot.index, WalletAccounts.PREFUND_LAMPORTS)
        WalletClient.forgetBalances(main)
        return slot.copy(funded = WalletAccounts.PREFUND_LAMPORTS)
    } finally { sk.fill(0); mk.fill(0) }
}
private fun copyAddr(ctx: android.content.Context, text: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("Endereço Solana", text)
    if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) }
    cm.setPrimaryClip(clip)
}

private fun slotState(s: ReceiveSlot): String = when (s.state) {
    SlotState.FREE -> "livre"
    SlotState.WAITING -> "esperando o pagamento"
    SlotState.RECEIVED -> if (ReceiveSlotStore.hasKey(s.index)) "chegou: repassando para a sua carteira" else "chegou: leve com a digital"
    SlotState.SWEPT -> "já na sua carteira"
    SlotState.CANCELED -> "excluído"
}

/** O QR e o endereço de um recebimento de uso único, com Copiar e Compartilhar (na hora de gerar e depois, tocando na linha). */
@Composable
private fun SlotQr(c: ReceiveSlot, onNote: (String) -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Para: ${c.label.ifBlank { "sem nome" }}", style = T.bodyStrong, color = p.text)
        QrCode(c.address, Modifier.width(200.dp))
        Text(WalletKeys.groups(c.address), style = T.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = p.text)
        Text("Use só para este pagamento. Só pela rede Solana, e só SOL ou USDC (USDT neste endereço não é repassado sozinho).", style = T.small, color = p.warn)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Copiar", Modifier.weight(1f)) { copyAddr(ctx, c.address); onNote("Copiado. Quem colar confere o começo (${c.address.take(4)}) e o fim (${c.address.takeLast(4)}).") }
            GhostButton("Compartilhar", Modifier.weight(1f)) {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, c.address), "Endereço Solana").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

/**
 * Receber por endereço de uso único (1.16.0; 1.17.0: o que chega vai sozinho para a sua carteira), dentro da aba
 * Receber. Gerar pede a digital (a sua carteira põe 0,003 SOL nele para a taxa do repasse). O repasse sai sozinho:
 * em até 1 minuto com a Wallet aberta, ou na vigia de fundo.
 */
@Composable
internal fun OneUseReceive() {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val slots = remember(tick) { ReceiveSlotStore.slots() }
    // a lista mostra os entregues menos os excluídos; a vigia da tela olha também os excluídos (pagamento atrasado)
    val given = WalletAccounts.shown(slots)
    val watch = WalletAccounts.watchOrder(slots).take(20)
    var open by remember { mutableStateOf<Int?>(null) }
    var askCancel by remember { mutableStateOf<Int?>(null) }
    var label by remember { mutableStateOf("") }
    var current by remember { mutableStateOf<ReceiveSlot?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<Int?>(null) }
    var making by remember { mutableStateOf(false) }
    var bals by remember { mutableStateOf<Map<Int, SubBal>>(emptyMap()) }
    val solOn = remember(tick) { runCatching { !NetGate.offline() && NetGate.enabled(NetGate.Conn.SOLANA) }.getOrDefault(false) }

    LaunchedEffect(tick, solOn, watch.size) {
        if (!solOn || watch.isEmpty()) return@LaunchedEffect
        while (true) {
            var changed = false
            val m = withContext(Dispatchers.IO) { runCatching { WalletClient.balances(watch.map { it.address }) }.getOrDefault(emptyMap()) }
            for (s in watch) m[s.address]?.let { bb ->
                val b = SubBal(bb.lamports, bb.usdcUnits, null)
                bals = bals + (s.index to b)
                val (n, _) = ReceiveSlotStore.onBalance(s.index, b.lamports, b.usdc)
                if (n != null && n.state != s.state) changed = true
            }
            // o que chegou vai sozinho para a sua carteira
            // (1.17.1: no máximo uma tentativa a cada 5 min por endereço, para um erro não virar laço na rede)
            if (ReceiveAuto.due()) {
                val n = withContext(Dispatchers.IO) { runCatching { ReceiveAuto.runAll(null) }.getOrDefault(0) }
                if (n > 0) changed = true
            }
            if (changed) { tick++; return@LaunchedEffect }
            delay(60_000)
        }
    }

    BxCard {
        Text("Receber por endereço de uso único", style = T.title, color = p.text)
        Text(
            "Um endereço novo para cada pagador, usado uma vez. O que chegar vai sozinho para a sua carteira, sem você fazer nada. " +
                "Ao gerar, a sua carteira põe 0,003 SOL nele para a taxa do repasse (volta junto). A rede é pública: quem pagou consegue ver que o endereço é ligado à sua carteira.",
            style = T.small, color = p.muted,
        )
        BxField(label, "De quem é o pagamento (só fica no celular)") { label = it }
        PrimaryButton(if (making) "Preparando o endereço…" else "Gerar endereço de uso único", Modifier.fillMaxWidth()) {
            if (making) return@PrimaryButton
            if (!solOn) { note = "Ligue o conector Rede Solana na aba Conectores: a sua carteira precisa pôr a taxa no endereço."; return@PrimaryButton }
            val all = ReceiveSlotStore.slots()
            if (WalletAccounts.free(all) == 0 && WalletAccounts.nextIndex(all) >= WalletAccounts.MAX) { note = "Chegou no máximo de ${WalletAccounts.MAX} endereços de uso único."; return@PrimaryButton }
            withSeed(ctx, "Endereço de uso único", "A sua carteira põe 0,003 SOL nele para a taxa do repasse automático.", { note = it }) { ent ->
                val copy = ent.copyOf(); ent.fill(0)
                val who = label.ifBlank { "sem nome" }
                making = true; note = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { prepareSlot(who, copy) } }
                    copy.fill(0); making = false
                    r.onSuccess { current = it; label = ""; tick++ }.onFailure { note = "Não gerei: ${it.message}"; tick++ }
                }
            }
        }
        current?.let { c -> SlotQr(c) { note = it } }
        if (given.isNotEmpty()) Text("Entregues", style = T.label, color = p.muted)
        given.take(10).forEach { s ->
            val b = bals[s.index]
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).pressable(label = "Endereço de uso único ${s.label}") {
                    open = if (open == s.index) null else s.index; askCancel = null; note = null
                    if (current?.index == s.index) current = null
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.label.ifBlank { "sem nome" }, style = T.bodyStrong, color = p.text)
                    Text("${s.address.take(4)}…${s.address.takeLast(4)} · ${slotState(s)}", style = T.small, color = if (s.state == SlotState.RECEIVED) p.warn else p.muted)
                }
                Text(
                    b?.let {
                        val paidSol = (it.lamports - s.funded).coerceAtLeast(0L)
                        listOfNotNull(it.usdc.takeIf { u -> u > 0 }?.let { u -> WalletLogic.usdc(u / 1e6) }, paidSol.takeIf { l -> l > 0 }?.let { l -> WalletLogic.sol(l / 1e9) }).joinToString(" + ").ifEmpty { "—" }
                    } ?: "",
                    style = T.small, color = p.muted,
                )
            }
            if (open == s.index) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.state == SlotState.WAITING) SlotQr(s) { note = it }
                else Text("Este endereço já recebeu. Não entregue de novo: para outro pagamento, gere um endereço novo.", style = T.small, color = p.muted)
                if (s.state == SlotState.WAITING) {
                    if (askCancel == s.index) {
                        Text("Excluir devolve o SOL da taxa para a sua carteira e o endereço nunca mais é entregue. Se a pessoa pagar mesmo assim, o Hélio avisa e ele volta para a lista.", style = T.small, color = p.muted)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostButton("Não", Modifier.weight(1f)) { askCancel = null }
                            GhostButton(if (busy == s.index) "Conferindo…" else "Excluir", Modifier.weight(1.4f), color = p.warn) {
                                if (busy != null) return@GhostButton
                                busy = s.index
                                scope.launch {
                                    // confere na rede agora: só sai da lista se ninguém pagou
                                    val r = if (solOn) withContext(Dispatchers.IO) { runCatching { readBal(s.address) }.getOrNull() } else null
                                    val why = WalletAccounts.cancelProblem(s, r?.lamports, r?.usdc)
                                    if (why != null) { busy = null; note = why; askCancel = null; return@launch }
                                    // devolve os 0,003 SOL com a chave guardada; sem ela, pede a digital
                                    val back = if ((r?.lamports ?: 0L) > 0) withContext(Dispatchers.IO) { runCatching { ReceiveAuto.refund(s) } } else Result.success(true)
                                    busy = null
                                    val done: () -> Unit = {
                                        ReceiveSlotStore.cancel(s.index); ReceiveSlotStore.dropKey(s.index)
                                        if (current?.index == s.index) current = null
                                        open = null; askCancel = null; note = "Endereço de \"${s.label.ifBlank { "sem nome" }}\" excluído."; tick++
                                    }
                                    back.onSuccess { ok ->
                                        if (ok) done()
                                        else withSeed(ctx, "Excluir e devolver a taxa", "O SOL da taxa volta para a sua carteira.", { note = it }) { ent ->
                                            val copy = ent.copyOf(); ent.fill(0)
                                            scope.launch {
                                                val rr = withContext(Dispatchers.IO) { runCatching { sweepSlotNow(s, copy) } }
                                                copy.fill(0)
                                                rr.onSuccess { done() }.onFailure { note = "Não exclui: ${it.message}" }
                                            }
                                        }
                                    }.onFailure { note = "Não exclui: ${it.message}"; askCancel = null }
                                }
                            }
                        }
                    } else GhostButton("Excluir (ninguém pagou)", Modifier.fillMaxWidth()) { askCancel = s.index }
                }
            }
            // sem a chave guardada (trava, modo seguro ou endereço antigo): levar para a sua carteira com a digital
            if (s.state == SlotState.RECEIVED && !ReceiveSlotStore.hasKey(s.index)) BxAction(if (busy == s.index) "Levando…" else "Levar para a sua carteira", Modifier.fillMaxWidth()) {
                if (busy != null) return@BxAction
                withSeed(ctx, "Levar para a sua carteira", "Vai do endereço de uso único para a sua carteira.", { note = it }) { ent ->
                    val copy = ent.copyOf(); ent.fill(0)
                    busy = s.index
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { sweepSlotNow(s, copy) } }
                        copy.fill(0); busy = null
                        r.onSuccess { id ->
                            ReceiveSlotStore.onBalance(s.index, 0, 0)
                            note = "Pedido enviado (id ${id.take(6)}…). Em alguns segundos aparece na sua carteira."; tick++
                        }.onFailure { note = "Não levei: ${it.message}" }
                    }
                }
            }
        }
        if (!solOn && given.isNotEmpty()) Text("Ligue o conector Rede Solana na aba Conectores para ver o que chegou.", style = T.small, color = p.muted)
        note?.let { Text(it, style = T.small, color = p.warn) }
    }
}
/**
 * Subcarteiras da Wallet (1.16.0): separar o saldo como você quiser e dar a cada bot aprovado o dinheiro dele.
 * Fica no Saldo e no "Bots aprovados" ([botsOnly]: só as que têm bot e o botão de criar uma para um bot).
 * Criar, mandar saldo, recolher, ligar o bot sozinho e mudar limites pedem a digital. Pausar não pede.
 */
@Composable
internal fun SubWalletsSection(visible: Boolean, hide: Boolean, reload: Int, botsOnly: Boolean = false, onChanged: () -> Unit = {}) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    // o Estoque (índice −1) vem primeiro
    val subs = remember(tick, reload) { SubWalletStore.list().sortedBy { it.index } }
    val shown = if (botsOnly) subs.filter { it.hasBot } else subs
    var bals by remember { mutableStateOf<Map<String, SubBal>>(emptyMap()) }
    var open by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Estoque: endereço escondido até tocar; "send"/"sweep" esperando o "seguir mesmo assim"
    var reveal by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val solOn = remember(tick) { runCatching { !NetGate.offline() && NetGate.enabled(NetGate.Conn.SOLANA) }.getOrDefault(false) }

    if (SeedVault.address() == null) return

    LaunchedEffect(visible, tick, reload, solOn, subs.size) {
        if (!visible || !solOn || subs.isEmpty()) return@LaunchedEffect
        while (true) {
            // 1.17.0: uma chamada para todas (antes eram duas por subcarteira, e o limite da Rede Solana acabava)
            withContext(Dispatchers.IO) { runCatching { WalletClient.balances(subs.map { it.address }) } }.onSuccess { m ->
                bals = bals + subs.mapNotNull { w -> m[w.address]?.let { w.id to SubBal(it.lamports, it.usdcUnits, null) } }
            }
            delay(60_000)
        }
    }

    Text(if (botsOnly) "Subcarteiras dos bots" else "Subcarteiras", style = T.label, color = p.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
    BxCard {
        if (shown.isEmpty() && !creating) Text(
            if (botsOnly) "Dê a um bot aprovado uma subcarteira com o saldo que ele pode usar. Lá ele opera como foi treinado, dentro dos seus limites."
            else "Separe o seu saldo em subcarteiras (ex.: 100 USDC para cada bot). Todas saem da mesma frase: o backup continua um só.",
            style = T.small, color = p.muted,
        )
        shown.forEach { w ->
            val b = bals[w.id]
            val bot = w.botId?.let { BotStrategyStore.get(it) }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(label = "Subcarteira ${w.name}") { open = if (open == w.id) null else w.id; note = null; confirm = null; reveal = null },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(w.name, style = T.bodyStrong, color = p.text)
                    Text(
                        when {
                            w.estoque -> "Secreto · guarda os seus ativos"
                            w.botId == null && w.fighter != null -> "Bot no treino · ${if (w.mode == SubMode.SOZINHO) "opera sozinho quando você o promover" else "pausado"}"
                            w.botId == null -> "Guardar · só sai com a digital"
                            w.mode == SubMode.SOZINHO -> "${bot?.let(BotStrategyStore::name) ?: "Bot"} · opera sozinho"
                            else -> "${bot?.let(BotStrategyStore::name) ?: "Bot"} · pausado${w.pausedWhy?.let { " ($it)" } ?: ""}"
                        },
                        style = T.small, color = if (w.hasBot && w.mode != SubMode.SOZINHO) p.warn else p.muted, maxLines = 2,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(if (hide) "•••" else b?.let { WalletLogic.usdc(it.usdc / 1e6) } ?: if (solOn) "…" else "—", style = T.bodyStrong, color = p.text)
                    Text(if (hide) "•••" else b?.let { WalletLogic.sol(it.lamports / 1e9) } ?: "", style = T.small, color = p.muted)
                }
            }
            if (open == w.id) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // abre o Enviar já com o endereço da subcarteira (limites e digital de sempre)
                val doSend = {
                    WalletBus.sendDraft.value = SendDraft(SendAsset.USDC, null, w.address)
                    WalletBus.tab.value = WalletTab.ENVIAR
                }
                val doSweep = {
                    withSeed(ctx, "Recolher \"${w.name}\"", "Tudo volta para a sua carteira principal.", { note = it }) { ent ->
                        val copy = ent.copyOf(); ent.fill(0)
                        // o bot para antes: nada de troca no meio do recolher
                        if (w.mode == SubMode.SOZINHO) SubWalletStore.pause(w.id, "saldo recolhido")
                        busy = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { runCatching { sweepNow(w, copy) } }
                            copy.fill(0); busy = false
                            r.onSuccess { id ->
                                WalletBotStore.event("Subcarteira \"${w.name}\" recolhida para a carteira principal (id ${id.take(6)}…).")
                                note = "Pedido enviado. Em alguns segundos o saldo aparece na sua carteira."; tick++; onChanged()
                            }.onFailure { note = "Não recolhi: ${it.message}" }
                        }
                    }
                }
                if (!w.estoque || reveal == w.id) Text("Endereço ${w.address.take(6)}…${w.address.takeLast(6)} · caminho ${SubWallets.pathText(w.index)}", style = T.small, color = p.muted)
                else GhostButton("Mostrar o endereço do Estoque", Modifier.fillMaxWidth()) { reveal = w.id }
                if (w.estoque) Text("Abre também na Phantom ou na Solflare com a mesma frase, como a conta 2. Não dê este endereço a ninguém. Para pôr saldo sem ligar as duas em público, mande de uma corretora direto para ele.", style = T.small, color = p.muted)
                // Estoque: mandar da sua carteira para ele, ou dele para ela, liga as duas em público; pergunta antes
                if (w.estoque && confirm != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(WalletAccounts.linkWarning(WalletRole.TRANSACIONAL, WalletRole.ESTOQUE) ?: "", style = T.small, color = p.warn)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("Não", Modifier.weight(1f)) { confirm = null }
                        GhostButton("Seguir mesmo assim", Modifier.weight(1.4f), color = p.warn) {
                            val c = confirm; confirm = null
                            if (c == "send") doSend() else if (c == "sweep" && !busy) doSweep()
                        }
                    }
                }
                if (w.hasBot) Text(
                    "Até ${WalletLogic.usdc(w.maxTradeUsdc)} por troca · para sozinho se perder ${num(w.dayLossPct).replace('.', ',')}% no dia · ${w.autoTrades} trocas feitas sozinho. Fica 0,01 SOL para as taxas.",
                    style = T.small, color = p.muted,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BxAction("Mandar saldo", Modifier.weight(1f)) { if (w.estoque) confirm = "send" else doSend() }
                    BxAction(if (busy) "Recolhendo…" else "Recolher tudo", Modifier.weight(1f)) {
                        if (busy) return@BxAction
                        if (w.estoque) confirm = "sweep" else doSweep()
                    }
                }
                if (w.hasBot) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (w.mode == SubMode.SOZINHO) BxAction("Pausar o bot", Modifier.weight(1f), color = p.warn) {
                        SubWalletStore.pause(w.id, "pausado por você"); tick++; onChanged()
                    } else BxAction("Ligar o bot sozinho", Modifier.weight(1f)) { open = "limits:${w.id}" }
                    BxAction("Mudar limites", Modifier.weight(1f)) { open = "limits:${w.id}" }
                }
                if (b != null && b.usdc == 0L && b.lamports == 0L) GhostButton("Tirar da lista", Modifier.fillMaxWidth()) {
                    SubWalletStore.remove(w.id); WalletBotStore.event("Subcarteira \"${w.name}\" tirada da lista (vazia)."); open = null; tick++; onChanged()
                }
            }
            if (open == "limits:${w.id}") SubLimitsForm(w.maxTradeUsdc, w.dayLossPct, onCancel = { open = w.id }) { max, loss ->
                withSeed(ctx, "Bot sozinho em \"${w.name}\"", "Ele troca SOL e USDC sozinho, dentro destes limites.", { note = it }) { ent ->
                    runCatching { SubWalletStore.setAlone(ent, w.id, max, loss) }
                        .onSuccess { note = null; open = w.id; tick++; onChanged() }
                        .onFailure { note = "Não liguei: ${it.message}" }
                    ent.fill(0)
                }
            }
        }
        if (creating) NewSubForm(subs, botsOnly, onCancel = { creating = false }) { name, botId, fighter, alone, max, loss ->
            withSeed(ctx, "Criar subcarteira", "Sai da mesma frase da sua Wallet.", { note = it }) { ent ->
                runCatching { SubWalletStore.create(ent, name, botId, alone, max, loss, fighter = fighter) }
                    .onSuccess { w -> creating = false; open = w.id; note = "Pronta. Toque em \"Mandar saldo\" para pôr dinheiro nela (fica 0,01 SOL para as taxas do bot)."; tick++; onChanged() }
                    .onFailure { note = "Não criei: ${it.message}" }
                ent.fill(0)
            }
        } else {
            GhostButton(if (botsOnly) "Subcarteira para um bot" else "Nova subcarteira", Modifier.fillMaxWidth()) { creating = true; note = null }
            if (!botsOnly && subs.none { it.estoque }) GhostButton("Criar o Estoque (secreto)", Modifier.fillMaxWidth()) {
                withSeed(ctx, "Criar o Estoque", "A subcarteira secreta dos seus ativos, da mesma frase.", { note = it }) { ent ->
                    runCatching { SubWalletStore.createEstoque(ent) }
                        .onSuccess { note = "Estoque criado. Para pôr saldo sem ligar à sua carteira, mande de uma corretora direto para ele."; tick++; onChanged() }
                        .onFailure { note = "Não criei: ${it.message}" }
                    ent.fill(0)
                }
            }
        }
        note?.let { Text(it, style = T.small, color = p.warn) }
        if (!solOn && shown.isNotEmpty()) Text("Ligue o conector Rede Solana na aba Conectores para ver o saldo das subcarteiras.", style = T.small, color = p.muted)
    }
}

@Composable
private fun SubLimitsForm(max0: Double, loss0: Double, onCancel: () -> Unit, onSave: (Double, Double) -> Unit) {
    val p = LocalPalette.current
    var max by remember { mutableStateOf(num(max0)) }
    var loss by remember { mutableStateOf(num(loss0)) }
    var why by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Limites do bot sozinho", style = T.bodyStrong, color = p.text)
        BxField(max, "Teto por troca (USDC)", number = true) { max = it }
        BxField(loss, "Para sozinho se perder no dia (%)", number = true) { loss = it }
        Text("Ele só troca SOL e USDC dentro da subcarteira dele. Nunca envia para fora; recolher continua com a sua digital.", style = T.small, color = p.muted)
        why?.let { Text(it, style = T.small, color = p.warn) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Cancelar", Modifier.weight(1f), onClick = onCancel)
            PrimaryButton("Ligar com a digital", Modifier.weight(1.4f)) {
                val m = parseNum(max); val l = parseNum(loss)
                why = SubWallets.limitsProblem(m, l)
                if (why == null) onSave(m!!, l!!)
            }
        }
    }
}

/** Um bot que pode ganhar subcarteira: aprovado na Wallet ("s:<id>") ou ainda no treino ("f:<LUTADOR>", 1.17.0). */
private data class BotPick(val key: String, val label: String, val name: String)

@Composable
private fun NewSubForm(all: List<SubWallet>, botsOnly: Boolean, onCancel: () -> Unit, onCreate: (String, String?, String?, Boolean, Double, Double) -> Unit) {
    val p = LocalPalette.current
    val picks = remember {
        val approved = BotStrategyStore.list().filter { it.promoted && all.none { w -> w.botId == it.id } }
            .map { BotPick("s:${it.id}", BotStrategyStore.name(it), BotStrategyStore.name(it)) }
        approved
    }
    var bot by remember { mutableStateOf(if (botsOnly) picks.firstOrNull()?.key else null) }
    var name by remember { mutableStateOf(picks.firstOrNull { it.key == bot }?.name ?: "") }
    var alone by remember { mutableStateOf(true) }
    var max by remember { mutableStateOf("25") }
    var loss by remember { mutableStateOf("3") }
    var why by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nova subcarteira", style = T.bodyStrong, color = p.text)
        BxField(name, "Nome (ex.: Reserva, Viagem)") { name = it }
        if (picks.isNotEmpty()) {
            Text("Bot que opera nela", style = T.small, color = p.muted)
            val chips = (if (botsOnly) emptyList() else listOf(BotPick("", "Nenhum", ""))) + picks
            chips.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { c -> BxChip(c.label, (bot ?: "") == c.key, Modifier.weight(1f)) { bot = c.key.ifEmpty { null }; if (name.isBlank() || picks.any { it.name == name }) name = c.name } }
                    repeat(3 - row.size) { Text("", Modifier.weight(1f)) }
                }
            }
            if (bot?.startsWith("f:") == true) Text(
                "Ele ainda está no treino: a subcarteira fica reservada. No dia em que você o promover, ele já opera aqui sozinho, dentro destes limites.",
                style = T.small, color = p.muted,
            )
        } else if (botsOnly) Text("Nenhum bot sem subcarteira.", style = T.small, color = p.muted)
        if (bot != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BxChip("Opera sozinho", alone, Modifier.weight(1f)) { alone = true }
                BxChip("Fica pausado", !alone, Modifier.weight(1f)) { alone = false }
            }
            BxField(max, "Teto por troca (USDC)", number = true) { max = it }
            BxField(loss, "Para sozinho se perder no dia (%)", number = true) { loss = it }
        }
        why?.let { Text(it, style = T.small, color = p.warn) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Cancelar", Modifier.weight(1f), onClick = onCancel)
            PrimaryButton("Criar com a digital", Modifier.weight(1.4f), enabled = !(botsOnly && picks.isEmpty())) {
                val m = parseNum(max); val l = parseNum(loss)
                why = SubWallets.nameProblem(name, all) ?: if (bot != null) SubWallets.limitsProblem(m, l) else null
                val b = bot
                if (why == null) onCreate(name.trim(), b?.takeIf { it.startsWith("s:") }?.drop(2), b?.takeIf { it.startsWith("f:") }?.drop(2), b != null && alone, m ?: 25.0, l ?: 3.0)
            }
        }
    }
}
