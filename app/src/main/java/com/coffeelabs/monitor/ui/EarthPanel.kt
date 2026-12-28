package com.coffeelabs.monitor.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.assistant.ChatMessage
import com.coffeelabs.monitor.assistant.EarthBus
import com.coffeelabs.monitor.assistant.EarthSkill
import com.coffeelabs.monitor.data.EarthPlaces
import com.coffeelabs.monitor.ui.kit.EarthGpu
import com.coffeelabs.monitor.ui.kit.EarthLogic
import com.coffeelabs.monitor.ui.kit.EarthMosaic
import com.coffeelabs.monitor.ui.kit.EarthMosaicGpu
import com.coffeelabs.monitor.ui.kit.EarthMotion
import com.coffeelabs.monitor.ui.kit.EarthTiles
import com.coffeelabs.monitor.ui.kit.Orb
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt

/** A Terra do chat Earth (2.5.0): vive fora da tela, para abrir ou fechar o Fold (que recria a tela) não perder o lugar. */
internal object EarthView {
    val motion = EarthMotion()
    /** O Hélio de corpo inteiro do chat Earth (1.2.0; desde a 1.4.0, de prontidão num canto). */
    val helio = com.coffeelabs.monitor.ui.kit.EarthHelio()

    /** Muda a cada quadro novo: quem desenha lê isto. */
    val frame = mutableIntStateOf(0)
    /** Centro da Terra na tela (px, na raiz) e o raio com zoom 1. */
    var center by mutableStateOf(Offset.Unspecified)
    var r0 by mutableFloatStateOf(0f)
    /** Para onde a esfera do Hélio vai quando ele fala (px, na raiz). */
    var talkAt by mutableStateOf(Offset.Unspecified)

    /** O que o Hélio está dizendo no balão ("" = nada) e o passo da aula (-1 = fora dela). */
    var speech by mutableStateOf("")
    var more by mutableStateOf(false)
    var step by mutableIntStateOf(-1)
    /** Muda a cada fala, para o balão contar o tempo de novo. */
    var said by mutableIntStateOf(0)

    fun bump() { frame.intValue++ }

    /** Lê os estados uma vez no começo do app (ver StateWarmup). */
    fun warm() { frame.intValue; center; r0; talkAt; speech; more; step; said }

    fun say(text: String, long: Boolean = false) { step = -1; speech = text; more = long; said++ }
    fun quiet() { step = -1; speech = ""; more = false }

    private val done = HashSet<Gesture>()

    fun lesson() { done.clear(); more = false; step = 0; speech = EarthLesson.TEXT[0] }

    /** Um gesto feito: a aula anda; fora dela, a fala do Hélio sai da frente. Devolve o passo novo, ou -1 se nada mudou. */
    fun did(g: Gesture): Int {
        done += g
        if (step < 0) { if (speech.isNotEmpty()) quiet(); return -1 }
        return EarthLesson.next(step, g, done).also { if (it >= 0) { step = it; speech = EarthLesson.TEXT[it] } }
    }
}

internal enum class Gesture { TURN, ZOOM, TAP }

/** A aula do Hélio em 4 passos: cada gesto feito passa para o próximo (e pula o que você já fez). */
internal object EarthLesson {
    val TEXT = listOf(
        "Oi! Eu te mostro como usar. Arraste um dedo e a Terra gira.",
        "Isso! Agora abra dois dedos para chegar perto.",
        "Boa. Dê dois toques numa cidade e eu te levo até lá.",
        "Dá também para só me pedir. Toque num exemplo, ou escreva ou fale aqui embaixo.",
    )

    fun next(step: Int, g: Gesture, done: Set<Gesture>): Int {
        if (step !in 0..2 || Gesture.entries[step] != g) return -1
        var n = step + 1
        while (n < 3 && Gesture.entries[n] in done) n++
        return n
    }
}

private val gpuThread = Executors.newSingleThreadExecutor { r -> Thread(r, "helio-terra").apply { isDaemon = true } }.asCoroutineDispatcher()

