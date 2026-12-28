package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * O Hélio no chat Earth (1.2.0): o personagem fica no meio da Terra, com os pés no lugar para onde você olha, e reage
 * ao que o planeta faz. Lógica pura (sem Android), para dar para testar; quem desenha é o [HelioBodyArt].
 *
 * - A Terra anda devagar debaixo dele (arrastar, giro sozinho): ele anda. Mais rápido: corre. Num empurrão forte: voa.
 * - Uma viagem ("me leva para o Japão", dois toques num lugar longe): decola, voa até lá, pousa e comemora
 *   (um pulo; dois quando a viagem é longa).
 * - Parado: paira no ar. Depois de [SIT_AFTER] segundos sem nada acontecer, pousa e senta; levanta quando a Terra mexe.
 *
 * A velocidade é contada em "corpos por segundo" (quantas vezes a altura dele o chão anda num segundo), para valer
 * igual no celular fechado, no Fold aberto e com qualquer zoom.
 */
class EarthHelio(private val rnd: Random = Random.Default) {
    val actor = HelioActor()
    val sparks = HelioSparks(rnd)

    enum class Mode { HOVER, WALK, RUN, FLY, SIT, RISE, PARTY }

    var mode = Mode.HOVER
        private set
    /** Onde os pés estão, em px a partir do centro da Terra. */
    var x = 0f
        private set
    var y = 0f
        private set
    /** A escala do desenho (1 = 351 px de altura). */
    var s = 0.3f
        private set
    /** Quanto ele está em voo de viagem (0 = no lugar, 1 = lá em cima): sobe um pouco na tela e a sombra se afasta. */
    var lift = 0f
        private set
    /** Velocidade do chão debaixo dele, suavizada (corpos por segundo). */
    var speed = 0f
        private set

    private var last: EarthLogic.Cam? = null
    private var side = 0f
    private var clock = 0f
    private var inMode = 0f
    private var still = 0f
    private var flipAt = -9f
    private var airborne = false
    private var tripFrom: EarthLogic.Cam? = null
    private var tripFly = false
    private var hadGoal = false
    private var party: HelioBody.Act? = null
    private var partyAt = 0f
    private var secondBurst = false

