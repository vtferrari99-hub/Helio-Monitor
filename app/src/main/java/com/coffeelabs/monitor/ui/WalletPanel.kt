package com.coffeelabs.monitor.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.assistant.WalletBus
import com.coffeelabs.monitor.assistant.WalletTab
import com.coffeelabs.monitor.data.Candle
import com.coffeelabs.monitor.data.WalletBalance
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletPeriod
import com.coffeelabs.monitor.data.WatchedAddress
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.WalletStore
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthRow
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val walletShape = RoundedCornerShape(20.dp)
private val tabShape = RoundedCornerShape(16.dp)
private val Gold get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFFE9C46A) else Color(0xFF7A5600)
private val Sky get() = if (com.coffeelabs.monitor.ui.theme.ThemeNow.night) Color(0xFF7FB8FF) else Color(0xFF1F5FCF)
private const val IDLE_LOCK_MS = 120_000L
private const val LONG_IDLE_MS = 600_000L
private const val SHOWN = 90
private const val OWN_NICK = "Minha carteira"

internal tailrec fun Context.walletActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.walletActivity()
    else -> null
}

private fun WalletTab.icon(): ImageVector = when (this) {
    WalletTab.GRAFICO -> Ic.chart
    WalletTab.SALDO -> Ic.wallet
    WalletTab.RECEBER -> Ic.download
    WalletTab.ENVIAR -> Ic.send
    WalletTab.BOT -> Ic.bot
    WalletTab.TROCAR -> Ic.swap
    WalletTab.ETH -> Ic.box
}

/** Conectores que a aba precisa e que estão desligados agora (ou o modo offline). */
private fun missingFor(tab: WalletTab): List<String> = runCatching {
    if (NetGate.offline()) return listOf("internet do Hélio (modo offline)")
    when (tab) {
        WalletTab.GRAFICO -> listOf(NetGate.Conn.MERCADO)
        WalletTab.SALDO, WalletTab.ENVIAR -> listOf(NetGate.Conn.SOLANA, NetGate.Conn.COTACAO)
        // bot (1.4.0): preço (Mercado), saldo e simulação (Rede Solana), limite em reais (Cotações) e a cotação da troca (Jupiter)
        WalletTab.TROCAR -> listOf(NetGate.Conn.MERCADO, NetGate.Conn.SOLANA, NetGate.Conn.COTACAO, NetGate.Conn.JUPITER)
        WalletTab.BOT -> listOf(NetGate.Conn.MERCADO, NetGate.Conn.SOLANA, NetGate.Conn.COTACAO, NetGate.Conn.JUPITER)
        else -> emptyList()
    }.filter { !NetGate.enabled(it) }.map { it.label }
}.getOrDefault(emptyList())

/**
 * Chat Wallet (1.1.1): abas no alto (Saldo, Receber, Enviar, Gráfico, Bot); toque numa e a tela dela abre.
 * 1.4.0: as cinco funcionam (o Bot protege o SOL que você já tem, trocando por USDC com a digital).
 * Entrar pede a digital; tranca com 2 minutos sem uso, ao sair do chat, ao sair do Hélio e na trava.
 * Sem print nem miniatura nos recentes.
 */
