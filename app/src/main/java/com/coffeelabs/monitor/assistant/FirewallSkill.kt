package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.FwHit
import com.coffeelabs.monitor.data.BgNetLogic
import com.coffeelabs.monitor.data.FwLogic
import com.coffeelabs.monitor.data.TrustLogic

/** Firewall do celular visto pela conversa. */
class FirewallAccess(
    /** O Android já autorizou o Hélio como VPN? (sem isso o firewall não sobe) */
    val ready: Boolean,
    /** Você pediu ligado? */
    val on: Boolean,
    /** O portão está de pé agora? */
    val running: Boolean,
    /** Bloqueio geral valendo (todos os apps, menos o Hélio, sem internet)? */
    val total: Boolean,
    /** Apps sem internet: (pacote, nome). */
    val blocked: () -> List<Pair<String, String>>,
    /** Corta a internet de um app (e já deixa o firewall pedido como ligado). */
    val block: (String) -> Unit,
    /** Liga (só funciona depois do "sim" do Android). */
    val turnOn: () -> Boolean,
    /** Bloqueio geral agora. Só corta. */
    val cutAll: () -> Boolean,
    /** Tentativas barradas, da mais antiga para a mais nova. */
    val log: () -> List<FwHit>,
    val error: String? = null,
    val selfPackage: String = "",
    /** Chat para onde a resposta leva (o chat Firewall). null = fica onde está (já está nele, ou as memórias estão trancadas). */
    val room: String? = null,
    /** Apps "só em primeiro plano" (internet só com o app na tela): (pacote, nome). */
    val bgOnly: () -> List<Pair<String, String>> = { emptyList() },
    /** Põe o app no "só em primeiro plano" (corta 10 s depois de sair da tela) e deixa o firewall pedido como ligado. */
    val setBg: (String) -> Unit = {},
    /** Apps que saíram da tela e ainda estão na folga: pacote → ms até cortar. */
    val countdown: () -> Map<String, Long> = { emptyMap() },
    /** O Hélio tem o acesso ao uso (para saber qual app está na tela)? */
    val usage: Boolean = true,
    /** Você está dentro do chat Firewall? (lá basta "bloquear instagram", sem dizer "internet") */
    val inRoom: Boolean = false,
    /** Quanto cada app gastou hoje com o app fora da tela: (pacote, nome, bytes), do maior para o menor. */
    val bgData: () -> List<Triple<String, String, Long>> = { emptyList() },
    /** Apps que você mandou a vigia de segundo plano ignorar. */
    val bgIgnored: () -> Set<String> = { emptySet() },
    /** Ignorar (true) ou voltar a vigiar (false) o gasto de um app em segundo plano. */
    val setBgIgnored: (String, Boolean) -> Unit = { _, _ -> },
    /** 1.68.0: apps "só em rede confiável" (Wi-Fi confiável ou dados móveis): (pacote, nome). */
    val trusted: () -> List<Pair<String, String>> = { emptyList() },
    /** Põe o app na rede confiável (fora dela, corta na hora) e deixa o firewall pedido como ligado. */
    val addTrusted: (String) -> Unit = {},
    /** A rede de agora, os Wi-Fi confiáveis, a liberação de 30 min e o DNS privado. */
    val trust: () -> TrustLogic.View? = { null },
    /** Esquece um Wi-Fi confiável (só aperta a proteção: sem digital). */
    val forgetSpot: (String) -> Boolean = { false },
)

/**
 * Rede confiável (1.68.0), pela conversa: "o Nubank só em rede confiável", "tirar o Nubank da rede confiável",
 * "este wi-fi é confiável", "esquecer wi-fi confiável", "liberar os bancos por 30 minutos", "rede confiável", "dns privado".
 * [q] já sem acentos, em minúsculas e sem pontuação.
 */
internal object TrustAsk {
    enum class Kind { ADD, REMOVE, MARK, FORGET, RELEASE, STATUS }
    data class Ask(val kind: Kind, val name: String = "")

