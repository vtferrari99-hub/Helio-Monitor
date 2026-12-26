package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.data.AlertDesk
import com.coffeelabs.monitor.guard.AlertasBus
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.guard.HelioNotices
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A tela do chat Alertas (1.106.0): a lista do que o Hélio achou suspeito, com a chave "Conheço / Não conheço" ao lado
 * de cada item. A lista e as ações moram no [AlertasBus]; aqui é só o desenho e o toque.
 *
 * - "Conheço" vale na hora (dá para desfazer: app em "conhecidos", aviso em "Voltar a avisar").
 * - "Não conheço" num app abre a desinstalação do Android (quem confirma é você, na tela dele).
 * - "Não conheço" num arquivo pede a digital antes de tirar o arquivo.
 */
@Composable
fun AlertasPanel(
    visible: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Alertas",
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val items by AlertasBus.items.collectAsState()
    val mutes by AlertasBus.mutes.collectAsState()
    val said by AlertasBus.said.collectAsState()
    val busy by AlertasBus.busy.collectAsState()
    val notices by HelioNotices.version.collectAsState()

    // lê ao abrir, a cada aviso novo e de tempos em tempos (para ver o app que você acabou de desinstalar sumir)
    LaunchedEffect(visible, notices) {
        if (!visible) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) { AlertasBus.refresh(app) }
            delay(4_000L)
        }
    }

    fun known(item: AlertDesk.Item) {
        scope.launch { withContext(Dispatchers.IO) { AlertasBus.known(app, item) } }
    }

    fun unknown(item: AlertDesk.Item) {
        when (AlertDesk.unknown(item).act) {
            AlertDesk.Act.UNINSTALL -> {
                val pkg = item.pkg ?: return
                Actions.uninstall(ctx, pkg)
                scope.launch { withContext(Dispatchers.IO) { AlertasBus.uninstalling(app, item) } }
            }
            AlertDesk.Act.DELETE_FILE -> {
                val act = ctx.walletActivity()
                if (act == null) { AlertasBus.said.value = "Não consegui abrir a digital agora."; return }
                AppLock.promptBiometric(
                    act, "Excluir ${item.title}",
                    onOk = { scope.launch { withContext(Dispatchers.IO) { AlertasBus.deleteFile(app, item) } } },
                    onFail = { why -> AlertasBus.said.value = if (why == AppLock.CANCELED) "Não excluí: você cancelou." else "Não excluí: $why" },
                )
            }
            AlertDesk.Act.NOTHING -> AlertasBus.explain(item)
        }
    }

    val list = items
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val sum = if (list == null) "Lendo o que eu vi no celular…" else AlertDesk.summary(list)
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "alertas", title, if (list == null) "lendo…" else if (list.isEmpty()) "vigiando o celular" else "esperando você decidir",
            big = when { list == null -> "Lendo…"; list.isEmpty() -> "Nada suspeito"; else -> com.coffeelabs.monitor.ui.kit.PanelLogic.count(list.size, "suspeito", "suspeitos") },
            sub = if (list.isNullOrEmpty()) "Quando algo aparecer, vem para cá" else "Você conhece?", oldStatus = sum,
        )
        if (said.isNotBlank()) Text(
            said, style = T.small, color = p.text,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.text.copy(alpha = 0.06f)).padding(horizontal = 10.dp, vertical = 8.dp),
        )
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list != null && list.isEmpty()) Text(
                "Nada suspeito agora. Quando eu achar um app, um arquivo ou um aparelho estranho, ele aparece aqui com a chave ao lado.",
                style = T.body, color = p.muted, modifier = Modifier.padding(vertical = 12.dp),
            )
            for (item in list.orEmpty()) AlertRow(item, working = item.id in busy, onKnown = { known(item) }, onUnknown = { unknown(item) })
            if (mutes.isNotEmpty()) {
                Text("SILENCIADOS · VOCÊ DISSE QUE CONHECE", style = T.label, color = p.muted, modifier = Modifier.padding(top = 8.dp))
                for (m in mutes) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.title.ifBlank { m.key }, style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Voltar a avisar", style = T.small, color = p.text,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(p.text.copy(alpha = 0.06f))
                            .pressable(label = "Voltar a avisar de ${m.title}") { scope.launch { withContext(Dispatchers.IO) { AlertasBus.unmute(app, m.key) } } }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

/** Um item: a bolinha do nível, o que é, o porquê e a chave "Conheço / Não conheço". */
@Composable
private fun AlertRow(item: AlertDesk.Item, working: Boolean, onKnown: () -> Unit, onUnknown: () -> Unit) {
    val p = LocalPalette.current
    val tone = if (item.level >= 2) p.bad else p.warn
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.text.copy(alpha = 0.05f))
            .border(1.dp, tone.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(tone))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = T.bodyStrong, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(AlertDesk.kindLabel(item.kind) + " · " + AlertDesk.levelLabel(item.level), style = T.small, color = tone, maxLines = 1)
            }
        }
        if (item.why.isNotBlank()) Text(item.why, style = T.small, color = p.muted, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (item.waiting) Text("Esperando você confirmar a desinstalação na tela do Android.", style = T.small, color = p.muted)
        // a chave: duas posições, uma ao lado da outra
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeySide("Conheço", "para o alerta", p.good, !working, Modifier.weight(1f), "Conheço ${item.title}: parar o alerta", onKnown)
            KeySide(
                "Não conheço",
                when (item.kind) { AlertDesk.Kind.APP -> "excluir o app"; AlertDesk.Kind.FILE -> "excluir o arquivo"; AlertDesk.Kind.OTHER -> "o que fazer" },
                p.bad, !working, Modifier.weight(1f), "Não conheço ${item.title}", onUnknown,
            )
        }
    }
}

/** Um lado da chave. */
@Composable
private fun KeySide(name: String, does: String, tint: Color, enabled: Boolean, modifier: Modifier, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = if (enabled) 0.16f else 0.06f))
            .border(1.dp, tint.copy(alpha = if (enabled) 0.55f else 0.2f), RoundedCornerShape(14.dp))
            .pressable(enabled = enabled, label = label, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = T.bodyStrong, color = if (enabled) p.text else p.muted, maxLines = 1)
        Text(does, style = T.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
