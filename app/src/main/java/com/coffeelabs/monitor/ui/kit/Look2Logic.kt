package com.coffeelabs.monitor.ui.kit

/** As contas do visual 2.0 (2.0.0), sem Android, para dar para testar. */
object Look2Logic {

    /** Os céus desenhados na placa de vídeo. O buraco negro continua com o desenho dele. */
    enum class Sky { DAY, DUSK, NIGHT, SPACE, RAIN }

    /** O céu do visual de agora; null = buraco negro (ele cobre o céu). */
    fun sky(night: Boolean, dusk: Boolean, space: Boolean, rain: Boolean, hole: Boolean): Sky? = when {
        !night -> Sky.DAY
        dusk -> Sky.DUSK
        hole -> null
        rain -> Sky.RAIN
        space -> Sky.SPACE
        else -> Sky.NIGHT
    }

    /** O relógio da esfera depois de [ns] nanossegundos. Um tranco longo (app parado) não faz a esfera pular. */
    fun tick(t: Float, ns: Long, pace: Float): Float =
        (t + (ns / 1e9f).coerceIn(0f, 0.1f) / pace.coerceAtLeast(0.05f)) % 3600f

    /**
     * Quadros por segundo dos céus e do buraco: o ritmo da tela ([screen], até 120) quando cada quadro cabe com folga
     * nele e o desenho está nítido; senão 60; na economia de bateria, quente ou pesado, 30, como antes.
     */
    fun fast(screen: Int, avgMs: Float, level: Int, saving: Boolean): Boolean =
        !saving && screen > 60 && level >= BlackHoleLogic.START_LEVEL && avgMs > 0f && avgMs <= BlackHoleLogic.budgetMs(screen.coerceAtMost(120))

    fun fps(screen: Int, fast: Boolean, saving: Boolean): Int = when { saving -> 30; fast -> screen.coerceIn(60, 120); else -> 60 }

    /** Já passou tempo bastante para o próximo quadro? (10% de folga, para não perder o quadro certo da tela) */
    fun due(sinceNs: Long, fps: Int): Boolean = sinceNs >= (0.9e9 / fps.coerceAtLeast(1)).toLong()

    /** Um retângulo que nasce em [a] e cresce até [b] no ponto [k] (preso entre 0 e 1: a mola pode passar um pouco). */
    fun grow(a: Float, b: Float, k: Float): Float = a + (b - a) * (if (k.isNaN()) 1f else k.coerceIn(0f, 1f))

    /** Soltou a folha com o dedo em [p] (1 = aberta) e velocidade [v] (telas por segundo, para baixo é positivo): fecha? */
    fun letGo(p: Float, v: Float): Boolean = v > 1.1f || (p < 0.72f && v > -0.6f)

    /** A abertura da esfera: raio da janela (0..1 da distância até o canto) no ponto [t] (0..1). */
    fun introHole(t: Float): Float { val x = ((t - 0.22f) / 0.78f).coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
    /** O ponto de luz antes da janela abrir. */
    fun introSpark(t: Float): Float = if (t < 0.22f) (t / 0.22f).coerceIn(0f, 1f) else (1f - (t - 0.22f) / 0.2f).coerceIn(0f, 1f)
    const val INTRO_MS = 1400
}
