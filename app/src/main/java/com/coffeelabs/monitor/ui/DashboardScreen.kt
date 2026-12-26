package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.kit.softShadow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.data.BatteryInfo
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.ui.kit.CoreBars
import com.coffeelabs.monitor.ui.kit.GlassCard
import com.coffeelabs.monitor.ui.kit.Meter
import com.coffeelabs.monitor.ui.kit.NoticeCard
import com.coffeelabs.monitor.ui.kit.RingGauge
import com.coffeelabs.monitor.ui.kit.Tag
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.kit.rise
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.util.Fmt
import com.coffeelabs.monitor.util.HOUR
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.abs

@Composable
fun DashboardScreen(
    vm: MonitorViewModel,
    onRequestNotifications: () -> Unit,
    onOpenTab: (Int) -> Unit,
    onOpenCleaner: () -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val snap by vm.live.collectAsState()
    val perms by vm.perms.collectAsState()
    val report by vm.report.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val drain by vm.drain.collectAsState()
    val dark by vm.dark.collectAsState()
    val clean by vm.clean.collectAsState()
    val s = snap

    val highs = report?.counts?.get(Severity.HIGH) ?: 0
    val mediums = report?.counts?.get(Severity.MEDIUM) ?: 0
    val alertLine = when {
        report == null -> "Analisando o aparelho…" to p.muted
        highs > 0 -> "$highs ${if (highs == 1) "alerta precisa" else "alertas precisam"} da sua atenção" to p.warnText
        mediums > 0 -> "Alguns pontos para revisar" to p.warnText
        else -> "Tudo sob controle" to p.goodText
    }

    LazyColumn(contentPadding = screenPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            ScreenHeader(
                title = greeting(),
                eyebrow = s?.device?.let { "${it.manufacturer} ${it.model} · ao vivo" } ?: "Ao vivo",
                subtitle = alertLine.first,
                subtitleColor = alertLine.second,
                trailing = { ThemeToggle(dark = dark, onToggle = vm::toggleTheme) },
            )
        }
        if (!perms.usageAccess) {
            item {
                NoticeCard(
                    "Libere o acesso ao uso",
                    "Necessário para tempo de tela, dados e tamanho por app. Ache \"Hélio\" na lista e ative.",
                    "Abrir configuração",
                ) { Actions.usageAccess(ctx) }
            }
        }
        if (!perms.notifications) {
            item {
                NoticeCard(
                    "Ative as notificações",
                    "Para receber alertas de calor, apps novos e acessos sensíveis.",
                    "Permitir",
                    onRequestNotifications,
                )
            }
        }
        if (s == null) {
            item { Text("Lendo sensores…", style = T.body, color = p.muted, modifier = Modifier.padding(24.dp)) }
        } else {
            item { HeroBattery(s.battery, drain, Modifier.rise(0)) }
            item {
                Row(Modifier.rise(1), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetricTile("Memória RAM", "${(s.memory.usedFraction * 100).toInt()}%", Modifier.weight(1f)) {
                        Meter(s.memory.usedFraction, listOf(p.good, p.info))
                        Text("${Fmt.bytes(s.memory.usedBytes)} de ${Fmt.bytes(s.memory.totalBytes)}", style = T.tiny, color = p.muted)
                    }
                    val st = s.storage
                    MetricTile("Armazenamento", "${(st.usedFraction * 100).toInt()}%", Modifier.weight(1f)) {
                        Meter(st.usedFraction, if (st.usedFraction >= 0.75f) listOf(p.warn, p.accent) else listOf(p.good, p.info))
                        Text("${Fmt.bytes(st.freeBytes)} livres", style = T.tiny, color = p.muted)
                    }
                }
            }
            item {
                Row(Modifier.rise(2), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetricTile("Rede · ${s.network.type}", null, Modifier.weight(1f)) {
                        Text("↓ ${Fmt.speed(s.rxBytesPerSec)}", style = T.title, color = p.text, maxLines = 1)
                        Text("↑ ${Fmt.speed(s.txBytesPerSec)}", style = T.small, color = p.muted, maxLines = 1)
                        Text(
                            listOfNotNull(s.network.signalDbm?.let { "$it dBm" }, if (s.network.vpn) "VPN ativa" else "VPN inativa").joinToString(" · "),
                            style = T.tiny,
                            color = p.muted,
                        )
                    }
                    MetricTile("Processador", null, Modifier.weight(1f)) {
                        val max = s.cpu.maxFreqMhz ?: 3000
                        val loads = s.cpu.currentFreqsMhz.map { f -> (f ?: (max / 5)).toFloat() / max }
                        CoreBars(loads.ifEmpty { List(8) { 0.2f } })
                        val head = s.thermal.headroom?.let { " · ${(it * 100).toInt()}% da margem" } ?: ""
                        Text("Térmico ${s.thermal.status.lowercase()}$head", style = T.tiny, color = p.muted, maxLines = 1)
                    }
                }
            }
            item {
                val r = report
                val c = when {
                    r == null -> p.muted
                    r.score >= 80 -> p.good
                    r.score >= 50 -> p.warn
                    else -> p.bad
                }
                StripCard(
                    icon = { GlowIcon(Ic.shieldAlert, c) },
                    title = if (r == null || scanning) "Segurança · analisando…" else "Segurança ${r.score}/100",
                    subtitle = r?.let {
                        listOfNotNull(
                            it.counts[Severity.HIGH]?.takeIf { n -> n > 0 }?.let { n -> "$n grave" },
                            it.counts[Severity.MEDIUM]?.takeIf { n -> n > 0 }?.let { n -> "$n médio" },
                            it.counts[Severity.LOW]?.takeIf { n -> n > 0 }?.let { n -> "$n baixo" },
                        ).joinToString(" · ").ifEmpty { "Nada encontrado" }
                    } ?: "Procurando acessos sensíveis",
                    modifier = Modifier.rise(3),
                ) { onOpenTab(2) }
            }
            item {
                val res = clean.result
                StripCard(
                    icon = { GlowIcon(Ic.copy, p.accentText) },
                    title = "Limpeza de arquivos",
                    subtitle = if (res != null) {
                        "Duplicados ${Fmt.bytes(res.dupBytes)} · 6+ meses ${Fmt.bytes(res.oldBytes)}"
                    } else {
                        "Ache duplicados e arquivos parados há 6+ meses"
                    },
                    modifier = Modifier.rise(4),
                    onClick = onOpenCleaner,
                )
            }
            item {
                val d = s.device
                GlassCard(Modifier.rise(5), padding = 14.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Tag("Android ${d.androidVersion}", p.text, p.chip)
                        d.patchAgeDays?.let {
                            Tag("Patch há $it dias", if (it > 90) p.warnText else p.text, if (it > 90) p.warn.copy(alpha = 0.15f) else p.chip)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tag("Ligado há ${Fmt.duration(d.uptimeMs)}", p.text, p.chip)
                        Tag(
                            if (d.screenLockSecure) "Bloqueio de tela ativo" else "SEM bloqueio de tela",
                            if (d.screenLockSecure) p.goodText else p.badText,
                            (if (d.screenLockSecure) p.good else p.bad).copy(alpha = 0.14f),
                        )
                    }
                }
            }
            item {
                Text(
                    "Hélio · by CoffeeLabs",
                    style = T.tiny,
                    color = p.faint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        }
    }
}

private fun greeting(): String {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..11 -> "Bom dia"
        in 12..17 -> "Boa tarde"
        else -> "Boa noite"
    }
}