@Composable
fun WalletPanel(
    dark: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Wallet",
    onChats: () -> Unit,
    onPanic: () -> Unit,
    onTheme: () -> Unit,
    /** Abrir a aba APIs (ligar Mercado / Rede Solana / Cotações). */
    onApis: () -> Unit,
    /** Conectar o Drive (o backup da carteira vai para lá antes de tudo). */
    onConnectDrive: () -> Unit = {},
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val unlocked by WalletBus.unlocked.collectAsState()
    val tab by WalletBus.tab.collectAsState()
    val period by WalletBus.period.collectAsState()
    val reload by WalletBus.reload.collectAsState()
    val hide by WalletBus.hideValues.collectAsState()
    var failed by remember { mutableStateOf<String?>(null) }
    var touched by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // a cada 3 s confere os conectores (você pode ter ligado na aba APIs)
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible) { while (visible) { delay(3_000); tick++ } }

    // aberta: sem print, sem gravação de tela e sem miniatura nos recentes. Fechou o chat: tranca.
    // 1.14.0: e a tela fica escondida dos apps de acessibilidade que não são ferramenta de acessibilidade de verdade
    // (o TalkBack continua lendo; um app de golpe que liga a acessibilidade só para ler a tela, não).
    DisposableEffect(Unit) {
        val w = ctx.walletActivity()?.window
        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if (android.os.Build.VERSION.SDK_INT >= 34) runCatching { w?.decorView?.setAccessibilityDataSensitive(android.view.View.ACCESSIBILITY_DATA_SENSITIVE_YES) }
        onDispose {
            w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            if (android.os.Build.VERSION.SDK_INT >= 34) runCatching { w?.decorView?.setAccessibilityDataSensitive(android.view.View.ACCESSIBILITY_DATA_SENSITIVE_AUTO) }
            WalletBus.lock()
        }
    }
    // 1.14.0: escudo da Wallet (app lendo a tela, administrador desconhecido, Hélio que não está inteiro)
    var threats by remember { mutableStateOf<List<com.coffeelabs.monitor.data.Threat>>(emptyList()) }
    var shieldTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible, tick, shieldTick) {
        if (visible) threats = withContext(Dispatchers.IO) { com.coffeelabs.monitor.guard.WalletShield.threats(ctx) }
    }
    // saiu do Hélio: tranca
    LaunchedEffect(visible) { if (!visible) WalletBus.lock() }
    // 2 minutos sem tocar: tranca
    LaunchedEffect(unlocked) {
        while (unlocked) {
            delay(10_000)
            val limit = if (WalletBus.longTask.value) LONG_IDLE_MS else IDLE_LOCK_MS
            if (System.currentTimeMillis() - touched >= limit) { WalletBus.lock(); failed = "Tranquei a Wallet: ${limit / 60_000} minutos sem uso." }
        }
    }
    val unlock: () -> Unit = {
        val a = ctx.walletActivity()
        if (a == null) failed = "Não consegui abrir a digital agora."
        else AppLock.promptBiometric(
            a, "Abrir a Wallet",
            onOk = { failed = null; touched = System.currentTimeMillis(); WalletBus.unlocked.value = true },
            onFail = { why -> failed = if (why == AppLock.CANCELED) null else "Não abri: $why" },
        )
    }
    LaunchedEffect(Unit) { if (!WalletBus.unlocked.value && visible) unlock() }

    Column(
        modifier.fillMaxWidth()
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touched = System.currentTimeMillis() } } }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // topo: título · olho · chats · tema · trava
        val total by WalletBus.total.collectAsState()
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "wallet", title, if (unlocked) "Solana · Ethereum · Base · Bitcoin" else "trancada",
            big = if (!unlocked || hide) "R$ ••••••" else total ?: "R$ …",
            sub = when { !unlocked -> "Sua carteira, só neste celular"; hide -> "Total na Solana, escondido"; else -> "Total na Solana, em reais" },
        ) {
            if (unlocked && com.coffeelabs.monitor.ui.kit.Look2.on) com.coffeelabs.monitor.ui.kit.PanelEye(hide) { WalletBus.hideValues.value = !hide }
            else if (unlocked) IconBubble(if (hide) Ic.eyeOff else Ic.eye, if (hide) "Mostrar valores" else "Esconder valores") { WalletBus.hideValues.value = !hide }
        }

        if (!unlocked) {
            if (com.coffeelabs.monitor.ui.kit.Look2.on) com.coffeelabs.monitor.ui.kit.PanelLock("Tranca sozinha com 2 minutos sem uso, quando você sai do chat ou do Hélio, e na trava.", failed, onUnlock = unlock)
            else Column(
                Modifier.fillMaxWidth().glass(p, walletShape, elevation = 10.dp).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("🔒 A Wallet pede a digital", style = T.bodyStrong, color = p.text)
                Text("Tranca sozinha com 2 minutos sem uso, quando você sai do chat ou do Hélio, e na trava.", style = T.small, color = p.muted)
                failed?.let { Text(it, style = T.small, color = p.bad) }
                GhostButton("Abrir com a digital", Modifier.fillMaxWidth(), onClick = unlock)
            }
            return@Column
        }

        // abas no alto: toque e a tela dela abre
        // 1.12.1: o gráfico mora dentro do Bot e a rede Ethereum dentro do Receber; os comandos antigos caem na aba certa
        val shownTab = when (tab) { WalletTab.GRAFICO -> WalletTab.BOT; WalletTab.ETH -> WalletTab.RECEBER; else -> tab }
        TabBar(shownTab) { WalletBus.tab.value = it }

        if (threats.isNotEmpty()) ShieldBanner(threats, onChanged = { shieldTick++ })

        // conector desligado: um aviso só, no topo, com o atalho
        val missing = remember(tab, tick) { missingFor(tab) }
        if (missing.isNotEmpty()) ConnectorsOff(missing, onApis)

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (tab) {
                WalletTab.SALDO -> BalanceTab(reload, hide, visible, ready = missing.isEmpty(), onChanged = { WalletBus.reload.value += 1 }, scope = scope)
                WalletTab.RECEBER, WalletTab.ETH -> {
                    // card de seleção de rede: Solana (a carteira de sempre), Ethereum ou Base
                    var net by remember(tab) { mutableStateOf(if (tab == WalletTab.ETH) ReceiveNet.ETHEREUM else ReceiveNet.SOLANA) }
                    NetCard("Rede para receber", net) { net = it }
                    val evm = net.evm
                    // 1.100.0: rede Bitcoin, só ver e receber
                    if (net == ReceiveNet.BITCOIN) BtcReceive(onChanged = { WalletBus.reload.value += 1 })
                    else if (evm == null) ReceiveTab(visible, onConnectDrive, onChanged = { WalletBus.reload.value += 1 })
                    else EvmReceive(evm, onChanged = { WalletBus.reload.value += 1 })
                }
                WalletTab.ENVIAR -> {
                    // o mesmo card de rede do Receber; pela Ethereum, pela Base e pela Bitcoin o envio ainda não existe e a tela diz isso
                    var net by remember { mutableStateOf(ReceiveNet.SOLANA) }
                    NetCard("Rede para enviar", net) { net = it }
                    val evm = net.evm
                    if (net == ReceiveNet.BITCOIN) BtcSendSoon()
                    else if (evm == null) SendTab(visible, onChanged = { WalletBus.reload.value += 1 }) else EvmSendSoon(evm)
                }
                WalletTab.TROCAR -> TradeTab(visible, ready = missing.isEmpty(), hide = hide, onChanged = { WalletBus.reload.value += 1 })
                WalletTab.BOT, WalletTab.GRAFICO -> {
                    // o bot em cima e o gráfico do SOL no fim da tela (o gráfico só precisa do conector Mercado)
                    BotTab(visible, ready = missing.isEmpty(), hide = hide, onChanged = { WalletBus.reload.value += 1 })
                    ChartTab(period, reload, visible, ready = remember(tick) { !NetGate.offline() && NetGate.enabled(NetGate.Conn.MERCADO) })
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

/**
 * 1.14.0: aviso do escudo no alto da Wallet. Enquanto houver ameaça, assinar, trocar e ver a frase ficam parados;
 * ver saldo e receber continuam. App que você conhece: libera com a digital (só ela; um app de acessibilidade
 * consegue tocar no botão, mas não passa na sua digital).
 */
@Composable
private fun ShieldBanner(threats: List<com.coffeelabs.monitor.data.Threat>, onChanged: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var note by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxWidth().glass(p, walletShape, elevation = 10.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("🛡 Wallet em modo seguro", style = T.bodyStrong, color = p.bad)
        Text("Assinar, trocar e ver a frase secreta estão parados enquanto isto estiver assim. Ver o saldo e receber continuam.", style = T.small, color = p.muted)
        threats.forEach { t ->
            Text(t.title, style = T.bodyStrong, color = p.text)
            Text(t.detail, style = T.small, color = p.muted)
            if (t.pkg != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val settings = if (t.kind == com.coffeelabs.monitor.data.ThreatKind.ADMIN) android.provider.Settings.ACTION_SECURITY_SETTINGS else android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
                GhostButton(if (t.kind == com.coffeelabs.monitor.data.ThreatKind.ADMIN) "Abrir Segurança" else "Abrir Acessibilidade", Modifier.weight(1f)) {
                    runCatching { ctx.startActivity(android.content.Intent(settings).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                if (t.allowKey != null) GhostButton("Conheço · digital", Modifier.weight(1f)) {
                    val a = ctx.walletActivity()
                    if (a == null) note = "Não consegui pedir a digital agora."
                    else AppLock.promptBiometric(
                        a, "Liberar ${t.title.substringBefore(" pode ").substringBefore(" é ")} na Wallet",
                        onOk = { com.coffeelabs.monitor.guard.WalletShield.allow(ctx, t); note = null; onChanged() },
                        onFail = { why -> note = if (why == AppLock.CANCELED) null else "Não liberei: $why" },
                    )
                }
            }
        }
        note?.let { Text(it, style = T.small, color = p.warn) }
    }
}

/** As cinco abas, do mesmo tamanho, com ícone em cima e o nome embaixo. A escolhida fica clara e mais alta. */
@Composable
private fun TabBar(current: WalletTab, onPick: (WalletTab) -> Unit) {
    if (com.coffeelabs.monitor.ui.kit.Look2.on) {
        val tabs = WalletTab.values().filter { it != WalletTab.GRAFICO && it != WalletTab.ETH }
        com.coffeelabs.monitor.ui.kit.PanelTabs(tabs.map { it.label }, tabs.indexOf(current).coerceAtLeast(0)) { onPick(tabs[it]) }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // Gráfico e ETH não têm aba própria: estão dentro do Bot e do Receber
        WalletTab.values().filter { it != WalletTab.GRAFICO && it != WalletTab.ETH }.forEach { t ->
            val on = t == current
            val tint = if (on) Depth.text else if (t.ready) Depth.muted else Depth.muted.copy(alpha = 0.55f)
            Column(
                Modifier
                    .weight(1f)
                    .height(62.dp)
                    .then(if (on) Modifier.depthRow(tabShape, open = true) else Modifier.depthKey(tabShape))
                    .pressable(label = "Aba ${t.label}") { onPick(t) }
                    .semantics { role = Role.Tab; selected = on }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Icon(t.icon(), contentDescription = null, tint = if (on) Gold else tint, modifier = Modifier.size(18.dp))
                Text(t.label, style = T.label, color = tint, maxLines = 1, textAlign = TextAlign.Center)
                if (!t.ready) Text("fase ${t.phase}", style = T.label, color = Depth.muted.copy(alpha = 0.5f), maxLines = 1)
            }
        }
    }
}

/** Aviso único de conector desligado, com o caminho para ligar. */
@Composable
private fun ConnectorsOff(missing: List<String>, onApis: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().glass(p, walletShape, elevation = 6.dp).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Falta ligar: ${missing.joinToString(" e ")}", style = T.bodyStrong, color = p.warn)
            Text("Fica na aba Conectores, com a digital.", style = T.small, color = p.muted)
        }
        GhostButton("Ligar", onClick = onApis)
    }
}

@Composable
private fun ChartTab(period: WalletPeriod, reload: Int, visible: Boolean, ready: Boolean) {
    val p = LocalPalette.current
    var candles by remember { mutableStateOf<List<Candle>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    // busca ao abrir, ao trocar o período, a cada "atualizar", ao ligar o conector e de minuto em minuto com a tela à vista
    LaunchedEffect(period, reload, visible, ready) {
        if (!visible || !ready) return@LaunchedEffect
        while (true) {
            loading = true
            val got = withContext(Dispatchers.IO) { runCatching { WalletClient.candles(period) } }
            got.onSuccess { candles = it; error = null }.onFailure { error = it.message?.removePrefix("Internet do Hélio: ") ?: "não consegui ler o gráfico" }
            loading = false
            delay(60_000)
        }
    }
    val reading = WalletLogic.read(candles)

    // preço em destaque
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("SOL em dólar", style = T.label, color = p.muted)
        Text(reading?.let { WalletLogic.usd(it.last) } ?: "—", style = T.display, color = p.text)
        reading?.let {
            Text(
                "${WalletLogic.signed(it.changePct)} nas velas de ${period.label}",
                style = T.bodyStrong, color = if (it.changePct >= 0) p.good else p.bad,
            )
        }
    }

    // período: três botões do mesmo tamanho
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WalletPeriod.values().forEach { pr ->
            val on = pr == period
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp)
                    .then(if (on) Modifier.depthRow(tabShape, open = true) else Modifier.depthKey(tabShape))
                    .pressable(label = "Velas de ${pr.label}") { WalletBus.period.value = pr }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Text(pr.label, style = T.bodyStrong, color = if (on) Depth.text else Depth.muted)
            }
        }
    }

    error?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, style = T.small, color = p.warn) }
    if (candles.isEmpty()) {
        Text(
            when {
                !ready -> "Ligue o conector Mercado para ver as velas."
                loading -> "Lendo as velas da Coinbase…"
                else -> "Sem velas ainda."
            },
            style = T.small, color = p.muted,
        )
        return
    }
    Column(
        Modifier.fillMaxWidth().glass(p, walletShape, elevation = 10.dp).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CandleChart(candles, Modifier.fillMaxWidth().height(230.dp), up = p.good, down = p.bad, grid = p.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("— média 20", style = T.small, color = Gold)
            Text("— média 50", style = T.small, color = Sky)
        }
        Text("RSI 14 (30 e 70)", style = T.label, color = p.muted)
        RsiChart(candles, Modifier.fillMaxWidth().height(64.dp), line = p.text, zone = p.muted)
    }
    // a leitura do Hélio, num balão só
    reading?.let {
        Column(
            Modifier.fillMaxWidth().glass(p, walletShape, elevation = 6.dp).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Leitura do Hélio", style = T.label, color = p.muted)
            Text(WalletLogic.speak(period, it), style = T.body, color = p.text)
            Text("É o que já aconteceu, não previsão.", style = T.small, color = p.muted)
        }
    }
}

