package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatsSkillTest {
    private var book = ChatBook.fresh()
    private var locked = false
    private fun access() = RoomsAccess(book = { book }, apply = { book = it }, locked = locked, lock = { locked = true })
    /** Faz o pedido e, como o app, entra no chat que a resposta mandar. */
    private fun ask(s: String): Reply {
        assertTrue(s, ChatsSkill.matches(s))
        val r = ChatsSkill.answer(s, access())
        assertNotNull(s, r)
        r!!.room?.let { book = book.open(it) }
        return r
    }

    @Test fun listaEAbre() {
        val r = ask("chats")
        assertEquals(13, r.card!!.rows.size)
        assertEquals("casa", ask("abrir chat casa").room)
        assertEquals("casa", book.room.id)
        assertEquals("seguranca", ask("ir para o chat da Segurança").room)
        assertEquals("storm", ask("chat storm").room)
        assertNull(ask("abrir chat storm").room) // já está nele
        assertNull(ask("abrir chat inexistente").room)
        assertEquals("geral", ask("voltar para o chat geral").room)
    }

    @Test fun criaEApagaComConfirmacao() {
        assertEquals("trabalho", ask("novo chat Trabalho").room)
        assertEquals("Trabalho", book.room.name)
        assertNull(ask("novo chat").room)
        val pede = ask("apagar chat trabalho")
        assertEquals("confirmar apagar chat Trabalho", pede.actions.single().query)
        assertEquals(14, book.rooms.size)
        assertEquals("geral", ask(pede.actions.single().query!!).room)
        assertEquals(13, book.rooms.size)
        assertTrue("Geral" in ask("apagar chat geral").text)
        assertTrue("fixo" in ask("apagar chat manual").text)
        // os chats fixos não se apagam (nem com o "confirmar")
        for (n in listOf("wallet", "usbc")) {
            assertTrue(n, "fixo" in ask("apagar chat $n").text)
            assertTrue(n, "fixo" in ask("confirmar apagar chat $n").text)
        }
        assertEquals(13, book.rooms.size)
    }

    @Test fun renomeia() {
        ask("criar um chat chamado Carro")
        ask("renomear chat para Garagem e carro")
        assertEquals("Garagem e carro", book.room.name)
    }

    @Test fun lembraListaEEsquece() {
        assertTrue("Geral" in ask("lembre que o portão abre com o controle azul").text) // no Geral não guarda
        ask("abrir chat casa")
        ask("Lembre que o portão abre com o controle azul")
        ask("anote: o técnico vem na terça")
        ask("hélio, guarde que a TV da sala é o aparelho 6")
        assertEquals(listOf("o portão abre com o controle azul", "o técnico vem na terça", "a TV da sala é o aparelho 6"), book.room.facts)
        assertEquals(3, ask("o que você lembra neste chat?").card!!.rows.size)
        ask("esqueça a 2")
        assertEquals(2, book.room.facts.size)
        ask("apagar lembrança 1")
        assertEquals(listOf("a TV da sala é o aparelho 6"), book.room.facts)
        val pede = ask("esquecer tudo deste chat")
        assertEquals(1, book.room.facts.size)
        ask(pede.actions.single().query!!)
        assertTrue(book.room.facts.isEmpty())
    }

    @Test fun lembrancaRespondePerguntaSoNoChatDela() {
        ask("abrir chat casa")
        ask("lembre que a senha do portão está com o Carlos")
        assertTrue("Carlos" in ChatsSkill.recall("com quem está a senha do portão?", access())!!.text)
        ask("abrir chat storm")
        assertNull(ChatsSkill.recall("com quem está a senha do portão?", access()))
    }

    @Test fun trancadoNaoMostraNada() {
        ask("abrir chat casa")
        ask("lembre que a senha do portão está com o Carlos")
        val t = ask("trancar memórias")
        assertTrue(locked)
        assertEquals(ChatAction.Kind.MEM_UNLOCK, t.actions.single().kind)
        for (s in listOf("chats", "abrir chat casa", "o que você lembra neste chat?", "lembre que amanhã tem feira", "destrancar memórias")) {
            val r = ask(s)
            assertEquals(s, ChatAction.Kind.MEM_UNLOCK, r.actions.single().kind)
            assertFalse(s, "Carlos" in r.text)
        }
        assertNull(ChatsSkill.recall("com quem está a senha do portão?", access()))
    }

    @Test fun naoRoubaOutrasFrases() {
        for (s in listOf("limpar conversa", "apagar chat", "limpar chat", "abrir whatsapp", "o que você lembra?", "esqueça a senha do wifi", "lembra de mim?", "tirar 9 do wifi",
            "aprenda: senha do wifi = atrás do roteador", "apagar 2", "quem está no wifi", "abrir camera", "nova conversa"))
            assertFalse(s, ChatsSkill.matches(s))
        // "chat gpt é bom?" parece "chat <nome>", mas não existe esse chat: não é comigo
        assertNull(ChatsSkill.answer("chat gpt é bom?", access()))
    }
}
