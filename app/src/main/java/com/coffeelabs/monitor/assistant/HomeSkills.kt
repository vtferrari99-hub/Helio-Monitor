package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.DocCheck
import com.coffeelabs.monitor.data.LanLogic
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val hm get() = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
private val dhm get() = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))

/** "Histórico da rede", "quem entrou hoje?", "o que conectou de madrugada?". */
object NetHistorySkill {
    private fun has(q: String, vararg w: String) = w.any { it in q }

    fun matches(q: String) = has(q, "historico da rede", "historico do wi-fi", "historico de rede", "quem entrou", "quem saiu", "o que entrou", "o que saiu", "o que conectou",
        "quem conectou", "entrou na rede", "entrou no wi-fi", "entradas e saidas", "movimento da rede", "conectou de madrugada", "entrou de madrugada") &&
        !has(q, "github", "bluetooth", "chamada") &&
        // "o último aparelho que entrou na rede" é a ficha dele (1.57.0)
        !LanSkill.isNewest(q)

    /** Período pedido: (início, fim, nome). */
    fun period(q: String, now: Long): Triple<Long, Long, String> {
        val day = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val h = 3600_000L
        return when {
            has(q, "madrugada") -> Triple(day, minOf(now, day + 6 * h), "de madrugada (0h às 6h)")
            has(q, "ontem") -> Triple(day - 24 * h, day, "ontem")
            has(q, "hoje") -> Triple(day, now, "hoje")
            has(q, "semana") -> Triple(now - 7 * 24 * h, now, "nos últimos 7 dias")
            else -> Triple(now - 24 * h, now, "nas últimas 24 horas")
        }
    }

