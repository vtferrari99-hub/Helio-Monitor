package com.coffeelabs.monitor.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.coffeelabs.monitor.SettingsState
import com.coffeelabs.monitor.ui.SettingsMenu.Item
import com.coffeelabs.monitor.ui.kit.AnimSpeed
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.HoleLook
import com.coffeelabs.monitor.ui.kit.Look2
import com.coffeelabs.monitor.ui.kit.PhotoBack
import com.coffeelabs.monitor.ui.kit.ThemeSpeed
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.LookOrderNow
import com.coffeelabs.monitor.ui.theme.Motion
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.ThemeLook
import com.coffeelabs.monitor.ui.theme.ThemeNow
import com.coffeelabs.monitor.ui.theme.Helio
import kotlinx.coroutines.delay

/** O último item aberto no pop-up do Fold (vale enquanto o Hélio está aberto). */
internal object SettingsNav {
    var last by mutableStateOf<String?>(null)
}

/**
 * Configurações do Hélio (1.37.0; refeitas na 2.10.0).
 *
 * - A tela é uma lista de itens em quatro grupos ([SettingsMenu]); tocar num item abre a edição só daquela função.
 *   Embaixo do nome de cada item aparece o valor de agora.
 * - Celular fechado: a tela inteira vira vidro por cima do Hélio; a lista abre a tela do item, com a seta de voltar.
 * - Fold aberto: um pop-up de vidro por cima da tela, no alto, com a lista à esquerda e a edição à direita. O Hélio, a
 *   fala dele e a barra de escrever continuam à vista embaixo. Fecha pelo X ou tocando fora.
 * - Com risco no aparelho, a borda do vidro fica vermelha e aparece "Risco no aparelho" no alto: o alerta não some
 *   atrás das Configurações.
 * - O vidro é uma cópia pequena e desfocada da tela de trás, feita uma vez e refeita só quando o fundo muda
 *   ([GlassBack]); nada é desfocado a cada quadro.
 */
@Composable
fun SettingsDialog(
    ui: SettingsState,
    onClose: () -> Unit,
    onSaveName: (String) -> Unit,
    onCheckDrive: () -> Unit,
    onConnectDrive: () -> Unit,
    pace: KeyboardPace.Pace = KeyboardPace.Pace(),
    onPace: (Int, Int) -> Unit = { _, _ -> },
    /** Um toque no botão de visual (para "Testar a ordem" e para sair da foto ao tirar a imagem). */
    onTheme: () -> Unit = {},
    /** Ir direto para a foto, logo depois de escolher a imagem. */
    onPhotoLook: () -> Unit = {},
) {
    // a janela do Hélio (as Configurações abrem numa janela própria, por cima dela)
    val activity = LocalContext.current.findActivity()
    val look = ThemeNow.look(ThemeNow.goalDark)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val night = ThemeNow.night
        // tela larga (Fold aberto) = pop-up; a mesma medida decide se o relógio do Android aparece
        val wideScreen = LocalConfiguration.current.screenWidthDp >= 600
        // a janela é arrumada uma vez (e de novo só se o Fold abrir ou fechar); a troca de tema muda só a cor dos ícones
        DisposableEffect(view, wideScreen) {
            (view.parent as? DialogWindowProvider)?.window?.let { edgeToEdge(it, view, hideClock = wideScreen) }
            onDispose { }
        }
        LaunchedEffect(view, night) {
            (view.parent as? DialogWindowProvider)?.window?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightStatusBars = !night
                    isAppearanceLightNavigationBars = !night
                }
            }
        }
        DisposableEffect(Unit) { onDispose { GlassBack.clear() } }
        // a cópia desfocada: ao abrir e quando o que está atrás muda (fundo, cores, alerta, foto); de novo ao fim da troca
        LaunchedEffect(look, ColorLook.bar, ColorLook.balloon, ColorLook.lowClosed, Helio.alarm, PhotoBack.image, PhotoBack.dimPercent, Look2.on, HoleLook.style) {
            GlassBack.refresh(activity)
            delay(ThemeSpeed.ms.toLong() + 500L)
            GlassBack.refresh(activity)
        }
        var open by rememberSaveable { mutableStateOf<String?>(null) }
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, tween(AnimSpeed.pop(280), easing = Motion.Enter)) }
        val now = SettingsMenu.Now(
            name = ui.name,
            balloon = ColorLook.balloon.title, bar = ColorLook.bar.title, lowClosed = ColorLook.lowClosed,
            look2 = Look2.on, longIntro = Look2.longIntro, intro = HoleLook.intro,
            fundosOn = LookOrderNow.state.on.size, photo = PhotoBack.has,
            hole = HoleLook.style.label, minimal = MinimalLogic.countText(MinimalLook.on),
            anim = animSummary(),
            keyOpen = KeyboardPace.label(pace.openMs), keyClose = KeyboardPace.label(pace.closeMs),
            driveOn = ui.driveOn,
        )
        val detail: @Composable (Item) -> Unit = { item ->
            SettingsDetail(item, ui, look, onSaveName, onCheckDrive, onConnectDrive, pace, onPace, onTheme, onPhotoLook)
        }
        BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = "Configurações" }) {
            if (maxWidth >= 600.dp) {
                val item = Item.of(open) ?: SettingsMenu.start(SettingsNav.last)
                // o véu: tocar fora fecha
                Box(
                    Modifier.fillMaxSize().graphicsLayer { alpha = enter.value }.background(Color(0x4D030409))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Fechar as configurações", onClick = onClose),
                )
                // a camada que anima ocupa a tela toda: assim a sombra do pop-up não é cortada enquanto ele aparece
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = enter.value
                        translationY = (1f - enter.value) * 16.dp.toPx()
                        val k = 0.97f + 0.03f * enter.value
                        scaleX = k; scaleY = k
                    },
                ) {
                    SettingsPop(
                        Modifier
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                            .padding(top = 28.dp, bottom = 16.dp)
                            .imePadding()
                            .width(minOf(600.dp, this@BoxWithConstraints.maxWidth - 32.dp))
                            .heightIn(max = 508.dp),
                        item, now, onPick = { open = it.id; SettingsNav.last = it.id }, onClose = onClose, detail = detail,
                    )
                }
            } else {
                val item = Item.of(open)
                BackHandler(enabled = item != null) { open = null }
                SettingsSheet(
                    Modifier.fillMaxSize().graphicsLayer { alpha = enter.value },
                    item, now, onPick = { open = it.id; SettingsNav.last = it.id }, onBack = { open = null }, onClose = onClose, detail = detail,
                )
            }
        }
    }
}

