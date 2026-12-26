package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.kit.softShadow
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.MonitorViewModel
import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.ui.kit.LocalOverlay
import com.coffeelabs.monitor.ui.kit.Orb
import com.coffeelabs.monitor.ui.kit.OverlayHost
import com.coffeelabs.monitor.ui.kit.OverlayLayer
import com.coffeelabs.monitor.ui.kit.ambientBackground
import com.coffeelabs.monitor.ui.kit.pressable
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Motion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor

enum class Route { NONE, CHAT, CLEANER }

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Painel", Ic.pulse),
    Tab("Apps", Ic.grid),
    Tab("Segurança", Ic.shield),
    Tab("Histórico", Ic.chart),
    Tab("Otimizar", Ic.sparkle),
)

/**
 * Casca do app: as 5 abas num pager (deslize ou toque no dock), a esfera do Hélio
 * e as telas que abrem por cima (chat e limpeza).
 *
 * Movimento minimalista:
 * - Toque no dock: "fade-through". A aba atual some rápido (110 ms) e a nova
 *   aparece subindo 10 dp (340 ms). Nada desliza pelas abas do meio.
 * - Deslizar com o dedo: cada aba no seu lugar; a que sai encolhe, desfoca e some.
 * - A pílula do dock acompanha o dedo e, ao soltar, escorrega com mola e estica um pouco.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HubScreen(
    vm: MonitorViewModel,
    onRequestNotifications: () -> Unit,
    onRequestStorage: () -> Unit,
    onRequestCallScreening: () -> Unit = {},
    onRequestContacts: () -> Unit = {},
    onAppLock: (Boolean) -> Unit = {},
    onTouch: (String) -> Unit = {},
    onUpdate: () -> Unit = {},
    onMemUnlock: () -> Unit = {},
    onGhUnlock: () -> Unit = {},
    onFirewall: (String) -> Unit = {},
    onNfc: (String) -> Unit = {},
    onBackup: (String) -> Unit = {},
    onFiles: (String) -> Unit = {},
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val overlay = remember { OverlayHost() }
    val pager = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    // 1 = aba visível; vai a 0 e volta a 1 na troca pelo dock
    val through = remember { Animatable(1f) }
    var navJob by remember { mutableStateOf<Job?>(null) }
    var navTarget by remember { mutableIntStateOf(0) }
    LaunchedEffect(pager.settledPage) { navTarget = pager.settledPage }
    val selected = if (dragged || pager.isScrollInProgress) pager.targetPage else navTarget
    // Só o Hélio à mostra: o chat é a casa do app.
    val home = if (AppMode.HELIO_ONLY) Route.CHAT else Route.NONE
    var route by rememberSaveable { mutableStateOf(home) }
    val thinking by vm.thinking.collectAsState()

    val covered = overlay.visible || route != Route.NONE || AppMode.HELIO_ONLY
    val blur by animateDpAsState(if (covered) 28.dp else 0.dp, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(Motion.ENTER_MS), easing = Motion.Enter), label = "blur")
    val sink by animateFloatAsState(if (covered) 1f else 0f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(Motion.ENTER_MS), easing = Motion.Enter), label = "sink")

    BackHandler(enabled = route != home && !overlay.visible) { route = home }

    fun goTab(i: Int) {
        navTarget = i
        navJob?.cancel()
        navJob = scope.launch {
            if (i == pager.currentPage) {
                through.animateTo(1f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(Motion.ENTER_MS), easing = Motion.Enter))
                return@launch
            }
            through.animateTo(0f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(Motion.EXIT_MS), easing = Motion.Exit))
            pager.scrollToPage(i)
            through.animateTo(1f, tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(Motion.ENTER_MS), easing = Motion.Enter))
        }
    }

    // tela do Android para ativar o bloqueio de tela da trava; na volta o Hélio conta como ficou
    val adminLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { vm.adminResult() }
    // escolher um APK para o Hélio analisar
    val apkPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.analyzeApk(it) } }
    // 1.29.0: relatório do Raio-X por dentro em PDF (vai para onde você escolher)
    val xrayPdf = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri -> uri?.let { vm.writeXrayPdf(it) } }
    // manual/página HTML para o Hélio conferir antes de abrir
    val docPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.analyzeDoc(it) } }
    // localização: só para ler o nome do Wi-Fi e detectar rede clonada
    val locationAsk = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { res -> vm.locationResult(res.values.any { it }) }
    // "Dispositivos próximos": para saber quando um Bluetooth conecta
    val btAsk = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { ok -> vm.bluetoothResult(ok) }
    // firewall: o Android pergunta (uma vez) se o Hélio pode ser a VPN do celular
    val vpnAsk = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { r -> vm.firewallConsent(r.resultCode == android.app.Activity.RESULT_OK) }
    // radar Bluetooth: "Dispositivos próximos" + localização precisa (o Android só entrega os anúncios com as duas)
    val radarAsk = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ -> vm.radarResult(com.coffeelabs.monitor.guard.BtRadar.allowed(ctx)) }
    // óculos: "Dispositivos próximos" e a câmera dos óculos (quem pergunta é o Meta AI); na volta o Hélio refaz o pedido
    val glassesBtAsk = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { ok -> vm.glassesBtResult(ok) }
    val glassesCamContract = remember { com.meta.wearable.dat.core.Wearables.RequestPermissionContract() }
    val glassesCamAsk = androidx.activity.compose.rememberLauncherForActivityResult(glassesCamContract) { res ->
        vm.glassesPermissionResult(res.getOrDefault(com.meta.wearable.dat.core.types.PermissionStatus.Denied) == com.meta.wearable.dat.core.types.PermissionStatus.Granted)
    }
    // o Hélio pediu para tocar nos ajustes: pede a digital/PIN antes
    LaunchedEffect(Unit) { vm.touchRequests.collect { onTouch(it) } }
    // o chat pediu para salvar no Drive (o seu "sim"): a tela leva para a digital antes (MainActivity.approveBackup)
    LaunchedEffect(Unit) { vm.backupRequests.collect { onBackup(it) } }
    val onChatAction: (ChatAction) -> Unit = { a ->
        when (a.kind) {
            ChatAction.Kind.TAB -> if (!AppMode.HELIO_ONLY) {
                route = Route.NONE
                goTab(a.tab)
            }
            ChatAction.Kind.CLEANER -> {
                route = Route.CLEANER
            }
            // 1.101.0: botão de um risco (query = id do achado): na volta o Hélio confere se resolveu
            ChatAction.Kind.FIX -> { vm.watchFix(a.query); Actions.forFix(ctx, a.fix, a.pkg) }
            ChatAction.Kind.BATTERY_USAGE -> Actions.open(ctx, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            ChatAction.Kind.CALLS_ROLE -> onRequestCallScreening()
            // 1.58.0: o Android pergunta se o Hélio vira o App de navegação ("settings" = abre os Apps padrão)
            ChatAction.Kind.LINKS_ROLE -> if (a.query == "settings") com.coffeelabs.monitor.guard.LinkOut.openSettings(ctx) else com.coffeelabs.monitor.guard.LinkOut.requestRole(ctx)
            ChatAction.Kind.CONTACTS -> onRequestContacts()
            ChatAction.Kind.MEASURE -> vm.measureDischarge()
            ChatAction.Kind.OPEN_APP -> a.pkg?.let { vm.openApp(it) }
            ChatAction.Kind.TRUST -> a.pkg?.let { vm.trustApp(it) }
            ChatAction.Kind.DISTRUST -> a.pkg?.let { vm.distrustApp(it) }
            ChatAction.Kind.PANIC -> vm.panic()
            ChatAction.Kind.ASK -> a.query?.let { vm.ask(it) }
            ChatAction.Kind.APPLOCK -> onAppLock(a.query == "on")
            ChatAction.Kind.THEME -> vm.toggleTheme()
            ChatAction.Kind.PICK_APK -> runCatching { apkPicker.launch(arrayOf("application/vnd.android.package-archive")) }
            // 1.20.1: instalar um APK de fora pede a digital (ou o PIN do celular)
            ChatAction.Kind.INSTALL_APK -> ctx.walletActivity()?.let { act ->
                com.coffeelabs.monitor.guard.AppLock.prompt(act, if (a.danger) "Instalar mesmo assim" else "Instalar o APK",
                    onOk = { vm.installPending() }, onFail = { vm.authFailed(it) })
            } ?: vm.authFailed("a tela não abriu a confirmação")
            ChatAction.Kind.TOUCH -> a.query?.let(onTouch)
            ChatAction.Kind.UPDATE -> onUpdate()
            ChatAction.Kind.MEM_UNLOCK -> onMemUnlock()
            // firewall: ligar passa pelo "sim" do Android; devolver internet, encerrar o bloqueio geral e desligar pedem a digital/PIN (MainActivity)
            ChatAction.Kind.FIREWALL -> when (a.query) {
                "on" -> {
                    val ask = com.coffeelabs.monitor.guard.HelioFirewall.consentIntent(ctx)
                    if (ask == null) vm.firewallConsent(true) else runCatching { vpnAsk.launch(ask) }.onFailure { vm.firewallConsent(false) }
                }
                null -> Unit
                else -> a.query?.let(onFirewall)
            }
            // GitHub trancado pela trava: só a digital (MainActivity)
            ChatAction.Kind.GH_UNLOCK -> onGhUnlock()
            ChatAction.Kind.VOICE_PACK -> vm.requestVoicePack()
            ChatAction.Kind.TRAIN_EXPORT -> vm.requestTrainExport()
            // backup no Drive: tudo passa pela digital/PIN antes (MainActivity)
            ChatAction.Kind.DRIVE_CONNECT -> onBackup("connect")
            ChatAction.Kind.BACKUP_PASS -> onBackup("pass")
            ChatAction.Kind.BACKUP_RESTORE -> onBackup("restore")
            ChatAction.Kind.BACKUP_WIPE -> onBackup("wipe")
            // login do dono: mesma confirmação (digital/PIN) e mesma tela do Google
            ChatAction.Kind.GOOGLE_LOGIN -> onBackup("login")
            ChatAction.Kind.GOOGLE_LOGOUT -> onBackup("logout")
            // arquivos: apagar, restaurar e esvaziar a quarentena passam pela digital/PIN (MainActivity)
            ChatAction.Kind.FILES -> a.query?.let(onFiles)
            ChatAction.Kind.PICK_DOC -> runCatching { docPicker.launch(arrayOf("text/html", "application/xhtml+xml", "application/pdf", "text/plain")) }
            ChatAction.Kind.OPEN_DOC -> vm.openDoc()
            ChatAction.Kind.SHARE_DOC -> vm.shareDoc()
            // salvar no Drive: digital (MainActivity), depois a permissão do Google (só os arquivos do Hélio)
            ChatAction.Kind.SAVE_DOC_DRIVE -> onBackup("savedoc")
            ChatAction.Kind.XRAY_PDF -> xrayPdf.launch(vm.xrayFileName() ?: "Helio-por-dentro.pdf")
            ChatAction.Kind.STORAGE -> onRequestStorage()
            ChatAction.Kind.CAM_ADD -> vm.askAddCamera(a.query)
            ChatAction.Kind.CAM_VIEW -> a.query?.let { vm.showCamera(it) }
            ChatAction.Kind.BLUETOOTH -> if (android.os.Build.VERSION.SDK_INT >= 31) btAsk.launch(android.Manifest.permission.BLUETOOTH_CONNECT) else vm.bluetoothResult(true)
            ChatAction.Kind.RADAR -> { vm.radarWant(a.query); radarAsk.launch(com.coffeelabs.monitor.guard.BtRadar.permissions()) }
            // leitor NFC: quem abre o leitor é a tela (MainActivity)
            ChatAction.Kind.NFC -> a.query?.let(onNfc) ?: Unit
            // óculos: registro e atualização abrem o Meta AI; permissões voltam para o Hélio e ele refaz o pedido
            ChatAction.Kind.GLASSES -> {
                val q = a.query.orEmpty()
                val act = ctx.findActivity()
                when {
                    q == "register" -> act?.let { vm.glassesRegister(it) }
                    q == "update" -> act?.let { vm.glassesUpdate(it) }
                    q.startsWith("bt") -> {
                        vm.glassesWant(q.substringAfter(':', ""))
                        if (Build.VERSION.SDK_INT >= 31) glassesBtAsk.launch(android.Manifest.permission.BLUETOOTH_CONNECT) else vm.glassesBtResult(true)
                    }
                    q.startsWith("camera") -> {
                        vm.glassesWant(q.substringAfter(':', ""))
                        runCatching { glassesCamAsk.launch(com.meta.wearable.dat.core.types.Permission.CAMERA) }.onFailure { vm.glassesPermissionResult(false) }
                    }
                    else -> Unit
                }
                Unit
            }
            ChatAction.Kind.LOCATION -> locationAsk.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
            ChatAction.Kind.ADMIN -> runCatching { adminLauncher.launch(com.coffeelabs.monitor.guard.Panic.adminIntent(ctx)) }
            // links: só https, ou a página do roteador da sua rede de casa
            ChatAction.Kind.LINK -> a.url?.takeIf { it.startsWith("https://") || com.coffeelabs.monitor.data.LanLogic.isPrivateUrl(it) }?.let {
                Actions.open(ctx, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)))
            }
        }
    }

    // câmeras: pop-up ao vivo e cadastro (a senha é digitada aqui, nunca na conversa)
    val camView by vm.camView.collectAsState()
    val camAdd by vm.camAdd.collectAsState()
    camView?.let { v -> CameraViewer(v, onPrev = { vm.nextCamera(-1) }, onNext = { vm.nextCamera(1) }, onClose = { vm.closeCamera() }) }
    camAdd?.let { ip -> CameraAddDialog(ip, onCancel = { vm.cancelAddCamera() }, onSave = { n, i, u, pw -> vm.addCamera(n, i, u, pw) }) }
    // senha do backup: digitada aqui, nunca na conversa
    val backupAsk by vm.backupAsk.collectAsState()
    backupAsk?.let { mode ->
        val restore = mode == MonitorViewModel.BackupAsk.RESTORE
        BackupPassDialog(restore, onCancel = { vm.cancelBackupAsk() }, onDone = { pw -> if (restore) vm.restoreBackup(pw) else vm.setBackupPass(pw) })
    }

    CompositionLocalProvider(LocalOverlay provides overlay) {
        Box(
            Modifier
                .fillMaxSize()
                .ambientBackground(p.bg, p.glowA, p.glowB),
        ) {
            // Camada base: abas + dock + esfera. Desfoca e recua quando algo abre por cima.
            // No modo só Hélio ela não é desenhada (o monitor vira backend).
            if (!AppMode.HELIO_ONLY) Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1f - 0.03f * sink
                        scaleY = 1f - 0.03f * sink
                    }
                    .then(if (Build.VERSION.SDK_INT >= 31 && blur > 0.dp) Modifier.blur(blur) else Modifier),
            ) {
                HorizontalPager(
                    state = pager,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // Deslizar: cada aba fica no seu lugar (nada se sobrepõe);
                                // a que sai encolhe um pouco, desfoca e some.
                                val off = (pager.currentPage - page) + pager.currentPageOffsetFraction
                                val a = abs(off).coerceIn(0f, 1f)
                                // Dock: a aba nova sobe 10 dp enquanto aparece.
                                val t = if (page == pager.currentPage) through.value else 1f
                                translationY = (1f - t) * 10.dp.toPx()
                                val s = (1f - 0.05f * a) * (0.985f + 0.015f * t)
                                scaleX = s
                                scaleY = s
                                alpha = (1f - a) * t
                                val r = (a * 24.dp.toPx()) + (1f - t) * 12.dp.toPx()
                                renderEffect = if (Build.VERSION.SDK_INT >= 31 && r > 0.5f) {
                                    BlurEffect(r, r, TileMode.Decal)
                                } else {
                                    null
                                }
                            },
                    ) {
                        when (page) {
                            0 -> DashboardScreen(
                                vm,
                                onRequestNotifications = onRequestNotifications,
                                onOpenTab = ::goTab,
                                onOpenCleaner = { route = Route.CLEANER },
                            )
                            1 -> AppsScreen(vm)
                            2 -> SecurityScreen(vm)
                            3 -> HistoryScreen(vm)
                            else -> ToolsScreen(vm, onOpenCleaner = { route = Route.CLEANER })
                        }
                    }
                }

                // O conteúdo some suavemente atrás do dock, em vez de aparecer por baixo dele.
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, p.bg.copy(alpha = 0.92f), p.bg))),
                )
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 6.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dock(
                        live = { pager.currentPage + pager.currentPageOffsetFraction },
                        dragged = dragged,
                        selected = selected,
                        onSelect = ::goTab,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(2.dp))
                    Orb(diameter = 62.dp, thinking = thinking, onClick = { route = Route.CHAT })
                }
            }

            // Hélio: o chat nasce da esfera dourada (canto inferior direito).
            AnimatedVisibility(
                visible = route == Route.CHAT,
                enter = scaleIn(spring(dampingRatio = 0.86f, stiffness = com.coffeelabs.monitor.ui.kit.AnimSpeed.screenStiff(320f)), initialScale = 0.2f, transformOrigin = TransformOrigin(0.92f, 0.94f)) + fadeIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(220), easing = Motion.Enter)),
                exit = scaleOut(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(240), easing = Motion.Exit), targetScale = 0.2f, transformOrigin = TransformOrigin(0.92f, 0.94f)) + fadeOut(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(200), easing = Motion.Exit)),
            ) {
                ChatScreen(vm, onClose = if (AppMode.HELIO_ONLY) null else ({ route = Route.NONE }), onAction = onChatAction)
            }

            // Limpeza: chega da direita andando só um pouco (1/5 da tela) e aparece.
            AnimatedVisibility(
                visible = route == Route.CLEANER,
                enter = slideInHorizontally(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(Motion.ENTER_MS), easing = Motion.Enter)) { it / 5 } + fadeIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(240), easing = Motion.Enter)),
                exit = slideOutHorizontally(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(200), easing = Motion.Exit)) { it / 5 } + fadeOut(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.screen(180), easing = Motion.Exit)),
            ) {
                CleanerScreen(vm, onBack = { route = home }, onRequestStorage = onRequestStorage)
            }

            // Pop-up inteligente de visitas do GitHub (desce do topo).
            val visit by vm.visitPopup.collectAsState()
            val ctxV = androidx.compose.ui.platform.LocalContext.current
            AnimatedVisibility(
                visible = visit != null,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = androidx.compose.animation.slideInVertically(spring(dampingRatio = 0.82f, stiffness = com.coffeelabs.monitor.ui.kit.AnimSpeed.popStiff(380f))) { -it } + fadeIn(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(220), easing = Motion.Enter)),
                exit = androidx.compose.animation.slideOutVertically(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(220), easing = Motion.Exit)) { -it } + fadeOut(tween(com.coffeelabs.monitor.ui.kit.AnimSpeed.pop(180), easing = Motion.Exit)),
            ) {
                val e = visit ?: return@AnimatedVisibility
                VisitBanner(
                    e,
                    onLock = {
                        Actions.open(ctxV, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(e.mainUrl)))
                        vm.dismissVisit()
                    },
                    onDetails = {
                        vm.dismissVisit()
                        route = Route.CHAT
                        vm.ask(
                            when (e.level) {
                                com.coffeelabs.monitor.github.VisitLevel.SECURITY -> "alertas de seguranca do github ${e.repo}"
                                com.coffeelabs.monitor.github.VisitLevel.CLONE -> "quem baixou o codigo do github ${e.repo}"
                                else -> "visitas do github ${e.repo}"
                            },
                        )
                    },
                    onMute = { vm.muteVisits24h() },
                    onDismiss = { vm.dismissVisit() },
                )
            }

            OverlayLayer(overlay)
        }
    }
}

/**
 * Dock flutuante de vidro. A pílula segue o dedo enquanto você arrasta;
 * no toque ela escorrega com mola até a aba e estica um pouco no caminho.
 */
