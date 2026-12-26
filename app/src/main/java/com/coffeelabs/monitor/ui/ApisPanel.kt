package com.coffeelabs.monitor.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import com.coffeelabs.monitor.ApiProbe
import com.coffeelabs.monitor.data.AppApiBook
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.assistant.ApiPanel
import com.coffeelabs.monitor.assistant.ApiRow
import com.coffeelabs.monitor.assistant.ApisUi
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.ui.kit.Bullet
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.Toggle
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.delay

private val apiShape = RoundedCornerShape(20.dp)

private tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}

/**
 * Aba APIs: cada conector de internet do Hélio, se está ligado ou não, e a chave para ligar/desligar.
 * Desligar vale na hora. Ligar abre uma porta para fora, então pede a digital (o PIN não vale).
 */
@Composable
fun ApisPanel(
    ui: ApisUi,
    dark: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Conectores",
    onChats: () -> Unit,
    onPanic: () -> Unit,
    onTheme: () -> Unit,
    onRefresh: () -> Unit,
    /** (id do conector, ligar?) */
    onSet: (String, Boolean) -> Unit,
    /** Chave geral: true = internet do Hélio ligada (sai do modo offline). */
    onOnline: (Boolean) -> Unit,
    onChat: () -> Unit,
    /** Validar app (null = fechado). */
    probe: ApiProbe? = null,
    onProbeOpen: () -> Unit = {},
    onProbeFind: (String) -> Unit = {},
    onProbeCall: (List<String>) -> Unit = {},
    onProbeClose: () -> Unit = {},
    /** "APIs dos apps": chamar de novo e tirar (chave = pacote|porta). */
    onAppApiCall: (String) -> Unit = {},
    onAppApiRemove: (String) -> Unit = {},
    /** Digital passou (a aba abre). */
    onUnlock: () -> Unit = {},
    /** Qualquer toque: segura a tranca de 2 minutos. */
    onTouch: () -> Unit = {},
    /** Faxina: desligar estes conectores parados. */
    onCleanup: (List<String>) -> Unit = {},
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    // aba aberta: sem print, sem gravação de tela e sem miniatura nos apps recentes
    DisposableEffect(Unit) {
        val w = ctx.hostActivity()?.window
        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var failed by remember { mutableStateOf<String?>(null) }
    // enquanto a aba está aberta: um download pode ligar um conector sozinho, a trava pode cortar tudo
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            now = System.currentTimeMillis()
            onRefresh()
        }
    }
    // ligar sempre passa pela digital; desligar é na hora
    val change: (String, Boolean, () -> Unit) -> Unit = { label, turningOn, apply ->
        if (!ApiPanel.needsFingerprint(turningOn)) { failed = null; apply() }
        else {
            val a = ctx.hostActivity()
            if (a == null) failed = "Não consegui abrir a digital agora."
            else AppLock.promptBiometric(
                a, "Ligar $label",
                onOk = { failed = null; apply() },
                onFail = { why -> failed = if (why == AppLock.CANCELED) null else "Não liguei: $why" },
            )
        }
    }
    // entrar pede a digital (na primeira vez já abre o pedido)
    val unlock: () -> Unit = {
        val a = ctx.hostActivity()
        if (a == null) failed = "Não consegui abrir a digital agora."
        else AppLock.promptBiometric(
            a, "Abrir os Conectores",
            onOk = { failed = null; onUnlock() },
            onFail = { why -> failed = if (why == AppLock.CANCELED) null else "Não abri: $why" },
        )
    }
    LaunchedEffect(Unit) { if (!ui.unlocked) unlock() }
    Column(
        modifier.fillMaxWidth().pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); onTouch() } } }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // topo: título · chats · tema · trava
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "apis", title, if (!ui.unlocked) "trancado" else if (ui.offline) "modo offline" else "quem pode usar a internet",
            big = when { !ui.unlocked -> "Portão do Hélio"; ui.offline -> "Tudo cortado"; else -> com.coffeelabs.monitor.ui.kit.PanelLogic.count(ui.rows.count { it.live }, "ligado", "ligados") },
            sub = if (!ui.unlocked) "Toda a internet dele passa por aqui" else "de ${ui.rows.size} conectores",
            statusColor = if (ui.offline) p.warn else null, oldStatus = ApiPanel.summary(ui),
        )

        if (!ui.unlocked) {
            if (com.coffeelabs.monitor.ui.kit.Look2.on) com.coffeelabs.monitor.ui.kit.PanelLock(ui.note ?: "Tranca sozinho com 2 minutos sem uso e quando você sai do Hélio.", failed, onUnlock = unlock)
            else Column(
                Modifier.fillMaxWidth().glass(p, apiShape, elevation = 10.dp).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("🔒 As APIs pedem a digital", style = T.bodyStrong, color = p.text)
                Text(ui.note ?: "Aqui ficam as chaves da internet do Hélio e as portas dos apps. Trancam sozinhas com 2 minutos sem uso ou quando você sai do Hélio.", style = T.small, color = p.muted)
                failed?.let { Text(it, style = T.small, color = p.bad) }
                GhostButton("Abrir com a digital", Modifier.fillMaxWidth(), onClick = unlock)
            }
            // 1.0.0: o "voltar para a conversa" é a seta da faixa de chat embaixo
            return@Column
        }
        // ---------- chave geral ----------
        Row(
            Modifier.fillMaxWidth().glass(p, apiShape, elevation = 10.dp).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Bullet(if (ui.offline) p.bad else p.good, 8.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Internet do Hélio", style = T.bodyStrong, color = p.text)
                Text(
                    if (ui.offline) "Modo offline: todas cortadas. A vigia do celular e da casa continua."
                    else "Ligada só para as APIs abaixo que estão ligadas.",
                    style = T.small, color = p.muted,
                )
            }
            Toggle(!ui.offline, if (ui.offline) "Ligar a internet do Hélio" else "Desligar a internet do Hélio") { on ->
                change("a internet do Hélio", on) { onOnline(on) }
            }
        }
        failed?.let { Text(it, style = T.small, color = p.bad) }
        ui.note?.let { Text(it, style = T.small, color = p.text) }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // validar um app: ver as portas dele e chamar as que você escolher
            item(key = "_validar") {
                if (probe == null) GhostButton("🔎 Validar app: ver e chamar as portas", Modifier.fillMaxWidth(), onClick = onProbeOpen)
                else ProbeCard(probe, onProbeFind, onProbeCall, onProbeClose)
            }
            if (ui.appApis.isNotEmpty()) {
                item(key = "_apps_titulo") { Text("APIs dos apps (já funcionaram)", style = T.bodyStrong, color = p.text, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) }
                items(ui.appApis, key = { "app:" + it.key }) { e -> AppApiCard(e, now, { onAppApiCall(e.key) }, { onAppApiRemove(e.key) }) }
                item(key = "_conectores_titulo") { Text("Conectores de internet do Hélio", style = T.bodyStrong, color = p.text, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) }
            }
            // faxina: conectores ligados e parados há 30 dias
            if (ui.idle.isNotEmpty()) item(key = "_faxina") { CleanupCard(ui.idle, onCleanup) }
            items(ui.rows, key = { it.id }) { r -> ApiCard(r, now) { on -> change(r.label, on) { onSet(r.id, on) } } }
            if (ui.diary.isNotEmpty()) {
                item(key = "_diario_titulo") { Text("📒 Diário de chamadas", style = T.bodyStrong, color = p.text, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) }
                items(ui.diary) { d ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
                        Text("${if (d.ok) "✓" else "✗"} ${d.title} · ${ApiPanel.age(d.time, now)}", style = T.small, color = if (d.ok) p.text else p.bad, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(d.detail, style = T.small, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item(key = "_nota") {
                Text(
                    "Fora desta lista o portão recusa qualquer site. Desligar vale na hora; ligar pede a sua digital.",
                    style = T.small, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ApiCard(r: ApiRow, now: Long, onToggle: (Boolean) -> Unit) {
    val p = LocalPalette.current
    val dot = when {
        r.live -> p.good
        r.on -> p.warn // ligada, mas cortada pelo modo offline
        else -> p.faint
    }
    Row(
        Modifier.fillMaxWidth().glass(p, apiShape, elevation = 6.dp).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Bullet(dot, 8.dp)
                Text(r.label, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(r.state, style = T.small, color = if (r.live) p.goodText else p.muted, maxLines = 1)
            }
            Text("Envia: ${r.what}", style = T.small, color = p.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("Para: ${r.hosts}", style = T.small, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            r.note?.let { Text(it, style = T.small, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Text(ApiPanel.usage(r, now), style = T.small, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            r.lastBlocked?.let { Text("🚫 Barrada: $it", style = T.small, color = p.bad, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        Toggle(r.on, if (r.on) "Desligar ${r.label}" else "Ligar ${r.label}", onToggle)
    }
}

@Composable
private fun ProbeCard(pr: ApiProbe, onFind: (String) -> Unit, onCall: (List<String>) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    var name by remember(pr.query) { mutableStateOf(pr.query) }
    var picked by remember(pr.pkg) { mutableStateOf(emptySet<String>()) }
    Column(
        Modifier.fillMaxWidth().glass(p, apiShape, elevation = 8.dp).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("🔎 Validar app", style = T.bodyStrong, color = p.text)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val shape = RoundedCornerShape(14.dp)
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                singleLine = true,
                textStyle = T.body.copy(color = p.text),
                cursorBrush = SolidColor(p.text),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (name.isNotBlank()) onFind(name) }),
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).clip(shape).background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, p.muted.copy(alpha = 0.4f), shape).padding(horizontal = 14.dp, vertical = 12.dp),
                decorationBox = { inner -> if (name.isEmpty()) Text("Qual app? (ex.: Spotify)", style = T.body, color = p.muted); inner() },
            )
            GhostButton("Ver portas") { if (name.isNotBlank()) onFind(name) }
        }
        pr.busy?.let { Text("⏳ $it", style = T.small, color = p.text) }
        pr.note?.let { Text(it, style = T.small, color = p.muted) }
        if (pr.pkg != null && pr.doors.isNotEmpty()) {
            Text("Portas do ${pr.label}:", style = T.small, color = p.text)
            pr.doors.forEach { d ->
                val can = d in pr.callable
                val on = d in picked
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = can && pr.busy == null, role = Role.Checkbox) { picked = if (on) picked - d else picked + d }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(if (!can) "·" else if (on) "☑" else "☐", style = T.bodyStrong, color = p.text)
                    Column(Modifier.weight(1f)) {
                        Text(d, style = T.small, color = if (can) p.text else p.muted)
                        val r = pr.results[d]
                        if (r != null) Text(r, style = T.small, color = if (r.startsWith("✓")) p.goodText else p.bad)
                        else if (!can) Text("só ver: o Hélio não chama essa", style = T.small, color = p.muted)
                    }
                }
            }
            GhostButton(
                if (picked.isEmpty()) "Escolha as portas para chamar" else "Chamar ${picked.size} selecionada(s)",
                Modifier.fillMaxWidth(),
            ) { if (picked.isNotEmpty() && pr.busy == null) onCall(picked.toList()) }
            if (pr.results.values.any { it.startsWith("✓") }) Text("As que funcionaram entraram em \"APIs dos apps\", aqui na aba.", style = T.small, color = p.goodText)
        }
        // todas as portas abertas, com o risco: as que não são de link ou comando ficam só para ver (o Hélio não chama)
        if (pr.pkg != null && pr.ports.isNotEmpty()) {
            Text("Portas abertas a outros apps: ${pr.ports.size} · ${com.coffeelabs.monitor.data.PortsLogic.tally(pr.ports)}", style = T.small, color = p.text)
            pr.ports.take(12).forEach { pt ->
                Column {
                    Text("${pt.risk.icon} ${pt.what}: ${pt.detail}", style = T.small, color = if (pt.risk == com.coffeelabs.monitor.data.PortsLogic.Risk.HIGH) p.bad else p.text)
                    if (pt.risk != com.coffeelabs.monitor.data.PortsLogic.Risk.LOW) Text(pt.why, style = T.small, color = p.muted)
                }
            }
            if (pr.ports.size > 12) Text("e mais ${pr.ports.size - 12}", style = T.small, color = p.muted)
        }
        GhostButton("Fechar", Modifier.fillMaxWidth(), onClick = onClose)
    }
}

@Composable
private fun AppApiCard(e: AppApiBook.Entry, now: Long, onCall: () -> Unit, onRemove: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().glass(p, apiShape, elevation = 6.dp).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Bullet(p.good, 8.dp)
                Text(e.label, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            Text(e.door, style = T.small, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Funcionou ${ApiPanel.age(e.time, now)}", style = T.small, color = p.muted, maxLines = 1)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GhostButton("Chamar", onClick = onCall)
            GhostButton("Tirar", color = p.bad, onClick = onRemove)
        }
    }
}

/** Faxina: lista os conectores parados há 30 dias e desliga com confirmação. */
@Composable
private fun CleanupCard(idle: List<com.coffeelabs.monitor.assistant.NetItem>, onCleanup: (List<String>) -> Unit) {
    val p = LocalPalette.current
    var sure by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().glass(p, apiShape, elevation = 8.dp).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("🗑️ Faxina", style = T.bodyStrong, color = p.text)
        Text("Ligados e sem uso há 30 dias: ${idle.joinToString(", ") { it.label }}. Menos portas abertas = menos risco.", style = T.small, color = p.muted)
        if (!sure) GhostButton("Desligar ${idle.size} sem uso", Modifier.fillMaxWidth(), color = p.warn) { sure = true }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Sim, desligar", Modifier.weight(1f), color = p.bad) { sure = false; onCleanup(idle.map { it.id }) }
            GhostButton("Cancelar", Modifier.weight(1f)) { sure = false }
        }
    }
}
