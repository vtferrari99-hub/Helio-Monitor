package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.MonitorViewModel
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.boundsInRoot
import kotlin.math.roundToInt
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import com.coffeelabs.monitor.assistant.Persona
import com.coffeelabs.monitor.ui.kit.Bullet
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Helio
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.InterFamily

private val Glass = Color(0xDB0C101C)
private val Edge = Color(0xFF343D54)
private val Ink = Color(0xFFFFFFFF)
private val Soft = Color(0xFFC3CBE0)

private fun toneColor(t: NowLogic.Tone): Color = when (t) {
    NowLogic.Tone.GOOD -> Color(0xFF7CE0A3)
    NowLogic.Tone.WARN -> Color(0xFFFFC65C)
    NowLogic.Tone.BAD -> Color(0xFFFF8F86)
    NowLogic.Tone.PLAIN -> Color(0xFF8FC3FF)
}

private fun goIcon(g: NowLogic.Go): ImageVector = when (g) {
    NowLogic.Go.FIREWALL -> Ic.shield
    NowLogic.Go.ALERTAS -> Ic.bell
    NowLogic.Go.BATERIA -> Ic.battery
    NowLogic.Go.REDE -> Ic.signal
}

/** Os pedidos rápidos do quadro: todos existem no Manual. */
internal val NOW_ASKS = listOf("resumo de hoje", "o que aconteceu ontem", "quem está no meu Wi-Fi?", "você é seguro?")

/** Tocar num cartão abre o chat dele; a bateria responde na própria conversa. */
private fun go(vm: MonitorViewModel, g: NowLogic.Go) {
    when (g) {
        NowLogic.Go.FIREWALL -> vm.openRoom(com.coffeelabs.monitor.brain.ChatBook.FIREWALL)
        NowLogic.Go.ALERTAS -> vm.openRoom(com.coffeelabs.monitor.brain.ChatBook.ALERTAS)
        NowLogic.Go.REDE -> vm.openRoom("casa")
        NowLogic.Go.BATERIA -> vm.ask("como está a bateria?")
    }
}

/**
 * O quadro "Agora" (2.6.0; em fila na direita desde a 2.8.0): na tela grande, o chat inicial mostra quatro cartões
 * (firewall, alertas, bateria e rede), um embaixo do outro, na direita da conversa. [slim] = só o ícone e o valor
 * (teclado aberto, ou a lista de chats aberta durante a conversa). Só situação: nada de saldo, código, nome de app ou de rede.
 */
@Composable
internal fun NowColumn(vm: MonitorViewModel, slim: Boolean, width: Dp, modifier: Modifier = Modifier) {
    val now by NowBus.now.collectAsState()
    val tiles = NowLogic.tiles(now, System.currentTimeMillis())
    val w by animateDpAsState(width, tween(260), label = "cartoesAgora")
    // 8 dp de folga de cada lado (e embaixo) para a sombra dos cartões não ser cortada pela rolagem
    // 2.9.1: quando um pop-up abre acima do Hélio, a conversa sobe e a área dela encolhe. A fila de cartões não encolhe
    // junto: ela continua com a altura de antes (o pop-up fica à esquerda dela, nunca por cima).
    val keepTall = Modifier.layout { measurable, constraints ->
        val extra = if (constraints.hasBoundedHeight) TalkLow.liftShown.roundToInt().coerceAtLeast(0) else 0
        val placed = measurable.measure(if (extra > 0) constraints.copy(maxHeight = constraints.maxHeight + extra) else constraints)
        layout(placed.width, minOf(placed.height, constraints.maxHeight)) { placed.place(0, 0) }
    }
    Column(modifier.offset(x = 8.dp).width(w + 16.dp).then(keepTall).verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Agora", style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color(0xFFE3E8F4), shadow = Shadow(Color.Black, blurRadius = 8f)),
            modifier = Modifier.padding(start = 2.dp).semantics { heading() },
        )
        StatusTile(slim)
        tiles.forEach { t -> if (slim) SlimTile(t) { go(vm, t.go) } else TileCard(t, Modifier.fillMaxWidth()) { go(vm, t.go) } }
    }
}