private val Glass = Color(0xD10C101E)
private val Edge = Color(0xFF4A5472)
private val Balloon = Color(0xFF2559C0)
private val shade = Shadow(Color(0xF0000000), Offset(0f, 1f), 8f)

/** Atrás de tudo, na tela inteira: o céu e a Terra. Parada, ela só é redesenhada a cada 30 s (o dia e a noite andando). */
@Composable
internal fun EarthBackdrop(visible: Boolean) {
    val ctx = LocalContext.current.applicationContext
    val v = EarthView
    val den = LocalDensity.current.density
    var full by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var at by remember { mutableStateOf(Offset.Zero) }
    var mosaic by remember { mutableStateOf<EarthMosaic?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    // null = ainda abrindo; falha = este celular não desenha a Terra
    val gpu by produceState<Result<EarthGpu>?>(null) {
        value = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT < 33) Result.failure(IllegalStateException("Android 13"))
            else runCatching { EarthGpu(ctx) }.onFailure { android.util.Log.w("HelioTerra", "sem a Terra: ${it.message}") }
        }
    }

    // o movimento: só pede quadros à tela enquanto há o que mexer
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        var last = 0L
        var sum = 0f
        var n = 0
        while (true) {
            if (!v.motion.busy) {
                if (scale != 1f) { scale = 1f; v.bump() }
                last = 0L
                snapshotFlow { v.frame.intValue }.first { v.motion.busy }
            }
            withFrameNanos { t ->
                val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.1f)
                if (last != 0L) { sum += dt * 1000f; n++ }
                last = t
                v.motion.step(dt)
                v.bump()
            }
            if (n >= 12) { scale = EarthLogic.scale(scale, sum / n); sum = 0f; n = 0 }
        }
    }
    LaunchedEffect(visible) { while (visible) { delay(30_000); v.bump() } }

    // os blocos nítidos: monta um mosaico novo quando a janela muda; o de antes fica na tela até o novo chegar
    LaunchedEffect(visible, full) {
        if (!visible || Build.VERSION.SDK_INT < 33 || full.width == 0) return@LaunchedEffect
        var tiles: EarthTiles? = null
        var maker: EarthMosaicGpu? = null
        try {
            snapshotFlow { v.frame.intValue; EarthLogic.window(v.motion.cam, v.r0 * v.motion.cam.z, full.width, full.height) }
                .distinctUntilChanged().conflate().collect { win ->
                    if (win == null) { mosaic = null; return@collect }
                    val made = withContext(gpuThread) {
                        runCatching {
                            val src = tiles ?: EarthTiles(ctx).also { tiles = it }
                            val m = maker?.takeIf { it.fits(win) } ?: run { maker?.close(); EarthMosaicGpu(src, win.cols, win.rows).also { maker = it } }
                            m.build(win)
                        }.onFailure { android.util.Log.w("HelioTerra", "blocos: ${it.message}") }.getOrNull()
                    }
                    if (made != null) { mosaic = made; v.bump() }
                    // a tela ainda pode estar usando o mosaico de antes
                    delay(140)
                }
        } finally {
            mosaic = null
            withContext(NonCancellable) { delay(120); withContext(gpuThread) { runCatching { maker?.close() }; runCatching { tiles?.close() } } }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF020208)).onSizeChanged { full = it }.onGloballyPositioned { at = it.positionInRoot() }) {
        val g = gpu?.getOrNull()
        if (g != null && Build.VERSION.SDK_INT >= 33) Canvas(
            Modifier
                .size(with(LocalDensity.current) { (full.width * scale).toDp() }, with(LocalDensity.current) { (full.height * scale).toDp() })
                .graphicsLayer {
                    // mexendo num aparelho apertado: desenha menor e estica; parada, volta à resolução cheia
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = 1f / scale
                    scaleY = 1f / scale
                    compositingStrategy = if (scale < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                }
                .clearAndSetSemantics { },
        ) {
            v.frame.intValue
            if (v.center.isSpecified && v.r0 > 0f) g.draw(this, v.motion, mosaic, (v.center - at) * scale, v.r0 * scale, den * scale, System.currentTimeMillis())
        }
        if (gpu?.isFailure == true) Text(
            "A Terra precisa do Android 13 ou mais novo.", style = T.body, color = Color.White, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(40.dp),
        )
    }
}

