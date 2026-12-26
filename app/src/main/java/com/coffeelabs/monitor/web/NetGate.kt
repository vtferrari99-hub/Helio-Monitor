package com.coffeelabs.monitor.web

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Portão de internet do Hélio: TODA chamada para fora passa por aqui. Nenhuma outra parte
 * do app abre conexão sozinha.
 *
 * Regras (valem para todos os conectores):
 *  - só HTTPS e só os endereços da lista de cada conector; qualquer outro é recusado;
 *  - o token do GitHub só vai para api.github.com (nunca para o endereço do download);
 *  - nada de token, senha, e-mail, telefone ou endereço da sua rede dentro do endereço chamado;
 *  - cada conector liga/desliga sozinho, e o "modo offline" corta todos de uma vez;
 *  - conector novo nasce DESLIGADO e só liga a seu pedido (ex.: o backup no Drive);
 *  - limite de chamadas por minuto e de tamanho da resposta;
 *  - registro do que saiu (conector, site e hora), guardado só no celular;
 *  - a resposta nunca vira ação: quem chama só recebe texto/arquivo para conferir.
 */
object NetGate {

    enum class Conn(val label: String, val hosts: List<String>, val tokenHosts: Set<String>, val perMinute: Int, val maxBytes: Long, val what: String, val defaultOn: Boolean = true) {
        CLIMA("Clima", listOf("api.open-meteo.com", "geocoding-api.open-meteo.com"), emptySet(), 20, 400_000, "nome ou coordenadas da cidade"),
        GITHUB("GitHub", listOf("api.github.com"), setOf("api.github.com"), 150, 3_000_000, "seu usuário e o token de leitura"),
        ATUALIZACAO("Atualização do Hélio", listOf("api.github.com", "*.githubusercontent.com"), setOf("api.github.com"), 30, 200_000_000, "pedido da versão nova (token só para o GitHub)"),
        COTACAO("Cotações", listOf("api.coingecko.com"), emptySet(), 20, 200_000, "só o nome da moeda"),
        WIKIPEDIA("Wikipédia", listOf("pt.wikipedia.org"), emptySet(), 20, 300_000, "só o termo pesquisado"),
        // backup: só a pasta escondida do Hélio no seu Drive; o que sobe é a cópia cifrada com a senha do backup
        DRIVE("Backup no Drive", listOf("www.googleapis.com"), setOf("www.googleapis.com"), 20, 5_000_000, "cópia cifrada das memórias dos chats e da carteira da Wallet (ilegível sem a senha de cada backup)", defaultOn = false),
        // backup das Gavetas (0.76.0): a mesma pasta escondida do Hélio no Drive; sobem só os arquivos já cifrados
        // (a chave mestra vai fechada com a senha do backup). Nasce desligado e liga só quando você liga nas Gavetas.
        GAVETAS("Backup das Gavetas", listOf("www.googleapis.com"), setOf("www.googleapis.com"), 90, 4_600_000_000L, "arquivos das Gavetas já cifrados (ilegíveis sem a senha do backup)", defaultOn = false),
        // login do dono: uma única pergunta ao Google ("de quem é esta conta?"); nasce desligado e liga quando você toca em Entrar
        GOOGLE("Login do Google", listOf("www.googleapis.com"), setOf("www.googleapis.com"), 10, 20_000, "nada seu: só pergunta ao Google de quem é a conta que entrou", defaultOn = false),
        // escuta "Hélio, …": baixa uma vez o pacote de reconhecimento em português (liga só durante o download)
        // pesquisa profunda: o ÚNICO conector que abre sites fora de uma lista fixa (os resultados da busca).
        // Por isso tem regras a mais: só página HTTPS com nome de site, nunca a sua rede nem endereço numérico,
        // sem cookies, sem identificar o Hélio, e o texto lido nunca vira ação. Nasce desligado.
        PESQUISA("Pesquisa profunda", listOf("*"), emptySet(), 40, 1_500_000, "o tema pesquisado (para o DuckDuckGo e a Wikipédia); os sites dos resultados veem só o endereço de internet do celular", defaultOn = false),
        // baixar um APK por link, só para análise (nunca instala): mesmas regras de site público da pesquisa, com limite de 300 MB. Nasce desligado.
        APK("Baixar APK", listOf("*"), emptySet(), 12, com.coffeelabs.monitor.brain.ApkLink.MAX_BYTES, "o endereço do APK que você mandou; o site vê só o endereço de internet do celular", defaultOn = false),
        // 1.18.0, ficha do site: abre só a página que você pediu para verificar (uma leitura, sem cookies, sem script),
        // com as mesmas regras de site público da pesquisa. Nasce desligado.
        SITES("Ficha do site", listOf("*"), emptySet(), 20, 600_000, "só o endereço do site que você pediu para verificar; o site vê o endereço de internet do celular, como numa visita comum", defaultOn = false),
        // 1.19.0, superfície exposta do site: só dados públicos que outros já levantaram (o Hélio não varre nada).
        // crt.sh (certificados públicos → subdomínios), InternetDB do Shodan (portas e falhas vistas na varredura semanal dele)
        // e Have I Been Pwned (vazamentos). Sai só o nome do site e o endereço do servidor dele. Nasce desligado.
        // 1.20.0: e o CVEDB do Shodan (detalhe de cada falha conhecida: gravidade, se já é explorada). Até 60 falhas por ficha.
        SUPERFICIE("Superfície do site", listOf("crt.sh", "internetdb.shodan.io", "cvedb.shodan.io", "haveibeenpwned.com", "dns.google"), emptySet(), 90, 6_000_000, "só o nome do site que você verificou (crt.sh e Have I Been Pwned), o endereço do servidor dele (InternetDB do Shodan), os códigos das falhas achadas (CVEDB do Shodan) e, no Raio-Z das APIs, o domínio da API (crt.sh e o registro CAA no DNS do Google)", defaultOn = false),
        OUVIDO("Ouvido do Hélio", listOf("alphacephei.com"), emptySet(), 3, 60_000_000, "nada seu: só baixa o pacote de voz em português (conferido pelo SHA-256)", defaultOn = false),
        // Wallet (1.1.0), só olhar: velas públicas do SOL na Coinbase (sem login). Sai só o par e o período.
        MERCADO("Mercado", listOf("api.coinbase.com"), emptySet(), 20, 600_000, "só o par (SOL-USD, BTC-USD, ETH-USD ou PAXG-USD, o ouro) e o período do gráfico", defaultOn = false),
        // Wallet (1.1.0), só olhar: saldo de SOL e USDC dos endereços que você pôs na Wallet, pela rede pública da Solana
        SOLANA("Rede Solana", listOf("api.mainnet-beta.solana.com"), emptySet(), 40, 2_000_000, "o endereço da sua carteira e os que você pôs na Wallet (para ler o saldo e o extrato), os envios que você assina com a digital e o endereço de internet do celular", defaultOn = false),
        // Wallet (1.12.0), rede Ethereum e Base, só olhar: saldo de ETH e USDC do SEU endereço, por servidores públicos (PublicNode, sem chave).
        // Sai só o seu endereço Ethereum (público) e o contrato do USDC; nesta fase nada é assinado nem enviado por aqui.
        // 1.12.2: o extrato vem do Blockscout de cada rede (explorador público, sem chave)
        ETHEREUM("Rede Ethereum", listOf("ethereum-rpc.publicnode.com", "base-rpc.publicnode.com", "eth.blockscout.com", "base.blockscout.com"), emptySet(), 30, 600_000, "o endereço Ethereum da sua carteira (para ler o saldo e o extrato de ETH e USDC na Ethereum e na Base) e o endereço de internet do celular", defaultOn = false),
        // Wallet (1.100.0), rede Bitcoin, só olhar: saldo do SEU endereço bc1q… (o da mesma frase) pela API pública do
        // mempool.space (sem chave). Sai só o endereço Bitcoin (público); nada é assinado nem enviado por aqui.
        BITCOIN("Rede Bitcoin", listOf("mempool.space"), emptySet(), 20, 200_000, "o endereço Bitcoin da sua carteira (para ler o saldo) e o endereço de internet do celular", defaultOn = false),
        // Wallet (1.4.0), bot: cotação e transação da troca SOL → USDC na Jupiter (sem chave; o limite gratuito basta).
        // A transação volta para o Hélio conferir e simular antes da digital; quem manda para a rede é o conector Rede Solana.
        JUPITER("Jupiter", listOf("api.jup.ag"), emptySet(), 12, 400_000, "o endereço público da sua carteira e o valor de SOL da troca (só quando você abre a proposta no Bot) e o endereço de internet do celular", defaultOn = false),
        // Bots (1.8.4): velas do par SOL/USDC negociado dentro da rede Solana (GeckoTerminal, público e sem chave).
        // Sai só o endereço público do pool e o período; nada da sua carteira. A resposta só vale se disser que o pool é SOL/USDC de verdade.
        ONCHAIN("Preço on-chain", listOf("api.geckoterminal.com"), emptySet(), 12, 600_000, "só o endereço público do pool SOL/USDC e o período do gráfico, e o endereço de internet do celular", defaultOn = false),
        // Bots (1.24.0), mercado do dólar: lista pública das stablecoins (DefiLlama: preço do USDC e dinheiro entrando ou saindo)
        // e cotações do dólar do Banco Central Europeu (Frankfurter). Sem chave, nada seu sai. Nasce desligado.
        MACRO("Mercado do dólar", listOf("stablecoins.llama.fi", "api.frankfurter.dev"), emptySet(), 6, 8_000_000, "nada seu: só pede a lista pública das stablecoins e as cotações do dólar dos últimos dias, e o endereço de internet do celular", defaultOn = false),
        // cérebro (0.69.0): baixa uma vez o modelo de entendimento do Hugging Face (o arquivo fica nos servidores dele, *.hf.co).
        // Liga só durante o download e desliga no fim; o arquivo só é usado se o SHA-256 bater.
        // 0.70.0: também a conversa livre (Gemma 4 E2B, ~2,6 GB); o download continua de onde parou, por isso mais chamadas por minuto
        // AWS CloudWatch (do Zeus): só leitura de métricas e alarmes, com a assinatura de uma chave de leitura. Sem uso no Hélio Monitor.
        AWS("AWS CloudWatch", listOf("monitoring.sa-east-1.amazonaws.com"), emptySet(), 30, 4_000_000, "a assinatura da sua chave de leitura da AWS (nunca o segredo) e os nomes das métricas e alarmes pedidos", defaultOn = false),
        // APIs das empresas (1.37.0): só os servidores das APIs que o dono subiu (OpenAPI), só leituras (GET). Nasce desligado.
        EMPRESAS("APIs das empresas", emptyList(), emptySet(), 120, 2_000_000, "só leituras (GET) nos servidores das APIs que você subiu, com a chave de cada uma", defaultOn = false),
        // chat BTC (1.71.0): a API da sua wallet de BTC, só leitura (saldo e transações). Fala só com o servidor que
        // você salvou no chat (com a digital); o token de leitura só vai para ele, e o certificado dele é anotado na
        // primeira conexão (outro certificado é recusado). Nasce desligado.
        BTC("Wallet BTC", emptyList(), emptySet(), 20, 1_000_000, "o ID da sua wallet e o token de leitura, só para o servidor da API que você salvou no chat BTC", defaultOn = false),
        // 1.84.0: "Raio-Z do meu IP": descobre o IP público (ipify) e lê o que o Shodan já viu nele (InternetDB).
        // Só o seu IP sai do celular; nada é varrido. Nasce desligado.
        IP_PUBLICO("IP público", listOf("api.ipify.org", "api64.ipify.org", "internetdb.shodan.io"), emptySet(), 12, 200_000, "só o seu IP público: o ipify devolve o IP e o InternetDB do Shodan diz o que já foi visto nele (portas e falhas conhecidas)", defaultOn = false),
        CEREBRO("Cérebro do Hélio", listOf("huggingface.co", "*.huggingface.co", "*.hf.co"), emptySet(), 12, 2_700_000_000L, "nada seu: só baixa os modelos do cérebro (entendimento e conversa), conferidos pelo SHA-256", defaultOn = false),
    }

