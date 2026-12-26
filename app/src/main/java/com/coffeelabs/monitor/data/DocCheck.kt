package com.coffeelabs.monitor.data

/**
 * Verificador de página/manual (HTML) antes de você abrir: procura o que um arquivo desses
 * pode fazer de ruim (código escondido, formulário que pede senha, redirecionamento, download)
 * e, se for um manual de API, confere as boas práticas da API descrita (HTTPS, autenticação,
 * chaves expostas). Só lê o texto do arquivo; não executa nada e não acessa a internet.
 */
object DocCheck {

    enum class Level { GOOD, INFO, WARN, BAD }
    data class Finding(val level: Level, val text: String)

    data class Report(
        val name: String,
        val sizeKb: Int,
        val isHtml: Boolean,
        val scripts: Int,
        val hosts: List<String>,
        val endpoints: Int,
        val isApiDoc: Boolean,
        val findings: List<Finding>,
        /** 1.43.0: arquivo OpenAPI/Swagger ("OpenAPI 3.0.3"); null nos outros documentos. */
        val openApi: String? = null,
    ) {
        val level: Level get() = findings.maxOfOrNull { it.level.ordinal }?.let { Level.values()[it] } ?: Level.GOOD
    }

    private val shorteners = setOf("bit.ly", "tinyurl.com", "t.co", "goo.gl", "is.gd", "cutt.ly", "rb.gy", "ow.ly", "encurtador.com.br", "abre.ai", "shre.ink")
    private val exampleHosts = Regex("(^|\\.)(example\\.(com|org|net)|localhost|seudominio\\.com(\\.br)?|sua-empresa\\.com(\\.br)?|exemplo\\.com(\\.br)?)$")

    private fun count(rx: Regex, s: String) = rx.findAll(s).count()

