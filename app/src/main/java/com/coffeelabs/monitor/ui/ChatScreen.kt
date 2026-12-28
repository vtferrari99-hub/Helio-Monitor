package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.kit.Orb

import com.coffeelabs.monitor.ui.kit.AreaChart
import com.coffeelabs.monitor.assistant.ChatChart
import com.coffeelabs.monitor.ui.kit.softShadow
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import kotlinx.coroutines.launch
import com.coffeelabs.monitor.assistant.Assistant
import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.assistant.ChatCard
import com.coffeelabs.monitor.assistant.ChatMessage
import com.coffeelabs.monitor.assistant.Tone
import com.coffeelabs.monitor.ui.kit.BackLink
import com.coffeelabs.monitor.ui.kit.Bullet
import com.coffeelabs.monitor.ui.kit.Corner
import com.coffeelabs.monitor.ui.kit.GhostButton
import com.coffeelabs.monitor.ui.kit.IconBubble
import com.coffeelabs.monitor.ui.kit.HelioScene
import com.coffeelabs.monitor.ui.kit.HelioStage
import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthPanel
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.coffeelabs.monitor.ui.kit.depthRow
import com.coffeelabs.monitor.ui.kit.floating
import com.coffeelabs.monitor.ui.kit.glass
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.kit.rise
import com.coffeelabs.monitor.ui.kit.sheetBand
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

