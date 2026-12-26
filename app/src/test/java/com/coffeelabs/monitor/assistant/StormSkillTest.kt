package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StormSkillTest {
    private var book = ChatBook.fresh()
    private fun access() = RoomsAccess(book = { book }, apply = { book = it }, locked = false, lock = { })
    private fun ask(s: String): Reply? = StormSkill.answer(s, access())?.also { r -> r.room?.let { book = book.open(it) } }

    private val bad = "class Api {\n    val token = \"ghp_" + "abcdefghijklmnopqrstuvwxyz0123\"\n    fun hash(s: String) = MessageDigest.getInstance(\"MD5\").digest(s.toByteArray())\n    val url = \"http://api.exemplo.com\"\n}"

    @Before fun limpa() { StormSkill.forget() }

    @Test fun abreOStormDeQualquerChat() {
        listOf("storm", "Storm", "revisar código", "revisor de código", "hélio, revise meu código", "analisar o código", "verificar a segurança do código").forEach {
            book = ChatBook.fresh().open("casa")
            val r = ask(it)
            assertNotNull(it, r)
            assertEquals(it, "storm", r!!.room)
            assertTrue(it, "Cole" in r.text)
        }
        // já dentro do Storm: só explica, sem trocar de chat
        assertNull(ask("storm")!!.room)
        // Storm apagado: a revisão continua valendo, por comando
        book = ChatBook.fresh().delete("storm")
        assertNull(ask("revisar código")!!.room)
        assertTrue("revisar código:" in ask("revisar código")!!.text)
    }

    @Test fun revisaOCodigoColadoNoStorm() {
        book = book.open("storm")
        val r = ask(bad)!!
        assertTrue(r.text, r.text.startsWith("Achei 3 pontos em 5 linhas (Kotlin): 1 alto, 2 médios."))
        assertEquals(Tone.BAD, r.card!!.tone)
        assertEquals("1. L2 · Senha ou chave escrita no código" to "alto", r.card!!.rows.first())
        assertEquals(listOf("storm corrigir 1", "storm corrigir 2", "storm corrigir 3"), r.actions.map { it.query })
        // o segredo não aparece em lugar nenhum da resposta
        assertFalse("abcdefghijklmnop" in (r.text + r.card))
        // detalhe de um ponto: trecho mascarado, porquê, correção e exemplo
        val d = ask("corrigir 1")!!
        assertTrue(d.text, "linha 2" in d.text && "ghp_••••" in d.text && "Por quê:" in d.text && "Como corrigir:" in d.text && "Exemplo:" in d.text)
        assertFalse(d.text, "abcdefghijklmnop" in d.text)
        assertEquals("storm corrigir 2", d.actions.single().query)
        assertTrue("SHA-256" in ask("explicar o ponto 2")!!.text)
        assertTrue(ask("storm corrigir 3")!!.actions.isEmpty())
        assertTrue("de 1 a 3" in ask("corrigir 9")!!.text)
    }

    @Test fun codigoLimpoEAjuda() {
        book = book.open("storm")
        val r = ask("fun soma(a: Int, b: Int): Int {\n    return a + b\n}")!!
        assertTrue(r.text, r.text.startsWith("Não achei falha conhecida em 3 linhas (Kotlin)."))
        assertTrue(r.text, "não garante" in r.text)
        assertEquals(Tone.GOOD, r.card!!.tone)
        assertTrue("não teve pontos" in ask("corrigir 1")!!.text)
        assertTrue("tipos de falha" in ask("ajuda")!!.text)
        assertTrue("tipos de falha" in ask("o que você faz aqui?")!!.text)
    }

    @Test fun revisaPorComandoEmQualquerChat() {
        book = book.open("casa")
        val r = ask("revisar código: val md = MessageDigest.getInstance(\"MD5\")")!!
        assertNull(r.room) // revisa ali mesmo
        assertTrue(r.text, r.text.startsWith("Achei 1 ponto em 1 linha"))
        // fora do Storm o detalhe precisa do nome ("storm corrigir 1"), para não roubar "corrigir 1" de outro assunto
        assertNull(ask("corrigir 1"))
        assertTrue("SHA-256" in ask("storm corrigir 1")!!.text)
    }

    @Test fun foraDoStormNaoMexeEmConversaComum() {
        book = book.open("casa")
        // código colado fora do Storm: é revisado ali mesmo (antes virava alerta de golpe por causa do link)
        assertTrue(ask(bad)!!.text.startsWith("Achei 3 pontos"))
        assertTrue(ask("val senha = \"Minha#Senha42\" val md = MessageDigest.getInstance(\"MD5\") val url = \"http://api.exemplo.com/login\"")!!.text.startsWith("Achei 3 pontos"))
        // mensagem colada com link continua indo para a checagem de golpe
        listOf(
            "Seu pacote está retido. Acesse http://correios-entrega.com/login?id=1 e pague a taxa",
            "URGENTE: sua conta será bloqueada!\nConfirme seus dados em \"http://banco-seguro.com/verificar\"\nEquipe de segurança",
            "Olá, seu código de verificação é 482913. Não compartilhe; válido por 5 min.",
            "é golpe? https://exemplo.com/premio?user=joao&token=abc",
        ).forEach { assertNull(it, ask(it)) }
        listOf("como está a bateria?", "abrir chat casa", "o que é uma data class?", "lembre que o portão é azul", "corrigir 2", "ajuda", "o instagram é seguro?").forEach { assertNull(it, ask(it)) }
        // dentro do Storm, conversa comum também segue para as outras habilidades
        book = book.open("storm")
        listOf("como está a bateria?", "abrir chat casa", "o que é uma data class?", "lembre que o portão é azul", "quem está no meu wifi").forEach { assertNull(it, ask(it)) }
        assertTrue("Por quê:" in ask("corrigir 2")!!.text) // vale a revisão feita lá no chat Casa
        StormSkill.forget()
        assertTrue("Ainda não revisei" in ask("corrigir 2")!!.text)
    }

    @Test fun codigoColadoNaoVaiParaATelaNemParaAMemoria() {
        assertEquals("Código para revisar · 5 linhas", StormSkill.shownAs(bad, "storm"))
        assertEquals("Código para revisar · 1 linha", StormSkill.shownAs("revisar código: val md = MessageDigest.getInstance(\"MD5\")", "casa"))
        assertEquals("Código para revisar · 5 linhas", StormSkill.shownAs(bad, "casa")) // fora do Storm também não fica na tela
        assertNull(StormSkill.shownAs("Seu pacote está retido. Acesse http://correios-entrega.com/login?id=1", "geral"))
        assertNull(StormSkill.shownAs("como está a bateria?", "storm"))
        assertNull(StormSkill.shownAs("storm", "geral"))
        // "de novo" repetiria o resumo: ele pede o código outra vez
        book = book.open("storm")
        assertTrue("Cole de novo" in ask("Código para revisar · 5 linhas")!!.text)
    }

    @Test fun botoesFixosFuncionamSemRevisao() {
        book = book.open("casa")
        assertTrue("tipos de falha" in ask("storm ajuda")!!.text)
        assertTrue("Ainda não revisei" in ask("storm corrigir 1")!!.text)
    }
}
