package com.coffeelabs.monitor.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Palette
import com.coffeelabs.monitor.ui.theme.T

/**
 * 1.103.0: o estilo padrão do Hélio, "Camadas". Três camadas, cada uma com uma aparência só:
 *
 * 1. Cena: o fundo vivo (dia, noite, espaço, chuva, buraco negro). Fica no chat principal, a casa do Hélio.
 * 2. Folha: painéis e configurações abrem como folhas sólidas por cima da cena ([sheet]).
 * 3. O que flutua: barra de escrever, dock, HelioBar, pop-ups e as pílulas da conversa ficam em vidro ([floating]).
 *
 * Cantos em 3 tamanhos ([Corner]) e espaços em 4 medidas ([Space]). Nenhuma função muda: é só a aparência.
 * As telas passam para este padrão uma de cada vez; esta primeira parte cobre o chat principal e a barra de escrever.
 */
object Corner {
    /** Peças pequenas: pílulas de resposta, links de voltar, chips. */
    val s: Dp = 12.dp
    /** Cartões e linhas de lista. */
    val m: Dp = 16.dp
    /** Folhas, balões da conversa e cartões grandes. */
    val l: Dp = 24.dp

    val S: Shape = RoundedCornerShape(s)
    val M: Shape = RoundedCornerShape(m)
    val L: Shape = RoundedCornerShape(l)
    /** Ponta redonda inteira (campo de escrever, botão "voltar para o fim"). */
    val Pill: Shape = RoundedCornerShape(50)
    /** Pontinha dos balões da conversa, do lado de quem fala. */
    val tail: Dp = 6.dp
    /** Seu balão: a pontinha fica embaixo, à direita. */
    val Mine: Shape = RoundedCornerShape(l, l, tail, l)
    /** Balão do Hélio: a pontinha fica embaixo, à esquerda. */
    val Reply: Shape = RoundedCornerShape(l, l, l, tail)
}

object Space {
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 16.dp
    val l: Dp = 24.dp
}

/** Camada 2, a folha: sólida, sem vidro e sem sombra, com uma linha fina na borda. */
fun Modifier.sheet(shape: Shape = Corner.L): Modifier = this
    .clip(shape)
    .background(Depth.panel)
    .border(1.dp, Depth.panelEdge, shape)

/** Fundo da folha sem forma, para faixas que vão de ponta a ponta (a faixa de chat embaixo dos painéis). */
fun Modifier.sheetBand(): Modifier = this.background(Depth.panel)

/** Camada 3, o que flutua: o vidro de sempre, com sombra baixa. */
fun Modifier.floating(p: Palette, shape: Shape = Corner.S, elevation: Dp = 2.dp): Modifier =
    this.glass(p, shape, elevation)

/**
 * Link de voltar ("↩ Voltar para a Wallet"), igual em todos os chats que abrem a conversa por cima de um painel.
 * Altura mínima de 44 dp para o dedo.
 */
@Composable
fun BackLink(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Text(
        "↩ $label",
        style = T.small,
        color = p.muted,
        modifier = modifier
            .padding(horizontal = Space.m)
            .heightIn(min = 44.dp)
            .clip(Corner.S)
            .pressable(label = label, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    )
}
