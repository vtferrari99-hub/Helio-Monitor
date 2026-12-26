package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.github.GhActivity
import com.coffeelabs.monitor.github.GhKind
import com.coffeelabs.monitor.github.GhRepo
import com.coffeelabs.monitor.github.GhRepoDetail
import com.coffeelabs.monitor.github.GhSecret
import com.coffeelabs.monitor.github.GhTraffic
import com.coffeelabs.monitor.github.GhRun
import com.coffeelabs.monitor.util.Fmt

/** O que o Hélio pode ver e mudar no monitor do GitHub. Chamadas de rede: rodam fora da tela. */
class GitHubAccess(
    val user: String?,
    val hasToken: Boolean,
    val lastCheck: Long,
    val lastError: String?,
    /** Conecta um usuário; devolve erro em texto ou null se deu certo. */
    val connect: (String) -> String?,
    val disconnect: () -> Unit,
    val recent: () -> List<GhActivity>,
    val repos: () -> List<GhRepo>,
    val builds: () -> List<GhRun>,
    val isOn: (GhKind) -> Boolean,
    val setOn: (GhKind, Boolean) -> Unit,
    /** Nomes guardados dos seus repositórios (sem internet). */
    val repoNames: Set<String> = emptySet(),
    val detail: (String) -> GhRepoDetail? = { null },
    val search: (String) -> List<Pair<GhRepo, String>> = { emptyList() },
    val traffic: () -> List<GhTraffic> = { emptyList() },
    /** true = existe a aba GitHub na tela: visitas, downloads, commits e cópias abrem a view em vez de um cartão. */
    val panel: Boolean = false,
    /** Downloads do código por dia, com os seus builds do mesmo dia: repositório → dias. */
    val cloneDays: () -> List<Pair<String, List<com.coffeelabs.monitor.github.CloneDay>>> = { emptyList() },
    val secrets: () -> List<Pair<String, GhSecret>> = { emptyList() },
    val stargazers: (String) -> List<String> = { emptyList() },
    /** Guarda de visitas: avisar cada visita nova. */
    val visitsOn: Boolean = true,
    val setVisits: (Boolean) -> Unit = {},
    val muteVisits: (Long) -> Unit = {},
    val visitHistory: () -> List<com.coffeelabs.monitor.github.VisitEvent> = { emptyList() },
    /** Alertas abertos: repositório → (tipo → lista; null = desligado/sem permissão). Vazio = sem token. */
    val securityAlerts: (String?) -> List<Pair<String, Map<String, List<com.coffeelabs.monitor.github.GhAlert>?>>> = { emptyList() },
)

/**
 * Skill do Hélio: monitorar o seu GitHub.
 * "monitorar meu github", "meu github é fulano", "o que aconteceu no github?",
 * "status dos builds", "meus repositórios", "pare de avisar commits", "desconectar github".
 */
object GitHubSkill {
    const val TOPIC = "O que aconteceu no GitHub?"

    private val verbs = listOf("acess", "abr", "busca", "procur", "pesquis", "mostr", "ver o", "veja o", "detalh", "entra", "como esta o", "como ta o", "status do")

