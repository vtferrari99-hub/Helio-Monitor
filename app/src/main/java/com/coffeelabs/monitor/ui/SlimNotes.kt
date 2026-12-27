package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.brain.NoticeBook
import com.coffeelabs.monitor.brain.HelioNotice
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthPanel
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val slimShape = RoundedCornerShape(22.dp)
private val slimLowShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 6.dp)
private val slimCardShape = RoundedCornerShape(topStart = 22.dp, topEnd = 6.dp, bottomEnd = 22.dp, bottomStart = 22.dp)
private val slimPill = RoundedCornerShape(22.dp)

/**
 * As notificações do Hélio no meio da conversa, em tamanho pequeno (2.8.0): uma linha por aviso (o título em negrito, o
 * começo do texto e a hora). Tocar na linha abre o aviso inteiro, com "Pôr no chat" e "Apagar". Com um aviso aberto e
 * mais de um na lista, aparece "Apagar todas", que pede um segundo toque. Fechar não apaga nada.
 *
 * [helioSlot]: o Hélio voou para o canto de cima do cartão (celular fechado), então o título guarda o lugar dele.
 * [onSound]: com o Hélio embaixo, o toque nele abre este cartão; o botão de música leva ao pop-up do som.
 * [maxHeightDp]: altura da lista fechada (três linhas e o começo da quarta, para mostrar que rola); com um aviso aberto ela ganha espaço.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SlimNotesCard(
    deck: List<HelioNotice>, fresh: Set<Long>, maxHeightDp: Int, helioSlot: Boolean,
    onChat: (Long) -> Unit, onDrop: (Long) -> Unit, onClear: () -> Unit, onSound: (() -> Unit)?, onClose: () -> Unit,
    /** 2.9.0: aberto pelo card do Hélio, na direita: a ponta fica no canto de cima, à direita, apontando para o card. */
    atCard: Boolean = false,
    /** As memórias estão trancadas: nada de avisos até a digital. */
    locked: Boolean = false,
) {
    val p = LocalPalette.current
    val zone = remember { java.time.ZoneId.systemDefault() }
    val newOnes = deck.count { it.id in fresh }
    val tones = (deck.filter { it.id in fresh }.ifEmpty { deck }).map { it.tone }
    val edge = when {
        2 in tones -> Depth.danger
        1 in tones -> p.warn
        else -> Depth.panelEdge
    }
    val shape = if (helioSlot) slimShape else if (atCard) slimCardShape else slimLowShape
    var picked by remember { mutableStateOf<Long?>(null) }
    // o aviso aberto (se ele foi apagado, nenhum)
    val opened = picked?.takeIf { id -> deck.any { it.id == id } }
    var armed by remember { mutableStateOf(false) }
    // o segundo toque de "Apagar todas" vale por 4 segundos
    LaunchedEffect(armed) { if (armed) { delay(4000); armed = false } }
    Column(
        Modifier
            .fillMaxWidth()
            .raisedPop(shape, 22.dp, edge)
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = if (helioSlot) 16.dp else 14.dp, end = if (helioSlot) 12.dp else 6.dp, top = if (helioSlot) 16.dp else 2.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // o lugar do Hélio (ele chega aqui voando), só com o celular fechado
            if (helioSlot) Spacer(Modifier.size(width = 72.dp, height = 56.dp))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = T.bodyStrong.fontWeight, color = Depth.text)) { append("Hélio avisa") }
                    append(" · " + DockLogic.slimHead(newOnes, deck.size))
                },
                style = T.small, color = Depth.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (onSound != null) SlimKey(Ic.music, "Abrir o som", onSound)
            SlimKey(Ic.close, "Fechar as notificações", onClose)
        }
        // aberto pelo card sem nada para mostrar: ele diz por quê
        if (locked || deck.isEmpty()) Text(
            if (locked) "Trancados pela trava. Destranque as memórias com a digital para ver." else "Sem avisos agora. O que o Hélio achar aparece aqui.",
            style = T.small, color = Depth.muted, modifier = Modifier.padding(end = 10.dp, top = 2.dp, bottom = 10.dp),
        )
        Column(Modifier.fillMaxWidth().heightIn(max = (if (opened != null) maxHeightDp + DockLogic.OPEN_ROOM else maxHeightDp).dp).verticalScroll(rememberScrollState())) {
            deck.forEach { n ->
                key(n.id) {
                    val dot = when (n.tone) {
                        2 -> Depth.danger
                        1 -> p.warn
                        else -> p.good
                    }
                    val isNew = n.id in fresh
                    val open = opened == n.id
                    val body = DockLogic.oneLine(n.text)
                    Box(Modifier.fillMaxWidth().padding(end = 8.dp).height(1.dp).background(Depth.rowEdge.copy(alpha = 0.6f)))
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClickLabel = if (open) "Fechar este aviso" else "Abrir este aviso") { picked = if (open) null else n.id; armed = false }
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(if (isNew) 10.dp else 8.dp).clip(CircleShape).background(if (isNew) dot else dot.copy(alpha = 0.55f)))
                        Text(
                            buildAnnotatedString {
                                if (n.title.isNotBlank()) withStyle(SpanStyle(fontWeight = T.bodyStrong.fontWeight, color = Depth.text)) { append(DockLogic.oneLine(n.title)) }
                                if (n.title.isNotBlank() && body.isNotEmpty()) append(" · ")
                                append(body)
                            },
                            style = T.small, color = if (n.title.isBlank()) Depth.text else Depth.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Text(
                            NoticeBook.whenLabel(n.time, System.currentTimeMillis(), zone) + if (isNew) " · nova" else "",
                            style = T.tiny, color = if (isNew) dot else Depth.muted, maxLines = 1,
                        )
                    }
                    // a lista rola o que faltar para o aviso aberto aparecer inteiro
                    val show = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                    if (open) LaunchedEffect(Unit) { delay(80); runCatching { show.bringIntoView() } }
                    if (open) Column(Modifier.bringIntoViewRequester(show).padding(start = 19.dp, end = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (n.text.isNotBlank()) Text(n.text, style = T.body, color = Depth.text, maxLines = 7, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SlimPill("Pôr no chat", "Pôr este aviso na conversa", strong = true) { onChat(n.id) }
                            SlimPill("Apagar", "Apagar esta notificação", strong = false) { onDrop(n.id) }
                        }
                    }
                }
            }
            if (opened != null && DockLogic.clearVisible(deck.size)) Box(
                Modifier
                    .padding(end = 8.dp, bottom = 4.dp)
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(slimPill)
                    .then(if (armed) Modifier.background(Depth.danger.copy(alpha = 0.18f)) else Modifier)
                    .border(1.dp, Depth.danger.copy(alpha = if (armed) 1f else 0.6f), slimPill)
                    .clickable(onClickLabel = DockLogic.clearLabel(armed, deck.size), role = Role.Button) {
                        if (armed) { armed = false; onClear() } else armed = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(DockLogic.clearLabel(armed, deck.size), style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = Depth.danger, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SlimKey(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Depth.text, modifier = Modifier.size(18.dp)) }
}

@Composable
private fun SlimPill(text: String, label: String, strong: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .then(if (strong) Modifier.depthKey(slimPill) else Modifier.clip(slimPill).border(1.dp, Depth.rowEdge, slimPill))
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = Depth.text, maxLines = 1) }
}

