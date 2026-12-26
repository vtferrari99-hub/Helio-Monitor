package com.coffeelabs.monitor.ui.kit

/** As contas da tela grande do dobrável (2.4.0), sem Android, para dar para testar. */
object FoldLogic {

    /** A partir daqui (menor lado, em dp) a tela é "grande": o Fold aberto. Um celular comum deitado não conta. */
    const val BIG_DP = 600

    fun big(smallestDp: Int): Boolean = smallestDp >= BIG_DP

    /** A largura que os céus usam para medir as coisas: 390 no celular comum; na tela grande, a de verdade. */
    fun skyDp(widthPx: Int, density: Float, big: Boolean): Float =
        if (!big || density <= 0f) 390f else (widthPx / density).coerceIn(390f, 1400f)

    // ---------- nitidez na tela grande ----------

    /** Escala do desenho ([level], em [BlackHoleLogic.SCALES]) e se está a 30 quadros por segundo ([half]). */
    data class Sharp(val level: Int, val half: Boolean)

    /** Começa na resolução cheia. */
    val START = Sharp(BlackHoleLogic.SCALES.lastIndex, false)

    /** O mínimo é 70% da tela, mesmo com bateria fraca ou celular quente (antes caía para 55% ou 40% e pixelava). */
    const val MIN_LEVEL = 2

    /**
     * O próximo ajuste, pela média de tempo dos quadros. Se pesar, primeiro baixa os quadros por segundo (30) e só
     * depois a nitidez, até [MIN_LEVEL]. [top] = a maior escala que ainda não pesou.
     */
    fun adjust(now: Sharp, avgMs: Float, top: Int, saving: Boolean): Sharp {
        val max = if (saving) MIN_LEVEL else top.coerceAtLeast(MIN_LEVEL)
        if (now.level > max) return Sharp(max, now.half || saving)
        if (!now.half) return if (avgMs > BlackHoleLogic.budgetMs(60)) now.copy(half = true) else now
        val room = BlackHoleLogic.budgetMs(30)
        return when {
            avgMs > room && now.level > MIN_LEVEL -> now.copy(level = now.level - 1)
            avgMs < room * 0.45f && now.level < max -> now.copy(level = now.level + 1)
            avgMs < BlackHoleLogic.budgetMs(60) * 0.6f && !saving -> now.copy(half = false)
            else -> now
        }
    }

    // ---------- abertura com blur ----------

    const val OPEN_MS = 1800
    /** Quanto tempo depois de sumir a tela fechada a abertura ainda vale (o aparelho apaga uma tela e acende a outra). */
    const val GRACE_MS = 10_000L

    /** Toca? Só quando a tela passou de pequena para grande com o Hélio à vista, e fora do Firewall (ele tem a dele). */
    fun opened(wasBig: Boolean?, big: Boolean, turned: Boolean, awayMs: Long, firewall: Boolean): Boolean =
        big && wasBig == false && !firewall && (turned || awayMs in 0..GRACE_MS)

    /** Tudo num instante [p] (0..1) da abertura. Blur em dp; deslocamentos em fração da largura. */
    data class Frame(
        val closedAlpha: Float, val closedBlur: Float, val closedDx: Float, val closedW: Float, val closedH: Float,
        val dark: Float, val openBlur: Float, val openScale: Float,
        val hinge: Float, val hingeW: Float, val orb: Float, val orbAlpha: Float,
    )

    private fun seg(p: Float, a: Float, b: Float): Float = ((p - a) / (b - a)).coerceIn(0f, 1f)
    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)
    private fun out(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)

    /**
     * A tela fechada (metade da direita) desfoca e estica a partir da dobra; a dobra acende e se apaga; a tela aberta
     * aparece desfocada e ganha foco; a esfera desliza até o lugar dela ([orb] 0..1).
     */
    fun frame(p: Float): Frame {
        val q = if (p.isNaN()) 1f else p.coerceIn(0f, 1f)
        val a = seg(q, 0f, 0.40f).let { it * it }
        val b = seg(q, 0.40f, 0.67f)
        val focus = out(seg(q, 0.40f, 1f))
        val lit = seg(q, 0f, 0.20f)
        val gone = seg(q, 0.20f, 0.63f)
        return Frame(
            closedAlpha = 1f - b,
            closedBlur = mix(24f * a, 40f, b),
            closedDx = mix(-0.125f * a, -0.25f, b),
            closedW = mix(1f + 0.5f * a, 2.05f, b),
            closedH = mix(1f + 0.06f * a, 1.12f, b),
            dark = 1f - smooth(seg(q, 0.17f, 0.43f)),
            openBlur = 36f * (1f - focus),
            openScale = 1f + 0.16f * (1f - focus),
            hinge = lit * (1f - gone),
            hingeW = 1f + 4f * lit + 45f * gone,
            orb = smooth(seg(q, 0f, 0.80f)),
            orbAlpha = 1f - smooth(seg(q, 0.72f, 0.95f)),
        )
    }
}
