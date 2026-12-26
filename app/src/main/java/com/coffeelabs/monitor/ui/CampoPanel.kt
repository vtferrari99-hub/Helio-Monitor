package com.coffeelabs.monitor.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.opengl.GLSurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.coffeelabs.monitor.assistant.ChatMessage
import com.coffeelabs.monitor.assistant.FieldBus
import com.coffeelabs.monitor.assistant.FieldMode
import com.coffeelabs.monitor.data.CarSweep
import com.coffeelabs.monitor.data.FieldLogic
import com.coffeelabs.monitor.guard.FieldSensor
import com.coffeelabs.monitor.store.StoreLogic
import com.coffeelabs.monitor.store.HelioStore
import com.coffeelabs.monitor.ui.kit.FieldLive
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.Orb
import com.coffeelabs.monitor.ui.kit.Pill
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.fieldColor
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import androidx.compose.runtime.rememberCoroutineScope
import com.coffeelabs.monitor.data.HuntLogic
import com.coffeelabs.monitor.data.LanLogic
import com.coffeelabs.monitor.data.LanScan
import com.coffeelabs.monitor.data.RadarLogic
import com.coffeelabs.monitor.data.RoomFinding
import com.coffeelabs.monitor.data.RoomScanLogic
import com.coffeelabs.monitor.guard.BtLive
import com.coffeelabs.monitor.guard.BtRadar
import com.coffeelabs.monitor.guard.HeadingSensor
import com.coffeelabs.monitor.data.Bearing
import com.coffeelabs.monitor.data.BearingBook
import com.coffeelabs.monitor.data.HeadingLogic
import com.coffeelabs.monitor.data.PathLoss
import com.coffeelabs.monitor.data.Spin
import com.coffeelabs.monitor.guard.WifiRadar
import com.coffeelabs.monitor.ui.kit.pressable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val campoShape = RoundedCornerShape(20.dp)
private val SegOff = Color(0xFF1A2130)
/** Segmento apagado: no Visual 2.0 acompanha o tema (de dia, cinza-claro). */
@Composable
private fun segOff(): Color = if (com.coffeelabs.monitor.ui.kit.Look2.on) LocalPalette.current.text.copy(alpha = 0.12f) else SegOff

/** Leitura viva do magnetômetro, compartilhada pelas três telas do Campo. */
private class FieldReading {
    var base by mutableStateOf<Float?>(null)
    var baseOk by mutableStateOf(true)
    var delta by mutableFloatStateOf(0f)
    var level by mutableIntStateOf(0)
    var rate by mutableFloatStateOf(0f)
    var hum by mutableStateOf<Float?>(null)
    var unreliable by mutableStateOf(false)
}

/**
 * Chat Campo: o detector magnético. Três telas: busca livre (número da variação, barra e bip),
 * varredura do carro (7 pontos) e mapa pela câmera (ARCore). O sensor só lê com esta tela aberta e o app à vista.
 */
@Composable
fun CampoPanel(
    dark: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Campo",
    lastHelio: ChatMessage?,
    onChats: () -> Unit,
    onPanic: () -> Unit,
    onTheme: () -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val sensor = remember { FieldSensor(ctx) }
    val r = remember { FieldReading() }
    val mode by FieldBus.mode.collectAsState()
    val beepOn by FieldBus.beep.collectAsState()
    val recal by FieldBus.recal.collectAsState()

    // liga o sensor só com a tela aberta e o app à vista; o fundo do Hélio para de reagir ao sair
    DisposableEffect(visible) {
        if (visible) sensor.start()
        onDispose {
            sensor.stop()
            FieldLive.intensity = 0f
            FieldLive.level = 0
        }
    }

    // base do ambiente: ~1,5 s de leituras ao abrir e a cada "recalibrar"
    LaunchedEffect(recal, visible) {
        if (!visible || !sensor.available) return@LaunchedEffect
        r.base = null
        delay(250)
        val got = ArrayList<Float>()
        repeat(FieldLogic.BASE_SAMPLES) {
            if (sensor.count > 0) got += sensor.magnitude()
            delay(20)
        }
        val b = FieldLogic.baseline(got)
        r.base = b
        r.baseOk = b != null && FieldLogic.baseOk(b)
    }

    // leitura viva (~25 por segundo na tela) e o 60 Hz a cada meio segundo
    LaunchedEffect(visible) {
        if (!visible || !sensor.available) return@LaunchedEffect
        var smooth: Float? = null
        var tick = 0
        var lastStrongSaved = 0L
        while (true) {
            delay(40)
            val b = r.base
            if (b != null && sensor.count > 0) {
                smooth = FieldLogic.smooth(smooth, FieldLogic.delta(sensor.magnitude(), b))
                val d = smooth ?: 0f
                r.delta = d
                r.level = FieldLogic.level(d)
                FieldLive.intensity = FieldLogic.filled(d) / FieldLogic.SEGMENTS.toFloat()
                FieldLive.level = r.level
                // ímã forte na busca livre: anota no Storage (no máximo 1 a cada 30 s)
                val now = System.currentTimeMillis()
                if (r.level == 2 && FieldBus.mode.value == FieldMode.BUSCA && now - lastStrongSaved > 30_000) {
                    lastStrongSaved = now
                    runCatching {
                        HelioStore.record(StoreLogic.CAMPO, "achado", 1, "Ímã forte · +${FieldLogic.fmt(d)} µT", mapOf("base" to "${FieldLogic.fmt(b)} µT", "tela" to "busca livre"))
                    }
                }
            }
            if (tick++ % 12 == 0) {
                r.rate = sensor.rate()
                r.hum = sensor.hum()
                r.unreliable = sensor.unreliable
            }
        }
    }

    // bip: mais rápido conforme chega perto (desligado = só número e barra)
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { runCatching { tone?.release() } } }
    LaunchedEffect(beepOn, visible, mode) {
        // só na busca e no carro: a caça tem o bip dela e o mapa e o quarto ficam quietos
        if (!beepOn || !visible || (mode != FieldMode.BUSCA && mode != FieldMode.CARRO)) return@LaunchedEffect
        while (true) {
            val gap = if (r.base == null) null else FieldLogic.beepGapMs(r.delta)
            if (gap == null) { delay(200); continue }
            runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 45) }
            delay(gap)
        }
    }

    // fala do Hélio: o que ele respondeu na conversa fica 15 s no balão; depois volta a dica da leitura
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastHelio?.id) {
        val m = lastHelio ?: return@LaunchedEffect
        said = m.text
        delay(15_000)
        if (said == m.text) said = null
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val state = when {
            !sensor.available -> "sem magnetômetro"
            r.base == null -> "calibrando…"
            else -> listOf("procurando", "atenção", "alerta")[r.level] + " · base ${FieldLogic.fmt(r.base ?: 0f)} µT"
        }
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "campo", title, state,
            statusColor = if (com.coffeelabs.monitor.ui.kit.Look2.on && r.level > 0) fieldColor(r.level) else null,
        )
        // as três telas
        val modes = listOf(FieldMode.BUSCA to "Busca", FieldMode.CARRO to "Carro", FieldMode.MAPA to "Mapa", FieldMode.CACA to "Rastreador", FieldMode.QUARTO to "Quarto")
        if (com.coffeelabs.monitor.ui.kit.Look2.on) com.coffeelabs.monitor.ui.kit.PanelTabs(modes.map { it.second }, modes.indexOfFirst { it.first == mode }) { FieldBus.mode.value = modes[it].first }
        else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Busca", mode == FieldMode.BUSCA) { FieldBus.mode.value = FieldMode.BUSCA }
            Pill("Carro", mode == FieldMode.CARRO) { FieldBus.mode.value = FieldMode.CARRO }
            Pill("Mapa", mode == FieldMode.MAPA) { FieldBus.mode.value = FieldMode.MAPA }
            Pill("Rastreador", mode == FieldMode.CACA) { FieldBus.mode.value = FieldMode.CACA }
            Pill("Quarto", mode == FieldMode.QUARTO) { FieldBus.mode.value = FieldMode.QUARTO }
        }
        if (!sensor.available) {
            Column(Modifier.fillMaxWidth().glass(p, campoShape, elevation = 6.dp).padding(16.dp)) {
                Text("Este celular não tem magnetômetro (ou o Android não liberou). O Campo precisa dele para funcionar.", style = T.body, color = p.text)
            }
            return@Column
        }
        val tip = said ?: FieldLogic.tip(r.level, r.base != null, r.baseOk) +
            if (r.unreliable && r.base != null) " (O Android pediu calibração: faz um 8 no ar com o celular.)" else ""
        when (mode) {
            FieldMode.BUSCA -> SearchView(r, tip, beepOn, Modifier.weight(1f))
            FieldMode.CARRO -> CarView(r, said, Modifier.weight(1f))
            FieldMode.MAPA -> MapView(sensor, r, said, visible, Modifier.weight(1f))
            FieldMode.CACA -> HuntView(sensor, r, said, visible, beepOn, tone, Modifier.weight(1f))
            FieldMode.QUARTO -> RoomView(sensor, r, said, visible, Modifier.weight(1f))
        }
    }
}

