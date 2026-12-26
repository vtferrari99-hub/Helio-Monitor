package com.coffeelabs.monitor.ui.kit

import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Os quadros do buraco negro (1.87.0), feitos fora da tela enquanto ele está à vista ([active]). Sem Android 13, ou se
 * o shader não compilar, devolve sempre null e a cena usa [drawHoleFallback].
 */
@Composable
internal fun rememberHoleFrames(active: Boolean, area: IntArray, mode: Float, alert: Float, orbit: Boolean, orbColor: Color): State<ImageBitmap?> {
    val ctx = LocalContext.current.applicationContext
    val frame = remember { mutableStateOf<ImageBitmap?>(null) }
    val modeNow by rememberUpdatedState(mode)
    val alertNow by rememberUpdatedState(alert)
    val orbitNow by rememberUpdatedState(orbit)
    val orbNow by rememberUpdatedState(orbColor)
    val gpuThread = HoleThread.dispatcher
    val big = FoldLogic.big(androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp)
    LaunchedEffect(active, big) {
        if (!active || Build.VERSION.SDK_INT < 33) { frame.value = null; return@LaunchedEffect }
        val dm = ctx.resources.displayMetrics
        if (!withContext(gpuThread) { HoleGpu.works() }) return@LaunchedEffect
        val power = ctx.getSystemService(PowerManager::class.java)
        // 1.90.0: escala e quadros por segundo se ajustam sozinhos (BlackHoleLogic.adjust), olhando o tempo de cada
        // quadro, a economia de bateria e a temperatura do celular
        // 2.4.0: na tela grande, resolução cheia primeiro (ver FoldLogic.adjust)
        var sharp = FoldLogic.START
        var level = if (big) sharp.level else BlackHoleLogic.START_LEVEL
        var top = BlackHoleLogic.SCALES.lastIndex
        var slow = false
        var fast = false
        var gpu: HoleGpu? = null
        var gpuLevel = -1
        // 2.6.0: a imagem sai no tamanho da cena ([area]), e não da tela toda: senão o buraco ficaria espremido ao lado da lista
        for (i in 0 until 5) { if (area[0] > 0) break; androidx.compose.runtime.withFrameNanos { } }
        fun wide() = if (area[0] > 0) area[0] else dm.widthPixels
        fun tall() = if (area[1] > 0) area[1] else dm.heightPixels
        var gpuW = 0
        var gpuH = 0
        val t0 = System.nanoTime()
        try {
            while (isActive) {
                val save = power?.isPowerSaveMode == true
                val hot = Build.VERSION.SDK_INT >= 29 && (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE
                level = if (big) FoldLogic.adjust(sharp, 0f, top, save || hot).let { if (it.level < sharp.level) sharp = it; sharp.level }
                else level.coerceAtMost(minOf(top, BlackHoleLogic.maxLevel(save, hot)))
                if (gpu == null || gpuLevel != level || gpuW != wide() || gpuH != tall()) {
                    val nw = wide()
                    val nh = tall()
                    val (w, h) = BlackHoleLogic.renderSize(nw, nh, BlackHoleLogic.SCALES[level])
                    if (w <= 0) return@LaunchedEffect
                    val fresh = withContext(gpuThread) { runCatching { HoleGpu(w, h) }.getOrNull() }
                    if (fresh == null) { if (gpu == null) return@LaunchedEffect; level = gpuLevel; top = gpuLevel; sharp = sharp.copy(level = gpuLevel) } else {
                        // a anterior só fecha depois que a nova já entregou um quadro (sem piscar)
                        val old = gpu
                        gpu = fresh; gpuLevel = level; gpuW = nw; gpuH = nh
                        if (old != null) {
                            val orb = orbNow
                            withContext(gpuThread) { runCatching { fresh.frame((System.nanoTime() - t0) / 1e9f, modeNow, alertNow, orbitNow, floatArrayOf(orb.red, orb.green, orb.blue)) }.getOrNull() }
                                ?.let { frame.value = it.asImageBitmap() }
                            withContext(kotlinx.coroutines.NonCancellable + gpuThread) { runCatching { old.close() } }
                        }
                    }
                }
                // 2.0.0: no ritmo da tela (120 no S25 FE) quando o quadro cabe com folga; a nitidez continua sendo medida pelo de 60
                val fps = BlackHoleLogic.fps(save, hot, if (big) sharp.half else slow, Look2Logic.fps(screenRate(ctx), fast, false))
                val budget = BlackHoleLogic.budgetMs(if (save || hot || slow) 30 else 60)
                // uma janela de 40 quadros; os 8 primeiros não contam (a placa ainda está esquentando o shader)
                var n = 0
                var sum = 0f
                val g = gpu ?: return@LaunchedEffect
                while (isActive && n < 40 && gpuW == wide() && gpuH == tall()) {
                    val orb = orbNow
                    val start = System.nanoTime()
                    val img = withContext(gpuThread) {
                        runCatching {
                            g.frame((System.nanoTime() - t0) / 1e9f, modeNow, alertNow, orbitNow, floatArrayOf(orb.red, orb.green, orb.blue))
                        }.getOrNull()
                    }
                    val took = (System.nanoTime() - start) / 1e6f
                    if (img != null) frame.value = img.asImageBitmap()
                    if (n >= 8) sum += took
                    n++
                    delay(BlackHoleLogic.gapMs(fps, took))
                }
                if (n < 40) continue
                val avg = sum / 32f
                val next = BlackHoleLogic.adjust(level, avg, budget, minOf(top, BlackHoleLogic.maxLevel(save, hot)))
                // desceu: não volta a subir para a escala que pesou (evita ficar indo e voltando)
                if (big) {
                    val turn = FoldLogic.adjust(sharp, avg, top, save || hot)
                    if (turn.level < sharp.level && !(save || hot)) top = turn.level
                    sharp = turn
                    fast = Look2.on && Look2Logic.fast(screenRate(ctx), avg, sharp.level, save || hot || sharp.half)
                    level = sharp.level
                } else {
                    if (next < level) top = next
                    slow = level == 0 && avg > budget
                    fast = Look2.on && Look2Logic.fast(screenRate(ctx), avg, level, save || hot || slow)
                    level = next
                }
            }
        } finally {
            val last = frame.value
            frame.value = null
            val g = gpu
            if (g != null) runCatching {
                withContext(kotlinx.coroutines.NonCancellable + gpuThread) {
                    // 2.4.0: o último quadro da tela estreita fica para a abertura do Fold
                    if (!big) runCatching { com.coffeelabs.monitor.ui.FoldMemory.keep(last?.asAndroidBitmap()?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)?.asImageBitmap()) }
                    g.close()
                }
            }
        }
    }
    return frame
}

