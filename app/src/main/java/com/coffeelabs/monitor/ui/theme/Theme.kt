package com.coffeelabs.monitor.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.R

/** Todas as cores do app. A troca de tema interpola cada uma delas. */
@Immutable
data class Palette(
    val bg: Color,
    val glowA: Color,
    val glowB: Color,
    val cardTop: Color,
    val cardBottom: Color,
    val stroke: Color,
    val highlight: Color,
    val shadow: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentText: Color,
    val onAccent: Color,
    val good: Color,
    val goodText: Color,
    val warn: Color,
    val warnText: Color,
    val bad: Color,
    val badText: Color,
    val info: Color,
    val infoText: Color,
    val dock: Color,
    val sheetTop: Color,
    val sheetBottom: Color,
    val scrim: Color,
    val chip: Color,
    val track: Color,
    val well: Color,
    val wellEdge: Color,
    /** 1 = escuro, 0 = claro; valores intermediários durante a transição. */
    val darkness: Float,
    /** 1.36.0: 1 = anoitecer (céu alaranjado); 0 = dia ou noite. Só o cenário usa. */
    val dusk: Float = 0f,
)

val DarkPalette = Palette(
    bg = Color(0xFF08090C),
    glowA = Color(0xFF0B1E3D),
    glowB = Color(0xFF10151E),
    cardTop = Color(0x1AFFFFFF),
    cardBottom = Color(0x08FFFFFF),
    stroke = Color(0x14FFFFFF),
    highlight = Color(0x1FFFFFFF),
    shadow = Color(0xFF000000),
    text = Color(0xFFEEF2F7),
    muted = Color(0xFF9AA3AE),
    faint = Color(0xFF7F8894),
    accent = Color(0xFF3D8BFF),
    accentSoft = Color(0x293D8BFF),
    accentText = Color(0xFF7DB8FF),
    onAccent = Color(0xFFFFFFFF),
    good = Color(0xFF3DDC97),
    goodText = Color(0xFF3DDC97),
    // atenção agora é azul; só o que é crítico fica vermelho
    warn = Color(0xFF4F9DFF),
    warnText = Color(0xFF8EC2FF),
    bad = Color(0xFFFF4D4F),
    badText = Color(0xFFFF8A8A),
    info = Color(0xFF6CB8FF),
    infoText = Color(0xFF9CCBFF),
    dock = Color(0xF0121519),
    sheetTop = Color(0xB3222833),
    sheetBottom = Color(0xC70F1218),
    scrim = Color(0x73050608),
    chip = Color(0x12FFFFFF),
    track = Color(0x14FFFFFF),
    well = Color(0xFF20262F),
    wellEdge = Color(0xFF0C0F14),
    darkness = 1f,
)

val LightPalette = Palette(
    bg = Color(0xFFF3F6FA),
    glowA = Color(0xFFCFE0FF),
    glowB = Color(0xFFE3EAF4),
    cardTop = Color(0x99FFFFFF),
    cardBottom = Color(0x4DFFFFFF),
    stroke = Color(0x261D4ED8),
    highlight = Color(0xFFFFFFFF),
    shadow = Color(0xFF1D3A70),
    text = Color(0xFF10151C),
    // 1.36.0: um pouco mais escuros, para ler bem em cima do céu azul do dia
    muted = Color(0xFF46505D),
    faint = Color(0xFF4F5967),
    accent = Color(0xFF2F7BEA),
    accentSoft = Color(0x212F7BEA),
    accentText = Color(0xFF1F5FCF),
    onAccent = Color(0xFFFFFFFF),
    good = Color(0xFF1FA971),
    goodText = Color(0xFF0E6B46),
    warn = Color(0xFF2F7BEA),
    warnText = Color(0xFF1F5FCF),
    bad = Color(0xFFE53935),
    badText = Color(0xFFB3261E),
    info = Color(0xFF2F7FD8),
    infoText = Color(0xFF1F5FAF),
    dock = Color(0xF5FFFFFF),
    sheetTop = Color(0xBFFFFFFF),
    sheetBottom = Color(0xA6EEF2F8),
    scrim = Color(0x4DE4EAF2),
    chip = Color(0x0D000000),
    track = Color(0x12000000),
    well = Color(0xFFFFFFFF),
    wellEdge = Color(0xFFE1E8F1),
    darkness = 0f,
)

