package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackHoleLogicTest {

    @Test fun estilos() {
        assertEquals(BlackHoleLogic.Style.SPIRAL, BlackHoleLogic.Style.of("espiral"))
        assertEquals(BlackHoleLogic.Style.GARGANTUA, BlackHoleLogic.Style.of(null))
        assertEquals(BlackHoleLogic.Style.GARGANTUA, BlackHoleLogic.Style.of("lixo"))
        assertEquals(listOf(0f, 1f, 2f, 3f), BlackHoleLogic.Style.values().map { it.mode })
        assertEquals(BlackHoleLogic.Style.EVO, BlackHoleLogic.Style.of("evolucao"))
    }

    @Test fun velocidades() {
        assertEquals(listOf(0, 900, 2600, 5000, 9000), BlackHoleLogic.SPEEDS.map { it.ms })
        assertEquals(2600, BlackHoleLogic.clampMs(1234))
        assertEquals(0, BlackHoleLogic.clampMs(0))
        assertEquals(4, BlackHoleLogic.speedIndex(9000))
        assertEquals(2, BlackHoleLogic.speedIndex(-5))
    }

    @Test fun quandoAparece() {
        // noite, sem cenário próprio: aparece inteiro
        assertEquals(1f, BlackHoleLogic.mix(1f, 1f, 0f, 0f, alarm = false, alertRed = true))
        // de dia, no anoitecer ou num chat com cenário próprio, some
        assertEquals(0f, BlackHoleLogic.mix(1f, 0f, 0f, 0f, false, true))
        assertEquals(0f, BlackHoleLogic.mix(1f, 1f, 1f, 0f, false, true))
        assertEquals(0f, BlackHoleLogic.mix(1f, 1f, 0f, 1f, false, true))
        // no alerta: fica (vermelho) com a chave ligada; some com ela desligada, como o espaço
        assertEquals(1f, BlackHoleLogic.mix(1f, 1f, 0f, 0f, alarm = true, alertRed = true))
        assertEquals(0f, BlackHoleLogic.mix(1f, 1f, 0f, 0f, alarm = true, alertRed = false))
    }

    @Test fun telaMenor() {
        assertEquals(1080 to 2340, BlackHoleLogic.renderSize(1080, 2340, 1f))
        assertEquals(432 to 936, BlackHoleLogic.renderSize(1080, 2340, 0.4f))
        assertEquals(1080 to 2340, BlackHoleLogic.renderSize(1080, 2340, 3f))
        assertEquals(0 to 0, BlackHoleLogic.renderSize(0, 100, 1f))
        assertEquals(60, BlackHoleLogic.fps(powerSave = false, hot = false, slow = false))
        assertEquals(30, BlackHoleLogic.fps(powerSave = true, hot = false, slow = false))
        assertEquals(30, BlackHoleLogic.fps(powerSave = false, hot = true, slow = false))
        assertEquals(30, BlackHoleLogic.fps(powerSave = false, hot = false, slow = true))
        assertEquals(4, BlackHoleLogic.maxLevel(false, false))
        assertEquals(1, BlackHoleLogic.maxLevel(true, false))
        assertEquals(10f, BlackHoleLogic.budgetMs(60), 0.01f)
        // desce se pesou, sobe se sobrou muito, fica se está no meio, nunca passa do teto
        assertEquals(1, BlackHoleLogic.adjust(2, 12f, 10f, 4))
        assertEquals(3, BlackHoleLogic.adjust(2, 4f, 10f, 4))
        assertEquals(2, BlackHoleLogic.adjust(2, 7f, 10f, 4))
        assertEquals(4, BlackHoleLogic.adjust(4, 1f, 10f, 4))
        assertEquals(1, BlackHoleLogic.adjust(3, 1f, 10f, 1))
        assertEquals(0, BlackHoleLogic.adjust(0, 50f, 10f, 4))
        assertEquals(11L, BlackHoleLogic.gapMs(60, 4.7f))
        assertEquals(1L, BlackHoleLogic.gapMs(60, 40f))
    }
}
