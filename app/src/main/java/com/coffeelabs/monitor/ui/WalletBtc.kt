package com.coffeelabs.monitor.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.data.BtcChain
import com.coffeelabs.monitor.data.BtcChainBalance
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.SeedVault
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * Rede Bitcoin na Wallet, fase 1 (1.100.0): ver e receber, no mesmo jeito da Ethereum (1.12.0).
 * O endereço bc1q… sai da MESMA frase (m/84'/0'/0'/0/0); só ele fica guardado. Nada é assinado nem enviado por aqui.
 */

private val btcShape = RoundedCornerShape(18.dp)

@Composable
private fun BtcCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(p, btcShape, elevation = 8.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

private fun copyBtc(ctx: Context, text: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Endereço Bitcoin", text))
}

/** Enviar pela rede Bitcoin ainda não existe: a tela diz isso com clareza, em vez de um formulário pela metade. */
@Composable
internal fun BtcSendSoon() {
    val p = LocalPalette.current
    BtcCard {
        Text("Enviar pela Bitcoin", style = T.title, color = p.text)
        Text(
            "O Hélio ainda não envia pela rede Bitcoin: nesta fase ele só mostra o saldo e recebe. " +
                "O envio vem na próxima fase, com taxa da rede, limites em reais e a digital, como na Solana.",
            style = T.small, color = p.muted,
        )
        Text("Até lá, a mesma frase da carteira abre este endereço em carteiras de Bitcoin como Sparrow ou BlueWallet, e de lá você envia.", style = T.small, color = p.muted)
    }
}

/** Liga a rede Bitcoin: uma digital, calcula o endereço da mesma frase e guarda só ele. Nada é enviado. */
@Composable
private fun BtcEnable(onDone: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var note by remember { mutableStateOf<String?>(null) }
    BtcCard {
        Text("Ligar a rede Bitcoin", style = T.title, color = p.text)
        Text(
            "O Hélio calcula o seu endereço Bitcoin (bc1q…) a partir da mesma frase da carteira (o backup continua um só). " +
                "É o mesmo endereço que as carteiras de Bitcoin mostrariam com essa frase. " +
                "É só ver e receber: nada é enviado por aqui.",
            style = T.small, color = p.muted,
        )
        PrimaryButton("Ligar com a digital", Modifier.fillMaxWidth()) {
            val a = ctx.walletActivity()
            val c = runCatching { SeedVault.cipherToOpen() }
            if (a == null) note = "Não consegui pedir a digital agora."
            else c.onFailure { note = it.message }.onSuccess { cipher ->
                AppLock.promptBiometricCipher(
                    a, "Ligar a rede Bitcoin", "Calcula o seu endereço. Nada é enviado.", cipher,
                    onOk = { authed ->
                        val ent = runCatching { SeedVault.open(authed) }.getOrElse { note = "Não abri a carteira: ${it.message}"; return@promptBiometricCipher }
                        runCatching { SeedVault.words(ctx); SeedVault.enableBtc(ent) }
                            .onSuccess { note = null; onDone() }
                            .onFailure { note = "Não calculei o endereço: ${it.message}" }
                        ent.fill(0)
                    },
                    onFail = { why -> if (why != AppLock.CANCELED) note = "Não liguei: $why" },
                )
            }
        }
        note?.let { Text(it, style = T.small, color = p.warn) }
    }
}

/** Receber BTC (dentro da aba Receber): QR e endereço bc1q… Nada é assinado nem enviado por aqui. */
@Composable
internal fun BtcReceive(onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val address = remember(tick) { SeedVault.btcAddress() }
    var note by remember { mutableStateOf<String?>(null) }

    if (!SeedVault.exists()) {
        BtcCard {
            Text("Receber na Bitcoin", style = T.title, color = p.text)
            Text("Primeiro crie ou importe a sua carteira (escolha a rede Solana acima). O endereço Bitcoin sai da mesma frase.", style = T.small, color = p.muted)
        }
        return
    }
    if (address == null) { BtcEnable { tick++; onChanged() }; return }

    Column(
        Modifier.fillMaxWidth().glass(p, btcShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Receber BTC na rede Bitcoin", style = T.title, color = p.text)
        // QR só com o endereço puro, que toda carteira e corretora entende
        EvmQr(address, Modifier.width(220.dp))
        Text(address.chunked(6).joinToString(" "), style = T.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = p.text)
        Text(BtcChain.RECEIVE_NOTE, style = T.small, color = p.warn)
        GhostButton("Copiar", Modifier.fillMaxWidth()) { copyBtc(ctx, address); note = "Copiado. Quem colar confere o começo (${address.take(7)}) e o fim (${address.takeLast(4)})." }
        Text("Para ver na rede: ${BtcChain.explorer(address)}", style = T.small, color = p.muted)
        Text("O saldo aparece na aba Saldo. Enviar pela rede Bitcoin ainda não existe no Hélio.", style = T.small, color = p.muted)
        note?.let { Text(it, style = T.small, color = p.warn) }
    }
}

/**
 * BTC na MESMA lista de saldos da aba Saldo, depois da Ethereum e da Base. Lê de minuto em minuto com a tela à vista.
 * Sem o endereço ligado ou com o conector desligado, a linha aparece com um traço e uma frase diz o que falta.
 */
@Composable
internal fun BtcRow(visible: Boolean, hide: Boolean, reload: Int) {
    val p = LocalPalette.current
    val address = remember(reload) { SeedVault.btcAddress() }
    var on by remember { mutableStateOf(false) }
    var balance by remember { mutableStateOf<BtcChainBalance?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(address, visible, reload) {
        if (!visible) return@LaunchedEffect
        while (true) {
            on = runCatching { !NetGate.offline() && NetGate.enabled(NetGate.Conn.BITCOIN) }.getOrDefault(false)
            if (on && address != null) {
                val got = withContext(Dispatchers.IO) { runCatching { WalletClient.btcBalance(address) } }
                got.onSuccess { balance = it; problem = null }
                    .onFailure { problem = (it.message ?: "sem resposta").removePrefix("Internet do Hélio: ") }
            }
            delay(if (on && address != null) 60_000 else 4_000)
        }
    }

    val b = balance
    val wait = if (address == null || !on) "—" else if (problem != null) "não li" else "lendo…"
    CoinRow(
        Coin.BTC, ReceiveNet.BITCOIN,
        if (hide) "•••" else b?.let { BtcChain.show(it) } ?: wait,
        detail = if (hide || b == null) "" else BtcChain.pendingNote(b),
    )
    val hint = when {
        address == null -> "Para ver o saldo de BTC, ligue a rede na aba Receber (escolha Bitcoin)."
        !on -> "Ligue o conector Rede Bitcoin na aba Conectores para ler o saldo de BTC."
        problem != null -> "Bitcoin: " + (if (b != null) "última leitura boa; agora a rede não respondeu." else "$problem.")
        else -> null
    }
    hint?.let { Text(it, style = T.small, color = if (address != null && !on) p.warn else p.muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
}
