package com.coffeelabs.monitor.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.data.AppInventory
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.guard.HelioFirewall
import com.coffeelabs.monitor.ui.kit.Corner
import com.coffeelabs.monitor.ui.kit.PanelCta
import com.coffeelabs.monitor.ui.kit.PanelHead
import com.coffeelabs.monitor.ui.kit.PanelLook
import com.coffeelabs.monitor.ui.kit.PanelRow
import com.coffeelabs.monitor.ui.kit.PanelTabs
import com.coffeelabs.monitor.ui.kit.Toggle
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class FwNow(val rules: FwAppsLogic.Rules, val total: Boolean, val running: Boolean)

/** Todos os apps instalados neste perfil do celular (ligados ou não ao firewall). Só leitura. */
private fun installedApps(ctx: Context): List<FwAppsLogic.App> {
    val pm = ctx.packageManager
    val icons = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).mapNotNull { it.activityInfo?.packageName }.toSet()
    return AppInventory(ctx).installedPackages(PackageManager.GET_PERMISSIONS).mapNotNull { pi ->
        val ai = pi.applicationInfo ?: return@mapNotNull null
        FwAppsLogic.App(
            pi.packageName, runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pi.packageName), ai.uid,
            mine = ai.flags and ApplicationInfo.FLAG_SYSTEM == 0 || pi.packageName in icons,
            internet = pi.requestedPermissions?.contains(android.Manifest.permission.INTERNET) == true,
        )
    }
}

/**
 * O chat Firewall (2.2.0): no alto, a chave do firewall inteiro; embaixo, todos os apps instalados, cada um com a sua
 * chave. Cortar vale na hora; devolver a internet e desligar o firewall pedem a digital, pelos caminhos de sempre.
 * O resto (o que foi barrado, rede confiável, lembranças) mora na aba "Mais".
 */
@Composable
internal fun ColumnScope.FirewallPanel(name: String, visible: Boolean, onAction: (ChatAction) -> Unit, more: @Composable () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    // a lista de apps é lida ao abrir a tela; o estado do firewall, a cada 2 s (ele também muda pelo chat e pela barra)
    val apps by produceState<List<FwAppsLogic.App>?>(null, visible) {
        if (visible) withContext(Dispatchers.IO) { runCatching { installedApps(app) }.getOrNull() }?.let { value = it }
    }
    val now by produceState<FwNow?>(null, visible, tick) {
        while (visible) {
            withContext(Dispatchers.IO) {
                runCatching {
                    FwNow(
                        FwAppsLogic.Rules(HelioFirewall.blocked(app), HelioFirewall.bgOnly(app), HelioFirewall.trustedOnly(app), HelioFirewall.trustCut(app)),
                        HelioFirewall.total(app), HelioFirewall.running,
                    )
                }.getOrNull()
            }?.let { value = it }
            delay(2_000L)
        }
    }
    val v = now
    val rows = remember(apps, v?.rules) { val a = apps; if (a == null || v == null) null else FwAppsLogic.rows(a, v.rules, app.packageName) }
    val off = rows?.let { FwAppsLogic.off(it) } ?: v?.rules?.blocked?.size ?: 0
    val running = v?.running == true
    val total = v?.total == true

    fun digital(why: String, ok: () -> Unit) {
        val act = ctx.walletActivity()
        if (act == null) { note = "Não consegui abrir a digital agora."; return }
        busy = true
        AppLock.promptBiometric(
            act, why,
            onOk = { scope.launch { withContext(Dispatchers.IO) { runCatching(ok) }; note = null; busy = false; tick++ } },
            onFail = { w -> note = if (w == AppLock.CANCELED) null else "Não liberei: $w"; busy = false },
        )
    }

    fun set(r: FwAppsLogic.Row, on: Boolean) {
        if (busy) return
        if (FwPopLogic.needsFingerprint(on)) {
            val who = if (r.mark == FwAppsLogic.Mark.WITH) "${r.app.label} e ${r.mate}" else r.app.label
            digital("Liberar a internet: $who") {
                r.holders.forEach { HelioFirewall.setBlocked(app, it, false) }
                HelioFirewall.noteRoom(app, "🔓 $who: internet de volta (pela tela do Firewall, com a digital).")
            }
            return
        }
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    HelioFirewall.setBlocked(app, r.app.pkg, true)
                    if (!HelioFirewall.on(app)) HelioFirewall.turnOn(app)
                    HelioFirewall.noteRoom(app, "🧱 ${r.app.label} ficou sem internet (pela tela do Firewall).")
                    HelioFirewall.ready(app)
                }.getOrDefault(false)
            }
            busy = false; tick++
            // falta o "sim" do Android para a VPN do Hélio: a tela dele abre agora
            if (!ok) onAction(ChatAction("Ligar o firewall", ChatAction.Kind.FIREWALL, query = "on"))
        }
    }

    fun lockAll() {
        if (busy) return
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { HelioFirewall.cutAll(app) }.getOrDefault(false) }
            note = if (ok) null else "Falta o \"sim\" do Android: ligue a chave do alto e tente de novo."
            busy = false; tick++
        }
    }

    PanelHead(
        "firewall", name, when { v == null -> "lendo…"; running -> "ligado"; else -> "desligado" },
        big = v?.let { FwPopLogic.head(off, total, running).first } ?: "Lendo…",
        sub = v?.let { FwPopLogic.head(off, total, running).second }.orEmpty(),
        statusColor = if (running) p.goodText else if (v != null && (total || off > 0)) p.badText else null,
        trailing = {
            // desligar passa pela digital e ligar pelo "sim" do Android: os caminhos de sempre
            if (v != null) Toggle(running, if (running) "Desligar o firewall, com a digital" else "Ligar o firewall") { on ->
                if (!busy) onAction(ChatAction(if (on) "Ligar o firewall" else "Desligar o firewall", ChatAction.Kind.FIREWALL, query = if (on) "on" else "off"))
            }
        },
    )
    PanelTabs(listOf("Todos", "Sem internet", "Mais"), tab) { tab = it }
    note?.let { Text(it, style = T.small, color = p.badText, modifier = Modifier.padding(horizontal = 8.dp)) }
    if (tab == 2) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item { more() }
            item { Spacer(Modifier.height(8.dp)) }
        }
        return
    }
    AppSearch(query) { query = it }
    val list = remember(rows, query, tab) { FwAppsLogic.shown(rows.orEmpty(), query, onlyOff = tab == 1) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        if (query.isBlank()) item(key = "geral") {
            PanelCta(if (total) "Encerrar o bloqueio geral · digital" else "Travar todos, menos o Hélio", Modifier.fillMaxWidth().padding(bottom = 6.dp), enabled = v != null && !busy) {
                if (total) digital("Encerrar o bloqueio geral") { HelioFirewall.release(app) } else lockAll()
            }
        }
        if (rows == null || list.first.isEmpty() && list.second.isEmpty()) item(key = "vazio") {
            Text(
                when { rows == null -> "Lendo os apps…"; query.isNotBlank() -> "Nenhum app com esse nome."; else -> "Nenhum app cortado." },
                style = T.body, color = p.muted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
            )
        }
        for ((title, part) in listOf("Seus apps" to list.first, "Do sistema" to list.second)) {
            if (part.isEmpty()) continue
            item(key = title) {
                Text(
                    "$title · ${part.size}", style = T.small, color = p.muted,
                    modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
                )
            }
            items(part, key = { it.app.pkg }) { r ->
                AppRow(r, FwAppsLogic.note(r, running, total)) {
                    if (r.hasKey && !total) Toggle(r.on, if (r.on) "Cortar a internet: ${r.app.label}" else "Devolver a internet, com a digital: ${r.app.label}") { on -> set(r, on) }
                }
            }
        }
        item(key = "fim") { Spacer(Modifier.height(8.dp)) }
    }
}

