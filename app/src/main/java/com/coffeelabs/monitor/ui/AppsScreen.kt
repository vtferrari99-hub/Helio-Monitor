package com.coffeelabs.monitor.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import com.coffeelabs.monitor.data.AppLive
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.Stores
import com.coffeelabs.monitor.ui.kit.AppTile
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.GlassCard
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.LocalOverlay
import com.coffeelabs.monitor.ui.kit.NoticeCard
import com.coffeelabs.monitor.ui.kit.Pill
import com.coffeelabs.monitor.ui.kit.Tag
import com.coffeelabs.monitor.ui.kit.Toggle
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.util.Fmt

enum class AppSort(val label: String) {
    SIZE("Tamanho"),
    USAGE("Uso 24h"),
    DATA("Dados 7d"),
    RISK("Risco"),
    RECENT("Recentes"),
    NAME("A–Z"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppsScreen(vm: MonitorViewModel) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val overlay = LocalOverlay.current
    val apps by vm.apps.collectAsState()
    val loading by vm.appsLoading.collectAsState()
    val perms by vm.perms.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(AppSort.SIZE) }
    var showSystem by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.loadApps() }

    val filtered = remember(apps, query, sort, showSystem) {
        val base = apps.asSequence()
            .filter { showSystem || !it.isSystem }
            .filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }
        when (sort) {
            AppSort.SIZE -> base.sortedByDescending { it.sizeBytes ?: -1L }
            AppSort.USAGE -> base.sortedByDescending { it.foregroundMs24h }
            AppSort.DATA -> base.sortedByDescending { it.dataBytes7d ?: -1L }
            AppSort.RISK -> base.sortedByDescending { it.risk }
            AppSort.RECENT -> base.sortedByDescending { it.lastUpdate }
            AppSort.NAME -> base.sortedBy { it.label.lowercase() }
        }.toList()
    }

    LazyColumn(contentPadding = screenPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ScreenHeader(
                title = "Apps",
                subtitle = if (loading && apps.isEmpty()) "Lendo apps instalados…" else "${filtered.size} exibidos · ${apps.size} instalados",
                trailing = { IconBubble(Ic.refresh, "Atualizar lista") { vm.loadApps(force = true) } },
            )
        }
        if (!perms.usageAccess) {
            item {
                NoticeCard(
                    "Dados incompletos",
                    "Sem \"Acesso ao uso\" não dá para medir tamanho, tempo de tela e dados por app.",
                    "Conceder",
                ) { Actions.usageAccess(ctx) }
            }
        }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .glass(p, RoundedCornerShape(25.dp), elevation = 8.dp)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ic.search, contentDescription = null, tint = p.muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = T.body.copy(color = p.text),
                    cursorBrush = SolidColor(p.accent),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text("Buscar app ou pacote", style = T.body, color = p.muted)
                        inner()
                    },
                )
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSort.entries.forEach { s -> Pill(s.label, sort == s) { sort = s } }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Incluir apps do sistema", style = T.body, color = p.text, modifier = Modifier.weight(1f))
                Toggle(showSystem, "Incluir apps do sistema") { showSystem = it }
            }
        }
        items(filtered, key = { it.packageName }) { app ->
            AppRow(app, sort, Modifier.animateItem()) {
                overlay.sheet { AppSheet(app, onClose = overlay::dismiss) }
            }
        }
    }
}

private fun metric(app: AppEntry, sort: AppSort): String = when (sort) {
    AppSort.USAGE -> Fmt.duration(app.foregroundMs24h)
    AppSort.DATA -> Fmt.bytes(app.dataBytes7d)
    AppSort.RISK -> if (app.risk == 0) "—" else "risco ${app.risk}"
    AppSort.RECENT -> Fmt.date(app.lastUpdate)
    else -> Fmt.bytes(app.sizeBytes)
}