/** Anoitecer (1.36.0): as cores escuras, com o fundo puxado para o quente. */
val DuskPalette = DarkPalette.copy(
    bg = Color(0xFF120A12),
    glowA = Color(0xFF5A2414),
    glowB = Color(0xFF22141C),
    dusk = 1f,
)

/** Em que hora o Hélio está agora, para quem não recebe a paleta (ícone do botão de tema, pop-ups pretos ou claros). */
object ThemeNow {
    /** true = noite ou anoitecer (pop-ups e lista de chats escuros); false = dia (claros). */
    var night by androidx.compose.runtime.mutableStateOf(true)
    var dusk by androidx.compose.runtime.mutableStateOf(false)
    /** 2.0.0: para onde a troca vai (muda na hora do toque; [night] só vira no meio da passagem das cores). */
    var goalDark by androidx.compose.runtime.mutableStateOf(true)

    /** O visual de agora (1.52.0): dia, anoitecer, noite ou espaço. */
    fun look(dark: Boolean) = ThemeLook.of(ThemePhase.of(dark, dusk), com.coffeelabs.monitor.ui.kit.SceneStyle.space, com.coffeelabs.monitor.ui.kit.SceneStyle.rain, com.coffeelabs.monitor.ui.kit.SceneStyle.hole, com.coffeelabs.monitor.ui.kit.SceneStyle.photo)

    /** O botão de tema mostra para onde ele leva: dia → anoitecer → noite → espaço → dia. */
    fun icon(dark: Boolean) = when (LookOrder.next(look(dark), LookOrderNow.state)) {
        ThemeLook.DUSK -> Ic.sunset
        ThemeLook.NIGHT -> Ic.moon
        ThemeLook.SPACE -> Ic.planet
        ThemeLook.RAIN -> Ic.rain
        ThemeLook.HOLE -> Ic.blackHole
        ThemeLook.PHOTO -> Ic.image
        ThemeLook.DAY -> Ic.sun
    }

    fun label(dark: Boolean) = look(dark).let { it.goingTo(LookOrder.next(it, LookOrderNow.state)) }
}

fun lerpPalette(a: Palette, b: Palette, t: Float): Palette = Palette(
    bg = lerp(a.bg, b.bg, t),
    glowA = lerp(a.glowA, b.glowA, t),
    glowB = lerp(a.glowB, b.glowB, t),
    cardTop = lerp(a.cardTop, b.cardTop, t),
    cardBottom = lerp(a.cardBottom, b.cardBottom, t),
    stroke = lerp(a.stroke, b.stroke, t),
    highlight = lerp(a.highlight, b.highlight, t),
    shadow = lerp(a.shadow, b.shadow, t),
    text = lerp(a.text, b.text, t),
    muted = lerp(a.muted, b.muted, t),
    faint = lerp(a.faint, b.faint, t),
    accent = lerp(a.accent, b.accent, t),
    accentSoft = lerp(a.accentSoft, b.accentSoft, t),
    accentText = lerp(a.accentText, b.accentText, t),
    onAccent = lerp(a.onAccent, b.onAccent, t),
    good = lerp(a.good, b.good, t),
    goodText = lerp(a.goodText, b.goodText, t),
    warn = lerp(a.warn, b.warn, t),
    warnText = lerp(a.warnText, b.warnText, t),
    bad = lerp(a.bad, b.bad, t),
    badText = lerp(a.badText, b.badText, t),
    info = lerp(a.info, b.info, t),
    infoText = lerp(a.infoText, b.infoText, t),
    dock = lerp(a.dock, b.dock, t),
    sheetTop = lerp(a.sheetTop, b.sheetTop, t),
    sheetBottom = lerp(a.sheetBottom, b.sheetBottom, t),
    scrim = lerp(a.scrim, b.scrim, t),
    chip = lerp(a.chip, b.chip, t),
    track = lerp(a.track, b.track, t),
    well = lerp(a.well, b.well, t),
    wellEdge = lerp(a.wellEdge, b.wellEdge, t),
    darkness = a.darkness + (b.darkness - a.darkness) * t,
    dusk = a.dusk + (b.dusk - a.dusk) * t,
)

