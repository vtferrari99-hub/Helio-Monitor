package com.coffeelabs.monitor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.kit.PhotoBack
import com.coffeelabs.monitor.ui.kit.PhotoLogic
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.ThemeSpeed
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.LookOrder
import com.coffeelabs.monitor.ui.theme.LookOrderNow
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.ThemeLook
import com.coffeelabs.monitor.ui.theme.Helio
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** As cores do quadradinho de cada visual (só para reconhecer na lista). A foto mostra a própria imagem. */
private fun thumb(l: ThemeLook): Brush = when (l) {
    ThemeLook.DAY -> Brush.verticalGradient(listOf(Color(0xFF7EC3FF), Color(0xFFDCEFFF)))
    ThemeLook.DUSK -> Brush.verticalGradient(listOf(Color(0xFF5B3C8F), Color(0xFFF08A4B)))
    ThemeLook.NIGHT -> Brush.verticalGradient(listOf(Color(0xFF0B1030), Color(0xFF2A4C96)))
    ThemeLook.SPACE -> Brush.radialGradient(listOf(Color(0xFF3B5BD8), Color(0xFF0A0F2E)))
    ThemeLook.RAIN -> Brush.verticalGradient(listOf(Color(0xFF141B2C), Color(0xFF3A4A66)))
    // degradê de duas cores só; o miolo preto é desenhado por cima ([FundoThumb])
    ThemeLook.HOLE -> Brush.radialGradient(listOf(Color(0xFFFF9A3C), Color(0xFF3A1D6E)))
    ThemeLook.PHOTO -> Brush.verticalGradient(listOf(Color(0xFF2B3046), Color(0xFF14172A)))
}

private fun note(l: ThemeLook): String = when (l) {
    ThemeLook.DAY -> "céu azul, chão claro"
    ThemeLook.DUSK -> "céu laranja e roxo"
    ThemeLook.NIGHT -> "horizonte e chão em grade"
    ThemeLook.SPACE -> "galáxia e planeta gigante"
    ThemeLook.RAIN -> "nuvens, chuva e trovões"
    ThemeLook.HOLE -> "disco, jatos e espiral"
    ThemeLook.PHOTO -> "imagem do seu aparelho"
}

/**
 * A tela do chat Fundos (1.88.0): a ordem do botão de visual. Setas sobem e descem, a chave pula (ficam pelo menos
 * dois ligados), "Testar a ordem" toca o botão de visual uma volta inteira e "Voltar ao padrão" desfaz tudo.
 * 2.10.0: o mesmo conteúdo ([FundosBody]) aparece em Configurações → Fundos, com a sua foto como sétimo fundo e a
 * velocidade da troca.
 */
@Composable
fun FundosPanel(
    modifier: Modifier = Modifier,
    title: String = "Fundos",
    /** O visual de agora (para destacar na lista). */
    current: ThemeLook,
    /** Um toque no botão de visual (o mesmo da barra de comandos). */
    onTheme: () -> Unit,
    /** Ir direto para a foto, logo depois de escolher a imagem. */
    onPhotoLook: () -> Unit = {},
) {
    val p = LocalPalette.current
    val next = LookOrder.next(current, LookOrderNow.state)
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        com.coffeelabs.monitor.ui.kit.PanelHead(
            "fundos", title, "a ordem do botão de visual", big = current.label, sub = "Próximo: ${next.label}",
            oldStatus = "agora: ${current.label} · próximo: ${next.label}",
        )
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FundosBody(current, onTheme, onPhotoLook, p.text, p.muted)
        }
    }
}

