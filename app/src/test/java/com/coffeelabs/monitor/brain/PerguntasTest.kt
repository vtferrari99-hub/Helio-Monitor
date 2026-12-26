package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.30.0: perguntas do Hélio (a partir do PerguntasHelio.kt do dono). */
class PerguntasTest {
    @Test fun temasSensiveisNuncaSaoPerguntados() {
        listOf("Qual sua senha?", "me passa o código", "qual seu CPF", "quanto tem de saldo", "seu salário", "qual sua religião",
            "em quem vai votar", "qual remédio toma", "sua seed da carteira", "saque da wallet", "número do cartão").forEach { assertTrue(it, temaBloqueado(it)) }
        // só limite à esquerda: "organização" não é "rg", "pinta" é bloqueado de propósito (lista conservadora)
        listOf("Você prefere respostas curtas?", "organização da casa", "quais aparelhos você usa").forEach { assertFalse(it, temaBloqueado(it)) }
        perguntasDeConhecimento().forEach { assertFalse(it.texto, temaBloqueado(it.texto) || temaBloqueado(it.tema)) }
    }

    @Test fun umaPorVezETresPorDia() {
        var now = 1_000_000_000_000L
        val p = PoliticaDePerguntas(agora = { now })
        perguntasDeConhecimento().forEach { assertTrue(p.enfileirar(it)) }
        assertFalse(p.enfileirar(Pergunta("x", "Qual a sua senha do banco?", Motivo.FALTA_DADO, "banco")))
        val a = p.proxima()!!
        assertEquals(a, p.proxima()) // pendente: a mesma até responder
        p.respondida(a.id)
        val b = p.proxima()!!; p.respondida(b.id)
        val c = p.proxima()!!; p.respondida(c.id)
        assertNull(p.proxima()) // 3 em 24 h
        now += 25L * 3600_000
        assertNotNull(p.proxima()) // passou o dia
        assertEquals(setOf("estilo", "silencio", "aparelhos", "assuntos"), p.exportar().perguntados)
    }

    @Test fun naoPerguntarSobreIssoVaiParaSempre() {
        val p = PoliticaDePerguntas()
        val q = perguntaDeAmbiguidade("firewall", "Câmera")
        p.enfileirar(q)
        assertEquals(q, p.proxima())
        p.recusarTema("ambiguidade:firewall|camera") // sem acento também vale
        val again = PoliticaDePerguntas(p.exportar())
        assertFalse(again.enfileirar(perguntaDeAmbiguidade("firewall", "Câmera")))
        // tema de conhecer você já perguntado não volta; "parar de perguntar" cala todos
        val k = PoliticaDePerguntas(PoliticaDePerguntas.Estado(perguntados = setOf("estilo")))
        assertFalse(k.enfileirar(perguntasDeConhecimento().first { it.tema == "estilo" }))
        k.pararDePerguntar()
        assertTrue(k.calado)
        assertFalse(k.enfileirar(perguntasDeConhecimento().first { it.tema == "aparelhos" }))
        assertTrue(k.enfileirar(perguntaDeAmbiguidade("a", "b"))) // ambiguidade continua (é dúvida de verdade)
        k.voltarAPerguntar()
        assertTrue(k.enfileirar(perguntasDeConhecimento().first { it.tema == "aparelhos" }))
    }

    @Test fun roteadorEmDuvida() {
        val r = Roteador()
        // afirmação bem parecida com um comando, mas sem certeza: o neurônio da busca fica perto de 0,5
        assertTrue(r.ambiguo("modo discreto do bluetooth", 0.83))
        assertFalse(r.ambiguo("como eu faço isso", 0.95))
        assertFalse(r.ambiguo("que dia lindo", 0.1))
        assertEquals("firewall", Trechos.comando("No Hélio, \"firewall, abrir firewall\" (Segurança › Firewall): Abre o firewall."))
        assertNull(Trechos.comando("Você me ensinou no chat Casa: a TV é o aparelho 6"))
        assertEquals(listOf("Você me disse (prefere respostas): Curtas"), Trechos.doPerfil(mapOf("estilo" to "Curtas"), false))
        assertTrue(Trechos.doPerfil(mapOf("estilo" to "Curtas"), true).isEmpty())
    }