    class Blocked(message: String) : IllegalStateException(message)

    /**
     * 1.50.0: com o firewall do Hélio em prontidão, o próprio Hélio fica "dentro" de uma VPN sem rota. Aí as chamadas
     * dele saem pela rede de verdade (Wi-Fi ou dados), que é a mesma que sairia sem o firewall. null = caminho normal.
     */
    private fun outside(): android.net.Network? {
        if (!com.coffeelabs.monitor.guard.HelioFirewall.standby) return null
        val cm = app?.getSystemService(android.net.ConnectivityManager::class.java) ?: return null
        return runCatching {
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { n ->
                cm.getNetworkCapabilities(n)?.let {
                    it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                        !it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
                } == true
            }
        }.getOrNull()
    }

    /** O erro de internet em português, sem o texto técnico em inglês (1.50.0). */
    fun explain(e: Throwable): String = when (e) {
        is Blocked -> e.message ?: "o portão de internet do Hélio barrou"
        is java.net.UnknownHostException -> "não achei o endereço na internet (sem conexão agora, ou a rede não respondeu)"
        is java.net.SocketTimeoutException -> "a internet demorou demais para responder"
        is java.net.ConnectException, is java.net.NoRouteToHostException -> "não consegui conectar (sem internet agora?)"
        is javax.net.ssl.SSLException -> "a conexão segura não fechou (a rede pode estar interceptando)"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "erro desconhecido"
    }

