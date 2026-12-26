package com.coffeelabs.monitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.ThemeSpeed
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.LookOrder
import com.coffeelabs.monitor.ui.theme.LookOrderNow
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.ThemeLook
import com.coffeelabs.monitor.ui.theme.Helio
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** As cores do quadradinho de cada visual (só para reconhecer na lista). */
private fun thumb(l: ThemeLook): Brush = when (l) {
    ThemeLook.DAY -> Brush.verticalGradient(listOf(Color(0xFF7EC3FF), Color(0xFFDCEFFF)))
    ThemeLook.DUSK -> Brush.verticalGradient(listOf(Color(0xFF5B3C8F), Color(0xFFF08A4B)))
    ThemeLook.NIGHT -> Brush.verticalGradient(listOf(Color(0xFF0B1030), Color(0xFF2A4C96)))
    ThemeLook.SPACE -> Brush.radialGradient(listOf(Color(0xFF3B5BD8), Color(0xFF0A0F2E)))
    ThemeLook.RAIN -> Brush.verticalGradient(listOf(Color(0xFF141B2C), Color(0xFF3A4A66)))
    ThemeLook.HOLE -> Brush.radialGradient(listOf(Color.Black, Color.Black, Color(0xFFFF9A3C), Color(0xFF3A1D6E)))
}

private fun note(l: ThemeLook): String = when (l) {
    ThemeLook.DAY -> "céu azul, chão claro"
    ThemeLook.DUSK -> "céu laranja e roxo"
    ThemeLook.NIGHT -> "horizonte e chão em grade"
    ThemeLook.SPACE -> "galáxia e planeta gigante"
    ThemeLook.RAIN -> "nuvens, chuva e trovões"
    ThemeLook.HOLE -> "disco, jatos e espiral"
}

/**
 * A tela do chat Fundos (1.88.0): a ordem do botão de visual. Setas sobem e descem, a chave pula (ficam pelo menos
 * dois ligados), "Testar a ordem" toca o botão de visual uma volta inteira e "Voltar ao padrão" desfaz tudo.
 */
@Composable
fun FundosPanel(
    modifier: Modifier = Modifier,
    title: String = "Fundos",
    /** O visual de agora (para destacar na lista). */
    current: ThemeLook,
    /** Um toque no botão de visual (o mesmo da barra de comandos). */
    onTheme: () -> Unit,
) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val s = LookOrderNow.state
    var testing by remember { mutableStateOf<Job?>(null) }
    val next = LookOrder.next(current, s)

    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "fundos", title, "a ordem do botão de visual", big = current.label, sub = "Próximo: ${next.label}",
            oldStatus = "agora: ${current.label} · próximo: ${next.label}",
        )
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(20.dp)).background(p.text.copy(alpha = 0.05f)).border(1.dp, p.text.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                .padding(8.dp),
        ) {
            var n = 0
            s.order.forEachIndexed { i, l ->
                val on = l !in s.off
                if (on) n++
                val here = l == current
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (here) Helio.glow.copy(alpha = 0.16f) else Color.Transparent)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (on) "$n" else "–", style = T.small, color = p.muted, modifier = Modifier.width(18.dp))
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(thumb(l)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(l.label + if (here) " · agora" else "", style = T.body, color = if (on) p.text else p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (on) note(l) else "pulado", style = T.small, color = p.muted, maxLines = 1)
                    }
                    FundoArrow(up = true, enabled = i > 0, label = "subir ${l.label}") { LookOrderNow.set(LookOrder.move(s, l, -1)) }
                    FundoArrow(up = false, enabled = i < s.order.size - 1, label = "descer ${l.label}") { LookOrderNow.set(LookOrder.move(s, l, 1)) }
                    Switch(
                        checked = on,
                        onCheckedChange = { want -> LookOrderNow.set(LookOrder.setOn(s, l, want)) },
                        enabled = !on || s.on.size > LookOrder.MIN_ON,
                        colors = SwitchDefaults.colors(checkedTrackColor = Helio.glow, checkedThumbColor = Helio.onGlow),
                        modifier = Modifier.semantics { contentDescription = (if (on) "pular " else "usar ") + l.label },
                    )
                }
            }
        }
        Text(LookOrder.describe(s), style = T.small, color = p.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton(if (testing != null) "Parar o teste" else "Testar a ordem", Modifier.weight(1f), strong = true) {
                val job = testing
                if (job != null) { job.cancel(); testing = null; return@PanelButton }
                // uma volta inteira no botão de visual, no ritmo da troca escolhido, e volta para onde estava
                testing = scope.launch {
                    repeat(LookOrderNow.state.on.size.coerceAtLeast(1)) {
                        onTheme()
                        delay(ThemeSpeed.ms.toLong() + 1_400L)
                    }
                    testing = null
                }
            }
            PanelButton("Voltar ao padrão", Modifier.weight(1f)) { LookOrderNow.set(LookOrder.State()) }
        }
    }
}

@Composable
private fun FundoArrow(up: Boolean, enabled: Boolean, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(width = 36.dp, height = 48.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val c = (if (enabled) p.text else p.muted.copy(alpha = 0.35f))
            val st = 2.dp.toPx()
            val w = size.width
            val h = size.height
            val (y0, y1) = if (up) h * 0.7f to h * 0.3f else h * 0.3f to h * 0.7f
            drawLine(c, Offset(w * 0.15f, y0), Offset(w * 0.5f, y1), st, StrokeCap.Round)
            drawLine(c, Offset(w * 0.5f, y1), Offset(w * 0.85f, y0), st, StrokeCap.Round)
        }
    }
}