    private const val NET = "(?:wi ?-?fi|wifi|rede)"
    private val add1 = Regex("^(?:colocar |coloca |coloque |por |poe |ponha |deixar |deixa |deixe |proteger |protege |proteja )?(?:o |a |os |as )?(.+?) (?:so|somente|apenas) (?:em|na|no|nas|nos|com) (?:redes?|wi ?-?fis?|wifis?) confiave(?:l|is)$")
    private val add2 = Regex("^(?:colocar|coloca|coloque|por|poe|ponha|adicionar|adiciona|adicione|incluir|inclui|inclua|proteger|protege|proteja) (?:o |a |os |as )?(.+?) na (?:lista da |lista de )?rede confiavel$")
    private val remove = Regex("^(?:tirar|tira|tire|remover|remove|remova) (?:o |a |os |as )?(.+?) da (?:lista da |lista de )?rede confiavel$")
    private val mark = Regex("^(?:marcar |marca |marque )?(?:este|esse|esta|essa|o meu|meu|a minha|minha|o|a) $NET(?: de casa)? (?:e|como) (?:confiavel|de casa|da minha casa|minha casa)$|^(?:marcar|marca|marque) (?:este |esse |esta |essa |o |a )?(?:$NET(?: de casa)? )?(?:como )?(?:confiavel|de casa)$")
    private val forget = Regex("^(?:esquecer|esquece|esqueca|desmarcar|desmarca|desmarque) (?:o |os |este |esse )?(?:wi ?-?fis?|wifis?|redes?) confiave(?:l|is)(?: (.+))?$|^(?:este|esse) $NET nao e (?:mais )?confiavel$")
    private val release = Regex("\\b(?:liberar|libera|libere)\\b.*\\b(?:rede confiavel|protegidos|bancos)\\b")
    private val status = Regex("\\bredes? confiave(?:l|is)\\b|\\b(?:wi ?-?fis?|wifis?) confiave(?:l|is)\\b|\\bdns privado\\b")

    fun parse(q: String): Ask? {
        if (release.containsMatchIn(q)) return Ask(Kind.RELEASE)
        remove.find(q)?.let { return Ask(Kind.REMOVE, it.groupValues[1].trim()) }
        forget.find(q)?.let { return Ask(Kind.FORGET, it.groupValues.getOrNull(1).orEmpty().trim()) }
        if (mark.matches(q)) return Ask(Kind.MARK)
        (add1.find(q) ?: add2.find(q))?.let { return Ask(Kind.ADD, it.groupValues[1].trim()) }
        if (status.containsMatchIn(q)) return Ask(Kind.STATUS)
        return null
    }
}

/**
 * "firewall", "ligar firewall", "bloquear internet do instagram", "apps bloqueados", "o que o firewall bloqueou?",
 * "bloqueio geral". Cortar é na hora; devolver internet, desligar e encerrar o bloqueio geral pedem a sua digital/PIN
 * (botões Kind.FIREWALL). A internet do próprio Hélio continua com o NetSkill ("conectores do Hélio").
 * Tudo do firewall acontece no chat Firewall: pedido feito em outro chat leva para lá, e os avisos caem todos nele.
 */
object FirewallSkill {
    const val TOPIC = "Firewall"

    private val offWords = Regex("\\b(?:encerrar|encerra|encerre|terminar|termina|acabar|acaba|tirar|tira|tire|desligar|desliga|desligue|desativar|desativa|sair|cancelar|cancela|parar|pare|liberar|libera|libere)\\b")
    private val onWords = Regex("\\b(?:ligar|liga|ligue|ativar|ativa|ative|subir|sobe|comecar|comeca|iniciar|inicia)\\b")
    private val logRx = Regex("\\bfirewall\\b.*\\b(?:bloqueou|barrou|barrados?|tentativas?|registro|historico)\\b|\\b(?:registro|historico|tentativas?)\\b.*\\bfirewall\\b|quem tentou (?:sair|acessar)")
    private val listRx = Regex("^(?:quais |ver |mostrar |mostra |lista de )?(?:os )?(?:apps|aplicativos) (?:bloqueados|sem internet)$")

    private fun clean(q: String) = q.replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * 1.68.0: é um comando da rede confiável ("este wi-fi é confiável", "o Nubank só em rede confiável")? Pergunta com "?"
     * não conta: "esse wi-fi é confiável?" continua sendo a conferência do Wi-Fi.
     */
    fun isTrustCommand(raw: String): Boolean {
        if (raw.trim().endsWith("?")) return false
        val k = TrustAsk.parse(clean(HelioNorm.of(raw)))?.kind ?: return false
        return k != TrustAsk.Kind.STATUS
    }

    /** A frase é do firewall do celular (e não dos conectores do próprio Hélio)? [q] já sem acentos e em minúsculas. */
    fun isAbout(q: String): Boolean {
        if ("internet do helio" in q || "conector" in q) return false
        return Regex("\\bfirewall\\b").containsMatchIn(q) || "bloqueio geral" in q || listRx.matches(q) || FwAsk.parse(q) != null ||
            // "esse wi-fi é confiável" também é pergunta de segurança do Wi-Fi: o assunto continua sendo o Wi-Fi
            TrustAsk.parse(q)?.kind.let { it != null && it != TrustAsk.Kind.MARK }
    }

    private sealed class Found {
        class One(val pkg: String, val label: String) : Found()
        class Many(val labels: List<String>) : Found()
        object None : Found()
    }