/**
 * A janela das Configurações ocupa a tela inteira, por baixo das barras do sistema, como a tela do Hélio: sem o
 * escurecido do Android (o vidro e o véu são desenhados aqui), sem faixa colorida atrás do relógio e da barra de
 * baixo.
 */
private fun edgeToEdge(window: android.view.Window, view: android.view.View, hideClock: Boolean) {
    window.setDimAmount(0f)
    window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    val lp = window.attributes
    if (android.os.Build.VERSION.SDK_INT >= 30) {
        lp.fitInsetsTypes = 0
        lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    } else {
        lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    window.attributes = lp
    @Suppress("DEPRECATION")
    window.addFlags(
        android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
            android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
    )
    @Suppress("DEPRECATION")
    run {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
    }
    window.isStatusBarContrastEnforced = false
    window.isNavigationBarContrastEnforced = false
    androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
        // A tela do Hélio esconde o relógio do Android e desenha o dela. No pop-up essa barra do Hélio continua à vista
        // atrás, então o relógio do Android fica escondido aqui também (senão os dois aparecem um por cima do outro).
        // Com o celular fechado o vidro cobre a tela toda, e o relógio do Android aparece por cima dele.
        systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideClock) hide(androidx.core.view.WindowInsetsCompat.Type.statusBars()) else show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
    }
}

/** Fold aberto: o pop-up de vidro, com a lista limpa à esquerda e a edição à direita. */
@Composable
private fun SettingsPop(modifier: Modifier, item: Item, now: SettingsMenu.Now, onPick: (Item) -> Unit, onClose: () -> Unit, detail: @Composable (Item) -> Unit) {
    val alarm = Helio.alarm
    Column(
        modifier
            .layeredShade(30.dp, 44.dp, 24.dp, 0.85f)
            .glass(30.dp, alarm)
            // toques no vidro não passam para o véu (que fecha)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 22.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Configurações", style = T.title, color = Depth.text, modifier = Modifier.semantics { heading() })
            if (alarm) RiskTag(Modifier.padding(start = 10.dp))
            Spacer(Modifier.weight(1f))
            RoundKey(Ic.close, "Fechar as configurações", flat = true, onClick = onClose)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Depth.text.copy(alpha = 0.08f)))
        Row(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            Column(
                Modifier.width(216.dp).fillMaxHeight().background(Color.Black.copy(alpha = if (ThemeNow.night) 0.16f else 0.04f))
                    .verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SettingsMenu.rows().forEach { row ->
                    when (row) {
                        is SettingsMenu.Row.Head -> GroupLabel(row.group.title, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp))
                        is SettingsMenu.Row.Entry -> {
                            val on = row.item == item
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .then(if (on) Modifier.glassTile(14.dp, picked = true) else Modifier.clip(RoundedCornerShape(14.dp)))
                                    .clickable(role = Role.Tab, onClickLabel = "Abrir ${row.item.title}") { onPick(row.item) }
                                    .semantics { selected = on }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(row.item.title, style = T.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium), color = Depth.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(SettingsMenu.value(row.item, now), style = T.small, color = if (on) Depth.text else Depth.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Depth.text.copy(alpha = 0.08f)))
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 26.dp)) {
                Text(item.title, style = T.title, color = Depth.text, modifier = Modifier.padding(bottom = 12.dp).semantics { heading() })
                DetailFrame(item, detail)
            }
        }
    }
}

