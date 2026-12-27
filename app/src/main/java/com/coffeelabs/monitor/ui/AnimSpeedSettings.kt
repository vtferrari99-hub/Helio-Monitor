package com.coffeelabs.monitor.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.AnimSpeed
import com.coffeelabs.monitor.ui.kit.AnimSpeedLogic
import com.coffeelabs.monitor.ui.kit.AnimSpeedLogic.Part
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.theme.Motion
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

/**
 * Configurações → Velocidade das animações (1.102.0; 2.10.0: tela própria). Uma barra "Todas juntas", de 0,5x (metade
 * do tempo) a 2x (o dobro), que vale para pop-ups, telas e esfera, o "Testar" com um pop-up de mentira e, embaixo, uma
 * barra para cada parte. A velocidade da abertura mora em Aberturas. Arrastar já vale na tela; ao soltar, fica
 * guardado só neste celular.
 */
@Composable
internal fun AnimSpeedSettings() {
    val ctx = LocalContext.current
    val values = AnimParts.map { AnimSpeed.percent(it) }
    val all = AnimSpeedLogic.allValue(values)
    SpeedBar(
        title = "Todas juntas",
        percent = all ?: AnimSpeedLogic.clamp(values.sum() / values.size),
        mixed = all == null,
        onChange = { v -> AnimParts.forEach { AnimSpeed.set(ctx, it, v, save = false) } },
        onDone = { AnimSpeed.saveAll(ctx) },
    )
    Text(
        if (all == null) "Cada parte está numa velocidade; arrastar aqui põe todas iguais."
        else "Pop-ups, telas e esfera. 0,5x leva metade do tempo; 2x, o dobro.",
        style = T.small, color = Depth.muted,
    )
    PopPreview()
    AnimParts.forEach { part ->
        SpeedBar(
            title = part.title, percent = AnimSpeed.percent(part),
            onChange = { AnimSpeed.set(ctx, part, it, save = false) },
            onDone = { AnimSpeed.saveAll(ctx) },
        )
        Text(part.note, style = T.small, color = Depth.muted)
    }
    PanelButton("Voltar ao normal", Modifier.fillMaxWidth()) {
        if (all != AnimSpeedLogic.DEFAULT) { AnimParts.forEach { AnimSpeed.set(ctx, it, AnimSpeedLogic.DEFAULT, save = false) }; AnimSpeed.saveAll(ctx) }
    }
}

/** As partes desta tela (a abertura tem a barra dela em Aberturas). */
internal val AnimParts: List<Part> = Part.values().filter { it != Part.ABERTURA }

/** "1x · normal" quando pop-ups, telas e esfera estão iguais; null = cada uma numa velocidade. */
internal fun animSummary(): String? =
    AnimSpeedLogic.allValue(AnimParts.map { AnimSpeed.percent(it) })?.let { "${AnimSpeedLogic.label(it)} · ${AnimSpeedLogic.feel(it)}" }

/** Uma barra: o nome, o valor ("1,25x · calma") e, embaixo, as marcas 0,5x, Normal 1x e 2x. */
@Composable
internal fun SpeedBar(title: String, percent: Int, mixed: Boolean = false, onChange: (Int) -> Unit, onDone: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = T.bodyStrong, color = Depth.text, modifier = Modifier.weight(1f))
            Text(
                if (mixed) "misturada" else "${AnimSpeedLogic.label(percent)} · ${AnimSpeedLogic.feel(percent)}",
                style = T.small, color = Depth.muted,
            )
        }
        androidx.compose.material3.Slider(
            value = AnimSpeedLogic.toSlider(percent),
            onValueChange = { onChange(AnimSpeedLogic.fromSlider(it)) },
            onValueChangeFinished = onDone,
            steps = AnimSpeedLogic.SLIDER_STEPS,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = Helio.glow,
                activeTrackColor = Helio.glow,
                inactiveTrackColor = Depth.muted.copy(alpha = 0.3f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.semantics { contentDescription = "Velocidade de $title: ${AnimSpeedLogic.label(percent)}, ${AnimSpeedLogic.feel(percent)}" },
        )
        // marcas: o Normal (1x) fica a 1/3 da barra (bias -1/3)
        Box(Modifier.fillMaxWidth()) {
            Text(AnimSpeedLogic.label(AnimSpeedLogic.MIN), style = T.tiny, color = Depth.muted, modifier = Modifier.align(Alignment.CenterStart))
            Text("Normal 1x", style = T.tiny, color = Depth.muted, modifier = Modifier.align(BiasAlignment(AnimSpeedLogic.toSlider(AnimSpeedLogic.DEFAULT) * 2f - 1f, 0f)))
            Text(AnimSpeedLogic.label(AnimSpeedLogic.MAX), style = T.tiny, color = Depth.muted, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** "Testar": um cartãozinho que abre e fecha com o mesmo movimento dos pop-ups do Hélio, na velocidade escolhida. */
@Composable
private fun PopPreview() {
    var shown by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(14.dp)).background(Depth.muted.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            if (!shown) Text("toque em Testar", style = T.small, color = Depth.muted)
            PopPreviewCard(shown)
        }
        Spacer(Modifier.width(8.dp))
        PanelButton(if (shown) "Fechar" else "Testar", strong = true) { shown = !shown }
    }
}

/**
 * O cartão que aparece no teste. Fica numa função própria (1.104.0): dentro do Row, o Kotlin pegava o
 * AnimatedVisibility do RowScope, que não pode ser chamado de dentro do Box, e o build quebrava.
 */
@Composable
private fun PopPreviewCard(shown: Boolean) {
    AnimatedVisibility(
        visible = shown,
        enter = scaleIn(tween(AnimSpeed.pop(340), easing = Motion.Enter), initialScale = 0.94f) + fadeIn(tween(AnimSpeed.pop(240), easing = Motion.Enter)),
        exit = scaleOut(tween(AnimSpeed.pop(180), easing = Motion.Exit), targetScale = 0.96f) + fadeOut(tween(AnimSpeed.pop(180), easing = Motion.Exit)),
    ) {
        Box(
            Modifier.padding(8.dp).fillMaxSize().clip(RoundedCornerShape(12.dp))
                .background(Helio.glow.copy(alpha = 0.22f))
                .border(1.dp, Helio.glow.copy(alpha = 0.6f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("pop-up", style = T.small, color = Depth.text)
        }
    }
}
