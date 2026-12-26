package com.coffeelabs.monitor.data

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Direção de um rastreador, como bússola: [azimuth] em graus a partir do norte (0..360, sentido horário),
 * [spread] = ± quantos graus de dúvida, [meters] = distância estimada (null = não deu para medir),
 * [source] = como foi medida ("giro" ou "caça"), [at] = quando (ms).
 */
data class Bearing(val addr: String, val azimuth: Float, val spread: Float, val meters: Float?, val source: String, val at: Long)

/**
 * As direções medidas (giro de 360° ou caça pela câmera), guardadas só na memória por 30 minutos:
 * depois disso você provavelmente andou e a direção não vale mais. O radar do chat Segurança usa daqui.
 */
object BearingBook {
    const val KEEP_MS = 30 * 60_000L
    private val book = ConcurrentHashMap<String, Bearing>()

    fun put(b: Bearing) { book[b.addr.uppercase()] = b }

    fun get(addr: String, now: Long = System.currentTimeMillis()): Bearing? =
        book[addr.uppercase()]?.takeIf { now - it.at <= KEEP_MS }

    fun clear() = book.clear()
}

/** Contas de bússola (sem Android). */
object HeadingLogic {
    fun norm(deg: Float): Float = ((deg % 360f) + 360f) % 360f

    /** Quanto [target] está à direita (+) ou à esquerda (−) de [heading], de −180 a 180. */
    fun rel(target: Float, heading: Float): Float {
        val d = norm(target - heading)
        return if (d > 180f) d - 360f else d
    }

    /** Média de ângulos (a média de 350° e 10° é 0°, não 180°). [w] = peso de cada um. */
    fun circMean(degs: List<Float>, w: List<Float> = degs.map { 1f }): Float {
        var x = 0.0; var y = 0.0
        degs.forEachIndexed { i, d -> val r = d * PI / 180.0; x += w[i] * cos(r); y += w[i] * sin(r) }
        return norm((atan2(y, x) * 180.0 / PI).toFloat())
    }

    /**
     * Para onde o celular aponta (graus a partir do norte), pela matriz de rotação do Android ([r], 9 valores,
     * eixos do mundo: leste, norte, para cima). Deitado: vale o topo do celular. Em pé: vale para onde a câmera de trás olha.
     */
    fun azimuth(r: FloatArray): Float {
        // topo do celular no mundo = segunda coluna; câmera de trás = −terceira coluna
        val topUp = r[7]
        return if (abs(topUp) < 0.8f) norm((atan2(r[1], r[4]) * 180.0 / PI).toFloat()) else back(r)
    }

    /** Para onde a câmera de trás olha (graus a partir do norte): o que vale com o celular em pé, encostado no peito. */
    fun back(r: FloatArray): Float = norm((atan2(-r[2], -r[5]) * 180.0 / PI).toFloat())

    /** Ângulo horizontal de um vetor no espaço do ARCore (Y para cima; −Z é "para frente" no começo). */
    fun arYaw(x: Float, z: Float): Float = norm((atan2(x, -z) * 180.0 / PI).toFloat())

    /** "à frente", "à direita", "atrás", "à esquerda" (e os meios), pelo ângulo relativo. */
    fun side(rel: Float): String {
        val a = rel
        return when {
            abs(a) <= 22.5f -> "à sua frente"
            a in 22.5f..67.5f -> "à frente, à direita"
            a in 67.5f..112.5f -> "à sua direita"
            a in 112.5f..157.5f -> "atrás, à direita"
            a in -67.5f..-22.5f -> "à frente, à esquerda"
            a in -112.5f..-67.5f -> "à sua esquerda"
            a in -157.5f..-112.5f -> "atrás, à esquerda"
            else -> "atrás de você"
        }
    }
}

/** Resultado do giro: direção (graus a partir do norte), ± dúvida e quantos dB separam o lado forte do fraco. */
data class SpinResult(val azimuth: Float, val spread: Float, val contrast: Float)

/**
 * Giro de 360° (sem câmera): com o celular encostado no peito, você dá uma volta devagar. O corpo bloqueia o sinal,
 * então o lado mais fraco fica de costas para o rastreador e o mais forte de frente para ele.
 * Junta as leituras em 12 fatias de 30°.
 */
class Spin(val slices: Int = 12) {
    private val sum = DoubleArray(slices)
    private val n = IntArray(slices)