/** O chat acontece no ambiente do Hélio, que segue o tema do app (claro ou escuro). */
@Composable
fun ChatScreen(vm: MonitorViewModel, onClose: (() -> Unit)?, onAction: (ChatAction) -> Unit) {
    // 1.81.0: a casca dos chats: o botão de chats faz a tela deslizar para a esquerda e a lista nova entrar pela direita
    // 2.0.0: no visual novo, a lista sobe em folha e o chat nasce da linha tocada
    if (com.coffeelabs.monitor.ui.kit.Look2.on) ChatsSheet(vm, onAction) { HelioChat(vm, onClose, onAction) }
    else ChatsShell(vm, onAction) { HelioChat(vm, onClose, onAction) }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun HelioChat(vm: MonitorViewModel, onClose: (() -> Unit)?, onAction: (ChatAction) -> Unit) {
    val p = LocalPalette.current
    val messages by vm.chat.collectAsState()
    val thinking by vm.thinking.collectAsState()
    val download by vm.download.collectAsState()
    val suggestions by vm.suggestions.collectAsState()
    var draft by rememberSaveable { mutableStateOf("") }
    val roomsUi by vm.rooms.collectAsState()
    val correctable by vm.correctable.collectAsState()
    val liked by vm.liked.collectAsState()
    val lastMissed by vm.lastMissed.collectAsState()
    // ---------- voz: microfone ao lado do campo, reconhecimento só no aparelho ----------
    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val voice = androidx.compose.runtime.remember {
        com.coffeelabs.monitor.voice.VoiceInput(appCtx, onText = { RoomBus.showChat.value = true; vm.askByVoice(it) }, onProblem = { vm.voiceProblem(it) })
    }

    // primeira vez: o Android pergunta se o Hélio pode usar o microfone; aceitou, já começa a ouvir
    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { ok -> if (ok) voice.start() else vm.voiceProblem(com.coffeelabs.monitor.voice.VoiceProblem(com.coffeelabs.monitor.voice.VoiceText.NO_PERMISSION)) }
    val onMic: () -> Unit = {
        vm.stopSpeaking() // tocou no microfone: ele para de falar e escuta você
        when {
            voice.listening -> voice.finish()
            androidx.core.content.ContextCompat.checkSelfPermission(appCtx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED -> voice.start()
            else -> runCatching { micPermission.launch(android.Manifest.permission.RECORD_AUDIO) }
        }
    }
    // saiu da tela (ou a tela mudou): desliga o microfone na hora
    val appVisible by vm.visible.collectAsState()
    LaunchedEffect(appVisible) { if (!appVisible) voice.cancel() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { voice.cancel() } }
    LaunchedEffect(Unit) { vm.voicePack.collect { vm.voicePackResult(voice.downloadPack()) } }
    // exportar dados de treino: você escolhe onde salvar (o Hélio não envia para lugar nenhum)
    val trainPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let { vm.exportTraining(it) } }
    LaunchedEffect(Unit) {
        vm.trainExport.collect {
            val day = java.time.LocalDate.now().toString().replace("-", "")
            runCatching { trainPicker.launch("helio-treino-$day.json") }
        }
    }
    // 1.42.0: enviar um arquivo para o Hélio conferir. Vai pelo seletor do Android: o Hélio só enxerga o arquivo que você escolher.
    val uploadPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.analyzeUpload(it) } }
    // 1.42.0: coluna de comandos do chat inicial, aberta e fechada pelo botão dourado
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    // 1.97.1 (minimalista): os comandos se escondem depois de uns segundos sem uso
    LaunchedEffect(menuOpen, MinimalLook.has(MinimalLogic.Part.AUTO_CLOSE)) {
        if (menuOpen && MinimalLook.has(MinimalLogic.Part.AUTO_CLOSE)) { kotlinx.coroutines.delay(6000); menuOpen = false }
    }
    // 1.52.0: a seção de comandos fica por cima de qualquer chat, logo acima da barra de escrever
    var barTop by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }
    var rootBox by androidx.compose.runtime.remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var themeAt by androidx.compose.runtime.remember { mutableStateOf(Offset.Unspecified) }
    // 1.46.0: você tocou no campo de escrever (o Enviar aparece e o azul sobe)
    var fieldFocused by androidx.compose.runtime.remember { mutableStateOf(false) }
    // 1.47.0: velocidade de abrir e fechar (Configurações → Teclado)
    val pace by vm.keyboardPace.collectAsState()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val barFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    // 2.1.0: o texto que uma linha põe no campo já vem com o cursor no fim
    var bar by androidx.compose.runtime.remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(draft)) }
    if (bar.text != draft) bar = androidx.compose.ui.text.input.TextFieldValue(draft, androidx.compose.ui.text.TextRange(draft.length))
    var showMemory by rememberSaveable { mutableStateOf(false) }
    val notifs by vm.notifs.collectAsState()
    val vault by vm.vault.collectAsState()
    val apis by vm.apis.collectAsState()
    val bgTab by vm.bg.collectAsState()
    val probe by vm.probe.collectAsState()
    val tabNames by vm.tabNames.collectAsState()
    // chat Storm aberto (revisor de código): o campo de texto aceita várias linhas
    val inStorm = roomsUi.rooms.any { it.current && it.id == com.coffeelabs.monitor.assistant.StormSkill.ROOM }
    // chat Campo aberto (detector magnético): a tela do detector fica no lugar da conversa; o campo de falar continua embaixo
    val inCampo = notifs == null && vault == null && apis == null && bgTab == null &&
        roomsUi.rooms.any { it.current && it.id == com.coffeelabs.monitor.assistant.CampoSkill.ROOM }
    // chat Wallet aberto (1.1.0): a tela da Wallet fica no lugar da conversa. A faixa de chat embaixo abre a conversa inteira;
    // um pedido da Wallet ("gráfico", "saldo") ou o "Voltar para a Wallet" voltam para a tela dela.
    val walletChat by com.coffeelabs.monitor.assistant.WalletBus.showChat.collectAsState()
    val inWalletRoom = notifs == null && vault == null && apis == null && bgTab == null &&
        roomsUi.rooms.any { it.current && it.id == com.coffeelabs.monitor.assistant.WalletSkill.ROOM }
    val inWallet = inWalletRoom && !walletChat
    LaunchedEffect(inWalletRoom) { if (!inWalletRoom) com.coffeelabs.monitor.assistant.WalletBus.showChat.value = false }
    // chat USBc (1.70.0): a tela da porta fica no lugar da conversa, com a faixa de chat embaixo (como a Wallet)
    val usbChat by com.coffeelabs.monitor.assistant.UsbBus.showChat.collectAsState()
    val inUsbRoom = notifs == null && vault == null && apis == null && bgTab == null &&
        roomsUi.rooms.any { it.current && it.id == com.coffeelabs.monitor.assistant.UsbSkill.ROOM }
    val inUsb = inUsbRoom && !usbChat
    LaunchedEffect(inUsbRoom) { if (!inUsbRoom) com.coffeelabs.monitor.assistant.UsbBus.showChat.value = false }
    // chat Fundos (1.88.0): a ordem do botão de visual fica no lugar da conversa, com a faixa de chat embaixo (como o BTC)
    val fundosChat by com.coffeelabs.monitor.assistant.FundosBus.showChat.collectAsState()
    val inFundosRoom = notifs == null && vault == null && apis == null && bgTab == null &&
        roomsUi.rooms.any { it.current && it.id == com.coffeelabs.monitor.assistant.FundosSkill.ROOM }
    val inFundos = inFundosRoom && !fundosChat
    LaunchedEffect(inFundosRoom) { if (!inFundosRoom) com.coffeelabs.monitor.assistant.FundosBus.showChat.value = false }
    // chat Alertas (1.106.0): a lista do que é suspeito fica no lugar da conversa, com a faixa de chat embaixo (como os Jogos)
    val alertasChat by com.coffeelabs.monitor.guard.AlertasBus.showChat.collectAsState()
    val inAlertasRoom = notifs == null && vault == null && apis == null && bgTab == null &&
        roomsUi.rooms.any { it.current && it.id == com.coffeelabs.monitor.assistant.AlertasSkill.ROOM }
    val inAlertas = inAlertasRoom && !alertasChat
    LaunchedEffect(inAlertasRoom) { if (!inAlertasRoom) com.coffeelabs.monitor.guard.AlertasBus.showChat.value = false }
    // 2.1.0: Casa, Segurança, Pesquisas, Storm, Storage, Manual e Firewall no layout padrão, com a faixa de chat embaixo
    val roomChat by RoomBus.showChat.collectAsState()
    val roomId = roomsUi.rooms.firstOrNull { it.current }?.id
    val inHomeRoom = notifs == null && vault == null && apis == null && bgTab == null &&
        RoomLogic.has(roomId, com.coffeelabs.monitor.ui.kit.Look2.on)
    val inRoom = inHomeRoom && !roomChat
    // o rascunho que uma linha pôs no campo não passa para outro chat
    var seeded by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    LaunchedEffect(roomId, inHomeRoom) {
        if (!RoomLogic.keepDraft(draft, seeded)) draft = ""
        seeded = null
    }
    // chat Earth (2.5.0): a Terra na tela inteira no lugar da conversa; o Hélio fala num balão em cima dela (EarthPanel)
    val earthChat by com.coffeelabs.monitor.assistant.EarthBus.showChat.collectAsState()
    val inEarthRoom = notifs == null && vault == null && apis == null && bgTab == null &&
        roomId == com.coffeelabs.monitor.assistant.EarthSkill.ROOM
    val inEarth = inEarthRoom && !earthChat
    LaunchedEffect(inEarthRoom) { if (!inEarthRoom) com.coffeelabs.monitor.assistant.EarthBus.showChat.value = false }
    /** Um painel de lista (ou a Terra) no lugar da conversa. */
    val inList = inAlertas || inRoom || inEarth
    val list = rememberLazyListState()
    // 1.14.1: chat Firewall com a conversa recolhida (como na Wallet): a tela fica com o Hélio e os apps barrados
    // flutuando; a faixa de chat embaixo abre a conversa inteira e o "Voltar para o Firewall" recolhe de novo.
    val inFwRoom = sceneKindOf(roomsUi, notifs ?: vault ?: apis ?: bgTab) == com.coffeelabs.monitor.ui.kit.SceneKind.FIRE
    var fwChat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(inFwRoom) { if (!inFwRoom) fwChat = false }
    // 2.1.0: no Visual 2.0 o Firewall abre no layout padrão, com cada app numa linha; o palco com as plaquinhas fica no visual antigo
    val fwStage = inFwRoom && !fwChat && !com.coffeelabs.monitor.ui.kit.Look2.on
    // 1.35.0: o chat inicial (Geral) é uma conversa de mensagens: Hélio pequeno no topo, balões e rolagem, fundo 2.5D
    // 1.44.0: os chats individuais (os que você criou) usam o mesmo layout de conversa do chat inicial
    val talk = (TalkLayout.talkRoom(roomId, roomsUi.general) || (inHomeRoom && !inRoom)) &&
        notifs == null && vault == null && apis == null && bgTab == null
    // 2.8.0: Hélio embaixo, perto da barra de escrever, com as falas saindo dele (tela grande; com o celular fechado, só se ligado nas Configurações)
    val low = TalkLayout.low(talk, LocalSide.current, ColorLook.lowClosed)
    // 1.44.0: ao abrir o Hélio, o Hélio sopra o seu costume desta parte do dia (no máximo uma vez por parte do dia)
    LaunchedEffect(Unit) { vm.guiaHint() }
    // você está no fim da conversa? (subiu para ler o começo = false: fala nova não puxa a tela, vira contagem no botão)
    var pinned by androidx.compose.runtime.remember { mutableStateOf(true) }
    var unseen by androidx.compose.runtime.remember { mutableStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // 1.36.0: só o seu dedo tira a conversa do fim. Uma rolagem do próprio Hélio interrompida no meio (chegou outra fala)
    // não conta: antes ela fazia o botão "Ir para o fim" aparecer sozinho, por cima da última resposta.
    val dragged = androidx.compose.runtime.remember { booleanArrayOf(false) }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is androidx.compose.foundation.interaction.DragInteraction.Start) dragged[0] = true }
    }
    LaunchedEffect(list) {
        androidx.compose.runtime.snapshotFlow { list.isScrollInProgress }.collect { moving ->
            if (!moving) {
                if (!list.canScrollForward) { pinned = true; unseen = 0 } else if (dragged[0]) pinned = false
                dragged[0] = false
            }
        }
    }
    // avisos do Hélio (Wi-Fi conferido, aparelho novo…): no chat inicial ele voa para o canto e abre as notificações; fora dele, vão para a conversa
    val notices by vm.notices.collectAsState()
    // 1.43.0: tamanho do Hélio no topo do chat inicial agora (ele é desenhado numa camada por cima, para poder voar até o canto)
    val talkScale = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(TalkLayout.HELIO_BIG) }
    // notificações abertas no meio da conversa: até onde elas cobrem a tela e onde a conversa começa (px, na raiz).
    // A conversa desce para baixo do cartão, para as primeiras falas não ficarem escondidas atrás dele.
    var coverBottom by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var listTop by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val coverWanted = if (talk && coverBottom > 0f) with(LocalDensity.current) { (coverBottom - listTop).coerceAtLeast(0f).toDp() + 8.dp } else 0.dp
    val coverPad by androidx.compose.animation.core.animateDpAsState(coverWanted, tween(400, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "conversaDesce")
    // 1.56.0: fora do chat inicial, o aviso novo também é dito na conversa; no cartão ele fica até você apagar
    val unseenNotices = notices.items.count { !it.seen }
    LaunchedEffect(talk, unseenNotices, notices.items.maxOfOrNull { it.time }) { if (!talk && unseenNotices > 0) vm.noticesToChat() }

    // onde a esfera está na tela (para as ondas e o radar do fundo saírem dela)
    var orbAt by androidx.compose.runtime.remember { mutableStateOf(Offset.Unspecified) }
    // para onde a esfera desliza quando o teclado abre na tela inicial (o lugar dela ao lado do balão)
    var sideAt by androidx.compose.runtime.remember { mutableStateOf(Offset.Unspecified) }
    var sceneAt by androidx.compose.runtime.remember { mutableStateOf(Offset.Zero) }
    var shown by androidx.compose.runtime.remember { mutableStateOf(0) }
    // 0 = esfera no lugar normal; 1 = ao lado do balão (teclado aberto na tela inicial). Desliza devagar, sem pular.
    val sideWanted = !talk && !inCampo && !inWallet && !inUsb && !inFundos && !inList && !fwStage && messages.size <= 1 && !thinking && notifs == null && vault == null && apis == null && bgTab == null && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val sideMix = androidx.compose.animation.core.animateFloatAsState(
        if (sideWanted) 1f else 0f, tween(850, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "helioLado",
    )
    // quanto a esfera está deslocada agora, a caminho do canto (lido só na hora de desenhar)
    val slide: () -> Offset = { if (orbAt.isSpecified && sideAt.isSpecified) (sideAt - orbAt) * sideMix.value else Offset.Zero }

    LaunchedEffect(messages.size, thinking) {
        val last = (messages.size - 1 + (if (thinking) 1 else 0)).coerceAtLeast(0)
        val added = messages.size - shown
        // na conversa (1.35.0): se você subiu para ler, a resposta do Hélio não puxa a tela; a sua fala sempre desce
        val follow = !talk || added < 0 || TalkScroll.follow(pinned, messages.lastOrNull()?.fromUser == true)
        unseen = TalkScroll.unseen(unseen, added, follow)
        shown = messages.size
        if (follow) {
            pinned = true
            // chat reaberto com muitas falas: vai direto para o fim, sem "rolar" a conversa inteira
            if (kotlin.math.abs(added) > 3) list.scrollToItem(last) else list.animateScrollToItem(last)
        }
    }

    // as notificações abriram por cima do topo: quem estava no fim da conversa continua no fim
    LaunchedEffect(coverWanted > 0.dp, TalkLow.lift > 0f) {
        if ((coverWanted > 0.dp || TalkLow.lift > 0f) && pinned && messages.isNotEmpty()) {
            kotlinx.coroutines.delay(450)
            list.animateScrollToItem((messages.size - 1 + (if (thinking) 1 else 0)).coerceAtLeast(0))
        }
    }

    fun send(text: String) {
        if (text.isBlank()) return
        // num chat do layout padrão, a resposta abre na conversa
        if (inRoom) RoomBus.showChat.value = true
        vm.ask(text)
        draft = ""
    }

    // 1.104.0: o Editar acontece dentro da própria lista de chats (ChatsDrawer); a janela antiga saiu
    // configurações (1.37.0): como o Hélio te chama e a conta ativa do Drive
    val settings by vm.settings.collectAsState()
    settings?.let { st ->
        SettingsDialog(
            st,
            onClose = { vm.closeSettings() },
            onSaveName = { vm.settingsName(it) },
            onCheckDrive = { vm.settingsCheckDrive() },
            // conectar pede a sua digital e a tela do Google, como pelo chat
            onConnectDrive = { vm.closeSettings(); onAction(ChatAction("Conectar Drive", ChatAction.Kind.DRIVE_CONNECT)) },
            pace = pace,
            onPace = { open, close -> vm.settingsKeyboard(open, close) },
            // 2.10.0: Fundos mora nas Configurações (a ordem, a sua foto e a velocidade da troca)
            onTheme = { vm.toggleTheme() },
            onPhotoLook = { vm.showLook(com.coffeelabs.monitor.ui.theme.ThemeLook.PHOTO) },
        )
    }
    if (showMemory) RoomMemoryDialog(
        roomsUi,
        onClose = { showMemory = false },
        onForget = { vm.forgetFact(it) },
        onForgetAll = { showMemory = false; vm.ask("esquecer tudo deste chat") },
        onOpenPast = { showMemory = false; vm.openPast(it) },
        onDropPast = { vm.dropPast(it) },
    )

    // radar Bluetooth: só aparece no chat Segurança. Com algo encontrado, os átomos param e viram os pontos fixos.
    // 1.0.0: com uma aba de visualização aberta o fundo volta a ser o do Geral (o cenário do chat fica só na conversa)
    val sceneKind = sceneKindOf(roomsUi, notifs ?: vault ?: apis ?: bgTab)
    val radarFound by vm.radar.collectAsState()
    val radarBlips = if (sceneKind == com.coffeelabs.monitor.ui.kit.SceneKind.RADAR) radarFound else emptyList()
    // algum ponto com direção medida (giro ou caça no chat Campo): a bússola liga e o radar gira com o celular
    val needCompass = radarBlips.any { it.bearing != null } && appVisible
    val compassCtx = androidx.compose.ui.platform.LocalContext.current
    val compass = androidx.compose.runtime.remember { com.coffeelabs.monitor.guard.HeadingSensor(compassCtx) }
    androidx.compose.runtime.DisposableEffect(needCompass) {
        if (needCompass) compass.start()
        onDispose { compass.stop(); com.coffeelabs.monitor.ui.kit.HeadingLive.azimuth = null }
    }
    LaunchedEffect(needCompass) {
        while (needCompass) {
            if (compass.ready) com.coffeelabs.monitor.ui.kit.HeadingLive.azimuth = compass.heading
            kotlinx.coroutines.delay(40)
        }
    }

    // gavetas em tela cheia: o "voltar" do Android tranca e fecha a aba (em vez de sair do Hélio)
    androidx.activity.compose.BackHandler(enabled = vault != null) { vm.closeVault() }
    androidx.activity.compose.BackHandler(enabled = bgTab != null) { vm.closeBg() }
    // 1.0.0: "voltar" dentro de um chat fecha o chat (a conversa vai para as lembranças) e a tela volta para o Geral
    androidx.activity.compose.BackHandler(
        enabled = !roomsUi.general && notifs == null && vault == null && apis == null && bgTab == null && !thinking,
    ) { vm.leaveRoom() }
    // chat Firewall: as plaquinhas dos apps barrados atrás do Hélio (lista atualizada enquanto o chat está aberto)
    val inFirewall = sceneKindOf(roomsUi, notifs ?: vault ?: apis ?: bgTab) == com.coffeelabs.monitor.ui.kit.SceneKind.FIRE
    val fwApps by vm.fwApps.collectAsState()
    var fwPicked by androidx.compose.runtime.remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(inFirewall) {
        if (!inFirewall) fwPicked = null
        while (inFirewall) { vm.refreshFwApps(); kotlinx.coroutines.delay(5_000) }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { rootBox = it.boundsInRoot() }) {
        // 2.0.0: painel aberto = folha sólida com a cena do chat atrás do título; o céu fica na casa do Hélio
        val solid = Look2Panel.id(
            nf = notifs != null, vt = vault != null, ap = apis != null, bg = bgTab != null,
            wallet = inWallet, usb = inUsb, fundos = inFundos, alertas = inAlertas,
            campo = inCampo, room = if (inRoom) roomId else null,
        )
        androidx.compose.runtime.SideEffect {
            // na Terra o dedo gira o globo: puxar para baixo não fecha o painel
            ChatsDrawer.panel = solid != null && !inEarth
            com.coffeelabs.monitor.ui.kit.OrbTrack.home = if (talk) orbAt else Offset.Unspecified
            com.coffeelabs.monitor.ui.kit.SkyReveal.origin = if (themeAt.isSpecified) themeAt - rootBox.topLeft else Offset.Unspecified
        }
        if (inEarth) EarthBackdrop(appVisible)
        else if (solid != null && com.coffeelabs.monitor.ui.kit.Look2.on) com.coffeelabs.monitor.ui.kit.PanelBackdrop(solid)
        // o fundo se veste conforme o chat: Casa = ondas de Wi-Fi, Segurança = radar, Storm = tempestade com relâmpagos
        else HelioScene(
            Modifier.onGloballyPositioned { sceneAt = it.positionInRoot() },
            kind = sceneKind,
            origin = { if (orbAt.isSpecified) orbAt + slide() - sceneAt else Offset.Unspecified },
            blips = radarBlips,
            parallax = talk,
            // dia: chão cinza-escuro só nas telas de conversa (as abas têm textos soltos em cima do chão)
            dayFloor = notifs == null && vault == null && apis == null && bgTab == null &&
                !inCampo && !inWallet && !inUsb && !inFundos && !inList,
        )
        if (inFirewall && fwStage && fwApps.isNotEmpty()) FirewallTags(
            apps = fwApps,
            center = { if (orbAt.isSpecified) orbAt + slide() - sceneAt else Offset.Unspecified },
            picked = fwPicked?.first,
            onPick = { fwPicked = it },
        )
        // 1.47.0: a barra de escrever desce no tempo escolhido nas Configurações. Subindo, ela cola no teclado (o campo
        // nunca fica escondido atrás dele); descendo, vem macia, em vez de cair junto com o teclado.
        val dens = LocalDensity.current
        val imeNow = WindowInsets.ime.getBottom(dens).toFloat()
        val imeGoal = WindowInsets.imeAnimationTarget.getBottom(dens).toFloat()
        val glide = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
        var closing by androidx.compose.runtime.remember { mutableStateOf(false) }
        LaunchedEffect(imeGoal) {
            if (imeGoal >= glide.value) { closing = false; glide.snapTo(imeGoal) }
            else {
                closing = true
                glide.animateTo(imeGoal, tween(pace.closeMs, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                closing = false
            }
        }
        val barPx = KeyboardPace.barLift(imeNow, glide.value, closing)
        val barPad = with(dens) { barPx.toDp() }
        Column(
            Modifier
                .fillMaxSize()
                .helioTopPadding()
                .padding(bottom = barPad)
                // o que já foi empurrado para cima não conta de novo na barra de navegação lá dentro
                .consumeWindowInsets(PaddingValues(bottom = barPad)),
        ) {
            // O Hélio é o centro da tela: enorme e no meio quando está só ele; grande no topo durante a conversa;
            // encolhe só enquanto o teclado está aberto, para sobrar espaço para as falas.
            val idle = (messages.size <= 1 && !thinking) || fwStage
            val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            // 1.46.0: tocou no campo: o Enviar aparece no lugar do azul. 1.47.0: o azul some, fundido nele (e volta ao sair),
            // no tempo que você escolheu nas Configurações (abrir e fechar).
            // 1.52.0: em todos os chats o azul abre a seção de comandos (no Storm também: ao tocar no campo ele vira o Enviar)
            val menuBtn = TalkLayout.menuButton(talk, inStorm)
            val raised = TalkLayout.raiseSend(menuBtn, fieldFocused)
            val fuse by androidx.compose.animation.core.animateFloatAsState(
                if (raised) 1f else 0f,
                tween(if (raised) pace.openMs else pace.closeMs, easing = androidx.compose.animation.core.LinearEasing),
                label = "azulFundeNoEnviar",
            )
            // começou a escrever: os comandos saem da frente. Fechou o teclado pelo "voltar": o campo solta e o Enviar volta a ser o azul.
            LaunchedEffect(typing) {
                if (typing) menuOpen = false
                else if (fieldFocused && menuBtn) focus.clearFocus()
            }
            val stageScale by androidx.compose.animation.core.animateFloatAsState(
                when { typing -> 0.5f; idle -> 1.35f; else -> 0.85f }, tween(if (typing) pace.openMs else if (idle) maxOf(850, pace.closeMs) else pace.closeMs, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "helioScale",
            )
            val stageH by androidx.compose.animation.core.animateDpAsState(
                when { typing -> 100.dp; idle -> 270.dp; else -> 170.dp }, tween(if (typing) pace.openMs else if (idle) maxOf(850, pace.closeMs) else pace.closeMs, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "helioH",
            )
            val dark by vm.dark.collectAsState()
            val nf = notifs
            val vt = vault
            val ap = apis
            val bgu = bgTab
            // 2.1.0: a lista de qualquer painel puxa o cabeçalho padrão
            val slot = with(com.coffeelabs.monitor.ui.kit.PanelScroll) { Modifier.weight(1f).fold() }
            if (nf != null) NotifPanel(
                nf, dark, slot,
                title = tabNames["notifs"] ?: "Notificações",
                onChats = { ChatsDrawer.open = true },
                onPanic = { vm.ask("modo trava") },
                onTheme = { vm.toggleTheme() },
                onRefresh = { vm.refreshNotifs() },
                onDelete = { vm.deleteNotif(it) },
                onClear = { vm.clearNotifs() },
                onUnlock = { onAction(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)) },
                onChat = { vm.closeNotifs() },
                onTalk = { vm.talkAlert(it) },
                onAlert = { vm.focusAlert(it) },
            ) else if (ap != null) ApisPanel(
                ap, dark, slot,
                title = tabNames["apis"] ?: "Conectores",
                onChats = { ChatsDrawer.open = true },
                onPanic = { vm.ask("modo trava") },
                onTheme = { vm.toggleTheme() },
                onRefresh = { vm.refreshApis() },
                onSet = { id, on -> vm.setApi(id, on) },
                onOnline = { vm.setApisOnline(it) },
                onChat = { vm.closeApis() },
                probe = probe,
                onProbeOpen = { vm.probeOpen() },
                onProbeFind = { vm.probeFind(it) },
                onProbeCall = { vm.probeCall(it) },
                onProbeClose = { vm.probeClose() },
                onAppApiCall = { vm.appApiCall(it) },
                onAppApiRemove = { vm.appApiRemove(it) },
                onUnlock = { vm.apisUnlock() },
                onTouch = { vm.apisTouched() },
                onCleanup = { vm.apisCleanup(it) },
            ) else if (bgu != null) BgPanel(
                bgu, dark, slot,
                title = tabNames["bg"] ?: "Segundo plano",
                onChats = { ChatsDrawer.open = true },
                onPanic = { vm.ask("modo trava") },
                onTheme = { vm.toggleTheme() },
                onRefresh = { vm.refreshBg() },
                onSystem = { vm.bgSystem(it) },
                onScanPorts = { vm.bgScanPorts() },
                onCommand = { vm.bgCommand(it) },
                onUsageAccess = { onAction(ChatAction("Dar acesso ao uso", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.USAGE_ACCESS)) },
                onChat = { vm.closeBg() },
            ) else if (vt != null) VaultPanel(
                vt, dark, slot,
                title = tabNames["vault"] ?: "Gavetas",
                onChats = { ChatsDrawer.open = true },
                onTheme = { vm.toggleTheme() },
                onClose = { vm.closeVault() },
                onUnlocked = { vm.vaultUnlocked() },
                onMemUnlock = { vm.closeVault(); onAction(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)) },
                onDrawer = { vm.vaultDrawer(it) },
                onPicking = { vm.vaultPicking(it) },
                onImport = { uris, drawer -> vm.vaultImport(uris, drawer) },
                onNewDrawer = { vm.vaultNewDrawer(it) },
                onRename = { id, name -> vm.vaultRename(id, name) },
                onRemoveDrawer = { vm.vaultRemoveDrawer(it) },
                onMove = { item, to -> vm.vaultMove(item, to) },
                onDelete = { vm.vaultDelete(it) },
                onExport = { item, uri -> vm.vaultExport(item, uri) },
                onWhats = { vm.vaultWhatsApp(it) },
                onWhatsLaunch = { vm.whatsLaunch() },
                thumb = { vm.vaultThumb(it) },
                photo = { vm.vaultPhoto(it) },
                video = { vm.vaultVideo(it) },
                onTouch = vm::vaultTouched,
                onBackupOn = { vm.vaultBackupOn(it) },
                onBackupNow = { vm.vaultBackupNow() },
                onRestore = { vm.vaultRestore(it) },
                onBackupWipe = { vm.vaultBackupWipe() },
                onSaveSecret = { name, secret -> vm.vaultSaveSecret(name, secret) },
                secret = { vm.vaultSecret(it) },
                onPullOpen = { vm.vaultPullOpen() },
                onPullClose = { vm.vaultPullClose() },
                onPull = { vm.vaultPull(it) },
                onPullStop = { vm.vaultPullStop() },
                photoFull = { vm.vaultPhotoFull(it) },
                onShareOut = { item, story -> vm.vaultShareOut(item, story) },
            ) else if (inCampo) CampoPanel(
                // 1.0.0: o Campo não tem chat embaixo; a tela do detector vai até o fim (acima da barra do Android)
                dark, appVisible, slot.navigationBarsPadding(),
                title = roomsUi.name,
                lastHelio = messages.lastOrNull { !it.fromUser },
                onChats = { ChatsDrawer.open = true },
                onPanic = { vm.ask("modo trava") },
                onTheme = { vm.toggleTheme() },
            ) else if (inFundos) FundosPanel(
                slot,
                title = roomsUi.name,
                current = com.coffeelabs.monitor.ui.theme.ThemeNow.look(dark),
                onTheme = { vm.toggleTheme() },
                onPhotoLook = { vm.showLook(com.coffeelabs.monitor.ui.theme.ThemeLook.PHOTO) },
            ) else if (inRoom) RoomPanel(
                vm, roomId.orEmpty(), roomsUi, appVisible, slot,
                onDraft = { draft = it; seeded = it; runCatching { barFocus.requestFocus() } },
                onMemory = if (roomsUi.past.isNotEmpty() || roomsUi.facts.isNotEmpty()) ({ showMemory = true }) else null,
                onAction = onAction,
            ) else if (inEarth) EarthPanel(
                appVisible, slot,
                title = roomsUi.name,
                last = messages.lastOrNull { !it.fromUser },
                onAsk = { send(it) },
            ) else if (inAlertas) AlertasPanel(
                appVisible, slot,
                title = roomsUi.name,
            ) else if (inUsb) UsbPanel(
                dark, appVisible, slot,
                title = roomsUi.name,
                onLock = { on -> vm.requestTouch(if (on) "USB_LOCK" else "USB_UNLOCK") },
            ) else if (inWallet) WalletPanel(
                dark, appVisible, slot,
                title = roomsUi.name,
                onChats = { ChatsDrawer.open = true },
                onPanic = { vm.ask("modo trava") },
                onTheme = { vm.toggleTheme() },
                onApis = { vm.openApis() },
                onConnectDrive = { onAction(com.coffeelabs.monitor.assistant.ChatAction("Conectar Drive", com.coffeelabs.monitor.assistant.ChatAction.Kind.DRIVE_CONNECT)) },
            ) else if (low) LowTop(onClose) else if (talk) TalkHeader(
                onBack = onClose,
                onOrb = { orbAt = it },
                // 1.42.0: Hélio grande no alto; encolhe só com o teclado aberto, para sobrar espaço para as falas
                roomy = !typing,
                onScale = { talkScale.floatValue = it },
                // num chat individual, o nome dele aparece embaixo do Hélio
                title = if (roomsUi.general) "Hélio" else roomsUi.name,
                paleSky = com.coffeelabs.monitor.ui.kit.Look2.on && paleScene(sceneKind),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val watching = !Helio.alarm && Helio.mood.mood == com.coffeelabs.monitor.assistant.Persona.Mood.WATCH
                    Bullet(if (thinking) Helio.glow else if (Helio.alarm) p.bad else if (watching) Helio.glow else p.good, 6.dp)
                    if (!(MinimalLook.has(MinimalLogic.Part.QUIET_STATUS) && !thinking && !Helio.alarm)) Spacer(Modifier.width(5.dp))
                    if (!(MinimalLook.has(MinimalLogic.Part.QUIET_STATUS) && !thinking && !Helio.alarm)) Text(
                        if (thinking) "pensando…" else if (Helio.alarm) "atenção: aparelho em risco" else com.coffeelabs.monitor.assistant.Persona.label(Helio.mood),
                        style = T.small, color = if (Helio.alarm && !thinking) p.bad else if (com.coffeelabs.monitor.ui.kit.Look2.on && paleScene(sceneKind)) p.muted else skyMuted(p), maxLines = 1,
                    )
                }
                // download de modelo (cérebro / conversa livre): barra com a % até terminar
                download?.let { d ->
                    Spacer(Modifier.height(4.dp))
                    Text("${d.label} · ${d.percent}%", style = T.small, color = skyInk(p))
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.width(160.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.muted.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(d.percent / 100f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Helio.glow))
                    }
                }
            } else Box(
                (if (idle) Modifier.weight(1f) else Modifier).fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                // canto esquerdo: só o voltar (quando existe). A lista de chats abre pelo chip "Chat <nome> ▾" acima do Hélio.
                if (onClose != null) Box(Modifier.align(Alignment.TopStart)) { IconBubble(Ic.back, "Voltar", onClick = onClose) }
                // em qual chat você está e, fora do Geral, o que ele lembra
                // 1.0.0: as lembranças também guardam as últimas conversas do chat
                val memoryLabel = when {
                    roomsUi.facts.isEmpty() && roomsUi.past.isEmpty() -> "Sem lembranças"
                    roomsUi.facts.isEmpty() -> "Lembranças"
                    roomsUi.facts.size == 1 -> "Lembro de 1 coisa"
                    else -> "Lembro de ${roomsUi.facts.size} coisas"
                }
                val hasMemory = !roomsUi.general && !roomsUi.locked
                val roomChips: @Composable (Boolean) -> Unit = { stacked ->
                    if (stacked) {
                        // na tela inicial ficam um embaixo do outro, para não encostar nos botões dos cantos
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HelioChip("Chat ${roomsUi.name} ▾") { ChatsDrawer.open = true }
                            if (hasMemory) HelioChip(memoryLabel) { showMemory = true }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            HelioChip("Chat ${roomsUi.name} ▾") { ChatsDrawer.open = true }
                            if (hasMemory) HelioChip(memoryLabel) { showMemory = true }
                        }
                    }
                }
                // 2.0.0: no céu azul do dia o texto é claro; nos chats com cena própria (chão claro de dia), escuro
                val onSky = com.coffeelabs.monitor.ui.kit.Look2.on && !paleScene(sceneKind)
                val status: @Composable () -> Unit = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val watching = !Helio.alarm && Helio.mood.mood == com.coffeelabs.monitor.assistant.Persona.Mood.WATCH
                        Bullet(if (thinking) Helio.glow else if (Helio.alarm) p.bad else if (watching) Helio.glow else p.good, 7.dp)
                        if (!(MinimalLook.has(MinimalLogic.Part.QUIET_STATUS) && !thinking && !Helio.alarm)) Spacer(Modifier.width(6.dp))
                        if (!(MinimalLook.has(MinimalLogic.Part.QUIET_STATUS) && !thinking && !Helio.alarm)) Text(
                            if (thinking) "pensando…" else if (Helio.alarm) "atenção: aparelho em risco" else com.coffeelabs.monitor.assistant.Persona.label(Helio.mood),
                            style = T.small, color = if (Helio.alarm && !thinking) p.bad else if (onSky || !com.coffeelabs.monitor.ui.kit.Look2.on) skyMuted(p) else p.muted,
                        )
                    }
                    // download de modelo (cérebro / conversa livre): barra com a % até terminar
                    download?.let { d ->
                        Spacer(Modifier.height(6.dp))
                        Text("${d.label} · ${d.percent}%", style = T.small, color = skyInk(p))
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.width(200.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(p.muted.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxWidth(d.percent / 100f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Helio.glow))
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(d.detail, style = T.small, color = skyMuted(p))
                    }
                    }
                }
                val stage: @Composable () -> Unit = {
                    // a caixa de fora marca o lugar normal da esfera; a de dentro é a que desliza para o lado
                    Box(Modifier.onGloballyPositioned { orbAt = it.boundsInRoot().center }) {
                        Box(
                            Modifier
                                .graphicsLayer { val s = slide(); translationX = s.x; translationY = s.y }
                                .height(stageH)
                                .wrapContentHeight(unbounded = true),
                            contentAlignment = Alignment.Center,
                        ) {
                            HelioStage(thinking = false, modifier = Modifier.graphicsLayer { scaleX = stageScale; scaleY = stageScale }, atoms = radarBlips.isEmpty())
                        }
                    }
                }
                if (idle) {
                    // nome e estado no topo; a fala dele num balão em cima da esfera; a esfera no centro
                    // o nome fica embaixo da fila de botões do canto
                    Column(Modifier.align(Alignment.TopCenter).padding(top = 54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Hélio", style = T.title, color = if (onSky) skyInk(p) else p.text)
                        Spacer(Modifier.height(2.dp))
                        status()
                        Spacer(Modifier.height(10.dp))
                        roomChips(true)
                    }
                    Column(Modifier.align(Alignment.Center).padding(horizontal = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        // o balão fica colado na esfera (a pontinha quase encosta nela)
                        // com o teclado aberto este balão some aos poucos e dá lugar ao balão ao lado da esfera
                        // no Firewall recolhido a fala do Hélio fica só na faixa de chat embaixo (tela limpa para os apps)
                        if (sideMix.value < 0.99f && !fwStage) messages.lastOrNull()?.let { m ->
                            SpeechBalloon(m.text, p.darkness, p.text, Modifier.offset(y = 40.dp).zIndex(1f).graphicsLayer { alpha = 1f - sideMix.value })
                        }
                        stage()
                        Spacer(Modifier.height(60.dp)) // sobe um pouco o conjunto, para o balão não encostar no topo
                    }
                    // teclado aberto: sobra pouco espaço, então a esfera desliza para o canto e fala num balão ao lado dela
                    Row(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(end = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // lugar reservado para a esfera (ela chega aqui deslizando)
                        Box(Modifier.size(width = 112.dp, height = 104.dp).onGloballyPositioned { sideAt = it.boundsInRoot().center })
                        if (sideMix.value > 0.01f) messages.lastOrNull()?.let { m ->
                            SpeechBalloon(m.text, p.darkness, p.text, Modifier.weight(1f, fill = false).graphicsLayer { alpha = sideMix.value }, side = true)
                        }
                    }
                } else {
                    Column(Modifier.align(Alignment.TopCenter).padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        stage()
                        status()
                        if (!typing) { Spacer(Modifier.height(8.dp)); roomChips(false) }
                    }
                }
                // 1.52.0: sem botões no alto: chats, configurações, tema e trava ficam na seção do botão dourado, como em todo chat
            }

            // 2.6.0: na tela grande, o vazio do chat inicial vira o quadro "Agora"; na conversa, ele é uma faixa fina
            // 2.8.0: os cartões ficam em fila na direita da conversa, e os pedidos prontos numa linha acima da barra de escrever
            val now = low && roomsUi.general && LocalSide.current
            val board = now && messages.size <= 1 && !thinking
            val slim = TalkLayout.slimCards(typing, !SideLook.rail, messages.size > 1)
            // 2.8.0: a cor de cada balão do Hélio (no Multicor, cada fala dele pega a próxima cor)
            val tints = androidx.compose.runtime.remember(messages) { ColorLogic.order(messages.map { it.id to it.fromUser }) }
            // 1.3.0: a fala que acabou de chegar é escrita letra por letra (histórico e troca de chat aparecem inteiros).
            // Com o "Modo calmo" ligado, ou com as animações do sistema desligadas, a fala aparece de uma vez.
            val typeTrack = androidx.compose.runtime.remember { TypeTrack() }
            var typedId by androidx.compose.runtime.remember { mutableStateOf<Long?>(null) }
            val freshId = androidx.compose.runtime.remember(roomId, messages) { typeTrack.see(roomId, messages.map { it.id to it.fromUser }) }
            val typeOn = !MinimalLook.has(MinimalLogic.Part.CALM) && android.animation.ValueAnimator.areAnimatorsEnabled()
            // com uma aba aberta (Notificações, Arquivos) a conversa sai da frente: a aba fica com a tela toda
            // 1.35.0: no chat inicial a conversa está sempre na tela (mesmo só com a saudação) e rola sozinha
            if (nf == null && vt == null && ap == null && bgu == null && !inCampo && !inWallet && !inUsb && !inFundos && !inList && (!idle || talk)) Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { listTop = it.positionInRoot().y }) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = if (talk) 14.dp else 16.dp, end = if (now) TalkLayout.lowEnd(true, slim, !SideLook.rail).dp else if (talk) 14.dp else 16.dp, top = (if (talk) 14.dp else 8.dp) + coverPad, bottom = if (low) 8.dp else if (talk) 16.dp else 12.dp),
                // Hélio embaixo: a conversa cresce de baixo para cima, com a fala mais nova colada nele
                verticalArrangement = if (low) Arrangement.spacedBy(10.dp, Alignment.Bottom) else Arrangement.spacedBy(if (talk) 10.dp else 12.dp),
            ) {
                items(messages, key = { it.id }) { m ->
                    Bubble(m, Modifier.rise(0).animateItem(), onAction, talk, ColorLook.tint(tints[m.id]), low = low, type = typeOn && m.id == freshId && m.id != typedId, onTyped = { typedId = m.id })
                    if (talk && !m.fromUser) BalloonPop(m.id) { vm.openSettings() }
                    // embaixo da última resposta: 👍 (acertou: vira exemplo para o treino) e "não era isso" (o Hélio pergunta o que você queria)
                    // 1.41.0: em pílulas com fundo, para ler em cima de qualquer cenário (chão escuro do dia, nuvens do espaço)
                    if (m.id == liked) Text("👍 anotado", style = T.small, color = p.muted, modifier = Modifier.padding(start = 6.dp, top = 4.dp).floating(p).padding(horizontal = 12.dp, vertical = 8.dp))
                    else if (m.id == correctable && !thinking) Row(Modifier.padding(start = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!lastMissed) Text(
                            "👍",
                            style = T.body,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .floating(p)
                                .pressable(label = "Acertou") { vm.thumbsUp() }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                        Text(
                            "não era isso",
                            style = T.small,
                            color = p.muted,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .floating(p)
                                .pressable(label = "Não era isso") { vm.notThis() }
                                .padding(horizontal = 10.dp, vertical = 12.dp),
                        )
                    }
                }
                if (thinking) {
                    item(key = "typing") { Typing(Modifier.animateItem(), talk, low) }
                }
            }
            if (now) NowColumn(vm, slim, TalkLayout.cardsWidth(slim, !SideLook.rail).dp, Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = TalkLayout.CARDS_EDGE.dp))
            // subiu para ler o começo: botão que volta para o fim (e conta as falas novas que ficaram embaixo)
            if (talk && !pinned && !board) Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)
                    .heightIn(min = 44.dp)
                    .depthKey(Corner.Pill, strong = true)
                    .clickable(onClickLabel = "Voltar para o fim da conversa") {
                        scope.launch { list.animateScrollToItem((messages.size - 1 + (if (thinking) 1 else 0)).coerceAtLeast(0)) }
                    }
                    .padding(start = 12.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ic.down, contentDescription = null, tint = com.coffeelabs.monitor.ui.kit.Depth.strongText, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(TalkScroll.label(unseen), style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = com.coffeelabs.monitor.ui.kit.Depth.strongText)
            }
            }
            if (low) LowHelioRow(if (roomsUi.general) "Hélio" else roomsUi.name, thinking, download?.let { "${it.label} · ${it.percent}%" }, typing, onOrb = { orbAt = it }, onScale = { talkScale.floatValue = it }, side = now, asks = if (board && !typing) ({ q: String -> vm.ask(q) }) else null)

            // 1.0.0: aba com visualização (Notificações, Gavetas, APIs, Segundo plano) ganha uma faixa de chat fixa embaixo:
            // o Hélio pequeno com a última fala dele e a seta que volta para a conversa inteira. O Campo não tem chat.
            val panelOpen = nf != null || vt != null || ap != null || bgu != null || inWallet || inUsb || inFundos || inList || fwStage
            if (!inCampo || panelOpen) Column(
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { barTop = it.boundsInRoot().top }
                    .then(if (panelOpen && !inEarth) Modifier.sheetBand() else Modifier)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp, top = if (panelOpen) 8.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (panelOpen && !inEarth) ChatStripHead(
                    last = RoomLogic.strip(
                        tabOver = notifs != null || vault != null || apis != null || bgTab != null,
                        locked = roomsUi.locked,
                        room = roomsUi.name, last = messages.lastOrNull { !it.fromUser }?.text.orEmpty(),
                    ),
                    onOpen = {
                        when {
                            inWallet -> com.coffeelabs.monitor.assistant.WalletBus.showChat.value = true
                            inUsb -> com.coffeelabs.monitor.assistant.UsbBus.showChat.value = true
                            inFundos -> com.coffeelabs.monitor.assistant.FundosBus.showChat.value = true
                            inAlertas -> com.coffeelabs.monitor.guard.AlertasBus.showChat.value = true
                            inRoom -> if (!roomsUi.locked) RoomBus.showChat.value = true
                            fwStage -> fwChat = true
                            nf != null -> vm.closeNotifs()
                            ap != null -> vm.closeApis()
                            bgu != null -> vm.closeBg()
                            vt != null -> vm.closeVault()
                        }
                    },
                )
                // Firewall com a conversa aberta: volta para a tela com os apps barrados
                if (inFwRoom && fwChat) BackLink("Voltar para o Firewall") { fwChat = false }
                if (inFundosRoom && fundosChat) BackLink("Voltar para os Fundos") { com.coffeelabs.monitor.assistant.FundosBus.showChat.value = false }
                if (inEarthRoom && earthChat) BackLink("Voltar para a Terra") { com.coffeelabs.monitor.assistant.EarthBus.showChat.value = false }
                if (inHomeRoom && roomChat) BackLink("Voltar para ${roomsUi.name}") { RoomBus.showChat.value = false }
                if (inAlertasRoom && alertasChat) BackLink("Voltar para os alertas") { com.coffeelabs.monitor.guard.AlertasBus.showChat.value = false }
                if (inUsbRoom && usbChat) BackLink("Voltar para o USBc") { com.coffeelabs.monitor.assistant.UsbBus.showChat.value = false }
                // Wallet com a conversa aberta: o caminho de volta para a tela dela
                if (inWalletRoom && walletChat) BackLink("Voltar para a Wallet") { com.coffeelabs.monitor.assistant.WalletBus.showChat.value = false }
                val micInside = !inStorm && MinimalLook.has(MinimalLogic.Part.MIC_INSIDE)
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (inEarth) EarthOrb()
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            // 1.53.0: vidro escuro também de dia (fica em cima do chão cinza; o branco brilhava demais)
                            .helioGlass(Corner.Pill, 1f)
                            .padding(horizontal = 18.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = bar,
                            onValueChange = { bar = it; draft = it.text },
                            // no Storm o campo aceita várias linhas: o código colado mantém as quebras (e os números de linha)
                            singleLine = !inStorm,
                            maxLines = if (inStorm) 5 else 1,
                            textStyle = T.body.copy(color = barInk(p)),
                            cursorBrush = SolidColor(Helio.glow),
                            keyboardOptions = KeyboardOptions(imeAction = if (inStorm) ImeAction.Default else ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send(draft) }),
                            modifier = Modifier
                                .then(if (micInside) Modifier.weight(1f) else Modifier.fillMaxWidth())
                                .focusRequester(barFocus)
                                .onFocusChanged { fieldFocused = it.isFocused },
                            decorationBox = { inner ->
                                if (draft.isEmpty()) Text(
                                    when {
                                        voice.listening -> voice.partial.ifEmpty { "Ouvindo…" }
                                        inStorm -> "Cole o código aqui…"
                                        else -> "Fale com o Hélio…"
                                    },
                                    style = T.body, color = if (voice.listening) barInk(p) else barMuted(p), maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                inner()
                            },
                        )
                        // 1.97.1 (minimalista): o microfone mora dentro do campo
                        if (micInside) Box(
                            Modifier.padding(start = 6.dp).size(30.dp).clip(CircleShape)
                                .background(if (voice.listening) p.bad.copy(alpha = 0.30f) else Color.Transparent)
                                .pressable(label = if (voice.listening) "Parar de ouvir" else "Falar com o Hélio", onClick = onMic),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Ic.mic, contentDescription = null, tint = if (voice.listening) p.badText else barMuted(p), modifier = Modifier.size(18.dp)) }
                    }
                    // microfone: toque para falar, toque de novo para parar. No Storm não aparece (ali é para colar código).
                    if (!inStorm && !micInside) {
                        Spacer(Modifier.width(8.dp))
                        val micPulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "mic").animateFloat(
                            0.55f, 1f,
                            androidx.compose.animation.core.infiniteRepeatable(tween(700), androidx.compose.animation.core.RepeatMode.Reverse), label = "micPulso",
                        )
                        Box(
                            Modifier
                                .size(46.dp)
                                .pressable(label = if (voice.listening) "Parar de ouvir" else "Falar com o Hélio", onClick = onMic)
                                .helioGlass(CircleShape, 1f)
                                .background(if (voice.listening) p.bad.copy(alpha = 0.30f * micPulse) else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Ic.mic, contentDescription = null, tint = if (voice.listening) p.badText else barInk(p), modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.width(if (inStorm) 10.dp else 8.dp))
                    // 1.42.0: no chat inicial o botão dourado abre e esconde os comandos (quem envia é o "enviar" do teclado, ou a voz).
                    // No Storm e nas faixas de chat das abas ele continua enviando.
                    val menuButton = menuBtn
                    val turn by androidx.compose.animation.core.animateFloatAsState(if (menuButton && menuOpen) 180f else 0f, tween(260), label = "botaoComandos")
                    if (menuButton) FusionButton(
                        t = fuse,
                        turn = turn,
                        menuOpen = menuOpen,
                        ready = draft.isNotBlank(),
                        fused = raised,
                        pace = pace,
                        onSend = { send(draft) },
                        onMenu = {
                            if (menuOpen) menuOpen = false
                            else {
                                focus.clearFocus()
                                menuOpen = true
                            }
                        },
                    ) else BlueOrb(turn = 0f, label = "Enviar", onClick = { send(draft) })
                }
            }
        }
        // 1.52.0: a seção de comandos, igual em todos os chats: em pé no canto de baixo à direita, logo acima do botão
        // azul, que abre e esconde. No Campo (sem barra de escrever) o botão dourado fica sozinho no mesmo canto.
        val noBar = inCampo && !(notifs != null || vault != null || apis != null || bgTab != null || inWallet || inUsb || inFundos || inList || fwStage)
        LaunchedEffect(noBar) { if (noBar) barTop = Float.NaN }
        val darkNow by vm.dark.collectAsState()
        val typingNow = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val dens2 = LocalDensity.current
        val lift = with(dens2) {
            if (noBar || barTop.isNaN() || rootBox.height <= 0f) 0.dp else (rootBox.bottom - barTop).coerceAtLeast(0f).toDp()
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = TalkLayout.EDGE.dp - 4.dp, bottom = lift + 10.dp)
                .then(if (noBar) Modifier.navigationBarsPadding() else Modifier),
            horizontalAlignment = if (com.coffeelabs.monitor.ui.kit.Look2.on) Alignment.End else Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(TalkLayout.GAP.dp),
        ) {
            // 1.53.1: a seção mora numa função própria. Na 1.53.0 ela ficou duplicada aqui dentro e a função da conversa,
            // já enorme, saiu do encolhedor do APK com um trecho que o Android recusa (o Hélio fechava ao abrir).
            CommandsColumn(
                visible = TalkLayout.commands(menuOpen, typingNow),
                dark = darkNow,
                // o Geral não guarda lembranças; o botão só aparece se houver algo para ver
                onMemory = if (!roomsUi.locked && (roomsUi.past.isNotEmpty() || roomsUi.facts.isNotEmpty())) ({ menuOpen = false; showMemory = true }) else null,
                onChats = { menuOpen = false; ChatsDrawer.open = true },
                onUpload = { menuOpen = false; runCatching { uploadPicker.launch(UploadRoute.pickerTypes) }.onFailure { vm.uploadProblem() } },
                onSettings = { menuOpen = false; vm.openSettings() },
                onTheme = { vm.toggleTheme() },
                onPanic = { menuOpen = false; vm.ask("modo trava") },
                onThemePlace = { themeAt = it },
            )
            if (noBar) {
                val turnSolo by androidx.compose.animation.core.animateFloatAsState(if (menuOpen) 180f else 0f, tween(260), label = "botaoComandosCampo")
                BlueOrb(turn = turnSolo, label = if (menuOpen) "Esconder comandos" else "Abrir comandos", onClick = { menuOpen = !menuOpen })
            }
        }
        // 1.52.0: trocou o visual (dia, anoitecer, noite, espaço): uma onda de luz sai do botão de tema e varre a tela
        com.coffeelabs.monitor.ui.kit.LookSweep(
            look = com.coffeelabs.monitor.ui.theme.ThemeNow.look(darkNow),
            origin = { if (themeAt.isSpecified) themeAt - rootBox.topLeft else Offset.Unspecified },
        )
        // 1.43.0: o Hélio do chat inicial numa camada por cima da tela. Com música ele dança; tocar nele abre o pop-up do
        // som; aviso novo abre as notificações. Nos dois casos ele flutua até o canto de cima, encolhendo devagar.
        if (talk) HelioDock(
            visible = appVisible,
            home = { orbAt },
            homeScale = { talkScale.floatValue },
            notices = notices.items,
            locked = notices.locked,
            onNoticeChat = { vm.noticeToChat(it) },
            onNoticeDrop = { vm.noticeDrop(it) },
            onNoticeClear = { vm.noticesClear() },
            onNoticesSeen = { vm.noticesSeen(it) },
            compact = WindowInsets.ime.getBottom(LocalDensity.current) > 0,
            onCover = { coverBottom = it },
            low = low,
            side = low && roomsUi.general && LocalSide.current,
            sideGap = (if (low && roomsUi.general && LocalSide.current) TalkLayout.lowEnd(true, TalkLayout.slimCards(typingNow, !SideLook.rail, messages.size > 1), !SideLook.rail) else 16f).dp,
        )
        // Firewall: tocou numa plaquinha → cartão com "Liberar" (por cima de tudo, no meio da tela)
        fwPicked?.let { app ->
            FirewallPickCard(
                app,
                // o mesmo botão "Liberar" do chat Firewall: pede a sua digital antes de devolver a internet
                onRelease = { fwPicked = null; onAction(ChatAction("Liberar ${app.second}", ChatAction.Kind.FIREWALL, query = "unblock:${app.first}")) },
                onClose = { fwPicked = null },
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bubble(
    m: ChatMessage, modifier: Modifier, onAction: (ChatAction) -> Unit, talk: Boolean = false, tint: Color = TalkBlue,
    /** 1.3.0: o Hélio está embaixo (o rabicho do balão aponta para baixo); senão ele está no alto (aponta para cima). */
    low: Boolean = false,
    /** 1.3.0: esta fala acabou de chegar: é escrita letra por letra. [onTyped] avisa quando terminou. */
    type: Boolean = false, onTyped: () -> Unit = {},
) {
    val p = LocalPalette.current
    val plain = talk && MinimalLook.has(MinimalLogic.Part.PLAIN_TEXT)
    val plainInk = if (p.darkness < 0.5f) p.text else Color.White
    val plainShadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = if (p.darkness < 0.5f) 0f else 0.6f), blurRadius = 8f)
    if (m.fromUser && plain) {
        // 1.97.1 (minimalista): a sua fala só com um contorno fino
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                m.text, style = T.body.copy(shadow = plainShadow), color = plainInk,
                modifier = Modifier.widthIn(max = 300.dp)
                    .border(1.dp, plainInk.copy(alpha = 0.45f), Corner.Mine)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
        return
    }
    if (m.fromUser) {
        // 1.35.0: na conversa do chat inicial o seu balão é branco (letra escura); nos outros chats segue azul
        // 1.3.0: na conversa ele é um balão de quadrinhos, com o rabicho embaixo à direita (o seu lado)
        val mine: androidx.compose.ui.graphics.Shape = if (talk) com.coffeelabs.monitor.ui.kit.SpeechShape.Mine else Corner.Mine
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                m.text,
                style = T.bodyStrong.copy(fontWeight = T.body.fontWeight),
                color = if (talk) TalkInk else Color.White,
                modifier = Modifier
                    .widthIn(min = if (talk) 64.dp else 0.dp, max = 300.dp)
                    .shadow(12.dp, mine, ambientColor = if (talk) Color.Black else Helio.glow, spotColor = if (talk) Color.Black else Helio.glow)
                    .clip(mine)
                    .background(if (talk) SolidColor(Color.White) else Brush.linearGradient(listOf(Color(0xFF2F6FE8), Color(0xFF1A3FB8))))
                    // de dia o fundo é claro: o balão branco ganha um contorno para não sumir no céu
                    .border(1.dp, if (talk && p.darkness < 0.5f) Color(0xFFBCCDE6) else Color.Transparent, mine)
                    .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp + if (talk) com.coffeelabs.monitor.ui.kit.SpeechShape.TAIL else 0.dp),
            )
        }
        return
    }
    // balão do Hélio na conversa: azul cheio com letra branca (a resposta que é só um gráfico continua no vidro, para o gráfico ler bem)
    // 1.97.1 (minimalista): resposta sem balão, texto direto no fundo (gráficos e fichas continuam no vidro)
    // 1.3.0: a fala do Hélio está sempre num balão de quadrinhos, de dia e à noite, com o rabicho apontando para ele
    // (antes, à noite, a resposta só de texto aparecia solta no céu e a com ficha vinha em balão). Sem balão, só se
    // você ligar "Mensagens sem balão" no modo minimalista.
    val bare = plain && m.chart == null && m.card == null && m.cards.isEmpty()
    val blue = talk && m.chart == null && !bare
    val ink = if (bare) plainInk else if (blue) Color.White else p.text
    val comic = talk && !bare
    val zShape: androidx.compose.ui.graphics.Shape = if (!comic) Corner.Reply else if (low) com.coffeelabs.monitor.ui.kit.SpeechShape.Helio else com.coffeelabs.monitor.ui.kit.SpeechShape.HelioAbove
    val tailPad = if (comic) com.coffeelabs.monitor.ui.kit.SpeechShape.TAIL else 0.dp
    // 1.3.0: a fala nova aparece letra por letra (o balão já nasce do tamanho final: nada pula na tela)
    val full = m.text
    var shown by androidx.compose.runtime.remember(m.id) { androidx.compose.runtime.mutableIntStateOf(if (type) 0 else full.length) }
    var skip by androidx.compose.runtime.remember(m.id) { mutableStateOf(false) }
    LaunchedEffect(m.id, type, full) {
        if (!type) { shown = full.length; return@LaunchedEffect }
        var start = 0L
        while (shown < full.length) androidx.compose.runtime.withFrameNanos { t ->
            if (start == 0L) start = t
            shown = if (skip) full.length else TypeLogic.count(full, (t - start) / 1_000_000L)
        }
        onTyped()
    }
    val typing = shown < full.length
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .then(
                    if (bare) Modifier
                    else if (blue) Modifier.widthIn(min = 72.dp).shadow(10.dp, zShape, ambientColor = Color.Black, spotColor = Color.Black).clip(zShape).background(tint)
                        .border(1.5.dp, if (p.darkness < 0.5f) Color.White.copy(alpha = 0.55f) else if (tint == TalkBlue) TalkBlueEdge else Color.White.copy(alpha = 0.34f), zShape)
                        // 2.8.0: tocar no balão abre as cores dele ali mesmo. 1.3.0: com a fala ainda sendo escrita, o toque mostra ela inteira
                        .clickable(onClickLabel = if (typing) "Mostrar a fala inteira" else "Mudar a cor dos balões") { if (typing) skip = true else ColorLook.pop = if (ColorLook.pop == m.id) null else m.id }
                    else Modifier.helioGlass(zShape, p.darkness),
                )
                .padding(start = 14.dp, end = 14.dp, top = 14.dp + if (comic && !low) tailPad else 0.dp, bottom = 14.dp + if (comic && low) tailPad else 0.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // resposta com gráfico: só o gráfico (o texto com os mesmos números fica como descrição para leitor de tela)
            val chart = m.chart
            // 1.46.0: resposta de sim ou não: só a view grande (a frase fica como descrição para leitor de tela)
            val verdictOnly = chart == null && (m.card?.verdict != null || m.card?.sheet != null)
            if (chart == null && !verdictOnly) {
                if (!typing) Text(m.text, style = if (bare) T.body.copy(shadow = plainShadow) else T.body, color = ink)
                // o resto da fala já ocupa o lugar dele, invisível; quem usa leitor de tela ouve a fala inteira
                else Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(full.substring(0, shown.coerceIn(0, full.length)))
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.Transparent, shadow = androidx.compose.ui.graphics.Shadow(Color.Transparent)))
                        append(full.substring(shown.coerceIn(0, full.length)))
                        pop()
                    },
                    style = if (bare) T.body.copy(shadow = plainShadow) else T.body, color = ink,
                    modifier = Modifier.semantics { contentDescription = full },
                )
            }
            else if (chart != null) Box(Modifier.semantics { contentDescription = m.text }) { ChartBlock(chart) }
            (listOfNotNull(m.card) + m.cards).forEachIndexed { ci, card ->
                card.verdict?.let { v ->
                    Box(Modifier.semantics(mergeDescendants = true) { contentDescription = m.text }) { VerdictBlock(card, v, blue, ink, m.id, ci) }
                    return@forEachIndexed
                }
                // 1.57.0: ficha como folha de relatório (o texto da resposta já está dentro da folha)
                card.sheet?.let { sh ->
                    SheetBlock(sh, m.text)
                    return@forEachIndexed
                }
                // 1.79.0: velocidade de carga ao vivo (relê a bateria a cada segundo)
                if (card.live == ChatCard.LIVE_CHARGE) {
                    LiveChargeBlock(card.title, if (blue) TalkGood else p.good, ink, if (blue) TalkWell else p.good.copy(alpha = 0.10f), blue)
                    return@forEachIndexed
                }
                // dentro do balão azul as cores do cartão são claras, para ler bem em cima do azul
                val tone = when (card.tone) {
                    Tone.BAD -> if (blue) TalkBad else p.bad
                    Tone.GOOD -> if (blue) TalkGood else p.good
                    Tone.NEUTRAL -> if (blue) Color.White else if (p.darkness > 0.5f) Helio.text else Helio.textOnLight
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(Corner.M)
                        .background(if (blue) TalkWell else tone.copy(alpha = 0.10f))
                        .border(1.dp, tone.copy(alpha = if (blue) 0.45f else 0.30f), Corner.M)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(card.title.uppercase(), style = T.label, color = tone)
                    // lista longa: mostra o começo e expande com um toque
                    var open by rememberSaveable(m.id, ci) { mutableStateOf(false) }
                    val folds = card.limit > 0 && card.rows.size > card.limit
                    (if (folds && !open) card.rows.take(card.limit) else card.rows).forEach { (k, v) ->
                        if (v.isEmpty()) {
                            // linha de texto livre (ex.: dicas)
                            Text("• $k", style = T.small, color = ink)
                        } else if (card.stacked || v.length > STACK_VALUE || k.length > STACK_KEY) {
                            // linha longa: o nome em cima e o texto embaixo, sem cortar nada
                            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(k, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = tone)
                                Text(v, style = T.small, color = ink)
                            }
                        } else {
                            Row {
                                Text(k, style = T.small, color = ink, modifier = Modifier.weight(1f), maxLines = 2)
                                Spacer(Modifier.width(10.dp))
                                Text(v, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = ink, maxLines = 1)
                            }
                        }
                    }
                    if (folds) Text(
                        if (open) "Mostrar menos ▴" else "Ver todos (${card.rows.size}) ▾",
                        style = T.small.copy(fontWeight = T.bodyStrong.fontWeight),
                        color = tone,
                        modifier = Modifier
                            .clip(Corner.S)
                            .clickable { open = !open }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                    )
                }
            }
            // No modo só Hélio não há abas para abrir: esses botões somem.
            val all = if (AppMode.HELIO_ONLY) m.actions.filter { it.kind != ChatAction.Kind.TAB } else m.actions
            // 1.0.0: a conversa não mostra botões de ação; só os de atualização (e a trava, que não pode esperar),
            // ou quando você pediu por eles ("sim", "a segunda", "manda o link")
            // (mensagem de atualização mostra todos os botões dela, como "Liberar (uma vez)" para instalar)
            val acts = if (m.confirm || all.any { it.kind == ChatAction.Kind.UPDATE }) all else all.filter { it.kind in ALWAYS_SHOWN }
            // escondeu algo que mexe no celular: o Hélio lembra como seguir (o "sim" traz o botão para o seu toque)
            if (all.size > acts.size && all.any { it.kind != ChatAction.Kind.ASK && it.kind != ChatAction.Kind.TAB && it.kind !in ALWAYS_SHOWN }) {
                Text("Diga \"sim\" para seguir.", style = T.small, color = if (blue) TalkSoft else p.muted)
            }
            if (acts.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    acts.forEach { a ->
                        GhostButton(a.label, color = if (blue) (if (a.danger) TalkBad else Color.White) else if (a.danger) p.badText else if (p.darkness > 0.5f) Helio.text else Helio.textOnLight) { onAction(a) }
                    }
                }
            }
        }
    }
}

