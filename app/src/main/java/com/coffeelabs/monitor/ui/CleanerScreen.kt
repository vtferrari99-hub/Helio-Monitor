package com.coffeelabs.monitor.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.data.DupGroup
import com.coffeelabs.monitor.data.FileItem
import com.coffeelabs.monitor.data.FileKind
import com.coffeelabs.monitor.data.TrashItem
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.GlassCard
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.LocalOverlay
import com.coffeelabs.monitor.ui.kit.Pill
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.RingGauge
import com.coffeelabs.monitor.ui.kit.Tag
import com.coffeelabs.monitor.ui.kit.ambientBackground
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.util.Fmt
import kotlinx.coroutines.delay

private enum class CleanTab(val label: String) { DUP("Duplicados"), OLD("6+ meses"), TRASH("Lixeira") }

private fun kindIcon(k: FileKind): ImageVector = when (k) {
    FileKind.IMAGE -> Ic.image
    FileKind.VIDEO -> Ic.video
    FileKind.AUDIO -> Ic.music
    FileKind.DOC -> Ic.doc
    FileKind.APK, FileKind.ARCHIVE -> Ic.box
    FileKind.OTHER -> Ic.folder
}

private const val MAX_ROWS = 400

@Composable
fun CleanerScreen(vm: MonitorViewModel, onBack: () -> Unit, onRequestStorage: () -> Unit) {
    val p = LocalPalette.current
    val overlay = LocalOverlay.current
    val st by vm.clean.collectAsState()
    val perms by vm.perms.collectAsState()
    var tab by rememberSaveable { mutableStateOf(CleanTab.DUP) }
    val result = st.result

    LaunchedEffect(Unit) {
        vm.refreshPermissions()
        vm.loadTrash()
    }
    LaunchedEffect(st.message) {
        if (st.message != null) {
            delay(3500)
            vm.clearMessage()
        }
    }

    val selectedPaths = when (tab) {
        CleanTab.DUP -> st.dupSelected
        CleanTab.OLD -> st.oldSelected
        CleanTab.TRASH -> emptySet()
    }
    val selectedBytes = when (tab) {
        CleanTab.DUP -> result?.duplicates?.flatMap { it.files }?.filter { it.path in st.dupSelected }?.sumOf { it.size } ?: 0L
        CleanTab.OLD -> result?.old?.filter { it.path in st.oldSelected }?.sumOf { it.size } ?: 0L
        CleanTab.TRASH -> 0L
    }

    Box(
        Modifier
            .fillMaxSize()
            .ambientBackground(p.bg, p.glowA, p.glowB),
    ) {
        LazyColumn(
            Modifier.fillMaxSize().helioTopPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 140.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Ic.back, "Voltar", onClick = onBack)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Limpeza", style = T.display, color = p.text)
                        Text("Duplicados e arquivos parados", style = T.small, color = p.muted)
                    }
                }
            }

            if (!perms.storage) {
                item {
                    GlassCard(radius = 28.dp, padding = 20.dp) {
                        GlowIcon(Ic.folder, p.accentText, 52.dp)
                        Spacer(Modifier.height(14.dp))
                        Text("Permita o acesso aos arquivos", style = T.title, color = p.text)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Para achar duplicados e arquivos antigos, o Hélio precisa ler o armazenamento. Tudo é feito no próprio celular; nada sai daqui.",
                            style = T.body,
                            color = p.muted,
                        )
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton("Permitir acesso", Modifier.fillMaxWidth(), onClick = onRequestStorage)
                    }
                }
                return@LazyColumn
            }

            item {
                SummaryCard(
                    scanning = st.scanning,
                    phase = st.progress?.phase,
                    files = st.progress?.files ?: 0,
                    current = st.progress?.current,
                    fraction = st.progress?.fraction,
                    dupBytes = result?.dupBytes,
                    dupGroups = result?.duplicates?.size ?: 0,
                    oldBytes = result?.oldBytes,
                    oldCount = result?.old?.size ?: 0,
                    scanned = result?.let { "${it.scannedFiles} arquivos · ${Fmt.bytes(it.scannedBytes)} · ${Fmt.dateTime(it.timestamp)}" },
                    onScan = vm::startCleanScan,
                    onCancel = vm::cancelCleanScan,
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CleanTab.entries.forEach { t ->
                        val label = when (t) {
                            CleanTab.TRASH -> if (st.trash.isEmpty()) t.label else "${t.label} · ${st.trash.size}"
                            else -> t.label
                        }
                        Pill(label, tab == t) { tab = t }
                    }
                }
            }

            when (tab) {
                CleanTab.DUP -> {
                    val groups = result?.duplicates.orEmpty()
                    if (result != null && groups.isEmpty()) {
                        item { Empty("Nenhum arquivo duplicado. Tudo organizado.") }
                    }
                    if (groups.isNotEmpty()) {
                        item {
                            SelectionBar(
                                onAll = { vm.setDupSelection(groups.flatMap { g -> g.files.map { it.path }.filter { it != g.keep } }.toSet()) },
                                onNone = { vm.setDupSelection(emptySet()) },
                                hint = "Mantemos a cópia original sugerida em cada grupo.",
                            )
                        }
                    }
                    items(groups.take(MAX_ROWS), key = { it.hash }) { g ->
                        DupCard(g, st.dupSelected, Modifier.animateItem(), vm::toggleDup)
                    }
                }
                CleanTab.OLD -> {
                    val old = result?.old.orEmpty()
                    if (result != null && old.isEmpty()) {
                        item { Empty("Nenhum arquivo parado há mais de 6 meses.") }
                    }
                    if (old.isNotEmpty()) {
                        item {
                            SelectionBar(
                                onAll = { vm.setOldSelection(old.map { it.path }.toSet()) },
                                onNone = { vm.setOldSelection(emptySet()) },
                                allLabel = "Marcar tudo",
                                hint = "\"Sem uso\" aqui é sem alteração há 6+ meses: o Android não registra quando um arquivo foi aberto. Fotos da câmera não vêm marcadas.",
                            )
                        }
                    }
                    items(old.take(MAX_ROWS), key = { it.path }) { f ->
                        FileRow(f, f.path in st.oldSelected, Modifier.animateItem()) { vm.toggleOld(f.path) }
                    }
                    if (old.size > MAX_ROWS) {
                        item { Empty("Mostrando os $MAX_ROWS maiores de ${old.size}.") }
                    }
                }
                CleanTab.TRASH -> {
                    if (st.trash.isEmpty()) {
                        item { Empty("A lixeira está vazia. O que você mover para cá fica 30 dias e depois é apagado sozinho.") }
                    } else {
                        item {
                            GlassCard(padding = 14.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${st.trash.size} arquivos · ${Fmt.bytes(st.trash.sumOf { it.size })}", style = T.bodyStrong, color = p.text)
                                        Text("Apagados de vez após 30 dias", style = T.small, color = p.muted)
                                    }
                                    GhostButton("Esvaziar", color = p.badText) {
                                        overlay.dialog {
                                            ConfirmDialog(
                                                title = "Esvaziar a lixeira?",
                                                text = "Os ${st.trash.size} arquivos serão apagados de vez. Isso não pode ser desfeito.",
                                                confirm = "Apagar de vez",
                                                danger = true,
                                                onConfirm = {
                                                    overlay.dismiss()
                                                    vm.emptyTrash()
                                                },
                                                onCancel = overlay::dismiss,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        items(st.trash, key = { it.id }) { t ->
                            TrashRow(t, Modifier.animateItem()) { vm.restore(t) }
                        }
                    }
                }
            }
        }

        // Barra de ação flutuante
        AnimatedVisibility(
            visible = tab != CleanTab.TRASH && selectedPaths.isNotEmpty() && !st.scanning,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 320f)) { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Box(Modifier.navigationBarsPadding().padding(16.dp)) {
                PrimaryButton(
                    if (st.busy) "Movendo…" else "Mover ${selectedPaths.size} para a lixeira · ${Fmt.bytes(selectedBytes)}",
                    Modifier.fillMaxWidth(),
                    enabled = !st.busy,
                    leading = { Icon(Ic.trash, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(18.dp)) },
                ) {
                    val count = selectedPaths.size
                    val bytes = selectedBytes
                    val fromDup = tab == CleanTab.DUP
                    overlay.dialog {
                        ConfirmDialog(
                            title = "Mover $count ${if (count == 1) "arquivo" else "arquivos"}?",
                            text = "${Fmt.bytes(bytes)} vão para a lixeira do Hélio. Você pode restaurar por 30 dias; depois são apagados.",
                            confirm = "Mover para a lixeira",
                            danger = false,
                            onConfirm = {
                                overlay.dismiss()
                                vm.moveSelectedToTrash(fromDup)
                            },
                            onCancel = overlay::dismiss,
                        )
                    }
                }
            }
        }

        // Aviso rápido
        AnimatedVisibility(
            visible = st.message != null,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            Box(
                Modifier
                    .helioTopPadding()
                    .padding(16.dp)
                    .glass(p, androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Text(st.message ?: "", style = T.body, color = p.text)
            }
        }
    }
}

@Composable
private fun SummaryCard(
    scanning: Boolean,
    phase: String?,
    files: Int,
    current: String?,
    fraction: Float?,
    dupBytes: Long?,
    dupGroups: Int,
    oldBytes: Long?,
    oldCount: Int,
    scanned: String?,
    onScan: () -> Unit,
    onCancel: () -> Unit,
) {
    val p = LocalPalette.current
    GlassCard(radius = 30.dp, padding = 20.dp) {
        if (scanning) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RingGauge(fraction ?: 0.25f, p.accent, 92.dp, stroke = 9.dp, spinning = fraction == null) {
                    Text(fraction?.let { "${(it * 100).toInt()}%" } ?: "…", style = T.title, color = p.text)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(phase ?: "Analisando", style = T.bodyStrong, color = p.text)
                    Text("$files arquivos lidos", style = T.small, color = p.muted)
                    if (!current.isNullOrEmpty()) {
                        Text(current, style = T.tiny.copy(fontWeight = null), color = p.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            GhostButton("Cancelar", Modifier.fillMaxWidth(), onClick = onCancel)
        } else if (dupBytes == null || oldBytes == null) {
            Text("Libere espaço com segurança", style = T.title, color = p.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "Procuro arquivos com o mesmo conteúdo (mesmo com nomes diferentes) e arquivos parados há mais de 6 meses. Nada é apagado direto: tudo passa pela lixeira de 30 dias.",
                style = T.body,
                color = p.muted,
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Analisar armazenamento", Modifier.fillMaxWidth(), onClick = onScan)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Duplicados", style = T.small, color = p.muted)
                    Text(Fmt.bytes(dupBytes), style = T.number, color = p.text)
                    Text("$dupGroups grupos", style = T.tiny, color = p.muted)
                }
                Column(Modifier.weight(1f)) {
                    Text("6+ meses", style = T.small, color = p.muted)
                    Text(Fmt.bytes(oldBytes), style = T.number, color = p.text)
                    Text("$oldCount arquivos", style = T.tiny, color = p.muted)
                }
            }
            if (scanned != null) {
                Spacer(Modifier.height(10.dp))
                Text("Analisado: $scanned", style = T.tiny.copy(fontWeight = null), color = p.faint)
            }
            Spacer(Modifier.height(12.dp))
            GhostButton("Analisar de novo", Modifier.fillMaxWidth(), onClick = onScan)
        }
    }
}

@Composable
private fun SelectionBar(onAll: () -> Unit, onNone: () -> Unit, hint: String, allLabel: String = "Marcar sugeridos") {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(allLabel, false, onAll)
            Pill("Desmarcar tudo", false, onNone)
        }
        Text(hint, style = T.tiny.copy(fontWeight = null), color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun DupCard(g: DupGroup, selected: Set<String>, modifier: Modifier, onToggle: (String) -> Unit) {
    val p = LocalPalette.current
    val first = g.files.first()
    GlassCard(modifier, radius = 22.dp, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlowIcon(kindIcon(first.kind), p.info, 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(first.name, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${g.files.size} cópias · ${Fmt.bytes(g.size)} cada · sobra ${Fmt.bytes(g.wasted)}", style = T.small, color = p.muted)
            }
        }
        Spacer(Modifier.height(8.dp))
        g.files.forEach { f ->
            val on = f.path in selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressable(label = f.name) { onToggle(f.path) }
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CheckOrb(on)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.folder, style = T.body, color = p.text, maxLines = 1)
                        if (f.path == g.keep) {
                            Spacer(Modifier.width(6.dp))
                            Tag("Original sugerido", p.goodText, p.good.copy(alpha = 0.14f))
                        }
                    }
                    Text(
                        "${shortPath(f.path)} · ${Fmt.date(f.modified)}",
                        style = T.tiny.copy(fontWeight = null),
                        color = p.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun FileRow(f: FileItem, on: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val p = LocalPalette.current
    GlassCard(modifier, radius = 20.dp, padding = 12.dp, onClick = onToggle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CheckOrb(on)
            Spacer(Modifier.width(12.dp))
            GlowIcon(kindIcon(f.kind), p.accentText, 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(f.name, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${f.folder} · ${Fmt.date(f.modified)}", style = T.small, color = p.muted, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Text(Fmt.bytes(f.size), style = T.bodyStrong, color = p.text)
        }
    }
}

@Composable
private fun TrashRow(t: TrashItem, modifier: Modifier, onRestore: () -> Unit) {
    val p = LocalPalette.current
    val daysLeft = (30 - (System.currentTimeMillis() - t.deletedAt) / com.coffeelabs.monitor.util.DAY).coerceAtLeast(0)
    GlassCard(modifier, radius = 20.dp, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlowIcon(kindIcon(com.coffeelabs.monitor.data.FileCleaner.kindOf(t.name)), p.muted, 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.name, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${Fmt.bytes(t.size)} · apaga em $daysLeft dias", style = T.small, color = p.muted)
            }
            GhostButton("Restaurar", onClick = onRestore)
        }
    }
}

@Composable
private fun Empty(text: String) {
    val p = LocalPalette.current
    Text(text, style = T.body, color = p.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(20.dp))
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, danger: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val p = LocalPalette.current
    GlowIcon(if (danger) Ic.trash else Ic.restore, if (danger) p.badText else p.accentText, 56.dp)
    Text(title, style = T.title, color = p.text, textAlign = TextAlign.Center)
    Text(text, style = T.body, color = p.muted, textAlign = TextAlign.Center)
    if (danger) {
        GhostButton(confirm, Modifier.fillMaxWidth(), color = p.badText, onClick = onConfirm)
    } else {
        PrimaryButton(confirm, Modifier.fillMaxWidth(), onClick = onConfirm)
    }
    GhostButton("Cancelar", Modifier.fillMaxWidth(), onClick = onCancel)
}

private fun shortPath(path: String): String {
    val parts = path.split('/').filter { it.isNotEmpty() }
    return if (parts.size <= 3) path else "…/" + parts.takeLast(3).joinToString("/")
}
