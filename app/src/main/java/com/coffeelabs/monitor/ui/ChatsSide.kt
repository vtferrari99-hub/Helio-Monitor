package com.coffeelabs.monitor.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.guard.AlertasBus
import com.coffeelabs.monitor.guard.HelioFirewall
import com.coffeelabs.monitor.ui.theme.Grotesk
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.InterFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** Verdadeiro para tudo o que está no lado do chat quando a lista fica fixa ao lado (Fold aberto, 2.6.0). */
val LocalSide = staticCompositionLocalOf { false }

/** A lista fixa: só ícones ou com os nomes. Fica guardado só neste celular. */
object SideLook {
    var rail by mutableStateOf(false)
        private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
    fun load(ctx: Context) { rail = prefs(ctx).getBoolean("lista_icones", false) }
    fun setRail(ctx: Context, v: Boolean) { rail = v; prefs(ctx).edit().putBoolean("lista_icones", v).apply() }
}

/**
 * O que o próprio celular informa para o quadro "Agora" e para as linhas da lista: estado do firewall do Hélio, quantos
 * alertas, bateria e tipo de rede. Só lê, só com o Hélio à vista, e não guarda nada.
 */
object NowBus {
    val now = MutableStateFlow(NowLogic.Now())

    /** Lê a cada 5 s; os alertas, ao abrir e a cada 5 min (custam mais: olham os apps). Para quando a tela some. */
    suspend fun watch(ctx: Context) {
        val app = ctx.applicationContext
        var turn = 0
        while (true) {
            val first = turn % 60 == 0
            withContext(Dispatchers.IO) {
                if (first) runCatching { AlertasBus.refresh(app) }
                now.value = read(app)
            }
            turn++
            delay(5_000L)
        }
    }

    private fun read(app: Context): NowLogic.Now {
        val bat = runCatching { app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val st = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val locked = runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(app) }.getOrDefault(true)
        val alerts = if (locked) null else AlertasBus.items.value
        return NowLogic.Now(
            ready = true,
            fwRunning = HelioFirewall.running,
            fwTotal = runCatching { HelioFirewall.total(app) }.getOrDefault(false),
            // o mesmo número da barra do Hélio
            fwBlocked = runCatching { HelioFirewall.shownFull.takeIf { HelioFirewall.running && it >= 0 } ?: HelioFirewall.blocked(app).count { it != app.packageName } }.getOrDefault(0),
            alerts = alerts?.size, alertAt = alerts?.maxOfOrNull { it.time } ?: 0L, locked = locked,
            battery = HelioBarLogic.battery(bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1, bat?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1),
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL,
            saving = runCatching { app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }.getOrDefault(false),
            net = net(app),
            wifiOn = runCatching { app.getSystemService(WifiManager::class.java)?.isWifiEnabled }.getOrNull(),
        )
    }

    /** Só o tipo da rede (o nome dela não é lido); a VPN do firewall do Hélio não conta. */
    @Suppress("DEPRECATION")
    private fun net(app: Context): HelioBarLogic.Net {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return HelioBarLogic.Net.NADA
        val all = runCatching { cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) } }.getOrNull().orEmpty()
            .filter { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
        return when {
            all.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } -> HelioBarLogic.Net.WIFI
            all.isNotEmpty() -> HelioBarLogic.Net.DADOS
            else -> HelioBarLogic.Net.NADA
        }
    }
}

internal val SideBg = Color(0xFF0C0F16)
/** A linha entre a lista e o chat: um branco leve, para servir em qualquer cor da barra (2.8.0). */
internal val SideEdge = Color(0x1FFFFFFF)
private val Ink = Color(0xFFF4F7FC)
private val Soft = Color(0xFFA9B1CC)
private val Amber = Color(0xFFFFC65C)
private val KeyInk = Color(0xFFC9D2F0)
private val TileInk = Color(0xFF06080E)

/** O alto da lista fixa: título, busca e o botão que encolhe. Só com ícones, fica só o botão que abre. */
@Composable
internal fun SideHead(rail: Boolean, editing: Boolean, searching: Boolean, onSearch: () -> Unit, onRail: () -> Unit, onDone: () -> Unit) {
    // 2.8.0: a paleta abre as cores da barra de chats ali mesmo
    val colors: @Composable () -> Unit = {
        SideKey("Mudar a cor da barra de chats", { ColorLook.barPop = !ColorLook.barPop }, if (ColorLook.barPop) 0.16f else 0f) {
            Icon(Ic.palette, null, tint = KeyInk, modifier = Modifier.size(19.dp))
        }
    }
    if (rail) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.height(52.dp), contentAlignment = Alignment.Center) { SideKey("Abrir a lista com os nomes", onRail) { SideGlyph(open = false) } }
            colors()
        }
        return
    }
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Chats", style = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Ink),
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (editing) Text(
            "Pronto", style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Ink),
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF2F5FE0)).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 16.dp, vertical = 12.dp),
        ) else {
            colors()
            SideKey(if (searching) "Fechar a busca" else "Buscar chat", onSearch, if (searching) 0.16f else 0.06f) {
                Icon(Ic.search, null, tint = KeyInk, modifier = Modifier.size(19.dp))
            }
            SideKey("Encolher a lista para só ícones", onRail) { SideGlyph(open = true) }
        }
    }
}

