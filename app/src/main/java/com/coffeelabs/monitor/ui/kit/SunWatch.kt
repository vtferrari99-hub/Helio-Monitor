package com.coffeelabs.monitor.ui.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// cores do sol: do miolo branco-quente à borda vermelha
private val SunWhite = Color(0xFFFFF6DC)
private val SunYellow = Color(0xFFFFCB4F)
private val SunOrange = Color(0xFFFF8A2B)
private val SunRed = Color(0xFFD9381E)
private val SunLimb = Color(0xFF8E1F0C)
private val SpotDark = Color(0xFF5A1206)
// colinas do horizonte (claro, escuro), da mais longe para a mais perto
private val HillFarLight = Color(0xFFB4532A)
private val HillFarDark = Color(0xFF3A0F06)
private val HillNearLight = Color(0xFF8A3A1C)
private val HillNearDark = Color(0xFF1C0603)

/**
 * Onde o sol é pintado antes de ir para a tela: uma imagem em meia resolução, refeita a cada quadro. Assim dá para
 * cortar o sol em faixas e entortar cada uma com o calor (o tremor de miragem) sem pintar o sol várias vezes.
 */
class SunBuffer {
    private var image: ImageBitmap? = null
    private var canvas: Canvas? = null
    private var shown = Int.MIN_VALUE
    private val painter = CanvasDrawScope()

    /** A imagem do tamanho [side] (em pixels), criada só quando o tamanho muda. */
    fun take(side: Int): Pair<ImageBitmap, Canvas> {
        val now = image
        if (now != null && now.width == side) return now to canvas!!
        shown = Int.MIN_VALUE
        val fresh = ImageBitmap(side, side)
        val c = Canvas(fresh)
        image = fresh
        canvas = c
        return fresh to c
    }

    /**
     * Pinta o sol de novo só quando o quadro [frame] muda: a superfície gira devagar, então 10 vezes por segundo bastam.
     * O tremor do calor continua em todo quadro (é só onde as faixas da imagem caem), e o celular trabalha bem menos.
     */
    fun paint(scope: DrawScope, canvas: Canvas, side: Int, frame: Int, block: DrawScope.() -> Unit) {
        if (frame == shown) return
        shown = frame
        painter.draw(scope, scope.layoutDirection, canvas, Size(side.toFloat(), side.toFloat()), block)
    }
}

/**
 * Chat Firewall (1.58.0): um sol enorme ao fundo, meio escondido atrás do horizonte. Ele tem volume: a superfície gira
 * devagar (grânulos e manchas andam, encolhem e apagam na borda) e a borda escurece. O ar treme de calor na frente
 * dele, mais forte perto do chão; colinas recortadas ficam na frente; o chão em perspectiva reflete o sol; ondas de calor
 * sobem pela tela. E o sol está de olho: o miolo mais claro acompanha o olhar dele, e um facho de luz varre o chão
 * de um lado ao outro. [heat] = tempo do tremor, [spin] = giro do sol, [look] = vai e vem do olhar (todos 0..1 em laço);
 * [k] = quanto do cenário está na tela; [far] e [near] = quanto as colinas andam com a câmera (2,5D), em px.
 */
