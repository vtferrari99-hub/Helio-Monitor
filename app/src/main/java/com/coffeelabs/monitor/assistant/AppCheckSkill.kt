package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.Finding
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.Stores
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt

/**
 * Raio-X de um app: "o Instagram é seguro?", "posso confiar no Nubank?", "pesquise sobre o WhatsApp",
 * "o TikTok me espiona?", "permissões do Instagram".
 *
 * O Hélio responde com o que ele VÊ neste celular: de onde o app veio, quando foi atualizado,
 * quais acessos sensíveis estão ligados, acessos especiais (acessibilidade, administrador,
 * notificações, sobreposição) e quanto de internet ele usou. Nada sai do aparelho.
 * O que a empresa faz com os dados não dá para ver daqui: as fontes da internet ficam guardadas
 * e só aparecem se você pedir ("pesquisa isso", "manda o link").
 *
 * Só responde quando acha um app instalado com esse nome; senão deixa os outros comandos tentarem
 * ("esse Wi-Fi é seguro?", "esse link é seguro?", "pesquisar golpe do pix" continuam como antes).
 */
object AppCheckSkill {

    /** Pedido encontrado na frase. [strict] = o nome precisa bater certinho; [saysApp] = você escreveu "app". */
    data class Ask(val target: String, val strict: Boolean, val saysApp: Boolean)

    private const val ART = "(?:o |a |os |as |esse |essa |este |esta |meu |minha |do |da |no |na |nesse |nessa |em |sobre |pro |pra |para o |para a )*"
    private const val APP = "(?:(?:app|aplicativo|programa) (?:do |da )?)?"
    private const val LEAD = "^(?:h[eé]lio )?(?:e |mas |entao |agora |ok |sera que )*"
    private const val BAD = "seguro|segura|seguros|confiavel|confiaveis|perigoso|perigosa|suspeito|suspeita|de confianca|virus|golpe|espiao|malicioso|maliciosa|falso|falsa|original|oficial|do bem|do mal|invasivo"

    /** "o instagram é seguro?", "instagram é confiável mesmo?", "o app do nubank é perigoso?" */
    private val isSafeRx = Regex("$LEAD$ART$APP(.+?) (?:e|eh|esta|ta|parece|seria|sao) (?:um |uma |bem |muito |mesmo |realmente |app |aplicativo )*(?:$BAD)\\b.*$")

    /** "posso confiar no instagram?", "é seguro usar o instagram?", "dá pra confiar no nubank?" ("confiar" chega como "confio" depois da correção de digitação) */
    private val canTrustRx = Regex("$LEAD(?:eu )?(?:posso|da pra|da para|devo|consigo|e seguro|e confiavel|e perigoso|tem perigo em|tem risco em|vale a pena) (?:eu )?(?:confiar|confio|usar|manter|deixar|ficar com|instalar|continuar usando|continuar com) $ART$APP(.+)$")

    /** "o instagram me espiona?", "o tiktok tem vírus?", "o whatsapp rouba meus dados?" */
    private val spiesRx = Regex("$LEAD$ART$APP(.+?) (?:me |esta me |ta me |fica me |anda me )?(?:espiona|espionando|vigia|vigiando|escuta|escutando|ouve|ouvindo|rastreia|rastreando|grava|gravando|tem virus|tem malware|tem espiao|rouba|roubando|coleta|coletando|vaza|vazando|vazou|pega meus dados|ve minhas|le minhas)\\b.*$")

    /** "pesquise sobre o instagram", "o que você sabe sobre o instagram?", "raio-x do whatsapp", "analisa o tiktok" */
    private val aboutRx = Regex(
        "$LEAD(?:por favor )?(?:pode |quero |queria )?(?:me )?(?:" +
            "o que voce (?:sabe|acha|tem|ve|viu|descobriu) (?:sobre|do|da|de|no|na)|(?:me )?fal[ae] (?:sobre|do|da)|" +
            "(?:pesquisar|pesquisa|pesquise|buscar|busca|busque|procurar|procura|procure|investigar|investiga|investigue|analisar|analisa|analise|" +
            "verificar|verifica|verifique|checar|checa|cheque|conferir|confere|confira|avaliar|avalia|avalie|examinar|examina|examine|estudar|estuda|estude)|" +
            "(?:faz |faca |fazer )?(?:um |uma )?(?:raio-x|raio x|ficha|dossie|analise|pesquisa|varredura|check-up|checkup)" +
            ") $ART$APP(.+)$",
    )

