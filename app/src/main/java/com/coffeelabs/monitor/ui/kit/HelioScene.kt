package com.coffeelabs.monitor.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.data.RadarBlip
import com.coffeelabs.monitor.data.RadarLogic
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.ThemeNow
import com.coffeelabs.monitor.ui.theme.Helio
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.cos
import kotlin.math.sin

/**
 * O que o detector do chat Campo está lendo agora, para o fundo reagir: [intensity] (0..1, a barra) e [level]
 * (0 normal, 1 perto, 2 ímã forte). Só a tela do Campo escreve aqui.
 */
object FieldLive {
    var intensity by mutableFloatStateOf(0f)
    var level by mutableIntStateOf(0)
}

/** Para onde o celular aponta agora (graus a partir do norte), para o radar girar com ele. null = sem bússola ligada. */
object HeadingLive {
    var azimuth by mutableStateOf<Float?>(null)
}

private val FieldCalm = Color(0xFF5AA9FF)
private val FieldNear = Color(0xFFFFB347)
private val FieldStrong = Color(0xFFFF5A5F)

fun fieldColor(level: Int): Color = when (level) { 0 -> FieldCalm; 1 -> FieldNear; else -> FieldStrong }

// cores da cena: (claro, escuro) — misturadas pelo tema atual
private val SceneBgLight = Color(0xFFF1F7FF)
// 1.36.0, dia claro e aberto: céu azul que clareia até o horizonte, sol e nuvens
// 1.53.0: céu de dia limpo, azul de verdade no alto e clareando só perto do horizonte (antes ia até quase branco)
private val DayTop = Color(0xFF2465C4)
private val DayMid = Color(0xFF4A8FE3)
private val DayLow = Color(0xFF9CC8F5)
// 1.41.0: de dia, o chão é cinza-escuro
private val DayFloorTop = Color(0xFF3C4149)
private val DayFloorLow = Color(0xFF1C1F24)
private val DayFloorGrid = Color(0xFFAEB7C4)
private val SunCore = Color(0xFFFFFBEA)
private val SunGlow = Color(0xFFFFE9A8)
// 1.36.0, anoitecer: do roxo escuro lá em cima ao laranja no horizonte, com o sol se pondo
private val DuskBg = Color(0xFF0E0812)
private val DuskTop = Color(0xFF17122E)
private val DuskHigh = Color(0xFF3A1F4F)
private val DuskRose = Color(0xFF8A3550)
private val DuskOrange = Color(0xFFE8693A)
private val DuskGold = Color(0xFFFFB25E)
private val DuskGrid = Color(0xFFFF9A55)
private val DuskSky = Color(0xFF2A1B4A)
private val SceneBgDark = Color(0xFF050914)
private val SkyLight = Color(0xFFBCD6FF)
private val SkyDark = Color(0xFF12346E)
private val GridLight = Color(0xFF3D7BE0)
private val GridDark = Color(0xFF5B9BFF)
// nuvens da tempestade (chat Storm): cinza-azulado no tema claro, quase preto no escuro
private val CloudLight = Color(0xFF6F82A8)
private val CloudDark = Color(0xFF02040B)

// fogo do chat Firewall: do miolo (amarelo) para a ponta (vermelho)
private val FlameOrange = Color(0xFFFF8A2B)
private val FlameYellow = Color(0xFFFFD45C)
// ambiente quente: fundo de brasa, céu alaranjado e chão em laranja (claro, escuro)
private val FireBgLight = Color(0xFFFFF0E4)
private val FireBgDark = Color(0xFF160703)
private val FireSkyLight = Color(0xFFFFC79A)
private val FireSkyDark = Color(0xFF7A2A0C)
private val FireGridLight = Color(0xFFE0661F)
private val FireGridDark = Color(0xFFFF8A3D)

// cofre do chat Storage: ambiente frio em verde-água (claro, escuro)
private val VaultBgLight = Color(0xFFE6F7F5)
private val VaultBgDark = Color(0xFF03100F)
private val VaultSkyLight = Color(0xFFA6E3DC)
private val VaultSkyDark = Color(0xFF0B4A47)
private val VaultGridLight = Color(0xFF149C90)
private val VaultGridDark = Color(0xFF35D6C6)
// torres de dados: corpo, contorno e luzinha (claro, escuro)
private val VaultBodyLight = Color(0xFF8FD8D0)
private val VaultBodyDark = Color(0xFF0E3B38)
private val VaultEdgeLight = Color(0xFF0E8F84)
private val VaultEdgeDark = Color(0xFF3FD9C9)
private val VaultLedLight = Color(0xFF0B7A70)
private val VaultLedDark = Color(0xFF9CFFF1)

/** Como o fundo se veste conforme o chat: grade (padrão), ondas de Wi-Fi (Casa), radar (Segurança), tempestade (Storm), sol vigiando no calor (Firewall), cofre de dados (Storage) ou linhas de campo (Campo). */
enum class SceneKind {
    GRID, WIFI, RADAR, STORM, FIRE, VAULT, FIELD, LATTICE, CIRCUIT;

    companion object {
        fun of(roomId: String?): SceneKind = when (roomId) {
            "casa" -> WIFI
            "seguranca" -> RADAR
            "storm" -> STORM
            "firewall" -> FIRE
            "storage" -> VAULT
            "campo" -> FIELD
            "wallet" -> LATTICE
            // 1.71.0: o BTC veste o cofre dourado da Wallet
            "btc" -> LATTICE
            "usbc" -> CIRCUIT
            else -> GRID
        }
    }
}

/**
 * O ambiente 3D do Hélio: céu azul-escuro, horizonte iluminado, chão em grade
 * com perspectiva que desliza na sua direção e faíscas subindo.
 * [kind] troca o clima do fundo (com transição suave); [origin] diz onde a esfera está na tela,
 * para as ondas e o radar saírem dela (e para o raio do Storm cair nela de vez em quando). Tamanhos em dp, para ficar igual em qualquer celular.
 * [blips] = o que o radar Bluetooth encontrou: cada um vira um ponto fixo (os átomos do Hélio param ali), que acende quando o feixe passa.
 * [parallax] (1.35.0, chat inicial em conversa) = fundo 2.5D: o horizonte desce e as camadas (estrelas, chão, poeira de luz)
 * deslizam de lado em velocidades diferentes, como se a câmera andasse devagar.
 * [dayFloor] (1.41.0) = no tema do dia, o chão fica cinza-escuro sob o céu azul. Só nas telas de conversa: as abas e a tela
 * de bloqueio têm textos soltos em cima do chão, que deixariam de ler.
 */