/** A busca da lista: fina, com a lupa e o "limpar". */
@Composable
private fun AppSearch(query: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(Corner.Pill).background(p.text.copy(alpha = 0.06f)).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Ic.search, contentDescription = null, tint = p.muted, modifier = Modifier.size(18.dp))
        BasicTextField(
            value = query, onValueChange = { onChange(it.take(60)) }, singleLine = true,
            textStyle = T.body.copy(color = p.text), cursorBrush = SolidColor(PanelLook.accent),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            modifier = Modifier.weight(1f),
            decorationBox = { inner -> if (query.isEmpty()) Text("Buscar app", style = T.body, color = p.muted); inner() },
        )
        if (query.isNotEmpty()) Box(
            Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Limpar a busca") { onChange("") },
            contentAlignment = Alignment.Center,
        ) { Icon(Ic.close, contentDescription = "Limpar a busca", tint = p.muted, modifier = Modifier.size(16.dp)) }
    }
}

private val iconCache = LruCache<String, ImageBitmap>(160)

/** Uma linha: ícone, nome, o que há a dizer e a chave. Tocar no nome abre o app. */
@Composable
private fun AppRow(r: FwAppsLogic.Row, note: String, end: @Composable () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val icon by produceState(iconCache.get(r.app.pkg), r.app.pkg) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching { ctx.packageManager.getApplicationIcon(r.app.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }?.also { iconCache.put(r.app.pkg, it) }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "abrir ${r.app.label}") { openApp(ctx, r.app.pkg) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.text.copy(alpha = 0.05f)), contentAlignment = Alignment.Center) {
                icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(32.dp)) }
            }
            Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(r.app.label, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note.isNotEmpty()) Text(
                    note, style = T.small.copy(fontSize = 12.5.sp, lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (note.startsWith("sem internet")) p.badText else p.muted,
                )
            }
        }
        end()
    }
}