/**
 * Onde o cartão de avisos fica com o Hélio embaixo: encostado em cima dele, à esquerda, abrindo a partir dele. [home] é
 * o centro do Hélio na tela, [layerAt] o canto da camada, [sideGap] o espaço à direita (o da fila de cartões "Agora").
 * A altura do cartão vai para [TalkLow.lift], para a conversa subir e nenhuma fala ficar atrás dele.
 */
@Composable
internal fun LowNotes(home: () -> Offset, homeScale: () -> Float, layerAt: () -> Offset, sideGap: Dp, reveal: () -> Float, maxWidth: Dp = 380.dp, content: @Composable () -> Unit) {
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.toPx() }
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            val h = home()
            val half = TalkLayout.helioBoxHeight(homeScale()).dp.toPx() / 2f
            val limit = if (h.isSpecified) (h.y - layerAt().y - half).roundToInt().coerceIn(0, constraints.maxHeight) else constraints.maxHeight
            val placed = measurable.measure(Constraints(0, constraints.maxWidth, 0, limit))
            layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, limit - placed.height) }
        },
    ) {
        // a camada que aparece e some é maior que o pop-up (folga em cima e dos lados): a sombra dele cabe dentro e não é cortada enquanto abre
        Box(
            Modifier
                .graphicsLayer {
                    val r = reveal().coerceIn(0f, 1f)
                    alpha = r
                    val sc = 0.9f + 0.1f * r
                    scaleX = sc
                    scaleY = sc
                    transformOrigin = TransformOrigin(0f, 1f)
                }
                .padding(start = 16.dp, top = 36.dp, end = sideGap, bottom = 6.dp)
                .widthIn(max = maxWidth)
                .onGloballyPositioned { TalkLow.lift = it.size.height.toFloat() + gap },
        ) { content() }
    }
}

/**
 * 2.9.0: onde o pop-up de avisos fica quando abre pelo card do Hélio, na fila da direita: à esquerda do card, com o
 * alto alinhado ao dele e 4 dp por cima da borda (a sombra cai nos cartões, sem tapar o que eles dizem). [card] é o lugar do card na tela.
 * Abre a partir do canto do card. Fica por cima da conversa, sem empurrar as falas.
 */
@Composable
internal fun SideNotes(card: () -> Rect, layerAt: () -> Offset, reveal: () -> Float, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            val c = card()
            val o = layerAt()
            val edge = 12.dp.roundToPx()
            val right = (if (c.width > 0f) (c.left - o.x + 4.dp.toPx()).roundToInt() else constraints.maxWidth - edge).coerceIn(0, constraints.maxWidth)
            val top = (if (c.width > 0f) (c.top - o.y).roundToInt() else edge).coerceIn(0, constraints.maxHeight)
            // 36 dp à esquerda e 48 embaixo são a folga da sombra (ver a camada, logo abaixo)
            val wide = (minOf(360.dp.roundToPx(), right - edge) + 36.dp.roundToPx()).coerceIn(0, right)
            val placed = measurable.measure(Constraints(0, wide, 0, (constraints.maxHeight - top - edge + 48.dp.roundToPx()).coerceIn(0, constraints.maxHeight - top)))
            layout(constraints.maxWidth, constraints.maxHeight) { placed.place(right - placed.width, top) }
        },
    ) {
        // a camada é maior que o pop-up à esquerda e embaixo, para a sombra dele caber enquanto abre
        Box(
            Modifier.graphicsLayer {
                val r = reveal().coerceIn(0f, 1f)
                alpha = r
                val sc = 0.9f + 0.1f * r
                scaleX = sc
                scaleY = sc
                transformOrigin = TransformOrigin(1f, 0f)
            }.padding(start = 36.dp, bottom = 48.dp),
        ) { content() }
    }
}
