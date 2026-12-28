package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * O corpo do Hélio (1.2.0): o personagem de capa vermelha, com a coroa de dois elétrons na altura da testa.
 * Aqui fica só a lógica dos movimentos (sem Android), para dar para testar: qual quadro dos desenhos entra em cada
 * instante, com que peso, e o balanço do corpo. Quem desenha é o [HelioBodyArt].
 *
 * Os desenhos são 95 quadros em duas folhas (assets/helio): a do chão (andar 24 e correr 24) e a do ar
 * (decolar > disparar > planar 21, sentar 13, comemorar 13). Cada quadro tem 352 x 351 px. Entre dois quadros
 * vizinhos o desenho é misturado a cada atualização da tela, então o movimento acompanha os 120 Hz.
 */
object HelioBody {
    const val CELL_W = 352
    const val CELL_H = 351
    const val COLS = 8
    /** Quantos quadros ficam na primeira folha (a do chão). */
    const val SPLIT = 48
    const val FRAMES = 95
    /** O ponto dos pés dentro do quadro: é ele que encosta no chão. */
    const val AX = 222.62f
    const val GY = 338.81f

    // onde cada sequência começa
    const val WALK = 0
    const val RUN = 24
    const val TAKEOFF = 48
    const val DASH = 54
    const val GLIDE = 60
    const val SIT = 69
    const val JOY = 82

