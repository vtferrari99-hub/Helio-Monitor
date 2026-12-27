package com.coffeelabs.monitor.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.control.NowPlaying
import com.coffeelabs.monitor.ui.theme.Grotesk
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.InterFamily
import kotlin.math.roundToInt

private val CoverInk = Color.White
private val CoverSoft = Color(0xFFE3E8F6)
private val CoverGold = Color(0xFFFFC42E)
private val CoverGoldInk = Color(0xFF2A1D00)
private val textShade = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f)

/**
 * Pop-up do som (2.9.0; menor desde a 2.9.1): a capa da música preenche o pop-up inteiro, clara em cima e escurecendo para baixo, onde
 * ficam o nome, o artista, o tempo, as três teclas e o volume deitado. Sem capa (o tocador não mandou, ou falta o
 * acesso a notificações), o fundo é marrom-escuro; sem o acesso, ele diz como ligar e traz o botão.
 *
 * [helioSlot]: o Hélio voou para o canto de cima do pop-up (celular fechado, ou Hélio no alto). Senão o pop-up abre logo
 * acima do Hélio, com a ponta de baixo, à esquerda, apontando para ele. [compact]: teclado aberto, sobra pouca tela.
 * A capa só é mostrada: fica na memória enquanto a música é a mesma, nunca é guardada nem enviada.
 */
@Composable
internal fun CoverSoundCard(
    track: NowPlaying.Track?, playing: Boolean, access: Boolean, volume: Int, helioSlot: Boolean, compact: Boolean,
    onPrev: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit, onVolume: (Int) -> Unit, onDragging: (Boolean) -> Unit, onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val title = DockLogic.clean(track?.title)
    val sub = DockLogic.coverSub(DockLogic.clean(track?.artist, 50), DockLogic.clean(track?.app, 30), playing, access)
    val duration = track?.durationMs ?: 0L
    val cover = track?.cover
    val art = remember(cover) { cover?.let { runCatching { it.asImageBitmap() }.getOrNull() } }
    val shape = if (helioSlot) RoundedCornerShape(22.dp) else RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 8.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < DockLogic.SOUND_NARROW.dp
        val tall = DockLogic.soundHeight(narrow, compact, access).dp
        Box(
            Modifier.fillMaxWidth().heightIn(min = tall)
                .layeredShade(22.dp, 28.dp, 16.dp, 0.8f)
                .clip(shape).background(Color(0xFF0B0D14)).border(1.dp, Color.White.copy(alpha = 0.2f), shape)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            if (art != null) Image(art, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(0xFF5A3D08), Color(0xFF0A0804)))))
            // claro em cima (a capa aparece), escuro embaixo (o texto e as teclas se leem em qualquer capa)
            // Três faixas, cada uma com um degradê de duas cores só (0 → 12% até 26% da altura, 12 → 70% até 39%, 70 → 95% até
            // o fim). Um degradê único de quatro paradas derrubava o celular virtual de teste; assim o desenho é o mesmo.
            Box(
                Modifier.matchParentSize().drawBehind {
                    val a = size.height * 0.26f
                    val b = size.height * 0.39f
                    fun band(from: Float, to: Float, c1: Color, c2: Color) =
                        drawRect(Brush.verticalGradient(listOf(c1, c2), startY = from, endY = to), topLeft = Offset(0f, from), size = Size(size.width, to - from))
                    band(0f, a, Color(0x0006080E), Color(0x1F06080E))
                    band(a, b, Color(0x1F06080E), Color(0xB306080E))
                    band(b, size.height, Color(0xB306080E), Color(0xF206080E))
                },
            )
            Column(
                Modifier.fillMaxWidth().heightIn(min = tall).padding(start = 14.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
            ) {
                // no alto, o canto de cima à esquerda é do Hélio: o texto começa abaixo dele
                if (helioSlot) Spacer(Modifier.height(54.dp))
                Column(Modifier.padding(end = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (playing) EqBars()
                        Text(
                            DockLogic.label(playing, track != null).uppercase(),
                            style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.6.sp, color = CoverSoft, shadow = textShade),
                            maxLines = 1,
                        )
                    }
                    Text(
                        DockLogic.title(title, playing),
                        style = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 23.sp, color = CoverInk, shadow = textShade),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
                    )
                    if (sub.isNotEmpty()) Text(
                        sub, style = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, lineHeight = 17.sp, color = CoverSoft, shadow = textShade),
                        maxLines = if (access) 1 else 3, overflow = TextOverflow.Ellipsis,
                    )
                    if (DockLogic.hasProgress(duration)) {
                        val at = DockLogic.progress(track?.positionMs ?: 0L, duration)
                        Box(
                            Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.28f))
                                .semantics { contentDescription = "Andamento da música: ${(at * 100f).roundToInt()}%" },
                        ) { Box(Modifier.fillMaxWidth(at).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White)) }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics { }) {
                            Text(DockLogic.clock(track?.positionMs ?: 0L), style = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 14.sp, color = CoverSoft, shadow = textShade), maxLines = 1)
                            Spacer(Modifier.weight(1f))
                            Text(DockLogic.clock(duration), style = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 14.sp, color = CoverSoft, shadow = textShade), maxLines = 1)
                        }
                    }
                    if (!access) Box(
                        Modifier.padding(top = 6.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xF03D2A00))
                            .border(1.dp, Color(0xFFC79A1E), RoundedCornerShape(20.dp))
                            .clickable(role = Role.Button, onClickLabel = "Abrir o acesso a notificações do Android") {
                                runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("Ligar acesso", style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color.White), maxLines = 1) }
                }
                val keys: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CoverKey(Ic.skipPrev, "Música anterior", 40, strong = false, onClick = onPrev)
                        CoverKey(if (playing) Ic.pause else Ic.play, if (playing) "Pausar" else "Tocar", 46, strong = true, onClick = onToggle)
                        CoverKey(Ic.skipNext, "Próxima música", 40, strong = false, onClick = onNext)
                    }
                }
                when (DockLogic.soundRows(narrow, compact)) {
                    1 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        keys()
                        CoverVolume(volume, onVolume, onDragging, Modifier.weight(1f))
                    }
                    2 -> { keys(); CoverVolume(volume, onVolume, onDragging, Modifier.fillMaxWidth()) }
                    // tela estreita com o teclado aberto: só as teclas (o volume segue nos botões do celular)
                    else -> keys()
                }
            }
            Box(
                // o desenho tem 36 dp; a área de toque continua com 44
                Modifier.align(Alignment.TopEnd).padding(2.dp).size(44.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Fechar o som", onClick = onClose).semantics { contentDescription = "Fechar o som" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0x9E06080E)).border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Ic.close, null, tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/** Tecla redonda com volume: a do meio é dourada (com o desenho escuro) e maior. */
@Composable
private fun CoverKey(icon: ImageVector, label: String, sizeDp: Int, strong: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(sizeDp.dp)
            .layeredShade((sizeDp / 2).dp, 6.dp, 5.dp, if (strong) 0.7f else 0.5f)
            .clip(CircleShape)
            .background(
                if (strong) Brush.verticalGradient(listOf(Color(0xFFFFE27A), Color(0xFFC79A1E)))
                else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.2f), Color.White.copy(alpha = 0.07f))),
            )
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (strong) 0.5f else 0.3f), Color.White.copy(alpha = 0.06f))), CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = if (strong) CoverGoldInk else Color.White, modifier = Modifier.size(if (strong) 20.dp else 17.dp)) }
}