/** Cumpre um pedido feito pela conversa. */
private fun obey(o: EarthBus.Order) {
    val m = EarthView.motion
    val cam = m.cam
    fun ms(n: Int) = if (ValueAnimator.areAnimatorsEnabled()) n else 1
    when (o) {
        is EarthBus.Order.Go -> m.flyTo(EarthLogic.Cam(o.lat, o.lon, o.z), ms(1900))
        is EarthBus.Order.ZoomTo -> m.flyTo(cam.copy(z = o.z), ms(700))
        is EarthBus.Order.ZoomBy -> m.flyTo(cam.copy(z = m.aimZ * o.k), ms(500))
        is EarthBus.Order.Turn -> {
            val p = 40.0 / cam.z
            m.flyTo(EarthLogic.Cam(cam.lat + o.north * p, cam.lon + o.east * p / cos(Math.toRadians(cam.lat)).coerceAtLeast(0.3), cam.z), ms(800))
        }
        is EarthBus.Order.Spin -> m.spin(if (o.on) 6.0 else 0.0)
        is EarthBus.Order.Day -> m.wantReal = o.real
        is EarthBus.Order.Clouds -> m.wantClouds = o.on
        EarthBus.Order.Home -> m.flyTo(EarthLogic.HOME, ms(1100))
        EarthBus.Order.Lesson -> EarthView.lesson()
    }
    EarthView.bump()
}

private const val PREFS = "earth"
private const val SEEN = "aula"

/**
 * A tela do chat Earth: em cima, o nome e onde você está; no meio, a Terra (que mora atrás, em [EarthBackdrop]) com os
 * gestos; embaixo, o balão do Hélio e os botões. A conversa inteira abre por "Ver conversa".
 */