/** Botão sol/lua: o botão gira e as cores do app fazem a transição de amanhecer/anoitecer. */
@Composable
private fun ThemeToggle(dark: Boolean, onToggle: () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val spin = remember { Animatable(0f) }
    val knob by animateFloatAsState(if (dark) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = 260f), label = "knob")
    Box(
        Modifier
            .pressable(label = if (dark) "Mudar para o tema claro" else "Mudar para o tema escuro") {
                onToggle()
                scope.launch {
                    spin.snapTo(0f)
                    spin.animateTo(360f, tween(900))
                }
            }
            .glass(p, RoundedCornerShape(22.dp), elevation = 10.dp)
            .padding(4.dp)
            .size(width = 76.dp, height = 36.dp),
    ) {
        Box(
            Modifier
                .offset(x = 40.dp * knob)
                .size(36.dp)
                .shadow(8.dp, CircleShape, ambientColor = p.accent, spotColor = p.accent)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            androidx.compose.ui.graphics.lerp(Color(0xFF9BD1FF), Color(0xFF26303D), knob),
                            androidx.compose.ui.graphics.lerp(Color(0xFF2F7BEA), Color(0xFF12161D), knob),
                        ),
                    ),
                ),
        )
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Ic.sun,
                    contentDescription = null,
                    tint = androidx.compose.ui.graphics.lerp(Color.White, p.muted, knob),
                    modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = spin.value },
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Ic.moon,
                    contentDescription = null,
                    tint = androidx.compose.ui.graphics.lerp(p.muted, Color(0xFFCFE3FF), knob),
                    modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = spin.value },
                )
            }
        }
    }
}