    /**
     * Anda [dt] segundos. [cam] = para onde a Terra olha agora; [goal] = para onde ela está indo numa viagem
     * (null fora de viagem); [r0] = raio da Terra na tela com zoom 1 (px).
     */
    fun step(dt: Float, cam: EarthLogic.Cam, goal: EarthLogic.Cam?, r0: Float) {
        if (r0 <= 0f) return
        val d = dt.coerceIn(0f, 0.1f)
        clock += d
        inMode += d
        val k = r0 / REF_R0
        s = min(MAX_S, k * (HelioBody.mix(0.30f, 0.21f, HelioBody.sst(1f, 4.2f, cam.z.toFloat())) + 0.05f * lift))
        val body = HelioBody.CELL_H * s

        // o chão debaixo dele: quanto andou na tela desde o quadro anterior
        val prev = last
        last = cam
        var gx = 0f
        var raw = 0f
        if (prev != null && d > 0f) {
            val r = r0 * cam.z * RAD
            gx = (EarthLogic.wrap(cam.lon - prev.lon) * cos(cam.lat * RAD) * r / d).toFloat() / body
            val gy = ((cam.lat - prev.lat) * r / d).toFloat() / body
            raw = hypot(gx, gy).coerceAtMost(40f)
            gx = gx.coerceIn(-40f, 40f)
        }
        val a = 1 - exp(-d / 0.10f)
        speed += (raw - speed) * a
        side += (gx - side) * a

        // viagem: começa quando aparece um destino; se for longe, ele vai voando e comemora na chegada
        if (goal != null && !hadGoal) {
            val from = prev ?: cam
            tripFrom = from
            tripFly = angle(from, goal) >= TRIP_FLY
        }
        if (goal == null && hadGoal) {
            val from = tripFrom
            if (from != null) {
                val ang = angle(from, cam)
                if (ang >= TRIP_FLY) { party = if (ang >= TRIP_FAR) HelioBody.Act.JOY else HelioBody.Act.HOP; partyAt = clock }
            }
            tripFrom = null
            tripFly = false
        }
        hadGoal = goal != null
        // a comemoração é da chegada: se a Terra não sossegar logo, fica sem
        if (party != null && clock - partyAt > PARTY_WAIT) party = null

        val moving = speed > (if (mode == Mode.WALK || mode == Mode.RUN || mode == Mode.FLY) 0.05f else 0.10f)
        if (moving || goal != null) still = 0f else still += d

        val want = when {
            tripFly && goal != null -> Mode.FLY
            speed > (if (mode == Mode.FLY) 1.5f else 2.4f) -> Mode.FLY
            speed > (if (mode == Mode.RUN) 0.65f else 0.95f) -> Mode.RUN
            moving -> Mode.WALK
            still >= SIT_AFTER -> Mode.SIT
            else -> Mode.HOVER
        }
        val rest = want == Mode.HOVER || want == Mode.SIT

        when (mode) {
            Mode.PARTY -> {
                if (!secondBurst && actor.act == HelioBody.Act.JOY && actor.t >= 1.26f) { secondBurst = true; sparks.burst(x, y - 60 * k, 14, 130 * k, 7 * k) }
                if (!rest && speed > 0.5f) go(want) else if (actor.t >= HelioBody.length(actor.act)) go(Mode.HOVER)
            }
            Mode.RISE -> if (inMode >= HelioBody.length(HelioBody.Act.STAND)) go(if (rest) Mode.HOVER else want)
            Mode.SIT -> if (!rest) { actor.set(HelioBody.Act.STAND, 0.12f); enter(Mode.RISE) } else if (actor.act != HelioBody.Act.SIT && !airborne) actor.set(HelioBody.Act.SIT, 0.22f)
            else -> {
                val p = party
                if (p != null && rest && !airborne && mode != Mode.FLY) {
                    party = null
                    secondBurst = false
                    actor.set(p, 0.16f)
                    actor.face = 1f
                    sparks.burst(x, y - 60 * k, if (p == HelioBody.Act.JOY) 18 else 12, (if (p == HelioBody.Act.JOY) 150 else 110) * k, (if (p == HelioBody.Act.JOY) 8 else 7) * k)
                    enter(Mode.PARTY)
                } else if (want != mode && inMode >= minTime(mode)) go(want)
                else if (mode == Mode.FLY && actor.act == HelioBody.Act.TAKEOFF && inMode >= 0.3f) actor.set(HelioBody.Act.DASH, 0.2f)
            }
        }

        // altura: paira parado, sobe na viagem, encosta no chão para andar, sentar e comemorar
        val up = when (mode) {
            Mode.HOVER -> if (party != null) 0f else 60 * s
            Mode.FLY -> 131 * s
            else -> 0f
        }
        actor.alt += (up - actor.alt) * (1 - exp(-d * 5f))
        val nowAir = actor.alt > 0.05f * body
        if (airborne && !nowAir && up == 0f) {
            actor.bump(1.1f)
            repeat(6) { sparks.add(x + (rnd.nextFloat() - 0.5f) * 30 * k, y, (rnd.nextFloat() - 0.5f) * 110 * k, (-20 - rnd.nextFloat() * 30) * k, 0.5f, 6 * k, 30 * k) }
        }
        airborne = nowAir
        lift += ((if (mode == Mode.FLY) 1f else 0f) - lift) * (1 - exp(-d * 4f))
        x = 0f
        y = -26 * k * lift

        // olha para onde vai (só vira se o movimento for mesmo para o lado, e não fica virando toda hora)
        val dir = sign(side)
        if (speed > 0.08f && abs(side) / speed > 0.34f && dir != 0f && dir != actor.face && clock - flipAt > 0.3f) { actor.face = dir; flipAt = clock }

        val dash = actor.act == HelioBody.Act.DASH
        actor.rot += ((if (dash) -0.08f else 0f) - actor.rot) * min(1f, d * 6f)
        if (dash && rnd.nextFloat() < d * 70f) sparks.add(
            x - actor.face * 110 * s + (rnd.nextFloat() - 0.5f) * 8 * k, y - actor.alt - 150 * s + (rnd.nextFloat() - 0.5f) * 16 * k,
            -actor.face * (40 + rnd.nextFloat() * 50) * k, (8 + rnd.nextFloat() * 16) * k, 0.5f + rnd.nextFloat() * 0.4f, (4 + rnd.nextFloat() * 5) * k, 16 * k,
        )

        actor.step(d)
        sparks.step(d)
    }

