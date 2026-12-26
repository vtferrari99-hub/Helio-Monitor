package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Finding
import com.coffeelabs.monitor.data.DocCheck.Level
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ficha do site (1.18.0): antes de você se cadastrar num site novo, o Hélio olha a vitrine dele.
 * Lógica pura (sem Android), para dar para testar.
 *
 * O que dá para ver de fora: o endereço (golpe clássico, imitação de marca ou de site que você já usa), o cadeado
 * (TLS e certificado), os cabeçalhos de proteção, os cookies e para onde vai a senha do formulário.
 * O que NÃO dá: como o site guarda a sua senha. Por isso o ✅ diz "não achei problema", nunca "é seguro".
 * O Hélio só lê a página inicial, como um navegador: não testa senha, não varre portas, não procura página escondida.
 */
object SiteLogic {

    /** O que o Hélio viu ao abrir o site (uma visita, sem JavaScript e sem guardar cookies). */
    data class Visit(
        /** Endereço onde a visita terminou (depois dos redirecionamentos). */
        val finalUrl: String,
        /** Versão do cadeado ("TLSv1.3"). null = não deu para ler. */
        val tls: String? = null,
        val certIssuer: String? = null,
        /** Dias até o certificado vencer (negativo = vencido). */
        val certDaysLeft: Int? = null,
        /** Cabeçalhos da resposta, com o nome em minúsculas. */
        val headers: Map<String, String> = emptyMap(),
        /** Cada Set-Cookie como veio. */
        val cookies: List<String> = emptyList(),
        /** Para onde vai cada formulário com campo de senha (endereço completo). */
        val passwordForms: List<String> = emptyList(),
        /** Hosts por onde a visita passou antes de chegar (redirecionamentos). */
        val hops: List<String> = emptyList(),
        /** A visita não chegou ao fim (cadeado inválido, site fora do ar…). */
        val error: String? = null,
        /** O cadeado foi recusado pelo Android (certificado vencido, de outro site ou não confiável). */
        val badCert: Boolean = false,
        /** Um redirecionamento mandou para página sem cadeado (http://). */
        val toPlainHttp: Boolean = false,
        /** 1.19.0: sites de fora que a página carrega (script, iframe, formulário). */
        val thirdParty: List<String> = emptyList(),
        /** 1.19.0: endereços de API citados na própria página (sem abrir os scripts de fora). */
        val apiHints: List<String> = emptyList(),
    )

    /**
     * Detalhe de uma falha conhecida (1.20.0, CVEDB do Shodan): nota de gravidade (CVSS 0 a 10), se já está sendo explorada
     * por atacantes (lista KEV da CISA), a chance de ser explorada nos próximos 30 dias (EPSS, 0 a 1) e o resumo (em inglês).
     */
    data class Cve(val id: String, val cvss: Double? = null, val kev: Boolean = false, val epss: Double? = null, val summary: String = "", val published: String = "")

    /** Um vazamento conhecido do site (Have I Been Pwned). */
    data class Breach(val title: String, val date: String, val classes: List<String>)

    /**
     * Superfície exposta (1.19.0): o que o site deixa à mostra, só com dados públicos. Nada aqui foi varrido pelo Hélio:
     * subdomínios vêm dos certificados públicos (crt.sh), portas e falhas conhecidas da varredura semanal do Shodan
     * (InternetDB), vazamentos do Have I Been Pwned, e sites de fora e endereços de API da página que o Hélio já leu.
     */
    data class Surface(
        val subdomains: List<String> = emptyList(),
        /** Total de subdomínios achados (a lista guarda só os primeiros). */
        val subTotal: Int = 0,
        val ports: List<Int> = emptyList(),
        val vulns: List<String> = emptyList(),
        val tags: List<String> = emptyList(),
        val breaches: List<Breach> = emptyList(),
        val thirdParty: List<String> = emptyList(),
        val apiHints: List<String> = emptyList(),
        /** Fontes que não responderam desta vez. */
        val missing: List<String> = emptyList(),
        val time: Long = 0L,
        /** 1.20.0: detalhe das falhas conhecidas (as que o CVEDB respondeu). */
        val cves: List<Cve> = emptyList(),
    ) {
        /** As falhas, das mais graves para as mais leves: exploradas de verdade primeiro, depois a nota e a chance de exploração. Sem detalhe vão no fim. */
        val ranked: List<Cve> get() {
            val known = cves.associateBy { it.id }
            return vulns.map { known[it] ?: Cve(it) }.sortedWith(
                compareByDescending<Cve> { it.kev }.thenByDescending { it.cvss ?: -1.0 }.thenByDescending { it.epss ?: -1.0 }.thenByDescending { it.id },
            )
        }
    }

