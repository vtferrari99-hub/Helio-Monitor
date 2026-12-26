package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthPanel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.github.VisitEvent
import com.coffeelabs.monitor.github.VisitLevel
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.Orb
import com.coffeelabs.monitor.ui.kit.Tag
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T

/**
 * Aviso do GitHub (visitas e alertas de segurança), 1.0.0: uma notificação fina logo abaixo dos botões do topo,
 * no visual dos chats (preto e cinza). Não cobre a trava, o modo claro, o Hélio nem o campo de escrever.
 * Fechada: ponto vermelho (sério) ou azul (visita comum), o título e o repositório numa linha, a seta para abrir e o X.
 * Aberta (seta): o conselho do Hélio e os botões de antes (ver acessos, detalhes, silenciar, ok).
 */
@Composable
fun VisitBanner(
    e: VisitEvent,
    onLock: () -> Unit,
    onDetails: () -> Unit,
    onMute: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalPalette.current
    val serious = e.level != VisitLevel.NORMAL
    val tone: Color = if (serious) p.bad else p.accent
    val shape = RoundedCornerShape(20.dp)
    var open by rememberSaveable(e.title, e.repo) { mutableStateOf(false) }
    Column(
        Modifier
            .helioTopPadding()
            // abaixo da trava e do modo claro (canto direito do topo)
            .padding(start = 14.dp, end = 14.dp, top = 108.dp)
            .fillMaxWidth()
            .depthPanel(shape)
            .border(1.dp, tone.copy(alpha = 0.45f), shape)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(tone))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = Depth.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${e.repo} · ${if (e.isPublic) "público" else "privado"}", style = T.tiny, color = Depth.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BannerKey(if (open) Ic.up else Ic.down, if (open) "Recolher o aviso" else "Abrir o aviso") { open = !open }
            Spacer(Modifier.width(6.dp))
            BannerKey(Ic.close, "Dispensar o aviso", onDismiss)
        }
        if (open) {
            Column(Modifier.padding(end = 6.dp, top = 6.dp, bottom = 4.dp)) {
                val where = listOfNotNull(
                    e.origin?.takeIf { it.isNotBlank() }?.let { "veio de $it" },
                    e.page?.takeIf { it.isNotBlank() }?.let { "abriu $it" },
                ).joinToString(" · ")
                if (where.isNotEmpty()) {
                    Text(where, style = T.small, color = Depth.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                }
                Text(e.advice, style = T.body, color = Depth.text, maxLines = 5, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(e.mainLabel, Modifier.weight(1f), color = tone, onClick = onLock)
                    GhostButton("Detalhes", Modifier.weight(1f), onClick = onDetails)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (e.level != VisitLevel.SECURITY) GhostButton("Silenciar 24 h", Modifier.weight(1f), color = p.muted, onClick = onMute)
                    GhostButton("Ok", Modifier.weight(1f), onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun BannerKey(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).depthKey(androidx.compose.foundation.shape.CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Depth.text, modifier = Modifier.size(16.dp))
    }
}
