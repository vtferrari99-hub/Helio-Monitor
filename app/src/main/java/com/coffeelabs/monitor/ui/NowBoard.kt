package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
 * O quadro "Agora" (2.6.0): na tela grande, enquanto o chat inicial está só com a saudação, o vazio vira quatro cartões
 * (firewall, alertas, bateria e rede) e alguns pedidos. Só situação: nada de saldo, código, nome de app ou de rede.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NowBoard(vm: MonitorViewModel, modifier: Modifier = Modifier) {
    val now by NowBus.now.collectAsState()
    val tiles = NowLogic.tiles(now, System.currentTimeMillis())
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cols = if (maxWidth >= 500.dp) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Agora", style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color(0xFFE3E8F4), shadow = Shadow(Color.Black, blurRadius = 8f)),
                modifier = Modifier.padding(start = 2.dp, top = 8.dp).semantics { heading() },
            )
            tiles.chunked(cols).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { line.forEach { t -> TileCard(t, Modifier.weight(1f)) { go(vm, t.go) } } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NOW_ASKS.forEach { q ->
                    Text(
                        q, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp, color = Ink),
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Glass).border(1.dp, Edge, RoundedCornerShape(50))
                            .clickable(role = Role.Button) { vm.ask(q) }.padding(horizontal = 15.dp, vertical = 13.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TileCard(t: NowLogic.Tile, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.clip(shape).background(Glass).border(1.dp, Edge, shape).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${t.name}: ${t.value}. ${t.note}" }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(goIcon(t.go), null, tint = toneColor(t.tone), modifier = Modifier.size(18.dp))
            Text(t.name, style = TextStyle(fontFamily = InterFamily, fontSize = 14.sp, lineHeight = 20.sp, color = Soft), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(8.dp))
        Text(t.value, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, color = Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(t.note, style = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, lineHeight = 18.sp, color = Soft), minLines = 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Durante a conversa, o quadro vira esta faixa fina embaixo do Hélio. */
@Composable
internal fun NowStrip(vm: MonitorViewModel) {
    val now by NowBus.now.collectAsState()
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NowLogic.tiles(now, 0L).forEach { t ->
            val shape = RoundedCornerShape(50)
            Row(
                Modifier.weight(1f).height(44.dp).clip(shape).background(Glass).border(1.dp, Edge, shape).clickable(role = Role.Button) { go(vm, t.go) }
                    .semantics(mergeDescendants = true) { contentDescription = "${t.name}: ${t.value}" }.padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                Icon(goIcon(t.go), null, tint = toneColor(t.tone), modifier = Modifier.size(16.dp))
                Text(
                    t.short, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp, color = Ink, textAlign = TextAlign.Center),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
