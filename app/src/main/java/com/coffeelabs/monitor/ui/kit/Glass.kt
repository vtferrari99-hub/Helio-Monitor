package com.coffeelabs.monitor.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.Motion
import com.coffeelabs.monitor.ui.theme.Palette
import com.coffeelabs.monitor.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * Sombra suave desenhada SÓ do lado de fora da forma.
 * A sombra padrão do Android aparece "através" de superfícies transparentes e
 * deixava retângulos claros dentro dos cartões de vidro. Esta não.
 */
fun Modifier.softShadow(shape: Shape, elevation: Dp, color: Color, alpha: Float): Modifier =
    this.drawBehind {
        if (alpha <= 0f || elevation <= 0.dp) return@drawBehind
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        val blur = elevation.toPx()
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            this.color = color.copy(alpha = alpha).toArgb()
            maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        clipPath(path, ClipOp.Difference) {
            drawIntoCanvas { c ->
                c.save()
                c.translate(0f, blur * 0.45f)
                c.nativeCanvas.drawPath(path.asAndroidPath(), paint)
                c.restore()
            }
        }
    }

/**
 * Superfície de vidro transparente: o fundo aparece através dela,
 * com borda iluminada em cima e sombra só do lado de fora.
 */
fun Modifier.glass(p: Palette, shape: Shape = RoundedCornerShape(24.dp), elevation: Dp = 16.dp, solid: Color? = null): Modifier =
    // 2.1.0: dentro de um painel do Visual 2.0 o cartão é chapado (a folha já é sólida: vidro e sombra ali só sujavam)
    if (solid == null && PanelLook.on) this
        .clip(shape)
        .background(panelCard(p))
        .border(1.dp, p.text.copy(alpha = 0.08f), shape)
    else this
        .softShadow(shape, elevation, p.shadow, 0.16f + 0.34f * p.darkness)
        .clip(shape)
        // [solid]: fundo opaco por baixo do vidro, para cartão que abre por cima de outra tela (senão a tela de trás vaza)
        // 1.41.0: sem [solid], o cartão ganha uma base quase cheia. Antes era só um véu de 3 a 10% e o fundo (sol do
        // anoitecer, grade, nuvens) vazava por trás do texto.
        .background(solid ?: cardBase(p))
        .background(Brush.linearGradient(listOf(p.cardTop, p.cardBottom)))
        .border(1.dp, Brush.verticalGradient(listOf(p.highlight, p.stroke)), shape)

/** Base dos cartões (1.41.0): quase cheia, para o texto ler bem em qualquer fundo. Escura à noite, um pouco quente no anoitecer, clara de dia. */
fun cardBase(p: Palette): Color = lerp(
    Color(0xFFF8FBFF).copy(alpha = 0.90f),
    lerp(Color(0xFF10141C), Color(0xFF1A1318), p.dusk).copy(alpha = 0.86f),
    p.darkness,
)

/** Toque com profundidade: o cartão "afunda" e inclina levemente. */
@Composable
fun Modifier.pressable(enabled: Boolean = true, label: String? = null, onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.965f else 1f, spring(dampingRatio = 0.55f, stiffness = 520f), label = "s")
    val tilt by animateFloatAsState(if (pressed) 7f else 0f, spring(dampingRatio = 0.6f, stiffness = 420f), label = "t")
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationX = tilt
            cameraDistance = 14f * density
        }
        .clickable(
            interactionSource = src,
            indication = null,
            enabled = enabled,
            onClickLabel = label,
            role = Role.Button,
            onClick = onClick,
        )
}

/** Entrada suave: sobe e aparece, com atraso por posição. */
@Composable
fun Modifier.rise(index: Int = 0): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(min(index, 8) * AnimSpeed.screen(35).toLong())
        a.animateTo(1f, tween(AnimSpeed.screen(420), easing = Motion.Enter))
    }
    return this.graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 14.dp.toPx()
    }
}

/** true quando o conteúdo está dentro de um pop-up (folha ou janela). */
val LocalInSheet = staticCompositionLocalOf { false }

/**
 * Cartão de vidro. Dentro de um pop-up ele vira uma seção "lisa": sem caixa,
 * só uma linha fina em cima, para não ficar retângulo dentro de retângulo.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(radius)
    val click = if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier
    if (LocalInSheet.current) {
        Column(
            modifier
                .then(click)
                .drawBehind {
                    drawLine(p.stroke.copy(alpha = 0.9f), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
                }
                .padding(top = 12.dp, bottom = 4.dp),
            content = content,
        )
        return
    }
    Column(
        modifier
            .then(click)
            .glass(p, shape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun Tag(text: String, fg: Color, bg: Color) {
    Text(
        text,
        style = T.tiny,
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

fun Severity.fg(p: Palette): Color = when (this) {
    Severity.HIGH -> p.badText
    Severity.MEDIUM -> p.warnText
    Severity.LOW -> lerpWarnLow(p)
    Severity.INFO -> p.infoText
}

fun Severity.base(p: Palette): Color = when (this) {
    Severity.HIGH -> p.bad
    Severity.MEDIUM -> p.warn
    Severity.LOW -> androidx.compose.ui.graphics.lerp(Color(0xFF6E8BB3), Color(0xFF9FB4D1), p.darkness)
    Severity.INFO -> p.info
}

private fun lerpWarnLow(p: Palette): Color =
    androidx.compose.ui.graphics.lerp(Color(0xFF3F5C86), Color(0xFFB7C8E0), p.darkness)

/** Pequena esfera luminosa que indica a gravidade. */
@Composable
fun SeverityDot(sev: Severity, size: Dp = 14.dp) {
    val p = LocalPalette.current
    val c = sev.base(p)
    Box(
        Modifier
            .size(size)
            .shadow(size * 0.6f, CircleShape, ambientColor = c, spotColor = c)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.85f),
                    0.55f to c,
                    1f to c.copy(alpha = 0.75f),
                    center = Offset.Unspecified,
                ),
            ),
    )
}

