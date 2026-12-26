package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compreensão aguçada (0.99.0): negação, pedido certeiro, escolher botão falando e o detalhe que falta. */
class GraspTest {

    @Test
    fun negacaoNuncaViraAcaoContraria() {
        val n = Grasp.negated("não bloqueia o WhatsApp")!!
        assertEquals("bloquear", n.verb)
        assertEquals("o whatsapp", n.rest)
        assertEquals("liberar", n.inverse)
        val r = Grasp.negationReply(n)
        assertTrue(r.text, r.text.startsWith("Combinado: não vou bloquear o whatsapp"))
        assertEquals("liberar o whatsapp", r.actions.single().query)
        assertEquals("desligar", Grasp.negated("nunca liga o bluetooth")!!.inverse)
        assertEquals("ligar", Grasp.negated("hélio não precisa desligar o firewall")!!.inverse)
        // sem contrário: só não faz
        val apagar = Grasp.negationReply(Grasp.negated("não apaga minhas fotos")!!)
        assertTrue(apagar.actions.isEmpty() && "não vou apagar" in apagar.text)
        // "não liga não" é "deixa pra lá"
        assertEquals("Combinado, não faço nada.", Grasp.negationReply(Grasp.negated("não liga não")!!).text)
        // não é pedido negado: pergunta, queixa e comandos que já têm o "não" no nome
        assertNull(Grasp.negated("não liga o bluetooth?"))
        assertNull(Grasp.negated("não consigo ligar o bluetooth"))
        assertNull(Grasp.negated("não abrir ao desbloquear"))
        assertNull(Grasp.negated("não avisar mais do login"))
        assertNull(Grasp.negated("bloqueia o whatsapp"))
    }

    @Test
    fun pedidoCerteiro() {
        assertEquals("apps instalados recentes", Grasp.certain("que apps eu instalei essa semana"))
        assertEquals("sistema", Grasp.certain("qual a versão do Android"))
        assertEquals("protecoes do aparelho", Grasp.certain("o celular está com a atualização de segurança em dia?"))
        assertEquals("esse wi-fi e seguro", Grasp.certain("essa rede é confiável?"))
        assertEquals("esse wi-fi e seguro", Grasp.certain("o wi-fi do café é perigoso?"))
        assertEquals("notificacoes do helio", Grasp.certain("quais avisos o Hélio manda"))
        assertEquals("conectores do helio", Grasp.certain("o helio acessa quais sites?"))
        assertEquals("abra memoria", Grasp.certain("quantos gigas livres tem no celular"))
        assertNull(Grasp.certain("como está a bateria"))
        assertNull(Grasp.certain("não quero ver a versão do android"))
        // o pedido certeiro nunca aponta de volta para um certeiro (senão a resposta entra em laço sem fim)
        for (meant in listOf("apps instalados recentes", "sistema", "protecoes do aparelho", "esse wi-fi e seguro",
            "notificacoes do helio", "conectores do helio", "adicionar camera", "verificar manual de api",
            "vigiar downloads", "historico da rede", "abra memoria")) assertNull(meant, Grasp.certain(meant))
        assertEquals("verificar manual de api", Grasp.certain("valida esse arquivo de api"))
    }

    @Test
    fun escolherBotaoFalando() {
        assertEquals(0, Grasp.ordinal("a primeira"))
        assertEquals(1, Grasp.ordinal("A segunda"))
        assertEquals(1, Grasp.ordinal("opção 2"))
        assertEquals(2, Grasp.ordinal("a terceira opção"))
        assertEquals(-1, Grasp.ordinal("a última"))
        assertEquals(0, Grasp.ordinal("opção um"))
        assertNull(Grasp.ordinal("um"))
        assertNull(Grasp.ordinal("como está a bateria"))
        val acts = listOf(ChatAction("A", ChatAction.Kind.ASK, query = "a"), ChatAction("B", ChatAction.Kind.ASK, query = "b"))
        assertEquals("b", Grasp.choose(-1, acts)!!.query)
        assertNull(Grasp.choose(5, acts))
        assertNull(Grasp.choose(0, emptyList()))
    }

    @Test
    fun faltaODetalhe() {
        assertEquals("bloqueia a internet do %s", Grasp.needsApp("bloqueia a internet do app"))
        assertEquals("valide %s", Grasp.needsApp("valide o app"))
        assertNull(Grasp.needsApp("valide o app instagram"))
        assertNull(Grasp.needsApp("como está a bateria"))
        assertEquals("bloqueia a internet do instagram", Grasp.fill("bloqueia a internet do %s", "o Instagram"))
        assertNull(Grasp.fill("valide %s", "não quero mais isso agora não"))
    }
}