@Composable
internal fun EarthPanel(visible: Boolean, modifier: Modifier = Modifier, title: String = "Earth", last: ChatMessage?, onAsk: (String) -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val v = EarthView
    val den = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(den)
    var root by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { EarthPlaces.load(ctx) }; v.bump() }
    LaunchedEffect(Unit) { for (o in EarthBus.orders) obey(o) }
    // a primeira vez: a aula. Depois, tocar no Hélio chama de novo
    LaunchedEffect(Unit) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.getBoolean(SEEN, false) && v.speech.isEmpty() && System.currentTimeMillis() - EarthBus.spokeAt > 5_000) v.lesson()
    }
    LaunchedEffect(v.step) { if (v.step == 3) ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(SEEN, true).apply() }
    // a resposta do Hélio sai no balão (a saudação do chat, não)
    var heard by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(last?.id) {
        val first = heard == null
        heard = last?.id ?: -1L
        val text = last?.text.orEmpty()
        if (text.isBlank() || text == EarthSkill.hello().text || v.step == 0) return@LaunchedEffect
        if (first && System.currentTimeMillis() - EarthBus.spokeAt > 5_000) return@LaunchedEffect
        v.say(text, long = text.length > 150 || last?.card != null || last?.actions?.isNotEmpty() == true)
    }
    LaunchedEffect(v.said, v.step) { if (v.step < 0 && v.speech.isNotEmpty()) { delay(if (v.more) 12_000 else 6_500); v.quiet() } }
    // no terceiro passo a tela tem de estar perto de cidades (o giro pode ter parado no mar)
    LaunchedEffect(v.step) {
        if (v.step != 2) return@LaunchedEffect
        val c = v.motion.cam
        if (EarthPlaces.now?.near(c.lat, c.lon, maxOf(3.0, c.z)) == null) obey(EarthBus.Order.Go(-21.5, -46.0, c.z.coerceIn(3.0, 5.0)))
    }

    Box(
        modifier.fillMaxWidth()
            .onGloballyPositioned { c ->
                root = c.positionInRoot()
                // com o teclado aberto a Terra sobe, mas não muda de tamanho
                if (ime == 0) v.r0 = EarthLogic.radius(c.size.width.toFloat(), c.size.height.toFloat())
                v.center = root + Offset(c.size.width / 2f, c.size.height * 0.455f)
            }
            .semantics { contentDescription = "A Terra vista do satélite. Arraste para girar; dois dedos dão zoom."; role = Role.Image }
            .earthTouch { root },
    ) {
        // o Hélio de corpo inteiro, de prontidão num canto (um toque nele troca de canto): fica atrás do título e dos botões
        EarthHelioLayer(visible, Modifier.matchParentSize())
        Column(Modifier.align(Alignment.TopCenter).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = T.title.copy(shadow = shade), color = Color.White)
            Text(whereText(), style = T.body.copy(shadow = shade, fontWeight = FontWeight.Medium), color = Color(0xFFEEF1FA), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (v.step in 0..2) EarthHint(v.step, Modifier.align(Alignment.Center))

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.Bottom) {
                // o lugar da esfera quando o Hélio fala (ela sobe da barra até aqui)
                Box(Modifier.size(46.dp).onGloballyPositioned { v.talkAt = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) })
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f)) { if (v.speech.isNotEmpty()) SpeechCard(onAsk) }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.clip(RoundedCornerShape(24.dp)).background(Glass).border(1.dp, Edge, RoundedCornerShape(24.dp))) {
                    ZoomKey("Chegar mais perto", plus = true) { obey(EarthBus.Order.ZoomBy(1.8)) }
                    ZoomKey("Afastar", plus = false) { obey(EarthBus.Order.ZoomBy(1 / 1.8)) }
                }
            }
            Spacer(Modifier.size(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                v.frame.intValue
                Row(Modifier.clip(RoundedCornerShape(50)).background(Glass).border(1.dp, Edge, RoundedCornerShape(50)).padding(3.dp)) {
                    Pill("Dia e noite", v.motion.wantReal, solid = true) { obey(EarthBus.Order.Day(true)) }
                    Pill("Só dia", !v.motion.wantReal, solid = true) { obey(EarthBus.Order.Day(false)) }
                }
                Pill("Nuvens", v.motion.wantClouds) { obey(EarthBus.Order.Clouds(!v.motion.wantClouds)) }
                Pill("Início", false) { obey(EarthBus.Order.Home) }
            }
        }
    }
    // saiu do chat: a esfera volta para a barra
    LaunchedEffect(visible) { if (!visible && v.step < 0) v.quiet() }
}

/** "perto de São Paulo · 9×"; no mar, a posição; parada no começo, o que a tela mostra. */
@Composable
private fun whereText(): String {
    val v = EarthView
    v.frame.intValue
    val c = v.motion.cam
    val home = EarthLogic.HOME
    if (abs(c.z - 1) < 0.02 && abs(c.lat - home.lat) < 0.3 && abs(c.lon - home.lon) < 0.3) return if (v.motion.wantReal) "dia e noite de agora" else "só dia"
    // de dez em dez centésimos de grau basta: não procura a cidade a cada quadro
    val key = Triple((c.lat * 10).roundToInt(), (c.lon * 10).roundToInt(), (ln(c.z) * 20).roundToInt())
    return remember(key, EarthPlaces.now) {
        val near = if (c.z > 2.6) EarthPlaces.now?.near(c.lat, c.lon, c.z) else null
        val spot = if (near != null) "perto de ${near.name}" + (if (near.country.isNotEmpty() && near.country != "Brasil" && near.country != near.name) ", ${near.country}" else "")
        else "${abs(c.lat).roundToInt()}° ${if (c.lat < 0) "S" else "N"}, ${abs(c.lon).roundToInt()}° ${if (c.lon < 0) "O" else "L"}"
        spot + " · " + String.format(java.util.Locale("pt", "BR"), "%.1f", c.z) + "×"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeechCard(onAsk: (String) -> Unit) {
    val v = EarthView
    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp)
    Column(Modifier.widthIn(max = 400.dp).clip(shape).background(Balloon).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
        Text(v.speech, style = T.body.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium), color = Color.White, maxLines = 7, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
        if (v.step == 3) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            for (ask in listOf("mostra o Japão", "vai para Paris", "deixa de dia")) Text(
                ask, style = T.body.copy(fontWeight = FontWeight.SemiBold), color = Color(0xFF12337A),
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White).pressable(label = ask) { onAsk(ask) }.padding(horizontal = 13.dp, vertical = 12.dp),
            )
        }
        if (v.step >= 0) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${v.step + 1} de 4", style = T.small, color = Color(0xFFDBE6FF), modifier = Modifier.weight(1f))
            val ctx = LocalContext.current.applicationContext
            Link(if (v.step == 3) "Entendi" else "Pular") {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(SEEN, true).apply()
                v.quiet()
            }
        } else Link("Ver conversa") { v.quiet(); EarthBus.showChat.value = true }
    }
}