/** A ordem, os dois botões, a sua foto e a velocidade da troca. [text] e [muted] = as cores de quem mostra. */
@Composable
internal fun FundosBody(current: ThemeLook, onTheme: () -> Unit, onPhotoLook: () -> Unit, text: Color, muted: Color) {
    val scope = rememberCoroutineScope()
    val s = LookOrderNow.state
    var testing by remember { mutableStateOf<Job?>(null) }
    Column(
        Modifier
            .clip(RoundedCornerShape(20.dp)).background(text.copy(alpha = 0.05f)).border(1.dp, text.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
            .padding(8.dp),
    ) {
        var n = 0
        s.order.forEachIndexed { i, l ->
            val missing = l in s.gone
            val on = l !in s.off && !missing
            if (on) n++
            val here = l == current
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (here) Helio.glow.copy(alpha = 0.16f) else Color.Transparent)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (on) "$n" else "–", style = T.small, color = muted, modifier = Modifier.width(18.dp))
                FundoThumb(l, missing, muted)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(l.label + if (here) " · agora" else "", style = T.body, color = if (on) text else muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (missing) "nenhuma imagem ainda" else if (on) note(l) else "pulado", style = T.small, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FundoArrow(up = true, enabled = i > 0, label = "subir ${l.label}", text = text, muted = muted) { LookOrderNow.set(LookOrder.move(s, l, -1)) }
                FundoArrow(up = false, enabled = i < s.order.size - 1, label = "descer ${l.label}", text = text, muted = muted) { LookOrderNow.set(LookOrder.move(s, l, 1)) }
                Switch(
                    checked = on,
                    onCheckedChange = { want -> LookOrderNow.set(LookOrder.setOn(s, l, want)) },
                    // a foto só liga com uma imagem escolhida; os outros, enquanto sobrarem dois ligados
                    enabled = !missing && (!on || l == ThemeLook.PHOTO || s.base.size > LookOrder.MIN_ON),
                    colors = SwitchDefaults.colors(checkedTrackColor = Helio.glow, checkedThumbColor = Helio.onGlow),
                    modifier = Modifier.semantics { contentDescription = (if (on) "pular " else "usar ") + l.label },
                )
            }
        }
    }
    Text(LookOrder.describe(s), style = T.small, color = muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelButton(if (testing != null) "Parar o teste" else "Testar a ordem", Modifier.weight(1f), strong = true) {
            val job = testing
            if (job != null) { job.cancel(); testing = null; return@PanelButton }
            // uma volta inteira no botão de visual, no ritmo da troca escolhido, e volta para onde estava
            testing = scope.launch {
                repeat(LookOrderNow.state.on.size.coerceAtLeast(1)) {
                    onTheme()
                    delay(ThemeSpeed.ms.toLong() + 1_400L)
                }
                testing = null
            }
        }
        PanelButton("Voltar ao padrão", Modifier.weight(1f)) { LookOrderNow.set(LookOrder.State()) }
    }
    Spacer(Modifier.height(6.dp))
    PhotoBlock(current, onTheme, onPhotoLook, text, muted)
    Spacer(Modifier.height(6.dp))
    TrocaSettings()
}

/** O quadradinho de um fundo na lista. O da foto mostra a imagem; sem imagem, um tracejado com "+". */
@Composable
private fun FundoThumb(l: ThemeLook, missing: Boolean, muted: Color) {
    val shape = RoundedCornerShape(10.dp)
    val img = if (l == ThemeLook.PHOTO) PhotoBack.image else null
    Box(
        Modifier.size(40.dp).clip(shape)
            .then(if (missing) Modifier.dashed(muted, 10.dp) else Modifier.background(thumb(l)).border(1.dp, Color.White.copy(alpha = 0.12f), shape)),
        contentAlignment = Alignment.Center,
    ) {
        if (img != null && !missing) Image(bitmap = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (l == ThemeLook.HOLE) Box(Modifier.size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black))
        if (missing) Text("+", style = T.title, color = muted)
    }
}

/** Contorno tracejado (para o lugar vazio da foto). */
private fun Modifier.dashed(color: Color, corner: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    val w = 1.dp.toPx()
    drawRoundRect(
        color, topLeft = Offset(w / 2f, w / 2f), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
        cornerRadius = CornerRadius(corner.toPx()), style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
    )
}

/**
 * "Sua foto" (2.10.0): escolher, trocar ou tirar a imagem do aparelho que vira fundo, e o quanto escurecer.
 * Quem abre a galeria é o seletor de fotos do Android: o Hélio só recebe a imagem escolhida e não pede acesso às fotos.
 */
