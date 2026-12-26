package com.coffeelabs.monitor.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.ui.ChatsDrawer
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlin.math.roundToInt

/**
 * O layout padrão dos chats (2.1.0): o mesmo cabeçalho, as mesmas abas, linhas, botão principal e tela da digital em
 * todos. É só aparência: quem confere a digital continua sendo cada tela, pelo [com.coffeelabs.monitor.guard.AppLock].
 */
object PanelLook {
    /** O painel aberto agora (null = conversa ou chat inicial). */
    var id by mutableStateOf<String?>(null)
        internal set

    /** Vestindo o layout padrão? */
    val on: Boolean get() = Look2.on && id != null
    /** A cor do chat aberto. */
    val accent: Color get() = Hero.of(id.orEmpty()).second

    /** Quanto do alto já fechou (px) e quanto pode fechar. */
    internal var px by mutableFloatStateOf(0f)
    internal var max by mutableFloatStateOf(0f)
    internal val part: Float get() = PanelLogic.part(px, max)
}

private val DarkInk = Color(0xFF06080E)

/** A lista do painel puxa o cabeçalho: subindo, o alto com a cena fecha primeiro; descendo até o começo, ele volta. */
object PanelScroll {
    @Composable
    internal fun Modifier.fold(): Modifier = panelFold()
}

@Composable
private fun Modifier.panelFold(): Modifier {
    if (!Look2.on) return this
    val link = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || PanelLook.max <= 0f) return Offset.Zero
                val was = PanelLook.px
                PanelLook.px = PanelLogic.fold(was, available.y, PanelLook.max)
                return Offset(0f, was - PanelLook.px)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || PanelLook.max <= 0f) return Offset.Zero
                val was = PanelLook.px
                PanelLook.px = PanelLogic.fold(was, available.y, PanelLook.max)
                return Offset(0f, was - PanelLook.px)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val to = PanelLogic.rest(PanelLook.part) ?: return Velocity.Zero
                animate(PanelLook.px, to * PanelLook.max, animationSpec = spring(0.92f, 260f)) { v, _ -> PanelLook.px = v.coerceIn(0f, PanelLook.max) }
                return Velocity.Zero
            }
        }
    }
    return this.nestedScroll(link)
}

/**
 * O cabeçalho de todos os chats: voltar (a lista de chats), o ícone na cor do chat, nome e estado; embaixo, sobre a
 * cena, o texto grande [big] e a linha [sub]. [trailing] = o botão da direita (olho, trancar). Com o Visual 2.0
 * desligado, fica só o título de antes, com o estado embaixo.
 */