    /** Acha o app pelo nome como você fala: igual ao nome, ou uma palavra inteira dele (com 4 letras ou mais). */
    private fun find(target: String, apps: List<Pair<String, String>>): Found {
        val t = target.removePrefix("o ").removePrefix("a ").removePrefix("app ").removePrefix("aplicativo ").trim()
        if (t.isEmpty()) return Found.None
        val named = apps.map { Triple(it.first, it.second, clean(HelioNorm.of(it.second))) }
        named.filter { it.third == t }.let { if (it.size == 1) return Found.One(it[0].first, it[0].second) }
        val part = if (t.length >= 4) named.filter { Regex("\\b${Regex.escape(t)}\\b").containsMatchIn(it.third) } else emptyList()
        // erro de digitação: "intagram" acha "Instagram" (1 letra de diferença; 2 em nomes de 8 letras ou mais)
        val typo = if (part.isEmpty() && t.length >= 5) {
            val max = if (t.length >= 8) 2 else 1
            named.filter { n -> (listOf(n.third) + n.third.split(' ').filter { it.length >= 4 }).any { typoDistance(t, it) <= max } }
        } else emptyList()
        val hits = part.ifEmpty { typo }
        return when {
            hits.size == 1 -> Found.One(hits[0].first, hits[0].second)
            hits.size > 1 -> Found.Many(hits.map { it.second }.distinct().take(4))
            else -> Found.None
        }
    }

    /** Quantas letras mudam de uma palavra para a outra (trocar, tirar ou pôr), parando cedo acima de 2. */
    internal fun typoDistance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 3
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    fun onButton() = ChatAction("Ligar firewall", ChatAction.Kind.FIREWALL, query = "on")
    private fun statusButton() = ChatAction("Ver firewall", ChatAction.Kind.ASK, query = "firewall")

    /** null = a frase não é comigo (segue para as outras habilidades). [raw] = como você escreveu. */
    fun answer(raw: String, c: AssistantContext): Reply? {
        val a = c.firewall ?: return null
        return reply(raw, c, a)?.let { r -> if (a.room != null && r.room == null) r.copy(room = a.room) else r }
    }

    /** Chat Firewall vazio: o Hélio diz para que ele serve e como o firewall está. */
    fun hello(a: FirewallAccess): Reply = status(a).let { s ->
        Reply("Chat Firewall. Os avisos do firewall ficam todos aqui: cada app barrado, segundo plano e rede. Fora daqui eu só aviso quando for risco de invasão. " + s.text, s.card, s.actions)
    }

    private fun reply(raw: String, c: AssistantContext, a: FirewallAccess): Reply? {
        val q = clean(HelioNorm.of(raw))
        if ("internet do helio" in q || "conector" in q) return null
        val installed: () -> List<Pair<String, String>> = { runCatching { c.apps() }.getOrDefault(emptyList()).filter { it.hasLauncher && it.enabled }.map { it.packageName to it.label } }

        // ---------- rede confiável (1.68.0): antes do "liberar X", que leria "liberar os bancos" como um app ----------
        TrustAsk.parse(q)?.let { return trustAsk(it, a, installed) }
        // ---------- internet de um app: cortar (na hora), "só em primeiro plano" e devolver (com a digital) ----------
        FwAsk.parse(raw, inRoom = a.inRoom)?.let { ask -> appAsk(ask, a, installed)?.let { return it } }
        if (!isAbout(q)) return null

        // ---------- bloqueio geral ----------
        if ("bloqueio geral" in q) {
            return when {
                offWords.containsMatchIn(q) -> endTotal(a)
                onWords.containsMatchIn(q) || q.trim() == "bloqueio geral" && !a.total -> startTotal(a)
                else -> status(a)
            }
        }
        // ---------- registro ----------
        if (logRx.containsMatchIn(q)) return log(a)
        // ---------- ligar / desligar ----------
        if (Regex("\\b(?:desligar|desliga|desligue|desativar|desativa|desative|parar|pare)\\b").containsMatchIn(q)) {
            if (!a.on && !a.running && !a.total) return Reply("O firewall já está desligado.", null, listOf(onButton()))
            return Reply(
                "Desligar o firewall devolve a internet a todos os apps bloqueados" + (if (a.total) " e encerra o bloqueio geral" else "") + ". Confirme que é você.",
                null, listOf(ChatAction("Desligar firewall", ChatAction.Kind.FIREWALL, query = "off", danger = true)),
            )
        }
        if (onWords.containsMatchIn(q)) {
            if (!a.ready) return Reply(
                "Para ligar, o Android precisa autorizar o Hélio como a VPN do celular (uma vez só). É uma VPN que não leva a lugar nenhum: serve de portão para barrar os apps que você escolher, e nada sai do aparelho por ela. " +
                    "Enquanto estiver ligada, outra VPN não funciona junto.",
                null, listOf(onButton()),
            )
            val ok = a.turnOn()
            return if (ok) Reply(
                "Firewall ligado ✓ " + (if (a.blocked().isEmpty()) "Está de prontidão: nenhum app bloqueado ainda. Diga, por exemplo, \"bloquear internet do instagram\". " else "") +
                    "Com ele ligado, a trava de pânico corta a internet de todos os apps na hora, sem derrubar ligações e SMS.",
                null, listOf(statusButton()),
            ) else Reply("Não consegui subir o firewall${a.error?.let { ": $it" } ?: ""}. Tente de novo pelo botão.", null, listOf(onButton()))
        }
        return status(a)
    }

