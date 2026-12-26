package com.coffeelabs.monitor.ui.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private val MoonLight = Color(0xFF96B4FF)
private val MoonHalo = Color(0xFFC8D7FF)
private val MoonNear = Color(0xFFEBF0FF)
private val MoonShade = Color(0xFF78829F)

/** Onde a Lua fica nesta tela. */
internal fun DrawScope.moonCenter(): Offset = Offset(size.width * MoonLogic.X, size.height * MoonLogic.Y)

/**
 * O céu clareado pela Lua (1.96.0): a luz fria que se espalha em volta dela e os halos. Vem antes da Lua.
 * [k] = quanto aparece; [wet] = na chuva (a luz se espalha mais e fica mais fraca, atrás das nuvens).
 */
internal fun DrawScope.drawMoonSky(k: Float, wet: Boolean) {
    if (k <= 0.01f) return
    val c = moonCenter()
    val w = size.width
    // luz da noite: o céu todo fica um pouco mais claro do lado da Lua
    val amb = size.height * 0.75f
    drawCircle(
        Brush.radialGradient(listOf(MoonLight.copy(alpha = (if (wet) 0.14f else 0.18f) * k), MoonLight.copy(alpha = 0.06f * k), Color.Transparent), c, amb),
        amb, c, blendMode = BlendMode.Screen,
    )
    val big = w * (if (wet) 0.48f else 0.38f)
    drawCircle(Brush.radialGradient(listOf(MoonHalo.copy(alpha = 0.22f * k), MoonHalo.copy(alpha = 0.10f * k), Color.Transparent), c, big), big, c, blendMode = BlendMode.Screen)
    val near = w * (if (wet) 0.23f else 0.18f)
    drawCircle(Brush.radialGradient(listOf(MoonNear.copy(alpha = 0.34f * k), MoonNear.copy(alpha = 0.14f * k), Color.Transparent), c, near), near, c, blendMode = BlendMode.Screen)
    // coroa: um anel fino em volta (só no céu limpo)
    if (!wet) drawCircle(MoonHalo.copy(alpha = 0.16f * k), w * 0.149f, c, style = Stroke(1.dp.toPx()))
}

/** A Lua: disco claro com luz de cima à esquerda, crateras e a sombra do lado de baixo. [t] = tempo (0..1) do brilho. */
internal fun DrawScope.drawMoonDisc(k: Float, t: Float, wet: Boolean) {
    if (k <= 0.01f) return
    val c = moonCenter()
    val r = size.width * MoonLogic.R
    val a = k * (if (wet) 0.72f else 1f) * MoonLogic.breath(t)
    // brilho logo em volta do disco
    drawCircle(Brush.radialGradient(listOf(MoonNear.copy(alpha = 0.55f * a), Color.Transparent), c, r * 1.6f), r * 1.6f, c)
    drawCircle(
        Brush.radialGradient(
            0f to Color(0xFFFFFEF6).copy(alpha = a), 0.45f to Color(0xFFF2F0E4).copy(alpha = a),
            0.8f to Color(0xFFD9D8CC).copy(alpha = a), 1f to Color(0xFFC4C6C2).copy(alpha = a),
            center = Offset(c.x - r * 0.24f, c.y - r * 0.32f), radius = r * 1.35f,
        ),
        r, c,
    )
    MoonLogic.CRATERS.forEach { cr ->
        drawCircle(Color(0xFF96968C).copy(alpha = cr.a * a), r * cr.r, Offset(c.x + cr.x * r, c.y + cr.y * r))
    }
    // sombra suave do lado de baixo à direita: dá volume
    drawCircle(
        Brush.radialGradient(0.62f to Color.Transparent, 1f to MoonShade.copy(alpha = 0.38f * a), center = Offset(c.x - r * 0.25f, c.y - r * 0.3f), radius = r * 1.3f),
        r, c,
    )
}

/**
 * A luz da Lua no chão: uma faixa clara no horizonte, mais forte embaixo dela, e o reflexo que desce até o pé da tela,
 * com tracinhos que cintilam. Na chuva ([wet]) o reflexo é mais largo e mais quebrado, como em chão molhado.
 */
internal fun DrawScope.drawMoonFloor(k: Float, horizon: Float, t: Float, wet: Boolean) {
    if (k <= 0.01f || horizon >= size.height) return
    val w = size.width
    val mx = w * MoonLogic.X
    val band = 30.dp.toPx()
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, MoonLight.copy(alpha = 0.20f * k), Color.Transparent), startY = horizon - band, endY = horizon + band * 0.6f),
        topLeft = Offset(0f, horizon - band), size = Size(w, band * 1.6f), blendMode = BlendMode.Screen,
    )
    val hotW = w * 0.62f
    val hotH = 44.dp.toPx()
    drawOval(
        Brush.radialGradient(listOf(MoonNear.copy(alpha = (if (wet) 0.26f else 0.32f) * k), Color.Transparent), Offset(mx, horizon), hotW / 2f),
        topLeft = Offset(mx - hotW / 2f, horizon - hotH / 2f), size = Size(hotW, hotH), blendMode = BlendMode.Screen,
    )
    // o reflexo: estreito no horizonte, mais largo perto de quem olha
    val deep = size.height - horizon
    val top = w * 0.012f
    val bottom = w * (if (wet) 0.13f else 0.10f)
    val path = Path().apply {
        moveTo(mx - top, horizon); lineTo(mx + top, horizon)
        lineTo(mx + bottom, size.height); lineTo(mx - bottom, size.height); close()
    }
    val s = if (wet) 0.34f else 0.30f
    drawPath(
        path,
        Brush.verticalGradient(listOf(MoonNear.copy(alpha = s * k), MoonHalo.copy(alpha = s * 0.55f * k), Color.Transparent), startY = horizon, endY = size.height),
        blendMode = BlendMode.Screen,
    )
    val n = if (wet) 16 else 11
    val thick = (if (wet) 2f else 1.5f).dp.toPx()
    for (i in 0 until n) {
        val (fy, fw, fa) = MoonLogic.shimmer(i, n, t)
        val y = horizon + fy * deep
        val half = (top + (bottom - top) * fy) * 1.6f * fw
        drawRoundRect(
            MoonNear.copy(alpha = 0.55f * fa * k),
            topLeft = Offset(mx - half, y), size = Size(half * 2f, thick),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(thick), blendMode = BlendMode.Screen,
        )
    }
}

/** Brilho da Lua batendo no lado da esfera do Hélio que dá para ela (atrás da esfera, aparece como uma borda clara). */
internal fun DrawScope.drawMoonRim(k: Float, helio: Offset) {
    if (k <= 0.01f) return
    val c = moonCenter()
    val dx = c.x - helio.x
    val dy = c.y - helio.y
    val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
    val off = 26.dp.toPx()
    val p = Offset(helio.x + dx / len * off, helio.y + dy / len * off)
    val r = 60.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(MoonNear.copy(alpha = 0.22f * k), Color.Transparent), p, r), r, p, blendMode = BlendMode.Screen)
}