/** Os pedidos prontos, numa linha que rola de lado, ao lado do Hélio (2.9.0; antes, numa linha só deles). Somem quando a conversa começa. */
@Composable
internal fun NowAsks(modifier: Modifier, onAsk: (String) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()).padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NOW_ASKS.forEach { q ->
            Text(
                q, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp, color = Ink), maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Glass).border(1.dp, Edge, RoundedCornerShape(50))
                    .clickable(role = Role.Button) { onAsk(q) }.padding(horizontal = 15.dp, vertical = 13.dp),
            )
        }
    }
}

/** O cartão estreito: ícone e valor curto. */
@Composable
private fun SlimTile(t: NowLogic.Tile, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).raisedCard(shape, 18.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${t.name}: ${t.value}" }.padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Icon(goIcon(t.go), null, tint = toneColor(t.tone), modifier = Modifier.size(18.dp))
        Text(
            t.short, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 15.sp, color = Ink, textAlign = TextAlign.Center),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TileCard(t: NowLogic.Tile, modifier: Modifier, onClick: () -> Unit) {
    // 2.9.0: quase quadrado e compacto, com relevo. Uma linha para cada coisa; o que não couber termina em "…".
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.heightIn(min = TalkLayout.CARD_H.dp).raisedCard(shape, 18.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${t.name}: ${t.value}. ${t.note}" }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(goIcon(t.go), null, tint = toneColor(t.tone), modifier = Modifier.size(15.dp))
            Text(t.name, style = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 16.sp, color = Soft), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(2.dp))
        Text(NowLogic.compact(t.value), style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, color = Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(NowLogic.compact(t.note), style = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 16.sp, color = Soft), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * O card do Hélio (2.9.0), primeiro da fila: o estado dele (antes numa pílula ao lado dele) e os avisos. Acende em
 * âmbar com aviso novo (vermelho, se for de risco) e mostra quantos são. Tocar abre o pop-up de avisos encostado
 * nele; tocar de novo fecha. Só situação: o texto dos avisos fica no pop-up.
 */
@Composable
private fun StatusTile(slim: Boolean) {
    val p = LocalPalette.current
    val thinking = TalkLow.thinking
    val (state, detail) = DockLogic.cardState(if (Helio.alarm) "atenção: em risco" else Persona.label(Helio.mood), thinking, TalkLow.download)
    val watching = !Helio.alarm && Helio.mood.mood == Persona.Mood.WATCH
    val dot = if (thinking) Helio.glow else if (Helio.alarm) p.bad else if (watching) Helio.glow else p.good
    val lit = TalkLow.fresh > 0 && !TalkLow.locked
    val notes = DockLogic.cardNotes(TalkLow.fresh, TalkLow.total, TalkLow.locked)
    val warm = if (TalkLow.risk) Color(0xFFFF8F86) else Color(0xFFFFC65C)
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().heightIn(min = if (slim) 52.dp else TalkLayout.CARD_H.dp)
            .onGloballyPositioned { TalkLow.cardAt = it.boundsInRoot() }
            .raisedCard(shape, 18.dp, if (lit) warm else Color(0xFF5A5468))
            .clickable(role = Role.Button, onClickLabel = if (TalkLow.notesOpen) "Fechar os avisos" else "Abrir os avisos") { TalkLow.cardTaps++ }
            .semantics(mergeDescendants = true) { contentDescription = "Hélio: " + listOf(state, detail).filter { it.isNotBlank() }.joinToString(", ") + ". Avisos: $notes." }
            .padding(horizontal = if (slim) 2.dp else 10.dp, vertical = 8.dp),
        horizontalAlignment = if (slim) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        if (slim) {
            Bullet(dot, 11.dp)
            Spacer(Modifier.height(4.dp))
            Text(
                DockLogic.cardNotesShort(TalkLow.fresh, TalkLow.total, TalkLow.locked),
                style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 15.sp, color = if (lit) warm else Ink, textAlign = TextAlign.Center),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Bullet(dot, 9.dp)
                Text("Hélio", style = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 16.sp, color = Soft), maxLines = 1)
            }
            Spacer(Modifier.height(2.dp))
            Text(state, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, color = if (Helio.alarm && !thinking) Color(0xFFFF8F86) else Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // o motivo pode ser mais comprido que o card ("ponto de atenção"): até duas linhas
            if (detail.isNotBlank()) Text(detail, style = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 15.sp, color = Soft), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Ic.bell, null, tint = if (lit) warm else Soft, modifier = Modifier.size(13.dp))
                Text(notes, style = TextStyle(fontFamily = InterFamily, fontWeight = if (lit) FontWeight.SemiBold else FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, color = if (lit) warm else Soft), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