    private fun secs(ms: Long) = ((ms + 999) / 1000).coerceAtLeast(1)

    /** Pedido de internet de um app já lido pelo [FwAsk]. null = não era app (segue para o resto do firewall). */
    private fun appAsk(ask: FwAsk.Ask, a: FirewallAccess, installed: () -> List<Pair<String, String>>): Reply? {
        if (ask.kind == FwAsk.Kind.BG_LIST) return bgList(a)
        val name = ask.name
        if (ask.kind == FwAsk.Kind.IGNORE || ask.kind == FwAsk.Kind.UNIGNORE) {
            val f = find(name, installed()) as? Found.One ?: return null
            val on = ask.kind == FwAsk.Kind.IGNORE
            a.setBgIgnored(f.pkg, on)
            return Reply(
                if (on) "Beleza, não aviso mais do ${f.label} gastando internet em segundo plano. Para voltar: \"voltar a avisar do ${f.label.lowercase()} em segundo plano\"."
                else "Combinado: volto a avisar se o ${f.label} gastar internet em segundo plano. ✓",
                null, listOf(ChatAction("Quem gasta em segundo plano", ChatAction.Kind.ASK, query = "quem gasta internet em segundo plano?")),
            )
        }
        if (ask.kind == FwAsk.Kind.UNBLOCK) {
            if (name in setOf("todos", "todos os apps", "tudo", "geral")) return endTotal(a)
            val mine = (a.blocked() + a.bgOnly()).distinctBy { it.first }
            return when (val f = find(name, mine)) {
                is Found.One -> Reply(
                    (if (a.bgOnly().any { it.first == f.pkg }) "Para o ${f.label} voltar a ter internet o tempo todo (também fora da tela)" else "Para devolver a internet do ${f.label}") +
                        ", confirme que é você. Confirmou, volta na hora.",
                    null, listOf(ChatAction("Liberar ${f.label}", ChatAction.Kind.FIREWALL, query = "unblock:${f.pkg}")),
                )
                is Found.Many -> Reply("Qual deles? ${f.labels.joinToString(", ")}. Diga o nome inteiro.")
                // fora do chat Firewall, "liberar X" sem "internet" pode ser outra coisa (ex.: liberar espaço); dentro dele, é sempre do firewall
                Found.None -> if (ask.bare && !a.inRoom && !ask.bg) null else when (val any = find(name, installed())) {
                    is Found.One -> Reply("${any.label} não está bloqueado: já tem internet.", null, listOf(statusButton()))
                    else -> Reply(
                        "Não achei \"$name\" entre os apps bloqueados." + if (mine.isEmpty()) " Nenhum app está bloqueado agora." else " Bloqueados agora: ${mine.take(6).joinToString(", ") { it.second }}.",
                        null,
                        mine.take(3).map { ChatAction("Liberar ${it.second}", ChatAction.Kind.ASK, query = "liberar internet do ${it.second.lowercase()}") } + statusButton(),
                    )
                }
            }
        }
        if (name in setOf("todos", "todos os apps", "tudo", "geral", "todo mundo") && !ask.bg) return startTotal(a)
        return when (val f = find(name, installed())) {
            is Found.One -> when {
                f.pkg == a.selfPackage -> Reply("Para cortar a internet do próprio Hélio, o caminho é \"modo offline\". Assim eu continuo vigiando o celular sem falar com site nenhum.")
                ask.bg -> bgBlock(f.pkg, f.label, a)
                else -> {
                    a.block(f.pkg)
                    if (!a.ready) Reply(
                        "Anotei: ${f.label} vai ficar sem internet. Falta o Android autorizar o Hélio como a VPN do celular (uma vez só). É uma VPN que não leva a lugar nenhum: serve de portão, e nada sai do aparelho por ela.",
                        null, listOf(onButton()),
                    ) else Reply(
                        "${f.label} está sem internet (Wi-Fi e dados móveis). ✓ Eu aviso a cada tentativa dele de sair: a primeira na hora, depois um resumo a cada 10 minutos. " +
                            "Para devolver: \"liberar internet do ${f.label.lowercase()}\" (com a digital).",
                        null, listOf(statusButton()),
                    )
                }
            }
            is Found.Many -> Reply("Achei mais de um app com esse nome: ${f.labels.joinToString(", ")}. Diga o nome inteiro.")
            // "bloquear a internet da TV" pode ser um aparelho da casa: deixo para quem cuida da rede
            Found.None -> if (ask.bare && !ask.bg && !a.inRoom) null else Reply("Não achei nenhum app instalado chamado \"$name\". Diga o nome como aparece na tela inicial.")
        }
    }

