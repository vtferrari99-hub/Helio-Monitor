package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Finding
import com.coffeelabs.monitor.data.DocCheck.Level

/**
 * Defesa do que você RECEBE: links, mensagens e PDFs. Só analisa o texto (não abre o site,
 * não executa nada, não usa internet). Procura os truques clássicos de golpe.
 */
object SafeCheck {

    /** [host] = o site que o navegador abre de verdade. [dest] = quando o link só repassa (redirecionador), o site do destino. */
    data class LinkReport(val url: String, val host: String, val findings: List<Finding>, val dest: String? = null) {
        val level: Level get() = findings.maxOfOrNull { it.level.ordinal }?.let { Level.values()[it] } ?: Level.GOOD
    }

    data class MsgReport(val findings: List<Finding>, val links: List<LinkReport>) {
        val level: Level get() = (findings.map { it.level } + links.map { it.level }).maxOfOrNull { it.ordinal }?.let { Level.values()[it] } ?: Level.GOOD
    }

    private val tlds = "com|br|net|org|io|co|app|me|ly|gl|info|xyz|top|click|tk|ml|ga|cf|gq|icu|online|site|shop|store|live|link|gov|edu|dev|ai|tv|us|uk|pt|cc|biz|buzz|rest|cam|monster|cfd|sbs|quest|vip|fun|club|pro"
    private val urlRx = Regex("(?i)\\b(?:https?://[^\\s<>\"']+|www\\.[^\\s<>\"']+|(?:[a-z0-9-]+\\.)+(?:$tlds)(?:/[^\\s<>\"']*)?)")
    private val badTlds = setOf("xyz", "top", "click", "tk", "ml", "ga", "cf", "gq", "icu", "buzz", "rest", "cam", "monster", "cfd", "sbs", "quest", "vip", "fun")
    private val shorteners = setOf("bit.ly", "tinyurl.com", "t.co", "goo.gl", "is.gd", "cutt.ly", "rb.gy", "ow.ly", "encurtador.com.br", "abre.ai", "shre.ink", "l1nk.dev", "tiny.cc")

    /** Marca → domínios oficiais. */
    private val brands = mapOf(
        "itau" to listOf("itau.com.br"), "bradesco" to listOf("bradesco.com.br", "bradesco"), "nubank" to listOf("nubank.com.br", "nu.com.br"),
        "caixa" to listOf("caixa.gov.br"), "bancodobrasil" to listOf("bb.com.br"), "santander" to listOf("santander.com.br"),
        "bancointer" to listOf("bancointer.com.br", "inter.co"), "picpay" to listOf("picpay.com"), "mercadopago" to listOf("mercadopago.com.br", "mercadopago.com"),
        "mercadolivre" to listOf("mercadolivre.com.br", "mercadolibre.com"), "correios" to listOf("correios.com.br"), "serasa" to listOf("serasa.com.br", "serasaexperian.com.br"),
        "receita" to listOf("gov.br"), "detran" to listOf("gov.br"), "govbr" to listOf("gov.br"), "whatsapp" to listOf("whatsapp.com", "wa.me"),
        "instagram" to listOf("instagram.com"), "facebook" to listOf("facebook.com", "fb.com"), "google" to listOf("google.com", "google.com.br", "goo.gl", "googleapis.com"),
        "microsoft" to listOf("microsoft.com", "live.com", "office.com"), "apple" to listOf("apple.com", "icloud.com"), "netflix" to listOf("netflix.com"),
        "amazon" to listOf("amazon.com.br", "amazon.com", "amazonaws.com"), "paypal" to listOf("paypal.com"), "samsung" to listOf("samsung.com"),
        "github" to listOf("github.com", "githubusercontent.com", "github.io"), "magalu" to listOf("magazineluiza.com.br", "magalu.com"), "shopee" to listOf("shopee.com.br"),
        "acmepay" to listOf("acmepay.com.br", "acmepay.com"),
    )