internal fun DrawScope.drawSunWatch(
    horizon: Float, heat: Float, spin: Float, look: Float, k: Float, darkness: Float, far: Float, near: Float, buffer: SunBuffer,
) {
    val tau = 2f * PI.toFloat()
    val w = size.width
    val r = w * HeatSun.RADIUS
    val gaze = HeatSun.gaze(look)
    val center = Offset(w / 2f + far * 0.5f, horizon - r * HeatSun.LIFT)

    // calor subindo do chão, mais forte perto de você
    val lift = 30.dp.toPx()
    drawRect(
        Brush.verticalGradient(
            listOf(Color.Transparent, SunRed.copy(alpha = (0.07f + 0.08f * darkness) * k), SunRed.copy(alpha = (0.14f + 0.12f * darkness) * k)),
            startY = horizon - lift, endY = size.height,
        ),
        topLeft = Offset(0f, horizon - lift), size = Size(w, size.height - horizon + lift),
    )

    // o brilho largo do sol no céu (fora do tremor: é luz espalhada)
    val glowR = r * 2.1f
    drawCircle(
        Brush.radialGradient(listOf(SunOrange.copy(alpha = 0.30f * k), SunRed.copy(alpha = 0.10f * k), Color.Transparent), center = center, radius = glowR),
        radius = glowR, center = center,
    )

    // o sol pintado em meia resolução e posto na tela em faixas, cada uma entortada pelo calor
    val scale = 0.5f
    val box = r * 1.62f // metade do lado da imagem: o sol e a coroa
    val side = (box * 2f * scale).roundToInt().coerceAtLeast(8)
    val (image, canvas) = buffer.take(side)
    // 10 quadros por segundo para a superfície: o giro ([spin]) dá uma volta em 90 s
    buffer.paint(this, canvas, side, (spin * 900f).toInt()) {
        drawRect(Color.Transparent, blendMode = BlendMode.Clear)
        paintSun(Offset(side / 2f, side / 2f), r * scale, spin, heat, gaze)
    }
    val left = center.x - box
    val top = center.y - box
    val strips = HeatSun.STRIPS
    val srcStrip = side.toFloat() / strips
    val dstStrip = box * 2f / strips
    val sunTop = center.y - r
    clipRect(bottom = horizon) {
        for (j in 0 until strips) {
            val dy = top + j * dstStrip
            if (dy > horizon) break
            val yFrac = ((dy - sunTop) / (horizon - sunTop)).coerceIn(0f, 1f)
            val dx = HeatSun.shimmer(yFrac, heat) * r
            val sy = (j * srcStrip).toInt()
            val sh = (ceil((j + 1) * srcStrip).toInt() - sy).coerceIn(1, side - sy)
            drawImage(
                image,
                srcOffset = IntOffset(0, sy), srcSize = IntSize(side, sh),
                dstOffset = IntOffset((left + dx).roundToInt(), dy.roundToInt()),
                dstSize = IntSize((box * 2f).roundToInt(), ceil(dstStrip).toInt() + 1),
                alpha = k, filterQuality = FilterQuality.Low,
            )
        }
    }

    // colinas recortadas na frente do sol (a de longe anda pouco com a câmera, a de perto anda mais)
    drawHills(horizon, HeatSun.farHills, lerp(HillFarLight, HillFarDark, darkness).copy(alpha = 0.92f * k), far)
    drawHills(horizon, HeatSun.nearHills, lerp(HillNearLight, HillNearDark, darkness).copy(alpha = 0.96f * k), near)
    // miragem: uma linha clara e trêmula bem no horizonte
    val mir = 3.dp.toPx()
    for (i in 0 until 6) {
        val x0 = w * (i / 6f) + sin(tau * (heat * 2f + i * 0.31f)) * 14.dp.toPx()
        val len = w * (0.10f + 0.06f * ((i * 7) % 3))
        val a = (0.20f + 0.15f * sin(tau * (heat * 3f + i * 0.17f))) * k
        drawLine(SunYellow.copy(alpha = a), Offset(x0, horizon + mir), Offset(x0 + len, horizon + mir), strokeWidth = 1.2.dp.toPx())
    }

    // o reflexo do sol no chão quente: uma coluna de luz que treme, em tracinhos que alargam perto de você
    val floor = size.height - horizon
    val rows = 16
    for (i in 0 until rows) {
        val f = (i + 0.5f) / rows
        val y = horizon + floor * f * f
        val half = r * (0.10f + 0.55f * f)
        val dx = HeatSun.shimmer(1f - 0.5f * f, heat + i * 0.07f) * r * 2.4f
        val a = (0.30f * (1f - f) + 0.05f) * k
        drawLine(
            Brush.horizontalGradient(listOf(Color.Transparent, SunYellow.copy(alpha = a), Color.Transparent), startX = center.x - half + dx, endX = center.x + half + dx),
            Offset(center.x - half + dx, y), Offset(center.x + half + dx, y), strokeWidth = (1.2f + 2.6f * f).dp.toPx(),
        )
    }

    // de olho: um facho sai do sol e varre o chão; onde ele cai, uma mancha de luz
    val aim = Offset(w / 2f + gaze * w * 0.42f, horizon + floor * 0.80f)
    val apex = Offset(center.x + gaze * r * 0.30f, horizon - r * 0.05f)
    val spread = w * 0.16f
    val beam = Path().apply {
        moveTo(apex.x - 6.dp.toPx(), apex.y)
        lineTo(aim.x - spread, size.height + 20.dp.toPx())
        lineTo(aim.x + spread, size.height + 20.dp.toPx())
        lineTo(apex.x + 6.dp.toPx(), apex.y)
        close()
    }
    clipRect(top = horizon) {
        drawPath(beam, Brush.verticalGradient(listOf(SunYellow.copy(alpha = 0.02f * k), SunYellow.copy(alpha = 0.11f * k)), startY = horizon, endY = size.height))
        val spotW = w * 0.34f
        val spotH = floor * 0.10f
        drawOval(
            Brush.radialGradient(listOf(SunYellow.copy(alpha = 0.20f * k), Color.Transparent), center = aim, radius = spotW / 2f),
            topLeft = Offset(aim.x - spotW / 2f, aim.y - spotH / 2f), size = Size(spotW, spotH),
        )
    }

    // ondas de calor passando: linhas onduladas e quase invisíveis que sobem e somem
    val waves = 6
    val stroke = Stroke(1.dp.toPx())
    for (i in 0 until waves) {
        val p = (heat + i.toFloat() / waves) % 1f
        val y = size.height * (0.95f - 0.80f * p)
        val a = sin(PI.toFloat() * p) * 0.07f * k
        if (a <= 0.003f) continue
        val path = Path()
        val steps = 24
        for (s in 0..steps) {
            val x = w * s / steps
            val yy = y + sin(tau * (s / steps.toFloat() * 2f + p * 2f + i * 0.23f)) * 6.dp.toPx()
            if (s == 0) path.moveTo(x, yy) else path.lineTo(x, yy)
        }
        drawPath(path, Color.White.copy(alpha = a), style = stroke)
    }
}

