package com.coffeelabs.monitor.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Regras do chat Campo (detector magnético), sem Android: dá para testar.
 *
 * O magnetômetro mede o campo num ponto só, em microtesla (µT). O campo da Terra fica entre ~20 e ~70 µT
 * (em São Paulo, perto de 23 µT). O Campo mede a linha de base do ambiente e mostra só a VARIAÇÃO em relação a ela:
 * na busca e no modo carro, pela força do campo (não muda quando você gira o celular).
 */
object FieldLogic {
    /** Abaixo disso é ruído / campo normal. */
    const val CALM = 15f
    /** A partir disso é ímã forte (fixação de rastreador, alto-falante, motor). */
    const val STRONG = 80f
    /** Segmentos da barra da tela. */
    const val SEGMENTS = 24
    /** O fim da barra (escala de log: os primeiros µT andam mais, para dar para "sentir" chegando perto). */
    const val BAR_MAX = 500f
    /** Faixa do campo da Terra. Base fora dela = calibrou perto de metal. */
    const val EARTH_MIN = 18f
    const val EARTH_MAX = 75f
    /** Leituras para a linha de base (~1,5 s a 50 Hz). */
    const val BASE_SAMPLES = 75
    /** Leitura de 60 Hz (fio com corrente) a partir desta amplitude, em µT. */
    const val HUM_ON = 0.5f
    /** Para ver 60 Hz o celular tem de ler pelo menos isto por segundo (mais que o dobro de 60, com folga). */
    const val HUM_MIN_RATE = 130f

    fun magnitude(x: Float, y: Float, z: Float): Float = sqrt(x * x + y * y + z * z)

    /** 0 = normal, 1 = algo magnético perto, 2 = ímã forte. */
    fun level(delta: Float): Int = when {
        delta < CALM -> 0
        delta < STRONG -> 1
        else -> 2
    }

    /** Quantos segmentos da barra acendem (escala de log). */
    fun filled(delta: Float): Int {
        if (delta <= 0f) return 0
        val f = log10(1f + delta) / log10(1f + BAR_MAX)
        return (f * SEGMENTS).roundToInt().coerceIn(0, SEGMENTS)
    }

    /** Cor de cada segmento: 0 = azul (os 8 primeiros), 1 = laranja, 2 = vermelho. */
    fun segmentLevel(i: Int): Int = when {
        i < SEGMENTS / 3 -> 0
        i < SEGMENTS * 2 / 3 -> 1
        else -> 2
    }

    /** Intervalo do bip (ms) conforme o nível; null = quieto (campo normal). */
    fun beepGapMs(delta: Float): Long? = when (level(delta)) {
        0 -> null
        1 -> (700 - (delta - CALM) / (STRONG - CALM) * 450).toLong().coerceIn(250, 700)
        else -> 120
    }

    /** Linha de base: a mediana (um tranco no meio da calibração não estraga a base). */
    fun baseline(values: List<Float>): Float? {
        if (values.size < 5) return null
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2f
    }

    /** A base parece campo da Terra limpo? Se não, o Hélio pede para recalibrar longe de metal. */
    fun baseOk(base: Float): Boolean = base in EARTH_MIN..EARTH_MAX

    /** Variação em relação à base, em µT (sempre positiva: ímã perto pode somar ou subtrair do campo da Terra). */
    fun delta(magnitude: Float, base: Float): Float = kotlin.math.abs(magnitude - base)

    /** Suaviza a leitura para o número não tremer (a = quanto da leitura nova entra). */
    fun smooth(prev: Float?, now: Float, a: Float = 0.3f): Float = if (prev == null) now else prev + (now - prev) * a

    fun levelLabel(level: Int): String = when (level) {
        0 -> "Campo normal"
        1 -> "Algo magnético perto"
        else -> "Ímã forte aqui"
    }

    /** O que o Hélio fala no balão enquanto você procura. */
    fun tip(level: Int, calibrated: Boolean, baseOk: Boolean = true): String = when {
        !calibrated -> "Calibrando… deixa o celular parado, longe de metal, por 2 segundinhos."
        !baseOk -> "A base ficou estranha: acho que tem metal perto. Afasta o celular e toca em Recalibrar."
        level == 0 -> "Tranquilo por aqui. Passa devagar, a uns 5 cm, que eu aviso se subir."
        level == 1 -> "Opa, subiu. Vai mais devagar e volta um pouquinho."
        else -> "Achei! Ímã forte bem aqui. Dá uma olhada com a lanterna."
    }

