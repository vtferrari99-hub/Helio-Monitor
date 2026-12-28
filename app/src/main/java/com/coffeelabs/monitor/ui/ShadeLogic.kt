package com.coffeelabs.monitor.ui

import kotlin.math.min

/**
 * A sombra das peças com relevo (1.3.2), sem Android, para dar para testar.
 *
 * Até a 1.3.1 a sombra era uma pilha de 12 retângulos pretos, um maior que o outro: funcionava, mas cada retângulo
 * terminava numa linha, e dava para ver os degraus do degradê. Agora é um retângulo só, desfocado: o escuro cai de
 * forma contínua, sem linha nenhuma. As contas daqui dizem onde fica esse retângulo e quanto ele é desfocado, para a
 * sombra nova ter o mesmo alcance, a mesma queda e o mesmo escuro da antiga.
 */
object ShadeLogic {

    /**
     * O retângulo que vai ser desfocado, em px, a partir do canto de cima da peça. [corner] = o raio dos cantos,
     * [sigma] = o desfoque (desvio padrão), [alpha] = o escuro no miolo da sombra.
     */
    data class Shade(val left: Float, val top: Float, val right: Float, val bottom: Float, val corner: Float, val sigma: Float, val alpha: Float)

    /** Quanto do alcance vira desfoque e quanto o retângulo passa da peça: 0,40 + 2,2 × 0,27 ≈ 1 (a sombra acaba no alcance). */
    const val SIGMA = 0.27f
    const val SPREAD = 0.40f
    /** Quanto da queda desce de verdade (o resto a pilha antiga gastava em camadas quase invisíveis). */
    const val FALL = 0.75f
    /** A luz vem de cima: a sombra começa um pouco abaixo do alto da peça, para quase não aparecer em cima dela. */
    const val TOP = 1.2f

    /** O escuro que as 12 camadas antigas somavam logo embaixo da peça: a sombra nova usa o mesmo. */
    fun dark(strength: Float): Float {
        var through = 1f
        for (i in 1..12) through *= 1f - (strength * 0.22f * (13 - i) / 12f).coerceIn(0f, 1f)
        return (1f - through).coerceIn(0f, 1f)
    }

    /** A sombra de uma peça de [width] por [height]: [reach] = até onde vai, [drop] = quanto cai, [strength] = o escuro. */
    fun of(width: Float, height: Float, corner: Float, reach: Float, drop: Float, strength: Float): Shade {
        val sigma = reach * SIGMA
        val out = reach * SPREAD
        val top = min(sigma * TOP, height * 0.25f)
        return Shade(-out, top, width + out, height + out + drop * FALL, corner + out, sigma, dark(strength))
    }

    /**
     * A sombra curta das placas de vidro (itens das Configurações), que eram 3 camadas de [step] em [step].
     * [shade] = o escuro de cada camada antiga.
     */
    fun tile(width: Float, height: Float, corner: Float, step: Float, shade: Float): Shade {
        val one = shade.coerceIn(0f, 1f)
        return Shade(-step * 0.5f, step * 1.5f, width + step * 0.5f, height + step * 1.65f, corner + step * 0.5f, step * 0.8f, 1f - (1f - one) * (1f - one) * (1f - one))
    }

    /** O raio que o desfoque do Android pede para dar o [sigma] (lá, sigma = 0,57735 × raio + 0,5). */
    fun blurRadius(sigma: Float): Float = ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0.1f)
}