    // ---------- rede confiável (1.68.0) ----------
    private fun trustButton() = ChatAction("Ver rede confiável", ChatAction.Kind.ASK, query = "rede confiavel")
    private fun markButton() = ChatAction("Marcar este Wi-Fi como confiável", ChatAction.Kind.FIREWALL, query = "trustwifi")
    private fun releaseButton() = ChatAction("Liberar por 30 min", ChatAction.Kind.FIREWALL, query = "trustrel")
    private fun mins(ms: Long) = ((ms + 59_999) / 60_000).coerceAtLeast(1)

    private fun names(list: List<Pair<String, String>>): String =
        list.map { it.second }.let { n -> n.take(3).joinToString(", ") + if (n.size > 3) " e mais ${n.size - 3}" else "" }

    private fun trustAsk(ask: TrustAsk.Ask, a: FirewallAccess, installed: () -> List<Pair<String, String>>): Reply {
        val v = a.trust()
        return when (ask.kind) {
            TrustAsk.Kind.ADD -> {
                val t = ask.name
                if (t in setOf("bancos", "os bancos", "meus bancos", "apps de banco", "todos", "tudo", "todos os apps")) return Reply(
                    "Diga o nome de cada app, um por vez, por exemplo \"o Nubank só em rede confiável\". Assim eu não chuto qual app é banco.",
                    null, listOf(trustButton()),
                )
                when (val f = find(t, installed())) {
                    is Found.One -> if (f.pkg == a.selfPackage) Reply("O próprio Hélio não entra nessa lista: a Wallet dele já pede a sua digital para tudo.")
                    else {
                        a.addTrusted(f.pkg)
                        val text = buildString {
                            append("Feito ✓ ${f.label} agora só usa a internet no Wi-Fi confiável ou nos dados móveis. Em qualquer outro Wi-Fi fica sem internet, e eu aviso aqui.")
                            if (v?.spots.isNullOrEmpty()) append(" Você ainda não marcou nenhum Wi-Fi como confiável: em casa, diga \"este wi-fi é confiável\".")
                            if (!a.ready) append(" Falta o Android autorizar o Hélio como a VPN do celular (uma vez só).")
                        }
                        Reply(text, null, listOf(if (!a.ready) onButton() else trustButton()))
                    }
                    is Found.Many -> Reply("Achei mais de um app com esse nome: ${f.labels.joinToString(", ")}. Diga o nome inteiro.")
                    Found.None -> Reply("Não achei nenhum app instalado chamado \"$t\". Diga o nome como aparece na tela inicial.")
                }
            }
            TrustAsk.Kind.REMOVE -> {
                val mine = a.trusted()
                when (val f = find(ask.name, mine)) {
                    is Found.One -> Reply(
                        "Tirar o ${f.label} da rede confiável deixa ele usar a internet em qualquer Wi-Fi de novo. Confirme que é você.",
                        null, listOf(ChatAction("Tirar ${f.label}", ChatAction.Kind.FIREWALL, query = "untrust:${f.pkg}")),
                    )
                    is Found.Many -> Reply("Qual deles? ${f.labels.joinToString(", ")}. Diga o nome inteiro.")
                    Found.None -> Reply(
                        "\"${ask.name}\" não está na rede confiável." + if (mine.isEmpty()) " A lista está vazia." else " Estão nela: ${names(mine)}.",
                        null, listOf(trustButton()),
                    )
                }
            }
            TrustAsk.Kind.MARK -> markReply(v)
            TrustAsk.Kind.FORGET -> {
                val spots = v?.spots.orEmpty()
                if (spots.isEmpty()) return Reply("Nenhum Wi-Fi está marcado como confiável.", null, listOf(trustButton()))
                val name = ask.name.ifBlank { v?.now?.ssid.orEmpty() }
                val spot = spots.firstOrNull { clean(HelioNorm.of(it.ssid)) == clean(HelioNorm.of(name)) }
                    ?: return Reply(
                        "Qual deles? " + spots.joinToString(", ") { "\"${it.ssid}\"" } + ".",
                        null, spots.take(3).map { ChatAction("Esquecer ${it.ssid}", ChatAction.Kind.ASK, query = "esquecer wi-fi confiavel ${it.ssid}") },
                    )
                a.forgetSpot(spot.ssid)
                Reply("Pronto: \"${spot.ssid}\" não é mais confiável. Os protegidos ficam sem internet nele até você marcar de novo.", null, listOf(trustButton()))
            }
            TrustAsk.Kind.RELEASE -> {
                val mine = a.trusted()
                when {
                    mine.isEmpty() -> Reply("Nenhum app está na rede confiável ainda, então não há nada para liberar.", null, listOf(trustButton()))
                    v == null -> Reply("Não consegui ler a rede agora. Tente de novo em instantes.")
                    v.releaseLeftMs > 0 -> Reply("A liberação já está valendo: faltam ${mins(v.releaseLeftMs)} min.", null, listOf(trustButton()))
                    !v.cutting -> Reply("Os protegidos já estão com internet: você está em ${v.verdict.level.label}.", null, listOf(trustButton()))
                    else -> Reply(
                        "Liberar deixa ${names(mine)} usarem a internet neste Wi-Fi por 30 minutos (${v.verdict.why}). Se puder, prefira os dados móveis. Confirme que é você.",
                        null, listOf(releaseButton()),
                    )
                }
            }
            TrustAsk.Kind.STATUS -> trustStatus(a, v)
        }
    }

