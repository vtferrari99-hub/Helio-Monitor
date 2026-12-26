package com.coffeelabs.monitor.ui.kit

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A "fotografia" do fundo Espaço (1.41.0), calculada ponto por ponto: céu preto com a faixa da galáxia e suas
 * faixas de poeira, as estrelas (muitas fracas, poucas fortes, sem raios), uma lua pequena em fase fina e a borda
 * de um planeta gigante com o sol nascendo atrás dele.
 *
 * Aqui não tem tela nem Android: só contas, para poder ser testado e para o desenho sair igual em qualquer aparelho.
 * Nada vem de fora (nenhuma foto, nenhum arquivo): o Hélio calcula tudo no próprio celular.
 *
 * Medidas: tudo em "alturas de tela" (1.0 = a altura da camada), com o x contado a partir do meio.
 */
internal object SpaceRender {
    /** Onde começa a tira do planeta (fração da altura): dali para cima a camada dele é toda transparente. */
    const val PLANET_TOP = 0.60f
    /** Ponto mais alto da borda do planeta (fração da altura). */
    const val LIMB_Y = 0.742f
    /** Raio do planeta: maior que a tela, para a borda parecer um horizonte que mal faz curva. */
    const val PLANET_R = 1.30f
    /** Centro do planeta em relação ao meio da tela (um pouco à esquerda: o horizonte desce para a direita). */
    const val PLANET_CX = -0.10f
    /** Onde o sol aparece na borda, em relação ao meio da tela. */
    const val SUN_X = 0.128f
    /** Uma altura de tela, em dp de um celular comum: as espessuras da atmosfera são pensadas nesses dp. */
    private const val UNIT = 844f

    private val planetCy get() = LIMB_Y + PLANET_R

    /** Altura do sol (fração da altura da camada), em cima da borda do planeta. */
    val sunY: Float get() = planetCy - sqrt(PLANET_R * PLANET_R - (SUN_X - PLANET_CX) * (SUN_X - PLANET_CX))

    /** Lua: centro (x a partir do meio, y em fração da altura) e raio em dp. */
    const val MOON_X = -0.118f
    const val MOON_Y = 0.335f
    const val MOON_R_DP = 12f

    // ---------- ruído ----------