@Composable
private fun SideKey(label: String, onClick: () -> Unit, fill: Float = 0f, content: @Composable () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = fill))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** O desenho "duas partes" com a seta para onde a lista vai. */
@Composable
private fun SideGlyph(open: Boolean) {
    Canvas(Modifier.size(20.dp)) {
        val u = size.width / 24f
        val st = Stroke(2f * u, cap = StrokeCap.Round)
        drawRoundRect(KeyInk, Offset(4f * u, 5f * u), Size(16f * u, 14f * u), CornerRadius(3f * u), style = st)
        drawLine(KeyInk, Offset(10f * u, 5f * u), Offset(10f * u, 19f * u), 2f * u)
        val tip = if (open) 14f else 17f
        val tail = if (open) 16.5f else 14.5f
        drawLine(KeyInk, Offset(tail * u, 9.5f * u), Offset(tip * u, 12f * u), 2f * u, StrokeCap.Round)
        drawLine(KeyInk, Offset(tip * u, 12f * u), Offset(tail * u, 14.5f * u), 2f * u, StrokeCap.Round)
    }
}

/** As linhas da lista fixa. [line] e [badge] trazem a situação de cada chat; [onEdit] e [onNew] ficam no fim da lista. */
internal fun LazyListScope.sideRows(
    lanes: ChatsLogic.Lanes, rail: Boolean, line: (String) -> NowLogic.Line?, badge: (String) -> String?,
    onOpen: (ChatsLogic.Item) -> Unit, onEdit: (() -> Unit)?, onNew: (() -> Unit)?,
) {
    fun row(c: ChatsLogic.Item, helio: Boolean = false) = item(key = c.key) { SideRow(c, rail, line(c.key), badge(c.key), helio) { onOpen(c) } }
    fun lane(key: String, text: String, first: Boolean) = item(key = key) {
        if (rail) { if (!first) Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f))) } else Text(
            text.uppercase(), style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 0.8.sp, color = Color(0xFF9AA2C0)),
            modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 5.dp).semantics { heading() },
        )
    }
    lanes.helio?.let { row(it, helio = true) }
    if (lanes.top.isNotEmpty()) { lane("titulo:usados", "Mais usados", lanes.helio == null); lanes.top.forEach { row(it) } }
    if (lanes.rest.isNotEmpty()) {
        lane("titulo:outros", if (lanes.top.isEmpty()) "Chats" else "Outros", lanes.helio == null && lanes.top.isEmpty())
        lanes.rest.forEach { row(it) }
    }
    if (!rail && (onEdit != null || onNew != null)) item(key = "rodape") {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onNew != null) FootKey(Ic.plus, "Novo chat", onNew)
            if (onEdit != null) FootKey(Ic.pen, "Editar", onEdit)
        }
    }
}

@Composable
private fun FootKey(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.06f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = KeyInk, modifier = Modifier.size(16.dp))
        Text(text, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Ink))
    }
}

/** Uma linha da lista fixa: ícone, nome e a situação do chat. Só com ícones, o nome fica para o leitor de tela. */
@Composable
private fun SideRow(item: ChatsLogic.Item, rail: Boolean, line: NowLogic.Line?, badge: String?, helio: Boolean, onClick: () -> Unit) {
    val art = ChatsLogic.art(item)
    // 2.9.0: todos os chats na mesma cor; o aberto fica na cor oposta (as duas seguem a cor da barra)
    val tile = if (item.open) ColorLook.pickBg else ColorLook.iconBg
    val ink = Color(if (item.open) ColorLogic.PICK_INK else ColorLogic.ICON_INK)
    val tileShape = RoundedCornerShape(13.dp)
    val spoken = listOfNotNull(item.name, line?.text, if (item.open) "aberto" else null).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(18.dp))
            .background(if (item.open) Color.White.copy(alpha = 0.13f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken; selected = item.open }
            .padding(horizontal = if (rail) 0.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (rail) Arrangement.Center else Arrangement.spacedBy(12.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(38.dp)
                    .then(if (item.open) Modifier.shadow(10.dp, tileShape, ambientColor = tile, spotColor = tile) else Modifier)
                    .clip(tileShape).background(tile)
                    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.04f))), tileShape),
                contentAlignment = Alignment.Center,
            ) {
                if (art.icon != null) Icon(iconOf(art.icon), null, tint = ink, modifier = Modifier.size(20.dp))
                else Text(art.initial, style = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ink))
            }
            if (badge != null) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).height(20.dp).widthIn(min = 20.dp)
                    .clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFB938)).border(2.dp, ColorLook.barBg, RoundedCornerShape(10.dp)).padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) { Text(badge, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 12.sp, color = Color(0xFF1A1000)), maxLines = 1) }
        }
        if (!rail) Column(Modifier.weight(1f)) {
            Text(
                item.name, style = TextStyle(fontFamily = InterFamily, fontWeight = if (item.open) FontWeight.SemiBold else FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, color = Ink),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (line != null) Text(
                line.text, style = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, lineHeight = 17.sp, color = if (line.warn) Amber else Soft),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A barrinha entre as duas partes: puxe para o lado ou toque para encolher e abrir a lista. */
@Composable
internal fun SideGrip(rail: Boolean, onRail: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var pulled by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current.density
    Box(
        modifier.size(width = 24.dp, height = 96.dp)
            .draggable(
                rememberDraggableState { pulled += it }, Orientation.Horizontal,
                onDragStarted = { pulled = 0f },
                onDragStopped = { onRail(SideLogic.drop(rail, pulled / density)); pulled = 0f },
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onRail(!rail) }
            .semantics { contentDescription = if (rail) "Abrir a lista de chats" else "Encolher a lista de chats" },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.width(5.dp).height(48.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF7D88A8))) }
}
