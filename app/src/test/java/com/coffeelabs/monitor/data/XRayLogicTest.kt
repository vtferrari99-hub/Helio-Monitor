package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XRayLogicTest {
    private fun run(): XRayLogic.Run {
        var r = XRayLogic.Run("com.instagram.android", "Instagram", 0, XRayLogic.DURATION_MS, prevBg = false, hits = emptyMap())
        repeat(21) { r = XRayLogic.add(r, "graph.instagram.com") }
        repeat(12) { r = XRayLogic.add(r, "157.240.1.1") }
        repeat(8) { r = XRayLogic.add(r, "mtalk.google.com") }
        r = XRayLogic.add(r, "185.1.2.3")
        return r
    }

    @Test fun contaEResume() {
        val r = run()
        assertEquals(42, r.tries)
        assertEquals(1, r.unknown)
        assertEquals(listOf("graph.instagram.com", "157.240.1.1", "mtalk.google.com", "185.1.2.3"), r.dests().map { it.host })
        val s = XRayLogic.summary(r)
        assertTrue(s, s.startsWith("Em 30 min fora da tela, o Instagram tentou sair 42 vez(es), para 4 destino(s). Quase tudo é de Meta e Google; 1 eu não reconheci."))
        assertEquals(50, XRayLogic.progress(r, 15 * 60_000L))
        assertEquals(15, XRayLogic.minutesLeft(r, 15 * 60_000L))
    }

    @Test fun guardaEVolta() {
        val r = run().copy(done = true)
        assertEquals(r, XRayLogic.decode(XRayLogic.encode(r)))
        assertEquals(null, XRayLogic.decode("lixo"))
    }
}
