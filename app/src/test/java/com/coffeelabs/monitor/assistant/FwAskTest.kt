package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FwAskTest {
    @Test fun entendeOJeitoDeFalar() {
        val k = FwAsk.Kind.BLOCK
        assertEquals(FwAsk.Ask(k, "instagram", true), FwAsk.parse("travar acesso a internet do Instagram quando em segundo plano"))
        assertEquals(FwAsk.Ask(k, "instagram", true), FwAsk.parse("travar acesso à internet do instagram quando em segudo plano"))
        assertEquals(FwAsk.Ask(k, "instagram", true, bare = true), FwAsk.parse("bloquear instagram em segundo plano"))
        assertEquals(FwAsk.Ask(k, "tiktok", true), FwAsk.parse("corta a net do tiktok quando eu não estiver usando"))
        assertEquals(FwAsk.Ask(k, "instagram", true), FwAsk.parse("instagram só com o app aberto"))
        assertEquals(FwAsk.Ask(k, "whatsapp", true), FwAsk.parse("travar internet do whatsapp quando fechado"))
        assertEquals(FwAsk.Ask(k, "facebook", true), FwAsk.parse("impedir o acesso a internet do facebook fora do app"))
        assertEquals(FwAsk.Ask(k, "kwai", false), FwAsk.parse("barrar a internet do kwai também"))
        assertEquals(FwAsk.Ask(k, "instagram", false), FwAsk.parse("bloquear instagram no firewall"))
        assertEquals(FwAsk.Ask(FwAsk.Kind.UNBLOCK, "instagram", true, bare = true), FwAsk.parse("liberar instagram em segundo plano"))
        assertEquals(FwAsk.Ask(FwAsk.Kind.UNBLOCK, "instagram", false), FwAsk.parse("destravar internet do instagram"))
        assertEquals(FwAsk.Kind.BG_LIST, FwAsk.parse("quem usa internet em segundo plano?")?.kind)
        assertEquals(FwAsk.Ask(k, "instagram", false, bare = true), FwAsk.parse("bloquear instagram", inRoom = true))
        assertNull(FwAsk.parse("bloquear instagram"))
        assertNull(FwAsk.parse("ligar internet do helio"))
        assertNull(FwAsk.parse("travar o celular"))
    }
}