    @Volatile private var app: Context? = null
    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun prefs() = app?.getSharedPreferences("helio_net", Context.MODE_PRIVATE)

    // ---------- liga/desliga ----------
    /**
     * Conectores do Zeus que não têm uso no Hélio Monitor (ficha do site, wallet de BTC por API, preço on-chain e mercado
     * do dólar, que eram dos bots, e o CloudWatch e as APIs das empresas, que eram do chat API). Ficam sempre desligados e fora da lista da aba Conectores: nenhuma tela chama por eles.
     */
    val RETIRED: Set<Conn> = setOf(Conn.SITES, Conn.BTC, Conn.ONCHAIN, Conn.MACRO, Conn.AWS, Conn.EMPRESAS)

    fun enabled(c: Conn): Boolean = c !in RETIRED && (prefs()?.getBoolean("on:${c.name}", c.defaultOn) ?: c.defaultOn)
    fun setEnabled(c: Conn, on: Boolean) {
        if (c in RETIRED) return
        val p = prefs() ?: return
        // "ligado desde" (faxina da aba APIs): só quando passa de desligado para ligado
        if (on && !enabled(c)) p.edit().putLong("onSince:${c.name}", System.currentTimeMillis()).apply()
        p.edit().putBoolean("on:${c.name}", on).apply()
    }