@Composable
fun HelioScene(modifier: Modifier = Modifier, kind: SceneKind = SceneKind.GRID, origin: () -> Offset = { Offset.Unspecified }, blips: List<RadarBlip> = emptyList(), parallax: Boolean = false, dayFloor: Boolean = false) {
    val inf = rememberInfiniteTransition(label = "cena")
    val travel by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((5000 * Helio.pace).toInt(), easing = LinearEasing)), label = "chao")
    val rise by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((9000 * Helio.pace).toInt(), easing = LinearEasing)), label = "faiscas")
    val wave by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((6500 * Helio.pace).toInt(), easing = LinearEasing)), label = "ondas")
    val sweep by inf.animateFloat(0f, 360f, infiniteRepeatable(tween((7000 * Helio.pace).toInt(), easing = LinearEasing)), label = "radar")
    // fundo 2.5D: [par] = quanto dele está na tela; [swayPhase] = o vai e vem lento da câmera (em laço, sem tranco)
    val par by animateFloatAsState(if (parallax) 1f else 0f, tween(700), label = "paralaxe")
    val swayPhase by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((26000 * Helio.pace).toInt(), easing = LinearEasing)), label = "camera")
    // fundo "Espaço" (escolhido nas configurações; refeito na 1.41.0). As camadas dele ficam guardadas em imagens e só deslizam.
    val spaceSky = remember { SpaceSky() }
    // 1.52.0: o espaço chega e sai no mesmo ritmo das cores do tema (o seletor único troca os dois juntos)
    val spaceOn by animateFloatAsState(
        if (SceneStyle.space) 1f else 0f,
        tween(ThemeSpeed.ms.coerceAtLeast(1), easing = androidx.compose.animation.core.CubicBezierEasing(0.455f, 0.03f, 0.515f, 0.955f)),
        label = "espaco",
    )
    // 1.80.0: noite chuvosa (chega e sai no ritmo das cores do tema, como o espaço)
    val rainOn by animateFloatAsState(
        if (SceneStyle.rain) 1f else 0f,
        tween(ThemeSpeed.ms.coerceAtLeast(1), easing = androidx.compose.animation.core.CubicBezierEasing(0.455f, 0.03f, 0.515f, 0.955f)),
        label = "chuva",
    )
    val fall by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "gotas")
    // 1.87.0: buraco negro (chega e sai no ritmo escolhido nas Configurações, como os outros fundos)
    val holeOn by animateFloatAsState(
        if (SceneStyle.hole) 1f else 0f,
        tween(ThemeSpeed.ms.coerceAtLeast(1), easing = androidx.compose.animation.core.CubicBezierEasing(0.455f, 0.03f, 0.515f, 0.955f)),
        label = "buraco",
    )
    // 2.10.0: a sua foto (Configurações → Fundos) chega e sai no ritmo da troca de fundo; no alerta ela some
    val photoOn = animateFloatAsState(if (SceneStyle.photo) 1f else 0f, tween(ThemeSpeed.ms.coerceAtLeast(1)), label = "foto")
    val photoCalm = animateFloatAsState(if (Helio.alarm) 0f else 1f, tween(900), label = "fotoAlerta")
    // no alerta o disco e a esfera ficam vermelhos (se a chave estiver ligada)
    val holeAlert by animateFloatAsState(if (Helio.alarm && HoleLook.alertRed) 1f else 0f, tween(900), label = "buracoAlerta")
    val holeSky = holeOn > 0.01f && kind !in setOf(SceneKind.STORM, SceneKind.FIRE, SceneKind.VAULT, SceneKind.LATTICE)
    // 2.6.0: o tamanho da cena de verdade (com a lista ao lado, ela não ocupa a tela toda)
    val area = remember { IntArray(2) }
    val holeImg by rememberHoleFrames(holeSky, area, HoleLook.style.mode, holeAlert, HoleLook.orbit, Helio.glow)
    val rainBolts = remember { mutableStateOf<List<Bolt>>(emptyList()) }
    val rainFlash = remember { Animatable(0f) }
    val rainRumble = remember { Animatable(0f) }
    val rainGlowX = remember { floatArrayOf(0.5f) }
    val floorDay by animateFloatAsState(if (dayFloor) 1f else 0f, tween(700), label = "chaoDia")
    // nuvens do dia: atravessam o céu bem devagar (em laço)
    val drift by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((90000 * Helio.pace).toInt(), easing = LinearEasing)), label = "nuvens")
    // quanto de cada clima está na tela (0..1): troca de chat faz um derreter no outro
    val wifi by animateFloatAsState(if (kind == SceneKind.WIFI) 1f else 0f, tween(700), label = "wifi")
    val radar by animateFloatAsState(if (kind == SceneKind.RADAR) 1f else 0f, tween(700), label = "radarMix")
    val storm by animateFloatAsState(if (kind == SceneKind.STORM) 1f else 0f, tween(700), label = "stormMix")
    // chat Firewall: o ambiente esquenta e as chamas sobem no horizonte ([blaze] = tempo das labaredas, em laço)
    val fire by animateFloatAsState(if (kind == SceneKind.FIRE) 1f else 0f, tween(700), label = "fogoMix")
    val blaze by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((5200 * Helio.pace).toInt(), easing = LinearEasing)), label = "fogo")
    // 1.58.0: o sol do Firewall vigia: o olhar vai e volta pelo chão ([look]); a imagem do sol é guardada e refeita a cada quadro
    val look by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((16000 * Helio.pace).toInt(), easing = LinearEasing)), label = "olharSol")
    val sunBuf = remember { SunBuffer() }
    // 2.3.0: o Firewall virou a Terra vista do espaço (imagens lidas só quando o Firewall aparece). No Fold aberto, a Terra
    // inteira na hora de agora; ao abrir o Fold, a tela fechada cresce e a câmera se afasta ([fwUnfold] 0..1).
    val spaceFw by rememberSpaceFw(kind == SceneKind.FIRE || fire > 0.01f)
    val fwConf = androidx.compose.ui.platform.LocalConfiguration.current
    // 2.6.0: com a lista ao lado, o chat tem a largura de um celular: vale o fundo da tela fechada
    val fwWide = !com.coffeelabs.monitor.ui.LocalSide.current && SpaceFwLogic.wide(fwConf.screenWidthDp.toFloat(), fwConf.screenHeightDp.toFloat())
    val fwUnfold = remember { Animatable(1f) }
    androidx.compose.runtime.SideEffect { com.coffeelabs.monitor.ui.FoldMemory.firewall = kind == SceneKind.FIRE }
    LaunchedEffect(fwWide) {
        if (SpaceFwFold.opened(fwWide) && kind == SceneKind.FIRE) {
            fwUnfold.snapTo(0f)
            fwUnfold.animateTo(1f, tween(SpaceFwLogic.UNFOLD_MS))
        } else fwUnfold.snapTo(1f)
    }
    // chat Storage: o ambiente esfria e as torres de dados aparecem no horizonte ([feed] = tempo dos dados caindo nelas, em laço)
    val vault by animateFloatAsState(if (kind == SceneKind.VAULT) 1f else 0f, tween(700), label = "cofreMix")
    val feed by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((6400 * Helio.pace).toInt(), easing = LinearEasing)), label = "dados")
    // chat Campo: linhas de campo de um ímã em volta do Hélio, mais fortes conforme a leitura ([flow] = o brilho correndo nelas)
    val field by animateFloatAsState(if (kind == SceneKind.FIELD) 1f else 0f, tween(700), label = "campoMix")
    val flow by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((4200 * Helio.pace).toInt(), easing = LinearEasing)), label = "campo")
    val fieldPower by animateFloatAsState(FieldLive.intensity, tween(260), label = "campoForca")
    // chat Wallet (1.1.0): cofre escuro com uma malha de cristal dourada no fundo ([shine] = o brilho correndo pelos nós)
    val lattice by animateFloatAsState(if (kind == SceneKind.LATTICE) 1f else 0f, tween(700), label = "malhaMix")
    val shine by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((7600 * Helio.pace).toInt(), easing = LinearEasing)), label = "malha")
    // chat USBc (1.70.0): trilhas de circuito no céu com pulsos de dados correndo nelas ([pulse] = o caminho dos pulsos, em laço)
    val circuit by animateFloatAsState(if (kind == SceneKind.CIRCUIT) 1f else 0f, tween(700), label = "circuitoMix")
    val pulse by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((3800 * Helio.pace).toInt(), easing = LinearEasing)), label = "circuito")
    // pontos do radar: aparecem e somem suaves. A última lista fica guardada só para o sumiço não ser um corte seco.
    val blipMix by animateFloatAsState(if (blips.isNotEmpty()) 1f else 0f, tween(700), label = "pontos")
    val shownBlips = remember { arrayOf(emptyList<RadarBlip>()) }
    if (blips.isNotEmpty()) shownBlips[0] = blips
    // chat Storm: relâmpagos em horas sorteadas. [bolts] = os raios que estão na tela (até três juntos); [flash] = brilho deles (1 → 0).
    // O laço só existe enquanto o Storm está aberto: fora dele não gasta nada.
    val bolts = remember { mutableStateOf<List<Bolt>>(emptyList()) }
    val flash = remember { Animatable(0f) }
    // onde a esfera está, em frações da tela (de vez em quando o raio cai nela). Não é estado: só o sorteio lê.
    val helioAt = remember { FloatArray(2) { Float.NaN } }
    LaunchedEffect(kind) {
        bolts.value = emptyList()
        flash.snapTo(0f)
        if (kind != SceneKind.STORM) return@LaunchedEffect
        val rnd = kotlin.random.Random(System.nanoTime())
        while (true) {
            delay(StormSky.nextGapMs(rnd, Helio.pace))
            // de um a três raios juntos; de vez em quando um cai no Hélio, os outros no horizonte
            bolts.value = StormSky.strike(rnd, if (helioAt[0].isNaN()) null else helioAt[0] to helioAt[1])
            // acende de uma vez, treme (às vezes pisca de novo) e apaga devagar
            flash.snapTo(1f)
            flash.animateTo(0.45f, tween(110))
            if (rnd.nextBoolean()) flash.snapTo(0.85f)
            flash.animateTo(0f, tween(480))
            bolts.value = emptyList()
        }
    }
    // 1.80.0: relâmpagos e trovões da noite chuvosa. Só roda com a chuva escolhida e fora dos chats com cenário próprio.
    val rainSky = SceneStyle.rain && kind !in setOf(SceneKind.STORM, SceneKind.FIRE, SceneKind.VAULT, SceneKind.LATTICE)
    LaunchedEffect(rainSky) {
        rainBolts.value = emptyList()
        rainFlash.snapTo(0f)
        rainRumble.snapTo(0f)
        if (!rainSky) return@LaunchedEffect
        val rnd = kotlin.random.Random(System.nanoTime())
        while (true) {
            delay(RainNight.gapMs(rnd))
            // um raio (às vezes dois), caindo no horizonte, longe do Hélio
            val n = if (rnd.nextInt(4) == 0) 2 else 1
            val list = List(n) { StormSky.bolt(rnd) }
            rainGlowX[0] = list.first().main.first().first
            rainBolts.value = list
            rainFlash.snapTo(1f)
            rainFlash.animateTo(0.35f, tween(120))
            if (rnd.nextBoolean()) rainFlash.snapTo(0.8f)
            rainFlash.animateTo(0f, tween(520))
            rainBolts.value = emptyList()
            // o trovão vem depois, conforme a distância, e a nuvem treme
            delay(RainNight.thunderMs(rnd))
            rainRumble.snapTo(0f)
            rainRumble.animateTo(1f, tween(1100, easing = LinearEasing))
            rainRumble.snapTo(0f)
        }
    }
    val d = LocalPalette.current.darkness
    // 2.0.0: o céu do visual 2.0, desenhado na placa de vídeo. Os chats com cenário próprio continuam com o deles.
    val skyKind = if (Look2.on) Look2Logic.sky(ThemeNow.goalDark, ThemeNow.dusk, SceneStyle.space, SceneStyle.rain, SceneStyle.hole) else null
    val ownScene = kind in setOf(SceneKind.STORM, SceneKind.FIRE, SceneKind.VAULT, SceneKind.LATTICE)
    val skyAlert by animateFloatAsState(if (Helio.alarm) 1f else 0f, tween(900), label = "ceuAlerta")
    val sky2 = rememberSky(skyKind, Look2.on && !ownScene, skyAlert, { Parallax25.sway(swayPhase) * 14f }, origin)
    // em alerta, a cena inteira fica vermelha
    val red = Helio.alarm
    // 1.36.0: anoitecer (0..1). Em alerta o vermelho vence: nada de pôr do sol.
    val dusk = if (red) 0f else LocalPalette.current.dusk
    val bgBase = lerp(lerp(if (red) Color(0xFFFFECEC) else SceneBgLight, if (red) Color(0xFF14050A) else SceneBgDark, d), DuskBg, dusk)
    val skyBase = lerp(lerp(if (red) Color(0xFFFFC2C2) else SkyLight, if (red) Color(0xFF6B1420) else SkyDark, d), DuskSky, dusk)
    val gridBase = lerp(lerp(if (red) Color(0xFFE04848) else GridLight, if (red) Color(0xFFFF5B5B) else GridDark, d), DuskGrid, dusk)
    // no chat Firewall as cores derretem para o quente
    // e no chat Storage, para o frio (uma troca de chat nunca mistura os dois: um sai enquanto o outro entra)
    val bg = lerp(lerp(bgBase, lerp(FireBgLight, FireBgDark, d), fire), lerp(VaultBgLight, VaultBgDark, d), vault)
    val sky = lerp(lerp(skyBase, lerp(FireSkyLight, FireSkyDark, d), fire), lerp(VaultSkyLight, VaultSkyDark, d), vault)
    val grid = lerp(lerp(gridBase, lerp(FireGridLight, FireGridDark, d), fire), lerp(VaultGridLight, VaultGridDark, d), vault)
    // traço das ondas e do radar: claro no tema escuro, azul firme no tema claro (para aparecer nos dois)
    val line = lerp(grid, Helio.light, d)
    val cloud = lerp(CloudLight, CloudDark, d)
    Canvas(
        modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // no chat em conversa o horizonte fica mais embaixo: as falas ocupam o meio da tela
        val horizon = size.height * (0.47f + 0.22f * par)
        // 1.36.0: céu do dia (claro e aberto) e céu do anoitecer (alaranjado). Fogo, cofre e tempestade têm o céu deles.
        val plain = (1f - maxOf(fire, vault, storm)).coerceIn(0f, 1f)
        // 1.37.0: quanto do fundo "Espaço" aparece (só à noite, fora dos cenários próprios e do alerta)
        val space = Backdrop.mix(spaceOn, d, dusk, maxOf(fire, vault, storm, lattice), red)
        // 1.80.0: quanto da noite chuvosa aparece (mesmas regras do espaço)
        val rain = Backdrop.mix(rainOn, d, dusk, maxOf(fire, vault, storm, lattice), red)
        // a câmera balança no chat em conversa e sempre que o espaço está na tela
        // 1.58.0: no Firewall também, para o sol, as colinas e o chão ficarem em camadas (2,5D)
        val sway = Parallax25.sway(swayPhase) * maxOf(par, space, fire, rain)
        // 1.96.0: a Lua (noite com grade e noite chuvosa); some no dia, no anoitecer, no espaço, no buraco negro e no alerta
        val holeMix = BlackHoleLogic.mix(holeOn, d, dusk, maxOf(fire, vault, storm, lattice), red, HoleLook.alertRed)
        val (moonGrid, moonWet) = MoonLogic.mix(
            d, dusk, plain, space, rain, holeMix,
            maxOf(wifi, radar, field, lattice, circuit), red,
        )
        // 2.0.0: quanto do céu novo aparece; cobrindo tudo, o de antes nem é desenhado
        sky2.wide = size.width.toInt(); sky2.tall = size.height.toInt()
        area[0] = sky2.wide; area[1] = sky2.tall
        val skyA = if (Look2.on && (sky2.now != null || (skyKind != null && !sky2.failed))) (1f - maxOf(fire, vault, storm, lattice)).coerceIn(0f, 1f) else 0f
        val covered = skyA > 0.99f
        val day = if (red) 0f else (1f - d) * plain
        val eve = dusk * plain
        if (!covered) {
        if (day > 0.01f) drawDaySky(horizon, day, drift)
        if (eve > 0.01f) drawDuskSky(horizon, eve)
        // céu e brilho do horizonte (de dia e no anoitecer o céu novo já faz esse papel)
        drawRect(Brush.radialGradient(listOf(sky.copy(alpha = 1f - maxOf(day, 0.75f * eve)), Color.Transparent), center = Offset(size.width / 2f, -size.height * 0.05f), radius = size.height * 0.6f))
        val band = 22.dp.toPx()
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, lerp(Helio.glow, DuskGold, eve).copy(alpha = 0.33f), Color.Transparent), startY = horizon - band, endY = horizon + band),
            topLeft = Offset(0f, horizon - band),
            size = Size(size.width, band * 2f),
        )
        drawLine(
            Brush.horizontalGradient(listOf(Color.Transparent, Helio.light.copy(alpha = 0.75f), Color.Transparent)),
            Offset(0f, horizon),
            Offset(size.width, horizon),
            strokeWidth = 0.8.dp.toPx(),
        )
        // 1.0.0: profundidade — estrelas bem ao fundo (tema escuro), o chão some na névoa do horizonte e um halo atrás do Hélio
        translate(left = Parallax25.shift(Parallax25.Layer.STARS, sway).dp.toPx()) {
            drawStars(horizon, if (com.coffeelabs.monitor.ui.MinimalLook.has(com.coffeelabs.monitor.ui.MinimalLogic.Part.CALM)) 0f else rise, d * (1f - 0.7f * fire) * (1f - 0.8f * storm) * (1f - 0.55f * dusk) * (1f - rain))
        }
        if (moonGrid > 0.01f) {
            drawMoonSky(moonGrid, wet = false)
            drawMoonDisc(moonGrid, if (com.coffeelabs.monitor.ui.MinimalLook.has(com.coffeelabs.monitor.ui.MinimalLogic.Part.CALM)) 0.25f else rise, wet = false)
        }
        // com ondas, radar ou tempestade na tela, o chão fica mais discreto
        val special = maxOf(wifi, radar, storm * 0.5f, fire * 0.35f, vault * 0.35f, field * 0.6f, lattice * 0.55f, circuit * 0.5f)
        // 1.41.0, dia: chão cinza-escuro sob o céu azul (a grade fica em cinza claro)
        val gray = day * floorDay
        if (gray > 0.01f) drawRect(
            Brush.verticalGradient(listOf(DayFloorTop.copy(alpha = gray), DayFloorLow.copy(alpha = gray)), startY = horizon, endY = size.height),
            topLeft = Offset(0f, horizon), size = Size(size.width, size.height - horizon),
        )
        // 1.97.1 (minimalista): à noite, sem o chão quadriculado
        val noFloor = com.coffeelabs.monitor.ui.MinimalLook.has(com.coffeelabs.monitor.ui.MinimalLogic.Part.NO_FLOOR) && d > 0.5f && day < 0.5f
        val calm = com.coffeelabs.monitor.ui.MinimalLook.has(com.coffeelabs.monitor.ui.MinimalLogic.Part.CALM)
        if (space < 0.99f && !noFloor) drawFloor(horizon, travel, lerp(grid, DayFloorGrid, gray), 1f - 0.6f * special, Parallax25.shift(Parallax25.Layer.FLOOR, sway).dp.toPx())
        // de dia, com o chão cinza, a névoa do horizonte fica fina (senão o chão voltaria a ficar branco lá no fundo)
        drawHaze(horizon, lerp(bg, DayFloorTop, gray * 0.75f))
        if (moonGrid > 0.01f && space < 0.99f) drawMoonFloor(moonGrid * (1f - 0.6f * special), horizon, if (calm) 0f else travel, wet = false)
        // anoitecer: o chão perto do horizonte pega o reflexo alaranjado do céu
        if (eve > 0.01f) {
            val glowH = 70.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(DuskOrange.copy(alpha = 0.30f * eve), Color.Transparent), startY = horizon, endY = horizon + glowH), topLeft = Offset(0f, horizon), size = Size(size.width, glowH))
        }
        // fundo "Espaço": cobre o horizonte e o chão; o Hélio, as ondas e o radar continuam por cima
        if (space > 0.01f) with(spaceSky) { drawSpace(space, sway, rise) }
        // 1.80.0: noite chuvosa: estrelas em camadas entre as nuvens, chuva em três profundidades, raios e trovões
        if (rain > 0.01f) {
            drawRainNight(rain, horizon, sway, fall, drift, rise, rainFlash.value, rainGlowX[0], rainRumble.value, rainBolts.value, moon = moonWet)
            if (moonWet > 0.01f) drawMoonFloor(moonWet, horizon, if (com.coffeelabs.monitor.ui.MinimalLook.has(com.coffeelabs.monitor.ui.MinimalLogic.Part.CALM)) 0f else travel, wet = true)
        }
        }
        if (skyA > 0.01f) { if (sky2.now != null) drawSky(sky2, skyA, SkyReveal.origin) else if (skyKind != null) drawSkyWait(skyKind, skyA) }
        // 1.87.0: buraco negro em 3D (quadros feitos na placa de vídeo, fora da tela); sem eles, o desenho simples
        val hole = holeMix
        if (hole > 0.01f) {
            val img = holeImg
            if (img != null) drawHole(img, hole) else drawHoleFallback(hole, sweep / 360f, holeAlert, HoleLook.style.mode, HoleLook.orbit)
        }
        // 2.10.0: a sua foto cobre o céu (some nos chats com cenário próprio e no alerta: o vermelho vence)
        val photo = PhotoBack.image
        if (photo != null) {
            val photoMix = PhotoLogic.mix(photoOn.value, maxOf(fire, vault, storm, lattice), photoCalm.value)
            if (photoMix > 0.01f) drawPhotoBack(photo, photoMix, PhotoBack.dim)
        }
        val fwArt = spaceFw
        if (fire > 0.01f && fwArt != null) drawSpaceFirewall(fwArt, fire, fwWide, fwUnfold.value, look, drift, System.currentTimeMillis())
        val o = origin().takeIf { it.isSpecified } ?: Offset(size.width / 2f, size.height * 0.30f)
        // 1.97.1 (minimalista): sem halo atrás do Hélio e sem bordas escuras
        if (!com.coffeelabs.monitor.ui.MinimalLook.has(com.coffeelabs.monitor.ui.MinimalLogic.Part.NO_EDGES)) drawBackHalo(o, lerp(Helio.glow, FlameOrange, fire), d)
        if (!covered) drawMoonRim(maxOf(moonGrid, moonWet * 0.6f), o)
        if (size.width > 0f && size.height > 0f) { helioAt[0] = o.x / size.width; helioAt[1] = o.y / size.height }
        if (wifi > 0.01f) drawWifi(o, wave, line, wifi)
        if (radar > 0.01f) {
            drawRadar(o, sweep, line, radar)
            if (blipMix > 0.01f) drawBlips(o, sweep, radar * blipMix, shownBlips[0])
        }
        if (storm > 0.01f) drawStorm(horizon, cloud, line, bolts.value, flash.value, storm, d)
        if (fire > 0.01f && fwArt == null) drawSunWatch(
            horizon, blaze, drift, look, fire, d,
            far = Parallax25.shift(Parallax25.Layer.HAZE, sway).dp.toPx(), near = Parallax25.shift(Parallax25.Layer.CLOUDS, sway).dp.toPx(), buffer = sunBuf,
        )
        if (vault > 0.01f) drawVault(horizon, feed, vault, d)
        if (lattice > 0.01f) drawLattice(horizon, shine, lattice)
        if (circuit > 0.01f) drawCircuit(horizon, pulse, circuit, if (red) Color(0xFFFF6B6B) else Color(0xFF4FD1E8))
        if (field > 0.01f) drawField(Offset(size.width / 2f, size.height * 0.36f), flow, field, fieldPower, fieldColor(FieldLive.level))
        if (!covered) drawSparks(horizon, rise, if (fwArt != null) 0f else fire)
        if (par > 0.01f && !covered) drawDust(Parallax25.shift(Parallax25.Layer.DUST, sway).dp.toPx(), rise, par, d)
        if (!com.coffeelabs.monitor.ui.MinimalLook.has(com.coffeelabs.monitor.ui.MinimalLogic.Part.NO_EDGES)) drawVignette(d)
    }
}

