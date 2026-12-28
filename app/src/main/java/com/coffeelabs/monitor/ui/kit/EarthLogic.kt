package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * As contas do chat Earth (2.5.0), sem Android, para dar para testar: a câmera em volta da Terra, o gesto, o voo até um
 * lugar e quais blocos do mapa a tela precisa agora.
 */
object EarthLogic {

    const val MIN_Z = 0.8
    const val MAX_Z = 14.0
    private const val RAD = PI / 180.0

    /** Para onde a câmera olha (graus; oeste e sul negativos) e o zoom (1 = a Terra inteira na tela). */
    data class Cam(val lat: Double, val lon: Double, val z: Double)

    /** O começo: a Terra inteira, com o Brasil no meio. */
    val HOME = Cam(-12.0, -48.0, 1.0)

    fun wrap(lon: Double): Double { val v = (lon + 180.0) % 360.0; return (if (v < 0) v + 360.0 else v) - 180.0 }

    fun tidy(c: Cam): Cam = Cam(c.lat.coerceIn(-85.0, 85.0), wrap(c.lon), c.z.coerceIn(MIN_Z, MAX_Z))

    /** Raio da Terra (px) com zoom 1, no espaço livre de [w] x [h] px. */
    fun radius(w: Float, h: Float): Float = minOf(w * 0.47f, h * 0.43f)

    private fun vec(lat: Double, lon: Double): DoubleArray {
        val a = lat * RAD
        val b = lon * RAD
        return doubleArrayOf(cos(a) * cos(b), cos(a) * sin(b), sin(a))
    }

    private fun cross(a: DoubleArray, b: DoubleArray) =
        doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    private fun unit(a: DoubleArray): DoubleArray {
        val l = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).coerceAtLeast(1e-9)
        return doubleArrayOf(a[0] / l, a[1] / l, a[2] / l)
    }

    /** O lugar debaixo do dedo: [dx], [dy] = distância do centro (px); [r] = raio da Terra agora (px). null = fora dela. */
    fun place(c: Cam, dx: Float, dy: Float, r: Float): Pair<Double, Double>? {
        val x = dx / r.toDouble()
        val y = -dy / r.toDouble()
        val d = x * x + y * y
        if (d >= 0.98) return null
        val k = sqrt(1 - d)
        val q = vec(c.lat, c.lon)
        val fwd = doubleArrayOf(-q[0], -q[1], -q[2])
        val right = unit(cross(fwd, doubleArrayOf(0.0, 0.0, 1.0)))
        val up = cross(right, fwd)
        val v = DoubleArray(3) { q[it] * k + right[it] * x + up[it] * y }
        return asin(v[2].coerceIn(-1.0, 1.0)) / RAD to atan2(v[1], v[0]) / RAD
    }

    /** O dedo andou [dx], [dy] px: a Terra vai junto com ele. */
    fun drag(c: Cam, dx: Float, dy: Float, r: Float): Cam {
        val k = 1.0 / (r * RAD)
        return tidy(Cam(c.lat + dy * k, c.lon - dx * k / cos(c.lat * RAD).coerceAtLeast(0.25), c.z))
    }

    /** Zoom de [k] vezes no ponto [dx], [dy] (px do centro): o lugar debaixo dos dedos fica debaixo deles. [r0] = raio com zoom 1. */
    fun zoomAt(c: Cam, k: Double, dx: Float, dy: Float, r0: Float): Cam {
        val hold = place(c, dx, dy, (r0 * c.z).toFloat())
        var out = tidy(c.copy(z = c.z * k))
        if (hold == null || out.z == c.z) return out
        repeat(3) {
            val now = place(out, dx, dy, (r0 * out.z).toFloat()) ?: return out
            out = tidy(Cam(out.lat + hold.first - now.first, out.lon + wrap(hold.second - now.second), out.z))
        }
        return out
    }

    /** O voo de [a] até [b] no ponto [p] (0..1): sai e chega devagar, pelo caminho curto. */
    fun fly(a: Cam, b: Cam, p: Double): Cam {
        val q = p.coerceIn(0.0, 1.0)
        val e = if (q < 0.5) 4 * q * q * q else 1 - (-2 * q + 2).pow(3) / 2
        return tidy(Cam(a.lat + (b.lat - a.lat) * e, a.lon + wrap(b.lon - a.lon) * e, exp(ln(a.z) + (ln(b.z) - ln(a.z)) * e)))
    }

    /** De quanto o sol está acima do horizonte ali (seno: 1 = a pino, 0 = no horizonte, negativo = noite). */
    fun sun(lat: Double, lon: Double, nowMs: Long): Double {
        val (a, b) = SpaceFwLogic.subsolar(nowMs)
        val p = vec(lat, lon)
        val q = vec(a, b)
        return p[0] * q[0] + p[1] * q[1] + p[2] * q[2]
    }

    // ---------- os blocos do mapa ----------

    /** Lado de um bloco (px) e os níveis guardados no aparelho. */
    const val BLOCK = 512
    const val MIN_LEVEL = 5
    const val MAX_LEVEL = 7
    /** Pontos do mapa por radiano, no equador, no nível 0. */
    private const val DENSITY = 256.0 / (2 * PI)

    /** A janela de blocos em volta do centro: [level], canto [x0],[y0], [cols] x [rows]. */
    data class Win(val level: Int, val x0: Int, val y0: Int, val cols: Int, val rows: Int) {
        /** Quantos blocos dão a volta no mundo neste nível. */
        val world: Int get() = 1 shl (level - 1)
        fun x(i: Int): Int = Math.floorMod(x0 + i, world)
    }

    /** O nível que casa com a tela: [px] = pontos da tela por radiano no centro. 0 = o mapa do globo já basta. */
    fun level(px: Double, lat: Double): Int {
        if (px < 700 || abs(lat) > 84) return 0
        return ceil(log2(0.55 * px * cos(lat * RAD) / DENSITY) - 0.02).toInt().coerceIn(MIN_LEVEL, MAX_LEVEL)
    }

    /** Quantos pontos da tela para cada ponto do mapa (maior que 1 = aproximado além do mapa). */
    fun magnify(px: Double, lat: Double, level: Int): Double = px * cos(lat * RAD) / (DENSITY * 2.0.pow(level))

    /** Os blocos que a tela de [w] x [h] px precisa agora, ou null se não precisa. */
    fun window(c: Cam, px: Double, w: Int, h: Int): Win? {
        val l = level(px, c.lat)
        if (l == 0 || w <= 0 || h <= 0) return null
        val cols = ceil(w * 1.1 / BLOCK + 0.8).toInt().coerceIn(3, 6)
        val rows = ceil(h * 1.1 / BLOCK + 0.8).toInt().coerceIn(3, 6)
        val world = 1 shl (l - 1)
        val mx = (c.lon / 360 + 0.5) * world
        val my = (0.5 - ln(tan(PI / 4 + c.lat * RAD / 2)) / (2 * PI)) * world
        return Win(l, round(mx - cols / 2.0).toInt(), round(my - rows / 2.0).toInt().coerceIn(0, world - rows), cols, rows)
    }

    /** Enquanto mexe: se a tela não dá conta ([avgMs] por quadro), desenha menor e solta a nitidez de volta parado. */
    fun scale(now: Float, avgMs: Float): Float = when {
        avgMs > 24f -> (now - 0.15f).coerceAtLeast(0.55f)
        avgMs < 12f -> (now + 0.15f).coerceAtMost(1f)
        else -> now
    }
}