/** O botão dourado redondo (abrir/esconder comandos no chat inicial; enviar no Storm e nas faixas de chat). [turn] gira a seta. */
@Composable
private fun BlueOrb(turn: Float, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val dn = LocalDensity.current.density // brilho do botão em dp, para ficar igual em qualquer tela
    Box(
        modifier
            .size(TalkLayout.ORB.dp)
            .pressable(label = label, onClick = onClick)
            .shadow(14.dp, CircleShape, ambientColor = Helio.glow, spotColor = Helio.glow)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    0f to Helio.orb[0],
                    0.45f to Helio.glow,
                    1f to Helio.deep,
                    center = Offset(13f * dn, 10f * dn),
                    radius = 53f * dn,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        // seta para cima = abrir (a coluna sobe); com ela aberta a seta vira para baixo = esconder
        Icon(Ic.send, contentDescription = null, tint = Helio.onGlow, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn })
    }
}

/**
 * 1.47.0: o botão dourado e o Enviar são um botão só. Ao tocar no campo de escrever, o azul se funde no Enviar: o círculo
 * se estica num retângulo de pontas curvas, a seta gira para a direita e some, e só então "Enviar" chega deslizando.
 * 1.103.0 (estilo Camadas): saíram o achatamento no meio e o brilho que passava uma vez; [fused] e [pace] ficam
 * na assinatura para quem chama não mudar. Ao sair do campo, o caminho
 * é o mesmo ao contrário e o azul volta inteiro. O tempo de ida e de volta é o das Configurações (Teclado).
 * Sem texto o Enviar fica apagado (e não envia nada); com texto acende e a seta dá um passinho.
 */
