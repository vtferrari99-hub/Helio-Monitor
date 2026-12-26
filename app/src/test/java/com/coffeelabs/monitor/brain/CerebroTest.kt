package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CerebroTest {
    @Test fun neuronioEhSigmoide() {
        val n = Neuronio(doubleArrayOf(1.0, -1.0), 0.0)
        assertEquals(0.5, n.ativar(doubleArrayOf(0.0, 0.0)), 1e-9)
        assertTrue(n.ativar(doubleArrayOf(5.0, 0.0)) > 0.99)
        assertTrue(n.ativar(doubleArrayOf(0.0, 5.0)) < 0.01)
    }

    @Test fun roteadorComOsPesosDoEsqueleto() {
        val r = Roteador()
        // ordem sem pergunta: comando
        assertEquals(Caminho.COMANDO, r.escolher("liga o modo avião do hélio", 0.3))
        assertEquals(Caminho.COMANDO, r.escolher("Desativa aquela coisa", 0.0))
        // pergunta com trecho parecido: busca (o "?" não é obrigatório)
        assertEquals(Caminho.BUSCA, r.escolher("como eu vejo quem está no meu wifi", 0.6))
        assertEquals(Caminho.BUSCA, r.escolher("qual aparelho é a TV?", 0.4))
        assertEquals(Caminho.BUSCA, r.escolher("como abre o firewall?", 0.7))     // pergunta vence o "abre"
        // papo: conversa
        assertEquals(Caminho.CONVERSA, r.escolher("hoje o dia foi longo", 0.4))
        assertEquals(Caminho.CONVERSA, r.escolher("que dia lindo", 0.1))
        // afirmação muito parecida com um trecho: busca mesmo sem pergunta
        assertEquals(Caminho.BUSCA, r.escolher("modo discreto do bluetooth", 0.9))
        // "abre" dentro de outra palavra não é comando
        assertEquals(0.0, r.sinais("sabre de luz", 0.0)[0], 0.0)
    }

    @Test fun indiceDevolveOsMaisParecidos() {
        val i = IndiceVetorial()
        i.adicionar(Trecho("a", floatArrayOf(1f, 0f)))
        i.adicionar(Trecho("b", floatArrayOf(0.7f, 0.7f)))
        i.adicionar(Trecho("c", floatArrayOf(0f, 1f)))
        i.adicionar(Trecho("d", floatArrayOf(0f, 0f)))
        val top = i.melhores(floatArrayOf(1f, 0.1f), k = 2)
        assertEquals(listOf("a", "b"), top.map { it.first })
        assertEquals(0.0, IndiceVetorial.cosseno(floatArrayOf(1f), floatArrayOf(1f, 2f)), 0.0) // tamanhos diferentes
    }

    @Test fun trechosDoManualEDosChats() {
        val m = Manual("1.26.0", listOf(ManualSection("Segurança", "", listOf(ManualGroup("Firewall", "", listOf(ManualEntry("firewall", "Abre o firewall.", "Segurança", "Firewall")))))))
        assertEquals(listOf("No Hélio, \"firewall\" (Segurança › Firewall): Abre o firewall."), Trechos.doManual(m))
        assertTrue(Trechos.doManual(null).isEmpty())
        val rooms = listOf("Casa" to listOf("a TV é o aparelho 6"), "Geral" to emptyList())
        assertEquals(listOf("Você me ensinou no chat Casa: a TV é o aparelho 6"), Trechos.dosChats(rooms, locked = false))
        assertTrue(Trechos.dosChats(rooms, locked = true).isEmpty()) // com a trava, nada dos chats
        // só no caminho BUSCA, só os parecidos, no máximo 3
        val achados = listOf("t1" to 0.9, "t2" to 0.8, "t3" to 0.7, "t4" to 0.6, "t5" to 0.3)
        assertEquals(listOf("t1", "t2", "t3"), Trechos.escolhidos(Caminho.BUSCA, achados))
        assertEquals(listOf("t5"), Trechos.escolhidos(Caminho.BUSCA, listOf("t5" to 0.56)))
        assertTrue(Trechos.escolhidos(Caminho.BUSCA, listOf("t5" to 0.3)).isEmpty())
        assertTrue(Trechos.escolhidos(Caminho.CONVERSA, achados).isEmpty())
        assertTrue(Trechos.escolhidos(Caminho.COMANDO, achados).isEmpty())
    }

    @Test fun portaoDeSaida() {
        assertEquals(Portao.MAX, Portao.saida("a".repeat(5000)).length)
        assertEquals("o código é [oculto]", Portao.saida("o código é 483920"))
        assertEquals("[oculto] agora", Portao.saida("senha: hunter22 agora"))
        assertEquals("token [oculto]", Portao.saida("token ghp_" + "abcdefghijklmnopqrstuvwxyz123456"))
        // conselho normal passa inteiro
        assertEquals("Use uma senha forte e troque a senha padrão do roteador.", Portao.saida("Use uma senha forte e troque a senha padrão do roteador."))
    }

    @Test fun contextoComAsDuasMarcas() {
        assertEquals(null, TalkLogic.context(null, emptyList()))
        val c = TalkLogic.context("Golpe do PIX: pedem o código", listOf("No Hélio, \"firewall\": Abre o firewall."))!!
        assertTrue(c.startsWith("[biblioteca] Golpe"))
        assertTrue("[helio]\n- No Hélio" in c)
        val p = TalkLogic.prompt("como abro o firewall?", TalkLogic.context(null, listOf("No Hélio, \"firewall\": Abre o firewall.")))
        assertTrue(p.startsWith("[helio]"))
        assertFalse("[biblioteca]" in p)
        assertTrue(p.endsWith("como abro o firewall?"))
        // o código que aparecer no trecho não vai para o modelo
        assertFalse("483920" in TalkLogic.prompt("e aí?", TalkLogic.context(null, listOf("o código é 483920"))))
    }
}
