package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.coffeelabs.monitor.RoomsUi
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthPanel
import com.coffeelabs.monitor.ui.kit.depthRow
import com.coffeelabs.monitor.ui.kit.depthWell
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

private val sheetShape = RoundedCornerShape(26.dp)
private val rowShape = RoundedCornerShape(18.dp)

/**
 * Entrada com profundidade (1.41.0): a peça vem "de trás" (menor, inclinada para trás e transparente) e assenta no lugar.
 * [index] atrasa um pouco cada linha da lista, para elas chegarem uma depois da outra. Devolve também o quanto já entrou (0..1).
 */
@Composable
private fun enter(index: Int = 0, ms: Int = 420): Float {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val k by animateFloatAsState(
        if (shown) 1f else 0f,
        tween(durationMillis = ms, delayMillis = 30 + index.coerceIn(0, 12) * 45, easing = FastOutSlowInEasing),
        label = "entra",
    )
    return k
}

private fun Modifier.depthIn(k: Float, from: Float = 0.92f, tilt: Float = 12f, drop: Float = 22f): Modifier = graphicsLayer {
    alpha = k
    val sc = from + (1f - from) * k
    scaleX = sc; scaleY = sc
    translationY = (1f - k) * drop.dp.toPx()
    rotationX = (1f - k) * tilt
    cameraDistance = 16f * density
}

@Composable
private fun Sheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    // a folha chega do fundo; atrás dela, duas placas abrem em leque e ficam empilhadas (dão a profundidade)
    val k = enter(ms = 480)
    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).depthIn(k, from = 0.84f, tilt = 16f, drop = 36f)) {
        Box(Modifier.matchParentSize().graphicsLayer { translationY = -20.dp.toPx() * k; scaleX = 0.88f; alpha = 0.32f * k }.depthPanel(sheetShape))
        Box(Modifier.matchParentSize().graphicsLayer { translationY = -10.dp.toPx() * k; scaleX = 0.94f; alpha = 0.58f * k }.depthPanel(sheetShape))
        Column(
            Modifier
                .fillMaxWidth()
                .depthPanel(sheetShape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = T.title, color = Depth.text, modifier = Modifier.weight(1f))
                RoundIcon(Ic.close, "Fechar", onClick = onClose)
            }
            content()
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, tint: Color = Depth.text, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .depthKey(CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SheetButton(text: String, modifier: Modifier = Modifier, strong: Boolean = false, color: Color? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        style = T.bodyStrong,
        color = color ?: if (strong) Depth.strongText else Depth.text,
        textAlign = TextAlign.Center,
        modifier = modifier
            .heightIn(min = 44.dp)
            .depthKey(shape, strong)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    )
}

/**
 * Lembranças do chat aberto (1.0.0), no mesmo visual da lista de chats: as últimas conversas (cada vez que você
 * sai do chat, a conversa vem para cá e o chat recomeça limpo) e o que você mandou lembrar, com um X para cada.
 */
@Composable
fun RoomMemoryDialog(
    ui: RoomsUi,
    onClose: () -> Unit,
    onForget: (Int) -> Unit,
    onForgetAll: () -> Unit,
    onOpenPast: (Int) -> Unit = {},
    onDropPast: (Int) -> Unit = {},
) {
    val fmt = androidx.compose.runtime.remember { java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR")) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Sheet("O que eu lembro · ${ui.name}", onClose) {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ÚLTIMAS CONVERSAS", style = T.label, color = Depth.muted)
                if (ui.past.isEmpty()) Text("Nenhuma ainda. Quando você sair deste chat, a conversa vem para cá.", style = T.small, color = Depth.muted)
                ui.past.forEachIndexed { i, t ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).depthRow(rowShape).padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${if (t.time > 0) fmt.format(java.util.Date(t.time)) else "antes"} · ${t.lines.size} falas", style = T.small, color = Depth.muted)
                            Text(t.title.ifBlank { "(sem texto)" }, style = T.body, color = Depth.text, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        RoundIcon(Ic.chevron, "Abrir a conversa ${i + 1}") { onOpenPast(i) }
                        RoundIcon(Ic.trash, "Apagar a conversa ${i + 1}") { onDropPast(i) }
                    }
                }
                Text("Ao sair do chat, a conversa vem para cá e o chat recomeça limpo. Fica trancada junto com a trava.", style = T.small, color = Depth.muted)
                Spacer(Modifier.size(4.dp))
                Text("O QUE VOCÊ MANDOU LEMBRAR", style = T.label, color = Depth.muted)
                if (ui.facts.isEmpty()) {
                    Text("Ainda não guardei nada neste chat. Diga \"lembre que …\" e eu anoto aqui.", style = T.small, color = Depth.muted)
                } else {
                    ui.facts.forEachIndexed { i, f ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).depthRow(rowShape).padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${i + 1}. $f", style = T.body, color = Depth.text, modifier = Modifier.weight(1f))
                            RoundIcon(Ic.trash, "Esquecer: $f") { onForget(i) }
                        }
                    }
                    SheetButton("Esquecer tudo deste chat", Modifier.fillMaxWidth(), color = Depth.danger, onClick = onForgetAll)
                }
            }
            Text("Só guardo o que você manda lembrar. Até 50 lembranças por chat.", style = T.small, color = Depth.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}
