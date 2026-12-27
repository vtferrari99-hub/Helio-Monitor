package com.coffeelabs.monitor.ui

import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.assistant.MediaKey
import com.coffeelabs.monitor.brain.NoticeBook
import com.coffeelabs.monitor.brain.HelioNotice
import com.coffeelabs.monitor.control.DeviceControl
import com.coffeelabs.monitor.control.MediaControl
import com.coffeelabs.monitor.control.NowPlaying
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.HelioStage
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthPanel
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Motion
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val listShape = RoundedCornerShape(24.dp)
private val pillShape = RoundedCornerShape(22.dp)
private val SoundBlue = Color(0xFF5B9BFF)

/**
 * O Hélio do chat inicial com o som e as notificações (1.43.0). Fica numa camada por cima da tela, para poder sair
 * do lugar dele no topo ([home], com o tamanho [homeScale]) e flutuar até o canto de cima, encolhendo devagar.
 *
 * - Com música tocando no celular, ele dança: balança, pulsa no compasso, solta ondas e os átomos giram mais rápido.
 *   Aparelho em risco vence a dança ([DockLogic.dances]).
 * - Toque nele: voa para o canto e abre o pop-up do som (música, tempo em onda, anterior / tocar / próxima e o volume
 *   em pé). Tocar na tela do chat fecha e ele volta. Fora do pop-up, a seta para baixo abre as notificações do Hélio.
 * - Aviso que chega no meio da conversa: mesmo voo, e abrem as notificações com botão de fechar. O chat não escurece
 *   e continua na sua mão. 2.8.0: o cartão ficou pequeno, uma linha por aviso ([SlimNotesCard]); tocar na linha abre o
 *   aviso com "Pôr no chat" e "Apagar". Com o Hélio embaixo ([low]) ele não voa: o cartão abre logo acima dele, e o
 *   toque nele abre os avisos (o som fica no botão de música do cartão; sem avisos, o toque abre o som).
 *
 * Nada de login, internet ou gravação: botões de mídia e volume do próprio Android, e o nome da música lido na hora
 * pelo acesso a notificações que o Hélio já tem ([NowPlaying]).
 */
