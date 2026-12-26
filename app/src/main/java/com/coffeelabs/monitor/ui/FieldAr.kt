package com.coffeelabs.monitor.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.coffeelabs.monitor.data.FieldCell
import com.coffeelabs.monitor.data.FieldLogic
import com.coffeelabs.monitor.data.FieldMap
import com.coffeelabs.monitor.data.GlintLogic
import com.coffeelabs.monitor.data.GlintTriangulator
import com.coffeelabs.monitor.data.HuntLogic
import com.coffeelabs.monitor.data.HuntMap
import com.coffeelabs.monitor.data.Bearing
import com.coffeelabs.monitor.data.BearingBook
import com.coffeelabs.monitor.data.FusionLogic
import com.coffeelabs.monitor.data.HeadingLogic
import com.coffeelabs.monitor.data.PathLoss
import com.coffeelabs.monitor.data.PathModel
import com.coffeelabs.monitor.guard.BtLive
import com.coffeelabs.monitor.guard.FieldSensor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Um ponto do mapa já na tela (px): onde desenhar, de que tamanho e com que nível. */
data class FieldDot(val x: Float, val y: Float, val r: Float, val level: Int, val hum: Boolean = false)

/** O ímã na tela: centro, raio e a seta do sentido do campo (de onde sai para onde vai). */
data class FieldMagnetOnScreen(val x: Float, val y: Float, val r: Float, val ax: Float, val ay: Float, val bx: Float, val by: Float, val delta: Float)

/** Um marcador preso no espaço, já na tela (px): reflexo de lente, o ponto quente do rastreador. */
data class ArPin(val x: Float, val y: Float, val r: Float, val text: String, val level: Int, val kind: Kind) {
    enum class Kind { LENS, HOT }
}

/** O que o mapa pela câmera mostra a cada quadro. */
data class FieldArFrame(
    val tracking: Boolean = false,
    val dots: List<FieldDot> = emptyList(),
    val magnet: FieldMagnetOnScreen? = null,
    /** Onde fica o rótulo do fio (o ponto de 60 Hz mais forte na tela). */
    val wire: Pair<Float, Float>? = null,
    val wireHum: Float = 0f,
    /** Leitura de agora (variação em µT). */
    val now: Float = 0f,
    val cells: Int = 0,
    val problem: String? = null,
    val pins: List<ArPin> = emptyList(),
    /** Pontinhos brilhantes vistos neste quadro (ainda não confirmados), em px. */
    val sparks: List<Pair<Float, Float>> = emptyList(),
    /** Texto do chip de leitura (ex.: "+12 µT", "-58 dBm") e o nível dele. */
    val chip: String = "",
    val chipLevel: Int = 0,
    /** Reflexos confirmados (varredura de quarto) e se o ímã forte apareceu. */
    val lenses: Int = 0,
    val strongMagnet: Boolean = false,
    /** Caça: sinal de agora (dBm) e distância até o ponto quente (m). */
    val rssi: Int? = null,
    val hotDistance: Float? = null,
    /** Caça: distância estimada pelo sinal (m) e se o modelo foi medido aqui (true) ou é o padrão. */
    val meters: Float? = null,
    val fitted: Boolean = false,
    /** Caça: o ponto quente do Bluetooth bate com um ímã forte (provável rastreador com fixação magnética). */
    val fused: Boolean = false,
)

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * ARCore no mapa do Campo. Situação do componente de RA do Google no celular:
 * pronto, precisa instalar/atualizar (o Android abre a loja) ou o aparelho não tem.
 */
object FieldArSupport {
    enum class State { READY, INSTALL, UNSUPPORTED, CHECKING }

    fun state(ctx: Context): State = runCatching {
        val a = ArCoreApk.getInstance().checkAvailability(ctx)
        when {
            a.isTransient -> State.CHECKING
            a == ArCoreApk.Availability.SUPPORTED_INSTALLED -> State.READY
            a == ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD || a == ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> State.INSTALL
            else -> State.UNSUPPORTED
        }
    }.getOrDefault(State.UNSUPPORTED)

    /** Pede ao Android para instalar o componente de RA. true = já está instalado. */
    fun requestInstall(activity: Activity): Boolean = runCatching {
        ArCoreApk.getInstance().requestInstall(activity, true) == ArCoreApk.InstallStatus.INSTALLED
    }.getOrDefault(false)
}