@Composable
private fun Dock(live: () -> Float, dragged: Boolean, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val pos = remember { Animatable(selected.toFloat()) }
    LaunchedEffect(dragged) {
        if (dragged) snapshotFlow { live() }.collect { pos.snapTo(it) }
    }
    LaunchedEffect(dragged, selected) {
        if (!dragged) pos.animateTo(selected.toFloat(), spring(dampingRatio = 0.82f, stiffness = 420f))
    }
    val position = pos.value
    val frac = position - floor(position)
    // no meio do caminho entre duas abas a pílula fica até 30% mais larga
    val stretch = 1f + 0.3f * (1f - abs(frac - 0.5f) * 2f)
    val shape = RoundedCornerShape(32.dp)
    BoxWithConstraints(
        modifier
            .height(64.dp)
            .softShadow(shape, 22.dp, p.shadow, 0.18f + 0.4f * p.darkness)
            .clip(shape)
            .background(p.dock)
            .border(1.dp, p.highlight.copy(alpha = 0.6f), shape)
            .padding(horizontal = 8.dp),
    ) {
        val slot = maxWidth / tabs.size
        val pill = 48.dp
        Box(
            Modifier
                .offset(x = slot * position + (slot - pill) / 2, y = 8.dp)
                .graphicsLayer { scaleX = stretch }
                .size(pill)
                .clip(RoundedCornerShape(24.dp))
                .background(p.accentSoft),
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, t ->
                val tint by animateColorAsState(if (i == selected) p.accentText else p.muted, tween(240), label = "tab$i")
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .pressable(label = t.label) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(t.icon, contentDescription = t.label, tint = tint, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}
