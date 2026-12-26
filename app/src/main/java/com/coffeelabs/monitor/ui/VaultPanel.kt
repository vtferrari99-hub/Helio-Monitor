package com.coffeelabs.monitor.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.content.Context
import android.content.ContextWrapper
import android.graphics.SurfaceTexture
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import android.view.WindowManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontFamily
import com.coffeelabs.monitor.store.PasswordLogic
import com.coffeelabs.monitor.PhotoPullUi
import com.coffeelabs.monitor.VaultUi
import com.coffeelabs.monitor.data.PhotoSources
import com.coffeelabs.monitor.data.StorageAccess
import com.coffeelabs.monitor.guard.AppLock
import com.coffeelabs.monitor.store.VaultIndex
import com.coffeelabs.monitor.store.VaultItem
import com.coffeelabs.monitor.store.VaultKind
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

private val vaultShape = RoundedCornerShape(20.dp)
private val tile = RoundedCornerShape(14.dp)

private tailrec fun Context.vaultActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.vaultActivity()
    else -> null
}

private fun iconOf(kind: VaultKind) = when (kind) {
    VaultKind.PHOTO -> Ic.image
    VaultKind.VIDEO -> Ic.video
    VaultKind.DOC -> Ic.doc
    VaultKind.OTHER -> Ic.box
}

/**
 * Gavetas: o cofre de arquivos do Storage. Só abre com a digital (sem PIN), tranca ao sair do app e na trava de pânico.
 * Lista de gavetas → arquivos da gaveta em grade → ver (foto e vídeo direto do arquivo cifrado), mover, exportar, apagar.
 */
