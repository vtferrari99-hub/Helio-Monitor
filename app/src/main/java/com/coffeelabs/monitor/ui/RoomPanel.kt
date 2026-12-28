package com.coffeelabs.monitor.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.RoomsUi
import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.brain.ManualLogic
import com.coffeelabs.monitor.data.LanLogic
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.TrustStore
import com.coffeelabs.monitor.guard.LanWatch
import com.coffeelabs.monitor.store.StoreLogic
import com.coffeelabs.monitor.store.StoreStats
import com.coffeelabs.monitor.store.HelioStore
import com.coffeelabs.monitor.ui.kit.Look2
import com.coffeelabs.monitor.ui.kit.PanelCta
import com.coffeelabs.monitor.ui.kit.PanelHead
import com.coffeelabs.monitor.ui.kit.PanelLock
import com.coffeelabs.monitor.ui.kit.PanelLogic
import com.coffeelabs.monitor.ui.kit.PanelRow
import com.coffeelabs.monitor.ui.kit.PanelValue
import com.coffeelabs.monitor.ui.kit.Toggle
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** Recados entre a conversa e a tela dos chats no layout padrão. Nada aqui é gravado. */
object RoomBus {
    /** A conversa aberta por cima da tela (a faixa embaixo abre; "Voltar" recolhe). */
    val showChat = MutableStateFlow(false)
}

/**
 * Casa, Segurança, Pesquisas, Storm, Storage, Manual e Firewall no layout padrão (2.1.0). As linhas fazem os pedidos de
 * sempre ([MonitorViewModel.ask]) e a resposta abre na conversa. Com as memórias trancadas, só a digital aparece.
 */
@Composable
internal fun RoomPanel(
    vm: MonitorViewModel,
    id: String,
    rooms: RoomsUi,
    visible: Boolean,
    modifier: Modifier,
    /** Escreve no campo de baixo, para você completar ou enviar. */
    onDraft: (String) -> Unit,
    onMemory: (() -> Unit)?,
    onAction: (ChatAction) -> Unit,
) {
    val ask: (String) -> Unit = { q -> RoomBus.showChat.value = true; vm.ask(q) }
    val go: (RoomLogic.Line) -> Unit = { l -> if (l.draft.isNotEmpty()) onDraft(l.draft) else ask(l.ask) }
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rooms.locked) {
            PanelHead(id, rooms.name, "trancado", big = "Trancado", sub = "Junto com as memórias")
            PanelLock("Nada foi apagado. As memórias dos chats só abrem com a sua digital ou o PIN do celular.", null, "Destrancar com a digital") {
                onAction(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK))
            }
            return@Column
        }
        // 2.2.0: o Firewall tem a lista de todos os apps; as linhas dos outros chats ficam na aba "Mais" dele
        if (id == "firewall") {
            FirewallPanel(rooms.name, visible, onAction) { RoomLines(id, rooms, go, onMemory) }
            return@Column
        }
        when (id) {
            "casa" -> HomeRoom(rooms.name, visible, ask)
            "seguranca" -> SafetyRoom(vm, rooms.name, ask)
            "storage" -> StorageRoom(rooms.name, visible, ask)
            "manual" -> ManualHead(rooms.name)
            "storm" -> PanelHead(id, rooms.name, "revisor de código · só leitura", big = "Cole o código", sub = "Eu procuro falhas de segurança")
            else -> PanelHead(id, rooms.name, "sempre com a fonte", big = "O que procurar?", sub = "Escreva embaixo ou escolha")
        }
        val scroll = rememberScrollState()
        // 1.3.0: o Manual abre os assuntos ali mesmo; cada página nova começa do alto
        if (id == "manual") LaunchedEffect(ManualNav.at) { scroll.scrollTo(0) }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (id) {
                "casa" -> HomeRows(visible, ask)
                "seguranca" -> SafetyRows(vm, ask)
                "storage" -> StorageRows(visible, ask)
                "manual" -> ManualRows()
                "storm" -> { val ctx = LocalContext.current; PanelCta("Colar código", Modifier.fillMaxWidth()) { onDraft(RoomLogic.paste(clip(ctx))) } }
                "pesquisas" -> PanelCta("Pesquisa profunda", Modifier.fillMaxWidth()) { onDraft("pesquisa profunda sobre ") }
            }
            val (label, q) = RoomLogic.cta(id)
            // as Novidades do Manual são uma linha dele (abrem ali mesmo), não um pedido para a conversa
            if (q.isNotEmpty() && id != "manual") PanelCta(label, Modifier.fillMaxWidth()) { ask(q) }
            RoomLines(id, rooms, go, onMemory)
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** As linhas do chat e as lembranças dele. */
@Composable
private fun RoomLines(id: String, rooms: RoomsUi, go: (RoomLogic.Line) -> Unit, onMemory: (() -> Unit)?) {
    val lines = RoomLogic.lines(id)
    Column {
        lines.forEachIndexed { i, l -> PanelRow(l.title, l.sub, last = onMemory == null && i == lines.lastIndex, onClick = { go(l) }) }
        if (onMemory != null) PanelRow("Lembranças", memoryLine(rooms), last = true, onClick = onMemory)
    }
}

