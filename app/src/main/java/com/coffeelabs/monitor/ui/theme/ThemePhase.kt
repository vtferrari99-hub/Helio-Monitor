package com.coffeelabs.monitor.ui.theme

/**
 * As três horas do Hélio (1.36.0): dia claro, anoitecer (céu alaranjado) e noite.
 * O botão de tema anda sempre na mesma ordem: dia → anoitecer → noite → dia.
 * No anoitecer as telas usam as cores escuras ([dark]); só o céu e o chão ganham o tom do pôr do sol ([dusk]).
 * Aqui fica só a regra (sem tela), para poder ser testada.
 */
enum class ThemePhase(val dark: Boolean, val dusk: Boolean, val label: String) {
    DAY(false, false, "Dia"),
    DUSK(true, true, "Anoitecer"),
    NIGHT(true, false, "Noite");

    fun next(): ThemePhase = when (this) { DAY -> DUSK; DUSK -> NIGHT; NIGHT -> DAY }

    companion object {
        /** A hora guardada no celular. Tema claro nunca é anoitecer (o anoitecer é escuro por baixo). */
        fun of(dark: Boolean, dusk: Boolean): ThemePhase = when { !dark -> DAY; dusk -> DUSK; else -> NIGHT }
    }
}
