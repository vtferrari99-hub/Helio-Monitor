package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.Depth

/**
 * Relevo (2.9.0): os cartões e os pop-ups ganham volume. Degradê de cima para baixo, um fio de luz no alto, a base
 * mais escura e sombra embaixo. O pop-up fica mais alto que o cartão: a sombra dele é maior e cai em cima do que
 * estiver atrás. A sombra é desenhada à mão, em camadas, para não sumir enquanto o pop-up abre.
 */
internal object Raised {
    val cardTop = Color(0xF5342C3E)
    val cardBase = Color(0xF516101C)
    val cardEdge = Color(0xFF4A4458)
}

/** Sombra em camadas: [reach] = até onde vai, [drop] = quanto cai, [strength] = o escuro logo embaixo da peça. */
internal fun Modifier.layeredShade(corner: Dp, reach: Dp, drop: Dp, strength: Float): Modifier = drawBehind {
    val steps = 12
    val far = reach.toPx()
    val dy = drop.toPx()
    val r = corner.toPx()
    for (i in steps downTo 1) {
        val f = i / steps.toFloat()
        val grow = far * f
        // as camadas de fora são as mais fracas: a borda da sombra não aparece
        val a = (strength * 0.22f * (1f - f + 1f / steps)).coerceIn(0f, 1f)
        drawRoundRect(
            Color.Black.copy(alpha = a), topLeft = Offset(-grow, -grow * 0.6f + dy * f),
            size = Size(size.width + grow * 2f, size.height + grow * 1.6f), cornerRadius = CornerRadius(r + grow),
        )
    }
}

/** O fio de luz no alto e a base escura, por dentro da borda. */
private fun Modifier.bevelLines(corner: Dp, light: Float, dark: Float): Modifier = drawWithContent {
    drawContent()
    val inset = corner.toPx() * 0.7f
    if (size.width > inset * 2f) {
        drawLine(Color.White.copy(alpha = light), Offset(inset, 1.5.dp.toPx()), Offset(size.width - inset, 1.5.dp.toPx()), strokeWidth = 1.dp.toPx())
        drawLine(Color.Black.copy(alpha = dark), Offset(inset, size.height - 2.dp.toPx()), Offset(size.width - inset, size.height - 2.dp.toPx()), strokeWidth = 2.dp.toPx())
    }
}

/** Cartão da fila "Agora": baixo, com sombra curta. */
internal fun Modifier.raisedCard(shape: Shape, corner: Dp, edge: Color = Raised.cardEdge): Modifier = this
    .layeredShade(corner, 8.dp, 6.dp, 0.55f)
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Raised.cardTop, Raised.cardBase)))
    .border(1.dp, edge, shape)
    .bevelLines(corner, 0.22f, 0.45f)

/** Pop-up sempre escuro (os de cor): alto, com sombra grande. */
internal fun Modifier.raisedDark(shape: Shape, corner: Dp): Modifier = this
    .layeredShade(corner, 34.dp, 18.dp, 0.8f)
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color(0xFA222636), Color(0xFA080A10))))
    .border(1.dp, Color(0xFF3A4258), shape)
    .bevelLines(corner, 0.22f, 0.5f)

/** Pop-up: alto, com sombra grande. As cores seguem o tema (noite e dia), como o painel de sempre. */
internal fun Modifier.raisedPop(shape: Shape, corner: Dp, edge: Color = Depth.panelEdge): Modifier = this
    .layeredShade(corner, 34.dp, 18.dp, 0.8f)
    .clip(shape)
    .background(Brush.verticalGradient(listOf(lerp(Depth.panel, Color.White, 0.12f), lerp(Depth.panel, Color.Black, 0.2f))))
    .border(1.dp, edge, shape)
    .bevelLines(corner, 0.2f, 0.35f)