/** Mini Hélio com o balão ao lado (a fala dele). */
@Composable
private fun HelioSays(text: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Orb(diameter = 52.dp, atom = true)
        Text(
            text,
            style = T.body.copy(fontSize = 15.sp, lineHeight = 21.sp),
            color = p.text,
            modifier = Modifier
                .weight(1f)
                .glass(p, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp), elevation = 6.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

/** A barra de 24 segmentos: azul, laranja e vermelho. */
@Composable
private fun SegmentBar(delta: Float, modifier: Modifier = Modifier) {
    val n = FieldLogic.filled(delta)
    Row(
        modifier.fillMaxWidth().height(26.dp).semantics { contentDescription = "Intensidade: $n de ${FieldLogic.SEGMENTS}" },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(FieldLogic.SEGMENTS) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (i < n) fieldColor(FieldLogic.segmentLevel(i)) else segOff()),
            )
        }
    }
}

@Composable
private fun SearchView(r: FieldReading, tip: String, beepOn: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("VARIAÇÃO", style = T.label, color = p.muted)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (r.base == null) "…" else "+" + r.delta.roundToInt(),
                    style = T.hero.copy(fontSize = 80.sp, lineHeight = 84.sp),
                    color = fieldColor(r.level),
                )
                Spacer(Modifier.width(6.dp))
                Text("µT", style = T.title.copy(fontSize = 22.sp), color = p.text, modifier = Modifier.padding(bottom = 12.dp))
            }
            Text(
                FieldLogic.levelLabel(r.level),
                style = T.bodyStrong, color = p.text,
                modifier = Modifier.glass(p, RoundedCornerShape(12.dp), elevation = 4.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        SegmentBar(if (r.base == null) 0f else r.delta)
        Row(Modifier.fillMaxWidth()) {
            Text(
                "Lendo ${r.rate.roundToInt()} vezes/s" + (r.hum?.let { h -> if (h >= FieldLogic.HUM_ON) " · 60 Hz: ${FieldLogic.fmt(h)} µT" else "" } ?: ""),
                style = T.small, color = p.muted, modifier = Modifier.weight(1f),
            )
            Text("alcance 5–15 cm", style = T.small, color = p.muted)
        }
        HelioSays(tip)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Recalibrar", Modifier.weight(1f)) { FieldBus.recal.value += 1 }
            GhostButton(if (beepOn) "Bip ligado" else "Bip desligado", Modifier.weight(1f)) { FieldBus.beep.value = !FieldBus.beep.value }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Modo carro", Modifier.weight(1f)) { FieldBus.mode.value = FieldMode.CARRO }
            GhostButton("Mapa pela câmera", Modifier.weight(1f)) { FieldBus.mode.value = FieldMode.MAPA }
        }
    }
}

// onde fica cada ponto no desenho do carro visto de cima (frações da largura e da altura)
private val carSpots = listOf(0.50f to 0.06f, 0.16f to 0.26f, 0.84f to 0.26f, 0.16f to 0.74f, 0.84f to 0.74f, 0.50f to 0.94f, 0.50f to 0.50f)