    /** "permissões do instagram", "quais acessos o instagram tem?", "o que o instagram acessa?" */
    private val permsRx = Regex("$LEAD(?:quais (?:sao )?(?:as |os )?)?(?:permissoes|permissao|acessos|acesso) (?:que )?$ART$APP(.+?)(?: (?:tem|usa|pede|pediu|possui))?$")
    private val accessRx = Regex("$LEAD(?:o que|quais dados|que dados) $ART$APP(.+?) (?:acessa|pode acessar|consegue acessar|sabe de mim|sabe sobre mim|ve|consegue ver|pode ver|pega|coleta|tem acesso)\\b.*$")

    /** Sobras no fim do nome ("instagram mesmo", "nubank no meu celular"). */
    private val tail = Regex("(?: (?:mesmo|de verdade|realmente|ainda|aqui|hoje|agora|h[eé]lio|por favor|pra mim|para mim|no meu celular|no celular|no meu aparelho|instalado|instalada|que eu tenho|que tenho|pra usar|para usar|de usar|tem|e))+$")

    /** Assuntos que já têm dono no Hélio: nunca são tratados como nome de app. */
    private val own = setOf(
        "wi-fi", "wifi", "rede", "roteador", "modem", "internet", "link", "links", "site", "sites", "mensagem", "mensagens", "sms", "arquivo", "arquivos", "pdf", "html", "apk",
        "manual", "api", "documento", "celular", "aparelho", "telefone", "sistema", "android", "helio", "github", "repositorio", "codigo", "camera", "cameras", "bluetooth", "nfc", "vpn",
        "chamada", "chamadas", "ligacao", "numero", "download", "downloads", "clima", "bateria", "memoria", "ram", "armazenamento", "isso", "isto", "aquilo", "ele", "ela", "eles", "elas",
        "tudo", "algo", "nada", "aqui", "ai", "la", "voce", "eu", "que", "qual", "quem", "como", "onde", "pix", "senha", "conta", "email", "e-mail", "casa", "dados",
        "aparelhos", "dispositivo", "dispositivos", "conexao", "seguranca", "protecoes", "atualizacao", "kotlin", "java", "golpe", "boleto", "compra", "pagamento", "agora", "atualizacoes", "contatos", "notificacoes", "permissoes", "acessos",
        "app", "apps", "aplicativo", "aplicativos", "programa", "esse", "essa", "este", "esta", "todos", "todas", "meus", "minhas",
    )

    /** Destino claro na internet: fica com a busca ("pesquisar instagram no google"). */
    private val webMarker = Regex("\\b(?:no google|na internet|no chrome|na web|online|no youtube|no you tube|no maps|no mapa|nas noticias|noticias|imagens|fotos|videos|reclame aqui|reclamacoes)\\b")

    private fun tidy(raw: String): String? {
        val t = tail.replace(raw.trim(), "").trim()
        if (t.isBlank() || t.length > 40 || t.split(' ').size > 4) return null
        if (t.split(' ').first() in own || t in own) return null
        return t
    }

    /** Dá para afirmar "não está instalado"? Só para um nome curto, sem palavras de enchimento. */
    private val filler = setOf("algum", "alguma", "alguns", "nenhum", "nenhuma", "que", "de", "do", "da", "tem", "existe", "ha", "um", "uma", "outro", "outra", "qualquer", "certo", "tal", "novo", "nova")

    /**
     * O que a frase pede, ou null se não é sobre a segurança de um app.
     * [q] = frase já em minúsculas, sem acentos e sem pontuação (como sai de Understand.clean).
     */
    fun ask(q: String): Ask? {
        val n = q.replace(Regex("\\s+"), " ").trim()
        if (n.isBlank() || webMarker.containsMatchIn(n)) return null
        val saysApp = Regex("\\b(?:app|aplicativo|programa)\\b").containsMatchIn(n)
        // pergunta direta de segurança: aceita nome parecido ("intagram")
        for (rx in listOf(canTrustRx, isSafeRx, spiesRx)) rx.find(n)?.let { m -> tidy(m.groupValues[1])?.let { return Ask(it, strict = false, saysApp = saysApp) } }
        // pedido aberto ("pesquise sobre X", "permissões do X"): só com o nome certinho, para não roubar outros comandos
        for (rx in listOf(accessRx, permsRx, aboutRx)) rx.find(n)?.let { m -> tidy(m.groupValues[1])?.let { return Ask(it, strict = true, saysApp = saysApp) } }
        return null
    }