// estrelas: posição fixa (fração da largura, fração da altura do céu) e fase do brilho
private val stars = listOf(
    0.06f to 0.10f, 0.15f to 0.42f, 0.23f to 0.18f, 0.31f to 0.66f, 0.38f to 0.08f, 0.46f to 0.33f, 0.55f to 0.14f,
    0.61f to 0.58f, 0.68f to 0.26f, 0.74f to 0.80f, 0.81f to 0.12f, 0.88f to 0.47f, 0.94f to 0.22f, 0.11f to 0.74f,
    0.27f to 0.88f, 0.50f to 0.71f, 0.71f to 0.04f, 0.97f to 0.65f, 0.03f to 0.55f, 0.42f to 0.52f,
)

/** Céu bem ao fundo: pontinhos fracos que respiram devagar (só aparecem no tema escuro; [k] = quanto). */
private fun DrawScope.drawStars(horizon: Float, t: Float, k: Float) {
    if (k <= 0.01f) return
    val tau = 2f * PI.toFloat()
    val r = 0.8.dp.toPx()
    stars.forEachIndexed { i, (fx, fy) ->
        val tw = 0.5f + 0.5f * sin(tau * (t * (1 + i % 3) + i * 0.13f))
        drawCircle(Helio.light.copy(alpha = (0.10f + 0.22f * tw) * k), radius = r * (if (i % 4 == 0) 1.4f else 1f), center = Offset(size.width * fx, horizon * 0.92f * fy))
    }
}

