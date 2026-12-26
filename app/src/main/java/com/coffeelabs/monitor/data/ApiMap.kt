package com.coffeelabs.monitor.data

/**
 * APIs do app (1.31.0): com quem o app fala, montado a partir do que está ESCRITO nele — endereços no código (DEX),
 * nas bibliotecas nativas (.so) e nos arquivos de configuração, mais os caminhos que o Retrofit declara
 * (`@GET("v1/pix")`). Para cada servidor: o serviço (o próprio app, Google, pagamento, rastreamento…), os caminhos
 * e os avisos (sem cadeado, conexão em tempo real, chave ou senha no link).
 *
 * Só lista: o Hélio nunca chama essas APIs. Chave ou senha no link aparece só pelo nome do campo, nunca o valor.
 * Lógica pura (sem Android).
 */
object ApiMap {

    enum class Servico(val label: String) {
        PROPRIO("Do próprio app"), PAGAMENTO("Pagamento"), MENSAGEM("Telegram/Discord"), RASTREIO("Anúncio ou rastreamento"),
        GOOGLE("Google/Firebase"), NUVEM("Nuvem"), REDE_SOCIAL("Rede social"), OUTRO("Outro"),
    }

    data class Servidor(
        val host: String,
        val servico: Servico,
        /** "/v1/login", "/v1/pix"… (sem o que vem depois do "?"). */
        val caminhos: List<String>,
        /** Só aparece com http:// ou ws:// (sem cadeado). */
        val semCadeado: Boolean,
        /** Conexão em tempo real (ws:// ou wss://). */
        val tempoReal: Boolean,
        /** Nomes dos campos com chave, token ou senha no link ("key", "token", "usuário e senha"); nunca o valor. */
        val segredos: List<String>,
        /** Onde está escrito: "código", "nativo libx.so", "arquivo config.json". */
        val onde: List<String>,
    )

    /** Uma chamada declarada no código pelo Retrofit: verbo, caminho e a interface onde está. */
    data class Chamada(val verbo: String, val caminho: String, val classe: String)

    data class Mapa(val servidores: List<Servidor>, val chamadas: List<Chamada>, val usaRetrofit: Boolean) {
        val vazio get() = servidores.isEmpty() && chamadas.isEmpty()
    }

    const val MAX_SERVIDORES = 60
    const val MAX_CAMINHOS = 10
    const val MAX_CHAMADAS = 200

    private val urlRx = Regex("(?:https?|wss?)://[^\\s\"'<>\\\\`|^]{3,300}", RegexOption.IGNORE_CASE)

    /** Os endereços que aparecem num texto qualquer (código, arquivo ou biblioteca). */
    fun urls(texto: String): List<String> = urlRx.findAll(texto).map { it.value.trimEnd('.', ',', ';', ')', ']') }.toList()

    /**
     * Os endereços dentro de um arquivo binário (biblioteca .so, arquivo do app), sem transformar tudo em texto:
     * acha cada "://" e lê só a volta dele. No máximo [max] endereços.
     */
    fun urlsIn(b: ByteArray, max: Int = 300): List<String> {
        val out = ArrayList<String>()
        fun ok(c: Int) = c in 0x21..0x7e && c != '"'.code && c != '\''.code && c != '<'.code && c != '>'.code && c != '\\'.code && c != '`'.code && c != '|'.code && c != '^'.code
        var i = 0
        while (i < b.size - 3 && out.size < max) {
            if (b[i] == ':'.code.toByte() && b[i + 1] == '/'.code.toByte() && b[i + 2] == '/'.code.toByte()) {
                var s = i
                while (s > 0 && i - s < 5 && (b[s - 1].toInt() and 0xff).let { it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code }) s--
                var e = i + 3
                while (e < b.size && e - i < 300 && ok(b[e].toInt() and 0xff)) e++
                // "xhttps://": o esquema é o fim das letras antes do "://"
                val antes = String(b, s, i - s, Charsets.ISO_8859_1).lowercase()
                val esquema = listOf("https", "http", "wss", "ws").firstOrNull { antes.endsWith(it) }
                if (esquema != null && e - i > 6) out += String(b, i - esquema.length, e - i + esquema.length, Charsets.ISO_8859_1).trimEnd('.', ',', ';', ')', ']')
                i = e
            } else i++
        }
        return out
    }