    /** Acha um repositório seu pelo nome, mesmo escrito diferente ("monitor hélio" → Helio-Monitor). */
    fun findRepo(q: String, names: Collection<String>): String? {
        val words = q.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in setOf("acesse", "acessa", "abra", "abre", "repositorio", "projeto", "github", "busca", "buscar", "procure", "procura", "mostra", "mostre", "detalhes", "status", "como", "esta", "meu", "minha", "privado", "privada", "publico", "publica", "aberto", "visivel", "ele", "ela", "isso", "esse", "essa", "continua", "ficou") }
        if (words.isEmpty()) return null
        return names.map { n ->
            val parts = n.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
            val hit = words.count { w -> parts.any { p -> p == w || (w.length >= 4 && (p.startsWith(w) || w.startsWith(p))) } }
            Triple(n, hit.toDouble() / words.size, parts.size)
        }.filter { it.second >= 0.5 }
            .sortedWith(compareByDescending<Triple<String, Double, Int>> { it.second }.thenBy { it.third })
            .firstOrNull()?.first
    }

    fun matches(q: String, names: Set<String> = emptySet()): Boolean =
        listOf("github", "git hub", "repositorio", "commit", "status dos builds", "status do build", "build falhou", "actions", "pull request", "visitas", "visualizac", "trafego", "quem visitou", "quem baixou", "baixou o codigo", "baixou meu codigo", "baixaram", "clonou", "clonaram", "clones", "downloads do codigo", "download do codigo", "copiou meu", "copiou o codigo", "copiou o repositorio", "copiou o projeto", "alguem copiou", "copiaram", "fork", "dependabot", "codeql", "code scanning", "secret scanning", "falha no codigo", "falha no meu codigo", "falhas no codigo", "falhas no meu codigo").any { it in q } ||
            ((verbs.any { it in q } || com.coffeelabs.monitor.github.PrivacyVerdict.isQuestion(q)) && findRepo(q, names) != null)

    /** Resposta solta com só o usuário, logo depois do Hélio perguntar. */
    fun isUsernameReply(q: String, raw: String, lastTopic: String?, a: GitHubAccess): Boolean =
        lastTopic == TOPIC && a.user == null && Regex("^@?[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$").matches(raw.trim())

    /** Resumo dos alertas de Dependabot, Secret scanning e CodeQL, com o que fazer. */
    private fun securityReport(a: GitHubAccess, repo: String?): Reply {
        if (!a.hasToken) return Reply("Para ler os alertas de segurança preciso do token só de leitura.", ChatCard("Como criar o token", tokenHelp))
        val all = a.securityAlerts(repo)
        if (all.isEmpty()) return Reply("Não consegui ler os repositórios agora. Tente de novo em instantes.")
        val kinds = com.coffeelabs.monitor.github.SecurityWatch.KINDS
        val off = kinds.filter { k -> all.all { it.second[k] == null } }
        val open = all.flatMap { (name, m) -> m.values.filterNotNull().flatten().map { name to it } }
            .sortedWith(compareByDescending<Pair<String, com.coffeelabs.monitor.github.GhAlert>> { it.second.serious }.thenByDescending { it.second.kind == "secret-scanning" })
        val where = repo ?: "seus repositórios"
        val offNote = if (off.isEmpty()) "" else "\n\nNão consigo ler: " + off.joinToString { com.coffeelabs.monitor.github.SecurityWatch.kindName(it) } +
            ". Ou está desligado no repositório (Settings → Advanced Security), ou falta a permissão " + off.joinToString(" / ") { com.coffeelabs.monitor.github.SecurityWatch.permissionName(it) } + " (leitura) no token. Dá para editar o token sem criar outro."
        if (open.isEmpty()) return Reply(
            "Nenhum alerta de segurança aberto em $where. 🛡️ Eu confiro de hora em hora e te aviso com pop-up se aparecer algo.$offNote",
            ChatCard("Segurança do GitHub", kinds.map { k -> com.coffeelabs.monitor.github.SecurityWatch.kindName(k) to if (k in off) "não leio" else "✓ 0 alertas" }, Tone.GOOD),
        )
        val secrets = open.count { it.second.kind == "secret-scanning" }
        val lead = when {
            secrets > 0 -> "🚨 Atenção: tem $secrets chave(s) ou senha(s) expostas. Troque-as primeiro, no serviço de cada uma."
            open.any { it.second.serious } -> "⚠️ Achei ${open.size} alerta(s) aberto(s), alguns graves. Comece pelos de cima."
            else -> "Achei ${open.size} alerta(s) aberto(s), nenhum grave."
        }
        val rows = open.take(8).map { (name, al) ->
            val what = when (al.kind) {
                "secret-scanning" -> "🔑 ${al.subject}"
                "dependabot" -> "📦 ${al.subject}" + (al.fixedIn?.let { " → $it" } ?: "")
                else -> "🧩 ${al.subject.ifBlank { al.summary }}".take(60)
            }
            "$what · $name" to al.severityPt
        }
        return Reply(
            "$lead Toque no pop-up de cada alerta para abrir no GitHub, ou peça ao Claude para corrigir as bibliotecas e o código.$offNote",
            ChatCard("Alertas abertos (${open.size})", rows, if (secrets > 0 || open.any { it.second.serious }) Tone.BAD else Tone.NEUTRAL),
        )
    }

    private fun ago(t: Long) = if (t <= 0) "—" else Fmt.ago(t)

    /** 1.46.0: "está privado?" → SIM ou NÃO, numa view própria. [named] = o repositório da pergunta (null = o GitHub inteiro). */
    private fun privacy(a: GitHubAccess, named: String?): Reply {
        val seen = runCatching { a.repos() }.getOrDefault(emptyList()).map { it.name to it.private }.toMutableList()
        // repositório que não veio na lista (a lista traz os mais recentes): pergunta a ele direto
        if (named != null && seen.none { it.first.equals(named, true) }) a.detail(named)?.let { seen += it.repo.name to it.repo.private }
        val v = com.coffeelabs.monitor.github.PrivacyVerdict.of(seen, named, a.hasToken)
        val tone = when (v.yes) { true -> Tone.GOOD; false -> Tone.BAD; null -> Tone.NEUTRAL }
        val rows = v.rows.ifEmpty { listOf(v.subject to when (v.yes) { true -> "privado"; false -> "público"; null -> "?" }) }
        return Reply(
            v.text,
            ChatCard("Está privado?", rows, tone, limit = 6, verdict = Verdict(com.coffeelabs.monitor.github.PrivacyVerdict.QUESTION, v.yes, v.subject)),
            actions = if (v.yes == false && named != null) listOf(ChatAction("Como deixar privado", ChatAction.Kind.ASK, query = "deixar o repositorio $named privado")) else emptyList(),
        )
    }

    private val tokenHelp = listOf(
        "Abra no Chrome: github.com/settings/personal-access-tokens/new" to "",
        "Nome: Hélio · Validade: 1 ano · Repository access: All repositories" to "",
        "Permissões (Read-only): Actions, Administration, Contents, Metadata, Secrets, Dependabot alerts, Secret scanning alerts, Code scanning alerts" to "",
        "Tudo só leitura: o Hélio nunca consegue mudar nada" to "",
        "Toque em Generate token, copie e cole aqui no chat" to "",
    )

    fun answer(q: String, raw: String, a: GitHubAccess, usernameOnly: Boolean): Reply {
        fun has(vararg w: String) = w.any { it in q }

        // ---- conectar ----
        val named = Regex("(?:meu github (?:e|eh)|usuario(?: do github)?(?: e| eh)?|github(?: do)?(?: usuario)?)\\s+@?([a-z0-9][a-z0-9-]{0,38})\\b").find(q)?.groupValues?.get(1)
            ?.takeIf { it !in setOf("hoje", "agora", "e", "o", "a", "de", "do", "da", "pra", "para", "ta", "esta") }
        val wantUser = if (usernameOnly) raw.trim().removePrefix("@") else if (a.user == null) named else null
        if (wantUser != null) {
            val err = a.connect(wantUser)
            if (err != null) return Reply("Não consegui conectar: $err")
            val repos = runCatching { a.repos() }.getOrDefault(emptyList())
            return Reply(
                "Conectado ao GitHub de $wantUser! Vou conferir a cada ~15 minutos e te avisar de commits, builds (que falharam ou voltaram), releases, issues, estrelas e, principalmente, se algum repositório ficar público ou ganhar colaborador." +
                    if (!a.hasToken) "\n\nPor enquanto vejo só o que é público. Para eu acompanhar os privados também, crie um token só de leitura e cole aqui:" else "",
                if (!a.hasToken) ChatCard("Como criar o token (2 min)", tokenHelp)
                else ChatCard("Acompanhando", repos.take(6).map { it.name to (if (it.private) "privado" else "público") }, Tone.GOOD),
            )
        }
        if (a.user == null) {
            if (has("desconect")) return Reply("O GitHub já não está conectado.")
            return Reply("Posso acompanhar o seu GitHub e te avisar de tudo que acontece lá. Qual é o seu usuário? (só o nome, por exemplo: fulano-dev)")
        }

        // ---- já conectado ----
        if (has("desconect", "esquece o github", "parar de monitorar", "pare de monitorar")) {
            a.disconnect()
            return Reply("Pronto, desconectei o GitHub e apaguei o token do celular.")
        }
        if (has("token") && !has("como")) {
            return Reply(if (a.hasToken) "Já tenho um token guardado (criptografado). Se quiser trocar, é só colar o novo aqui." else "Para os privados, crie um token só de leitura e cole aqui:", if (a.hasToken) null else ChatCard("Como criar o token", tokenHelp))
        }
        if (has("como criar", "como faco o token", "como gero")) return Reply("É assim:", ChatCard("Como criar o token", tokenHelp))

        // ligar/desligar tipos de aviso
        val off = has("pare de avisar", "para de avisar", "nao me avise", "nao avise", "desliga o aviso", "silencia", "sem aviso")
        val on = has("volte a avisar", "volta a avisar", "me avise de", "me avisa de", "liga o aviso", "avise de")
        if (off || on) {
            val kinds = GhKind.values().filter { k -> k.words.any { it in q } }
            if (kinds.isEmpty()) return Reply("De qual tipo? Commits, builds, releases, issues, estrelas, repositórios novos ou segurança.")
            kinds.forEach { a.setOn(it, on && !off) }
            return Reply((if (off) "Ok, não aviso mais de " else "Combinado, volto a avisar de ") + kinds.joinToString { it.label } + ".")
        }

        return try {
            val named = findRepo(q, a.repoNames)
            when {
                // 1.46.0: "está privado?" é pergunta de sim ou não: a resposta é a view de SIM / NÃO (pedir para travar segue abaixo)
                com.coffeelabs.monitor.github.PrivacyVerdict.isQuestion(q) -> privacy(a, named)
                has("o que mais", "o que da pra monitorar", "o que posso monitorar", "o que voce consegue ver", "o que voce monitora") -> Reply(
                    "No GitHub eu consigo acompanhar tudo isto. O que tem 🔑 precisa do token só de leitura.",
                    ChatCard("O que dá para monitorar", listOf(
                        "Commits, releases, issues e pull requests" to "✓",
                        "Builds do Actions (falhou / voltou)" to "✓",
                        "Estrelas e forks (e quem deu estrela)" to "✓",
                        "Repositório ficou público, colaborador novo" to "✓",
                        "Visitas e clones de 14 dias, de onde vieram" to "🔑",
                        "Segredos do Actions criados, trocados ou apagados" to "🔑",
                        "Dependências vulneráveis (Dependabot)" to "🔑",
                        "Senhas e chaves vazadas no código" to "🔑",
                        "Falhas no seu código (CodeQL)" to "🔑",
                        "Repositórios privados" to "🔑",
                    )),
                )
                has("silencia", "silenciar") && has("visita", "visualizac") -> {
                    a.muteVisits(24 * 3600_000L)
                    Reply("Ok, fico quieto sobre visitas por 24 h. Continuo anotando tudo; peça \"últimas visitas\" para ver.")
                }
                has("desliga", "desative", "nao quero") && has("visita", "visualizac") -> {
                    a.setVisits(false)
                    Reply("Desliguei a guarda de visitas. Para ligar de novo: \"avise cada visita no github\".")
                }
                has("avis", "liga", "ative") && has("visita", "visualizac", "acesso") && !has("ultim", "historico") -> {
                    if (!a.hasToken) Reply("Para avisar cada visita, preciso do token com Administration (leitura): o GitHub só mostra visitas para o dono.", ChatCard("Como criar o token", tokenHelp))
                    else {
                        a.setVisits(true)
                        Reply(
                            "Guarda de visitas ligada! A cada ~15 min eu confiro e, se alguém viu ou baixou algum repositório seu, te aviso com um pop-up dizendo de onde veio, que página abriu e se é motivo de preocupação. O GitHub não revela quem visitou e os números chegam com algum atraso.",
                            ChatCard("Guarda de visitas", listOf("Visualização nova" to "👀 aviso", "Pico fora do normal" to "🚨 aviso forte", "Código baixado (clone)" to "📥 aviso forte", "Repositório privado" to "só convidados veem"), Tone.GOOD),
                        )
                    }
                }
                has("ultimas visitas", "historico de visitas", "quem veio", "visitas recentes") -> {
                    val h = a.visitHistory().takeLast(8).reversed()
                    if (h.isEmpty()) Reply("Ainda não registrei visitas novas desde que liguei a guarda.")
                    else Reply("Últimas visitas que eu registrei:", ChatCard("Visitas", h.map { it.title.drop(2).trim() to ago(it.time) }))
                }
                has("trav", "bloque", "fecha", "esconde", "privad") && (named != null || has("github", "repositorio")) -> {
                    val target = named ?: a.repoNames.firstOrNull()
                    val owner = a.user
                    if (target == null) Reply("Qual repositório? Diga, por exemplo: \"trava kimera\".")
                    else Reply(
                        "A trava de verdade para visitas é deixar o repositório privado: aí só você e quem você convidar conseguem ver. Eu não mudo isso sozinho (meu token é só de leitura, por segurança). Abra o link, vá até Danger Zone → Change visibility → Make private:\nhttps://github.com/$owner/$target/settings",
                        ChatCard("Trava de $target", listOf("1. Abra o link no Chrome" to "", "2. Role até Danger Zone" to "", "3. Change visibility → Make private" to "", "4. Confirme (pode pedir senha)" to "")),
                    )
                }
                // visitas, downloads, commits e cópias: o principal é a VIEW (aba GitHub); o chat só avisa que abriu
                a.panel && com.coffeelabs.monitor.github.GhPanelLogic.tabFor(q) != null -> {
                    val tab = com.coffeelabs.monitor.github.GhPanelLogic.tabFor(q)!!
                    Reply(com.coffeelabs.monitor.github.GhPanelLogic.opening(tab), github = tab.id, githubRepo = named)
                }
                // "quem baixou meu código?": downloads por dia ao lado dos SEUS builds (para ver se é alarme falso)
                has("quem baixou", "baixou o codigo", "baixou meu codigo", "baixaram", "clonou", "clonaram", "clones", "downloads do codigo", "download do codigo") -> {
                    if (!a.hasToken) Reply(
                        "Para ver os downloads do código preciso do token com a permissão Administration (leitura).",
                        ChatCard("Como criar o token", tokenHelp),
                    ) else {
                        val judge = com.coffeelabs.monitor.github.CloneJudge
                        val days = a.cloneDays().flatMap { (repo, ds) -> ds.map { repo to it } }
                        val strange = days.filterNot { judge.explained(it.second) }
                        if (days.isEmpty()) Reply("Não vi download do código dos seus repositórios nos últimos 14 dias. Se esperava ver, confira se o token tem Administration (leitura).")
                        else Reply(
                            if (strange.isEmpty()) "Os downloads batem com os seus builds: cada build automático baixa o código e o GitHub conta isso. Ele só mostra quantos por dia, nunca quem foi."
                            else "Tem download que não bate com o seu trabalho. " + strange.take(2).joinToString(" ") { judge.line(it.second) } + " Se não foi você, revise colaboradores e tokens.",
                            ChatCard(
                                "Downloads do código · 14 dias",
                                days.takeLast(8).map { (repo, d) ->
                                    "${d.label} · $repo" to "${d.clones} downloads · " + (d.builds?.let { "$it builds" } ?: "builds ?") + if (judge.explained(d)) " ✓" else " ⚠"
                                },
                                if (strange.isEmpty()) Tone.GOOD else Tone.BAD,
                            ),
                        )
                    }
                }
                has("visita", "visualizac", "trafego", "quem visitou", "quem viu", "acessos de") -> {
                    if (!a.hasToken) Reply(
                        "O GitHub mostra visitas só para o dono, e eu preciso do token com a permissão Administration (leitura). Ele mostra quantas pessoas viram e de onde vieram (Google, outro site...), mas nunca quem foram — o GitHub não revela nomes de quem visita.",
                        ChatCard("Como criar o token", tokenHelp),
                    ) else {
                        val list = a.traffic()
                        if (list.isEmpty()) Reply("Não consegui ler as visitas. Confira se o token tem Administration (leitura).")
                        else Reply(
                            "Visitas dos últimos 14 dias. O GitHub mostra números e de onde vieram, mas não quem visitou." +
                                (list.flatMap { it.referrers }.groupBy { it.first }.maxByOrNull { g -> g.value.sumOf { it.second } }?.let { " A maior origem é ${it.key}." } ?: ""),
                            ChatCard("Visitas · 14 dias", list.map { t -> t.repo to "${t.uniques} pessoas · ${t.views} views · ${t.cloners} clonaram" }, Tone.NEUTRAL),
                        )
                    }
                }
                has("dependabot", "codeql", "code scanning", "secret scanning", "vulnerab", "falha no codigo", "falha no meu codigo", "falhas no codigo", "falhas no meu codigo", "alertas de seguranca", "alerta de seguranca", "seguranca do github", "seguranca do meu github", "seguranca do projeto", "seguranca dos repositorios") -> securityReport(a, named)
                has("segredo", "secret") -> {
                    if (!a.hasToken) Reply("Para ver os segredos (só os nomes, nunca o valor), preciso do token com a permissão Secrets (leitura).", ChatCard("Como criar o token", tokenHelp))
                    else {
                        val list = a.secrets()
                        if (list.isEmpty()) Reply("Não achei segredos do Actions nos seus repositórios recentes (ou o token não tem a permissão Secrets).")
                        else Reply(
                            "Estes são os segredos (só o nome; o valor nem eu vejo). Eu aviso se algum for criado, trocado ou apagado.",
                            ChatCard("Segredos do Actions", list.map { (repo, sec) -> "${sec.name} · $repo" to "mudou ${ago(sec.updated)}" }),
                        )
                    }
                }
                named != null && !has("build", "actions", "compil") -> {
                    val d = a.detail(named) ?: return Reply("Não consegui abrir o $named agora.")
                    val stars = if (d.repo.stars > 0) a.stargazers(d.repo.fullName) else emptyList()
                    val rows = mutableListOf(
                        "Visibilidade" to if (d.repo.private) "privado 🔒" else "público",
                        "Linguagem" to d.language,
                        "Estrelas · forks · observando" to "${d.repo.stars} · ${d.repo.forks} · ${d.watchers}",
                        "Issues abertas" to "${d.openIssues}",
                        "Último push" to ago(d.repo.pushedAt),
                        "Último build" to (d.run?.let { r -> when (r.conclusion) { "success" -> "✅ ok"; "failure" -> "❌ falhou"; null -> "⏳ rodando"; else -> r.conclusion } + " · " + ago(r.time) } ?: "sem Actions"),
                        "Release" to (d.release ?: "nenhuma"),
                    )
                    if (stars.isNotEmpty()) rows += "Estrelas de" to stars.joinToString()
                    d.commits.forEach { c -> rows += c.message.take(60) to ago(c.time) }
                    Reply(
                        "${d.repo.name}" + (if (d.description.isNotBlank()) ": ${d.description}" else "") + "\n${d.url}",
                        ChatCard("Repositório", rows, if (d.repo.private) Tone.GOOD else Tone.NEUTRAL),
                    )
                }
                has("procur", "busca", "pesquis") && has("sobre", "no github", "github de") -> {
                    val term = q.substringAfter("sobre ", q.substringAfter("github ", "")).trim()
                    if (term.length < 2) return Reply("Buscar o quê? Diga, por exemplo: \"procure no GitHub sobre monitor de bateria android\".")
                    val res = a.search(term)
                    if (res.isEmpty()) Reply("Não achei repositórios públicos sobre \"$term\".")
                    else Reply("Repositórios públicos sobre \"$term\":", ChatCard("Busca no GitHub", res.map { (r, desc) -> r.fullName to "⭐${r.stars}" }))
                }
                has("build", "actions", "compil", "workflow") -> {
                    val runs = a.builds()
                    if (runs.isEmpty()) Reply("Não achei builds recentes (GitHub Actions) nos seus repositórios.")
                    else {
                        val bad = runs.filter { it.conclusion == "failure" }
                        Reply(
                            if (bad.isEmpty()) "Todos os builds recentes passaram." else "Atenção: ${bad.joinToString { it.repo }} com build falhando.",
                            ChatCard("Builds", runs.map { r ->
                                r.repo to when {
                                    r.status != "completed" -> "⏳ rodando"
                                    r.conclusion == "success" -> "✅ ok · ${ago(r.time)}"
                                    r.conclusion == "failure" -> "❌ falhou · ${ago(r.time)}"
                                    else -> "${r.conclusion ?: r.status} · ${ago(r.time)}"
                                }
                            }, if (bad.isEmpty()) Tone.GOOD else Tone.BAD),
                        )
                    }
                }
                has("repositorio", "repos", "projetos") -> {
                    val repos = a.repos()
                    Reply(
                        "Você tem ${repos.size} repositório(s)${if (a.hasToken) "" else " públicos (sem token não vejo os privados)"}.",
                        ChatCard("Repositórios", repos.take(8).map { it.name to "${if (it.private) "privado" else "público"} · ⭐${it.stars} · ${ago(it.pushedAt)}" }),
                    )
                }
                has("avisos", "o que voce avisa", "configura") -> Reply(
                    "Avisos do GitHub:",
                    ChatCard("O que eu aviso", GhKind.values().map { it.label.replaceFirstChar { c -> c.uppercase() } to if (a.isOn(it)) "ligado" else "desligado" }),
                )
                else -> {
                    val acts = a.recent()
                    val status = listOf(
                        "Usuário" to (a.user ?: "—"),
                        "Privados" to if (a.hasToken) "sim (token)" else "não (sem token)",
                        "Última checagem" to ago(a.lastCheck),
                    )
                    if (acts.isEmpty()) Reply("Nada de novo no seu GitHub recentemente.", ChatCard("GitHub", status))
                    else Reply(
                        "O que aconteceu no seu GitHub:",
                        ChatCard("Atividades recentes", acts.take(7).map { it.title to ago(it.time) }, if (acts.any { it.important }) Tone.BAD else Tone.NEUTRAL),
                    )
                }
            }
        } catch (e: Exception) {
            Reply("Não consegui falar com o GitHub agora: ${e.message ?: "sem internet?"}" + (a.lastError?.let { "" } ?: ""))
        }
    }
}
