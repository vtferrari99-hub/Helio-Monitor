package com.coffeelabs.monitor.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.ui.DayNotesLogic.Note
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val NoteAccent = Color(0xFF4E86F2)
private val NoteGrey = Color(0xFFA9A4BE)
private val NoteGold = Color(0xFFF2B14A)
private val NoteDelete = Color(0xFFB23A2B)
private val NoteBg = Color(0xFF100E22)

/** A cor do pontinho de "tem nota" embaixo do dia no calendário. */
internal val NoteDotColor = NoteGold

/**
 * As notas do dia escolhido, embaixo do calendário (1.82.0): a lista (por fazer em cima, feitos no fim), o campo para
 * anotar e a linha de que tudo fica só neste celular. [onTyping] avisa quando o campo está aberto, para o calendário
 * encolher para a semana do dia e o teclado não cobrir o campo.
 */
@Composable
internal fun DayNotes(
    label: String,
    notes: List<Note>,
    text: TextStyle,
    onAdd: (String) -> Unit,
    onToggle: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onTyping: (Boolean) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val full = notes.size >= DayNotesLogic.MAX_ITEMS
    val body = text.copy(shadow = null, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    val small = text.copy(shadow = null, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal, color = NoteGrey)
    fun send() {
        if (DayNotesLogic.clean(draft).isNotEmpty() && !full) { onAdd(draft); draft = "" }
    }

    Column(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
        Box(Modifier.padding(top = 4.dp, bottom = 10.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Notas", style = text.copy(shadow = null, fontSize = 15.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.width(8.dp))
            Text(label, style = small)
            Spacer(Modifier.weight(1f))
            Text(DayNotesLogic.countText(notes), style = small)
        }
        Spacer(Modifier.height(4.dp))
        if (notes.isEmpty()) {
            Text("Nada anotado para esse dia.", style = body.copy(fontSize = 13.sp, color = NoteGrey), modifier = Modifier.padding(vertical = 6.dp))
        } else {
            // até uns 4 itens à vista; o resto rola
            Column(Modifier.heightIn(max = 168.dp).verticalScroll(rememberScrollState())) {
                DayNotesLogic.ordered(notes).forEach { n ->
                    key(n.id) { NoteRow(n, body, { onToggle(n.id) }, { onRemove(n.id) }) }
                }
            }
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(DayNotesLogic.MAX_LEN + 20) },
                singleLine = true,
                enabled = !full,
                textStyle = body.copy(color = BarInk),
                cursorBrush = SolidColor(NoteAccent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { send() }),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .onFocusChanged { onTyping(it.isFocused) }
                    .semantics { contentDescription = "Anotar para $label" },
                decorationBox = { inner ->
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) Text(if (full) "Dia cheio (${DayNotesLogic.MAX_ITEMS} itens)" else "Anotar para este dia…", style = body.copy(color = NoteGrey))
                        inner()
                    }
                },
            )
            val ready = DayNotesLogic.clean(draft).isNotEmpty() && !full
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (ready) NoteAccent else Color.White.copy(alpha = 0.08f))
                    .clickable(enabled = ready, role = Role.Button, onClickLabel = "adicionar a nota") { send() },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(14.dp)) {
                    val st = 2.dp.toPx()
                    drawLine(Color.White, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), st, StrokeCap.Round)
                    drawLine(Color.White, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), st, StrokeCap.Round)
                }
            }
        }
        Text(
            "Só neste celular, criptografado",
            style = small.copy(fontSize = 11.sp, color = NoteGrey.copy(alpha = 0.8f)),
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** Um item: tocar marca como feito; arrastar para a esquerda apaga (o leitor de tela tem a ação "Apagar"). */
@Composable
private fun NoteRow(n: Note, body: TextStyle, onToggle: () -> Unit, onRemove: () -> Unit) {
    val density = LocalDensity.current
    val limit = with(density) { 96.dp.toPx() }
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
        // fundo vermelho que aparece ao arrastar
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = (-shift.value / limit).coerceIn(0f, 1f) }
                .clip(RoundedCornerShape(12.dp))
                .background(NoteDelete),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text("Apagar", style = body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White), modifier = Modifier.padding(end = 14.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .offset { IntOffset(shift.value.roundToInt(), 0) }
                .background(NoteBg)
                .pointerInput(n.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                if (shift.value < -limit) {
                                    shift.animateTo(-size.width.toFloat(), tween(160))
                                    onRemove()
                                } else shift.animateTo(0f, tween(180))
                            }
                        },
                        onDragCancel = { scope.launch { shift.animateTo(0f, tween(180)) } },
                    ) { _, dx -> scope.launch { shift.snapTo((shift.value + dx).coerceIn(-size.width.toFloat(), 0f)) } }
                }
                .clickable(role = Role.Checkbox, onClickLabel = if (n.done) "marcar como por fazer" else "marcar como feito", onClick = onToggle)
                .semantics {
                    stateDescription = if (n.done) "feito" else "por fazer"
                    customActions = listOf(CustomAccessibilityAction("Apagar") { onRemove(); true })
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                if (n.done) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(NoteAccent), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(11.dp)) {
                            val st = 2.dp.toPx()
                            val w = size.width
                            val h = size.height
                            drawLine(Color.White, Offset(w * 0.12f, h * 0.52f), Offset(w * 0.4f, h * 0.78f), st, StrokeCap.Round)
                            drawLine(Color.White, Offset(w * 0.4f, h * 0.78f), Offset(w * 0.9f, h * 0.22f), st, StrokeCap.Round)
                        }
                    }
                } else {
                    Canvas(Modifier.size(20.dp)) { drawCircle(BarInk.copy(alpha = 0.45f), radius = size.minDimension / 2 - 0.8.dp.toPx(), style = Stroke(1.6.dp.toPx())) }
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                n.text,
                style = if (n.done) body.copy(color = BarInk.copy(alpha = 0.42f), textDecoration = TextDecoration.LineThrough) else body.copy(color = BarInk),
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            )
        }
    }
}