@Composable
private fun Link(label: String, onClick: () -> Unit) {
    Text(
        label, style = T.body.copy(fontWeight = FontWeight.SemiBold, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), color = Color.White,
        modifier = Modifier.heightIn(min = 44.dp).pressable(label = label, onClick = onClick).padding(horizontal = 4.dp, vertical = 12.dp),
    )
}

@Composable
private fun Pill(label: String, on: Boolean, solid: Boolean = false, onClick: () -> Unit) {
    val back = if (solid) (if (on) Color(0xFFE9EDF8) else Color.Transparent) else if (on) Color(0xEB3E528C) else Glass
    val base = Modifier.clip(RoundedCornerShape(50)).background(back)
    Box(
        (if (solid) base else base.border(1.dp, if (on) Color(0xFFA9BDF5) else Edge, RoundedCornerShape(50)))
            .semantics { selected = on }
            .pressable(label = label, onClick = onClick)
            .heightIn(min = if (solid) 42.dp else 48.dp)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = T.body.copy(fontWeight = FontWeight.SemiBold), color = if (solid && on) Color(0xFF0B0F1C) else Color.White, maxLines = 1) }
}

@Composable
private fun ZoomKey(label: String, plus: Boolean, onClick: () -> Unit) {
    Canvas(Modifier.size(48.dp).pressable(label = label, onClick = onClick).padding(15.dp)) {
        val w = 2.dp.toPx()
        drawLine(Color.White, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), w, androidx.compose.ui.graphics.StrokeCap.Round)
        if (plus) drawLine(Color.White, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), w, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

/** O gesto do passo de agora, desenhado em cima da Terra: um dedo que arrasta, dois que abrem, dois toques. */
@Composable
private fun EarthHint(step: Int, modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "gesto").animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "gesto")
    Canvas(modifier.size(220.dp).padding(bottom = 40.dp).clearAndSetSemantics { }) {
        val c = Offset(size.width / 2, size.height / 2)
        fun dot(o: Offset, a: Float, k: Float = 1f) {
            drawCircle(Color.White.copy(alpha = 0.26f * a), 24.dp.toPx() * k, o)
            drawCircle(Color.White.copy(alpha = a), 24.dp.toPx() * k, o, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
        }
        val e = FastOutSlowInEasing.transform(t)
        val a = minOf(t / 0.18f, (1f - t) / 0.22f, 1f).coerceIn(0f, 1f)
        when (step) {
            0 -> dot(c + Offset((e - 0.5f) * 140.dp.toPx(), 0f), a)
            1 -> { val d = Offset(16.dp.toPx() + e * 54.dp.toPx(), -(12.dp.toPx() + e * 42.dp.toPx())); dot(c + d, a); dot(c - d, a) }
            else -> { val p = if (t in 0.10f..0.22f || t in 0.32f..0.44f) 0.74f else 1f; dot(c, if (p < 1f) 1f else 0.55f, p) }
        }
    }
}

