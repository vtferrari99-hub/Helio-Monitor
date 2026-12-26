package com.coffeelabs.monitor.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.37.0: seletor de fundo (original ou espaço). */
class BackdropTest {

    @Test fun leOFundoGuardado() {
        assertEquals(Backdrop.ORIGINAL, Backdrop.of("original"))
        assertEquals(Backdrop.SPACE, Backdrop.of("espaco"))
        // nada guardado ou valor estranho: vale o espaço
        assertEquals(Backdrop.SPACE, Backdrop.of(null))
        assertEquals(Backdrop.SPACE, Backdrop.of("outro"))
        Backdrop.values().forEach { assertEquals(it, Backdrop.of(it.id)) }
    }

    @Test fun espacoSoApareceANoite() {
        // noite, sem cenário próprio: aparece inteiro
        assertEquals(1f, Backdrop.mix(on = 1f, darkness = 1f, dusk = 0f, special = 0f, alarm = false), 0.0001f)
        // escolheu o original: nunca aparece
        assertEquals(0f, Backdrop.mix(on = 0f, darkness = 1f, dusk = 0f, special = 0f, alarm = false), 0.0001f)
        // tema claro e anoitecer têm o céu deles
        assertEquals(0f, Backdrop.mix(on = 1f, darkness = 0f, dusk = 0f, special = 0f, alarm = false), 0.0001f)
        assertEquals(0f, Backdrop.mix(on = 1f, darkness = 1f, dusk = 1f, special = 0f, alarm = false), 0.0001f)
        // Firewall, Storage, Storm e Wallet mantêm o cenário próprio
        assertEquals(0f, Backdrop.mix(on = 1f, darkness = 1f, dusk = 0f, special = 1f, alarm = false), 0.0001f)
        // em alerta o vermelho vence
        assertEquals(0f, Backdrop.mix(on = 1f, darkness = 1f, dusk = 0f, special = 0f, alarm = true), 0.0001f)
        // no meio de uma troca de tema, aparece em parte e nunca passa de 1
        assertEquals(0.5f, Backdrop.mix(on = 1f, darkness = 0.5f, dusk = 0f, special = 0f, alarm = false), 0.0001f)
        assertEquals(1f, Backdrop.mix(on = 3f, darkness = 1f, dusk = 0f, special = 0f, alarm = false), 0.0001f)
    }
}