    /** A coroa em cada quadro: centro (x, y) a partir dos pés, os dois raios e o giro (radianos). */
    private val ELL: FloatArray = floatArrayOf(
        -0.2f, -297.4f, 15.4f, 74.8f, 1.567f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.568f,
        -0.1f, -297.4f, 15.4f, 74.8f, 1.569f,
        -0.1f, -297.4f, 15.4f, 74.8f, 1.57f,
        -0.0f, -297.4f, 15.4f, 74.8f, 1.57f,
        0.0f, -297.4f, 15.4f, 74.8f, 1.571f,
        0.1f, -297.4f, 15.4f, 74.8f, 1.572f,
        0.1f, -297.4f, 15.4f, 74.8f, 1.572f,
        0.1f, -297.4f, 15.4f, 74.8f, 1.572f,
        0.1f, -297.4f, 15.4f, 74.8f, 1.572f,
        0.1f, -297.4f, 15.4f, 74.8f, 1.572f,
        0.1f, -297.4f, 15.4f, 74.8f, 1.572f,
        0.1f, -297.4f, 15.4f, 74.8f, 1.572f,
        0.0f, -297.4f, 15.4f, 74.8f, 1.571f,
        -0.0f, -297.4f, 15.4f, 74.8f, 1.57f,
        -0.1f, -297.4f, 15.4f, 74.8f, 1.569f,
        -0.1f, -297.4f, 15.4f, 74.8f, 1.569f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.568f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.567f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.567f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.567f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.567f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.567f,
        -0.2f, -297.4f, 15.4f, 74.8f, 1.567f,
        3.0f, -294.1f, 15.4f, 74.8f, 1.615f,
        3.1f, -294.1f, 15.4f, 74.8f, 1.616f,
        3.1f, -294.1f, 15.4f, 74.8f, 1.616f,
        3.1f, -294.1f, 15.4f, 74.8f, 1.616f,
        3.1f, -294.1f, 15.4f, 74.8f, 1.617f,
        3.2f, -294.1f, 15.4f, 74.8f, 1.617f,
        3.2f, -294.1f, 15.4f, 74.8f, 1.618f,
        3.1f, -294.1f, 15.4f, 74.8f, 1.617f,
        3.1f, -294.1f, 15.4f, 74.8f, 1.616f,
        3.0f, -294.1f, 15.4f, 74.8f, 1.615f,
        3.0f, -294.1f, 15.4f, 74.8f, 1.615f,
        3.0f, -294.1f, 15.4f, 74.8f, 1.614f,
        2.9f, -294.1f, 15.4f, 74.8f, 1.613f,
        3.1f, -294.1f, 15.4f, 74.8f, 1.616f,
        3.3f, -294.1f, 15.4f, 74.8f, 1.619f,
        3.5f, -294.1f, 15.4f, 74.8f, 1.622f,
        3.7f, -294.1f, 15.4f, 74.8f, 1.625f,
        3.9f, -294.0f, 15.4f, 74.8f, 1.627f,
        4.0f, -294.0f, 15.4f, 74.8f, 1.63f,
        3.9f, -294.0f, 15.4f, 74.8f, 1.628f,
        3.7f, -294.1f, 15.4f, 74.8f, 1.625f,
        3.5f, -294.1f, 15.4f, 74.8f, 1.623f,
        3.4f, -294.1f, 15.4f, 74.8f, 1.62f,
        3.2f, -294.1f, 15.4f, 74.8f, 1.618f,
        4.4f, -298.0f, 15.4f, 74.8f, 1.635f,
        4.8f, -296.7f, 15.4f, 74.8f, 1.641f,
        5.2f, -295.3f, 15.4f, 74.8f, 1.648f,
        5.7f, -293.9f, 15.4f, 74.8f, 1.654f,
        6.1f, -292.5f, 15.4f, 74.8f, 1.661f,
        6.6f, -291.1f, 15.4f, 74.8f, 1.667f,
        7.0f, -289.7f, 15.4f, 74.8f, 1.674f,
        7.7f, -289.6f, 15.4f, 74.8f, 1.684f,
        8.4f, -289.5f, 15.4f, 74.8f, 1.695f,
        9.2f, -289.4f, 15.4f, 74.8f, 1.705f,
        9.9f, -289.3f, 15.4f, 74.8f, 1.716f,
        10.6f, -289.2f, 15.4f, 74.8f, 1.726f,
        11.3f, -289.1f, 15.4f, 74.8f, 1.737f,
        10.9f, -289.2f, 15.4f, 74.8f, 1.731f,
        10.5f, -289.2f, 15.4f, 74.8f, 1.725f,
        10.0f, -289.3f, 15.4f, 74.8f, 1.719f,
        9.6f, -289.4f, 15.4f, 74.8f, 1.712f,
        9.2f, -289.4f, 15.4f, 74.8f, 1.706f,
        8.8f, -289.5f, 15.4f, 74.8f, 1.7f,
        8.4f, -289.5f, 15.4f, 74.8f, 1.694f,
        8.0f, -289.6f, 15.4f, 74.8f, 1.688f,
        4.1f, -265.7f, 15.4f, 74.8f, 1.632f,
        4.6f, -260.8f, 15.4f, 74.8f, 1.638f,
        5.0f, -255.9f, 15.4f, 74.8f, 1.644f,
        5.4f, -251.1f, 15.4f, 74.8f, 1.651f,
        5.9f, -246.2f, 15.4f, 74.8f, 1.657f,
        6.3f, -241.3f, 15.4f, 74.8f, 1.663f,
        6.7f, -236.5f, 15.4f, 74.8f, 1.67f,
        5.3f, -239.8f, 15.4f, 74.8f, 1.648f,
        3.8f, -243.1f, 15.4f, 74.8f, 1.627f,
        2.3f, -246.5f, 15.4f, 74.8f, 1.605f,
        0.9f, -249.8f, 15.4f, 74.8f, 1.584f,
        -0.6f, -253.1f, 15.4f, 74.8f, 1.562f,
        -2.1f, -256.5f, 15.4f, 74.8f, 1.54f,
        8.4f, -253.1f, 14.9f, 72.0f, 1.698f,
        5.5f, -259.7f, 14.9f, 72.0f, 1.655f,
        2.6f, -266.3f, 14.9f, 72.0f, 1.611f,
        -0.2f, -273.0f, 14.9f, 72.0f, 1.568f,
        -3.1f, -279.6f, 14.9f, 72.0f, 1.524f,
        -5.9f, -286.2f, 14.9f, 72.0f, 1.48f,
        -8.8f, -292.8f, 14.9f, 72.0f, 1.437f,
        -7.4f, -292.1f, 14.9f, 72.0f, 1.458f,
        -6.0f, -291.3f, 14.9f, 72.0f, 1.479f,
        -4.7f, -290.6f, 14.9f, 72.0f, 1.499f,
        -3.3f, -289.8f, 14.9f, 72.0f, 1.52f,
        -1.9f, -289.1f, 14.9f, 72.0f, 1.541f,
        -0.6f, -288.3f, 14.9f, 72.0f, 1.562f,
    )