/** Celular fechado: a tela inteira em vidro. Sem item aberto, a lista em placas; com item, a edição e a seta de voltar. */
@Composable
private fun SettingsSheet(modifier: Modifier, item: Item?, now: SettingsMenu.Now, onPick: (Item) -> Unit, onBack: () -> Unit, onClose: () -> Unit, detail: @Composable (Item) -> Unit) {
    val alarm = Helio.alarm
    Box(modifier.glass(0.dp, alarm)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item != null) {
                    RoundKey(Ic.back, "Voltar para a lista", onClick = onBack)
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    if (item != null) GroupLabel(item.group.title, Modifier)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item?.title ?: "Configurações", style = T.title, color = Depth.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
                        if (alarm) RiskTag(Modifier.padding(start = 10.dp))
                    }
                }
                if (item == null) RoundKey(Ic.close, "Fechar as configurações", onClick = onClose)
            }
            if (item == null) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsMenu.rows().forEach { row ->
                        when (row) {
                            is SettingsMenu.Row.Head -> GroupLabel(row.group.title, Modifier.padding(start = 6.dp, top = 10.dp))
                            is SettingsMenu.Row.Entry -> Row(
                                Modifier.fillMaxWidth().heightIn(min = 60.dp).glassTile(18.dp)
                                    .clickable(role = Role.Button, onClickLabel = "Abrir ${row.item.title}") { onPick(row.item) }
                                    .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(Helio.glow.copy(alpha = 0.26f)), contentAlignment = Alignment.Center) {
                                    Icon(itemIcon(row.item), null, tint = Depth.text, modifier = Modifier.size(19.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(row.item.title, style = T.bodyStrong, color = Depth.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(SettingsMenu.value(row.item, now), style = T.small, color = Depth.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Ic.chevron, null, tint = Depth.muted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp)) {
                    DetailFrame(item, detail)
                }
            }
        }
    }
}

/** A edição de um item: entra deslizando um pouco, no tempo das telas. */
@Composable
private fun DetailFrame(item: Item, detail: @Composable (Item) -> Unit) {
    key(item) {
        val k = remember { Animatable(0f) }
        LaunchedEffect(Unit) { k.animateTo(1f, tween(AnimSpeed.screen(220), easing = Motion.Enter)) }
        Column(
            Modifier.fillMaxWidth().graphicsLayer { alpha = k.value; translationX = (1f - k.value) * 14.dp.toPx() },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { detail(item) }
    }
}

/** O conteúdo de cada item: as mesmas peças de antes, cada uma na sua tela. */
@Composable
private fun SettingsDetail(
    item: Item, ui: SettingsState, look: ThemeLook,
    onSaveName: (String) -> Unit, onCheckDrive: () -> Unit, onConnectDrive: () -> Unit,
    pace: KeyboardPace.Pace, onPace: (Int, Int) -> Unit, onTheme: () -> Unit, onPhotoLook: () -> Unit,
) {
    when (item) {
        Item.NAME -> NameSettings(ui, onSaveName)
        Item.BALLOONS -> BalloonSettings()
        Item.BAR -> BarSettings()
        Item.PLACE -> HelioPlaceSettings()
        Item.LOOK2 -> Look2Settings()
        Item.FUNDOS -> FundosBody(look, onTheme, onPhotoLook, Depth.text, Depth.muted)
        Item.HOLE -> HoleSettings()
        Item.MINIMAL -> MinimalSettings()
        Item.INTROS -> IntroSettings()
        Item.ANIM -> AnimSpeedSettings()
        Item.KEYBOARD -> KeyboardPaceEditor(pace, onPace)
        Item.DRIVE -> DriveSettings(ui, onCheckDrive, onConnectDrive)
    }
}

private fun itemIcon(item: Item): ImageVector = when (item) {
    Item.NAME -> Ic.pen
    Item.BALLOONS -> Ic.chats
    Item.BAR -> Ic.palette
    Item.PLACE -> Ic.down
    Item.LOOK2 -> Ic.sparkle
    Item.FUNDOS -> Ic.image
    Item.HOLE -> Ic.blackHole
    Item.MINIMAL -> Ic.eyeOff
    Item.INTROS -> Ic.play
    Item.ANIM -> Ic.pulse
    Item.KEYBOARD -> Ic.sliders
    Item.DRIVE -> Ic.storage
}

@Composable
private fun GroupLabel(text: String, modifier: Modifier) {
    Text(text.uppercase(), style = T.label, color = Depth.muted, modifier = modifier.semantics { heading() })
}

/** "Risco no aparelho": com a borda vermelha do vidro, o alerta continua à vista (e não depende só da cor). */
@Composable
private fun RiskTag(modifier: Modifier) {
    Text(
        "Risco no aparelho", style = T.tiny, color = Color.White,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Color(0xFFC62828)).padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

/** Botão redondo de 44 dp (fechar, voltar). [flat] = sem placa (no alto do pop-up). */
@Composable
private fun RoundKey(icon: ImageVector, label: String, flat: Boolean = false, size: Dp = 44.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size)
            .then(if (flat) Modifier.clip(CircleShape) else Modifier.glassTile(size / 2))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (flat) Depth.muted else Depth.text, modifier = Modifier.size(18.dp))
    }
}
