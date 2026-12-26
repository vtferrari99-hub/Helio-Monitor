package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.ApiMap
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.DexReport
import com.coffeelabs.monitor.data.DexXray
import com.coffeelabs.monitor.data.GhRefs

/**
 * Raio-X por dentro de um app INSTALADO (1.28.1): "por dentro" logo depois do raio-X de um app,
 * "por dentro do Instagram", "olha o código do Nubank", "engenharia reversa do TikTok".
 * O Hélio lê o APK que o Android guarda do app (o mesmo arquivo que qualquer app pode ler) com o [DexXray]:
 * só lê, nada roda e nada sai do celular.
 */
object InsideSkill {
    private const val ART = "(?:o |a |os |as |esse |essa |este |esta |meu |minha |do |da |no |na |de |app |aplicativo )*"
    private val withName = Regex(
        "^(?:h[eé]lio )?(?:me )?(?:mostra |mostre |ver |veja |olha |olhe |abre |abra |faz |faca |analisa |analise )?(?:o |a |um |uma )?" +
            "(?:raio-x |raio x )?(?:por dentro|codigo por dentro|o codigo|codigo|engenharia reversa|o que (?:tem|roda) dentro) (?:de |do |da |no |na )$ART(.+?)\\??$",
    )
    private val whatInside = Regex("^(?:h[eé]lio )?o que $ART(.+?) faz por dentro\\??$")
    private val bare = Regex("^(?:h[eé]lio )?(?:e )?(?:ver |mostra |mostre |olha |olhe |e )?(?:o )?(?:raio-x |raio x )?(?:por dentro|o codigo dele|codigo dele|olha por dentro|ver por dentro|e por dentro)\\??$")

    /** O app pedido: pelo nome, ou o do raio-X anterior ([subject]). null = a frase não é com ele. */
    fun target(q: String, subject: String?): String? {
        val t = q.trim()
        withName.find(t)?.let { return it.groupValues[1].trim() }
        whatInside.find(t)?.let { return it.groupValues[1].trim() }
        if (bare.matches(t)) return subject ?: ""
        return null
    }

    fun answer(q: String, apps: () -> List<AppEntry>, subject: String?, inside: ((String) -> DexXray.Result?)?): Reply? {
        val name = target(q, subject) ?: return null
        if (name.isBlank()) return Reply("De qual app? Diga \"por dentro do\" e o nome (por exemplo, \"por dentro do Instagram\"), ou mande o APK.", null, listOf(ChatAction("Escolher APK", ChatAction.Kind.PICK_APK)))
        val list = apps()
        val app = list.firstOrNull { it.label.equals(name, ignoreCase = true) }
            ?: AppCheckSkill.resolve(AppCheckSkill.Ask(name, strict = false, saysApp = true), list)
            ?: return Reply("Não achei \"$name\" instalado aqui. Se você tiver o APK, me mande que eu olho por dentro.", null, listOf(ChatAction("Escolher APK", ChatAction.Kind.PICK_APK)))
        val x = inside?.invoke(app.packageName)
            ?: return Reply("Não consegui ler o código do ${app.label} (o Android não deixou abrir o arquivo dele).", subject = app.label)
        return report(app.label, x).copy(subject = app.label)
    }

    // ---------- APIs do app (1.31.0) ----------

    private val apisRx = listOf(
        Regex("^(?:h[eé]lio )?(?:me )?(?:ver |veja |mostra |mostre |mostrar |lista |liste |quais (?:sao )?)?(?:as )?apis (?:de |do |da |no |na |dos |das )$ART(.+?)\\??$"),
        Regex("^(?:h[eé]lio )?quais (?:as )?apis (?:o |a )?(.+?) usa\\??$"),
        Regex("^(?:h[eé]lio )?com (?:quem|quais servidores|que servidores) (?:o |a )?(.+?) (?:fala|conversa|se conecta)\\??$"),
    )

