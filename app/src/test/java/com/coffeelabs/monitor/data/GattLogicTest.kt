package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GattLogicTest {
    private fun id(short: Int) = "0000%04x-0000-1000-8000-00805f9b34fb".format(short)
    private fun s(t: String) = t.toByteArray(Charsets.UTF_8)
    private val own = "adab1234-6e7d-4601-bda2-bffaa68956ba"

    @Test fun nomesDosServicos() {
        assertEquals(0x180F, GattLogic.short(id(0x180F))); assertEquals(0x180F, GattLogic.short(id(0x180F).uppercase()))
        assertNull(GattLogic.short(own)); assertNull(GattLogic.short("180f"))
        assertEquals("Bateria", GattLogic.serviceName(id(0x180F)))
        assertEquals("Teclado/mouse (HID)", GattLogic.serviceName(id(0x1812)))
        assertEquals("Serviço padrão 0x18FF", GattLogic.serviceName(id(0x18FF)))
        assertEquals("Serviço próprio do fabricante", GattLogic.serviceName(own))
    }

    @Test fun oQueOAparelhoDizDeSi() {
        val r = XrayReport(
            "Óculos", "AA:01",
            listOf(
                GattService(id(0x1800), listOf(GattChar(id(0x2A00), GattLogic.READ, s("Ray-Ban Meta")))),
                GattService(id(0x180A), listOf(GattChar(id(0x2A29), GattLogic.READ, s("Meta\u0000")), GattChar(id(0x2A24), GattLogic.READ, s("RW4006")), GattChar(id(0x2A26), GattLogic.READ, s(" 12.0.1 ")), GattChar(id(0x2A27), GattLogic.READ, null))),
                GattService(id(0x180F), listOf(GattChar(id(0x2A19), GattLogic.READ or GattLogic.NOTIFY, byteArrayOf(87)))),
                GattService(own, listOf(GattChar(own, GattLogic.WRITE or GattLogic.NOTIFY), GattChar(own, GattLogic.WRITE_NO_RESPONSE), GattChar(own, GattLogic.INDICATE))),
            ),
        )
        assertEquals(listOf("Nome no ar" to "Ray-Ban Meta", "Fabricante" to "Meta", "Modelo" to "RW4006", "Versão do programa" to "12.0.1", "Bateria" to "87%"), GattLogic.facts(r))
        assertEquals(Triple(6, 2, 3), GattLogic.exposure(r))
        assertEquals(1, GattLogic.vendorServices(r))
        assertFalse(GattLogic.actsAsKeyboard(r)); assertFalse(GattLogic.hasFirmwareUpdate(r))
    }

    @Test fun tecladoAtualizacaoEValoresEstranhos() {
        val r = XrayReport("Controle", "AA:02", listOf(GattService(id(0x1812), emptyList()), GattService(id(0xFE59), emptyList()), GattService(id(0x180F), listOf(GattChar(id(0x2A19), GattLogic.READ, byteArrayOf(-1))))))
        assertTrue(GattLogic.actsAsKeyboard(r)); assertTrue(GattLogic.hasFirmwareUpdate(r))
        // bateria 255 (sem leitura) não vira "255%"; aparelho que não respondeu nada não quebra
        assertTrue(GattLogic.facts(r).isEmpty())
        val empty = XrayReport("Fone", "AA:03", emptyList(), "não respondeu")
        assertTrue(GattLogic.facts(empty).isEmpty()); assertEquals(Triple(0, 0, 0), GattLogic.exposure(empty))
    }
}