    /** O que ele faz. [spin] = a velocidade dos dois elétrons da coroa (radianos por segundo). */
    enum class Act(val spin: Float) {
        WALK(2.6f), RUN(4.8f), TAKEOFF(5.2f), DASH(6.4f), GLIDE(2.0f), SIT(1.3f), STAND(2.2f), JOY(4.4f), HOP(4.4f)
    }

    /** Um quadro dos desenhos e quanto ele pesa na mistura. */
    class Part(val frame: Int, val w: Float)

    /**
     * A pose num instante: os quadros com peso e o balanço do corpo. [dy] sobe e desce (px do desenho), [rot] inclina
     * (radianos) em volta do ponto [piv] acima dos pés, [sy] estica na vertical e [alt] é a altura do pulo (px do desenho).
     */
    class Pose(val parts: List<Part>, val dy: Float, val rot: Float, val sy: Float, val piv: Float, val alt: Float)

    /** Coroa já misturada: centro, raios e giro. */
    class Crown(val x: Float, val y: Float, val rx: Float, val ry: Float, val rot: Float)

    private const val TAU = (2 * PI).toFloat()

    fun c01(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x

    /** Curva suave de 0 a 1 entre [a] e [b]. */
    fun sst(a: Float, b: Float, x: Float): Float { val t = c01((x - a) / (b - a)); return t * t * (3 - 2 * t) }

    fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Em que folha e em que casa o quadro está: (folha, coluna, linha). */
    fun cell(frame: Int): Triple<Int, Int, Int> {
        val sheet = if (frame < SPLIT) 0 else 1
        val l = if (frame < SPLIT) frame else frame - SPLIT
        return Triple(sheet, l % COLS, l / COLS)
    }

    /** Os dois quadros vizinhos da posição [p] (com casas decimais) de uma sequência de [n] passos. */
    fun blend(base: Int, p: Float, n: Int, loop: Boolean): List<Part> {
        val i = floor(p).toInt()
        val fr = p - i
        if (loop) return listOf(Part(base + ((i % n) + n) % n, 1 - fr), Part(base + (((i + 1) % n) + n) % n, fr))
        if (p >= n) return listOf(Part(base + n, 1f))
        if (p <= 0f) return listOf(Part(base, 1f))
        return listOf(Part(base + i, 1 - fr), Part(base + i + 1, fr))
    }

    /** A pose de cada ação no instante [t] (segundos desde que ela começou). */
    fun poseOf(act: Act, t: Float): Pose {
        val f: List<Part>
        var dy = 0f
        var rot = 0f
        var sy = 1f
        var piv = 150f
        var alt = 0f
        when (act) {
            Act.WALK -> {
                val ph = (t / 0.92f) % 1f
                f = blend(WALK, ph * 24, 24, true)
                dy = -5 * (0.5f - 0.5f * cos(2 * TAU * ph)); rot = 0.018f * sin(TAU * ph + 0.6f); piv = 0f
            }
            Act.RUN -> {
                val ph = (t / 0.5f) % 1f
                f = blend(RUN, ph * 24, 24, true)
                dy = -9 * (0.5f + 0.5f * cos(2 * TAU * ph)); rot = 0.06f; piv = 0f
            }
            Act.GLIDE -> {
                f = if (t < 0.35f) blend(DASH, sst(0f, 0.35f, t) * 6, 6, false)
                else blend(GLIDE, (0.5f - 0.5f * cos(TAU * (t - 0.35f) / 2.6f)) * 8, 8, false)
                dy = 7 * sin(TAU * t / 3.3f); rot = 0.03f * sin(TAU * t / 4.1f)
            }
            Act.DASH -> {
                f = if (t < 0.3f) blend(TAKEOFF, sst(0f, 0.3f, t) * 6, 6, false) else listOf(Part(DASH, 1f))
                dy = 3 * sin(TAU * t / 0.8f)
            }
            Act.TAKEOFF -> { f = listOf(Part(TAKEOFF, 1f)); sy = 1 + 0.05f * sst(0f, 0.25f, t) }
            Act.SIT -> {
                val b = sst(0.46f, 0.8f, t)
                f = blend(SIT, 6 * sst(0.08f, 0.36f, t) + 6 * b, 12, false)
                sy = 1 - 0.05f * exp(-((t - 0.36f) / 0.09f).pow(2)) + 0.012f * sin(TAU * t / 3.4f) * b; piv = 0f
            }
            Act.STAND -> { f = blend(SIT, 12 * (1 - sst(0f, 0.42f, t)), 12, false); piv = 0f }
            Act.JOY, Act.HOP -> {
                // agacha, sobe, cai de braços abertos: dois pulos (JOY) ou um (HOP)
                val two = act == Act.JOY
                val d = 0.56f
                val j0 = 0.16f
                val j1 = 1.2f
                var q = 6 * sst(0.08f, 0.26f, t) + 6 * sst(j0 + d - 0.14f, j0 + d + 0.04f, t)
                if (two) q += -6 * sst(j1 - 0.08f, j1 + 0.10f, t) + 6 * sst(j1 + d - 0.14f, j1 + d + 0.04f, t)
                f = blend(JOY, q, 12, false)
                val jumps = if (two) floatArrayOf(j0, j1) else floatArrayOf(j0)
                for (j in jumps) {
                    val u = (t - j) / d
                    if (u > 0f && u < 1f) alt = 62 * sin(PI.toFloat() * u)
                    val e = t - (j + d)
                    if (e > 0f) sy -= 0.09f * exp(-e * 9) * cos(e * 20)
                }
                if (t < 0.16f) sy -= 0.05f * sst(0f, 0.16f, t)
                if (t > jumps.last() + d + 0.3f) sy += 0.012f * sin(TAU * t / 1.6f)
                piv = 0f
            }
        }
        return Pose(f, dy, rot, sy, piv, alt)
    }

    /** Quanto dura a comemoração até ele sossegar (segundos). */
    fun length(act: Act): Float = when (act) {
        Act.JOY -> 1.2f + 0.56f + 0.45f
        Act.HOP -> 0.16f + 0.56f + 0.45f
        Act.STAND -> 0.42f
        Act.SIT -> 0.8f
        else -> 0f
    }

    /** A coroa da mistura de quadros (média com os pesos). Sem quadros, devolve null. */
    fun crown(parts: List<Part>): Crown? {
        var tot = 0f
        for (p in parts) if (p.w > MIN_W) tot += p.w
        if (tot <= 0f) return null
        val e = FloatArray(5)
        for (p in parts) if (p.w > MIN_W) { val o = p.frame.coerceIn(0, FRAMES - 1) * 5; for (i in 0 until 5) e[i] += ELL[o + i] * p.w / tot }
        return Crown(e[0], e[1], e[2], e[3], e[4])
    }

    /** Peso abaixo disto não é desenhado. */
    const val MIN_W = 0.004f
}

/** O Hélio em cena: a ação de agora, a de antes (durante a troca) e o corpo que balança. Lógica pura. */
class HelioActor {
    var act = HelioBody.Act.GLIDE
        private set
    /** Segundos desde que a ação começou. */
    var t = 5f
        private set
    private var prev: HelioBody.Act? = null
    private var prevT = 0f
    private var mixK = 1f
    private var mixDur = 0.2f

