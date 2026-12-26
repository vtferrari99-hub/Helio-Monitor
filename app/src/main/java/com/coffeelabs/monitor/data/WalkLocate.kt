package com.coffeelabs.monitor.data

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Passos pelo acelerômetro, sem a permissão de "atividade física": um passo é um pico da força
 * (|aceleração| acima de [UP] m/s²) depois de voltar abaixo de [DOWN], com pelo menos [GAP_MS] entre passos.
 */
class StepDetect {
    companion object {
        const val UP = 10.9f
        const val DOWN = 9.6f
        const val GAP_MS = 280L
    }

    private var smooth = 9.81f
    private var armed = true
    private var lastStep = -GAP_MS

    /** Leitura do acelerômetro ([mag] = |a| em m/s², [t] em ms). true = acabou de dar um passo. */
    fun feed(t: Long, mag: Float): Boolean {
        smooth += (mag - smooth) * 0.35f
        if (smooth < DOWN) armed = true
        if (armed && smooth > UP && t - lastStep >= GAP_MS) {
            armed = false
            lastStep = t
            return true
        }
        return false
    }
}

/** Uma medida do caminho: onde você estava ([x] = leste, [y] = norte, em metros desde o começo) e o sinal ali. */
data class WalkSample(val x: Float, val y: Float, val rssi: Float)

/**
 * O caminho que você anda: cada passo avança [stepLen] metros para onde o celular aponta (bússola).
 * Os sinais ouvidos entre um passo e outro viram uma medida (a média), no lugar do passo.
 */
class WalkTrack(val stepLen: Float = 0.7f) {
    var x = 0f; private set
    var y = 0f; private set
    var steps = 0; private set
    private val pending = mutableListOf<Float>()
    private val out = mutableListOf<WalkSample>()

    fun hear(rssi: Int) { if (rssi > RadarLogic.NO_RSSI) pending += rssi.toFloat() }

    /** Um passo na direção [headingDeg] (graus a partir do norte). */
    fun step(headingDeg: Float) {
        flush()
        val r = headingDeg * PI.toFloat() / 180f
        x += stepLen * sin(r)
        y += stepLen * cos(r)
        steps++
    }

    /** Fecha a medida do lugar onde você está agora (no fim da caminhada). */
    fun flush() {
        if (pending.isNotEmpty()) { out += WalkSample(x, y, pending.average().toFloat()); pending.clear() }
    }

    fun samples(): List<WalkSample> = out.toList()
}

/**
 * Onde o aparelho está em relação a você agora: [meters] de distância, para [azimuth] (graus a partir do norte),
 * com [spread] graus de dúvida. [radius] = em que raio (m) ele deve estar. [mirror] = o caminho foi quase reto:
 * o aparelho pode estar de um lado ou do outro da linha andada.
 */
data class WalkFix(val meters: Float, val azimuth: Float, val spread: Float, val radius: Float, val mirror: Boolean, val samples: Int)

/** Por que não deu para localizar. */
enum class WalkMiss(val text: String) {
    FEW("Ouvi pouco o aparelho no caminho. Chegue mais perto dele (ou ande mais devagar) e tente de novo."),
    SHORT("O caminho foi curto. Ande de 10 a 20 passos, com uma curva no meio, e tente de novo."),
    FLAT("O sinal quase não mudou no caminho: o aparelho está longe ou atrás de parede grossa. Ande em direção a outro cômodo e tente de novo."),
}

/** "Localizar andando": acha o ponto que melhor explica o sinal medido em cada lugar do caminho. Lógica pura. */
object WalkLocate {
    const val MIN_SAMPLES = 8
    const val MIN_PATH = 3f
    const val MIN_RANGE = 4f
    private const val GRID = 0.25f
    private const val MARGIN = 12f
    private const val N = 2.5f