    /** "ver as apis" sem nome: vale para o app do último por dentro; "apis dele" sempre fala de um app. */
    private val bareApisRx = Regex("^(?:h[eé]lio )?(?:e )?(?:me )?(?:ver |veja |mostra |mostre |mostrar |abre |abra |abrir |lista |liste |quais (?:sao )?)?(?:as )?apis( dele| dela| desse app| deste app| desse| deste)?\\??$")

    /**
     * O app de "ver as apis" sem nome (1.31.1): o do botão "Ver as APIs" da última resposta, ou o do último por dentro
     * quando ele é o assunto. null = não há app no assunto (aí "ver as apis" abre a aba APIs do Hélio).
     */
    fun bareTarget(q: String, subject: String?, lastActions: List<ChatAction>, last: DexReport.Doc?): String? {
        val m = bareApisRx.find(q.trim()) ?: return null
        lastActions.firstNotNullOfOrNull { a -> a.query?.takeIf { it.startsWith("apis do ") }?.removePrefix("apis do ") }?.let { return it }
        if (subject != null && last != null && last.label.equals(subject, ignoreCase = true)) return last.label
        return if (m.groupValues[1].isNotBlank()) (subject ?: "") else null
    }

    /** O app de "apis do X". null = a frase não é com ele. "apis do hélio" é a aba APIs do próprio Hélio. */
    fun apisTarget(q: String): Pair<String, Boolean>? {
        val t = q.trim()
        apisRx.forEachIndexed { i, rx -> rx.find(t)?.let { m -> val n = m.groupValues[1].trim(); return if (n == "helio" || n.isBlank()) null else n to (i == 2) } }
        return null
    }

    /**
     * "apis do AcmePay": os servidores, caminhos e chamadas escritos no app e, se o firewall barrou o app, com quem ele
     * tentou falar de verdade. [last] = o último Raio-X por dentro (serve para o APK mandado em arquivo).
     */
    fun apis(
        q: String, apps: () -> List<AppEntry>, last: DexReport.Doc?, inside: ((String) -> DexXray.Result?)?, tried: ((String) -> List<String>)?,
        subject: String? = null, lastActions: List<ChatAction> = emptyList(),
        ghLook: ((String, List<GhRefs.Ref>) -> List<GhRefs.Visto>)? = null,
    ): Reply? {
        ghTarget(q, subject, lastActions, last)?.let { name ->
            if (name.isBlank()) return Reply("De qual app? Diga \"validar github do\" e o nome (por exemplo, \"validar github do AcmePay\").")
            // "validar github do fulano" pode ser o GitHub de uma pessoa: sem app com esse nome, segue para o GitHub
            val (label, pkg, x) = find(name, true, apps, last, inside).let { it.second ?: return it.first }
            return githubReply(label, pkg, x, ghLook).copy(subject = label)
        }
        val (name, loose) = apisTarget(q) ?: bareTarget(q, subject, lastActions, last)?.let { it to false } ?: return null
        if (name.isBlank()) return Reply("De qual app? Diga \"apis do\" e o nome (por exemplo, \"apis do AcmePay\"). \"Apis do Hélio\" abre a aba Conectores do próprio Hélio.")
        val (label, pkg, x) = find(name, loose, apps, last, inside).let { it.second ?: return it.first }
        return apisReply(label, x, tried?.invoke(pkg)).copy(subject = label)
    }

    /** O app pedido: o último Raio-X (APK mandado) ou o app instalado. (resposta de erro ou null, (nome, pacote, resultado)). */
    private fun find(
        name: String, loose: Boolean, apps: () -> List<AppEntry>, last: DexReport.Doc?, inside: ((String) -> DexXray.Result?)?,
    ): Pair<Reply?, Triple<String, String, DexXray.Result>?> {
        last?.takeIf { it.label.equals(name, ignoreCase = true) || it.pkg.equals(name, ignoreCase = true) }?.let { d ->
            return null to Triple(d.label, d.pkg, d.result)
        }
        val list = apps()
        val app = list.firstOrNull { it.label.equals(name, ignoreCase = true) }
            ?: AppCheckSkill.resolve(AppCheckSkill.Ask(name, strict = loose, saysApp = !loose), list)
            ?: return (if (loose) null else Reply("Não achei \"$name\" instalado aqui. Se você tiver o APK, me mande que eu olho as APIs dele.", null, listOf(ChatAction("Escolher APK", ChatAction.Kind.PICK_APK)))) to null
        val x = inside?.invoke(app.packageName)
            ?: return Reply("Não consegui ler o código do ${app.label} (o Android não deixou abrir o arquivo dele).", subject = app.label) to null
        return null to Triple(app.label, app.packageName, x)
    }

