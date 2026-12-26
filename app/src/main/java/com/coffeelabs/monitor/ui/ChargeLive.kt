package com.coffeelabs.monitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.data.SystemReader
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * O quadro "Velocidade de carga" ao vivo (1.79.0): relê a bateria a cada segundo, mostra a energia correndo do
 * carregador até a bateria (mais rápida com mais corrente), os números do momento e o último minuto num gráfico.
 * Só lê a bateria pelo Android, como antes; nada é guardado.
 */
@Composable
internal fun LiveChargeBlock(title: String, tone: Color, ink: Color, well: Color, blue: Boolean) {
    val app = LocalContext.current.applicationContext
    var now by remember { mutableStateOf<ChargeLiveLogic.Now?>(null) }
    var hist by remember { mutableStateOf(emptyList<Int>()) }
    LaunchedEffect(Unit) {
        val reader = SystemReader(app)
        while (true) {
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    val b = reader.battery()
                    val cap = b.estimatedCapacityMah?.toDouble() ?: b.chargeCounterMah?.takeIf { b.level > 0 }?.let { it * 100.0 / b.level }
                    ChargeLiveLogic.Now(b.charging, b.currentMa, b.powerW, b.level, cap, b.chargeTimeRemainingMs)
                }.getOrNull()
            }
            if (n != null) { now = n; hist = ChargeLiveLogic.push(hist, n.ma) }
            delay(1_000L)
        }
    }
    val n = now
    val speed by rememberUpdatedState(n?.let(ChargeLiveLogic::speed) ?: 0f)
    // a energia anda no ritmo da corrente (fase contínua, sem pulo quando a velocidade muda)
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { t ->
            if (last != 0L) phase = (phase + (t - last) / 1e9f * speed) % 1f
            last = t
        }
    }
    val live = rememberInfiniteTransition(label = "aovivo")
    val dot by live.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "ponto")
    val level by animateFloatAsState((n?.level ?: 0) / 100f, tween(800), label = "nivel")
    val charging = n?.charging == true
    val accent = if (charging) tone else ink.copy(alpha = 0.6f)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(well)
            .border(1.dp, tone.copy(alpha = if (blue) 0.45f else 0.30f), RoundedCornerShape(14.dp))
            .padding(12.dp)
            .semantics(mergeDescendants = true) { contentDescription = n?.let(ChargeLiveLogic::spoken) ?: "Lendo a bateria" },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), style = T.label, color = tone, modifier = Modifier.weight(1f))
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (charging) tone.copy(alpha = dot) else ink.copy(alpha = 0.4f)))
            Spacer(Modifier.width(6.dp))
            Text(if (charging) "ao vivo" else "parado", style = T.small, color = ink.copy(alpha = 0.75f))
        }

        // a energia: tomada → raios correndo → bateria enchendo
        Canvas(Modifier.fillMaxWidth().height(46.dp)) {
            val h = size.height
            val w = size.width
            val cy = h / 2f
            val st = 2.dp.toPx()
            // tomada
            val px = 4.dp.toPx()
            drawRoundRect(accent, topLeft = Offset(px, cy - 9.dp.toPx()), size = Size(16.dp.toPx(), 18.dp.toPx()), cornerRadius = CornerRadius(4.dp.toPx()), style = Stroke(st))
            drawLine(accent, Offset(px + 5.dp.toPx(), cy - 15.dp.toPx()), Offset(px + 5.dp.toPx(), cy - 9.dp.toPx()), st, StrokeCap.Round)
            drawLine(accent, Offset(px + 11.dp.toPx(), cy - 15.dp.toPx()), Offset(px + 11.dp.toPx(), cy - 9.dp.toPx()), st, StrokeCap.Round)
            // bateria
            val bw = 54.dp.toPx()
            val bh = 26.dp.toPx()
            val bx = w - bw - 6.dp.toPx()
            val by = cy - bh / 2f
            val r = 6.dp.toPx()
            drawRoundRect(ink.copy(alpha = 0.9f), topLeft = Offset(bx, by), size = Size(bw, bh), cornerRadius = CornerRadius(r), style = Stroke(st))
            drawRoundRect(ink.copy(alpha = 0.9f), topLeft = Offset(bx + bw + 1.dp.toPx(), cy - 5.dp.toPx()), size = Size(3.dp.toPx(), 10.dp.toPx()), cornerRadius = CornerRadius(1.5.dp.toPx()))
            val gap = st + 2.dp.toPx()
            val fillW = (bw - gap * 2) * level
            if (fillW > 0f) {
                drawRoundRect(
                    Brush.horizontalGradient(listOf(accent.copy(alpha = 0.55f), accent), startX = bx + gap, endX = bx + gap + fillW),
                    topLeft = Offset(bx + gap, by + gap), size = Size(fillW, bh - gap * 2), cornerRadius = CornerRadius(r * 0.5f),
                )
                if (charging) {
                    // brilho correndo dentro da carga
                    val sx = bx + gap + fillW * phase
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent), startX = sx - 10.dp.toPx(), endX = sx + 10.dp.toPx()),
                        topLeft = Offset(bx + gap, by + gap), size = Size(fillW, bh - gap * 2))
                }
            }
            // o fio e os pulsos de energia
            val x0 = px + 20.dp.toPx()
            val x1 = bx - 6.dp.toPx()
            drawLine(ink.copy(alpha = 0.18f), Offset(x0, cy), Offset(x1, cy), st, StrokeCap.Round)
            if (charging) {
                val k = 6
                for (i in 0 until k) {
                    val t = ((i.toFloat() / k) + phase) % 1f
                    val x = x0 + (x1 - x0) * t
                    val fade = minOf(1f, t * 5f, (1f - t) * 5f)
                    drawCircle(accent.copy(alpha = 0.25f * fade), radius = 7.dp.toPx(), center = Offset(x, cy))
                    drawCircle(accent.copy(alpha = fade), radius = 3.dp.toPx(), center = Offset(x, cy))
                }
                // raio no meio do fio
                val mx = (x0 + x1) / 2f
                val bolt = Path().apply {
                    moveTo(mx + 3.dp.toPx(), cy - 12.dp.toPx()); lineTo(mx - 5.dp.toPx(), cy + 1.dp.toPx()); lineTo(mx, cy + 1.dp.toPx())
                    lineTo(mx - 3.dp.toPx(), cy + 12.dp.toPx()); lineTo(mx + 5.dp.toPx(), cy - 1.dp.toPx()); lineTo(mx, cy - 1.dp.toPx()); close()
                }
                drawPath(bolt, accent.copy(alpha = 0.35f + 0.25f * dot))
            }
        }

        // os números do momento
        (n?.let(ChargeLiveLogic::rows) ?: listOf("Lendo a bateria" to "…")).forEach { (k, v) ->
            Row {
                Text(k, style = T.small, color = ink, modifier = Modifier.weight(1f), maxLines = 1)
                Spacer(Modifier.width(10.dp))
                Text(v, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = ink, maxLines = 1)
            }
        }

        // o último minuto
        if (hist.size >= 2) {
            Canvas(Modifier.fillMaxWidth().height(34.dp).padding(top = 2.dp)) {
                val maxV = (hist.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
                val step = size.width / 59f
                val off = (60 - hist.size) * step
                val line = Path()
                val area = Path()
                hist.forEachIndexed { i, v ->
                    val x = off + i * step
                    val y = size.height - (v / maxV) * size.height * 0.9f
                    if (i == 0) { line.moveTo(x, y); area.moveTo(x, size.height); area.lineTo(x, y) } else { line.lineTo(x, y); area.lineTo(x, y) }
                }
                area.lineTo(off + (hist.size - 1) * step, size.height); area.close()
                drawPath(area, Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent)))
                drawPath(line, accent, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(accent, 3.dp.toPx(), Offset(off + (hist.size - 1) * step, size.height - (hist.last() / maxV) * size.height * 0.9f))
            }
            Text("corrente no último minuto", style = T.small, color = ink.copy(alpha = 0.6f))
        }
    }
}