/** Névoa do horizonte: o chão some aos poucos ao longe, e isso dá a sensação de distância. */
private fun DrawScope.drawHaze(horizon: Float, bg: Color) {
    val deep = (size.height - horizon) * 0.30f
    drawRect(
        Brush.verticalGradient(listOf(bg.copy(alpha = 0.92f), bg.copy(alpha = 0.45f), Color.Transparent), startY = horizon, endY = horizon + deep),
        topLeft = Offset(0f, horizon), size = Size(size.width, deep),
    )
}

/** Halo atrás do Hélio: luz que nasce dele e se perde no fundo (camada entre o chão e a esfera). */
private fun DrawScope.drawBackHalo(o: Offset, glow: Color, darkness: Float) {
    val r = 170.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.10f + 0.10f * darkness), glow.copy(alpha = 0.04f), Color.Transparent), center = o, radius = r), radius = r, center = o)
}

/** Bordas escurecidas: o meio da tela fica na frente, as bordas ficam para trás. */
private fun DrawScope.drawVignette(darkness: Float) {
    val c = Offset(size.width / 2f, size.height * 0.42f)
    val r = maxOf(size.width, size.height) * 0.78f
    // de dia quase não escurece: o céu fica aberto até as bordas
    drawRect(Brush.radialGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.03f + 0.39f * darkness), center = c, radius = r))
}

