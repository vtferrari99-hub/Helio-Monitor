package com.coffeelabs.monitor.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.assistant.UsbBus
import com.coffeelabs.monitor.data.UsbLogic
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.guard.UsbGuard
import com.coffeelabs.monitor.store.UsbStore
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.Pill
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val usbShape = RoundedCornerShape(20.dp)

/** O que a tela do USBc mostra (lido fora da tela principal, de 3 em 3 s e a cada mudança). */
private class UsbView(
    val lock: UsbLogic.Lock,
    val checks: List<UsbLogic.Check>,
    val now: List<UsbGuard.Now>,
    val seen: List<UsbLogic.Seen>,
    val events: List<UsbLogic.Event>,
    val touchOn: Boolean,
)

private fun loadView(ctx: android.content.Context): UsbView {
    UsbStore.init(ctx)
    UsbGuard.checkRelock(ctx)
    return UsbView(UsbGuard.lock(ctx), UsbGuard.checks(ctx), UsbGuard.now(ctx), UsbStore.seen(), UsbStore.events(), UsbGuard.touchOn())
}

/**
 * Chat USBc (1.70.0): a porta USB-C. A conversa fica recolhida na faixa de chat embaixo (como na Wallet).
 * Abas: Porta (trava e plugado agora), Aparelhos (um card por aparelho, alertas à parte e a linha do tempo de cada um)
 * e Confiança (o que não gera aviso). Ligar e desligar a trava, confiar e tirar da lista pedem a digital.
 */
