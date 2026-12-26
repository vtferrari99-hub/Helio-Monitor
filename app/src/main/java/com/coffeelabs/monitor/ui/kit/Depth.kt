package com.coffeelabs.monitor.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Visual 1.0.0 da lista de chats, das lembranças e dos pop-ups: fundo preto, peças em cinza escuro
 * com volume (luz em cima, sombra embaixo), como no canvas do rebranding.
 */
object Depth {
    // 1.36.0: no modo claro (dia) as mesmas peças ficam claras: painel quase branco, linhas em branco e cinza-azulado,
    // botão principal em azul-marinho. À noite e no anoitecer seguem pretas e cinza-escuras.
    private val night get() = com.coffeelabs.monitor.ui.theme.ThemeNow.night
    private fun pick(dark: Long, light: Long) = Color(if (night) dark else light)

    /** Fundo do painel (quase preto; de dia, quase branco). */
    val panel get() = pick(0xFF050506, 0xFFF6F9FE)
    val panelEdge get() = pick(0xFF2A2B30, 0xFFC8D3E3)
    /** Linha da lista: degradê com volume. */
    val rowTop get() = pick(0xFF2A2B31, 0xFFFFFFFF)
    val rowBottom get() = pick(0xFF1B1C20, 0xFFE8EEF7)
    val rowEdge get() = pick(0xFF34363C, 0xFFC5D0E0)
    /** Linha aberta (o chat em que você está): destacada. */
    val openTop get() = pick(0xFF3C3E46, 0xFFDCE9FF)
    val openBottom get() = pick(0xFF26272C, 0xFFC3D8FB)
    val openEdge get() = pick(0xFF6E7078, 0xFF5E8FDD)
    /** Botão redondo / botão comum. */
    val keyTop get() = pick(0xFF33353B, 0xFFFFFFFF)
    val keyBottom get() = pick(0xFF202126, 0xFFE2E9F3)
    val keyEdge get() = pick(0xFF3A3C42, 0xFFBFCBDC)
    /** Botão principal (prata à noite; azul-marinho de dia). */
    val strongTop get() = pick(0xFFECEDF0, 0xFF2A3B5C)
    val strongBottom get() = pick(0xFFB9BBC2, 0xFF141F36)
    val strongEdge get() = pick(0xFFF4F5F7, 0xFF0F1930)
    val strongText get() = pick(0xFF101114, 0xFFFFFFFF)
    /** Campo de escrever: afundado. */
    val well get() = pick(0xFF0E0F11, 0xFFEDF1F7)
    val text get() = pick(0xFFEEF2F7, 0xFF10151C)
    val muted get() = pick(0xFFB4B7C0, 0xFF47515E)
    val danger get() = pick(0xFFFF8A8A, 0xFFB3261E)
    /** Cor das sombras das peças (de dia, azulada e bem mais leve). */
    val shade get() = pick(0xFF000000, 0xFF1D3A70)
    /** Força da luz na quina de cima, da sombra na base e da sombra de dentro do campo. */
    val bevelLight get() = if (night) 0.10f else 0.90f
    val bevelDark get() = if (night) 0.40f else 0.10f
    val wellShade get() = if (night) 0.55f else 0.12f
}

/** Brilho fino no alto da peça (a "quina" que pega luz) e sombra na base: é o que dá volume. */
private fun Modifier.bevel(): Modifier = drawWithContent {
    drawContent()
    val h = 1.dp.toPx()
    drawRect(Color.White.copy(alpha = Depth.bevelLight), topLeft = Offset(size.width * 0.06f, 0f), size = androidx.compose.ui.geometry.Size(size.width * 0.88f, h))
    drawRect(Color.Black.copy(alpha = Depth.bevelDark), topLeft = Offset(size.width * 0.04f, size.height - 2 * h), size = androidx.compose.ui.geometry.Size(size.width * 0.92f, 2 * h))
}

/** Painel do pop-up / da lista: preto, borda discreta e sombra funda. */
fun Modifier.depthPanel(shape: Shape): Modifier = this
    .shadow(30.dp, shape, ambientColor = Depth.shade, spotColor = Depth.shade)
    .clip(shape)
    .background(Depth.panel)
    .border(1.dp, Depth.panelEdge, shape)

/** Linha da lista (chat, aba, lembrança). [open] = a que está aberta: mais clara e mais alta. */
fun Modifier.depthRow(shape: Shape, open: Boolean = false): Modifier = if (PanelLook.on) this
    // 2.1.0: num painel, chapada; a aberta ganha a cor do chat
    .clip(shape)
    .background(if (open) PanelLook.accent.copy(alpha = 0.20f) else Depth.text.copy(alpha = 0.06f))
    .border(1.dp, if (open) PanelLook.accent.copy(alpha = 0.45f) else Depth.text.copy(alpha = 0.08f), shape)
else this
    .shadow(if (open) 12.dp else 8.dp, shape, ambientColor = Depth.shade, spotColor = Depth.shade)
    .clip(shape)
    .background(Brush.verticalGradient(if (open) listOf(Depth.openTop, Depth.openBottom) else listOf(Depth.rowTop, Depth.rowBottom)))
    .border(1.dp, if (open) Depth.openEdge else Depth.rowEdge, shape)
    .bevel()

/** Botão (redondo ou comprido). [strong] = o principal, em prata. */
fun Modifier.depthKey(shape: Shape, strong: Boolean = false): Modifier = if (PanelLook.on && !strong) this
    .clip(shape)
    .background(Depth.text.copy(alpha = 0.07f))
    .border(1.dp, Depth.text.copy(alpha = 0.08f), shape)
else this
    .shadow(4.dp, shape, ambientColor = Depth.shade, spotColor = Depth.shade)
    .clip(shape)
    .background(Brush.verticalGradient(if (strong) listOf(Depth.strongTop, Depth.strongBottom) else listOf(Depth.keyTop, Depth.keyBottom)))
    .border(1.dp, if (strong) Depth.strongEdge else Depth.keyEdge, shape)
    .bevel()

/** Campo de escrever: afundado no painel. */
fun Modifier.depthWell(shape: Shape): Modifier = this
    .clip(shape)
    .background(Depth.well)
    .border(1.dp, Depth.rowEdge, shape)
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = Depth.wellShade), Color.Transparent), endY = 5.dp.toPx()))
    }