    /**
     * Para a faxina da aba APIs: último uso de cada conector e desde quando dá para saber (id → hora).
     * Na primeira vez, anota "hoje" como começo para os que nunca tiveram registro (nada é desligado no escuro).
     */
    fun usage(): Pair<Map<String, Long>, Map<String, Long>> {
        val p = prefs() ?: return emptyMap<String, Long>() to emptyMap()
        val now = System.currentTimeMillis()
        val since = p.getLong("usageSince", 0L).takeIf { it > 0 } ?: now.also { p.edit().putLong("usageSince", it).apply() }
        val last = Conn.values().associate { it.name to p.getLong("last:${it.name}", 0L) }
        val base = Conn.values().associate { it.name to maxOf(since, p.getLong("onSince:${it.name}", 0L)) }
        return last to base
    }
    fun offline(): Boolean = prefs()?.getBoolean("offline", false) ?: false
    fun setOffline(on: Boolean) { prefs()?.edit()?.putBoolean("offline", on)?.apply() }

    // ---------- regras (sem Android: dá para testar) ----------

    private fun hostAllowed(c: Conn, host: String) =
        if (c == Conn.EMPRESAS) host in empresaHosts
        else if (c == Conn.BTC) btcHost.isNotEmpty() && host == btcHost
        else c.hosts.any { h -> if (h == "*") true else if (h.startsWith("*.")) host.endsWith(h.drop(1)) else host == h }

    /** 1.37.0: os servidores das APIs que o dono subiu (o conector "APIs das empresas" só fala com eles). */
    @Volatile var empresaHosts: Set<String> = emptySet()

    /** 1.71.0: o servidor da API da wallet de BTC salvo no chat BTC (vazio = nenhum; o conector não fala com ninguém). */
    @Volatile var btcHost: String = ""

    /** Para onde vai o tema da pesquisa profunda. Só nestes o Hélio monta o endereço; nos outros, quem montou foi o site do resultado. */
    val SEARCH_HOSTS = setOf("html.duckduckgo.com", "pt.wikipedia.org")