@Composable
fun VaultPanel(
    ui: VaultUi,
    dark: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Gavetas",
    onChats: () -> Unit,
    onTheme: () -> Unit,
    onClose: () -> Unit,
    onUnlocked: () -> Unit,
    onMemUnlock: () -> Unit,
    onDrawer: (Long?) -> Unit,
    onPicking: (Boolean) -> Unit,
    onImport: (List<Uri>, Long?) -> Unit,
    onNewDrawer: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onRemoveDrawer: (Long) -> Unit,
    onMove: (Long, Long) -> Unit,
    onDelete: (Long) -> Unit,
    onExport: (Long, Uri?) -> Unit,
    /** 1.57.0: "Enviar pelo WhatsApp" (já depois da digital) e o fim da animação, que abre o WhatsApp. */
    onWhats: (Long) -> Unit = {},
    onWhatsLaunch: () -> Unit = {},
    thumb: suspend (VaultItem) -> ImageBitmap?,
    photo: suspend (VaultItem) -> ImageBitmap?,
    video: (VaultItem) -> MediaDataSource?,
    onTouch: () -> Unit = {},
    onBackupOn: (Boolean) -> Unit = {},
    onBackupNow: () -> Unit = {},
    onRestore: (CharArray) -> Unit = {},
    onBackupWipe: () -> Unit = {},
    /** 1.68.0: guarda uma senha nova na gaveta Senhas (nome, senha). */
    onSaveSecret: (String, String) -> Unit = { _, _ -> },
    /** 1.68.0: lê uma senha guardada (a tela pede a digital antes). */
    secret: suspend (VaultItem) -> String? = { null },
    /** 1.107.0: "Exportar imagens do aparelho" (gaveta Fotos): abrir a pergunta "de qual app?", fechar, trazer e parar. */
    onPullOpen: () -> Unit = {},
    onPullClose: () -> Unit = {},
    onPull: (String) -> Unit = {},
    onPullStop: () -> Unit = {},
    /** 1.107.0: a foto para a tela cheia, na resolução inteira. */
    photoFull: suspend (VaultItem) -> ImageBitmap? = { null },
    /** 1.107.0: foto saindo (já depois da digital): false = "Compartilhar"; true = "Stories" do Instagram. */
    onShareOut: (Long, Boolean) -> Unit = { _, _ -> },
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    // gavetas abertas: o Android não deixa tirar print, gravar a tela nem mostrar a miniatura nos apps recentes
    DisposableEffect(Unit) {
        val w = ctx.vaultActivity()?.window
        w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var query by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<Long?>(null) }
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<Long?>(null) }
    /** 1.68.0: criando uma senha: null = não; false = senha comum; true = senha do Wi-Fi. */
    var creating by remember { mutableStateOf<Boolean?>(null) }
    /** 1.107.0: foto aberta: false = tela cheia; true = o cartão com Mover, Exportar e Apagar ("Mais"). */
    var details by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> onImport(uris, ui.drawer) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri -> onExport(exporting ?: 0L, uri); exporting = null }

    fun askFinger() {
        val a = ctx.vaultActivity()
        if (a == null) { failed = "Não consegui abrir a digital agora."; return }
        AppLock.promptBiometric(a, "Abrir as gavetas", onOk = { failed = null; onUnlocked() }, onFail = { why -> failed = if (why == AppLock.CANCELED) null else "Não abri: $why" })
    }
    /** Arquivo saindo do cofre: a digital de novo, na hora (a tela da digital não tranca as gavetas). */
    fun leaving(title: String, go: () -> Unit) {
        val a = ctx.vaultActivity()
        if (a == null) { failed = "Não consegui abrir a digital agora."; return }
        onPicking(true)
        AppLock.promptBiometric(
            a, title,
            onOk = { onPicking(false); failed = null; opened = null; details = false; go() },
            onFail = { why -> onPicking(false); failed = if (why == AppLock.CANCELED) null else "Não enviei: $why" },
        )
    }
    // ao entrar, já pede a digital
    LaunchedEffect(Unit) { if (!ui.panic && !ui.unlocked) askFinger() }
    // trancou (2 min sem uso ou trava): nada fica aberto na tela
    LaunchedEffect(ui.unlocked) { if (!ui.unlocked) { opened = null; details = false; query = ""; renaming = false; creating = null } }

    val index = ui.index
    val drawer = ui.drawer?.let { index?.drawer(it) }
    // "voltar" do Android dentro de uma gaveta: volta para a lista de gavetas
    androidx.activity.compose.BackHandler(enabled = drawer != null && ui.unlocked) { renaming = false; onDrawer(null) }
    Column(modifier.fillMaxWidth().touches(onTouch).padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val line = when {
            ui.panic -> "trancadas pela trava"
            !ui.unlocked -> "trancadas"
            index == null -> "abrindo…"
            drawer != null -> "${index.count(drawer.id)} ${if (index.count(drawer.id) == 1) "arquivo" else "arquivos"} · ${VaultIndex.size(index.bytes(drawer.id))}"
            else -> "${index.items.size} ${if (index.items.size == 1) "arquivo" else "arquivos"} · ${VaultIndex.size(index.bytes())} · livre ${VaultIndex.size(ui.free)}"
        }
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "vault", if (com.coffeelabs.monitor.ui.kit.Look2.on) title else drawer?.name ?: title, "cofre cifrado do Hélio",
            big = when { ui.panic || !ui.unlocked -> "Trancadas"; index == null -> "Abrindo…"; drawer != null -> drawer.name; else -> com.coffeelabs.monitor.ui.kit.PanelLogic.count(index.drawers.size, "gaveta", "gavetas") },
            sub = if (ui.panic || !ui.unlocked) "Só abrem com a sua digital" else if (index == null) "" else line,
            oldStatus = line,
            onBack = if (drawer != null) ({ renaming = false; onDrawer(null) }) else null,
        ) { IconBubble(Ic.lock, "Trancar e fechar", tint = p.bad, onClick = onClose) }

        ui.busy?.let { VNote("⏳ $it") }
        // trancadas, o motivo aparece na própria tela da digital
        if ((ui.unlocked && !ui.panic) || !com.coffeelabs.monitor.ui.kit.Look2.on) (failed ?: ui.note)?.let { VNote(it) }

        // busca pelo nome: na lista, em todas as gavetas; dentro de uma gaveta, só nela
        val searching = ui.unlocked && !ui.panic && index != null && query.isNotBlank()
        if (ui.unlocked && !ui.panic && index != null && index.items.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VField(query, if (drawer != null) "Buscar nesta gaveta" else "Buscar pelo nome", Modifier.weight(1f), { query = it.take(60); onTouch() }) {}
            if (query.isNotEmpty()) GhostButton("Limpar") { query = "" }
        }

        when {
            ui.panic && com.coffeelabs.monitor.ui.kit.Look2.on -> com.coffeelabs.monitor.ui.kit.PanelLock("Ficam trancadas junto com as memórias. Nada foi apagado: destranque as memórias e abra de novo.", null, "Destrancar memórias com a digital", onMemUnlock)
            ui.panic -> VCard {
                Text("Trancadas pela trava", style = T.bodyStrong, color = p.text)
                VNote("As gavetas ficam trancadas junto com as memórias. Nada foi apagado. Destranque as memórias com a sua digital e abra de novo.")
                GhostButton("Destrancar memórias", Modifier.fillMaxWidth(), onClick = onMemUnlock)
            }
            !ui.unlocked && com.coffeelabs.monitor.ui.kit.Look2.on -> com.coffeelabs.monitor.ui.kit.PanelLock("Seus arquivos cifrados, só neste celular. Trancam sozinhas com 2 minutos sem uso e quando você sai do Hélio.", failed ?: ui.note) { askFinger() }
            !ui.unlocked -> VCard {
                Text("Só com a sua digital", style = T.bodyStrong, color = p.text)
                VNote("As gavetas guardam seus arquivos cifrados, só neste celular. Elas trancam sozinhas quando você sai do Hélio ou fica 2 minutos sem mexer.")
                GhostButton("Abrir com a digital", Modifier.fillMaxWidth()) { askFinger() }
            }
            index == null -> Unit
            searching -> {
                val found = index.search(query, drawer?.id)
                VNote(when (found.size) { 0 -> "Nada com esse nome."; 1 -> "1 achado."; else -> "${found.size} achados." })
                if (found.isNotEmpty()) VaultGrid(found, thumb, Modifier.weight(1f), showDrawer = if (drawer == null) index else null) { details = false; opened = it }
            }
            drawer == null -> {
                GhostButton("Subir arquivos", Modifier.fillMaxWidth()) { if (ui.busy == null) { onPicking(true); runCatching { picker.launch(arrayOf("*/*")) }.onFailure { onPicking(false) } } }
                VNote("Cada arquivo vai para a gaveta do tipo dele. Para escolher a gaveta, entre nela e suba por lá. O original não é apagado.")
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(index.drawers, key = { it.id }) { d ->
                        Row(
                            Modifier.fillMaxWidth().clip(vaultShape).glass(p, vaultShape, elevation = 6.dp).clickable(role = Role.Button) { onDrawer(d.id) }.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(if (d.id == VaultIndex.SENHAS) Ic.lock else Ic.folder, contentDescription = null, tint = helioInk(), modifier = Modifier.size(22.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.name, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (d.id == VaultIndex.SENHAS) "${index.count(d.id)} ${if (index.count(d.id) == 1) "senha" else "senhas"} · abre com a digital"
                                    else "${index.count(d.id)} ${if (index.count(d.id) == 1) "arquivo" else "arquivos"} · ${VaultIndex.size(index.bytes(d.id))}",
                                    style = T.small, color = p.muted,
                                )
                            }
                            Text("›", style = T.title, color = helioInk())
                        }
                    }
                    item { BackupCard(ui, onBackupOn, onBackupNow, onRestore, onBackupWipe, onTouch) }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VField(newName, "Nome da nova gaveta", Modifier.weight(1f), { newName = it.take(VaultIndex.MAX_DRAWER_NAME) }) { if (newName.isNotBlank()) { onNewDrawer(newName); newName = "" } }
                            GhostButton("Criar") { if (newName.isNotBlank()) { onNewDrawer(newName); newName = "" } }
                        }
                    }
                }
            }
            // 1.68.0: gaveta Senhas: lista de nomes; cada senha abre com a digital
            drawer.id == VaultIndex.SENHAS -> {
                val list = index.inDrawer(drawer.id).sortedBy { VaultIndex.fold(it.name) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GhostButton("Nova senha", Modifier.weight(1f)) { creating = false }
                    GhostButton("Senha do Wi-Fi", Modifier.weight(1f)) { creating = true }
                }
                KeysCard()
                if (list.isEmpty()) VCard {
                    Text("Nenhuma senha ainda", style = T.bodyStrong, color = p.text)
                    VNote("Toque em \"Nova senha\": o Hélio sorteia uma senha forte (ou você cola a sua), você dá um nome e ela fica cifrada aqui. Para ver ou copiar, toque no nome e confirme com a digital.")
                } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.id }) { item ->
                        Row(
                            Modifier.fillMaxWidth().clip(vaultShape).glass(p, vaultShape, elevation = 6.dp).clickable(role = Role.Button) { opened = item.id }.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Ic.lock, contentDescription = null, tint = helioInk(), modifier = Modifier.size(20.dp))
                            Text(item.name, style = T.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("••••", style = T.bodyStrong, color = p.muted)
                        }
                    }
                }
            }
            else -> {
                val list = index.inDrawer(drawer.id)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GhostButton("Subir aqui", Modifier.weight(1f)) { if (ui.busy == null) { onPicking(true); runCatching { picker.launch(arrayOf("*/*")) }.onFailure { onPicking(false) } } }
                    if (drawer.id >= 100) GhostButton("Renomear") { renaming = !renaming; newName = drawer.name }
                    if (drawer.id >= 100 && list.isEmpty()) GhostButton("Tirar", color = p.bad) { onRemoveDrawer(drawer.id) }
                }
                // 1.107.0: na gaveta Fotos, o Hélio traz as imagens de um app do aparelho (você escolhe qual)
                if (drawer.id == VaultIndex.PHOTOS) {
                    if (ui.pulling) GhostButton("Parar", Modifier.fillMaxWidth(), color = p.bad, onClick = onPullStop)
                    else GhostButton("Exportar imagens do aparelho", Modifier.fillMaxWidth()) { if (ui.busy == null) onPullOpen() }
                }
                if (renaming) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VField(newName, "Novo nome", Modifier.weight(1f), { newName = it.take(VaultIndex.MAX_DRAWER_NAME) }) { if (newName.isNotBlank()) { onRename(drawer.id, newName); renaming = false; newName = "" } }
                    GhostButton("Salvar") { if (newName.isNotBlank()) { onRename(drawer.id, newName); renaming = false; newName = "" } }
                }
                if (list.isEmpty()) VCard {
                    Text("Gaveta vazia", style = T.bodyStrong, color = p.text)
                    VNote("Toque em \"Subir aqui\" e escolha os arquivos. Eles são cifrados, conferidos e ficam só neste celular.")
                } else VaultGrid(list, thumb, Modifier.weight(1f)) { details = false; opened = it }
            }
        }
        // 1.0.0: o "voltar para a conversa" é a seta da faixa de chat embaixo
    }

    // ---------- um arquivo aberto ----------
    val item = opened?.let { index?.item(it) }
    if (item != null && ui.unlocked && index != null && PasswordLogic.isSecret(item)) SecretViewer(
        item, secret, onTouch, onPicking,
        onClose = { opened = null },
        onDelete = { onDelete(item.id); opened = null },
    ) else if (item != null && ui.unlocked && index != null && item.kind == VaultKind.PHOTO && !details) {
        // 1.107.0: foto abre em tela cheia; as vizinhas são as outras fotos da mesma gaveta
        val photos = index.inDrawer(item.drawer).filter { it.kind == VaultKind.PHOTO }
        val at = photos.indexOfFirst { it.id == item.id }
        val prev = if (at > 0) photos[at - 1].id else null
        val next = if (at >= 0 && at < photos.size - 1) photos[at + 1].id else null
        PhotoFull(
            item, photoFull, onTouch,
            position = if (at >= 0 && photos.size > 1) "${at + 1} de ${photos.size}" else "",
            onPrev = if (prev != null) ({ opened = prev }) else null,
            onNext = if (next != null) ({ opened = next }) else null,
            onClose = { opened = null },
            onMore = { details = true },
            onShare = { leaving("Compartilhar \"${item.name}\"") { onShareOut(item.id, false) } },
            onWhats = { leaving("Enviar \"${item.name}\" pelo WhatsApp") { onWhats(item.id) } },
            onStory = { leaving("Mandar \"${item.name}\" para o Instagram") { onShareOut(item.id, true) } },
        )
    } else if (item != null && ui.unlocked && index != null) VaultViewer(
        item, index, photo, video, onTouch,
        onClose = { opened = null; details = false },
        onMove = { to -> onMove(item.id, to); opened = null },
        onDelete = { onDelete(item.id); opened = null },
        onExport = { exporting = item.id; onPicking(true); runCatching { saver.launch(item.name) }.onFailure { onPicking(false); exporting = null }; opened = null },
        onWhats = {
            // arquivo saindo do cofre: a digital de novo, na hora (a tela da digital não tranca as gavetas)
            val a = ctx.vaultActivity()
            if (a == null) failed = "Não consegui abrir a digital agora."
            else {
                onPicking(true)
                AppLock.promptBiometric(
                    a, "Enviar \"${item.name}\" pelo WhatsApp",
                    onOk = { onPicking(false); failed = null; opened = null; onWhats(item.id) },
                    onFail = { why -> onPicking(false); failed = if (why == AppLock.CANCELED) null else "Não enviei: $why" },
                )
            }
        },
    )

    // ---------- "Exportar imagens do aparelho": de qual app? (1.107.0) ----------
    ui.pull?.let { pull -> if (ui.unlocked) PullDialog(pull, onTouch, onPick = onPull, onClose = onPullClose) }

    // ---------- senha nova (1.68.0) ----------
    creating?.let { wifi ->
        if (ui.unlocked && index != null) SecretNew(wifi, onTouch, onSave = { name, pw -> onSaveSecret(name, pw) }, onClose = { creating = null })
    }

    // ---------- indo para o WhatsApp: o raio do Hélio ----------
    ui.sending?.let { s ->
        val sentItem = index?.item(s.item)
        val preview by produceState<ImageBitmap?>(null, s.item) { value = if (s.photo && sentItem != null) thumb(sentItem) else null }
        WhatsSendFx(preview, s.name, s.ready, onDone = onWhatsLaunch)
    }
}

