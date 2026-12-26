package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.data.EventRow
import com.coffeelabs.monitor.ui.kit.AreaChart
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.GlassCard
import com.coffeelabs.monitor.ui.kit.Pill
import com.coffeelabs.monitor.ui.kit.SectionTitle
import com.coffeelabs.monitor.ui.kit.SeverityDot
import com.coffeelabs.monitor.ui.kit.rise
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.util.Fmt
import kotlin.math.ceil
import kotlin.math.floor

@Composable
fun HistoryScreen(vm: MonitorViewModel) {
    val p = LocalPalette.current
    val h by vm.history.collectAsState()
    LaunchedEffect(Unit) { vm.loadHistory() }
    val data = h

    LazyColumn(contentPadding = screenPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader(
                title = "Histórico",
                subtitle = "Uma amostra a cada ~15 min · guardado por 30 dias",
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("24 h", data?.rangeHours != 168) { vm.loadHistory(24) }
                Pill("7 dias", data?.rangeHours == 168) { vm.loadHistory(168) }
                Spacer(Modifier.weight(1f))
                GhostButton("Coletar agora") { vm.sampleNow() }
            }
        }
        if (data == null) {
            item { Text("Carregando…", style = T.body, color = p.muted, modifier = Modifier.padding(16.dp)) }
        } else {
            val samples = data.samples
            if (samples.size < 2) {
                item {
                    GlassCard {
                        Text("Coletando dados", style = T.bodyStrong, color = p.text)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "O monitor grava uma amostra a cada ~15 minutos. Volte em algumas horas para ver os gráficos. Para coletas pontuais, isente o Hélio da otimização de bateria (aba Otimizar).",
                            style = T.small,
                            color = p.muted,
                        )
                    }
                }
            } else {
                item {
                    Column(Modifier.rise(0), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Stat("Consumo médio", data.drainPerHour?.let { "${Fmt.dec(it)} %/h" } ?: "—", Modifier.weight(1f))
                            Stat("Autonomia agora", data.estRemainingMs?.let { Fmt.duration(it) } ?: "—", Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Stat("Temperatura máx.", data.maxTemp?.let { "${Fmt.dec(it)} °C" } ?: "—", Modifier.weight(1f))
                            Stat("RAM média", data.avgRamPct?.let { "${Fmt.dec(it, 0)}%" } ?: "—", Modifier.weight(1f))
                        }
                    }
                }
                item {
                    Chart("Bateria", samples.map { it.battery.toFloat() }, 0f, 100f, p.good, Modifier.rise(1)) { "${it.toInt()}%" }
                }
                item {
                    val temps = samples.map { it.tempC.toFloat() }
                    val lo = floor((temps.minOrNull() ?: 20f) - 1f)
                    val hi = ceil((temps.maxOrNull() ?: 40f) + 1f)
                    Chart("Temperatura", temps, lo, hi, p.warn, Modifier.rise(2)) { "${Fmt.dec(it.toDouble())} °C" }
                }
                item {
                    Chart("RAM em uso", samples.map { it.ramPct }, 0f, 100f, p.info, Modifier.rise(3)) { "${it.toInt()}%" }
                }
                item {
                    Text(
                        "${samples.size} amostras de ${Fmt.dateTime(samples.first().ts)} até ${Fmt.dateTime(samples.last().ts)}",
                        style = T.tiny,
                        color = p.faint,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            item { SectionTitle("Linha do tempo", Modifier.padding(top = 6.dp)) }
            if (data.events.isEmpty()) {
                item {
                    Text(
                        "Nenhum evento ainda. Instalações, novos acessos sensíveis e alertas de calor aparecem aqui.",
                        style = T.small,
                        color = p.muted,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            itemsIndexed(data.events, key = { _, e -> e.id }) { i, e ->
                TimelineItem(e, last = i == data.events.lastIndex)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    val p = LocalPalette.current
    GlassCard(modifier, radius = 20.dp, padding = 14.dp) {
        Text(label, style = T.small, color = p.muted)
        Text(value, style = T.title.copy(fontSize = T.number.fontSize * 0.8f), color = p.text, maxLines = 1)
    }
}

@Composable
private fun Chart(title: String, values: List<Float>, lo: Float, hi: Float, color: Color, modifier: Modifier, fmt: (Float) -> String) {
    val p = LocalPalette.current
    GlassCard(modifier, radius = 26.dp, padding = 16.dp) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, style = T.bodyStrong, color = p.muted, modifier = Modifier.weight(1f))
            Text(values.lastOrNull()?.let(fmt) ?: "—", style = T.title, color = color)
        }
        Spacer(Modifier.height(8.dp))
        AreaChart(values, lo, hi, color)
        Spacer(Modifier.height(4.dp))
        Row {
            Text(fmt(lo), style = T.tiny, color = p.faint, modifier = Modifier.weight(1f))
            Text(fmt(hi), style = T.tiny, color = p.faint)
        }
    }
}

@Composable
private fun TimelineItem(e: EventRow, last: Boolean) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(4.dp))
            SeverityDot(e.severity, 12.dp)
            if (!last) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(52.dp)
                        .background(p.accent.copy(alpha = 0.25f)),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(Fmt.dateTime(e.ts), style = T.tiny, color = p.faint)
            Text(e.title, style = T.bodyStrong, color = p.text)
            Text(e.message, style = T.small, color = p.muted)
        }
    }
}