/** Onde o celular está neste quadro (posição do sensor, m), onde está a câmera e como girar um vetor do aparelho para o mundo. */
class ArPose(
    val x: Float, val y: Float, val z: Float,
    val camX: Float, val camY: Float, val camZ: Float,
    val toWorld: (FloatArray) -> FloatArray,
    val now: Long,
    /** Para onde a câmera olha, no chão (x e z do espaço do ARCore). */
    val fwdX: Float = 0f, val fwdZ: Float = -1f,
)

/** Leva pontos do mundo para a tela. [project] devolve (x px, y px, raio de 1 cm em px) ou null fora da tela. */
class ArProjector(val project: (Float, Float, Float) -> FloatArray?, val ndcToPx: (Float, Float) -> Pair<Float, Float>)

/**
 * Uma camada do mapa pela câmera (ímã, caça ao rastreador, quarto). O pintor chama [onPose] a cada quadro com rastreio,
 * [onImage] quando a camada quer a imagem (reflexo de lente) e [picture] para saber o que desenhar.
 * Tudo roda na linha do OpenGL; [clear] pode vir da tela.
 */
interface ArLayer {
    val wantsImage: Boolean get() = false
    val wantsTorch: Boolean get() = false
    fun onPose(p: ArPose)
    /** [toNdc]: px da imagem → coordenadas da tela (−1..1). [toRay]: px da imagem → raio no mundo (origem xyz, direção xyz). */
    fun onImage(lum: ByteArray, w: Int, h: Int, rowStride: Int, pixelStride: Int, toNdc: (Float, Float) -> FloatArray, toRay: (Float, Float) -> FloatArray?) {}
    fun picture(pj: ArProjector): FieldArFrame
    fun clear()
}

/** Ímã e fio: o magnetômetro anotado em cada posição (o mapa do Campo). */
open class MagLayer(
    private val sensor: FieldSensor,
    /** Base do campo (força), medida na busca; null = mede aqui no começo. */
    private val baseMagnitude: () -> Float?,
    val map: FieldMap = FieldMap(),
) : ArLayer {
    private val baseVec = FloatArray(3)
    private var baseVecN = 0
    private var baseMag = 0f
    private val baseMags = ArrayList<Float>()
    private var lastX = Float.NaN
    private var lastY = 0f
    private var lastZ = 0f
    @Volatile private var lastHum: Float? = null
    private var lastHumAt = 0L
    @Volatile protected var nowDelta = 0f

    override fun clear() { map.clear(); baseVecN = 0; baseVec.fill(0f); baseMags.clear(); baseMag = 0f; lastX = Float.NaN }

    override fun onPose(p: ArPose) {
        val mag = sensor.magnitude()
        val world = p.toWorld(floatArrayOf(sensor.x, sensor.y, sensor.z))
        if (baseVecN < BASE_FRAMES) {
            // primeiros quadros: a base em vetor (e a força, se a busca não mediu antes)
            baseVec[0] += world[0]; baseVec[1] += world[1]; baseVec[2] += world[2]
            baseVecN++
            if (baseMagnitude() == null) {
                baseMags += mag
                if (baseVecN == BASE_FRAMES) baseMag = FieldLogic.baseline(baseMags) ?: mag
            }
            return
        }
        val base = baseMagnitude() ?: baseMag.takeIf { it > 0f } ?: return
        if (p.now - lastHumAt > 250) { lastHum = sensor.hum(); lastHumAt = p.now }
        val delta = FieldLogic.delta(mag, base)
        nowDelta = delta
        val moved = if (lastX.isNaN()) Float.MAX_VALUE else dist(p.x - lastX, p.y - lastY, p.z - lastZ)
        if (moved >= MIN_STEP) {
            val n = baseVecN.toFloat()
            map.add(FieldCell(p.x, p.y, p.z, delta, lastHum, world[0] - baseVec[0] / n, world[1] - baseVec[1] / n, world[2] - baseVec[2] / n, p.now))
            lastX = p.x; lastY = p.y; lastZ = p.z
        }
    }

    override fun picture(pj: ArProjector): FieldArFrame {
        val cells = map.all()
        val dots = ArrayList<FieldDot>(minOf(cells.size, MAX_DOTS))
        var wire: Pair<Float, Float>? = null
        var wireHum = 0f
        val from = (cells.size - MAX_DOTS).coerceAtLeast(0)
        val cellCm = map.cell * 100f * 0.7f
        for (i in from until cells.size) {
            val c = cells[i]
            val sp = pj.project(c.x, c.y, c.z) ?: continue
            val hum = (c.hum ?: 0f) >= FieldLogic.HUM_ON
            dots += FieldDot(sp[0], sp[1], (sp[2] * cellCm).coerceIn(2f, 120f), FieldLogic.level(c.delta), hum)
            if (hum && (c.hum ?: 0f) > wireHum) { wireHum = c.hum ?: 0f; wire = sp[0] to sp[1] }
        }
        val strong = map.magnet()
        val m = strong?.let { c ->
            val sp = pj.project(c.x, c.y, c.z) ?: return@let null
            val r = (sp[2] * cellCm * 3f).coerceIn(8f, 240f)
            // seta do sentido do campo: o desvio (vetor no mundo) a partir do ímã, 8 cm, nos dois sentidos
            val len = dist(c.vx, c.vy, c.vz)
            if (len < 0.01f) return@let FieldMagnetOnScreen(sp[0], sp[1], r, sp[0], sp[1], sp[0], sp[1], c.delta)
            val k = 0.08f / len
            val a = pj.project(c.x - c.vx * k, c.y - c.vy * k, c.z - c.vz * k)
            val b = pj.project(c.x + c.vx * k, c.y + c.vy * k, c.z + c.vz * k)
            if (a == null || b == null) FieldMagnetOnScreen(sp[0], sp[1], r, sp[0], sp[1], sp[0], sp[1], c.delta)
            else FieldMagnetOnScreen(sp[0], sp[1], r, a[0], a[1], b[0], b[1], c.delta)
        }
        return FieldArFrame(
            tracking = true, dots = dots, magnet = m, wire = wire, wireHum = wireHum, now = nowDelta, cells = cells.size,
            chip = "+${nowDelta.roundToInt()} µT", chipLevel = FieldLogic.level(nowDelta), strongMagnet = strong != null,
        )
    }

    companion object {
        /** Quadros para a base em vetor (~1 s). */
        const val BASE_FRAMES = 30
        /** Só anota um ponto novo depois de o celular andar isto (m). */
        const val MIN_STEP = 0.01f
        const val MAX_DOTS = 1800
        fun dist(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)
    }
}

