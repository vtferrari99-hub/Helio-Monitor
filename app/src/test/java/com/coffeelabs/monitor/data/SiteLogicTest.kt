package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Finding
import com.coffeelabs.monitor.data.DocCheck.Level
import com.coffeelabs.monitor.data.SiteLogic.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteLogicTest {
    private val good = mapOf(
        "strict-transport-security" to "max-age=31536000",
        "content-security-policy" to "default-src 'self'; frame-ancestors 'none'",
        "x-content-type-options" to "nosniff",
    )

    @Test fun endereco() {
        assertEquals("https://loja.com.br/", SiteLogic.normalize("loja.com.br"))
        assertEquals("https://loja.com.br/cadastro", SiteLogic.normalize("http://Loja.com.br/cadastro"))
        assertNull(SiteLogic.normalize("oi tudo bem"))
        assertNull(SiteLogic.normalize("192.168.0.1"))
        assertEquals("loja", SiteLogic.label("www.loja.com.br"))
        assertEquals("loja.com.br", SiteLogic.site("conta.loja.com.br"))
        assertEquals("loja.com", SiteLogic.site("www.loja.com"))
    }

    @Test fun imitacao() {
        val known = listOf("www.mercadoria.com.br", "lojinha.com")
        assertEquals("mercadoria.com.br", SiteLogic.lookAlike("mercad0ria.com", known))
        assertEquals("mercadoria.com.br", SiteLogic.lookAlike("mercadoria-ofertas.shop", known))
        assertEquals("lojinha.com", SiteLogic.lookAlike("lojjinha.com", known))
        assertNull(SiteLogic.lookAlike("conta.mercadoria.com.br", known)) // o próprio site
        assertNull(SiteLogic.lookAlike("padaria.com", known))
    }

    @Test fun formularioDeSenha() {
        val html = """<form action="/entrar" method=post><input type="password" name=s></form>
            <form action='https://coleta.ru/x'><input type=password></form><form action="/busca"><input name=q></form>"""
        val f = SiteLogic.passwordForms(html, "https://loja.com.br/cadastro")
        assertEquals(listOf("https://loja.com.br/entrar", "https://coleta.ru/x"), f)
        val v = SiteLogic.Visit("https://loja.com.br/", tls = "TLSv1.3", headers = good, passwordForms = f)
        assertTrue(SiteLogic.visitFindings("loja.com.br", v).any { it.level == Level.BAD && "coleta.ru" in it.text })
    }

    @Test fun notaDoSite() {
        val ok = SiteLogic.findings("loja.com.br", emptyList(), SiteLogic.Visit("https://loja.com.br/", tls = "TLSv1.3", certIssuer = "Let's Encrypt", certDaysLeft = 60, headers = good), emptyList())
        assertEquals(Verdict.OK, SiteLogic.verdict(ok))
        // só falta o HSTS: aviso leve, continua ✅
        val noHsts = SiteLogic.findings("loja.com.br", emptyList(), SiteLogic.Visit("https://loja.com.br/", tls = "TLSv1.3", headers = good - "strict-transport-security"), emptyList())
        assertEquals(Verdict.OK, SiteLogic.verdict(noHsts))
        // HSTS + cookie sem Secure: dois avisos, cuidado
        val two = SiteLogic.findings("loja.com.br", emptyList(), SiteLogic.Visit("https://loja.com.br/", headers = good - "strict-transport-security", cookies = listOf("sid=1; HttpOnly")), emptyList())
        assertEquals(Verdict.CAREFUL, SiteLogic.verdict(two))
        // cadeado inválido: não cadastre
        val bad = SiteLogic.findings("loja.com.br", emptyList(), SiteLogic.Visit("https://loja.com.br/", error = "cadeado inválido", badCert = true), emptyList())
        assertEquals(Verdict.NO, SiteLogic.verdict(bad))
        // TLS antigo e certificado vencido
        val old = SiteLogic.visitFindings("loja.com.br", SiteLogic.Visit("https://loja.com.br/", tls = "TLSv1", certDaysLeft = -3, headers = good))
        assertEquals(2, old.count { it.level == Level.BAD })
        // leva para outro site: cuidado
        val away = SiteLogic.findings("loja.com.br", emptyList(), SiteLogic.Visit("https://outra.com/", headers = good), emptyList())
        assertEquals(Verdict.CAREFUL, SiteLogic.verdict(away))
        // endereço que o SafeCheck já acusa: não cadastre, mesmo sem abrir
        val link = SafeCheck.link("https://nubank-seguranca.xyz/login").findings
        assertEquals(Verdict.NO, SiteLogic.verdict(SiteLogic.findings("nubank-seguranca.xyz", link, null, emptyList())))
    }

    @Test fun fala() {
        val f = SiteLogic.Ficha("loja.com.br", "https://loja.com.br/", 1L, Verdict.CAREFUL, listOf(Finding(Level.WARN, "Ao abrir, o site leva para outro endereço: outra.com.")), true)
        assertTrue(SiteLogic.speak(f).startsWith("⚠️ Cadastre com cuidado em loja.com.br: ao abrir"))
        val half = f.copy(opened = false, findings = listOf(Finding(Level.WARN, "Só olhei o endereço, porque o conector Ficha do site está desligado (aba APIs).")))
        assertTrue(SiteLogic.speak(half), SiteLogic.speak(half).startsWith("⚠️ Ficha pela metade de loja.com.br: só olhei"))
        assertTrue(SiteLogic.speak(f.copy(verdict = Verdict.OK)).contains("senha só dele"))
    }

    @Test fun guardar() {
        val a = SiteLogic.Ficha("a.com", "https://a.com/", 1L, Verdict.OK, listOf(Finding(Level.GOOD, "Cadeado em dia.")), true)
        val b = SiteLogic.Ficha("b.com", "https://b.com/", 2L, Verdict.NO, listOf(Finding(Level.BAD, "x")), false)
        val list = SiteLogic.keep(SiteLogic.keep(listOf(a), b), a.copy(time = 3L))
        assertEquals(listOf("b.com", "a.com"), list.map { it.host })
        assertEquals(list, SiteLogic.decode(SiteLogic.encode(list)))
        assertEquals(listOf("a.com"), SiteLogic.known(list))
        assertTrue(SiteLogic.decode("lixo").isEmpty())
    }

    @Test fun superficieDosDadosPublicos() {
        val crt = """[{"name_value":"loja.com.br\nwww.loja.com.br","common_name":"loja.com.br"},{"name_value":"*.loja.com.br\nadmin.loja.com.br"},
            {"name_value":"staging-api.loja.com.br"},{"name_value":"outra.com"},{"name_value":"homolog.loja.com.br"}]"""
        val subs = SiteLogic.parseCrt(crt, "loja.com.br")
        assertEquals(listOf("admin.loja.com.br", "homolog.loja.com.br", "loja.com.br", "staging-api.loja.com.br", "www.loja.com.br"), subs)
        assertEquals(listOf("admin.loja.com.br", "homolog.loja.com.br", "staging-api.loja.com.br"), SiteLogic.riskySubs(subs, "loja.com.br"))
        assertTrue(SiteLogic.parseCrt("lixo", "loja.com.br").isEmpty())

        val (ports, vulns, tags) = SiteLogic.parseInternetDb("""{"ip":"1.2.3.4","ports":[443,3306,80],"vulns":["CVE-2023-1","CVE-2021-2"],"tags":["eol-product"]}""")
        assertEquals(listOf(80, 443, 3306), ports)
        assertEquals(listOf("CVE-2021-2", "CVE-2023-1"), vulns)
        val br = SiteLogic.parseBreaches("""[{"Name":"Loja","Title":"Loja","BreachDate":"2021-05-01","DataClasses":["Email addresses","Passwords"]},{"Title":"Loja 2","BreachDate":"2023-02-01","DataClasses":[]}]""")
        assertEquals(listOf("2023-02-01", "2021-05-01"), br.map { it.date })

        val sf = SiteLogic.Surface(subs, subs.size, ports, vulns, tags, br, listOf("cdn.pagamentos.com"), listOf("/api/v1/login"), time = 5L)
        val fs = SiteLogic.surfaceFindings(sf, "loja.com.br")
        assertTrue(fs.any { it.level == Level.BAD && "3306" in it.text })
        assertTrue(fs.any { it.level == Level.WARN && "admin.loja.com.br" in it.text })
        assertTrue(fs.any { it.level == Level.WARN && "Vazou dados em 2023" in it.text })
        assertTrue(fs.any { it.level == Level.WARN && "sem suporte" in it.text })
        assertEquals(Verdict.NO, SiteLogic.verdict(SiteLogic.findings("loja.com.br", emptyList(), null, emptyList(), sf)))
        // atrás de CDN: as portas são da CDN, não contam contra o site
        val cdn = sf.copy(tags = listOf("cdn"), vulns = emptyList(), breaches = emptyList(), subdomains = listOf("www.loja.com.br"))
        assertTrue(SiteLogic.surfaceFindings(cdn, "loja.com.br").none { it.level == Level.BAD || it.level == Level.WARN })

        // fica guardada na ficha e volta igual
        val f = SiteLogic.Ficha("loja.com.br", "https://loja.com.br/", 9L, Verdict.NO, fs, true, sf)
        assertEquals(f, SiteLogic.decode(SiteLogic.encode(listOf(f))).single())
    }

    @Test fun paginaSitesDeForaEApis() {
        val html = """<script src="https://cdn.pagamentos.com/x.js"></script><script src="/js/app.js"></script><iframe src="//track.ads.net/p"></iframe>
            <script>fetch("/api/v2/produtos?x=1"); const g = '/graphql'; const u = "https://api.loja.com.br/v1/user"; const i = "/img/logo.png"</script>"""
        assertEquals(listOf("cdn.pagamentos.com", "track.ads.net"), SiteLogic.thirdParty(html, "https://www.loja.com.br/"))
        val api = SiteLogic.apiHints(html)
        assertTrue(api.toString(), "/api/v2/produtos" in api && "/graphql" in api && "https://api.loja.com.br/v1/user" in api)
        assertTrue(api.none { it.endsWith(".png") })
    }

    @Test fun falhasEmOrdemDeRiscoERelatorio() {
        val c = SiteLogic.parseCve("""{"cve_id":"CVE-2021-41773","summary":"Path traversal  in Apache 2.4.49","cvss":7.5,"cvss_v3":7.5,"epss":0.94,"kev":true,"published_time":"2021-10-05T09:15:00"}""")!!
        assertEquals(7.5, c.cvss!!, 0.001)
        assertTrue(c.kev)
        assertEquals("Path traversal in Apache 2.4.49", c.summary)
        assertEquals("2021-10-05", c.published)
        assertNull(SiteLogic.parseCve("""{"detail":"Not found"}"""))
        assertEquals("crítica 9,8", SiteLogic.severity(SiteLogic.Cve("CVE-1", cvss = 9.8)))
        assertEquals("sem nota", SiteLogic.severity(SiteLogic.Cve("CVE-1")))

        // 33 falhas: a explorada vem primeiro, depois a nota; sem detalhe vão no fim
        val ids = (1..33).map { "CVE-2020-%04d".format(it) }
        val details = listOf(SiteLogic.Cve(ids[5], cvss = 9.8), SiteLogic.Cve(ids[7], cvss = 5.0), SiteLogic.Cve(ids[9], cvss = 7.5, kev = true))
        val sf = SiteLogic.Surface(vulns = ids, cves = details)
        assertEquals(listOf(ids[9], ids[5], ids[7]), sf.ranked.take(3).map { it.id })
        assertEquals(33, sf.ranked.size)
        val fs = SiteLogic.surfaceFindings(sf, "loja.com.br")
        assertTrue(fs.any { it.level == Level.BAD && "exploradas por atacantes" in it.text && ids[9] in it.text })
        assertTrue(fs.any { it.level == Level.WARN && "33 falha(s)" in it.text && "1 crítica" in it.text })

        // guardado e lido de volta com o detalhe
        val f = SiteLogic.Ficha("loja.com.br", "https://loja.com.br/", 9L, SiteLogic.verdict(fs), fs, true, sf)
        assertEquals(f, SiteLogic.decode(SiteLogic.encode(listOf(f))).single())

        // o relatório traz a lista inteira, sem cortar
        val lines = SiteReport.lines(f, 10L)
        assertEquals(SiteReport.Style.TITLE, lines.first().style)
        assertTrue(ids.all { id -> lines.any { id in it.text } })
        assertTrue(lines.any { it.style == SiteReport.Style.BAD && ids[9] in it.text && "KEV" in it.text })
        assertTrue(lines.any { "Have I Been Pwned" in it.text })
        assertTrue(Regex("^relatorio-loja\\.com\\.br-\\d{8}\\.pdf$").matches(SiteReport.fileName(f, 10L)))
    }
}
