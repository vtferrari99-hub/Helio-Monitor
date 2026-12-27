package com.coffeelabs.monitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.ui.theme.Ic
import com.coffeelabs.monitor.ui.theme.InterFamily

private val PopBg = Color(0xF7080A10)
private val PopEdge = Color(0xFF3A4258)
private val PopInk = Color(0xFFFFFFFF)
private val PopSoft = Color(0xFFC3CBE0)
private val PopLink = Color(0xFF9DB4FF)
private val PopKey = Color(0xFFC9D2F0)
private val popShape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp)

/** O cartão dos dois pop-ups de cor: título e fechar, as amostras, e embaixo o nome da cor e o atalho para as Configurações. */
@Composable
private fun PopCard(title: String, note: String, closeLabel: String, modifier: Modifier, onMore: () -> Unit, onClose: () -> Unit, dots: @Composable () -> Unit) {
    Column(
        modifier.widthIn(max = 380.dp).raisedDark(popShape, 22.dp)
            // toque dentro do cartão não vaza para o que está atrás
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, color = PopInk),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() },
            )
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = closeLabel, onClick = onClose).semantics { contentDescription = closeLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.close, null, tint = PopKey, modifier = Modifier.size(18.dp)) }
        }
        dots()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(note, style = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, lineHeight = 18.sp, color = PopSoft), modifier = Modifier.weight(1f).padding(end = 6.dp))
            Text(
                "Mais ajustes", style = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp, color = PopLink), maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClickLabel = "Abrir as Configurações", onClick = onMore).padding(horizontal = 10.dp, vertical = 13.dp),
            )
        }
    }
}

/**
 * Pop-up "Cor dos balões": aparece logo abaixo da fala do Hélio que você tocou ([id]). Trocar a cor vale na hora, em
 * todas as falas. "Mais ajustes" abre as Configurações.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun BalloonPop(id: Long, onMore: () -> Unit) {
    if (ColorLook.pop != id) return
    BackHandler { ColorLook.pop = null }
    // a conversa rola o que faltar para o pop-up aparecer inteiro
    val show = androidx.compose.runtime.remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { show.bringIntoView() } }
    PopCard(
        "Cor dos balões", ColorLogic.balloonNote(ColorLook.balloon), "Fechar as cores dos balões", Modifier.padding(top = 2.dp).bringIntoViewRequester(show),
        onMore = { ColorLook.pop = null; onMore() }, onClose = { ColorLook.pop = null },
    ) { BalloonDots(Modifier.padding(end = 8.dp)) }
}

/** Pop-up "Cor da barra de chats": abre pela paleta no alto da barra. */
@Composable
internal fun BarPop(modifier: Modifier, onMore: () -> Unit) {
    if (!ColorLook.barPop) return
    BackHandler { ColorLook.barPop = false }
    PopCard(
        "Cor da barra de chats", ColorLogic.barNote(ColorLook.bar), "Fechar as cores da barra", modifier,
        onMore = { ColorLook.barPop = false; onMore() }, onClose = { ColorLook.barPop = false },
    ) { BarDots(Modifier.padding(end = 8.dp)) }
}
