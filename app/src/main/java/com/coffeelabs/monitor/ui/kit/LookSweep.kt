package com.coffeelabs.monitor.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import com.coffeelabs.monitor.ui.theme.ThemeLook
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Transição do seletor de visual: uma gota cai no botão de tema e a tela inteira vira água por um instante.
 * 1.52.0: uma onda de luz só. 1.53.0 ("refine para parecer água quando clica"): a gota afunda num respingo, três
 * ondas saem uma atrás da outra, cada uma com crista clara e vale escuro (como a luz passando pela água), a borda
 * ondula de leve em vez de ser um círculo perfeito, e um brilho de água (cáusticas) treme por onde a onda passou.
 * No espaço, a água deixa um rastro de estrelas. As cores e o céu mudam devagar por baixo (2,6 s).
 *
 * As contas da onda ficam em [Ripple], sem tela, para poder ser testadas. Aqui é só o desenho; não segura toque.
 */
@Composable
fun LookSweep(look: ThemeLook, origin: () -> Offset, modifier: Modifier = Modifier) {
    val t = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(look) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        t.snapTo(0f)
        t.animateTo(1f, tween(Ripple.DURATION_MS, easing = LinearEasing))
    }
    val sparks = remember { List(70) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
    val glints = remember { List(26) { floatArrayOf(Random.nextFloat() * 2f * PI.toFloat(), 0.15f + 0.8f * Random.nextFloat(), Random.nextFloat()) } }
    Canvas(modifier.fillMaxSize()) {
        val k = t.value
        if (k >= 1f) return@Canvas
        val o = origin().takeIf { it.isSpecified } ?: Offset(size.width - 48f, size.height - 160f)
        val far = maxOf(
            hypot(o.x, o.y), hypot(size.width - o.x, o.y),
            hypot(o.x, size.height - o.y), hypot(size.width - o.x, size.height - o.y),
        )
        val tint = tintOf(look)
        val crest = crestOf(look)
        val unit = density

        // 1. a gota: um ponto de luz que afunda e abre um respingo
        val drop = Ripple.drop(k)
        if (drop > 0f) {
            val dr = (6f + 18f * (1f - drop)) * unit
            drawCircle(Brush.radialGradient(listOf(crest.copy(alpha = 0.9f * drop), tint.copy(alpha = 0.35f * drop), Color.Transparent), center = o, radius = dr * 2.2f), radius = dr * 2.2f, center = o)
        }

        // 2. por onde a primeira onda já passou, a água acalma no visual novo (véu que some)
        val lead = Ripple.radius(k, 0, far)
        val calm = Ripple.fade(k, 0)
        if (lead > 1f) drawCircle(
            Brush.radialGradient(
                0f to tint.copy(alpha = 0.10f * calm),
                0.80f to tint.copy(alpha = 0.18f * calm),
                0.97f to tint.copy(alpha = 0.34f * calm),
                1f to Color.Transparent,
                center = o, radius = lead,
            ),
            radius = lead, center = o,
        )

        // 3. cáusticas: brilhos curtos tremendo dentro da água
        if (lead > 1f) for ((ang, dist, ph) in glints.map { Triple(it[0], it[1], it[2]) }) {
            val d = dist * lead
            val a = calm * (0.25f + 0.35f * sin(2f * PI.toFloat() * (k * 3f + ph)).coerceAtLeast(0f))
            if (a < 0.02f) continue
            val c = Offset(o.x + d * cos(ang), o.y + d * sin(ang))
            val len = (8f + 14f * ph) * unit
            val dir = ang + PI.toFloat() / 2f
            drawLine(
                crest.copy(alpha = a), Offset(c.x - len * cos(dir), c.y - len * sin(dir)), Offset(c.x + len * cos(dir), c.y + len * sin(dir)),
                strokeWidth = 1.6f * unit, cap = StrokeCap.Round,
            )
        }

        // 4. três ondas, uma atrás da outra: vale escuro por dentro e crista clara por fora, com a borda ondulando
        for (i in 0 until Ripple.RINGS) {
            val r = Ripple.radius(k, i, far)
            val f = Ripple.fade(k, i)
            if (r < 2f || f < 0.01f) continue
            val wobble = Ripple.wobble(k, i) * unit
            val width = (Ripple.width(i) * unit) * (0.55f + 0.45f * f)
            drawPath(ring(o, r - width * 0.9f, wobble, k, i), tint.copy(alpha = 0.30f * f), style = Stroke(width = width * 1.4f))
            drawPath(ring(o, r, wobble, k, i), crest.copy(alpha = 0.70f * f), style = Stroke(width = width))
            drawPath(ring(o, r + width * 0.6f, wobble * 0.6f, k, i), Color.White.copy(alpha = 0.22f * f), style = Stroke(width = 1.2f * unit))
        }

        // 5. espaço: estrelas acendem atrás da primeira onda e se apagam
        if (look == ThemeLook.SPACE) for ((x, y, s) in sparks) {
            val p = Offset(x * size.width, y * size.height)
            val d = (p - o).getDistance()
            if (d < lead) {
                val since = ((lead - d) / far).coerceIn(0f, 1f)
                val a = (1f - since * 3f).coerceIn(0f, 1f) * calm
                if (a > 0.01f) drawCircle(Color.White.copy(alpha = a), radius = (1.2f + 2.2f * s) * unit, center = p)
            }
        }
    }
}

