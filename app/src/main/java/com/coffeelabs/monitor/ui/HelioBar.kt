package com.coffeelabs.monitor.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.coffeelabs.monitor.control.BudsLogic
import com.coffeelabs.monitor.control.BudsWatch
import com.coffeelabs.monitor.ui.theme.Grotesk
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.guard.HelioFirewall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Altura da faixa de cima (onde ficava a barra do Android). Fica igual com a barra escondida, para nenhuma tela
 * subir para baixo da câmera: é nesta faixa que a barra do Hélio aparece (1.63.0).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun helioTopInset(): Dp {
    val bar = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val hole = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    return max(bar, hole)
}

/** Troca do statusBarsPadding(): o mesmo espaço em cima, com a barra do Android à mostra ou não. */
fun Modifier.helioTopPadding(): Modifier = composed { padding(top = helioTopInset()) }

internal val BarInk = Color(0xFFF4F7FC)
internal val BarLow = Color(0xFFFF6B5E)
private val BarShade = Shadow(Color(0x73000000), Offset(0f, 1f), 3f)

/**
 * A barra do Hélio (1.63.0), no lugar da barra de cima do Android enquanto o Hélio está aberto: hora no canto de cima à
 * esquerda com o firewall logo ao lado (escudo e quantos apps estão sem internet); à direita a rede e a bateria em
 * pílula (1.69.0). Tocar na pílula abre o cartão "Baterias" (celular e fones); um ponto vermelho nela avisa bateria
 * baixa. O resto é só para ver, e puxar de cima ainda mostra a barra do Android por um instante.
 * Lê só o que o próprio celular informa (relógio, bateria, tipo de rede, estado do firewall do Hélio); nada é guardado.
 * Com o Hélio trancado ([showGuard] falso) o firewall não aparece e a pílula não abre o cartão (nomes dos fones ficam escondidos).
 */