private fun memoryLine(r: RoomsUi): String = when {
    r.facts.isEmpty() -> "As últimas conversas deste chat"
    else -> "Lembro de " + PanelLogic.count(r.facts.size, "coisa", "coisas")
}

/** O que está copiado, só quando você toca em "Colar código" (o Android avisa que o Hélio leu). */
private fun clip(ctx: Context): String? = runCatching {
    ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
}.getOrNull()

// ---------- Casa ----------

private data class HomeView(val items: List<LanLogic.Item>, val watching: Boolean)

@Composable
private fun homeView(visible: Boolean, tick: Int = 0): HomeView? {
    val app = LocalContext.current.applicationContext
    val v by produceState<HomeView?>(null, visible, tick) {
        while (visible) {
            value = withContext(Dispatchers.IO) { runCatching { HomeView(LanWatch.lastItems(app).second, LanWatch.anyWatched(app)) }.getOrNull() }
            delay(4_000L)
        }
    }
    return v
}

@Composable
private fun HomeRoom(name: String, visible: Boolean, ask: (String) -> Unit) {
    val v = homeView(visible)
    val fresh = v?.items.orEmpty().count { !it.known }
    PanelHead(
        "casa", name, if (v?.watching == true) "vigiando a rede" else "rede de casa",
        big = when { v == null -> "Lendo…"; v.items.isEmpty() -> "Ainda não olhei"; else -> PanelLogic.count(v.items.size, "aparelho", "aparelhos") },
        sub = when { v == null -> ""; v.items.isEmpty() -> "Toque em Verificar a rede"; fresh > 0 -> PanelLogic.count(fresh, "que você ainda não confirmou", "que você ainda não confirmou"); else -> "Na última varredura, todos conhecidos" },
        statusColor = if (v?.watching == true) LocalPalette.current.goodText else null,
    )
}

@Composable
private fun HomeRows(visible: Boolean, ask: (String) -> Unit) {
    val p = LocalPalette.current
    val v = homeView(visible) ?: return
    // os que você ainda não confirmou vêm primeiro
    val shown = v.items.sortedBy { it.known }.take(MAX_DEVICES)
    Column {
        PanelRow("Avisar aparelho novo", if (v.watching) "Confiro a cada 30 min" else "Desligado: ninguém é anunciado") {
            Toggle(v.watching, if (v.watching) "Parar de vigiar a rede" else "Vigiar a rede") { on -> ask(if (on) "vigiar minha rede" else "pare de vigiar a rede") }
        }
        shown.forEachIndexed { i, d ->
            PanelRow(d.display, d.ip, last = i == shown.lastIndex, dot = if (d.known) p.good else p.bad, onClick = { ask("detalhes do ${d.index}") }) {
                PanelValue(if (d.known) "conhecido" else "conferir", if (d.known) null else p.badText)
            }
        }
    }
    if (v.items.size > shown.size) Text("e mais ${v.items.size - shown.size}: Verificar a rede mostra todos.", style = T.small, color = p.muted, modifier = Modifier.padding(horizontal = 8.dp))
}

private const val MAX_DEVICES = 8

// ---------- Segurança ----------

private data class SafetyView(val high: List<Pair<String, String>>, val medium: List<Pair<String, String>>)

@Composable
private fun safetyView(vm: MonitorViewModel): SafetyView? {
    val app = LocalContext.current.applicationContext
    val report by vm.report.collectAsState()
    val v by produceState<SafetyView?>(null, report) {
        val r = report ?: return@produceState
        value = withContext(Dispatchers.IO) {
            // a mesma lista da esfera vermelha: sem o que você disse que conhece
            val all = runCatching { TrustStore.applyTo(app, r.findings) }.getOrDefault(r.findings)
            SafetyView(all.filter { it.severity == Severity.HIGH }.map { it.title to it.detail }, all.filter { it.severity == Severity.MEDIUM }.map { it.title to it.detail })
        }
    }
    LaunchedEffect(Unit) { if (vm.report.value == null) vm.scan() }
    return v
}

@Composable
private fun SafetyRoom(vm: MonitorViewModel, name: String, ask: (String) -> Unit) {
    val p = LocalPalette.current
    val v = safetyView(vm)
    val high = v?.high?.size ?: 0
    val medium = v?.medium?.size ?: 0
    PanelHead(
        "seguranca", name, if (high > 0) "precisa de você" else "vigiando o celular",
        big = RoomLogic.safety(high, medium, v != null),
        sub = when { v == null -> "Apps, proteções e Wi-Fi"; high + medium == 0 -> "Nada suspeito nos apps e nas proteções"; else -> "Toque para eu explicar" },
        statusColor = if (high > 0) p.badText else null,
    )
}