@Composable
internal fun PhotoBlock(current: ThemeLook, onTheme: () -> Unit, onPhotoLook: () -> Unit, text: Color, muted: Color) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) PhotoBack.choose(ctx, uri) { ok ->
            if (ok) {
                // a foto entra na ordem, ligada, e o Hélio já mostra ela
                LookOrderNow.photo(true)
                LookOrderNow.set(LookOrder.setOn(LookOrderNow.state, ThemeLook.PHOTO, true))
                onPhotoLook()
            }
        }
    }
    val open = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Text("Sua foto", style = T.bodyStrong, color = text)
    val img = PhotoBack.image
    if (PhotoBack.has && img != null) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp))) {
            Image(bitmap = img, contentDescription = "A imagem escolhida como fundo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = PhotoBack.dim)))
            Text(
                "Tudo tranquilo por aqui.", style = T.small, color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(16.dp)).background(ColorLook.tint(0)).padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Escurecer a foto", style = T.bodyStrong, color = text, modifier = Modifier.weight(1f))
            Text("${PhotoBack.dimPercent}%", style = T.small, color = muted)
        }
        androidx.compose.material3.Slider(
            value = PhotoLogic.dimToSlider(PhotoBack.dimPercent),
            onValueChange = { PhotoBack.setDim(ctx, PhotoLogic.dimFromSlider(it), save = false) },
            onValueChangeFinished = { PhotoBack.setDim(ctx, PhotoBack.dimPercent) },
            steps = PhotoLogic.DIM_MAX / PhotoLogic.DIM_STEP - 1,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = Helio.glow, activeTrackColor = Helio.glow, inactiveTrackColor = muted.copy(alpha = 0.3f),
                activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.semantics { contentDescription = "Escurecer a foto: ${PhotoBack.dimPercent}%" },
        )
        Text("Mais escura, as falas e os cartões ficam mais fáceis de ler.", style = T.small, color = muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton(if (PhotoBack.busy) "Abrindo…" else "Trocar", Modifier.weight(1f)) { if (!PhotoBack.busy) open() }
            PanelButton("Tirar a foto", Modifier.weight(1f)) {
                PhotoBack.remove(ctx)
                LookOrderNow.photo(false)
                // estava na foto: o botão de visual anda para o próximo fundo
                if (current == ThemeLook.PHOTO) onTheme()
            }
        }
        Text("Com risco no aparelho, a foto dá lugar ao fundo vermelho de alerta.", style = T.small, color = muted)
    } else {
        Box(Modifier.fillMaxWidth().height(96.dp).dashed(muted, 16.dp), contentAlignment = Alignment.Center) {
            Text(if (PhotoBack.busy || PhotoBack.has) "Abrindo a imagem…" else "Nenhuma imagem escolhida", style = T.small, color = muted)
        }
        PanelButton(if (PhotoBack.busy) "Abrindo…" else "Escolher imagem do aparelho", Modifier.fillMaxWidth(), strong = !PhotoBack.busy) { if (!PhotoBack.busy) open() }
    }
    if (PhotoBack.failed) Text("Não consegui abrir essa imagem. Tente outra.", style = T.small, color = Depth.danger)
    Text(
        "O Hélio abre o seletor de fotos do Android e só enxerga a imagem que você escolher; não pede acesso à galeria. A imagem é copiada para dentro do Hélio sem o local e a data da foto, e não sai do celular nem vai para a cópia do Drive.",
        style = T.small, color = muted,
    )
}

@Composable
private fun FundoArrow(up: Boolean, enabled: Boolean, label: String, text: Color, muted: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 36.dp, height = 48.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val c = (if (enabled) text else muted.copy(alpha = 0.35f))
            val st = 2.dp.toPx()
            val w = size.width
            val h = size.height
            val (y0, y1) = if (up) h * 0.7f to h * 0.3f else h * 0.3f to h * 0.7f
            drawLine(c, Offset(w * 0.15f, y0), Offset(w * 0.5f, y1), st, StrokeCap.Round)
            drawLine(c, Offset(w * 0.5f, y1), Offset(w * 0.85f, y0), st, StrokeCap.Round)
        }
    }
}