    /** Sentado e quieto, sem faísca no ar: a tela pode ser redesenhada mais devagar. */
    val calm: Boolean get() = mode == Mode.SIT && actor.act == HelioBody.Act.SIT && actor.t > 1.2f && sparks.dots.isEmpty()

    private fun minTime(m: Mode) = when (m) { Mode.FLY -> 0.5f; Mode.WALK, Mode.RUN -> 0.22f; else -> 0f }

    private fun enter(m: Mode) { mode = m; inMode = 0f }

    private fun go(m: Mode) {
        when (m) {
            Mode.WALK -> actor.set(HelioBody.Act.WALK, 0.2f)
            Mode.RUN -> actor.set(HelioBody.Act.RUN, 0.16f)
            Mode.FLY -> if (mode != Mode.FLY) {
                actor.set(HelioBody.Act.TAKEOFF, 0.14f)
                val k = s / 0.30f
                if (!airborne) repeat(7) { sparks.add(x + (rnd.nextFloat() - 0.5f) * 30 * k, y, (rnd.nextFloat() - 0.5f) * 110 * k, (-20 - rnd.nextFloat() * 30) * k, 0.5f, 6 * k, 30 * k) }
            }
            Mode.HOVER -> actor.set(HelioBody.Act.GLIDE, 0.3f)
            // senta só depois de encostar no chão (ver o passo)
            Mode.SIT -> if (!airborne) actor.set(HelioBody.Act.SIT, 0.22f)
            Mode.RISE, Mode.PARTY -> Unit
        }
        enter(m)
    }

    /** Volta ao começo (saiu do chat, a tela foi refeita). */
    fun reset() {
        actor.reset(); sparks.clear()
        mode = Mode.HOVER; last = null; speed = 0f; side = 0f; inMode = 0f; still = 0f; lift = 0f; x = 0f; y = 0f
        airborne = false; tripFrom = null; tripFly = false; hadGoal = false; party = null; secondBurst = false
    }

    companion object {
        /** O raio da Terra na prévia em que os tamanhos foram acertados. */
        const val REF_R0 = 183f
        const val MAX_S = 1.5f
        const val SIT_AFTER = 14f
        /** Viagem a partir deste ângulo (graus) vai voando e tem comemoração; a partir de [TRIP_FAR], dois pulos. */
        const val TRIP_FLY = 8.0
        const val TRIP_FAR = 45.0
        /** Quanto a comemoração espera a Terra sossegar depois da chegada (segundos). */
        const val PARTY_WAIT = 3f
        private const val RAD = PI / 180.0

        /** Ângulo entre dois lugares, em graus. */
        fun angle(a: EarthLogic.Cam, b: EarthLogic.Cam): Double {
            val la = a.lat * RAD
            val lb = b.lat * RAD
            val h = sin((lb - la) / 2).pow(2) + cos(la) * cos(lb) * sin(EarthLogic.wrap(b.lon - a.lon) * RAD / 2).pow(2)
            return 2 * asin(sqrt(h.coerceIn(0.0, 1.0))) / RAD
        }
    }
}