    private val secretRx = Regex("(?i)(ghp_|gho_|ghs_|github_pat_|bearer |password=|senha=|passwd=|secret=|client_secret)")
    private val emailRx = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val lanRx = Regex("(?<![\\d.])(192\\.168\\.\\d{1,3}\\.\\d{1,3}|10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3})(?![\\d])")
    private val phoneRx = Regex("(?<!\\d)\\d{10,13}(?!\\d)")

    /** Algo que não devia sair está dentro do endereço chamado? Devolve o que é. */
    fun leak(c: Conn, url: String): String? {
        val text = runCatching { URLDecoder.decode(url.substringAfter("://").substringAfter('/', ""), "UTF-8") }.getOrDefault(url)
        // página de resultado: o endereço veio pronto do site (tem ids longos e até "@"); vale só o que seria segredo seu
        val foreignPage = c == Conn.APK || c == Conn.SITES || (c == Conn.PESQUISA && runCatching { URL(url).host.lowercase() }.getOrNull() !in SEARCH_HOSTS)
        return when {
            secretRx.containsMatchIn(text) -> "um token ou senha"
            lanRx.containsMatchIn(text) -> "um endereço da sua rede de casa"
            foreignPage -> null
            // os endereços do GitHub e do Drive têm números longos (ids) e @ em nomes: lá essas duas regras não valem
            c != Conn.GITHUB && c != Conn.ATUALIZACAO && c != Conn.DRIVE && c != Conn.GAVETAS && emailRx.containsMatchIn(text) -> "um e-mail"
            // nos candles da Coinbase, início e fim são horas UNIX (10 dígitos), não telefone
            c != Conn.GITHUB && c != Conn.ATUALIZACAO && c != Conn.DRIVE && c != Conn.GAVETAS && c != Conn.MERCADO && c != Conn.JUPITER && c != Conn.ETHEREUM && c != Conn.BITCOIN && c != Conn.SUPERFICIE && c != Conn.EMPRESAS && c != Conn.BTC && phoneRx.containsMatchIn(text.replace(Regex("[\\s().-]"), "")) -> "um número de telefone"
            else -> null
        }
    }

    /** Pode chamar? null = pode; senão, o motivo da recusa. */
    fun check(c: Conn, url: String, hasToken: Boolean, offline: Boolean = offline(), on: Boolean = enabled(c)): String? {
        if (offline) return "o modo offline do Hélio está ligado (diga \"ligar internet do Hélio\")"
        if (!on) return "o conector ${c.label} está desligado (diga \"ligar conector ${c.label.lowercase()}\")"
        if (!url.startsWith("https://")) return "só uso HTTPS"
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return "endereço inválido"
        if ('@' in url.substringAfter("://").substringBefore('/')) return "endereço com \"@\" recusado"
        if (!hostAllowed(c, host)) return "o site $host não está na lista do conector ${c.label}"
        if (c == Conn.APK && !com.coffeelabs.monitor.brain.DeepLogic.safeUrl(url, files = true)) return "o endereço não passa nas regras do download (só HTTPS de site público)"
        if (c == Conn.SITES && !com.coffeelabs.monitor.brain.DeepLogic.safeUrl(url, files = true)) return "o endereço não passa nas regras da ficha do site (só HTTPS de site público)"
        if (c == Conn.EMPRESAS && !com.coffeelabs.monitor.brain.DeepLogic.safeUrl(url, files = true)) return "o endereço não passa nas regras das APIs das empresas (só HTTPS de servidor público)"
        if (c == Conn.PESQUISA && !com.coffeelabs.monitor.brain.DeepLogic.safeUrl(url)) return "o endereço não passa nas regras da pesquisa (só página HTTPS de site público)"
        if (c == Conn.BTC && !com.coffeelabs.monitor.brain.DeepLogic.safeUrl(url, files = true)) return "o endereço não passa nas regras da wallet BTC (só HTTPS de servidor público)"
        // o token da wallet BTC só vai para o servidor salvo (o hostAllowed acima já garante que é ele)
        if (hasToken && host !in c.tokenHosts && !(c == Conn.BTC && host == btcHost)) return "o token não pode ir para $host"
        // o endereço de download é montado pelo GitHub (assinatura longa), não pelo Hélio: ali não há o que vazar
        if (c == Conn.ATUALIZACAO && host != "api.github.com") return null
        // o mesmo no download do cérebro: o endereço do servidor de arquivos vem assinado pelo Hugging Face
        if (c == Conn.CEREBRO && host != "huggingface.co") return null
        leak(c, url)?.let { return "tinha $it no endereço: não enviei" }
        return null
    }