@Composable
private fun CandleChart(all: List<Candle>, modifier: Modifier, up: Color, down: Color, grid: Color) {
    val closes = all.map { it.close }
    val s20 = WalletLogic.sma(closes, 20)
    val s50 = WalletLogic.sma(closes, 50)
    val from = (all.size - SHOWN).coerceAtLeast(0)
    val shown = all.subList(from, all.size)
    val lines20 = s20.subList(from, all.size)
    val lines50 = s50.subList(from, all.size)
    val lo = (shown.map { it.low } + lines20.filterNotNull() + lines50.filterNotNull()).min()
    val hi = (shown.map { it.high } + lines20.filterNotNull() + lines50.filterNotNull()).max()
    val label = "Gráfico de velas do SOL: de ${WalletLogic.usd(shown.first().close)} para ${WalletLogic.usd(shown.last().close)}"
    Canvas(modifier.semantics { contentDescription = label }) {
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(v: Double) = (size.height * (1 - (v - lo) / span)).toFloat()
        val step = size.width / shown.size
        val body = (step * 0.62f).coerceAtLeast(1.5f)
        // três linhas de referência
        for (k in 1..3) {
            val gy = size.height * k / 4f
            drawLine(grid.copy(alpha = 0.18f), Offset(0f, gy), Offset(size.width, gy), 0.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        }
        shown.forEachIndexed { i, c ->
            val cx = step * i + step / 2f
            val col = if (c.close >= c.open) up else down
            drawLine(col.copy(alpha = 0.85f), Offset(cx, y(c.high)), Offset(cx, y(c.low)), 1.dp.toPx())
            val top = y(maxOf(c.open, c.close))
            val h = (y(minOf(c.open, c.close)) - top).coerceAtLeast(1.dp.toPx())
            drawRect(col, Offset(cx - body / 2f, top), Size(body, h))
        }
        fun line(values: List<Double?>, color: Color) {
            val path = Path()
            var started = false
            values.forEachIndexed { i, v ->
                if (v == null) return@forEachIndexed
                val pt = Offset(step * i + step / 2f, y(v))
                if (!started) { path.moveTo(pt.x, pt.y); started = true } else path.lineTo(pt.x, pt.y)
            }
            if (started) drawPath(path, color, style = Stroke(1.6.dp.toPx()))
        }
        line(lines50, Sky)
        line(lines20, Gold)
    }
}

/** RSI de 14 com as faixas de 30 e 70. */
@Composable
private fun RsiChart(all: List<Candle>, modifier: Modifier, line: Color, zone: Color) {
    val r = WalletLogic.rsi(all.map { it.close })
    val from = (all.size - SHOWN).coerceAtLeast(0)
    val shown = r.subList(from, r.size)
    val last = shown.lastOrNull { it != null }
    Canvas(modifier.semantics { contentDescription = "RSI de 14: ${last?.let { WalletLogic.one(it) } ?: "sem dado"}" }) {
        fun y(v: Double) = (size.height * (1 - v / 100.0)).toFloat()
        for (lvl in listOf(30.0, 70.0)) {
            drawLine(zone.copy(alpha = 0.35f), Offset(0f, y(lvl)), Offset(size.width, y(lvl)), 0.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)))
        }
        val step = size.width / shown.size.coerceAtLeast(1)
        val path = Path()
        var started = false
        shown.forEachIndexed { i, v ->
            if (v == null) return@forEachIndexed
            val pt = Offset(step * i + step / 2f, y(v))
            if (!started) { path.moveTo(pt.x, pt.y); started = true } else path.lineTo(pt.x, pt.y)
        }
        if (started) drawPath(path, line.copy(alpha = 0.9f), style = Stroke(1.4.dp.toPx()))
    }
}


