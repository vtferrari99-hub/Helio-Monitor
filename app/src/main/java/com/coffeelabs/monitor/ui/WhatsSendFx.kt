package com.coffeelabs.monitor.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Verde do WhatsApp. */
private val WaGreen = Color(0xFF25D366)
private val WaDeep = Color(0xFF128C4B)

/**
 * "Enviar pelo WhatsApp" das Gavetas (1.57.0): o arquivo encolhe numa esfera, a esfera carrega do azul do Hélio
 * para o verde do WhatsApp e um raio leva ela até o canto de cima, onde aparece o aviãozinho de papel.
 * [ready] = a cópia temporária já está pronta; [onDone] é chamado uma vez, com a animação no fim e o arquivo pronto.
 * Tela protegida contra print, como as gavetas.
 */
@Composable
internal fun WhatsSendFx(thumb: ImageBitmap?, name: String, ready: Boolean, onDone: () -> Unit) {
    val readyNow by rememberUpdatedState(ready)
    val done by rememberUpdatedState(onDone)
    val haptic = LocalHapticFeedback.current
    val t = remember { Animatable(0f) }
    var finished by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // até o raio: um toque leve na mão quando ele cai
        t.animateTo(WhatsFxLogic.CHARGE_END, tween((WhatsFxLogic.TOTAL_MS * WhatsFxLogic.CHARGE_END).toInt(), easing = LinearEasing))
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        t.animateTo(1f, tween((WhatsFxLogic.TOTAL_MS * (1f - WhatsFxLogic.CHARGE_END)).toInt(), easing = LinearEasing))
        finished = true
    }
    LaunchedEffect(finished, ready) {
        if (finished && readyNow) {
            kotlinx.coroutines.delay(180)
            done()
        }
    }
    // espera do arquivo: a esfera pulsa no canto
    val inf = rememberInfiniteTransition(label = "whatsEspera")
    val pulse by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse), label = "pulso")
    val crackle by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(240, easing = LinearEasing)), label = "faisca")

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Box(
            Modifier.fillMaxSize().semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Enviando $name pelo WhatsApp"
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val v = t.value
                drawFx(v, thumb, if (finished && !ready) pulse else 0f, crackle)
            }
            val label = when {
                finished && !ready -> "Preparando o arquivo…"
                t.value < WhatsFxLogic.STRIKE_END -> "Enviando pelo WhatsApp"
                else -> "Abrindo o WhatsApp"
            }
            Text(
                label, style = T.bodyStrong, color = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 64.dp),
            )
        }
    }
}

