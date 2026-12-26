package com.coffeelabs.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.coffeelabs.monitor.brain.BackupCrypto
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

/**
 * Senha do backup: digitada só aqui, nunca na conversa (assim ela não fica guardada em chat nenhum).
 * [restore] = abrir uma cópia que já está no Drive; senão, criar/trocar a senha (pede duas vezes).
 */
@Composable
fun BackupPassDialog(restore: Boolean, onCancel: () -> Unit, onDone: (String) -> Unit) {
    // "remember" (e não "rememberSaveable"): a senha não é gravada em lugar nenhum, nem ao girar a tela
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    // 1.3.2: senha sorteada (5 palavras) aparece na tela para você anotar
    var drawn by remember { mutableStateOf<String?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val words = remember { com.coffeelabs.monitor.store.SeedVault.wordSet(ctx) }
    val problem = when {
        restore -> null
        pass.isEmpty() -> null
        else -> BackupCrypto.passProblem(pass, words) ?: if (again.isNotEmpty() && again != pass) "As duas senhas estão diferentes." else null
    }
    val ready = if (restore) pass.isNotEmpty() else pass.isNotEmpty() && pass == again && BackupCrypto.passProblem(pass, words) == null
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Panel {
            Text(if (restore) "Restaurar do Drive" else "Senha do backup", style = T.title, color = com.coffeelabs.monitor.ui.kit.Depth.text)
            Text(
                if (restore) "Digite a senha que você criou para o backup. Os chats deste celular serão trocados pelos da cópia."
                else "Ela fecha a cópia antes de sair do celular. Sequência, palavra comum ou ano não passam: o mais forte é sortear 5 palavras. Guarde bem: sem ela a cópia não abre, e não existe como recuperar.",
                style = T.small, color = com.coffeelabs.monitor.ui.kit.Depth.muted,
            )
            if (!restore && words.isNotEmpty()) {
                PanelButton("Gerar senha (5 palavras)", Modifier.fillMaxWidth()) {
                    val g = com.coffeelabs.monitor.brain.PassStrength.generate(words.toList())
                    drawn = g; pass = g; again = g
                }
                drawn?.takeIf { it == pass }?.let {
                    Text("Anote no papel:", style = T.small, color = com.coffeelabs.monitor.ui.kit.Depth.muted)
                    Text(it, style = T.bodyStrong, color = com.coffeelabs.monitor.ui.kit.Depth.text)
                }
            }
            Field("Senha do backup", pass, { pass = it; if (it != drawn) drawn = null }, password = drawn == null || drawn != pass)
            if (!restore) Field("Repita a senha", again, { again = it }, password = drawn == null || drawn != pass)
            problem?.let { Text(it, style = T.small, color = com.coffeelabs.monitor.ui.kit.Depth.danger) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PanelButton("Cancelar", Modifier.weight(1f), onClick = onCancel)
                PanelButton(if (restore) "Restaurar" else "Guardar", Modifier.weight(1f), strong = ready) { if (ready) onDone(pass) }
            }
        }
    }
}