// nuvens do dia: (posição inicial em fração da largura, altura em fração do céu, largura em dp, velocidade 1 = longe, 2 = perto)
private val clouds = listOf(
    floatArrayOf(0.05f, 0.30f, 120f, 1f), floatArrayOf(0.48f, 0.18f, 150f, 2f), floatArrayOf(0.80f, 0.42f, 96f, 1f),
    floatArrayOf(0.30f, 0.58f, 132f, 2f), floatArrayOf(0.66f, 0.70f, 88f, 1f),
)

/** 1.36.0, dia claro e aberto: céu azul que clareia até o horizonte, o sol no alto e nuvens passando devagar. [k] = quanto. */
private fun DrawScope.drawDaySky(horizon: Float, k: Float, drift: Float) {
    drawRect(
        Brush.verticalGradient(listOf(DayTop.copy(alpha = k), DayMid.copy(alpha = k), DayLow.copy(alpha = k)), startY = 0f, endY = horizon),
        size = Size(size.width, horizon),
    )
    // sol: brilho largo e disco claro
    val sun = Offset(size.width * 0.80f, horizon * 0.36f)
    // 1.53.0: sol pequeno e brilhante, com um halo quente curto (antes era um disco grande e apagado que branqueava o céu)
    val halo = 92.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(SunCore.copy(alpha = 0.85f * k), SunGlow.copy(alpha = 0.32f * k), Color.Transparent), center = sun, radius = halo), radius = halo, center = sun)
    drawCircle(SunCore.copy(alpha = k), radius = 13.dp.toPx(), center = sun)
    // nuvens: três gomos macios cada, achatados; as de perto são maiores e andam o dobro
    val margin = 90.dp.toPx()
    clouds.forEach { (fx, fy, wDp, speed) ->
        val w = wDp.dp.toPx() * (if (speed > 1.5f) 1.15f else 0.85f)
        val x = ((fx + drift * speed) % 1f) * (size.width + 2f * margin) - margin
        val y = horizon * fy
        // 1.53.0: nuvens mais leves, para o meio da tela (onde ficam as falas) não lavar de branco
        val a = (if (speed > 1.5f) 0.58f else 0.40f) * k
        listOf(-0.28f to 0.30f, 0f to 0.42f, 0.30f to 0.28f).forEach { (dx, r) ->
            val c = Offset(x + dx * w, y + (if (dx == 0f) -0.06f else 0.02f) * w)
            scale(scaleX = 1.9f, scaleY = 1f, pivot = c) {
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color.White.copy(alpha = a * 0.6f), Color.Transparent), center = c, radius = r * w * 0.55f), radius = r * w * 0.55f, center = c)
            }
        }
    }
}

/** 1.36.0, anoitecer: do roxo escuro lá em cima ao laranja no horizonte, com o sol se pondo atrás dele. [k] = quanto. */
private fun DrawScope.drawDuskSky(horizon: Float, k: Float) {
    drawRect(
        Brush.verticalGradient(
            0f to DuskTop.copy(alpha = k), 0.36f to DuskHigh.copy(alpha = k), 0.64f to DuskRose.copy(alpha = k),
            0.86f to DuskOrange.copy(alpha = k), 1f to DuskGold.copy(alpha = k),
            startY = 0f, endY = horizon,
        ),
        size = Size(size.width, horizon),
    )
    // o sol já está metade atrás do horizonte: só a parte de cima aparece
    val sun = Offset(size.width * 0.5f, horizon)
    val halo = 190.dp.toPx()
    clipRect(bottom = horizon) {
        drawCircle(Brush.radialGradient(listOf(DuskGold.copy(alpha = 0.85f * k), DuskOrange.copy(alpha = 0.35f * k), Color.Transparent), center = sun, radius = halo), radius = halo, center = sun)
        drawCircle(Color(0xFFFFE3B0).copy(alpha = k), radius = 34.dp.toPx(), center = sun)
    }
}

/** 2.5D: poeira de luz bem perto da tela (desfocada), a camada que mais anda; sobe e desce devagar. */
private fun DrawScope.drawDust(dx: Float, t: Float, k: Float, darkness: Float) {
    val tau = 2f * PI.toFloat()
    Parallax25.dust.forEach { (fx, fy, sizeDp, phase) ->
        val r = sizeDp.dp.toPx()
        val c = Offset(size.width * fx + dx, size.height * fy + 16.dp.toPx() * sin(tau * (t + phase)))
        drawCircle(
            Brush.radialGradient(listOf(Helio.glow.copy(alpha = (0.10f + 0.16f * darkness) * k), Color.Transparent), center = c, radius = r),
            radius = r, center = c,
        )
    }
}

