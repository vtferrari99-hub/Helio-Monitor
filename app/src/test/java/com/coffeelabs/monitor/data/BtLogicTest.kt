package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BtLogicTest {
    private val fone = BtDev("AA:BB:CC:DD:EE:01", "Fone JBL", "fone/caixa de som", bonded = true, connected = true, known = true, since = 1)
    private val note = BtDev("AA:BB:CC:DD:EE:02", "DESKTOP-X", "computador", bonded = true, connected = true, known = false, since = 2)
    private val carro = BtDev("AA:BB:CC:DD:EE:03", "Carro", "som do carro", bonded = true, connected = false, known = true)
    private val relogio = BtDev("AA:BB:CC:DD:EE:04", "Watch", "relógio/pulseira", bonded = true, connected = true, known = false, since = 3)

    @Test fun ordemConectadosEDesconhecidosPrimeiro() {
        assertEquals(listOf("DESKTOP-X", "Watch", "Fone JBL", "Carro"), BtLogic.order(listOf(carro, fone, relogio, note)).map { it.name })
    }

    @Test fun alertasDoMaisGrave() {
        val a = BtLogic.alerts(BtView(true, true, listOf(fone, note, carro, relogio), notifyOn = false))
        assertTrue(a[0].startsWith("⚠️ Computador") && "DESKTOP-X" in a[0])
        assertTrue("Watch" in a[1])
        assertTrue("desligado" in a.last())
        assertEquals(3, a.size)
        // tudo conhecido e aviso ligado: nada a apontar
        assertTrue(BtLogic.alerts(BtView(true, true, listOf(fone, carro), true)).isEmpty())
        // Bluetooth desligado: nada conectado, nada a apontar
        assertTrue(BtLogic.alerts(BtView(false, true, listOf(note), false)).isEmpty())
    }

    @Test fun muitosPareados() {
        val many = (1..15).map { BtDev("00:00:00:00:00:%02d".format(it), "A$it", "aparelho", bonded = true, connected = false, known = true) }
        assertTrue(BtLogic.alerts(BtView(true, true, many, true)).single().startsWith("Há 15"))
    }

    @Test fun enderecoCurtoEIdade() {
        assertEquals("EE:02", BtLogic.shortAddr("AA:BB:CC:DD:EE:02"))
        assertEquals("agora", BtLogic.age(1_000, 30_000))
        assertEquals("há 5 min", BtLogic.age(0 + 1, 5 * 60_000L + 1))
        assertEquals("há 2 h", BtLogic.age(1, 2 * 3_600_000L + 1))
        assertEquals("", BtLogic.age(0, 99))
    }
}
