package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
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
 * O Hélio no chat Earth. Lógica pura (sem Android), para dar para testar; quem desenha é o [HelioBodyArt].
 *
 * 1.4.0: ele fica de prontidão num canto da tela (de fábrica, o de cima à direita), fora da frente da Terra.
 * - Um toque nele: ele decola, voa até o canto seguinte fazendo uma curva por dentro da tela, pousa e dá um pulo.
 *   A ordem é cima à direita, cima à esquerda, baixo à esquerda, baixo à direita, e volta.
 * - Parado: paira no ar. Depois de [SIT_AFTER] segundos sem nada acontecer, senta; levanta quando algo acontece.
 * - Uma viagem da Terra ("me leva para o Japão", dois toques num lugar longe): ele voa no lugar, com rastro, e
 *   comemora na chegada (um pulo; dois quando a viagem é longa).
 *
 * Antes (1.2.0) ele ficava no meio da Terra e andava ou corria quando ela girava: cobria o lugar que se estava olhando.
 */
class EarthHelio(private val rnd: Random = Random.Default) {
    val actor = HelioActor()
    val sparks = HelioSparks(rnd)

    /** Os quatro cantos, na ordem em que o toque passa por eles. */
    enum class Corner {
        TOP_RIGHT, TOP_LEFT, BOTTOM_LEFT, BOTTOM_RIGHT;

        val right: Boolean get() = this == TOP_RIGHT || this == BOTTOM_RIGHT
        val top: Boolean get() = this == TOP_RIGHT || this == TOP_LEFT
        fun next(): Corner = entries[(ordinal + 1) % entries.size]

        companion object {
            /** O que estava guardado; nada guardado (ou um número que não existe) = cima à direita. */
            fun of(saved: Int): Corner = entries.getOrElse(saved) { TOP_RIGHT }
        }
    }

    /**
     * A área do chat Earth, em px: tamanho ([w], [h]), a altura do corpo dele ([body]), a folga das bordas ([margin]),
     * o espaço do título em cima ([top]) e o dos botões embaixo ([bottom]).
     */
    class Field(val w: Float, val h: Float, val body: Float, val margin: Float, val top: Float, val bottom: Float)

    enum class Mode { HOVER, SIT, FLY, PARTY, MOVE }

    var mode = Mode.HOVER
        private set
    var corner = Corner.TOP_RIGHT
        private set
    /** Onde os pés estão, em px da área do chat. */
    var x = 0f
        private set
    var y = 0f
        private set
    /** A escala do desenho (1 = 351 px de altura). */
    var s = 0.3f
        private set

    private var field: Field? = null
    private var placed = false
    private var last: EarthLogic.Cam? = null
    private var side = 0f
    private var clock = 0f
    private var inMode = 0f
    private var still = 0f
    private var tripFrom: EarthLogic.Cam? = null
    private var tripFly = false
    private var hadGoal = false
    private var party: HelioBody.Act? = null
    private var secondBurst = false
    // a mudança de canto: de onde saiu, há quanto tempo, quanto dura e o tamanho da curva
    private var fromX = 0f
    private var fromY = 0f
    private var moveT = 0f
    private var moveDur = 0.8f
    private var arc = 0f

    /** Começa (ou volta) no canto [c], sem voo: é o canto guardado da outra vez. */
    fun put(c: Corner) { corner = c; placed = false; if (mode == Mode.MOVE) enter(Mode.HOVER) }

    /** O toque caiu nele? (com uma folga em volta do corpo) */
    fun hit(px: Float, py: Float): Boolean {
        val b = field?.body ?: return false
        return abs(px - x) <= b * 0.42f && py <= y + b * 0.08f && py >= y - actor.alt - b * 1.05f
    }

    /** Um toque nele: vai para o canto seguinte. Devolve false se ele já está no meio de uma mudança. */
    fun tap(): Boolean {
        val f = field ?: return false
        if (mode == Mode.MOVE) return false
        corner = corner.next()
        val (tx, ty) = spot(corner, f)
        // o caminho começa de onde o corpo está (ele pairava um pouco acima do "chão" do canto)
        fromX = x
        fromY = y - actor.alt
        actor.alt = 0f
        y = fromY
        moveT = 0f
        val dist = hypot(tx - fromX, ty - fromY)
        moveDur = (dist / (f.body * SPEED)).coerceIn(0.55f, 1.05f)
        arc = min(dist * 0.16f, f.body * 0.9f)
        if (abs(tx - fromX) > f.body * 0.2f) actor.face = sign(tx - fromX)
        party = null
        actor.set(HelioBody.Act.TAKEOFF, 0.1f)
        actor.bump(0.9f)
        val k = s / 0.30f
        sparks.burst(x, y - f.body * 0.45f, 10, 110 * k, 6 * k)
        enter(Mode.MOVE)
        return true
    }