val LocalPalette = compositionLocalOf { DarkPalette }

/**
 * Cores do Hélio, o assistente: o átomo de hélio, com o núcleo dourado do gás aceso. Iguais nos dois temas.
 * O núcleo tem humor: dourado calmo, laranja atento, vermelho em risco, e mais devagar e apagadinho de madrugada.
 */
object Helio {
    /** Aparelho em risco: o Hélio inteiro fica vermelho e os elétrons aceleram (volta ao dourado quando resolve). */
    var alarm by androidx.compose.runtime.mutableStateOf(false)
    /** Humor fora do risco (atento, madrugada, calmo). O risco sempre vence ([alarm]). */
    var mood by androidx.compose.runtime.mutableStateOf(com.coffeelabs.monitor.assistant.Persona.MoodNow(com.coffeelabs.monitor.assistant.Persona.Mood.CALM))
    /** Sobe a cada 👍: o núcleo dá um brilho rápido de alegria. */
    var joy by androidx.compose.runtime.mutableIntStateOf(0)

    private val watch get() = !alarm && mood.mood == com.coffeelabs.monitor.assistant.Persona.Mood.WATCH
    private val sleep get() = !alarm && mood.mood == com.coffeelabs.monitor.assistant.Persona.Mood.SLEEP

    // O "atento" do Zeus era âmbar; aqui o calmo já é dourado, então o atento é laranja (para dar para notar a diferença).
    val glow get() = when { alarm -> Color(0xFFFF4D4D); watch -> Color(0xFFFF8A1F); else -> Color(0xFFFFC42E) }
    val light get() = when { alarm -> Color(0xFFFFB4B4); watch -> Color(0xFFFFC98A); else -> Color(0xFFFFF0B3) }
    val deep get() = when { alarm -> Color(0xFFB91C1C); watch -> Color(0xFFB85A00); else -> Color(0xFFB8860B) }
    val text get() = when { alarm -> Color(0xFFFF8A8A); watch -> Color(0xFFFFA95C); else -> Color(0xFFFFDD6B) }
    val textOnLight get() = when { alarm -> Color(0xFFB91C1C); watch -> Color(0xFF9A4500); else -> Color(0xFF7A5200) }
    /** A cor do que vai escrito ou desenhado EM CIMA do dourado (botão de enviar, chaves): escuro, porque branco some no amarelo. No risco (vermelho), branco. */
    val onGlow get() = if (alarm) Color.White else Color(0xFF2A1D00)
    /** Ritmo das animações: em alerta 4x mais rápido, atento um pouco mais rápido, de madrugada mais lento.
     *  1.102.0: vezes a velocidade da esfera escolhida em Configurações → Animações. */
    val pace get() = (when { alarm -> 0.25f; watch -> 0.6f; sleep -> 1.6f; else -> 1f }) * com.coffeelabs.monitor.ui.kit.AnimSpeed.orb
    /** Força do brilho em volta (de madrugada fica mais baixinho). */
    val haloStrength get() = if (sleep) 0.55f else 1f
    /** Tons do núcleo (do brilho ao fundo). */
    val orb get() = when {
        alarm -> listOf(Color(0xFFFFE6E6), Color(0xFFFFB4B4), Color(0xFFFF4D4D), Color(0xFFB91C1C), Color(0xFF470A0A))
        watch -> listOf(Color(0xFFFFF0E0), Color(0xFFFFC98A), Color(0xFFFF8A1F), Color(0xFFB85A00), Color(0xFF3D1A00))
        sleep -> listOf(Color(0xFFEFE6C8), Color(0xFFD9BE6A), Color(0xFFC79A1E), Color(0xFF8A6410), Color(0xFF2A1D00))
        else -> listOf(Color(0xFFFFFBE6), Color(0xFFFFE27A), Color(0xFFFFC42E), Color(0xFFB8860B), Color(0xFF3D2A00))
    }
}