@Composable
private fun SafetyRows(vm: MonitorViewModel, ask: (String) -> Unit) {
    val p = LocalPalette.current
    val v = safetyView(vm) ?: return
    val shown = v.high.map { it to true } + v.medium.map { it to false }
    if (shown.isEmpty()) return
    Column {
        shown.take(6).forEachIndexed { i, (f, serious) ->
            PanelRow(f.first, f.second, last = i == minOf(shown.size, 6) - 1, dot = if (serious) p.bad else p.warn, onClick = { ask("qual o risco?") })
        }
    }
}

// ---------- Storage ----------

private data class StoreView(val stats: StoreStats, val on: Boolean)

@Composable
private fun storeView(visible: Boolean): StoreView? {
    val app = LocalContext.current.applicationContext
    val v by produceState<StoreView?>(null, visible) {
        while (visible) {
            value = withContext(Dispatchers.IO) { runCatching { HelioStore.init(app); StoreView(HelioStore.stats(app), HelioStore.on(app)) }.getOrNull() }
            delay(5_000L)
        }
    }
    return v
}

@Composable
private fun StorageRoom(name: String, visible: Boolean, ask: (String) -> Unit) {
    val v = storeView(visible)
    PanelHead(
        "storage", name, when { v == null -> "lendo…"; v.on -> "gravando sozinho, cifrado"; else -> "gravação pausada" },
        big = if (v == null) "Lendo…" else PanelLogic.count(v.stats.total, "registro", "registros"),
        sub = if (v == null) "" else "${v.stats.today} de hoje · ${Fmt.bytes(v.stats.bytes)} no celular",
        statusColor = if (v?.on == false) LocalPalette.current.warnText else null,
    )
}

@Composable
private fun StorageRows(visible: Boolean, ask: (String) -> Unit) {
    val v = storeView(visible) ?: return
    Column {
        // pausar pede a digital, pelo mesmo caminho de sempre
        PanelRow("Gravar sozinho", "A cada 15 min e a cada aviso") {
            Toggle(v.on, if (v.on) "Pausar a gravação" else "Retomar a gravação") { on -> ask(if (on) "retomar storage" else "pausar storage") }
        }
        val list = v.stats.bySource.take(6)
        list.forEachIndexed { i, (id, n) ->
            PanelRow(StoreLogic.label(id), last = i == list.lastIndex, onClick = { ask("storage ${id}") }) { PanelValue(n.toString()) }
        }
    }
}

// ---------- Manual ----------

/** 1.3.0: onde você está no Manual (assunto e grupo) e o manual já lido. Nada aqui é gravado. */
private object ManualNav {
    var at by androidx.compose.runtime.mutableStateOf(com.coffeelabs.monitor.brain.ManualBrowse.Place())
    var book: com.coffeelabs.monitor.brain.Manual? = null
}

@Composable
private fun manualBook(): com.coffeelabs.monitor.brain.Manual? {
    val app = LocalContext.current.applicationContext
    val v by produceState(ManualNav.book) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching { app.assets.open("helio/manual.md").bufferedReader().use { ManualLogic.parse(it.readText()) } }.getOrNull()
        }.also { ManualNav.book = it }
    }
    return v
}

/**
 * 1.3.0: o Manual é um manual de comandos, aberto ali mesmo: assunto, depois o grupo, depois os comandos. Antes,
 * tocar num assunto mandava "manual X" para a conversa e a tela mudava. A busca continua pela barra de escrever.
 */
@Composable
private fun ManualHead(name: String) {
    val m = manualBook()
    if (m == null) { PanelHead("manual", name, "lendo…", big = "Manual", sub = "Abra um assunto ou procure embaixo"); return }
    val page = com.coffeelabs.monitor.brain.ManualBrowse.page(m, ManualNav.at)
    val up = page.up
    androidx.activity.compose.BackHandler(enabled = up != null) { if (up != null) ManualNav.at = up }
    PanelHead("manual", name, "Hélio ${m.version}", big = page.big, sub = page.sub, onBack = if (up != null) ({ ManualNav.at = up }) else null)
}

@Composable
private fun ManualRows() {
    val m = manualBook() ?: return
    val p = LocalPalette.current
    val page = com.coffeelabs.monitor.brain.ManualBrowse.page(m, ManualNav.at)
    Column {
        if (page.intro.isNotBlank()) Text(page.intro, style = T.small.copy(fontSize = 13.sp, lineHeight = 18.sp), color = p.muted, modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp))
        page.rows.forEachIndexed { i, r ->
            PanelRow(r.title, r.sub, last = i == page.rows.lastIndex, onClick = { ManualNav.at = com.coffeelabs.monitor.brain.ManualBrowse.open(r) })
        }
        page.entries.forEachIndexed { i, e ->
            Column(
                Modifier.fillMaxWidth()
                    .drawBehind { if (i != page.entries.lastIndex) drawLine(p.text.copy(alpha = 0.08f), Offset(8.dp.toPx(), size.height), Offset(size.width - 8.dp.toPx(), size.height), 1.dp.toPx()) }
                    .padding(horizontal = 8.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(e.say, style = T.bodyStrong, color = p.text)
                if (e.does.isNotEmpty()) Text(e.does, style = T.small.copy(fontSize = 13.sp, lineHeight = 18.sp), color = p.muted)
            }
        }
    }
}
