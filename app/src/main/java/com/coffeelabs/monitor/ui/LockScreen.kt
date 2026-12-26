package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.Orb
import com.coffeelabs.monitor.ui.kit.PrimaryButton
import com.coffeelabs.monitor.ui.kit.HelioScene
import com.coffeelabs.monitor.ui.theme.LocalPalette
import com.coffeelabs.monitor.ui.theme.T

/** Tela de trava do Hélio: nada do chat aparece até a digital ou o PIN. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val p = LocalPalette.current
    // já abre o pedido da digital ao aparecer
    LaunchedEffect(Unit) { onUnlock() }
    Box(Modifier.fillMaxSize().background(p.bg)) {
        HelioScene()
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Orb(diameter = 120.dp)
            Spacer(Modifier.height(28.dp))
            Text("Hélio protegido", style = T.title, color = p.text)
            Spacer(Modifier.height(8.dp))
            Text("Use sua digital ou o PIN do celular para abrir.", style = T.body, color = p.muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            PrimaryButton("Desbloquear", Modifier.fillMaxWidth(), onClick = onUnlock)
        }
    }
}
