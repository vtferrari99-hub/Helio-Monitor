package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** 2.10.0: a sua foto como fundo (reduzir, endireitar, cortar e sumir no alerta). */
class PhotoLogicTest {

    @Test fun entraReduzida() {
        // foto de câmera (12 MP): abre pela metade e ainda encolhe até o lado maior caber em 2000
        assertEquals(2, PhotoLogic.sample(4000, 3000))
        assertEquals(1, PhotoLogic.sample(3999, 3000))
        assertEquals(4, PhotoLogic.sample(8000, 6000))
        assertEquals(1, PhotoLogic.sample(1200, 800))
        assertEquals(1f, PhotoLogic.scale(2000, 1500), 0.0001f)
        assertEquals(0.5f, PhotoLogic.scale(4000, 3000), 0.0001f)
        assertEquals(0.8f, PhotoLogic.scale(1500, 2500), 0.0001f)
        assertEquals(1f, PhotoLogic.scale(0, 0), 0.0001f)
    }

    @Test fun endireitaPelaCamera() {
        assertEquals(0, PhotoLogic.degrees(1))
        assertEquals(180, PhotoLogic.degrees(3))
        assertEquals(90, PhotoLogic.degrees(6))
        assertEquals(270, PhotoLogic.degrees(8))
        assertEquals(0, PhotoLogic.degrees(0))
        assertEquals(0, PhotoLogic.degrees(99))
    }

    @Test fun cobreATelaSemEsticar() {
        // foto deitada numa tela em pé: corta os lados
        assertArrayEquals(intArrayOf(750, 0, 500, 1000), PhotoLogic.crop(2000, 1000, 500f, 1000f))
        // foto em pé numa tela deitada: corta em cima e embaixo
        assertArrayEquals(intArrayOf(0, 750, 1000, 500), PhotoLogic.crop(1000, 2000, 1000f, 500f))
        // mesma proporção: a foto inteira
        assertArrayEquals(intArrayOf(0, 0, 1000, 2000), PhotoLogic.crop(1000, 2000, 500f, 1000f))
        // medidas estranhas não quebram
        assertArrayEquals(intArrayOf(0, 0, 1, 1), PhotoLogic.crop(0, 0, 500f, 1000f))
        assertArrayEquals(intArrayOf(0, 0, 800, 600), PhotoLogic.crop(800, 600, 0f, 0f))
    }

    @Test fun someNoAlertaENosCenariosProprios() {
        assertEquals(1f, PhotoLogic.mix(1f, 0f, 1f), 0.0001f)
        // com risco no aparelho o vermelho vence
        assertEquals(0f, PhotoLogic.mix(1f, 0f, 0f), 0.0001f)
        // chat com cenário próprio (fogo, cofre, tempestade, malha)
        assertEquals(0f, PhotoLogic.mix(1f, 1f, 1f), 0.0001f)
        // no meio da troca de fundo
        assertEquals(0.5f, PhotoLogic.mix(0.5f, 0f, 1f), 0.0001f)
        assertEquals(0f, PhotoLogic.mix(0f, 0f, 1f), 0.0001f)
    }

    @Test fun escurecerDeCincoEmCinco() {
        assertEquals(40, PhotoLogic.DIM_DEFAULT)
        assertEquals(40, PhotoLogic.clampDim(42))
        assertEquals(45, PhotoLogic.clampDim(43))
        assertEquals(0, PhotoLogic.clampDim(-10))
        assertEquals(80, PhotoLogic.clampDim(200))
        assertEquals(0.5f, PhotoLogic.dimToSlider(40), 0.0001f)
        assertEquals(40, PhotoLogic.dimFromSlider(0.5f))
        assertEquals(80, PhotoLogic.dimFromSlider(2f))
    }
}