/**
 * Varredura de quarto: o ímã (como no mapa) e, com a lanterna ligada, os reflexos de lente.
 * Cada pontinho brilhante vira um raio; os que se cruzam sempre no mesmo lugar viram marcador.
 */
class RoomLayer(sensor: FieldSensor, baseMagnitude: () -> Float?) : MagLayer(sensor, baseMagnitude) {
    val tri = GlintTriangulator()
    @Volatile private var sparksNdc: List<FloatArray> = emptyList()

    override val wantsImage: Boolean get() = true
    override val wantsTorch: Boolean get() = true

    override fun clear() { super.clear(); tri.clear(); sparksNdc = emptyList() }

    override fun onImage(lum: ByteArray, w: Int, h: Int, rowStride: Int, pixelStride: Int, toNdc: (Float, Float) -> FloatArray, toRay: (Float, Float) -> FloatArray?) {
        val found = GlintLogic.find(lum, w, h, rowStride, pixelStride)
        sparksNdc = found.map { toNdc(it.x, it.y) }
        for (g in found) {
            val r = toRay(g.x, g.y) ?: continue
            tri.add(r[0], r[1], r[2], r[3], r[4], r[5])
        }
    }

    override fun picture(pj: ArProjector): FieldArFrame {
        val base = super.picture(pj)
        val spots = tri.spots()
        val pins = spots.mapNotNull { s ->
            val sp = pj.project(s.x, s.y, s.z) ?: return@mapNotNull null
            ArPin(sp[0], sp[1], (sp[2] * 4f).coerceIn(10f, 80f), "Reflexo parado · ${s.views} ângulos", 2, ArPin.Kind.LENS)
        }
        val sparks = sparksNdc.map { pj.ndcToPx(it[0], it[1]) }
        return base.copy(pins = pins, sparks = sparks, lenses = spots.size)
    }
}

/**
 * Caça ao rastreador: a força do sinal do aparelho [target] anotada em cada posição.
 * O cubinho de média mais forte vira o ponto quente. Junto:
 * - o ímã ([sensor], se houver): ponto quente no mesmo lugar de um ímã forte = provável rastreador com ímã;
 * - a distância calibrada: como o sinal cai com os metros AQUI (o modelo é medido com os cubinhos em volta do ponto quente);
 * - a direção de bússola do ponto quente ([headingBack] = para onde a câmera olha, pelo sensor de rotação), que vai para
 *   o [BearingBook] e faz o radar do chat Segurança apontar para o lado certo.
 */