@Composable
fun HelioBar(modifier: Modifier = Modifier, showGuard: Boolean = true) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val height = helioTopInset()
    if (height < 8.dp) return

    // hora: acerta no começo de cada minuto
    var clock by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val c = Calendar.getInstance()
            clock = HelioBarLogic.clock(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), DateFormat.is24HourFormat(app))
            delay((60 - c.get(Calendar.SECOND)) * 1000L + 50L)
        }
    }

    // bateria: o aviso "fixo" do Android traz o valor na hora e depois cada mudança
    var battery by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val rx = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, i: Intent?) {
                i ?: return
                battery = HelioBarLogic.battery(i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), i.getIntExtra(BatteryManager.EXTRA_SCALE, -1))
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        runCatching { androidx.core.content.ContextCompat.registerReceiver(app, rx, IntentFilter(Intent.ACTION_BATTERY_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)?.let { rx.onReceive(app, it) } }
        onDispose { runCatching { app.unregisterReceiver(rx) } }
    }

    // rede: Wi-Fi, dados ou nada (só o tipo; o nome da rede não é lido)
    var net by remember { mutableStateOf(HelioBarLogic.Net.NADA) }
    DisposableEffect(Unit) {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        fun kind(caps: NetworkCapabilities?): HelioBarLogic.Net = when {
            caps == null -> HelioBarLogic.Net.NADA
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> HelioBarLogic.Net.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> HelioBarLogic.Net.DADOS
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> HelioBarLogic.Net.DADOS
            else -> HelioBarLogic.Net.NADA
        }
        // a VPN do firewall do Hélio fica por cima: o tipo de verdade vem das redes que não são VPN
        fun scan() {
            val all = runCatching { cm?.allNetworks?.mapNotNull { cm.getNetworkCapabilities(it) } }.getOrNull().orEmpty()
                .filter { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
            net = when {
                all.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } -> HelioBarLogic.Net.WIFI
                all.isNotEmpty() -> kind(all.first())
                else -> HelioBarLogic.Net.NADA
            }
        }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = scan()
            override fun onLost(network: Network) = scan()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = scan()
        }
        runCatching { scan(); cm?.registerDefaultNetworkCallback(cb) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(cb) } }
    }

    // firewall do Hélio: ligado, quantos apps barrados, bloqueio geral (confere a cada 5 s, só lendo o estado guardado)
    var fw by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            fw = withContext(Dispatchers.IO) {
                runCatching {
                    // o mesmo número do aviso fixo do firewall (o que está valendo agora)
                    val blocked = HelioFirewall.shownFull.takeIf { HelioFirewall.running && it >= 0 }
                        ?: HelioFirewall.blocked(app).count { it != app.packageName }
                    HelioBarLogic.firewall(HelioFirewall.running, HelioFirewall.total(app), blocked)
                }.getOrNull()
            }
            delay(5_000L)
        }
    }

    // 1.69.0: fones conectados (para o cartão Baterias e o ponto vermelho)
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { BudsWatch.start(app) } } }
    val buds by BudsWatch.buds.collectAsState()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(showGuard) { if (!showGuard) open = false }

    val low = HelioBarLogic.low(battery, charging)
    val rows = BudsLogic.rows(battery, charging, buds)
    val alert = rows.any { it.low }
    val spoken = HelioBarLogic.spoken(clock, battery, charging, net, fw?.takeIf { showGuard })
    // 1.69.0: uma letra só (a Space Grotesk do Hélio), tudo do mesmo tamanho e números alinhados
    val text = TextStyle(
        color = BarInk, fontFamily = Grotesk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", shadow = BarShade,
        // 1.70.1: sem o respiro da fonte em cima e embaixo, para o texto ficar na mesma linha dos ícones
        lineHeight = 14.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            // 1.64.0: sombra suave atrás da barra, para a hora e os ícones lerem bem em qualquer cenário (sem faixa marcada)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.30f), Color.Black.copy(alpha = 0.12f), Color.Transparent), startY = 0f, endY = size.height * 1.6f),
                    size = Size(size.width, size.height * 1.6f),
                )
            },
    ) {
        Row(
            Modifier.fillMaxWidth().align(Alignment.Center).padding(start = 22.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // hora e, logo ao lado, o firewall (1.69.0: perto da hora)
            // 1.72.0: a hora é um botão: abre o calendário
            ClockButton(clock, spoken, text, max(height, 40.dp))
            // 1.72.0: o escudo é um botão: abre o pop-up dos apps do firewall (On e Off)
            fw?.takeIf { showGuard }?.let { f -> FirewallButton(f, text, max(height, 40.dp)) }
            Box(Modifier.weight(1f))
            NetMark(net)
            Box(Modifier.width(4.dp))
            if (battery >= 0) {
                // a pílula é um botão: abre o cartão com todas as baterias (com o Hélio trancado, só mostra)
                Box(
                    Modifier
                        .padding(start = 6.dp)
                        .height(max(height, 40.dp))
                        .widthIn(min = 48.dp)
                        .then(
                            if (showGuard) Modifier.clickable(role = Role.Button, onClickLabel = if (open) "fechar baterias" else "abrir baterias") { open = !open }
                            else Modifier,
                        )
                        .semantics { contentDescription = if (showGuard) BudsLogic.spoken(rows, open) else "bateria $battery%" },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    BatteryPill(battery, charging, low, alert && showGuard, text)
                    if (open && showGuard) BatteryPanel(rows, BudsWatch.allowed(app), text, max(height, 40.dp)) { open = false }
                }
            }
        }
    }
}

internal val BarDark = Color(0xFF0B0A1A)
internal val BarCharge = Color(0xFF7CE0A3)

/**
 * A bateria do celular (1.70.1): o número ao lado, no mesmo tamanho da hora, e o desenho da bateria nítido, da mesma
 * altura do escudo e do Wi-Fi (o número dentro da pílula ficava borrado sobre a carga). Um ponto vermelho piscando no
 * canto quando algo está com bateria baixa.
 */