    fun analyze(name: String, raw: String, sizeBytes: Long): Report {
        val text = raw.take(3_000_000)
        val low = text.lowercase()
        val isHtml = "<html" in low || "<body" in low || "<!doctype html" in low || "<div" in low || "<script" in low
        val f = mutableListOf<Finding>()

        // ---------- o que a página pode FAZER ----------
        val scriptBlocks = Regex("(?is)<script\\b([^>]*)>(.*?)</script>").findAll(text).toList()
        val scriptSrc = scriptBlocks.mapNotNull { Regex("(?i)src\\s*=\\s*[\"']([^\"']+)").find(it.groupValues[1])?.groupValues?.get(1) }
        val js = scriptBlocks.joinToString("\n") { it.groupValues[2] } + "\n" +
            Regex("(?i)\\son\\w+\\s*=\\s*[\"']([^\"']+)").findAll(text).joinToString("\n") { it.groupValues[1] }
        val jsLow = js.lowercase()

        val hidden = listOf("eval(", "new function(", "unescape(", "fromcharcode", "document.write(").filter { it in jsLow } +
            (if (count(Regex("atob\\("), jsLow) > 0) listOf("atob(") else emptyList())
        val blob = Regex("[A-Za-z0-9+/=]{1500,}").containsMatchIn(js) || Regex("(\\\\x[0-9a-fA-F]{2}){40,}").containsMatchIn(js)
        if (hidden.size >= 2 || (hidden.isNotEmpty() && blob)) f += Finding(Level.BAD, "Tem código escondido/embaralhado (${hidden.take(3).joinToString(", ")}). Manual de verdade não precisa esconder o que faz.")
        else if (hidden.isNotEmpty()) f += Finding(Level.WARN, "Usa ${hidden.first()} no código da página: é comum em páginas de documentação geradas, mas também serve para esconder código.")

        val sends = listOf("fetch(", "xmlhttprequest", "sendbeacon(", "new websocket(").filter { it in jsLow }
        if (sends.isNotEmpty()) f += Finding(Level.WARN, "A página consegue falar com a internet sozinha (${sends.first()}). Em manual interativo (\"testar a API\") é normal; não digite senha nem chave de produção nela.")

        if (Regex("(?i)<meta[^>]+http-equiv\\s*=\\s*[\"']?refresh").containsMatchIn(text) ||
            Regex("(?i)(window\\.|document\\.)?location(\\.href)?\\s*=\\s*[\"']https?://").containsMatchIn(js) || "location.replace(" in jsLow)
            f += Finding(Level.BAD, "A página te joga para outro site sozinha (redirecionamento). É o truque mais comum de arquivo falso.")

        val pwd = Regex("(?i)<input[^>]+type\\s*=\\s*[\"']?password").containsMatchIn(text)
        val formsOut = Regex("(?i)<form[^>]+action\\s*=\\s*[\"'](https?://[^\"']+)").findAll(text).map { it.groupValues[1] }.toList()
        if (pwd && (formsOut.isNotEmpty() || sends.isNotEmpty())) f += Finding(Level.BAD, "Pede senha e consegue enviar para fora. Não digite nada: manual não pede sua senha.")
        else if (pwd) f += Finding(Level.WARN, "Tem um campo de senha. Não digite sua senha de verdade num arquivo recebido por mensagem.")
        else if (formsOut.isNotEmpty()) f += Finding(Level.WARN, "Tem formulário que envia dados para ${host(formsOut.first()) ?: "outro site"}.")

        if (Regex("(?i)<(iframe|embed|object)\\b").containsMatchIn(text)) f += Finding(Level.WARN, "Carrega outra página dentro dela (iframe/objeto).")

        // só LINKS (href) para programas. Biblioteca .js carregada pela página (src) não é download: é tratada abaixo.
        val downloads = Regex("(?i)<a\\b[^>]*href\\s*=\\s*[\"'][^\"']+\\.(apk|exe|msi|scr|bat|cmd|vbs|jar|dmg|ps1)([\"'?#])").findAll(text).count()
        if (downloads > 0) f += Finding(Level.BAD, "Aponta para $downloads arquivo(s) de programa (APK/EXE…). Não baixe nem instale a partir de um manual.")

        // ---------- para onde ela aponta ----------
        val urls = Regex("https?://[^\\s\"'<>)\\\\]+").findAll(text).map { it.value }.toList()
        val hosts = urls.mapNotNull { host(it) }.distinct()
        val real = hosts.filterNot { exampleHosts.containsMatchIn(it) }
        real.filter { it in shorteners }.takeIf { it.isNotEmpty() }?.let { f += Finding(Level.WARN, "Usa link encurtado (${it.first()}): não dá para ver o destino antes de clicar.") }
        real.filter { it.startsWith("xn--") || ".xn--" in it }.takeIf { it.isNotEmpty() }?.let { f += Finding(Level.BAD, "Tem endereço com letras disfarçadas (${it.first()}), usado para imitar sites conhecidos.") }
        val ipHosts = real.filter { Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(it) && !LanLogic.isPrivate(it) && !it.startsWith("127.") }
        if (ipHosts.isNotEmpty()) f += Finding(Level.WARN, "Aponta para um endereço numérico (${ipHosts.first()}) em vez de um site com nome.")
        val knownCdn = setOf("cdnjs.cloudflare.com", "cdn.jsdelivr.net", "unpkg.com", "ajax.googleapis.com", "code.jquery.com", "fonts.googleapis.com", "cdn.redoc.ly", "stackpath.bootstrapcdn.com", "cdn.tailwindcss.com")
        val srcHosts = scriptSrc.mapNotNull { host(it) }.distinct()
        val odd = srcHosts.filterNot { it in knownCdn }
        if (odd.isNotEmpty()) f += Finding(Level.WARN, "Carrega código de um site pouco comum (${odd.take(2).joinToString(", ")}). Esse código roda quando você abre o arquivo com internet.")
        else if (srcHosts.isNotEmpty()) f += Finding(Level.INFO, "Usa bibliotecas de sites conhecidos (${srcHosts.take(3).joinToString(", ")}), comum em manuais. Com internet, esses sites sabem que o arquivo foi aberto.")

        // ---------- se for manual de API: a API descrita é bem feita? ----------
        val endpointRx = Regex("\\b(GET|POST|PUT|PATCH|DELETE)\\s+(https?://[^\\s\"'<]+|/[A-Za-z0-9_{}:.\\-/]+)")
        val endpoints = endpointRx.findAll(text).map { it.value }.distinct().toList()
        val isApi = endpoints.size >= 3 || (count(Regex("(?i)\\b(endpoint|api key|api-key|bearer|webhook|access[_ ]token|client[_ ]secret|swagger|openapi|curl )"), text) >= 4)
        if (isApi) {
            val httpApi = urls.filter { it.startsWith("http://") }.mapNotNull { host(it) }.distinct()
                .filterNot { exampleHosts.containsMatchIn(it) || LanLogic.isPrivate(it) || it.startsWith("127.") || it == "www.w3.org" || it.endsWith("schema.org") }
            if (httpApi.isNotEmpty()) f += Finding(Level.WARN, "A API usa endereço sem HTTPS (${httpApi.first()}): os dados e a chave passariam abertos pela rede. Exija https.")
            else if (urls.any { it.startsWith("https://") }) f += Finding(Level.GOOD, "Os endereços da API usam HTTPS.")

            val auth = listOf("authorization", "bearer", "oauth", "x-api-key", "api-key", "apikey", "client_secret", "client secret", "mtls", "certificado", "hmac", "jwt", "assinatura").filter { it in low }
            if (auth.isEmpty()) f += Finding(Level.WARN, "Não vi nenhuma forma de autenticação descrita (token, OAuth, certificado). API de dinheiro sem autenticação forte é sinal de alerta.")
            else f += Finding(Level.GOOD, "Descreve autenticação (${auth.take(3).joinToString(", ")}).")

            if (Regex("(?i)[?&](api[_-]?key|token|access_token|senha|password|secret)=").containsMatchIn(text))
                f += Finding(Level.WARN, "Manda chave/token na própria URL (?token=…): isso fica gravado em históricos e registros. O certo é no cabeçalho Authorization.")

            val secrets = listOf(
                Regex("-----BEGIN (RSA |EC |)PRIVATE KEY-----") to "uma chave privada",
                Regex("\\beyJ[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{10,}") to "um token JWT completo",
                Regex("(?i)(client[_-]?secret|api[_-]?key|secret[_-]?key|password|senha)[\"']?\\s*[:=]\\s*[\"']([A-Za-z0-9+/_\\-]{24,})[\"']") to "uma chave/senha que parece de verdade",
                Regex("\\b(sk|pk)_live_[A-Za-z0-9]{16,}") to "uma chave de produção",
            ).filter { (rx, _) -> rx.findAll(text).any { m -> !looksPlaceholder(m.value) } }.map { it.second }
            if (secrets.isNotEmpty()) f += Finding(Level.WARN, "O documento traz ${secrets.first()}. Se for real, quem tiver o arquivo pode usar: avise quem enviou para trocar a chave e não repasse o arquivo.")

            if ("webhook" in low || "callback" in low) {
                if (listOf("assinatura", "signature", "hmac", "x-signature", "webhook secret", "signing").none { it in low })
                    f += Finding(Level.WARN, "Fala de webhook/callback, mas não vi como validar que o aviso veio mesmo deles (assinatura/HMAC). Sem isso, qualquer um pode fingir um pagamento.")
                else f += Finding(Level.GOOD, "Webhook com validação de assinatura.")
            }
            if (listOf("idempot", "idempotency").any { it in low }) f += Finding(Level.GOOD, "Usa chave de idempotência (evita cobrança ou envio em dobro).")
            else if (Regex("(?i)\\b(pix|pagamento|payment|transfer|cobran)").containsMatchIn(text))
                f += Finding(Level.INFO, "É API de pagamento e não vi \"idempotência\": pergunte como evitam operação em dobro se a conexão cair.")
            if (listOf("sandbox", "homolog", "staging").any { it in low }) f += Finding(Level.GOOD, "Tem ambiente de testes (sandbox/homologação) separado da produção.")
            if (listOf("rate limit", "limite de requis", "429").none { it in low }) f += Finding(Level.INFO, "Não fala de limite de requisições (rate limit).")
            val apiHosts = endpoints.mapNotNull { e -> Regex("https?://\\S+").find(e)?.value?.let { host(it) } }.distinct().filterNot { exampleHosts.containsMatchIn(it) }
            if (apiHosts.size > 3) f += Finding(Level.INFO, "As chamadas vão para ${apiHosts.size} domínios diferentes (${apiHosts.take(3).joinToString(", ")}…). Confira se todos são mesmo da empresa.")
        }

        // 1.55.0: número de cartão válido (bandeira + tamanho + Luhn) em qualquer documento
        CardCheck.find(text).let { cards ->
            val real = cards.filter { !it.test }
            if (real.isNotEmpty()) f += Finding(Level.WARN, "O documento traz ${real.size} número(s) de cartão válido(s) (${CardCheck.brands(real)}). Se for de alguém de verdade, é vazamento: não repasse o arquivo.")
            else if (cards.isNotEmpty()) f += Finding(Level.INFO, "Tem número(s) de cartão de teste público (${CardCheck.brands(cards)}): não é vazamento.")
        }
        if (f.none { it.level == Level.BAD || it.level == Level.WARN }) f.add(0, Finding(Level.GOOD, "Não achei nada perigoso no arquivo."))
        return Report(name, (sizeBytes / 1024).toInt(), isHtml, scriptBlocks.size, real.take(40), endpoints.size, isApi, f.sortedByDescending { it.level.ordinal })
    }

    private fun looksPlaceholder(s: String): Boolean {
        val l = s.lowercase()
        return listOf("xxxx", "your", "seu_", "sua_", "example", "exemplo", "<", "{", "0000000", "abcdef", "123456", "token_aqui", "aqui").any { it in l }
    }

    fun host(url: String): String? = Regex("^https?://([^/:?#\\s]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase()?.trimEnd('.')
}
