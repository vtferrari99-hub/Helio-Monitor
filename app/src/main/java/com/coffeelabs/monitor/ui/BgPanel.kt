package com.coffeelabs.monitor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.BgUi
import com.coffeelabs.monitor.data.BgLogic
import com.coffeelabs.monitor.data.CamMicLogic
import com.coffeelabs.monitor.data.PortsLogic
import com.coffeelabs.monitor.ui.kit.Bullet
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.Toggle
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.delay

private val bgShape = RoundedCornerShape(20.dp)

/**
 * Aba "Segundo plano": o que cada app faz fora da tela, do mais suspeito para o mais calmo.
 * Topo: relatório da madrugada, câmera/microfone e o teste de portas do celular.
 * Tocar num app abre os motivos e os botões (os mesmos pedidos da conversa).
 */
@Composable
fun BgPanel(
    ui: BgUi,
    dark: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Segundo plano",
    onChats: () -> Unit,
    onPanic: () -> Unit,
    onTheme: () -> Unit,
    onRefresh: () -> Unit,
    onSystem: (Boolean) -> Unit,
    onScanPorts: () -> Unit,
    /** Pedido de sempre na conversa ("valide o app X", "raio-x de rede do X"…). */
    onCommand: (String) -> Unit,
    onUsageAccess: () -> Unit,
    onChat: () -> Unit,
) {
    val p = LocalPalette.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // enquanto a aba está aberta: atualiza a cada minuto (os contadores do Android andam em blocos)
    LaunchedEffect(Unit) { while (true) { delay(60_000); onRefresh() } }
    val bad = ui.apps.count { it.second.level == BgLogic.Level.BAD }
    val warn = ui.apps.count { it.second.level == BgLogic.Level.WARN }
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val old = when {
            ui.loading -> "lendo o que os apps fizeram…"
            !ui.usage -> "precisa do acesso ao uso"
            bad + warn == 0 -> "${ui.apps.size} apps mexeram fora da tela · tudo calmo"
            else -> "${ui.apps.size} apps · 🚨 $bad · ⚠️ $warn"
        }
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "bg", title,
            when { ui.loading -> "lendo…"; !ui.usage -> "precisa do acesso ao uso"; bad > 0 -> "$bad em perigo"; warn > 0 -> "$warn para olhar"; else -> "tudo calmo" },
            big = when { ui.loading -> "Lendo…"; !ui.usage -> "Falta o acesso"; else -> com.coffeelabs.monitor.ui.kit.PanelLogic.count(ui.apps.size, "app", "apps") },
            sub = if (ui.usage) if (ui.apps.size == 1) "mexeu fora da tela hoje" else "mexeram fora da tela hoje" else "O Android ainda não me deixa ver",
            statusColor = if (bad > 0) p.badText else null, oldStatus = old,
        )

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!ui.usage) item(key = "_uso") {
                BgCard {
                    Text("Sem o acesso ao uso, o Android não mostra o que os apps fazem fora da tela.", style = T.small, color = p.text)
                    GhostButton("Dar acesso ao uso", Modifier.fillMaxWidth(), onClick = onUsageAccess)
                }
            }
            ui.note?.let { n -> item(key = "_nota") { Text(n, style = T.small, color = p.text, modifier = Modifier.padding(horizontal = 4.dp)) } }
            ui.report?.let { r -> item(key = "_noite") { BgCard { Text("🌅 Madrugada", style = T.bodyStrong, color = p.text); Text(r, style = T.small, color = p.muted) } } }

            // câmera e microfone
            item(key = "_cam") {
                BgCard {
                    Text("📷🎙️ Câmera e microfone", style = T.bodyStrong, color = p.text)
                    val alerts = ui.events.filter { it.level != CamMicLogic.Level.NORMAL }
                    if (alerts.isEmpty()) Text(
                        if (ui.events.isEmpty()) "Nenhum uso visto nos últimos 7 dias. Tela apagada + câmera ou microfone = aviso vermelho na hora."
                        else "Só uso normal nos últimos 7 dias (${ui.events.size} vez(es)).",
                        style = T.small, color = p.muted,
                    )
                    alerts.take(5).forEach { e ->
                        Text(
                            "${if (e.level == CamMicLogic.Level.BAD) "🚨" else "⚠️"} ${e.kind.label} · ${ago(e.time, ui.now)}" + (e.fg?.let { " · na tela: $it" } ?: " · tela apagada"),
                            style = T.small, color = if (e.level == CamMicLogic.Level.BAD) p.bad else p.text,
                        )
                    }
                }
            }

            // portas abertas dentro do celular
            item(key = "_portas") {
                BgCard {
                    Text("🚪 Portas abertas no celular", style = T.bodyStrong, color = p.text)
                    when {
                        ui.scanning != null -> Text("Testando… ${ui.scanning}%", style = T.small, color = p.text)
                        ui.portsTime == 0L -> Text("Ainda não testei. O teste bate em cada porta e fecha na hora, sem mandar nada.", style = T.small, color = p.muted)
                        ui.ports.isEmpty() -> Text("Nenhuma aberta no último teste (${ago(ui.portsTime, ui.now)}).", style = T.small, color = p.goodText)
                        else -> {
                            Text("Último teste ${ago(ui.portsTime, ui.now)}:", style = T.small, color = p.muted)
                            ui.ports.take(12).forEach { (_, t) -> Text("• $t", style = T.small, color = p.text) }
                            if (ui.ports.size > 12) Text("e mais ${ui.ports.size - 12}", style = T.small, color = p.muted)
                        }
                    }
                    if (ui.scanning == null) GhostButton("Testar portas agora", Modifier.fillMaxWidth(), onClick = onScanPorts)
                }
            }

            item(key = "_sistema") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Mostrar apps do sistema", style = T.small, color = p.muted, modifier = Modifier.weight(1f))
                    Toggle(ui.system, if (ui.system) "Esconder apps do sistema" else "Mostrar apps do sistema", onSystem)
                }
            }
            if (!ui.loading && ui.usage && ui.apps.isEmpty()) item(key = "_vazio") {
                Text("Nenhum app mexeu fora da tela hoje.", style = T.small, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
            }
            items(ui.apps, key = { it.first.pkg }) { (a, v) ->
                AppRow(a, v, ui.now, open == a.pkg, { open = if (open == a.pkg) null else a.pkg }, onCommand)
            }
            item(key = "_rodape") {
                Text(
                    "O Android anota a internet em blocos (pode atrasar 1 a 2 h) e não deixa ver o que roda agora: aqui está o que cada app fez.",
                    style = T.small, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun BgCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().glass(p, bgShape, elevation = 6.dp).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

private fun ago(t: Long, now: Long): String {
    val m = ((now - t).coerceAtLeast(0) / 60_000).toInt()
    return when {
        m < 1 -> "agora"
        m < 60 -> "há $m min"
        m < 48 * 60 -> "há ${m / 60} h"
        else -> "há ${m / 1440} dias"
    }
}

@Composable
private fun AppRow(a: BgLogic.App, v: BgLogic.Verdict, now: Long, expanded: Boolean, onToggle: () -> Unit, onCommand: (String) -> Unit) {
    val p = LocalPalette.current
    val (dot, badge) = when (v.level) {
        BgLogic.Level.BAD -> p.bad to "🚨 perigo"
        BgLogic.Level.WARN -> p.warn to "⚠️ atenção"
        BgLogic.Level.OK -> p.good to "✓ tranquilo"
    }
    Column(
        Modifier.fillMaxWidth().glass(p, bgShape, elevation = 6.dp).clickable(role = Role.Button, onClick = onToggle).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Bullet(dot, 8.dp)
            Text(a.label, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(badge, style = T.small, color = if (v.level == BgLogic.Level.OK) p.goodText else p.text, maxLines = 1)
        }
        Text(BgLogic.line(a), style = T.small, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (expanded) {
            v.reasons.forEach { Text("• $it", style = T.small, color = p.text) }
            if (a.night > 0) Text("Madrugada: ${BgLogic.mb(a.night)} de internet" + if (a.nightFgsMs > 0) " · ${BgLogic.dur(a.nightFgsMs)} escondido" else "", style = T.small, color = p.muted)
            if (a.bgAvg > 0) Text("Normal dele: ${BgLogic.mb(a.bgAvg)} por dia fora da tela", style = T.small, color = p.muted)
            if (a.lastUsed > 0) Text("Você abriu ${ago(a.lastUsed, now)}", style = T.small, color = p.muted)
            if (a.openPorts.isNotEmpty()) {
                Text("Portas abertas a outros apps: ${a.openPorts.size} · ${PortsLogic.tally(a.openPorts)}", style = T.small, color = p.text)
                a.openPorts.filter { it.risk != PortsLogic.Risk.LOW }.take(3).forEach { Text("${it.risk.icon} ${it.what}: ${it.detail}", style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (!a.system) {
                if (!a.cut) GhostButton("Só com o app na tela", Modifier.fillMaxWidth()) { onCommand("travar internet do ${a.label} em segundo plano") }
                GhostButton("Raio-X de rede (30 min)", Modifier.fillMaxWidth()) { onCommand("raio-x de rede do ${a.label}") }
                GhostButton("Valide o app", Modifier.fillMaxWidth()) { onCommand("valide o app ${a.label}") }
                if (a.openPorts.isNotEmpty()) GhostButton("Ver portas abertas", Modifier.fillMaxWidth()) { onCommand("portas do ${a.label}") }
                GhostButton("Bloquear internet", Modifier.fillMaxWidth(), color = p.bad) { onCommand("bloquear internet do ${a.label}") }
            }
        }
    }
}