private fun DrawScope.drawFloor(horizon: Float, travel: Float, gridBlue: Color, k: Float, shift: Float = 0f) {
    val vx = size.width / 2f
    val depth = size.height - horizon
    // linhas horizontais: espaçamento cresce perto da tela (perspectiva) e se movem
    val rows = 14
    for (i in 0 until rows) {
        val t = ((i + travel) / rows)
        val y = horizon + depth * t * t
        val a = (t * 0.55f).coerceIn(0f, 0.55f) * k
        drawLine(gridBlue.copy(alpha = a), Offset(0f, y), Offset(size.width, y), strokeWidth = (0.4f + t * 0.45f).dp.toPx())
    }
    // linhas que fogem para o ponto central do horizonte
    val cols = 16
    val near = 2.dp.toPx()
    for (i in -cols..cols) {
        // 2.5D: a câmera anda de lado, então a ponta de perto da linha anda e a do horizonte fica
        val xBottom = vx + i * (size.width / cols) * 1.6f + shift
        drawLine(
            Brush.verticalGradient(listOf(Color.Transparent, gridBlue.copy(alpha = 0.45f * k)), startY = horizon, endY = size.height),
            Offset(vx + i * near, horizon),
            Offset(xBottom, size.height),
            strokeWidth = 0.45.dp.toPx(),
        )
    }
}

// onde ficam os "aparelhos" da casa na tela (fração da largura e da altura)
private val wifiDevices = listOf(0.12f to 0.30f, 0.87f to 0.36f, 0.20f to 0.62f, 0.81f to 0.66f, 0.50f to 0.84f, 0.10f to 0.88f, 0.90f to 0.91f)

/** Chat Casa: ondas de Wi-Fi saindo do Hélio e os aparelhos da casa piscando quando a onda passa por eles. */
private fun DrawScope.drawWifi(o: Offset, phase: Float, line: Color, k: Float) {
    val r0 = 40.dp.toPx()
    val maxR = size.height * 0.62f
    val n = 5
    for (i in 0 until n) {
        val t = (i + phase) / n
        val r = r0 + (maxR - r0) * t
        // nasce suave perto da esfera e some conforme se afasta
        val a = (1f - t).pow(1.4f) * 0.55f * (t * 6f).coerceAtMost(1f) * k
        drawCircle(line.copy(alpha = a), radius = r, center = o, style = Stroke(1.4.dp.toPx()))
    }
    wifiDevices.forEach { (fx, fy) ->
        val p = Offset(size.width * fx, size.height * fy)
        val dist = (p - o).getDistance()
        if (dist < r0 * 1.6f || dist > maxR) return@forEach
        val rf = (dist - r0) / (maxR - r0)
        val gap = (0 until n).minOf { abs((it + phase) / n - rf) }
        val hit = (1f - gap / 0.06f).coerceIn(0f, 1f)
        drawLine(Helio.glow.copy(alpha = 0.11f * k), o, p, strokeWidth = 0.8.dp.toPx())
        val rr = 3.2.dp.toPx() + 2.5.dp.toPx() * hit
        drawCircle(Brush.radialGradient(listOf(Helio.glow.copy(alpha = (0.25f + 0.40f * hit) * k), Color.Transparent), center = p, radius = rr * 3.2f), radius = rr * 3.2f, center = p)
        drawCircle(line.copy(alpha = (0.65f + 0.35f * hit) * k), radius = rr, center = p)
    }
}

/** Chat Segurança: radar com o Hélio no centro e um feixe girando. */
private fun DrawScope.drawRadar(o: Offset, deg: Float, line: Color, k: Float) {
    val radius = size.height * 0.36f
    listOf(0.34f, 0.67f, 1f).forEach { drawCircle(line.copy(alpha = 0.20f * k), radius = radius * it, center = o, style = Stroke(1.dp.toPx())) }
    drawLine(line.copy(alpha = 0.11f * k), Offset(o.x - radius, o.y), Offset(o.x + radius, o.y), strokeWidth = 0.8.dp.toPx())
    drawLine(line.copy(alpha = 0.11f * k), Offset(o.x, o.y - radius), Offset(o.x, o.y + radius), strokeWidth = 0.8.dp.toPx())
    rotate(deg, o) {
        // rastro atrás do feixe (some em uns 70 graus)
        drawCircle(
            Brush.sweepGradient(0f to Color.Transparent, 0.80f to Color.Transparent, 1f to Helio.glow.copy(alpha = 0.30f * k), center = o),
            radius = radius, center = o,
        )
        drawLine(line.copy(alpha = 0.80f * k), o, Offset(o.x + radius, o.y), strokeWidth = 1.2.dp.toPx())
    }
}

/**
 * O que o radar encontrou: pontos fixos com a cara dos átomos do Hélio. Sinal forte fica perto do centro, fraco na borda.
 * O Bluetooth não diz a direção, então a posição em volta é sempre a mesma para o mesmo aparelho.
 * Rastreador para conferir fica vermelho; rastreador seu ou com o dono por perto ganha um anel.
 */
