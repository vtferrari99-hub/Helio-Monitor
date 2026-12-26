package com.coffeelabs.monitor.ui.kit

/**
 * O fundo "Buraco negro" (1.87.0) e a velocidade da troca de fundo, sem Android, para dar para testar.
 * - Três estilos: Gargântua (disco de lado, anel de luz dobrado), Espiral (de cima, braços caindo e jatos nos polos)
 *   e Estrela (uma estrela rasgada num fio que some no centro).
 * - A esfera do Hélio pode orbitar o buraco, e o disco pode ficar vermelho no alerta.
 * - A velocidade da troca vale para todos os fundos (dia, anoitecer, noite, espaço, chuva e buraco negro).
 */
object BlackHoleLogic {

    enum class Style(val id: String, val label: String, val mode: Float, val note: String) {
        GARGANTUA("garg", "Gargântua", 0f, "Disco quase de lado; a luz de trás dobra por cima e por baixo do buraco."),
        SPIRAL("espiral", "Espiral", 1f, "Visto de cima; braços de gás caindo e jatos saindo pelos polos."),
        STAR("estrela", "Estrela", 2f, "Uma estrela esticada num fio que dá a volta e some no centro."),
        /** 1.88.0: a ideia dos sprites: nasce pequeno, ganha disco, solta jatos e vira espiral (12 s por fase), em violeta e laranja. */
        EVO("evolucao", "Evolução", 3f, "Nasce pequeno, ganha disco, solta jatos e vira espiral, em laço (uns 12 s por fase).");

        companion object {
            fun of(id: String?): Style = values().firstOrNull { it.id == id } ?: GARGANTUA
        }
    }

    data class Speed(val label: String, val ms: Int, val note: String)

    /** Normal = 2,6 s, a troca de sempre. */
    const val DEFAULT_MS = 2600

    val SPEEDS = listOf(
        Speed("Na hora", 0, "Troca na hora, sem passagem."),
        Speed("Rápida", 900, "0,9 s: troca rápida."),
        Speed("Normal", DEFAULT_MS, "2,6 s: a troca de sempre."),
        Speed("Lenta", 5000, "5 s: um amanhecer devagar."),
        Speed("Cinema", 9000, "9 s: o céu muda sem você perceber."),
    )

    /** O valor guardado volta para um dos cinco (valor estranho = Normal). */
    fun clampMs(ms: Int): Int = SPEEDS.firstOrNull { it.ms == ms }?.ms ?: DEFAULT_MS

    fun speedIndex(ms: Int): Int = SPEEDS.indexOfFirst { it.ms == clampMs(ms) }

    /**
     * Quanto do buraco negro aparece (0..1), como o espaço e a chuva: é um fundo de noite, some no dia, no anoitecer e
     * nos chats com cenário próprio. A diferença: no alerta ele continua (fica vermelho) se [alertRed] estiver ligado.
     */
    fun mix(on: Float, darkness: Float, dusk: Float, special: Float, alarm: Boolean, alertRed: Boolean): Float =
        if (alarm && !alertRed) 0f else (on * darkness * (1f - dusk) * (1f - special)).coerceIn(0f, 1f)

    /**
     * 1.90.0: o tamanho do desenho se ajusta ao celular. Começa em 70% da tela e sobe até a tela cheia (nitidez total)
     * se a placa de vídeo der conta; desce se pesar. Na 1.87.0 era fixo em 40% (no S25 FE, 432 × 936, esticado).
     */
    val SCALES = floatArrayOf(0.4f, 0.55f, 0.7f, 0.85f, 1f)
    const val START_LEVEL = 2

    /** Tamanho do desenho para a escala [scale] (0..1) da tela [width] × [height]. */
    fun renderSize(width: Int, height: Int, scale: Float): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val w = (width * scale.coerceIn(0.1f, 1f)).toInt().coerceIn(minOf(120, width), width)
        val h = (height.toFloat() * w / width).toInt().coerceIn(1, height)
        return w to h
    }

    /**
     * Quadros por segundo: 60 normalmente; 30 na economia de bateria, com o celular esquentando, ou se nem a menor
     * escala couber no tempo de 60 ([slow]). 2.0.0: [fast] = o ritmo da tela (até 120), quando cada quadro cabe nele com
     * folga e sem perder nitidez ([Look2Logic.fast]).
     */
    fun fps(powerSave: Boolean, hot: Boolean, slow: Boolean, fast: Int = 60): Int = if (powerSave || hot || slow) 30 else fast

    /** A maior escala permitida agora: na economia de bateria ou quente, no máximo 55% da tela. */
    fun maxLevel(powerSave: Boolean, hot: Boolean): Int = if (powerSave || hot) 1 else SCALES.lastIndex

    /**
     * Quanto tempo cada quadro pode levar na placa de vídeo: no máximo uns 60% do intervalo entre quadros, para sobrar
     * folga (e bateria) para o resto do Hélio.
     */
    fun budgetMs(fps: Int): Float = 600f / fps.coerceAtLeast(1)

    /**
     * A próxima escala, pela média de tempo dos últimos quadros: desce um degrau se passou do limite, sobe um se
     * sobrou bastante (menos da metade do limite, para não ficar indo e voltando), nunca acima de [top].
     */
    fun adjust(level: Int, avgMs: Float, budget: Float, top: Int): Int = when {
        level > top -> top.coerceAtLeast(0)
        avgMs > budget && level > 0 -> level - 1
        avgMs < budget * 0.5f && level < top -> level + 1
        else -> level
    }

    /** Intervalo até o próximo quadro, descontando o tempo que este levou para ser feito. */
    fun gapMs(fps: Int, tookMs: Float): Long = (1000f / fps.coerceAtLeast(1) - tookMs).toLong().coerceAtLeast(1L)
}
