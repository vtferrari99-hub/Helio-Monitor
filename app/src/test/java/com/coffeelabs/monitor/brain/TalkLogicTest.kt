package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkLogicTest {
    @Test fun historicoCurtoSemSegredoEComecandoPorVoce() {
        val msgs = listOf(
            false to "Olá! Tudo calmo por aqui.",
            true to "minha senha: abc12345 e o código 987654",
            false to "✨ Anotei nada disso, parceiro.",
            true to "", true to "1", false to "2", true to "3", false to "4", true to "5",
        )
        val h = TalkLogic.history(msgs)
        assertTrue(h.size <= TalkLogic.HISTORY)
        assertTrue(h.first().first) // começa por uma mensagem sua
        assertTrue(h.none { it.second.isBlank() })
        val all = TalkLogic.history(msgs.take(3))
        assertEquals("[oculto] e o código [oculto]", all[0].second.substringAfter("minha "))
        assertEquals("Anotei nada disso, parceiro.", all[1].second) // a marca ✨ não volta para o modelo
    }

    @Test fun limpaAResposta() {
        assertEquals("Tudo certo por aqui.", TalkLogic.clean("Hélio: **Tudo certo** por aqui."))
        assertEquals("Bateria ok.", TalkLogic.clean("## Bateria ok."))
        // a marca do contexto nunca aparece na resposta
        assertEquals("Malware é programa malicioso.", TalkLogic.clean("[biblioteca] Malware é programa malicioso."))
        assertEquals("Use \"firewall\".", TalkLogic.clean("[helio]: Use \"firewall\"."))
        assertNull(TalkLogic.clean("   "))
        assertNull(TalkLogic.clean(null))
        val long = ("Frase de teste bem comprida. ".repeat(60))
        val c = TalkLogic.clean(long)!!
        assertTrue(c.length <= TalkLogic.MAX_REPLY + 1)
        assertTrue(c.endsWith("."))
        assertEquals("use modo discreto", TalkLogic.clean("use `modo discreto`"))
    }

    @Test fun ferramentaSoLeituraEListaFechada() {
        assertEquals("Como está a bateria?", TalkLogic.lookup("bateria"))
        assertEquals("guarda", TalkLogic.lookup(" GUARDA "))
        assertNull(TalkLogic.lookup("desligar firewall"))
        assertNull(TalkLogic.lookup("panico"))
        assertNull(TalkLogic.lookup(null))
        val all = TalkLogic.LOOKUPS.values.joinToString(" ").lowercase()
        for (bad in listOf("desligar", "apagar", "bloquear", "ligar", "travar", "liberar", "instalar")) assertFalse(bad, bad in all)
        val json = org.json.JSONObject(TalkLogic.toolJson())
        assertEquals("consultar_helio", json.getString("name"))
        assertEquals(TalkLogic.LOOKUPS.size, json.getJSONObject("parameters").getJSONObject("properties").getJSONObject("assunto").getJSONArray("enum").length())
    }

    @Test fun ecoNaoViraResposta() {
        assertTrue(TalkLogic.echoes("qual o risco que esta vendo?", "Qual risco você está vendo?"))
        assertTrue(TalkLogic.echoes("qual o risco que esta vendo?", "✨ Qual risco você está vendo?"))
        assertTrue(TalkLogic.echoes("o que o helio faz?", "O que o Hélio faz?"))
        assertTrue(TalkLogic.echoes("oi", "  "))
        assertFalse(TalkLogic.echoes("qual a capital da França?", "Paris."))
        assertFalse(TalkLogic.echoes("como funciona o firewall?", "Ele corta a internet de cada app que você escolher. Quer ver?"))
        assertFalse(TalkLogic.echoes("o firewall bloqueia o que?", "O firewall bloqueia a internet dos apps que você escolhe, um por um, ou de todos de uma vez com o bloqueio geral?"))
        assertEquals("qual o alerta?", TalkLogic.lookup("risco"))
        assertTrue(TalkLogic.SYSTEM.contains("consulte o assunto \"risco\""))
    }

    @Test fun perguntaComBiblioteca() {
        assertEquals("oi", TalkLogic.prompt("  oi ", null))
        val p = TalkLogic.prompt("e o golpe do pix?", "Golpe do PIX: o golpista pede o código 123456")
        assertTrue(p.startsWith("[biblioteca] "))
        assertTrue(p.endsWith("e o golpe do pix?"))
        assertFalse("123456" in p)
    }

    @Test fun naoSeiDaBuscaEDownload() {
        assertTrue(TalkLogic.webIsDontKnow("Essa eu não sei de cabeça. Quer que eu pesquise na internet?", 3, 0))
        assertFalse(TalkLogic.webIsDontKnow("Santos Dumont foi um inventor.", 0, 2)) // Wikipédia continua valendo
        assertEquals(0L, TalkLogic.resumeFrom(0, 100))
        assertEquals(40L, TalkLogic.resumeFrom(40, 100))
        assertEquals(0L, TalkLogic.resumeFrom(100, 100)) // completo ou maior: recomeça (vai conferir a digital de novo)
        assertTrue(TalkLogic.fits(4_000_000_000L, 2_588_147_712L))
        assertFalse(TalkLogic.fits(3_000_000_000L, 2_588_147_712L))
        assertEquals("2,6", TalkLogic.gb(2_588_147_712L))
    }

    @Test fun naoPenduraAvisoDeSegurancaForaDoAssunto() {
        assertEquals("A capital da Itália é Roma.", TalkLogic.clean("A capital da Itália é Roma. Fica fácil encontrar malwares se você não estiver ligado.", "e a capital da italia"))
        assertEquals("Capital dos EUA é Washington D.C.", TalkLogic.clean("Capital dos EUA é Washington D.C. Mantenha os olhos abertos para ameaças.", "entao qual é a capital dos EUA"))
        // pergunta de segurança: o aviso fica
        val wifi = "Esse Wi-Fi é aberto. Cuidado com o que você acessa nele."
        assertEquals(wifi, TalkLogic.clean(wifi, "esse wifi é seguro?"))
        // resposta de uma frase só: nunca fica vazia
        assertEquals("Cuidado com isso.", TalkLogic.clean("Cuidado com isso.", "o que é um raio?"))
        // sem a pergunta, como antes
        assertEquals("Roma. Cuidado com malware.", TalkLogic.clean("Roma. Cuidado com malware."))
    }

    @Test fun listaDoQueOHelioFazSoQuandoPerguntamDele() {
        assertTrue(TalkLogic.system("o que você faz?").contains("O que o Hélio faz"))
        assertTrue(TalkLogic.system("helio, tem radar?").contains("O que o Hélio faz"))
        assertFalse(TalkLogic.system("qual a capital da Itália?").contains("O que o Hélio faz"))
        assertTrue(TalkLogic.system("qual a capital da Itália?").contains("Responda SÓ o que foi perguntado"))
    }

    @Test fun soConfiaNoArquivoQueJaEstaNaPastaDoHelio() {
        val base = java.nio.file.Files.createTempDirectory("helio").toFile()
        try {
            val priv = java.io.File(base, "files").apply { mkdirs() }
            val cache = java.io.File(base, "cache").apply { mkdirs() }
            val down = java.io.File(base, "Download").apply { mkdirs() }
            assertTrue(TalkLogic.insideApp(java.io.File(priv, "conversa/modelo.litertlm"), priv, cache))
            assertTrue(TalkLogic.insideApp(java.io.File(cache, "voz.zip"), priv, cache))
            // pasta pública (Download) e truques de caminho não passam
            assertFalse(TalkLogic.insideApp(java.io.File(down, "modelo.litertlm"), priv, cache))
            assertFalse(TalkLogic.insideApp(java.io.File(priv, "../Download/modelo.litertlm"), priv, cache))
            assertFalse(TalkLogic.insideApp(java.io.File(base, "files-falso/modelo"), priv, cache))
            assertFalse(TalkLogic.insideApp(priv, priv, cache))
        } finally { base.deleteRecursively() }
    }
}