@Composable
private fun BalanceTab(
    reload: Int,
    hide: Boolean,
    visible: Boolean,
    ready: Boolean,
    onChanged: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val p = LocalPalette.current
    var list by remember { mutableStateOf<List<WatchedAddress>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var balances by remember { mutableStateOf<Map<String, WalletBalance>>(emptyMap()) }
    var prices by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var priceNote by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    var own by remember { mutableStateOf<String?>(null) }
    val extrato by WalletBus.extrato.collectAsState()
    val evmExtrato by WalletBus.evmExtrato.collectAsState()

    LaunchedEffect(reload, visible, ready) {
        if (!visible) return@LaunchedEffect
        own = withContext(Dispatchers.IO) { com.coffeelabs.monitor.store.SeedVault.address() }
        list = withContext(Dispatchers.IO) {
            // a sua carteira (1.2.0) aparece primeiro, sem o botão de tirar
            listOfNotNull(own?.let { WatchedAddress(it, OWN_NICK) }) + WalletStore.watched().filter { it.address != own }
        }
        loaded = true
        if (list.isEmpty()) { balances = emptyMap(); error = null; return@LaunchedEffect }
        loading = true
        val got = HashMap<String, WalletBalance>()
        var firstError: String? = null
        withContext(Dispatchers.IO) {
            for (w in list) runCatching { WalletClient.balance(w.address) }
                .onSuccess { got[w.address] = it }
                .onFailure { if (firstError == null) firstError = it.message?.removePrefix("Internet do Hélio: ") ?: "não consegui ler o saldo" }
        }
        balances = got
        error = firstError
        // o que você já viu na tela não vira aviso de "chegou cripto" depois
        own?.let { o -> got[o]?.let { com.coffeelabs.monitor.store.WalletWatch.seen(ctx, it) } }
        prices = withContext(Dispatchers.IO) { runCatching { WalletClient.pricesBrl() }.getOrNull() }
        priceNote = if (prices == null) "Sem cotação em reais agora." else null
        loading = false
    }

    // lista vazia: o formulário já vem aberto, com a explicação
    if (loaded && list.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().glass(p, walletShape, elevation = 10.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Nenhum endereço ainda", style = T.bodyStrong, color = p.text)
            Text("Cole o endereço público de uma carteira Solana (Phantom, Solflare…) e eu mostro o SOL e o USDC dela. Só leitura: daqui não sai nada.", style = T.small, color = p.muted)
        }
        AddForm(scope, onDone = onChanged, onCancel = null)
        return
    }

    val mask = "•••••"
    val total = WalletLogic.totalBrl(list.mapNotNull { balances[it.address] }, prices?.first, prices?.second)
    // 2.1.0: no layout padrão o total mora no alto do painel (só na memória; some quando tranca)
    LaunchedEffect(total) { WalletBus.total.value = total?.let { WalletLogic.brl(it) } }
    if (com.coffeelabs.monitor.ui.kit.Look2.on) Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (loading) Text("Lendo a rede Solana…", style = T.small, color = p.muted)
        priceNote?.let { Text(it, style = T.small, color = p.muted) }
        error?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, style = T.small, color = p.warn) }
    } else Column(
        Modifier.fillMaxWidth().glass(p, walletShape, elevation = 10.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Total em reais", style = T.label, color = p.muted)
        Text(if (hide) mask else total?.let { WalletLogic.brl(it) } ?: "—", style = T.display, color = p.text)
        val sol = list.mapNotNull { balances[it.address]?.sol }.sum()
        val usdc = list.mapNotNull { balances[it.address]?.usdc }.sum()
        Text(if (hide) mask else "${WalletLogic.sol(sol)} · ${WalletLogic.usdc(usdc)}", style = T.body, color = p.muted)
        if (loading) Text("Lendo a rede Solana…", style = T.small, color = p.muted)
        priceNote?.let { Text(it, style = T.small, color = p.muted) }
        error?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, style = T.small, color = p.warn) }
    }

    // 1.3.1: a sua carteira por moeda, com o extrato embaixo; os outros endereços ficam à parte
    own?.let { o ->
        val b = balances[o]
        Text("Minha carteira", style = T.label, color = p.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        Column(
            Modifier.fillMaxWidth().glass(p, walletShape, elevation = 8.dp).padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            com.coffeelabs.monitor.data.SendAsset.values().forEach { a ->
                val on = a == extrato && evmExtrato == null
                val units = when (a) {
                    com.coffeelabs.monitor.data.SendAsset.SOL -> b?.let { WalletLogic.sol(it.sol) }
                    com.coffeelabs.monitor.data.SendAsset.USDC -> b?.let { WalletLogic.usdc(it.usdc) }
                    com.coffeelabs.monitor.data.SendAsset.USDT -> b?.let { WalletLogic.usdt(it.usdt) }
                }
                // 1.85.0: o USDT vale o mesmo dólar do USDC
                val brl = b?.let { bb -> prices?.let { (s, u) -> when (a) { com.coffeelabs.monitor.data.SendAsset.SOL -> bb.sol * s; com.coffeelabs.monitor.data.SendAsset.USDC -> bb.usdc * u; com.coffeelabs.monitor.data.SendAsset.USDT -> bb.usdt * u } } }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .then(if (on) Modifier.depthRow(tabShape, open = true) else Modifier)
                        .pressable(label = "Extrato de ${a.label}") { WalletBus.extrato.value = a; WalletBus.evmExtrato.value = null }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoinBadge(when (a) { com.coffeelabs.monitor.data.SendAsset.SOL -> Coin.SOL; com.coffeelabs.monitor.data.SendAsset.USDC -> Coin.USDC; com.coffeelabs.monitor.data.SendAsset.USDT -> Coin.USDT }, ReceiveNet.SOLANA)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(a.label, style = T.bodyStrong, color = if (on) Depth.text else p.text)
                        Text("Solana", style = T.small, color = if (on) Depth.muted else p.muted)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(if (hide) mask else units ?: "—", style = T.bodyStrong, color = if (on) Depth.text else p.text)
                        Text(if (hide) mask else brl?.let { WalletLogic.brl(it) } ?: "", style = T.small, color = if (on) Depth.muted else p.muted)
                    }
                }
            }
            // 1.12.1: ETH e USDC da Ethereum e da Base na mesma lista, depois do SOL e do USDC da Solana
            EvmRows(visible, hide, reload, picked = evmExtrato) { WalletBus.evmExtrato.value = it }
            // 1.100.0: BTC da rede Bitcoin, no fim da mesma lista (sem extrato nesta fase)
            BtcRow(visible, hide, reload)
        }
        // 1.16.0: subcarteiras (saldo separado e o dinheiro de cada bot aprovado), antes do extrato
        SubWalletsSection(visible, hide, reload, onChanged = onChanged)
        // o extrato da moeda tocada: Solana ou (1.12.2) Ethereum/Base
        val ev = evmExtrato
        if (ev != null) EvmHistorySection(ev.first, ev.second, hide, visible, reload) else HistorySection(o, extrato, hide, visible, reload)
    }

    val others = list.count { it.address != own }
    if (others > 0) Text("Outros endereços que você olha ($others)", style = T.label, color = p.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
    list.filter { it.address != own }.forEach { w ->
        val b = balances[w.address]
        val asking = confirmRemove == w.address
        Column(
            Modifier.fillMaxWidth().glass(p, walletShape, elevation = 6.dp).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(w.nick, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(WalletLogic.short(w.address), style = T.small, color = p.muted)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (hide) mask else b?.let { WalletLogic.sol(it.sol) } ?: "—", style = T.bodyStrong, color = p.text)
                    Text(if (hide) mask else b?.let { WalletLogic.usdc(it.usdc) } ?: "sem leitura", style = T.small, color = p.muted)
                }
                if (w.address == own) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Icon(Ic.wallet, contentDescription = "Sua carteira", tint = Gold, modifier = Modifier.size(16.dp))
                } else Box(
                    Modifier.size(44.dp).pressable(label = "Tirar ${w.nick}") { confirmRemove = if (asking) null else w.address },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.close, contentDescription = null, tint = p.muted, modifier = Modifier.size(16.dp)) }
            }
            // tirar pede confirmação (um toque à toa não some com o endereço)
            if (asking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Parar de olhar este endereço?", style = T.small, color = p.text, modifier = Modifier.weight(1f))
                GhostButton("Não") { confirmRemove = null }
                GhostButton("Tirar", color = p.bad) {
                    confirmRemove = null
                    scope.launch { withContext(Dispatchers.IO) { WalletStore.remove(w.address) }; onChanged() }
                }
            }
        }
    }

    if (adding) AddForm(scope, onDone = { adding = false; onChanged() }, onCancel = { adding = false })
    else if (others < WalletLogic.MAX_WATCHED) GhostButton("+ Olhar outro endereço", Modifier.fillMaxWidth()) { adding = true }
}

