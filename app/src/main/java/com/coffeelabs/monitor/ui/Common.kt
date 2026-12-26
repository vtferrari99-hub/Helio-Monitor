package com.coffeelabs.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T

/** Espaço das barras do sistema + do dock flutuante. */
@Composable
fun screenPadding(bottomExtra: Dp = 120.dp): PaddingValues {
    // 1.63.0: o mesmo espaço com a barra do Android escondida (a barra do Hélio fica nele)
    val top = helioTopInset()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(start = 16.dp, end = 16.dp, top = top + 20.dp, bottom = bottom + bottomExtra)
}

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color? = null,
    eyebrow: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (eyebrow != null) Text(eyebrow, style = T.small, color = p.muted)
            Text(title, style = T.display, color = p.text)
            if (subtitle != null) Text(subtitle, style = T.small, color = subtitleColor ?: p.muted)
        }
        if (trailing != null) trailing()
    }
}