@Composable
internal fun FusionButton(
    t: Float,
    turn: Float,
    menuOpen: Boolean,
    ready: Boolean,
    fused: Boolean,
    pace: KeyboardPace.Pace,
    onSend: () -> Unit,
    onMenu: () -> Unit,
) {
    val dn = LocalDensity.current.density
    val e = TalkLayout.ease(t)
    val shape = RoundedCornerShape(TalkLayout.sendCorner(t).dp)
    val isSend = t >= 0.5f
    val glow by androidx.compose.animation.core.animateFloatAsState(if (ready && isSend) 1f else 0f, tween(280), label = "enviarAceso")
    val nudge by androidx.compose.animation.core.animateFloatAsState(
        if (ready) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 420f), label = "setaPasso",
    )
    Box(
        Modifier
            .width(TalkLayout.slotWidth(t).dp)
            .height(TalkLayout.ORB.dp)
            .pressable(
                label = if (isSend) "Enviar" else if (menuOpen) "Esconder comandos" else "Abrir comandos",
                enabled = !isSend || ready,
                onClick = { if (isSend) onSend() else onMenu() },
            )
            .shadow((14f - 6f * e + 8f * glow).dp, shape, ambientColor = Helio.glow, spotColor = Helio.glow)
            .clip(shape)
            .drawWithContent {
                // o fundo vai do brilho redondo do azul para o degradê de lado a lado do Enviar
                val w = size.width
                val h = size.height
                drawRect(
                    Brush.radialGradient(
                        0f to Helio.orb[0], 0.45f to Helio.glow, 1f to Helio.deep,
                        center = Offset(13f * dn, 10f * dn), radius = 53f * dn,
                    ),
                    alpha = 1f - e,
                )
                drawRect(Brush.linearGradient(listOf(Helio.orb[0], Helio.glow, Helio.deep), end = Offset(w, h)), alpha = e)
                drawContent()
            }
            .border(1.dp, Color.White.copy(alpha = (0.16f + 0.16f * glow) * e), shape),
        contentAlignment = Alignment.Center,
    ) {
        // a seta do dourado: gira para a direita e some dentro do Enviar
        val arrow = TalkLayout.orbIcon(t)
        if (arrow > 0f) Icon(
            Ic.send, contentDescription = null, tint = Helio.onGlow,
            modifier = Modifier.size(20.dp).graphicsLayer {
                alpha = arrow
                rotationZ = turn + TalkLayout.orbTurn(t)
                scaleX = 0.7f + 0.3f * arrow; scaleY = scaleX
            },
        )
        val content = TalkLayout.sendContent(t)
        if (content > 0f) Row(
            Modifier.graphicsLayer {
                alpha = content * (0.55f + 0.45f * glow)
                translationX = (1f - content) * 16f * density
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Enviar", style = T.bodyStrong, color = Helio.onGlow, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(6.dp))
            Icon(
                Ic.send, contentDescription = null, tint = Helio.onGlow,
                modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = 90f; translationX = nudge * 2f * density },
            )
        }
    }
}