@Composable
fun UsbPanel(
    dark: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
    title: String = "USBc",
    /** Ligar (true) ou pausar (false) a trava: o Hélio pede a digital e o Hélio Toque faz o resto. */
    onLock: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val changed by UsbGuard.changed.collectAsState()
    val tab by UsbBus.tab.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible) { while (visible) { delay(3_000); tick++ } }
    var view by remember { mutableStateOf<UsbView?>(null) }
    LaunchedEffect(changed, tick) { view = withContext(Dispatchers.IO) { runCatching { loadView(ctx) }.getOrNull() } }
    var open by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tab) { open = null }

    // trocar o que fica guardado: fora da tela principal, e a tela relê em seguida
    val io: (() -> Unit) -> Unit = { f -> scope.launch { withContext(Dispatchers.IO) { runCatching { f() } }; UsbGuard.refresh() } }
    val digital: (String, () -> Unit) -> Unit = { why, ok ->
        val a = ctx.walletActivity()
        if (a == null) note = "Não consegui abrir a digital agora."
        else AppLock.promptBiometric(a, why, onOk = { note = null; ok() }, onFail = { w -> note = if (w == AppLock.CANCELED) null else "Não fiz: $w" })
    }

    val v = view
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "usbc", title,
            when {
                v == null -> "lendo a porta…"
                v.lock.on -> "trava ligada · vigiando o cabo"
                v.lock.offAt > 0L -> "trava desligada · religa em ${UsbLogic.minutesLeft(v.lock, System.currentTimeMillis())} min"
                else -> "trava desligada"
            },
            big = when { v == null -> "Lendo…"; v.now.isEmpty() -> "Porta livre"; else -> v.now.first().title },
            sub = when { v == null -> ""; v.now.isEmpty() -> "Nada plugado agora"; v.now.size == 1 -> v.now.first().detail; else -> "${v.now.size} coisas na porta" },
            statusColor = if (v?.lock?.on == true) p.goodText else null,
        )
        if (com.coffeelabs.monitor.ui.kit.Look2.on) com.coffeelabs.monitor.ui.kit.PanelTabs(listOf("Porta", "Aparelhos", "Confiança"), tab.coerceIn(0, 2)) { UsbBus.tab.value = it; open = null }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Porta", tab == 0) { UsbBus.tab.value = 0; open = null }
            Pill("Aparelhos", tab == 1) { UsbBus.tab.value = 1; open = null }
            Pill("Confiança", tab == 2) { UsbBus.tab.value = 2; open = null }
        }
        note?.let { Text(it, style = T.small, color = p.bad) }
        if (v == null) return@Column

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val detail = open?.let { k -> v.seen.firstOrNull { it.key == k } }
            when {
                detail != null -> DeviceDetail(
                    detail, v.events.filter { it.key == detail.key },
                    onBack = { open = null },
                    onRename = { n -> io { UsbStore.rename(detail.key, n) } },
                    onTrust = { on -> digital(if (on) "Confiar em ${detail.name}" else "Tirar ${detail.name} da lista") { io { UsbStore.trust(detail.key, on) } } },
                    onForget = { open = null; io { UsbStore.forget(detail.key) } },
                )
                tab == 0 -> {
                    LockCard(v, onLock)
                    NowCard(v) { k -> UsbBus.tab.value = 1; open = k }
                    v.seen.firstOrNull { UsbLogic.needsName(it) && System.currentTimeMillis() - it.last < 6 * 3_600_000L }?.let { s ->
                        NameAsk(s) { n -> io { UsbStore.rename(s.key, n) } }
                    }
                }
                tab == 1 -> DevicesTab(v, onOpen = { open = it }, onClear = { io { UsbStore.clearEvents() } })
                else -> TrustTab(v, onRemove = { s -> digital("Tirar ${s.name} da lista") { io { UsbStore.trust(s.key, false) } } })
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun levelColor(l: UsbLogic.Level): Color {
    val p = LocalPalette.current
    return when (l) { UsbLogic.Level.OK -> p.good; UsbLogic.Level.WARN -> p.warn; UsbLogic.Level.BAD -> p.bad }
}

@Composable
private fun Mark(ok: Boolean?) {
    val p = LocalPalette.current
    val c = when (ok) { true -> p.good; false -> p.warn; null -> p.muted }
    Box(Modifier.size(18.dp).clip(CircleShape).background(c.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
        Text(when (ok) { true -> "✓"; false -> "!"; null -> "·" }, style = T.tiny, color = c)
    }
}

/** A trava: estado, as conferências e o botão (a digital é pedida pelo Hélio antes do Hélio Toque). */
@Composable
private fun LockCard(v: UsbView, onLock: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(p, usbShape, elevation = 10.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Trava USB", style = T.bodyStrong, color = p.text)
                Text("Ligar e desligar só com a sua digital", style = T.small, color = p.muted)
            }
            Text(
                if (v.lock.on) "Ligada" else "Desligada", style = T.tiny, color = if (v.lock.on) p.good else p.warn,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background((if (v.lock.on) p.good else p.warn).copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        v.checks.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(c.ok)
                Spacer(Modifier.width(10.dp))
                Text(c.label, style = T.body, color = p.text, modifier = Modifier.weight(1f))
                Text(c.value, style = T.small, color = when (c.ok) { true -> p.good; false -> p.warn; null -> p.muted })
            }
        }
        if (!v.touchOn) Text("A trava usa o Hélio Toque para mexer no Bloqueador e na depuração. Ligue ele uma vez (diga \"hélio toque\").", style = T.small, color = p.warn)
        if (v.lock.on) GhostButton("Desligar com a digital", Modifier.fillMaxWidth()) { onLock(false) }
        else PrimaryButton("Ligar com a digital", Modifier.fillMaxWidth()) { onLock(true) }
        Text(
            if (v.lock.on) "Desligada, ela volta sozinha em 10 minutos." else "Ligada: Bloqueador automático da Samsung ligado, depuração USB desligada e teclado estranho no cabo tranca a tela.",
            style = T.small, color = p.muted,
        )
    }
}

/** O que está na porta agora. */
@Composable
private fun NowCard(v: UsbView, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(p, usbShape, elevation = 8.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("PLUGADO AGORA", style = T.label, color = p.muted)
        if (v.now.isEmpty()) Text("Porta livre.", style = T.body, color = p.text)
        v.now.forEach { n ->
            val s = n.seen
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (s != null) Modifier.pressable(label = "Ver ${n.title}") { onOpen(s.key) } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(n.title, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(n.detail, style = T.small, color = p.muted, maxLines = 2)
                }
                if (s != null) Badge(UsbLogic.badge(s), levelColor(UsbLogic.level(s)))
            }
        }
    }
}

@Composable
private fun Badge(text: String, c: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(5.dp))
        Text(text, style = T.tiny, color = c, maxLines = 1)
    }
}

