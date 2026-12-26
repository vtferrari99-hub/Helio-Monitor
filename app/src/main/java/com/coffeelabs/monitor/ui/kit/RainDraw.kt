package com.coffeelabs.monitor.ui.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

private val RainTop = Color(0xFF04060D)
private val RainMid = Color(0xFF0B1222)
private val RainLow = Color(0xFF1A2640)
private val RainFloor = Color(0xFF060911)
private val CloudFar = Color(0xFF2A3550)
private val CloudMid = Color(0xFF1C2640)
private val CloudNear = Color(0xFF0E1526)
private val CloudLit = Color(0xFFB9C6EE)
private val BoltCore = Color(0xFFF2F6FF)
private val BoltGlow = Color(0xFF8FB2FF)
private val StarInk = Color(0xFFE6EEFF)
private val Drop = Color(0xFFC8D8F0)

/**
 * Desenha a noite chuvosa (1.80.0) por cima do céu e do chão da cena, embaixo do Hélio.
 * [k] = quanto do visual está na tela (troca suave); [sway] = balanço da câmera 2,5D (-1..1); [fall] = laço da chuva (0..1, 1,1 s);
 * [drift] = laço lento das nuvens (0..1, 90 s); [twinkle] = laço do brilho das estrelas; [flash] = clarão do relâmpago
 * (0..1); [glowX] = onde o clarão nasceu (fração da largura); [rumble] = tempo do trovão (0..1); [bolts] = raios na tela.
 */