    /** Para que lado ele olha (1 = direita, -1 = esquerda) e o giro do corpo até lá. */
    var face = 1f
    var turn = 1f
        private set
    /** Mola do amassado ao pousar (0 = normal) e a velocidade dela. Um empurrão negativo na velocidade amassa. */
    var squash = 0f
        private set
    private var squashV = 0f
    /** Altura do chão (px da tela) e inclinação a mais (radianos): quem dirige a cena é que põe. */
    var alt = 0f
    var rot = 0f
    /** O ângulo dos elétrons na coroa e a velocidade de agora. */
    var orb = 0.6f
        private set
    var orbSpeed = 2f
        private set

    fun set(a: HelioBody.Act, seconds: Float = 0.2f) {
        if (a == act) return
        prev = act; prevT = t; act = a; t = 0f; mixK = 0f; mixDur = seconds.coerceAtLeast(0.01f)
    }

    /** Amassa o corpo (pouso, arrancada). */
    fun bump(v: Float) { squashV -= v }

    fun step(dt: Float) {
        t += dt
        if (prev != null) { prevT += dt; mixK += dt / mixDur; if (mixK >= 1f) { mixK = 1f; prev = null } }
        turn += (face - turn) * min(1f, dt * 16)
        squashV += (-260 * squash - 18 * squashV) * dt
        squash += squashV * dt
        orbSpeed += (act.spin - orbSpeed) * min(1f, dt * 3)
        orb = (orb + orbSpeed * dt) % (2 * PI).toFloat()
    }

