package com.coffeelabs.monitor.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.coffeelabs.monitor.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val FRAME_IDS = intArrayOf(
    R.drawable.abertura_01, R.drawable.abertura_02, R.drawable.abertura_03, R.drawable.abertura_04,
    R.drawable.abertura_05, R.drawable.abertura_06, R.drawable.abertura_07, R.drawable.abertura_08,
    R.drawable.abertura_09, R.drawable.abertura_10, R.drawable.abertura_11, R.drawable.abertura_12,
    R.drawable.abertura_13, R.drawable.abertura_14, R.drawable.abertura_15, R.drawable.abertura_16,
)

/**
 * A abertura do buraco negro (1.88.0), por cima de tudo: uns 3 s ([HoleIntroLogic]). 1.89.0: com o fundo em paralaxe.
 * 1.91.0: 4,5 s e toda vez que o Hélio abre (ver [HoleIntroLogic.shouldPlay]).
 * Um toque pula. Os quadros são lidos fora da linha da tela e soltos no fim.
 */
@Composable
internal fun HoleIntro(onDone: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    var frames by remember { mutableStateOf<List<ImageBitmap>?>(null) }
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        frames = withContext(Dispatchers.IO) {
            runCatching { FRAME_IDS.map { feather(BitmapFactory.decodeResource(ctx.resources, it)).asImageBitmap() } }.getOrNull()
        }
        if (frames == null) { onDone(); return@LaunchedEffect }
        // 1.91.0: 4,5 s na tela (o desenho de 3 s tocado mais devagar)
        t.animateTo(HoleIntroLogic.TOTAL_MS.toFloat(), tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.intro(HoleIntroLogic.PLAY_MS), easing = LinearEasing))
        frames = null
        onDone()
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDone() } }
            .semantics { contentDescription = "Abertura do Hélio"; onClick(label = "pular a abertura") { onDone(); true } },
    ) {
        val now = t.value
        val cov = HoleIntroLogic.cover(now)
        val c = Offset(size.width / 2f, size.height * 0.45f)
        drawRect(Color(0xFF04050C).copy(alpha = cov))
        // 1.89.0: fundo em paralaxe, desenhado na resolução da tela: nuvens de gás e três camadas de estrelas que
        // vêm na sua direção em velocidades diferentes (as de perto mais rápido), como se você entrasse no buraco
        val big = maxOf(size.width, size.height)
        scale(HoleIntroLogic.zoom(0, now) * 0.95f + 0.05f, c) {
            drawCircle(Brush.radialGradient(listOf(Color(0xFF7846C8).copy(alpha = 0.28f * cov), Color.Transparent), center = Offset(size.width * 0.3f, size.height * 0.3f), radius = big * 0.4f), radius = big * 0.4f, center = Offset(size.width * 0.3f, size.height * 0.3f))
            drawCircle(Brush.radialGradient(listOf(Color(0xFFE6783C).copy(alpha = 0.18f * cov), Color.Transparent), center = Offset(size.width * 0.75f, size.height * 0.68f), radius = big * 0.35f), radius = big * 0.35f, center = Offset(size.width * 0.75f, size.height * 0.68f))
            drawCircle(Brush.radialGradient(listOf(Color(0xFF3C5AC8).copy(alpha = 0.16f * cov), Color.Transparent), center = Offset(size.width * 0.6f, size.height * 0.18f), radius = big * 0.45f), radius = big * 0.45f, center = Offset(size.width * 0.6f, size.height * 0.18f))
        }
        val tints = arrayOf(Color(0xFFFFFFFF), Color(0xFFC8D7FF), Color(0xFFFFE1C8))
        HoleIntroLogic.LAYERS.forEachIndexed { layer, stars ->
            val z = HoleIntroLogic.zoom(layer, now)
            val a = (0.5f + 0.2f * layer) * cov
            rotate(HoleIntroLogic.spin(layer, now), c) {
                for (st in stars) {
                    val x = c.x + st.x * big * 0.6f * z
                    val y = c.y + st.y * big * 0.6f * z
                    if (x < -4f || y < -4f || x > size.width + 4f || y > size.height + 4f) continue
                    drawCircle(tints[st.tint].copy(alpha = a), radius = st.size.dp.toPx() * (0.8f + 0.2f * z), center = Offset(x, y))
                }
            }
        }
        val list = frames ?: return@Canvas
        val side = size.width * HoleIntroLogic.scale(now)
        val k = side / 512f
        rotate(HoleIntroLogic.turn(now), c) {
            // 1.93.0: os jatos continuam além do quadro até a borda da tela (atrás dos quadros, que cobrem o centro)
            val j = HoleIntroLogic.jet(now) * cov
            if (j > 0.01f) rotate(HoleIntroLogic.JET_TILT, c) { drawJets(c, side, big * 1.25f, j, now) }
            for (i in list.indices) {
                val a = HoleIntroLogic.alpha(i, now) * HoleIntroLogic.cover(now).coerceAtLeast(0f)
                if (a <= 0.01f) continue
                val (hx, hy) = HoleIntroLogic.HOLE[i]
                val x = c.x - side / 2f + (256 - hx) * k
                val y = c.y - side / 2f + (256 - hy) * k
                drawImage(
                    list[i], srcOffset = IntOffset.Zero, srcSize = IntSize(512, 512),
                    dstOffset = IntOffset(x.toInt(), y.toInt()), dstSize = IntSize(side.toInt(), side.toInt()),
                    alpha = a, filterQuality = FilterQuality.Medium,
                )
            }
        }
        val f = HoleIntroLogic.flash(now)
        if (f > 0f) {
            val r = size.width * (0.2f + 0.9f * f)
            drawCircle(
                Brush.radialGradient(listOf(Color(0xFFFFF6E6).copy(alpha = f), Color(0xFFFFBE6E).copy(alpha = 0.8f * f), Color(0xFFAA6EFF).copy(alpha = 0.35f * f), Color.Transparent), center = c, radius = r),
                radius = r, center = c,
            )
        }
    }
}