@Composable
private fun CarView(r: FieldReading, said: String?, modifier: Modifier) {
    val p = LocalPalette.current
    var sweep by remember { mutableStateOf(CarSweep.fresh()) }
    var measuring by remember { mutableStateOf(false) }
    var left by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf(false) }
    val reset by FieldBus.reset.collectAsState()
    LaunchedEffect(reset) { if (reset > 0) { sweep = CarSweep.fresh(); measuring = false; saved = false } }
    val reading by rememberUpdatedState(r.delta)
    // Bluetooth junto (se já liberado): rastreador para conferir com sinal forte no mesmo ponto do ímã = provável rastreador com ímã
    val ctxCar = LocalContext.current
    val live = remember { BtLive(ctxCar) }
    DisposableEffect(Unit) {
        live.start()
        onDispose { live.stop() }
    }
    LaunchedEffect(measuring) {
        if (!measuring) return@LaunchedEffect
        var peak = 0f
        var tag: Int? = null
        val end = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < end) {
            peak = maxOf(peak, reading)
            live.devices(4_000).filter { it.hit.suspect }.maxOfOrNull { it.smooth }?.roundToInt()?.let { t -> tag = maxOf(tag ?: t, t) }
            left = ((end - System.currentTimeMillis()) / 1000 + 1).toInt()
            delay(40)
        }
        sweep = sweep.measured(peak, tag)
        measuring = false
    }
    // acabou: o resumo vai para o Storage (uma vez)
    LaunchedEffect(sweep.finished) {
        if (sweep.finished && !saved) {
            saved = true
            val strong = sweep.suspects().any { it.level == 2 }
            runCatching {
                HelioStore.record(
                    StoreLogic.CAMPO, "varredura", if (strong) 2 else 0, sweep.summary().take(StoreLogic.MAX_TITLE),
                    sweep.points.associate { pt -> pt.name to (pt.peak?.let { "+${FieldLogic.fmt(it)} µT" } ?: "pulado") },
                )
            }
        }
    }
    val warm = fieldColor(1)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Varredura do carro", style = T.display.copy(fontSize = 24.sp), color = p.text, modifier = Modifier.weight(1f))
            Text("${sweep.doneCount} de ${sweep.points.size}", style = T.small, color = p.muted)
        }
        // carro visto de cima, frente para cima
        val current = sweep.now?.n
        Canvas(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = "Carro visto de cima com os 7 pontos" }) {
            val bw = size.width * 0.30f
            val bh = size.height * 0.86f
            val left0 = (size.width - bw) / 2f
            val top0 = size.height * 0.07f
            val body = androidx.compose.ui.geometry.RoundRect(left0, top0, left0 + bw, top0 + bh, androidx.compose.ui.geometry.CornerRadius(bw * 0.3f))
            drawPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(body) }, Color(0xFF111725))
            drawPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(body) }, Color(0xFF3A4458), style = Stroke(1.5.dp.toPx()))
            val wheelW = 10.dp.toPx(); val wheelH = bh * 0.17f
            for ((fx, fy) in listOf(0f to 0.18f, 1f to 0.18f, 0f to 0.66f, 1f to 0.66f)) {
                val x = if (fx == 0f) left0 - wheelW * 1.1f else left0 + bw + wheelW * 0.1f
                drawRoundRect(Color(0xFF2A3346), Offset(x, top0 + bh * fy), Size(wheelW, wheelH), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            }
            sweep.points.forEachIndexed { i, pt ->
                val (fx, fy) = carSpots[i]
                // os pontos das rodas ficam do lado de fora do carro
                val x = when (fx) { 0.16f -> left0 - wheelW * 2.6f; 0.84f -> left0 + bw + wheelW * 2.6f; else -> size.width * fx }
                val c = Offset(x, size.height * fy)
                val col = when {
                    pt.skipped -> Color(0xFF3A4458)
                    pt.level != null -> fieldColor(pt.level!!)
                    else -> Color(0xFF3A4458)
                }
                if ((pt.level ?: 0) > 0) drawCircle(col.copy(alpha = 0.22f), 16.dp.toPx(), c)
                drawCircle(col, 9.dp.toPx(), c)
                if (pt.n == current) drawCircle(Color.White, 13.dp.toPx(), c, style = Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
            }
        }
        Column(Modifier.fillMaxWidth().glass(p, campoShape, elevation = 6.dp).padding(horizontal = 14.dp, vertical = 6.dp)) {
            sweep.points.forEach { pt ->
                Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(pt.level?.let { fieldColor(it) } ?: Color(0xFF3A4458)),
                        contentAlignment = Alignment.Center,
                    ) { Text(pt.n.toString(), style = T.tiny, color = if (pt.level != null) Color(0xFF0A0E17) else Color.White) }
                    Spacer(Modifier.width(10.dp))
                    Text(pt.name, style = T.body, color = p.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            pt.magnetTag -> "🧲📡 +${FieldLogic.fmt(pt.peak ?: 0f)} µT"
                            pt.peak != null -> if (pt.level == 0) "Normal" else "+${FieldLogic.fmt(pt.peak)} µT"
                            pt.skipped -> "Pulado"
                            pt.n == current -> if (measuring) "Medindo… $left s" else "Agora"
                            else -> "Falta"
                        },
                        style = T.small.copy(fontWeight = FontWeight.SemiBold),
                        color = when { (pt.level ?: 0) == 2 -> fieldColor(2); (pt.level ?: 0) == 1 -> warm; pt.n == current -> p.text; else -> p.muted },
                    )
                }
            }
        }
        val talk = said ?: when {
            sweep.finished -> sweep.summary()
            r.base == null -> "Calibrando… fica a 1 metro do carro, parado, por 2 segundinhos."
            measuring -> "Passa devagar em volta do ponto ${current ?: ""}, a uns 5 cm."
            else -> sweep.suspects().firstOrNull { it.level == 2 }?.let { "${it.name} deu +${FieldLogic.fmt(it.peak!!)} µT: olha ali com a lanterna depois. Agora o ponto ${current ?: ""}." }
                ?: "Ponto ${current ?: ""}: ${sweep.now?.name?.lowercase() ?: ""}. Toca em Medir e passa o celular devagar."
        }
        HelioSays(talk)
        if (sweep.finished) {
            PrimaryButton("Nova varredura", Modifier.fillMaxWidth()) { sweep = CarSweep.fresh(); saved = false }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Pular ponto", Modifier.weight(1f)) { if (!measuring) sweep = sweep.skip() }
            PrimaryButton(if (measuring) "Medindo…" else "Medir ponto ${current ?: ""}", Modifier.weight(1f), enabled = !measuring && r.base != null) { measuring = true }
        }
    }
}

