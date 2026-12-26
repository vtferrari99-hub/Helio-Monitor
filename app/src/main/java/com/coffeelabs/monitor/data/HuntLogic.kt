package com.coffeelabs.monitor.data

import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Caça ao rastreador (chat Campo): o radar Bluetooth diz QUE tem um rastreador, mas não ONDE.
 * Andando com o celular, o Hélio anota a força do sinal (RSSI, em dBm) em cada posição que o ARCore informa.
 * Onde a média for mais forte é onde o rastreador está. Lógica pura (sem Android).
 */
object HuntLogic {
    /** Sinal mais forte que isto (dBm) = muito perto (uns 30 cm). */
    const val HOT = -55
    /** Sinal mais fraco que isto = longe. */
    const val COLD = -85
    /** Quanto tempo uma leitura vale (ms): o rastreador anuncia ~1 vez por segundo (alguns, a cada 2 s). */
    const val FRESH_MS = 2_500L

    /** 0..1: quão perto pela força do sinal (para a barra e o bip). */
    fun heat(rssi: Int): Float = ((rssi - COLD).toFloat() / (HOT - COLD)).coerceIn(0f, 1f)

    /** Nível pela força absoluta: 0 longe, 1 perto, 2 muito perto. */
    fun level(rssi: Int): Int = when {
        rssi >= -62 -> 2
        rssi >= -75 -> 1
        else -> 0
    }

    /** Intervalo do bip (ms): mais rápido conforme esquenta. */
    fun beepGapMs(rssi: Int): Long = (1100 - heat(rssi) * 980).toLong().coerceIn(110, 1100)

    /** Esquentando (+1), esfriando (-1) ou parado (0), comparando a média de agora com a de uns segundos atrás. */
    fun trend(now: Float?, before: Float?): Int = when {
        now == null || before == null -> 0
        now - before >= 3f -> 1
        before - now >= 3f -> -1
        else -> 0
    }

    fun trendText(t: Int): String = when (t) {
        1 -> "esquentando"
        -1 -> "esfriando"
        else -> "estável"
    }

    /** O que o Hélio fala na caça. */
    fun tip(rssi: Int?, trend: Int, cells: Int, hasHot: Boolean): String = when {
        rssi == null -> "Não estou ouvindo o rastreador agora. Chega mais perto de onde ele apareceu no radar e espera uns segundos."
        level(rssi) == 2 -> "Tá quentíssimo: ele está a menos de um palmo. Olha embaixo, dentro de bolsos, forros e frestas."
        trend == 1 -> "Esquentando! Continua nessa direção, devagar."
        trend == -1 -> "Esfriando. Volta um pouco e tenta outro lado."
        cells < 15 -> "Anda devagar em volta (carro, mochila, sofá) para eu desenhar o mapa do sinal."
        hasHot -> "O ponto vermelho no mapa é onde o sinal foi mais forte. Vai até ele e procura ali."
        else -> "Continua andando em volta: ainda não achei um ponto mais forte que os outros."
    }

    fun fmt(rssi: Int): String = "$rssi dBm"
}

/** Uma célula do mapa do sinal: posição (m), média do sinal (dBm) e quantas leituras. */
data class HuntCell(val x: Float, val y: Float, val z: Float, val mean: Float, val count: Int)

/**
 * Mapa do sinal do rastreador: cubinhos de [cell] m; cada um guarda a média das leituras feitas ali.
 * O "quente" é o cubinho de média mais forte com pelo menos [minCount] leituras (uma leitura só engana:
 * o sinal Bluetooth pula vários dB de um segundo para o outro).
 */
class HuntMap(val cell: Float = 0.15f, val max: Int = 1500, val minCount: Int = 3) {
    private class Acc(var x: Double, var y: Double, var z: Double, var sum: Double, var n: Int)
    private val cells = LinkedHashMap<Long, Acc>()

    val size: Int @Synchronized get() = cells.size

    private fun key(x: Float, y: Float, z: Float): Long {
        val ix = floor(x / cell).toLong() and 0x1FFFFF
        val iy = floor(y / cell).toLong() and 0x1FFFFF
        val iz = floor(z / cell).toLong() and 0x1FFFFF
        return (ix shl 42) or (iy shl 21) or iz
    }

    @Synchronized
    fun add(x: Float, y: Float, z: Float, rssi: Int) {
        val k = key(x, y, z)
        val a = cells[k]
        if (a == null) {
            if (cells.size >= max) cells.remove(cells.keys.first())
            cells[k] = Acc(x.toDouble(), y.toDouble(), z.toDouble(), rssi.toDouble(), 1)
        } else {
            // posição: a média de onde você esteve dentro do cubinho
            a.x += (x - a.x) / (a.n + 1); a.y += (y - a.y) / (a.n + 1); a.z += (z - a.z) / (a.n + 1)
            a.sum += rssi; a.n++
        }
    }

    @Synchronized
    fun all(): List<HuntCell> = cells.values.map { HuntCell(it.x.toFloat(), it.y.toFloat(), it.z.toFloat(), (it.sum / it.n).toFloat(), it.n) }

    @Synchronized
    fun clear() = cells.clear()

    /** O cubinho mais quente (com leituras suficientes) e quantos dB ele está acima da média do mapa. */
    fun hot(): Pair<HuntCell, Float>? {
        val all = all()
        val ok = all.filter { it.count >= minCount }
        if (ok.size < 3) return null
        val best = ok.maxBy { it.mean }
        val avg = ok.map { it.mean }.average().toFloat()
        val lift = best.mean - avg
        return if (lift >= 4f) best to lift else null
    }

    /** Nível de cada cubinho em relação ao mapa (0 frio, 1 morno, 2 quente), para a cor. */
    fun relLevel(c: HuntCell, lo: Float, hi: Float): Int {
        if (hi - lo < 3f) return HuntLogic.level(c.mean.roundToInt())
        val t = (c.mean - lo) / (hi - lo)
        return when { t >= 0.75f -> 2; t >= 0.4f -> 1; else -> 0 }
    }

    /** Distância (m) entre um ponto e o cubinho quente (para "está a 1,2 m"). */
    fun distanceTo(c: HuntCell, x: Float, y: Float, z: Float): Float {
        val dx = c.x - x; val dy = c.y - y; val dz = c.z - z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
