package com.coffeelabs.monitor.ui.kit

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.hardware.HardwareBuffer
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.PowerManager
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.hypot

/**
 * O céu do visual 2.0 na tela: o quadro de agora ([now]), e o céu de antes ([before]) enquanto a onda de água da troca
 * de visual passa e descobre o novo ([reveal], de 0 a 1, no mesmo compasso de [Ripple]).
 */
internal class SkyState {
    var now by mutableStateOf<ImageBitmap?>(null)
    var kind by mutableStateOf<Look2Logic.Sky?>(null)
    var before by mutableStateOf<ImageBitmap?>(null)
    var reveal by mutableFloatStateOf(1f)

    /** Este celular não faz os céus novos (Android 12 ou mais antigo, ou shader recusado): fica o desenho de antes. */
    var failed by mutableStateOf(Build.VERSION.SDK_INT < 33)

    /** O tamanho de verdade da área desenhada (com as barras do Android), em px: sem isso, o sol e a lua saem ovais. */
    @Volatile var wide = 0
    @Volatile var tall = 0
}

/** De onde a onda da troca de visual sai (o botão de visual), em px na tela. Quem desenha a onda e o céu usam o mesmo ponto. */
internal object SkyReveal { @Volatile var origin: Offset = Offset.Unspecified }

/** O último céu, guardado como imagem comum: ao voltar de um painel, a tela já abre com ele, sem piscar. */
private object SkyMemory { var img: ImageBitmap? = null; var kind: Look2Logic.Sky? = null; var big = false }

/** Quanto esperar, depois de trocar a imagem na tela, para fechar a de antes na placa de vídeo. */
private const val REST_MS = 120L

/** Uma linha só para a placa de vídeo dos céus. */
private object SkyThread {
    val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "helio-ceu").apply { isDaemon = true } }.asCoroutineDispatcher()
}

/** Quantos quadros por segundo a tela faz agora. */
internal fun screenRate(ctx: android.content.Context): Int = runCatching {
    ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).mode.refreshRate.let { Math.round(it) }
}.getOrDefault(60)

/** Desenha um céu fora da tela e entrega cada quadro como imagem da placa de vídeo (o mesmo caminho do buraco negro). */
@RequiresApi(33)
internal class SkyGpu(private val w: Int, private val h: Int, sky: Look2Logic.Sky) : AutoCloseable {
    private val shader = RuntimeShader(SkyShaders.source(sky))
    private val paint = Paint().apply { shader = this@SkyGpu.shader }
    private val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
    private val node = RenderNode("ceu").apply { setPosition(0, 0, w, h) }
    private val renderer = HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(node) }
    private val held = ArrayDeque<Image>()
    private val srgb = ColorSpace.get(ColorSpace.Named.SRGB)

    /** [dp] = largura em que o céu mede as coisas (390 no celular comum); [par] nessa medida; [orb] em fração da tela. */
    fun frame(time: Float, alert: Float, par: Float, orbX: Float, orbY: Float, dp: Float): Bitmap? {
        shader.setFloatUniform("uRes", w.toFloat(), h.toFloat())
        shader.setFloatUniform("uP", par, 0f)
        shader.setFloatUniform("uDp", dp)
        shader.setFloatUniform("uZ", orbX * dp, orbY * dp * h / w)
        shader.setFloatUniform("uT", time)
        shader.setFloatUniform("uAl", alert)
        val c = node.beginRecording()
        c.drawPaint(paint)
        node.endRecording()
        renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        val img = reader.acquireLatestImage() ?: return null
        val hb = img.hardwareBuffer
        if (hb == null) { img.close(); return null }
        val bmp = Bitmap.wrapHardwareBuffer(hb, srgb)
        hb.close()
        held.addLast(img)
        while (held.size > 2) runCatching { held.removeFirst().close() }
        return bmp
    }

    override fun close() {
        runCatching { renderer.destroy() }
        while (held.isNotEmpty()) runCatching { held.removeFirst().close() }
        runCatching { reader.close() }
    }
}

/**
 * Os quadros do céu [kind] enquanto ele está à vista ([active]). Sem Android 13, ou se o shader não compilar, fica sem
 * imagem e a cena usa o desenho de antes. A nitidez e os quadros por segundo se ajustam sozinhos, como no buraco negro.
 */