/**
 * Os dois jatos (1.93.0): cones de luz que saem do buraco, para cima e para baixo, até [len]. Três camadas (o brilho
 * violeta largo, o azul e o miolo branco). Cada camada é feita de [SOFT] cones um dentro do outro, para a luz ser
 * forte no meio e sumir aos poucos nos lados (sem faixa de borda dura). Tremem de leve.
 */
private fun DrawScope.drawJets(c: Offset, side: Float, len: Float, j: Float, now: Float) {
    // glow azul em volta do buraco enquanto os jatos estão acesos
    drawCircle(Brush.radialGradient(listOf(Color(0xFF6E8CFF).copy(alpha = 0.2f * j), Color.Transparent), center = c, radius = len * 0.4f), radius = len * 0.4f, center = c, blendMode = BlendMode.Screen)
    val near = (side * 0.55f / len).coerceIn(0.05f, 0.5f)
    for (dir in intArrayOf(-1, 1)) {
        val wob = HoleIntroLogic.jetWobble(now, dir)
        val end = Offset(c.x, c.y + dir * len)
        for (layer in JET_LAYERS) {
            val a = layer.alpha * j / SOFT
            val brush = Brush.linearGradient(
                0f to layer.color.copy(alpha = a),
                near to layer.color.copy(alpha = a * 0.75f),
                0.6f to layer.color.copy(alpha = a * 0.15f),
                1f to Color.Transparent,
                start = c, end = end,
            )
            for (k in 1..SOFT) {
                val sc = k.toFloat() / SOFT * wob
                val w0 = side * layer.near * sc
                val w1 = side * layer.far * sc
                val path = Path().apply {
                    moveTo(c.x - w0, c.y)
                    lineTo(end.x - w1, end.y)
                    lineTo(end.x + w1, end.y)
                    lineTo(c.x + w0, c.y)
                    close()
                }
                drawPath(path, brush, blendMode = BlendMode.Screen)
            }
        }
    }
}

private const val SOFT = 6

/** Uma camada do jato: meia largura perto do buraco e na ponta (fração do lado do quadro), cor e força. */
private class JetLayer(val near: Float, val far: Float, val color: Color, val alpha: Float)

private val JET_LAYERS = listOf(
    JetLayer(0.05f, 0.34f, Color(0xFF8C5AFF), 0.45f),
    JetLayer(0.025f, 0.14f, Color(0xFF78B4FF), 0.8f),
    JetLayer(0.008f, 0.04f, Color(0xFFE6F2FF), 0.9f),
)

/**
 * A borda de cada quadro some aos poucos ([HoleIntroLogic.FEATHER]): os sprites cortam os jatos e o disco no limite do
 * quadrado, e sem isso aparece o "quadrado" em volta do buraco.
 */
private fun feather(src: android.graphics.Bitmap): android.graphics.Bitmap {
    val out = if (src.isMutable && src.config == android.graphics.Bitmap.Config.ARGB_8888) src
    else src.copy(android.graphics.Bitmap.Config.ARGB_8888, true).also { if (it !== src) src.recycle() }
    val w = out.width.toFloat()
    val h = out.height.toFloat()
    val f = minOf(w, h) * HoleIntroLogic.FEATHER
    val cv = android.graphics.Canvas(out)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    val stops = floatArrayOf(0f, 0.55f, 1f)
    val colors = intArrayOf(0x00000000, 0x66000000, 0xFF000000.toInt())
    fun edge(x0: Float, y0: Float, x1: Float, y1: Float, l: Float, t: Float, r: Float, b: Float) {
        p.shader = android.graphics.LinearGradient(x0, y0, x1, y1, colors, stops, android.graphics.Shader.TileMode.CLAMP)
        cv.drawRect(l, t, r, b, p)
    }
    edge(0f, 0f, 0f, f, 0f, 0f, w, f)
    edge(0f, h, 0f, h - f, 0f, h - f, w, h)
    edge(0f, 0f, f, 0f, 0f, 0f, f, h)
    edge(w, 0f, w - f, 0f, w - f, 0f, w, h)
    return out
}