/** O movimento da Terra: o dedo, o embalo depois de soltar, o giro sozinho e o voo até um lugar. Sem Android. */
class EarthMotion {
    var cam = EarthLogic.HOME
        private set
    private var vLat = 0.0
    private var vLon = 0.0
    private var spin = 0.0
    private var held = false
    private var from = cam
    private var to: EarthLogic.Cam? = null
    private var t = 0.0
    private var ms = 1.0

    /** Dia e noite de agora (1) ou tudo de dia (0), e as nuvens; [step] leva de um ao outro aos poucos. */
    var real = 1f
        private set
    var clouds = 1f
        private set
    var wantReal = true
    var wantClouds = true

    /** Ainda há o que animar? */
    val busy: Boolean
        get() = held || to != null || spin != 0.0 || (!held && abs(vLat) + abs(vLon) > 0.15) || abs(real - goal(wantReal)) > 0.004f || abs(clouds - goal(wantClouds)) > 0.004f

    val flying: Boolean get() = to != null

    /** Para onde a viagem vai (null fora de viagem). */
    val goal: EarthLogic.Cam? get() = to

    private fun goal(on: Boolean) = if (on) 1f else 0f

    fun grab() { held = true; to = null; spin = 0.0; vLat = 0.0; vLon = 0.0 }

    fun drag(dx: Float, dy: Float, r: Float) { cam = EarthLogic.drag(cam, dx, dy, r) }

    fun zoomAt(k: Double, dx: Float, dy: Float, r0: Float) { cam = EarthLogic.zoomAt(cam, k, dx, dy, r0) }

    /** Soltou o dedo a [vx], [vy] px por segundo. */
    fun release(vx: Float, vy: Float, r: Float) {
        held = false
        val k = 1.0 / (r * PI / 180)
        vLon = (-vx * k / cos(cam.lat * PI / 180).coerceAtLeast(0.25)).coerceIn(-400.0, 400.0)
        vLat = (vy * k).coerceIn(-400.0, 400.0)
    }

    /** O zoom para onde a Terra está indo (os botões + e − somam mesmo no meio do caminho). */
    val aimZ: Double get() = to?.z ?: cam.z

    fun flyTo(c: EarthLogic.Cam, millis: Int) {
        vLat = 0.0; vLon = 0.0; spin = 0.0; held = false
        from = cam
        to = EarthLogic.tidy(c)
        t = 0.0
        ms = millis.coerceAtLeast(1).toDouble()
    }

    /** Gira sozinha ([degrees] por segundo; 0 = para). */
    fun spin(degrees: Double) { to = null; vLat = 0.0; vLon = 0.0; held = false; spin = degrees }

    /** Anda [dt] segundos. */
    fun step(dt: Float) {
        val goalCam = to
        if (goalCam != null) {
            t = (t + dt * 1000 / ms).coerceAtMost(1.0)
            cam = EarthLogic.fly(from, goalCam, t)
            if (t >= 1.0) { cam = goalCam; to = null }
        } else if (!held) {
            if (spin != 0.0) cam = EarthLogic.tidy(cam.copy(lon = cam.lon + spin * dt))
            if (abs(vLat) + abs(vLon) > 0.15) {
                cam = EarthLogic.tidy(EarthLogic.Cam(cam.lat + vLat * dt, cam.lon + vLon * dt, cam.z))
                val k = exp(-dt * 2.6)
                vLat *= k
                vLon *= k
            } else { vLat = 0.0; vLon = 0.0 }
        }
        val e = (dt * 6f).coerceAtMost(1f)
        real = near(real, goal(wantReal), e)
        clouds = near(clouds, goal(wantClouds), e)
    }

    private fun near(v: Float, g: Float, e: Float): Float = (v + (g - v) * e).let { if (abs(g - it) <= 0.004f) g else it }
}
