package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CampoSkillTest {
    private var book = ChatBook.fresh()
    private fun access() = RoomsAccess(book = { book }, apply = { book = it }, locked = false, lock = { })
    private fun ask(s: String): Reply? = CampoSkill.answer(s, access())?.also { r -> r.room?.let { book = book.open(it) } }

    @Before fun limpa() {
        FieldBus.mode.value = FieldMode.BUSCA
        FieldBus.beep.value = true
    }

    @Test fun abreOCampoDeQualquerChat() {
        listOf("detector de ímã", "Hélio, detector magnético", "magnetômetro", "abrir o detector de ima", "procurar ímã", "campo magnético").forEach {
            book = ChatBook.fresh().open("casa")
            val r = ask(it)
            assertNotNull(it, r)
            assertEquals(it, "campo", r!!.room)
            assertEquals(FieldMode.BUSCA, FieldBus.mode.value)
        }
        // já dentro do Campo: não troca de chat
        assertNull(ask("detector de ímã")!!.room)
    }

    @Test fun carroEMapaAbremJaNaTelaCerta() {
        book = ChatBook.fresh().open("casa")
        assertEquals("campo", ask("varredura do carro")!!.room)
        assertEquals(FieldMode.CARRO, FieldBus.mode.value)
        book = ChatBook.fresh().open("seguranca")
        assertEquals("campo", ask("tem rastreador no carro")!!.room)
        book = ChatBook.fresh().open("casa")
        assertEquals("campo", ask("mapa pela câmera")!!.room)
        assertEquals(FieldMode.MAPA, FieldBus.mode.value)
        book = ChatBook.fresh().open("casa")
        assertEquals("campo", ask("achar o fio na parede")!!.room)
    }

    @Test fun dentroDoCampo() {
        book = ChatBook.fresh().open("campo")
        ask("modo carro")
        assertEquals(FieldMode.CARRO, FieldBus.mode.value)
        ask("mapa")
        assertEquals(FieldMode.MAPA, FieldBus.mode.value)
        ask("busca")
        assertEquals(FieldMode.BUSCA, FieldBus.mode.value)
        val before = FieldBus.recal.value
        assertTrue(ask("recalibrar")!!.text.startsWith("Recalibrando"))
        assertEquals(before + 1, FieldBus.recal.value)
        ask("desligar bip")
        assertFalse(FieldBus.beep.value)
        ask("ligar o bip")
        assertTrue(FieldBus.beep.value)
        assertTrue("60 Hz" in ask("ajuda")!!.text)
    }

    @Test fun foraDoCampoNaoPegaFraseComum() {
        book = ChatBook.fresh().open("casa")
        listOf("mapa", "modo carro", "recalibrar", "ajuda", "campo de futebol", "busca", "camera").forEach { assertNull(it, ask(it)) }
    }

    @Test fun campoApagado() {
        book = ChatBook.fresh().delete("campo")
        val r = ask("detector de ímã")!!
        assertNull(r.room)
        assertTrue("novo chat Campo" in r.text)
    }

    @Test fun cacaEQuarto() {
        FieldBus.target.value = null
        book = ChatBook.fresh().open("seguranca")
        assertEquals("campo", ask("onde está o rastreador?")!!.room)
        assertEquals(FieldMode.CACA, FieldBus.mode.value)
        book = ChatBook.fresh().open("seguranca")
        // o botão do radar já escolhe o aparelho
        assertEquals("campo", ask("caçar rastreador aa:bb:cc:dd:ee:01")!!.room)
        assertEquals("AA:BB:CC:DD:EE:01", FieldBus.target.value)
        book = ChatBook.fresh().open("casa")
        assertEquals("campo", ask("achar a airtag")!!.room)
        book = ChatBook.fresh().open("casa")
        assertEquals("campo", ask("tem câmera escondida no quarto?")!!.room)
        assertEquals(FieldMode.QUARTO, FieldBus.mode.value)
        book = ChatBook.fresh().open("casa")
        assertEquals("campo", ask("varredura de quarto")!!.room)
        // dentro do Campo, só o nome da tela
        book = ChatBook.fresh().open("campo")
        ask("rastreador")
        assertEquals(FieldMode.CACA, FieldBus.mode.value)
        ask("quarto")
        assertEquals(FieldMode.QUARTO, FieldBus.mode.value)
        // "achar rastreador no carro" continua sendo o modo carro
        ask("achar rastreador no carro")
        assertEquals(FieldMode.CARRO, FieldBus.mode.value)
        // fora do Campo, "rastreador" e "quarto" sozinhos não são com ele
        book = ChatBook.fresh().open("casa")
        assertNull(ask("quarto"))
        assertNull(ask("rastreador"))
    }

    @Test fun giroEBotaoDoAviso() {
        book = ChatBook.fresh().open("seguranca")
        val before = FieldBus.spin.value
        assertEquals("campo", ask("para que lado está o rastreador?")!!.room)
        assertEquals(FieldMode.CACA, FieldBus.mode.value)
        assertEquals(before + 1, FieldBus.spin.value)
        book = ChatBook.fresh().open("campo")
        ask("giro 360")
        assertEquals(before + 2, FieldBus.spin.value)
        // fora do Campo, "girar" sozinho não é com ele
        book = ChatBook.fresh().open("casa")
        assertNull(ask("girar"))
        // o botão "Caçar agora" do aviso só aceita este formato
        val q = com.coffeelabs.monitor.guard.BtGuard.huntAsk("aa:bb:cc:dd:ee:01")
        assertTrue(com.coffeelabs.monitor.guard.BtGuard.isHuntAsk(q))
        assertFalse(com.coffeelabs.monitor.guard.BtGuard.isHuntAsk("caçar rastreador AA:BB; apagar tudo"))
        assertFalse(com.coffeelabs.monitor.guard.BtGuard.isHuntAsk("modo trava"))
        book = ChatBook.fresh().open("seguranca")
        assertEquals("campo", ask(q)!!.room)
        assertEquals("AA:BB:CC:DD:EE:01", FieldBus.target.value)
    }
}