private fun DrawScope.drawBlips(o: Offset, beam: Float, k: Float, blips: List<RadarBlip>) {
    val radius = size.height * 0.36f
    val side = 18.dp.toPx()
    val top = size.height * 0.06f
    val bottom = size.height * 0.13f
    blips.forEach { b ->
        val rPx = radius * b.r
        // direção medida (giro ou caça) e bússola ligada: o ponto fica no lado de verdade (topo da tela = para onde o celular aponta)
        val heading = HeadingLive.azimuth
        val real = b.bearing != null && heading != null
        val deg = if (real) com.coffeelabs.monitor.data.HeadingLogic.rel(b.bearing!!, heading!!) - 90f
            else RadarLogic.place(b.seed, rPx, o.x, o.y, size.width, size.height, side, top, bottom)
        val a = deg * PI.toFloat() / 180f
        val p = Offset(o.x + rPx * cos(a), o.y + rPx * sin(a))
        // eco: acende quando o feixe passa e vai apagando, como num radar de verdade
        val echo = RadarLogic.echo(beam, deg)
        val warn = b.level == 2
        val glow = if (warn) Color(0xFFFF5B5B) else Helio.glow
        val core = if (warn) Color(0xFFFFC2C2) else Helio.light
        val er = (if (b.level == 0) 3.2f else 4.2f).dp.toPx() * (1f + 0.35f * echo)
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = (0.35f + 0.50f * echo) * k), Color.Transparent), center = p, radius = er * 4f), radius = er * 4f, center = p)
        drawCircle(
            Brush.radialGradient(listOf(Color.White, core, glow), center = Offset(p.x - er * 0.35f, p.y - er * 0.35f), radius = er * 1.4f),
            radius = er, center = p, alpha = (0.60f + 0.40f * echo) * k,
        )
        if (b.level > 0) drawCircle(glow.copy(alpha = (0.35f + 0.45f * echo) * k), radius = er * 2.1f, center = p, style = Stroke(1.dp.toPx()))
        // direção de verdade: uma seta do Hélio até o ponto
        if (real) {
            drawLine(glow.copy(alpha = 0.75f * k), o, p, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            val back = a + PI.toFloat()
            val hl = 9.dp.toPx()
            val tip = Offset(p.x - er * 2.4f * cos(a), p.y - er * 2.4f * sin(a))
            for (sgn in listOf(0.45f, -0.45f)) drawLine(glow.copy(alpha = 0.85f * k), tip, Offset(tip.x + hl * cos(back + sgn), tip.y + hl * sin(back + sgn)), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/**
 * Chat Storm: céu fechado em cima e relâmpagos. [f] = brilho do raio (1 = acabou de cair, 0 = apagado).
 * O clarão do céu é fraco de propósito (no máximo dois por descarga, e bem menos de três por segundo).
 */
private fun DrawScope.drawStorm(horizon: Float, cloud: Color, line: Color, bolts: List<Bolt>, f: Float, k: Float, darkness: Float) {
    // nuvens: o topo escurece e vai clareando até o horizonte
    drawRect(
        Brush.verticalGradient(listOf(cloud.copy(alpha = 0.62f * k), cloud.copy(alpha = 0.22f * k), Color.Transparent), startY = 0f, endY = horizon),
        size = Size(size.width, horizon),
    )
    if (bolts.isEmpty() || f <= 0.01f) return
    val top = Offset(size.width * bolts.first().main.first().first, 0f)
    // clarão: um só por descarga, em volta de onde o primeiro raio nasceu (mais fraco no tema claro)
    val glowR = size.height * 0.55f
    drawRect(
        Brush.radialGradient(listOf(Helio.light.copy(alpha = (0.10f + 0.12f * darkness) * f * k), Color.Transparent), center = top, radius = glowR),
        size = Size(size.width, horizon + 30.dp.toPx()),
    )
    fun path(points: List<Pair<Float, Float>>) = Path().apply {
        points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(size.width * x, size.height * y) else lineTo(size.width * x, size.height * y) }
    }
    // três traços por raio: halo largo, cor do tema e miolo branco
    fun stroke(p: Path, thick: Float) {
        drawPath(p, Helio.glow.copy(alpha = 0.28f * f * k), style = Stroke(6.dp.toPx() * thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, line.copy(alpha = 0.85f * f * k), style = Stroke(2.2.dp.toPx() * thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, Color.White.copy(alpha = (0.55f + 0.40f * darkness) * f * k), style = Stroke(0.9.dp.toPx() * thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    val hr = 26.dp.toPx()
    bolts.forEach { bolt ->
        bolt.branches.forEach { stroke(path(it), 0.6f) }
        stroke(path(bolt.main), 1f)
        // ponto de chegada: um brilho curto onde o raio toca
        val (ex, ey) = bolt.main.last()
        val hit = Offset(size.width * ex, size.height * ey)
        drawCircle(Brush.radialGradient(listOf(Helio.light.copy(alpha = 0.55f * f * k), Color.Transparent), center = hit, radius = hr), radius = hr, center = hit)
    }
}


// altura (0..1) e fase de cada torre de dados, fixas: altas nas pontas e baixas no meio, para não cobrir o Hélio
private val towers = listOf(
    0.95f to 0.10f, 0.70f to 0.55f, 0.46f to 0.85f, 0.28f to 0.30f, 0.18f to 0.70f,
    0.30f to 0.05f, 0.50f to 0.45f, 0.74f to 0.90f, 1.00f to 0.25f,
)

/**
 * Chat Storage: o Hélio num cofre de dados. No horizonte, torres feitas de gavetas empilhadas (como discos num rack),
 * cada gaveta com uma luzinha piscando. De cima cai um dado por torre; quando ele chega, a gaveta do topo acende:
 * é a gravação automática acontecendo. [t] vai de 0 a 1 em laço; tudo anda em voltas inteiras, para o laço não ter emenda.
 */
private fun DrawScope.drawVault(horizon: Float, t: Float, k: Float, darkness: Float) {
    val tau = 2f * PI.toFloat()
    val body = lerp(VaultBodyLight, VaultBodyDark, darkness)
    val edge = lerp(VaultEdgeLight, VaultEdgeDark, darkness)
    val led = lerp(VaultLedLight, VaultLedDark, darkness)
    // frio subindo do chão
    val top = horizon - 40.dp.toPx()
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, edge.copy(alpha = (0.06f + 0.08f * darkness) * k)), startY = top, endY = size.height),
        topLeft = Offset(0f, top), size = Size(size.width, size.height - top),
    )
    val slot = size.width / towers.size
    val w = slot * 0.62f
    val slab = 9.dp.toPx()
    val gap = 2.5.dp.toPx()
    val round = CornerRadius(1.5.dp.toPx())
    val ledR = 1.1.dp.toPx()
    val bit = 4.dp.toPx()
    val fall = 120.dp.toPx()
    towers.forEachIndexed { i, (tall, phase) ->
        val n = 2 + (7 * tall).toInt()
        val x = slot * i + (slot - w) / 2f
        val roof = horizon - n * (slab + gap)
        // o dado desta torre: onde está na queda (0 = saiu de cima, 1 = chegou no topo da torre)
        val p = (t + phase) % 1f
        val near = minOf(p, 1f - p)
        val flash = (1f - near / 0.08f).coerceIn(0f, 1f)
        for (j in 0 until n) {
            val y = horizon - (j + 1) * (slab + gap)
            val lit = if (j == n - 1) flash else 0f
            drawRoundRect(lerp(body, led, 0.55f * lit).copy(alpha = (0.50f + 0.30f * lit) * k), Offset(x, y), Size(w, slab), round)
            drawRoundRect(edge.copy(alpha = (0.45f + 0.40f * lit) * k), Offset(x, y), Size(w, slab), round, style = Stroke(0.8.dp.toPx()))
            // luzinha de atividade: cada gaveta pisca num ritmo próprio
            val blink = 0.5f + 0.5f * sin(tau * ((1 + (i + j) % 3) * t + phase + j * 0.17f))
            drawCircle(led.copy(alpha = (0.25f + 0.65f * blink) * k), radius = ledR, center = Offset(x + w - 4.dp.toPx(), y + slab / 2f))
        }
        // o dado caindo: um quadradinho com um rastro curto, que some ao entrar na torre
        val dropY = roof - fall * (1f - p)
        val a = (p * 5f).coerceAtMost(1f) * (1f - flash * 0.6f) * k
        val cx = x + w / 2f
        drawLine(
            Brush.verticalGradient(listOf(Color.Transparent, led.copy(alpha = 0.55f * a)), startY = dropY - 22.dp.toPx(), endY = dropY),
            Offset(cx, dropY - 22.dp.toPx()), Offset(cx, dropY), strokeWidth = 1.dp.toPx(),
        )
        drawRect(led.copy(alpha = 0.90f * a), topLeft = Offset(cx - bit / 2f, dropY - bit), size = Size(bit, bit))
    }
}

/**
 * Chat Campo: as linhas de campo de um ímã (dois polos lado a lado) em volta do centro da leitura.
 * Ficam fracas com o campo normal e acendem conforme a variação sobe ([power] 0..1); a cor segue o nível.
 * [t] vai de 0 a 1 em laço: um brilho corre pelas linhas, do polo norte para o sul.
 */
private fun DrawScope.drawField(c: Offset, t: Float, k: Float, power: Float, color: Color) {
    val gap = 26.dp.toPx()
    val n = Offset(c.x - gap, c.y)
    val s = Offset(c.x + gap, c.y)
    val a = (0.16f + 0.62f * power) * k
    val stroke = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round)
    val heights = listOf(0.10f, 0.20f, 0.33f, 0.50f, 0.72f)
    heights.forEachIndexed { i, hf ->
        val h = size.height * hf
        val spread = gap * (1.6f + i * 1.25f)
        for (dir in listOf(-1f, 1f)) {
            val path = Path().apply {
                moveTo(n.x, n.y)
                cubicTo(n.x - spread, n.y + dir * h, s.x + spread, s.y + dir * h, s.x, s.y)
            }
            drawPath(path, color.copy(alpha = a * (1f - i * 0.12f)), style = stroke)
            // o brilho que corre: um ponto andando na curva (de N para S)
            val u = (t + i * 0.17f + (if (dir > 0) 0.5f else 0f)) % 1f
            val iu = 1f - u
            val px = iu * iu * iu * n.x + 3 * iu * iu * u * (n.x - spread) + 3 * iu * u * u * (s.x + spread) + u * u * u * s.x
            val py = iu * iu * iu * n.y + 3 * iu * iu * u * (n.y + dir * h) + 3 * iu * u * u * (s.y + dir * h) + u * u * u * s.y
            val p = Offset(px, py)
            val r = 3.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.7f * a), Color.Transparent), center = p, radius = r * 3f), radius = r * 3f, center = p)
        }
    }
}

/**
 * Chat Wallet: uma malha de cristal (reticulado em losangos) atrás do Hélio, dourada e discreta, que some no horizonte.
 * É um aceno à criptografia de reticulado (a pós-quântica). [t] vai de 0 a 1 em laço: um brilho atravessa os nós.
 */