private fun DrawScope.drawFx(t: Float, thumb: ImageBitmap?, wait: Float, crackle: Float) {
    val L = WhatsFxLogic
    val w = size.width
    val h = size.height
    val c = Offset(w / 2f, h * 0.46f)
    val corner = Offset(w - 64.dp.toPx(), 110.dp.toPx())
    val orbR = 30.dp.toPx()

    // fundo
    drawRect(Color.Black.copy(alpha = L.dim(t)))

    val shrink = L.shrink(t)
    val green = L.greenness(t)
    val strike = L.strike(t)
    val arrive = L.arrive(t)
    val tint = lerp(Helio.glow, WaGreen, green)

    // o raio: caminho fixo do centro ao canto
    val pts = L.bolt(c.x, c.y, corner.x, corner.y, n = 8, jitter = 46.dp.toPx(), seed = 11)
    val path = Path().apply { moveTo(pts[0].first, pts[0].second); pts.drop(1).forEach { lineTo(it.first, it.second) } }
    val pm = PathMeasure().apply { setPath(path, false) }
    val len = pm.length
    val at = if (strike > 0f) pm.getPosition(len * strike) else c

    // 1. o arquivo encolhendo (cartão → esfera)
    if (t < L.CHARGE_END) {
        val big = min(w, h) * 0.58f
        val side = big + (orbR * 2f - big) * shrink
        val radius = 22.dp.toPx() + (side / 2f - 22.dp.toPx()) * shrink
        val tl = Offset(c.x - side / 2f, c.y - side / 2f)
        val card = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(tl.x, tl.y, tl.x + side, tl.y + side, CornerRadius(radius))) }
        // brilho em volta
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.45f * shrink), Color.Transparent), c, side * 0.95f), side * 0.95f, c)
        clipPath(card) {
            drawRect(Color(0xFF0B1A33), tl, Size(side, side))
            if (thumb != null) {
                val s = side.toInt().coerceAtLeast(1)
                // recorte quadrado do meio da foto (não estica)
                val sq = min(thumb.width, thumb.height)
                drawImage(thumb, srcOffset = IntOffset((thumb.width - sq) / 2, (thumb.height - sq) / 2), srcSize = IntSize(sq, sq), dstOffset = IntOffset(tl.x.toInt(), tl.y.toInt()), dstSize = IntSize(s, s), alpha = 1f - shrink * 0.85f)
            } else {
                // documento: folha com o canto dobrado
                val fw = side * 0.42f
                val fh = side * 0.54f
                val fx = c.x - fw / 2f
                val fy = c.y - fh / 2f
                drawRoundRect(Color.White.copy(alpha = 0.9f - shrink * 0.8f), Offset(fx, fy), Size(fw, fh), CornerRadius(fw * 0.08f))
                for (i in 1..4) drawLine(Color(0xFF7DB8FF).copy(alpha = 0.8f - shrink * 0.8f), Offset(fx + fw * 0.15f, fy + fh * (0.2f + i * 0.15f)), Offset(fx + fw * (if (i == 4) 0.55f else 0.85f), fy + fh * (0.2f + i * 0.15f)), strokeWidth = fh * 0.035f)
            }
            // véu da cor da esfera, que vai cobrindo a foto
            drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f * shrink), tint.copy(alpha = shrink), Helio.deep.copy(alpha = shrink)), c, side * 0.75f), tl, Size(side, side))
        }
        drawPath(card, Color.White.copy(alpha = 0.25f + 0.5f * shrink), style = Stroke(1.5.dp.toPx()))
    }

    // 2. carga: faíscas em volta da esfera
    if (t >= L.SHRINK_END && t < L.CHARGE_END + 0.04f) {
        val k = L.charge(t)
        orb(c, orbR * (1f + 0.12f * sin(k * 18f)), tint)
        sparks(c, orbR, tint, k, (t * 1000f).toInt(), 6 + (k * 6).toInt())
    }

    // 3. o raio e a esfera correndo por ele
    if (strike > 0f && arrive < 1f) {
        val seg = Path()
        pm.getSegment(0f, len * strike, seg, true)
        val fade = 1f - arrive
        // brilho largo, corpo e miolo branco
        drawPath(seg, tint.copy(alpha = 0.35f * fade), style = Stroke(16.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
        drawPath(seg, tint.copy(alpha = 0.9f * fade), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(seg, Color.White.copy(alpha = fade), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // galhinhos do raio saindo dos cantos já riscados
        pts.drop(1).dropLast(1).forEachIndexed { i, p ->
            val f = (i + 1).toFloat() / (pts.size - 1)
            if (f > strike) return@forEachIndexed
            val ang = (i * 1.7f) + 0.6f
            val bl = 22.dp.toPx() * (1f - f * 0.4f)
            val end = Offset(p.first + cos(ang) * bl, p.second + sin(ang) * bl)
            drawLine(tint.copy(alpha = 0.7f * fade), Offset(p.first, p.second), end, 2.dp.toPx(), cap = StrokeCap.Round)
        }
        // rastro de faíscas atrás da esfera
        for (i in 1..9) {
            val back = (strike - i * 0.035f).coerceAtLeast(0f)
            val q = pm.getPosition(len * back)
            drawCircle(WaGreen.copy(alpha = (0.55f - i * 0.05f).coerceAtLeast(0f) * fade), (6f - i * 0.5f).dp.toPx().coerceAtLeast(1f), q)
        }
        if (arrive <= 0f) orb(at, orbR * (1f - 0.35f * strike), tint)
    }

    // 4. chegada no canto: clarão, anel e o aviãozinho
    if (arrive > 0f) {
        val flash = 1f - arrive
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f * flash), WaGreen.copy(alpha = 0.5f * flash), Color.Transparent), corner, 120.dp.toPx()), 120.dp.toPx(), corner)
        drawCircle(WaGreen.copy(alpha = 0.8f * flash), 26.dp.toPx() + 70.dp.toPx() * arrive, corner, style = Stroke(3.dp.toPx() * flash + 0.5f))
        val pop = WhatsFxLogic.overshoot(arrive)
        val badge = 30.dp.toPx() * pop * (1f + 0.08f * wait)
        drawCircle(Brush.radialGradient(listOf(WaGreen, WaDeep), corner, badge * 1.2f), badge, corner)
        plane(corner, badge * 0.62f, -18f + 18f * arrive)
        if (wait > 0f) sparks(corner, badge, WaGreen, crackle, (crackle * 997).toInt(), 5)
    }
}