    /**
     * Anda [dt] segundos. [cam] = para onde a Terra olha agora; [goal] = para onde ela está indo numa viagem
     * (null fora de viagem); [f] = a área do chat.
     */
    fun step(dt: Float, cam: EarthLogic.Cam, goal: EarthLogic.Cam?, f: Field) {
        if (f.w <= 0f || f.h <= 0f || f.body <= 0f) return
        field = f
        val d = dt.coerceIn(0f, 0.1f)
        clock += d
        inMode += d
        s = min(MAX_S, f.body / HelioBody.CELL_H)
        val k = s / 0.30f
        val (hx, hy) = spot(corner, f)
        if (!placed) { x = hx; y = hy; placed = true; actor.face = inward() }

        // para que lado a Terra anda (ele olha para lá enquanto voa no lugar)
        val prev = last
        last = cam
        if (prev != null && d > 0f) {
            val gx = (EarthLogic.wrap(cam.lon - prev.lon) * cos(cam.lat * RAD) / d).toFloat()
            side += (gx - side) * (1 - exp(-d / 0.10f))
        }

        // viagem da Terra: começa quando aparece um destino; se for longe, ele voa no lugar e comemora na chegada
        if (goal != null && !hadGoal) {
            val from = prev ?: cam
            tripFrom = from
            tripFly = angle(from, goal) >= TRIP_FLY
        }
        if (goal == null && hadGoal) {
            val from = tripFrom
            if (from != null && mode != Mode.MOVE) {
                val ang = angle(from, cam)
                if (ang >= TRIP_FLY) party = if (ang >= TRIP_FAR) HelioBody.Act.JOY else HelioBody.Act.HOP
            }
            tripFrom = null
            tripFly = false
        }
        hadGoal = goal != null
        val trip = tripFly && goal != null
        if (trip || mode == Mode.MOVE || mode == Mode.PARTY) still = 0f else still += d

        when (mode) {
            Mode.MOVE -> {
                moveT += d
                val u = HelioBody.c01(moveT / moveDur)
                val e = HelioBody.sst(0f, 1f, u)
                // a curva vai para dentro da tela: ele não sai pela borda no meio do caminho
                val mx = (fromX + hx) / 2f
                val my = (fromY + hy) / 2f
                val cx = f.w / 2f - mx
                val cy = f.h / 2f - my
                val cl = hypot(cx, cy).coerceAtLeast(1f)
                val bow = sin(PI.toFloat() * u) * arc
                val nx = HelioBody.mix(fromX, hx, e) + cx / cl * bow
                val ny = HelioBody.mix(fromY, hy, e) + cy / cl * bow
                val vx = nx - x
                val vy = ny - y
                x = nx
                y = ny
                if (actor.act == HelioBody.Act.TAKEOFF && moveT >= 0.14f) actor.set(HelioBody.Act.DASH, 0.16f)
                // o corpo aponta para onde ele vai (para baixo ou para cima também) e endireita antes de pousar
                val aim = if (actor.act == HelioBody.Act.DASH && hypot(vx, vy) > 0.01f) atan2(vy, abs(vx).coerceAtLeast(0.001f)).coerceIn(-1.2f, 1.2f) * (1 - HelioBody.sst(0.8f, 1f, u)) else 0f
                actor.rot += (aim - actor.rot) * min(1f, d * 12f)
                if (d > 0f && rnd.nextFloat() < d * 90f) sparks.add(
                    x + (rnd.nextFloat() - 0.5f) * 10 * k, y - f.body * 0.45f + (rnd.nextFloat() - 0.5f) * 16 * k,
                    -vx / d * 0.12f, -vy / d * 0.12f + 14 * k, 0.45f + rnd.nextFloat() * 0.4f, (4 + rnd.nextFloat() * 5) * k, 16 * k,
                )
                if (u >= 1f) {
                    actor.face = inward()
                    actor.set(HelioBody.Act.HOP, 0.14f)
                    actor.bump(1.1f)
                    sparks.burst(x, y - f.body * 0.2f, 12, 110 * k, 7 * k)
                    secondBurst = true
                    enter(Mode.PARTY)
                }
            }
            Mode.PARTY -> {
                if (!secondBurst && actor.act == HelioBody.Act.JOY && actor.t >= 1.26f) { secondBurst = true; sparks.burst(x, y - f.body * 0.2f, 14, 130 * k, 7 * k) }
                if (trip) fly() else if (actor.t >= HelioBody.length(actor.act)) { actor.set(HelioBody.Act.GLIDE, 0.3f); enter(Mode.HOVER) }
            }
            Mode.FLY -> {
                if (actor.act == HelioBody.Act.TAKEOFF && inMode >= 0.3f) actor.set(HelioBody.Act.DASH, 0.2f)
                val dir = sign(side)
                if (dir != 0f && abs(side) > 2f) actor.face = dir
                if (actor.act == HelioBody.Act.DASH && rnd.nextFloat() < d * 70f) sparks.add(
                    x - actor.face * 110 * s + (rnd.nextFloat() - 0.5f) * 8 * k, y - actor.alt - 150 * s + (rnd.nextFloat() - 0.5f) * 16 * k,
                    -actor.face * (40 + rnd.nextFloat() * 50) * k, (8 + rnd.nextFloat() * 16) * k, 0.5f + rnd.nextFloat() * 0.4f, (4 + rnd.nextFloat() * 5) * k, 16 * k,
                )
                if (!trip && inMode >= 0.5f) { actor.face = inward(); actor.set(HelioBody.Act.GLIDE, 0.3f); enter(Mode.HOVER) }
            }
            Mode.SIT -> {
                if (trip) fly()
                else if (actor.act != HelioBody.Act.SIT && actor.alt < 0.05f * f.body) actor.set(HelioBody.Act.SIT, 0.22f)
            }
            Mode.HOVER -> {
                val p = party
                if (trip) fly()
                else if (p != null) {
                    // a festa da chegada: encosta no chão e pula
                    if (actor.alt < 0.05f * f.body) {
                        party = null
                        secondBurst = false
                        actor.set(p, 0.16f)
                        sparks.burst(x, y - f.body * 0.2f, if (p == HelioBody.Act.JOY) 18 else 12, (if (p == HelioBody.Act.JOY) 150 else 110) * k, (if (p == HelioBody.Act.JOY) 8 else 7) * k)
                        enter(Mode.PARTY)
                    }
                } else if (still >= SIT_AFTER) enter(Mode.SIT)
            }
        }

        if (mode != Mode.MOVE) {
            // fora da mudança ele fica no canto (e acompanha a área quando ela muda: teclado, Fold abrindo)
            val a = 1 - exp(-d * 10f)
            x += (hx - x) * a
            y += (hy - y) * a
            val dash = actor.act == HelioBody.Act.DASH
            actor.rot += ((if (dash) -0.08f else 0f) - actor.rot) * min(1f, d * 6f)
        }
        // altura: paira parado e na viagem; encosta no chão para sentar e comemorar; na mudança quem manda é o caminho
        val up = when (mode) {
            Mode.HOVER -> if (party != null) 0f else HOVER * f.body
            Mode.FLY -> HOVER * f.body
            else -> 0f
        }
        actor.alt += (up - actor.alt) * (1 - exp(-d * 5f))

        actor.step(d)
        sparks.step(d)
    }