private fun DrawScope.drawLattice(horizon: Float, t: Float, k: Float) {
    val gold = Color(0xFFE9C46A)
    val cell = 46.dp.toPx()
    val top = size.height * 0.04f
    val bottom = horizon
    if (bottom <= top) return
    val cols = (size.width / cell).toInt() + 2
    val rows = ((bottom - top) / (cell * 0.58f)).toInt() + 1
    val stroke = 0.8.dp.toPx()
    val glowX = size.width * (t * 1.4f - 0.2f)
    for (r in 0..rows) {
        val y = top + r * cell * 0.58f
        // perto do horizonte a malha apaga
        val fade = (1f - (y - top) / (bottom - top)).coerceIn(0f, 1f)
        val shift = if (r % 2 == 0) 0f else cell / 2f
        for (c in -1..cols) {
            val x = c * cell + shift
            val a = 0.10f * k * (0.35f + 0.65f * fade)
            // losango: ligações para os vizinhos de baixo
            val y2 = y + cell * 0.58f
            if (y2 <= bottom) {
                drawLine(gold.copy(alpha = a), Offset(x, y), Offset(x - cell / 2f, y2), stroke)
                drawLine(gold.copy(alpha = a), Offset(x, y), Offset(x + cell / 2f, y2), stroke)
            }
            // nó: acende quando o brilho passa perto
            val near = (1f - kotlin.math.abs(x - glowX) / (cell * 2.2f)).coerceIn(0f, 1f)
            val r0 = 1.4.dp.toPx() + 1.6.dp.toPx() * near
            drawCircle(gold.copy(alpha = (0.18f + 0.55f * near) * k * (0.3f + 0.7f * fade)), radius = r0, center = Offset(x, y))
        }
    }
}

/**
 * Chat USBc (1.70.0): trilhas de circuito no céu, em ângulo reto, com pads nas pontas e pulsos de dados correndo
 * nelas ([t] = o caminho dos pulsos, em laço). [k] = quanto do cenário está na tela; [ink] = ciano (vermelho em alerta).
 * Posições em frações da tela: fica igual em qualquer celular.
 */
private fun DrawScope.drawCircuit(horizon: Float, t: Float, k: Float, ink: Color) {
    val top = size.height * 0.06f
    val bottom = horizon - 6.dp.toPx()
    if (bottom <= top) return
    val w = size.width
    val h = bottom - top
    val stroke = 1.dp.toPx()
    val pad = 3.dp.toPx()
    // cada trilha: lista de pontos (x, y em frações) ligados em ângulo reto
    val traces = listOf(
        listOf(0f to 0.18f, 0.30f to 0.18f, 0.30f to 0.42f, 0.55f to 0.42f),
        listOf(1f to 0.30f, 0.74f to 0.30f, 0.74f to 0.62f, 0.48f to 0.62f),
        listOf(0f to 0.72f, 0.20f to 0.72f, 0.20f to 0.92f, 0.62f to 0.92f),
        listOf(1f to 0.84f, 0.86f to 0.84f, 0.86f to 0.10f, 0.60f to 0.10f),
        listOf(0.08f to 0f, 0.08f to 0.50f, 0.36f to 0.50f),
    )
    traces.forEachIndexed { i, tr ->
        val pts = tr.map { (fx, fy) -> Offset(fx * w, top + fy * h) }
        for (j in 0 until pts.size - 1) drawLine(ink.copy(alpha = 0.22f * k), pts[j], pts[j + 1], stroke)
        // pad na ponta de dentro (onde a trilha "liga" num componente)
        drawCircle(ink.copy(alpha = 0.55f * k), radius = pad, center = pts.last(), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        // pulso: corre a trilha inteira, cada uma com a sua fase
        val lens = (0 until pts.size - 1).map { (pts[it + 1] - pts[it]).getDistance() }
        val total = lens.sum().takeIf { it > 0f } ?: return@forEachIndexed
        var d = ((t + i * 0.23f) % 1f) * total
        var seg = 0
        while (seg < lens.size - 1 && d > lens[seg]) { d -= lens[seg]; seg++ }
        val a = pts[seg]
        val b = pts[seg + 1]
        val f = if (lens[seg] > 0f) (d / lens[seg]).coerceIn(0f, 1f) else 0f
        val at = Offset(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
        drawCircle(ink.copy(alpha = 0.25f * k), radius = 6.dp.toPx(), center = at)
        drawCircle(ink.copy(alpha = 0.9f * k), radius = 1.8.dp.toPx(), center = at)
    }
}

/** Faíscas subindo. [warm] (0..1) = quanto elas viram brasa (chat Firewall): laranja e um pouco maiores. */
private fun DrawScope.drawSparks(horizon: Float, rise: Float, warm: Float = 0f) {
    val seeds = listOf(0.08f, 0.18f, 0.29f, 0.41f, 0.53f, 0.64f, 0.75f, 0.86f, 0.93f, 0.35f, 0.70f, 0.47f)
    val halo = 4.dp.toPx() * (1f + 0.5f * warm)
    val core = 0.9.dp.toPx() * (1f + 0.6f * warm)
    val glow = lerp(Helio.glow, FlameOrange, warm)
    val light = lerp(Helio.light, FlameYellow, warm)
    seeds.forEachIndexed { i, sx ->
        val phase = (rise + i * 0.137f) % 1f
        val y = size.height * (0.98f - phase * 0.75f)
        val alpha = when {
            phase < 0.15f -> phase / 0.15f
            phase > 0.8f -> (1f - phase) / 0.2f
            else -> 1f
        } * 0.85f
        val c = Offset(size.width * sx, y)
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = alpha * 0.6f), Color.Transparent), center = c, radius = halo), radius = halo, center = c)
        drawCircle(light.copy(alpha = alpha), radius = core, center = c)
    }
}

/**
 * O "palco" do Hélio: o átomo de hélio. A esfera é o núcleo e os dois elétrons giram na
 * mesma camada, um de cada lado, passando na frente e atrás dela.
 */
@Composable
fun HelioStage(thinking: Boolean, modifier: Modifier = Modifier, atoms: Boolean = true, tempo: Float = 1f) {
    val inf = rememberInfiniteTransition(label = "palco")
    // 1.43.0: [tempo] < 1 = os átomos giram mais rápido (o Hélio dançando com a música); o alerta continua mandando no ritmo
    val k = Helio.pace * tempo.coerceIn(0.2f, 2f)
    val e1 by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(((if (thinking) 1300 else 4200) * k).toInt(), easing = LinearEasing)), label = "e1")
    val e2 by inf.animateFloat(120f, 480f, infiniteRepeatable(tween(((if (thinking) 1600 else 5200) * k).toInt(), easing = LinearEasing)), label = "e2")
    val e3 by inf.animateFloat(240f, 600f, infiniteRepeatable(tween(((if (thinking) 1900 else 6200) * k).toInt(), easing = LinearEasing)), label = "e3")
    val pulse by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(((if (thinking) 600 else 2400) * Helio.pace).toInt()), RepeatMode.Reverse), label = "pulso")
    // radar com algo encontrado: os átomos saem da órbita (viram os pontos fixos da cena) e voltam quando o radar limpa
    val atomAlpha by animateFloatAsState(if (atoms) 1f else 0f, tween(700), label = "atomos")
    // o átomo de hélio: o núcleo e os dois elétrons em volta.
    Box(modifier.size(width = 230.dp, height = 200.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val glow = size.width * (0.34f + 0.04f * pulse)
            drawCircle(Brush.radialGradient(listOf(Helio.glow.copy(alpha = 0.32f), Color.Transparent), center = c, radius = glow), radius = glow, center = c)
            atomOrbits(c, size.width * 0.46f, e1, e2, e3, back = true, thick = 1.4f, alpha = atomAlpha)
        }
        Orb(diameter = 96.dp, thinking = thinking, atom = false)
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            atomOrbits(c, size.width * 0.46f, e1, e2, e3, back = false, thick = 1.4f, alpha = atomAlpha)
        }
    }
}

