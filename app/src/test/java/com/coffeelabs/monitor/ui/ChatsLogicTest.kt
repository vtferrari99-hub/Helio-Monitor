package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.ChatsLogic.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatsLogicTest {

    private val items = listOf(
        Item("chat:geral", "Geral"), Item("chat:firewall", "Firewall"), Item("chat:wallet", "Wallet"),
        Item("chat:casa", "Casa"), Item("chat:acme", "API"), Item("chat:btc", "BTC"), Item("chat:storm", "Storm"),
        Item("chat:pesquisas", "Pesquisas"), Item("vault", "Gavetas"),
    )

    @Test fun todoChatTemImagem() {
        assertEquals("shield", ChatsLogic.art(Item("chat:firewall", "Firewall")).icon)
        assertEquals("lock", ChatsLogic.art(Item("vault", "Gavetas")).icon)
        // seus chats: a inicial sobre uma cor tirada do nome (sempre a mesma)
        val casa = ChatsLogic.art(Item("chat:x1", "Casa"))
        assertNull(casa.icon)
        assertEquals("C", casa.initial)
        assertEquals(casa, ChatsLogic.art(Item("chat:x2", "casa ")).copy(initial = "C"))
        assertEquals("?", ChatsLogic.initial("  !! "))
        assertEquals("9", ChatsLogic.initial("9 de julho"))
    }

    @Test fun osCincoMaisUsadosSobem() {
        val uses = mapOf("chat:btc" to 12, "chat:casa" to 9, "chat:geral" to 9, "chat:storm" to 3)
        val (top, rest) = ChatsLogic.split(items, uses)
        assertEquals(listOf("BTC", "Geral", "Casa", "Storm", "Firewall"), top.map { it.name }) // empate: ordem da lista
        assertEquals(listOf("Wallet", "API", "Pesquisas", "Gavetas"), rest.map { it.name })
        // sem uso nenhum: os cinco primeiros da lista
        assertEquals(items.take(5), ChatsLogic.split(items, emptyMap()).first)
    }

    @Test fun busca() {
        val (top, rest) = ChatsLogic.split(items, emptyMap(), "pesq")
        assertEquals(listOf("Pesquisas"), top.map { it.name })
        assertTrue(rest.isEmpty())
        // sem acento e sem maiúscula
        val (t2, _) = ChatsLogic.split(listOf(Item("chat:a", "Segurança")), emptyMap(), "SEGURANCA")
        assertEquals(1, t2.size)
    }

    @Test fun tamanhoPelaPosicao() {
        assertEquals(ChatsLogic.Size.HERO, ChatsLogic.size(0))
        assertTrue(ChatsLogic.size(0).fullWidth)
        assertEquals(ChatsLogic.Size.BIG, ChatsLogic.size(2))
        assertEquals(ChatsLogic.Size.MEDIUM, ChatsLogic.size(4))
        assertTrue(ChatsLogic.size(0).heightDp > ChatsLogic.size(1).heightDp && ChatsLogic.size(1).heightDp > ChatsLogic.size(3).heightDp)
        assertEquals("1 uso esta semana", ChatsLogic.usesText(1))
        assertEquals("ainda não usado", ChatsLogic.usesText(0))
    }

    @Test fun contagemDaSemana() {
        var d = emptyMap<Long, Int>()
        d = ChatsLogic.record(d, 100)
        d = ChatsLogic.record(d, 100)
        d = ChatsLogic.record(d, 103)
        assertEquals(3, ChatsLogic.week(d, 103))
        // depois de uma semana o que é velho some
        assertEquals(1, ChatsLogic.week(d, 109))
        assertEquals(mapOf(110L to 1), ChatsLogic.record(d, 110))
        // guardar e ler de volta
        assertEquals(d, ChatsLogic.decode(ChatsLogic.encode(d)))
        assertEquals(emptyMap<Long, Int>(), ChatsLogic.decode("lixo,1:x,:3"))
        assertNotNull(ChatsLogic.decode(null))
    }

    @Test fun cascata() {
        assertEquals(0f, ChatsLogic.stagger(0f, 0))
        assertEquals(1f, ChatsLogic.stagger(1f, 10))
        assertTrue(ChatsLogic.stagger(0.5f, 0) > ChatsLogic.stagger(0.5f, 8))
    }

    @Test fun aberturaNuncaPassaDoPonto() {
        // a mola da 1.81.0 passava de 0 e de 1: nada pode sair negativo nem crescer além do fim
        listOf(-0.3f, -0.01f, 0f, 0.4f, 1f, 1.02f, 1.3f, Float.NaN).forEach { p ->
            val f = ChatsLogic.frame(p)
            assertTrue("canto $p", f.cornerDp >= 0f && f.cornerDp <= 30f)
            assertTrue("sombra $p", f.shadowDp >= 0f && f.shadowDp <= 18f)
            assertTrue("escala $p", f.scale in 0.86f..1f)
            assertTrue("véu $p", f.scrim in 0f..0.35f)
            assertTrue("desliza $p", f.shift in 0f..1f)
        }
        assertEquals(false, ChatsLogic.frame(-0.02f).shown)
        assertEquals(true, ChatsLogic.frame(0.5f).shown)
        assertEquals(0f, ChatsLogic.stagger(-0.2f, 0))
        assertTrue(ChatsLogic.OPEN_MS in 200..500 && ChatsLogic.CLOSE_MS <= ChatsLogic.OPEN_MS)
    }

    @Test fun listaSimples() {
        // sem uso na semana: nada em "mais usados", o resto na ordem da lista, o Hélio fixo em cima
        val vazio = ChatsLogic.lanes(items, emptyMap())
        assertEquals("chat:geral", vazio.helio?.key)
        assertTrue(vazio.top.isEmpty())
        assertEquals(items.drop(1), vazio.rest)
        // com uso: o Hélio fica fora da contagem, os usados sobem (empate na ordem da lista), o resto mantém a ordem
        val uses = mapOf("chat:geral" to 50, "chat:btc" to 9, "vault" to 4, "chat:wallet" to 4)
        val l = ChatsLogic.lanes(items, uses)
        assertEquals(listOf("chat:btc", "chat:wallet", "vault"), l.top.map { it.key })
        assertEquals(listOf("chat:firewall", "chat:casa", "chat:acme", "chat:storm", "chat:pesquisas"), l.rest.map { it.key })
        // no máximo 5 em "mais usados"
        assertEquals(ChatsLogic.TOP, ChatsLogic.lanes(items, items.associate { it.key to 1 }).top.size)
        // a busca vale para o Hélio também
        val b = ChatsLogic.lanes(items, uses, "pesq")
        assertNull(b.helio)
        assertEquals(listOf("chat:pesquisas"), b.rest.map { it.key })
        assertNotNull(ChatsLogic.lanes(items, uses, "GERAL").helio)
        assertTrue(ChatsLogic.lanes(items, uses, "nada disso").isEmpty)
    }

    @Test fun resumoNoEditar() {
        assertEquals("Sem memória fixa: começa limpo", ChatsLogic.aboutLine("geral", "", 3))
        assertEquals("Ainda sem lembranças", ChatsLogic.aboutLine("x", " ", 0))
        assertEquals("Lembra de 1 coisa", ChatsLogic.aboutLine("x", "", 1))
        assertEquals("Lembra de 4 coisas", ChatsLogic.aboutLine("x", "", 4))
        assertEquals("Contas da casa", ChatsLogic.aboutLine("x", "Contas da casa", 4))
        assertNotNull(ChatsLogic.tabLine("vault"))
        assertNull(ChatsLogic.tabLine("chat:x"))
    }
}