/** Curva ease-in-out quadrática, a mesma de muitos sites (t < .5 ? 2t² : 1 - (-2t + 2)² / 2). */
private val DawnEasing = CubicBezierEasing(0.455f, 0.03f, 0.515f, 0.955f)
const val THEME_TRANSITION_MS = 2600

/** Curvas de movimento: todas as telas usam as mesmas, para o app parecer uma coisa só. */
object Motion {
    /** Desacelera no fim: o que entra chega macio. */
    val Enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    /** Acelera: o que sai vai embora rápido e não atrapalha. */
    val Exit = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val EXIT_MS = 110
    const val ENTER_MS = 340
}

val Grotesk = FontFamily(
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
    Font(R.font.space_grotesk_semibold, FontWeight.SemiBold),
    Font(R.font.space_grotesk_bold, FontWeight.Bold),
)

val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

/** Estilos de texto do app. */
object T {
    val display = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.02).em, lineHeight = 34.sp)
    val hero = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 42.sp, letterSpacing = (-0.03).em, lineHeight = 44.sp)
    val number = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = (-0.02).em, lineHeight = 30.sp)
    val title = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 22.sp)
    val bodyStrong = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val body = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val small = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val tiny = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp)
    val label = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = 0.08.em, lineHeight = 12.sp)
}

private val AppTypography = Typography().let { base ->
    base.copy(
        bodyLarge = base.bodyLarge.copy(fontFamily = InterFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = InterFamily),
        bodySmall = base.bodySmall.copy(fontFamily = InterFamily),
        labelLarge = base.labelLarge.copy(fontFamily = InterFamily),
        titleMedium = base.titleMedium.copy(fontFamily = Grotesk),
    )
}

/**
 * Tema com transição de amanhecer/anoitecer: ao trocar, todas as cores
 * deslizam juntas durante 2,6 s (em vez de piscar de uma vez).
 */
@Composable
fun MonitorTheme(dark: Boolean, dusk: Boolean = false, content: @Composable () -> Unit) {
    val k by animateFloatAsState(
        targetValue = if (dark) 1f else 0f,
        animationSpec = tween(com.coffeelabs.monitor.ui.kit.ThemeSpeed.ms.coerceAtLeast(1), easing = DawnEasing),
        label = "tema",
    )
    // anoitecer (1.36.0): o céu esquenta e esfria devagar, junto com o resto
    val ds by animateFloatAsState(
        targetValue = if (dark && dusk) 1f else 0f,
        animationSpec = tween(com.coffeelabs.monitor.ui.kit.ThemeSpeed.ms.coerceAtLeast(1), easing = DawnEasing),
        label = "anoitecer",
    )
    val p = lerpPalette(lerpPalette(LightPalette, DarkPalette, k), DuskPalette, ds)
    val nightNow = k > 0.5f
    androidx.compose.runtime.SideEffect { ThemeNow.night = nightNow; ThemeNow.dusk = dark && dusk; ThemeNow.goalDark = dark }
    val base = if (k > 0.5f) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = p.accent,
        onPrimary = p.onAccent,
        background = p.bg,
        surface = p.bg,
        onBackground = p.text,
        onSurface = p.text,
        onSurfaceVariant = p.muted,
        outline = p.stroke,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