/** Palpite sem nome seu: "que carregador é esse?". */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun NameAsk(s: UsbLogic.Seen, onName: (String) -> Unit) {
    val p = LocalPalette.current
    var typing by remember(s.key) { mutableStateOf(false) }
    var draft by remember(s.key) { mutableStateOf("") }
    val pc = s.kind == UsbLogic.Kind.COMPUTER
    Column(Modifier.fillMaxWidth().glass(p, usbShape, elevation = 8.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("APARELHO NOVO", style = T.label, color = p.accent)
        Text("${s.name}, em ${s.where}. ${if (pc) "Que computador é esse?" else "Que carregador é esse?"}", style = T.body, color = p.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = if (pc) listOf("PC de casa", "PC do trabalho") else listOf("Carregador de casa", "Carregador do trabalho", "Carregador do carro")
            chips.forEach { c -> Pill(c.substringAfter(" ").replaceFirstChar { it.uppercase() }, false) { onName(c) } }
            Pill("Outro nome", typing) { typing = true }
        }
        if (typing) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicTextField(
                value = draft, onValueChange = { draft = it.take(40) }, singleLine = true,
                textStyle = T.body.copy(color = p.text), cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (draft.trim().length >= 2) onName(draft.trim()) }),
                modifier = Modifier.weight(1f).glass(p, RoundedCornerShape(14.dp), elevation = 2.dp).padding(horizontal = 12.dp, vertical = 12.dp),
                decorationBox = { inner -> if (draft.isEmpty()) Text("Nome", style = T.body, color = p.muted); inner() },
            )
            GhostButton("Salvar") { if (draft.trim().length >= 2) onName(draft.trim()) }
        }
        Text("É palpite: carregador e computador não dizem quem são. Reconheço pela ${if (pc) "rede" else "potência e pelo lugar"}; se errar, me corrige.", style = T.small, color = p.muted)
    }
}

/** Aparelhos: alertas em linha própria e um card por aparelho. */
@Composable
private fun DevicesTab(v: UsbView, onOpen: (String) -> Unit, onClear: () -> Unit) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val alerts = v.events.filter { it.level != UsbLogic.Level.OK }
    if (alerts.isNotEmpty()) {
        Text("ALERTAS · cada um fica separado", style = T.label, color = p.muted, modifier = Modifier.padding(start = 4.dp))
        alerts.take(10).forEach { e ->
            Row(Modifier.fillMaxWidth().glass(p, RoundedCornerShape(16.dp), elevation = 4.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(levelColor(e.level)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.title, style = T.bodyStrong, color = p.text, maxLines = 2)
                    Text(e.detail, style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(UsbLogic.ago(e.time, now), style = T.small, color = p.muted)
            }
        }
        Text(
            "Limpar alertas", style = T.small, color = p.muted,
            modifier = Modifier.heightIn(min = 44.dp).pressable(label = "Limpar alertas", onClick = onClear).padding(start = 4.dp, top = 12.dp, bottom = 12.dp),
        )
    }
    Text("APARELHOS · um card por aparelho", style = T.label, color = p.muted, modifier = Modifier.padding(start = 4.dp))
    if (v.seen.isEmpty()) Text("Nada passou pela porta ainda. O que for plugado entra sozinho.", style = T.body, color = p.muted, modifier = Modifier.padding(start = 4.dp))
    v.seen.forEach { s ->
        Row(
            Modifier.fillMaxWidth().glass(p, RoundedCornerShape(16.dp), elevation = 4.dp).heightIn(min = 56.dp)
                .pressable(label = "Ver ${s.name}") { onOpen(s.key) }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.name, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${UsbLogic.times(s.count)} · última ${UsbLogic.ago(s.last, now)}", style = T.small, color = p.muted, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(UsbLogic.sureLabel(s), style = T.tiny, color = if (s.sure) p.good else p.warn)
                Badge(UsbLogic.badge(s), levelColor(UsbLogic.level(s)))
            }
        }
    }
}

