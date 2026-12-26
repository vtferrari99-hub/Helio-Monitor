package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.coffeelabs.monitor.SettingsState
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.theme.T

/**
 * Configurações do Hélio (1.37.0), no mesmo visual dos outros pop-ups. Duas partes:
 * - como o Hélio te chama (salvar ou tirar o nome);
 * - conta do Drive: se está conectado, a última cópia e, ao tocar em "Verificar conta", o e-mail da conta ativa
 *   (perguntado ao Google na hora, pelo conector do Drive) e se é a mesma do dono do Hélio.
 * O e-mail aparece escondido ("vi***@gmail.com") até você tocar em Mostrar.
 * 1.47.0: Teclado: a velocidade de abrir e de fechar, com um teste ali mesmo.
 * 1.102.0: ANIMAÇÕES: a velocidade da abertura, dos pop-ups, das telas e da esfera ([AnimSpeedSettings]).
 * 1.52.0: o fundo (Original ou Espaço) saiu daqui: o espaço virou um passo do botão de visual, na seção de comandos.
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
) {
    var name by rememberSaveable(ui.name) { mutableStateOf(ui.name.orEmpty()) }
    var show by remember { mutableStateOf(false) }
    val fmt = remember { java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR")) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Panel {
            Text("Configurações", style = T.title, color = Depth.text)
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // ---------- nome ----------
                Text("COMO O HÉLIO TE CHAMA", style = T.label, color = Depth.muted)
                Field("Nome", name, { name = it })
                val problem = SettingsLogic.nameProblem(name)
                Text(
                    problem ?: if (ui.name == null) "Sem nome guardado: ele cumprimenta sem nome." else "Hoje ele te chama de ${ui.name}. Fica só neste celular.",
                    style = T.small, color = if (problem != null) Depth.danger else Depth.muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.name != null) PanelButton("Tirar o nome", Modifier.weight(1f)) { name = ""; onSaveName("") }
                    val can = SettingsLogic.canSaveName(name, ui.name)
                    PanelButton("Salvar", Modifier.weight(1f), strong = can) { if (can) onSaveName(name) }
                }

                // ---------- fundo (1.87.0): velocidade da troca e o buraco negro ----------
                Look2Settings()
                BackdropSettings()
                MinimalSettings()

                // ---------- animações (1.102.0) ----------
                AnimSpeedSettings()

                // ---------- teclado (1.47.0) ----------
                Text("TECLADO", style = T.label, color = Depth.muted)
                KeyboardPaceEditor(pace, onPace)

                // ---------- Drive ----------
                Text("CONTA DO DRIVE", style = T.label, color = Depth.muted)
                Text(if (ui.driveOn) "Drive conectado. ✓" else "Drive não conectado.", style = T.bodyStrong, color = Depth.text)
                if (ui.driveOn && ui.driveLast > 0) Text("Última cópia: ${fmt.format(java.util.Date(ui.driveLast))}.", style = T.small, color = Depth.muted)
                ui.owner?.let { Text("Dono do Hélio: ${SettingsLogic.mask(it)}", style = T.small, color = Depth.muted) }
                when {
                    ui.checking -> Text("Perguntando ao Google qual é a conta…", style = T.small, color = Depth.muted)
                    ui.driveError != null -> Text("Não consegui verificar: ${ui.driveError}.", style = T.small, color = Depth.danger)
                    ui.driveEmail != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Conta ativa", style = T.small, color = Depth.muted)
                                Text(if (show) ui.driveEmail else SettingsLogic.mask(ui.driveEmail), style = T.bodyStrong, color = Depth.text)
                            }
                            PanelButton(if (show) "Esconder" else "Mostrar") { show = !show }
                        }
                        val m = SettingsLogic.match(ui.driveEmail, ui.owner)
                        Text(SettingsLogic.matchLine(m), style = T.small, color = if (m == SettingsLogic.Match.OTHER) Depth.danger else Depth.muted)
                    }
                    ui.driveChecked -> Text("O Google não informou o e-mail desta conta.", style = T.small, color = Depth.muted)
                }
                if (ui.driveOn) PanelButton(if (ui.checking) "Verificando…" else "Verificar conta", Modifier.fillMaxWidth(), strong = !ui.checking) { if (!ui.checking) onCheckDrive() }
                else PanelButton("Conectar o Drive", Modifier.fillMaxWidth(), strong = true, onClick = onConnectDrive)
                Text(
                    "A verificação pergunta ao Google só o e-mail da conta, pelo conector \"Backup no Drive\". Nada mais sai do celular.",
                    style = T.small, color = Depth.muted,
                )
            }
            PanelButton("Fechar", Modifier.fillMaxWidth(), onClick = onClose)
        }
    }
}

/**
 * 1.47.0: velocidade de abrir e de fechar. Dois controles deslizantes (de 0,20 s a 2,00 s, de 50 em 50 ms), cada um com o
 * tempo e o jeito ("calmo", "bem calmo"); embaixo, um campo de mentira com o botão dourado para testar a fusão sem sair
 * daqui. Arrastar já vale para o teste; ao soltar, fica guardado.
 */