@Composable
private fun VaultViewer(
    item: VaultItem,
    index: VaultIndex,
    photo: suspend (VaultItem) -> ImageBitmap?,
    video: (VaultItem) -> MediaDataSource?,
    onTouch: () -> Unit,
    onClose: () -> Unit,
    onMove: (Long) -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onWhats: () -> Unit,
) {
    val p = LocalPalette.current
    var moving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // a janela do arquivo aberto também é protegida contra print e gravação
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(
            Modifier.fillMaxWidth().touches(onTouch).padding(12.dp).clip(vaultShape).background(Color(0xF0061022)).border(1.dp, Helio.glow.copy(alpha = 0.35f), vaultShape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = T.bodyStrong, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${VaultIndex.size(item.size)} · ${index.drawer(item.drawer)?.name.orEmpty()}", style = T.small, color = Helio.light)
                }
                IconBubble(Ic.close, "Fechar", onClick = onClose)
            }
            when (item.kind) {
                VaultKind.PHOTO -> {
                    val state by produceState<Pair<Boolean, ImageBitmap?>>(false to null, item.id) { value = true to photo(item) }
                    val bmp = state.second
                    when {
                        bmp != null -> Image(bmp, contentDescription = item.name, modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).clip(tile), contentScale = ContentScale.Fit)
                        !state.first -> Text("Abrindo a foto…", style = T.small, color = Helio.light)
                        else -> Text("Não consegui mostrar esta imagem aqui. Ela está guardada inteira: use \"Exportar\" para abrir em outro app.", style = T.small, color = Helio.light)
                    }
                }
                VaultKind.VIDEO -> VaultVideo(item, video, onTouch)
                else -> Text("O Hélio guarda este tipo de arquivo, mas não abre aqui dentro. Use \"Exportar\" para tirar uma cópia e abrir em outro app.", style = T.small, color = Helio.light)
            }
            if (moving) {
                Text("Mover para:", style = T.small, color = Helio.light)
                index.drawers.filter { it.id != item.drawer && it.id != VaultIndex.SENHAS }.forEach { d -> GhostButton(d.name, Modifier.fillMaxWidth()) { onMove(d.id) } }
                GhostButton("Cancelar", Modifier.fillMaxWidth()) { moving = false }
            } else if (confirmDelete) {
                Text("Apagar \"${item.name}\" das gavetas? Não dá para desfazer. Se você já apagou o original, este é o único.", style = T.small, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Sim, apagar", Modifier.weight(1f), color = p.bad, onClick = onDelete)
                    GhostButton("Cancelar", Modifier.weight(1f)) { confirmDelete = false }
                }
            } else {
                GhostButton("⚡ Enviar pelo WhatsApp", Modifier.fillMaxWidth(), color = Color(0xFF25D366), onClick = onWhats)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Mover", Modifier.weight(1f)) { moving = true }
                GhostButton("Exportar", Modifier.weight(1f), onClick = onExport)
                GhostButton("Apagar", Modifier.weight(1f), color = p.bad) { confirmDelete = true }
                }
            }
        }
    }
}

