package com.coffeelabs.monitor.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.heading
import com.coffeelabs.monitor.ui.kit.Corner
import com.coffeelabs.monitor.ui.kit.Look2
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.ui.theme.Grotesk
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.InterFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A abertura dos chats (1.81.0). O botão de chats, em qualquer chat ou aba, não abre mais uma janela: a tela atual
 * encolhe, gira um pouco para dentro e desliza para a esquerda (fica uma borda à vista), e a lista entra pela direita,
 * em cascata. Tocar na borda (ou arrastar para a direita, ou voltar) fecha pelo mesmo caminho. Escolher um chat abre
 * ele já com a tela voltando.
 */
object ChatsDrawer {
    /** A lista está aberta. */
    var open by mutableStateOf(false)
    /** "Editar": a própria lista entra no modo de mudar nome, apagar e mudar a ordem (1.104.0; antes abria uma janela). */
    var edit by mutableStateOf(false)
    /** 2.0.0: um painel está aberto no chat (dá para puxar para baixo e voltar à lista). */
    var panel by mutableStateOf(false)
    /** 2.6.0: com a lista fixa ao lado, o "voltar" de um painel leva ao Hélio. */
    var home by mutableStateOf(false)
}

/** Quantas vezes cada chat foi aberto nos últimos 7 dias. Fica só neste celular e não guarda o que foi falado. */
object ChatUsage {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("chats_uso", Context.MODE_PRIVATE)
    private fun today(): Long = System.currentTimeMillis() / 86_400_000L

    fun record(ctx: Context, key: String) {
        val p = prefs(ctx)
        val next = ChatsLogic.record(ChatsLogic.decode(p.getString(key, null)), today())
        p.edit().putString(key, ChatsLogic.encode(next)).apply()
    }

    fun week(ctx: Context): Map<String, Int> {
        val t = today()
        return prefs(ctx).all.mapNotNull { (k, v) -> (v as? String)?.let { k to ChatsLogic.week(ChatsLogic.decode(it), t) } }.toMap()
    }
}

private val DrawerBg = Color(0xFF070A18)
private val PanelTop = Color(0xFF0C1230)
private val Ink = Color(0xFFF4F7FC)
private val Soft = Color(0xFFA9B1CC)
private val Accent = Color(0xFF2F5FE0)
/** 2.0.0: ícone escuro em cima da cor cheia do chat. */
private val TileInk = Color(0xFF06080E)

/**
 * A casca dos chats: a tela de agora (que encolhe e desliza) e a lista nova por cima, do lado direito.
 *
 * 1.81.1: a abertura usa uma curva fixa em vez de mola (a mola passava do ponto, o canto ficava negativo e o app
 * fechava). O progresso só é lido dentro das camadas de desenho, então cada quadro a 120 Hz não refaz a tela inteira,
 * e a lista já fica montada fora da tela logo depois que o chat aparece, para o primeiro toque abrir sem engasgo.
 */