    private val segredoRx = Regex("^(?:api[_-]?key|apikey|key|token|access[_-]?token|auth|secret|client[_-]?secret|password|senha|pass|pwd|sig|signature)$", RegexOption.IGNORE_CASE)

    /** Hosts que são nome de padrão (XML, Android) ou exemplo, não conexão. */
    private val naoConexao = setOf(
        "schemas.android.com", "www.w3.org", "w3.org", "xml.org", "ns.adobe.com", "apache.org", "xml.apache.org", "purl.org",
        "schemas.microsoft.com", "www.apache.org", "localhost", "example.com", "www.example.com", "schemas.xmlsoap.org",
        "ns.google.com", "www.android.com", "xmlpull.org", "www.xmlpull.org", "json-schema.org",
    )

    private val porSufixo: List<Pair<String, Servico>> = listOf(
        // mensagem: canal muito usado por golpe para levar dados
        "api.telegram.org" to Servico.MENSAGEM, "t.me" to Servico.MENSAGEM, "discord.com" to Servico.MENSAGEM, "discordapp.com" to Servico.MENSAGEM,
        // pagamento
        "stripe.com" to Servico.PAGAMENTO, "mercadopago.com" to Servico.PAGAMENTO, "mercadopago.com.br" to Servico.PAGAMENTO,
        "mercadolibre.com" to Servico.PAGAMENTO, "pagseguro.uol.com.br" to Servico.PAGAMENTO, "pagseguro.com.br" to Servico.PAGAMENTO,
        "paypal.com" to Servico.PAGAMENTO, "braintreegateway.com" to Servico.PAGAMENTO, "adyen.com" to Servico.PAGAMENTO,
        "cielo.com.br" to Servico.PAGAMENTO, "getnet.com.br" to Servico.PAGAMENTO, "iugu.com" to Servico.PAGAMENTO,
        "pagar.me" to Servico.PAGAMENTO, "stone.com.br" to Servico.PAGAMENTO, "ebanx.com" to Servico.PAGAMENTO, "asaas.com" to Servico.PAGAMENTO,
        // anúncio e rastreamento
        "doubleclick.net" to Servico.RASTREIO, "googlesyndication.com" to Servico.RASTREIO, "googleadservices.com" to Servico.RASTREIO,
        "app-measurement.com" to Servico.RASTREIO, "google-analytics.com" to Servico.RASTREIO, "crashlytics.com" to Servico.RASTREIO,
        "appsflyer.com" to Servico.RASTREIO, "appsflyersdk.com" to Servico.RASTREIO, "adjust.com" to Servico.RASTREIO, "branch.io" to Servico.RASTREIO,
        "onesignal.com" to Servico.RASTREIO, "sentry.io" to Servico.RASTREIO, "mixpanel.com" to Servico.RASTREIO, "amplitude.com" to Servico.RASTREIO,
        "segment.io" to Servico.RASTREIO, "segment.com" to Servico.RASTREIO, "braze.com" to Servico.RASTREIO, "applovin.com" to Servico.RASTREIO,
        "unity3d.com" to Servico.RASTREIO, "unityads.unity3d.com" to Servico.RASTREIO, "ironsrc.com" to Servico.RASTREIO, "ironsrc.mobi" to Servico.RASTREIO,
        "clevertap.com" to Servico.RASTREIO, "clevertap-prod.com" to Servico.RASTREIO, "moengage.com" to Servico.RASTREIO, "inmobi.com" to Servico.RASTREIO,
        "vungle.com" to Servico.RASTREIO, "chartboost.com" to Servico.RASTREIO, "flurry.com" to Servico.RASTREIO, "pangle.io" to Servico.RASTREIO,
        "pangleglobal.com" to Servico.RASTREIO, "yandex.ru" to Servico.RASTREIO, "appmetrica.yandex.net" to Servico.RASTREIO,
        "hotjar.com" to Servico.RASTREIO, "newrelic.com" to Servico.RASTREIO, "nr-data.net" to Servico.RASTREIO, "datadoghq.com" to Servico.RASTREIO,
        "bugsnag.com" to Servico.RASTREIO, "instabug.com" to Servico.RASTREIO, "smartlook.com" to Servico.RASTREIO, "uxcam.com" to Servico.RASTREIO,
        // Google / Firebase
        "firebaseio.com" to Servico.GOOGLE, "firebaseapp.com" to Servico.GOOGLE, "firebase.google.com" to Servico.GOOGLE,
        "googleapis.com" to Servico.GOOGLE, "google.com" to Servico.GOOGLE, "gstatic.com" to Servico.GOOGLE, "googleusercontent.com" to Servico.GOOGLE,
        "youtube.com" to Servico.GOOGLE, "googlevideo.com" to Servico.GOOGLE, "google.com.br" to Servico.GOOGLE, "android.com" to Servico.GOOGLE,
        "goo.gl" to Servico.GOOGLE, "app.goo.gl" to Servico.GOOGLE, "page.link" to Servico.GOOGLE,
        // redes sociais
        "facebook.com" to Servico.REDE_SOCIAL, "facebook.net" to Servico.REDE_SOCIAL, "fbcdn.net" to Servico.REDE_SOCIAL, "instagram.com" to Servico.REDE_SOCIAL,
        "twitter.com" to Servico.REDE_SOCIAL, "x.com" to Servico.REDE_SOCIAL, "tiktok.com" to Servico.REDE_SOCIAL, "linkedin.com" to Servico.REDE_SOCIAL,
        "whatsapp.com" to Servico.REDE_SOCIAL, "whatsapp.net" to Servico.REDE_SOCIAL,
        // nuvem
        "amazonaws.com" to Servico.NUVEM, "cloudfront.net" to Servico.NUVEM, "azurewebsites.net" to Servico.NUVEM, "azure.com" to Servico.NUVEM,
        "windows.net" to Servico.NUVEM, "cloudflare.com" to Servico.NUVEM, "workers.dev" to Servico.NUVEM, "herokuapp.com" to Servico.NUVEM,
        "vercel.app" to Servico.NUVEM, "netlify.app" to Servico.NUVEM, "digitaloceanspaces.com" to Servico.NUVEM, "supabase.co" to Servico.NUVEM,
        "github.com" to Servico.NUVEM, "githubusercontent.com" to Servico.NUVEM, "cloudinary.com" to Servico.NUVEM, "akamaihd.net" to Servico.NUVEM,
    )