/** Botão redondo para a tela cheia: sempre claro sobre o fundo preto, em qualquer visual do Hélio. */
@Composable
private fun DarkBubble(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(44.dp).clip(CircleShape).background(Color(0x99000000)).border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/**
 * 1.107.0: a foto em tela cheia, na resolução inteira (até 4096 px no lado maior). Pinça para aproximar e arrastar,
 * dois toques para aproximar e voltar, um toque para esconder os botões. Embaixo: Compartilhar, WhatsApp e Stories
 * (cada um pede a digital, porque a foto sai do cofre). "Mais" abre o cartão com Mover, Exportar e Apagar.
 * Protegida contra print e gravação, como as gavetas.
 */
@Composable
private fun PhotoFull(
    item: VaultItem,
    photo: suspend (VaultItem) -> ImageBitmap?,
    onTouch: () -> Unit,
    position: String,
    onPrev: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onClose: () -> Unit,
    onMore: () -> Unit,
    onShare: () -> Unit,
    onWhats: () -> Unit,
    onStory: () -> Unit,
) {
    var bars by remember { mutableStateOf(true) }
    var scale by remember(item.id) { mutableStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val state by produceState<Pair<Boolean, ImageBitmap?>>(false to null, item.id) { value = true to photo(item) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Box(Modifier.fillMaxSize().background(Color.Black).touches(onTouch)) {
            val bmp = state.second
            if (bmp != null) {
                Image(
                    bmp, contentDescription = item.name, contentScale = ContentScale.Fit, filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(item.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val s = (scale * zoom).coerceIn(1f, 8f)
                                // a foto nunca sai inteira da tela: o arrasto vai só até a borda dela
                                val maxX = size.width * (s - 1f) / 2f
                                val maxY = size.height * (s - 1f) / 2f
                                scale = s
                                offset = Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
                            }
                        }
                        .pointerInput(item.id) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else { scale = 3f }
                                },
                                onTap = { bars = !bars },
                            )
                        }
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                )
            } else {
                Text(
                    if (!state.first) "Abrindo a foto…" else "Não consegui mostrar esta imagem aqui. Ela está guardada inteira: toque em \"Mais\" e use \"Exportar\".",
                    style = T.small, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            }
            if (bars) {
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DarkBubble(Ic.close, "Fechar", onClick = onClose)
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = T.small, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(position, VaultIndex.size(item.size)).filter { it.isNotBlank() }.joinToString(" · "), style = T.tiny, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
                    }
                    GhostButton("Mais", color = Color.White, onClick = onMore)
                }
                if (onPrev != null) DarkBubble(Ic.back, "Foto anterior", Modifier.align(Alignment.CenterStart).padding(start = 6.dp), onClick = onPrev)
                if (onNext != null) DarkBubble(Ic.back, "Próxima foto", Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).graphicsLayer { rotationZ = 180f }, onClick = onNext)
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GhostButton("Compartilhar", Modifier.weight(1.35f), color = Color.White, onClick = onShare)
                    GhostButton("WhatsApp", Modifier.weight(1.1f), color = Color(0xFF25D366), onClick = onWhats)
                    GhostButton("Stories", Modifier.weight(1f), color = Color(0xFFE1306C), onClick = onStory)
                }
            }
        }
    }
}