/**
 * 1.46.0: a view de sim ou não ("Está privado?"). Um selo redondo cresce com mola e solta um anel; ao lado, a pergunta
 * pequena, o SIM / NÃO grande e do que é a resposta. Com mais de um repositório, a lista vem embaixo, os públicos primeiro.
 */
@Composable
private fun VerdictBlock(card: ChatCard, v: com.coffeelabs.monitor.assistant.Verdict, blue: Boolean, ink: Color, msgId: Long, index: Int) {
    val p = LocalPalette.current
    val soft = if (blue) TalkSoft else p.muted
    val accent = when (v.yes) {
        true -> if (blue) TalkGood else p.good
        false -> if (blue) TalkBad else p.bad
        null -> soft
    }
    // entra uma vez: rolar a conversa para cima e voltar não repete a animação
    var seen by rememberSaveable(msgId, index) { mutableStateOf(false) }
    val pop = androidx.compose.runtime.remember(msgId, index) { androidx.compose.animation.core.Animatable(if (seen) 1f else 0f) }
    val ring = androidx.compose.runtime.remember(msgId, index) { androidx.compose.animation.core.Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(msgId, index) {
        if (seen) return@LaunchedEffect
        launch { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.52f, stiffness = 300f)) }
        ring.animateTo(1f, tween(1100, delayMillis = 140, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        seen = true
    }
    val shape = Corner.M
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (blue) TalkWell else accent.copy(alpha = 0.10f))
            .border(1.dp, accent.copy(alpha = if (blue) 0.55f else 0.35f), shape)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(68.dp), contentAlignment = Alignment.Center) {
                // anel que se abre e some, uma vez
                Box(
                    Modifier
                        .size(68.dp)
                        .graphicsLayer {
                            val r = ring.value
                            scaleX = 0.70f + 0.42f * r; scaleY = scaleX
                            alpha = (1f - r) * 0.9f
                        }
                        .border(2.dp, accent, CircleShape),
                )
                Box(
                    Modifier
                        .size(54.dp)
                        .graphicsLayer {
                            scaleX = 0.35f + 0.65f * pop.value; scaleY = scaleX
                            alpha = pop.value.coerceIn(0f, 1f)
                            rotationZ = (1f - pop.value) * -25f
                        }
                        .shadow(10.dp, CircleShape, ambientColor = accent, spotColor = accent)
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.95f), lerp(accent, Color.Black, 0.35f))))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when (v.yes) { true -> Ic.lock; false -> Ic.eye; null -> Ic.shieldAlert },
                        contentDescription = null, tint = Color(0xFF0B1730), modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(
                Modifier.weight(1f).graphicsLayer {
                    // o texto chega um tiquinho depois do selo, deslizando da esquerda
                    val t = ((pop.value - 0.15f) / 0.85f).coerceIn(0f, 1f)
                    alpha = t; translationX = (1f - t) * -18f * density
                },
            ) {
                Text(v.question.uppercase(), style = T.label, color = soft)
                Text(
                    when (v.yes) { true -> "SIM"; false -> "NÃO"; null -> "NÃO SEI" },
                    style = T.title.copy(fontSize = 34.sp, lineHeight = 38.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 1.5.sp),
                    color = accent,
                )
                Text(v.subject, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        // o GitHub inteiro: cada repositório com o cadeado (privado) ou o olho (público)
        if (card.rows.size > 1) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(accent.copy(alpha = 0.25f)))
            var open by rememberSaveable(msgId, index, "lista") { mutableStateOf(false) }
            val folds = card.limit > 0 && card.rows.size > card.limit
            (if (folds && !open) card.rows.take(card.limit) else card.rows).forEach { (name, state) ->
                val priv = state == "privado"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (priv) Ic.lock else Ic.eye, contentDescription = null, tint = if (priv) (if (blue) TalkGood else p.good) else (if (blue) TalkBad else p.bad), modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(name, style = T.small, color = ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(state, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = ink)
                }
            }
            if (folds) Text(
                if (open) "Mostrar menos ▴" else "Ver todos (${card.rows.size}) ▾",
                style = T.small.copy(fontWeight = T.bodyStrong.fontWeight),
                color = accent,
                modifier = Modifier.clip(Corner.S).clickable { open = !open }.padding(vertical = 6.dp, horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun Typing(modifier: Modifier, talk: Boolean = false, low: Boolean = false) {
    val p = LocalPalette.current
    val inf = rememberInfiniteTransition(label = "digitando")
    // 1.3.0: os três pontinhos também ficam num balão de quadrinhos
    val zShape: androidx.compose.ui.graphics.Shape = if (!talk) Corner.Reply else if (low) com.coffeelabs.monitor.ui.kit.SpeechShape.Helio else com.coffeelabs.monitor.ui.kit.SpeechShape.HelioAbove
    val tailPad = if (talk) com.coffeelabs.monitor.ui.kit.SpeechShape.TAIL else 0.dp
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier
                .then(if (talk) Modifier.clip(zShape).background(TalkBlue).border(1.dp, if (p.darkness < 0.5f) Color.White.copy(alpha = 0.45f) else TalkBlueEdge, zShape) else Modifier.helioGlass(zShape, p.darkness))
                .padding(start = 16.dp, end = 16.dp, top = 14.dp + if (talk && !low) tailPad else 0.dp, bottom = 14.dp + if (talk && low) tailPad else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            repeat(3) { i ->
                val a by inf.animateFloat(
                    initialValue = 0.25f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse, StartOffset(i * 150)),
                    label = "dot$i",
                )
                Box(
                    Modifier
                        .size(7.dp)
                        .graphicsLayer { alpha = a }
                        .clip(CircleShape)
                        .background(if (talk) Color.White else Helio.glow),
                )
            }
        }
    }
}

// 1.35.0: cores da conversa do chat inicial. O seu balão é branco; o do Hélio é azul cheio (letra branca, contraste 6,5:1).
private val TalkInk = Color(0xFF101114)
private val TalkBlue = Color(0xFF7A5200)
private val TalkBlueEdge = Color(0xFFC79A1E)
/** Fundo do cartão de dados dentro do balão azul. */
private val TalkWell = Color(0xFF2A1D00).copy(alpha = 0.38f)
private val TalkSoft = Color(0xFFFFF0CC)
private val TalkBad = Color(0xFFFFC9C9)
private val TalkGood = Color(0xFFA8F5D0)

/**
 * Topo do chat inicial em conversa: o lugar do Hélio no centro, no alto, com o nome e o estado embaixo.
 * Fica fixo: só a conversa rola. 1.42.0: o Hélio ficou grande (o topo é só dele) e os comandos foram para uma coluna
 * embaixo, perto do campo de escrever ([TalkCommands]). Com o teclado aberto ([roomy] falso) ele encolhe.
 * 1.43.0: aqui fica só o lugar dele ([HelioSpot]). O Hélio é desenhado numa camada por cima da tela ([HelioDock]), para
 * poder voar até o canto e abrir o pop-up do som ou as notificações. O balão de aviso ao lado dele saiu.
 */
@Composable
private fun TalkHeader(
    onBack: (() -> Unit)?,
    onOrb: (Offset) -> Unit,
    roomy: Boolean = true,
    onScale: (Float) -> Unit = {},
    title: String = "Hélio",
    /** 2.1.0: cena clara de dia (Storm, Firewall, Storage): o nome fica escuro. */
    paleSky: Boolean = false,
    status: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    // 1.53.0: de dia o véu do alto é o azul do céu (antes era branco e lavava o topo)
    val veil = lerp(Color(0xFF1F5DBA), Color(0xFF05070C), p.darkness)
    // tamanho do Hélio: grande com espaço; pequeno com o teclado aberto
    val open by androidx.compose.animation.core.animateFloatAsState(
        if (roomy) 1f else 0f, tween(450, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "helioTamanho",
    )
    val scale = TalkLayout.helioScale(open, 0f)
    androidx.compose.runtime.SideEffect { onScale(scale) }
    // 1.64.0: o véu sobe também pela faixa da barra do Hélio (antes começava embaixo dela e deixava uma emenda)
    val up = with(androidx.compose.ui.platform.LocalDensity.current) { helioTopInset().toPx() }
    Column(
        Modifier.fillMaxWidth().drawBehind {
            drawRect(
                Brush.verticalGradient(
                    // 2.0.0: véu leve, para o céu novo aparecer também no alto
                    if (com.coffeelabs.monitor.ui.kit.Look2.on) (0.10f + 0.16f * p.darkness).let { v -> listOf(veil.copy(alpha = v), veil.copy(alpha = v * 0.8f), veil.copy(alpha = v * 0.5f), Color.Transparent) }
                    else listOf(veil.copy(alpha = 0.82f), veil.copy(alpha = 0.82f), veil.copy(alpha = 0.60f), Color.Transparent),
                    startY = -up, endY = size.height,
                ),
                topLeft = androidx.compose.ui.geometry.Offset(0f, -up),
                size = androidx.compose.ui.geometry.Size(size.width, size.height + up),
            )
        },
    ) {
        Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)) {
            // o voltar, quando existe, é o único botão no alto (à esquerda). O topo é do Hélio, no centro.
            if (onBack != null) Box(Modifier.align(Alignment.TopStart)) { IconBubble(Ic.back, "Voltar", onClick = onBack) }
            Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                HelioSpot(onPlace = onOrb, scale = scale)
                Text(title, style = T.bodyStrong, color = if (paleSky) p.text else skyInk(p), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                status()
            }
        }
    }
}

