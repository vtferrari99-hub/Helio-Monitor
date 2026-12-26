package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLogicTest {

    @Test fun soAbreEnderecoSeguro() {
        listOf("https://pt.wikipedia.org/wiki/Energia_solar", "https://www.gov.br/aneel/pt-br/assuntos?x=1", "https://g1.globo.com/a/b.ghtml").forEach { assertTrue(it, DeepLogic.safeUrl(it)) }
        listOf(
            "http://exemplo.com/a", "https://192.168.0.1/admin", "https://10.0.0.2/", "https://127.0.0.1/", "https://localhost/x", "https://roteador.local/", "https://nas.lan/",
            "https://user:senha@site.com/", "https://site.com@evil.com/", "https://site.com:8443/", "https://[::1]/", "https://0x7f000001/", "https://2130706433/",
            "https://site.com/arquivo.apk", "https://site.com/doc.pdf?x=1", "https://site.com/a b", "ftp://site.com/", "https://intranet/", "https://a..b.com/", "javascript:alert(1)",
        ).forEach { assertFalse(it, DeepLogic.safeUrl(it)) }
    }

    @Test fun enderecoNumericoPublicoOuInterno() {
        fun ip(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
        assertTrue(DeepLogic.publicAddress(ip(8, 8, 8, 8)))
        assertTrue(DeepLogic.publicAddress(ip(172, 32, 0, 1)))
        listOf(ip(192, 168, 1, 1), ip(10, 1, 2, 3), ip(172, 16, 0, 1), ip(127, 0, 0, 1), ip(169, 254, 1, 1), ip(100, 64, 0, 1), ip(0, 0, 0, 0), ip(224, 0, 0, 1))
            .forEach { assertFalse(DeepLogic.publicAddress(it)) }
        val v6loop = ByteArray(16).also { it[15] = 1 }
        val v6ula = ByteArray(16).also { it[0] = 0xfd.toByte() }
        val v6link = ByteArray(16).also { it[0] = 0xfe.toByte(); it[1] = 0x80.toByte() }
        val v6mapped = ByteArray(16).also { it[10] = -1; it[11] = -1; it[12] = 192.toByte(); it[13] = 168.toByte(); it[15] = 1 }
        val v6pub = ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[2] = 0x48; it[3] = 0x60 }
        listOf(v6loop, v6ula, v6link, v6mapped, ByteArray(16)).forEach { assertFalse(DeepLogic.publicAddress(it)) }
        assertTrue(DeepLogic.publicAddress(v6pub))
    }

    @Test fun leOsResultadosDaBusca() {
        val html = """
            <div class="result results_links"><h2 class="result__title">
              <a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fpt.wikipedia.org%2Fwiki%2FEnergia_solar&amp;rut=abc">Energia <b>solar</b> – Wikipédia</a></h2>
              <a class="result__snippet" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fpt.wikipedia.org%2Fwiki%2FEnergia_solar">trecho</a></div>
            <a class="result__a" href="https://www.exemplo.com.br/solar?a=1&amp;b=2">Guia &amp; dicas</a>
            <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fpt.wikipedia.org%2Fwiki%2FPainel">Mesmo site</a>
            <a class="result__a" href="//duckduckgo.com/l/?uddg=http%3A%2F%2Finseguro.com%2F">Sem https</a>
            <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2F192.168.0.1%2Fadmin">Rede de casa</a>
            <a class="result__a" href="https://duckduckgo.com/y.js?ad=1">Anúncio</a>
            <a class="outro" href="https://nao.com/">Não é resultado</a>
        """.trimIndent()
        assertEquals(
            listOf(DeepHit("Energia solar – Wikipédia", "https://pt.wikipedia.org/wiki/Energia_solar"), DeepHit("Guia & dicas", "https://www.exemplo.com.br/solar?a=1&b=2")),
            DeepLogic.parseResults(html),
        )
        assertTrue(DeepLogic.parseResults("<html>bloqueado</html>").isEmpty())
    }

    @Test fun paginaViraSoTexto() {
        val html = """
            <html><head><title>Energia solar &#8211; Guia</title><style>p{color:red}</style><script>var a = "<p>roubar dados e mandar para fora deste aparelho agora</p>";</script></head>
            <body><nav><p>Início | Produtos | Contato | Sobre a empresa e muito mais coisas aqui</p></nav>
            <!-- <p>comentário escondido com bastante texto para passar do tamanho mínimo</p> -->
            <p>A energia solar &eacute; a energia que vem da luz e do calor do Sol&nbsp;e pode virar eletricidade.</p>
            <div>curto</div>
            <footer><p>Todos os direitos reservados para a empresa dona deste site aqui</p></footer></body></html>
        """.trimIndent()
        assertEquals("Energia solar – Guia", DeepLogic.pageTitle(html))
        assertEquals("A energia solar é a energia que vem da luz e do calor do Sol e pode virar eletricidade.", DeepLogic.pageText(html))
    }

    private val wiki = DeepPage(
        "Energia solar – Wikipédia", "https://pt.wikipedia.org/wiki/Energia_solar",
        "A energia solar é a energia proveniente da luz e do calor do Sol, aproveitada por meio de diferentes tecnologias.\n" +
            "Em 2023 a energia solar fotovoltaica passou de 1 terawatt de capacidade instalada no mundo, segundo dados do setor.\n" +
            "Esta página foi editada pela última vez há algum tempo por voluntários do projeto.",
    )
    private val blog = DeepPage(
        "Guia do painel", "https://www.exemplo.com.br/solar",
        "Aceitar cookies para continuar navegando e ver a energia solar em nosso site com publicidade.\n" +
            "A energia solar é a energia proveniente da luz e do calor do Sol, aproveitada por diferentes tecnologias.\n" +
            "Um sistema de energia solar residencial costuma se pagar entre 4 e 6 anos, dependendo da tarifa da região.",
    )
    private val other = DeepPage("Receitas", "https://receitas.com/bolo", "Bata os ovos com o açúcar até formar um creme claro e depois junte a farinha aos poucos, mexendo bem.")

    @Test fun relatorioComFontesSemRepetir() {
        val r = DeepLogic.report("energia solar", listOf(wiki, other, blog))
        assertEquals(3, r.tried)
        // a página de receitas não fala do tema: fica de fora
        assertEquals(listOf("pt.wikipedia.org", "exemplo.com.br"), r.sources.map { it.site })
        assertEquals(listOf(1, 2), r.sources.map { it.n })
        // a definição repetida no blog não aparece duas vezes; aviso de cookie não entra
        assertEquals(1, r.quotes.count { "proveniente da luz" in it.text })
        assertTrue(r.quotes.none { "cookies" in it.text })
        assertTrue(r.quotes.any { it.source == 2 && "4 e 6 anos" in it.text })
        assertTrue(r.quotes.any { it.source == 1 && "terawatt" in it.text })
        assertTrue(r.quotes.all { it.text.length <= DeepLogic.QUOTE_MAX + 1 && it.source in 1..2 })
        assertTrue(r.quotes.count { it.source == 1 } <= DeepLogic.PER_SOURCE)
    }

    @Test fun semNadaSobreOTema() {
        val r = DeepLogic.report("fusão nuclear", listOf(other))
        assertTrue(r.quotes.isEmpty() && r.sources.isEmpty())
        assertTrue(DeepLogic.report("de o a", listOf(wiki)).quotes.isEmpty())
        assertEquals(listOf("energia", "solar", "brasil"), DeepLogic.terms("Como é a energia solar no Brasil?"))
        assertEquals("exemplo.com.br", DeepLogic.site("https://www.exemplo.com.br:443/a?b#c"))
    }
}
