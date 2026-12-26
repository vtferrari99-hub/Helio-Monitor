package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.kit.depthKey
import com.coffeelabs.monitor.ui.kit.depthPanel
import com.coffeelabs.monitor.ui.kit.depthWell
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

/** Câmera aberta no pop-up. [url] tem a senha: nunca é mostrada nem guardada em texto. */
data class CamView(val id: String, val name: String, val url: String, val index: Int, val total: Int)

private val panelShape = RoundedCornerShape(26.dp)

@Composable
internal fun Panel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            // 1.0.0: pop-ups no mesmo visual da lista de chats (preto, peças em cinza com volume)
            .depthPanel(panelShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
internal fun PanelButton(text: String, modifier: Modifier = Modifier, strong: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        style = T.bodyStrong,
        color = if (strong && com.coffeelabs.monitor.ui.kit.PanelLook.on) Color(0xFF06080E) else if (strong) com.coffeelabs.monitor.ui.kit.Depth.strongText else com.coffeelabs.monitor.ui.kit.Depth.text,
        textAlign = TextAlign.Center,
        modifier = modifier
            .heightIn(min = 44.dp)
            .then(
                // 2.1.0: dentro de um painel, chapado e na cor do chat
                if (com.coffeelabs.monitor.ui.kit.PanelLook.on) Modifier.clip(shape).background(if (strong) com.coffeelabs.monitor.ui.kit.PanelLook.accent else com.coffeelabs.monitor.ui.kit.Depth.text.copy(alpha = 0.08f))
                else Modifier.depthKey(shape, strong),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    )
}

/** Pop-up com o vídeo ao vivo. Fechar o pop-up desliga o vídeo. O som fica mudo. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun CameraViewer(v: CamView, onPrev: () -> Unit, onNext: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var status by remember(v.id) { mutableStateOf<String?>("Conectando na câmera…") }
    val player = remember(v.id) {
        ExoPlayer.Builder(ctx.applicationContext).build().apply {
            setMediaSource(RtspMediaSource.Factory().setForceUseRtpTcp(true).setTimeoutMs(8000).createMediaSource(MediaItem.fromUri(v.url)))
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(v.id) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) status = null }
            override fun onPlayerError(error: PlaybackException) {
                // sem detalhes técnicos na tela (o endereço tem a senha)
                status = "Não consegui abrir o vídeo. Confira se a câmera está ligada e no mesmo Wi-Fi; se você trocou a senha dela, remova e adicione de novo."
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📷 ${v.name}", style = T.title, color = com.coffeelabs.monitor.ui.kit.Depth.text, modifier = Modifier.weight(1f), maxLines = 1)
                Text("● ao vivo  ${v.index}/${v.total}", style = T.small, color = com.coffeelabs.monitor.ui.kit.Depth.muted)
            }
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { c -> PlayerView(c).apply { useController = false; this.player = player } },
                    update = { it.player = player },
                    modifier = Modifier.fillMaxSize(),
                )
                status?.let { Text(it, style = T.small, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(18.dp)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (v.total > 1) {
                    PanelButton("◀ Anterior", Modifier.weight(1f), onClick = onPrev)
                    PanelButton("Próxima ▶", Modifier.weight(1f), onClick = onNext)
                }
                PanelButton("Fechar", Modifier.weight(1f), strong = v.total <= 1, onClick = onClose)
            }
        }
    }
}

@Composable
internal fun Field(label: String, value: String, onChange: (String) -> Unit, password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text) {
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label.uppercase(), style = T.label, color = com.coffeelabs.monitor.ui.kit.Depth.muted)
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(64)) },
            singleLine = true,
            textStyle = T.body.copy(color = com.coffeelabs.monitor.ui.kit.Depth.text),
            cursorBrush = SolidColor(Helio.glow),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, autoCorrectEnabled = false),
            modifier = Modifier
                .fillMaxWidth()
                .depthWell(shape)
                .padding(horizontal = 12.dp, vertical = 11.dp),
        )
    }
}

/** Cadastro da câmera: nome, endereço, usuário e senha (a senha não aparece na conversa). */
@Composable
fun CameraAddDialog(ip: String, onCancel: () -> Unit, onSave: (name: String, ip: String, user: String, pass: String) -> Unit) {
    var name by rememberSaveable(ip) { mutableStateOf("") }
    var addr by rememberSaveable(ip) { mutableStateOf(ip) }
    var user by rememberSaveable(ip) { mutableStateOf("admin") }
    var pass by remember(ip) { mutableStateOf("") }
    val ready = name.isNotBlank() && addr.isNotBlank() && user.isNotBlank() && pass.isNotEmpty()
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Panel {
            Text("Adicionar câmera", style = T.title, color = com.coffeelabs.monitor.ui.kit.Depth.text)
            Text("Usuário e senha são os da própria câmera. Ficam criptografados só neste celular.", style = T.small, color = com.coffeelabs.monitor.ui.kit.Depth.muted)
            Field("Nome (ex.: Garagem)", name, { name = it })
            Field("Endereço na rede", addr, { addr = it.filter { ch -> ch.isDigit() || ch == '.' } }, keyboard = KeyboardType.Decimal)
            Field("Usuário da câmera", user, { user = it })
            Field("Senha da câmera", pass, { pass = it }, password = true)
            Spacer(Modifier.padding(top = 2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PanelButton("Cancelar", Modifier.weight(1f), onClick = onCancel)
                PanelButton("Conectar", Modifier.weight(1f), strong = ready) { if (ready) onSave(name.trim(), addr.trim(), user.trim(), pass) }
            }
        }
    }
}