/**
 * Volume deitado: o alto-falante, a barra e o número. A barra é desenhada aqui (trilho, parte cheia e pino), como a
 * barra em pé de antes: toque em qualquer ponto ou arraste o dedo. Esquerda = 0%, direita = 100%.
 */
@Composable
private fun CoverVolume(volume: Int, onChange: (Int) -> Unit, onDragging: (Boolean) -> Unit, modifier: Modifier) {
    val change by rememberUpdatedState(onChange)
    val drag by rememberUpdatedState(onDragging)
    val fill by animateFloatAsState(volume.coerceIn(0, 100) / 100f, tween(120), label = "volume")
    Row(modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Ic.speaker, null, tint = Color(0xFFC9D1E6), modifier = Modifier.size(16.dp))
        Box(
            Modifier.weight(1f).height(40.dp)
                .semantics {
                    contentDescription = "Volume da mídia"
                    progressBarRangeInfo = ProgressBarRangeInfo(volume.toFloat(), 0f..100f, 9)
                    setProgress { v -> change(v.roundToInt()); true }
                }
                .pointerInput(Unit) { detectTapGestures { change(DockLogic.volumeAtX(it.x, size.width.toFloat())) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag(true) },
                        onDragEnd = { drag(false) },
                        onDragCancel = { drag(false) },
                    ) { c, _ ->
                        c.consume()
                        change(DockLogic.volumeAtX(c.position.x, size.width.toFloat()))
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val h = 6.dp.toPx()
                val y = (size.height - h) / 2f
                val r = CornerRadius(h / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.28f), topLeft = Offset(0f, y), size = Size(size.width, h), cornerRadius = r)
                val w = size.width * fill
                if (w > 0.5f) drawRoundRect(CoverGold, topLeft = Offset(0f, y), size = Size(w, h), cornerRadius = r)
                // o pino, com uma sombra curta embaixo
                val knob = 8.dp.toPx()
                val x = if (size.width > knob * 2f) w.coerceIn(knob, size.width - knob) else size.width / 2f
                drawCircle(Color.Black.copy(alpha = 0.35f), knob + 1.dp.toPx(), Offset(x, size.height / 2f + 1.5.dp.toPx()))
                drawCircle(Color.White, knob, Offset(x, size.height / 2f))
            }
        }
        Text(
            "$volume%", style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Color.White, shadow = textShade),
            maxLines = 1, modifier = Modifier.width(34.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}
