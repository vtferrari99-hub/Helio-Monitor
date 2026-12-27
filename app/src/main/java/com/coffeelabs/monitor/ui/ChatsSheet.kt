package com.coffeelabs.monitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.ui.kit.AnimSpeed
import com.coffeelabs.monitor.ui.kit.Look2Logic
import com.coffeelabs.monitor.ui.kit.Orb
import com.coffeelabs.monitor.ui.kit.OrbTrack
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Os chats em folha (2.0.0). A lista sobe de baixo, com o Hélio à vista no alto; o chat escolhido nasce da linha tocada e
 * cresce até a tela inteira, enquanto a esfera voa para a faixa de baixo. A lista e os painéis seguem o dedo: ao
 * soltar, a mola continua na mesma velocidade. As molas são as do canvas (rigidez e amortecimento iguais), e a
 * velocidade escolhida em Configurações → Animações vale aqui também.
 *
 * 2.6.0: no Fold aberto não há folha: a lista fica fixa à esquerda ([SideLogic]) e o chat ocupa o resto, com a largura de
 * um celular. O chat é o mesmo dos dois jeitos (no mesmo lugar do código): dobrar e abrir não perde o que você escrevia.
 */
@Composable
internal fun ChatsSheet(vm: MonitorViewModel, onAction: (ChatAction) -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val open = ChatsDrawer.open
    /** 0 = lista fechada, 1 = aberta. */
    val sheet = remember { Animatable(0f) }
    /** O chat nascendo da linha: 0 = do tamanho dela, 1 = a tela inteira. */
    var morph by remember { mutableFloatStateOf(1f) }
    var from by remember { mutableStateOf<Rect?>(null) }
    var lastRow by remember { mutableStateOf<Rect?>(null) }
    val job = remember { arrayOfNulls<Job>(1) }
    val flight = remember { Animatable(1f) }
    var start by remember { mutableStateOf(Offset.Unspecified) }

    // ---------- 2.6.0: duas partes ----------
    val conf = LocalConfiguration.current
    val ctx = LocalContext.current.applicationContext
    val side = SideLogic.fits(conf.smallestScreenWidthDp, conf.screenWidthDp)
    val rooms by vm.rooms.collectAsState()
    val seen by vm.visible.collectAsState()
    // com as memórias trancadas a lista fica aberta: é nela que está o botão de destrancar
    val rail = side && SideLook.rail && !rooms.locked
    val listW by animateDpAsState(SideLogic.width(rail).dp, tween(AnimSpeed.pop(SideLogic.MOVE_MS), easing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)), label = "listaFixa")
    LaunchedEffect(side, seen) { if (side && seen) NowBus.watch(ctx) }
    // "voltar" no alto de um painel, com a lista já à vista: volta para o Hélio
    LaunchedEffect(ChatsDrawer.home) { if (ChatsDrawer.home) { ChatsDrawer.home = false; vm.closeGithub(); vm.openRoom(com.coffeelabs.monitor.brain.ChatBook.GERAL) } }

    val lastSide = remember { arrayOfNulls<Boolean>(1) }
    LaunchedEffect(open, side) {
        // o pedido de abrir veio com a tela já em duas partes? (abrir o Fold com a folha aberta não conta)
        val asked = lastSide[0] == side
        lastSide[0] = side
        if (side) {
            // o botão "Chats" abre e encolhe a lista fixa
            if (open) { ChatsDrawer.open = false; if (asked && !rooms.locked) SideLook.setRail(ctx, !SideLook.rail) }
            sheet.snapTo(0f)
        } else if (open) sheet.animateTo(1f, spring(0.90f, AnimSpeed.popStiff(260f)))
        else if (from == null) sheet.animateTo(0f, spring(1f, AnimSpeed.popStiff(320f)))
    }
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1200); warm = true }
    val shown by remember { derivedStateOf { sheet.value > 0.001f } }
    BackHandler(enabled = open && !side) { ChatsDrawer.open = false }

    /** Escolheu um chat: o conteúdo novo já entra recortado na linha e cresce dela. */
    fun pick(row: Rect?) {
        val home = OrbTrack.home
        OrbTrack.strip = Offset.Unspecified
        start = home
        job[0]?.cancel()
        if (row == null) return
        lastRow = row
        morph = 0f
        from = row
        if (home.isSpecified) {
            OrbTrack.flying = true
            scope.launch {
                flight.snapTo(0f)
                flight.animateTo(1f, spring(0.82f, AnimSpeed.popStiff(150f)))
                OrbTrack.flying = false
            }
        }
        job[0] = scope.launch {
            animate(0f, 1f, animationSpec = spring(0.92f, AnimSpeed.popStiff(230f), 0.0005f)) { v, _ -> morph = v }
            if (!ChatsDrawer.open) sheet.snapTo(0f)
            morph = 1f
            from = null
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(if (side) ColorLook.barBg else Color(0xFF04060C))) {
        val density = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val topGap = helioTopInset() + 104.dp
        val corner = with(density) { 28.dp.toPx() }
        // ---------- o chat de agora: por baixo da lista, ou crescendo por cima dela ----------
        Box(
            Modifier
                .fillMaxSize()
                // o chat muda de largura uma vez só, já no começo: quem anda é a lista, por cima
                .then(if (side) Modifier.padding(start = SideLogic.width(rail).dp).clipToBounds() else Modifier)
                .zIndex(if (from != null) 2f else 0f)
                // só no desenho (não é uma camada com recorte): as medidas de dentro (onde a esfera e a barra estão) não mudam
                .drawWithContent {
                    val f = from
                    if (f != null) {
                        val k = morph
                        val l = Look2Logic.grow(f.left, 0f, k)
                        val t = Look2Logic.grow(f.top, 0f, k)
                        val r = Look2Logic.grow(f.right, size.width, k)
                        val b = Look2Logic.grow(f.bottom, size.height, k)
                        val c = Look2Logic.grow(corner * 0.7f, if (k >= 0.999f) 0f else corner, k).coerceAtLeast(0f)
                        val path = Path().apply { addRoundRect(RoundRect(l, t, maxOf(l, r), maxOf(t, b), CornerRadius(c))) }
                        clipPath(path) {
                            // o conteúdo acompanha a linha enquanto cresce
                            translate(top = f.top * 0.55f * (1f - k.coerceIn(0f, 1f))) { this@drawWithContent.drawContent() }
                        }
                    } else {
                        val z = 1f - 0.05f * sheet.value.coerceIn(0f, 1f)
                        if (z > 0.9999f) drawContent() else scale(z, pivot = Offset(size.width / 2f, 0f)) { this@drawWithContent.drawContent() }
                    }
                },
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { }) { CompositionLocalProvider(LocalSide provides side) { content() } }
            if (shown && from == null) Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = sheet.value.coerceIn(0f, 1f) }
                    .background(Color.Black.copy(alpha = 0.45f))
                    .semantics { contentDescription = "Voltar para o chat" }
                    .pointerInput(Unit) { detectTapGestures { ChatsDrawer.open = false } },
            )
        }
        if (side) {
            ChatsPanel(
                vm, onAction, { 1f }, seen,
                Modifier.align(Alignment.CenterStart).fillMaxHeight().width(listW).zIndex(1f).clipToBounds(),
                side = true, rail = rail, onRail = { SideLook.setRail(ctx, !rail) },
            )
            Box(Modifier.align(Alignment.CenterStart).offset(x = listW - 1.dp).width(1.dp).fillMaxHeight().zIndex(1f).background(SideEdge))
            if (!rooms.locked) SideGrip(rail, { if (it != rail) SideLook.setRail(ctx, it) }, Modifier.align(Alignment.CenterStart).offset(x = listW - 13.dp).zIndex(2f))
            // 2.8.0: as cores da barra de chats, abertas pela paleta no alto dela
            BarPop(Modifier.align(Alignment.TopStart).helioTopPadding().padding(top = 4.dp).offset(x = listW + 8.dp).width(if (rail) 380.dp else 256.dp).zIndex(3f)) { vm.openSettings() }
            return@BoxWithConstraints
        }
        // ---------- a lista ----------
        val sheetH = with(density) { h.toDp() } - topGap
        val dragList = rememberDraggableState { dy ->
            scope.launch { sheet.snapTo((sheet.value - dy / with(density) { sheetH.toPx() }).coerceIn(0f, 1.02f)) }
        }
        if (warm || shown) ChatsPanel(
            vm, onAction, { sheet.value.coerceIn(0f, 1f) }, shown,
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetH)
                .zIndex(1f)
                .graphicsLayer {
                    val s = sheet.value
                    // fechada, fica montada fora da tela (o primeiro toque abre sem engasgo)
                    translationY = if (s <= 0.001f) size.height * 1.5f else (1f - s) * size.height
                    alpha = if (from != null) 1f - 0.55f * morph.coerceIn(0f, 1f) else 1f
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    clip = true
                }
                .then(if (shown) Modifier else Modifier.clearAndSetSemantics { }),
            sheet = true,
            onPick = ::pick,
            handle = Modifier.draggable(
                dragList, Orientation.Vertical,
                onDragStopped = { v ->
                    val sv = v / with(density) { sheetH.toPx() }
                    if (Look2Logic.letGo(sheet.value, sv)) {
                        ChatsDrawer.open = false
                        sheet.animateTo(0f, spring(1f, AnimSpeed.popStiff(320f)), initialVelocity = -sv)
                    } else sheet.animateTo(1f, spring(0.90f, AnimSpeed.popStiff(260f)), initialVelocity = -sv)
                },
            ),
        )
        // ---------- puxar um painel para baixo volta para a lista ----------
        if (ChatsDrawer.panel && !open) {
            val span = h * 0.72f
            val dragPanel = rememberDraggableState { dy -> if (from != null) morph = (morph - dy / span).coerceIn(0f, 1f) }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = helioTopInset())
                    .zIndex(3f)
                    .size(width = 132.dp, height = 30.dp)
                    .semantics { contentDescription = "Puxe para baixo para voltar à lista de chats" }
                    .draggable(
                        dragPanel, Orientation.Vertical,
                        onDragStarted = {
                            job[0]?.cancel()
                            sheet.snapTo(1f)
                            morph = 1f
                            from = lastRow ?: Rect(with(density) { 8.dp.toPx() }, h * 0.5f, w - with(density) { 8.dp.toPx() }, h * 0.5f + with(density) { 60.dp.toPx() })
                        },
                        onDragStopped = { v ->
                            val mv = v / span
                            if (Look2Logic.letGo(morph, mv)) {
                                animate(morph, 0f, initialVelocity = -mv, animationSpec = spring(1f, AnimSpeed.popStiff(300f), 0.002f)) { x, _ -> morph = x }
                                ChatsDrawer.open = true
                                from = null
                                morph = 1f
                            } else {
                                animate(morph, 1f, initialVelocity = -mv, animationSpec = spring(0.92f, AnimSpeed.popStiff(230f), 0.0005f)) { x, _ -> morph = x }
                                sheet.snapTo(0f)
                                from = null
                                morph = 1f
                            }
                        },
                    ),
                contentAlignment = Alignment.TopCenter,
            ) { Box(Modifier.offset(y = 4.dp).width(38.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF9AA3AE).copy(alpha = 0.55f))) }
        }
        // ---------- a esfera no caminho entre o alto do chat e a faixa do painel ----------
        if (OrbTrack.flying) Box(
            Modifier
                .zIndex(4f)
                .graphicsLayer {
                    val a = start
                    val b = OrbTrack.strip
                    if (!a.isSpecified || !b.isSpecified) { alpha = 0f; return@graphicsLayer }
                    val k = flight.value
                    translationX = a.x + (b.x - a.x) * k - size.width / 2f
                    translationY = a.y + (b.y - a.y) * k - size.height / 2f
                    val s = Look2Logic.grow(1f, 26f / 60f, k)
                    scaleX = s
                    scaleY = s
                },
        ) { Orb(diameter = 60.dp) }
    }
}