    // ---------- repositórios do GitHub que o app usa (1.32.0) ----------

    private const val VERBO = "(?:validar|valide|valida|validacao|conferir|confere|confira|checar|cheque|checa|verificar|verifique|verifica)"
    private val ghNamedRx = Regex("^(?:h[eé]lio )?$VERBO (?:o |os |do |no )?(?:github|repositorios? do github) (?:do |da |de |dos |das )(?:app |aplicativo )?(.+?)\\??$")
    private val ghBareRx = Regex("^(?:h[eé]lio )?$VERBO (?:o |no |do )?github(?: dele| dela| desse app)?\\??$")

    /** O app de "validar github do X" (ou "validar no github" logo depois do botão). null = a frase não é com ele. */
    fun ghTarget(q: String, subject: String?, lastActions: List<ChatAction>, last: DexReport.Doc?): String? {
        val t = q.trim()
        ghNamedRx.find(t)?.let { m -> return m.groupValues[1].trim().takeIf { it != "helio" } }
        if (!ghBareRx.matches(t)) return null
        lastActions.firstNotNullOfOrNull { a -> a.query?.takeIf { it.startsWith("validar github do ") }?.removePrefix("validar github do ") }?.let { return it }
        if (subject != null && last != null && last.label.equals(subject, ignoreCase = true)) return last.label
        return null
    }

