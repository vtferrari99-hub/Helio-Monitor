package com.coffeelabs.monitor.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.PI
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Helio

/**
 * O núcleo dourado do Hélio, o assistente (com [atom], os dois elétrons em volta). "Respira" devagar; quando o Hélio
 * está pensando, pulsa mais rápido e gira o brilho.
 */
@Composable
fun Orb(diameter: Dp, modifier: Modifier = Modifier, thinking: Boolean = false, atom: Boolean = true, onClick: (() -> Unit)? = null) {
    val inf = rememberInfiniteTransition(label = "orb")
    val half = if (thinking) 550 else 2250
    val breathe by inf.animateFloat(1f, 1.06f, infiniteRepeatable(tween((half * Helio.pace).toInt(), easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    val halo by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((half * Helio.pace).toInt(), easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "halo")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(((if (thinking) 1400 else 9000) * Helio.pace).toInt(), easing = LinearEasing)), label = "spin")
    // elétrons do "átomo": cada um numa órbita, com velocidades diferentes
    val e1 by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(((if (thinking) 1100 else 3600) * Helio.pace).toInt(), easing = LinearEasing)), label = "e1")
    val e2 by inf.animateFloat(120f, 480f, infiniteRepeatable(tween(((if (thinking) 1300 else 4400) * Helio.pace).toInt(), easing = LinearEasing)), label = "e2")
    val e3 by inf.animateFloat(240f, 600f, infiniteRepeatable(tween(((if (thinking) 1500 else 5200) * Helio.pace).toInt(), easing = LinearEasing)), label = "e3")
    val blue = Helio.glow
    // 2.0.0: a esfera calculada na placa de vídeo (sem Android 13, ou com o visual 2.0 desligado, fica a de sempre)
    val ball = remember(Look2.on) { if (Look2.on) OrbGpu.make() else null }
    val clock = rememberHelioClock(ball != null)
    val think by animateFloatAsState(if (thinking) 1f else 0f, tween(420), label = "pensa")
    // 👍: um brilho rápido de alegria que some sozinho
    val joy = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    val joyCount = Helio.joy
    androidx.compose.runtime.LaunchedEffect(joyCount) {
        if (joyCount > 0) {
            joy.snapTo(1f)
            joy.animateTo(0f, tween(900, easing = FastOutSlowInEasing))
        }
    }
    val click = if (onClick != null) Modifier.pressable(label = "Abrir o Hélio", onClick = onClick) else Modifier
    Box(
        modifier
            .size(diameter * 1.45f)
            .semantics { contentDescription = "Hélio, assistente" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(diameter * 1.45f)) {
            // brilho em volta (centrado, nada de luz embaixo)
            val r = size.minDimension / 2f * (0.62f + 0.1f * halo + 0.12f * joy.value)
            drawCircle(
                Brush.radialGradient(
                    listOf(blue.copy(alpha = ((0.18f + 0.14f * halo) * Helio.haloStrength + 0.35f * joy.value).coerceAtMost(1f)), Color.Transparent),
                    center = center,
                    radius = r,
                ),
                radius = r,
            )
            if (atom) atomOrbits(center, size.minDimension * 0.49f, e1, e2, e3, back = true)
        }
        Canvas(
            Modifier
                .size(diameter)
                .then(click)
                .graphicsLayer {
                    scaleX = breathe * (1f + 0.06f * joy.value)
                    scaleY = breathe * (1f + 0.06f * joy.value)
                },
        ) {
            if (ball != null && android.os.Build.VERSION.SDK_INT >= 33) {
                // por baixo fica a esfera simples: se a placa de vídeo recusar o desenho, o Hélio nunca some da tela
                val base = size.minDimension / 2f - 1f
                if (base > 0f) drawCircle(
                    Brush.radialGradient(
                        0f to Helio.orb[1], 0.4f to Helio.orb[2], 0.75f to Helio.orb[3], 1f to Helio.orb[4],
                        center = Offset(base * 0.64f, base * 0.52f), radius = base * 1.5f,
                    ),
                    radius = base,
                )
                (ball as OrbBall).draw(this, clock.floatValue, (think + 0.6f * joy.value).coerceAtMost(1f), Helio.orb, Helio.light)
                return@Canvas
            }
            val r = size.minDimension / 2f
            drawCircle(
                Brush.radialGradient(
                    0f to Helio.orb[0],
                    0.16f to Helio.orb[1],
                    0.44f to Helio.orb[2],
                    0.74f to Helio.orb[3],
                    1f to Helio.orb[4],
                    center = Offset(r * 0.64f, r * 0.52f),
                    radius = r * 1.35f,
                ),
                radius = r,
            )
            // sombra interna no canto oposto à luz
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.Transparent, Color(0x99061233)),
                    center = Offset(r * 0.75f, r * 0.62f),
                    radius = r * 1.2f,
                ),
                radius = r,
            )
            // reflexo que gira devagar, dando sensação de esfera viva
            rotate(spin) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0x55CFE6FF), Color.Transparent),
                        center = Offset(center.x + r * 0.35f, center.y + r * 0.35f),
                        radius = r * 0.55f,
                    ),
                    radius = r * 0.55f,
                    center = Offset(center.x + r * 0.35f, center.y + r * 0.35f),
                )
            }
            // brilho especular fixo
            drawOval(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.85f), Color.Transparent),
                    center = Offset(r * 0.62f, r * 0.46f),
                    radius = r * 0.34f,
                ),
                topLeft = Offset(r * 0.30f, r * 0.24f),
                size = Size(r * 0.64f, r * 0.44f),
            )
        }
        if (atom) {
            Canvas(Modifier.size(diameter * 1.45f)) {
                atomOrbits(center, size.minDimension * 0.49f, e1, e2, e3, back = false)
            }
        }
    }
}

