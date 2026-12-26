package com.coffeelabs.monitor.data

import kotlin.math.abs
import kotlin.math.sqrt

/** Um ponto brilhante pequeno na imagem (px da imagem da câmera). */
data class Glint(val x: Float, val y: Float, val area: Int, val peak: Int)

/** Um reflexo confirmado no espaço (m): visto de [views] ângulos diferentes, sempre no mesmo lugar. */
data class GlintSpot(val x: Float, val y: Float, val z: Float, val views: Int)

/**
 * Reflexo de lente (varredura de quarto). Com a lanterna ligada, a lente de uma câmera devolve a luz
 * como um pontinho muito brilhante e pequeno. Reflexo de vidro, metal ou água também faz isso, mas
 * costuma mudar de lugar quando você se move; a lente fica sempre no mesmo ponto.
 *
 * 1. [find]: acha pontinhos brilhantes e isolados na imagem (tons de cinza).
 * 2. [GlintTriangulator]: cada pontinho vira um raio saindo da câmera; raios de posições diferentes que se
 *    cruzam no mesmo lugar viram um reflexo confirmado.
 *
 * É uma PISTA para conferir de perto, não prova de câmera. Lógica pura (sem Android).
 */
object GlintLogic {
    /** Brilho mínimo (0..255) do pontinho. */
    const val BRIGHT = 235
    /** Quanto o pontinho tem de ser mais claro que a volta. */
    const val CONTRAST = 80
    /** Tamanho máximo (px na grade de busca): lâmpada e janela são grandes demais. */
    const val MAX_AREA = 9
    const val MAX_PER_FRAME = 8

    /**
     * Procura pontinhos na imagem [lum] (um byte por pixel, linha a linha com [rowStride], [pixelStride] entre pixels).
     * Anda de [step] em [step] px. Devolve no máximo [MAX_PER_FRAME], os mais fortes primeiro.
     */
    fun find(lum: ByteArray, w: Int, h: Int, rowStride: Int, pixelStride: Int = 1, step: Int = 2, ring: Int = 7): List<Glint> {
        fun at(x: Int, y: Int): Int = lum[y * rowStride + x * pixelStride].toInt() and 0xFF
        val hits = ArrayList<IntArray>()
        var y = ring
        while (y < h - ring) {
            var x = ring
            while (x < w - ring) {
                val v = at(x, y)
                if (v >= BRIGHT) {
                    // a volta (8 pontos num anel) tem de ser bem mais escura
                    val around = (at(x - ring, y) + at(x + ring, y) + at(x, y - ring) + at(x, y + ring) +
                        at(x - ring, y - ring) + at(x + ring, y - ring) + at(x - ring, y + ring) + at(x + ring, y + ring)) / 8
                    if (v - around >= CONTRAST) hits += intArrayOf(x, y, v)
                }
                x += step
            }
            y += step
        }
        if (hits.isEmpty()) return emptyList()
        // junta os vizinhos: cada grupo é um pontinho
        val used = BooleanArray(hits.size)
        val out = ArrayList<Glint>()
        val join = step * 3
        for (i in hits.indices) {
            if (used[i]) continue
            var sx = 0f; var sy = 0f; var n = 0; var peak = 0
            val stack = ArrayDeque<Int>().apply { add(i) }
            used[i] = true
            while (stack.isNotEmpty()) {
                val k = stack.removeLast()
                val p = hits[k]
                sx += p[0]; sy += p[1]; n++; peak = maxOf(peak, p[2])
                for (j in hits.indices) {
                    if (used[j]) continue
                    if (abs(hits[j][0] - p[0]) <= join && abs(hits[j][1] - p[1]) <= join) { used[j] = true; stack.add(j) }
                }
            }
            if (n <= MAX_AREA) out += Glint(sx / n, sy / n, n, peak)
        }
        return out.sortedByDescending { it.peak }.take(MAX_PER_FRAME)
    }
}

/**
 * Junta os raios dos pontinhos e confirma os que se cruzam sempre no mesmo lugar.
 * Raio = origem (posição da câmera) e direção (para onde o pontinho estava), no espaço do ARCore (m).
 */