    /**
     * Confere os repositórios do GitHub que o app usa: público (com o link para você ver), privado, dono que não existe
     * mais (sequestro de repositório) ou nome trocado. Até [GhRefs.MAX_POR_TOQUE] por vez; só lê.
     */
    fun githubReply(label: String, pkg: String, x: DexXray.Result, ghLook: ((String, List<GhRefs.Ref>) -> List<GhRefs.Visto>)?): Reply {
        val refs = GhRefs.refs(x.apis)
        if (refs.isEmpty()) return Reply("Não achei repositório do GitHub nas APIs do $label.")
        if (ghLook == null) return Reply("Não consigo consultar o GitHub agora.")
        val vistos = ghLook(pkg, refs.take(GhRefs.MAX_POR_TOQUE))
        val graves = vistos.count { it.grave }
        val baixa = vistos.filter { it.ref.baixa }
        val referencia = vistos.filter { !it.ref.baixa && it.estado == GhRefs.Estado.PUBLICO }
        val transferidos = vistos.count { it.estado == GhRefs.Estado.TRANSFERIDO }
        val text = buildString {
            append("Conferi ${vistos.size} repositório${if (vistos.size == 1) "" else "s"} do GitHub que aparece${if (vistos.size == 1) "" else "m"} no $label")
            if (refs.size > vistos.size) append(" (de ${refs.size}; primeiro os que o app tende a baixar)")
            append(": ")
            append(listOfNotNull(
                baixa.count { it.estado == GhRefs.Estado.PUBLICO }.takeIf { it > 0 }?.let { "$it de onde o app baixa algo e é público" },
                baixa.count { it.estado == GhRefs.Estado.PRIVADO || it.estado == GhRefs.Estado.PRIVADO_OU_APAGADO }.takeIf { it > 0 }?.let { "$it de onde o app baixa algo e é privado ou apagado" },
                referencia.size.takeIf { it > 0 }?.let { "$it de código aberto, só link de referência (normal ser público)" },
                transferidos.takeIf { it > 0 }?.let { "$it transferido${if (it > 1) "s" else ""} (só informação)" },
                vistos.count { !it.ref.baixa && (it.estado == GhRefs.Estado.PRIVADO || it.estado == GhRefs.Estado.PRIVADO_OU_APAGADO) }.takeIf { it > 0 }?.let { "$it link de referência privado ou apagado" },
                vistos.count { it.estado == GhRefs.Estado.CONTA_EXISTE }.takeIf { it > 0 }?.let { "$it conta${if (it > 1) "s" else ""}" },
                graves.takeIf { it > 0 }?.let { "🚨 $it com nome que qualquer pessoa pode pegar" },
                vistos.count { it.estado == GhRefs.Estado.NAO_DEU }.takeIf { it > 0 }?.let { "$it sem resposta" },
            ).joinToString(", "))
            append(".")
            if (graves > 0) append(" O 🚨 é grave: qualquer pessoa pode criar a conta com aquele nome e entregar o que quiser ao app (sequestro de repositório). Vale avisar a empresa.")
            else if (baixa.isEmpty()) append(" Nada de risco: são links de bibliotecas que o app usa.")
            append(" O Hélio só olhou os dados do repositório: não baixou nada e não usou o seu token.")
        }
        val tone = if (graves > 0) Tone.BAD else Tone.GOOD
        // o grave primeiro; depois de onde o app baixa; transferidos; e os links de referência por último
        val peso = { v: GhRefs.Visto -> when { v.grave -> 0; v.ref.baixa -> 1; v.estado == GhRefs.Estado.TRANSFERIDO -> 2; v.estado == GhRefs.Estado.NAO_DEU -> 4; else -> 3 } }
        val sorted = vistos.sortedBy(peso)
        val links = sorted.filter { it.estado == GhRefs.Estado.PUBLICO || it.estado == GhRefs.Estado.TRANSFERIDO }
            .mapNotNull { v -> v.link?.let { ChatAction("Abrir ${(v.detalhe ?: v.ref.nome).take(28)}", ChatAction.Kind.LINK, url = it) } }.take(4)
        return Reply(
            text, ChatCard("GitHub: ${label.take(24)}", sorted.map(GhRefs::linha), tone, limit = 8, stacked = true),
            links + ChatAction("Gerar relatório PDF", ChatAction.Kind.XRAY_PDF),
        )
    }

