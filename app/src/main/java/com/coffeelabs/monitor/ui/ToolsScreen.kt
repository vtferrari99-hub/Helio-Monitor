package com.coffeelabs.monitor.ui

import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.optimize.OptAction
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.ui.kit.AppTile
import com.coffeelabs.monitor.ui.kit.Bullet
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.GlassCard
import com.coffeelabs.monitor.ui.kit.LocalOverlay
import com.coffeelabs.monitor.ui.kit.Meter
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.SectionTitle
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.kit.rise
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt

private val shortcutIcons: List<ImageVector> by lazy {
    listOf(Ic.storage, Ic.battery, Ic.sun, Ic.data, Ic.lock, Ic.shield, Ic.bell, Ic.grid, Ic.code, Ic.refresh)
}

@Composable
fun ToolsScreen(vm: MonitorViewModel, onOpenCleaner: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val overlay = LocalOverlay.current
    val apps by vm.apps.collectAsState()
    val perms by vm.perms.collectAsState()
    val clean by vm.clean.collectAsState()

    LaunchedEffect(Unit) { vm.loadApps() }

    val unused = remember(apps) {
        val now = System.currentTimeMillis()
        apps.filter { a ->
            val last = a.lastUsed ?: 0L
            !a.isSystem && a.packageName != ctx.packageName &&
                now - a.firstInstall > 30 * DAY && (last == 0L || now - last > 30 * DAY)
        }.sortedByDescending { it.sizeBytes ?: 0L }
    }
    val unusedBytes = unused.sumOf { it.sizeBytes ?: 0L }
    val bigCache = remember(apps) {
        apps.filter { (it.cacheBytes ?: 0L) > 20L * 1024 * 1024 }.sortedByDescending { it.cacheBytes ?: 0L }.take(5)
    }

    LazyColumn(contentPadding = screenPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Otimizar", "Espaço, cache e ajustes do sistema") }

        item { OptimizeCard(vm, Modifier.rise(0), onOpenCleaner = onOpenCleaner, onReviewUnused = { list ->
            overlay.sheet { UnusedSheet(list, onConfirm = { pkgs ->
                overlay.dismiss()
                vm.queueUninstall(pkgs)
                vm.nextUninstall()?.let { Actions.uninstall(ctx, it) }
            }) }
        }) }

        item {
            Box(
                Modifier
                    .rise(0)
                    .graphicsLayer {
                        rotationX = 6f
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        cameraDistance = 16f * density
                    },
            ) {
                GlassCard(radius = 30.dp, padding = 20.dp) {
                    Text("Apps parados há 30+ dias", style = T.small, color = p.muted)
                    Text(if (perms.usageAccess) Fmt.bytes(unusedBytes) else "—", style = T.hero, color = p.text)
                    Text(
                        if (!perms.usageAccess) "Libere o acesso ao uso para encontrar apps parados." else "${unused.size} apps que você não abre há mais de um mês",
                        style = T.small,
                        color = p.muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton(
                        if (unused.isEmpty()) "Nada para revisar" else "Revisar e liberar",
                        Modifier.fillMaxWidth(),
                        enabled = unused.isNotEmpty(),
                    ) {
                        overlay.sheet { UnusedSheet(unused, onConfirm = { pkgs ->
                            overlay.dismiss()
                            vm.queueUninstall(pkgs)
                            vm.nextUninstall()?.let { Actions.uninstall(ctx, it) }
                        }) }
                    }
                }
            }
        }

        item {
            val res = clean.result
            GlassCard(Modifier.rise(1), radius = 26.dp, padding = 16.dp, onClick = onOpenCleaner) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlowIcon(Ic.copy, p.accentText)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Limpeza de arquivos", style = T.bodyStrong, color = p.text)
                        Text(
                            if (res != null) "Duplicados ${Fmt.bytes(res.dupBytes)} · 6+ meses ${Fmt.bytes(res.oldBytes)}"
                            else "Duplicados e arquivos parados há 6+ meses, com lixeira de 30 dias",
                            style = T.small,
                            color = p.muted,
                        )
                    }
                    Icon(Ic.chevron, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp))
                }
            }
        }

        item {
            GlassCard(Modifier.rise(2), padding = 14.dp) {
                StatusLine("Acesso ao uso", perms.usageAccess, "Conceder") { Actions.usageAccess(ctx) }
                StatusLine("Notificações", perms.notifications, "Permitir") { Actions.notificationSettings(ctx) }
                StatusLine("Sem restrição de bateria", perms.batteryUnrestricted, "Isentar") { Actions.requestBatteryExemption(ctx) }
                Text(
                    "Isentar o monitor deixa as coletas de 15 min mais pontuais. O gasto de bateria é mínimo.",
                    style = T.tiny.copy(fontWeight = null),
                    color = p.muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        if (bigCache.isNotEmpty()) {
            item {
                GlassCard(Modifier.rise(3), padding = 16.dp) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("Cache acumulado", style = T.bodyStrong, color = p.text, modifier = Modifier.weight(1f))
                        Text(Fmt.bytes(bigCache.sumOf { it.cacheBytes ?: 0L }), style = T.small, color = p.muted)
                    }
                    Spacer(Modifier.height(10.dp))
                    val max = (bigCache.first().cacheBytes ?: 1L).toFloat()
                    bigCache.forEach { a ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .pressable(label = "Limpar cache de ${a.label}") { Actions.appDetails(ctx, a.packageName) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppTile(a.packageName, 34.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row {
                                    Text(a.label, style = T.body, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(Fmt.bytes(a.cacheBytes), style = T.bodyStrong, color = p.text)
                                }
                                Meter((a.cacheBytes ?: 0L) / max, listOf(p.warn, p.accent), 5.dp)
                            }
                        }
                    }
                    Text("Toque num app e depois em Armazenamento › Limpar cache. Seus dados ficam.", style = T.tiny.copy(fontWeight = null), color = p.muted)
                }
            }
        }

        item { SectionTitle("Atalhos do sistema", Modifier.padding(top = 4.dp)) }
        val shortcuts = Actions.shortcuts
        val rows = shortcuts.indices.chunked(2)
        rows.forEachIndexed { r, pair ->
            item {
                Row(Modifier.rise(4 + r), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { i ->
                        val s = shortcuts[i]
                        GlassCard(Modifier.weight(1f).heightIn(min = 104.dp), radius = 22.dp, padding = 14.dp, onClick = { s.launch(ctx) }) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(p.accentSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(shortcutIcons.getOrElse(i) { Ic.sparkle }, contentDescription = null, tint = p.accentText, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(s.title, style = T.bodyStrong.copy(fontSize = T.small.fontSize), color = p.text, maxLines = 2)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, ok: Boolean, fix: String, onFix: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Bullet(if (ok) p.good else p.warn, 10.dp)
        Spacer(Modifier.width(12.dp))
        Text(label, style = T.body, color = p.text, modifier = Modifier.weight(1f))
        if (ok) {
            Text("Ativo", style = T.tiny, color = p.goodText)
        } else {
            GhostButton(fix, color = p.accentText, onClick = onFix)
        }
    }
}

@Composable
private fun UnusedSheet(unused: List<AppEntry>, onConfirm: (List<String>) -> Unit) {
    val p = LocalPalette.current
    var picked by remember { mutableStateOf(unused.map { it.packageName }.toSet()) }
    Text("Parados há 30+ dias", style = T.title.copy(fontSize = T.number.fontSize * 0.85f), color = p.text)
    Text("Escolha o que remover. O Android pede confirmação de cada um.", style = T.small, color = p.muted)
    unused.forEach { a ->
        val on = a.packageName in picked
        val bg by animateColorAsState(if (on) p.accentSoft else p.chip, tween(220), label = "bg")
        Row(
            Modifier
                .fillMaxWidth()
                .pressable(label = a.label) { picked = if (on) picked - a.packageName else picked + a.packageName }
                .clip(RoundedCornerShape(18.dp))
                .background(bg)
                .border(1.dp, p.stroke, RoundedCornerShape(18.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTile(a.packageName, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.label, style = T.bodyStrong, color = p.text, maxLines = 1)
                Text(
                    "${Fmt.bytes(a.sizeBytes)} · " + (a.lastUsed?.let { "usado ${Fmt.ago(it)}" } ?: "sem uso registrado"),
                    style = T.small,
                    color = p.muted,
                )
            }
            CheckOrb(on)
        }
    }
    val total = unused.filter { it.packageName in picked }.sumOf { it.sizeBytes ?: 0L }
    PrimaryButton(
        if (picked.isEmpty()) "Selecione um app" else "Desinstalar ${picked.size} · ${Fmt.bytes(total)}",
        Modifier.fillMaxWidth(),
        enabled = picked.isNotEmpty(),
    ) { onConfirm(unused.map { it.packageName }.filter { it in picked }) }
}

@Composable
fun CheckOrb(on: Boolean) {
    val p = LocalPalette.current
    val bg by animateColorAsState(if (on) p.accent else p.chip, tween(200), label = "chk")
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(bg)
            .border(2.dp, if (on) p.accent else p.muted.copy(alpha = 0.4f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Icon(Ic.check, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(14.dp))
    }
}

/** Cartão "Otimizar agora": um toque passa por bateria, carga, apps parados, cache e arquivos. */
@Composable
private fun OptimizeCard(
    vm: MonitorViewModel,
    modifier: Modifier,
    onOpenCleaner: () -> Unit,
    onReviewUnused: (List<AppEntry>) -> Unit,
) {
    val p = LocalPalette.current
    val overlay = LocalOverlay.current
    val report by vm.opt.collectAsState()
    val running by vm.optRunning.collectAsState()
    GlassCard(modifier, radius = 30.dp, padding = 20.dp) {
        Text("Bateria e memória", style = T.small, color = p.muted)
        val r = report
        Text(
            when {
                running -> "Analisando…"
                r == null -> "Otimizar agora"
                r.okCount == r.steps.size -> "Tudo otimizado"
                else -> "${r.okCount} de ${r.steps.size} ok"
            },
            style = T.hero.copy(fontSize = 30.sp, lineHeight = 34.sp),
            color = p.text,
        )
        Text(
            if (r == null) "Consumo de bateria, carga saudável, apps parados, cache e arquivos em um toque."
            else r.steps.filter { !it.ok }.joinToString { it.title }.ifEmpty { "Nada para melhorar agora." },
            style = T.small,
            color = p.muted,
        )
        Spacer(Modifier.height(14.dp))
        PrimaryButton(if (r == null) "Otimizar agora" else "Ver e otimizar", Modifier.fillMaxWidth(), enabled = !running) {
            vm.runOptimize()
            overlay.sheet { OptimizeSheet(vm, onOpenCleaner = { overlay.dismiss(); onOpenCleaner() }, onReviewUnused = onReviewUnused) }
        }
    }
}

@Composable
private fun OptimizeSheet(vm: MonitorViewModel, onOpenCleaner: () -> Unit, onReviewUnused: (List<AppEntry>) -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val report by vm.opt.collectAsState()
    val running by vm.optRunning.collectAsState()
    // ao voltar das Configurações do Android, confere de novo
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        if (resumes++ > 0) vm.runOptimize()
        onPauseOrDispose { }
    }
    Text("Otimizar agora", style = T.title, color = p.text)
    val r = report
    if (r == null || (running && r.steps.isEmpty())) {
        Text("Analisando bateria, apps e arquivos…", style = T.small, color = p.muted)
        return
    }
    Text(
        if (r.okCount == r.steps.size) "Tudo certo por aqui." else "${r.okCount} de ${r.steps.size} itens ok. Toque para resolver o resto.",
        style = T.small,
        color = p.muted,
    )
    r.steps.forEach { st ->
        GlassCard(padding = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background((if (st.ok) p.good else p.warn).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (st.ok) "✓" else "!", style = T.bodyStrong, color = if (st.ok) p.good else p.warnText)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(st.title, style = T.bodyStrong, color = p.text)
                    Text(st.detail, style = T.small, color = p.muted)
                }
            }
            if (!st.ok && st.action != OptAction.NONE) {
                Spacer(Modifier.height(8.dp))
                GhostButton(st.actionLabel) {
                    when (st.action) {
                        OptAction.USAGE_ACCESS -> Actions.usageAccess(ctx)
                        OptAction.APP_BATTERY -> st.packageName?.let { Actions.appBattery(ctx, it) }
                        OptAction.CHARGE_ON -> vm.setChargeAlert(true)
                        OptAction.BACKGROUND -> Actions.ignoreBatteryOptimizations(ctx)
                        OptAction.REVIEW_UNUSED -> onReviewUnused(r.unused)
                        OptAction.APP_STORAGE -> st.packageName?.let { Actions.appStorage(ctx, it) }
                        OptAction.OPEN_CLEANER -> onOpenCleaner()
                        OptAction.NONE -> Unit
                    }
                }
            }
        }
    }
}