/**
 * Porta de entrada da realidade aumentada: pede a câmera, confere o componente de RA do Google e só então mostra [content].
 * [fallback] = o que mostrar quando o celular não tem RA (a caça continua só com o medidor).
 */
@Composable
private fun ArGate(said: String?, modifier: Modifier, fallback: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    var camOk by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val camAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { camOk = it }
    // o componente de RA do Google: confere de novo sempre que o Hélio volta para a tela (depois da loja)
    var resumes by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumes++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    var ar by remember { mutableStateOf(FieldArSupport.State.CHECKING) }
    LaunchedEffect(resumes) {
        repeat(20) {
            ar = FieldArSupport.state(ctx)
            if (ar != FieldArSupport.State.CHECKING) return@LaunchedEffect
            delay(250)
        }
    }
    val gate: String? = when {
        !camOk -> "Para isso eu preciso da câmera. A imagem fica só na tela: nada é gravado nem sai do celular."
        ar == FieldArSupport.State.CHECKING -> "Conferindo a realidade aumentada do celular…"
        ar == FieldArSupport.State.INSTALL -> "Isso usa o componente de realidade aumentada do Google (ARCore). Ele precisa ser instalado ou atualizado pela loja."
        ar == FieldArSupport.State.UNSUPPORTED -> "Este celular não tem suporte à realidade aumentada do Google."
        else -> null
    }
    if (gate == null) { content(); return }
    if (ar == FieldArSupport.State.UNSUPPORTED && fallback != null) { fallback(); return }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HelioSays(said ?: gate)
        when {
            !camOk -> PrimaryButton("Liberar a câmera", Modifier.fillMaxWidth()) { runCatching { camAsk.launch(Manifest.permission.CAMERA) } }
            ar == FieldArSupport.State.INSTALL -> PrimaryButton("Instalar pela loja", Modifier.fillMaxWidth()) {
                activity?.let { if (FieldArSupport.requestInstall(it)) ar = FieldArSupport.State.READY }
            }
            else -> {}
        }
        fallback?.invoke()
    }
}

/**
 * A imagem da câmera com o que a [layer] pintou por cima: rastro, ímã com a seta N → S, fio, marcadores e reflexos.
 * A câmera só roda com esta caixa na tela e o app à vista; ao sair, a sessão fecha.
 */
@Composable
private fun ArBox(layer: ArLayer, frames: MutableStateFlow<FieldArFrame>, visible: Boolean, showWire: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val frame by frames.collectAsState()
    val renderer = remember(layer) { FieldArRenderer(ctx, layer, frames) }
    var problem by remember { mutableStateOf<String?>(null) }
    val view = remember(renderer) {
        GLSurfaceView(ctx).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }
    // ao sair a sessão fecha (este efeito vem antes do de baixo: é desfeito depois dele, com a câmera já parada)
    DisposableEffect(renderer) { onDispose { renderer.close() } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, visible, renderer) {
        problem = renderer.open()
        fun on() { if (problem == null) { problem = renderer.resume(); view.onResume() } }
        fun off() { view.onPause(); renderer.pause() }
        if (visible && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) on()
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> if (visible) on()
                Lifecycle.Event.ON_PAUSE -> off()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            off()
        }
    }
    Box(modifier.fillMaxWidth().clip(campoShape).background(Color(0xFF0A0E17))) {
        AndroidView({ view }, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            frame.dots.forEach { d ->
                val c = Offset(d.x, d.y)
                drawCircle(fieldColor(d.level).copy(alpha = if (d.level == 0) 0.38f else 0.6f), d.r, c)
                if (showWire && d.hum) drawCircle(fieldColor(1), d.r * 1.2f, c, style = Stroke(2.dp.toPx()))
            }
            // pontinhos brilhantes deste quadro (ainda não confirmados): anel fino branco
            frame.sparks.forEach { (x, y) -> drawCircle(Color.White.copy(alpha = 0.7f), 9.dp.toPx(), Offset(x, y), style = Stroke(1.dp.toPx())) }
            frame.magnet?.let { m ->
                val c = Offset(m.x, m.y)
                val red = fieldColor(2)
                drawCircle(red.copy(alpha = 0.14f), m.r * 2.2f, c)
                drawCircle(red.copy(alpha = 0.24f), m.r * 1.4f, c)
                drawCircle(red.copy(alpha = 0.9f), m.r * 0.6f, c)
                // seta do sentido do campo: sai do norte (N) e vai para o sul (S)
                val a = Offset(m.ax, m.ay); val b = Offset(m.bx, m.by)
                if ((b - a).getDistance() > 12f) {
                    drawLine(Color.White, a, b, 2.dp.toPx(), StrokeCap.Round)
                    val ang = atan2(b.y - a.y, b.x - a.x)
                    val hl = 10.dp.toPx()
                    for (s in listOf(2.6f, -2.6f)) drawLine(Color.White, b, Offset(b.x + hl * cos(ang + s), b.y + hl * sin(ang + s)), 2.dp.toPx(), StrokeCap.Round)
                }
            }
            frame.pins.forEach { pin ->
                val c = Offset(pin.x, pin.y)
                val col = if (pin.kind == ArPin.Kind.LENS) Color(0xFFFFFFFF) else fieldColor(2)
                drawCircle(col.copy(alpha = 0.18f), pin.r * 1.8f, c)
                drawCircle(col, pin.r, c, style = Stroke(2.5.dp.toPx()))
                drawCircle(col, 4.dp.toPx(), c)
            }
        }
        frame.magnet?.let { m ->
            if (Offset(m.bx - m.ax, m.by - m.ay).getDistance() > 12f) {
                MapLabel("N", m.ax, m.ay, Color.White, -14f)
                MapLabel("S", m.bx, m.by, Color.White, 6f)
            }
            MapLabel("Ímã forte · +${m.delta.roundToInt()} µT", m.x, m.y - m.r * 2.4f - with(density) { 26.dp.toPx() }, Color(0xFFFFB3B5), 0f, chip = true)
        }
        frame.pins.forEach { pin ->
            MapLabel(pin.text, pin.x, pin.y - pin.r * 1.8f - with(density) { 26.dp.toPx() }, if (pin.kind == ArPin.Kind.LENS) Color.White else Color(0xFFFFB3B5), 0f, chip = true)
        }
        if (showWire) frame.wire?.let { (x, y) ->
            MapLabel("Fio ligado? 60 Hz · ${FieldLogic.fmt(frame.wireHum)} µT", x + with(density) { 14.dp.toPx() }, y, Color(0xFFFFD39A), 0f, chip = true)
        }
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Chip("🔒 Câmera só no celular · nada gravado")
            if (frame.chip.isNotEmpty()) Chip(frame.chip, fieldColor(frame.chipLevel))
        }
        if (!frame.tracking || problem != null || frame.problem != null) Box(Modifier.align(Alignment.Center).padding(24.dp)) {
            Chip(problem ?: frame.problem ?: "Mexe o celular devagar, mirando o ambiente, para eu me achar no espaço.")
        }
    }
}