@Composable
internal fun HelioDock(
    visible: Boolean,
    home: () -> Offset,
    homeScale: () -> Float,
    /** Todos os avisos do Hélio, na ordem do cartão (1.56.0: ficam até você apagar). */
    notices: List<HelioNotice>,
    /** A trava trancou as memórias: o cartão não mostra nada até a digital. */
    locked: Boolean,
    onNoticeChat: (Long) -> Unit,
    onNoticeDrop: (Long) -> Unit,
    onNoticeClear: () -> Unit,
    /** Você viu esses avisos: o cartão não abre mais sozinho por causa deles. */
    onNoticesSeen: (Set<Long>) -> Unit,
    /** Teclado aberto: sobra pouca tela, então as notificações ficam baixinhas (rolam) para a conversa continuar à vista. */
    compact: Boolean = false,
    /** Até onde as notificações abertas no meio da conversa cobrem a tela (px a partir do alto; 0 = não cobrem): a conversa desce para baixo delas. */
    onCover: (Float) -> Unit = {},
    /** 2.8.0: o Hélio mora embaixo, perto da barra de escrever: os avisos abrem pequenos, logo acima dele, sem ele voar. */
    low: Boolean = false,
    /** Espaço à direita do cartão de avisos, com o Hélio embaixo (o da fila de cartões "Agora"). */
    sideGap: androidx.compose.ui.unit.Dp = 16.dp,
    /** 2.9.0: a fila de cartões "Agora" está na tela: os avisos moram no card do Hélio (abrem ali), e o toque no Hélio abre sempre o som. */
    side: Boolean = false,
) {
    val ctx = LocalContext.current.applicationContext
    val media = remember { MediaControl(ctx) }
    val device = remember { DeviceControl(ctx) }
    val now = remember { NowPlaying(ctx) }
    val scope = rememberCoroutineScope()

    var playing by remember { mutableStateOf(false) }
    var volume by remember { mutableIntStateOf(50) }
    var dragging by remember { mutableStateOf(false) }
    var track by remember { mutableStateOf<NowPlaying.Track?>(null) }
    var access by remember { mutableStateOf(true) }

    // qual pop-up você quer ([card]) e qual está desenhado agora ([shown]: só troca com o Hélio já no canto)
    var card by remember { mutableStateOf(DockLogic.Card.NONE) }
    var shown by remember { mutableStateOf(DockLogic.Card.NONE) }
    var listOpen by remember { mutableStateOf(false) }
    // vistos nesta tela (número e hora), enquanto o "visto" ainda está sendo gravado
    var seen by remember { mutableStateOf(emptySet<Pair<Long, Long>>()) }
    // 0 = no lugar dele, no topo; 1 = no canto do pop-up
    val fly = remember { Animatable(0f) }
    // 0 = pop-up fechado; 1 = aberto
    val reveal = remember { Animatable(0f) }
    val deck = notices
    val fresh = deck.filter { !it.seen && (it.id to it.time) !in seen }
    fun markSeen(list: List<HelioNotice>) {
        val now = list.filter { !it.seen }
        if (now.isEmpty()) return
        seen = seen + now.map { it.id to it.time }
        onNoticesSeen(now.map { it.id }.toSet())
    }

    // o que está tocando e o volume, lidos de novo enquanto a tela está aberta (o volume pode mudar pelos botões do
    // celular). O nome da música só é lido com o pop-up do som aberto.
    val cardNow by rememberUpdatedState(card)
    val draggingNow by rememberUpdatedState(dragging)
    LaunchedEffect(visible) {
        while (visible) {
            val wantTrack = cardNow == DockLogic.Card.SOUND
            val on = withContext(Dispatchers.Default) { media.playing() }
            val vol = withContext(Dispatchers.Default) { runCatching { device.volume(DeviceControl.Stream.MEDIA) }.getOrDefault(-1) }
            val t = if (wantTrack) withContext(Dispatchers.Default) { now.track() } else null
            val ok = if (wantTrack) withContext(Dispatchers.Default) { now.allowed() } else true
            playing = on
            if (vol >= 0 && !draggingNow) volume = vol
            if (wantTrack) { track = t; access = ok }
            delay(if (wantTrack) 500L else 800L)
        }
    }
    fun press(k: MediaKey) {
        scope.launch {
            withContext(Dispatchers.Default) { media.key(k) }
            delay(400)
            playing = withContext(Dispatchers.Default) { media.playing() }
        }
    }
    fun setVolume(v: Int) {
        val pct = v.coerceIn(0, 100)
        if (pct == volume) return
        volume = pct
        scope.launch(Dispatchers.Default) { device.setVolume(DeviceControl.Stream.MEDIA, pct, showUi = false) }
    }
    fun close() {
        // fechou: os avisos que estavam à vista contam como vistos (não reabrem sozinhos)
        if (card == DockLogic.Card.NOTES || listOpen) markSeen(deck)
        card = DockLogic.Card.NONE
    }

    // 2.9.0: o card do Hélio, na fila da direita, mostra quantos avisos há; o toque nele abre (ou fecha) os avisos
    androidx.compose.runtime.SideEffect {
        TalkLow.fresh = fresh.size; TalkLow.total = deck.size; TalkLow.risk = fresh.any { it.tone == 2 }
        TalkLow.locked = locked; TalkLow.notesOpen = card == DockLogic.Card.NOTES
    }
    val taps = TalkLow.cardTaps
    var tapsDone by remember { mutableIntStateOf(taps) }
    LaunchedEffect(taps) {
        if (taps != tapsDone) {
            tapsDone = taps
            if (card == DockLogic.Card.NOTES) close() else card = DockLogic.onTapCard(card)
        }
    }
    // fechou: as falas descem junto com o pop-up, sem esperar ele sumir
    LaunchedEffect(card) { if (card == DockLogic.Card.NONE) TalkLow.lift = 0f }

    // aviso novo abre as notificações sozinho (sem passar por cima do pop-up do som); com o card à direita, só o de risco
    LaunchedEffect(deck, card, side) {
        val live = deck.map { it.id to it.time }.toSet()
        if (seen.any { it !in live }) seen = seen.filter { it in live }.toSet()
        val next = DockLogic.onQueue(card, deck.isEmpty(), fresh.isNotEmpty(), side, fresh.any { it.tone == 2 })
        if (next != card) card = next
    }
    // o voo e o pop-up: primeiro ele chega no canto, depois o pop-up abre; para fechar, o contrário
    LaunchedEffect(card, low) {
        if (card != DockLogic.Card.NONE) {
            if (shown != DockLogic.Card.NONE && shown != card) reveal.animateTo(0f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(200)))
            // Hélio embaixo: os avisos abrem ao lado dele, então ele fica (ou volta) no lugar
            if (DockLogic.stays(card, low)) {
                if (fly.value > 0f) fly.animateTo(0f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop((DockLogic.BACK_MS * fly.value).toInt().coerceAtLeast(1)), easing = LinearEasing))
            } else if (fly.value < 1f) fly.animateTo(1f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop((DockLogic.GO_MS * (1f - fly.value)).toInt().coerceAtLeast(1)), easing = LinearEasing))
            shown = card
            reveal.animateTo(1f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(600), easing = Motion.Enter))
        } else {
            reveal.animateTo(0f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(260)))
            shown = DockLogic.Card.NONE
            listOpen = false
            fly.animateTo(0f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop((DockLogic.BACK_MS * fly.value).toInt().coerceAtLeast(1)), easing = LinearEasing))
        }
    }

    LaunchedEffect(shown, low, side) {
        if (shown != DockLogic.Card.NOTES || low) onCover(0f)
        // só o pop-up que abre em cima do Hélio pede espaço à conversa: o som, e os avisos quando não estão no card
        val lifts = low && (shown == DockLogic.Card.SOUND || (shown == DockLogic.Card.NOTES && !side))
        if (!lifts) TalkLow.lift = 0f
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { TalkLow.lift = 0f } }

    val dancing = DockLogic.dances(playing, Helio.alarm)
    val dance by animateFloatAsState(if (dancing) 1f else 0f, tween(900), label = "danca")
    val inf = rememberInfiniteTransition(label = "helioDock")
    val bob by inf.animateFloat(-1f, 1f, infiniteRepeatable(tween((2600 * Helio.pace).toInt(), easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "flutua")
    val lean by inf.animateFloat(-1f, 1f, infiniteRepeatable(tween((4300 * Helio.pace).toInt(), easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "balanca")
    val beat by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(DockLogic.BEAT_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "batida")
    val sway by inf.animateFloat(-1f, 1f, infiniteRepeatable(tween(DockLogic.SWAY_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "gingado")
    val wave by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(DockLogic.WAVE_MS, easing = LinearEasing)), label = "ondas")

    var layerAt by remember { mutableStateOf(Offset.Zero) }
    var spot by remember { mutableStateOf(Offset.Unspecified) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { layerAt = it.positionInRoot() }) {
        // âncora invisível: o lugar do Hélio no canto do pop-up (a mesma conta do cartão: 12 de margem + 16 de dentro)
        Box(
            Modifier
                .helioTopPadding()
                .padding(start = 28.dp, top = 28.dp)
                .size(width = 72.dp, height = 56.dp)
                .onGloballyPositioned { spot = it.boundsInRoot().center },
        )

        // pop-up do som no alto: o resto da tela escurece e tocar nela fecha. Embaixo (2.9.0) a conversa fica à vista e sobe.
        if (shown == DockLogic.Card.SOUND && !low) Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = reveal.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Fechar o som") { close() },
        )

        val onToggle = {
            val go = !playing
            playing = go
            press(if (go) MediaKey.PLAY else MediaKey.PAUSE)
        }
        if (low && shown == DockLogic.Card.SOUND) LowNotes(home, homeScale, { layerAt }, sideGap, { reveal.value }, maxWidth = DockLogic.SOUND_MAX_W.dp) {
            // 2.9.0: o som abre logo acima do Hélio, sem ele voar, com a capa da música
            CoverSoundCard(
                track, playing, access, volume, helioSlot = false, compact = compact,
                onPrev = { press(MediaKey.PREV) }, onToggle = onToggle, onNext = { press(MediaKey.NEXT) },
                onVolume = { setVolume(it) }, onDragging = { dragging = it }, onClose = { close() },
            )
        } else if (side && shown == DockLogic.Card.NOTES) SideNotes({ TalkLow.cardAt }, { layerAt }, { reveal.value }) {
            // 2.9.0: os avisos abrem encostados no card do Hélio, na direita
            SlimNotesCard(
                deck, fresh.map { it.id }.toSet(), DockLogic.slimList(compact), helioSlot = false, onNoticeChat, onNoticeDrop, onNoticeClear,
                onSound = null, onClose = { close() }, atCard = true, locked = locked,
            )
        } else if (low && shown == DockLogic.Card.NOTES) LowNotes(home, homeScale, { layerAt }, sideGap, { reveal.value }) {
            SlimNotesCard(
                deck, fresh.map { it.id }.toSet(), DockLogic.slimList(compact), helioSlot = false, onNoticeChat, onNoticeDrop, onNoticeClear,
                onSound = { markSeen(deck); card = DockLogic.Card.SOUND }, onClose = { close() },
            )
        } else if (shown != DockLogic.Card.NONE) Column(
            Modifier
                .helioTopPadding()
                .padding(12.dp)
                .fillMaxWidth()
                // medido antes do efeito de abrir, para valer o tamanho final do cartão
                .onGloballyPositioned { if (shown == DockLogic.Card.NOTES && !low) onCover(it.boundsInRoot().bottom) }
                .bloom { reveal.value },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (shown == DockLogic.Card.SOUND) {
                // o cartão ocupa a largura toda: o canto de cima, à esquerda, é onde o Hélio pousa
                CoverSoundCard(
                    track, playing, access, volume, helioSlot = true, compact = compact,
                    onPrev = { press(MediaKey.PREV) }, onToggle = onToggle, onNext = { press(MediaKey.NEXT) },
                    onVolume = { setVolume(it) }, onDragging = { dragging = it }, onClose = { close() },
                )
                if (listOpen) NotesPanel(deck, locked, fresh.map { it.id }.toSet(), onNoticeChat, onNoticeDrop, onNoticeClear)
                else ArrowKey(waiting = fresh.isNotEmpty()) { listOpen = true; markSeen(deck) }
            } else SlimNotesCard(deck, fresh.map { it.id }.toSet(), DockLogic.slimList(compact), helioSlot = true, onNoticeChat, onNoticeDrop, onNoticeClear, onSound = null, onClose = { close() })
        }

        // o Hélio (um só), por cima de tudo: no topo, a caminho ou no canto do pop-up
        Box(
            Modifier
                .graphicsLayer {
                    val h = home()
                    if (!h.isSpecified) { alpha = 0f; return@graphicsLayer }
                    val c = if (spot.isSpecified) spot else h
                    val t = fly.value
                    val s = DockLogic.flyScale(t, homeScale())
                    val k = s / TalkLayout.HELIO_SMALL
                    val g = s / TalkLayout.HELIO_BIG
                    val d = dance
                    translationX = DockLogic.flyX(t, h.x, c.x) - layerAt.x - size.width / 2f +
                        lean * 1.5.dp.toPx() * k * (1f - d) + d * sway * 6.dp.toPx() * g
                    translationY = DockLogic.flyY(t, h.y, c.y, 16.dp.toPx()) - layerAt.y - size.height / 2f +
                        bob * 2.5.dp.toPx() * k * (1f - d) - d * beat * 5.dp.toPx() * g
                    rotationZ = lean * 3f * (1f - d) + d * sway * 8f
                    // no compasso ele "amassa" de leve: mais largo e mais baixo
                    scaleX = s * (1f + d * 0.06f * beat)
                    scaleY = s * (1f - d * 0.04f * beat)
                }
                .semantics {
                    contentDescription = if (card != DockLogic.Card.NONE) "Hélio. Toque para fechar."
                    else if (DockLogic.onTapHelio(card, low, deck.isNotEmpty() && !locked, side) == DockLogic.Card.NOTES) "Hélio. Toque para abrir os avisos." else "Hélio. Toque para abrir o som."
                }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                    if (card == DockLogic.Card.NONE) card = DockLogic.onTapHelio(card, low, deck.isNotEmpty() && !locked, side) else close()
                },
            contentAlignment = Alignment.Center,
        ) {
            // ondas de som saindo dele enquanto dança
            Canvas(Modifier.matchParentSize()) {
                val d = dance
                if (d > 0.01f) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val base = size.width * 0.21f
                    for (i in 0 until 3) {
                        val p = (wave + i / 3f) % 1f
                        drawCircle(Helio.glow.copy(alpha = 0.5f * (1f - p) * d), radius = base * (1.1f + 1.2f * p), center = c, style = Stroke(width = 2.dp.toPx()))
                    }
                }
            }
            HelioStage(thinking = false, tempo = DockLogic.tempo(dancing))
        }
    }
}