@Composable
private fun BatteryPill(percent: Int, charging: Boolean, low: Boolean, alert: Boolean, text: TextStyle) {
    val fill by animateFloatAsState(percent.coerceIn(0, 100) / 100f, tween(600), label = "pilula")
    val color = when { low -> BarLow; charging -> BarCharge; else -> BarInk }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$percent%", style = text.copy(color = if (low) BarLow else BarInk))
        Box(Modifier.width(6.dp))
        Box(Modifier.size(width = 25.dp, height = GLYPH)) {
            Canvas(Modifier.fillMaxSize()) {
                val st = 1.4.dp.toPx()
                val nub = 2.dp.toPx()
                val bodyW = size.width - nub - 1.dp.toPx()
                val h = size.height
                val r = h * 0.32f
                // contorno
                drawRoundRect(BarInk.copy(alpha = 0.9f), topLeft = Offset(st / 2, st / 2), size = Size(bodyW - st, h - st), cornerRadius = CornerRadius(r), style = Stroke(st))
                // polo
                drawRoundRect(BarInk.copy(alpha = 0.9f), topLeft = Offset(bodyW + 1.dp.toPx() - st / 2, h * 0.32f), size = Size(nub, h * 0.36f), cornerRadius = CornerRadius(nub / 2))
                // carga, com folga do contorno
                val gap = st + 1.2.dp.toPx()
                val innerW = bodyW - st - gap * 2 + st
                val w = (innerW * fill).coerceAtLeast(if (fill > 0f) 1.5.dp.toPx() else 0f)
                if (w > 0f) drawRoundRect(color, topLeft = Offset(gap, gap), size = Size(w, h - gap * 2), cornerRadius = CornerRadius(r * 0.5f))
                if (charging) {
                    val cx = bodyW / 2f
                    val bolt = Path().apply {
                        moveTo(cx + h * 0.10f, h * 0.10f)
                        lineTo(cx - h * 0.24f, h * 0.56f)
                        lineTo(cx - h * 0.02f, h * 0.56f)
                        lineTo(cx - h * 0.10f, h * 0.90f)
                        lineTo(cx + h * 0.24f, h * 0.44f)
                        lineTo(cx + h * 0.02f, h * 0.44f)
                        close()
                    }
                    drawPath(bolt, BarDark)
                }
            }
            if (alert) {
                val pulse = rememberInfiniteTransition(label = "ponto")
                val s by pulse.animateFloat(1f, 1.35f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "ponto-escala")
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-4).dp)
                        .size(8.dp)
                        .graphicsLayer { scaleX = s; scaleY = s }
                        .clip(CircleShape)
                        .background(BarDark.copy(alpha = 0.7f))
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(BarLow),
                )
            }
        }
    }
}

/** Altura comum dos desenhos da barra (escudo, Wi-Fi e bateria), igual à altura das letras da hora. */
private val GLYPH = 13.dp

/** O cartão "Baterias": celular, cada fone (lados e estojo quando o fone informa), com barrinha. Toque fora fecha. */
@Composable
private fun BatteryPanel(rows: List<BudsLogic.Row>, btAllowed: Boolean, text: TextStyle, anchor: Dp, onClose: () -> Unit) {
    val density = LocalDensity.current
    val dy = with(density) { (anchor - 4.dp).roundToPx() }
    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    Popup(
        alignment = Alignment.TopEnd,
        offset = IntOffset(0, dy),
        onDismissRequest = onClose,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = shown,
            enter = fadeIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(180))) + scaleIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(260)), initialScale = 0.85f, transformOrigin = TransformOrigin(1f, 0f)),
        ) {
            Column(
                Modifier
                    .padding(end = 2.dp)
                    .width(262.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF0100E22))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
            ) {
                val plain = text.copy(shadow = null)
                Text("BATERIAS", style = plain.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp, color = Color(0xFFA9A4BE)))
                Box(Modifier.height(6.dp))
                rows.forEach { r -> BatteryRow(r, plain) }
                if (rows.none { it.kind != BudsLogic.Kind.PHONE }) {
                    Text(
                        if (btAllowed) "Nenhum fone conectado" else "Fones: falta a permissão de Bluetooth",
                        Modifier.padding(top = 6.dp, bottom = 4.dp),
                        style = plain.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color(0xFFA9A4BE)),
                    )
                }
            }
        }
    }
}

