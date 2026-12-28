package com.coffeelabs.monitor.ui.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** As duas folhas de desenhos do corpo do Hélio, já abertas: a do chão (andar, correr) e a do ar (voar, sentar, comemorar). */
internal class HelioSheets(private val ground: Bitmap, private val air: Bitmap) {
    fun of(sheet: Int): Bitmap = if (sheet == 0) ground else air
}

/**
 * O desenho do corpo do Hélio (1.2.0). A lógica (qual quadro, com que peso) é do [HelioBody]; aqui ela vira tela:
 * os quadros vizinhos somados com os pesos (a mistura exata entre dois desenhos), a coroa com os dois elétrons
 * (metade atrás da cabeça, metade na frente), a sombra no chão, o brilho e as faíscas.
 *
 * Só é chamado na linha de desenho da tela: os pincéis e retângulos são reaproveitados para não criar lixo a 120 Hz.
 */
internal object HelioBodyArt {
    const val GROUND = "helio/corpo-chao.webp"
    const val AIR = "helio/corpo-ar.webp"

    /** Abre as duas folhas (fora da linha da tela). Null se não der (arquivo faltando, memória). */
    fun load(ctx: Context): HelioSheets? = runCatching {
        // imagem que mora na placa de vídeo: não pesa na memória do app e desenha mais rápido
        val opt = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }
        fun open(name: String): Bitmap = ctx.assets.open(name).use { BitmapFactory.decodeStream(it, null, opt) } ?: error(name)
        val a = open(GROUND)
        val b = open(AIR)
        val w = HelioBody.CELL_W * HelioBody.COLS
        check(a.width == w && b.width == w && a.height >= HelioBody.CELL_H * 6 && b.height >= HelioBody.CELL_H * 6) { "folha com outro tamanho" }
        HelioSheets(a, b)
    }.onFailure { android.util.Log.w("HelioCorpo", "sem os desenhos: ${it.message}") }.getOrNull()

    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val src = Rect()
    private val dst = RectF()
    private val oval = RectF()
    private val cell = RectF(-HelioBody.AX, -HelioBody.GY, -HelioBody.AX + HelioBody.CELL_W, -HelioBody.GY + HelioBody.CELL_H)

    private fun deg(rad: Float) = rad * 180f / PI.toFloat()
    private fun a255(a: Float) = (a.coerceIn(0f, 1f) * 255f).roundToInt()

    /** Um disco com degradê do centro para a borda, feito uma vez. */
    private fun disc(size: Int, colors: IntArray, stops: FloatArray, cx: Float = 0.5f, cy: Float = 0.5f): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(size * cx, size * cy, size / 2f, colors, stops, Shader.TileMode.CLAMP)
        Canvas(b).drawCircle(size / 2f, size / 2f, size / 2f, p)
        return b
    }

    private val ball by lazy {
        disc(96, intArrayOf(Color.WHITE, 0xFFFFF6CF.toInt(), 0xFFFFE27A.toInt(), 0xFFFFC83A.toInt(), 0x00FFBE2E), floatArrayOf(0f, 0.28f, 0.62f, 0.9f, 1f), 0.44f, 0.42f)
    }
    private val halo by lazy { disc(128, intArrayOf(0xBFFFE27A.toInt(), 0x57FFC83C, 0x00FFBE2E), floatArrayOf(0f, 0.35f, 1f)) }
    private val spark by lazy { disc(64, intArrayOf(0xFFFFFAE1.toInt(), 0xE6FFE27A.toInt(), 0x47FFBE2E, 0x00FFBE2E), floatArrayOf(0f, 0.18f, 0.5f, 1f)) }
    private val glow by lazy { disc(128, intArrayOf(0xFFFFD050.toInt(), 0x6BFFBE2E, 0x00FFBE2E), floatArrayOf(0f, 0.45f, 1f)) }
    private val dark by lazy { disc(128, intArrayOf(0xFF000000.toInt(), 0x80000000.toInt(), 0x00000000), floatArrayOf(0f, 0.6f, 1f)) }

    private fun stamp(c: Canvas, b: Bitmap, x: Float, y: Float, rx: Float, ry: Float, alpha: Float, glowing: Boolean) {
        if (alpha <= 0.003f || rx <= 0f) return
        bmp.alpha = a255(alpha)
        bmp.xfermode = if (glowing) add else null
        dst.set(x - rx, y - ry, x + rx, y + ry)
        c.drawBitmap(b, null, dst, bmp)
        bmp.xfermode = null
        bmp.alpha = 255
    }

    /** A cena inteira do chat Earth: sombra, brilho, corpo e faíscas. ([cx], [cy]) = o centro da Terra na tela. */
    fun scene(c: Canvas, sheets: HelioSheets, h: EarthHelio, cx: Float, cy: Float) {
        // as folhas moram na placa de vídeo: numa tela desenhada só pelo processador (captura de tela antiga) ele fica de fora
        if (!c.isHardwareAccelerated) return
        val s = h.s
        val px = cx + h.x
        val py = cy + h.y
        val up = h.actor.height(s)
        val fl = h.lift
        shadow(c, px + 20 * s * fl, py + 1 + 33 * s * fl, s, up * (1 + fl), 0.5f - 0.2f * fl)
        stamp(c, glow, px, py - up - 150 * s, (320 + 133 * fl) * s, (320 + 133 * fl) * s, 0.16f, glowing = true)
        body(c, sheets, h.actor, px, py, s)
        sparks(c, h.sparks, cx, cy)
    }

    /** A sombra no chão: fica menor e mais fraca quanto mais alto ele está. */
    fun shadow(c: Canvas, x: Float, ground: Float, s: Float, height: Float, strength: Float = 0.42f) {
        val q = HelioBody.c01(height / (300 * s))
        val rx = 320 * s * (1 - 0.45f * q)
        stamp(c, dark, x, ground, rx, rx * 0.24f, strength * (1 - 0.75f * q), glowing = false)
    }

    /** O corpo, com os pés em ([x], [ground]) e o desenho na escala [s]. */
    fun body(c: Canvas, sheets: HelioSheets, actor: HelioActor, x: Float, ground: Float, s: Float) {
        val p = actor.pose()
        val crown = HelioBody.crown(p.parts) ?: return
        c.save()
        c.translate(x, ground - actor.alt - p.alt * s)
        c.scale(s * actor.flip() * (1 - actor.squash * 0.6f), s * p.sy * (1 + actor.squash))
        c.translate(0f, p.dy)
        val r = p.rot + actor.rot
        if (r != 0f) { c.translate(0f, -p.piv); c.rotate(deg(r)); c.translate(0f, p.piv) }
        crown(c, crown, actor, front = false)
        frames(c, sheets, p.parts)
        crown(c, crown, actor, front = true)
        c.restore()
    }

    /** Os quadros da pose somados com os pesos: um só vai direto; dois ou mais passam por uma folha à parte. */
    private fun frames(c: Canvas, sheets: HelioSheets, parts: List<HelioBody.Part>) {
        var tot = 0f
        var n = 0
        for (p in parts) if (p.w > HelioBody.MIN_W) { tot += p.w; n++ }
        if (n == 0) return
        if (n > 1) c.saveLayer(cell, null)
        for (p in parts) {
            if (p.w <= HelioBody.MIN_W) continue
            val (sheet, col, row) = HelioBody.cell(p.frame)
            src.set(col * HelioBody.CELL_W, row * HelioBody.CELL_H, (col + 1) * HelioBody.CELL_W, (row + 1) * HelioBody.CELL_H)
            bmp.alpha = if (n > 1) a255(p.w / tot) else 255
            bmp.xfermode = if (n > 1) add else null
            c.drawBitmap(sheets.of(sheet), src, cell, bmp)
        }
        bmp.xfermode = null
        bmp.alpha = 255
        if (n > 1) c.restore()
    }

    /**
     * A coroa: o anel fino na altura da testa, os dois elétrons girando e o rastro de cada um (mais comprido quanto
     * mais rápido). [front] escolhe a metade: a de trás é desenhada antes do corpo, a da frente depois.
     */
    private fun crown(c: Canvas, e: HelioBody.Crown, actor: HelioActor, front: Boolean) {
        c.save()
        c.translate(e.x, e.y)
        c.rotate(deg(e.rot))
        oval.set(-e.rx, -e.ry, e.rx, e.ry)
        val from = if (front) -90f else 90f
        line.xfermode = add
        line.color = Color.argb(a255(if (front) 0.20f else 0.12f), 255, 196, 60); line.strokeWidth = 6f
        c.drawArc(oval, from, 180f, false, line)
        line.color = Color.argb(a255(if (front) 0.8f else 0.45f), 255, 236, 160); line.strokeWidth = 1.5f
        c.drawArc(oval, from, 180f, false, line)
        val step = 0.085f
        val n = 12 + (actor.orbSpeed * 1.6f).roundToInt()
        for (k in 0..1) {
            val th = actor.orb + k * PI.toFloat()
            for (j in n downTo 1) {
                val t1 = th - j * step
                if ((cos(t1 + step / 2) > 0f) != front) continue
                val u = 1 - j / (n + 1f)
                line.color = Color.argb(a255(0.55f * u * u), 255, 214, 110); line.strokeWidth = 2 + 6 * u
                c.drawArc(oval, deg(t1), deg(step * 1.15f), false, line)
            }
        }
        line.xfermode = null
        for (k in 0..1) {
            val th = actor.orb + k * PI.toFloat()
            val z = cos(th)
            if ((z > 0f) != front) continue
            val x = e.rx * z
            val y = e.ry * sin(th)
            val r = 12.5f * (1 + 0.18f * z)
            stamp(c, halo, x, y, r * 2.6f, r * 2.6f, 0.85f, glowing = true)
            stamp(c, ball, x, y, r, r, if (front) 1f else 0.92f, glowing = false)
        }
        c.restore()
    }

    /** As faíscas, a partir do centro da Terra: acendem rápido e apagam devagar. */
    fun sparks(c: Canvas, sparks: HelioSparks, cx: Float, cy: Float) {
        for (q in sparks.dots) {
            val u = q.t / q.life
            val r = q.size * (0.6f + 0.6f * (1 - u))
            stamp(c, spark, cx + q.x, cy + q.y, r, r, (1 - u) * min(1f, u * 8), glowing = true)
        }
    }
}