    /** Detalhe de uma falha (resposta JSON do CVEDB, /cve/{id}). null = resposta estranha. */
    fun parseCve(json: String): Cve? = runCatching {
        val o = JSONObject(json)
        val id = o.getString("cve_id").takeIf { it.startsWith("CVE-") } ?: return null
        fun num(k: String) = if (o.isNull(k)) null else o.optDouble(k).takeIf { !it.isNaN() }
        Cve(
            id, num("cvss") ?: num("cvss_v3") ?: num("cvss_v2"), o.optBoolean("kev", false), num("epss"),
            o.optString("summary").replace(Regex("\\s+"), " ").trim().take(600), o.optString("published_time").take(10),
        )
    }.getOrNull()

    /** Como a gravidade aparece para você ("crítica 9,8", "alta 7,5"). */
    fun severity(c: Cve): String {
        val v = c.cvss ?: return "sem nota"
        val name = when { v >= 9.0 -> "crítica"; v >= 7.0 -> "alta"; v >= 4.0 -> "média"; v > 0.0 -> "baixa"; else -> "sem nota" }
        return "$name ${String.format(java.util.Locale("pt", "BR"), "%.1f", v)}"
    }

    enum class Verdict(val icon: String, val label: String) {
        OK("✅", "Pode se cadastrar"),
        CAREFUL("⚠️", "Cadastre com cuidado"),
        NO("🚨", "Não cadastre"),
    }

    data class Ficha(val host: String, val url: String, val time: Long, val verdict: Verdict, val findings: List<Finding>, val opened: Boolean, val surface: Surface? = null) {
        val worst: Level get() = findings.maxOfOrNull { it.level.ordinal }?.let { Level.values()[it] } ?: Level.GOOD
    }

    const val MAX_FICHAS = 60
    /** Subdomínios guardados por ficha (o total fica à parte). */
    const val MAX_SUBS = 40

    // ---------- entrada ----------

