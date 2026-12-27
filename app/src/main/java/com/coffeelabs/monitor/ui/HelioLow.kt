package com.coffeelabs.monitor.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.assistant.Persona
import com.coffeelabs.monitor.ui.kit.Bullet
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.InterFamily
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Helio

/** O Hélio embaixo (2.8.0): o que a camada dele ([HelioDock]) conta para a conversa. */
object TalkLow {
    /** Altura (px) do cartão de avisos aberto logo acima do Hélio (0 = fechado): a conversa sobe para ele caber. */
    var lift by mutableFloatStateOf(0f)
    /** 2.9.1: o quanto a conversa já subiu de fato (o [lift] animado), em px: a fila de cartões usa para não ser cortada. */
    var liftShown by mutableFloatStateOf(0f)

    // 2.9.0: o card do Hélio, primeiro da fila "Agora" (estado e avisos). Só situação: quantos, nunca o texto.
    /** Avisos que você ainda não viu, o total, e se algum dos novos é de risco. */
    var fresh by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var risk by mutableStateOf(false)
    /** As memórias estão trancadas: o card não conta os avisos. */
    var locked by mutableStateOf(false)
    /** O pop-up de avisos está aberto. */
    var notesOpen by mutableStateOf(false)
    var thinking by mutableStateOf(false)
    var download by mutableStateOf<String?>(null)
    /** Toques no card: a camada do Hélio abre (ou fecha) os avisos a cada toque. */
    var cardTaps by mutableIntStateOf(0)
    /** Onde o card está na tela: o pop-up de avisos abre encostado nele. */
    var cardAt by mutableStateOf(Rect.Zero)
}

/** Com o Hélio embaixo, o alto da conversa fica livre: só o voltar, quando existe. */
@Composable
internal fun LowTop(onBack: (() -> Unit)?) {
    if (onBack != null) Box(Modifier.padding(start = 12.dp, top = 6.dp)) { IconBubble(Ic.back, "Voltar", onClick = onBack) }
}

/**
 * O lugar do Hélio embaixo, logo acima da barra de escrever (2.8.0), com o nome do chat e o estado dele numa pílula ao
 * lado. Como a barra sobe com o teclado, ele sobe junto, e encolhe para sobrar espaço para as falas; teclado fechado,
 * desce e cresce de novo. Aqui fica só o lugar: quem desenha o Hélio é o [HelioDock], por cima da tela.
 * [download] = "modelo · 40%" enquanto um modelo baixa.
 */
@Composable
internal fun LowHelioRow(
    title: String, thinking: Boolean, download: String?, typing: Boolean, onOrb: (Offset) -> Unit, onScale: (Float) -> Unit,
    /** 2.9.0: a fila de cartões está na tela: o estado mora no card do Hélio, e os pedidos prontos ([asks]) ficam aqui, ao lado dele. */
    side: Boolean = false, asks: ((String) -> Unit)? = null,
) {
    val p = LocalPalette.current
    val open by animateFloatAsState(if (typing) 0f else 1f, tween(450, easing = FastOutSlowInEasing), label = "helioEmbaixo")
    val scale = TalkLayout.lowScale(open)
    SideEffect { onScale(scale); TalkLow.thinking = thinking; TalkLow.download = download }
    val lift by animateDpAsState(with(LocalDensity.current) { TalkLow.lift.toDp() }, tween(280, easing = FastOutSlowInEasing), label = "avisosAbremEspaco")
    val liftPx = with(LocalDensity.current) { lift.toPx() }
    SideEffect { TalkLow.liftShown = liftPx }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { TalkLow.liftShown = 0f } }
    Column(Modifier.fillMaxWidth()) {
        if (lift > 0.dp) Spacer(Modifier.height(lift))
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = TalkLayout.helioBoxWidth(scale).dp, height = TalkLayout.helioBoxHeight(scale).dp)
                    .onGloballyPositioned { onOrb(it.boundsInRoot().center) },
            )
            val watching = !Helio.alarm && Helio.mood.mood == Persona.Mood.WATCH
            val quiet = MinimalLook.has(MinimalLogic.Part.QUIET_STATUS) && !thinking && !Helio.alarm && download == null
            if (side) { if (asks != null) NowAsks(Modifier.weight(1f), asks) } else Row(
                Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(Color(0xD60E0C16)).padding(horizontal = 14.dp).semantics(mergeDescendants = true) { },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp, color = Color.White),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp),
                )
                Bullet(if (thinking) Helio.glow else if (Helio.alarm) p.bad else if (watching) Helio.glow else p.good, 7.dp)
                if (!quiet) Text(
                    download ?: if (thinking) "pensando…" else if (Helio.alarm) "atenção: aparelho em risco" else Persona.label(Helio.mood),
                    style = TextStyle(fontFamily = InterFamily, fontSize = 14.sp, lineHeight = 20.sp, color = if (Helio.alarm && !thinking) Color(0xFFFF8F86) else Color(0xFFDFE4F0)),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