    fun apisReply(label: String, x: DexXray.Result, tried: List<String>?): Reply {
        val m = x.apis
        if (x.dexFiles == 0) return Reply("Não consegui ler o código do $label por dentro${x.skipped.firstOrNull()?.let { ": $it" } ?: ""}.")
        val gh = GhRefs.refs(m)
        val por = m.servidores.groupingBy { it.servico }.eachCount()
        val vistos = tried?.let { ApiMap.cruzar(m, it) }
        val avisos = buildList {
            m.servidores.filter { it.servico == ApiMap.Servico.MENSAGEM }.takeIf { it.isNotEmpty() }?.let { add("🚨 fala com Telegram/Discord (${it.joinToString { s -> s.host }})") }
            m.servidores.filter { it.segredos.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { add("⚠️ ${it.size} link${if (it.size > 1) "s" else ""} com chave ou senha escrita no app") }
            m.servidores.filter { it.semCadeado }.takeIf { it.isNotEmpty() }?.let { add("⚠️ ${it.size} sem cadeado (http)") }
            vistos?.count { !it.second }?.takeIf { it > 0 }?.let { add("o firewall viu $it endereço${if (it > 1) "s" else ""} que não está escrito no app") }
        }
        val text = if (m.vazio) "Não achei endereço de API escrito no código do $label. Ele pode montar os endereços na hora ou recebê-los do servidor; aí só o firewall vê." else
            "O $label tem ${m.servidores.size} servidor${if (m.servidores.size == 1) "" else "es"} escrito${if (m.servidores.size == 1) "" else "s"} no app" +
                (por[ApiMap.Servico.PROPRIO]?.let { ": $it dele mesmo" } ?: "") +
                (por[ApiMap.Servico.RASTREIO]?.let { ", $it de anúncio ou rastreamento" } ?: "") +
                (por[ApiMap.Servico.PAGAMENTO]?.let { ", $it de pagamento" } ?: "") +
                (if (m.chamadas.isNotEmpty()) ", e ${m.chamadas.size} chamada${if (m.chamadas.size > 1) "s" else ""} declarada${if (m.chamadas.size > 1) "s" else ""} no código" else "") + "." +
                (if (avisos.isNotEmpty()) " " + avisos.joinToString("; ").replaceFirstChar { it.uppercase() } + "." else "") +
                " É o que está escrito no app: o Hélio só lista, não chama nenhuma delas."
        val rows = buildList {
            m.servidores.forEach { s -> add(s.host to ApiMap.resumo(s)) }
            m.chamadas.take(40).forEach { c -> add(ApiMap.linha(c) to (c.classe.substringAfterLast('.').ifBlank { "Retrofit" })) }
            gh.takeIf { it.isNotEmpty() }?.let { r -> add("GitHub (${r.size} repositório${if (r.size > 1) "s" else ""})" to r.take(6).joinToString { it.nome } + " · toque em \"Validar no GitHub\" para ver se é público") }
            when {
                vistos == null -> Unit
                vistos.isEmpty() -> add("Firewall" to "nenhuma tentativa barrada deste app (ele só anota app bloqueado)")
                else -> vistos.take(20).forEach { (h, noApp) -> add("🔥 $h" to if (noApp) "tentou acessar · está escrito no app" else "tentou acessar · NÃO está escrito no app (montado na hora ou veio do servidor)") }
            }
        }
        val bad = m.servidores.any { it.servico == ApiMap.Servico.MENSAGEM }
        val tone = when { bad -> Tone.BAD; avisos.isNotEmpty() -> Tone.NEUTRAL; else -> Tone.GOOD }
        return Reply(
            text, if (rows.isEmpty()) null else ChatCard("APIs: ${label.take(24)}", rows, tone, limit = 10, stacked = true),
            listOfNotNull(
                if (gh.isNotEmpty()) ChatAction("Validar no GitHub", ChatAction.Kind.ASK, query = "validar github do $label") else null,
                ChatAction("Gerar relatório PDF", ChatAction.Kind.XRAY_PDF),
            ),
        )
    }

    fun report(label: String, x: DexXray.Result): Reply {
        val highs = x.findings.filter { it.level == DexXray.Level.HIGH }
        val text = when {
            x.dexFiles == 0 -> "Não consegui ler o código do $label por dentro${x.skipped.firstOrNull()?.let { ": $it" } ?: ""}."
            x.alarm -> "🚨 Por dentro, o código do $label junta o que golpe bancário faz: " + highs.take(2).joinToString(" e ") { it.title.replaceFirstChar { c -> c.lowercase() } } + "."
            highs.isNotEmpty() -> "⚠️ O $label tem acessos fortes no código: " + highs.take(3).joinToString(", ") { it.title.replaceFirstChar { c -> c.lowercase() } } + ". Faz sentido se for o trabalho dele; se não, desconfie."
            else -> "✓ Nada de golpe no código do $label." + if (x.trackers.isNotEmpty()) " Traz ${x.trackers.size} rastreador${if (x.trackers.size > 1) "es" else ""}." else ""
        }
        val tone = when { x.alarm -> Tone.BAD; highs.isNotEmpty() -> Tone.NEUTRAL; else -> Tone.GOOD }
        return Reply(
            text, ChatCard("Por dentro: ${label.take(24)}", DexXray.rows(x), tone, limit = 8),
            buildList {
                if (x.dexFiles > 0 && !x.apis.vazio) add(ChatAction("Ver as APIs", ChatAction.Kind.ASK, query = "apis do $label"))
                if (x.dexFiles > 0) add(ChatAction("Gerar relatório PDF", ChatAction.Kind.XRAY_PDF))
            },
        )
    }
}
