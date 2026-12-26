package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RaciocinioLacoTest {
    private fun r(q: String) = Raciocinar.conta(q)!!

    @Test fun ordemDasOperacoesComMemoria() {
        val x = r("Quanto é 3 + 4 * 2, considerando a ordem das operações?")
        assertEquals("11", x.resposta)
        assertEquals(listOf("4 × 2 = 8", "3 + 8 = 11"), x.passos)
        assertTrue(x.rejeicoes.isEmpty())   // com as regras na memória, acerta de primeira
        assertTrue(x.conferido)
        assertTrue(x.contexto.any { "antes" in it })
    }

    @Test fun semMemoriaErraEOVerificadorCorrige() {
        val x = Raciocinar.conta("3 + 4 * 2", memoria = MemoriaAssociativa(emptyList()))!!
        assertEquals("11", x.resposta)
        assertEquals(listOf("4 × 2 = 8", "3 + 8 = 11"), x.passos)
        assertEquals(1, x.rejeicoes.size)
        assertTrue(x.rejeicoes.single(), "multiplicação vem antes" in x.rejeicoes.single())
    }

    @Test fun parentesesEsquerdaParaDireitaEDecimais() {
        assertEquals("20", r("(3 + 2) x 4").resposta)
        assertEquals(listOf("3 + 2 = 5", "5 × 4 = 20"), r("(3 + 2) x 4").passos)
        assertEquals("2", r("10 - 5 - 3").resposta)          // da esquerda: (10-5)-3
        assertEquals("1", r("8 / 4 / 2").resposta)
        assertEquals("7,5", r("2,5 * 3").resposta)
        assertEquals("0,3", r("0.1 + 0.2").resposta)         // sem o erro de 0,30000000000000004
        assertEquals("30", r("15% de 200").resposta)
        assertEquals("3,33333333333", r("10 / 3").resposta)
        assertEquals("-2", r("-5 + 3").resposta)
        assertEquals("-6", r("-(1 + 2) * 2").resposta)
        assertEquals("14", r("2(3 + 4)").resposta)
        assertEquals("1000002", r("1.000.000 + 2").resposta)
        assertEquals("19", r("12 mais 7").resposta)
        assertEquals("21", r("3 vezes 7").resposta)
        assertEquals("4", r("12 dividido por 3").resposta)
        assertEquals("36", r("2 * ((1 + 2) * (4 + 2))").resposta)
    }

    @Test fun divisaoPorZeroNaoTemResposta() {
        val x = r("5 / (2 - 2)")
        assertNull(x.resposta)
        assertFalse(x.conferido)
        assertTrue(x.problema!!, "zero" in x.problema!!)
        assertEquals(listOf("2 − 2 = 0"), x.passos)
    }

    @Test fun soContaDeVerdade() {
        listOf(
            "volume 60", "sorteia de 1 a 10", "versão 1.22.0", "abrir chat 2", "quanto é o dólar", "10 dolares em reais",
            "2 + ", "(3 + 2", "3 + 2)", "corrigir 2", "123", "x + 2", "trocar 0,5 sol", "2 ++ 3", "", "senha 1234",
        ).forEach { assertNull(it, Contas.parse(it)) }
        assertNotNull(Contas.parse("3+4*2"))
        assertNotNull(Contas.parse("3 × 4 ÷ 2"))
        // limite de tamanho
        assertNull(Contas.parse((1..50).joinToString(" + ")))
        assertNull(Contas.parse("1234567890123456789012 + 1"))
    }

    @Test fun verificadorRecusaPassoErrado() {
        val e = Estado("3 + 4 * 2", Contas.parse("3 + 4 * 2")!!)
        val v = VerificadorContas()
        assertTrue(v.verificar(Proposta.Passo("3 + 4 = 7", 1), e) is Veredito.Reprovado)      // ordem errada
        assertTrue(v.verificar(Proposta.Passo("4 × 2 = 9", 3), e) is Veredito.Reprovado)      // conta errada
        assertEquals(Veredito.Aprovado, v.verificar(Proposta.Passo("4 × 2 = 8", 3), e))
        assertTrue(v.verificar(Proposta.Final("11"), e) is Veredito.Reprovado)                 // ainda não terminou
        // um gerador que só chuta a resposta não passa
        val chute = Raciocinar.conta("3 + 4 * 2", gerador = { _, _ -> listOf(Proposta.Final("14")) })!!
        assertNull(chute.resposta)
    }

    @Test fun achaAContaNaFrase() {
        assertEquals("3 + 4 * 2", Contas.extrair("Quanto é 3 + 4 * 2, considerando a ordem das operações?"))
        assertEquals("12*(3+2)", Contas.extrair("calcula 12*(3+2) pra mim"))
        assertEquals("15% de 200", Contas.extrair("quanto é 15% de 200?"))
        assertEquals("3,5 + 1", Contas.extrair("3,5 + 1"))
        assertEquals("2 + 2", Contas.extrair("Hélio, resolve 2 + 2"))
        // sem palavra de pedido, a frase inteira tem que ser a conta
        assertNull(Contas.extrair("tenho 2 + 2 chats"))
        assertNull(Contas.extrair("quanto é o dólar hoje"))
        assertNull(Contas.extrair("quanto é 10 dólares em reais"))
    }

    @Test fun memoriaAchaPorPalavra() {
        val m = MemoriaAssociativa(Contas.REGRAS)
        assertTrue(m.buscar("multiplicação adição prioridade antes").first().startsWith("Multiplicação"))
        assertTrue(m.buscar("nada a ver").isEmpty())
    }
}