@Composable
internal fun ChatsShell(vm: MonitorViewModel, onAction: (ChatAction) -> Unit, content: @Composable () -> Unit) {
    val open = ChatsDrawer.open
    val anim = animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = tween(
            durationMillis = com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(if (open) ChatsLogic.OPEN_MS else ChatsLogic.CLOSE_MS),
            easing = if (open) CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f) else CubicBezierEasing(0.4f, 0f, 0.2f, 1f),
        ),
        label = "chats",
    )
    val prog: () -> Float = { anim.value }
    // só muda (e só refaz a tela) quando a lista começa a aparecer ou acaba de sumir
    val shown by remember { derivedStateOf { ChatsLogic.frame(anim.value).shown } }
    // monta a lista fora da tela um pouco depois do chat aparecer (o primeiro toque já abre leve)
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1200); warm = true }
    BackHandler(enabled = open) { ChatsDrawer.open = false }
    BoxWithConstraints(Modifier.fillMaxSize().background(DrawerBg)) {
        val density = LocalDensity.current
        val peekPx = with(density) { 92.dp.toPx() }
        val w = constraints.maxWidth.toFloat().coerceAtLeast(peekPx * 2f)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val f = ChatsLogic.frame(prog())
                    transformOrigin = TransformOrigin(1f, 0.5f)
                    translationX = -(w - peekPx) * f.shift
                    scaleX = f.scale
                    scaleY = f.scale
                    rotationY = f.turn
                    cameraDistance = 14f * this.density
                    shape = RoundedCornerShape(f.cornerDp.dp)
                    clip = f.shown
                    shadowElevation = f.shadowDp.dp.toPx()
                },
        ) {
            content()
            if (shown) {
                // a tela de trás fica só para ver: um toque (ou arrastar para a direita) volta
                var drag by remember { mutableStateOf(0f) }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = ChatsLogic.frame(prog()).scrim / 0.35f }
                        .background(Color.Black.copy(alpha = 0.35f))
                        .semantics { contentDescription = "Voltar para o chat" }
                        .pointerInput(Unit) { detectTapGestures { ChatsDrawer.open = false } }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(onDragStart = { drag = 0f }) { _, dx ->
                                drag += dx
                                if (drag > 60f * density.density) ChatsDrawer.open = false
                            }
                        },
                )
            }
        }
        if (warm || shown) {
            val panelW = with(density) { (w - peekPx).toDp() }
            val hidden = Modifier.clearAndSetSemantics { }
            ChatsPanel(
                vm, onAction, prog, shown,
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(panelW)
                    // fechada, a lista fica montada mas fora da tela (não recebe toque nem leitura de tela)
                    .graphicsLayer {
                        val p = ChatsLogic.frame(prog()).shift
                        translationX = if (p <= 0.001f) w * 1.5f else (1f - p) * 36f * this.density
                        alpha = (p * 1.6f).coerceIn(0f, 1f)
                    }
                    .then(if (shown) Modifier else hidden),
            )
        }
    }
}

internal fun iconOf(name: String?): ImageVector = when (name) {
    "chats" -> Ic.chats
    "shield" -> Ic.shield
    "code" -> Ic.code
    "storage" -> Ic.storage
    "pulse" -> Ic.pulse
    "wallet" -> Ic.wallet
    "bot" -> Ic.bot
    "search" -> Ic.search
    "data" -> Ic.data
    "doc" -> Ic.doc
    "battery" -> Ic.battery
    "chart" -> Ic.chart
    "bell" -> Ic.bell
    "lock" -> Ic.lock
    "swap" -> Ic.swap
    "eye" -> Ic.eye
    "hole" -> Ic.blackHole
    "atom" -> Ic.atom
    "globe" -> Ic.globe
    else -> Ic.chats
}