@Composable
internal fun rememberSky(kind: Look2Logic.Sky?, active: Boolean, alert: Float, sway: () -> Float, orb: () -> Offset): SkyState {
    val ctx = LocalContext.current.applicationContext
    val big = FoldLogic.big(androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp)
    val state = remember {
        SkyState().apply {
            // 2.4.0: a imagem guardada só serve se for desta tela (a da tela fechada do Fold, esticada na aberta, pixelava)
            val old = SkyMemory.img
            if (SkyMemory.kind == kind && old != null && SkyMemory.big == big) { now = old; this.kind = kind }
        }
    }
    val alertNow by rememberUpdatedState(alert)
    val swayNow by rememberUpdatedState(sway)
    val orbNow by rememberUpdatedState(orb)
    LaunchedEffect(kind, active, big) {
        if (!active || kind == null || Build.VERSION.SDK_INT < 33) { if (!active) { state.now = null; state.kind = null; state.before = null }; return@LaunchedEffect }
        val dm = ctx.resources.displayMetrics
        // espera a tela dizer o tamanho dela (um ou dois quadros)
        for (i in 0 until 5) { if (state.wide > 0) break; withFrameNanos { } }
        fun wide() = if (state.wide > 0) state.wide else dm.widthPixels
        fun tall() = if (state.tall > 0) state.tall else dm.heightPixels
        val power = ctx.getSystemService(PowerManager::class.java)
        val still = coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor == 0f
        // 2.4.0: na tela grande começa na resolução cheia e, se pesar, baixa os quadros por segundo antes da nitidez
        var sharp = FoldLogic.START
        var level = if (big) sharp.level else BlackHoleLogic.START_LEVEL
        var top = BlackHoleLogic.SCALES.lastIndex
        var fast = false
        var slow = false
        var gpu: SkyGpu? = null
        var gpuLevel = -1
        var gpuW = 0
        var gpuH = 0
        val t0 = System.nanoTime()
        try {
            while (isActive) {
                val save = power?.isPowerSaveMode == true
                val hot = (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE
                level = if (big) FoldLogic.adjust(sharp, 0f, top, save || hot).let { if (it.level < sharp.level) sharp = it; sharp.level }
                else level.coerceAtMost(minOf(top, BlackHoleLogic.maxLevel(save, hot)))
                if (gpu == null || gpuLevel != level || gpuW != wide() || gpuH != tall()) {
                    val nw = wide()
                    val nh = tall()
                    val (w, h) = BlackHoleLogic.renderSize(nw, nh, BlackHoleLogic.SCALES[level])
                    if (w <= 0) return@LaunchedEffect
                    val fresh = withContext(SkyThread.dispatcher) {
                        runCatching { SkyGpu(w, h, kind) }.onFailure { android.util.Log.w("HelioCeu", "céu $kind não compilou: ${it.message}") }.getOrNull()
                    }
                    if (fresh == null) { if (gpu == null) { state.failed = true; return@LaunchedEffect }; level = gpuLevel; top = gpuLevel; sharp = sharp.copy(level = gpuLevel) }
                    else {
                        val old = gpu
                        gpu = fresh; gpuLevel = level; gpuW = nw; gpuH = nh
                        if (old != null) {
                            // a de antes só fecha depois que a nova entregou um quadro
                            withContext(SkyThread.dispatcher) { runCatching { fresh.frame((System.nanoTime() - t0) / 1e9f, alertNow, swayNow(), 0.5f, 0.2f, FoldLogic.skyDp(nw, dm.density, big)) }.getOrNull() }?.let { state.now = it.asImageBitmap() }
                            withContext(NonCancellable + SkyThread.dispatcher) { kotlinx.coroutines.delay(REST_MS); runCatching { old.close() } }
                        }
                    }
                }
                val saving = save || hot || (if (big) sharp.half else slow)
                val fps = Look2Logic.fps(screenRate(ctx), fast, saving)
                var n = 0
                var sum = 0f
                var last = 0L
                val g = gpu ?: return@LaunchedEffect
                while (isActive && n < 40) {
                    val ns = withFrameNanos { it }
                    if (last != 0L && !Look2Logic.due(ns - last, fps)) continue
                    last = ns
                    val o = orbNow()
                    val ox = if (o.isSpecified && gpuW > 0) o.x / gpuW else 0.5f
                    val oy = if (o.isSpecified && gpuH > 0) o.y / gpuH else 0.2f
                    val al = alertNow
                    val sw = swayNow()
                    val start = System.nanoTime()
                    val img = withContext(SkyThread.dispatcher) {
                        runCatching { g.frame(if (still) 3f else (System.nanoTime() - t0) / 1e9f, al, sw, ox, oy, FoldLogic.skyDp(gpuW, dm.density, big)) }.getOrNull()
                    }
                    val took = (System.nanoTime() - start) / 1e6f
                    if (img != null) {
                        // céu novo: o de antes fica por baixo até a onda passar
                        if (state.kind != null && state.kind != kind && state.now != null) {
                            state.before = state.now
                            state.reveal = 0f
                            launch {
                                animate(0f, 1f, animationSpec = tween(Ripple.DURATION_MS, easing = LinearEasing)) { v, _ -> state.reveal = v }
                                state.before = null
                            }
                        }
                        state.kind = kind
                        state.now = img.asImageBitmap()
                    }
                    if (n >= 8) sum += took
                    n++
                    // com as animações do Android desligadas, o céu fica parado: só refaz de vez em quando (alerta, giro)
                    if (still) kotlinx.coroutines.delay(500)
                }
                if (n < 40) continue
                // 40 pedidos e nenhum quadro: este celular não entrega o céu novo; fica o desenho de antes
                if (state.now == null) { state.failed = true; return@LaunchedEffect }
                val avg = sum / 32f
                val budget = BlackHoleLogic.budgetMs(60)
                val next = BlackHoleLogic.adjust(level, avg, budget, minOf(top, BlackHoleLogic.maxLevel(save, hot)))
                if (big) {
                    val turn = FoldLogic.adjust(sharp, avg, top, save || hot)
                    if (turn.level < sharp.level && !(save || hot)) top = turn.level
                    sharp = turn
                    fast = Look2Logic.fast(screenRate(ctx), avg, sharp.level, save || hot || sharp.half)
                    level = sharp.level
                } else {
                    if (next < level) top = next
                    slow = level == 0 && avg > budget
                    fast = Look2Logic.fast(screenRate(ctx), avg, level, save || hot || slow)
                    level = next
                }
            }
        } finally {
            val g = gpu
            if (g != null) withContext(NonCancellable + SkyThread.dispatcher) {
                // a imagem de agora mora na memória da placa, que vai fechar: vira uma imagem comum antes
                val copy = runCatching { state.now?.asAndroidBitmap()?.copy(Bitmap.Config.ARGB_8888, false)?.asImageBitmap() }.getOrNull()
                if (copy != null) { SkyMemory.img = copy; SkyMemory.kind = kind; SkyMemory.big = big; if (!big) com.coffeelabs.monitor.ui.FoldMemory.keep(copy) }
                state.now = copy
                state.before = null
                state.reveal = 1f
                // a tela ainda pode estar desenhando o último quadro: espera alguns quadros antes de soltar a placa
                kotlinx.coroutines.delay(REST_MS)
                runCatching { g.close() }
            }
        }
    }
    return state
}

/** O céu na tela inteira; na troca, o novo aparece dentro da primeira onda de água, a partir de [origin]. */
internal fun DrawScope.drawSky(s: SkyState, alpha: Float, origin: Offset) {
    val img = s.now ?: return
    val old = s.before
    if (old == null || s.reveal >= 1f) { drawHole(img, alpha); return }
    drawHole(old, alpha)
    val o = if (origin.isSpecified) origin else Offset(size.width * 0.88f, size.height * 0.72f)
    val far = hypot(maxOf(o.x, size.width - o.x), maxOf(o.y, size.height - o.y))
    val r = Ripple.radius(s.reveal, 0, far)
    if (r < 1f) return
    clipPath(Path().apply { addOval(Rect(o, r)) }) { drawHole(img, alpha) }
}

/** Enquanto o primeiro quadro do céu [kind] não chega: um degradê liso nas cores dele (o fundo antigo não pisca). */
internal fun DrawScope.drawSkyWait(kind: Look2Logic.Sky, alpha: Float) {
    val (a, b) = when (kind) {
        Look2Logic.Sky.DAY -> Color(0xFF1F5DBA) to Color(0xFF8FC3F2)
        Look2Logic.Sky.DUSK -> Color(0xFF241232) to Color(0xFFB4552F)
        Look2Logic.Sky.NIGHT -> Color(0xFF05070F) to Color(0xFF0B1A3C)
        Look2Logic.Sky.SPACE -> Color(0xFF0A0816) to Color(0xFF040812)
        Look2Logic.Sky.RAIN -> Color(0xFF070B14) to Color(0xFF0C1836)
    }
    drawRect(Brush.verticalGradient(listOf(a, b)), alpha = alpha)
}
