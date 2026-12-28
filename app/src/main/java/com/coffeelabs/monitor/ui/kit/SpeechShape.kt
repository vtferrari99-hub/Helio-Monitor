package com.coffeelabs.monitor.ui.kit

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** O balão de quadrinhos: corpo arredondado com o rabicho apontando para quem fala. */
class SpeechShape(private val side: SpeechLogic.Tail, private val corner: Dp = 22.dp, private val tail: Dp = TAIL) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val t = with(density) { tail.toPx() }
        val r = SpeechLogic.radius(size.width, size.height, t, with(density) { corner.toPx() })
        val b = SpeechLogic.body(size.width, size.height, t, side)
        val body = Path().apply { addRoundRect(RoundRect(Rect(b[0], b[1], b[2], b[3]), CornerRadius(r, r))) }
        val p = SpeechLogic.tail(size.width, size.height, t, r, with(density) { 2.dp.toPx() }, with(density) { 15.dp.toPx() }, side)
        // a base entra um pouco no corpo, para a união não deixar risco entre os dois
        val into = if (side == SpeechLogic.Tail.UP_LEFT) 2f else -2f
        val tip = Path().apply {
            moveTo(p[0], p[1] + into)
            lineTo(p[2], p[3] + into)
            // o lado de fora curva um pouco, como rabicho desenhado à mão
            quadraticTo((p[2] + p[4]) / 2f, p[3] + (p[5] - p[3]) * 0.35f, p[4], p[5])
            quadraticTo((p[0] + p[4]) / 2f + (p[0] - p[4]) * 0.2f, p[1] + (p[5] - p[1]) * 0.55f, p[0], p[1] + into)
            close()
        }
        return Outline.Generic(Path().apply { op(body, tip, PathOperation.Union) })
    }

    companion object {
        /** A altura do rabicho: o conteúdo do balão deixa esse espaço livre do lado dele. */
        val TAIL = 14.dp
        val Helio = SpeechShape(SpeechLogic.Tail.DOWN_LEFT)
        val HelioAbove = SpeechShape(SpeechLogic.Tail.UP_LEFT)
        val Mine = SpeechShape(SpeechLogic.Tail.DOWN_RIGHT)
    }
}