/** Abre a partir do Hélio no canto: um círculo que cresce de onde ele está, com o conteúdo chegando junto. */
private fun Modifier.bloom(progress: () -> Float): Modifier = this
    .graphicsLayer {
        val r = progress().coerceIn(0f, 1f)
        alpha = r
        val sc = 0.92f + 0.08f * r
        scaleX = sc
        scaleY = sc
        if (size.width > 0f && size.height > 0f) transformOrigin = TransformOrigin(52.dp.toPx() / size.width, (44.dp.toPx() / size.height).coerceAtMost(1f))
    }
    .drawWithContent {
        val r = progress().coerceIn(0f, 1f)
        if (r >= 0.999f) drawContent() else {
            val start = 22.dp.toPx()
            val far = hypot(size.width, size.height)
            val circle = Path().apply { addOval(Rect(center = Offset(52.dp.toPx(), 44.dp.toPx()), radius = start + (far - start) * r)) }
            clipPath(circle) { this@drawWithContent.drawContent() }
        }
    }

/** Toque dentro do cartão não vaza para a tela de trás (que fecharia o pop-up). */
private fun Modifier.holdTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** Três barrinhas que sobem e descem: tem som saindo. */
@Composable
internal fun EqBars() {
    val inf = rememberInfiniteTransition(label = "eq")
    val a by inf.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a")
    val b by inf.animateFloat(1f, 0.3f, infiniteRepeatable(tween(410, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b")
    Canvas(Modifier.size(width = 13.dp, height = 12.dp)) {
        val w = 3.dp.toPx()
        val gap = 2.dp.toPx()
        listOf(a, b, (a + b) / 2f).forEachIndexed { i, h ->
            val bar = size.height * h.coerceIn(0.2f, 1f)
            drawRoundRect(SoundBlue, topLeft = Offset(i * (w + gap), size.height - bar), size = Size(w, bar), cornerRadius = CornerRadius(w / 2f))
        }
    }
}

/** Fora do pop-up do som: a seta para baixo que abre as notificações do Hélio. O ponto âmbar avisa que tem aviso esperando. */
@Composable
private fun ArrowKey(waiting: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.holdTaps()) {
        Box(
            Modifier.size(48.dp).depthKey(CircleShape).clickable(onClickLabel = "Abrir as notificações do Hélio", role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Ic.down, contentDescription = if (waiting) "Abrir as notificações do Hélio: tem aviso esperando" else "Abrir as notificações do Hélio", tint = Depth.text, modifier = Modifier.size(22.dp))
        }
        if (waiting) Box(Modifier.align(Alignment.TopEnd).size(11.dp).clip(CircleShape).background(Depth.panel).padding(2.dp).clip(CircleShape).background(p.warn))
    }
}

/** As notificações abertas pela seta, embaixo do pop-up do som. Com a trava acionada, só o aviso de trancado. */
@Composable
private fun NotesPanel(deck: List<HelioNotice>, locked: Boolean, fresh: Set<Long>, onChat: (Long) -> Unit, onDrop: (Long) -> Unit, onClear: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().depthPanel(listShape).holdTaps().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("NOTIFICAÇÕES DO HÉLIO", style = T.tiny, color = Depth.muted, maxLines = 1, modifier = Modifier.weight(1f))
            if (!locked && deck.isNotEmpty()) Text(DockLogic.countLabel(deck.size), style = T.tiny, color = Depth.muted, maxLines = 1)
        }
        when {
            locked -> Text("Trancadas pela trava. Destranque as memórias com a digital para ver.", style = T.body, color = Depth.muted)
            deck.isEmpty() -> Text("Nenhuma notificação por aqui.", style = T.body, color = Depth.muted)
            else -> NotesList(deck, fresh, 360, onChat, onDrop, onClear)
        }
    }
}