/**
 * A seção de comandos (1.42.0 no chat inicial; 1.52.0 em todos os chats e abas): uma coluna em pé no canto de baixo à
 * direita, logo acima do botão dourado, que a abre e esconde. De baixo para cima: chats (o mais usado, mais perto do
 * dedo), enviar arquivo, configurações, visual e, no alto, a trava (longe do botão dourado, para não ser tocada sem
 * querer; ela ainda pede confirmação). Lembranças, se houver, vai no topo.
 * O botão de visual é o seletor único: dia → anoitecer → noite → espaço. [onThemePlace] diz onde ele está (a onda
 * da transição nasce dele).
 */
/**
 * A seção de comandos que o botão dourado abre e esconde (1.52.0), com a entrada e a saída. De dia e no anoitecer ela usa
 * o vidro escuro da noite (1.53.0: fica em cima do chão cinza; o branco brilhava demais). Fica fora da função da conversa
 * de propósito (1.53.1): com ela lá dentro o APK saía com um trecho que o Android recusava ao abrir.
 */
@Composable
private fun CommandsColumn(
    visible: Boolean, dark: Boolean, onMemory: (() -> Unit)?, onChats: () -> Unit, onUpload: () -> Unit, onSettings: () -> Unit,
    onTheme: () -> Unit, onPanic: () -> Unit, onThemePlace: (Offset) -> Unit,
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.fadeIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(200))) + androidx.compose.animation.slideInVertically(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(260))) { it / 4 },
        exit = androidx.compose.animation.fadeOut(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(120))) + androidx.compose.animation.slideOutVertically(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(160))) { it / 4 },
    ) {
        val glass = if (dark) LocalPalette.current else com.coffeelabs.monitor.ui.theme.DarkPalette
        androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides glass) {
            TalkCommands(
                dark = dark, onMemory = onMemory, onChats = onChats, onUpload = onUpload, onSettings = onSettings,
                onTheme = onTheme, onPanic = onPanic, onThemePlace = onThemePlace,
            )
        }
    }
}

