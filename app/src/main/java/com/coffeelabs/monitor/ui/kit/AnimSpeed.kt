package com.coffeelabs.monitor.ui.kit

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf

/**
 * 1.102.0: velocidade das animações do Hélio, sem Android, para dar para testar.
 *
 * Quatro grupos, cada um com a sua velocidade (a barra geral põe a mesma nos quatro):
 * - [Part.ABERTURA]: a abertura do buraco negro (4,5 s no Normal);
 * - [Part.POPUPS]: pop-ups, folhas que sobem, cartões do Hélio, a gaveta de chats e os avisos que descem do topo;
 * - [Part.TELAS]: a troca de telas (o chat que nasce da esfera, a Limpeza), o fundo que embaça e os itens que sobem
 *   ao abrir uma lista;
 * - [Part.ESFERA]: o ritmo da esfera do Hélio (respirar, girar, flutuar). O ritmo do humor continua valendo por cima:
 *   em alerta ela segue 4x mais rápida do que a escolhida.
 *
 * A escolha é um fator sobre o tempo, numa barra livre de 0,5x (metade do tempo) a 2x (o dobro), de 5 em 5%.
 * Fica guardada em porcentagem nas preferências "ui". O teclado e a troca de fundo têm ajustes próprios.
 */
object AnimSpeedLogic {
    enum class Part(val key: String, val title: String, val note: String) {
        ABERTURA("anim_abertura", "Abertura", "O buraco negro que abre o Hélio."),
        POPUPS("anim_popups", "Pop-ups", "Pop-ups, folhas que sobem, cartões do Hélio, a gaveta de chats e os avisos do topo."),
        TELAS("anim_telas", "Telas", "A troca de telas, o fundo que embaça e os itens que sobem ao abrir uma lista."),
        ESFERA("anim_esfera", "Esfera", "O ritmo da esfera do Hélio e do cenário vivo atrás dela: respirar, girar, flutuar. Em alerta continua mais rápido."),
    }

    /** Limites e passo da barra, em % do tempo de sempre: 50 = 0,5x (metade do tempo), 200 = 2x (o dobro). */
    const val MIN = 50
    const val MAX = 200
    const val STEP = 5
    const val DEFAULT = 100

    /** Valor guardado (ou arrastado na barra) dentro dos limites e no passo de 5%. */
    fun clamp(percent: Int): Int = (((percent.coerceIn(MIN, MAX) + STEP / 2) / STEP) * STEP).coerceIn(MIN, MAX)

    /** Da barra (0..1) para %, e de volta. O Normal (1x) fica a 1/3 da barra. */
    fun fromSlider(f: Float): Int = clamp(Math.round(MIN + (MAX - MIN) * f.coerceIn(0f, 1f)))
    fun toSlider(percent: Int): Float = (clamp(percent) - MIN).toFloat() / (MAX - MIN)

    /** Quantos passos a barra tem entre as pontas (para o Slider do Compose). */
    const val SLIDER_STEPS = (MAX - MIN) / STEP - 1

    fun factor(percent: Int): Float = clamp(percent) / 100f

    /** Tempo de uma animação de [base] ms na velocidade [percent]. Nunca menos de 1 ms (tween com 0 não anima). */
    fun ms(base: Int, percent: Int): Int = if (base <= 0) base else (base * factor(percent)).toInt().coerceAtLeast(1)

    /** Mola: o tempo de uma mola cresce com 1/√rigidez, então para o tempo ficar [factor] vezes maior a rigidez cai por factor². */
    fun stiffness(base: Float, percent: Int): Float { val f = factor(percent); return base / (f * f) }

    /** O valor da barra geral: o das partes, se for o mesmo; senão null (cada parte numa velocidade). */
    fun allValue(values: Collection<Int>): Int? {
        val set = values.map { clamp(it) }.toSet()
        return if (set.size == 1) set.first() else null
    }

    /** "1x", "0,5x", "0,75x", "1,25x", "2x": o fator do tempo, com vírgula e sem zero sobrando. */
    fun label(percent: Int): String {
        val c = clamp(percent)
        val whole = c / 100
        val frac = (c % 100).toString().padStart(2, '0').trimEnd('0')
        return if (frac.isEmpty()) "${whole}x" else "$whole,${frac}x"
    }

    /** Em palavras, para quem não pensa em fator. */
    fun feel(percent: Int): String = when (clamp(percent)) {
        in MIN..65 -> "bem rápida"
        in 70..95 -> "rápida"
        100 -> "normal"
        in 105..145 -> "calma"
        else -> "lenta"
    }

    /** "4,5 s", "0,34 s": o tempo em segundos, com vírgula. */
    fun seconds(ms: Int): String {
        val s = ms / 1000.0
        val txt = if (ms % 100 == 0) String.format(java.util.Locale.ROOT, "%.1f", s) else String.format(java.util.Locale.ROOT, "%.2f", s)
        return txt.replace('.', ',') + " s"
    }
}

/** O estado que as telas leem (muda na hora, sem reiniciar o Hélio). */
object AnimSpeed {
    private val abertura = mutableIntStateOf(AnimSpeedLogic.DEFAULT)
    private val popups = mutableIntStateOf(AnimSpeedLogic.DEFAULT)
    private val telas = mutableIntStateOf(AnimSpeedLogic.DEFAULT)
    private val esfera = mutableIntStateOf(AnimSpeedLogic.DEFAULT)

    private fun state(part: AnimSpeedLogic.Part) = when (part) {
        AnimSpeedLogic.Part.ABERTURA -> abertura
        AnimSpeedLogic.Part.POPUPS -> popups
        AnimSpeedLogic.Part.TELAS -> telas
        AnimSpeedLogic.Part.ESFERA -> esfera
    }

    fun percent(part: AnimSpeedLogic.Part): Int = state(part).intValue

    fun factor(part: AnimSpeedLogic.Part): Float = AnimSpeedLogic.factor(percent(part))

    /** Atalhos para as telas: o tempo já na velocidade escolhida. */
    fun intro(base: Int): Int = AnimSpeedLogic.ms(base, abertura.intValue)
    fun pop(base: Int): Int = AnimSpeedLogic.ms(base, popups.intValue)
    fun screen(base: Int): Int = AnimSpeedLogic.ms(base, telas.intValue)
    fun popStiff(base: Float): Float = AnimSpeedLogic.stiffness(base, popups.intValue)
    fun screenStiff(base: Float): Float = AnimSpeedLogic.stiffness(base, telas.intValue)
    val orb: Float get() = AnimSpeedLogic.factor(esfera.intValue)

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        AnimSpeedLogic.Part.values().forEach { state(it).intValue = AnimSpeedLogic.clamp(p.getInt(it.key, AnimSpeedLogic.DEFAULT)) }
    }

    /** Muda na hora; [save] = guarda no celular (a barra só guarda ao soltar). */
    fun set(ctx: Context, part: AnimSpeedLogic.Part, percent: Int, save: Boolean = true) {
        val v = AnimSpeedLogic.clamp(percent)
        state(part).intValue = v
        if (save) prefs(ctx).edit().putInt(part.key, v).apply()
    }

    fun setAll(ctx: Context, percent: Int, save: Boolean = true) {
        val v = AnimSpeedLogic.clamp(percent)
        AnimSpeedLogic.Part.values().forEach { state(it).intValue = v }
        if (save) saveAll(ctx)
    }

    /** Guarda o que está na tela (as quatro partes). */
    fun saveAll(ctx: Context) {
        val e = prefs(ctx).edit()
        AnimSpeedLogic.Part.values().forEach { e.putInt(it.key, state(it).intValue) }
        e.apply()
    }
}
