package com.coffeelabs.monitor.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.data.AddressGuard
import com.coffeelabs.monitor.data.FlowDir
import com.coffeelabs.monitor.data.MoveFlag
import com.coffeelabs.monitor.data.MoveKind
import com.coffeelabs.monitor.data.Movement
import com.coffeelabs.monitor.data.SendAsset
import com.coffeelabs.monitor.data.WalletHistory
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.store.WalletSendStore
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.web.WalletClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val hxShape = RoundedCornerShape(20.dp)

/** 1.14.0: a marca de uma linha do extrato da Solana (golpe do endereço parecido, poeira ou nada). */
internal fun solFlag(m: Movement, compare: Set<String>, poison: Set<String>): MoveFlag? =
    if (m.failed || m.kind != MoveKind.TRANSFER) null
    else AddressGuard.flag(m.dir, m.counterpart, AddressGuard.dustSol(m.asset, m.units), m.units == 0L, compare, poison)

/** Linha para o escudo aprender (contraparte, não conta como "valor de verdade", marca). */
internal fun solLearn(m: Movement, f: MoveFlag?): Triple<String?, Boolean, MoveFlag?> =
    Triple(m.counterpart, m.failed || m.kind != MoveKind.TRANSFER || AddressGuard.dustSol(m.asset, m.units), f)
private val hxDate = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())

private fun SendAsset.units(u: Long): String = show(u)

/**
 * Extrato da sua carteira numa moeda (1.3.1): entradas e saídas lidas da rede Solana, da mais nova para a mais velha,
 * 15 por vez. Toque numa linha para ver a transação no explorador.
 */
@Composable
internal fun HistorySection(owner: String, asset: SendAsset, hide: Boolean, visible: Boolean, reload: Int) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember(owner, asset, reload) { mutableStateOf<List<Movement>>(emptyList()) }
    var next by remember(owner, asset, reload) { mutableStateOf<String?>(null) }
    var loading by remember(owner, asset, reload) { mutableStateOf(false) }
    var loaded by remember(owner, asset, reload) { mutableStateOf(false) }
    var error by remember(owner, asset, reload) { mutableStateOf<String?>(null) }
    // 1.14.0: escudo do endereço parecido (o que comparar, o que já é golpe, as marcas de cada linha)
    var compare by remember(owner, asset, reload) { mutableStateOf<Set<String>>(emptySet()) }
    var poison by remember(owner, asset, reload) { mutableStateOf<Set<String>>(emptySet()) }
    var showDust by remember(owner, asset, reload) { mutableStateOf(false) }

    fun load(before: String?) {
        loading = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { WalletClient.history(owner, asset, before) }.onSuccess { (list, _) ->
                    // marca com o que já se sabia, aprende com o que veio e relê (o envio já usa o que aprendeu)
                    val cmp = runCatching { WalletSendStore.compareSet() }.getOrDefault(emptySet())
                    val poi = runCatching { WalletSendStore.poison() }.getOrDefault(emptySet())
                    WalletSendStore.learn(list.map { m -> solLearn(m, solFlag(m, cmp, poi)) })
                    compare = cmp
                    poison = runCatching { WalletSendStore.poison() }.getOrDefault(poi)
                }
            }
            r.onSuccess { (list, more) -> items = if (before == null) list else items + list; next = more; error = null }
                .onFailure { error = it.message?.removePrefix("Internet do Hélio: ") ?: "não consegui ler o extrato" }
            loading = false; loaded = true
        }
    }
    LaunchedEffect(owner, asset, reload, visible) { if (visible) load(null) }

    val mask = "•••••"
    Column(
        Modifier.fillMaxWidth().glass(p, hxShape, elevation = 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Extrato ${asset.label}", style = T.bodyStrong, color = p.text)
        if (items.isNotEmpty()) {
            val (inU, outU) = WalletHistory.totals(items)
            Text(
                if (hide) "Entradas $mask · Saídas $mask" else "Entradas +${asset.units(inU)} · Saídas −${asset.units(outU)}",
                style = T.small, color = p.muted,
            )
        }
        error?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, style = T.small, color = p.warn) }
        when {
            !loaded && loading -> Text("Lendo o extrato na rede Solana…", style = T.small, color = p.muted)
            loaded && items.isEmpty() && error == null -> Text("Nenhum movimento de ${asset.label} ainda.", style = T.small, color = p.muted)
        }
        val flags = items.map { solFlag(it, compare, poison) }
        val dust = flags.count { it == MoveFlag.DUST }
        val scams = flags.count { it == MoveFlag.POISON }
        if (scams > 0) Text(
            "⚠ ${if (scams == 1) "1 linha é" else "$scams linhas são"} do golpe do endereço parecido. Nunca copie endereço do extrato: peça de novo a quem vai receber.",
            style = T.small, color = p.bad,
        )
        items.forEachIndexed { i, m ->
            val flag = flags.getOrNull(i)
            if (flag == MoveFlag.DUST && !showDust) return@forEachIndexed
            val inflow = m.dir == FlowDir.IN
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .pressable(label = "${WalletHistory.title(m)}, abrir no explorador") {
                        ctx.startActivity(com.coffeelabs.monitor.guard.LinkOut.out(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://solscan.io/tx/${m.sig}"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(30.dp).background((if (inflow) p.good else p.bad).copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(if (inflow) "↓" else "↑", style = T.bodyStrong, color = if (inflow) p.good else p.bad) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    if (flag == MoveFlag.POISON) {
                        val real = AddressGuard.imitates(m.counterpart, compare)
                        Text(real?.let { "⚠ Golpe: imita ${WalletLogic.short(it)}" } ?: "⚠ Golpe do endereço parecido", style = T.bodyStrong, color = p.bad, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Não copie este endereço · envio para ele é barrado", style = T.small, color = p.bad, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else
                    Text(WalletHistory.title(m), style = T.body, color = if (m.failed) p.warn else p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(
                        m.at?.let { hxDate.format(Instant.ofEpochMilli(it)) },
                        if (m.feeLamports > 0 && !m.failed && !hide) "taxa ${SendAsset.SOL.units(m.feeLamports)}" else null,
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = T.small, color = p.muted)
                }
                Text(
                    if (hide) mask else (if (inflow) "+" else "−") + asset.units(m.units),
                    style = T.bodyStrong, color = if (inflow) p.good else p.text,
                )
            }
        }
        if (dust > 0) GhostButton(
            if (showDust) "Esconder a poeira" else "$dust ${if (dust == 1) "entrada de poeira escondida" else "entradas de poeira escondidas"} (valor quase zero de desconhecidos)",
            Modifier.fillMaxWidth(),
        ) { showDust = !showDust }
        if (next != null) GhostButton(if (loading) "Lendo…" else "Ver mais", Modifier.fillMaxWidth()) { if (!loading) load(next) }
    }
}
