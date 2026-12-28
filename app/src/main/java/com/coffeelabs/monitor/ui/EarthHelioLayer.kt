package com.coffeelabs.monitor.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.coffeelabs.monitor.ui.kit.EarthHelio
import com.coffeelabs.monitor.ui.kit.HelioBodyArt
import com.coffeelabs.monitor.ui.kit.HelioSheets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val PREFS = "earth"
private const val CORNER = "helio_canto"

/**
 * O Hélio de corpo inteiro no chat Earth. As regras são do [EarthHelio]; o desenho, do [HelioBodyArt].
 *
 * 1.4.0: ele fica de prontidão num canto da tela (de fábrica, o de cima à direita) e um toque nele faz ele voar
 * para o canto seguinte. O canto escolhido fica guardado neste celular.
 *
 * - Os desenhos (duas folhas) só são abertos com o chat Earth na tela, e soltos quando você sai dele.
 * - O movimento acompanha a taxa da tela (120 Hz onde tem). Sentado e quieto, redesenha a 30 por segundo.
 * - Com as animações do sistema desligadas ele fica parado no canto; o toque ainda troca de canto, sem o voo.
 * - Durante a aula dos gestos (primeira vez no chat) ele sai da frente, para o desenho do gesto aparecer.
 */
@Composable
internal fun EarthHelioLayer(visible: Boolean, modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT < 33) return // a Terra só existe do Android 13 em diante
    val ctx = LocalContext.current.applicationContext
    val den = LocalDensity.current
    val v = EarthView
    val helio = v.helio
    val tick = remember { mutableIntStateOf(0) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    // o canto de agora, para a área de toque acompanhar (o desenho em si não passa pela composição)
    var corner by remember { mutableStateOf(helio.corner) }
    val sheets by produceState<HelioSheets?>(null, visible) {
        value = if (visible) withContext(Dispatchers.IO) { HelioBodyArt.load(ctx) } else null
    }
    LaunchedEffect(Unit) {
        val saved = withContext(Dispatchers.IO) { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(CORNER, 0) }
        helio.put(EarthHelio.Corner.of(saved))
        corner = helio.corner
    }

    fun field(): EarthHelio.Field = with(den) {
        val w = box.width.toFloat()
        val h = box.height.toFloat()
        EarthHelio.Field(w, h, EarthHelio.body(w, h, 76.dp.toPx(), 120.dp.toPx()), 14.dp.toPx(), 4.dp.toPx(), 176.dp.toPx())
    }

    LaunchedEffect(visible, sheets != null) {
        if (!visible || sheets == null) return@LaunchedEffect
        helio.reset()
        var last = 0L
        var shown = 0L
        while (true) {
            withFrameNanos { t ->
                val moving = ValueAnimator.areAnimatorsEnabled()
                // sem animações ele fica parado; só a troca de canto anda, e de uma vez (vira um salto, sem o voo)
                val busy = helio.mode == EarthHelio.Mode.MOVE || helio.mode == EarthHelio.Mode.PARTY
                val dt = if (last == 0L) 0f else if (!moving) (if (busy) 0.1f else 0f) else ((t - last) / 1e9f).coerceIn(0f, 0.1f)
                last = t
                val before = helio.s
                helio.step(dt, v.motion.cam, v.motion.goal, field())
                val slow = !moving || helio.calm
                val skip = slow && helio.s == before && t - shown < 33_000_000L
                if (!skip) { shown = t; tick.intValue += 1 }
            }
        }
    }

    Box(modifier.onSizeChanged { box = it }) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            tick.intValue
            val sh = sheets ?: return@Canvas
            if (v.step in 0..2) return@Canvas
            drawIntoCanvas { HelioBodyArt.scene(it.nativeCanvas, sh, helio) }
        }
        // a área de toque fica no canto onde ele está; durante o voo ela já espera no canto de chegada
        if (sheets != null && box.width > 0 && v.step !in 0..2) {
            val f = field()
            val (px, py) = EarthHelio.spot(corner, f)
            val bw = f.body * 0.84f
            val bh = f.body * (1.1f + EarthHelio.HOVER)
            Box(
                Modifier
                    .offset { IntOffset((px - bw / 2f).roundToInt(), (py - bh + f.body * 0.06f).roundToInt()) }
                    .size(with(den) { bw.toDp() }, with(den) { bh.toDp() })
                    .semantics { contentDescription = "Hélio"; role = Role.Button }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Mudar o Hélio de canto") {
                        if (helio.tap()) {
                            corner = helio.corner
                            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(CORNER, helio.corner.ordinal).apply()
                        }
                    },
            )
        }
    }
}