    @Test fun interpretaDireto() {
        val conf = perguntaDeEntendimento("curtas", "estilo")
        assertEquals(Interpretacao.Escolheu("Sim"), interpretarDireto(conf, "Sim, pode guardar!"))
        assertEquals(Interpretacao.Escolheu("Não"), interpretarDireto(conf, "não"))
        assertNull(interpretarDireto(conf, "sim... não sei")) // aceita e recusa: dúvida
        val amb = perguntaDeAmbiguidade("modo discreto", "guarda")
        assertEquals(Interpretacao.Escolheu("modo discreto"), interpretarDireto(amb, "o modo discreto"))
        assertNull(interpretarDireto(amb, "nenhum dos dois"))
        val estilo = perguntasDeConhecimento().first { it.tema == "estilo" }
        assertEquals(Interpretacao.Escolheu("Curtas"), interpretarDireto(estilo, "curtas"))
        assertNull(interpretarDireto(estilo, "curtas, por favor")) // não é igual: vai para o próximo passo
        assertEquals("nao sei", normalizar("Não, sei!"))
    }

    private class Falso(val escolha: String?, val resumo: String?) : Classificador {
        val pedidos = mutableListOf<String>()
        override fun escolher(pergunta: String, resposta: String, opcoes: List<String>) = escolha.also { pedidos += "escolher" }
        override fun resumir(pergunta: String, resposta: String) = resumo.also { pedidos += "resumir" }
    }

    @Test fun interpretaComOModelo() {
        val estilo = perguntasDeConhecimento().first { it.tema == "estilo" }
        val silencio = perguntasDeConhecimento().first { it.tema == "silencio" }
        val aparelhos = perguntasDeConhecimento().first { it.tema == "aparelhos" }
        // bate certinho: nem chama o modelo
        val f = Falso("Pode sempre", "x")
        assertEquals(Interpretacao.Escolheu("Curtas"), Interpretador(f).interpretar(estilo, "Curtas"))
        assertTrue(f.pedidos.isEmpty())
        // parecido com uma opção: propõe (você confirma)
        assertEquals(Interpretacao.Propor("Curtas"), Interpretador(f).interpretar(estilo, "curtas por favor"))
        // opções fechadas: o modelo escolhe, mas você confirma
        assertEquals(Interpretacao.Propor("Pode sempre"), Interpretador(f).interpretar(silencio, "tanto faz a hora"))
        assertEquals(Interpretacao.NaoEntendi, Interpretador(Falso(null, null)).interpretar(silencio, "tanto faz a hora"))
        // resposta livre: o modelo resume
        assertEquals(Interpretacao.Propor("TV e notebook"), Interpretador(Falso(null, "TV e notebook")).interpretar(aparelhos, "uso mais a tv e o note"))
        // sem modelo: propõe o que você escreveu
        assertEquals(Interpretacao.Propor("a TV"), Interpretador(ClassificadorSemModelo).interpretar(aparelhos, " a TV "))
        // dado sensível nunca vira lembrança
        assertEquals(Interpretacao.NaoEntendi, Interpretador(Falso(null, "x")).interpretar(aparelhos, "minha senha é 1234"))
    }

    @Test fun gemmaSoAceitaUmaOpcao() {
        val pedidos = mutableListOf<String>()
        val g = ClassificadorGemma { pedidos += it; "  pode SEMPRE. " }
        assertEquals("Pode sempre", g.escolher("p", "r", listOf("Depois das 22h", "Pode sempre")))
        assertTrue(pedidos.single(), "NENHUMA" in pedidos.single() && "Depois das 22h | Pode sempre" in pedidos.single())
        assertNull(ClassificadorGemma { "NENHUMA" }.escolher("p", "r", listOf("A", "B")))
        assertNull(ClassificadorGemma { "outra coisa" }.escolher("p", "r", listOf("A", "B")))
        assertNull(ClassificadorGemma { "Nenhuma." }.resumir("p", "r"))
        assertNull(ClassificadorGemma { "a senha do banco" }.resumir("p", "r"))
        assertEquals("Usa mais a TV", ClassificadorGemma { "\"Usa mais a TV\"" }.resumir("p", "r"))
    }

    @Test fun memoriaGuardaOEstado() {
        val f = java.io.File.createTempFile("mem", ".json").apply { delete(); deleteOnExit() }
        val m = HelioMemory.at(f)
        m.anotar("estilo", "Curtas")
        m.salvarPerguntas(PoliticaDePerguntas.Estado(setOf("assuntos"), listOf(1L, 2L), setOf("estilo")))
        val again = HelioMemory.at(f)
        assertEquals(mapOf("estilo" to "Curtas"), again.perfil())
        assertEquals(setOf("assuntos"), again.perguntasEstado().naoPerguntar)
        assertEquals(setOf("estilo"), again.perguntasEstado().perguntados)
        again.esquecerPerfil()
        assertTrue(HelioMemory.at(f).perfil().isEmpty())
        assertEquals(setOf("assuntos"), HelioMemory.at(f).perguntasEstado().naoPerguntar) // recusa continua
    }
}