@Composable
internal fun ChatsPanel(
    vm: MonitorViewModel, onAction: (ChatAction) -> Unit, prog: () -> Float, shown: Boolean, modifier: Modifier,
    // 2.0.0: a lista em folha: [handle] = o topo que o dedo arrasta; [onPick] = de que linha o chat vai nascer
    sheet: Boolean = false, onPick: (androidx.compose.ui.geometry.Rect?) -> Unit = {}, handle: Modifier = Modifier,
    // 2.6.0: a lista fixa ao lado do chat (Fold aberto): [rail] = só os ícones; [onRail] = encolher ou abrir
    side: Boolean = false, rail: Boolean = false, onRail: () -> Unit = {},
) {
    val places = remember { HashMap<String, androidx.compose.ui.geometry.Rect>() }
    val ctx = LocalContext.current.applicationContext
    val rooms by vm.rooms.collectAsState()
    val notifs by vm.notifs.collectAsState()
    val vault by vm.vault.collectAsState()
    val apis by vm.apis.collectAsState()
    val bg by vm.bg.collectAsState()
    val tabNames by vm.tabNames.collectAsState()
    val order by vm.listOrder.collectAsState()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var uses by remember { mutableStateOf(emptyMap<String, Int>()) }
    // a contagem é relida cada vez que a lista abre (ela já fica montada antes)
    LaunchedEffect(shown) { if (shown) uses = withContext(Dispatchers.IO) { runCatching { ChatUsage.week(ctx) }.getOrDefault(emptyMap()) } }
    var renaming by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var why by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shown) { if (!shown) { query = ""; creating = false; searching = false; ChatsDrawer.edit = false; renaming = null; why = null } }
    val editing = ChatsDrawer.edit

    val panelOpen = notifs != null || vault != null || apis != null || bg != null
    val raw = buildList {
        if (!rooms.locked) rooms.rooms.forEach { add(ChatsLogic.Item("chat:${it.id}", it.name, it.current && !panelOpen)) }
        add(ChatsLogic.Item("notifs", tabNames["notifs"] ?: "Notificações", notifs != null))
        add(ChatsLogic.Item("vault", tabNames["vault"] ?: "Gavetas", vault != null))
        add(ChatsLogic.Item("apis", tabNames["apis"] ?: "Conectores", apis != null))
        add(ChatsLogic.Item("bg", tabNames["bg"] ?: "Segundo plano", bg != null))
    }
    val byKey = raw.associateBy { it.key }
    val items = com.coffeelabs.monitor.brain.ListOrder.sorted(raw.map { it.key }, order).mapNotNull { byKey[it] }
    // 1.104.0: lista simples; o Hélio fica fixo em cima e fora da contagem
    val lanes = ChatsLogic.lanes(items, uses, query)

    fun open(item: ChatsLogic.Item) {
        if (!(side && item.open)) runCatching { ChatUsage.record(ctx, item.key) }
        if (sheet) onPick(places[item.key])
        ChatsDrawer.open = false
        when (item.key) {
            "notifs" -> vm.openNotifs()
            "vault" -> vm.openVault()
            "apis" -> vm.openApis()
            "bg" -> vm.openBg()
            else -> { vm.closeGithub(); vm.openRoom(item.key.removePrefix("chat:")) }
        }
    }

    val title = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = Ink)
    val label = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 0.8.sp, color = Color(0xFF9AA2C0))
    val body = TextStyle(fontFamily = InterFamily, fontSize = 14.sp, color = Ink)
    // cascada: cada linha entra um pouco depois da anterior; o progresso só é lido no desenho
    fun Modifier.cascade(i: Int): Modifier = this.graphicsLayer {
        val k = ChatsLogic.stagger(prog(), i)
        alpha = k
        // na folha as linhas sobem; na gaveta antiga entram de lado
        if (sheet) translationY = (1f - k) * 46f * this.density else translationX = (1f - k) * 28f * this.density
    }

    fun Modifier.spot(key: String): Modifier = if (!sheet) this else this.onGloballyPositioned { places[key] = it.boundsInRoot() }
    fun sub(c: ChatsLogic.Item): String? = if (!sheet) null else c.key.takeIf { it.startsWith("chat:") }?.removePrefix("chat:")
        ?.let { id -> rooms.rooms.firstOrNull { it.id == id } }?.let { ChatsLogic.aboutLine(it.id, it.about, it.facts) } ?: ChatsLogic.tabLine(c.key)

    // a barra de apps do dobrável (e a de gestos) fica por cima do fim da tela: a lista termina antes dela
    val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    if (side) BackHandler(enabled = editing || searching) { ChatsDrawer.edit = false; renaming = null; why = null; searching = false; query = "" }
    val now by NowBus.now.collectAsState()
    val walletOpen by com.coffeelabs.monitor.assistant.WalletBus.unlocked.collectAsState()
    val walletHides by com.coffeelabs.monitor.assistant.WalletBus.hideValues.collectAsState()
    Column(
        modifier
            .background(if (sheet || side) SideBg else Color.Black)
            .then(if (sheet) Modifier else Modifier.helioTopPadding())
            .then(if (side) Modifier.padding(bottom = foot) else Modifier),
    ) {
        if (sheet) Box(Modifier.fillMaxWidth().then(handle).padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 40.dp, height = 5.dp).clip(RoundedCornerShape(3.dp)).background(Soft.copy(alpha = 0.5f)))
        }
        Column(Modifier.padding(start = 16.dp, end = if (side) 8.dp else 12.dp, top = if (sheet || side) 0.dp else 8.dp)) {
            if (side) SideHead(
                rail, editing, searching,
                onSearch = { searching = !searching; if (!searching) query = "" },
                onRail = { searching = false; query = ""; creating = false; ChatsDrawer.edit = false; onRail() },
                onDone = { ChatsDrawer.edit = false; renaming = null; why = null },
            ) else Row(Modifier.fillMaxWidth().then(handle).cascade(0), verticalAlignment = Alignment.CenterVertically) {
                Text("Chats", style = title.copy(fontSize = 24.sp), modifier = Modifier.weight(1f))
                if (!editing) Box(
                    Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = if (searching) 0.16f else 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                        .clickable(role = Role.Button) { searching = !searching; if (!searching) query = "" }
                        .semantics { contentDescription = if (searching) "Fechar a busca" else "Buscar chat" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.search, null, tint = Color(0xFFC9D2F0), modifier = Modifier.size(19.dp)) }
                Text(
                    if (editing) "Pronto" else "Editar", style = if (editing) body.copy(fontWeight = FontWeight.SemiBold) else body.copy(color = Soft),
                    modifier = Modifier.clip(Corner.Pill).then(if (editing) Modifier.background(Accent) else Modifier)
                        .clickable(role = Role.Button) {
                            ChatsDrawer.edit = !editing; renaming = null; why = null
                            searching = false; query = ""; creating = false
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
                if (!editing && !rooms.locked && rooms.rooms.size < 12) Text(
                    "+ Novo", style = body.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent).clickable(role = Role.Button) { creating = !creating }.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
            if (creating) {
                val create = { if (newName.trim().length >= 2) { val n = newName.trim(); newName = ""; creating = false; ChatsDrawer.open = false; vm.ask("novo chat $n") } }
                Row(Modifier.padding(top = 10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicTextField(
                        value = newName, onValueChange = { newName = it.take(24) }, singleLine = true, textStyle = body,
                        cursorBrush = SolidColor(Ink),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { create() }),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp).clip(Corner.Pill).background(Color.White.copy(alpha = 0.07f)).padding(horizontal = 14.dp, vertical = 12.dp),
                        decorationBox = { inner -> if (newName.isEmpty()) Text("Nome do novo chat", style = body.copy(color = Soft)); inner() },
                    )
                    Text("Criar", style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent).clickable(role = Role.Button) { create() }.padding(horizontal = 14.dp, vertical = 11.dp))
                }
            }
            // busca: abre pela lupa
            if (searching) BasicTextField(
                value = query, onValueChange = { query = it.take(30) }, singleLine = true, textStyle = body, cursorBrush = SolidColor(Ink),
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 42.dp).clip(Corner.Pill).background(Color.White.copy(alpha = 0.07f)).padding(horizontal = 14.dp, vertical = 11.dp),
                decorationBox = { inner ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.search, null, tint = Soft, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Box { if (query.isEmpty()) Text("Buscar chat", style = body.copy(color = Soft)); inner() }
                    }
                },
            )
            if (rooms.locked) {
                Text(
                    "As memórias dos chats estão trancadas. Nada foi apagado: elas só abrem com a sua digital ou o PIN do celular.",
                    style = body, modifier = Modifier.padding(top = 12.dp).cascade(2),
                )
                Text(
                    "Destrancar memórias", style = body.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(Accent)
                        .clickable(role = Role.Button) { ChatsDrawer.open = false; onAction(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)) }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                )
            }
            if (lanes.isEmpty && query.isNotBlank()) Text("Nenhum chat com esse nome.", style = body.copy(color = Soft), modifier = Modifier.padding(top = 12.dp))
        }
        // 1.104.0: a lista simples (Hélio, mais usados, o resto), no lugar das órbitas
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = if (side) 4.dp else 12.dp, bottom = if (side) 8.dp else 32.dp + foot),
        ) {
            if (editing) {
                // 1.104.0: o Editar agora acontece aqui mesmo: subir, descer, mudar o nome e apagar (só os chats que você criou)
                val keys = raw.map { it.key }
                why?.let { w -> item(key = "editar:aviso") { Text(w, style = body.copy(color = Color(0xFFFF8A80)), modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) } }
                items.forEachIndexed { n, c ->
                    val id = c.key.removePrefix("chat:")
                    val room = if (c.key.startsWith("chat:")) rooms.rooms.firstOrNull { it.id == id } else null
                    item(key = "editar:" + c.key) {
                        EditRow(
                            item = c,
                            line = room?.let { r -> ChatsLogic.aboutLine(r.id, r.about, r.facts) } ?: ChatsLogic.tabLine(c.key),
                            first = n == 0, last = n == items.lastIndex,
                            canDelete = room != null && !com.coffeelabs.monitor.brain.ChatBook.isFixed(id),
                            renaming = renaming == c.key, draft = draft, onDraft = { draft = it.take(24) },
                            onMove = { delta -> vm.moveEntry(keys, c.key, delta) },
                            onRename = { renaming = c.key; draft = c.name; why = null },
                            onSave = {
                                val r = if (c.key.startsWith("chat:")) vm.renameRoom(id, draft) else vm.renameTab(c.key, draft)
                                why = r
                                if (r == null) renaming = null
                            },
                            onCancel = { renaming = null; why = null },
                            onDelete = { ChatsDrawer.edit = false; ChatsDrawer.open = false; vm.ask("apagar chat ${c.name}") },
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }
                item(key = "editar:nota") {
                    Text(
                        "A memória de cada chat fica só neste celular, criptografada.",
                        style = body.copy(color = Soft, fontSize = 12.sp), textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    )
                }
            } else if (side) sideRows(
                lanes, rail,
                line = { k ->
                    val m = com.coffeelabs.monitor.ui.theme.Helio.mood
                    NowLogic.line(
                        k, now, NowLogic.Locks(walletOpen, walletHides, vault?.unlocked == true),
                        if (com.coffeelabs.monitor.ui.theme.Helio.alarm) "aparelho em risco" else NowLogic.mood(com.coffeelabs.monitor.assistant.Persona.label(m)),
                        com.coffeelabs.monitor.ui.theme.Helio.alarm || m.mood == com.coffeelabs.monitor.assistant.Persona.Mood.WATCH,
                    )
                },
                badge = { k -> NowLogic.badge(k, now) },
                onOpen = { open(it) },
                onEdit = { searching = false; query = ""; creating = false; ChatsDrawer.edit = true },
                onNew = if (!rooms.locked && rooms.rooms.size < 12) ({ creating = !creating }) else null,
            ) else {
            var i = 1
            lanes.helio?.let { z -> val n = i++; item(key = z.key) { ChatRow(z, helio = true, onClick = { open(z) }, modifier = Modifier.cascade(n).spot(z.key), line = sub(z)) } }
            if (lanes.top.isNotEmpty()) {
                val n = i++
                item(key = "titulo:usados") { LaneTitle("Mais usados", label, Modifier.cascade(n)) }
                lanes.top.forEach { c -> val m = i++; item(key = c.key) { ChatRow(c, onClick = { open(c) }, modifier = Modifier.cascade(m).spot(c.key), line = sub(c)) } }
            }
            if (lanes.rest.isNotEmpty()) {
                if (lanes.top.isNotEmpty() || lanes.helio != null) { val n = i++; item(key = "titulo:outros") { LaneTitle(if (lanes.top.isNotEmpty()) "Outros" else "Chats", label, Modifier.cascade(n)) } }
                lanes.rest.forEach { c -> val m = i++; item(key = c.key) { ChatRow(c, onClick = { open(c) }, modifier = Modifier.cascade(m).spot(c.key), line = sub(c)) } }
            }
            }
        }
    }
}