    fun pose(): HelioBody.Pose {
        val p = HelioBody.poseOf(act, t)
        val pa = prev ?: return p
        val q = HelioBody.poseOf(pa, prevT)
        val m = HelioBody.sst(0f, 1f, mixK)
        val parts = ArrayList<HelioBody.Part>(q.parts.size + p.parts.size)
        for (x in q.parts) parts += HelioBody.Part(x.frame, x.w * (1 - m))
        for (x in p.parts) parts += HelioBody.Part(x.frame, x.w * m)
        return HelioBody.Pose(
            parts, HelioBody.mix(q.dy, p.dy, m), HelioBody.mix(q.rot, p.rot, m), HelioBody.mix(q.sy, p.sy, m),
            if (m < 0.5f) q.piv else p.piv, HelioBody.mix(q.alt, p.alt, m),
        )
    }

    /** A altura dele acima do chão, em px da tela, com o desenho na escala [s]. */
    fun height(s: Float): Float = alt + pose().alt * s

    /** O giro para o lado, para desenhar: nunca fica fino demais no meio da virada. */
    fun flip(): Float = (if (turn < 0f) -1f else 1f) * max(0.14f, abs(turn))

    /** Volta ao começo (parado no ar, olhando para a direita). */
    fun reset() {
        act = HelioBody.Act.GLIDE; t = 5f; prev = null; mixK = 1f
        face = 1f; turn = 1f; squash = 0f; squashV = 0f; alt = 0f; rot = 0f
    }
}

/** Faíscas douradas: o rastro do voo, a poeira do pouso e a festa. Lógica pura; o acaso entra por [rnd]. */
class HelioSparks(private val rnd: Random = Random.Default) {
    class Dot(var x: Float, var y: Float, var vx: Float, var vy: Float, val life: Float, val size: Float, val g: Float) { var t = 0f }

    private val list = ArrayList<Dot>()
    val dots: List<Dot> get() = list

    fun add(x: Float, y: Float, vx: Float, vy: Float, life: Float, size: Float, g: Float = 0f) {
        if (list.size < MAX) list += Dot(x, y, vx, vy, life, size, g)
    }

    /** Uma roda de [n] faíscas saindo de (x, y) a [speed] px por segundo. */
    fun burst(x: Float, y: Float, n: Int, speed: Float, size: Float) {
        for (i in 0 until n) {
            val a = (2 * PI).toFloat() * (i + rnd.nextFloat() * 0.8f) / n
            val v = speed * (0.5f + rnd.nextFloat() * 0.7f)
            val r0 = size * 5.5f
            add(x + cos(a) * r0, y + sin(a) * r0 * 0.9f, cos(a) * v, sin(a) * v - speed * 0.35f, 0.7f + rnd.nextFloat() * 0.5f, size * (0.6f + rnd.nextFloat() * 0.8f), 120f)
        }
    }

    fun step(dt: Float) {
        val it = list.iterator()
        while (it.hasNext()) {
            val q = it.next()
            q.t += dt
            if (q.t >= q.life) { it.remove(); continue }
            q.vy += q.g * dt
            q.vx *= 1 - 1.6f * dt
            q.vy *= 1 - 1.2f * dt
            q.x += q.vx * dt
            q.y += q.vy * dt
        }
    }

    fun clear() = list.clear()

    companion object { const val MAX = 220 }
}