@Composable
private fun MapView(sensor: FieldSensor, r: FieldReading, said: String?, visible: Boolean, modifier: Modifier) {
    ArGate(said, modifier) { MagMap(sensor, r, said, visible, modifier) }
}

@Composable
private fun MagMap(sensor: FieldSensor, r: FieldReading, said: String?, visible: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val base by rememberUpdatedState(r.base)
    val layer = remember { MagLayer(sensor, { base }) }
    val frames = remember { MutableStateFlow(FieldArFrame()) }
    val frame by frames.collectAsState()
    var showWire by remember { mutableStateOf(true) }
    var savedAt by remember { mutableLongStateOf(0L) }
    val reset by FieldBus.reset.collectAsState()
    LaunchedEffect(reset) { if (reset > 0) layer.clear() }
    val canWire = r.rate >= FieldLogic.HUM_MIN_RATE
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ArBox(layer, frames, visible, showWire && canWire, Modifier.weight(1f))
        val talk = said ?: when {
            frame.magnet != null -> "Ímã forte bem aí. A seta mostra o sentido do campo: sai do norte (N) e vai para o sul (S)."
            showWire && frame.wire != null -> "Tem uma linha vibrando a 60 Hz: deve ser fio ligado. Confere com um detector de parede antes de furar."
            frame.cells < 20 -> "Passa o celular rente à superfície, devagar, em linhas. Depois dá um passo para trás para ver o rastro."
            else -> "Já são ${frame.cells} pontos. Dá um passo para trás para ver o mapa; o vermelho é onde o campo é forte."
        }
        HelioSays(talk)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(if (!canWire) "Fio: lê devagar" else if (showWire) "Fio 60 Hz ✓" else "Fio 60 Hz", Modifier.weight(1f)) { if (canWire) showWire = !showWire }
            GhostButton("Limpar rastro", Modifier.weight(1f)) { layer.clear() }
            PrimaryButton(if (System.currentTimeMillis() - savedAt < 4000) "Salvo ✓" else "Salvar", Modifier.weight(1f)) {
                savedAt = System.currentTimeMillis()
                val map = layer.map
                runCatching {
                    HelioStore.record(
                        StoreLogic.CAMPO, "mapa", if (map.magnet() != null) 1 else 0, "Mapa pela câmera: ${map.summary()}".take(StoreLogic.MAX_TITLE),
                        mapOf("pontos" to map.size.toString(), "pico" to "+${FieldLogic.fmt(map.peak())} µT", "60 Hz" to map.humCells().size.toString()),
                    )
                }
            }
        }
        if (!canWire) Text(
            "Para ver fio ligado o celular precisa ler o campo pelo menos ${FieldLogic.HUM_MIN_RATE.roundToInt()} vezes por segundo; este está lendo ${r.rate.roundToInt()}.",
            style = T.small, color = p.muted,
        )
    }
}

/** Pede "Dispositivos próximos" e a localização (o Android exige as duas para ouvir os anúncios Bluetooth e listar redes). */
@Composable
private fun rememberRadarPermission(onResult: (Boolean) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult(BtRadar.allowed(ctx)) }
    return { runCatching { ask.launch(BtRadar.permissions()) } }
}

/**
 * Caça ao rastreador: escolha o aparelho (rastreadores para conferir primeiro), ande em volta e siga o "quente".
 * O medidor (sinal, esquentando/esfriando e bip) funciona sempre; o mapa pela câmera pinta onde o sinal foi mais forte.
 */