/** Um aparelho: como o Hélio reconhece, a linha do tempo dele e o que dá para fazer. */
@Composable
private fun DeviceDetail(
    s: UsbLogic.Seen,
    events: List<UsbLogic.Event>,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onTrust: (Boolean) -> Unit,
    onForget: () -> Unit,
) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    var renaming by remember(s.key) { mutableStateOf(false) }
    var draft by remember(s.key) { mutableStateOf(s.name) }
    Text(
        "↩ Voltar", style = T.small, color = p.muted,
        modifier = Modifier.heightIn(min = 44.dp).pressable(label = "Voltar para a lista", onClick = onBack).padding(start = 4.dp, top = 12.dp, bottom = 12.dp),
    )
    Column(Modifier.fillMaxWidth().glass(p, usbShape, elevation = 10.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(s.name, style = T.title, color = p.text)
        Text("${UsbLogic.times(s.count)} desde ${UsbLogic.ago(s.first, now)} · diz ser: ${s.kind.label}", style = T.small, color = p.muted)
        Row { Text("Como reconheço", style = T.small, color = p.muted, modifier = Modifier.weight(1f)); Text(s.how, style = T.small, color = p.text, modifier = Modifier.weight(1.4f)) }
        Row { Text("Certeza", style = T.small, color = p.muted, modifier = Modifier.weight(1f)); Text(UsbLogic.sureLabel(s), style = T.small, color = if (s.sure) p.good else p.warn, modifier = Modifier.weight(1.4f)) }
        Row { Text("Primeira vez em", style = T.small, color = p.muted, modifier = Modifier.weight(1f)); Text(s.where, style = T.small, color = p.text, modifier = Modifier.weight(1.4f)) }
        if (renaming) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicTextField(
                value = draft, onValueChange = { draft = it.take(40) }, singleLine = true,
                textStyle = T.body.copy(color = p.text), cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (draft.trim().length >= 2) { onRename(draft.trim()); renaming = false } }),
                modifier = Modifier.weight(1f).glass(p, RoundedCornerShape(14.dp), elevation = 2.dp).padding(horizontal = 12.dp, vertical = 12.dp),
            )
            GhostButton("Salvar") { if (draft.trim().length >= 2) { onRename(draft.trim()); renaming = false } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Renomear", Modifier.weight(1f)) { renaming = !renaming }
            if (s.trusted) GhostButton("Tirar da lista", Modifier.weight(1f)) { onTrust(false) }
            else PrimaryButton("Confiar · digital", Modifier.weight(1f)) { onTrust(true) }
        }
        Text(if (s.trusted) "Na sua lista: não gera aviso." else "Fora da lista: aviso quando chegar (teclado tranca a tela com a trava ligada).", style = T.small, color = p.muted)
    }
    Text("LINHA DO TEMPO · 7 dias", style = T.label, color = p.muted, modifier = Modifier.padding(start = 4.dp))
    if (events.isEmpty()) Text("Nada nos últimos 7 dias.", style = T.small, color = p.muted, modifier = Modifier.padding(start = 4.dp))
    events.take(20).forEach { e ->
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(levelColor(e.level)))
            Spacer(Modifier.width(12.dp))
            Column {
                Text("${UsbLogic.ago(e.time, now)} · ${e.title}", style = T.bodyStrong, color = p.text)
                Text(e.detail, style = T.small, color = p.muted)
            }
        }
    }
    Text(
        "Esquecer este aparelho", style = T.small, color = p.muted,
        modifier = Modifier.heightIn(min = 44.dp).pressable(label = "Esquecer este aparelho", onClick = onForget).padding(start = 4.dp, top = 12.dp, bottom = 12.dp),
    )
}

/** Lista de confiança: o que está aqui não gera aviso. */
@Composable
private fun TrustTab(v: UsbView, onRemove: (UsbLogic.Seen) -> Unit) {
    val p = LocalPalette.current
    Text("O que está aqui não gera aviso. Entrar ou sair da lista pede a sua digital (entra pelo card do aparelho).", style = T.small, color = p.muted, modifier = Modifier.padding(start = 4.dp))
    val trusted = v.seen.filter { it.trusted }
    if (trusted.isEmpty()) Text("Ninguém na lista ainda.", style = T.body, color = p.muted, modifier = Modifier.padding(start = 4.dp))
    trusted.forEach { s ->
        Row(
            Modifier.fillMaxWidth().glass(p, RoundedCornerShape(16.dp), elevation = 4.dp).padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.name, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${s.kind.label.replaceFirstChar { it.uppercase() }} · ${UsbLogic.sureLabel(s)}", style = T.small, color = p.muted)
            }
            GhostButton("Tirar") { onRemove(s) }
        }
    }
}