/** A esfera do Hélio na barra de escrever: quando ele fala, sobe até o lado do balão; tocar nela chama a aula. */
@Composable
internal fun EarthOrb() {
    val v = EarthView
    var own by remember { mutableStateOf(Offset.Unspecified) }
    val up by animateFloatAsState(if (v.speech.isNotEmpty()) 1f else 0f, tween(620, easing = FastOutSlowInEasing), label = "helioFala")
    Box(
        Modifier.size(46.dp)
            .onGloballyPositioned { own = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
            .graphicsLayer {
                if (own.isSpecified && v.talkAt.isSpecified) { translationX = (v.talkAt.x - own.x) * up; translationY = (v.talkAt.y - own.y) * up }
            }
            .clip(CircleShape)
            .pressable(label = if (v.speech.isEmpty()) "Hélio: me ensina a usar" else "Fechar a fala do Hélio") { if (v.speech.isEmpty()) v.lesson() else v.quiet() },
        contentAlignment = Alignment.Center,
    ) { Orb(diameter = 34.dp, atom = false) }
    Spacer(Modifier.width(8.dp))
}

/** Os gestos: um dedo gira (com embalo ao soltar), dois dão zoom onde estão, dois toques levam até o lugar tocado. */
private fun Modifier.earthTouch(root: () -> Offset): Modifier = pointerInput(Unit) {
    val v = EarthView
    var tapAt = 0L
    var tapPos = Offset.Unspecified
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val first = awaitFirstDown()
        first.consume()
        v.motion.grab()
        val track = VelocityTracker().apply { addPosition(first.uptimeMillis, first.position) }
        val began = first.uptimeMillis
        var lastMove = began
        var moved = 0f
        var turned = 0f
        var pinch = 1f
        var two = false
        fun mid() = v.center - root()
        fun r() = v.r0 * v.motion.cam.z.toFloat()
        if (v.r0 <= 0f) return@awaitEachGesture
        while (true) {
            val ev = awaitPointerEvent()
            val on = ev.changes.filter { it.pressed }
            if (on.isEmpty()) {
                val end = ev.changes.first()
                ev.changes.forEach { it.consume() }
                val quick = end.uptimeMillis - began < 300
                if (!two && moved <= slop && quick) {
                    v.motion.release(0f, 0f, r())
                    if (end.uptimeMillis - tapAt < 340 && tapPos.isSpecified && (tapPos - end.position).getDistance() < 40.dp.toPx()) {
                        tapAt = 0L
                        val d = end.position - mid()
                        EarthLogic.place(v.motion.cam, d.x, d.y, r())?.let { (lat, lon) ->
                            v.motion.flyTo(EarthLogic.Cam(lat, lon, v.motion.cam.z * 2.2), if (ValueAnimator.areAnimatorsEnabled()) 800 else 1)
                            v.did(Gesture.TAP)
                        }
                    } else { tapAt = end.uptimeMillis; tapPos = end.position }
                } else {
                    val vel = if (!two && end.uptimeMillis - lastMove < 90) track.calculateVelocity() else null
                    v.motion.release(vel?.x ?: 0f, vel?.y ?: 0f, r())
                }
                v.bump()
                break
            }
            if (on.size >= 2) {
                two = true
                val k = ev.calculateZoom()
                val pan = ev.calculatePan()
                v.motion.drag(pan.x, pan.y, r())
                if (k != 1f && k > 0f) {
                    val d = ev.calculateCentroid(useCurrent = true) - mid()
                    v.motion.zoomAt(k.toDouble(), d.x, d.y, v.r0)
                    pinch *= k
                    if (abs(ln(pinch)) > 0.35f) { pinch = 1f; v.did(Gesture.ZOOM) }
                }
            } else if (!two) {
                val ch = on[0]
                val d = ch.positionChange()
                moved += d.getDistance()
                track.addPosition(ch.uptimeMillis, ch.position)
                if (moved > slop && d != Offset.Zero) {
                    lastMove = ch.uptimeMillis
                    v.motion.drag(d.x, d.y, r())
                    turned += d.getDistance()
                    if (turned > 70.dp.toPx()) { turned = Float.NEGATIVE_INFINITY; v.did(Gesture.TURN) }
                }
            }
            ev.changes.forEach { it.consume() }
            v.bump()
        }
    }
}