@Composable
internal fun PanelHead(
    id: String,
    name: String,
    status: String,
    big: String = "",
    sub: String = "",
    statusColor: Color? = null,
    small: Boolean = false,
    /** O estado do visual antigo, quando é diferente do novo. */
    oldStatus: String = status,
    onBack: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val p = LocalPalette.current
    // na própria composição, antes dos cartões: eles já nascem no estilo do painel (sem um quadro no estilo antigo)
    if (PanelLook.id != id) { PanelLook.id = id; PanelLook.px = 0f }
    DisposableEffect(id) {
        onDispose { if (PanelLook.id == id) PanelLook.id = null }
    }
    if (!Look2.on) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onBack != null) IconBubble(Ic.back, "Voltar", onClick = onBack)
            Column(Modifier.weight(1f)) {
                Text(name, style = T.title, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(oldStatus, style = T.small, color = statusColor ?: p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing()
        }
        return
    }
    val accent = Hero.of(id).second
    // 2.6.0: com a lista fixa ao lado, voltar leva ao Hélio (a lista já está à vista)
    val side = com.coffeelabs.monitor.ui.LocalSide.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .pressable(label = if (onBack != null) "Voltar" else if (side) "Voltar para o Hélio" else "Voltar para a lista de chats", onClick = onBack ?: { if (side) ChatsDrawer.home = true else ChatsDrawer.open = true }),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.back, contentDescription = "Voltar", tint = p.text, modifier = Modifier.size(21.dp)) }
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(accent), contentAlignment = Alignment.Center) {
                Icon(panelIcon(id), contentDescription = null, tint = DarkInk, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(name, style = T.title, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Text(status, style = T.small, color = statusColor ?: p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing()
        }
        if (big.isNotEmpty()) Box(
            Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
                val full = (if (small) PanelLogic.HERO_SMALL else PanelLogic.HERO).dp.roundToPx()
                if (PanelLook.max != full.toFloat()) PanelLook.max = full.toFloat()
                val child = m.measure(c.copy(minHeight = full, maxHeight = full))
                val h = (full - PanelLook.px).roundToInt().coerceIn(0, full)
                layout(child.width, h) { child.place(0, h - full) }
            },
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(Modifier.padding(start = 6.dp, bottom = 6.dp).graphicsLayer { alpha = PanelLogic.ink(PanelLook.part) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(big, style = T.display.copy(fontSize = if (small) 24.sp else 29.sp, lineHeight = if (small) 28.sp else 34.sp), color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub.isNotEmpty()) Text(sub, style = T.body, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else LaunchedEffect(Unit) { PanelLook.max = 0f }
    }
}

/** O ícone do chat ou da aba (o mesmo da lista). */
internal fun panelIcon(id: String): ImageVector = when (id) {
    "casa" -> Ic.home
    "seguranca" -> Ic.shieldAlert
    "pesquisas" -> Ic.search
    "sites" -> Ic.globe
    "vault" -> Ic.folder
    else -> com.coffeelabs.monitor.ui.iconOf(
        com.coffeelabs.monitor.ui.ChatsLogic.art(com.coffeelabs.monitor.ui.ChatsLogic.Item(if (id in setOf("github", "notifs", "apis", "bg")) id else "chat:$id", id)).icon,
    )
}

/**
 * A tela da digital, igual em todos os cofres: o anel, "Toque para usar a digital", quando ele tranca sozinho e, se
 * não abriu, o motivo. Só desenha e chama [onUnlock]; a conferência é a de sempre, de cada tela.
 */
@Composable
internal fun PanelLock(note: String, failed: String?, action: String = "Toque para usar a digital", onUnlock: () -> Unit) {
    val p = LocalPalette.current
    val accent = PanelLook.accent
    val ring = remember { Animatable(0f) }
    LaunchedEffect(Unit) { ring.animateTo(1f, tween(900)) }
    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier.size(108.dp).pressable(label = action, onClick = onUnlock).clip(CircleShape).background(p.text.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(108.dp)) {
                val w = 3.dp.toPx()
                drawCircle(accent.copy(alpha = 0.18f), radius = size.minDimension / 2f - w, style = Stroke(w))
                drawArc(accent, -90f, 360f * ring.value, false, Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w), style = Stroke(w, cap = StrokeCap.Round))
            }
            Icon(Ic.finger, contentDescription = null, tint = accent, modifier = Modifier.size(50.dp))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(action, style = T.bodyStrong.copy(fontSize = 16.sp), color = p.text, textAlign = TextAlign.Center)
            Text(note, style = T.small.copy(fontSize = 13.sp, lineHeight = 19.sp), color = p.muted, textAlign = TextAlign.Center)
            if (!failed.isNullOrBlank()) Text(failed, style = T.small.copy(fontSize = 13.sp, lineHeight = 19.sp), color = p.badText, textAlign = TextAlign.Center)
        }
    }
}

/** As abas de um painel: uma pílula na cor do chat desliza até a escolhida. */
@Composable
internal fun PanelTabs(names: List<String>, current: Int, onPick: (Int) -> Unit) {
    val p = LocalPalette.current
    val accent = PanelLook.accent
    val at by animateFloatAsState(current.coerceIn(0, maxOf(0, names.lastIndex)).toFloat(), spring(0.82f, 420f), label = "aba")
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(Corner.Pill).background(p.text.copy(alpha = 0.06f)).padding(4.dp)
            .drawBehind {
                val w = size.width / names.size.coerceAtLeast(1)
                drawRoundRect(accent, Offset(PanelLogic.tabX(at, names.size, size.width), 0f), Size(w, size.height), CornerRadius(size.height / 2f))
            },
    ) {
        names.forEachIndexed { i, n ->
            val on = i == current
            val ink by animateColorAsState(if (on) DarkInk else p.text, tween(180), label = "tinta")
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(Corner.Pill)
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onPick(i) }
                    .semantics { role = Role.Tab; selected = on },
                contentAlignment = Alignment.Center,
            ) { Text(n, style = T.tiny.copy(fontSize = if (names.size > 4) 12.sp else 13.sp, lineHeight = 17.sp), color = ink, maxLines = 1, softWrap = false) }
        }
    }
}

/** O botão principal do painel, na cor do chat. */
@Composable
internal fun PanelCta(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val accent = PanelLook.accent
    Box(
        modifier.heightIn(min = 50.dp).pressable(enabled = enabled, label = text, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(Corner.Pill).background(accent).padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = T.bodyStrong, color = DarkInk, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Uma linha: título, explicação e, à direita, o que ela tem ([end]); com [onClick], leva a outro lugar. */
@Composable
internal fun PanelRow(
    title: String,
    sub: String = "",
    last: Boolean = false,
    dot: Color? = null,
    onClick: (() -> Unit)? = null,
    end: @Composable RowScope.() -> Unit = { if (onClick != null) PanelGo() },
) {
    val p = LocalPalette.current
    val line = p.text.copy(alpha = 0.08f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp)
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = title, onClick = onClick) else Modifier)
            .drawBehind { if (!last) drawLine(line, Offset(8.dp.toPx(), size.height), Offset(size.width - 8.dp.toPx(), size.height), 1.dp.toPx()) }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = T.bodyStrong, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, style = T.small.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

/** A setinha das linhas que levam a outro lugar. */
@Composable
internal fun PanelGo() {
    Icon(Ic.chevron, contentDescription = null, tint = LocalPalette.current.muted, modifier = Modifier.size(17.dp))
}

/** Um valor ou situação à direita da linha. */
@Composable
internal fun PanelValue(text: String, color: Color? = null) {
    Text(text, style = T.small.copy(fontSize = 13.sp), color = color ?: LocalPalette.current.muted, maxLines = 1)
}

/** O olho dos valores: escondidos de fábrica, e escondidos de novo a cada tranca. */
@Composable
internal fun PanelEye(hidden: Boolean, onToggle: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(44.dp).clip(CircleShape).pressable(label = if (hidden) "Mostrar valores" else "Esconder valores", onClick = onToggle)
            .semantics { contentDescription = if (hidden) "Mostrar valores" else "Esconder valores" },
        contentAlignment = Alignment.Center,
    ) { Icon(if (hidden) Ic.eyeOff else Ic.eye, contentDescription = null, tint = if (hidden) p.text else PanelLook.accent, modifier = Modifier.size(21.dp)) }
}

/** Fundo dos cartões dentro de um painel: chapado e opaco (a coluna de comandos passa por cima da lista). */
internal fun panelCard(p: com.coffeelabs.monitor.ui.theme.Palette): Color =
    lerp(Color.White, lerp(Color(0xFF161A24), Color(0xFF221820), p.dusk), p.darkness)
