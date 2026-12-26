package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Test

class ListOrderTest {
    private val keys = listOf("github", "notifs", "vault", "chat:geral", "chat:pesquisas")

    @Test fun semOrdemSalvaFicaComoSempre() {
        assertEquals(keys, ListOrder.sorted(keys, emptyList()))
    }

    @Test fun ordemSalvaPrimeiroEChatNovoNoFim() {
        val saved = listOf("chat:pesquisas", "vault", "chat:apagado")
        assertEquals(listOf("chat:pesquisas", "vault", "github", "notifs", "chat:geral"), ListOrder.sorted(keys, saved))
    }

    @Test fun sobeEDesceSemPassarDasPontas() {
        assertEquals(listOf("notifs", "github", "vault", "chat:geral", "chat:pesquisas"), ListOrder.moved(keys, "notifs", -1))
        assertEquals(keys, ListOrder.moved(keys, "github", -1))
        assertEquals(keys, ListOrder.moved(keys, "chat:pesquisas", 1))
        assertEquals(listOf("github", "notifs", "chat:geral", "vault", "chat:pesquisas"), ListOrder.moved(keys, "vault", 1))
        assertEquals(keys, ListOrder.moved(keys, "nada", 1))
    }

    @Test fun guardaEleLeDeVolta() {
        assertEquals(keys, ListOrder.parse(ListOrder.join(keys)))
        assertEquals(listOf("a", "b"), ListOrder.parse("a\n\n b \na"))
        assertEquals(emptyList<String>(), ListOrder.parse(null))
    }
}
