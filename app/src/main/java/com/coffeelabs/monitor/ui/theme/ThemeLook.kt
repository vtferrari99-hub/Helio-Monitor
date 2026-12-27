package com.coffeelabs.monitor.ui.theme

/**
 * O seletor único do visual do Hélio (1.52.0): um botão só, na seção de comandos, anda sempre na mesma ordem
 * dia → anoitecer → noite → espaço → noite chuvosa (1.80.0) → buraco negro (1.87.0) → dia. Antes o fundo (original ou espaço) ficava nas Configurações; agora o
 * espaço é só mais uma parada do mesmo botão. A noite usa o fundo original (horizonte e chão em grade); o espaço
 * usa as cores da noite com o céu de galáxia.
 *
 * Aqui fica só a regra (sem tela), para poder ser testada.
 */
enum class ThemeLook(val phase: ThemePhase, val space: Boolean, val label: String, val rain: Boolean = false, val hole: Boolean = false, val photo: Boolean = false) {
    DAY(ThemePhase.DAY, false, "Dia"),
    DUSK(ThemePhase.DUSK, false, "Anoitecer"),
    NIGHT(ThemePhase.NIGHT, false, "Noite"),
    SPACE(ThemePhase.NIGHT, true, "Espaço"),
    /** 1.80.0: noite chuvosa com trovões (céu estrelado em camadas entre as nuvens, chuva em três profundidades). */
    RAIN(ThemePhase.NIGHT, false, "Noite chuvosa", rain = true),
    /** 1.87.0: buraco negro em 3D, depois da chuva. */
    HOLE(ThemePhase.NIGHT, false, "Buraco negro", hole = true),
    /** 2.10.0: uma imagem do aparelho, escolhida em Configurações → Fundos. Só entra na ordem com a imagem escolhida. */
    PHOTO(ThemePhase.NIGHT, false, "Sua foto", photo = true);

    fun next(): ThemeLook = when (this) { DAY -> DUSK; DUSK -> NIGHT; NIGHT -> SPACE; SPACE -> RAIN; RAIN -> HOLE; HOLE -> DAY; PHOTO -> DAY }

    /** O que o botão diz que vai fazer (ele mostra para onde leva). */
    fun buttonLabel(): String = goingTo(next())

    /** 1.88.0: o que o botão diz quando leva para [target] (a ordem pode ser a do chat Fundos). */
    fun goingTo(target: ThemeLook): String = when (target) {
        DAY -> "Modo claro"
        DUSK -> "Anoitecer"
        NIGHT -> "Modo escuro"
        SPACE -> "Espaço"
        RAIN -> "Noite chuvosa"
        HOLE -> "Buraco negro"
        PHOTO -> "Sua foto"
    }

    companion object {
        /**
         * O visual guardado no celular. [space] só vale de noite: de dia e no anoitecer o céu é o deles.
         * Quem já usava a noite com o fundo espaço (o padrão desde a 1.37.0) continua vendo o espaço.
         */
        fun of(phase: ThemePhase, space: Boolean, rain: Boolean = false, hole: Boolean = false, photo: Boolean = false): ThemeLook = when (phase) {
            ThemePhase.DAY -> DAY
            ThemePhase.DUSK -> DUSK
            ThemePhase.NIGHT -> if (photo) PHOTO else if (hole) HOLE else if (rain) RAIN else if (space) SPACE else NIGHT
        }
    }
}