    // ---------- limite por minuto ----------
    private val calls = HashMap<Conn, ArrayDeque<Long>>()
    /** Quantas chamadas ainda cabem neste minuto (1.17.0: as leituras automáticas deixam vaga para o que você pede). */
    @Synchronized fun room(c: Conn): Int {
        val now = System.currentTimeMillis()
        val q = calls.getOrPut(c) { ArrayDeque() }
        while (q.isNotEmpty() && now - q.first() > 60_000) q.removeFirst()
        return c.perMinute - q.size
    }

    /** Vagas da Rede Solana guardadas para recolher, levar e enviar (cada um usa até 6 chamadas). */
    const val SOLANA_RESERVE = 12

    @Synchronized private fun overLimit(c: Conn): Boolean {
        // 1.92.0: as APIs das empresas não têm limite por minuto (o Raio-Z completo travava no meio). Continua: só GET, uma por vez.
        if (c == Conn.EMPRESAS) return false
        val now = System.currentTimeMillis()
        val q = calls.getOrPut(c) { ArrayDeque() }
        while (q.isNotEmpty() && now - q.first() > 60_000) q.removeFirst()
        if (q.size >= c.perMinute) return true
        q.addLast(now)
        return false
    }

    // ---------- registro ----------
    data class Entry(val time: Long, val conn: String, val host: String, val blocked: String?)

    /** 1.17.1: o registro fica na memória (lido uma vez) e é gravado num só apply; antes cada chamada relia e reescrevia o JSON inteiro. */
    private var logCache: ArrayDeque<JSONObject>? = null

    @Synchronized private fun logBuf(): ArrayDeque<JSONObject> = logCache ?: ArrayDeque<JSONObject>().also { q ->
        runCatching { val a = JSONArray(prefs()?.getString("log", "[]") ?: "[]"); for (i in 0 until a.length()) a.optJSONObject(i)?.let { q.addLast(it) } }
        logCache = q
    }

    @Synchronized private fun record(c: Conn, host: String, blocked: String?) {
        val p = prefs() ?: return
        runCatching {
            val now = System.currentTimeMillis()
            val q = logBuf()
            q.addLast(JSONObject().put("t", now).put("c", c.label).put("h", host).put("b", blocked ?: ""))
            while (q.size > 200) q.removeFirst()
            val e = p.edit().putString("log", JSONArray(q.toList()).toString())
            if (blocked == null) e.putLong("last:${c.name}", now)
            e.apply()
        }
    }

    @Synchronized fun log(): List<Entry> = runCatching {
        logBuf().map { Entry(it.getLong("t"), it.getString("c"), it.getString("h"), it.optString("b").ifBlank { null }) }
    }.getOrDefault(emptyList())

    @Synchronized fun clearLog() { logCache = ArrayDeque(); prefs()?.edit()?.remove("log")?.apply() }

    // ---------- a única porta de saída ----------