    private fun hash(ix: Int, iy: Int, seed: Int): Float {
        var n = ix * 374761393 + iy * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0xFFFFFF) / 16777215f
    }

    /** Ruído macio (0..1): valores sorteados numa grade e ligados com suavidade. */
    fun noise(x: Float, y: Float, seed: Int): Float {
        val x0 = floor(x)
        val y0 = floor(y)
        val ix = x0.toInt()
        val iy = y0.toInt()
        val fx = x - x0
        val fy = y - y0
        val ux = fx * fx * fx * (fx * (fx * 6f - 15f) + 10f)
        val uy = fy * fy * fy * (fy * (fy * 6f - 15f) + 10f)
        val a = hash(ix, iy, seed)
        val b = hash(ix + 1, iy, seed)
        val c = hash(ix, iy + 1, seed)
        val d = hash(ix + 1, iy + 1, seed)
        val top = a + (b - a) * ux
        val low = c + (d - c) * ux
        return top + (low - top) * uy
    }

    /** Várias oitavas do ruído somadas (0..1), cada uma girada para a grade não aparecer: dá a textura de nuvem. */
    fun fbm(x: Float, y: Float, seed: Int, octaves: Int = 5): Float {
        var sum = 0f
        var amp = 0.5f
        var px = x
        var py = y
        var total = 0f
        for (i in 0 until octaves) {
            sum += amp * noise(px, py, seed + i * 31)
            total += amp
            val nx = px * 1.6f - py * 1.2f + 11.7f
            val ny = px * 1.2f + py * 1.6f - 5.3f
            px = nx
            py = ny
            amp *= 0.5f
        }
        return sum / total
    }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // ---------- galáxia ----------

    // A faixa sobe da esquerda (perto do horizonte) para a direita (alto da tela).
    private const val BAND_X = -0.03f
    private const val BAND_Y = -0.10f
    private const val DIR_X = 0.515f
    private const val DIR_Y = -0.857f
    /** Onde fica o miolo da galáxia ao longo da faixa (abaixo do meio, longe do título no alto). */
    private const val BULGE = -0.13f

    /**
     * A galáxia num ponto ([x] a partir do meio, [y] a partir do meio, em alturas de tela).
     * Devolve o brilho (0..~1) e, em [out], o quanto é miolo (0..1) e o quanto é faixa de poeira (0..1).
     */
    fun galaxy(x: Float, y: Float, out: FloatArray? = null): Float {
        val rx = x - BAND_X
        val ry = y - BAND_Y
        val s = rx * DIR_X + ry * DIR_Y
        val d = -rx * DIR_Y + ry * DIR_X
        // a faixa não é reta: ondula de leve
        val bend = 0.030f * (fbm(s * 2.2f + 3.1f, 0.5f, 91, 3) - 0.5f)
        val dd = d - bend
        val bulge = exp(-((s - BULGE) / 0.20f).pow(2))
        val sigma = 0.040f + 0.052f * bulge
        val core = exp(-(dd / sigma).pow(2))
        val halo = exp(-(dd / (sigma * 2.7f)).pow(2))
        if (halo < 0.004f) {
            out?.let { it[0] = 0f; it[1] = 0f }
            return 0f
        }
        // nuvens de estrelas: o ruído é entortado por outro ruído, para dar fiapos em vez de bolhas
        val wx = fbm(x * 5.0f + 1.7f, y * 5.0f - 4.2f, 13, 3) - 0.5f
        val wy = fbm(x * 5.0f - 7.9f, y * 5.0f + 2.6f, 29, 3) - 0.5f
        val cloud = fbm(x * 7.5f + wx * 2.6f, y * 7.5f + wy * 2.6f, 47, 5)
        // faixas escuras de poeira: correm ao longo do miolo, um pouco fora do centro
        val lanes = fbm(s * 9.0f + wx * 3.2f, dd * 34f + wy * 3.2f, 71, 5)
        val fine = fbm(s * 26f + wx * 5f, dd * 70f + wy * 5f, 83, 4)
        val laneBand = exp(-((dd + 0.005f) / (sigma * 0.50f)).pow(2))
        val lane = (smooth(0.50f, 0.70f, lanes * 0.66f + fine * 0.34f) * laneBand).coerceIn(0f, 1f)
        val along = 0.42f + 0.78f * exp(-((s - BULGE) / 0.30f).pow(2))
        var b = (0.15f * halo + 0.85f * core * (0.30f + 2.3f * cloud * cloud)) * along
        b *= 1f - 0.68f * lane
        out?.let { it[0] = core * bulge.coerceAtLeast(0.25f); it[1] = lane }
        return b.coerceIn(0f, 1.4f)
    }

    /**
     * O céu ([w] x [h] pontos, cores cheias ARGB): preto quase puro, com a galáxia. Pode ser pequeno: é tudo macio
     * e quem desenha estica.
     */
    fun sky(w: Int, h: Int): IntArray {
        val px = IntArray(w * h)
        val out = FloatArray(2)
        val half = 0.5f * w / h
        for (j in 0 until h) {
            val y = (j + 0.5f) / h - 0.5f
            for (i in 0 until w) {
                val x = (i + 0.5f) / h - half
                val b = galaxy(x, y, out)
                val warm = out[0]
                val lane = out[1]
                // céu de fundo: preto, com um azul que quase não se vê
                val tone = fbm(x * 2.3f + 9f, y * 2.3f - 3f, 5, 3)
                var r = 0.008f + 0.006f * tone
                var g = 0.011f + 0.008f * tone
                var bl = 0.020f + 0.016f * tone
                if (b > 0f) {
                    // miolo amarelado, bordas azuladas, poeira puxando para o marrom
                    var cr = 0.66f + 0.34f * warm
                    var cg = 0.74f + 0.17f * warm
                    var cb = 0.92f - 0.14f * warm
                    val dust = (lane * 0.8f).coerceIn(0f, 1f)
                    cr += (0.86f - cr) * dust
                    cg += (0.60f - cg) * dust
                    cb += (0.44f - cb) * dust
                    val gain = b * 0.50f
                    r += cr * gain
                    g += cg * gain
                    bl += cb * gain
                }
                px[j * w + i] = argb(1f, r, g, bl)
            }
        }
        return px
    }

    // ---------- estrelas ----------

    /** Uma estrela: posição em frações da camada, nível de brilho (0 = fraquinha .. [LEVELS]-1 = forte) e cor. */
    class Star(val fx: Float, val fy: Float, val level: Int, val tint: Int)

    const val LEVELS = 8
    /** De cada 1000 estrelas, 640 são do nível mais fraco e só 4 do mais forte: é assim num céu de verdade. */
    private val starLevels = floatArrayOf(0.64f, 0.82f, 0.91f, 0.955f, 0.978f, 0.990f, 0.996f)
    /** Cores das estrelas: do azulado ao alaranjado, como elas são; a maioria é quase branca. */
    val starTints = intArrayOf(0xFFCFDFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFF1DC.toInt(), 0xFFFFD2A6.toInt(), 0xFFAEC6FF.toInt())

    /** Quanto cada nível brilha (0..1). */
    fun starAlpha(level: Int): Float = 0.22f + 0.78f * (level / (LEVELS - 1f)).pow(1.4f)
    /** Tamanho (raio em dp) de cada nível: as fracas são pontos; as fortes, pouco maiores. */
    fun starRadius(level: Int): Float = 0.40f + 0.72f * (level / (LEVELS - 1f)).pow(2f)

    /**
     * As estrelas, sempre as mesmas (semente fixa). [aspect] = largura/altura da camada. Quase metade delas fica
     * dentro da galáxia (onde ela brilha mais, tem mais estrela; nas faixas de poeira, quase nenhuma).
     */
    fun stars(aspect: Float, count: Int = 2100, seed: Int = 7): List<Star> {
        val rnd = Random(seed)
        val list = ArrayList<Star>(count)
        repeat(count) {
            var fx = rnd.nextFloat()
            var fy = rnd.nextFloat()
            if (rnd.nextFloat() < 0.52f) {
                var tries = 0
                while (tries < 24) {
                    val b = galaxy((fx - 0.5f) * aspect, fy - 0.5f)
                    if (rnd.nextFloat() < b * 1.6f) break
                    fx = rnd.nextFloat(); fy = rnd.nextFloat(); tries++
                }
            }
            val u = rnd.nextFloat()
            val level = starLevels.indexOfFirst { u < it }.let { if (it < 0) LEVELS - 1 else it }
            val pick = rnd.nextFloat()
            val tint = when {
                pick < 0.30f -> 0
                pick < 0.65f -> 1
                pick < 0.87f -> 2
                pick < 0.97f -> 3
                else -> 4
            }
            list += Star(fx, fy, level, tint)
        }
        return list
    }

    // ---------- planeta ----------

    /**
     * A tira do planeta ([w] x [h] pontos, ARGB com transparência): começa em [PLANET_TOP] e vai até o pé da tela.
     * Por dentro da borda, o lado da noite (quase preto) com a primeira luz batendo nas nuvens; por fora, a
     * atmosfera acesa pelo sol que está nascendo: alaranjada rente ao chão, branca, e azul por cima até sumir.
     */
    fun planet(w: Int, h: Int): IntArray {
        val px = IntArray(w * h)
        val full = h / (1f - PLANET_TOP)
        val half = 0.5f * w / full
        val cy = planetCy
        val angSun = asin((SUN_X - PLANET_CX) / PLANET_R)
        for (j in 0 until h) {
            val y = PLANET_TOP + (j + 0.5f) / full
            for (i in 0 until w) {
                val dx = (i + 0.5f) / full - half - PLANET_CX
                val dy = y - cy
                val r = sqrt(dx * dx + dy * dy)
                val edge = (r - PLANET_R) * full
                val dd = (r - PLANET_R) * UNIT
                if (dd > 70f) continue
                val s = (atan2(dx, -dy) - angSun) * PLANET_R * UNIT
                // quanto do sol chega neste ponto da borda: forte perto dele, sumindo para os lados
                val f = exp(-abs(s) / (if (s < 0f) 135f else 165f)) * 0.94f + 0.045f
                var oa = 0f; var or = 0f; var og = 0f; var ob = 0f
                if (edge > -0.5f) {
                    val e = dd.coerceAtLeast(0f)
                    val thick = 3.2f + 10.5f * f
                    val t = e / thick
                    val i0 = (f * 1.25f).coerceAtMost(1.1f) * exp(-t)
                    // do chão para cima: laranja, branco quente, azul claro, azul fundo
                    when {
                        t < 0.30f -> { val k = t / 0.30f; or = 1f; og = 0.62f + 0.32f * k; ob = 0.34f + 0.50f * k }
                        t < 0.85f -> { val k = (t - 0.30f) / 0.55f; or = 1f - 0.46f * k; og = 0.94f - 0.17f * k; ob = 0.84f + 0.16f * k }
                        else -> { val k = ((t - 0.85f) / 1.6f).coerceAtMost(1f); or = 0.54f - 0.34f * k; og = 0.77f - 0.36f * k; ob = 1f - 0.06f * k }
                    }
                    // bem perto do sol tudo estoura para o branco
                    val white = (f * f * 0.85f) * exp(-t * 0.8f)
                    or += (1f - or) * white; og += (1f - og) * white; ob += (1f - ob) * white
                    oa = i0.coerceIn(0f, 1f)
                }
                var ia = 0f; var ir = 0f; var ig = 0f; var ib = 0f
                if (edge < 0.5f) {
                    val e = (-dd).coerceAtLeast(0f)
                    ia = 1f
                    // lado da noite
                    val night = fbm(s / 120f + 40f, e / 46f, 17, 4)
                    ir = 0.005f + 0.005f * night; ig = 0.008f + 0.008f * night; ib = 0.016f + 0.015f * night
                    // fio de luz logo abaixo da borda (a atmosfera vista de lado)
                    val rim = f * exp(-e / (1.6f + 4.2f * f))
                    ir += 1.00f * rim; ig += 0.66f * rim; ib += 0.42f * rim
                    // azul espalhado, mais para dentro
                    val scatter = (0.36f * f) * exp(-e / 38f) + 0.05f * f * exp(-e / 140f)
                    ir += 0.16f * scatter; ig += 0.38f * scatter; ib += 0.86f * scatter
                    // nuvens pegando a primeira luz: riscos compridos acompanhando a borda (vistas de raspão)
                    val reach = f * exp(-e / 54f) * (1f - exp(-e / 5f)) * 0.52f
                    if (reach > 0.004f) {
                        val c1 = fbm(s / 48f + 3f, e / 5.5f + 1f, 23, 5)
                        val c2 = fbm(s / 15f - 8f, e / 2.4f + 6f, 37, 4)
                        val lit = smooth(0.44f, 0.72f, c1 * 0.68f + c2 * 0.32f) * reach
                        val warm = exp(-abs(s) / 110f)
                        ir += (0.62f + 0.38f * warm) * lit; ig += (0.72f + 0.10f * warm) * lit; ib += (0.92f - 0.30f * warm) * lit
                    }
                }
                val cov = (0.5f - edge).coerceIn(0f, 1f)
                val a = cov * ia + (1f - cov) * oa
                if (a <= 0.003f) continue
                val wi = cov * ia
                val wo = (1f - cov) * oa
                px[j * w + i] = argb(a, (ir * wi + or * wo) / a, (ig * wi + og * wo) / a, (ib * wi + ob * wo) / a)
            }
        }
        return px
    }

    // ---------- lua ----------

    /**
     * A lua ([size] x [size] pontos, ARGB com transparência), em fase fina: a luz vem de baixo e da direita, de
     * onde o sol está nascendo. O lado escuro tapa as estrelas e pega um resto de luz do planeta.
     */
    fun moon(size: Int): IntArray {
        val px = IntArray(size * size)
        val c = size / 2f
        val rad = size / 2f - 1.5f
        // direção da luz: de baixo, da direita e de trás (por isso só um fio fica aceso)
        val lx = 0.50f; val ly = 0.58f; val lz = -0.643f
        for (j in 0 until size) for (i in 0 until size) {
            val nx = (i + 0.5f - c) / rad
            val ny = (j + 0.5f - c) / rad
            val rr = nx * nx + ny * ny
            val edge = (sqrt(rr) - 1f) * rad
            if (edge > 0.5f) continue
            val nz = sqrt((1f - rr).coerceAtLeast(0f))
            val lambert = (nx * lx + ny * ly + nz * lz).coerceAtLeast(0f)
            val maria = fbm(nx * 2.4f + 5f, ny * 2.4f + 2f, 3, 4)
            val crater = fbm(nx * 9f, ny * 9f, 19, 3)
            val albedo = 0.62f + 0.30f * smooth(0.35f, 0.65f, maria) + 0.12f * (crater - 0.5f)
            val light = lambert.pow(0.75f) * 1.9f
            val shine = 0.020f + 0.018f * nz
            val r = albedo * light * 0.93f + shine * 0.55f
            val g = albedo * light * 0.90f + shine * 0.72f
            val b = albedo * light * 0.84f + shine * 1.00f
            px[j * size + i] = argb((0.5f - edge).coerceIn(0f, 1f), r, g, b)
        }
        return px
    }

    private fun argb(a: Float, r: Float, g: Float, b: Float): Int {
        val ia = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val ir = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val ig = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val ib = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (ia shl 24) or (ir shl 16) or (ig shl 8) or ib
    }
}
