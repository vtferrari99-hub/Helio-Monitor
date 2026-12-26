package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FwMovesTest {
    @Test fun contaBloqueioELiberacaoSemMostrarNumero() {
        var s: String? = null
        repeat(3) { s = FwMoves.bump(s, "a.insta") }
        s = FwMoves.bump(s, "b.tiktok")
        assertEquals(listOf("a.insta", "b.tiktok"), FwMoves.top(s))
        assertEquals(3, FwMoves.decode(s)["a.insta"])
    }

    @Test fun topDezEmpateSaiPorNome() {
        var s: String? = null
        for (i in 1..12) s = FwMoves.bump(s, "app.$i")
        s = FwMoves.bump(s, "app.zz")
        s = FwMoves.bump(s, "app.zz")
        val top = FwMoves.top(s)
        assertEquals(10, top.size)
        assertEquals("app.zz", top.first())
        assertEquals(listOf("app.1", "app.10", "app.11", "app.12"), top.drop(1).take(4))
    }

    @Test fun linhaEstragadaEIgnorada() {
        val s = "a.insta\t2\nlixo\nb.tiktok\tnaoeumnumero\n\t5\nc.banco\t1"
        assertEquals(listOf("a.insta", "c.banco"), FwMoves.top(s))
    }

    @Test fun guardaSoOsMaisMexidos() {
        var s: String? = null
        for (i in 1..(FwMoves.KEEP + 5)) s = FwMoves.bump(s, "p.$i")
        assertEquals(FwMoves.KEEP, FwMoves.decode(s).size)
    }
}
