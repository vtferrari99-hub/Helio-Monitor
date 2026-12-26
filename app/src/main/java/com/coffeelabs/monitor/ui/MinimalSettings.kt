package com.coffeelabs.monitor.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.MinimalLogic.Part
import com.coffeelabs.monitor.ui.kit.Depth
import com.coffeelabs.monitor.ui.theme.T
import com.coffeelabs.monitor.ui.theme.Helio

/** O modo minimalista (1.97.1): quais partes estão ligadas. Fica guardado só neste celular (preferências "ui"). */
object MinimalLook {
    var on by mutableStateOf(emptySet<Part>())
        private set

    fun has(part: Part): Boolean = part in on

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        on = Part.values().filter { p.getBoolean(it.key, false) }.toSet()
    }

    fun set(ctx: Context, next: Set<Part>) {
        on = next
        val e = prefs(ctx).edit()
        Part.values().forEach { e.putBoolean(it.key, it in next) }
        e.apply()
    }
}

/** Configurações → MINIMALISTA: o interruptor geral e cada parte, para escolher o que quiser. */
@Composable
internal fun MinimalSettings() {
    val ctx = LocalContext.current
    val on = MinimalLook.on
    Text("MINIMALISTA", style = T.label, color = Depth.muted)
    MinimalToggle("Modo minimalista", "Liga ou desliga todas as partes abaixo de uma vez. ${MinimalLogic.countText(on)}.", MinimalLogic.allOn(on), strong = true) {
        MinimalLook.set(ctx, MinimalLogic.master(it))
    }
    Spacer(Modifier.height(2.dp))
    Column(Modifier.padding(start = 10.dp)) {
        Part.values().forEach { part ->
            MinimalToggle(part.title, part.note, part in on) { MinimalLook.set(ctx, MinimalLogic.set(MinimalLook.on, part, it)) }
        }
    }
}

@Composable
private fun MinimalToggle(title: String, note: String, on: Boolean, strong: Boolean = false, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = if (strong) T.bodyStrong else T.body, color = Depth.text)
            Text(note, style = T.small, color = Depth.muted)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = on, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Helio.glow, checkedThumbColor = Helio.onGlow))
    }
}