internal fun DrawScope.drawRainNight(
    k: Float,
    horizon: Float,
    sway: Float,
    fall: Float,
    drift: Float,
    twinkle: Float,
    flash: Float,
    glowX: Float,
    rumble: Float,
    bolts: List<Bolt>,
    moon: Float = 0f,
) {
    val w = size.width
    val h = size.height
    val tau = 2f * PI.toFloat()
    val lit = flash.coerceIn(0f, 1f)
    val shake = RainNight.rumble(rumble) * 2.5.dp.toPx()

    // céu: quase preto no alto, azul-chumbo perto do horizonte; o chão fica escuro e molhado
    drawRect(Brush.verticalGradient(listOf(RainTop.copy(alpha = k), RainMid.copy(alpha = k), RainLow.copy(alpha = k)), startY = 0f, endY = horizon), size = Size(w, horizon))
    drawRect(
        Brush.verticalGradient(listOf(RainLow.copy(alpha = 0.55f * k), RainFloor.copy(alpha = 0.75f * k)), startY = horizon, endY = h),
        topLeft = Offset(0f, horizon), size = Size(w, h - horizon),
    )

    // estrelas em três profundidades (a câmera mexe mais as de perto)
    RainNight.stars.forEach { s ->
        val px = ((4f + 5f * s.layer) * sway).dp.toPx()
        val x = s.x * w + px
        val y = s.y * horizon * 0.92f
        val tw = 0.55f + 0.45f * sin(tau * (twinkle + s.phase))
        val a = (0.25f + 0.25f * s.layer) * tw * k
        drawCircle(StarInk.copy(alpha = a), radius = s.size.dp.toPx() * 0.55f, center = Offset(x, y))
        if (s.layer == 2) drawCircle(StarInk.copy(alpha = a * 0.25f), radius = s.size.dp.toPx() * 2.2f, center = Offset(x, y))
    }

    // nuvens: a de longe e a do meio ficam atrás dos raios; a de perto passa na frente deles
    fun clouds(layer: Int) {
        val base = when (layer) { 0 -> CloudFar; 1 -> CloudMid; else -> CloudNear }
        val alpha = floatArrayOf(0.55f, 0.75f, 0.92f)[layer] * k
        val speed = floatArrayOf(1f, 2f, 3f)[layer]
        val px = ((9f + 7f * layer) * sway).dp.toPx() + shake * (layer + 1) / 3f
        RainNight.clouds[layer].forEach { p ->
            val x = RainNight.wrap(p.x + drift * speed) * (w * 1.3f) - w * 0.15f + px
            val y = p.y * horizon
            val r = p.r * w
            val near = (1f - kotlin.math.abs(x / w - glowX)).coerceIn(0f, 1f)
            val c = lerp(base, CloudLit, lit * (0.35f + 0.65f * near) * (1f - 0.35f * layer))
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = alpha), c.copy(alpha = alpha * 0.6f), Color.Transparent), center = Offset(x, y), radius = r), radius = r, center = Offset(x, y))
        }
    }
    // 1.96.0: a Lua fica atrás das nuvens (elas passam na frente dela)
    if (moon > 0.01f) {
        drawMoonSky(moon * k, wet = true)
        drawMoonDisc(moon * k, twinkle, wet = true)
    }
    clouds(0)
    clouds(1)

    // relâmpago: o céu acende em volta de onde ele nasce, e os raios descem até o horizonte
    if (lit > 0.01f) {
        val top = Offset(glowX * w, horizon * 0.25f)
        drawRect(Brush.radialGradient(listOf(CloudLit.copy(alpha = RainNight.FLASH_MAX * 0.8f * lit * k), Color.Transparent), center = top, radius = h * 0.6f), size = Size(w, horizon + 40.dp.toPx()))
        fun path(points: List<Pair<Float, Float>>) = Path().apply {
            points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(w * x, h * y) else lineTo(w * x, h * y) }
        }
        fun stroke(p: Path, thick: Float) {
            drawPath(p, BoltGlow.copy(alpha = 0.30f * lit * k), style = Stroke(6.dp.toPx() * thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(p, BoltCore.copy(alpha = 0.90f * lit * k), style = Stroke(1.4.dp.toPx() * thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        bolts.forEach { b ->
            b.branches.forEach { stroke(path(it), 0.55f) }
            stroke(path(b.main), 1f)
        }
    }
    clouds(2)

    // chuva em três profundidades: fina e lenta no fundo, grossa e rápida na frente
    val slope = RainNight.wind(drift)
    for (layer in 0..2) {
        val len = floatArrayOf(10f, 18f, 30f)[layer].dp.toPx()
        val sw = floatArrayOf(0.7f, 1.1f, 1.7f)[layer].dp.toPx()
        val a = floatArrayOf(0.18f, 0.28f, 0.40f)[layer] * k * (1f + 0.6f * lit)
        val spd = RainNight.speed(layer)
        val px = ((15f + 10f * layer) * sway).dp.toPx()
        RainNight.streaks[layer].forEach { s ->
            val t = RainNight.wrap(s.y + fall * spd)
            val y = t * (h + len) - len
            val x = RainNight.wrap(s.x + t * slope * h / w) * w + px
            val l = len * s.len
            drawLine(Drop.copy(alpha = a), Offset(x, y), Offset(x - slope * l, y + l), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }

    // o chão molhado: reflexo do clarão e gotas abrindo anéis na grade
    if (lit > 0.01f) {
        val rx = glowX * w
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, CloudLit.copy(alpha = 0.16f * lit * k), Color.Transparent), startX = rx - w * 0.25f, endX = rx + w * 0.25f),
            topLeft = Offset(0f, horizon), size = Size(w, h - horizon),
        )
    }
    RainNight.splashes.forEach { s ->
        val t = RainNight.wrap(fall * 2f + s.phase)
        val y = horizon + (h - horizon) * s.depth * s.depth
        val scale = 0.3f + 0.9f * s.depth
        val rx = (2f + 14f * t) * scale
        val ry = rx * 0.32f
        val a = (1f - t) * 0.45f * k
        translate(left = s.x * w, top = y) {
            drawOval(Drop.copy(alpha = a), topLeft = Offset(-rx.dp.toPx(), -ry.dp.toPx()), size = Size(2f * rx.dp.toPx(), 2f * ry.dp.toPx()), style = Stroke(0.9.dp.toPx()))
        }
    }
}
