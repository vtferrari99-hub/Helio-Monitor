package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "sim" depois da pergunta de salvar no Drive vira o pedido certo; outros pedidos com "drive" não entram. */
class SaveDocAskTest {

    @Test
    fun simDaPerguntaRodaOSalvarNoDrive() {
        assertTrue(DocSkill.isSaveToDrive(DocSkill.SAVE_YES))
    }

    @Test
    fun aceitaVariacoesDaFraseSemDiferencarMaiuscula() {
        assertTrue(DocSkill.isSaveToDrive("salve o arquivo no drive"))
        assertTrue(DocSkill.isSaveToDrive("  Salvar Arquivo no Drive "))
    }

    @Test
    fun outrosPedidosComDriveNaoSalvamOArquivo() {
        assertFalse(DocSkill.isSaveToDrive("fazer backup no drive"))
        assertFalse(DocSkill.isSaveToDrive("salvar backup no drive"))
        assertFalse(DocSkill.isSaveToDrive("abrir o drive"))
    }
}