    /** Distância de edição simples (para erro de digitação no nome do app). */
    private fun dist(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    /** "intagram" ≈ "instagram", mas "telegram" ≠ "telefone": só 1 letra de erro (2 em nomes longos). */
    private fun typo(a: String, b: String): Boolean {
        if (a.length < 5 || b.length < 5 || kotlin.math.abs(a.length - b.length) > 2) return false
        return dist(a, b) <= if (minOf(a.length, b.length) >= 8) 2 else 1
    }

    private fun score(app: AppEntry, target: String): Double {
        val l = HelioMemory.norm(app.label)
        val t = HelioMemory.norm(target)
        if (l.isBlank() || t.isBlank()) return 0.0
        val words = l.split(' ')
        return when {
            l == t -> 1.0
            l.startsWith("$t ") || t.startsWith("$l ") -> 0.92
            t.length >= 3 && words.any { it == t } -> 0.88
            // erro de digitação no nome ("intagram", "whatsap")
            typo(l, t) || words.any { typo(it, t) } -> 0.8
            else -> 0.0
        }
    }

    /** App instalado que bate com o nome pedido (o mais parecido; no empate, o que tem ícone e foi você que instalou). */
    fun resolve(a: Ask, apps: List<AppEntry>): AppEntry? {
        val min = if (a.strict) 0.88 else 0.78
        return apps.asSequence()
            .map { it to score(it, a.target) }
            .filter { it.second >= min }
            .sortedWith(compareByDescending<Pair<AppEntry, Double>> { it.second }.thenByDescending { it.first.hasLauncher }.thenBy { it.first.isSystem })
            .firstOrNull()?.first
    }

    /** "e o whatsapp?" logo depois de um raio-X: continua no mesmo assunto com outro app. */
    private val nextRx = Regex("^e (?:o |a |do |da |no |na )?$APP(.+)$")

    /**
     * Resposta pronta, ou null se a frase não é sobre um app.
     * [subject] = assunto da resposta anterior (para o "e o whatsapp?").
     */
    fun answer(q: String, apps: () -> List<AppEntry>, findings: (String) -> List<Finding>, isKnown: (String) -> Boolean, hasUsage: Boolean, selfPackage: String, subject: String? = null, now: Long = System.currentTimeMillis()): Reply? {
        val direct = ask(q)
        val list by lazy { apps() }
        // continuação: só vale se a resposta anterior foi o raio-X de um app
        val follow = if (direct == null && subject != null) nextRx.find(q.trim())?.let { m -> tidy(m.groupValues[1]) }
            ?.takeIf { list.any { a -> a.label == subject } }?.let { Ask(it, strict = true, saysApp = false) } else null
        val a = direct ?: follow ?: return null
        val app = resolve(a, list)
        if (app == null) {
            // só afirma "não está instalado" quando você perguntou direto e disse que é um app
            val words = a.target.split(' ')
            if (!a.saysApp || a.strict || words.size > 2 || words.any { it in filler || it in own }) return null
            val name = a.target.replaceFirstChar { it.uppercase() }
            return Reply(
                "Não achei \"$name\" instalado aqui, então não tenho como olhar por dentro. Quer que eu pesquise sobre ele?",
                subject = name,
                offer = webLinks(name, null, fromStore = false),
            )
        }
        if (app.packageName == selfPackage) return null // "o Hélio é seguro?" fica com a conversa normal
        return report(app, findings(app.packageName), isKnown(app.packageName), hasUsage, now)
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** Fontes da internet (abrem no navegador, só quando você toca). O Hélio não envia nada sozinho. */
    fun webLinks(label: String, pkg: String?, fromStore: Boolean): List<ChatAction> = buildList {
        add(ChatAction("📰 Notícias de segurança", ChatAction.Kind.LINK, url = "https://www.google.com/search?tbm=nws&q=" + enc("$label app vazamento de dados falha de segurança")))
        add(ChatAction("🔎 É seguro? (Google)", ChatAction.Kind.LINK, url = "https://www.google.com/search?q=" + enc("$label app é seguro privacidade")))
        if (pkg != null && Regex("^[A-Za-z0-9_.]+$").matches(pkg)) {
            add(ChatAction("🕵️ Rastreadores (Exodus)", ChatAction.Kind.LINK, url = "https://reports.exodus-privacy.eu.org/reports/search/$pkg"))
            if (fromStore) add(ChatAction("Página na loja", ChatAction.Kind.LINK, url = "https://play.google.com/store/apps/details?id=$pkg"))
        }
    }

    private fun days(ms: Long) = (ms / DAY).coerceAtLeast(0)

    private fun updatedAgo(app: AppEntry, now: Long): String {
        val d = days(now - app.lastUpdate)
        return when {
            app.lastUpdate <= 0 -> "data desconhecida"
            d == 0L -> "hoje"
            d == 1L -> "ontem"
            d < 60 -> "há $d dias"
            d < 365 -> "há ${d / 30} meses"
            else -> "há mais de ${d / 365} ano${if (d / 365 > 1) "s" else ""}"
        }
    }

    private fun joinPt(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " e " + items.last()
    }

    /** "Esse app é seguro?", "raio-x de app": sem nome, o Hélio explica como pedir. */
    private val genericRx = Regex("^(?:h[eé]lio )?(?:(?:esse|este|um|o|meu|aquele|qualquer|algum) (?:app|aplicativo) (?:e|eh|esta|ta) (?:seguro|confiavel|perigoso)|(?:fazer |faz |faca )?(?:um )?(?:raio-x|raio x) (?:de|do|dum|de um) (?:app|aplicativo)|(?:pesquisar|analisar|verificar|checar) (?:sobre )?(?:um |o )?(?:app|aplicativo))$")

    fun isGeneric(q: String) = genericRx.matches(q.replace(Regex("\\s+"), " ").trim())

    fun explain() = Reply(
        "Me diga o nome do app, por exemplo \"o Instagram é seguro?\". Eu olho de onde ele veio, quando foi atualizado e quais acessos estão ligados nele. Tudo aqui no celular.",
    )

    /** O achado dito em fala ("tem acessibilidade ligada"), pelo tipo dele. */
    private fun why(f: Finding): String = when (f.id.substringBefore(':')) {
        "acc" -> "tem a acessibilidade ligada (lê a tela e toca por você)"
        "adm" -> "é administrador do dispositivo"
        "lis" -> "lê suas notificações"
        "ovl" -> "pode desenhar por cima de outros apps"
        "hid" -> "não tem ícone e tem acesso sensível"
        "sus" -> "veio de fora da loja e tem acesso sensível"
        "side" -> "foi instalado por fora da loja"
        "sms" -> "lê seus SMS"
        "inst" -> "pode instalar outros apps"
        "bgl" -> "sabe sua localização com o app fechado"
        "night" -> "usou muita internet de madrugada"
        else -> f.title.substringBefore(':').trim().replaceFirstChar { it.lowercase() }
    }

    /** O raio-X em si. Sem Android: dá para testar. */
    fun report(app: AppEntry, findings: List<Finding>, known: Boolean, hasUsage: Boolean, now: Long = System.currentTimeMillis()): Reply {
        val high = findings.filter { it.severity == Severity.HIGH }
        val medium = findings.filter { it.severity == Severity.MEDIUM }
        // "instalado recentemente" não é acesso: fica fora da lista
        val special = findings.filter { !it.id.startsWith("new:") && !it.id.startsWith("side:") }.sortedBy { it.severity.ordinal }
        val stale = !app.isSystem && app.lastUpdate > 0 && days(now - app.lastUpdate) > 365
        // app de fora da loja que você já disse que conhece não vira alerta de novo
        val outside = app.sideloaded && !known
        val origin = when {
            app.isSystem -> "veio de fábrica"
            app.sideloaded -> "foi instalado por fora da loja (${Stores.name(app.installer)})"
            else -> "veio da ${Stores.name(app.installer)}"
        }
        val perms = app.sensitiveGranted
        val permsText = when {
            perms.isEmpty() -> "Nenhum acesso sensível ligado."
            perms.size == 1 -> "Tem 1 acesso sensível ligado: ${perms[0]}."
            else -> "Tem ${perms.size} acessos sensíveis ligados: ${joinPt(perms.take(5))}${if (perms.size > 5) " e mais ${perms.size - 5}" else ""}."
        }
        val level = when {
            high.isNotEmpty() -> 2
            medium.isNotEmpty() || outside || stale || !app.enabled -> 1
            else -> 0
        }
        /** Motivos em uma frase: com vírgulas, ou com ponto e vírgula quando algum motivo já tem "e" no meio. */
        fun reasons(items: List<String>) = if (items.any { " e " in it }) items.joinToString("; ") else joinPt(items)
        val head = when (level) {
            2 -> "🚨 Eu não confiaria no ${app.label}: ele ${reasons(high.take(2).map(::why))}. Se não foi você que instalou, tire do celular."
            1 -> "⚠️ ${app.label} pede atenção: ele " + reasons(buildList {
                medium.take(2).forEach { add(why(it)) }
                if (outside && medium.none { it.id.startsWith("sus:") || it.id.startsWith("hid:") }) add("foi instalado por fora da loja")
                if (stale) add("está sem atualização ${updatedAgo(app, now)}")
                if (!app.enabled) add("está desativado")
            }.distinct().take(3)) + "."
            // "parece seguro" tem limite: eu vejo os acessos, não o que a empresa faz com os dados
            else -> "✓ ${app.label} parece seguro aqui: $origin e foi atualizado ${updatedAgo(app, now)}."
        }
        val limit = if (level == 0) " Eu vejo o que ele pode acessar no celular, não o que a empresa faz com os dados." else ""

        fun icon(f: Finding) = when (f.severity) { Severity.HIGH -> "🚨"; Severity.MEDIUM -> "⚠️"; else -> "•" }
        val rows = buildList {
            add("Origem" to when {
                app.isSystem -> "De fábrica"
                app.sideloaded -> "${if (known) "" else "⚠️ "}${Stores.name(app.installer)}"
                else -> "✓ ${Stores.name(app.installer)}"
            })
            add("Versão" to listOfNotNull(app.versionName?.take(18), "atualizado ${updatedAgo(app, now)}").joinToString(" · "))
            add("Acessos ligados" to if (perms.isEmpty()) "nenhum sensível" else perms.joinToString(", "))
            special.take(4).forEach { f -> add("${icon(f)} ${f.title.substringBefore(':').trim()}" to f.severity.label) }
            if (hasUsage) {
                app.dataBytes7d?.let { add("Internet (7 dias)" to Fmt.bytes(it)) }
                add("Uso (7 dias)" to if (app.foregroundMs7d > 0) Fmt.duration(app.foregroundMs7d) else "não abriu")
            }
            if (known) add("Conhecido" to "✓ você marcou")
        }
        val actions = buildList {
            if (level == 2) {
                high.firstOrNull { it.action != FixAction.NONE && it.action != FixAction.UNINSTALL && it.action != FixAction.APP_DETAILS }
                    ?.let { add(ChatAction(it.action.label, ChatAction.Kind.FIX, fix = it.action, pkg = app.packageName)) }
                if (!app.isSystem) add(ChatAction("Desinstalar", ChatAction.Kind.FIX, fix = FixAction.UNINSTALL, pkg = app.packageName, danger = true))
            }
            if (perms.isNotEmpty() || level > 0) add(ChatAction("Ver acessos", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = app.packageName))
            // 1.28.1: o código do app por dentro (DexXray)
            add(ChatAction("Ver por dentro", ChatAction.Kind.ASK, query = "por dentro do ${app.label}"))
        }
        return Reply(
            head + (if (level == 2) "" else " $permsText") + limit,
            ChatCard("Raio-X: ${app.label.take(24)}", rows, when (level) { 2 -> Tone.BAD; 1 -> Tone.NEUTRAL; else -> Tone.GOOD }),
            actions,
            subject = app.label,
            more = webLinks(app.label, app.packageName, fromStore = app.installer == "com.android.vending"),
        )
    }
}
