package com.coffeelabs.monitor.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.res.painterResource
import com.coffeelabs.monitor.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.data.EvmAsset
import com.coffeelabs.monitor.data.EvmBalance
import com.coffeelabs.monitor.data.EvmHistory
import com.coffeelabs.monitor.data.EvmMove
import com.coffeelabs.monitor.data.FlowDir
import com.coffeelabs.monitor.data.EvmLogic
import com.coffeelabs.monitor.data.EvmNet
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.SeedVault
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthRow
import com.coffeelabs.monitor.ui.kit.pressable
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val evmShape = RoundedCornerShape(18.dp)
private val netShape = RoundedCornerShape(14.dp)
private val rowShape = RoundedCornerShape(16.dp)
private val hxDate = java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(java.time.ZoneId.systemDefault())

@Composable
private fun EvmCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(p, evmShape, elevation = 8.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** QR do endereço (feito no celular). Vai só o endereço puro, que toda carteira e corretora entende. */
@Composable
internal fun EvmQr(text: String, modifier: Modifier) {
    val matrix = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    }
    Box(modifier.aspectRatio(1f).background(Color.White, RoundedCornerShape(12.dp)).padding(10.dp)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val n = matrix.width
            val cell = size.width / n
            for (y in 0 until n) for (x in 0 until n) if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

private fun copyEvm(ctx: Context, text: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Endereço Ethereum", text))
}

/** Rede escolhida no Receber e no Enviar: a Solana de sempre ou uma das redes do tipo Ethereum. */
internal enum class ReceiveNet(val label: String, val evm: EvmNet?, val coins: List<Coin>) {
    SOLANA("Solana", null, listOf(Coin.SOL, Coin.USDC, Coin.USDT)),
    ETHEREUM("Ethereum", EvmNet.ETHEREUM, listOf(Coin.ETH, Coin.USDC, Coin.USDT)),
    BASE("Base", EvmNet.BASE, listOf(Coin.ETH, Coin.USDC)),
    /** 1.100.0: rede Bitcoin, só ver e receber (endereço bc1q… da mesma frase). Não é do tipo Ethereum: [evm] fica null. */
    BITCOIN("Bitcoin", null, listOf(Coin.BTC)),
}

/** As moedas da Wallet, com a imagem de cada uma (enviadas pelo dono). [plate] = fundo claro para a imagem que não tem círculo próprio. */
internal enum class Coin(val label: String, val art: Int, val plate: Boolean = false) {
    SOL("SOL", R.drawable.coin_sol),
    USDC("USDC", R.drawable.coin_usdc),
    ETH("ETH", R.drawable.coin_eth, plate = true),
    /** 1.85.0: sem imagem enviada ainda: selo neutro com o nome (dá para trocar pela imagem quando o dono mandar). */
    USDT("USDT", 0),
    /** 1.100.0: sem imagem enviada ainda: selo laranja com o nome (dá para trocar pela imagem quando o dono mandar). */
    BTC("BTC", 0),
}

/** Cor do selo de quem ainda não tem imagem: laranja do Bitcoin para o BTC, neutro para o resto. */
private fun plainFill(label: String): Color = if (label == "BTC" || label == "₿") Color(0xFFF7931A) else Color(0xFF2B3140)

/** A imagem de cada rede: Solana e Ethereum usam a da moeda delas; a Base tem a própria. */
internal fun netArt(n: ReceiveNet): Int = when (n) {
    ReceiveNet.SOLANA -> R.drawable.coin_sol
    ReceiveNet.ETHEREUM -> R.drawable.coin_eth
    ReceiveNet.BASE -> R.drawable.net_base
    ReceiveNet.BITCOIN -> 0
}

/** Uma imagem de moeda ou rede num círculo do tamanho pedido (com fundo claro quando a imagem é solta, como a do ETH). */
@Composable
private fun CoinArt(res: Int, plate: Boolean, modifier: Modifier, label: String = "") {
    // moeda sem imagem (res 0): círculo neutro com o nome dela
    if (res == 0) {
        Box(modifier.background(plainFill(label), CircleShape), contentAlignment = Alignment.Center) {
            Text(label, color = Color(0xFFE6E9F2), fontSize = 8.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1)
        }
        return
    }
    Box(
        modifier.then(if (plate) Modifier.background(Color(0xFFEDEFF5), CircleShape).padding(3.dp) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Image(painterResource(res), contentDescription = null, modifier = Modifier.fillMaxSize()) }
}

/** A imagem da rede sozinha (no card de seleção de rede). */
@Composable
internal fun NetBadge(net: ReceiveNet, size: Int = 30) = CoinArt(netArt(net), plate = net == ReceiveNet.ETHEREUM, modifier = Modifier.size(size.dp), label = if (net == ReceiveNet.BITCOIN) "₿" else "")

/**
 * Selo de uma moeda: a imagem dela e, no canto, a imagem pequena da rede quando a moeda não é a própria da rede
 * (USDC na Solana, na Ethereum e na Base; ETH na Base), para o mesmo USDC não ser confundido entre redes.
 */
@Composable
internal fun CoinBadge(coin: Coin, net: ReceiveNet?, size: Int = 34) {
    Box(Modifier.size(size.dp)) {
        CoinArt(coin.art, coin.plate, Modifier.size(size.dp), coin.label)
        if (net != null && netArt(net) != coin.art) Box(
            Modifier.align(Alignment.BottomEnd).size((size * 0.5f).dp).background(Color(0xFF0B0E14), CircleShape).padding(1.5.dp),
        ) { CoinArt(netArt(net), plate = net == ReceiveNet.ETHEREUM, modifier = Modifier.fillMaxSize()) }
    }
}

/**
 * Card de seleção de rede (1.12.1), igual no Receber e no Enviar: cada rede com a imagem dela e as moedas que aceita.
 * O que aparece embaixo (endereço, QR, formulário) muda junto com a rede escolhida.
 */
@Composable
internal fun NetCard(title: String, current: ReceiveNet, onPick: (ReceiveNet) -> Unit) {
    val p = LocalPalette.current
    EvmCard {
        Text(title, style = T.label, color = p.muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReceiveNet.values().forEach { n ->
                val on = n == current
                Column(
                    Modifier.weight(1f)
                        .then(if (on) Modifier.depthRow(netShape, open = true) else Modifier.depthKey(netShape))
                        .pressable(label = "Rede ${n.label}") { onPick(n) }
                        .semantics { selected = on }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NetBadge(n, size = 34)
                    Text(n.label, style = T.bodyStrong, color = if (on) Depth.text else Depth.muted, maxLines = 1)
                    Text(n.coins.joinToString(" · ") { it.label }, style = T.label, color = Depth.muted, maxLines = 1)
                }
            }
        }
        Text("Quem paga e quem recebe precisam usar a mesma rede.", style = T.small, color = p.muted)
    }
}

/** Enviar pela Ethereum ou pela Base ainda não existe: a tela diz isso com clareza, em vez de um formulário pela metade. */
@Composable
internal fun EvmSendSoon(net: EvmNet) {
    val p = LocalPalette.current
    EvmCard {
        Text("Enviar pela ${net.label}", style = T.title, color = p.text)
        Text(
            "O Hélio ainda não envia pela rede ${net.label}: nesta fase ele só mostra o saldo e recebe. " +
                "O envio vem na próxima fase, com taxa da rede, limites em reais e a digital, como na Solana.",
            style = T.small, color = p.muted,
        )
        Text("Até lá, a mesma frase da carteira abre este endereço na MetaMask, e de lá você envia.", style = T.small, color = p.muted)
    }
}

/** Liga a rede Ethereum: uma digital, calcula o endereço da mesma frase e guarda só ele. Nada é enviado. */
@Composable
private fun EvmEnable(onDone: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var note by remember { mutableStateOf<String?>(null) }
    EvmCard {
        Text("Ligar a rede Ethereum", style = T.title, color = p.text)
        Text(
            "O Hélio calcula o seu endereço Ethereum a partir da mesma frase da carteira (o backup continua um só). " +
                "É o mesmo endereço que a MetaMask mostraria com essa frase, e vale na Ethereum e na Base. " +
                "É só ver e receber: nada é enviado por aqui.",
            style = T.small, color = p.muted,
        )
        PrimaryButton("Ligar com a digital", Modifier.fillMaxWidth()) {
            val a = ctx.walletActivity()
            val c = runCatching { SeedVault.cipherToOpen() }
            if (a == null) note = "Não consegui pedir a digital agora."
            else c.onFailure { note = it.message }.onSuccess { cipher ->
                AppLock.promptBiometricCipher(
                    a, "Ligar a rede Ethereum", "Calcula o seu endereço. Nada é enviado.", cipher,
                    onOk = { authed ->
                        val ent = runCatching { SeedVault.open(authed) }.getOrElse { note = "Não abri a carteira: ${it.message}"; return@promptBiometricCipher }
                        runCatching { SeedVault.words(ctx); SeedVault.enableEvm(ent) }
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

/**
 * Receber na Ethereum ou na Base (dentro da aba Receber, 1.12.1): QR e endereço da rede escolhida.
 * O endereço é o mesmo nas duas; o aviso lembra que o dinheiro não é. Nada é assinado nem enviado por aqui.
 */
@Composable
internal fun EvmReceive(net: EvmNet, onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val address = remember(tick) { SeedVault.evmAddress() }
    var note by remember(net) { mutableStateOf<String?>(null) }

    if (!SeedVault.exists()) {
        EvmCard {
            Text("Receber na ${net.label}", style = T.title, color = p.text)
            Text("Primeiro crie ou importe a sua carteira (escolha a rede Solana acima). O endereço Ethereum sai da mesma frase.", style = T.small, color = p.muted)
        }
        return
    }
    if (address == null) { EvmEnable { tick++; onChanged() }; return }

    Column(
        Modifier.fillMaxWidth().glass(p, evmShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Receber ETH e USDC na ${net.label}", style = T.title, color = p.text)
        EvmQr(address, Modifier.width(220.dp))
        Text(address.chunked(6).joinToString(" "), style = T.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = p.text)
        Text(EvmLogic.receiveNote(net), style = T.small, color = p.warn)
        GhostButton("Copiar", Modifier.fillMaxWidth()) { copyEvm(ctx, address); note = "Copiado. Quem colar confere o começo (${address.take(6)}) e o fim (${address.takeLast(4)})." }
        Text("Para ver na rede: ${EvmLogic.explorer(net, address)}", style = T.small, color = p.muted)
        Text("O saldo aparece na aba Saldo. Enviar pela rede Ethereum ainda não existe no Hélio; até lá, a mesma frase abre este endereço na MetaMask.", style = T.small, color = p.muted)
        note?.let { Text(it, style = T.small, color = p.warn) }
    }
}

/** Uma linha da lista de saldos: selo da moeda com a rede, nome, rede e o valor à direita. */
@Composable
internal fun CoinRow(coin: Coin, net: ReceiveNet, value: String, detail: String = "", modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CoinBadge(coin, net)
        Column(Modifier.weight(1f)) {
            Text(coin.label, style = T.bodyStrong, color = p.text)
            Text(net.label, style = T.small, color = p.muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = T.bodyStrong, color = p.text)
            if (detail.isNotEmpty()) Text(detail, style = T.small, color = p.muted)
        }
    }
}

/**
 * ETH e USDC da Ethereum e da Base, como linhas da MESMA lista de saldos da aba Saldo (1.12.1), depois do SOL e do
 * USDC da Solana. Lê de minuto em minuto com a tela à vista. Sem o endereço ligado ou com o conector desligado, as
 * linhas aparecem com um traço e uma frase diz o que falta.
 */
@Composable
internal fun EvmRows(visible: Boolean, hide: Boolean, reload: Int, picked: Pair<EvmNet, EvmAsset>?, onPick: (Pair<EvmNet, EvmAsset>) -> Unit) {
    val p = LocalPalette.current
    val address = remember(reload) { SeedVault.evmAddress() }
    var on by remember { mutableStateOf(false) }
    var balances by remember { mutableStateOf<Map<EvmNet, EvmBalance>>(emptyMap()) }
    var problems by remember { mutableStateOf<Map<EvmNet, String>>(emptyMap()) }

    LaunchedEffect(address, visible, reload) {
        if (!visible) return@LaunchedEffect
        while (true) {
            on = runCatching { !NetGate.offline() && NetGate.enabled(NetGate.Conn.ETHEREUM) }.getOrDefault(false)
            if (on && address != null) for (n in EvmNet.values()) {
                val got = withContext(Dispatchers.IO) { runCatching { WalletClient.evmBalance(n, address) } }
                got.onSuccess { balances = balances + (n to it); problems = problems - n }
                    .onFailure { problems = problems + (n to (it.message ?: "sem resposta").removePrefix("Internet do Hélio: ")) }
            }
            delay(if (on && address != null) 60_000 else 4_000)
        }
    }

    listOf(ReceiveNet.ETHEREUM, ReceiveNet.BASE).forEach { rn ->
        val n = rn.evm
        if (n != null) {
            val b = balances[n]
            val wait = if (address == null || !on) "—" else if (problems[n] != null) "não li" else "lendo…"
            // 1.85.0: USDT só onde a Tether tem contrato oficial (Ethereum)
            for (asset in EvmLogic.assets(n)) {
                val coin = when (asset) { EvmAsset.ETH -> Coin.ETH; EvmAsset.USDC -> Coin.USDC; EvmAsset.USDT -> Coin.USDT }
                val on = picked == (n to asset)
                CoinRow(
                    coin, rn,
                    if (hide) "•••" else b?.let { EvmLogic.show(asset, when (asset) { EvmAsset.ETH -> it.wei; EvmAsset.USDC -> it.usdcUnits; EvmAsset.USDT -> it.usdtUnits }) } ?: wait,
                    modifier = Modifier
                        .then(if (on) Modifier.depthRow(rowShape, open = true) else Modifier)
                        .pressable(label = "Extrato de ${asset.label} na ${n.label}") { onPick(n to asset) },
                )
            }
        }
    }
    val hint = when {
        address == null -> "Para ver o saldo da Ethereum e da Base, ligue a rede na aba Receber (escolha Ethereum ou Base)."
        !on -> "Ligue o conector Rede Ethereum na aba Conectores para ler o saldo da Ethereum e da Base."
        problems.isNotEmpty() -> problems.entries.joinToString(" ") { (n, why) -> "${n.label}: " + (if (balances[n] != null) "última leitura boa; agora a rede não respondeu." else "$why.") }
        else -> null
    }
    hint?.let { Text(it, style = T.small, color = if (address != null && !on) p.warn else p.muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
}

/**
 * Extrato de ETH ou de USDC na Ethereum ou na Base (1.12.2), no mesmo jeito do extrato da Solana: da mais nova para
 * a mais velha, com "ver mais". Toque numa linha para ver a transação no explorador da rede.
 */
/** 1.14.0: a marca de uma linha do extrato da Ethereum/Base (golpe do endereço parecido, poeira ou nada). */
private fun evmFlag(m: EvmMove, compare: Set<String>, poison: Set<String>): com.coffeelabs.monitor.data.MoveFlag? =
    if (m.failed || m.feeOnly) null
    else com.coffeelabs.monitor.data.AddressGuard.flag(
        m.dir, m.counterpart, com.coffeelabs.monitor.data.AddressGuard.dustEvm(m.asset, m.units), m.units.signum() == 0, compare, poison,
    )

private fun evmLearn(m: EvmMove, f: com.coffeelabs.monitor.data.MoveFlag?) =
    Triple(m.counterpart, m.failed || m.feeOnly || com.coffeelabs.monitor.data.AddressGuard.dustEvm(m.asset, m.units), f)

@Composable
internal fun EvmHistorySection(net: EvmNet, asset: EvmAsset, hide: Boolean, visible: Boolean, reload: Int) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val address = remember(reload) { SeedVault.evmAddress() }
    val key = Triple(net, asset, reload)
    var items by remember(key) { mutableStateOf<List<EvmMove>>(emptyList()) }
    var next by remember(key) { mutableStateOf<String?>(null) }
    var loading by remember(key) { mutableStateOf(false) }
    var loaded by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    // 1.12.3: o explorador bloqueou o Hélio. ETH: atalho para o explorador no navegador; USDC: lido direto da rede
    var blocked by remember(key) { mutableStateOf(false) }
    val on = remember(key) { runCatching { !NetGate.offline() && NetGate.enabled(NetGate.Conn.ETHEREUM) }.getOrDefault(false) }
    // 1.14.0: escudo do endereço parecido
    var compare by remember(key) { mutableStateOf<Set<String>>(emptySet()) }
    var poison by remember(key) { mutableStateOf<Set<String>>(emptySet()) }
    var showDust by remember(key) { mutableStateOf(false) }

    fun load(page: String?) {
        val a = address ?: return
        loading = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { WalletClient.evmHistory(net, asset, a, page) }.onSuccess { (list, _) ->
                    val cmp = runCatching { com.coffeelabs.monitor.store.WalletSendStore.compareSet() }.getOrDefault(emptySet())
                    val poi = runCatching { com.coffeelabs.monitor.store.WalletSendStore.poison() }.getOrDefault(emptySet())
                    com.coffeelabs.monitor.store.WalletSendStore.learn(list.map { m -> evmLearn(m, evmFlag(m, cmp, poi)) })
                    compare = cmp
                    poison = runCatching { com.coffeelabs.monitor.store.WalletSendStore.poison() }.getOrDefault(poi)
                }
            }
            r.onSuccess { (list, more) -> items = if (page == null) list else (items + list).distinctBy { it.hash + it.dir + it.units }; next = more; error = null }
                .onFailure { blocked = it is EvmHistory.ExplorerBlocked; error = it.message?.removePrefix("Internet do Hélio: ") ?: "não consegui ler o extrato" }
            loading = false; loaded = true
        }
    }
    LaunchedEffect(key, visible, on) { if (visible && on && address != null) load(null) }

    val mask = "•••••"
    Column(Modifier.fillMaxWidth().glass(p, evmShape, elevation = 8.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Extrato ${asset.label} · ${net.label}", style = T.bodyStrong, color = p.text)
        when {
            address == null -> { Text("Ligue a rede Ethereum na aba Receber para ver o extrato.", style = T.small, color = p.muted); return@Column }
            !on -> { Text("Ligue o conector Rede Ethereum na aba Conectores para ler o extrato.", style = T.small, color = p.warn); return@Column }
        }
        if (items.isNotEmpty()) {
            val (inU, outU) = EvmHistory.totals(items)
            val f: (java.math.BigInteger) -> String = { u -> EvmLogic.show(asset, u) }
            Text(if (hide) "Entradas $mask · Saídas $mask" else "Entradas +${f(inU)} · Saídas −${f(outU)}", style = T.small, color = p.muted)
        }
        error?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, style = T.small, color = if (blocked) p.muted else p.warn) }
        if (blocked) {
            val site = if (net == EvmNet.BASE) "Basescan" else "Etherscan"
            GhostButton("Ver o extrato de ETH no $site", Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(com.coffeelabs.monitor.guard.LinkOut.out(ctx, android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(EvmHistory.addressLink(net, address ?: "")))).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            return@Column
        }
        if (asset != EvmAsset.ETH && EvmHistory.isRpcPage(next)) Text("Lido direto da rede ${net.label} (o explorador bloqueou o Hélio). \"Ver mais\" vai mais para trás no tempo." + if (net == EvmNet.ETHEREUM) " Horários aproximados." else "", style = T.small, color = p.muted)
        when {
            !loaded && loading -> Text("Lendo o extrato na ${net.label}…", style = T.small, color = p.muted)
            loaded && items.isEmpty() && error == null && next == null -> Text("Nenhum movimento de ${asset.label} na ${net.label} ainda.", style = T.small, color = p.muted)
            loaded && items.isEmpty() && error == null -> Text("Nenhum movimento de ${asset.label} nos últimos dias. Toque em \"Ver mais\" para ir mais para trás.", style = T.small, color = p.muted)
        }
        val flags = items.map { evmFlag(it, compare, poison) }
        val dust = flags.count { it == com.coffeelabs.monitor.data.MoveFlag.DUST }
        val scams = flags.count { it == com.coffeelabs.monitor.data.MoveFlag.POISON }
        if (scams > 0) Text(
            "⚠ ${if (scams == 1) "1 linha é" else "$scams linhas são"} do golpe do endereço parecido. Nunca copie endereço do extrato: peça de novo a quem vai receber.",
            style = T.small, color = p.bad,
        )
        items.forEachIndexed { i, m ->
            val flag = flags.getOrNull(i)
            if (flag == com.coffeelabs.monitor.data.MoveFlag.DUST && !showDust) return@forEachIndexed
            val inflow = m.dir == FlowDir.IN
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(label = "${EvmHistory.title(m)}, abrir no explorador") {
                    runCatching { ctx.startActivity(com.coffeelabs.monitor.guard.LinkOut.out(ctx, android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(EvmHistory.txLink(net, m.hash)))).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(30.dp).background((if (inflow) p.good else p.bad).copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                    Text(if (inflow) "↓" else "↑", style = T.bodyStrong, color = if (inflow) p.good else p.bad)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    if (flag == com.coffeelabs.monitor.data.MoveFlag.POISON) {
                        val real = com.coffeelabs.monitor.data.AddressGuard.imitates(m.counterpart, compare)
                        Text(real?.let { "⚠ Golpe: imita ${it.take(6)}…${it.takeLast(4)}" } ?: "⚠ Golpe do endereço parecido", style = T.bodyStrong, color = p.bad, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("Não copie este endereço", style = T.small, color = p.bad, maxLines = 1)
                    } else
                    Text(EvmHistory.title(m), style = T.body, color = if (m.failed) p.warn else p.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    val sub = listOfNotNull(
                        m.at?.let { hxDate.format(java.time.Instant.ofEpochMilli(it)) },
                        if (m.feeWei.signum() > 0 && !m.feeOnly && !hide) "taxa ${EvmLogic.eth(m.feeWei)}" else null,
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = T.small, color = p.muted)
                }
                Text(if (hide) mask else (if (inflow) "+" else "−") + EvmHistory.amount(m), style = T.bodyStrong, color = if (inflow) p.good else p.text)
            }
        }
        if (dust > 0) GhostButton(
            if (showDust) "Esconder a poeira" else "$dust ${if (dust == 1) "entrada de poeira escondida" else "entradas de poeira escondidas"} (valor quase zero de desconhecidos)",
            Modifier.fillMaxWidth(),
        ) { showDust = !showDust }
        if (asset == EvmAsset.ETH) Text("ETH que chega por dentro de um contrato (alguns saques de corretora) não aparece nesta lista; o saldo acima conta tudo.", style = T.small, color = p.muted)
        if (next != null) GhostButton(if (loading) "Lendo…" else "Ver mais", Modifier.fillMaxWidth()) { if (!loading) load(next) }
    }
}