@Composable
private fun TalkCommands(
    dark: Boolean, onMemory: (() -> Unit)?, onChats: () -> Unit, onUpload: () -> Unit, onSettings: () -> Unit, onTheme: () -> Unit, onPanic: () -> Unit,
    onThemePlace: (Offset) -> Unit = {},
) {
    val p = LocalPalette.current
    // 2.0.0: cada comando com o nome ao lado
    val named = com.coffeelabs.monitor.ui.kit.Look2.on
    Column(verticalArrangement = Arrangement.spacedBy(TalkLayout.GAP.dp), horizontalAlignment = if (named) Alignment.End else Alignment.CenterHorizontally) {
        if (onMemory != null) CommandName(named, "Lembranças", onMemory) { IconBubble(Ic.restore, "Lembranças", onClick = onMemory) }
        // trava: o Hélio explica e pede confirmação antes de travar
        CommandName(named, "Trancar", onPanic) { IconBubble(Ic.lock, "Trava", tint = p.bad, onClick = onPanic) }
        // o ícone mostra para onde o botão leva, e troca devagar (gira e esmaece) a cada toque
        CommandName(named, com.coffeelabs.monitor.ui.theme.ThemeNow.label(dark), onTheme) { Box(Modifier.onGloballyPositioned { onThemePlace(it.boundsInRoot().center) }) {
            androidx.compose.animation.AnimatedContent(
                targetState = com.coffeelabs.monitor.ui.theme.ThemeNow.look(dark),
                transitionSpec = {
                    (androidx.compose.animation.fadeIn(tween(420)) + androidx.compose.animation.scaleIn(tween(420), initialScale = 0.6f))
                        .togetherWith(androidx.compose.animation.fadeOut(tween(260)) + androidx.compose.animation.scaleOut(tween(260), targetScale = 1.3f))
                },
                label = "seletorVisual",
            ) { _ ->
                IconBubble(com.coffeelabs.monitor.ui.theme.ThemeNow.icon(dark), com.coffeelabs.monitor.ui.theme.ThemeNow.label(dark), onClick = onTheme)
            }
        } }
        CommandName(named, "Configurações", onSettings) { IconBubble(Ic.sliders, "Configurações", onClick = onSettings) }
        // enviar arquivo: o Hélio confere (HTML, PDF, texto ou APK) e segue com as perguntas de sempre
        CommandName(named, "Enviar arquivo", onUpload) { IconBubble(Ic.attach, "Enviar arquivo", onClick = onUpload) }
        CommandName(named, "Chats", onChats) { IconBubble(Ic.chats, "Chats", onClick = onChats) }
    }
}

/** 2.0.0: o nome de um comando ao lado do botão dele, no mesmo vidro escuro; tocar no nome faz o mesmo que tocar no botão. */
@Composable
private fun CommandName(show: Boolean, name: String, onClick: () -> Unit, button: @Composable () -> Unit) {
    if (!show) { button(); return }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            name, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = Color(0xFFF4F7FC), maxLines = 1,
            modifier = Modifier
                .clip(Corner.Pill)
                .background(Color(0xE60E1324))
                .clickable(onClick = onClick)
                .clearAndSetSemantics { }
                .padding(horizontal = 14.dp, vertical = 11.dp),
        )
        button()
    }
}

/** 2.0.0: qual painel está no lugar da conversa (para a cena dele); null = conversa, palco ou o Campo, que têm o céu. */
internal object Look2Panel {
    fun id(
        nf: Boolean, vt: Boolean, ap: Boolean, bg: Boolean, wallet: Boolean,
        usb: Boolean, fundos: Boolean, alertas: Boolean,
        campo: Boolean = false, room: String? = null,
    ): String? = when {
        nf -> "notifs"; vt -> "vault"; ap -> "apis"; bg -> "bg"
        wallet -> "wallet"; usb -> "usbc"
        fundos -> "fundos"; alertas -> "alertas"; campo -> "campo"
        else -> room
    }
}

/**
 * O lugar do Hélio no topo da conversa: uma caixa do tamanho dele ([scale] = fração do Hélio inteiro) que só diz onde
 * ele mora. Quem desenha o Hélio é o [HelioDock], por cima da tela.
 */
@Composable
private fun HelioSpot(onPlace: (Offset) -> Unit, scale: Float = TalkLayout.HELIO_SMALL) {
    Box(
        Modifier
            .size(width = TalkLayout.helioBoxWidth(scale).dp, height = TalkLayout.helioBoxHeight(scale).dp)
            .onGloballyPositioned { onPlace(it.boundsInRoot().center) },
    )
}

/** Vidro azulado dos balões do Hélio. [dark] = 1 no tema escuro, 0 no claro. */
private fun Modifier.helioGlass(shape: androidx.compose.ui.graphics.Shape, dark: Float): Modifier {
    val shadow = lerp(Color(0xFF1D4ED8).copy(alpha = 0.35f), Color(0xFF00081E), dark)
    return this
        .softShadow(shape, 12.dp, shadow, 0.6f)
        .clip(shape)
        // 1.41.0: base quase cheia no escuro (antes o fundo vazava por trás do texto)
        .background(Color(0xFF0B1322).copy(alpha = 0.84f * dark))
        .background(
            Brush.linearGradient(
                listOf(
                    lerp(Color.White.copy(alpha = 0.92f), Helio.glow.copy(alpha = 0.22f), dark),
                    lerp(Color(0xFFDBEAFF).copy(alpha = 0.8f), Helio.glow.copy(alpha = 0.07f), dark),
                ),
            ),
        )
        .border(1.dp, lerp(Helio.glow.copy(alpha = 0.28f), Helio.light.copy(alpha = 0.26f), dark), shape)
}