    /**
     * Força do sinal de [freq] Hz (60 Hz = corrente da rede no Brasil) numa janela de leituras, em µT (amplitude).
     * Algoritmo de Goertzel. null = o celular lê devagar demais para ver essa frequência, ou janela curta.
     */
    fun hum(values: FloatArray, rate: Float, freq: Float = 60f): Float? {
        val n = values.size
        if (n < 32 || rate < HUM_MIN_RATE || rate < freq * 2.1f) return null
        val mean = values.average().toFloat()
        val k = (n * freq / rate).roundToInt()
        val w = 2.0 * PI * k / n
        val coeff = 2.0 * cos(w)
        var s1 = 0.0
        var s2 = 0.0
        for (v in values) {
            val s0 = (v - mean) + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val re = s1 - s2 * cos(w)
        val im = s2 * sin(w)
        return (2.0 * sqrt(re * re + im * im) / n).toFloat()
    }

    /** Leituras por segundo, pelo tempo da primeira e da última (em nanossegundos). */
    fun rate(count: Int, firstNs: Long, lastNs: Long): Float =
        if (count < 2 || lastNs <= firstNs) 0f else (count - 1) * 1e9f / (lastNs - firstNs)

    fun fmt(v: Float): String = if (v >= 10f) v.roundToInt().toString() else ((v * 10f).roundToInt() / 10f).toString().replace('.', ',')
}

/**
 * Um ponto da varredura do carro. [peak] = maior variação medida ali (null = ainda não medido).
 * [tag] = sinal mais forte (dBm) de um rastreador para conferir ouvido durante a medida (null = nenhum).
 */
data class CarPoint(val n: Int, val name: String, val peak: Float? = null, val skipped: Boolean = false, val tag: Int? = null) {
    val done: Boolean get() = peak != null || skipped
    val level: Int? get() = peak?.let { FieldLogic.level(it) }
    /** Ímã forte e rastreador perto no mesmo ponto: provável rastreador com fixação magnética. */
    val magnetTag: Boolean get() = FusionLogic.magnetTag(peak, tag)
}

/**
 * Varredura do carro: 7 pontos onde rastreador com ímã costuma ser preso.
 * Você mede um por vez (3 s passando o celular devagar) ou pula; no fim sai o resumo.
 */
data class CarSweep(val points: List<CarPoint>, val current: Int = 0) {
    val finished: Boolean get() = points.all { it.done }
    val doneCount: Int get() = points.count { it.done }
    val now: CarPoint? get() = points.getOrNull(current)?.takeIf { !it.done } ?: points.firstOrNull { !it.done }

    fun measured(peak: Float, tag: Int? = null): CarSweep = mark { it.copy(peak = peak, skipped = false, tag = tag) }
    fun skip(): CarSweep = mark { it.copy(skipped = true) }

    private fun mark(f: (CarPoint) -> CarPoint): CarSweep {
        val at = now ?: return this
        val list = points.map { if (it.n == at.n) f(it) else it }
        val next = list.indexOfFirst { !it.done }.let { if (it < 0) list.size else it }
        return CarSweep(list, next)
    }

    /** Os pontos que deram algo (perto ou forte), do mais forte para o mais fraco. */
    fun suspects(): List<CarPoint> = points.filter { (it.level ?: 0) > 0 }.sortedByDescending { it.peak }