/**
 * 1.107.0: "Exportar imagens do aparelho": o Hélio pergunta de qual app. Toque num app e ele traz as imagens desse app
 * para a gaveta Fotos, cifradas. Os originais não são apagados.
 */
@Composable
private fun PullDialog(pull: PhotoPullUi, onTouch: () -> Unit, onPick: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(
            Modifier.fillMaxWidth().touches(onTouch).padding(12.dp).clip(vaultShape).background(Color(0xF0061022)).border(1.dp, Helio.glow.copy(alpha = 0.35f), vaultShape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Exportar imagens do aparelho", style = T.bodyStrong, color = Color.White)
                    Text("De qual app? As imagens vêm para a gaveta Fotos, cifradas.", style = T.small, color = Helio.light)
                }
                IconBubble(Ic.close, "Fechar", onClick = onClose)
            }
            when {
                pull.needAccess -> {
                    Text(
                        "Para ver as imagens dos outros apps eu preciso do acesso aos arquivos (o mesmo da limpeza). As gavetas fecham enquanto você vai às configurações: na volta, abra de novo e toque no botão.",
                        style = T.small, color = Color.White,
                    )
                    GhostButton("Liberar o acesso aos arquivos", Modifier.fillMaxWidth()) {
                        onClose()
                        runCatching { ctx.startActivity(StorageAccess.settingsIntent(ctx)) }
                    }
                }
                pull.loading -> Text("Lendo as imagens do aparelho…", style = T.small, color = Helio.light)
                pull.error != null -> Text(pull.error.orEmpty(), style = T.small, color = Color.White)
                pull.sources.isEmpty() -> Text("Não achei imagens no aparelho.", style = T.small, color = Color.White)
                else -> {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pull.sources, key = { it.key }) { s ->
                            Row(
                                Modifier.fillMaxWidth().clip(tile).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Helio.glow.copy(alpha = 0.25f), tile)
                                    .clickable(enabled = s.fresh > 0, role = Role.Button) { onPick(s.key) }.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Ic.image, contentDescription = null, tint = helioInk(), modifier = Modifier.size(20.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(s.label, style = T.bodyStrong, color = if (s.fresh > 0) Color.White else Helio.light, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(PhotoSources.line(s), style = T.small, color = Helio.light, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (s.fresh > 0) Text("›", style = T.title, color = helioInk())
                            }
                        }
                    }
                    Text("Os originais continuam no celular. Com muitas imagens demora: deixe o Hélio aberto. Dá para parar e continuar depois.", style = T.small, color = Helio.light)
                }
            }
        }
    }
}

/** Toca o vídeo direto do arquivo cifrado (sem cópia aberta no disco). Toque no vídeo: pausa e continua. */
@Composable
private fun VaultVideo(item: VaultItem, video: (VaultItem) -> MediaDataSource?, onTouch: () -> Unit) {
    var state by remember(item.id) { mutableStateOf("Abrindo o vídeo…") }
    var ratio by remember(item.id) { mutableStateOf(16f / 9f) }
    val player = remember(item.id) { MediaPlayer() }
    val holder = remember(item.id) { arrayOfNulls<MediaDataSource>(1) }
    val surface = remember(item.id) { arrayOfNulls<Surface>(1) }
    // vídeo tocando conta como uso (as gavetas não trancam no meio do filme)
    LaunchedEffect(item.id) { while (true) { delay(20_000); if (runCatching { player.isPlaying }.getOrDefault(false)) onTouch() } }
    DisposableEffect(item.id) {
        onDispose {
            runCatching { player.release() }
            runCatching { holder[0]?.close() }
            runCatching { surface[0]?.release() }
        }
    }
    Box(Modifier.fillMaxWidth().heightIn(max = 460.dp), contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().aspectRatio(ratio).clip(tile).clickable {
                runCatching { if (player.isPlaying) { player.pause(); state = "⏸ Pausado (toque para continuar)" } else { player.start(); state = "" } }
            },
            factory = { c ->
                TextureView(c).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            runCatching {
                                val src = video(item) ?: error("sem fonte")
                                holder[0] = src
                                val s = Surface(st).also { surface[0] = it }
                                player.setSurface(s)
                                player.setDataSource(src)
                                player.setOnPreparedListener { mp ->
                                    if (mp.videoWidth > 0 && mp.videoHeight > 0) ratio = (mp.videoWidth.toFloat() / mp.videoHeight).coerceIn(0.4f, 2.4f)
                                    mp.start()
                                    state = ""
                                }
                                player.setOnCompletionListener { state = "Fim (toque para ver de novo)" }
                                player.setOnErrorListener { _, _, _ -> state = "Este formato de vídeo não toca aqui. Use \"Exportar\" para abrir em outro app."; true }
                                player.prepareAsync()
                            }.onFailure { state = "Não consegui abrir o vídeo. Ele está guardado inteiro: use \"Exportar\"." }
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { runCatching { player.setSurface(null) }; return true }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
        )
        if (state.isNotEmpty()) Text(state, Modifier.padding(12.dp).clip(tile).background(Color(0xB0000000)).padding(horizontal = 10.dp, vertical = 6.dp), style = T.small, color = Color.White)
    }
}