    /** Só estas podem ser reconhecidas "no meio" do endereço; as outras (receita, caixa, apple…) precisam ser uma parte inteira. */
    private val loose = setOf("bradesco", "nubank", "santander", "bancodobrasil", "bancointer", "picpay", "mercadopago", "mercadolivre", "whatsapp", "instagram",
        "facebook", "google", "microsoft", "netflix", "paypal", "samsung", "github", "shopee", "magalu")

    fun urls(text: String): List<String> = urlRx.findAll(text).map { it.value.trimEnd('.', ',', ')', ';', '!', '?') }
        .filterNot { u -> Regex("^[\\d.]+$").matches(u) }.distinct().take(8).toList()

    private fun dist1(a: String, b: String): Boolean {
        if (a == b || kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0; var j = 0; var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++edits > 1) return false
            when { a.length > b.length -> i++; a.length < b.length -> j++; else -> { i++; j++ } }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    /** Letras trocadas por parecidas: 0→o, 1→l, 3→e, rn→m… */
    private fun unleet(s: String) = s.replace('0', 'o').replace('1', 'l').replace('3', 'e').replace('4', 'a').replace('5', 's').replace("rn", "m").replace("vv", "w")

    /** Sites oficiais que só repassam para outro endereço: o destino é o que importa. Host (ou fim dele) → começo do caminho ("" = qualquer). */
    private val redirectors = listOf(
        "l.facebook.com" to "", "lm.facebook.com" to "", "l.instagram.com" to "", "l.messenger.com" to "", "out.reddit.com" to "", "away.vk.com" to "",
        "slack-redir.net" to "", "href.li" to "", "youtube.com" to "/redirect", "linkedin.com" to "/redir", "linkedin.com" to "/safety/go",
        "steamcommunity.com" to "/linkfilter", "google.com" to "/url", "google.com.br" to "/url", "google.com" to "/amp/", "google.com.br" to "/amp/",
    )

    /** Serviços oficiais onde qualquer pessoa publica página, formulário ou arquivo: o endereço oficial não garante o conteúdo. */
    private val openHosts = listOf(
        "docs.google.com", "drive.google.com", "sites.google.com", "script.google.com", "forms.gle", "storage.googleapis.com", "firebasestorage.googleapis.com",
        "web.app", "firebaseapp.com", "github.io", "githubusercontent.com", "amazonaws.com", "blogspot.com", "forms.office.com", "sharepoint.com", "1drv.ms",
        "onedrive.live.com", "notion.site", "pages.dev", "vercel.app", "netlify.app", "weebly.com", "wixsite.com", "canva.site", "linktr.ee",
    )

    /** Letras de outros alfabetos que se parecem com as nossas (cirílico e grego), para ler o nome "sem o disfarce". */
    private val lookalikes: Map<Char, Char> = mapOf(
        'а' to 'a', 'е' to 'e', 'о' to 'o', 'р' to 'p', 'с' to 'c', 'х' to 'x', 'у' to 'y', 'і' to 'i', 'ј' to 'j',
        'ѕ' to 's', 'ԁ' to 'd', 'һ' to 'h', 'ԛ' to 'q', 'ԝ' to 'w', 'ӏ' to 'l', 'в' to 'b', 'м' to 'm', 'н' to 'h',
        'к' to 'k', 'т' to 't', 'α' to 'a', 'ο' to 'o', 'ν' to 'v', 'ι' to 'i', 'κ' to 'k', 'ρ' to 'p', 'τ' to 't',
        'υ' to 'u', 'ε' to 'e', 'ı' to 'i', 'ɑ' to 'a', 'ɡ' to 'g', 'ℓ' to 'l',
    )

    /** O nome do site lido sem disfarce: sem acento, largura cheia vira normal, letra parecida de outro alfabeto vira a nossa. */
    private fun fold(host: String): String =
        java.text.Normalizer.normalize(host, java.text.Normalizer.Form.NFKD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .map { lookalikes[it] ?: it }.joinToString("").lowercase()

    private fun isHost(host: String, domain: String) = host == domain || host.endsWith(".$domain")

    /** Outro endereço carregado dentro deste (…?url=https://…), já decodificado. */
    private fun inner(url: String): String? {
        val q = url.substringAfter('?', "").substringBefore('#')
        if (q.isEmpty()) return null
        for (pair in q.split('&', ';')) {
            var v = pair.substringAfter('=', "")
            // o endereço de dentro costuma vir em código (%3A%2F%2F), às vezes duas vezes
            repeat(3) { if (Regex("(?i)^https?%(?:25)*3a").containsMatchIn(v)) v = runCatching { java.net.URLDecoder.decode(v, "UTF-8") }.getOrDefault(v) }
            if (Regex("(?i)^https?://[^\\s/?#]").containsMatchIn(v)) return v
        }
        return null
    }

    fun link(raw: String): LinkReport = link(raw, 0)

    private fun link(raw: String, depth: Int): LinkReport {
        val typed = if (Regex("(?i)^https?://").containsMatchIn(raw)) raw else "https://$raw"
        val f = mutableListOf<Finding>()
        // o navegador lê "\" como "/": o nome do site acaba ali. Conferir de outro jeito mostraria um site e abriria outro.
        val url = typed.replace('\\', '/')
        val afterScheme = url.substringAfter("://")
        val authority = afterScheme.takeWhile { it != '/' && it != '?' && it != '#' }
        val rest = afterScheme.drop(authority.length)
        val hostPort = authority.substringAfterLast('@')
        val seen = (if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')).lowercase().trimEnd('.')
        // o navegador decodifica %xx e troca os "pontos" de outros alfabetos por ponto: o site de verdade é o resultado
        val decoded = if ('%' in seen) runCatching { java.net.URLDecoder.decode(seen, "UTF-8") }.getOrDefault(seen).lowercase() else seen
        val shown = decoded.replace('。', '.').replace('．', '.').replace('｡', '.').trimEnd('.')
        val host = fold(shown)
        val disguised = host != shown

        if ('\\' in typed.substringAfter("://").substringBefore('?').substringBefore('#'))
            f += Finding(Level.BAD, "Tem uma barra invertida (\\) no endereço: o navegador lê como barra normal, e o site de verdade é $shown. Truque para parecer outro site.")
        if ('@' in authority) f += Finding(Level.BAD, "Tem um \"@\" no endereço: o site de verdade é o que vem DEPOIS do @ ($shown). Truque para parecer outro site.")
        if (decoded != seen) f += Finding(Level.BAD, "Parte do nome do site está escrita em código (%): o site de verdade é $shown. Site sério não esconde o próprio nome.")
        if (shown != decoded) f += Finding(Level.BAD, "O nome do site usa um ponto de outro alfabeto para disfarçar: o site de verdade é $shown.")
        if (raw.startsWith("http://", true)) f += Finding(Level.WARN, "Sem HTTPS (http://): o que você digitar passa aberto pela rede.")
        if (host.startsWith("xn--") || ".xn--" in host) f += Finding(Level.BAD, "Endereço com letras disfarçadas (parece uma marca, mas usa caracteres diferentes).")
        else if (shown.any { it.code > 127 }) f += Finding(Level.WARN,
            "O nome do site tem letras com acento ou de outro alfabeto" + (if (disguised && host.all { it.code < 128 }) " (sem o disfarce, lê-se \"$host\")" else "") + ". Uma letra parecida pode esconder um site falso: confira letra por letra.")
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host)) { if (!LanLogic.isPrivate(host)) f += Finding(Level.WARN, "É um endereço numérico em vez de um nome de site.") }
        else if (host.startsWith("[") || Regex("^(0x[0-9a-f]+|\\d+)(\\.(0x[0-9a-f]+|\\d+)){0,3}$").matches(host))
            f += Finding(Level.WARN, "É um endereço numérico escrito de um jeito incomum, em vez de um nome de site. Costuma servir para esconder para onde o link vai.")
        if (host in shorteners) f += Finding(Level.WARN, "Link encurtado: não dá para ver o destino. Não clique se não esperava receber.")
        val tld = host.substringAfterLast('.')
        if (tld in badTlds) f += Finding(Level.WARN, "Termina em \".$tld\", muito usado em sites descartáveis de golpe.")
        if (host.count { it == '-' } >= 3 || host.length > 45) f += Finding(Level.WARN, "Endereço comprido e cheio de hifens, típico de página falsa.")

        // imitação de marca: cita (ou quase cita) a marca, mas o domínio não é o oficial
        val parts = host.split('.', '-').filter { it.isNotBlank() }
        val flat = unleet(host.replace(".", "").replace("-", ""))
        var official: String? = null
        for ((brand, domains) in brands) {
            val sameName = domains.any { d -> isHost(host, d) }
            // com letra disfarçada, "ser igual ao oficial" é justamente a imitação
            val isOfficial = sameName && !disguised
            val cites = (sameName && disguised) || (if (brand in loose) (brand in flat || parts.any { dist1(unleet(it), brand) }) else parts.any { unleet(it) == brand })
            if (isOfficial) { official = brand; continue }
            if (cites) {
                f += Finding(Level.BAD, "Cita \"$brand\", mas o site oficial é ${domains.first()}. Este endereço ($shown) não é deles: provável página falsa.")
                break
            }
        }

        val path = rest.lowercase()
        // site oficial que só repassa: o destino é o que importa
        var dest: String? = null
        val redirects = redirectors.any { (h, p) -> isHost(host, h) && (p.isEmpty() || path.startsWith(p)) }
        val target = if (depth < 2) inner(url) else null
        val inside = target?.let { link(it, depth + 1) }
        val sameSite = inside != null && (inside.host == shown || isHost(inside.host, host))
        val targetReport = inside?.takeIf { !sameSite }
        if (redirects && !sameSite) {
            official = null
            if (targetReport != null) {
                dest = targetReport.dest ?: targetReport.host
                f += Finding(Level.INFO, "Este link só repassa: passa por $shown e abre $dest.")
                targetReport.findings.filter { it.level >= Level.WARN }.take(3).forEach { f += Finding(it.level, "No destino ($dest): ${it.text}") }
            } else f += Finding(Level.WARN, "Este link de $shown só repassa para outro site, e não dá para ver qual.")
        } else if (targetReport != null && targetReport.level == Level.BAD) {
            val d = targetReport.dest ?: targetReport.host
            f += Finding(Level.BAD, "O link carrega outro endereço dentro dele ($d), e esse tem cara de golpe: ${targetReport.findings.first().text}")
        }
        // serviço oficial onde qualquer um publica: não leva o selo de oficial
        val open = openHosts.firstOrNull { isHost(host, it) }
        if (open != null) {
            official = null
            if (f.none { it.level >= Level.WARN }) f += Finding(Level.INFO, "O endereço é de um serviço conhecido ($shown), mas ali qualquer pessoa publica página, formulário ou arquivo: o endereço não garante o conteúdo.")
            if ("export=download" in path || "/download" in path) f += Finding(Level.WARN, "O link baixa um arquivo direto, sem mostrar antes. Só baixe se você esperava receber.")
        }
        if (official != null && f.none { it.level == Level.BAD }) f += Finding(Level.GOOD, "Domínio oficial ($shown).")

        if (Regex("\\.(apk|exe|msi|scr|bat|vbs|jar)(\\?|#|$)").containsMatchIn(path)) f += Finding(Level.BAD, "O link baixa um programa (${path.substringBefore('#').substringAfterLast('.').take(3)}). Não instale nada vindo de link.")
        else if (official == null && !redirects && listOf("login", "signin", "verific", "verify", "atualiz", "update", "premio", "resgat", "desbloque", "confirm", "seguranca", "security", "senha", "password", "pix").any { it in path })
            f += Finding(Level.WARN, "O caminho fala de login/verificação/prêmio num site que não reconheço como oficial.")

        if (f.isEmpty()) f += Finding(Level.INFO, "Não achei sinais de golpe no endereço. Eu não abri o site: só analisei o endereço.")
        return LinkReport(raw, shown, f.sortedByDescending { it.level.ordinal }, dest)
    }

    private fun norm(s: String) = com.coffeelabs.monitor.util.HelioText.plain(s)

    /** Mensagem recebida (SMS, WhatsApp, e-mail): procura os golpes mais comuns no Brasil. */
    fun message(text: String): MsgReport {
        val t = norm(text)
        fun has(vararg w: String) = w.any { it in t }
        val f = mutableListOf<Finding>()
        if (has("codigo") && has("envie", "enviar", "informe", "informar", "me passa", "me manda", "confirme o codigo", "digite", "repasse", "me fala"))
            f += Finding(Level.BAD, "Pede um código recebido por SMS/WhatsApp. Nunca passe: é assim que clonam o WhatsApp e entram na sua conta.")
        if (has("mudei de numero", "troquei de numero", "novo numero", "meu numero novo", "salva esse numero", "salva meu contato") && has("pix", "transfer", "pagar", "emprest", "dinheiro", "boleto", "conta pra"))
            f += Finding(Level.BAD, "\"Mudei de número\" + pedido de dinheiro: golpe do falso parente. Ligue para o número antigo antes de qualquer coisa.")
        else if (has("mudei de numero", "troquei de numero", "meu numero novo"))
            f += Finding(Level.WARN, "\"Mudei de número\": confirme por ligação no número antigo antes de confiar.")
        if (has("central de seguranca", "compra aprovada", "compra suspeita", "transacao suspeita", "nao reconhece", "caso nao reconheca") && has("ligue", "0800", "4004", "clique", "acesse"))
            f += Finding(Level.BAD, "Falsa central do banco: \"compra suspeita, ligue/clique\". Banco não manda você ligar para número de mensagem; use o app ou o número do cartão.")
        if (has("urgente", "imediatamente", "ultimo aviso", "sera bloquead", "sera cancelad", "sera suspens", "conta bloqueada", "em 24 horas", "em 24h", "hoje mesmo", "evite o bloqueio", "regularize"))
            f += Finding(Level.WARN, "Pressa e ameaça de bloqueio: é a principal arma de golpe, para você não pensar.")
        if (has("voce ganhou", "voce foi sorteado", "parabens voce", "premio", "resgate seu", "resgatar", "cashback liberado", "pontos a vencer", "pontos expiram", "valores a receber"))
            f += Finding(Level.WARN, "Promete prêmio, pontos ou dinheiro a receber. Confira só no site/app oficial, digitando o endereço você mesmo.")
        if (has("taxa de entrega", "encomenda retida", "objeto aguardando", "pedido retido", "taxa alfandega", "pague a taxa", "taxa de liberacao"))
            f += Finding(Level.WARN, "Cobrança de taxa para liberar encomenda: os Correios não cobram por link em mensagem.")
        if (has("renda extra", "trabalho em casa", "ganhe r", "ganhe ate", "curtir videos", "meio periodo", "pagamento diario"))
            f += Finding(Level.WARN, "Oferta de renda fácil: costuma virar pedido de \"depósito para liberar o saque\".")
        if (has("boleto", "pix") && has("vence hoje", "pagamento pendente", "em atraso", "negativ", "protesto", "divida"))
            f += Finding(Level.WARN, "Cobrança com pressa por boleto/Pix: confira o beneficiário no app do banco antes de pagar.")
        if (has("senha", "cvv", "codigo de seguranca do cartao", "numero do cartao", "token do banco") && has("informe", "envie", "digite", "confirme", "atualize", "me passa"))
            f += Finding(Level.BAD, "Pede senha ou dados do cartão. Nenhuma empresa séria pede isso por mensagem.")
        if (has("instale", "baixe o app", "baixar o aplicativo", "anydesk", "teamviewer", "acesso remoto", "espelhar a tela"))
            f += Finding(Level.BAD, "Pede para instalar app ou dar acesso remoto: é o golpe da \"mão fantasma\". Não instale.")
        val links = urls(text).map { link(it) }
        if (links.isNotEmpty() && f.any { it.level == Level.WARN } && links.none { it.findings.any { x -> x.level == Level.GOOD } })
            f += Finding(Level.WARN, "Junta pressa/promessa com um link que não é de site oficial: combinação típica de golpe.")
        if (f.count { it.level == Level.WARN } >= 3) f.add(0, Finding(Level.BAD, "Vários sinais de golpe juntos na mesma mensagem."))
        if (f.isEmpty() && links.all { it.level.ordinal <= Level.INFO.ordinal }) f += Finding(Level.GOOD, "Não achei os sinais clássicos de golpe no texto.")
        return MsgReport(f.sortedByDescending { it.level.ordinal }, links)
    }

    /** Pontuação rápida para saber se um texto colado parece mensagem suspeita. */
    fun looksLikeMessage(text: String): Boolean = text.length >= 80 && message(text).let { it.level == Level.BAD || it.findings.count { f -> f.level == Level.WARN } >= 1 }

    /** PDF: procura o que um PDF pode fazer sozinho (rodar código, abrir programa, anexos) e confere os links. */
    fun pdf(name: String, bytes: ByteArray, size: Long): DocCheck.Report {
        val s = String(bytes, Charsets.ISO_8859_1)
        val f = mutableListOf<Finding>()
        val js = "/JavaScript" in s || Regex("/JS\\s*[(<]").containsMatchIn(s)
        val auto = "/OpenAction" in s || "/AA" in s
        if ("/Launch" in s) f += Finding(Level.BAD, "O PDF tenta abrir um programa (ação /Launch). PDF normal não faz isso.")
        if (js && auto) f += Finding(Level.BAD, "Tem código que roda sozinho ao abrir (JavaScript + ação automática).")
        else if (js) f += Finding(Level.WARN, "Tem código JavaScript dentro do PDF. Abra só em leitor atualizado e não permita nada que ele pedir.")
        if ("/EmbeddedFile" in s) f += Finding(Level.WARN, "Tem arquivo anexado dentro do PDF. Não abra o anexo se não esperava.")
        if ("/SubmitForm" in s) f += Finding(Level.WARN, "Tem formulário que envia dados para fora.")
        if ("/Encrypt" in s) f += Finding(Level.INFO, "PDF protegido/criptografado: parte do conteúdo eu não consigo ler.")
        val links = Regex("/URI\\s*\\(([^)]{4,300})\\)").findAll(s).map { it.groupValues[1] }.distinct().take(40).map { link(it) }.toList()
        links.filter { it.level == Level.BAD }.take(3).forEach { l -> f += Finding(Level.BAD, "Link perigoso dentro do PDF (${l.host}): ${l.findings.first().text}") }
        links.filter { it.level == Level.WARN }.take(2).forEach { l -> f += Finding(Level.WARN, "Link para conferir (${l.host}): ${l.findings.first().text}") }
        if (f.none { it.level == Level.BAD || it.level == Level.WARN }) f.add(0, Finding(Level.GOOD, "Não achei nada perigoso no PDF (sem código automático, sem programa, links ok)."))
        f += Finding(Level.INFO, "PDF pode ter partes compactadas que eu não leio; mantenha o leitor de PDF atualizado.")
        return DocCheck.Report(name, (size / 1024).toInt(), false, if (js) 1 else 0, links.map { it.host }.distinct(), 0, false, f.sortedByDescending { it.level.ordinal })
    }
}
