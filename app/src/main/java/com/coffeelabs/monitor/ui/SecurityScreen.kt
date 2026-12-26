package com.coffeelabs.monitor.ui

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.data.Check
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.data.Finding
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.GlassCard
import com.coffeelabs.monitor.ui.kit.LocalOverlay
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.RingGauge
import com.coffeelabs.monitor.ui.kit.SeverityDot
import com.coffeelabs.monitor.ui.kit.Tag
import com.coffeelabs.monitor.ui.kit.base
import com.coffeelabs.monitor.ui.kit.fg
import com.coffeelabs.monitor.ui.kit.rise
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.util.Fmt

@Composable
fun SecurityScreen(vm: MonitorViewModel) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val overlay = LocalOverlay.current
    val report by vm.report.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val r = report

    LaunchedEffect(Unit) { if (vm.report.value == null) vm.scan() }

    LazyColumn(contentPadding = screenPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ScreenHeader(
                title = "Segurança",
                subtitle = when {
                    scanning -> "Analisando apps e configurações…"
                    r != null -> "Última análise: ${Fmt.dateTime(r.timestamp)}"
                    else -> "Procura acessos poderosos e sinais de app espião"
                },
            )
        }
        item {
            val score = r?.score ?: 0
            val color = when {
                r == null -> p.muted
                score >= 80 -> p.good
                score >= 50 -> p.warn
                else -> p.bad
            }
            val shown by animateIntAsState(score, tween(900), label = "nota")
            Box(
                Modifier
                    .rise(0)
                    .graphicsLayer {
                        rotationX = 6f
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        cameraDistance = 16f * density
                    },
            ) {
                GlassCard(radius = 30.dp, padding = 22.dp) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        RingGauge(score / 100f, color, 168.dp, spinning = scanning) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (r == null) "—" else "$shown", style = T.hero.copy(fontSize = T.hero.fontSize * 1.15f), color = p.text)
                                Text("de 100", style = T.tiny, color = p.muted)
                            }
                        }
                        val verdict = when {
                            r == null -> "Analisando…"
                            score >= 80 -> "Tudo tranquilo"
                            score >= 50 -> "Precisa de atenção"
                            else -> "Risco alto"
                        }
                        Text(verdict, style = T.title, color = color, textAlign = TextAlign.Center)
                        if (r != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Severity.entries.forEach { s ->
                                    val n = r.counts[s] ?: 0
                                    if (n > 0) Tag("$n ${s.label.lowercase()}", s.fg(p), s.base(p).copy(alpha = 0.15f))
                                }
                            }
                        }
                        PrimaryButton(if (scanning) "Analisando…" else "Analisar agora", enabled = !scanning) { vm.scan() }
                    }
                }
            }
        }
        if (r != null && r.checks.isNotEmpty()) {
            item { ChecksCard(r.checks, Modifier.rise(1)) { c -> Actions.forFix(ctx, c.action, c.packageName) } }
        }
        if (r != null) {
            if (r.findings.isEmpty()) {
                item { Text("Nada encontrado. Tudo limpo por aqui.", style = T.body, color = p.muted, modifier = Modifier.padding(8.dp)) }
            }
            itemsIndexed(r.findings, key = { _, f -> f.id }) { i, f ->
                FindingRow(f, Modifier.rise(i + 2).animateItem()) {
                    overlay.dialog {
                        FindingDialog(
                            f,
                            onAction = {
                                overlay.dismiss()
                                Actions.forFix(ctx, f.action, f.packageName)
                            },
                            onClose = overlay::dismiss,
                        )
                    }
                }
            }
            item {
                Text(
                    "Heurísticas: um alerta indica um acesso que vale conferir, não prova de malware. Mudanças são checadas a cada ~15 min.",
                    style = T.small,
                    color = p.muted,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun FindingRow(f: Finding, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    GlassCard(modifier, radius = 22.dp, padding = 14.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SeverityDot(f.severity)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(f.severity.label.uppercase(), style = T.label, color = f.severity.fg(p))
                Text(f.title, style = T.bodyStrong, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(f.detail, style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Ic.chevron, contentDescription = null, tint = p.faint, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun FindingDialog(f: Finding, onAction: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    SeverityDot(f.severity, 56.dp)
    Text(f.severity.label.uppercase(), style = T.label, color = f.severity.fg(p))
    Text(f.title, style = T.title.copy(fontSize = T.title.fontSize * 1.1f), color = p.text, textAlign = TextAlign.Center)
    Text(f.detail, style = T.body, color = p.muted, textAlign = TextAlign.Center)
    f.packageName?.let { Tag(it, p.muted, p.chip) }
    Spacer(Modifier.width(1.dp))
    if (f.action != FixAction.NONE) {
        PrimaryButton(f.action.label, Modifier.fillMaxWidth(), onClick = onAction)
    }
    GhostButton("Agora não", Modifier.fillMaxWidth(), onClick = onClose)
}

/** "Proteções do celular": cada item com ✓ (ok) ou "!" azul (atenção). Toque no que precisa de atenção. */
@Composable
private fun ChecksCard(checks: List<Check>, modifier: Modifier, onFix: (Check) -> Unit) {
    val p = LocalPalette.current
    val okCount = checks.count { it.ok }
    GlassCard(modifier, radius = 24.dp, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Proteções do celular", style = T.bodyStrong, color = p.text, modifier = Modifier.weight(1f))
            Tag("$okCount de ${checks.size} ok", if (okCount == checks.size) p.good else p.warnText, p.chip)
        }
        Spacer(Modifier.height(6.dp))
        checks.forEach { c ->
            val rowMod = if (c.ok || c.action == FixAction.NONE) Modifier else Modifier.pressable(label = c.title) { onFix(c) }
            Row(
                rowMod
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background((if (c.ok) p.good else p.warn).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (c.ok) Icon(Ic.check, contentDescription = "ok", tint = p.good, modifier = Modifier.size(15.dp))
                    else Text("!", style = T.bodyStrong, color = p.warnText)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(c.title, style = T.bodyStrong, color = p.text)
                    Text(c.detail, style = T.small, color = p.muted)
                }
                if (!c.ok && c.action != FixAction.NONE) {
                    Icon(Ic.chevron, contentDescription = null, tint = p.faint, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
