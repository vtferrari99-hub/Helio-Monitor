package com.coffeelabs.monitor.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.graphics.drawable.toBitmap
import com.coffeelabs.monitor.data.FwMoves
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.guard.HelioFirewall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * O escudo da barra (1.72.0): mostra quantos apps estão sem internet e, tocando, abre o pop-up com os apps do firewall,
 * cada um com On (tem internet) e Off (sem internet). Bloquear vale na hora; liberar pede a digital. O app que já foi
 * bloqueado fica fixo na lista. A barra só mostra o escudo com o Hélio destrancado e o firewall ligado.
 */
@Composable
internal fun FirewallButton(f: String, text: TextStyle, anchor: Dp) {
    var open by remember { mutableStateOf(false) }
    val color = if (f == "geral") BarLow else BarInk
    Box(
        Modifier
            .padding(start = 4.dp)
            .height(anchor)
            .widthIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = if (open) "fechar o firewall" else "abrir os apps do firewall") { open = !open }
            .semantics { contentDescription = "Firewall: " + if (f == "geral") "bloqueio geral" else if (f.isEmpty()) "de prontidão" else "$f sem internet" },
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ShieldMark(color)
            if (f.isNotEmpty()) Text(f, Modifier.padding(start = 4.dp), style = text.copy(color = color))
        }
        if (open) FirewallPopup(text, anchor) { open = false }
    }
}

/** O que o pop-up mostra: a lista, se o bloqueio geral está valendo, se o firewall está de pé e o top 10 (só nomes). */
private data class FwView(val list: List<FwPopLogic.Entry>, val total: Boolean, val running: Boolean, val top: List<String>)

@Composable
private fun FirewallPopup(text: TextStyle, anchor: Dp, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dy = with(density) { (anchor - 4.dp).roundToPx() }
    var tick by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    // a lista e o estado: relidos ao abrir, depois de cada toque e a cada 3 s (o firewall pode mudar pelo chat)
    val view by produceState<FwView?>(null, tick) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val pm = app.packageManager
                    val list = FwPopLogic.entries(
                        HelioFirewall.pinned(app), HelioFirewall.blocked(app), HelioFirewall.bgOnly(app), app.packageName,
                        installed = { p -> runCatching { pm.getApplicationInfo(p, 0) }.isSuccess },
                        label = { p -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) },
                    )
                    // 1.98.0: top 10 dos apps que você mais bloqueia e libera (só nomes, sem número), só os que ainda estão instalados
                    val top = FwMoves.top(HelioFirewall.moves(app), 10)
                        .filter { it != app.packageName && runCatching { pm.getApplicationInfo(it, 0) }.isSuccess }
                        .map { p -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) }
                    FwView(list, HelioFirewall.total(app), HelioFirewall.running, top)
                }.getOrNull()
            }
            delay(3_000L)
        }
    }

    fun set(e: FwPopLogic.Entry, on: Boolean) {
        if (busy != null) return
        if (!on) {
            busy = e.pkg
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        HelioFirewall.setBlocked(app, e.pkg, true)
                        if (!HelioFirewall.on(app)) HelioFirewall.turnOn(app)
                        HelioFirewall.noteRoom(app, "🧱 ${e.label} ficou sem internet (pelo escudo da barra).")
                        HelioFirewall.ready(app)
                    }.getOrDefault(false)
                }
                note = if (ok) null else "O Android ainda não deu o \"sim\" do firewall. Peça \"ligar firewall\" no chat Firewall."
                busy = null; tick++
            }
            return
        }
        // liberar devolve a internet: só com a digital
        val act = ctx.walletActivity()
        if (act == null) { note = "Não consegui abrir a digital agora."; return }
        busy = e.pkg
        AppLock.promptBiometric(
            act, "Liberar a internet do ${e.label}",
            onOk = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            HelioFirewall.setBlocked(app, e.pkg, false)
                            HelioFirewall.noteRoom(app, "🔓 ${e.label} voltou a ter internet (pelo escudo da barra, com a digital).")
                        }
                    }
                    note = null; busy = null; tick++
                }
            },
            onFail = { why -> note = if (why == AppLock.CANCELED) null else "Não liberei: $why"; busy = null },
        )
    }

    /** Trava todos os apps menos o Hélio, na hora (cortar não pede digital). Encerrar pede a digital, como liberar um app. */
    fun geral(cut: Boolean) {
        if (cut) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { HelioFirewall.cutAll(app) }.getOrDefault(false) }
                note = if (ok) null else "O Android ainda não deu o \"sim\" do firewall. Peça \"ligar firewall\" no chat Firewall."
                tick++
            }
            return
        }
        val act = ctx.walletActivity()
        if (act == null) { note = "Não consegui abrir a digital agora."; return }
        AppLock.promptBiometric(
            act, "Encerrar o bloqueio geral",
            onOk = {
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { HelioFirewall.release(app) } }
                    note = null; tick++
                }
            },
            onFail = { why -> note = if (why == AppLock.CANCELED) null else "Não encerrei: $why" },
        )
    }

    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(0, dy),
        onDismissRequest = onClose,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = shown,
            enter = fadeIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(180))) + scaleIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(260)), initialScale = 0.85f, transformOrigin = TransformOrigin(0f, 0f)),
        ) {
            val plain = text.copy(shadow = null)
            Column(
                Modifier
                    .padding(start = 2.dp)
                    .width(286.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF0100E22))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
            ) {
                val v = view
                Text("FIREWALL", style = plain.copy(fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp, color = Color(0xFFA9A4BE)))
                Box(Modifier.height(6.dp))
                Text(
                    v?.let { FwPopLogic.title(it.list, it.total, it.running) } ?: "Lendo…",
                    style = plain.copy(color = if (v?.total == true) BarLow else BarInk),
                )
                Box(Modifier.height(8.dp))
                val total = v?.total == true
                // 1.98.0: um botão só. Trava todos menos o Hélio; com o bloqueio geral valendo, encerra (com a digital)
                GeralButton(total = total, text = plain) { geral(cut = !total) }
                Box(Modifier.height(8.dp))
                if (v != null && v.list.isEmpty()) {
                    Text(
                        "Nenhum app no firewall ainda. Diga \"bloquear a internet do Instagram\" no chat Firewall e ele aparece aqui.",
                        Modifier.padding(vertical = 6.dp),
                        style = plain.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = Color(0xFFA9A4BE)),
                    )
                }
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    v?.list?.forEach { e -> FwRow(e, plain, v?.running == true, enabled = !total && busy == null) { on -> set(e, on) } }
                }
                if (total) Text(
                    "Com o bloqueio geral, todos menos o Hélio ficam sem internet. Para encerrar, use o botão de cima (pede a digital).",
                    Modifier.padding(top = 6.dp),
                    style = plain.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = Color(0xFFA9A4BE)),
                )
                v?.top?.takeIf { it.isNotEmpty() }?.let { names -> TopList(names, plain) }
                note?.let {
                    Text(it, Modifier.padding(top = 6.dp), style = plain.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = BarLow))
                }
                LaunchedEffect(note) { if (note != null) { delay(6_000L); note = null } }
            }
        }
    }
}

