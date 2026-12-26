package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.VpnLogic.Owner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnLogicTest {
    private val me = 10234

    @Test fun vpnDoProprioHelioFicaEmSilencio() {
        assertEquals(Owner.HELIO, VpnLogic.owner(listOf(me), me, helioFirewallUp = true))
        assertEquals(Owner.HELIO, VpnLogic.owner(listOf(me), me, helioFirewallUp = false))
        assertNull(VpnLogic.alert(Owner.HELIO, firewallWanted = true))
    }

    @Test fun vpnDeOutroAppVemSemDonoEAvisaForte() {
        // o Android esconde o dono da VPN dos outros apps: vem -1
        assertEquals(Owner.OTHER, VpnLogic.owner(listOf(-1), me, helioFirewallUp = false))
        assertEquals(Owner.OTHER, VpnLogic.owner(listOf(10555), me, helioFirewallUp = true))
        assertEquals(Owner.OTHER, VpnLogic.owner(listOf(me, -1), me, helioFirewallUp = true))
        val a = VpnLogic.alert(Owner.OTHER, firewallWanted = true)
        assertNotNull(a)
        assertTrue(a!!.strong)
        assertTrue(a.text.contains("firewall do Hélio saiu do ar"))
        assertFalse(VpnLogic.alert(Owner.OTHER, firewallWanted = false)!!.text.contains("firewall"))
    }

    @Test fun portaoTrocadoSemNadaDePeContaComoHelio() {
        // a VPN que avisou já sumiu (portão refeito) e o firewall está de pé
        assertEquals(Owner.HELIO, VpnLogic.owner(emptyList(), me, helioFirewallUp = true))
    }

    @Test fun vpnQueSumiuSemFirewallFicaComoDuvida() {
        assertEquals(Owner.UNKNOWN, VpnLogic.owner(emptyList(), me, helioFirewallUp = false))
        assertFalse(VpnLogic.alert(Owner.UNKNOWN, firewallWanted = false)!!.strong)
    }

    @Test fun soVpnDeOutroAppContaComoProtecao() {
        assertFalse(VpnLogic.foreign(listOf(me), me))
        assertFalse(VpnLogic.foreign(emptyList(), me))
        assertTrue(VpnLogic.foreign(listOf(-1), me))
    }
}