@Composable
private fun AppRow(app: AppEntry, sort: AppSort, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    GlassCard(modifier, radius = 22.dp, padding = 12.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppTile(app.packageName)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(app.label, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app.packageName, style = T.tiny.copy(fontWeight = null), color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (app.isSystem) Tag("Sistema", p.infoText, p.info.copy(alpha = 0.14f))
                    if (app.sideloaded) Tag("Fora da loja", p.warnText, p.warn.copy(alpha = 0.14f))
                    if (!app.isSystem && !app.hasLauncher) Tag("Sem ícone", p.badText, p.bad.copy(alpha = 0.15f))
                    if (app.sensitiveGranted.isNotEmpty() && !app.isSystem) Tag("${app.sensitiveGranted.size} sensíveis", p.text, p.chip)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(metric(app, sort), style = T.bodyStrong.copy(fontFamily = T.title.fontFamily), color = p.text, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppSheet(app: AppEntry, onClose: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    // Sobe 1 cada vez que você volta para o app: relê permissões e cache.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(app.packageName) {
        tick++
        onPauseOrDispose { }
    }
    val perms = remember(app.packageName, tick) { AppLive.permissions(ctx, app.packageName) }
    val cache = remember(app.packageName, tick) { AppLive.cacheBytes(ctx, app.packageName) ?: app.cacheBytes }
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppTile(app.packageName, 64.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(app.label, style = T.title.copy(fontSize = T.number.fontSize), color = p.text, maxLines = 2)
            Text("${app.packageName} · v${app.versionName ?: "?"}", style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val src = if (app.isSystem) "Sistema" else Stores.name(app.installer)
            Tag(src, if (app.sideloaded) p.warnText else p.text, if (app.sideloaded) p.warn.copy(alpha = 0.14f) else p.chip)
        }
        IconBubble(Ic.close, "Fechar", onClick = onClose)
    }
    val stats = listOf(
        "Tamanho" to Fmt.bytes(app.sizeBytes),
        "Cache" to Fmt.bytes(cache),
        "Uso 24h" to Fmt.duration(app.foregroundMs24h),
        "Dados 7d" to Fmt.bytes(app.dataBytes7d),
        "Instalado" to Fmt.date(app.firstInstall),
        "Último uso" to (app.lastUsed?.let { Fmt.ago(it) } ?: "30+ dias"),
    )
    stats.chunked(3).forEach { rowStats ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rowStats.forEach { (k, v) ->
                Column(
                    Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(k.uppercase(), style = T.label, color = p.muted)
                    Text(v, style = T.bodyStrong.copy(fontFamily = T.title.fontFamily), color = p.text, maxLines = 1)
                }
            }
        }
    }
    // Permissões e cache: o Android não deixa um app mudar isso em outro app.
    // Por isso a chave abre a tela certa do sistema e, quando você volta, relemos o estado real.
    Text("Permissões", style = T.bodyStrong, color = p.text)
    if (perms.isEmpty()) {
        Text("Este app não pede permissões sensíveis.", style = T.small, color = p.muted)
    } else {
        Text("Toque na chave: abro a tela do Android para ligar ou desligar. Ao voltar, atualizo aqui.", style = T.small, color = p.muted)
        GlassCard(padding = 12.dp) {
            perms.forEachIndexed { i, perm ->
                if (i > 0) Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(perm.label, style = T.bodyStrong, color = p.text)
                        Text(if (perm.granted) "Permitido" else "Negado", style = T.small, color = if (perm.granted) p.warnText else p.muted)
                    }
                    Toggle(checked = perm.granted, label = perm.label) { Actions.appPermissions(ctx, app.packageName) }
                }
            }
        }
    }
    GlassCard(padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Cache · ${Fmt.bytes(cache)}", style = T.bodyStrong, color = p.text)
                Text("Arquivos temporários. O app recria o que precisar.", style = T.small, color = p.muted)
            }
            Spacer(Modifier.width(10.dp))
            GhostButton("Limpar cache") { Actions.appStorage(ctx, app.packageName) }
        }
        Spacer(Modifier.height(6.dp))
        Text("Abre as informações do app: toque em Armazenamento → Limpar cache.", style = T.small, color = p.faint)
    }
    if (!app.hasLauncher && !app.isSystem) {
        GlassCard(padding = 12.dp) {
            Text("Este app não aparece na gaveta de apps. Se você não reconhece, desinstale.", style = T.small, color = p.badText)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GhostButton("Configurações", Modifier.weight(1f)) { Actions.appDetails(ctx, app.packageName) }
        if (!app.isSystem && app.packageName != ctx.packageName) {
            GhostButton("Desinstalar", Modifier.weight(1f), color = p.badText) {
                onClose()
                Actions.uninstall(ctx, app.packageName)
            }
        }
    }
}