/** O botão único do bloqueio geral: "Travar todos, menos o Hélio" ou, com ele valendo, "Encerrar bloqueio geral". */
@Composable
private fun GeralButton(total: Boolean, text: TextStyle, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(50))
            .background(if (total) Color.White.copy(alpha = 0.12f) else BarLow.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClickLabel = if (total) "encerrar o bloqueio geral" else "travar todos os apps, menos o Hélio") { onClick() },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (total) "Encerrar bloqueio geral (digital)" else "Travar todos, menos o Hélio",
            style = text.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (total) BarInk else BarLow),
        )
    }
}

/** O top 10 do pop-up: os apps que você mais bloqueia e libera. Só os nomes, sem quantidade. */
@Composable
private fun TopList(names: List<String>, text: TextStyle) {
    Box(Modifier.height(10.dp))
    Text(
        "TOP 10 · MAIS BLOQUEADOS E LIBERADOS",
        style = text.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp, color = Color(0xFFA9A4BE)),
    )
    Box(Modifier.height(4.dp))
    Text(
        names.joinToString("  ·  "),
        style = text.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = BarInk.copy(alpha = 0.9f)),
    )
}

/** Uma linha: ícone do app, nome, situação e o botão On/Off. */
@Composable
private fun FwRow(e: FwPopLogic.Entry, text: TextStyle, running: Boolean, enabled: Boolean, onSet: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, e.pkg) {
        value = withContext(Dispatchers.IO) { runCatching { ctx.packageManager.getApplicationIcon(e.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable(role = Role.Button, onClickLabel = "abrir ${e.label}") { openApp(ctx, e.pkg) }
            .semantics { contentDescription = "${e.label}: ${FwPopLogic.note(e, running)}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            icon?.let { Image(it, null, Modifier.size(26.dp)) }
        }
        Box(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(e.label, style = text.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.height(4.dp))
            Text(
                FwPopLogic.note(e, running),
                style = text.copy(fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, color = if (e.on) Color(0xFFA9A4BE) else BarLow.copy(alpha = 0.9f)),
            )
        }
        Box(Modifier.width(10.dp))
        // só a pílula alterna a internet; o resto da linha abre o app (1.99.1)
        Box(Modifier.padding(vertical = 6.dp).toggleable(value = e.on, enabled = enabled, role = Role.Switch, onValueChange = onSet)) {
            OnOff(e.on, enabled, text)
        }
    }
}

/** Abre o app pelo ícone de lançamento dele. Sem tela para abrir, só avisa; nunca derruba o pop-up. */
internal fun openApp(ctx: Context, pkg: String) {
    val intent = runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
    if (intent == null) {
        Toast.makeText(ctx, "Esse app não tem tela para abrir.", Toast.LENGTH_SHORT).show()
        return
    }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }
}

/** O botão On/Off: verde com "On" quando tem internet; apagado com "Off" quando não tem. Só desenha: o toque é do Box em volta (1.99.1). */
@Composable
private fun OnOff(on: Boolean, enabled: Boolean, text: TextStyle) {
    val knob by animateDpAsState(if (on) 30.dp else 3.dp, tween(220), label = "botao")
    val bg by animateColorAsState(if (on) BarCharge else Color.White.copy(alpha = 0.14f), tween(220), label = "fundo")
    Box(
        Modifier
            .size(width = 58.dp, height = 28.dp)
            .clip(RoundedCornerShape(50))
            .background(if (enabled) bg else bg.copy(alpha = 0.4f)),
    ) {
        Row(Modifier.fillMaxWidth().height(28.dp), horizontalArrangement = if (on) Arrangement.Start else Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (on) "On" else "Off",
                Modifier.padding(horizontal = 9.dp),
                style = text.copy(fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) BarDark else BarInk.copy(alpha = 0.8f)),
            )
        }
        Box(
            Modifier
                .offset(x = knob, y = 3.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (on) Color.White else BarInk.copy(alpha = 0.85f)),
        )
    }
}