/** Um anel com a borda ondulando (água não faz círculo perfeito). */
private fun DrawScope.ring(o: Offset, r: Float, wobble: Float, t: Float, i: Int): Path {
    val path = Path()
    val steps = 120
    val tau = 2f * PI.toFloat()
    for (s in 0..steps) {
        val a = tau * s / steps
        val rr = r + wobble * (0.6f * sin(7f * a + tau * (t * 1.5f + i * 0.31f)) + 0.4f * sin(11f * a - tau * (t * 2.1f + i * 0.17f)))
        val x = o.x + rr * cos(a)
        val y = o.y + rr * sin(a)
        if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/** As contas da onda de água (sem tela), para poder testar. [t] vai de 0 a 1 ao longo da transição. */
object Ripple {
    const val DURATION_MS = 1700
    const val RINGS = 3

    /** Cada onda sai um pouco depois da anterior. */
    fun delay(i: Int): Float = 0.11f * i

    /** Quanto da onda [i] já andou (0..1), freando como água (rápido no começo, devagar no fim). */
    fun travel(t: Float, i: Int): Float {
        val x = ((t - delay(i)) / (1f - delay(i))).coerceIn(0f, 1f)
        return 1f - (1f - x).pow(3)
    }

    /** Raio da onda [i] em pixels. As de trás chegam um pouco menos longe. */
    fun radius(t: Float, i: Int, far: Float): Float = far * (1f - 0.08f * i) * travel(t, i)

    /** Força da onda [i] (1 = acabou de sair, 0 = sumiu). */
    fun fade(t: Float, i: Int): Float {
        if (t < delay(i)) return 0f
        val x = ((t - delay(i)) / (1f - delay(i))).coerceIn(0f, 1f)
        return ((1f - x) * (1f - 0.25f * i)).coerceIn(0f, 1f)
    }

    /** O quanto a borda ondula (em dp): começa forte e acalma. */
    fun wobble(t: Float, i: Int): Float = 5f * fade(t, i)

    /** Espessura da crista (em dp): a primeira onda é a mais grossa. */
    fun width(i: Int): Float = 7f - 2f * i

    /** A gota no começo (1 = acabou de cair, 0 = já afundou). */
    fun drop(t: Float): Float = (1f - t / 0.18f).coerceIn(0f, 1f)
}

private fun tintOf(l: ThemeLook): Color = when (l) {
    ThemeLook.DAY -> Color(0xFF5AA7F2)
    ThemeLook.DUSK -> Color(0xFFFF8F4D)
    ThemeLook.NIGHT -> Color(0xFF2A4C96)
    ThemeLook.SPACE -> Color(0xFF16205A)
    ThemeLook.RAIN -> Color(0xFF26344F)
    ThemeLook.HOLE -> Color(0xFF2A1408)
    ThemeLook.PHOTO -> Color(0xFF2B3046)
}

private fun crestOf(l: ThemeLook): Color = when (l) {
    ThemeLook.DAY -> Color(0xFFE9F6FF)
    ThemeLook.DUSK -> Color(0xFFFFD2A3)
    ThemeLook.NIGHT -> Color(0xFFA8C6FF)
    ThemeLook.SPACE -> Color(0xFFDCE4FF)
    ThemeLook.RAIN -> Color(0xFFC8D8F0)
    ThemeLook.HOLE -> Color(0xFFFFC98A)
    ThemeLook.PHOTO -> Color(0xFFE6E9F2)
}