class GlintTriangulator(
    /** Quão perto (m) um raio novo tem de passar do ponto para contar como o mesmo reflexo. */
    private val near: Float = 0.05f,
    /** Distância mínima (m) entre as posições da câmera para valer como outro ângulo. */
    private val baseline: Float = 0.06f,
    private val confirmViews: Int = 4,
    private val maxCandidates: Int = 80,
) {
    private class Ray(val o: FloatArray, val d: FloatArray)
    private class Cand(val rays: MutableList<Ray>, var p: FloatArray?)
    private val cands = ArrayList<Cand>()

    @Synchronized
    fun clear() = cands.clear()

    /** Anota um raio (direção já normalizada ou não; a conta normaliza). */
    @Synchronized
    fun add(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float) {
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-6f) return
        val ray = Ray(floatArrayOf(ox, oy, oz), floatArrayOf(dx / len, dy / len, dz / len))
        // 1) já tem ponto: o raio passa perto dele?
        for (c in cands) {
            val p = c.p ?: continue
            if (distToRay(p, ray) <= near && ahead(p, ray) && farFromAll(ray, c.rays, baseline / 3f)) {
                c.rays += ray
                if (c.rays.size > 16) c.rays.removeAt(0)
                c.p = solve(c.rays) ?: p
                return
            }
        }
        // 2) só um raio até agora: os dois se cruzam perto e de ângulos diferentes?
        for (c in cands) {
            if (c.p != null) continue
            val first = c.rays.first()
            if (dist(first.o, ray.o) < baseline) continue
            val (pt, gap) = closest(first, ray) ?: continue
            if (gap <= near && ahead(pt, first) && ahead(pt, ray)) {
                c.rays += ray
                c.p = pt
                return
            }
        }
        // 3) raio novo
        if (cands.size >= maxCandidates) {
            val drop = cands.indexOfFirst { it.p == null }.takeIf { it >= 0 } ?: 0
            cands.removeAt(drop)
        }
        cands += Cand(mutableListOf(ray), null)
    }

    /** Os reflexos confirmados (vistos de [confirmViews] ângulos, com a câmera andando pelo menos [baseline]). */
    @Synchronized
    fun spots(): List<GlintSpot> = cands.mapNotNull { c ->
        val p = c.p ?: return@mapNotNull null
        if (c.rays.size < confirmViews) return@mapNotNull null
        val spread = c.rays.maxOf { a -> c.rays.maxOf { b -> dist(a.o, b.o) } }
        if (spread < baseline) null else GlintSpot(p[0], p[1], p[2], c.rays.size)
    }

    private fun farFromAll(r: Ray, rays: List<Ray>, min: Float) = rays.none { dist(it.o, r.o) < min }

    companion object {
        private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        private fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
        private fun dist(a: FloatArray, b: FloatArray): Float { val s = sub(a, b); return sqrt(dot(s, s)) }

        /** O ponto está na frente da câmera (não atrás)? */
        private fun ahead(p: FloatArray, r: Ray) = dot(sub(p, r.o), r.d) > 0.05f

        private fun distToRay(p: FloatArray, r: Ray): Float {
            val v = sub(p, r.o)
            val t = dot(v, r.d)
            val q = floatArrayOf(r.o[0] + r.d[0] * t, r.o[1] + r.d[1] * t, r.o[2] + r.d[2] * t)
            return dist(p, q)
        }

        /** Ponto do meio entre os pontos mais próximos de dois raios e a distância entre eles. null = raios quase paralelos. */
        private fun closest(a: Ray, b: Ray): Pair<FloatArray, Float>? {
            val w0 = sub(a.o, b.o)
            val bb = dot(a.d, b.d)
            val den = 1f - bb * bb
            if (den < 1e-4f) return null
            val d = dot(a.d, w0)
            val e = dot(b.d, w0)
            val s = (bb * e - d) / den
            val t = (e - bb * d) / den
            val pa = floatArrayOf(a.o[0] + a.d[0] * s, a.o[1] + a.d[1] * s, a.o[2] + a.d[2] * s)
            val pb = floatArrayOf(b.o[0] + b.d[0] * t, b.o[1] + b.d[1] * t, b.o[2] + b.d[2] * t)
            return floatArrayOf((pa[0] + pb[0]) / 2f, (pa[1] + pb[1]) / 2f, (pa[2] + pb[2]) / 2f) to dist(pa, pb)
        }

        /** Ponto mais perto de todos os raios (mínimos quadrados): soma (I − d dᵀ) p = soma (I − d dᵀ) o. */
        private fun solve(rays: List<Ray>): FloatArray? {
            val m = DoubleArray(9)
            val v = DoubleArray(3)
            for (r in rays) {
                val d = r.d
                for (i in 0..2) for (j in 0..2) {
                    val k = (if (i == j) 1.0 else 0.0) - d[i] * d[j]
                    m[i * 3 + j] += k
                    v[i] += k * r.o[j]
                }
            }
            val det = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
            if (abs(det) < 1e-9) return null
            fun col(c: Int): Double {
                val a = m.copyOf()
                for (i in 0..2) a[i * 3 + c] = v[i]
                return a[0] * (a[4] * a[8] - a[5] * a[7]) - a[1] * (a[3] * a[8] - a[5] * a[6]) + a[2] * (a[3] * a[7] - a[4] * a[6])
            }
            return floatArrayOf((col(0) / det).toFloat(), (col(1) / det).toFloat(), (col(2) / det).toFloat())
        }
    }
}
