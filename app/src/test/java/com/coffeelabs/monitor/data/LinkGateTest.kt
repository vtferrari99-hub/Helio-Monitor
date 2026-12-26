package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkGateTest {
    private fun step(url: String?, mode: LinkGate.Mode = LinkGate.Mode.SMART) = LinkGate.decide(url, mode).step

    @Test
    fun soLinkDaWeb() {
        listOf(null, "", "   ", "javascript:alert(1)", "file:///sdcard/a.html", "content://x/y", "intent://x#Intent;end", "heliooculos://volta",
            "https://", "http:///semsite", "https://site.com/\u0000x", "https://site.com/\nx", "https://a.com/" + "x".repeat(LinkGate.MAX_LEN)).forEach {
            assertEquals("\"${it?.take(40)}\" não é link da web", LinkGate.Step.REFUSE, step(it))
            assertNull(LinkGate.decide(it, LinkGate.Mode.SMART).report)
        }
        assertEquals("https://Exemplo.com.br/a?b=1#c", LinkGate.clean("  https://Exemplo.com.br/a?b=1#c "))
        assertEquals("HTTPS://exemplo.com", LinkGate.clean("HTTPS://exemplo.com"))
    }

    @Test
    fun limpoSegueSuspeitoPara() {
        // sem sinal de golpe e site oficial: seguem direto
        assertEquals(LinkGate.Step.PASS, step("https://exemplo.com.br/noticia/123"))
        assertEquals(LinkGate.Step.PASS, step("https://www.itau.com.br/"))
        assertEquals(LinkGate.Step.PASS, step("https://github.com/exemplo-hub"))
        // golpe e ponto de atenção: param
        listOf("https://itau-seguranca.xyz/login", "https://nubank.atualiza-cadastro.com/", "https://user@malicioso.com/", "http://exemplo.com.br/",
            "https://bit.ly/3abc", "https://premio.top/resgate", "https://site.com/app.apk", "http://200.1.2.3/").forEach {
            val v = LinkGate.decide(it, LinkGate.Mode.SMART)
            assertEquals("\"$it\" devia parar", LinkGate.Step.SHOW, v.step)
            assertTrue(v.report!!.level >= DocCheck.Level.WARN)
        }
        // o endereço segue igual ao que chegou (nada é reescrito)
        assertEquals("https://exemplo.com.br/a?b=1#c", LinkGate.decide("https://exemplo.com.br/a?b=1#c", LinkGate.Mode.SMART).url)
    }

    @Test
    fun paginaDoRoteadorNaoParaPorFaltaDeCadeado() {
        assertEquals(LinkGate.Step.PASS, step("http://192.168.0.1"))
        assertEquals(LinkGate.Step.PASS, step("http://192.168.1.187:8080/"))
        assertEquals(LinkGate.Step.SHOW, step("http://10.0.0.1/status"))
        // endereço numérico de fora continua parando
        assertEquals(LinkGate.Step.SHOW, step("http://8.8.8.8/"))
        // e aparelho de casa pedindo programa também
        assertEquals(LinkGate.Step.SHOW, step("http://192.168.0.9/atualizacao.apk"))
    }

    @Test
    fun modoSemprePerguntar() {
        assertEquals(LinkGate.Step.SHOW, step("https://exemplo.com.br/", LinkGate.Mode.ASK))
        assertEquals(LinkGate.Step.SHOW, step("https://itau-seguranca.xyz/login", LinkGate.Mode.ASK))
        assertEquals(LinkGate.Step.REFUSE, step("javascript:alert(1)", LinkGate.Mode.ASK))
    }

    @Test
    fun navegadorDeVerdade() {
        val self = "com.coffeelabs.monitor"
        val chrome = "com.android.chrome"
        val samsung = "com.sec.android.app.sbrowser"
        // o padrão do celular, enquanto não é o Hélio
        assertEquals(samsung, LinkGate.pick(listOf(chrome, samsung, self), samsung, null, self))
        // o Hélio virou o padrão: vale o que era o padrão antes
        assertEquals(samsung, LinkGate.pick(listOf(chrome, samsung, self), self, samsung, self))
        // nada guardado: um conhecido
        assertEquals(chrome, LinkGate.pick(listOf("org.outro.navegador", chrome, self), self, null, self))
        // o guardado foi desinstalado
        assertEquals(chrome, LinkGate.pick(listOf(chrome, self), self, samsung, self))
        assertEquals("org.outro.navegador", LinkGate.pick(listOf(self, "org.outro.navegador"), null, null, self))
        // nunca o próprio Hélio (senão o link ficaria dando voltas)
        assertNull(LinkGate.pick(listOf(self), self, self, self))
        assertNull(LinkGate.pick(emptyList(), null, null, self))
    }

    @Test
    fun textoDaFolha() {
        assertEquals("exemplo.com.br/a", LinkGate.short("https://www.exemplo.com.br/a"))
        assertTrue(LinkGate.short("http://exemplo.com.br/a").startsWith("http://"))
        assertEquals(40, LinkGate.short("https://exemplo.com.br/" + "a".repeat(300), 40).length)
        DocCheck.Level.values().forEach { assertTrue(LinkGate.head(it).isNotBlank() && LinkGate.icon(it).isNotBlank()) }
    }
    private fun show(url: String, level: DocCheck.Level? = null, host: String? = null, mode: LinkGate.Mode = LinkGate.Mode.SMART) {
        val v = LinkGate.decide(url, mode)
        assertEquals("\"$url\" devia parar (${v.report?.findings?.firstOrNull()?.text})", LinkGate.Step.SHOW, v.step)
        if (level != null) assertEquals("\"$url\"", level, v.report!!.level)
        if (host != null) assertEquals("\"$url\"", host, LinkGate.site(v.report!!))
    }

    /** 1.62.0: o Hélio lia um site e o navegador abria outro. O site mostrado tem de ser o que o navegador abre. */
    @Test
    fun oSiteMostradoEOQueONavegadorAbre() {
        // barra invertida: o navegador lê como barra, o site é o que vem antes
        show("https://evil.com\\.itau.com.br/login", DocCheck.Level.BAD, "evil.com")
        show("https://evil.com\\@www.itau.com.br/", DocCheck.Level.BAD, "evil.com")
        show("https://www.itau.com.br\\@evil.com/", DocCheck.Level.BAD, "www.itau.com.br")
        // "#" e "?" encerram o nome do site
        assertEquals("evil.com", LinkGate.decide("https://evil.com#@www.itau.com.br/", LinkGate.Mode.SMART).report!!.host)
        assertEquals("evil.com", LinkGate.decide("https://evil.com?.itau.com.br", LinkGate.Mode.SMART).report!!.host)
        // o "@" de verdade continua parando, com o site certo
        show("https://www.itau.com.br@evil.com/", DocCheck.Level.BAD, "evil.com")
        show("https://www.itau.com.br:senha@evil.com:8443/x", DocCheck.Level.BAD, "evil.com")
        // nome escrito em código: o navegador decodifica
        show("https://%65vil.com/", DocCheck.Level.BAD, "evil.com")
        show("https://www.ita%75.com.br.evil.com/", DocCheck.Level.BAD, "www.itau.com.br.evil.com")
        // ponto de outro alfabeto
        show("https://www.itau.com.br。evil.com/", DocCheck.Level.BAD, "www.itau.com.br.evil.com")
        show("https://evil．com/", DocCheck.Level.BAD, "evil.com")
        // espaço no nome do site: nem confere nem repassa
        assertEquals(LinkGate.Step.REFUSE, step("https://www.itau.com.br .evil.com/"))
        assertEquals(LinkGate.Step.REFUSE, step("https://www.itau.com.br .evil.com/"))
        // o que já era certo continua: oficial passa, com porta, ponto no fim e maiúsculas
        listOf("https://www.itau.com.br:8443/", "https://www.itau.com.br./", "HTTPS://WWW.ITAU.COM.BR/", "https://exemplo.com.br/a?b=c\\d").forEach {
            assertEquals("\"$it\"", LinkGate.Step.PASS, step(it))
        }
    }

    @Test
    fun letrasDeOutroAlfabeto() {
        // "і" cirílico e "ú": sem o disfarce é o nome do banco, e o site não é o dele
        show("https://іtau.com.br/", DocCheck.Level.BAD)
        show("https://www.itaú.com.br/", DocCheck.Level.BAD)
        show("https://аpple.com/", DocCheck.Level.BAD)
        show("https://ｉｔａｕ.com.br/", DocCheck.Level.BAD)
        // nome com acento que não imita ninguém: para e pede para conferir
        show("https://pão.com.br/", DocCheck.Level.WARN)
        show("https://例え.jp/", DocCheck.Level.WARN)
        show("https://xn--tau-tpa.com.br/", DocCheck.Level.BAD)
    }

    @Test
    fun linkQueSoRepassa() {
        // site oficial que só repassa: vale o destino, e é ele que aparece
        show("https://www.google.com/url?q=https://itau-seguranca.xyz/login", DocCheck.Level.BAD, "itau-seguranca.xyz")
        show("https://l.facebook.com/l.php?u=https%3A%2F%2Fpremio.top%2Fresgate", DocCheck.Level.WARN, "premio.top")
        show("https://l.instagram.com/?u=https%253A%252F%252Fnubank.atualiza-cadastro.com%252F", DocCheck.Level.BAD, "nubank.atualiza-cadastro.com")
        show("https://www.youtube.com/redirect?event=x&q=https%3A%2F%2Fbit.ly%2F3abc", DocCheck.Level.WARN, "bit.ly")
        // repasse para site sem sinais: segue, e o aviso mostra o destino (não o "oficial")
        val ok = LinkGate.decide("https://www.google.com/url?q=https://exemplo.com.br/noticia", LinkGate.Mode.SMART)
        assertEquals(LinkGate.Step.PASS, ok.step)
        assertEquals("Hélio: abrindo exemplo.com.br (passando por www.google.com)", LinkGate.opening(ok.report!!))
        assertTrue(ok.report!!.findings.none { it.level == DocCheck.Level.GOOD })
        // repasse sem destino visível
        show("https://l.facebook.com/l.php?h=abc", DocCheck.Level.WARN)
        // dentro do mesmo site, e busca normal do Google: nada muda
        assertEquals(LinkGate.Step.PASS, step("https://www.google.com/url?q=https://www.google.com/maps"))
        assertEquals(LinkGate.Step.PASS, step("https://www.google.com/search?q=https://exemplo.com.br"))
        // qualquer site carregando um endereço de golpe dentro
        show("https://exemplo.com.br/sair?next=https://itau-seguranca.xyz/login", DocCheck.Level.BAD)
        // login por outro app (devolve para um endereço comum, até http local): não para
        assertEquals(LinkGate.Step.PASS, step("https://accounts.google.com/o/oauth2/v2/auth?client_id=1&redirect_uri=http%3A%2F%2F127.0.0.1%3A8080%2Fcb&scope=email"))
        assertEquals(LinkGate.Step.PASS, step("https://github.com/login/oauth/authorize?client_id=1&redirect_uri=https%3A%2F%2Fexemplo.com.br%2Fcb"))
        assertEquals("Hélio: abrindo exemplo.com.br", LinkGate.opening(LinkGate.decide("https://exemplo.com.br/", LinkGate.Mode.SMART).report!!))
    }

    @Test
    fun oficialOndeQualquerUmPublica() {
        listOf("https://docs.google.com/forms/d/e/x/viewform", "https://sites.google.com/view/banco", "https://alguem.github.io/pagina", "https://balde.s3.amazonaws.com/index.html").forEach {
            val v = LinkGate.decide(it, LinkGate.Mode.SMART)
            assertEquals("\"$it\"", LinkGate.Step.PASS, v.step)
            assertEquals("\"$it\" não leva o selo de oficial", DocCheck.Level.INFO, v.report!!.level)
            assertTrue(v.report!!.findings.first().text.contains("qualquer pessoa publica"))
        }
        show("https://drive.google.com/uc?export=download&id=1", DocCheck.Level.WARN)
        show("https://alguem.github.io/atualizacao.apk", DocCheck.Level.BAD)
        // o site oficial de verdade continua oficial
        assertEquals(DocCheck.Level.GOOD, LinkGate.decide("https://github.com/exemplo-hub", LinkGate.Mode.SMART).report!!.level)
        assertEquals(DocCheck.Level.GOOD, LinkGate.decide("https://www.google.com/maps", LinkGate.Mode.SMART).report!!.level)
    }

    @Test
    fun ordemParaORoteador() {
        // link de fora com caminho ou "?" para um aparelho de casa: para (pode trocar DNS ou senha do roteador)
        listOf("http://192.168.0.1/apply.cgi?dns=6.6.6.6&save=1", "http://192.168.0.1:80/goform/set?pwd=123", "http://10.0.0.1/reboot", "https://192.168.1.1/?acao=reset",
            "http://192.168.0.1\\apply.cgi").forEach {
            val v = LinkGate.decide(it, LinkGate.Mode.SMART)
            assertEquals("\"$it\"", LinkGate.Step.SHOW, v.step)
            assertTrue(v.report!!.findings.any { f -> f.text == LinkGate.LAN_ORDER })
        }
        // só a página inicial do aparelho segue
        listOf("http://192.168.0.1", "http://192.168.0.1/", "http://192.168.1.187:8080/", "https://192.168.0.1/").forEach { assertEquals("\"$it\"", LinkGate.Step.PASS, step(it)) }
    }

    @Test
    fun enderecoNumericoDisfarcado() {
        listOf("https://2130706433/", "https://0x7f000001/", "https://0x7f.0.0.1/", "https://[::1]/", "https://[2001:db8::1]:8443/x", "https://8.8.8.8/").forEach { show(it, DocCheck.Level.WARN) }
    }
}