@Composable
private fun VField(value: String, hint: String, modifier: Modifier, onChange: (String) -> Unit, onDone: () -> Unit) {
    val p = LocalPalette.current
    val field = RoundedCornerShape(14.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = T.body.copy(color = p.text),
        cursorBrush = SolidColor(Helio.glow),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.heightIn(min = 44.dp).clip(field).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Helio.glow.copy(alpha = 0.30f), field).padding(horizontal = 14.dp, vertical = 12.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(hint, style = T.body, color = p.muted)
            inner()
        },
    )
}

@Composable
private fun VCard(content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().glass(p, vaultShape, elevation = 8.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun VNote(text: String) {
    Text(text, style = T.small, color = LocalPalette.current.muted)
}

/** Avisa de qualquer toque (sem roubar o toque de ninguém): é o que segura a tranca de 2 minutos. */
private fun Modifier.touches(onTouch: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); onTouch() } }
}

@Composable
private fun VaultGrid(list: List<VaultItem>, thumb: suspend (VaultItem) -> ImageBitmap?, modifier: Modifier, showDrawer: VaultIndex? = null, onOpen: (Long) -> Unit) {
    val p = LocalPalette.current
    LazyVerticalGrid(
        columns = GridCells.Fixed(3), modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(list, key = { it.id }) { item ->
            val bmp by produceState<ImageBitmap?>(null, item.id, item.hasThumb) { value = if (item.hasThumb) thumb(item) else null }
            Column(Modifier.clip(tile).clickable(role = Role.Button) { onOpen(item.id) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(tile).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Helio.glow.copy(alpha = 0.25f), tile), contentAlignment = Alignment.Center) {
                    val b = bmp
                    if (b != null) Image(b, contentDescription = item.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(iconOf(item.kind), contentDescription = null, tint = helioInk(), modifier = Modifier.size(28.dp))
                    if (item.kind == VaultKind.VIDEO) Text("▶", Modifier.align(Alignment.BottomEnd).padding(6.dp), style = T.bodyStrong, color = Color.White)
                }
                Text(item.name, style = T.tiny, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(showDrawer?.drawer(item.drawer)?.name ?: VaultIndex.size(item.size), style = T.tiny, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Backup das Gavetas no Drive: liga/desliga, "fazer agora", andamento e "Trazer do Drive" (celular novo ou
 * restauração que parou no meio). A senha do backup é digitada só aqui, nunca na conversa.
 */
@Composable
private fun BackupCard(ui: VaultUi, onOn: (Boolean) -> Unit, onNow: () -> Unit, onRestore: (CharArray) -> Unit, onWipe: () -> Unit, onTouch: () -> Unit) {
    val p = LocalPalette.current
    val b = ui.backup ?: return
    var restoring by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    var wiping by remember { mutableStateOf(false) }
    val fmt = remember { java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR")) }
    val empty = ui.index?.items?.isEmpty() != false
    VCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Ic.restore, contentDescription = null, tint = helioInk(), modifier = Modifier.size(20.dp))
            Text("Backup no Drive", style = T.bodyStrong, color = p.text, modifier = Modifier.weight(1f))
            Text(if (b.on) "ligado" else "desligado", style = T.small, color = if (b.on) helioInk() else p.muted)
        }
        when {
            b.on -> {
                VNote(b.status ?: if (b.last > 0) "Última cópia completa: ${fmt.format(java.util.Date(b.last))}." else "Primeira cópia: começa no Wi-Fi.")
                b.error?.let { VNote("Último problema: $it.") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Fazer agora", Modifier.weight(1f), onClick = onNow)
                    GhostButton("Desligar", Modifier.weight(1f), color = p.bad) { onOn(false) }
                }
            }
            b.blocked != null -> VNote("Para ligar: ${b.blocked}.")
            else -> {
                VNote("Cópia cifrada das gavetas na pasta escondida do Hélio no seu Drive. Sobe só no Wi-Fi. Sem a senha do backup ninguém abre.")
                GhostButton("Ligar backup das gavetas", Modifier.fillMaxWidth()) { onOn(true) }
            }
        }
        if (b.blocked == null && (b.on || b.last > 0)) {
            if (!wiping) GhostButton("Apagar o backup do Drive", Modifier.fillMaxWidth(), color = p.bad) { wiping = true }
            else {
                VNote("Apagar do Drive a cópia das gavetas? As gavetas deste celular continuam. O backup fica desligado.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Sim, apagar", Modifier.weight(1f), color = p.bad) { wiping = false; onWipe() }
                    GhostButton("Cancelar", Modifier.weight(1f)) { wiping = false }
                }
            }
        }
        if (empty || ui.missing > 0) {
            if (!restoring) GhostButton(if (empty) "Trazer do Drive" else "Completar do Drive (${ui.missing} faltando)", Modifier.fillMaxWidth()) { restoring = true; pass = "" }
            else {
                VNote(if (empty) "Digite a senha do backup. Os arquivos chegam cifrados e são conferidos um a um. Deixe o Hélio aberto até terminar." else "Digite a senha do backup para trazer o que faltou.")
                val field = RoundedCornerShape(14.dp)
                BasicTextField(
                    value = pass,
                    onValueChange = { pass = it.take(128); onTouch() },
                    singleLine = true,
                    textStyle = T.body.copy(color = p.text),
                    cursorBrush = SolidColor(Helio.glow),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(field).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Helio.glow.copy(alpha = 0.30f), field).padding(horizontal = 14.dp, vertical = 12.dp),
                    decorationBox = { inner -> if (pass.isEmpty()) Text("Senha do backup", style = T.body, color = p.muted); inner() },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("Trazer", Modifier.weight(1f)) { if (pass.isNotEmpty() && ui.busy == null) { onRestore(pass.toCharArray()); pass = ""; restoring = false } }
                    GhostButton("Cancelar", Modifier.weight(1f)) { pass = ""; restoring = false }
                }
            }
        }
    }
}

// ---------- senhas (1.68.0) ----------

private const val CLIP_LABEL = "Hélio · senha"
private const val CLIP_CLEAR_MS = 45_000L

/**
 * Copia a senha marcada como sensível (o teclado e a prévia do Android não mostram o texto) e tira da área de
 * transferência depois de 45 s, se ainda for ela.
 */
private fun copySecret(ctx: Context, text: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(CLIP_LABEL, text)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    cm.setPrimaryClip(clip)
    Handler(Looper.getMainLooper()).postDelayed({
        runCatching {
            // com o Hélio fora da tela o Android pode esconder qual é a cópia atual: aí limpa assim mesmo (melhor sobrar proteção)
            val d = cm.primaryClipDescription
            if (d == null || d.label == CLIP_LABEL) cm.clearPrimaryClip()
        }
    }, CLIP_CLEAR_MS)
}

/** Abre o app Deco (para colar a senha nova do Wi-Fi). false = o app não está instalado. */
private fun openDeco(ctx: Context): Boolean = runCatching {
    val i = ctx.packageManager.getLaunchIntentForPackage(com.coffeelabs.monitor.guard.HelioTouch.DECO) ?: return false
    ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
}.getOrDefault(false)

private fun isWifiName(name: String) = Regex("\\bwi-?fi\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)

/** Uma senha guardada: pede a digital ao abrir; mostra escondida, com Mostrar, Copiar e Apagar. Fecha sozinha em 1 min. */
@Composable
private fun SecretViewer(
    item: VaultItem,
    secret: suspend (VaultItem) -> String?,
    onTouch: () -> Unit,
    onPicking: (Boolean) -> Unit,
    onClose: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var value by remember(item.id) { mutableStateOf<String?>(null) }
    var state by remember(item.id) { mutableStateOf("Confirme com a digital para abrir.") }
    var visible by remember(item.id) { mutableStateOf(false) }
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    var copied by remember(item.id) { mutableStateOf(false) }

    fun ask() {
        val a = ctx.vaultActivity()
        if (a == null) { state = "Não consegui abrir a digital agora."; return }
        onPicking(true)
        AppLock.promptBiometric(
            a, "Abrir a senha \"${item.name}\"",
            onOk = {
                onPicking(false)
                state = "Abrindo…"
                scope.launch { value = secret(item); state = if (value == null) "Não consegui abrir esta senha." else "" }
            },
            onFail = { why -> onPicking(false); state = if (why == AppLock.CANCELED) "Não abri. Toque em \"Abrir com a digital\" para tentar de novo." else "Não abri: $why" },
        )
    }
    LaunchedEffect(item.id) { ask() }
    // aberta, fecha sozinha em 1 minuto; ao fechar, a senha sai da tela e da memória da tela
    LaunchedEffect(value) { if (value != null) { delay(60_000); onClose() } }
    DisposableEffect(item.id) { onDispose { value = null } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(
            Modifier.fillMaxWidth().touches(onTouch).padding(12.dp).clip(vaultShape).background(Color(0xF0061022)).border(1.dp, Helio.glow.copy(alpha = 0.35f), vaultShape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Ic.lock, contentDescription = null, tint = Helio.light, modifier = Modifier.size(20.dp))
                Text(item.name, style = T.bodyStrong, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconBubble(Ic.close, "Fechar", onClick = onClose)
            }
            val v = value
            if (v == null) {
                Text(state, style = T.small, color = Helio.light)
                GhostButton("Abrir com a digital", Modifier.fillMaxWidth()) { ask() }
            } else {
                Text(
                    if (visible) v else "•".repeat(v.length.coerceAtMost(24)),
                    style = T.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = Color.White,
                    modifier = Modifier.fillMaxWidth().clip(tile).background(Color.White.copy(alpha = 0.06f)).padding(12.dp),
                )
                val bits = PasswordLogic.estimateBits(v)
                Text("${v.length} caracteres · até ~$bits bits · ${PasswordLogic.label(bits)}", style = T.small, color = Helio.light)
                if (copied) Text("Copiada ✓ Cole onde precisar. Ela sai da área de transferência em 45 s.", style = T.small, color = Helio.light)
                if (state.isNotEmpty()) Text(state, style = T.small, color = Helio.light)
                if (confirmDelete) {
                    Text("Apagar a senha \"${item.name}\"? Não dá para desfazer.", style = T.small, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("Sim, apagar", Modifier.weight(1f), color = p.bad, onClick = onDelete)
                        GhostButton("Cancelar", Modifier.weight(1f)) { confirmDelete = false }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton(if (visible) "Esconder" else "Mostrar", Modifier.weight(1f)) { visible = !visible; onTouch() }
                        GhostButton("Copiar", Modifier.weight(1f)) { copySecret(ctx, v); copied = true; onTouch() }
                        GhostButton("Apagar", Modifier.weight(1f), color = p.bad) { confirmDelete = true }
                    }
                    if (isWifiName(item.name)) GhostButton("Copiar e abrir o app Deco", Modifier.fillMaxWidth()) {
                        copySecret(ctx, v); copied = true
                        if (!openDeco(ctx)) state = "Não achei o app Deco neste celular."
                    }
                }
            }
        }
    }
}

/**
 * Senha nova: o Hélio sorteia uma senha forte (SecureRandom), ou você digita ou cola a sua. Mostra a força estimada.
 * [wifi] = senha do Wi-Fi: só letras e números (mais fácil de digitar na TV e nas câmeras) e, depois de guardar,
 * "Copiar e abrir o app Deco" para trocar lá.
 */
@Composable
private fun SecretNew(wifi: Boolean, onTouch: () -> Unit, onSave: (String, String) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val rnd = remember { java.security.SecureRandom() }
    var name by remember { mutableStateOf(if (wifi) "Wi-Fi de casa" else "") }
    var length by remember { mutableStateOf(PasswordLogic.DEFAULT_LENGTH) }
    // 1.73.0: com símbolos, sem símbolos ou Base58 (o alfabeto dos endereços de Bitcoin, sem 0/O/I/l)
    var style by remember { mutableStateOf(if (wifi) PasswordLogic.Style.PLAIN else PasswordLogic.Style.SYMBOLS) }
    var pw by remember { mutableStateOf(PasswordLogic.generate(rnd, PasswordLogic.DEFAULT_LENGTH, style)) }
    var typed by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun again() { pw = PasswordLogic.generate(rnd, length, style); typed = false; onTouch() }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(
            Modifier.fillMaxWidth().touches(onTouch).padding(12.dp).clip(vaultShape).background(Color(0xF0061022)).border(1.dp, Helio.glow.copy(alpha = 0.35f), vaultShape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (wifi) "Nova senha do Wi-Fi" else "Nova senha", style = T.bodyStrong, color = Color.White, modifier = Modifier.weight(1f))
                IconBubble(Ic.close, "Fechar", onClick = onClose)
            }
            if (saved) {
                Text("Guardada ✓ Agora troque no roteador: copie, abra o app Deco, vá em Wi-Fi e cole a senha nova. Todos os aparelhos da casa caem e precisam da senha nova (TV, câmeras, Alexa).", style = T.small, color = Color.White)
                note?.let { Text(it, style = T.small, color = Helio.light) }
                GhostButton("Copiar e abrir o app Deco", Modifier.fillMaxWidth()) {
                    copySecret(ctx, pw)
                    note = if (openDeco(ctx)) null else "Copiada ✓ Não achei o app Deco neste celular: cole no app do seu roteador."
                }
                GhostButton("Fechar", Modifier.fillMaxWidth(), onClick = onClose)
            } else {
            VField(name, "Nome (ex.: Nubank, e-mail, Wi-Fi de casa)", Modifier.fillMaxWidth(), { name = it.take(VaultIndex.MAX_NAME); onTouch() }) {}
            val field = RoundedCornerShape(14.dp)
            BasicTextField(
                value = pw,
                onValueChange = { pw = it.take(PasswordLogic.MAX_SECRET).replace("\n", ""); typed = true; onTouch() },
                singleLine = true,
                textStyle = T.body.copy(color = Color.White, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(Helio.glow),
                visualTransformation = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(field).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Helio.glow.copy(alpha = 0.30f), field).padding(horizontal = 14.dp, vertical = 12.dp),
                decorationBox = { inner -> if (pw.isEmpty()) Text("Senha (sorteada ou a sua)", style = T.body, color = Helio.light); inner() },
            )
            val bits = if (typed) PasswordLogic.estimateBits(pw) else PasswordLogic.generatedBits(length, style)
            Text(
                (if (typed) "Sua senha: até ~$bits bits" else "Sorteada: $bits bits") + " · ${PasswordLogic.label(bits)} · força bruta a um trilhão de tentativas por segundo: ${PasswordLogic.crackTime(bits)}",
                style = T.small, color = if (bits >= 80) Helio.light else p.bad,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(if (visible) "Esconder" else "Mostrar", Modifier.weight(1f)) { visible = !visible }
                GhostButton("Sortear outra", Modifier.weight(1f)) { again() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Tamanho $length", Modifier.weight(1f)) {
                    val all = PasswordLogic.lengths(style)
                    length = all[(all.indexOf(length) + 1) % all.size]
                    again()
                }
                GhostButton(style.label, Modifier.weight(1f)) {
                    style = PasswordLogic.next(style)
                    if (length !in PasswordLogic.lengths(style)) length = PasswordLogic.defaultLength(style)
                    again()
                }
            }
            if (style == PasswordLogic.Style.BASE58) Text(
                "Base58: o alfabeto dos endereços de Bitcoin, sem 0, O, I e l (que se confundem). Sorteada aqui, nunca um endereço de verdade. Para guardar, não para decorar.",
                style = T.small, color = Helio.light,
            )
            if (wifi) Text("Wi-Fi: só letras e números, mais fácil de digitar na TV e nas câmeras. Depois de guardar, o Hélio copia e abre o app Deco para você colar.", style = T.small, color = Helio.light)
            note?.let { Text(it, style = T.small, color = p.bad) }
            GhostButton("Guardar nas Gavetas", Modifier.fillMaxWidth()) {
                when {
                    name.isBlank() -> note = "Dê um nome para a senha."
                    !PasswordLogic.valid(pw) -> note = "Senha vazia ou longa demais."
                    else -> { onSave(name.trim(), pw); if (wifi) saved = true else onClose() }
                }
            }
            }
        }
    }
}

/**
 * Teclado de senhas do Hélio (1.68.0): ativar e como usar. Ele escreve a senha direto no campo, sem copiar.
 */
@Composable
private fun KeysCard() {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(com.coffeelabs.monitor.guard.HelioKeys.enabled(ctx)) }
    // voltou das configurações do Android: confere de novo
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) on = com.coffeelabs.monitor.guard.HelioKeys.enabled(ctx) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    VCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("⌨", style = T.bodyStrong, color = helioInk())
            Text("Teclado de senhas do Hélio", style = T.bodyStrong, color = p.text, modifier = Modifier.weight(1f))
            Text(if (on) "ativo" else "desligado", style = T.small, color = if (on) helioInk() else p.muted)
        }
        if (on) VNote("No campo de senha de qualquer app, toque no botão de teclado (na barra de baixo) e escolha \"Hélio · senhas\". Escolha a senha, confirme com a digital e eu escrevo no campo, sem copiar. Depois volto ao seu teclado.")
        else {
            VNote("Escreve a senha direto no campo, sem passar pela área de transferência. Ele não tem teclas: não lê nem guarda o que você digita. O Android vai mostrar o aviso padrão de teclado; é normal.")
            GhostButton("Ativar o teclado do Hélio", Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}

/** O tom do Hélio que se lê no claro e no escuro. */
@Composable
private fun helioInk(): Color = if (LocalPalette.current.darkness > 0.5f) Helio.text else Helio.textOnLight
