package com.coffeelabs.monitor.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.BlackHoleLogic
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.HoleLook
import com.coffeelabs.monitor.ui.kit.Look2
import com.coffeelabs.monitor.ui.kit.ThemeSpeed
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

/**
 * 2.10.0: as Configurações viraram uma lista de itens e cada função tem a sua tela. O que era a seção FUNDO se dividiu:
 * a velocidade da troca foi para Fundos ([TrocaSettings]), o buraco negro ganhou a tela dele ([HoleSettings]) e as
 * aberturas se juntaram numa só ([IntroSettings]), que antes estavam em três seções. Tudo fica guardado só neste celular.
 */
@Composable
internal fun TrocaSettings() {
    val ctx = LocalContext.current
    Text("Velocidade da troca de fundo", style = T.bodyStrong, color = Depth.text)
    FundoPills(BlackHoleLogic.SPEEDS.map { it.label }, BlackHoleLogic.speedIndex(ThemeSpeed.ms)) { i -> ThemeSpeed.set(ctx, BlackHoleLogic.SPEEDS[i].ms) }
    val speed = BlackHoleLogic.SPEEDS[BlackHoleLogic.speedIndex(ThemeSpeed.ms)]
    Text("${speed.note} Vale para todos os fundos.", style = T.small, color = Depth.muted)
    SpeedPreview(speed.ms)
}

/** Configurações → Buraco negro: o estilo, a esfera orbitando e o disco vermelho no alerta. */
@Composable
internal fun HoleSettings() {
    val ctx = LocalContext.current
    Text("Estilo", style = T.bodyStrong, color = Depth.text)
    val styles = BlackHoleLogic.Style.values()
    FundoPills(styles.map { it.label }, HoleLook.style.ordinal) { i -> HoleLook.style = styles[i]; HoleLook.save(ctx) }
    Text(HoleLook.style.note, style = T.small, color = Depth.muted)
    FundoToggle("Esfera do Hélio orbitando", "A esfera dá a volta no buraco, e a luz dela também se curva.", HoleLook.orbit) { HoleLook.orbit = it; HoleLook.save(ctx) }
    FundoToggle("Disco vermelho no alerta", "Com risco no aparelho, o disco e a esfera ficam vermelhos. Desligada, o buraco some no alerta, como o espaço.", HoleLook.alertRed) { HoleLook.alertRed = it; HoleLook.save(ctx) }
}

/** Configurações → Visual 2.0 (2.0.0): liga, desliga e a resposta em balão. Desligar devolve o visual de antes, na hora. */
@Composable
internal fun Look2Settings() {
    val ctx = LocalContext.current
    FundoToggle("Visual 2.0", "Esfera e céus novos, chats em folha e painéis sólidos. Desligado, volta o visual de antes.", Look2.on) { Look2.setOn(ctx, it) }
    if (Look2.on) FundoToggle("Resposta em balão", "À noite, as respostas do Hélio voltam para o balão colorido. De dia elas já ficam em balão.", Look2.balloons) { Look2.setBalloons(ctx, it) }
}

/** Configurações → Aberturas: ligar a abertura do Hélio, escolher a longa e a velocidade dela, tudo no mesmo lugar. */
@Composable
internal fun IntroSettings() {
    val ctx = LocalContext.current
    val short = Look2.on && !Look2.longIntro
    FundoToggle(
        if (short) "Abertura do Hélio" else "Abertura do buraco negro",
        if (short) "Toda vez que o Hélio abre: a esfera acende e uma onda descobre a tela, em 1,4 s. Um toque pula."
        else "Toda vez que o Hélio abre (ao ligar ou ao voltar para ele): o buraco nasce, cresce e vira a tela do Hélio, em uns 4,5 s, com estrelas em paralaxe. Um toque pula.",
        HoleLook.intro,
    ) { HoleLook.intro = it; HoleLook.save(ctx) }
    if (Look2.on) FundoToggle("Abertura longa", "No lugar da abertura da esfera (1,4 s), a do buraco negro (4,5 s).", Look2.longIntro) { Look2.setLongIntro(ctx, it) }
    val part = com.coffeelabs.monitor.ui.kit.AnimSpeedLogic.Part.ABERTURA
    SpeedBar(
        title = "Velocidade da abertura", percent = com.coffeelabs.monitor.ui.kit.AnimSpeed.percent(part),
        onChange = { com.coffeelabs.monitor.ui.kit.AnimSpeed.set(ctx, part, it, save = false) },
        onDone = { com.coffeelabs.monitor.ui.kit.AnimSpeed.saveAll(ctx) },
    )
    Text(
        "0,5x leva metade do tempo; 2x, o dobro. A do buraco negro dura ${com.coffeelabs.monitor.ui.kit.AnimSpeedLogic.seconds(com.coffeelabs.monitor.ui.kit.AnimSpeed.intro(HoleIntroLogic.PLAY_MS))}.",
        style = T.small, color = Depth.muted,
    )
}

/** Botões lado a lado, um escolhido (para o leitor de tela, cada um é uma opção). */
@Composable
internal fun FundoPills(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, l ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) Helio.glow else Depth.muted.copy(alpha = 0.14f))
                    .border(1.dp, if (on) Helio.glow else Depth.muted.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                    .selectable(selected = on, role = Role.RadioButton) { onPick(i) }
                    .padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(l, style = if (on) T.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else T.small, color = if (on) Color.White else Depth.text, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun FundoToggle(title: String, note: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body, color = Depth.text)
            Text(note, style = T.small, color = Depth.muted)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = on, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = Helio.glow, checkedThumbColor = Helio.onGlow),
        )
    }
}

/** "Testar": um quadrinho que passa da noite para o buraco negro (e volta) na velocidade escolhida. */
@Composable
private fun SpeedPreview(ms: Int) {
    var flip by remember { mutableStateOf(false) }
    val k by animateFloatAsState(if (flip) 1f else 0f, tween(ms.coerceAtLeast(1)), label = "testeFundo")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF0B1030), Color(0xFF1B2A5E)))),
        ) {
            // degradê de duas cores só; o miolo preto do buraco é uma bolinha por cima
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = k }
                    .background(Brush.radialGradient(listOf(Color(0xFFFF963C), Color(0xFF28140A)))),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(22.dp).height(22.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black))
            }
            Text(if (flip) "buraco negro" else "noite", style = T.small, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        Spacer(Modifier.width(8.dp))
        PanelButton("Testar", strong = true) { flip = !flip }
    }
}