    fun answer(q: String, a: LanAccess, now: Long = System.currentTimeMillis()): Reply {
        val all = a.history()
        if (all.isEmpty()) return Reply(
            "Ainda não tenho histórico da rede. Eu começo a anotar quem entra e sai quando você manda vigiar a sua rede (confiro a cada 30 minutos e sempre que você conecta).",
            null, listOf(ChatAction("Vigiar minha rede", ChatAction.Kind.ASK, query = "vigiar minha rede")),
        )
        val (from, to, label) = period(q, now)
        val onlyIn = has(q, "entrou", "conectou") && !has(q, "saiu")
        val onlyOut = has(q, "saiu") && !has(q, "entrou", "conectou")
        val ev = all.filter { it.time in from..to && (!onlyIn || it.joined) && (!onlyOut || !it.joined) }.sortedByDescending { it.time }
        if (ev.isEmpty()) return Reply("Nenhum aparelho ${if (onlyOut) "saiu" else if (onlyIn) "entrou" else "entrou ou saiu"} $label. ✓ (Eu confiro a cada 30 minutos, então a hora é aproximada.)")
        val news = ev.count { it.isNew }
        return Reply(
            "$label: ${ev.count { it.joined }} entrada(s) e ${ev.count { !it.joined }} saída(s)" + (if (news > 0) ", sendo $news de aparelho que nunca tinha estado aqui 🆕" else "") +
                ". A hora é aproximada (confiro a cada 30 minutos; celular em repouso pode aparecer como \"saiu\").".replaceFirstChar { it },
            ChatCard("Histórico da rede", ev.map { e ->
                "${(if (to - from > 24 * 3600_000L) dhm else hm).format(Date(e.time))} ${if (e.joined) (if (e.isNew) "🆕" else "🟢") else "🔴"} ${e.name} ${if (e.joined) "entrou" else "saiu"}" to e.ip
            }, if (news > 0) Tone.BAD else Tone.NEUTRAL, limit = 10),
            listOf(ChatAction("Quem está agora?", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?")),
        ).let { it.copy(text = it.text.replaceFirstChar { c -> c.uppercase() }) }
    }
}

/** Rotinas: "vou dormir", "saí de casa", "cheguei em casa". Uma frase, várias conferências. */
object RoutineSkill {
    enum class Mode { NIGHT, LEAVE, ARRIVE }

    private fun has(q: String, vararg w: String) = w.any { it in q }

    fun mode(q: String): Mode? = when {
        has(q, "vou dormir", "indo dormir", "vou deitar", "ja vou deitar", "modo noite", "modo dormir", "hora de dormir", "rotina da noite") -> Mode.NIGHT
        has(q, "sai de casa", "saindo de casa", "vou sair", "estou saindo", "to saindo", "modo sair", "modo fora", "vou viajar", "rotina de saida") -> Mode.LEAVE
        has(q, "cheguei em casa", "to em casa", "estou em casa", "ja cheguei", "modo casa", "rotina de chegada") || q.trim() == "cheguei" -> Mode.ARRIVE
        else -> null
    }

    private fun scan(c: AssistantContext): LanLogic.View? = runCatching { c.lan?.scan() }.getOrNull()?.takeIf { it.ok }

    fun answer(m: Mode, c: AssistantContext): Reply {
        val b = c.live?.battery
        val v = scan(c)
        val cams = runCatching { c.cams?.list()?.size }.getOrNull() ?: 0
        val rows = mutableListOf<Pair<String, String>>()
        val acts = mutableListOf<ChatAction>()
        b?.let { rows += "Bateria" to "${it.level}%" + if (it.charging) " carregando" else "" }
        if (v != null) {
            val risky = v.router.count { it.level == LanLogic.Level.BAD }
            rows += "Rede ${v.network ?: ""}".trim() to "${v.items.size} aparelhos" + (if (v.newOnes.isNotEmpty()) " · 🆕 ${v.newOnes.size}" else "")
            rows += "Vigia da rede" to if (v.watched) "ligada ✓" else "desligada"
            if (risky > 0) rows += "Roteador" to "🚨 $risky problema(s)"
            if (v.newOnes.isNotEmpty() || risky > 0) acts += ChatAction("Ver a rede", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?")
            if (!v.watched && v.canWatch) acts += ChatAction("Vigiar minha rede", ChatAction.Kind.ASK, query = "vigiar minha rede")
        } else rows += "Rede" to "fora do Wi-Fi"
        if (cams > 0) rows += "Câmeras" to "$cams cadastrada(s)"
        val news = v?.newOnes.orEmpty()
        return when (m) {
            Mode.NIGHT -> {
                acts += ChatAction("Não perturbe", ChatAction.Kind.ASK, query = "ligar não perturbe")
                if (cams > 0) acts += ChatAction("Minhas câmeras", ChatAction.Kind.ASK, query = "Minhas câmeras")
                Reply(
                    "Boa noite! Conferi antes de você dormir: " + when {
                        news.isNotEmpty() -> "🆕 tem ${news.size} aparelho(s) novo(s) na rede (${news.take(2).joinToString(", ") { it.display }}). Vale olhar antes de deitar."
                        v == null -> "você não está no Wi-Fi de casa, então não olhei a rede."
                        else -> "nenhum aparelho novo na rede. ✓"
                    } + (if (b != null && b.level < 30 && !b.charging) " A bateria está em ${b.level}%: coloque para carregar." else "") + " Eu continuo de vigia.",
                    ChatCard("Rotina da noite", rows, if (news.isNotEmpty()) Tone.BAD else Tone.GOOD), acts,
                )
            }
            Mode.LEAVE -> {
                c.lan?.mark?.invoke("left")
                acts += ChatAction("Desligar Bluetooth", ChatAction.Kind.ASK, query = "desliga o bluetooth")
                Reply(
                    "Bom passeio! Anotei a hora da saída: quando você disser \"cheguei\", eu conto quem entrou na rede nesse tempo. " +
                        (if (v != null && !v.watched) "A vigia da rede está desligada: ligue para eu anotar quem entra enquanto você está fora. " else "") +
                        "Na rua: evite Wi-Fi aberto (eu aviso a cada rede nova) e, se não for usar, desligue o Bluetooth." +
                        (if (b != null && b.level < 40 && !b.charging) " Bateria em ${b.level}%: leve o carregador." else "") +
                        (if (cams > 0) " As câmeras eu só mostro quando você está no Wi-Fi de casa." else ""),
                    ChatCard("Rotina de saída", rows, Tone.NEUTRAL), acts,
                )
            }
            Mode.ARRIVE -> {
                val since = c.lan?.markAt?.invoke("left") ?: 0L
                val ev = if (since > 0) runCatching { c.lan?.history?.invoke() }.getOrNull().orEmpty().filter { it.time >= since && it.joined } else emptyList()
                val strangers = ev.count { it.isNew }
                if (since > 0) rows += "Fora desde" to dhm.format(Date(since))
                if (since > 0) rows += "Entraram na rede" to "${ev.size}" + if (strangers > 0) " · 🆕 $strangers" else ""
                if (ev.isNotEmpty()) acts += ChatAction("Ver histórico", ChatAction.Kind.ASK, query = "histórico da rede")
                if (cams > 0) acts += ChatAction("Minhas câmeras", ChatAction.Kind.ASK, query = "Minhas câmeras")
                acts += ChatAction("Quem está no Wi-Fi?", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?")
                Reply(
                    "Bem-vindo de volta! " + when {
                        strangers > 0 -> "🆕 Enquanto você esteve fora, $strangers aparelho(s) que eu nunca tinha visto entrou(aram) na rede. Veja o histórico."
                        since > 0 && ev.isNotEmpty() -> "Enquanto você esteve fora, ${ev.size} aparelho(s) conhecido(s) se conectou(aram). Nada de estranho."
                        since > 0 -> "Ninguém novo entrou na rede enquanto você esteve fora. ✓"
                        news.isNotEmpty() -> "🆕 Tem ${news.size} aparelho(s) novo(s) na rede agora."
                        v == null -> "Você ainda não está no Wi-Fi de casa."
                        else -> "Está tudo como eu conheço na rede. ✓ (Diga \"saí de casa\" ao sair, que na volta eu conto o que mudou.)"
                    },
                    ChatCard("Rotina de chegada", rows, if (strangers > 0 || news.isNotEmpty()) Tone.BAD else Tone.GOOD), acts.distinctBy { it.label },
                )
            }
        }
    }
}

/** Manual/página recebida (HTML): "é seguro abrir?" e, se for manual de API, se a API é bem feita. */
object DocSkill {
    private fun has(q: String, vararg w: String) = w.any { it in q }

    /** Pedido de salvar o arquivo conferido no Drive: é o que o "sim" da pergunta do Hélio roda. */
    const val SAVE_YES = "salvar o arquivo no drive"
    /** A pergunta que o Hélio faz depois de conferir um arquivo. */
    const val SAVE_ASK = "Quer salvar esse arquivo no seu Drive? Responda \"sim\" que eu peço a sua digital e salvo lá para você baixar."
    private val SAVE_PHRASES = setOf(SAVE_YES, "salva o arquivo no drive", "salve o arquivo no drive", "salvar arquivo no drive", "salve arquivo no drive", "salva arquivo no drive")

    /** true = a frase pede para salvar o arquivo conferido no Drive (só essas frases; "backup no drive" é outro pedido). */
    fun isSaveToDrive(q: String) = q.trim().lowercase() in SAVE_PHRASES

    fun matches(q: String) = has(q, "manual de api", "manual da api", "documentacao de api", "documentacao da api", "doc de api", "validar api", "validar uma api", "validacao de api",
        "api e segura", "api segura", "seguranca de api", "seguranca da api", "analisar api", "verificar api", "arquivo html", "analisar html", "verificar html",
        "abrir manual", "validar openapi", "conferir openapi", "verificar openapi", "validar swagger", "arquivo yaml", "verificar arquivo", "analisar arquivo", "analisar documento", "verificar documento", "verificar manual", "analisar manual")

    fun explain() = Reply(
        "Eu consigo ler um manual de API (arquivo HTML) ou a descrição OpenAPI/Swagger (YAML ou JSON) antes de você abrir e dizer duas coisas: se o ARQUIVO faz algo perigoso e se a API descrita segue as boas práticas. " +
            "Para usar: no WhatsApp ou no Arquivos, toque no arquivo → Abrir com → Hélio (ou toque em Escolher arquivo). Eu só leio o texto; não executo nada e não uso internet.",
        ChatCard("O que eu confiro", listOf(
            "No arquivo: código escondido, redirecionamento, campo de senha, envio de dados, downloads (APK/EXE), links encurtados ou disfarçados" to "",
            "Na API: tudo em HTTPS" to "",
            "OpenAPI: cada operação pede chave? Nada que muda dados sem chave" to "",
            "CPF, senha e token fora da URL; CPF real nos exemplos é vazamento" to "",
            "Autenticação forte (token/OAuth/certificado), nunca na URL" to "",
            "Nenhuma chave ou senha de verdade dentro do manual" to "",
            "Webhook com assinatura (prova de que o aviso é deles)" to "",
            "Idempotência em pagamento (não cobrar em dobro)" to "",
            "Ambiente de testes separado e limite de requisições" to "",
        ), Tone.NEUTRAL),
        listOf(ChatAction("Escolher arquivo", ChatAction.Kind.PICK_DOC)),
    )

    private fun icon(l: DocCheck.Level) = when (l) { DocCheck.Level.BAD -> "🚨"; DocCheck.Level.WARN -> "⚠️"; DocCheck.Level.INFO -> "ℹ️"; DocCheck.Level.GOOD -> "✓" }

    /** Relatório em texto, para ir junto com o arquivo quando você compartilha (dupla checagem). */
    fun plain(r: DocCheck.Report, version: String): String = buildString {
        append("Relatório do Hélio $version\nArquivo: ${r.name} (${r.sizeKb} kB)\nVeredito: ")
        append(when (r.level) { DocCheck.Level.BAD -> "NÃO RECOMENDO ABRIR"; DocCheck.Level.WARN -> "ATENÇÃO"; else -> "parece seguro" })
        append("\nManual de API: ${if (r.isApiDoc) "sim, ${r.endpoints} chamadas" else "não"} · scripts: ${r.scripts}\n\nAchados:\n")
        r.findings.forEach { append("${icon(it.level)} ${it.text}\n") }
        if (r.hosts.isNotEmpty()) append("\nSites citados: ${r.hosts.take(15).joinToString(", ")}\n")
    }

    fun report(r: DocCheck.Report): Reply {
        val bad = r.findings.count { it.level == DocCheck.Level.BAD }
        val warn = r.findings.count { it.level == DocCheck.Level.WARN }
        val head = when (r.level) {
            DocCheck.Level.BAD -> "🚨 Não recomendo abrir \"${r.name}\": achei $bad sinal(is) de perigo."
            DocCheck.Level.WARN -> "⚠️ \"${r.name}\" pode ser aberto, mas com $warn ponto(s) de atenção."
            else -> "✓ \"${r.name}\" parece seguro de abrir: não achei nada perigoso."
        }
        if (r.openApi != null) return openApi(r, head)
        val kind = if (r.name.lowercase().endsWith(".pdf")) " É um PDF: conferi código automático, anexos e os links." else if (r.isApiDoc) " É um manual de API (${r.endpoints} chamada(s) descritas); conferi também as boas práticas da API." else if (!r.isHtml) " Não parece uma página HTML; li como texto." else ""
        return Reply(
            head + kind + " Eu só li o texto do arquivo: isso reduz o risco, mas não substitui confirmar com quem enviou se o arquivo é oficial.",
            ChatCard(
                "${r.name.take(28)} · ${r.sizeKb} kB",
                r.findings.take(12).map { "${icon(it.level)} ${it.text}" to "" } +
                    listOf("Scripts na página" to "${r.scripts}", "Sites citados" to "${r.hosts.size}") +
                    r.hosts.take(6).map { "• $it" to "site" },
                when (r.level) { DocCheck.Level.BAD -> Tone.BAD; DocCheck.Level.WARN -> Tone.NEUTRAL; else -> Tone.GOOD },
                limit = 8,
            ),
            listOf(
                ChatAction(if (r.level == DocCheck.Level.BAD) "Abrir mesmo assim" else "Abrir", ChatAction.Kind.OPEN_DOC, danger = r.level == DocCheck.Level.BAD),
                ChatAction("Salvar no Drive", ChatAction.Kind.SAVE_DOC_DRIVE),
                ChatAction("Compartilhar arquivo + relatório", ChatAction.Kind.SHARE_DOC),
                ChatAction("O que eu confiro?", ChatAction.Kind.ASK, query = "validar manual de api"),
            ),
        )
    }
}

/** Laudo de um arquivo OpenAPI/Swagger (1.43.0): a descrição da API, sem chamar a API. */
private fun openApi(r: DocCheck.Report, head: String): Reply {
    fun icon(l: DocCheck.Level) = when (l) { DocCheck.Level.BAD -> "🚨"; DocCheck.Level.WARN -> "⚠️"; DocCheck.Level.INFO -> "ℹ️"; DocCheck.Level.GOOD -> "✓" }
    val body = head.replace("parece seguro de abrir: não achei nada perigoso", "está bem descrito: não achei falha de segurança")
        .replace("Não recomendo abrir", "Atenção com a API de").replace("pode ser aberto, mas com", "tem")
    return Reply(
        "$body É um ${r.openApi} com ${r.endpoints} operação(ões). Li só a descrição: não chamei a API. Confiro HTTPS, chave em cada operação, chave e dado sensível na URL, chaves e CPF reais nos exemplos, webhooks e idempotência.",
        ChatCard(
            "${r.name.take(28)} · ${r.sizeKb} kB",
            r.findings.take(14).map { "${icon(it.level)} ${it.text}" to "" } + r.hosts.take(4).map { "• $it" to "servidor" },
            when (r.level) { DocCheck.Level.BAD -> Tone.BAD; DocCheck.Level.WARN -> Tone.NEUTRAL; else -> Tone.GOOD },
            limit = 10,
        ),
        listOf(
            ChatAction("Salvar no Drive", ChatAction.Kind.SAVE_DOC_DRIVE),
            ChatAction("Compartilhar arquivo + relatório", ChatAction.Kind.SHARE_DOC),
            ChatAction("O que eu confiro?", ChatAction.Kind.ASK, query = "validar manual de api"),
        ),
    )
}

/** Links e mensagens que você recebe: "é golpe?" */
object SafeSkill {
    private fun icon(l: DocCheck.Level) = when (l) { DocCheck.Level.BAD -> "🚨"; DocCheck.Level.WARN -> "⚠️"; DocCheck.Level.INFO -> "ℹ️"; DocCheck.Level.GOOD -> "✓" }
    private fun tone(l: DocCheck.Level) = when (l) { DocCheck.Level.BAD -> Tone.BAD; DocCheck.Level.WARN -> Tone.NEUTRAL; else -> Tone.GOOD }

    /** Pedido explícito: "isso é golpe?", "analisa essa mensagem: …". */
    fun asksCheck(q: String) = listOf("e golpe", "eh golpe", "isso e seguro", "esse link e seguro", "esse site e seguro", "analisa essa mensagem", "analise essa mensagem",
        "verifica essa mensagem", "verifique essa mensagem", "recebi essa mensagem", "recebi isso", "recebi esse link", "analisa esse link", "verifica esse link",
        "posso clicar", "posso abrir esse", "e confiavel", "mensagem suspeita", "link suspeito:").any { it in q } &&
        // "esse roteador é confiável?" é a ficha do roteador
        "roteador" !in q

    fun explain() = Reply(
        "Cole aqui o link ou a mensagem que você recebeu (ou, no outro app, toque em Compartilhar → Hélio) e eu digo se tem cara de golpe. Eu não abro o site: só analiso o texto.",
        ChatCard("O que eu confiro", listOf(
            "Link: site que imita banco/loja, letras disfarçadas, encurtador, sem HTTPS, download de programa" to "",
            "Mensagem: pedido de código ou senha, falso parente (\"mudei de número\"), falsa central do banco, pressa e ameaça, prêmio, taxa de encomenda, acesso remoto" to "",
            "Arquivo: HTML (manual) e PDF pelo \"Abrir com → Hélio\"" to "",
        ), Tone.NEUTRAL),
        listOf(ChatAction("Escolher arquivo", ChatAction.Kind.PICK_DOC)),
    )

    fun links(list: List<com.coffeelabs.monitor.data.SafeCheck.LinkReport>): Reply {
        val worst = list.maxOf { it.level.ordinal }.let { DocCheck.Level.values()[it] }
        val head = when (worst) {
            DocCheck.Level.BAD -> "🚨 Não clique: ${if (list.size == 1) "esse link tem" else "tem link com"} cara de golpe."
            DocCheck.Level.WARN -> "⚠️ Cuidado com ${if (list.size == 1) "esse link" else "esses links"}: tem ponto(s) de atenção."
            DocCheck.Level.GOOD -> "✓ O endereço é de site oficial."
            else -> "Não achei sinais de golpe no endereço."
        }
        return Reply(
            "$head Eu analisei só o endereço, sem abrir o site. Na dúvida, entre pelo app oficial ou digite o endereço você mesmo.",
            ChatCard("Link: ${list.first().host.take(30)}", list.flatMap { l -> (if (list.size > 1) listOf("• ${l.host}" to "site") else emptyList()) + l.findings.map { "${icon(it.level)} ${it.text}" to "" } }, tone(worst), limit = 8),
            if (worst == DocCheck.Level.BAD) listOf(ChatAction("Tem algo suspeito?", ChatAction.Kind.ASK, query = "Tem algo suspeito?")) else emptyList(),
        )
    }

    fun message(r: com.coffeelabs.monitor.data.SafeCheck.MsgReport): Reply {
        val head = when (r.level) {
            DocCheck.Level.BAD -> "🚨 Isso tem cara de golpe. Não responda, não clique e não passe código nem dinheiro."
            DocCheck.Level.WARN -> "⚠️ Desconfie dessa mensagem: tem sinal(is) de golpe. Confirme por outro canal antes de fazer qualquer coisa."
            else -> "✓ Não achei os sinais clássicos de golpe nessa mensagem. Ainda assim, confirme pedidos de dinheiro ou dados por ligação."
        }
        return Reply(
            head,
            ChatCard("Análise da mensagem", r.findings.map { "${icon(it.level)} ${it.text}" to "" } +
                r.links.flatMap { l -> listOf("• Link: ${l.host}" to "") + l.findings.take(2).map { "${icon(it.level)} ${it.text}" to "" } }, tone(r.level), limit = 8),
            if (r.level == DocCheck.Level.BAD) listOf(
                ChatAction("Cliquei / passei dados", ChatAction.Kind.ASK, query = "cliquei num link estranho"),
                ChatAction("🔒 Pânico", ChatAction.Kind.PANIC, danger = true),
            ) else emptyList(),
        )
    }

    /** Texto colado na conversa ou compartilhado com o Hélio. */
    fun analyze(raw: String): Reply {
        val urls = com.coffeelabs.monitor.data.SafeCheck.urls(raw)
        val rest = urls.fold(raw) { acc, u -> acc.replace(u, " ") }.trim()
        return if (urls.isNotEmpty() && rest.length < 60) links(urls.map { com.coffeelabs.monitor.data.SafeCheck.link(it) })
        else message(com.coffeelabs.monitor.data.SafeCheck.message(raw))
    }
}

/**
 * Busca direcionada: "pesquisar golpe do pix", "buscar no youtube como trocar senha do roteador",
 * "notícias sobre vazamento de dados", "procurar no maps farmácia". O Hélio só monta o link;
 * nada vai para a internet até você tocar no botão (abre no navegador).
 */
object SearchSkill {
    private val verb = "(?:pesquisar|pesquisa|pesquise|pesquisando|buscar|busca|busque|procurar|procura|procure|googlar|google|jogar no google|joga no google|ver|veja)"
    private val marker = "(?:no google|na internet|no chrome|na web|online|no youtube|no you tube|no maps|no mapa|no google maps|nas noticias|noticias|imagens|fotos|videos|reclamacoes|reclame aqui)"
    private const val lead = "(?:(?:mas|entao|ai|agora|ok|ta|beleza|tudo bem|nao)\\s+)*"
    private val startRx = Regex("^$lead(?:h[eé]lio\\s+)?(?:por favor\\s+)?(?:pode\\s+|quero\\s+|queria\\s+)?(?:me\\s+)?(?:fazer uma\\s+|faz uma\\s+|faca uma\\s+)?$verb\\b")
    /** "busque/procure/pesquise" como ordem, seguido de uma pergunta inteira (4+ palavras): é busca na internet. */
    private val orderRx = Regex("^$lead(?:h[eé]lio\\s+)?(?:busque|procure|pesquise|busca ai|procura ai)\\s+(?:\\S+\\s+){3,}\\S+")

    private fun n(s: String) = com.coffeelabs.monitor.util.HelioText.plain(s)

    fun matches(q: String): Boolean {
        // "procure a fire tv na rede", "busque os aparelhos no wi-fi": é a rede de casa, não a internet (1.57.0)
        if (LanSkill.isSearch(q) || LanSkill.isList(q)) return false
        val starts = startRx.containsMatchIn(q)
        if (Regex("^(?:h[eé]lio\\s+)?(?:noticias|videos|imagens|fotos) (?:sobre|de|do|da) .{2,}").containsMatchIn(q)) return true
        if (orderRx.containsMatchIn(q)) return true
        if (!starts) return false
        // "pesquisar …" sempre; "buscar/procurar/ver …" só com destino claro (para não roubar "procurar atualização", "ver câmera")
        return Regex("^$lead(?:h[eé]lio\\s+)?(?:por favor\\s+)?(?:pode\\s+|quero\\s+|queria\\s+)?(?:me\\s+)?(?:fazer uma\\s+|faz uma\\s+|faca uma\\s+)?(?:pesquis|googl|jog)").containsMatchIn(q) ||
            Regex("\\b$marker\\b").containsMatchIn(q) || Regex("\\b(?:buscar?|busque|procurar?|procure) (?:sobre|por) ").containsMatchIn(q)
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** O tema, com as suas palavras (acentos mantidos), sem "pesquisar … no google". */
    fun term(raw: String): String {
        val words = raw.trim().trimEnd('?', '.', '!').split(Regex("\\s+"))
        val norm = words.map { n(it).trim(',', ':', ';', '.', '!') }
        val drop = setOf("mas", "entao", "então", "ai", "aí", "agora", "ok", "ta", "tá", "beleza", "nao", "não", "helio", "por", "favor", "pode", "quero", "queria", "me", "fazer", "faz", "faca", "uma", "pesquisar", "pesquisa", "pesquise", "buscar", "busca", "busque",
            "procurar", "procura", "procure", "googlar", "google", "jogar", "joga", "ver", "veja", "sobre", "pesquisando")
        var i = 0
        while (i < words.size && norm[i] in drop) i++
        var rest = words.drop(i).joinToString(" ")
        listOf("no google maps", "no google", "na internet", "no chrome", "na web", "online", "no youtube", "no you tube", "no maps", "no mapa", "nas notícias", "nas noticias", "reclame aqui").forEach {
            rest = rest.replace(Regex("(?i)\\b${Regex.escape(it)}\\b"), " ")
        }
        rest = rest.replace(Regex("(?i)^\\s*(notícias|noticias|vídeos|videos|imagens|fotos|reclamações|reclamacoes)\\s+(sobre|de|do|da)\\s+"), "")
        return rest.replace(Regex("(?i)^\\s*(sobre|por)\\s+"), "").replace(Regex("\\s+"), " ").trim().take(120)
    }

    fun answer(q: String, raw: String): Reply {
        val t = term(raw)
        if (t.length < 2) return Reply("O que você quer pesquisar? Diga, por exemplo: \"pesquisar golpe do falso boleto\" ou \"buscar no YouTube como trocar a senha do roteador\".")
        fun has(vararg w: String) = w.any { it in q }
        val google = ChatAction("🔎 Google", ChatAction.Kind.LINK, url = "https://www.google.com/search?q=${enc(t)}")
        val news = ChatAction("📰 Notícias", ChatAction.Kind.LINK, url = "https://www.google.com/search?tbm=nws&q=${enc(t)}")
        val yt = ChatAction("▶️ YouTube", ChatAction.Kind.LINK, url = "https://www.youtube.com/results?search_query=${enc(t)}")
        val maps = ChatAction("📍 Maps", ChatAction.Kind.LINK, url = "https://www.google.com/maps/search/${enc(t)}")
        val img = ChatAction("🖼️ Imagens", ChatAction.Kind.LINK, url = "https://www.google.com/search?tbm=isch&q=${enc(t)}")
        val scam = ChatAction("🛡️ É golpe?", ChatAction.Kind.LINK, url = "https://www.google.com/search?q=${enc("$t é golpe reclame aqui")}")
        val first = when {
            has("youtube", "you tube", "videos") -> yt
            has("maps", "mapa") -> maps
            has("noticias") -> news
            has("imagens", "fotos") -> img
            has("reclamacoes", "reclame aqui", "e golpe", "confiavel") -> scam
            else -> google
        }
        return Reply(
            "Busca por \"$t\":",
            null,
            subject = t.take(60),
            actions =
            (listOf(first) + listOf(google, news, yt, scam, maps, img)).distinctBy { it.label }.take(3),
        )
    }
}

/** Internet da busca do Hélio (o teste usa uma falsa). */
class WebAccess(
    val prices: (List<String>) -> Map<String, Map<String, Double>>?,
    val wiki: (String) -> Triple<String, String, String>?,
)

/** "Qual o preço do BTC?", "cotação do dólar", "quanto está o euro?". */
object QuoteSkill {
    private val coins = linkedMapOf(
        "bitcoin" to "bitcoin", "btc" to "bitcoin", "ethereum" to "ethereum", "eth" to "ethereum", "solana" to "solana", "sol" to "solana",
        "tether" to "tether", "usdt" to "tether", "usdc" to "usd-coin", "xrp" to "ripple", "ripple" to "ripple", "bnb" to "binancecoin",
        "dogecoin" to "dogecoin", "doge" to "dogecoin", "cardano" to "cardano", "ada" to "cardano", "litecoin" to "litecoin", "ltc" to "litecoin",
    )
    private val names = mapOf("bitcoin" to "Bitcoin (BTC)", "ethereum" to "Ethereum (ETH)", "solana" to "Solana (SOL)", "tether" to "Tether (USDT)", "usd-coin" to "USD Coin (USDC)",
        "ripple" to "XRP", "binancecoin" to "BNB", "dogecoin" to "Dogecoin (DOGE)", "cardano" to "Cardano (ADA)", "litecoin" to "Litecoin (LTC)")

    private fun words(q: String) = q.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
    private fun wantsFiat(q: String) = words(q).let { w -> buildList { if ("dolar" in w || "usd" in w) add("usd"); if ("euro" in w || "eur" in w) add("eur") } }
    private fun wantsCoins(q: String) = words(q).mapNotNull { coins[it] }.distinct()

    const val TOPIC = "Cotação do dólar e do Bitcoin"

    /** [after] = a conversa já é sobre cotação: "e o eth?", "e o euro?" bastam. */
    fun matches(q: String, after: Boolean = false): Boolean {
        val asked = wantsCoins(q).isNotEmpty() || wantsFiat(q).isNotEmpty() || "cripto" in q
        if (!asked) return false
        val w = words(q)
        return (after && w.size <= 5) || w.size <= 2 || listOf("preco", "cotacao", "quanto", "valor", "vale", "qual", "como esta", "como ta", "hoje", "agora", "subiu", "caiu", "cripto").any { it in q }
    }

    private fun money(v: Double, symbol: String): String {
        val f = java.text.NumberFormat.getNumberInstance(java.util.Locale("pt", "BR")).apply { minimumFractionDigits = 2; maximumFractionDigits = if (v < 10) 3 else 2 }
        return "$symbol ${f.format(v)}"
    }

    fun answer(q: String, web: WebAccess): Reply {
        val ids = (wantsCoins(q).ifEmpty { if ("cripto" in q) listOf("bitcoin", "ethereum", "solana") else emptyList() })
        val fiat = wantsFiat(q)
        // dólar e euro saem do mesmo lugar (preço do Bitcoin em cada moeda): é uma boa aproximação do câmbio comercial
        val data = web.prices((ids + "bitcoin").distinct()) ?: return SearchSkill.answer(q, "pesquisar cotação " + (ids.map { names[it] ?: it } + fiat.map { if (it == "usd") "dólar" else "euro" }).joinToString(" "))
            .let { Reply("Não consegui a cotação agora. Quer que eu abra a busca?", offer = it.actions.take(2)) }
        val btc = data["bitcoin"].orEmpty()
        val parts = mutableListOf<String>()
        fiat.forEach { cur ->
            val brl = btc["brl"]; val x = btc[cur]
            if (brl != null && x != null && x > 0) parts += "${if (cur == "usd") "O dólar" else "O euro"} está em aproximadamente ${money(brl / x, "R$")}"
        }
        ids.forEach { id ->
            val c = data[id] ?: return@forEach
            val brl = c["brl"] ?: return@forEach
            val ch = c["brl_24h_change"]
            parts += "${names[id]?.substringBefore(" (") ?: id} está em ${money(brl, "R$")}" +
                (ch?.let { ", ${if (it >= 0) "subindo" else "caindo"} ${"%.1f".format(java.util.Locale("pt", "BR"), kotlin.math.abs(it))}% em 24 h" } ?: "")
        }
        if (parts.isEmpty()) return Reply("Não achei essa cotação. Tente \"preço do bitcoin\" ou \"cotação do dólar\".")
        val what = (ids.map { names[it] ?: it } + fiat.map { if (it == "usd") "dólar" else "euro" }).joinToString(" ")
        // resposta curta, em fala; os botões só aparecem se você disser "sim"
        return Reply(
            parts.joinToString(". ") + ".",
            subject = (ids.map { names[it]?.substringBefore(" (") ?: it } + fiat.map { if (it == "usd") "dólar" else "euro" }).joinToString(" e "),
            more = listOf(
                ChatAction("🔎 Ver no Google", ChatAction.Kind.LINK, url = "https://www.google.com/search?q=" + java.net.URLEncoder.encode("cotação $what hoje", "UTF-8")),
                ChatAction("📰 Notícias", ChatAction.Kind.LINK, url = "https://www.google.com/search?tbm=nws&q=" + java.net.URLEncoder.encode(what, "UTF-8")),
            ),
        )
    }
}

/** Quando o Hélio não sabe: "quem é / o que é" → Wikipédia; o resto → botões de busca. */
object WebFallback {
    private val local = listOf("celular", "aparelho", "app ", "apps", "aplicativo", "wi-fi", "wifi", "rede", "bateria", "helio", "camera", "bluetooth", "roteador", "seguranca",
        "arquivo", "notifica", "tela", "memoria", "armazenamento", "github", "download", "instal", "permiss", "bloque", "senha do", "chamada", "trava", "panico",
        "vpn", "estou seguro", "to seguro", "protegid")
    private val wikiRx = Regex("^(?:quem (?:e|foi|era|eram|sao)|o que (?:e|sao|foi|significa)|que (?:e|significa)|qual (?:e|a) (?:o significado|a definicao) d[eo]) (?:o |a |os |as |um |uma )?(.{2,80})$")

    /** Pergunta geral (não é sobre o celular/casa)? */
    fun general(q: String): Boolean = q.split(' ').size >= 2 && local.none { it in q }

    private val pronouns = Regex("\\b(ele|ela|eles|elas|dele|dela|disso|isso|nele|nela|esse|essa|la)\\b")

    private val followWords = listOf("projec", "previs", "tendenc", "vai subir", "vai cair", "subiu", "caiu", "por que", "motivo", "noticia", "grafico", "historico",
        "ontem", "amanha", "semana", "mes passado", "ano passado", "maxima", "minima", "recorde", "vale a pena", "compensa", "quanto era", "quanto foi")

    /** Pergunta curta que continua o assunto anterior? ("qual a projeção?", "quando ele nasceu?", "e amanhã?") */
    fun followsUp(q: String, subject: String?): Boolean {
        if (subject == null) return false
        val subj = com.coffeelabs.monitor.util.HelioText.plain(subject)
        if (subj.split(' ').filter { it.length > 2 }.any { it in q }) return false // já fala do assunto
        val n = q.split(' ').size
        // "qual a capital da Mongólia?" tem assunto próprio: não é continuação
        return pronouns.containsMatchIn(q) || q.startsWith("e ") || n <= 3 || (n <= 5 && followWords.any { it in q })
    }

    fun answer(q: String, raw: String, web: WebAccess?, subject: String? = null): Reply? {
        // continua o assunto: "qual a projeção?" depois do Bitcoin → busca "projeção Bitcoin"
        if (followsUp(q, subject) && local.none { it in q }) {
            val ask = raw.trim().trimEnd('?', '.', '!')
            val query = "$ask $subject"
            return Reply(
                "Sobre $subject, essa eu não sei de cabeça. Quer que eu pesquise \"${SearchSkill.term(ask).ifBlank { ask }} $subject\"?",
                subject = subject,
                offer = SearchSkill.answer(q, "pesquisar $query").actions.take(3),
            )
        }
        if (!general(q)) return null
        val m = wikiRx.find(q.trim().trimEnd('?'))
        if (m != null && web != null) {
            // termo com as palavras originais (acentos): as últimas N palavras da frase
            val n = m.groupValues[1].split(' ').size
            val term = raw.trim().trimEnd('?', '.', '!').split(Regex("\\s+")).takeLast(n).joinToString(" ")
            web.wiki(term)?.let { (title, text, link) ->
                // duas frases no máximo; o link só vem se você quiser ler mais
                val short = text.split(Regex("(?<=[.!?])\\s+")).take(2).joinToString(" ").take(360)
                return Reply(
                    short,
                    subject = title,
                    more = listOf(ChatAction("Ler na Wikipédia", ChatAction.Kind.LINK, url = link),
                        ChatAction("🔎 Google", ChatAction.Kind.LINK, url = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(term, "UTF-8"))),
                )
            }
        }
        return Reply("Essa eu não sei de cabeça. Quer que eu pesquise na internet?", subject = SearchSkill.term(raw).take(60).ifBlank { null },
            offer = SearchSkill.answer(q, "pesquisar " + raw.trim()).actions.take(3))
    }
}


/** Linha de raciocínio: perguntas curtas que continuam o assunto do celular ("como resolvo?", "é normal?", "tudo certo?"). */
object FollowSkill {
    private fun has(q: String, vararg w: String) = w.any { it in q }
    private fun short(q: String) = q.split(' ').size <= 6

    /** "Como resolvo?", "o que eu faço?", "dá pra melhorar?" */
    fun wantsFix(q: String) = short(q) && has(q, "como resolv", "como arrum", "como melhor", "como corrij", "como conserto", "o que eu faco", "o que faco", "o que fazer", "e agora",
        "resolve isso", "arruma isso", "melhora isso", "corrige isso", "da pra melhorar", "da para melhorar", "tem como melhorar", "tem solucao", "tem jeito", "como diminu", "como evit")

    /** Próximo passo para cada assunto (uma pergunta que o Hélio já sabe responder). */
    fun fix(topic: String): String? = when (topic) {
        "Como está a bateria?", "Velocidade de descarga" -> "por que a bateria está acabando rápido?"
        "Abra RAM", "Otimizar o celular" -> "Otimizar o celular"
        "Abra memória" -> "Liberar espaço"
        "Temperatura de hoje" -> "Otimizar o celular"
        "Tem algo suspeito?" -> "Minhas proteções estão ok?"
        "Esse Wi-Fi é seguro?" -> "checar roteador"
        "Quem está no meu Wi-Fi?" -> "checar roteador"
        "Abra internet" -> "Esse Wi-Fi é seguro?"
        "Minhas câmeras" -> "adicionar câmera"
        else -> null
    }

    /** "Mais detalhes", "explica melhor", "me conta mais" */
    fun wantsMore(q: String) = short(q) && (has(q, "mais detalhe", "detalha", "explica melhor", "me explica", "conta mais", "fala mais", "saber mais", "como assim", "nao entendi") ||
        com.coffeelabs.monitor.brain.TopicFollow.asksMore(q))

    /** "Tudo certo?", "alguma novidade?", "como estão as coisas?" */
    fun wantsStatus(q: String) = short(q) && has(q, "tudo certo", "tudo ok", "tudo em ordem", "tudo tranquilo", "tudo seguro", "alguma novidade", "novidades", "como estao as coisas",
        "como ta tudo", "como esta tudo", "ta tudo bem por ai", "algum problema", "algum alerta", "alguma coisa errada",
        "estou seguro", "to seguro", "estou protegido", "to protegido", "corro risco", "estou em risco", "to em risco", "tem risco")

    /** "Outra fonte", "manda o link", "pesquisa isso" (só vale quando a última resposta tem mais para mostrar). */
    fun wantsSource(q: String) = short(q) && has(q, "outra fonte", "outras fontes", "fonte", "ver mais", "ler mais", "saber mais", "mais detalhe", "pesquisa isso", "pesquise isso", "pesquisar isso",
        "procura isso", "busca isso", "busque isso", "link", "no google", "na internet", "de onde", "confirma isso", "tem certeza")
}