@Composable
private fun BatteryRow(r: BudsLogic.Row, text: TextStyle) {
    if (r.kind == BudsLogic.Kind.BUD) { BudRow(r, text); return }
    val faded = r.inCase || r.percent < 0
    val ink = if (faded) Color(0xFFA9A4BE) else BarInk
    val color = when { r.low -> BarLow; faded -> Color(0xFF8F8AA6); r.charging -> BarCharge; else -> BarInk }
    val fill by animateFloatAsState(if (faded) 0f else r.percent.coerceIn(0, 100) / 100f, tween(600), label = "linha")
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        KindMark(r.kind, ink)
        Box(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.name, Modifier.weight(1f), style = text.copy(color = ink, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(r.text, style = text.copy(color = color))
            }
            Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(BarInk.copy(alpha = 0.14f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fill).clip(RoundedCornerShape(2.dp)).background(color))
            }
        }
    }
}

/**
 * Fone: o nome em cima e uma barra única embaixo, dividida no meio (sem traço): a metade da esquerda esvazia para a
 * esquerda e a da direita para a direita. 1.72.0: embaixo da barra, "Esquerdo 80%" e "Direito 75%" nas pontas. Fone
 * que manda um número só repete o número nos dois lados e avisa que é um número para os dois.
 */
@Composable
private fun BudRow(r: BudsLogic.Row, text: TextStyle) {
    val (l, rr) = r.halves
    val fl by animateFloatAsState(l, tween(600), label = "esquerdo")
    val fr by animateFloatAsState(rr, tween(600), label = "direito")
    fun tone(v: Int) = when { v < 0 -> Color(0xFF8F8AA6); v <= BudsLogic.LOW -> BarLow; else -> BarInk }
    val lc = tone(if (r.split) r.left else r.percent)
    val rc = tone(if (r.split) r.right else r.percent)
    val small = text.copy(fontSize = 12.sp, lineHeight = 12.sp)
    val grey = Color(0xFFA9A4BE)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 1.dp)) { KindMark(r.kind, BarInk) }
        Box(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name, style = text.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Canvas(Modifier.padding(top = 8.dp).fillMaxWidth().height(5.dp)) {
                val h = size.height
                val mid = size.width / 2f
                val gap = 1.dp.toPx()
                val half = mid - gap
                val cr = CornerRadius(h / 2f)
                drawRoundRect(BarInk.copy(alpha = 0.14f), size = size, cornerRadius = cr)
                val wl = half * fl
                val wr = half * fr
                if (wl > 0f) drawRoundRect(lc, topLeft = Offset(mid - gap - wl, 0f), size = Size(wl, h), cornerRadius = cr)
                if (wr > 0f) drawRoundRect(rc, topLeft = Offset(mid + gap, 0f), size = Size(wr, h), cornerRadius = cr)
            }
            Row(Modifier.padding(top = 6.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Esquerdo ", style = small.copy(color = grey, fontWeight = FontWeight.Medium))
                Text(r.sideText(true), style = small.copy(color = lc))
                Box(Modifier.weight(1f))
                Text("Direito ", style = small.copy(color = grey, fontWeight = FontWeight.Medium))
                Text(r.sideText(false), style = small.copy(color = rc))
            }
            if (r.single) Text(
                "o fone manda um número só para os dois lados",
                Modifier.padding(top = 5.dp),
                style = small.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, color = grey.copy(alpha = 0.75f)),
            )
        }
    }
}