    /** O endereço que você mandou, pronto para abrir (sempre https). null = não parece um site. */
    fun normalize(raw: String): String? {
        val t = raw.trim().trim('"', '\'', '<', '>', '(', ')', '.', ',', ';').replace(Regex("\\s+"), "")
        if (t.isEmpty() || t.length > 400) return null
        val noScheme = t.replace(Regex("(?i)^https?://"), "")
        val auth = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in auth) return "https://$noScheme" // o SafeCheck acusa o "@"; não abro
        val host = auth.substringBefore(':').lowercase().trimEnd('.')
        if (!Regex("^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?\\.[a-z]{2,24}$").matches(host) && !host.startsWith("xn--") && ".xn--" !in host) return null
        val rest = noScheme.substring(auth.length)
        return "https://$host${rest.ifEmpty { "/" }}"
    }

    fun hostOf(url: String): String? = DocCheck.host(url)

    /** O nome principal do site ("loja" em "www.loja.com.br"). */
    fun label(host: String): String {
        val parts = host.lowercase().removePrefix("www.").split('.')
        val sl = setOf("com", "net", "org", "gov", "edu", "co", "art", "blog", "app", "dev", "ind", "eng", "med", "adv")
        return when {
            parts.size >= 3 && parts[parts.size - 2] in sl -> parts[parts.size - 3]
            parts.size >= 2 -> parts[parts.size - 2]
            else -> parts.first()
        }
    }

    /** Domínio que se registra ("loja.com.br" em "www.loja.com.br"). */
    fun site(host: String): String {
        val parts = host.lowercase().removePrefix("www.").split('.')
        val sl = setOf("com", "net", "org", "gov", "edu", "co", "art", "blog", "app", "dev", "ind", "eng", "med", "adv")
        return if (parts.size >= 3 && parts[parts.size - 2] in sl) parts.takeLast(3).joinToString(".") else parts.takeLast(2).joinToString(".")
    }

    private fun unleet(s: String) = s.replace('0', 'o').replace('1', 'l').replace('3', 'e').replace('4', 'a').replace('5', 's').replace("rn", "m").replace("vv", "w")

    /** Distância de edição de até 1 (troca, falta ou sobra uma letra). */
    private fun near(a: String, b: String): Boolean {
        if (a == b) return true
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0; var j = 0; var diff = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++diff > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return diff + (a.length - i) + (b.length - j) <= 1
    }

    /**
     * O site imita um que você já usa? Compara o nome principal (com troca de 0/o, 1/l, rn/m…) e o nome "com enfeite"
     * (loja-ofertas, loja-oficial). Devolve o site conhecido que ele imita, ou null.
     */
    fun lookAlike(host: String, known: Collection<String>): String? {
        val me = site(host)
        val mine = unleet(label(host).replace("-", ""))
        if (mine.length < 4) return null
        for (k in known) {
            val ks = site(k)
            if (ks == me) return null // é o próprio site
        }
        for (k in known) {
            val ks = site(k)
            val kl = unleet(label(k).replace("-", ""))
            if (kl.length < 4) continue
            if (mine == kl || near(mine, kl)) return ks
            // "lojax-ofertas", "lojaxoficial": o nome conhecido inteiro dentro do nome novo
            if (kl.length >= 5 && mine.length > kl.length && mine.contains(kl)) return ks
        }
        return null
    }

    // ---------- página ----------

    private val formRx = Regex("(?is)<form\\b([^>]*)>(.*?)</form>")
    private val pwRx = Regex("(?is)<input\\b[^>]*type\\s*=\\s*[\"']?password")
    private val actionRx = Regex("(?is)\\baction\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")

    /** Para onde vão os formulários com campo de senha (endereços completos, a partir de [base]). */
    fun passwordForms(html: String, base: String): List<String> =
        formRx.findAll(html.take(MAX_HTML)).filter { pwRx.containsMatchIn(it.groupValues[2]) }.map { m ->
            val a = actionRx.find(m.groupValues[1])?.let { it.groupValues[1].ifEmpty { it.groupValues[2] }.ifEmpty { it.groupValues[3] } }.orEmpty().trim()
            resolve(base, a)
        }.distinct().take(5).toList()

    /** Campo de senha fora de formulário (montado por script): só para dizer que a página pede senha. */
    fun asksPassword(html: String): Boolean = pwRx.containsMatchIn(html.take(MAX_HTML))

    const val MAX_HTML = 512 * 1024

    fun resolve(base: String, ref: String): String = when {
        ref.isEmpty() || ref.startsWith("#") -> base
        Regex("(?i)^https?://").containsMatchIn(ref) -> ref
        ref.startsWith("//") -> "https:$ref"
        Regex("(?i)^(javascript|data):").containsMatchIn(ref) -> base
        ref.startsWith("/") -> base.substringBefore("://") + "://" + base.substringAfter("://").substringBefore('/') + ref
        else -> base.substringBeforeLast('/') + "/" + ref
    }

    /** Cookies sem a marca Secure (podem sair sem cadeado). */
    fun insecureCookies(cookies: List<String>): Int = cookies.count { c -> !Regex("(?i);\\s*secure\\b").containsMatchIn(c) }

    /** O servidor conta a versão do programa dele ("Apache/2.4.29")? */
    fun serverVersion(headers: Map<String, String>): String? =
        (headers["server"] ?: headers["x-powered-by"])?.takeIf { Regex("/\\d+(\\.\\d+)").containsMatchIn(it) }?.take(40)

    // ---------- superfície exposta (1.19.0) ----------

    private val srcRx = Regex("(?is)<(?:script|iframe)\\b[^>]*\\bsrc\\s*=\\s*[\"']?([^\"'\\s>]+)")
    private val apiRx = Regex("[\"'`]((?:https?://[a-z0-9.-]+)?[a-z0-9_./-]*?(?:/api/|/graphql|/rest/|/v[0-9]+/)[a-z0-9_./-]*)[\"'`?#]", RegexOption.IGNORE_CASE)
    private val apiHostRx = Regex("[\"'`](https?://api\\.[a-z0-9.-]+[a-z0-9_./-]*)[\"'`?#]", RegexOption.IGNORE_CASE)

    /** Sites de fora que a página carrega (script, iframe) ou para onde manda formulário. */
    fun thirdParty(html: String, base: String): List<String> {
        val mine = hostOf(base)?.let { site(it) } ?: return emptyList()
        val h = html.take(MAX_HTML)
        val refs = srcRx.findAll(h).map { it.groupValues[1] } + formRx.findAll(h).mapNotNull { m ->
            actionRx.find(m.groupValues[1])?.let { it.groupValues[1].ifEmpty { it.groupValues[2] }.ifEmpty { it.groupValues[3] } }
        }
        return refs.map { resolve(base, it.trim()) }.mapNotNull { hostOf(it) }.filter { site(it) != mine }.distinct().sorted().take(20).toList()
    }

    /** Endereços de API citados na página ("/api/v1/login", "https://api.loja.com/…", "/graphql"). Sem query nem segredos. */
    fun apiHints(html: String): List<String> {
        val h = html.take(MAX_HTML)
        return (apiRx.findAll(h).map { it.groupValues[1] } + apiHostRx.findAll(h).map { it.groupValues[1] })
            .map { it.substringBefore('?').substringBefore('#').trimEnd('/').take(80) }
            .filter { it.length >= 4 && !Regex("\\.(js|css|png|jpe?g|svg|gif|webp|woff2?)$", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            .distinct().take(10).toList()
    }

    /** Subdomínios do site nos certificados públicos (resposta JSON do crt.sh). */
    fun parseCrt(json: String, site: String): List<String> = runCatching {
        val a = JSONArray(json)
        val out = sortedSetOf<String>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            (o.optString("name_value") + "\n" + o.optString("common_name")).split('\n').forEach { raw ->
                val n = raw.trim().lowercase().removePrefix("*.").trimEnd('.')
                if (n.isNotEmpty() && '@' !in n && ' ' !in n && (n == site || n.endsWith(".$site"))) out += n
            }
        }
        out.toList()
    }.getOrDefault(emptyList())

    /** Portas, falhas conhecidas (CVE) e marcas do servidor (resposta JSON do InternetDB). */
    fun parseInternetDb(json: String): Triple<List<Int>, List<String>, List<String>> = runCatching {
        val o = JSONObject(json)
        fun ints(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
        fun strs(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        Triple(ints("ports").filter { it in 1..65535 }.sorted(), strs("vulns").filter { it.startsWith("CVE-") }.sorted(), strs("tags"))
    }.getOrDefault(Triple(emptyList(), emptyList(), emptyList()))

    /** Vazamentos do site (resposta JSON do Have I Been Pwned, /breaches?Domain=). */
    fun parseBreaches(json: String): List<Breach> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
            val dc = o.optJSONArray("DataClasses")
            Breach(o.optString("Title").ifEmpty { o.optString("Name") }, o.optString("BreachDate"), dc?.let { d -> (0 until d.length()).map { d.optString(it) } }.orEmpty())
        }.sortedByDescending { it.date }
    }.getOrDefault(emptyList())

    /** Nomes que não deviam estar à mostra na internet. */
    private val riskyWords = setOf(
        "admin", "adm", "painel", "panel", "staging", "stage", "stg", "dev", "test", "teste", "testes", "homolog", "homologacao", "hml", "qa", "uat",
        "internal", "interno", "intranet", "vpn", "jenkins", "gitlab", "git", "phpmyadmin", "pma", "db", "mysql", "sql", "backup", "bkp", "old", "beta",
        "debug", "grafana", "kibana", "elastic", "swagger", "docs-api", "sandbox",
    )

    fun riskySubs(subs: List<String>, site: String): List<String> = subs.filter { n ->
        n != site && n.removeSuffix(".$site").split('.', '-').any { it in riskyWords }
    }

    /** Portas que nunca deviam ficar abertas para a internet num site de cadastro (banco de dados, acesso remoto…). */
    val badPorts = mapOf(
        23 to "Telnet", 445 to "compartilhamento de arquivos (SMB)", 1433 to "banco SQL Server", 2375 to "Docker sem senha", 3306 to "banco MySQL",
        3389 to "área de trabalho remota", 5432 to "banco PostgreSQL", 5900 to "VNC", 6379 to "banco Redis", 9200 to "Elasticsearch",
        11211 to "Memcached", 27017 to "banco MongoDB",
    )
    val notePorts = mapOf(21 to "FTP", 22 to "SSH", 25 to "e-mail (SMTP)", 8080 to "servidor de teste (8080)", 8443 to "painel alternativo (8443)")

    fun surfaceFindings(s: Surface, site: String): List<Finding> {
        val f = mutableListOf<Finding>()
        val cdn = "cdn" in s.tags
        s.ports.mapNotNull { p -> badPorts[p]?.let { "$p ($it)" } }.takeIf { it.isNotEmpty() && !cdn }?.let {
            f += Finding(Level.BAD, "Servidor com porta que não devia estar aberta: ${it.joinToString(", ")} (Shodan).")
        }
        s.ports.mapNotNull { p -> notePorts[p]?.let { "$p ($it)" } }.takeIf { it.isNotEmpty() && !cdn }?.let {
            f += Finding(Level.INFO, "Outras portas abertas: ${it.joinToString(", ")} (Shodan).")
        }
        val ranked = s.ranked
        val kev = ranked.count { it.kev }
        val critical = ranked.count { (it.cvss ?: 0.0) >= 9.0 }
        if (kev > 0) f += Finding(Level.BAD, "$kev falha(s) do servidor já são exploradas por atacantes (lista KEV da CISA): ${ranked.filter { it.kev }.take(3).joinToString(", ") { it.id }}.")
        if (s.vulns.isNotEmpty()) f += Finding(Level.WARN, "${s.vulns.size} falha(s) conhecida(s) no programa do servidor, pela versão (Shodan)" +
            (if (critical > 0) ", $critical crítica(s)" else "") + ": ${ranked.take(3).joinToString(", ") { it.id }}${if (s.vulns.size > 3) "…" else ""}.")
        if ("eol-product" in s.tags) f += Finding(Level.WARN, "O servidor usa programa sem suporte do fabricante (Shodan).")
        riskySubs(s.subdomains, site).takeIf { it.isNotEmpty() }?.let {
            f += Finding(Level.WARN, "Deixa à mostra: ${it.take(4).joinToString(", ")}${if (it.size > 4) " e mais ${it.size - 4}" else ""} (certificados públicos).")
        }
        s.breaches.firstOrNull()?.let { b ->
            val what = b.classes.take(3).joinToString(", ").lowercase()
            f += Finding(Level.WARN, "Vazou dados em ${b.date.take(4)}${if (what.isNotEmpty()) " ($what)" else ""}${if (s.breaches.size > 1) ", e mais ${s.breaches.size - 1} vez(es)" else ""} (Have I Been Pwned).")
        }
        if (s.apiHints.isNotEmpty()) f += Finding(Level.INFO, "A página cita ${s.apiHints.size} endereço(s) de API.")
        if (s.thirdParty.isNotEmpty()) f += Finding(Level.INFO, "Carrega ${s.thirdParty.size} site(s) de fora.")
        if (cdn) f += Finding(Level.INFO, "Fica atrás de uma CDN: as portas vistas são dela, não do servidor do site.")
        return f
    }

    // ---------- achados e nota ----------

    /**
     * Junta tudo numa lista de achados, do mais grave para o mais leve.
     * [link] = a análise do endereço (SafeCheck). [visit] = null quando o Hélio não abriu o site.
     */
    fun findings(host: String, link: List<Finding>, visit: Visit?, known: Collection<String>, surface: Surface? = null): List<Finding> {
        val f = mutableListOf<Finding>()
        f += link.filter { it.level != Level.INFO } // "não achei sinais no endereço" sai: a ficha diz mais que isso
        lookAlike(host, known)?.let { f += Finding(Level.BAD, "Parece $it, que você já usa, mas é outro site ($host).") }
        visit?.let { v -> f += visitFindings(host, v) }
        surface?.let { f += surfaceFindings(it, site(host)) }
        if (f.none { it.level == Level.BAD || it.level == Level.WARN } && visit != null && visit.error == null) {
            f += Finding(Level.GOOD, "Cadeado em dia${visit.tls?.let { " ($it)" }.orEmpty()}${visit.certIssuer?.let { ", certificado de $it" }.orEmpty()}.")
        }
        return f.distinctBy { it.text }.sortedByDescending { it.level.ordinal }
    }

    fun visitFindings(host: String, v: Visit): List<Finding> {
        val f = mutableListOf<Finding>()
        if (v.badCert) f += Finding(Level.BAD, "O cadeado é inválido (certificado vencido, de outro site ou não confiável). O navegador também avisaria.")
        if (v.toPlainHttp) f += Finding(Level.BAD, "O site manda você para uma página sem cadeado (http).")
        if (v.error != null && !v.badCert && !v.toPlainHttp) f += Finding(Level.WARN, "Não consegui abrir o site: ${v.error}.")
        if (v.error != null) return f
        val finalHost = hostOf(v.finalUrl) ?: host
        if (site(finalHost) != site(host)) f += Finding(Level.WARN, "Ao abrir, o site leva para outro endereço: $finalHost.")
        v.tls?.let { t -> if (t in setOf("TLSv1", "TLSv1.1", "SSLv3")) f += Finding(Level.BAD, "Cadeado antigo ($t): já não é considerado seguro.") }
        v.certDaysLeft?.let { d ->
            if (d < 0) f += Finding(Level.BAD, "Certificado vencido há ${-d} dia(s).")
            else if (d < 7) f += Finding(Level.INFO, "O certificado vence em $d dia(s) (costuma ser renovado sozinho).")
        }
        val h = v.headers
        if ("strict-transport-security" !in h) f += Finding(Level.WARN, "Sem HSTS: o navegador pode abrir a versão sem cadeado do site.")
        val csp = h["content-security-policy"].orEmpty()
        if (csp.isEmpty()) f += Finding(Level.INFO, "Sem CSP (política que bloqueia script de fora).")
        if ("x-frame-options" !in h && "frame-ancestors" !in csp) f += Finding(Level.INFO, "Pode ser embutido em outra página (risco de clique disfarçado).")
        if ("x-content-type-options" !in h) f += Finding(Level.INFO, "Sem nosniff (proteção contra arquivo disfarçado).")
        serverVersion(h)?.let { f += Finding(Level.INFO, "Mostra a versão do servidor ($it): ajuda quem procura falha.") }
        insecureCookies(v.cookies).takeIf { it > 0 }?.let { f += Finding(Level.WARN, "$it cookie(s) sem a marca Secure: podem viajar sem cadeado.") }
        for (target in v.passwordForms) {
            val th = hostOf(target)
            when {
                target.startsWith("http://", true) -> f += Finding(Level.BAD, "O formulário de senha envia sem cadeado (http).")
                th != null && site(th) != site(finalHost) -> f += Finding(Level.BAD, "O formulário de senha envia para outro site ($th).")
            }
        }
        return f
    }

    /** Avisos leves: sozinhos não tiram o ✅ (muito site sério não tem HSTS ou marca algum cookie sem Secure). */
    private fun minor(f: Finding) = f.text.startsWith("Sem HSTS") || "sem a marca Secure" in f.text

    fun verdict(findings: List<Finding>): Verdict {
        val warns = findings.filter { it.level == Level.WARN }
        return when {
            findings.any { it.level == Level.BAD } -> Verdict.NO
            warns.size >= 2 || warns.any { !minor(it) } -> Verdict.CAREFUL
            else -> Verdict.OK
        }
    }

    /** A fala do Hélio: a nota, o motivo principal e o lembrete da senha única. */
    fun speak(f: Ficha): String {
        val top = f.findings.firstOrNull { it.level == Level.BAD } ?: f.findings.firstOrNull { it.level == Level.WARN }
        val why = top?.text?.trimEnd('.')?.replaceFirstChar { it.lowercase() }
        return when (f.verdict) {
            Verdict.OK -> "✅ Pode se cadastrar em ${f.host}: não achei problema no que ele mostra por fora. Use uma senha só dele."
            Verdict.CAREFUL -> if (!f.opened) "⚠️ Ficha pela metade de ${f.host}: $why."
                else "⚠️ Cadastre com cuidado em ${f.host}: $why. Senha única e nada de cartão salvo."
            Verdict.NO -> "🚨 Não cadastre em ${f.host}: $why." + if (!f.opened) " Nem abri o site." else ""
        }
    }

    // ---------- guardar ----------

    fun encode(list: List<Ficha>): String = JSONArray().also { a ->
        list.takeLast(MAX_FICHAS).forEach { x ->
            val fs = JSONArray()
            x.findings.forEach { fs.put(JSONObject().put("l", it.level.name).put("t", it.text)) }
            val o = JSONObject().put("h", x.host).put("u", x.url).put("at", x.time).put("v", x.verdict.name).put("o", x.opened).put("f", fs)
            x.surface?.let { o.put("s", encodeSurface(it)) }
            a.put(o)
        }
    }.toString()

    fun decode(s: String?): List<Ficha> = runCatching {
        val a = JSONArray(s ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val fs = o.optJSONArray("f") ?: JSONArray()
            Ficha(
                o.getString("h"), o.optString("u"), o.optLong("at"),
                runCatching { Verdict.valueOf(o.getString("v")) }.getOrDefault(Verdict.CAREFUL),
                (0 until fs.length()).mapNotNull { j -> fs.optJSONObject(j)?.let { Finding(runCatching { Level.valueOf(it.getString("l")) }.getOrDefault(Level.INFO), it.optString("t")) } },
                o.optBoolean("o"),
                o.optJSONObject("s")?.let(::decodeSurface),
            )
        }.takeLast(MAX_FICHAS)
    }.getOrDefault(emptyList())

    private fun encodeSurface(s: Surface): JSONObject = JSONObject()
        .put("sd", JSONArray(s.subdomains)).put("st", s.subTotal).put("p", JSONArray(s.ports)).put("cv", JSONArray(s.vulns)).put("tg", JSONArray(s.tags))
        .put("b", JSONArray().also { a -> s.breaches.forEach { a.put(JSONObject().put("t", it.title).put("d", it.date).put("c", JSONArray(it.classes))) } })
        .put("tp", JSONArray(s.thirdParty)).put("api", JSONArray(s.apiHints)).put("m", JSONArray(s.missing)).put("at", s.time)
        .put("cd", JSONArray().also { a -> s.cves.forEach { c -> a.put(JSONObject().put("i", c.id).put("s", c.cvss ?: JSONObject.NULL).put("k", c.kev).put("e", c.epss ?: JSONObject.NULL).put("t", c.summary).put("p", c.published)) } })

    private fun decodeSurface(o: JSONObject): Surface {
        fun strs(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val b = o.optJSONArray("b") ?: JSONArray()
        return Surface(
            strs("sd"), o.optInt("st"), o.optJSONArray("p")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty(), strs("cv"), strs("tg"),
            (0 until b.length()).mapNotNull { b.optJSONObject(it) }.map { x -> Breach(x.optString("t"), x.optString("d"), x.optJSONArray("c")?.let { c -> (0 until c.length()).map { c.optString(it) } }.orEmpty()) },
            strs("tp"), strs("api"), strs("m"), o.optLong("at"),
            (o.optJSONArray("cd") ?: JSONArray()).let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { c ->
                    Cve(c.optString("i"), if (c.isNull("s")) null else c.optDouble("s"), c.optBoolean("k"), if (c.isNull("e")) null else c.optDouble("e"), c.optString("t"), c.optString("p"))
                }
            },
        )
    }

    /** Junta a ficha nova à lista: a mais nova de cada site fica, a anterior sai. */
    fun keep(list: List<Ficha>, f: Ficha): List<Ficha> = (list.filter { it.host != f.host } + f).takeLast(MAX_FICHAS)

    /** Sites que você já usa, para pegar imitação: os que passaram com ✅. */
    fun known(list: List<Ficha>): List<String> = list.filter { it.verdict == Verdict.OK }.map { it.host }
}