    private fun slice(az: Float): Int = ((HeadingLogic.norm(az) / (360f / slices)).toInt()).coerceIn(0, slices - 1)

    fun add(azimuth: Float, rssi: Float) { val i = slice(azimuth); sum[i] += rssi; n[i]++ }

    /** Quantos graus da volta já têm leitura. */
    fun coverage(): Float = n.count { it > 0 } * (360f / slices)

    fun clear() { sum.fill(0.0); n.fill(0) }

    /** null = volta incompleta (menos de 10 das 12 fatias) ou sem diferença de sinal entre os lados (menos de 4 dB). */
    fun result(): SpinResult? {
        if (n.count { it > 0 } < slices - 2) return null
        val step = 360f / slices
        val means = (0 until slices).filter { n[it] > 0 }.map { it to (sum[it] / n[it]).toFloat() }
        val strong = means.maxBy { it.second }
        val weak = means.minBy { it.second }
        val contrast = strong.second - weak.second
        if (contrast < 4f) return null
        val strongDeg = (strong.first + 0.5f) * step
        val weakOpp = HeadingLogic.norm((weak.first + 0.5f) * step + 180f)
        // o lado fraco (sombra do corpo) costuma ser mais nítido que o forte: pesa um pouco mais
        val az = HeadingLogic.circMean(listOf(strongDeg, weakOpp), listOf(1f, 1.3f))
        val spread = when { contrast >= 10f -> 30f; contrast >= 7f -> 40f; else -> 55f }
        return SpinResult(az, spread, contrast)
    }
}

/**
 * Distância pelo sinal: rssi = A − 10·n·log10(d). [a1m] = sinal a 1 m, [n] = quanto o lugar "come" o sinal
 * (2 = céu aberto, 3+ = dentro do carro, entre móveis). [fitted] = medido aqui, na caça; senão é o padrão.
 */
data class PathModel(val a1m: Float, val n: Float, val fitted: Boolean) {
    fun meters(rssi: Float): Float = 10f.pow((a1m - rssi) / (10f * n)).coerceIn(0.1f, 30f)
}

object PathLoss {
    /** Padrão de rastreador comum (AirTag, SmartTag) quando ainda não deu para medir no lugar. */
    val DEFAULT = PathModel(-59f, 2.5f, false)

    /**
     * Ajusta o modelo com pares (distância em m, sinal em dBm) medidos na caça. null = poucos pontos,
     * distâncias parecidas demais ou resultado sem sentido (aí fica o padrão).
     */
    fun fit(points: List<Pair<Float, Float>>): PathModel? {
        val ok = points.filter { it.first >= 0.1f }
        if (ok.size < 6) return null
        val xs = ok.map { log10(it.first.toDouble()) }
        val ys = ok.map { it.second.toDouble() }
        if (xs.max() - xs.min() < 0.3) return null
        val mx = xs.average(); val my = ys.average()
        var sxy = 0.0; var sxx = 0.0
        for (i in xs.indices) { sxy += (xs[i] - mx) * (ys[i] - my); sxx += (xs[i] - mx) * (xs[i] - mx) }
        if (sxx < 1e-9) return null
        val b = sxy / sxx
        val a = my - b * mx
        val n = (-b / 10.0).toFloat()
        if (n !in 1.4f..5f || a !in -85.0..-35.0) return null
        return PathModel(a.toFloat(), n, true)
    }

    fun fmt(m: Float): String = if (m < 1f) "${(m * 100).roundToInt()} cm" else "${((m * 10).roundToInt() / 10f).toString().replace('.', ',')} m"
}

/** Ímã e Bluetooth juntos: a confirmação mais forte de "rastreador com fixação magnética". */
object FusionLogic {
    /** Até quantos metros o ponto quente do Bluetooth e o ímã forte contam como o mesmo lugar. */
    const val SAME_PLACE = 0.35f
    /** Sinal de rastreador forte o bastante para dizer que ele está ali (dBm). */
    const val TAG_NEAR = -65

    fun samePlace(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Boolean {
        val dx = ax - bx; val dy = ay - by; val dz = az - bz
        return sqrt(dx * dx + dy * dy + dz * dz) <= SAME_PLACE
    }

    /** No modo carro: ímã forte no ponto e um rastreador para conferir com sinal forte ao mesmo tempo. */
    fun magnetTag(peak: Float?, tagRssi: Int?): Boolean =
        peak != null && FieldLogic.level(peak) == 2 && tagRssi != null && tagRssi >= TAG_NEAR
}
