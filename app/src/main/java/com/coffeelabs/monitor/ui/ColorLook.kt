package com.coffeelabs.monitor.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

/**
 * As cores que você escolheu (2.8.0): a dos balões do Hélio e a da barra de chats. E se o Hélio fica embaixo, perto da
 * barra de escrever, também com o celular fechado. Fica guardado só neste celular (preferências "ui"); nada disso
 * mexe em proteção nenhuma.
 */
object ColorLook {
    var balloon by mutableStateOf(ColorLogic.Balloon.DOURADO)
        private set
    var bar by mutableStateOf(ColorLogic.Bar.GRAFITE)
        private set
    var lowClosed by mutableStateOf(false)
        private set

    /** A fala do Hélio com o pop-up de cores aberto (pelo número dela); null = fechado. */
    var pop by mutableStateOf<Long?>(null)

    /** O pop-up de cores da barra de chats está aberto? */
    var barPop by mutableStateOf(false)

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        balloon = ColorLogic.balloonOf(p.getString("cor_baloes", null))
        bar = ColorLogic.barOf(p.getString("cor_barra", null))
        lowClosed = p.getBoolean("helio_embaixo_fechado", false)
    }

    fun pickBalloon(ctx: Context, v: ColorLogic.Balloon) { balloon = v; prefs(ctx).edit().putString("cor_baloes", v.key).apply() }
    fun pickBar(ctx: Context, v: ColorLogic.Bar) { bar = v; prefs(ctx).edit().putString("cor_barra", v.key).apply() }
    fun pickLowClosed(ctx: Context, v: Boolean) { lowClosed = v; prefs(ctx).edit().putBoolean("helio_embaixo_fechado", v).apply() }

    /** Fundo da barra e da lista de chats. */
    val barBg: Color get() = Color(bar.bg)

    /** 2.9.0: a cor única dos ícones dos chats e a cor oposta do chat aberto (as duas seguem a cor da barra). */
    val iconBg: Color get() = Color(bar.icon)
    val pickBg: Color get() = Color(bar.pick)

    /** Cor do balão da fala do Hélio que está na posição [order] entre as falas dele. */
    fun tint(order: Int?): Color = Color(ColorLogic.tint(balloon, order ?: 0))
}

private val Ring = Color(0xFFFFD9A0)
private val RingOff = Color(0xFF3A4258)
private val multiBrush: Brush by lazy {
    val c = ColorLogic.cycle.map { Color(it.argb) }
    Brush.sweepGradient(c + c.first())
}

/** Uma amostra redonda (44 dp de toque). [ring] = anel colorido por dentro (amostras da barra, que são quase pretas). */
@Composable
private fun ColorDot(name: String, picked: Boolean, fill: Brush, ring: Color?, onPick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).border(2.dp, if (picked) Ring else RingOff, CircleShape)
            .selectable(selected = picked, role = Role.RadioButton, onClick = onPick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(fill).then(if (ring != null) Modifier.border(4.dp, ring, CircleShape) else Modifier))
    }
}

/** As oito cores dos balões. Tocar já vale (e fica guardado). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BalloonDots(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    FlowRow(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ColorLogic.Balloon.values().forEach { b ->
            ColorDot(b.title, ColorLook.balloon == b, if (b == ColorLogic.Balloon.MULTI) multiBrush else SolidColor(Color(b.argb)), null) { ColorLook.pickBalloon(ctx, b) }
        }
    }
}

/** As sete cores da barra de chats. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BarDots(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    FlowRow(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ColorLogic.Bar.values().forEach { b ->
            ColorDot(b.title, ColorLook.bar == b, SolidColor(Color(b.bg)), Color(b.tone)) { ColorLook.pickBar(ctx, b) }
        }
    }
}

/** Configurações → Cor dos balões (2.10.0: cada função na sua tela). */
@Composable
internal fun BalloonSettings() {
    Text(ColorLogic.balloonNote(ColorLook.balloon), style = T.small, color = Depth.muted)
    BalloonDots()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Tudo tranquilo por aqui.", "Foram 3 varreduras hoje.", "O firewall segue ligado.").forEachIndexed { i, s ->
            Text(
                s, style = T.small, color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(ColorLook.tint(i)).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
    Text("Também dá para mudar na própria tela: toque num balão do Hélio.", style = T.small, color = Depth.muted)
}

/** Configurações → Cor da barra de chats. */
@Composable
internal fun BarSettings() {
    Text(ColorLogic.barNote(ColorLook.bar), style = T.small, color = Depth.muted)
    BarDots()
    Text("Os ícones dos chats ficam todos numa cor só; o chat aberto fica na cor oposta, para você saber onde está.", style = T.small, color = Depth.muted)
    Text("Também dá para mudar pela paleta no alto da barra de chats (com o Fold aberto).", style = T.small, color = Depth.muted)
}

/** Configurações → Lugar do Hélio: embaixo, perto da barra de escrever, também com o celular fechado. */
@Composable
internal fun HelioPlaceSettings() {
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().toggleable(value = ColorLook.lowClosed, role = Role.Switch) { ColorLook.pickLowClosed(ctx, it) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Hélio embaixo com o celular fechado", style = T.body, color = Depth.text)
            Text("Com o Fold aberto ele já fica embaixo, perto do teclado, e as falas saem dele. Ligue para ficar assim também na tela fechada.", style = T.small, color = Depth.muted)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = ColorLook.lowClosed, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Helio.glow, checkedThumbColor = Helio.onGlow))
    }
}
