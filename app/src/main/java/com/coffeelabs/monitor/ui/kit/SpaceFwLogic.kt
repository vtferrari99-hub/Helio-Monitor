package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fundo do chat Firewall (2.3.0), sem Android, para dar para testar: a Terra vista do espaço.
 * - Tela estreita (celular comum, Fold fechado): a imagem pronta, com a borda do planeta e o sol nascendo nela.
 * - Tela larga (Fold aberto): a Terra inteira, vista de um satélite parado sobre o Atlântico, com o dia e a noite na
 *   hora de agora (o ponto onde o sol está a pino sai do relógio do celular, sem internet).
 * - Ao abrir o Fold, a tela fechada cresce de onde estava e a câmera se afasta até aparecer a Terra inteira.
 * Mapa da Terra: NASA Blue Marble (domínio público). As nuvens são desenhadas (não são as de hoje).
 */
object SpaceFwLogic {

    /** Acima desta proporção (largura / altura) a tela é "larga": o Fold aberto. */
    const val WIDE = 0.65f

    fun wide(wDp: Float, hDp: Float): Boolean = hDp > 0f && wDp / hDp > WIDE

    /** Onde o satélite está parado: sobre o Atlântico, vendo o Brasil e a África. Distância em raios da Terra. */
    const val CAM_LON = -25.0
    const val CAM_LAT = -8.0
    const val DIST = 6.6

    /** A Terra na tela larga: centro (fração da largura e da altura) e raio (fração da altura). */
    const val GLOBE_X = 0.5f
    const val GLOBE_Y = 0.57f
    const val GLOBE_R = 0.37f

    /** O sol na imagem da tela estreita (fração da imagem): o brilho que respira fica em cima dele. */
    const val SUN_X = 0.806f
    const val SUN_Y = 0.709f

    /** Quanto dura a abertura do Fold. */
    const val UNFOLD_MS = 1800

    private const val J2000_MS = 946_728_000_000L

    /**
     * O ponto da Terra onde o sol está a pino agora: latitude e longitude em graus (oeste negativo).
     * Fórmula curta do almanaque (erro bem abaixo de 1°, de sobra para desenhar o dia e a noite).
     */
    fun subsolar(epochMs: Long): Pair<Double, Double> {
        val n = (epochMs - J2000_MS) / 86_400_000.0
        val l = Math.toRadians(norm360(280.46 + 0.9856474 * n))
        val g = Math.toRadians(norm360(357.528 + 0.9856003 * n))
        val lam = l + Math.toRadians(1.915 * sin(g) + 0.020 * sin(2 * g))
        val eps = Math.toRadians(23.439 - 0.0000004 * n)
        val dec = asin(sin(eps) * sin(lam))
        val ra = Math.toDegrees(atan2(cos(eps) * sin(lam), cos(lam)))
        val gmst = norm360(280.46061837 + 360.98564736629 * n)
        val lon = norm360(ra - gmst + 180.0) - 180.0
        return Math.toDegrees(dec) to lon
    }

    private fun norm360(v: Double): Double = ((v % 360.0) + 360.0) % 360.0

    /** Um ponto da Terra (lat, lon em graus) como vetor: x = meridiano 0, y = 90° leste, z = norte. */
    fun vec(latDeg: Double, lonDeg: Double): FloatArray {
        val la = Math.toRadians(latDeg)
        val lo = Math.toRadians(lonDeg)
        return floatArrayOf((cos(la) * cos(lo)).toFloat(), (cos(la) * sin(lo)).toFloat(), sin(la).toFloat())
    }

    /** A câmera do satélite: para onde olha (frente), direita e cima, todos com tamanho 1. */
    fun basis(lonDeg: Double = CAM_LON, latDeg: Double = CAM_LAT): Array<FloatArray> {
        val p = vec(latDeg, lonDeg)
        val fwd = floatArrayOf(-p[0], -p[1], -p[2])
        val right = norm(cross(fwd, floatArrayOf(0f, 0f, 1f)))
        val up = cross(right, fwd)
        return arrayOf(fwd, right, up)
    }

    private fun cross(a: FloatArray, b: FloatArray) =
        floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    private fun norm(a: FloatArray): FloatArray {
        val l = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).coerceAtLeast(1e-6f)
        return floatArrayOf(a[0] / l, a[1] / l, a[2] / l)
    }

    /** As nuvens andam devagar sobre o mapa: uma volta inteira a cada 48 h (0..1). */
    fun cloudDrift(epochMs: Long): Float = ((epochMs / 3_600_000.0 / 48.0) % 1.0).toFloat()

    /** Um quadro da abertura do Fold. Escalas em vezes; deslocamento em fração da largura e da altura. */
    data class Unfold(val globeScale: Float, val globeAlpha: Float, val closedScale: Float, val closedAlpha: Float, val closedDx: Float, val closedDy: Float)

    /**
     * A abertura do Fold no ponto [p] (0..1): a tela fechada (que estava na metade da direita) cresce e some, enquanto
     * a câmera se afasta da borda da Terra (o globo começa 3,2 vezes maior, perto do limbo) até ela aparecer inteira.
     */
    fun unfold(p: Float): Unfold {
        val q = p.coerceIn(0f, 1f)
        val out = 1f - (1f - q) * (1f - q) * (1f - q)
        val go = ((q - 0.05f) / 0.5f).coerceIn(0f, 1f)
        val goIn = go * go
        return Unfold(
            globeScale = 3.2f - 2.2f * out,
            globeAlpha = (q / 0.3f).coerceIn(0f, 1f),
            closedScale = 1f + 1.2f * goIn,
            closedAlpha = 1f - go,
            closedDx = -0.26f * goIn,
            closedDy = -0.13f * goIn,
        )
    }

    /** O sol respira devagar (0,55..0,9) no tempo [t] (0..1). */
    fun sunBreath(t: Float): Float = 0.725f + 0.175f * sin(2f * PI.toFloat() * t)
}
