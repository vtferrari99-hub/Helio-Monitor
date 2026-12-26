package com.coffeelabs.monitor.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.64.0: o cenário do Hélio só nas notificações tranquilas. */
class HelioCardLogicTest {

    @Test fun visualIgualAoDaTela() {
        assertEquals("dia", HelioCardLogic.look(dark = false, dusk = false, fundo = "espaco"))
        assertEquals("anoitecer", HelioCardLogic.look(dark = true, dusk = true, fundo = "original"))
        assertEquals("espaco", HelioCardLogic.look(dark = true, dusk = false, fundo = "espaco"))
        assertEquals("espaco", HelioCardLogic.look(dark = true, dusk = false, fundo = null))
        assertEquals("noite", HelioCardLogic.look(dark = true, dusk = false, fundo = "original"))
    }

    @Test fun firewallSoTranquilo() {
        assertTrue(HelioCardLogic.firewallCalm("7 apps sem internet.", total = false))
        assertTrue(HelioCardLogic.firewallCalm("1 app sem internet · 2 apps só com internet na tela.", total = false))
        assertTrue(HelioCardLogic.firewallCalm("2 apps só com internet na tela.", total = false))
        assertTrue(HelioCardLogic.firewallCalm("De prontidão: nenhum app bloqueado.", total = false))
        // bloqueio geral, avisos e o resto ficam no padrão do Android
        assertFalse(HelioCardLogic.firewallCalm("Bloqueio geral: nenhum app usa a internet. Ligações e SMS continuam.", total = true))
        assertFalse(HelioCardLogic.firewallCalm("7 apps sem internet.", total = true))
        assertFalse(HelioCardLogic.firewallCalm("⚠️ O firewall não subiu: sem VPN.", total = false))
        assertFalse(HelioCardLogic.firewallCalm("Montando o portão…", total = false))
    }

    @Test fun statusSoTudoSeguro() {
        assertTrue(HelioCardLogic.statusCalm(good = true, statusChannel = true))
        assertFalse(HelioCardLogic.statusCalm(good = false, statusChannel = true))
        assertFalse(HelioCardLogic.statusCalm(good = true, statusChannel = false))
    }
}