/** Botão principal azul (cor do Hélio), com brilho de esfera. */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    val alpha by animateFloatAsState(if (enabled) 1f else 0.45f, label = "a")
    Row(
        modifier
            .heightIn(min = 50.dp)
            .pressable(enabled = enabled, onClick = onClick)
            .graphicsLayer { this.alpha = alpha }
            .then(if (PanelLook.on) Modifier else Modifier.shadow(14.dp, RoundedCornerShape(25.dp), ambientColor = p.accent, spotColor = p.accent))
            .clip(RoundedCornerShape(25.dp))
            .background(
                // 2.1.0: num painel, o botão principal tem a cor do chat
                if (PanelLook.on) Brush.linearGradient(listOf(PanelLook.accent, PanelLook.accent)) else Brush.radialGradient(
                    0f to Color(0xFF9BD1FF),
                    0.45f to Color(0xFF3D8BFF),
                    1f to Color(0xFF1D4ED8),
                    center = Offset(80f, 10f),
                    radius = 520f,
                ),
            )
            .padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = T.bodyStrong, color = if (PanelLook.on) Color(0xFF06080E) else p.onAccent, maxLines = 1)
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, color: Color? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    val c = color ?: p.text
    Box(
        modifier
            .heightIn(min = 46.dp)
            .pressable(onClick = onClick)
            .clip(RoundedCornerShape(23.dp))
            .background(c.copy(alpha = 0.08f))
            .border(1.dp, c.copy(alpha = if (PanelLook.on) 0.12f else 0.28f), RoundedCornerShape(23.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = T.bodyStrong, color = c, maxLines = 1)
    }
}

@Composable
fun IconBubble(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .size(44.dp)
            .pressable(label = label, onClick = onClick)
            .glass(p, CircleShape, elevation = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint ?: p.text, modifier = Modifier.size(20.dp))
    }
}

/** Pílula de seleção (chips de ordenação, segmentos). */
@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val bg by animateColorAsState(if (selected) (if (PanelLook.on) PanelLook.accent else p.accentSoft) else p.chip, tween(260), label = "bg")
    val fg by animateColorAsState(if (selected) (if (PanelLook.on) Color(0xFF06080E) else p.accentText) else p.muted, tween(260), label = "fg")
    val border by animateColorAsState(if (selected) (if (PanelLook.on) PanelLook.accent else p.accent).copy(alpha = 0.5f) else p.stroke, tween(260), label = "bd")
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .pressable(onClick = onClick)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = T.tiny.copy(fontSize = T.small.fontSize), color = fg, maxLines = 1)
    }
}

/** Interruptor com bolinha deslizante. */
@Composable
fun Toggle(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    val x by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "x")
    val track by animateColorAsState(if (checked) (if (PanelLook.on) PanelLook.accent else p.accent) else p.track, tween(220), label = "tr")
    Box(
        Modifier
            .size(width = 52.dp, height = 32.dp)
            .pressable(label = label) { onChange(!checked) }
            .clip(RoundedCornerShape(16.dp))
            .background(track)
            .border(1.dp, p.stroke, RoundedCornerShape(16.dp)),
    ) {
        Box(
            Modifier
                .offset(x = 4.dp + 20.dp * x, y = 4.dp)
                .size(24.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, style = T.title, color = p.text, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = T.small, color = p.muted)
    }
}

@Composable
fun KeyValue(key: String, value: String, valueColor: Color? = null, style: TextStyle = T.body) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(key, style = style, color = p.muted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(10.dp))
        Text(value, style = style.copy(fontWeight = T.bodyStrong.fontWeight), color = valueColor ?: p.text, maxLines = 1)
    }
}

/** Barra de progresso com trilho embutido e preenchimento em gradiente. */
@Composable
fun Meter(fraction: Float, colors: List<Color>, height: Dp = 6.dp) {
    val p = LocalPalette.current
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), spring(dampingRatio = 0.85f, stiffness = 90f), label = "m")
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(p.track),
    ) {
        Box(
            Modifier
                .fillMaxWidth(f)
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(Brush.horizontalGradient(colors)),
        )
    }
}

/** Ícone real do app dentro de um azulejo com volume. */
@Composable
fun AppTile(pkg: String, size: Dp = 46.dp) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(initialValue = null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(128, 128).asImageBitmap() }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(size * 0.32f)
    Box(
        Modifier
            .size(size)
            .softShadow(shape, 10.dp, p.shadow, 0.14f + 0.3f * p.darkness)
            .clip(shape)
            .background(Brush.linearGradient(listOf(p.cardTop, p.well)))
            .border(1.dp, p.highlight, shape),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b, contentDescription = null, modifier = Modifier.size(size * 0.78f))
    }
}

/** Faixa de aviso (permissões que faltam). */
@Composable
fun NoticeCard(title: String, text: String, button: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(p.warn),
            )
            Spacer(Modifier.width(10.dp))
            Text(title, style = T.bodyStrong, color = p.text)
        }
        Spacer(Modifier.height(6.dp))
        Text(text, style = T.small, color = p.muted)
        Spacer(Modifier.height(12.dp))
        PrimaryButton(button, onClick = onClick)
    }
}

@Composable
fun Bullet(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun Labeled(label: String, value: String, modifier: Modifier = Modifier, valueStyle: TextStyle = T.number) {
    val p = LocalPalette.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = T.small, color = p.muted)
        Text(value, style = valueStyle, color = p.text, maxLines = 1)
    }
}