/**
 * O sol pintado na imagem de meia resolução: coroa com raios, disco com o miolo claro puxado para onde ele olha,
 * borda escura, grânulos e manchas na esfera girando e o brilho do "olho" seguindo o olhar.
 */
private fun DrawScope.paintSun(c: Offset, r: Float, spin: Float, heat: Float, gaze: Float) {
    val tau = 2f * PI.toFloat()
    // coroa: a luz em volta da borda, com raios finos e fracos que giram devagar e respiram
    val coronaR = r * 1.6f
    drawCircle(
        Brush.radialGradient(0.55f to SunOrange.copy(alpha = 0.75f), 0.72f to SunOrange.copy(alpha = 0.22f), 1f to Color.Transparent, center = c, radius = coronaR),
        radius = coronaR, center = c,
    )
    val rays = 22
    for (i in 0 until rays) {
        val ang = tau * (i.toFloat() / rays + spin * 0.25f)
        val len = r * (1.10f + 0.20f * (0.5f + 0.5f * sin(tau * (heat * 2f + i * 0.37f))))
        val half = tau / rays * 0.12f
        val ray = Path().apply {
            moveTo(c.x + cos(ang - half) * r * 0.96f, c.y + sin(ang - half) * r * 0.96f)
            lineTo(c.x + cos(ang) * len, c.y + sin(ang) * len)
            lineTo(c.x + cos(ang + half) * r * 0.96f, c.y + sin(ang + half) * r * 0.96f)
            close()
        }
        drawPath(ray, SunYellow.copy(alpha = 0.07f))
    }
    // disco: o miolo mais claro fica em cima e puxa para onde o sol olha (a luz vem de dentro, como um olho)
    val core = Offset(c.x + gaze * r * 0.22f, c.y - r * 0.14f)
    drawCircle(
        Brush.radialGradient(
            0f to SunWhite, 0.22f to SunYellow, 0.58f to SunOrange, 0.88f to SunRed, 1f to SunLimb,
            center = core, radius = r * 1.18f,
        ),
        radius = r, center = c,
    )
    // borda que escurece (é o que faz o disco parecer uma bola, e não um círculo chapado)
    drawCircle(
        Brush.radialGradient(0.62f to Color.Transparent, 0.9f to SunLimb.copy(alpha = 0.35f), 1f to SunLimb.copy(alpha = 0.70f), center = c, radius = r),
        radius = r, center = c,
    )
    // grânulos: células de luz na superfície, girando com o sol; perto da borda encolhem e apagam
    HeatSun.granules.forEachIndexed { i, g ->
        val p = HeatSun.project(g[0], g[1], spin) ?: return@forEachIndexed
        val mu = p[2]
        val twinkle = 0.6f + 0.4f * sin(tau * (heat * (1 + i % 3) + i * 0.13f))
        val gr = r * 0.05f * g[2] * (0.45f + 0.55f * mu)
        drawCircle(SunWhite.copy(alpha = 0.20f * HeatSun.limb(mu) * twinkle * mu), radius = gr, center = Offset(c.x + p[0] * r, c.y + p[1] * r))
    }
    // manchas solares: ovais escuras que achatam quando chegam perto da borda
    HeatSun.spots.forEach { s ->
        val p = HeatSun.project(s[0], s[1], spin) ?: return@forEach
        val mu = p[2]
        val sw = r * s[2] * 2f * (0.25f + 0.75f * mu)
        val shh = r * s[2] * 2f
        val at = Offset(c.x + p[0] * r, c.y + p[1] * r)
        drawOval(SunRed.copy(alpha = 0.55f * mu), topLeft = Offset(at.x - sw * 0.75f, at.y - shh * 0.75f), size = Size(sw * 1.5f, shh * 1.5f))
        drawOval(SpotDark.copy(alpha = 0.75f * mu), topLeft = Offset(at.x - sw / 2f, at.y - shh / 2f), size = Size(sw, shh))
    }
    // o olho: um brilho branco no miolo, com um anel fino, que segue o olhar
    val eye = Offset(c.x + gaze * r * 0.30f, c.y - r * 0.12f)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), center = eye, radius = r * 0.24f), radius = r * 0.24f, center = eye)
    drawCircle(Color.White.copy(alpha = 0.16f), radius = r * 0.36f, center = eye, style = Stroke(r * 0.018f))
}

/** Uma fileira de colinas no horizonte: [points] = (x em fração da largura, altura em dp); [shift] = quanto ela anda de lado. */
private fun DrawScope.drawHills(horizon: Float, points: List<FloatArray>, color: Color, shift: Float) {
    val path = Path()
    path.moveTo(points.first()[0] * size.width + shift, horizon + 1.dp.toPx())
    for (i in 0 until points.size - 1) {
        val a = points[i]
        val b = points[i + 1]
        val ax = a[0] * size.width + shift
        val bx = b[0] * size.width + shift
        val ay = horizon - a[1].dp.toPx()
        val by = horizon - b[1].dp.toPx()
        // curvas suaves entre os picos
        val mx = (ax + bx) / 2f
        path.cubicTo(mx, ay, mx, by, bx, by)
    }
    path.lineTo(points.last()[0] * size.width + shift, horizon + 1.dp.toPx())
    path.close()
    drawPath(path, color)
}