    private fun markReply(v: TrustLogic.View?): Reply {
        if (v == null) return Reply("Não consegui ler a rede agora. Tente de novo em instantes.")
        val now = v.now
        return when {
            now.kind == TrustLogic.Kind.CELL -> Reply("Você está nos dados móveis, que já contam como rede confiável. Conecte no Wi-Fi de casa e peça de novo.")
            now.kind == TrustLogic.Kind.NONE -> Reply("O celular está sem rede agora. Conecte no Wi-Fi de casa e peça de novo.")
            v.verdict.level == TrustLogic.Level.CONFIAVEL -> Reply("\"${now.ssid}\" já é confiável, e este ponto de acesso também. ✓", null, listOf(trustButton()))
            else -> Reply(
                "Marcar " + (now.ssid?.let { "\"$it\"" } ?: "este Wi-Fi") + " como confiável deixa os protegidos usarem a internet nele, só por este ponto de acesso. " +
                    "Faça isso só no Wi-Fi de casa (ou em outro que seja seu). Na confirmação eu leio o nome, o ponto de acesso e a senha de novo. Confirme que é você.",
                null, listOf(markButton()),
            )
        }
    }

    private fun trustStatus(a: FirewallAccess, v: TrustLogic.View?): Reply {
        val mine = a.trusted()
        if (v == null) return Reply("Não consegui ler a rede agora. Tente de novo em instantes.")
        val level = v.verdict.level
        val where = level.label + (v.now.ssid?.takeIf { v.now.kind == TrustLogic.Kind.WIFI }?.let { " (\"$it\")" } ?: "")
        val head = when {
            mine.isEmpty() -> "Nenhum app está na rede confiável ainda. Diga, por exemplo, \"o Nubank só em rede confiável\": ele vai usar a internet só no Wi-Fi de casa ou nos dados móveis."
            !v.watching -> "O firewall não está de pé, então a rede não está sendo vigiada e os protegidos têm internet em qualquer Wi-Fi."
            v.cutting -> "Agora: ${v.verdict.why}. ${names(mine)} estão sem internet."
            v.releaseLeftMs > 0 && level == TrustLogic.Level.ESTRANHA -> "Agora: ${v.verdict.why}. Liberação valendo: faltam ${mins(v.releaseLeftMs)} min."
            else -> "Agora: $where. Os protegidos estão com internet."
        }
        val dnsLine = when (v.dns) {
            TrustLogic.Dns.ATIVO -> "ligado ✓"
            TrustLogic.Dns.DESLIGADO -> "desligado nesta rede"
            TrustLogic.Dns.BLOQUEADO -> "esta rede está impedindo"
            null -> "não consegui ler"
        }
        val rows = buildList {
            add("Rede agora" to where)
            if (level == TrustLogic.Level.ESTRANHA) add("Por quê" to v.verdict.why)
            add("Protegidos" to (if (mine.isEmpty()) "nenhum" else names(mine)))
            add("Wi-Fi confiáveis" to (if (v.spots.isEmpty()) "nenhum marcado" else v.spots.joinToString(", ") { it.ssid }))
            if (v.releaseLeftMs > 0) add("Liberação" to "faltam ${mins(v.releaseLeftMs)} min")
            add("DNS privado" to dnsLine)
        }
        val tone = when {
            mine.isEmpty() || !v.watching -> Tone.NEUTRAL
            v.cutting -> Tone.BAD
            else -> Tone.GOOD
        }
        val actions = buildList {
            if (!v.watching && mine.isNotEmpty()) add(onButton())
            if (level == TrustLogic.Level.ESTRANHA && v.now.kind == TrustLogic.Kind.WIFI) add(markButton())
            if (v.cutting) add(releaseButton())
        }
        val dnsNote = TrustLogic.dnsNote(v.dns ?: TrustLogic.Dns.ATIVO)?.let { " $it" } ?: ""
        return Reply(head + dnsNote, ChatCard("Rede confiável", rows, tone), actions)
    }