    /** Pedaços do pacote que não dizem quem é o app ("com", "br", "app"…). */
    private val pacoteComum = setOf("com", "br", "net", "org", "io", "app", "apps", "android", "mobile", "www", "prod", "release", "client", "main")

    /** Palavras do pacote que identificam o app ("com.acmepay.app" → "acmepay"). */
    fun marcas(pkg: String?): Set<String> = pkg.orEmpty().lowercase().split('.', '_', '-')
        .filter { it.length >= 4 && it !in pacoteComum }.toSet()

    fun servico(host: String, pkg: String?): Servico {
        val h = host.lowercase()
        // o próprio app primeiro: "api.acmepay.com.br" num app com.acmepay.app
        if (marcas(pkg).any { m -> h.split('.', '-').any { it == m } }) return Servico.PROPRIO
        porSufixo.firstOrNull { (s, _) -> h == s || h.endsWith(".$s") }?.let { return it.second }
        return Servico.OUTRO
    }

    /** "https://user:senha@api.x.com:8443/v1/pix?token=…" → host, caminho, sem cadeado, tempo real, segredos. */
    data class Partes(val host: String, val caminho: String, val semCadeado: Boolean, val tempoReal: Boolean, val segredos: List<String>)

    fun partes(url: String): Partes? {
        val esquema = url.substringBefore("://").lowercase()
        if (esquema !in setOf("http", "https", "ws", "wss")) return null
        val resto = url.substringAfter("://")
        val autoridade = resto.substringBefore('/').substringBefore('?').substringBefore('#')
        val usuario = autoridade.contains('@')
        val host = autoridade.substringAfterLast('@').substringBefore(':').lowercase().trimEnd('.')
        if (host.length !in 3..120 || !host.contains('.') || !host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        if (host.all { it.isDigit() || it == '.' }) return null // IP fixo: o Raio-X já aponta à parte
        if (host in naoConexao || host.endsWith(".example.com") || host.endsWith(".local") || host.endsWith(".test")) return null
        val depois = resto.drop(autoridade.length)
        val caminhoBruto = depois.substringBefore('?').substringBefore('#')
        val consulta = depois.substringAfter('?', "").substringBefore('#')
        val segredos = buildList {
            if (usuario) add("usuário e senha")
            consulta.split('&').map { it.substringBefore('=') }.filter { segredoRx.matches(it) }.distinct().forEach { add(it) }
        }
        return Partes(host, limpar(caminhoBruto), esquema == "http" || esquema == "ws", esquema.startsWith("ws"), segredos)
    }

    /** Caminho mostrável: sem a barra final, curto e com pedaço que parece chave mascarado. */
    fun limpar(caminho: String): String {
        val c = caminho.trimEnd('/').ifBlank { return "/" }
        val pedacos = c.split('/').map { p ->
            // pedaço comprido com letras e números misturados parece chave/token: mostra só começo e fim
            if (p.length >= 24 && p.any { it.isDigit() } && p.any { it.isLetter() } && !p.contains('{') && !p.contains('%')) DexXray.mask(p) else p
        }
        val s = pedacos.joinToString("/").let { if (it.startsWith("/")) it else "/$it" }
        return if (s.length > 80) s.take(79) + "…" else s
    }

    /**
     * Junta tudo num mapa. [encontrados] = (endereço, onde está escrito); [chamadas] = o que o Retrofit declara.
     * Ordem: o próprio app primeiro, depois mensagem, pagamento, rastreamento, os outros e os conhecidos.
     */
    fun montar(encontrados: List<Pair<String, String>>, chamadas: List<Chamada>, usaRetrofit: Boolean, pkg: String?): Mapa {
        class Acc(val host: String) {
            val caminhos = LinkedHashSet<String>(); var soSemCadeado = true; var tempoReal = false
            val segredos = LinkedHashSet<String>(); val onde = LinkedHashSet<String>()
        }
        val porHost = LinkedHashMap<String, Acc>()
        for ((url, origem) in encontrados) {
            val p = partes(url) ?: continue
            val a = porHost.getOrPut(p.host) { Acc(p.host) }
            if (p.caminho != "/" && a.caminhos.size < MAX_CAMINHOS) a.caminhos += p.caminho
            a.soSemCadeado = a.soSemCadeado && p.semCadeado
            a.tempoReal = a.tempoReal || p.tempoReal
            a.segredos += p.segredos
            if (a.onde.size < 4) a.onde += origem
        }
        val ordem = listOf(Servico.PROPRIO, Servico.MENSAGEM, Servico.PAGAMENTO, Servico.RASTREIO, Servico.OUTRO, Servico.NUVEM, Servico.REDE_SOCIAL, Servico.GOOGLE)
        val servidores = porHost.values.map { a ->
            Servidor(a.host, servico(a.host, pkg), a.caminhos.toList(), a.soSemCadeado, a.tempoReal, a.segredos.toList(), a.onde.toList())
        }.sortedWith(compareBy({ ordem.indexOf(it.servico) }, { it.host })).take(MAX_SERVIDORES)
        val ch = chamadas.distinctBy { it.verbo + " " + it.caminho }.sortedWith(compareBy({ it.caminho }, { it.verbo })).take(MAX_CHAMADAS)
        return Mapa(servidores, ch, usaRetrofit)
    }

    /**
     * O que o firewall viu: cada host que o app TENTOU acessar (tentativas barradas) e se ele estava escrito no app.
     * Host que não está no app foi montado na hora ou veio do servidor depois.
     */
    fun cruzar(m: Mapa, vistos: List<String>): List<Pair<String, Boolean>> {
        val hosts = m.servidores.map { it.host }
        return vistos.map { it.lowercase().trimEnd('.') }.filter { it.isNotBlank() }.distinct().map { v ->
            v to hosts.any { h -> v == h || v.endsWith(".$h") || h.endsWith(".$v") }
        }.sortedBy { it.second }
    }

    /** "GET /v1/pix" → linha curta. */
    fun linha(c: Chamada): String = "${c.verbo} ${if (c.caminho.startsWith("/") || c.caminho.contains("://")) c.caminho else "/" + c.caminho}"

    /** Resumo de um servidor numa linha: serviço, avisos e os primeiros caminhos. */
    fun resumo(s: Servidor, caminhos: Int = 4): String = listOfNotNull(
        s.servico.label,
        if (s.semCadeado) "⚠️ sem cadeado" else null,
        if (s.tempoReal) "tempo real" else null,
        if (s.segredos.isNotEmpty()) "⚠️ ${s.segredos.joinToString("/")} no link" else null,
        s.caminhos.take(caminhos).joinToString(", ").takeIf { it.isNotBlank() }?.let { it + if (s.caminhos.size > caminhos) " +${s.caminhos.size - caminhos}" else "" },
        s.onde.filter { it != "código" }.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let { "em $it" },
    ).joinToString(" · ")
}