@Composable
private fun HeroBattery(b: BatteryInfo, drain: Double?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val color = when {
        b.level <= 15 -> p.bad
        b.level <= 30 -> p.warn
        else -> p.good
    }
    val shown by animateIntAsState(b.level, tween(700), label = "nivel")
    Box(
        modifier.graphicsLayer {
            rotationX = 6f
            transformOrigin = TransformOrigin(0.5f, 1f)
            cameraDistance = 16f * density
        },
    ) {
        GlassCard(radius = 28.dp, padding = 18.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RingGauge(b.level / 100f, color, 148.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$shown%", style = T.hero, color = p.text)
                        Text(if (b.charging) "carregando" else "bateria", style = T.tiny, color = p.muted)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val autonomy = when {
                        b.charging && b.chargeTimeRemainingMs != null -> Fmt.duration(b.chargeTimeRemainingMs) to "até completar"
                        b.charging -> "Na tomada" to b.plugged.lowercase()
                        drain != null && drain > 0.05 -> Fmt.duration((b.level / drain * HOUR).toLong()) to "de autonomia estimada"
                        else -> "—" to "autonomia após algumas horas de histórico"
                    }
                    Column {
                        Text(autonomy.first, style = T.title, color = p.text)
                        Text(autonomy.second, style = T.small, color = p.muted)
                    }
                    Column {
                        Text(b.powerW?.let { "${Fmt.dec(it, 2)} W" } ?: "—", style = T.bodyStrong, color = p.text)
                        Text(
                            b.currentMa?.let { "${abs(it)} mA ${if (it >= 0) "entrando" else "saindo"}" } ?: "corrente indisponível",
                            style = T.small,
                            color = p.muted,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val hot = b.temperatureC >= 40
                        Tag("${Fmt.dec(b.temperatureC)} °C", if (hot) p.warnText else p.goodText, (if (hot) p.warn else p.good).copy(alpha = 0.14f))
                        Tag(
                            "Saúde ${b.health.lowercase()}" + (b.cycleCount?.let { " · $it ciclos" } ?: ""),
                            if (b.healthGood) p.text else p.badText,
                            p.chip,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    GlassCard(modifier, padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(label, style = T.small, color = p.muted, maxLines = 1)
            if (value != null) Text(value, style = T.number, color = p.text)
            content()
        }
    }
}

@Composable
private fun StripCard(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    GlassCard(modifier, padding = 14.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.bodyStrong, color = p.text)
                Text(subtitle, style = T.small, color = p.muted, maxLines = 1)
            }
            Icon(Ic.chevron, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun GlowIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val shape = RoundedCornerShape(size * 0.32f)
    Box(
        Modifier
            .size(size)
            .softShadow(shape, 14.dp, color, 0.35f)
            .clip(shape)
            .background(Brush.radialGradient(listOf(color.copy(alpha = 0.34f), color.copy(alpha = 0.08f))))
            .border(1.dp, color.copy(alpha = 0.25f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.5f))
    }
}
