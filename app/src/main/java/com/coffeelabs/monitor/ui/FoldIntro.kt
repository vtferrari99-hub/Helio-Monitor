package com.coffeelabs.monitor.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.AnimSpeed
import com.coffeelabs.monitor.ui.kit.FoldLogic
import com.coffeelabs.monitor.ui.kit.OrbTrack
import kotlin.math.roundToInt

/**
 * O que sobrevive à troca de tela do dobrável (2.4.0). Guarda só o fundo da tela fechada, nunca o que estava escrito
 * nela: conversa, saldo e senha não viram imagem.
 */
object FoldMemory {
    @Volatile var sky: ImageBitmap? = null
    /** O chat Firewall estava à vista: ele tem a abertura dele (a Terra). */
    @Volatile var firewall = false
    private var wasBig: Boolean? = null
    private var leftAt = 0L

    fun left() { leftAt = SystemClock.elapsedRealtime() }

    /** Chamar uma vez por tela criada: diz se o aparelho acabou de abrir. */
    fun opened(ctx: Context, turned: Boolean): Boolean {
        val big = FoldLogic.big(ctx.resources.configuration.smallestScreenWidthDp)
        val yes = FoldLogic.opened(wasBig, big, turned, if (leftAt == 0L) Long.MAX_VALUE else SystemClock.elapsedRealtime() - leftAt, firewall)
        wasBig = big
        return yes
    }

    /** Guarda o fundo [img] se ele era da tela estreita. */
    fun keep(img: ImageBitmap?) { if (img != null && img.width < img.height * 0.65f) sky = img }
}

/** O Hélio de verdade por baixo da abertura: começa desfocado e um pouco maior, e ganha foco. */
internal fun Modifier.foldFocus(progress: () -> Float): Modifier = graphicsLayer {
    val f = FoldLogic.frame(progress())
    scaleX = f.openScale
    scaleY = f.openScale
    val r = f.openBlur.dp.toPx()
    renderEffect = if (Build.VERSION.SDK_INT >= 31 && r > 0.5f) BlurEffect(r, r, TileMode.Clamp) else null
}

/**
 * A abertura do dobrável (2.4.0), 1,8 s, por cima do Hélio: o fundo da tela fechada, na metade da direita, desfoca e
 * estica a partir da dobra; a dobra acende; a esfera desliza até o lugar dela. Um toque pula.
 */
@Composable
internal fun FoldIntro(progress: Animatable<Float, *>, onDone: () -> Unit) {
    val sky = remember { FoldMemory.sky }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(AnimSpeed.intro(FoldLogic.OPEN_MS), easing = LinearEasing))
        onDone()
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDone() } }
            .semantics { contentDescription = "Abertura do Hélio"; onClick(label = "pular a abertura") { onDone(); true } },
    ) {
        Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = FoldLogic.frame(progress.value).dark) }
        // a tela fechada, na metade da direita
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                val f = FoldLogic.frame(progress.value)
                alpha = f.closedAlpha
                transformOrigin = TransformOrigin(0.75f, 0.5f)
                translationX = f.closedDx * size.width
                scaleX = f.closedW
                scaleY = f.closedH
                val r = f.closedBlur.dp.toPx()
                renderEffect = if (Build.VERSION.SDK_INT >= 31 && r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
            },
        ) {
            val half = Size(size.width / 2f, size.height)
            val img = sky ?: FoldMemory.sky
            if (img == null) drawRect(Brush.verticalGradient(listOf(Color(0xFF05070F), Color(0xFF0B1A3C))), Offset(half.width, 0f), half)
            else {
                val k = maxOf(half.width / img.width, half.height / img.height)
                val sw = (half.width / k).roundToInt().coerceIn(1, img.width)
                val sh = (half.height / k).roundToInt().coerceIn(1, img.height)
                drawImage(
                    img, IntOffset((img.width - sw) / 2, (img.height - sh) / 2), IntSize(sw, sh),
                    IntOffset(half.width.roundToInt(), 0), IntSize(half.width.roundToInt(), half.height.roundToInt()),
                )
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val f = FoldLogic.frame(progress.value)
            if (f.hinge > 0.01f) {
                val w = 6.dp.toPx() * f.hingeW
                val c = size.width / 2f
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color(0xFF78A0FF).copy(alpha = 0.35f * f.hinge), Color(0xFFD6E4FF).copy(alpha = 0.85f * f.hinge), Color(0xFF78A0FF).copy(alpha = 0.35f * f.hinge), Color.Transparent),
                        startX = c - w, endX = c + w,
                    ),
                    Offset(c - w, 0f), Size(w * 2f, size.height), blendMode = BlendMode.Screen,
                )
            }
            val home = OrbTrack.home
            if (home.isSpecified && f.orbAlpha > 0.01f) {
                val from = Offset(size.width * 0.75f, home.y + 40.dp.toPx())
                val o = Offset(from.x + (home.x - from.x) * f.orb, from.y + (home.y - from.y) * f.orb)
                val r = 40.dp.toPx()
                drawCircle(Brush.radialGradient(listOf(Color(0xFF5A8CFF).copy(alpha = 0.5f), Color.Transparent), o, r * 1.7f), r * 1.7f, o, alpha = f.orbAlpha)
                drawCircle(
                    Brush.radialGradient(
                        0f to Color(0xFFD3E2FF), 0.22f to Color(0xFF6E9BFF), 0.48f to Color(0xFF3F74F0), 0.82f to Color(0xFF1B3A9A), 1f to Color(0xFF10235E),
                        center = Offset(o.x - r * 0.32f, o.y - r * 0.44f), radius = r * 1.6f,
                    ),
                    r, o, alpha = f.orbAlpha,
                )
            }
        }
    }
}
