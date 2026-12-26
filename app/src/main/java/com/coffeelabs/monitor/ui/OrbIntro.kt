package com.coffeelabs.monitor.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.AnimSpeed
import com.coffeelabs.monitor.ui.kit.Look2Logic
import com.coffeelabs.monitor.ui.kit.OrbTrack
import com.coffeelabs.monitor.ui.theme.Helio
import kotlin.math.hypot

/**
 * A abertura do visual 2.0 (2.0.0), 1,4 s: no escuro, um ponto de luz acende onde o Hélio está, e uma onda sai dele e
 * descobre a tela de verdade. Não usa imagens: cada quadro é desenhado na hora, no ritmo da tela. Um toque pula.
 */
@Composable
internal fun OrbIntro(onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.animateTo(1f, tween(AnimSpeed.intro(Look2Logic.INTRO_MS), easing = LinearEasing))
        onDone()
    }
    Canvas(
        Modifier
            .fillMaxSize()
            // o recorte abre só esta camada, não a tela de baixo
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .pointerInput(Unit) { detectTapGestures { onDone() } }
            .semantics { contentDescription = "Abertura do Hélio"; onClick(label = "pular a abertura") { onDone(); true } },
    ) {
        val k = t.value
        val c = OrbTrack.home.takeIf { it.isSpecified } ?: Offset(size.width / 2f, size.height * 0.16f)
        val far = hypot(maxOf(c.x, size.width - c.x), maxOf(c.y, size.height - c.y))
        drawRect(Color(0xFF010308))
        val spark = Look2Logic.introSpark(k)
        if (spark > 0.01f) {
            val r = (16f + 74f * spark).dp.toPx()
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f * spark), Helio.glow.copy(alpha = 0.55f * spark), Color.Transparent), center = c, radius = r), radius = r, center = c)
        }
        val open = Look2Logic.introHole(k)
        val r = far * 1.12f * open
        if (r > 1f) {
            drawCircle(Brush.radialGradient(0f to Color.Black, 0.86f to Color.Black, 1f to Color.Transparent, center = c, radius = r), radius = r, center = c, blendMode = BlendMode.DstOut)
            val rim = (1f - open).coerceIn(0f, 1f)
            drawCircle(Helio.light.copy(alpha = 0.55f * rim), radius = r * 0.90f, center = c, style = Stroke(3.dp.toPx()))
            drawCircle(Helio.glow.copy(alpha = 0.22f * rim), radius = r * 0.90f, center = c, style = Stroke(16.dp.toPx()))
        }
    }
}
