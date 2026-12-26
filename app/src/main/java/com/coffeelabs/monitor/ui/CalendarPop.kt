package com.coffeelabs.monitor.ui

import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * A hora da barra (1.72.0) é um botão: abre o calendário do mês, com hoje marcado, para ir e voltar de mês e tocar num
 * dia. "Abrir no Calendário" leva ao app de agenda do celular naquele dia. O Hélio não lê a agenda: só desenha as datas.
 * 1.82.0: embaixo, as notas do dia escolhido ([DayNotes]), cifradas só neste celular; dia com nota ganha um pontinho.
 */
@Composable
internal fun ClockButton(clock: String, spoken: String, text: TextStyle, anchor: Dp) {
    var open by remember { mutableStateOf(false) }
    Box(
        Modifier
            .height(anchor)
            .widthIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = if (open) "fechar o calendário" else "abrir o calendário") { open = !open }
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(clock, style = text)
        if (open) CalendarPopup(text, anchor) { open = false }
    }
}

@Composable
private fun CalendarPopup(text: TextStyle, anchor: Dp, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val dy = with(density) { (anchor - 4.dp).roundToPx() }
    val now = remember { Calendar.getInstance() }
    val ty = now.get(Calendar.YEAR)
    val tm = now.get(Calendar.MONTH) + 1
    val td = now.get(Calendar.DAY_OF_MONTH)
    var year by remember { mutableIntStateOf(ty) }
    var month by remember { mutableIntStateOf(tm) }
    var picked by remember { mutableStateOf(Triple(ty, tm, td)) }
    val plain = text.copy(shadow = null)
    val grey = Color(0xFFA9A4BE)
    val accent = Color(0xFF4E86F2)

    // notas do calendário (1.82.0): lidas e guardadas fora da linha da tela, cifradas
    var notes by remember { mutableStateOf<Map<String, List<DayNotesLogic.Note>>>(emptyMap()) }
    var typing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { notes = withContext(Dispatchers.IO) { runCatching { DayNotesStore.load(ctx) }.getOrDefault(emptyMap()) } }
    fun change(next: Map<String, List<DayNotesLogic.Note>>) {
        if (next == notes) return
        notes = next
        scope.launch(Dispatchers.IO) { runCatching { DayNotesStore.save(ctx, next) } }
    }
    val dayKey = DayNotesLogic.key(picked.first, picked.second, picked.third)
    val dots = DayNotesLogic.dots(notes, year, month)

    fun go(delta: Int) { CalendarLogic.shift(year, month, delta).let { (y, m) -> year = y; month = m } }

    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    Popup(alignment = Alignment.TopStart, offset = IntOffset(0, dy), onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(
            visibleState = shown,
            enter = fadeIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(180))) + scaleIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(260)), initialScale = 0.85f, transformOrigin = TransformOrigin(0f, 0f)),
        ) {
            Column(
                Modifier
                    .padding(start = 8.dp)
                    .width(300.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF0100E22))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
            ) {
                // dia escolhido por extenso
                Text(
                    CalendarLogic.longDate(picked.first, picked.second, picked.third).replaceFirstChar { it.uppercase() },
                    style = plain.copy(fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
                )
                Box(Modifier.height(10.dp))
                // mês com setas
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(CalendarLogic.title(year, month), Modifier.weight(1f), style = plain.copy(fontWeight = FontWeight.Medium, color = grey))
                    Arrow(back = true, "mês anterior") { go(-1) }
                    Arrow(back = false, "próximo mês") { go(1) }
                }
                Box(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    CalendarLogic.WEEK.forEach { w ->
                        Text(w, Modifier.weight(1f), style = plain.copy(fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, color = grey, textAlign = TextAlign.Center))
                    }
                }
                Box(Modifier.height(4.dp))
                val weeks = CalendarLogic.grid(year, month).chunked(7)
                // anotando: o mês encolhe para a semana do dia, para o teclado não cobrir o campo
                val pickedWeek = if (picked.first == year && picked.second == month) weeks.indexOfFirst { picked.third in it } else -1
                (if (typing && pickedWeek >= 0) listOf(weeks[pickedWeek]) else weeks).forEach { week ->
                    Row(Modifier.fillMaxWidth()) {
                        week.forEach { d ->
                            Box(Modifier.weight(1f).aspectRatio(1.15f), contentAlignment = Alignment.Center) {
                                if (d != null) {
                                    val isToday = year == ty && month == tm && d == td
                                    val isPicked = picked == Triple(year, month, d)
                                    Box(
                                        Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(when { isPicked -> accent; isToday -> accent.copy(alpha = 0.25f); else -> Color.Transparent })
                                            .clickable(onClickLabel = "escolher o dia $d") { picked = Triple(year, month, d) }
                                            .semantics { contentDescription = CalendarLogic.longDate(year, month, d) + (if (isToday) ", hoje" else "") + (if (d in dots) ", tem notas" else "") },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (d in dots) Box(
                                            Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(4.dp).clip(CircleShape)
                                                .background(if (isPicked) Color.White else NoteDotColor),
                                        )
                                        Text(
                                            "$d",
                                            style = plain.copy(
                                                fontSize = 13.sp, lineHeight = 13.sp,
                                                fontWeight = if (isToday || isPicked) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isPicked) Color.White else BarInk,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Box(Modifier.height(6.dp))
                DayNotes(
                    label = CalendarLogic.shortDate(picked.first, picked.second, picked.third),
                    notes = notes[dayKey].orEmpty(),
                    text = plain,
                    onAdd = { t -> change(DayNotesLogic.add(notes, dayKey, t, System.currentTimeMillis())) },
                    onToggle = { id -> change(DayNotesLogic.toggle(notes, dayKey, id)) },
                    onRemove = { id -> change(DayNotesLogic.remove(notes, dayKey, id)) },
                    onTyping = { typing = it },
                )
                Box(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Hoje",
                        Modifier.clip(RoundedCornerShape(50)).clickable { year = ty; month = tm; picked = Triple(ty, tm, td) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        style = plain.copy(fontSize = 13.sp, lineHeight = 13.sp, color = accent),
                    )
                    Box(Modifier.weight(1f))
                    Text(
                        "Abrir no Calendário",
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                // abre o app de agenda do celular no dia escolhido (o Hélio não lê a agenda)
                                val c = Calendar.getInstance().apply { set(picked.first, picked.second - 1, picked.third, 9, 0, 0) }
                                val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(c.timeInMillis.toString()).build()
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                onClose()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        style = plain.copy(fontSize = 13.sp, lineHeight = 13.sp, color = accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun Arrow(back: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val w = size.width
            val h = size.height
            val st = 1.8.dp.toPx()
            val (x0, x1) = if (back) w * 0.65f to w * 0.3f else w * 0.35f to w * 0.7f
            drawLine(BarInk, Offset(x0, h * 0.15f), Offset(x1, h * 0.5f), st, StrokeCap.Round)
            drawLine(BarInk, Offset(x1, h * 0.5f), Offset(x0, h * 0.85f), st, StrokeCap.Round)
        }
    }
}