/**
 * O átomo de hélio: dois elétrons na mesma camada (a única dele), um de cada lado do núcleo, sem as linhas.
 * Desenha só o que está atrás ou só o que está na frente, para o núcleo ficar "no meio".
 * [e1] = o ângulo do par; [e2] e [e3] eram dos outros elétrons do Zeus (lítio, três) e não entram mais.
 */
@Suppress("UNUSED_PARAMETER")
internal fun DrawScope.atomOrbits(c: Offset, rx: Float, e1: Float, e2: Float, e3: Float, back: Boolean, thick: Float = 1f, alpha: Float = 1f) {
    // [alpha] = 0: os elétrons saíram da órbita (no radar eles viram os pontos fixos do que foi encontrado)
    if (alpha <= 0.01f) return
    val ry = rx * 0.36f
    atomOrbit(c, rx, ry, HELIUM_TILT, e1, back, thick * 1.15f, alpha)
    atomOrbit(c, rx, ry, HELIUM_TILT, e1 + 180f, back, thick * 1.15f, alpha)
}

/** Inclinação da camada do hélio (a mesma do átomo dele na Família Atômica do Zeus). */
private const val HELIUM_TILT = -20f

internal fun DrawScope.atomOrbit(c: Offset, rx: Float, ry: Float, tilt: Float, angleDeg: Float, back: Boolean, thick: Float, alpha: Float = 1f) {
    val tr = tilt * PI.toFloat() / 180f
    fun point(t: Float) = Offset(
        c.x + rx * cos(t) * cos(tr) - ry * sin(t) * sin(tr),
        c.y + rx * cos(t) * sin(tr) + ry * sin(t) * cos(tr),
    )
    // sem linhas de órbita: só as esferas (elétrons) girando em volta
    val a = (angleDeg % 360f) * PI.toFloat() / 180f
    // 2.0.0: cada elétron deixa um rastro de luz curto
    if (Look2.on) for (k in 7 downTo 1) {
        val b = a - k * 0.06f
        if ((sin(b) < 0f) != back) continue
        val f = 1f - k / 8f
        drawCircle(Helio.light.copy(alpha = 0.34f * f * f * (if (back) 0.6f else 1f) * alpha), radius = (if (back) 2.2f else 3f) * thick * density * (0.45f + 0.55f * f), center = point(b))
    }
    if ((sin(a) < 0f) == back) {
        val e = point(a)
        val er = (if (back) 2.4f else 3.2f) * thick * density
        drawCircle(Brush.radialGradient(listOf(Helio.glow.copy(alpha = (if (back) 0.5f else 0.85f) * alpha), Color.Transparent), center = e, radius = er * 4f), radius = er * 4f, center = e)
        drawCircle(
            Brush.radialGradient(listOf(Color.White, Helio.light, Helio.glow), center = Offset(e.x - er * 0.35f, e.y - er * 0.35f), radius = er * 1.4f),
            radius = er, center = e, alpha = (if (back) 0.6f else 1f) * alpha,
        )
    }
}