/** A esfera: brilho por fora, degradê por dentro e um ponto de luz. */
private fun DrawScope.orb(at: Offset, r: Float, tint: Color) {
    drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.55f), Color.Transparent), at, r * 2.6f), r * 2.6f, at)
    drawCircle(Brush.radialGradient(listOf(Color.White, tint, tint.copy(alpha = 0.85f)), Offset(at.x - r * 0.3f, at.y - r * 0.35f), r * 1.4f), r, at)
    drawCircle(Color.White.copy(alpha = 0.85f), r * 0.22f, Offset(at.x - r * 0.35f, at.y - r * 0.4f))
}

/** Faíscas curtas em volta de [at] (zigue-zague de dois pedaços). */
private fun DrawScope.sparks(at: Offset, r: Float, tint: Color, k: Float, seed: Int, n: Int) {
    for (i in 0 until n) {
        val a = (i * 2.399f) + seed * 0.37f
        val start = Offset(at.x + cos(a) * r * 1.05f, at.y + sin(a) * r * 1.05f)
        val mid = Offset(at.x + cos(a + 0.25f) * r * (1.4f + 0.2f * k), at.y + sin(a + 0.25f) * r * (1.4f + 0.2f * k))
        val end = Offset(at.x + cos(a - 0.1f) * r * (1.75f + 0.35f * k), at.y + sin(a - 0.1f) * r * (1.75f + 0.35f * k))
        val alpha = 0.4f + 0.5f * ((i + seed) % 3) / 2f
        drawLine(tint.copy(alpha = alpha), start, mid, 2.dp.toPx(), cap = StrokeCap.Round)
        drawLine(Color.White.copy(alpha = alpha), mid, end, 1.4.dp.toPx(), cap = StrokeCap.Round)
    }
}

/** Aviãozinho de papel branco, centrado em [at], de tamanho [s], girado [deg] graus. */
private fun DrawScope.plane(at: Offset, s: Float, deg: Float) {
    rotate(deg, at) {
        val body = Path().apply {
            moveTo(at.x - s, at.y - s * 0.05f)
            lineTo(at.x + s, at.y - s * 0.75f)
            lineTo(at.x + s * 0.35f, at.y + s * 0.8f)
            lineTo(at.x - s * 0.05f, at.y + s * 0.2f)
            close()
        }
        drawPath(body, Color.White)
        val fold = Path().apply {
            moveTo(at.x - s * 0.05f, at.y + s * 0.2f)
            lineTo(at.x + s, at.y - s * 0.75f)
            lineTo(at.x - s * 0.1f, at.y + s * 0.75f)
            close()
        }
        drawPath(fold, Color(0xFFD9F7E6))
    }
}