@Composable
private fun HuntView(sensor: FieldSensor, r: FieldReading, said: String?, visible: Boolean, beepOn: Boolean, tone: ToneGenerator?, modifier: Modifier) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val live = remember { BtLive(ctx) }
    var allowed by remember { mutableStateOf(live.allowed()) }
    val askPerm = rememberRadarPermission { allowed = it }
    var btOn by remember { mutableStateOf(live.enabled()) }
    val target by FieldBus.target.collectAsState()
    var devices by remember { mutableStateOf<List<BtLive.Heard>>(emptyList()) }
    var rssi by remember { mutableStateOf<Float?>(null) }
    var trend by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(target == null) }
    var savedAt by remember { mutableLongStateOf(0L) }
    // bússola: para a direção do ponto quente, o giro de 360° e a seta que aponta para o rastreador
    val heading = remember { HeadingSensor(ctx) }
    var headNow by remember { mutableFloatStateOf(0f) }
    DisposableEffect(visible) {
        if (visible) heading.start()
        onDispose { heading.stop() }
    }
    val base by rememberUpdatedState(r.base)
    val layer = remember { HuntLayer(live, { FieldBus.target.value }, sensor, { base }, { if (heading.ready) heading.back else null }) }
    var bearing by remember { mutableStateOf<Bearing?>(null) }
    // giro de 360°: celular encostado no peito, uma volta devagar
    var spinning by remember { mutableStateOf(false) }
    var spinCover by remember { mutableFloatStateOf(0f) }
    var spinNote by remember { mutableStateOf<String?>(null) }
    val spinAsk by FieldBus.spin.collectAsState()
    LaunchedEffect(spinAsk) { if (spinAsk > 0 && FieldBus.target.value != null) spinning = true }
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        val sp = Spin()
        val end = System.currentTimeMillis() + 45_000
        spinNote = null
        while (System.currentTimeMillis() < end) {
            val addr = FieldBus.target.value ?: break
            live.rssi(addr, HuntLogic.FRESH_MS)?.let { if (heading.ready) sp.add(heading.back, it) }
            spinCover = sp.coverage()
            if (spinCover >= 330f) break
            delay(120)
        }
        val res = sp.result()
        val addr = FieldBus.target.value
        if (res != null && addr != null) {
            val m = rssi?.let { layer.model.meters(it) }
            BearingBook.put(Bearing(addr, res.azimuth, res.spread, m, "giro", System.currentTimeMillis()))
            spinNote = "Giro feito: diferença de ${res.contrast.roundToInt()} dB entre os lados. A seta aponta para ele (± ${res.spread.roundToInt()}°)."
        } else spinNote = if (spinCover < 300f) "A volta ficou incompleta. Gira de novo, bem devagar, até fechar o círculo." else
            "Não deu diferença entre os lados: ele pode estar muito perto ou atrás de muita coisa. Tenta de novo um pouco mais longe."
        spinning = false
    }
    val frames = remember { MutableStateFlow(FieldArFrame()) }
    val frame by frames.collectAsState()
    val reset by FieldBus.reset.collectAsState()
    LaunchedEffect(reset) { if (reset > 0) layer.clear() }
    LaunchedEffect(target) { layer.clear(); if (target != null) picking = false }

    DisposableEffect(visible, allowed, btOn) {
        if (visible && allowed && btOn) live.start()
        onDispose { live.stop() }
    }
    // medidor: o sinal do alvo, esquentando/esfriando (média de agora contra a de ~3 s atrás), e a lista para escolher
    LaunchedEffect(visible, allowed, btOn) {
        if (!visible || !allowed) return@LaunchedEffect
        val past = ArrayDeque<Float?>()
        while (true) {
            btOn = live.enabled()
            devices = live.devices()
            val now = FieldBus.target.value?.let { live.rssi(it, HuntLogic.FRESH_MS) }
            rssi = now
            past.addLast(now)
            if (past.size > 12) past.removeFirst()
            trend = HuntLogic.trend(now, past.firstOrNull())
            if (heading.ready) headNow = heading.heading
            bearing = FieldBus.target.value?.let { BearingBook.get(it) }
            delay(250)
        }
    }
    // bip de Geiger: mais rápido conforme esquenta
    LaunchedEffect(beepOn, visible, target) {
        if (!beepOn || !visible || target == null) return@LaunchedEffect
        while (true) {
            val v = rssi
            if (v == null) { delay(400); continue }
            runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 35) }
            delay(HuntLogic.beepGapMs(v.roundToInt()))
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!allowed || !btOn) {
            HelioSays(
                said ?: if (!allowed) "Para caçar o rastreador eu preciso ouvir o Bluetooth (\"Dispositivos próximos\" e localização). Só escuto: não conecto em nada."
                else "O Bluetooth está desligado. Liga ele no painel rápido que eu começo a ouvir.",
            )
            if (!allowed) PrimaryButton("Permitir", Modifier.fillMaxWidth()) { askPerm() }
            return@Column
        }
        val chosen = devices.firstOrNull { it.hit.addr == target }?.hit
        if (picking || target == null) {
            Text("Qual aparelho você quer achar?", style = T.bodyStrong, color = p.text)
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).glass(p, campoShape, elevation = 6.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (devices.isEmpty()) Text("Ouvindo… os aparelhos por perto aparecem aqui em alguns segundos.", style = T.small, color = p.muted, modifier = Modifier.padding(vertical = 10.dp))
                devices.take(25).forEach { d ->
                    val h = d.hit
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                            .pressable(label = "Caçar ${h.name ?: h.addr}") { FieldBus.target.value = h.addr; picking = false }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(if (h.suspect) fieldColor(2) else if (h.tracker != null) fieldColor(1) else Color(0xFF3A4458)))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.tracker?.short ?: h.name ?: h.maker ?: "Aparelho sem nome", style = T.body, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(if (h.suspect) "para conferir" else if (h.mine) "seu" else null, RadarLogic.band(h.rssi)).joinToString(" · "),
                                style = T.small, color = p.muted, maxLines = 1,
                            )
                        }
                        Text(HuntLogic.fmt(d.smooth.roundToInt()), style = T.small, color = p.muted)
                    }
                }
            }
            HelioSays(said ?: "Rastreadores que não são seus vêm primeiro, em vermelho. Toca no que você quer achar.")
            return@Column
        }
        // medidor
        val v = rssi?.roundToInt()
        Column(Modifier.fillMaxWidth().glass(p, campoShape, elevation = 6.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(chosen?.tracker?.short ?: chosen?.name ?: "Aparelho escolhido", style = T.bodyStrong, color = p.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (v == null) "sem sinal" else "${HuntLogic.fmt(v)} · ${HuntLogic.trendText(trend)}", style = T.small.copy(fontWeight = FontWeight.SemiBold), color = if (v == null) p.muted else fieldColor(HuntLogic.level(v)))
            }
            val heat = v?.let { HuntLogic.heat(it) } ?: 0f
            Row(Modifier.fillMaxWidth().height(18.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(20) { i ->
                    val on = i < (heat * 20).roundToInt()
                    Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(3.dp)).background(if (on) fieldColor(if (i < 8) 0 else if (i < 15) 1 else 2) else segOff()))
                }
            }
        }
        // distância pelo sinal (medida aqui quando a caça já tem mapa) e a seta de bússola
        val meters = v?.let { (if (frame.fitted) frame.meters else null) ?: layer.model.meters(it.toFloat()) }
        val b = bearing
        Row(Modifier.fillMaxWidth().glass(p, campoShape, elevation = 6.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Compass(b?.let { HeadingLogic.rel(it.azimuth, headNow) }, b?.spread ?: 0f, Modifier.size(64.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (b == null) "Direção ainda não medida" else HeadingLogic.side(HeadingLogic.rel(b.azimuth, headNow)).replaceFirstChar { it.uppercase() },
                    style = T.bodyStrong, color = p.text,
                )
                Text(
                    listOfNotNull(
                        meters?.let { "~${PathLoss.fmt(it)}" + if (frame.fitted) " (medido aqui)" else " (estimado)" },
                        b?.let { "direção pelo ${it.source}" },
                    ).joinToString(" · ").ifEmpty { "Faça o giro de 360° ou ande com a câmera" },
                    style = T.small, color = p.muted,
                )
            }
        }
        if (spinning) {
            Column(Modifier.fillMaxWidth().weight(1f).glass(p, campoShape, elevation = 6.dp).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Giro de 360°", style = T.title, color = p.text)
                Canvas(Modifier.size(140.dp).semantics { contentDescription = "Volta: ${spinCover.roundToInt()} de 360 graus" }) {
                    val sw = 10.dp.toPx()
                    drawArc(SegOff, 0f, 360f, false, style = Stroke(sw))
                    drawArc(fieldColor(if (spinCover >= 330f) 0 else 1), -90f, spinCover, false, style = Stroke(sw, cap = StrokeCap.Round))
                }
                Text("Encoste o celular no peito, com a tela virada para você, e gire devagar uma volta inteira. Seu corpo faz sombra no sinal.", style = T.body, color = p.text, textAlign = TextAlign.Center)
                GhostButton("Cancelar") { spinning = false }
            }
        } else ArGate(said, Modifier.weight(1f), fallback = {}) {
            ArBox(layer, frames, visible, false, Modifier.weight(1f))
        }
        val dist = frame.hotDistance
        HelioSays(
            said ?: spinNote ?: when {
                frame.fused -> "O ponto mais forte do Bluetooth bate com um ímã forte: provável rastreador com fixação magnética. Olha ali com a lanterna."
                else -> HuntLogic.tip(v, trend, frame.cells, frame.pins.isNotEmpty()) +
                    if (dist != null && frame.pins.isNotEmpty()) " O ponto mais forte está a ${FieldLogic.fmt(dist)} m." else ""
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Trocar", Modifier.weight(1f)) { picking = true }
            GhostButton(if (spinning) "Girando…" else "Giro 360°", Modifier.weight(1f)) { if (!spinning) spinning = true }
            GhostButton("Limpar", Modifier.weight(1f)) { layer.clear() }
            PrimaryButton(if (System.currentTimeMillis() - savedAt < 4000) "Anotado ✓" else "Achei!", Modifier.weight(1f)) {
                savedAt = System.currentTimeMillis()
                val name = chosen?.tracker?.short ?: chosen?.name ?: "Aparelho Bluetooth"
                runCatching {
                    HelioStore.record(
                        StoreLogic.CAMPO, "rastreador", if (chosen?.suspect == true) 2 else 0, "Rastreador caçado: $name",
                        mapOf("sinal" to (v?.let { HuntLogic.fmt(it) } ?: "sem sinal"), "pontos no mapa" to frame.cells.toString()),
                    )
                }
            }
        }
    }
}