/** Ícone da linha: celular, fone ou estojo, em traço. */
@Composable
private fun KindMark(kind: BudsLogic.Kind, color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val st = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
        when (kind) {
            BudsLogic.Kind.PHONE -> {
                drawRoundRect(color, topLeft = Offset(w * 0.27f, h * 0.08f), size = Size(w * 0.46f, h * 0.84f), cornerRadius = CornerRadius(w * 0.12f), style = st)
                drawLine(color, Offset(w * 0.44f, h * 0.78f), Offset(w * 0.56f, h * 0.78f), strokeWidth = st.width, cap = StrokeCap.Round)
            }
            BudsLogic.Kind.BUD -> {
                val p = Path().apply {
                    moveTo(w * 0.36f, h * 0.18f)
                    cubicTo(w * 0.62f, h * 0.12f, w * 0.78f, h * 0.3f, w * 0.74f, h * 0.48f)
                    cubicTo(w * 0.7f, h * 0.6f, w * 0.56f, h * 0.6f, w * 0.5f, h * 0.6f)
                    lineTo(w * 0.5f, h * 0.84f)
                    cubicTo(w * 0.5f, h * 0.94f, w * 0.3f, h * 0.94f, w * 0.3f, h * 0.84f)
                    lineTo(w * 0.3f, h * 0.38f)
                    cubicTo(w * 0.3f, h * 0.28f, w * 0.32f, h * 0.2f, w * 0.36f, h * 0.18f)
                    close()
                }
                drawPath(p, color, style = st)
            }
            BudsLogic.Kind.CASE -> {
                drawRoundRect(color, topLeft = Offset(w * 0.12f, h * 0.26f), size = Size(w * 0.76f, h * 0.54f), cornerRadius = CornerRadius(h * 0.25f), style = st)
                drawLine(color, Offset(w * 0.14f, h * 0.46f), Offset(w * 0.86f, h * 0.46f), strokeWidth = st.width)
            }
        }
    }
}

/** Escudo do firewall, em traço. */
@Composable
internal fun ShieldMark(color: Color) {
    Canvas(Modifier.size(width = 12.dp, height = GLYPH)) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.5f, h * 0.04f)
            lineTo(w * 0.9f, h * 0.2f)
            lineTo(w * 0.9f, h * 0.5f)
            cubicTo(w * 0.9f, h * 0.76f, w * 0.72f, h * 0.9f, w * 0.5f, h * 0.97f)
            cubicTo(w * 0.28f, h * 0.9f, w * 0.1f, h * 0.76f, w * 0.1f, h * 0.5f)
            lineTo(w * 0.1f, h * 0.2f)
            close()
        }
        drawPath(p, color, style = Stroke(width = 1.6.dp.toPx()))
    }
}

/** Wi-Fi em arcos; dados em barrinhas; sem internet, o Wi-Fi apagado com um traço. */
@Composable
private fun NetMark(net: HelioBarLogic.Net) {
    Canvas(Modifier.size(width = 17.dp, height = GLYPH)) {
        val w = size.width
        val h = size.height
        when (net) {
            HelioBarLogic.Net.DADOS -> {
                val bw = w / 6f
                for (i in 0 until 4) {
                    val bh = h * (0.3f + 0.22f * i)
                    drawRoundRect(BarInk, topLeft = Offset(i * bw * 1.5f + bw * 0.3f, h - bh), size = Size(bw, bh), cornerRadius = CornerRadius(bw / 3f))
                }
            }
            else -> {
                val ink = if (net == HelioBarLogic.Net.WIFI) BarInk else BarInk.copy(alpha = 0.45f)
                val c = Offset(w / 2f, h * 0.92f)
                val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
                for (i in 1..3) {
                    val r = h * 0.29f * i
                    drawArc(ink, startAngle = 225f, sweepAngle = 90f, useCenter = false, topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2, r * 2), style = stroke)
                }
                drawCircle(ink, radius = 1.3.dp.toPx(), center = c)
                if (net == HelioBarLogic.Net.NADA) drawLine(BarInk, Offset(w * 0.15f, h * 0.1f), Offset(w * 0.85f, h * 0.9f), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}