/**
 * Cada aviso com a hora, "Pôr no chat" e o X (apaga só aquele); no fim, "Apagar todas", que pede um segundo toque.
 * Nada sai sozinho: o aviso fica até você apagar. Rola se forem muitos.
 */
@Composable
private fun NotesList(deck: List<HelioNotice>, fresh: Set<Long>, maxHeightDp: Int, onChat: (Long) -> Unit, onDrop: (Long) -> Unit, onClear: () -> Unit) {
    val p = LocalPalette.current
    val zone = remember { java.time.ZoneId.systemDefault() }
    var armed by remember { mutableStateOf(false) }
    // o segundo toque de "Apagar todas" vale por 4 segundos
    LaunchedEffect(armed) { if (armed) { delay(4000); armed = false } }
    Column(
        Modifier.fillMaxWidth().heightIn(max = maxHeightDp.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        deck.forEach { n ->
            key(n.id) {
                val dot = when (n.tone) {
                    2 -> Depth.danger
                    1 -> p.warn
                    else -> p.good
                }
                val isNew = n.id in fresh
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.padding(top = 6.dp).size(if (isNew) 10.dp else 8.dp).clip(CircleShape).background(if (isNew) dot else dot.copy(alpha = 0.55f)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (n.title.isNotBlank()) Text(n.title, style = T.bodyStrong, color = Depth.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (n.text.isNotBlank()) Text(n.text, style = T.body, color = if (n.title.isBlank()) Depth.text else Depth.muted, maxLines = 7, overflow = TextOverflow.Ellipsis)
                        Text(
                            NoticeBook.whenLabel(n.time, System.currentTimeMillis(), zone) + if (isNew) " · nova" else "",
                            style = T.tiny, color = if (isNew) dot else Depth.muted, maxLines = 1,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .heightIn(min = 44.dp)
                                    .depthKey(pillShape)
                                    .clickable(onClickLabel = "Pôr este aviso na conversa", role = Role.Button) { onChat(n.id) }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("Pôr no chat", style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = Depth.text, maxLines = 1)
                            }
                            Box(
                                Modifier.size(44.dp).depthKey(CircleShape).clickable(onClickLabel = "Apagar esta notificação", role = Role.Button) { onDrop(n.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Ic.close, contentDescription = "Apagar esta notificação", tint = Depth.muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        if (DockLogic.clearVisible(deck.size)) Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(pillShape)
                .then(if (armed) Modifier.background(Depth.danger.copy(alpha = 0.18f)) else Modifier)
                .border(1.dp, Depth.danger.copy(alpha = if (armed) 1f else 0.6f), pillShape)
                .clickable(onClickLabel = DockLogic.clearLabel(armed, deck.size), role = Role.Button) {
                    if (armed) { armed = false; onClear() } else armed = true
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(DockLogic.clearLabel(armed, deck.size), style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = Depth.danger, maxLines = 1)
        }
    }
}