/** Seta de bússola: aponta para o rastreador ([rel] graus em relação a para onde o celular aponta; null = sem direção). */
@Composable
private fun Compass(rel: Float?, spread: Float, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier.semantics { contentDescription = if (rel == null) "Sem direção" else "Rastreador ${HeadingLogic.side(rel)}" }) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val rad = size.minDimension / 2f
        drawCircle(SegOff, rad, c)
        drawCircle(p.muted.copy(alpha = 0.4f), rad, c, style = Stroke(1.dp.toPx()))
        if (rel == null) { drawCircle(p.muted.copy(alpha = 0.6f), 4.dp.toPx(), c); return@Canvas }
        // leque da dúvida e a seta
        drawArc(fieldColor(2).copy(alpha = 0.22f), rel - 90f - spread, spread * 2f, true, topLeft = Offset(c.x - rad, c.y - rad), size = Size(rad * 2f, rad * 2f))
        val a = (rel - 90f) * (Math.PI.toFloat() / 180f)
        val tip = Offset(c.x + rad * 0.82f * cos(a), c.y + rad * 0.82f * sin(a))
        drawLine(fieldColor(2), c, tip, 3.dp.toPx(), StrokeCap.Round)
        val back = a + Math.PI.toFloat()
        val hl = 9.dp.toPx()
        for (sg in listOf(0.5f, -0.5f)) drawLine(fieldColor(2), tip, Offset(tip.x + hl * cos(back + sg), tip.y + hl * sin(back + sg)), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White, 3.dp.toPx(), c)
    }
}

/** O que a varredura de quarto já tem (fica enquanto a tela do Campo está aberta). */
private class RoomState {
    var net by mutableStateOf<List<RoomFinding>?>(null)
    var netBusy by mutableStateOf(false)
    var bt by mutableStateOf<List<RoomFinding>?>(null)
    var btBusy by mutableStateOf(false)
    var cam by mutableStateOf<List<RoomFinding>?>(null)
    var camOpen by mutableStateOf(false)
    var checked by mutableStateOf(setOf<String>())
    var flagged by mutableStateOf(setOf<String>())
    var saved by mutableStateOf(false)

    fun all(): List<RoomFinding> =
        net.orEmpty() + bt.orEmpty() + (cam ?: RoomScanLogic.camFindings(0, false, 0)) + RoomScanLogic.lookFindings(checked, flagged)
}

/**
 * Varredura de quarto (hotel, Airbnb, sala de reunião): 1) rede, 2) Bluetooth, 3) câmera com lanterna
 * (reflexo de lente e ímã), 4) lugares para olhar, e o relatório no fim. Só escuta e olha: nada é atacado.
 */