    /** O caminho foi quase reto? (a largura do caminho é bem menor que o comprimento) */
    fun straight(s: List<WalkSample>): Boolean {
        if (s.size < 3) return true
        val mx = s.map { it.x }.average(); val my = s.map { it.y }.average()
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (p in s) { val dx = p.x - mx; val dy = p.y - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
        val tr = sxx + syy
        val det = sxx * syy - sxy * sxy
        val disc = sqrt((tr * tr / 4 - det).coerceAtLeast(0.0))
        val l1 = tr / 2 + disc
        val l2 = tr / 2 - disc
        return l1 <= 1e-9 || l2 / l1 < 0.04
    }

    private fun extent(s: List<WalkSample>): Float =
        hypot(s.maxOf { it.x } - s.minOf { it.x }, s.maxOf { it.y } - s.minOf { it.y })

    /** Erro de um ponto candidato: o melhor sinal a 1 m (A) sai da conta; sobra o quanto o modelo erra. */
    private fun error(s: List<WalkSample>, tx: Float, ty: Float): Pair<Double, Double> {
        val logs = DoubleArray(s.size) { i -> log10(hypot(s[i].x - tx, s[i].y - ty).coerceAtLeast(0.3f).toDouble()) }
        var a = 0.0
        for (i in s.indices) a += s[i].rssi + 10.0 * N * logs[i]
        a = (a / s.size).coerceIn(-80.0, -35.0)
        var e = 0.0
        for (i in s.indices) { val d = s[i].rssi - (a - 10.0 * N * logs[i]); e += d * d }
        return e to a
    }

    /**
     * Onde está o aparelho, visto do fim do caminho ([s] em ordem). Devolve o resultado ou o motivo de não dar.
     */
    fun locate(s: List<WalkSample>): Pair<WalkFix?, WalkMiss?> {
        if (s.size < MIN_SAMPLES) return null to WalkMiss.FEW
        if (extent(s) < MIN_PATH) return null to WalkMiss.SHORT
        if (s.maxOf { it.rssi } - s.minOf { it.rssi } < MIN_RANGE) return null to WalkMiss.FLAT
        val x0 = s.minOf { it.x } - MARGIN; val x1 = s.maxOf { it.x } + MARGIN
        val y0 = s.minOf { it.y } - MARGIN; val y1 = s.maxOf { it.y } + MARGIN
        val nx = ((x1 - x0) / GRID).toInt() + 1
        val ny = ((y1 - y0) / GRID).toInt() + 1
        val err = Array(nx) { DoubleArray(ny) }
        var best = Double.MAX_VALUE; var bi = 0; var bj = 0
        for (i in 0 until nx) for (j in 0 until ny) {
            val e = error(s, x0 + i * GRID, y0 + j * GRID).first
            err[i][j] = e
            if (e < best) { best = e; bi = i; bj = j }
        }
        val tx = x0 + bi * GRID; val ty = y0 + bj * GRID
        // dúvida: a área onde o erro fica perto do melhor vira um raio
        val limit = best * 1.5 + s.size * 2.0
        var cells = 0
        for (i in 0 until nx) for (j in 0 until ny) if (err[i][j] <= limit) cells++
        val radius = sqrt(cells * GRID * GRID / PI.toFloat()).coerceIn(0.5f, 10f)
        val end = s.last()
        val dx = tx - end.x; val dy = ty - end.y
        val dist = hypot(dx, dy)
        val az = HeadingLogic.norm((atan2(dx, dy) * 180.0 / PI).toFloat())
        val spread = if (dist < 0.3f) 180f else (atan2(radius, dist) * 180.0 / PI).toFloat().coerceIn(15f, 90f)
        return WalkFix(dist, az, spread, radius, straight(s), s.size) to null
    }

    /** O caminho até agora já basta para parar antes do tempo? (passos, tamanho, curva e sinal variando) */
    fun enough(s: List<WalkSample>, steps: Int): Boolean =
        steps >= 18 && s.size >= 14 && extent(s) >= 5f && !straight(s) && s.maxOf { it.rssi } - s.minOf { it.rssi } >= 8f
}