class HuntLayer(
    private val live: BtLive,
    private val target: () -> String?,
    sensor: FieldSensor? = null,
    baseMagnitude: () -> Float? = { null },
    private val headingBack: () -> Float? = { null },
    val map: HuntMap = HuntMap(),
) : ArLayer {
    private val mag: MagLayer? = sensor?.let { MagLayer(it, baseMagnitude) }
    private var lastAt = 0L
    @Volatile private var camAt = floatArrayOf(0f, 0f, 0f)
    @Volatile private var nowRssi: Int? = null
    /** Diferença entre o "norte" da bússola e o "frente" do ARCore (graus). */
    @Volatile private var offset: Float? = null
    @Volatile var model: PathModel = PathLoss.DEFAULT
        private set
    private var fitAt = 0L
    private var bearingAt = 0L

    override fun clear() { map.clear(); mag?.clear(); model = PathLoss.DEFAULT }

    override fun onPose(p: ArPose) {
        camAt = floatArrayOf(p.camX, p.camY, p.camZ)
        mag?.onPose(p)
        headingBack()?.let { hb ->
            val o = HeadingLogic.norm(hb - HeadingLogic.arYaw(p.fwdX, p.fwdZ))
            offset = offset?.let { HeadingLogic.norm(it + HeadingLogic.rel(o, it) * 0.1f) } ?: o
        }
        val addr = target() ?: run { nowRssi = null; return }
        val r = live.rssi(addr, HuntLogic.FRESH_MS)
        nowRssi = r?.roundToInt()
        // anota umas 4 vezes por segundo (o rastreador anuncia ~1 vez por segundo; a média que anda já suaviza)
        if (r != null && p.now - lastAt >= 250) {
            lastAt = p.now
            map.add(p.x, p.y, p.z, r.roundToInt())
        }
    }

    override fun picture(pj: ArProjector): FieldArFrame {
        val now = System.currentTimeMillis()
        val cells = map.all()
        val lo = cells.minOfOrNull { it.mean } ?: 0f
        val hi = cells.maxOfOrNull { it.mean } ?: 0f
        val cm = map.cell * 100f * 0.45f
        val dots = cells.mapNotNull { c ->
            val sp = pj.project(c.x, c.y, c.z) ?: return@mapNotNull null
            FieldDot(sp[0], sp[1], (sp[2] * cm).coerceIn(3f, 160f), map.relLevel(c, lo, hi))
        }
        val hot = map.hot()
        val cam = camAt
        // distância calibrada: com o ponto quente como "onde ele está", cada cubinho dá um par (distância, sinal)
        if (hot != null && now - fitAt > 1000) {
            fitAt = now
            val pts = cells.filter { it.count >= 2 }.map { map.distanceTo(hot.first, it.x, it.y, it.z).coerceAtLeast(0.1f) to it.mean }
            PathLoss.fit(pts)?.let { model = it }
        }
        // ímã forte no mesmo lugar do ponto quente
        val magnet = mag?.map?.magnet()
        val fused = hot != null && magnet != null &&
            FusionLogic.samePlace(hot.first.x, hot.first.y, hot.first.z, magnet.x, magnet.y, magnet.z)
        val pins = ArrayList<ArPin>()
        hot?.let { (c, lift) ->
            pj.project(c.x, c.y, c.z)?.let { sp ->
                pins += ArPin(sp[0], sp[1], (sp[2] * cm * 1.6f).coerceIn(12f, 200f),
                    if (fused) "Provável rastreador com ímã" else "Mais forte aqui · +${lift.roundToInt()} dB", 2, ArPin.Kind.HOT)
            }
        }
        if (magnet != null && !fused) pj.project(magnet.x, magnet.y, magnet.z)?.let { sp ->
            pins += ArPin(sp[0], sp[1], (sp[2] * 3f).coerceIn(10f, 120f), "Ímã forte · +${magnet.delta.roundToInt()} µT", 1, ArPin.Kind.HOT)
        }
        // direção de bússola do ponto quente, a partir de onde você está agora
        val off = offset
        val addr = target()
        if (hot != null && off != null && addr != null && now - bearingAt > 1000) {
            bearingAt = now
            val dx = hot.first.x - cam[0]; val dz = hot.first.z - cam[2]
            val flat = sqrt(dx * dx + dz * dz)
            if (flat >= 0.25f) BearingBook.put(Bearing(addr, HeadingLogic.norm(HeadingLogic.arYaw(dx, dz) + off), 25f, flat, "caça", now))
        }
        val rssi = nowRssi
        return FieldArFrame(
            tracking = true, dots = dots, cells = cells.size, pins = pins,
            chip = rssi?.let { HuntLogic.fmt(it) } ?: "sem sinal", chipLevel = rssi?.let { HuntLogic.level(it) } ?: 0,
            rssi = rssi, hotDistance = hot?.let { map.distanceTo(it.first, cam[0], cam[1], cam[2]) },
            meters = rssi?.let { model.meters(it.toFloat()) }, fitted = model.fitted, fused = fused,
        )
    }
}