/** Formato de balão de fala: corpo arredondado + pontinha embaixo, num contorno só. */
private fun balloonShape(tail: Float, corner: Float, side: Boolean = false) = androidx.compose.foundation.shape.GenericShape { size, _ ->
    if (side) {
        // pontinha na esquerda, virada para o Hélio que está ao lado
        val box = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(tail, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(corner, corner)))
        }
        val cy = size.height / 2f
        val point = androidx.compose.ui.graphics.Path().apply {
            moveTo(tail + 1f, cy - tail * 0.95f)
            lineTo(tail + 1f, cy + tail * 0.95f)
            quadraticTo(tail * 0.35f, cy + tail * 0.25f, 0f, cy)
            quadraticTo(tail * 0.35f, cy - tail * 0.25f, tail + 1f, cy - tail * 0.95f)
            close()
        }
        op(box, point, androidx.compose.ui.graphics.PathOperation.Union)
        return@GenericShape
    }
    val body = androidx.compose.ui.graphics.Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height - tail, androidx.compose.ui.geometry.CornerRadius(corner, corner)))
    }
    val cx = size.width / 2f
    val tip = androidx.compose.ui.graphics.Path().apply {
        moveTo(cx - tail * 0.95f, size.height - tail - 1f)
        lineTo(cx + tail * 0.95f, size.height - tail - 1f)
        // ponta levemente arredondada, virada para a esfera
        quadraticTo(cx + tail * 0.25f, size.height - tail * 0.35f, cx, size.height)
        quadraticTo(cx - tail * 0.25f, size.height - tail * 0.35f, cx - tail * 0.95f, size.height - tail - 1f)
        close()
    }
    op(body, tip, androidx.compose.ui.graphics.PathOperation.Union)
}

/** Balão de fala do Hélio: uma peça só (corpo + ponta), com o mesmo vidro das falas da conversa. */
@Composable
private fun SpeechBalloon(text: String, dark: Float, color: Color, modifier: Modifier = Modifier, side: Boolean = false) {
    val density = LocalDensity.current
    val tail = with(density) { 16.dp.toPx() }
    val corner = with(density) { (if (side) 22.dp else 26.dp).toPx() }
    Box(
        modifier
            .widthIn(min = 150.dp, max = 290.dp)
            .helioGlass(balloonShape(tail, corner, side), dark)
            .padding(start = if (side) 36.dp else 24.dp, end = if (side) 20.dp else 24.dp, top = if (side) 14.dp else 16.dp, bottom = if (side) 14.dp else 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = T.title.copy(fontSize = 17.sp, lineHeight = 23.sp), color = color, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun HelioChip(text: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .pressable(onClick = onClick)
            .clip(Corner.Pill)
            .background(if (p.darkness <= 0.5f && com.coffeelabs.monitor.ui.kit.Look2.on) Color.White.copy(alpha = 0.90f) else Helio.glow.copy(alpha = if (p.darkness > 0.5f) 0.14f else 0.10f))
            .border(1.dp, lerp(Helio.glow.copy(alpha = 0.35f), Helio.light.copy(alpha = 0.38f), p.darkness), Corner.Pill)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = lerp(Helio.textOnLight, Color(0xFFD6ECFF), p.darkness), maxLines = 1)
    }
}

/** Gráfico dentro do balão do Hélio: título, área com o histórico e as horas embaixo. */
@Composable
private fun ChartBlock(ch: ChatChart) {
    val p = LocalPalette.current
    val accent = if (p.darkness > 0.5f) Helio.text else Helio.textOnLight
    Column(
        Modifier
            .fillMaxWidth()
            .clip(Corner.M)
            .background(Helio.glow.copy(alpha = 0.08f))
            .border(1.dp, Helio.glow.copy(alpha = 0.25f), Corner.M)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ch.title.uppercase(), style = T.label, color = accent, modifier = Modifier.weight(1f))
            ch.values.lastOrNull()?.let { last ->
                Text("agora ${if (last >= 10f) last.toInt().toString() else com.coffeelabs.monitor.util.Fmt.dec(last.toDouble())}${ch.unit}", style = T.label, color = p.text)
            }
        }
        AreaChart(ch.values, ch.min, ch.max, Helio.glow)
        ch.limit?.let { Text("Seu limite: ${it.toInt()}${ch.unit}", style = T.tiny, color = p.badText) }
        ch.alert?.let { Text(it, style = T.small, color = p.badText) }
        Row {
            ch.labels.forEachIndexed { i, l ->
                Text(
                    l,
                    style = T.tiny,
                    color = p.muted,
                    modifier = Modifier.weight(1f),
                    textAlign = when (i) {
                        0 -> androidx.compose.ui.text.style.TextAlign.Start
                        ch.labels.lastIndex -> androidx.compose.ui.text.style.TextAlign.End
                        else -> androidx.compose.ui.text.style.TextAlign.Center
                    },
                )
            }
        }
    }
}

/** Botões que sempre aparecem na conversa (1.0.0): atualizar o Hélio e confirmar a trava. */
private val ALWAYS_SHOWN = setOf(ChatAction.Kind.UPDATE, ChatAction.Kind.PANIC)

/** Texto da linha do cartão maior que isso: a linha vira dois andares (não cabe ao lado do nome). */
private const val STACK_VALUE = 30
/** Nome da linha maior que isso: dois andares também. */
private const val STACK_KEY = 36

/** Cenas com chão claro de dia: em cima delas o texto é escuro. */
private fun paleScene(k: com.coffeelabs.monitor.ui.kit.SceneKind): Boolean = k == com.coffeelabs.monitor.ui.kit.SceneKind.STORM ||
    k == com.coffeelabs.monitor.ui.kit.SceneKind.FIRE || k == com.coffeelabs.monitor.ui.kit.SceneKind.VAULT || k == com.coffeelabs.monitor.ui.kit.SceneKind.LATTICE

/** Qual cenário vai no fundo: o do Geral (grade) com uma aba aberta ([panel]); senão, o do chat (chat novo usa o do Geral). */
private fun sceneKindOf(rooms: com.coffeelabs.monitor.RoomsUi, panel: Any?): com.coffeelabs.monitor.ui.kit.SceneKind =
    if (panel != null) com.coffeelabs.monitor.ui.kit.SceneKind.GRID else com.coffeelabs.monitor.ui.kit.SceneKind.of(rooms.rooms.firstOrNull { it.current }?.id)

/** Topo da faixa de chat das abas (1.0.0): o Hélio pequeno, a última fala dele numa linha e a seta para a conversa inteira. */
@Composable
private fun ChatStripHead(last: String, onOpen: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .depthRow(RoundedCornerShape(18.dp))
            .clickable(onClickLabel = "Abrir a conversa", onClick = onOpen)
            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 2.0.0: a esfera chega aqui voando do alto do chat; enquanto isso, o lugar dela fica guardado
        Box(
            Modifier
                .onGloballyPositioned { com.coffeelabs.monitor.ui.kit.OrbTrack.strip = it.boundsInRoot().center }
                .graphicsLayer { alpha = if (com.coffeelabs.monitor.ui.kit.OrbTrack.flying) 0f else 1f },
        ) { Orb(diameter = 26.dp) }
        Spacer(Modifier.width(10.dp))
        Text(
            last.ifBlank { "Fale com o Hélio aqui embaixo." }.replace(Regex("\\s+"), " "),
            style = T.small, color = com.coffeelabs.monitor.ui.kit.Depth.text, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(40.dp).depthKey(CircleShape), contentAlignment = Alignment.Center) {
            Icon(Ic.up, contentDescription = null, tint = com.coffeelabs.monitor.ui.kit.Depth.text, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * Onde cada plaquinha fica em relação ao centro do Hélio (dx, dy em dp). 1.14.1: com a conversa recolhida sobra a tela
 * toda, então são duas colunas dos lados do Hélio, de cima até perto da faixa de chat. Longe do nome e dos chips (no alto,
 * no meio) e da trava e do modo claro (canto de cima à direita).
 */
private val tagSpots = listOf(
    -128f to -64f, 128f to -36f,
    -128f to -8f, 128f to 20f,
    -128f to 48f, 128f to 76f,
    -128f to 104f, 128f to 132f,
    -128f to 160f, 128f to 188f,
)

/**
 * Chat Firewall: plaquinhas com os apps barrados, flutuando dos lados do Hélio. 1.14.1: cabem dez, cada uma boia no
 * seu ritmo (sobe, desce e anda de lado devagar, um pouco mais perto ou mais longe); o resto vira "+N" na última.
 * Tocar numa abre o cartão com "Liberar" (que pede a sua digital, como o pedido falado).
 */
@Composable
private fun FirewallTags(apps: List<Pair<String, String>>, center: () -> Offset, picked: String?, onPick: (Pair<String, String>?) -> Unit) {
    val c = center()
    if (!c.isSpecified) return
    val density = LocalDensity.current
    val shown = apps.take(tagSpots.size)
    val extra = apps.size - shown.size
    val tagW = 112.dp
    val tagH = 34.dp
    // um relógio só para todas: cada plaquinha usa o seu ritmo e a sua fase
    val t by rememberInfiniteTransition(label = "fwTags").animateFloat(
        0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(14_000, easing = androidx.compose.animation.core.LinearEasing)), label = "fwT",
    )
    Box(Modifier.fillMaxSize()) {
        shown.forEachIndexed { i, app ->
            val (dx, dy) = tagSpots[i]
            val speed = 1f + (i % 3) * 0.35f
            val phase = i * 1.7f
            val bobY = kotlin.math.sin(t * speed + phase) * 7f
            val bobX = kotlin.math.cos(t * (speed * 0.6f) + phase) * 4f
            val near = 0.5f + 0.5f * kotlin.math.sin(t * 0.8f + phase * 0.7f) // 0..1: mais perto ou mais longe
            val px = with(density) { c.x + (dx + bobX).dp.toPx() - tagW.toPx() / 2f }
            val py = with(density) { c.y + (dy + bobY).dp.toPx() - tagH.toPx() / 2f }
            val on = picked == app.first
            Box(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(px.toInt(), py.toInt()) }
                    .size(tagW, tagH)
                    .graphicsLayer {
                        val sc = if (on) 1.06f else 0.95f + 0.05f * near
                        scaleX = sc; scaleY = sc
                        alpha = if (picked == null || on) 0.80f + 0.15f * near else 0.5f
                    }
                    .depthRow(RoundedCornerShape(17.dp), open = on)
                    .clickable(onClickLabel = "Ver ${app.second}") { onPick(if (on) null else app) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (if (i == shown.lastIndex && extra > 0) "${app.second} +$extra" else app.second),
                    style = T.small.copy(fontWeight = T.bodyStrong.fontWeight), color = Color(0xFFFFC9A8), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp),
                )
            }
        }
    }
}

/** Cartão do app barrado (Firewall): nome, o aviso de que está sem internet e o "Liberar" com a digital. */
@Composable
internal fun FirewallPickCard(app: Pair<String, String>, onRelease: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .depthPanel(RoundedCornerShape(22.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(app.second, style = T.bodyStrong, color = com.coffeelabs.monitor.ui.kit.Depth.text, maxLines = 1)
        Text("Sem internet pelo firewall. Liberar pede a sua digital.", style = T.small, color = com.coffeelabs.monitor.ui.kit.Depth.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Fechar", Modifier.weight(1f), onClick = onClose)
            PanelButton("Liberar", Modifier.weight(1f), strong = true, onClick = onRelease)
        }
    }
}

// 1.53.0: textos que ficam direto em cima do céu (nome e estado do Hélio) e dentro da barra de escrever (vidro escuro
// também de dia). De dia o céu agora é azul de verdade, então o texto em cima dele fica claro.
private fun skyInk(p: com.coffeelabs.monitor.ui.theme.Palette): Color = if (p.darkness < 0.5f) Color.White else p.text
private fun skyMuted(p: com.coffeelabs.monitor.ui.theme.Palette): Color = if (p.darkness < 0.5f) Color(0xFFE2ECFB) else p.muted
private fun barInk(p: com.coffeelabs.monitor.ui.theme.Palette): Color = if (p.darkness < 0.5f) Color(0xFFEEF3FB) else p.text
private fun barMuted(p: com.coffeelabs.monitor.ui.theme.Palette): Color = if (p.darkness < 0.5f) Color(0xFFAFBDD3) else p.muted
