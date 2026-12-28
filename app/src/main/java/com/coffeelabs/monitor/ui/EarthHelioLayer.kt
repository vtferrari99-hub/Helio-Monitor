package com.coffeelabs.monitor.ui

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.coffeelabs.monitor.ui.kit.HelioBodyArt
import com.coffeelabs.monitor.ui.kit.HelioSheets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * O Hélio de corpo inteiro no chat Earth (1.2.0): fica no meio da Terra e reage ao planeta (anda, corre, voa nas
 * viagens, comemora na chegada, senta quando nada acontece). As regras são do [com.coffeelabs.monitor.ui.kit.EarthHelio];
 * o desenho, do [HelioBodyArt].
 *
 * - Os desenhos (duas folhas) só são abertos com o chat Earth na tela, e soltos quando você sai dele.
 * - O movimento acompanha a taxa da tela (120 Hz onde tem). Sentado e quieto, redesenha a 30 por segundo.
 * - Com as animações do sistema desligadas ele fica parado, no lugar, só acompanhando o tamanho da Terra.
 * - Durante a aula dos gestos (primeira vez no chat) ele sai da frente, para o desenho do gesto aparecer.
 */
@Composable
internal fun EarthHelioLayer(visible: Boolean, modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT < 33) return // a Terra só existe do Android 13 em diante
    val ctx = LocalContext.current.applicationContext
    val v = EarthView
    val helio = v.helio
    val tick = remember { mutableIntStateOf(0) }
    val sheets by produceState<HelioSheets?>(null, visible) {
        value = if (visible) withContext(Dispatchers.IO) { HelioBodyArt.load(ctx) } else null
    }

    LaunchedEffect(visible, sheets != null) {
        if (!visible || sheets == null) return@LaunchedEffect
        helio.reset()
        var last = 0L
        var shown = 0L
        while (true) {
            withFrameNanos { t ->
                val moving = ValueAnimator.areAnimatorsEnabled()
                val dt = if (last == 0L || !moving) 0f else ((t - last) / 1e9f).coerceIn(0f, 0.1f)
                last = t
                val before = helio.s
                helio.step(dt, v.motion.cam, v.motion.goal, v.r0)
                val slow = !moving || helio.calm
                val skip = slow && helio.s == before && t - shown < 33_000_000L
                if (!skip) { shown = t; tick.intValue += 1 }
            }
        }
    }

    Canvas(modifier.clearAndSetSemantics { }) {
        tick.intValue
        val sh = sheets ?: return@Canvas
        if (v.r0 <= 0f || v.step in 0..2) return@Canvas
        drawIntoCanvas { HelioBodyArt.scene(it.nativeCanvas, sh, helio, size.width / 2f, size.height * 0.455f) }
    }
}