    /** "Só em primeiro plano": internet só com o app na tela; saiu, corta em 10 s. */
    private fun bgBlock(pkg: String, label: String, a: FirewallAccess): Reply {
        // já está sem internet o tempo todo: dar internet na tela é afrouxar, então pede a digital
        if (a.blocked().any { it.first == pkg }) return Reply(
            "$label já está sem internet o tempo todo. Quer que ele tenha internet só com o app na tela? Como isso devolve um pouco de internet, confirme que é você.",
            null, listOf(ChatAction("Só com o app na tela", ChatAction.Kind.FIREWALL, query = "tobg:$pkg")),
        )
        val already = a.bgOnly().any { it.first == pkg }
        if (!already) a.setBg(pkg)
        val how = if (already) "$label já está assim: " else "Feito ✓ $label agora "
        val text = how + "só usa a internet com o app na tela. Saiu da tela (ou apagou a tela), em 10 s eu corto; voltou, a internet volta na hora. " +
            "As tentativas dele fora da tela caem no chat Firewall."
        return when {
            !a.ready -> Reply(text + " Falta o Android autorizar o Hélio como a VPN do celular (uma vez só).", null, listOf(onButton()))
            !a.usage -> Reply(
                text + " ⚠️ Para eu saber quando ele está na tela, libere o acesso ao uso. Até lá ele fica sem internet o tempo todo (melhor sobrar proteção do que faltar).",
                null, listOf(ChatAction("Liberar acesso ao uso", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.USAGE_ACCESS)),
            )
            else -> Reply(text + " Para devolver: \"liberar ${label.lowercase()} em segundo plano\" (com a digital).", null, listOf(statusButton()))
        }
    }

    /**
     * "Quem gasta internet em segundo plano?": o que cada app gastou hoje com o app fora da tela (contadores do Android)
     * e as tentativas barradas dos apps "só em primeiro plano".
     */
    private fun bgList(a: FirewallAccess): Reply {
        if (!a.usage) return Reply(
            "Para eu ver quanto cada app gasta fora da tela, libere o acesso ao uso. Depois é só perguntar de novo.",
            null, listOf(ChatAction("Liberar acesso ao uso", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.USAGE_ACCESS)),
        )
        val bg = a.bgOnly()
        val day = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        val tries = FwLogic.bgSummary(a.log(), bg.map { it.first }.toSet(), day)
        val used = a.bgData()
        val ignored = a.bgIgnored()
        val rows = buildList {
            used.take(8).forEach { (pkg, label, bytes) ->
                add("📶 $label" to (BgNetLogic.size(bytes) + if (pkg in ignored) " (ignorado)" else ""))
            }
            tries.forEach { (label, n) -> add("🌙 $label" to "barrei $n tentativa(s)") }
        }
        val top = used.firstOrNull()
        val text = when {
            top == null && tries.isEmpty() -> "Hoje nenhum app gastou internet com o app fora da tela. 👌"
            top == null -> "Nenhum app gastou internet escondido hoje. Os \"só com o app na tela\" tentaram e eu barrei."
            else -> "Hoje, fora da tela, quem mais gastou foi ${top.second}: ${BgNetLogic.size(top.third)}." +
                (if (used.size > 1) " Ao todo, ${used.size} apps usaram a internet em segundo plano." else "") +
                " Eu aviso sozinho quando um app passa de 50 MB numa hora ou foge do normal dele."
        }
        val actions = buildList {
            top?.takeIf { it.first !in bg.map { b -> b.first } }?.let { add(ChatAction("Só com o app na tela: ${it.second}", ChatAction.Kind.ASK, query = "travar internet do ${it.second} em segundo plano")) }
            add(ChatAction("O que foi barrado", ChatAction.Kind.ASK, query = "o que o firewall bloqueou"))
        }
        return Reply(text, if (rows.isEmpty()) null else ChatCard("Internet fora da tela, hoje", rows, Tone.NEUTRAL), actions)
    }

    private fun startTotal(a: FirewallAccess): Reply {
        if (a.total) return status(a)
        if (!a.ready) return Reply("O bloqueio geral precisa do firewall autorizado pelo Android (uma vez só).", null, listOf(onButton()))
        return if (a.cutAll()) Reply(
            "Bloqueio geral ligado: todos os apps, menos o Hélio, sem internet agora, por Wi-Fi ou dados móveis. Ligações e SMS continuam. Para voltar: \"encerrar bloqueio geral\" (com a digital).",
            null, listOf(ChatAction("Encerrar bloqueio geral", ChatAction.Kind.FIREWALL, query = "release")),
        ) else Reply("Não consegui ligar o bloqueio geral${a.error?.let { ": $it" } ?: ""}.", null, listOf(onButton()))
    }