@Composable
private fun KeyboardPaceEditor(pace: KeyboardPace.Pace, onPace: (Int, Int) -> Unit) {
    var open by remember(pace.openMs) { mutableStateOf(pace.openMs) }
    var close by remember(pace.closeMs) { mutableStateOf(pace.closeMs) }
    Text(
        "O teclado em si é do Android e não muda de velocidade. Aqui você ajusta tudo do Hélio que anda junto com ele: o botão dourado que se funde no Enviar, o Hélio que encolhe e cresce e a barra de escrever, que desce no seu tempo.",
        style = T.small, color = Depth.muted,
    )
    PaceRow("Abrir", open, { open = it }, { onPace(open, close) })
    PaceRow("Fechar", close, { close = it }, { onPace(open, close) })

    // teste: o mesmo botão do chat, no tempo escolhido
    var demo by remember { mutableStateOf(false) }
    val t by androidx.compose.animation.core.animateFloatAsState(
        if (demo) 1f else 0f,
        androidx.compose.animation.core.tween(if (demo) open else close, easing = androidx.compose.animation.core.LinearEasing),
        label = "testeTeclado",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Depth.muted.copy(alpha = 0.14f))
                .border(1.dp, if (demo) com.coffeelabs.monitor.ui.theme.Helio.glow.copy(alpha = 0.7f) else Depth.muted.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
                .clickable { demo = !demo }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(if (demo) "Escrevendo…" else "Toque aqui para testar", style = T.small, color = Depth.muted)
        }
        Spacer(Modifier.width(8.dp))
        FusionButton(
            t = t, turn = 0f, menuOpen = false, ready = demo, fused = demo, pace = KeyboardPace.Pace(open, close),
            onSend = { demo = false }, onMenu = { demo = true },
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelButton(if (demo) "Fechar (teste)" else "Abrir (teste)", Modifier.weight(1f), strong = true) { demo = !demo }
        val isDefault = open == KeyboardPace.OPEN_DEFAULT && close == KeyboardPace.CLOSE_DEFAULT
        PanelButton("Padrão", Modifier.weight(1f), strong = false) {
            if (!isDefault) { open = KeyboardPace.OPEN_DEFAULT; close = KeyboardPace.CLOSE_DEFAULT; onPace(open, close) }
        }
    }
}

@Composable
private fun PaceRow(label: String, ms: Int, onChange: (Int) -> Unit, onDone: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = T.bodyStrong, color = Depth.text, modifier = Modifier.weight(1f))
            Text("${KeyboardPace.label(ms)} · ${KeyboardPace.feel(ms)}", style = T.small, color = Depth.muted)
        }
        androidx.compose.material3.Slider(
            value = KeyboardPace.toSlider(ms),
            onValueChange = { onChange(KeyboardPace.fromSlider(it)) },
            onValueChangeFinished = onDone,
            steps = (KeyboardPace.MAX - KeyboardPace.MIN) / KeyboardPace.STEP - 1,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = com.coffeelabs.monitor.ui.theme.Helio.glow,
                activeTrackColor = com.coffeelabs.monitor.ui.theme.Helio.glow,
                inactiveTrackColor = Depth.muted.copy(alpha = 0.3f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.semantics { contentDescription = "Velocidade de $label: ${KeyboardPace.label(ms)}" },
        )
    }
}