    /** Abre a conexão já conferida. Nunca segue redirecionamento sozinha. */
    fun open(c: Conn, url: String, token: String? = null, accept: String? = null, connectMs: Int = 10_000, readMs: Int = 20_000): HttpURLConnection {
        val host = runCatching { URL(url).host.lowercase() }.getOrDefault("?")
        val why = check(c, url, token != null) ?: if (overLimit(c)) "muitas chamadas em um minuto (${c.label})" else null
        if (why != null) { record(c, host, why); throw Blocked("Internet do Hélio: $why.") }
        // site fora de lista fixa: confere para onde o nome aponta. Se for a sua rede, o próprio celular ou rede interna, não abre.
        // 1.37.0: as APIs das empresas também (o servidor vem do arquivo que você subiu, não de uma lista fixa)
        val foreign = c == Conn.APK || c == Conn.SITES || c == Conn.EMPRESAS || c == Conn.BTC || (c == Conn.PESQUISA && host !in SEARCH_HOSTS)
        val via = outside()
        if (foreign) {
            // 1.92.0: separa "não existe" (DNS) de "aponta para rede interna", para o laudo dizer o motivo certo
            val all = runCatching { (via?.getAllByName(host) ?: java.net.InetAddress.getAllByName(host)).toList() }.getOrNull()
            if (all.isNullOrEmpty()) { record(c, host, "o endereço não existe (DNS)"); throw Blocked("Internet do Hélio: o endereço $host não existe (DNS).") }
            if (!all.all { com.coffeelabs.monitor.brain.DeepLogic.publicAddress(it.address) }) { record(c, host, "aponta para rede interna"); throw Blocked("Internet do Hélio: o site $host aponta para uma rede interna.") }
        }
        record(c, host, null)
        val conn = (via?.openConnection(URL(url)) ?: URL(url).openConnection()) as HttpURLConnection
        // 0.92.0: o nome pode apontar para outro lugar na hora de conectar (DNS rebinding): confere o endereço real também
        if (foreign && conn is javax.net.ssl.HttpsURLConnection) conn.sslSocketFactory = PublicOnlySockets(conn.sslSocketFactory)
        conn.instanceFollowRedirects = false
        conn.connectTimeout = connectMs
        conn.readTimeout = readMs
        // na pesquisa, um navegador comum: assim os sites não conseguem reconhecer "é o Hélio de fulano" entre uma visita e outra
        conn.setRequestProperty("User-Agent", if (c == Conn.PESQUISA || c == Conn.APK || c == Conn.SITES) "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36" else "Helio-MonitorHub")
        if (c == Conn.PESQUISA || c == Conn.SITES) { conn.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.6"); conn.useCaches = false }
        accept?.let { conn.setRequestProperty("Accept", it) }
        token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        return conn
    }

    /** Lê o corpo da resposta como texto, até o limite do conector. */
    fun read(c: Conn, conn: HttpURLConnection): String = String(readBytes(c, conn), Charsets.UTF_8)

    /** Lê o corpo da resposta como bytes (arquivo pequeno), até o limite do conector. */
    fun readBytes(c: Conn, conn: HttpURLConnection): ByteArray {
        conn.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > c.maxBytes) throw Blocked("Internet do Hélio: resposta grande demais do conector ${c.label}.")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    /** Copia um arquivo baixado, até o limite do conector. [onBytes] recebe quanto já veio (para mostrar o progresso). */
    fun copy(c: Conn, conn: HttpURLConnection, out: java.io.OutputStream, onBytes: (Long) -> Unit = {}) {
        conn.inputStream.use { input ->
            val buf = ByteArray(64 * 1024)
            var total = 0L
            var shown = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > c.maxBytes) throw Blocked("Internet do Hélio: arquivo grande demais (${c.label}).")
                out.write(buf, 0, n)
                if (total - shown >= 4L * 1024 * 1024) { shown = total; onBytes(total) }
            }
            onBytes(total)
        }
    }

    /**
     * POST de JSON (JSON-RPC da rede Solana). Não segue redirecionamento: o endereço é fixo e conferido pelo portão.
     * O corpo nunca leva token, senha ou e-mail (o portão confere de novo aqui).
     */
    fun postJson(c: Conn, url: String, body: String, timeoutMs: Int = 8_000): String {
        leak(c, "https://x/" + java.net.URLEncoder.encode(body, "UTF-8"))?.let { why ->
            if (why != "um número de telefone") throw Blocked("Internet do Hélio: tinha $why no pedido: não enviei.")
        }
        val conn = open(c, url, null, "application/json", timeoutMs, timeoutMs)
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code != 200) throw IllegalStateException("o serviço respondeu $code")
            return read(c, conn)
        } finally {
            conn.disconnect()
        }
    }

    /** GET simples: segue até 3 redirecionamentos, cada um conferido de novo pelo portão (sem token). */
    fun fetch(c: Conn, url: String, accept: String = "application/json", timeoutMs: Int = 8_000): String {
        var u = url
        repeat(4) {
            val conn = open(c, u, null, accept, timeoutMs, timeoutMs)
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("redirecionamento vazio")
                    u = URL(URL(u), loc).toString()
                    return@repeat
                }
                if (code != 200) throw IllegalStateException("o serviço respondeu $code")
                return read(c, conn)
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("redirecionamentos demais")
    }
}