/** Um botão redondo do modo Editar (44 dp de toque). */
@Composable
private fun EditKey(icon: ImageVector, label: String, tint: Color = Ink, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f))
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (enabled) tint else tint.copy(alpha = 0.3f), modifier = Modifier.size(18.dp)) }
}

/**
 * 1.104.0: uma linha no modo Editar da própria lista (antes era uma janela à parte): nome e resumo em cima e, embaixo,
 * subir, descer, mudar o nome e apagar (só os chats que você criou; o Geral e as abas não saem).
 */
@Composable
private fun EditRow(
    item: ChatsLogic.Item,
    line: String?,
    first: Boolean,
    last: Boolean,
    canDelete: Boolean,
    renaming: Boolean,
    draft: String,
    onDraft: (String) -> Unit,
    onMove: (Int) -> Unit,
    onRename: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val art = ChatsLogic.art(item)
    val body = TextStyle(fontFamily = InterFamily, fontSize = 15.sp, color = Ink)
    Column(
        modifier.fillMaxWidth().clip(Corner.M).background(Color.White.copy(alpha = if (item.open) 0.08f else 0.04f))
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(art.c2), Color(art.c1)))), contentAlignment = Alignment.Center) {
                if (art.icon != null) Icon(iconOf(art.icon), null, tint = Color.White, modifier = Modifier.size(15.dp))
                else Text(art.initial, style = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White))
            }
            Spacer(Modifier.width(10.dp))
            if (renaming) {
                BasicTextField(
                    value = draft, onValueChange = onDraft, singleLine = true, textStyle = body, cursorBrush = SolidColor(Ink),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSave() }),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp).clip(Corner.Pill).background(Color.White.copy(alpha = 0.07f)).padding(horizontal = 14.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) Text(if (item.key.startsWith("chat:")) "Novo nome" else "Novo nome (vazio volta ao padrão)", style = body.copy(color = Soft), maxLines = 1)
                        inner()
                    },
                )
            } else Column(Modifier.weight(1f)) {
                Text(item.name, style = body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (line != null) Text(line, style = body.copy(color = Soft, fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (renaming) {
                Spacer(Modifier.weight(1f))
                EditKey(Ic.check, "Salvar o nome", onClick = onSave)
                EditKey(Ic.close, "Cancelar", onClick = onCancel)
            } else {
                EditKey(Ic.up, "Subir ${item.name}", enabled = !first) { onMove(-1) }
                EditKey(Ic.down, "Descer ${item.name}", enabled = !last) { onMove(1) }
                Spacer(Modifier.weight(1f))
                EditKey(Ic.pen, "Mudar o nome de ${item.name}", onClick = onRename)
                if (canDelete) EditKey(Ic.trash, "Apagar o chat ${item.name}", tint = Color(0xFFFF8A80), onClick = onDelete)
            }
        }
    }
}

/** Título pequeno de uma parte da lista ("Mais usados", "Outros"). */
@Composable
private fun LaneTitle(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), style = style,
        modifier = modifier.padding(start = 10.dp, top = 18.dp, bottom = 6.dp).semantics { heading() },
    )
}