/** Uma linha só (para sempre) para a placa de vídeo do buraco: o desenho nunca roda em paralelo com ele mesmo. */
private object HoleThread {
    val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "helio-buraco").apply { isDaemon = true } }.asCoroutineDispatcher()
}

/** A imagem pronta, esticada na tela inteira. */
internal fun DrawScope.drawHole(img: ImageBitmap, alpha: Float) {
    drawImage(
        img,
        srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
        dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        alpha = alpha.coerceIn(0f, 1f), filterQuality = FilterQuality.Low,
    )
}

/**
 * O buraco negro simples (sem shader): fundo escuro, o disco em elipses girando e a sombra no meio. Usado no Android
 * 12 ou mais antigo, e enquanto o primeiro quadro de verdade não chega.
 */
internal fun DrawScope.drawHoleFallback(alpha: Float, turn: Float, alert: Float, mode: Float, orbit: Boolean) {
    if (alpha <= 0.01f) return
    val a = alpha.coerceIn(0f, 1f)
    val c = Offset(size.width / 2f, size.height * 0.47f)
    val r = size.minDimension * 0.17f
    drawRect(Color(0xFF03040A).copy(alpha = a))
    val hot = lerp(Color(0xFFFFE6C0), Color(0xFFFF6A5A), alert)
    val warm = lerp(Color(0xFFFF9A3C), Color(0xFFE0302A), alert)
    val tilt = if (mode >= 0.5f && mode < 1.5f) 0.62f else 0.32f
    // brilho em volta
    drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = 0.35f * a), Color.Transparent), center = c, radius = r * 3.4f), radius = r * 3.4f, center = c)
    // o disco: anéis achatados que giram (cada anel um pouco mais devagar que o de dentro)
    scale(1f, tilt, pivot = c) {
        for (i in 0 until 7) {
            val rr = r * (1.35f + i * 0.32f)
            val k = 1f - i / 7f
            rotate((turn * 360f * (1.6f - i * 0.18f)) % 360f, c) {
                drawArc(
                    Brush.sweepGradient(listOf(hot.copy(alpha = 0.9f * k * a), warm.copy(alpha = 0.25f * k * a), hot.copy(alpha = 0.9f * k * a)), center = c),
                    0f, 360f, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(r * 0.16f),
                )
            }
        }
    }
    // a sombra e o anel de luz em volta dela
    drawCircle(hot.copy(alpha = 0.8f * a), radius = r * 1.06f, center = c, style = Stroke(r * 0.05f))
    drawCircle(Color.Black.copy(alpha = a), radius = r, center = c)
    // a esfera do Hélio dando a volta (fica atrás do buraco na metade de cima da órbita)
    val ang = turn * 2f * PI.toFloat()
    val o = Offset(c.x + cos(ang) * r * 2.6f, c.y + sin(ang) * r * 2.6f * tilt)
    if (orbit && (sin(ang) > 0f || (o - c).getDistance() > r * 1.1f)) {
        drawCircle(Color(0xFF3D8BFF).copy(alpha = 0.9f * a), radius = r * 0.12f, center = o)
    }
}