    fun summary(): String {
        val s = suspects()
        val skipped = points.count { it.skipped }
        val tail = if (skipped > 0) " Ficaram $skipped ponto(s) sem medir." else ""
        // o aço do próprio carro mexe um pouco no campo: só o "forte" é suspeito de verdade
        val strong = s.filter { it.level == 2 }
        points.firstOrNull { it.magnetTag }?.let { f ->
            return "Varredura do carro: ímã forte em ${f.name.lowercase()} (+${FieldLogic.fmt(f.peak!!)} µT) e um rastreador que não é seu com sinal forte ali (${f.tag} dBm). " +
                "É o sinal mais forte de rastreador com ímã: olha ali com a lanterna.$tail"
        }
        return when {
            s.isEmpty() -> "Varredura do carro: nada magnético fora do normal nos ${points.size - skipped} pontos medidos.$tail"
            strong.size == 1 -> "Varredura do carro: ímã forte em ${strong.first().name.lowercase()} (+${FieldLogic.fmt(strong.first().peak!!)} µT). Olha ali com a lanterna: pode ser fixação de rastreador.$tail"
            strong.isNotEmpty() -> "Varredura do carro: ímã forte em ${strong.size} pontos (o maior: ${strong.first().name.lowercase()}, +${FieldLogic.fmt(strong.first().peak!!)} µT). Olha cada um com a lanterna.$tail"
            else -> "Varredura do carro: só variações leves (o mais alto: ${s.first().name.lowercase()}, +${FieldLogic.fmt(s.first().peak!!)} µT). O aço do carro faz isso; ímã forte não apareceu.$tail"
        }
    }

    companion object {
        val NAMES = listOf(
            "Para-choque dianteiro",
            "Roda dianteira esquerda",
            "Roda dianteira direita",
            "Roda traseira esquerda",
            "Roda traseira direita",
            "Para-choque traseiro",
            "Sob os bancos e porta OBD",
        )

        fun fresh(): CarSweep = CarSweep(NAMES.mapIndexed { i, n -> CarPoint(i + 1, n) })
    }
}

/** Uma célula do mapa pela câmera: posição no mundo (m), maior variação ali, 60 Hz e o desvio do campo (vetor, no mundo). */
data class FieldCell(
    val x: Float, val y: Float, val z: Float,
    val delta: Float,
    val hum: Float?,
    val vx: Float, val vy: Float, val vz: Float,
    val time: Long,
)

/**
 * O mapa pela câmera: o espaço é dividido em cubinhos de [cell] metros; cada cubinho guarda a maior variação medida ali.
 * Fica tudo na memória (some ao sair do mapa ou em "limpar rastro").
 */
class FieldMap(val cell: Float = 0.03f, val max: Int = 4000) {
    private val cells = LinkedHashMap<Long, FieldCell>()

    val size: Int get() = cells.size

    private fun key(x: Float, y: Float, z: Float): Long {
        val ix = kotlin.math.floor(x / cell).toLong() and 0x1FFFFF
        val iy = kotlin.math.floor(y / cell).toLong() and 0x1FFFFF
        val iz = kotlin.math.floor(z / cell).toLong() and 0x1FFFFF
        return (ix shl 42) or (iy shl 21) or iz
    }

    /** Anota uma leitura. Devolve true se abriu um cubinho novo. */
    @Synchronized
    fun add(c: FieldCell): Boolean {
        val k = key(c.x, c.y, c.z)
        val old = cells[k]
        if (old == null) {
            if (cells.size >= max) cells.remove(cells.keys.first())
            cells[k] = c
            return true
        }
        // fica a maior variação; o 60 Hz fica o maior que já apareceu ali
        val hum = listOfNotNull(old.hum, c.hum).maxOrNull()
        cells[k] = if (c.delta > old.delta) c.copy(hum = hum) else old.copy(hum = hum, time = c.time)
        return false
    }

    @Synchronized
    fun all(): List<FieldCell> = cells.values.toList()

    @Synchronized
    fun clear() = cells.clear()

    /** O cubinho mais forte (o "ímã"), se passou do nível de ímã forte. */
    @Synchronized
    fun magnet(): FieldCell? = cells.values.maxByOrNull { it.delta }?.takeIf { FieldLogic.level(it.delta) == 2 }

    /** Cubinhos com 60 Hz (provável fio com corrente). */
    @Synchronized
    fun humCells(): List<FieldCell> = cells.values.filter { (it.hum ?: 0f) >= FieldLogic.HUM_ON }

    @Synchronized
    fun peak(): Float = cells.values.maxOfOrNull { it.delta } ?: 0f

    fun summary(): String {
        val n = size
        if (n == 0) return "Mapa vazio: passa o celular rente à superfície primeiro."
        val m = magnet()
        val hum = humCells().size
        val parts = mutableListOf("$n ponto(s) mapeados, pico +${FieldLogic.fmt(peak())} µT")
        if (m != null) parts += "ímã forte encontrado"
        if (hum > 0) parts += "$hum ponto(s) com 60 Hz (provável fio ligado)"
        return parts.joinToString(", ") + "."
    }
}
