package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbLogicTest {
    private val L = UsbLogic
    private fun i(cls: Int, sub: Int = 0, proto: Int = 0) = UsbLogic.Iface(cls, sub, proto)

    @Test fun tipoPeloQueAsInterfacesDizem() {
        assertEquals(UsbLogic.Kind.STORAGE, L.kindOf(listOf(i(8, 6, 80))))
        assertEquals(UsbLogic.Kind.KEYBOARD, L.kindOf(listOf(i(3, 1, 1))))
        assertEquals(UsbLogic.Kind.POINTER, L.kindOf(listOf(i(3, 1, 2))))
        // pen drive que também se apresenta como teclado (o golpe do cabo): teclado ganha
        assertEquals(UsbLogic.Kind.KEYBOARD, L.kindOf(listOf(i(8, 6, 80), i(3, 0, 0))))
        assertEquals(UsbLogic.Kind.AUDIO, L.kindOf(listOf(i(1, 1), i(1, 2))))
        assertEquals(UsbLogic.Kind.NETWORK, L.kindOf(listOf(i(0xE0, 1, 3), i(10))))
        assertEquals(UsbLogic.Kind.NETWORK, L.kindOf(listOf(i(2, 13), i(10))))
        assertEquals(UsbLogic.Kind.SERIAL, L.kindOf(listOf(i(2, 2, 1), i(10))))
        assertEquals(UsbLogic.Kind.OTHER, L.kindOf(listOf(i(0xFF, 0xFF, 0xFF))))
        assertEquals(UsbLogic.Kind.OTHER, L.kindOf(emptyList()))
    }

    @Test fun chaveComNumeroDeSerieQuandoTem() {
        assertEquals("usb:0781:5581", L.deviceKey(0x0781, 0x5581, null))
        assertEquals("usb:0781:5581:4C530001", L.deviceKey(0x0781, 0x5581, " 4C530001 "))
        // série curta ou com lixo não vira chave
        assertEquals("usb:0781:5581", L.deviceKey(0x0781, 0x5581, "x"))
        assertEquals("Pelo número de série", L.howDevice("4C530001"))
        assertEquals("Pelo modelo (sem número de série)", L.howDevice(null))
        assertEquals("SanDisk Ultra", L.deviceName("Ultra", "SanDisk", UsbLogic.Kind.STORAGE))
        assertEquals("SanDisk Ultra", L.deviceName("SanDisk Ultra", "SanDisk", UsbLogic.Kind.STORAGE))
        assertEquals("Teclado", L.deviceName(null, null, UsbLogic.Kind.KEYBOARD))
    }

    @Test fun potenciaDoCarregadorEPalpitePeloLugar() {
        assertEquals(25, L.watts(2_770_000, 9_000_000))
        assertEquals(10, L.watts(2_000_000, 0)) // sem tensão: 5 V
        assertNull(L.watts(0, 9_000_000))
        assertNull(L.watts(500_000_000, 20_000_000)) // fora do razoável
        // 24 W e 26 W (o mesmo carregador lido duas vezes) caem na mesma faixa; 5 W e 7 W também
        assertEquals(L.wattBand(24), L.wattBand(26))
        assertEquals(L.wattBand(5), L.wattBand(7))
        assertNotEquals(L.wattBand(10), L.wattBand(25))
        // o mesmo carregador em casa = a mesma chave; em outro lugar, outra
        assertEquals(L.chargerKey(25, "Casa-5G"), L.chargerKey(24, "Casa-5G"))
        assertNotEquals(L.chargerKey(25, "Casa-5G"), L.chargerKey(25, "Escritorio"))
        assertNotEquals(L.chargerKey(null, "Casa-5G", wireless = true), L.chargerKey(null, "Casa-5G"))
        // a chave não leva o nome da rede, só um código
        assertFalse(L.chargerKey(25, "Casa-5G").contains("Casa"))
        assertEquals("Carregador de ~25 W", L.chargerName(25, false))
        assertEquals("~25 W em Wi-Fi Casa", L.howCharger(25, "Wi-Fi Casa", false))
    }

    @Test fun umCardPorAparelho() {
        val s = UsbLogic.Sighting("usb:1:2", "Pen", UsbLogic.Kind.STORAGE, true, "Pelo modelo", "porta USB-C")
        val (a, new1) = L.record(emptyList(), s, 1_000L)
        assertTrue(new1)
        assertEquals(1, a.single().count)
        // o cabo mexeu (o Android avisou de novo em segundos): não conta outra vez
        val (b, new2) = L.record(a, s, 20_000L)
        assertFalse(new2)
        assertEquals(1, b.single().count)
        assertEquals(20_000L, b.single().last)
        // plugou de novo depois: soma 1, sem card novo
        val (c, _) = L.record(b, s, 20_000L + UsbLogic.SAME_PLUG_MS)
        assertEquals(1, c.size)
        assertEquals(2, c.single().count)
        assertEquals(1_000L, c.single().first)
    }

    @Test fun limiteGuardaOsDaListaDeConfianca() {
        var list = emptyList<UsbLogic.Seen>()
        repeat(UsbLogic.MAX_SEEN) { n -> list = L.record(list, UsbLogic.Sighting("k$n", "A$n", UsbLogic.Kind.OTHER, true, "", ""), n.toLong()).first }
        list = L.trust(list, "k0", true)
        list = L.record(list, UsbLogic.Sighting("novo", "Novo", UsbLogic.Kind.OTHER, true, "", ""), 999L).first
        assertEquals(UsbLogic.MAX_SEEN, list.size)
        assertTrue(list.any { it.key == "k0" }) // o mais antigo, mas na sua lista: fica
        assertFalse(list.any { it.key == "k1" }) // o mais antigo fora da lista sai
        assertTrue(list.any { it.key == "novo" })
    }

    @Test fun nomeConfiancaEEsquecer() {
        val s = UsbLogic.Sighting("chg:25:abc", "Carregador de ~25 W", UsbLogic.Kind.CHARGER, false, "~25 W em Wi-Fi Casa", "Wi-Fi Casa")
        var list = L.record(emptyList(), s, 1L).first
        assertTrue(L.needsName(list.single()))
        list = L.rename(list, "chg:25:abc", "  Carregador   de casa ")
        assertEquals("Carregador de casa", list.single().name)
        assertFalse(L.needsName(list.single()))
        assertEquals(list, L.rename(list, "chg:25:abc", "x")) // curto demais: não muda
        assertEquals("Novo", L.badge(list.single()))
        list = L.trust(list, "chg:25:abc", true)
        assertEquals("Na sua lista", L.badge(list.single()))
        assertEquals(UsbLogic.Level.OK, L.level(list.single()))
        assertTrue(L.forget(list, "chg:25:abc").isEmpty())
        // aparelho que se identifica nunca pede nome
        assertFalse(L.needsName(L.record(emptyList(), UsbLogic.Sighting("usb:1:2", "Pen", UsbLogic.Kind.STORAGE, true, "", ""), 1L).first.single()))
    }

    @Test fun tecladoForaDaListaEhVermelho() {
        val k = L.record(emptyList(), UsbLogic.Sighting("usb:9:9", "Teclado", UsbLogic.Kind.KEYBOARD, false, "", ""), 1L).first.single()
        assertEquals(UsbLogic.Level.BAD, L.level(k))
        assertEquals("Teclado estranho", L.badge(k))
        assertEquals(UsbLogic.Level.OK, L.level(k.copy(trusted = true)))
    }

    @Test fun soTecladoFisicoPeloCaboConta() {
        // teclado USB-C de verdade
        assertTrue(L.cableKeyboard(virtual = false, external = true, alphabetic = true, msSinceBluetooth = null, sameNameOnBluetooth = false))
        // aparelhos virtuais (o sistema, a acessibilidade, o teclado de tela por trás) não contam
        assertFalse(L.cableKeyboard(virtual = true, external = false, alphabetic = true, msSinceBluetooth = null, sameNameOnBluetooth = false))
        // teclado de dentro do celular (botões, tampa) não conta
        assertFalse(L.cableKeyboard(virtual = false, external = false, alphabetic = false, msSinceBluetooth = null, sameNameOnBluetooth = false))
        // controle de mídia ou mouse (sem letras) não conta
        assertFalse(L.cableKeyboard(virtual = false, external = true, alphabetic = false, msSinceBluetooth = null, sameNameOnBluetooth = false))
        // teclado Bluetooth: acabou de conectar ou tem o nome de um aparelho Bluetooth ligado
        assertFalse(L.cableKeyboard(virtual = false, external = true, alphabetic = true, msSinceBluetooth = 3_000L, sameNameOnBluetooth = false))
        assertFalse(L.cableKeyboard(virtual = false, external = true, alphabetic = true, msSinceBluetooth = 600_000L, sameNameOnBluetooth = true))
        assertTrue(L.cableKeyboard(virtual = false, external = true, alphabetic = true, msSinceBluetooth = 600_000L, sameNameOnBluetooth = false))
    }

    @Test fun modoDoCabo() {
        val pc = L.cable { it in setOf("connected", "mtp") }
        assertEquals(UsbLogic.Mode.FILES, L.mode(pc, powered = true))
        assertTrue(L.dataOpen(pc))
        val charge = L.cable { it == "connected" }
        assertEquals(UsbLogic.Mode.CHARGE, L.mode(charge, powered = true))
        assertFalse(L.dataOpen(charge))
        assertTrue(L.dataOpen(L.cable { it in setOf("connected", "adb") }))
        assertEquals(UsbLogic.Mode.ACCESSORY, L.mode(L.cable { it in setOf("connected", "accessory") }, powered = true))
        assertEquals(UsbLogic.Mode.TETHER, L.mode(L.cable { it in setOf("connected", "rndis") }, powered = true))
        // carregador comum: o cabo não "conecta" (ninguém conversa do outro lado)
        assertEquals(UsbLogic.Mode.CHARGE, L.mode(L.cable { false }, powered = true))
        assertEquals(UsbLogic.Mode.NONE, L.mode(null, powered = false))
        assertFalse(L.dataOpen(L.cable { it == "mtp" })) // sem "connected": nada do outro lado
    }

    @Test fun travaVoltaSozinhaEm10Minutos() {
        val off = UsbLogic.Lock(on = false, offAt = 1_000L, blocker = false, blockerAt = 0L)
        assertFalse(L.relockDue(off, 1_000L + UsbLogic.RELOCK_MS - 1))
        assertTrue(L.relockDue(off, 1_000L + UsbLogic.RELOCK_MS))
        assertEquals(10, L.minutesLeft(off, 1_000L))
        assertEquals(1, L.minutesLeft(off, 1_000L + UsbLogic.RELOCK_MS - 5_000L))
        // nunca ligada (de fábrica): não religa sozinha
        assertFalse(L.relockDue(UsbLogic.Lock(false, 0L, null, 0L), 99_999_999L))
        assertFalse(L.relockDue(off.copy(on = true, offAt = 0L), 99_999_999L))
    }

    @Test fun conferenciasEViolacao() {
        val on = UsbLogic.Lock(on = true, offAt = 0L, blocker = true, blockerAt = 1L)
        val c = L.checks(on, adb = false, adbWifi = false, touchOn = true, now = 0L)
        assertEquals(listOf(true, true, true), c.map { it.ok })
        assertEquals("tranca a tela", c.last().value)
        assertEquals("só avisa (Hélio Toque desligado)", L.checks(on, false, false, touchOn = false, now = 0L).last().value)
        assertNull(L.checks(on.copy(blocker = null), false, false, true, 0L).first().ok)
        assertTrue(L.checks(on, false, adbWifi = true, touchOn = true, now = 0L).any { it.label == "Depuração sem fio" && it.ok == false })
        assertNull(L.violation(on, adb = false, adbWifi = false))
        assertEquals("A depuração USB foi ligada com a trava ligada.", L.violation(on, adb = true, adbWifi = false))
        assertNull(L.violation(on.copy(on = false), adb = true, adbWifi = true)) // trava desligada: sem alerta
    }

    @Test fun alertasDe7Dias() {
        val day = 24 * 3_600_000L
        val ev = listOf(
            UsbLogic.Event(0L, "a", "velho", "", UsbLogic.Level.WARN),
            UsbLogic.Event(6 * day, "b", "novo", "", UsbLogic.Level.BAD),
        )
        val kept = L.keepEvents(ev, 7 * day + 1)
        assertEquals(listOf("novo"), kept.map { it.title })
        assertEquals("ontem", L.ago(0L, 30 * 3_600_000L))
        assertEquals("há 5 min", L.ago(0L, 5 * 60_000L))
        assertEquals("1 vez", L.times(1))
        assertEquals("3 vezes", L.times(3))
    }

    @Test fun gravaELeDeVolta() {
        val seen = L.trust(
            L.rename(L.record(emptyList(), UsbLogic.Sighting("chg:25:abc", "Carregador de ~25 W", UsbLogic.Kind.CHARGER, false, "~25 W em Wi-Fi Casa", "Wi-Fi Casa"), 5L).first, "chg:25:abc", "Carregador de casa"),
            "chg:25:abc", true,
        )
        val ev = listOf(UsbLogic.Event(9L, "usb:9:9", "Teclado estranho no cabo", "Tela trancada", UsbLogic.Level.BAD))
        val (s2, e2) = L.decode(L.encode(seen, ev))
        assertEquals(seen, s2)
        assertEquals(ev, e2)
        // arquivo estragado: lista vazia, sem quebrar
        assertTrue(L.decode("{lixo").first.isEmpty())
    }
}