@Composable
private fun RoomView(sensor: FieldSensor, r: FieldReading, said: String?, visible: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val st = remember { RoomState() }
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(BtRadar.allowed(ctx)) }
    val askPerm = rememberRadarPermission { allowed = it }
    val reset by FieldBus.reset.collectAsState()
    LaunchedEffect(reset) { if (reset > 0) { st.net = null; st.bt = null; st.cam = null; st.checked = emptySet(); st.flagged = emptySet(); st.saved = false } }

    if (st.camOpen) {
        // passada com a câmera e a lanterna
        val base by rememberUpdatedState(r.base)
        val layer = remember { RoomLayer(sensor, { base }) }
        val frames = remember { MutableStateFlow(FieldArFrame()) }
        val frame by frames.collectAsState()
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ArGate(said, Modifier.weight(1f)) { ArBox(layer, frames, visible, false, Modifier.weight(1f)) }
            HelioSays(
                said ?: when {
                    frame.lenses > 0 -> "Tem ${frame.lenses} reflexo(s) que ficam parados no mesmo lugar (círculo branco). Vai até lá e olha de perto com a lanterna."
                    frame.cells < 20 -> "Lanterna ligada. Mira devagar em tomadas, detector de fumaça, TV, quadros e relógios, mudando um pouco de ângulo."
                    else -> "Anéis finos = brilho visto agora. Se ele ficar no mesmo lugar quando você anda, vira um marcador."
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Recomeçar", Modifier.weight(1f)) { layer.clear() }
                PrimaryButton("Concluir passada", Modifier.weight(1f)) {
                    st.cam = RoomScanLogic.camFindings(frame.lenses, frame.strongMagnet, frame.cells)
                    st.camOpen = false
                }
            }
        }
        return
    }

    val all = st.all()
    val (worst, verdict) = RoomScanLogic.verdict(all)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Varredura de quarto", style = T.display.copy(fontSize = 24.sp), color = p.text, modifier = Modifier.weight(1f))
            Text("${listOf(st.net, st.bt, st.cam).count { it != null }} de 3 + olhar", style = T.small, color = p.muted)
        }
        // 1. rede
        RoomStep("1 · Rede", st.net, if (st.netBusy) "Varrendo…" else if (st.net == null) "Varrer rede" else "De novo", busy = st.netBusy) {
            if (!allowed) { askPerm(); return@RoomStep }
            st.netBusy = true
            scope.launch {
                val f = withContext(Dispatchers.IO) {
                    val wifi = runCatching { WifiRadar.scan(ctx) }.getOrNull()
                    val lan = runCatching { LanScan.scan(ctx) }.getOrNull()
                    val cams = lan?.takeIf { it.ok }?.found.orEmpty().filter { it.kind == LanLogic.Kind.CAMERA }.map { it.name ?: it.ip }
                    RoomScanLogic.netFindings(wifi?.spots.orEmpty().map { it.ssid }, cams, lan?.ok == true)
                }
                st.net = f
                st.netBusy = false
            }
        }
        // 2. Bluetooth (10 s ouvindo)
        RoomStep("2 · Bluetooth", st.bt, if (st.btBusy) "Ouvindo…" else if (st.bt == null) "Ouvir 10 s" else "De novo", busy = st.btBusy) {
            if (!allowed) { askPerm(); return@RoomStep }
            st.btBusy = true
            scope.launch {
                val live = BtLive(ctx)
                val ok = live.start()
                delay(10_000)
                val hits = live.devices(12_000).map { it.hit }
                live.stop()
                st.bt = if (!ok) listOf(RoomFinding(RoomScanLogic.BT, "Bluetooth desligado ou sem permissão", "Liga o Bluetooth e tenta de novo.", 1)) else RoomScanLogic.btFindings(hits)
                st.btBusy = false
            }
        }
        // 3. câmera com lanterna
        RoomStep("3 · Câmera e lanterna", st.cam, if (st.cam == null) "Abrir câmera" else "De novo") { st.camOpen = true }
        // 4. lugares para olhar
        Column(Modifier.fillMaxWidth().glass(p, campoShape, elevation = 6.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("4 · Olhar de perto", style = T.bodyStrong, color = p.text)
            RoomScanLogic.spots.forEach { s ->
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = T.body, color = p.text)
                        Text(s.hint, style = T.small, color = p.muted)
                    }
                    Pill("OK", s.id in st.checked) {
                        st.checked = if (s.id in st.checked) st.checked - s.id else st.checked + s.id
                        st.flagged = st.flagged - s.id
                    }
                    Spacer(Modifier.width(6.dp))
                    Pill("Estranho", s.id in st.flagged) {
                        st.flagged = if (s.id in st.flagged) st.flagged - s.id else st.flagged + s.id
                        st.checked = st.checked - s.id
                    }
                }
            }
        }
        // relatório
        Column(Modifier.fillMaxWidth().glass(p, campoShape, elevation = 6.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("RELATÓRIO", style = T.label, color = fieldColor(worst))
            all.forEach { f ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(if (f.level == 2) "🚨" else if (f.level == 1) "⚠️" else "✓", style = T.small, color = p.text, modifier = Modifier.width(26.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.title, style = T.small.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                        Text(f.detail, style = T.small, color = p.muted)
                    }
                }
            }
        }
        HelioSays(said ?: verdict)
        PrimaryButton(if (st.saved) "Relatório salvo ✓" else "Salvar relatório no Storage", Modifier.fillMaxWidth()) {
            st.saved = true
            runCatching {
                HelioStore.record(
                    StoreLogic.CAMPO, "quarto", worst, "Varredura de quarto: ${verdict}".take(StoreLogic.MAX_TITLE),
                    all.mapIndexed { i, f -> "${i + 1}. ${f.step}" to ((if (f.level == 2) "🚨 " else if (f.level == 1) "⚠️ " else "✓ ") + f.title) }.toMap(),
                )
            }
        }
    }
}

/** Um passo da varredura de quarto: título, o que achou (ou nada ainda) e o botão. */
@Composable
private fun RoomStep(title: String, found: List<RoomFinding>?, button: String, busy: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(p, campoShape, elevation = 6.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val worst = found?.maxOfOrNull { it.level }
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (worst == null) Color(0xFF3A4458) else fieldColor(worst)))
            Spacer(Modifier.width(8.dp))
            Text(title, style = T.bodyStrong, color = p.text, modifier = Modifier.weight(1f))
            GhostButton(button) { if (!busy) onClick() }
        }
        found?.forEach { f -> Text((if (f.level == 2) "🚨 " else if (f.level == 1) "⚠️ " else "✓ ") + f.title, style = T.small, color = p.text) }
    }
}

@Composable
private fun Chip(text: String, color: Color = Color(0xFFE8ECF4)) {
    Text(
        text, style = T.small.copy(fontWeight = FontWeight.SemiBold), color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xD90A0E17))
            .border(1.dp, Color(0xFF232C3E), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        textAlign = TextAlign.Center,
    )
}

/** Um rótulo solto sobre a imagem da câmera, na posição (px) do ponto. */
@Composable
private fun MapLabel(text: String, x: Float, y: Float, color: Color, dy: Float, chip: Boolean = false) {
    val density = LocalDensity.current
    val shift = with(density) { dy.dp.toPx() }
    Box(Modifier.offset { IntOffset((x - with(density) { if (chip) 0f else 5.dp.toPx() }).roundToInt(), (y + shift).roundToInt()) }) {
        if (chip) Chip(text, color) else Text(text, style = T.bodyStrong, color = color)
    }
}