    private fun fly() { actor.set(HelioBody.Act.TAKEOFF, 0.14f); enter(Mode.FLY) }

    /** Para dentro da tela: no canto da direita ele olha para a esquerda, e o contrário. */
    private fun inward() = if (corner.right) -1f else 1f

    private fun enter(m: Mode) { mode = m; inMode = 0f }

    /** Sentado e quieto, sem faísca no ar: a tela pode ser redesenhada mais devagar. */
    val calm: Boolean get() = mode == Mode.SIT && actor.act == HelioBody.Act.SIT && actor.t > 1.2f && sparks.dots.isEmpty()

    /** Volta ao começo (saiu do chat, a tela foi refeita). O canto escolhido fica. */
    fun reset() {
        actor.reset(); sparks.clear()
        mode = Mode.HOVER; last = null; side = 0f; inMode = 0f; still = 0f; placed = false
        tripFrom = null; tripFly = false; hadGoal = false; party = null; secondBurst = false
    }

    companion object {
        const val MAX_S = 1.5f
        const val SIT_AFTER = 14f
        /** Viagem a partir deste ângulo (graus) tem voo e comemoração; a partir de [TRIP_FAR], dois pulos. */
        const val TRIP_FLY = 8.0
        const val TRIP_FAR = 45.0
        /** Quanto ele paira acima do "chão" do canto, em alturas do corpo. */
        const val HOVER = 0.17f
        /** A velocidade da mudança de canto, em alturas do corpo por segundo. */
        const val SPEED = 9f
        private const val RAD = PI / 180.0

        /** Onde os pés ficam em cada canto, em px da área: dentro das bordas, abaixo do título e acima dos botões. */
        fun spot(c: Corner, f: Field): Pair<Float, Float> {
            val half = f.body * 0.46f
            val px = if (c.right) f.w - f.margin - half else f.margin + half
            // em cima cabe a altura do corpo mais o quanto ele paira; numa área baixa demais, os de baixo não sobem acima dos de cima
            val topY = f.top + f.body * (1.06f + HOVER)
            val py = if (c.top) topY else (f.h - f.bottom).coerceAtLeast(topY)
            return px to py
        }

        /** A altura do corpo para uma área de [w] x [h] px, entre [least] e [most] px. */
        fun body(w: Float, h: Float, least: Float, most: Float): Float = (min(w, h) * 0.14f).coerceIn(least, most.coerceAtLeast(least))

        /** Ângulo entre dois lugares, em graus. */
        fun angle(a: EarthLogic.Cam, b: EarthLogic.Cam): Double {
            val la = a.lat * RAD
            val lb = b.lat * RAD
            val h = sin((lb - la) / 2).pow(2) + cos(la) * cos(lb) * sin(EarthLogic.wrap(b.lon - a.lon) * RAD / 2).pow(2)
            return 2 * asin(sqrt(h.coerceIn(0.0, 1.0))) / RAD
        }
    }
}
