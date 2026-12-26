package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.UsbLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbSkillTest {
    private var lock = UsbLogic.Lock(on = false, offAt = 0L, blocker = null, blockerAt = 0L)
    private var plugged = listOf<Pair<String, String>>()
    private var seen = listOf<UsbLogic.Seen>()
    private var events = listOf<UsbLogic.Event>()
    private val access = UsbAccess(
        lock = { lock },
        checks = { UsbLogic.checks(lock, adb = false, adbWifi = false, touchOn = true, now = 0L) },
        plugged = { plugged },
        seen = { seen },
        events = { events },
    )

    private fun ask(s: String, inRoom: Boolean = false): Reply? = UsbSkill.answer(s, inRoom, access)

    @Test fun abreOChatDeQualquerLugar() {
        listOf("usbc", "USBc", "usb-c", "abrir usbc", "chat usbc", "porta usb", "abrir o chat usbc").forEach {
            val r = ask(it)
            assertNotNull(it, r)
            assertEquals(it, "usbc", r!!.room)
        }
        // já dentro do USBc: mostra a trava, sem trocar de chat
        assertNull(ask("usbc", inRoom = true)!!.room)
    }

    @Test fun ligarEDesligarATravaPedemADigital() {
        listOf("ligar trava usb", "Hélio, liga a trava usb", "ativar a trava do usb", "religar trava usbc").forEach {
            assertEquals(it, "USB_LOCK", ask(it)!!.autoTouch)
        }
        listOf("desligar trava usb", "pausar a trava usb", "desativa a trava usb-c").forEach {
            assertEquals(it, "USB_UNLOCK", ask(it)!!.autoTouch)
        }
        // dentro do chat, "ligar a trava" já basta; fora dele, não (o pânico é outra coisa)
        assertEquals("USB_LOCK", ask("ligar a trava", inRoom = true)!!.autoTouch)
        assertEquals("USB_UNLOCK", ask("desligar a trava", inRoom = true)!!.autoTouch)
        assertNull(ask("ligar a trava"))
    }

    @Test fun oPanicoNuncaCaiAqui() {
        listOf("trava", "modo trava", "travar o celular", "trava tudo", "fui invadido").forEach {
            assertNull(it, ask(it))
            assertNull(it, ask(it, inRoom = true))
        }
    }

    @Test fun estadoDaTrava() {
        lock = UsbLogic.Lock(on = true, offAt = 0L, blocker = true, blockerAt = 1L)
        val on = ask("trava usb")!!
        assertTrue(on.text.startsWith("Trava USB ligada"))
        assertEquals("Trava USB", on.card!!.title)
        assertEquals(Tone.GOOD, on.card!!.tone)
        assertEquals("desligar trava usb", on.actions.single().query)
        lock = UsbLogic.Lock(on = false, offAt = 0L, blocker = null, blockerAt = 0L)
        val off = ask("como está a trava usb?")!!
        assertTrue(off.text.startsWith("Trava USB desligada"))
        assertEquals("ligar trava usb", off.actions.single().query)
    }

    @Test fun oQueEstaPlugado() {
        assertEquals("Porta livre: nada plugado agora.", ask("o que está plugado?")!!.text)
        plugged = listOf("Pen drive SanDisk Ultra" to "Diz ser: armazenamento")
        val r = ask("o que tá conectado na porta?")!!
        assertEquals("Na porta agora: Pen drive SanDisk Ultra.", r.text)
        assertEquals("Plugado agora", r.card!!.title)
        assertNotNull(ask("plugado", inRoom = true))
        assertNull(ask("plugado")) // fora do chat, a palavra solta não é daqui
    }

    @Test fun umCardPorAparelhoEAlertasAParte() {
        assertTrue(ask("histórico usb")!!.text.startsWith("Nada passou pela porta"))
        seen = listOf(
            UsbLogic.Seen("chg:25:a", "Carregador de casa", UsbLogic.Kind.CHARGER, false, "~25 W", "Wi-Fi Casa", 12, 1L, 2L, trusted = true, named = true),
            UsbLogic.Seen("usb:1:2", "Pen drive", UsbLogic.Kind.STORAGE, true, "Pelo modelo", "porta USB-C", 1, 1L, 2L),
        )
        val r = ask("aparelhos usb")!!
        assertEquals(2, r.card!!.rows.size)
        assertTrue(r.card!!.rows.first().second.startsWith("Na sua lista · Palpite · 12 vezes"))
        assertTrue(r.card!!.rows.last().second.startsWith("Novo · Certeza · 1 vez"))
        // alertas: só dentro do chat, e só os que não são "Plugado"
        events = listOf(
            UsbLogic.Event(System.currentTimeMillis(), "usb:9:9", "Teclado estranho no cabo: Teclado", "Tela trancada", UsbLogic.Level.BAD),
            UsbLogic.Event(System.currentTimeMillis(), "usb:1:2", "Plugado", "Diz ser: armazenamento", UsbLogic.Level.OK),
        )
        val a = ask("alertas", inRoom = true)!!
        assertEquals(1, a.card!!.rows.size)
        assertTrue(a.card!!.rows.single().first.startsWith("🚨 Teclado estranho"))
        assertNull(ask("alertas"))
        assertEquals(1, ask("alertas usb")!!.card!!.rows.size)
    }

    @Test fun confiarLevaAoCardComDigital() {
        val r = ask("confiar neste aparelho")!!
        assertTrue("digital" in r.text)
        assertEquals("usbc", r.room)
        assertNull(r.autoTouch)
    }

    @Test fun naoPegaOQueEDeOutros() {
        listOf("avisos de usb", "desligar avisos de usb", "bloqueador automático", "desligar o bloqueador automatico", "quem está no meu wifi?", "bateria", "carregando?").forEach {
            assertNull(it, ask(it))
        }
        assertFalse(UsbSkill.matches("trava", inRoom = true))
        assertTrue(UsbSkill.matches("usbc ajuda", inRoom = false))
    }
}
