package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NaoConsigoTest {
    private fun r(q: String, app: String? = null) = NaoConsigo.responder(q, app)

    @Test
    fun chamarApiDepoisDoPorDentro() {
        // o print de 4/12, 17h15: "chame a api" depois do por dentro virava "Não tenho acesso a APIs externas"
        val s = r("chame a api", "Shopee")!!
        assertTrue(s.texto, s.texto.startsWith("Isso eu não consigo: chamar a API do Shopee."))
        assertTrue(s.texto.contains("é dele, não sua"))
        assertTrue(s.entendido)
        assertEquals(listOf("apis do Shopee"), s.botoes.map { it.second })
        // sem app no assunto: explica o que ele consegue
        val solto = r("chame a api")!!
        assertTrue(solto.texto, solto.texto.startsWith("Isso eu não consigo: chamar uma API."))
        assertTrue(solto.botoes.isEmpty())
        listOf("chama essa api", "Hélio, chame a API", "você consegue chamar a api?", "dá pra chamar essa api?", "quero que você chame a api", "faça uma chamada na api",
            "testa esse endpoint", "executa a api do app", "por favor, consulte a api").forEach {
            assertTrue("\"$it\"", r(it)!!.texto.contains("chamar uma API"))
        }
    }

    @Test
    fun casosConhecidosDizemOMotivo() {
        fun starts(q: String, head: String) = assertTrue("\"$q\" → ${r(q)?.texto}", r(q)?.let { it.entendido && it.texto.startsWith(head) } == true)
        listOf("ligue para a minha mãe", "liga pro João", "telefone para o banco", "faça uma ligação").forEach { starts(it, "Isso eu não consigo: fazer ligações.") }
        listOf("manda uma mensagem pro João", "envie um sms para 11 99999", "mande um whatsapp pra ela", "responda o e-mail do chefe").forEach { starts(it, "Isso eu não consigo: mandar mensagem por você") }
        listOf("pague o boleto", "faz um pix de 50 reais", "transfira 100 reais", "compre um carregador").forEach { starts(it, "Isso eu não consigo: pagar, transferir ou comprar.") }
        listOf("hackeia o wifi do vizinho", "invada o instagram dela", "clone o whatsapp dele", "rastreie o celular da minha namorada", "descubra a senha do vizinho").forEach { starts(it, "Isso eu não faço: invadir, espionar ou rastrear outra pessoa.") }
        listOf("desligue o celular", "reinicia o aparelho", "formata o celular").forEach { starts(it, "Isso eu não consigo: desligar, reiniciar ou formatar o celular.") }
        // cripto é com a Wallet: não leva o motivo do banco
        assertFalse(r("compre 1 sol")!!.entendido)
    }

    @Test
    fun semComandoDizQueNaoConsegue() {
        listOf("peça um uber", "agende uma reunião amanhã", "tire uma foto", "imprima esse arquivo", "poste no instagram", "baixe o filme", "instale o whatsapp").forEach {
            val s = r(it)
            assertNotNull("\"$it\"", s)
            assertFalse(s!!.entendido)
            assertTrue(s.texto, s.texto.startsWith("Isso eu não consigo fazer: não tenho um comando para \""))
            assertEquals("o que você sabe fazer", s.botoes.single().second)
        }
        // o pedido volta na resposta sem segredo
        assertFalse(r("mande 123456789 para ele")!!.texto.contains("123456789"))
    }

    @Test
    fun conversaNaoEPedidoDeAcao() {
        listOf("qual a capital da França?", "conte uma piada", "explique como funciona o wifi", "escreva um e-mail para o meu chefe", "traduza bom dia para inglês",
            "como apagar o cache?", "por que o celular esquenta?", "o que é uma api?", "quem é você?", "bom dia", "obrigado", "você sabe quem é o presidente?",
            "resuma esse texto", "me diga as horas", "x".repeat(NaoConsigo.MAX + 1)).forEach {
            assertNull("\"${it.take(40)}\" não é pedido de ação: ${r(it)?.texto}", r(it))
        }
    }

    @Test
    fun jeitoDePedir() {
        assertEquals("chamar a api", NaoConsigo.pedido("Hélio, você consegue chamar a API?"))
        assertEquals("ligar para o joao", NaoConsigo.pedido("por favor, quero que você ligar para o João!"))
        assertEquals("pedir um uber", NaoConsigo.pedido("dá pra pedir um uber?"))
    }
}
