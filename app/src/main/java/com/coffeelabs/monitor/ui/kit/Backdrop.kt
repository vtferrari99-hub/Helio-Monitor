package com.coffeelabs.monitor.ui.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Fundo do Hélio (1.37.0). Você escolhe nas configurações:
 * - ORIGINAL: o de sempre (horizonte e chão em grade);
 * - SPACE: espaço com cara de fotografia (refeito na 1.41.0): galáxia, estrelas e um planeta gigante com o sol nascendo.
 * Aqui fica só a regra (sem tela), para poder ser testada.
 */
enum class Backdrop(val id: String, val label: String, val note: String) {
    ORIGINAL("original", "Original", "Horizonte e chão em grade."),
    SPACE("espaco", "Espaço", "Galáxia, estrelas e um planeta gigante com o sol nascendo."),
    /** 1.80.0: noite chuvosa com trovões. */
    RAIN("chuva", "Noite chuvosa", "Céu estrelado entre nuvens, chuva em camadas, relâmpagos e trovões."),
    /** 1.87.0: buraco negro em 3D (a luz se curva em volta dele). */
    HOLE("buraco", "Buraco negro", "Um buraco negro no meio da tela, absorvendo matéria, com a luz se curvando em volta."),
    /** 2.10.0: uma imagem do aparelho (Configurações → Fundos). */
    PHOTO("foto", "Sua foto", "Uma imagem do seu aparelho.");

    companion object {
        /** O fundo guardado no celular. Sem nada guardado (ou valor estranho), vale o espaço. */
        fun of(id: String?): Backdrop = values().firstOrNull { it.id == id } ?: SPACE

        /**
         * Quanto do espaço aparece na tela (0..1). [on] = o seletor (1 = espaço). O espaço é um fundo de noite:
         * some no tema claro ([darkness] 0) e no anoitecer ([dusk] 1), que têm o céu deles; some também nos chats
         * com cenário próprio ([special]: fogo, cofre, tempestade, malha da Wallet) e em alerta ([alarm]: o vermelho vence).
         */
        fun mix(on: Float, darkness: Float, dusk: Float, special: Float, alarm: Boolean): Float =
            if (alarm) 0f else (on * darkness * (1f - dusk) * (1f - special)).coerceIn(0f, 1f)
    }
}

/** O fundo escolhido agora, para a cena ler (a tela de configurações troca). */
object SceneStyle {
    var space by mutableStateOf(true)
    /** 1.80.0: noite chuvosa. */
    var rain by mutableStateOf(false)
    /** 1.87.0: buraco negro. */
    var hole by mutableStateOf(false)
    /** 2.10.0: a sua foto. */
    var photo by mutableStateOf(false)
}

/** 1.87.0: como o buraco negro aparece (escolhido nas Configurações, guardado em "ui"). */
object HoleLook {
    var style by mutableStateOf(BlackHoleLogic.Style.GARGANTUA)
    /** A esfera do Hélio orbitando o buraco. */
    var orbit by mutableStateOf(true)
    /** No alerta, o disco e a esfera ficam vermelhos (em vez do buraco sumir). */
    var alertRed by mutableStateOf(true)
    /** 1.88.0: a abertura do buraco negro quando o Hélio abre do zero (uns 3 s, pula com um toque). */
    var intro by mutableStateOf(true)

    private fun prefs(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)

    fun load(ctx: android.content.Context) {
        val p = prefs(ctx)
        style = BlackHoleLogic.Style.of(p.getString("buraco_estilo", null))
        orbit = p.getBoolean("buraco_orbita", true)
        alertRed = p.getBoolean("buraco_alerta", true)
        intro = p.getBoolean("abertura", true)
    }

    fun save(ctx: android.content.Context) {
        prefs(ctx).edit().putString("buraco_estilo", style.id).putBoolean("buraco_orbita", orbit).putBoolean("buraco_alerta", alertRed).putBoolean("abertura", intro).apply()
    }
}

/** 1.87.0: velocidade da troca de fundo (Na hora, Rápida, Normal, Lenta, Cinema), para todos os fundos. */
object ThemeSpeed {
    var ms by androidx.compose.runtime.mutableIntStateOf(BlackHoleLogic.DEFAULT_MS)

    fun load(ctx: android.content.Context) {
        ms = BlackHoleLogic.clampMs(ctx.applicationContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getInt("fundo_ms", BlackHoleLogic.DEFAULT_MS))
    }

    fun set(ctx: android.content.Context, value: Int) {
        ms = BlackHoleLogic.clampMs(value)
        ctx.applicationContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).edit().putInt("fundo_ms", ms).apply()
    }
}
