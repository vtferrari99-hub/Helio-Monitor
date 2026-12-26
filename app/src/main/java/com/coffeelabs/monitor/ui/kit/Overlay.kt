package com.coffeelabs.monitor.ui.kit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Motion

/**
 * Guarda o pop-up aberto no momento. As telas pedem um pop-up com
 * [sheet] (sobe de baixo) ou [dialog] (aparece no centro) e o Hub desenha
 * por cima de tudo, desfocando e escurecendo o fundo.
 */
class OverlayHost {
    enum class Kind { SHEET, DIALOG }

    var visible by mutableStateOf(false)
        private set
    var kind by mutableStateOf(Kind.SHEET)
        private set
    var content by mutableStateOf<@Composable ColumnScope.() -> Unit>({})
        private set

    fun sheet(c: @Composable ColumnScope.() -> Unit) {
        kind = Kind.SHEET
        content = c
        visible = true
    }

    fun dialog(c: @Composable ColumnScope.() -> Unit) {
        kind = Kind.DIALOG
        content = c
        visible = true
    }

    fun dismiss() {
        visible = false
    }
}

val LocalOverlay = staticCompositionLocalOf { OverlayHost() }

@Composable
fun OverlayLayer(host: OverlayHost) {
    val p = LocalPalette.current
    BackHandler(enabled = host.visible) { host.dismiss() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxH = maxHeight * 0.86f
        AnimatedVisibility(
            visible = host.visible,
            enter = fadeIn(tween(AnimSpeed.pop(260), easing = Motion.Enter)),
            exit = fadeOut(tween(AnimSpeed.pop(200), easing = Motion.Exit)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(p.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Fechar",
                    ) { host.dismiss() },
            )
        }
        if (host.kind == OverlayHost.Kind.SHEET) {
            AnimatedVisibility(
                visible = host.visible,
                modifier = Modifier.align(Alignment.BottomCenter),
                // sobe um pouco (1/5 da altura) e aparece; sai rápido descendo menos
                enter = slideInVertically(tween(AnimSpeed.pop(380), easing = Motion.Enter)) { it / 5 } + scaleIn(tween(AnimSpeed.pop(380), easing = Motion.Enter), initialScale = 0.98f) + fadeIn(tween(AnimSpeed.pop(260), easing = Motion.Enter)),
                exit = slideOutVertically(tween(AnimSpeed.pop(200), easing = Motion.Exit)) { it / 8 } + fadeOut(tween(AnimSpeed.pop(200), easing = Motion.Exit)),
            ) {
                val shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 28.dp, bottomEnd = 28.dp)
                Column(
                    Modifier
                        .navigationBarsPadding()
                        .padding(8.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxH)
                        .softShadow(shape, 30.dp, p.shadow, 0.2f + 0.4f * p.darkness)
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(p.sheetTop, p.sheetBottom)))
                        .border(1.dp, p.highlight, shape)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(width = 40.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(p.muted.copy(alpha = 0.4f)),
                    )
                    CompositionLocalProvider(LocalInSheet provides true) { host.content(this) }
                }
            }
        } else {
            AnimatedVisibility(
                visible = host.visible,
                modifier = Modifier.align(Alignment.Center),
                enter = scaleIn(tween(AnimSpeed.pop(340), easing = Motion.Enter), initialScale = 0.94f) + fadeIn(tween(AnimSpeed.pop(240), easing = Motion.Enter)),
                exit = scaleOut(tween(AnimSpeed.pop(180), easing = Motion.Exit), targetScale = 0.96f) + fadeOut(tween(AnimSpeed.pop(180), easing = Motion.Exit)),
            ) {
                val shape = RoundedCornerShape(30.dp)
                Column(
                    Modifier
                        .padding(20.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxH)
                        .softShadow(shape, 36.dp, p.shadow, 0.2f + 0.4f * p.darkness)
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(p.sheetTop, p.sheetBottom)))
                        .border(1.dp, p.highlight, shape)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .verticalScroll(rememberScrollState())
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CompositionLocalProvider(LocalInSheet provides true) { host.content(this) }
                }
            }
        }
        Spacer(Modifier.height(0.dp))
    }
}
