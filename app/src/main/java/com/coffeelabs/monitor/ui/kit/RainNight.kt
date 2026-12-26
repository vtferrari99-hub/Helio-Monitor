package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * O visual "Noite chuvosa" (1.80.0), sem Android, para dar para testar. Tudo em frações da tela, sorteado uma vez com
 * semente fixa (o céu é sempre o mesmo, só anda):
 * - céu estrelado em três profundidades (as de longe pequenas e lentas, as de perto maiores), que aparece entre as nuvens;
 * - nuvens em três camadas que andam em velocidades diferentes, com buracos por onde as estrelas aparecem;
 * - chuva em três profundidades (fina e lenta ao fundo, grossa e rápida na frente), inclinada por um vento que vai e volta;
 * - gotas batendo no chão em grade (anéis abrindo);
 * - relâmpagos de tempos em tempos, que acendem as nuvens por dentro, e o trovão chegando depois (a distância).
 */
object RainNight {

    /** Menor e maior intervalo entre dois relâmpagos: chuva calma, raios espaçados (luz piscando demais faz mal). */
    const val GAP_MIN_MS = 3_500L
    const val GAP_MAX_MS = 11_000L

    /** O trovão chega depois do clarão: perto = logo, longe = até quase 2 s. */
    const val THUNDER_MIN_MS = 350L
    const val THUNDER_MAX_MS = 1_900L

    /** Brilho máximo do clarão no céu (fica abaixo disso, para não ofuscar). */
    const val FLASH_MAX = 0.38f

    data class Star(val x: Float, val y: Float, val size: Float, val layer: Int, val phase: Float)
    data class Puff(val x: Float, val y: Float, val r: Float)
    data class Streak(val x: Float, val y: Float, val len: Float)
    data class Splash(val x: Float, val depth: Float, val phase: Float)

    /** Estrelas: [y] é a fração do céu (0 = topo, 1 = horizonte); [layer] 0 = longe, 2 = perto. */
    val stars: List<Star> = Random(2026).let { r ->
        List(150) {
            val layer = when (r.nextInt(10)) { in 0..5 -> 0; in 6..8 -> 1; else -> 2 }
            Star(r.nextFloat(), r.nextFloat() * r.nextFloat().coerceAtLeast(0.15f), 0.6f + layer * 0.55f + r.nextFloat() * 0.5f, layer, r.nextFloat())
        }
    }

    /**
     * Nuvens por camada (0 = alta e longe, 2 = baixa e perto): bolhas de raio [r] (fração da largura) em faixas,
     * com buracos de propósito (as estrelas aparecem entre elas). [x] vai de 0 a 1 e dá a volta.
     */
    val clouds: List<List<Puff>> = List(3) { layer ->
        val r = Random(400 + layer)
        val bandY = floatArrayOf(0.10f, 0.30f, 0.55f)[layer]
        val n = intArrayOf(9, 11, 12)[layer]
        List(n) { i ->
            // grupos de 3 a 4 bolhas, com vãos entre os grupos
            val group = i / 4
            val x = (group * 0.36f + (i % 4) * 0.07f + r.nextFloat() * 0.04f) % 1f
            Puff(x, bandY + (r.nextFloat() - 0.5f) * 0.12f, 0.08f + layer * 0.03f + r.nextFloat() * 0.05f)
        }
    }

    /** Quantos riscos de chuva por camada (fundo, meio, frente). */
    val streakCount = intArrayOf(90, 60, 30)

    /** Riscos de chuva por camada: [y] = onde começa no laço (0..1), [len] = multiplicador do comprimento. */
    val streaks: List<List<Streak>> = List(3) { layer ->
        val r = Random(900 + layer)
        List(streakCount[layer]) { Streak(r.nextFloat(), r.nextFloat(), 0.7f + r.nextFloat() * 0.6f) }
    }

    /** Gotas batendo no chão: [depth] 0 = no horizonte, 1 = perto de quem olha. */
    val splashes: List<Splash> = Random(77).let { r -> List(16) { Splash(r.nextFloat(), 0.15f + r.nextFloat() * 0.85f, r.nextFloat()) } }

    /** Velocidade de cada camada de chuva, em voltas inteiras por laço (assim o laço não tem emenda). */
    fun speed(layer: Int): Int = layer + 1

    /** Quanto esperar até o próximo relâmpago (sorteio "ao quadrado": pausas longas às vezes). */
    fun gapMs(rnd: Random): Long {
        val t = rnd.nextFloat().let { it * it }
        return GAP_MIN_MS + ((GAP_MAX_MS - GAP_MIN_MS) * t).toLong()
    }

    /** Quanto o trovão demora depois do clarão. */
    fun thunderMs(rnd: Random): Long = THUNDER_MIN_MS + (rnd.nextFloat() * (THUNDER_MAX_MS - THUNDER_MIN_MS)).toLong()

    /** Inclinação da chuva (quanto anda de lado por altura): o vento vai e volta devagar. [t] = 0..1 em laço. */
    fun wind(t: Float): Float = 0.16f + 0.07f * sin(2f * PI.toFloat() * t * 3f)

    /** Onde uma coisa que anda de lado aparece, dando a volta na tela (0..1). */
    fun wrap(x: Float): Float = ((x % 1f) + 1f) % 1f

    /** O tremor do trovão: forte no começo e sumindo ([t] 0..1 → deslocamento -1..1). */
    fun rumble(t: Float): Float = if (t <= 0f || t >= 1f) 0f else sin(t * 22f) * (1f - t) * (1f - t)
}