/**
 * 1.104.0: uma linha da lista de chats, no estilo Camadas: ícone pequeno, nome e um ponto no chat aberto. Com
 * "Lista de chats limpa" (modo minimalista), os ícones ficam numa cor só, menos o Hélio e o chat aberto.
 */
@Composable
private fun ChatRow(item: ChatsLogic.Item, onClick: () -> Unit, modifier: Modifier = Modifier, helio: Boolean = false, line: String? = null) {
    val art = ChatsLogic.art(item)
    val mono = MinimalLook.has(MinimalLogic.Part.CLEAN_ORBITS) && !item.open && !helio
    val c1 = if (mono) Color(0xFF26304E) else Color(art.c1)
    val c2 = if (mono) Color(0xFF4A5680) else Color(art.c2)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(Corner.M)
            .background(if (item.open) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = item.name + if (item.open) ", aberto" else "" }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            if (Look2.on) Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(c2)
            else Modifier.size(if (helio) 40.dp else 36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c2, c1))),
            contentAlignment = Alignment.Center,
        ) {
            if (art.icon != null) Icon(iconOf(art.icon), null, tint = if (Look2.on && !mono) TileInk else Color.White, modifier = Modifier.size(if (Look2.on) 21.dp else if (helio) 19.dp else 17.dp))
            else Text(art.initial, style = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (Look2.on && !mono) TileInk else Color.White))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
        Text(
            item.name,
            style = TextStyle(fontFamily = InterFamily, fontWeight = if (helio || item.open) FontWeight.SemiBold else FontWeight.Normal, fontSize = if (helio) 16.sp else 15.sp, color = Ink),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (line != null) Text(line, style = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, color = Soft), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (item.open) Box(Modifier.padding(start = 8.dp).size(8.dp).clip(CircleShape).background(Accent))
    }
}