    private fun endTotal(a: FirewallAccess): Reply =
        if (!a.total) Reply("O bloqueio geral não está ligado.", null, listOf(statusButton()))
        else Reply(
            "Encerrar o bloqueio geral devolve a internet aos apps (os bloqueados um a um continuam bloqueados). Confirme que é você.",
            null, listOf(ChatAction("Encerrar bloqueio geral", ChatAction.Kind.FIREWALL, query = "release")),
        )

    private val hm get() = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))

    private fun log(a: FirewallAccess): Reply {
        val l = a.log()
        if (l.isEmpty()) return Reply("O firewall ainda não barrou nenhuma tentativa." + if (!a.running) " Ele não está de pé agora." else "", null, listOf(statusButton()))
        val rows = l.takeLast(12).reversed().map { h ->
            val times = if (h.count > 1) " (${h.count}x)" else ""
            "${hm.format(java.util.Date(h.time))} · ${h.label}$times" to (h.host + FwLogic.portName(h.port).let { if (it.isEmpty()) "" else " · $it" })
        }
        val apps = l.map { it.label }.distinct()
        return Reply(
            "${l.sumOf { it.count }} tentativa(s) barrada(s), de ${apps.size} app(s). As mais recentes primeiro.",
            ChatCard("Barrado pelo firewall", rows, Tone.NEUTRAL, limit = 6),
        )
    }

    fun status(a: FirewallAccess): Reply {
        val blocked = a.blocked()
        // pediu ligado, o Android autorizou, mas o portão não está de pé: algo derrubou (outra VPN, configurações, reinício)
        val down = (a.on || a.total) && a.ready && !a.running
        val head = when {
            a.total && a.running -> "🧱 Bloqueio geral ligado: todos os apps, menos o Hélio, sem internet. Ligações e SMS continuam."
            down -> "⚠️ O firewall deveria estar ligado, mas o portão não está de pé (outra VPN assumiu, foi desligado nas configurações ou o celular reiniciou). Os apps bloqueados estão com internet."
            !a.ready && (a.on || blocked.isNotEmpty()) -> "O firewall está escolhido, mas falta o Android autorizar o Hélio como VPN."
            a.running && blocked.isEmpty() && a.bgOnly().isEmpty() -> "Firewall ligado, de prontidão: nenhum app bloqueado. A trava de pânico já pode cortar a internet de todos os apps na hora."
            a.running && blocked.isEmpty() -> "Firewall ligado: ${a.bgOnly().size} app(s) só com internet na tela."
            a.running -> "Firewall ligado: ${blocked.size} app(s) sem internet" + a.bgOnly().size.let { if (it > 0) " e $it só com internet na tela." else "." }
            else -> "O firewall do celular está desligado. Com ele eu corto a internet de um app por vez e, na trava de pânico, de todos de uma vez (sem derrubar ligações e SMS)."
        }
        val last = a.log().lastOrNull()
        val rows = buildList {
            blocked.take(8).forEach { add("🚫 ${it.second}" to "sem internet") }
            if (blocked.size > 8) add("… e mais ${blocked.size - 8}" to "")
            val left = a.countdown()
            a.bgOnly().take(8).forEach { (pkg, label) ->
                add("🌙 $label" to (left[pkg]?.let { "corta em ${secs(it)} s" } ?: "só com o app na tela"))
            }
            a.trusted().takeIf { it.isNotEmpty() }?.let { list ->
                val tv = a.trust()
                add("🏦 Rede confiável" to "${list.size} protegido(s)" + (tv?.let { " · " + if (it.cutting) "sem internet agora" else it.verdict.level.label } ?: ""))
            }
            if (last != null) add("Última tentativa barrada" to "${last.label} → ${last.host}")
            add("Internet do próprio Hélio" to "peça \"conectores do Hélio\"")
        }
        val actions = buildList {
            if (down || !a.running && !a.total) add(onButton())
            if (a.total) add(ChatAction("Encerrar bloqueio geral", ChatAction.Kind.FIREWALL, query = "release"))
            if (last != null) add(ChatAction("O que foi barrado", ChatAction.Kind.ASK, query = "o que o firewall bloqueou"))
            if (a.running || a.on) add(ChatAction("Desligar firewall", ChatAction.Kind.FIREWALL, query = "off", danger = true))
        }
        val how = if (a.running && !a.total) " Para bloquear: \"bloquear internet do instagram\". Para devolver: \"liberar internet do instagram\"." else ""
        return Reply(head + how, ChatCard("Firewall do celular", rows, if (down) Tone.BAD else if (a.running) Tone.GOOD else Tone.NEUTRAL), actions)
    }
}