/** Pôr endereço: só o público (nada de semente ou chave privada nesta fase). */
@Composable
private fun AddForm(scope: kotlinx.coroutines.CoroutineScope, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    val p = LocalPalette.current
    var addr by remember { mutableStateOf("") }
    var nick by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxWidth().glass(p, walletShape, elevation = 6.dp).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Olhar um endereço Solana", style = T.bodyStrong, color = p.text)
        Field(addr, "Endereço público") {
            // frase secreta colada por engano: apaga na hora (não fica nem no campo)
            if (WalletLogic.looksLikeSeed(it)) { addr = ""; note = "Isso parece a frase secreta. Apaguei do campo: aqui só entra endereço público." }
            else { addr = it.trim(); note = null }
        }
        Field(nick, "Apelido (opcional)") { nick = it.take(WalletLogic.MAX_NICK) }
        note?.let { Text(it, style = T.small, color = p.bad) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            onCancel?.let { GhostButton("Cancelar", Modifier.weight(1f), onClick = it) }
            PrimaryButton("Olhar", Modifier.weight(1f), enabled = addr.isNotBlank()) {
                scope.launch {
                    val why = withContext(Dispatchers.IO) { WalletStore.add(addr, nick) }
                    note = why
                    if (why == null) { addr = ""; nick = ""; onDone() }
                }
            }
        }
        Text("Nunca cole a frase secreta aqui.", style = T.small, color = p.muted)
    }
}

@Composable
private fun Field(value: String, hint: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = T.body.copy(color = p.text),
        cursorBrush = SolidColor(Gold),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().glass(p, RoundedCornerShape(14.dp), elevation = 2.dp).padding(horizontal = 12.dp, vertical = 12.dp),
        decorationBox = { inner -> if (value.isEmpty()) Text(hint, style = T.body, color = p.muted); inner() },
    )
}