/**
 * O "pintor" do mapa: desenha a imagem da câmera no fundo (OpenGL), passa a posição do celular para a [layer]
 * a cada quadro e projeta na tela o que ela tem, mandando para [out]. Com [ArLayer.wantsImage], entrega
 * também a imagem em tons de cinza ~5 vezes por segundo (só na memória, nunca gravada).
 *
 * Nada da câmera é gravado nem sai do celular: a imagem só passa pela tela.
 */
class FieldArRenderer(
    private val ctx: Context,
    private val layer: ArLayer,
    private val out: MutableStateFlow<FieldArFrame>,
) : GLSurfaceView.Renderer {

    @Volatile var session: Session? = null
        private set
    private var texture = -1
    private var program = 0
    private var aPos = 0
    private var aTex = 0
    private var uTex = 0
    private var w = 1
    private var h = 1
    private var frameN = 0L

    private val quad: FloatBuffer = floats(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val quadUv: FloatBuffer = floats(FloatArray(8))
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val inv = FloatArray(16)
    private val pIn = FloatArray(4)
    private val pOut = FloatArray(4)
    private var lumBuf = ByteArray(0)

    /** Cria a sessão do ARCore (só depois da permissão da câmera e com o componente instalado). */
    fun open(): String? {
        if (session != null) return null
        return try {
            val s = Session(ctx)
            val cfg = Config(s).apply {
                // só o rastreio do celular: sem planos, sem luz, sem profundidade, sem nuvem (nada sai do celular)
                setPlaneFindingMode(Config.PlaneFindingMode.DISABLED)
                setLightEstimationMode(Config.LightEstimationMode.DISABLED)
                setCloudAnchorMode(Config.CloudAnchorMode.DISABLED)
                setDepthMode(Config.DepthMode.DISABLED)
                setFocusMode(Config.FocusMode.AUTO)
                setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE)
            }
            s.configure(cfg)
            session = s
            null
        } catch (e: Exception) {
            "Não consegui abrir a realidade aumentada: ${e.javaClass.simpleName}."
        }
    }

    /** Liga ou desliga a lanterna durante a sessão (reflexo de lente). Celular sem lanterna nessa câmera: não faz nada. */
    fun torch(on: Boolean) {
        val s = session ?: return
        runCatching {
            val cfg = s.config
            cfg.setFlashMode(if (on) Config.FlashMode.TORCH else Config.FlashMode.OFF)
            s.configure(cfg)
        }
    }

    fun resume(): String? = try {
        session?.resume()
        if (layer.wantsTorch) torch(true)
        null
    } catch (e: Exception) { "A câmera está ocupada ou sem permissão (${e.javaClass.simpleName})." }

    fun pause() { runCatching { session?.pause() } }

    fun close() {
        runCatching { session?.close() }
        session = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.04f, 0.05f, 0.09f, 1f)
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        texture = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        program = link(VS, FS)
        aPos = GLES20.glGetAttribLocation(program, "a_Position")
        aTex = GLES20.glGetAttribLocation(program, "a_TexCoord")
        uTex = GLES20.glGetUniformLocation(program, "sTexture")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        w = width.coerceAtLeast(1); h = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, w, h)
        val rotation = runCatching { androidx.core.content.ContextCompat.getDisplayOrDefault(ctx).rotation }.getOrDefault(0)
        runCatching { session?.setDisplayGeometry(rotation, w, h) }
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        val frame = try {
            s.setCameraTextureName(texture)
            s.update()
        } catch (e: Exception) {
            out.value = out.value.copy(problem = "A câmera parou (${e.javaClass.simpleName}). Saia e entre de novo.")
            return
        }
        if (frame.hasDisplayGeometryChanged()) {
            quad.position(0); quadUv.position(0)
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, quadUv)
        }
        if (frame.timestamp != 0L) drawBackground()

        val cam = frame.camera
        if (cam.trackingState != TrackingState.TRACKING) {
            // sem rastreio as posições na tela ficam erradas: some com os marcadores até ele voltar
            if (frameN++ % 6 == 0L) out.value = out.value.copy(tracking = false, problem = null, dots = emptyList(), pins = emptyList(), sparks = emptyList(), magnet = null, wire = null)
            return
        }
        val pose = frame.androidSensorPose
        val cp = cam.pose
        val zAxis = cp.zAxis
        layer.onPose(ArPose(pose.tx(), pose.ty(), pose.tz(), cp.tx(), cp.ty(), cp.tz(), { v -> pose.rotateVector(v) }, System.currentTimeMillis(), -zAxis[0], -zAxis[2]))

        cam.getProjectionMatrix(proj, 0, 0.03f, 30f)
        cam.getViewMatrix(view, 0)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        // imagem em tons de cinza para a camada (a cada 6 quadros, ~5 por segundo)
        if (layer.wantsImage && frameN % 6 == 0L) {
            Matrix.invertM(inv, 0, vp, 0)
            runCatching {
                frame.acquireCameraImage().use { img ->
                    val plane = img.planes[0]
                    val buf = plane.buffer
                    val n = buf.remaining()
                    if (lumBuf.size < n) lumBuf = ByteArray(n)
                    buf.get(lumBuf, 0, n)
                    val pt = FloatArray(2)
                    val nd = FloatArray(2)
                    val toNdc: (Float, Float) -> FloatArray = { x, y ->
                        pt[0] = x; pt[1] = y
                        frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, pt, Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, nd)
                        floatArrayOf(nd[0], nd[1])
                    }
                    layer.onImage(lumBuf, img.width, img.height, plane.rowStride, plane.pixelStride, toNdc) { x, y ->
                        val q = toNdc(x, y)
                        ray(q[0], q[1], cp.tx(), cp.ty(), cp.tz())
                    }
                }
            }
        }
        // a cada 2 quadros: projeta o que a camada tem na tela
        if (frameN++ % 2 != 0L) return
        val pj = ArProjector(::project) { nx, ny -> (nx + 1f) / 2f * w to (1f - ny) / 2f * h }
        out.value = layer.picture(pj).copy(tracking = true, problem = null)
    }

    /** Raio do mundo saindo da câmera e passando pelo ponto (nx, ny) da tela. */
    private fun ray(nx: Float, ny: Float, ox: Float, oy: Float, oz: Float): FloatArray? {
        pIn[0] = nx; pIn[1] = ny; pIn[2] = 1f; pIn[3] = 1f
        Matrix.multiplyMV(pOut, 0, inv, 0, pIn, 0)
        if (kotlin.math.abs(pOut[3]) < 1e-6f) return null
        val fx = pOut[0] / pOut[3]; val fy = pOut[1] / pOut[3]; val fz = pOut[2] / pOut[3]
        return floatArrayOf(ox, oy, oz, fx - ox, fy - oy, fz - oz)
    }

    /** Ponto do mundo → tela (x, y em px e quantos px vale 1 cm ali). null = atrás da câmera ou fora da tela. */
    private fun project(x: Float, y: Float, z: Float): FloatArray? {
        pIn[0] = x; pIn[1] = y; pIn[2] = z; pIn[3] = 1f
        Matrix.multiplyMV(pOut, 0, vp, 0, pIn, 0)
        val cw = pOut[3]
        if (cw <= 0.02f) return null
        val nx = pOut[0] / cw
        val ny = pOut[1] / cw
        if (nx < -1.3f || nx > 1.3f || ny < -1.3f || ny > 1.3f) return null
        val perCm = (0.01f * proj[0] / cw) * w / 2f
        return floatArrayOf((nx + 1f) / 2f * w, (1f - ny) / 2f * h, perCm)
    }

    private fun drawBackground() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(uTex, 0)
        quad.position(0); quadUv.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, quadUv)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
        GLES20.glDepthMask(true)
    }

    companion object {
        private const val VS = """
attribute vec4 a_Position;
attribute vec2 a_TexCoord;
varying vec2 v_TexCoord;
void main() {
  gl_Position = a_Position;
  v_TexCoord = a_TexCoord;
}"""
        private const val FS = """
#extension GL_OES_EGL_image_external : require
precision mediump float;
varying vec2 v_TexCoord;
uniform samplerExternalOES sTexture;
void main() {
  gl_FragColor = texture2D(sTexture, v_TexCoord);
}"""

        private fun floats(a: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

        private fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }

        private fun link(vs: String, fs: String): Int {
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
            GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(p)
            return p
        }
    }
}
