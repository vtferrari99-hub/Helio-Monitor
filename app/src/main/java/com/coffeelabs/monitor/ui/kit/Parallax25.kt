package com.coffeelabs.monitor.ui.kit

import kotlin.math.PI
import kotlin.math.sin

/**
 * Fundo 2.5D do chat inicial (1.35.0): camadas em distâncias diferentes que deslizam de lado em velocidades
 * diferentes, como se a câmera andasse devagar. Quanto mais perto a camada, mais ela anda.
 * Aqui fica só a conta (sem tela), para poder ser testada.
 */
object Parallax25 {
    /** Cada camada e quanto ela anda para cada lado, em dp. Da mais distante para a mais próxima. */
    enum class Layer(val reach: Float) {
        STARS(4f), HAZE(9f), CLOUDS(15f), FLOOR(22f), DUST(34f),
    }

    /** Balanço da câmera: [phase] vai de 0 a 1 em laço e vira um vai e vem suave entre -1 e 1 (sem tranco na emenda). */
    fun sway(phase: Float): Float = sin(2.0 * PI * phase).toFloat()

    /** Deslocamento da camada, em dp, para o balanço [sway] (-1..1). */
    fun shift(layer: Layer, sway: Float): Float = layer.reach * sway.coerceIn(-1f, 1f)

    /** Poeira de luz bem perto da tela: (x, y) em fração da tela, tamanho em dp e fase do sobe e desce. */
    val dust: List<FloatArray> = listOf(
        floatArrayOf(0.08f, 0.83f, 20f, 0.00f), floatArrayOf(0.93f, 0.76f, 26f, 0.21f), floatArrayOf(0.33f, 0.94f, 15f, 0.43f),
        floatArrayOf(0.80f, 0.90f, 19f, 0.62f), floatArrayOf(0.55f, 0.97f, 24f, 0.80f), floatArrayOf(0.14f, 0.38f, 13f, 0.35f),
        floatArrayOf(0.95f, 0.30f, 16f, 0.71f),
    )
}