/** Anel de progresso "afundado" no cartão, com brilho da cor e animação de mola. */
@Composable
fun RingGauge(
    fraction: Float,
    color: Color,
    diameter: Dp,
    stroke: Dp = 13.dp,
    spinning: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = LocalPalette.current
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), spring(dampingRatio = 0.82f, stiffness = 55f), label = "anel")
    val inf = rememberInfiniteTransition(label = "giro")
    val rot by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "rot")
    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(diameter)) {
            val sw = stroke.toPx()
            val inset = sw / 2f
            val arc = Size(size.width - sw, size.height - sw)
            drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = 0.22f), Color.Transparent), center = center, radius = size.minDimension * 0.66f),
                radius = size.minDimension * 0.66f,
            )
            drawArc(p.track, 0f, 360f, false, topLeft = Offset(inset, inset), size = arc, style = Stroke(sw))
            rotate(if (spinning) rot else 0f) {
                drawArc(
                    Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color, color.copy(alpha = 0.55f))),
                    startAngle = -90f,
                    sweepAngle = 360f * f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arc,
                    style = Stroke(sw, cap = StrokeCap.Round),
                )
            }
            drawCircle(
                Brush.radialGradient(
                    listOf(p.well, p.wellEdge),
                    center = Offset(size.width * 0.36f, size.height * 0.28f),
                    radius = size.minDimension * 0.62f,
                ),
                radius = size.minDimension / 2f - sw,
            )
            // borda interna escura para parecer cavado
            drawCircle(
                color = p.shadow.copy(alpha = 0.25f * p.darkness + 0.08f),
                radius = size.minDimension / 2f - sw,
                style = Stroke(2.dp.toPx()),
            )
        }
        content()
    }
}

/** Barras dos núcleos da CPU, subindo e descendo com mola. */
@Composable
fun CoreBars(loads: List<Float>, modifier: Modifier = Modifier, height: Dp = 38.dp) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        loads.forEach { load ->
            val h by animateDpAsState(height * (0.18f + 0.82f * load.coerceIn(0f, 1f)), spring(dampingRatio = 0.7f, stiffness = 120f), label = "core")
            val c = if (load > 0.8f) p.accentText else p.info
            Box(
                Modifier
                    .weight(1f)
                    .height(h)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Brush.verticalGradient(listOf(c, c.copy(alpha = 0.08f)))),
            )
        }
    }
}

/** Gráfico de área com gradiente que some para baixo. */
@Composable
fun AreaChart(values: List<Float>, minY: Float, maxY: Float, color: Color, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(900, easing = EaseOutCubic)) }
    Canvas(modifier.fillMaxWidth().height(120.dp)) {
        for (i in 1..3) {
            val y = size.height * i / 4f
            drawLine(p.track, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        if (values.size < 2) return@Canvas
        val range = (maxY - minY).takeIf { it > 0f } ?: 1f
        val line = Path()
        val area = Path()
        val n = values.size
        val usable = size.height * 0.93f
        values.forEachIndexed { i, v ->
            val x = i / (n - 1f) * size.width
            val y = size.height - ((v - minY) / range).coerceIn(0f, 1f) * usable
            if (i == 0) {
                line.moveTo(x, y)
                area.moveTo(x, size.height)
                area.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                area.lineTo(x, y)
            }
        }
        area.lineTo(size.width, size.height)
        area.close()
        clipRect(right = size.width * reveal.value) {
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.42f), color.copy(alpha = 0f))))
            drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** Fundo do app: base + dois brilhos quentes, que mudam junto com o tema. */
fun Modifier.ambientBackground(bg: Color, glowA: Color, glowB: Color): Modifier =
    this
        .background(bg)
        .background(
            Brush.radialGradient(
                listOf(glowA, Color.Transparent),
                center = Offset(1100f, -120f),
                radius = 1400f,
            ),
        )
        .background(
            Brush.radialGradient(
                listOf(glowB, Color.Transparent),
                center = Offset(-120f, 2300f),
                radius = 1300f,
            ),
        )
