package com.coffeelabs.monitor.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.NotifUi
import com.coffeelabs.monitor.brain.AlertBook
import com.coffeelabs.monitor.data.Notif
import com.coffeelabs.monitor.data.NotifLogic
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.guard.NotifStore
import com.coffeelabs.monitor.ui.kit.Bullet
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio
import kotlinx.coroutines.delay

private val notifShape = RoundedCornerShape(20.dp)

/** Quanto tempo um código fica à mostra depois da digital. */
private const val CODE_SHOWN_MS = 30_000L

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * Aba Notificações: o que chegou nas últimas 24 h, com apagar uma a uma ou todas.
 * Código de verificação aparece sem o app e sem o texto; o número só com a digital, por 30 s.
 */
@Composable
fun NotifPanel(
    ui: NotifUi,
    dark: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Notificações",
    onChats: () -> Unit,
    onPanic: () -> Unit,
    onTheme: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: (Notif) -> Unit,
    onClear: () -> Unit,
    onUnlock: () -> Unit,
    onChat: () -> Unit,
    /** "Conversar" num aviso do Hélio (número do aviso). */
    onTalk: (Long) -> Unit = {},
    /** Toque num aviso do Hélio (0 = fechar o destaque). */
    onAlert: (Long) -> Unit = {},
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    // código à mostra (um por vez) e até quando
    var shownId by remember { mutableStateOf(0L) }
    var shownUntil by remember { mutableStateOf(0L) }
    var confirmClear by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var allAlerts by remember { mutableStateOf(false) }
    // enquanto a aba está aberta: atualiza a lista e as idades, e esconde o código quando o tempo acaba
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            now = System.currentTimeMillis()
            if (shownId != 0L && now >= shownUntil) shownId = 0L
            onRefresh()
        }
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // topo: título · chats · tema · trava
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "notifs", title, "últimas 24 h, cifradas",
            big = when { ui.locked -> "Trancadas"; !ui.granted -> "Falta o acesso"; ui.book.items.isEmpty() -> "Nada por aqui"; else -> com.coffeelabs.monitor.ui.kit.PanelLogic.count(ui.book.items.size, "aviso", "avisos") },
            sub = if (ui.locked) "Junto com as memórias" else "Só neste celular",
            oldStatus = when {
                ui.locked -> "trancadas"
                !ui.granted -> "acesso desligado"
                else -> NotifLogic.summary(ui.book)
            },
        )

        // ---------- avisos do próprio Hélio ----------
        ui.focus?.let { a ->
            val tint = when (a.tone) { 2 -> p.bad; 1 -> Helio.glow; else -> p.good }
            Column(Modifier.fillMaxWidth().glass(p, notifShape, elevation = 10.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bullet(tint, 8.dp)
                    Text("Aviso do Hélio  ·  ${AlertBook.toneLabel(a.tone)}  ·  ${NotifLogic.age(a.time, now)}", style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(a.title, style = T.bodyStrong, color = p.text)
                if (a.text.isNotBlank()) Text(a.text, style = T.small, color = p.text, maxLines = 10, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // leva o aviso para a conversa: o Hélio explica e já vai atrás dos fatos
                    GhostButton("💬 Conversar", Modifier.weight(1f)) { onTalk(a.id) }
                    GhostButton("Fechar aviso", Modifier.weight(1f)) { onAlert(0L) }
                }
            }
        }
        val others = ui.alerts.filter { it.id != ui.focus?.id }
        if (others.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().glass(p, notifShape, elevation = 6.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (ui.focus == null) "Avisos do Hélio (24 h)" else "Outros avisos do Hélio (24 h)", style = T.small, color = p.muted)
                others.take(if (allAlerts) 12 else 3).forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onAlert(a.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Bullet(when (a.tone) { 2 -> p.bad; 1 -> Helio.glow; else -> p.good }, 6.dp)
                        Text(a.title, Modifier.weight(1f), style = T.small, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(NotifLogic.age(a.time, now), style = T.small, color = p.muted)
                    }
                }
                if (others.size > 3) Text(
                    if (allAlerts) "Mostrar menos" else "Ver todos (${others.size})",
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { allAlerts = !allAlerts }.padding(vertical = 4.dp),
                    style = T.small, color = if (p.darkness > 0.5f) Helio.text else Helio.textOnLight,
                )
            }
        }

        when {
            ui.locked && com.coffeelabs.monitor.ui.kit.Look2.on -> com.coffeelabs.monitor.ui.kit.PanelLock("As notificações guardadas ficam trancadas junto com as memórias.", null, "Destrancar com a digital", onUnlock)
            ui.locked -> NCard {
                Text("Trancadas pela trava", style = T.bodyStrong, color = p.text)
                NNote("As notificações guardadas ficam trancadas junto com as memórias. Destranque com a sua digital para ver.")
                GhostButton("Destrancar com a digital", Modifier.fillMaxWidth(), onClick = onUnlock)
            }
            !ui.granted -> NCard {
                Text("Falta ligar o acesso", style = T.bodyStrong, color = p.text)
                NNote("Para mostrar as notificações, o Android precisa que você ligue \"Hélio Notificações\" em Acesso a notificações.")
                NNote("O que eu faço com elas: guardo por 24 h num arquivo criptografado só neste celular. Nada vai para a internet nem para o backup.")
                NNote("Se o Android disser \"configuração restrita\": abra Apps › Hélio › ⋮ › Permitir configurações restritas e volte aqui.")
                GhostButton("Abrir Acesso a notificações", Modifier.fillMaxWidth()) { runCatching { ctx.startActivity(NotifStore.settingsIntent()) } }
            }
            ui.book.items.isEmpty() -> NCard {
                Text("Nada por aqui", style = T.bodyStrong, color = p.text)
                NNote("Nenhuma notificação nas últimas 24 h. As novas aparecem aqui assim que chegarem.")
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (confirmClear) {
                        GhostButton("Sim, apagar todas", Modifier.weight(1f), color = p.bad) { confirmClear = false; shownId = 0L; onClear() }
                        GhostButton("Cancelar", Modifier.weight(1f)) { confirmClear = false }
                    } else {
                        GhostButton("Apagar todas", Modifier.weight(1f), color = p.bad) { confirmClear = true }
                        GhostButton("Voltar à conversa", Modifier.weight(1f), onClick = onChat)
                    }
                }
                if (confirmClear) NNote("Apaga o histórico do Hélio e tira da barra do celular as que ainda estão lá.")
                failed?.let { NNote(it) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ui.book.items, key = { it.id }) { n ->
                        val open = n.isCode && shownId == n.id && now < shownUntil
                        Row(
                            Modifier.fillMaxWidth().glass(p, notifShape, elevation = 6.dp).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (n.active) Bullet(Helio.glow, 6.dp)
                                    Text(
                                        (if (n.isCode) "Código de verificação" else n.app.ifBlank { "App" }) + "  ·  " + NotifLogic.age(n.time, now),
                                        style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (n.isCode) {
                                    Text(if (open) n.code.orEmpty() else "••••••", style = T.title, color = p.text)
                                    NNote(if (open) "Some de novo em instantes." else "Guardado sem o app e sem o texto.")
                                } else {
                                    if (n.title.isNotBlank()) Text(n.title, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (n.text.isNotBlank()) Text(n.text, style = T.small, color = p.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (n.isCode && !open) IconBubble(Ic.lock, "Mostrar o código com a digital") {
                                val a = ctx.activity()
                                if (a == null) failed = "Não consegui abrir a digital agora."
                                else AppLock.promptBiometric(
                                    a, "Mostrar o código",
                                    onOk = { failed = null; shownId = n.id; now = System.currentTimeMillis(); shownUntil = now + CODE_SHOWN_MS },
                                    onFail = { why -> failed = if (why == AppLock.CANCELED) null else "Não mostrei o código: $why" },
                                )
                            }
                            IconBubble(Ic.trash, "Apagar esta notificação") { if (shownId == n.id) shownId = 0L; onDelete(n) }
                        }
                    }
                }
            }
        }
        // 1.0.0: o "voltar para a conversa" é a seta da faixa de chat embaixo
    }
}

@Composable
private fun NCard(content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(p, notifShape, elevation = 8.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun NNote(text: String) {
    Text(text, style = T.small, color = LocalPalette.current.muted)
}
