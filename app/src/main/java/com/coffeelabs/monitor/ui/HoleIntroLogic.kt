package com.coffeelabs.monitor.ui

/**
 * A abertura do buraco negro (1.88.0), sem Android, para dar para testar: em [TOTAL_MS] o buraco nasce pequeno, ganha
 * disco, solta jatos, vira espiral, gira, encolhe num clarão e a tela do Hélio aparece. Os 16 quadros vêm dos sprites
 * (512 × 512, fundo transparente) e cada um entra por cima do anterior.
 */
object HoleIntroLogic {
    /** Tempo do desenho (as contas abaixo são feitas nele). */
    const val TOTAL_MS = 3000
    /** 1.91.0: quanto a abertura dura de verdade na tela; o desenho de [TOTAL_MS] é tocado mais devagar. */
    const val PLAY_MS = 4500
    const val FRAMES = 16
    /** Os quadros passam até aqui; depois o último gira e encolhe. */
    const val SEQ_MS = 2200
    private const val STEP = SEQ_MS.toFloat() / FRAMES
    private const val FADE = 110f

    /** Centro do buraco em cada quadro (no sprite de 512): cada um é deslocado para o buraco não "pular". */
    val HOLE = listOf(
        255 to 257, 255 to 258, 255 to 256, 255 to 256, 253 to 243, 252 to 239, 251 to 237, 251 to 236,
        255 to 239, 252 to 242, 253 to 242, 253 to 242, 254 to 241, 254 to 254, 251 to 270, 255 to 278,
    )

    /** Quanto do quadro [i] aparece no tempo [t] (ms). O último fica até o clarão. */
    fun alpha(i: Int, t: Float): Float {
        val start = i * STEP
        val end = if (i == FRAMES - 1) 2650f else start + STEP + FADE
        val a = when {
            t < start - FADE -> 0f
            t < start -> (t - (start - FADE)) / FADE
            t <= end - FADE -> 1f
            t < end -> (end - t) / FADE
            else -> 0f
        }
        return a.coerceIn(0f, 1f)
    }

    private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return 1f - (1f - c) * (1f - c) * (1f - c) }

    /** Tamanho do buraco (fração da largura da tela). Cresce até o fim dos quadros, depois o último encolhe. */
    fun scale(t: Float): Float = when {
        t <= SEQ_MS -> 0.42f + (1.15f - 0.42f) * ease(t / SEQ_MS)
        else -> 1.15f - (1.15f - 0.25f) * ((t - SEQ_MS) / 450f).coerceIn(0f, 1f)
    }

    /** Giro (graus): devagar enquanto cresce; rápido quando a espiral se fecha. */
    fun turn(t: Float): Float = -12f * (t / SEQ_MS).coerceAtMost(1f) - 70f * ((t - SEQ_MS) / 450f).coerceIn(0f, 1f)

    /** O clarão (0..1), entre 2,3 s e 2,8 s. */
    fun flash(t: Float): Float = when {
        t < 2300f -> 0f
        t < 2450f -> (t - 2300f) / 150f
        t < 2800f -> 1f - (t - 2450f) / 350f
        else -> 0f
    }

    /** O fundo preto por cima do Hélio: some entre 2,5 s e 3 s. */
    fun cover(t: Float): Float = 1f - ((t - 2500f) / 500f).coerceIn(0f, 1f)

    // ---------- jatos até a borda da tela (1.93.0) ----------

    /**
     * Quanto da borda de cada quadro some aos poucos (fração do lado). Os sprites cortam os jatos e o disco na borda
     * do quadrado; com a borda esfumada, o corte reto some.
     */
    const val FEATHER = 0.16f

    /** Os quadros com jatos (9 a 12 nos sprites). */
    val JET_FRAMES = 8..11

    /** Inclinação dos jatos nos sprites (graus): o de cima pende um pouco para a esquerda. */
    const val JET_TILT = -10f

    /** Força dos jatos desenhados (0..1) no tempo [t]: acompanha os quadros que têm jato. */
    fun jet(t: Float): Float = JET_FRAMES.maxOf { alpha(it, t) }.coerceIn(0f, 1f)

    /** Tremida dos jatos (multiplica a largura): perto de 1, muda com o tempo e é diferente em cada lado ([side]). */
    fun jetWobble(t: Float, side: Int): Float = 1f + 0.08f * kotlin.math.sin(t * 0.021f + side * 2.1f) + 0.05f * kotlin.math.sin(t * 0.057f + side)

    // ---------- fundo em paralaxe (1.89.0) ----------

    /** Uma estrela do fundo: posição em relação ao centro (-1..1 da maior medida), tamanho em dp e cor (0..2). */
    data class Star(val x: Float, val y: Float, val size: Float, val tint: Int)

    /** Três camadas (longe, meio, perto), sempre as mesmas (semente fixa): 260, 120 e 45 estrelas. */
    val LAYERS: List<List<Star>> by lazy {
        val rnd = java.util.Random(7L)
        listOf(260 to 0.7f, 120 to 1.1f, 45 to 1.7f).map { (n, sz) ->
            List(n) { Star(rnd.nextFloat() * 2f - 1f, rnd.nextFloat() * 2f - 1f, sz * (0.7f + 0.6f * rnd.nextFloat()), rnd.nextInt(3)) }
        }
    }

    /** Quanto cada camada já "veio na sua direção" no tempo [t]: as de perto crescem mais (é isso que dá a profundidade). */
    fun zoom(layer: Int, t: Float): Float {
        val end = when (layer) { 0 -> 1.25f; 1 -> 1.7f; else -> 2.6f }
        val x = (t / 2650f).coerceIn(0f, 1f)
        return 1f + (end - 1f) * x * x
    }

    /** Giro leve das camadas (graus), mais nas de perto. */
    fun spin(layer: Int, t: Float): Float = -(3f + 3.5f * layer) * (t / 2650f).coerceIn(0f, 1f)

    /**
     * Toca a abertura? 1.91.0: toda vez que o Hélio abre, isto é, quando a tela dele é criada de novo ([fresh]: ao
     * ligar, depois de fechar com o voltar, ou se o Android tirou o Hélio da memória) ou quando você volta depois de
     * sair pelo início ou pelos recentes ([userLeft]). Girar a tela, o seletor de arquivos e a digital não contam: não
     * são você saindo do Hélio.
     * Na 1.89.0 a regra era "ao ligar, ou de volta depois de 15 s fora", e uma marca que valia enquanto o Hélio ficasse
     * na memória (e ele fica, por causa da proteção) impedia a abertura de tocar de novo.
     */
    fun shouldPlay(enabled: Boolean, fresh: Boolean, userLeft: Boolean): Boolean = enabled && (fresh || userLeft)
}
