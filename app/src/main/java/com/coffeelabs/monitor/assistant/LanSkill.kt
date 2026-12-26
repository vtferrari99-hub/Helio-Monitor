package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.NetProfileLogic.Profile as NetProfile
import com.coffeelabs.monitor.data.LanLogic

/** O que a conversa pode fazer com a rede de casa (o ViewModel liga no Android; o teste usa um falso). */
class LanAccess(
    /** Varre agora (uns 10 s). */
    val scan: () -> LanLogic.View,
    /** Começa a vigiar a rede atual (a varredura de agora vira a lista "de casa"). */
    val watch: () -> LanLogic.View,
    val stopWatch: () -> Unit,
    /** Apelido e/ou "é de casa" pela lista mostrada por último (ref null = todos). Devolve os aparelhos alterados. */
    val update: (ref: String?, nick: String?, known: Boolean?) -> List<LanLogic.Item>,
    val forget: () -> Unit,
    /** Tem permissão de localização (o Android só mostra o nome do Wi-Fi com ela)? */
    val hasLocation: Boolean,
    /** Última lista mostrada (sem varrer de novo). */
    val last: () -> List<LanLogic.Item> = { emptyList() },
    /** Roteador da última varredura: (endereço, marca). */
    val router: () -> Pair<String?, String?> = { null to null },
    val appInstalled: (String) -> Boolean = { false },
    /** Quem entrou e saiu da rede vigiada. */
    val history: () -> List<LanLogic.Event> = { emptyList() },
    /** Estou vigiando a rede? (sem isso, não digo nada sobre quem entrou) */
    val watching: () -> Boolean = { false },
    /** Marca um momento ("left" = saí de casa) e lê quando foi. */
    val mark: (String) -> Unit = {},
    val markAt: (String) -> Long = { 0L },
    /** Por que o nome do Wi-Fi não aparece (null = permissão e localização estão certas). */
    val nameBlocker: () -> String? = { null },
    /** Perfil da rede atual (casa, empresa, visitantes) e como ela está. */
    val netProfile: () -> com.coffeelabs.monitor.data.NetProfileLogic.State = { com.coffeelabs.monitor.data.NetProfileLogic.State(false, "indisponível") },
    /** Marca a rede atual como casa, empresa ou visitantes. */
    val setProfile: (com.coffeelabs.monitor.data.NetProfileLogic.Profile) -> com.coffeelabs.monitor.data.NetProfileLogic.State = { com.coffeelabs.monitor.data.NetProfileLogic.State(false, "indisponível") },
    /** "ficha do roteador": procedência e o que fazer. */
    val routerFile: () -> Pair<com.coffeelabs.monitor.data.RouterPortsLogic.Report, com.coffeelabs.monitor.data.RouterFileLogic.File?> = {
        com.coffeelabs.monitor.data.RouterPortsLogic.Report(false, "indisponível") to null
    },
    /** "portas do roteador": portas abertas nele e as abertas para a internet pelo UPnP (só leitura). */
    val routerPorts: () -> com.coffeelabs.monitor.data.RouterPortsLogic.Report = {
        com.coffeelabs.monitor.data.RouterPortsLogic.Report(false, "indisponível")
    },
    /** 1.84.0: "Raio-Z do meu IP": o que a internet já vê do IP público (conector IP público). */
    val myIp: () -> com.coffeelabs.monitor.data.MyIpLogic.Report = { com.coffeelabs.monitor.data.MyIpLogic.Report(false, "indisponível") },
)

/**
 * Rede de casa: "quem está no meu Wi-Fi?", "quantos aparelhos estão conectados?",
 * "vigiar minha rede", "o 3 é a TV da sala", "todos são de casa", "checar roteador".
 */
object LanSkill {

    const val TOPIC = "Quem está no meu Wi-Fi?"

    private fun has(q: String, vararg w: String) = w.any { it in q }

    private val setCompanyRx = Regex("\\b(?:(?:esta|essa|a|aqui)\\s+(?:rede\\s+)?(?:e|eh|é)\\s+(?:a\\s+)?(?:rede\\s+)?da\\s+(?:minha\\s+)?empresa|(?:ligar|ativar|liga|ativa|usar)\\s+(?:o\\s+)?modo\\s+empresa|marcar\\s+(?:esta\\s+|essa\\s+|a\\s+)?rede\\s+(?:como\\s+)?(?:da\\s+)?empresa|^modo\\s+empresa$)")
    private val setGuestRx = Regex("\\b(?:(?:esta|essa|aqui)\\s+(?:rede\\s+)?(?:e|eh|é)\\s+(?:a\\s+)?(?:rede\\s+)?(?:de|dos)\\s+(?:visitantes|convidados)|marcar\\s+(?:esta\\s+|essa\\s+|a\\s+)?rede\\s+(?:como\\s+)?(?:de\\s+)?(?:visitantes|convidados)|(?:ligar|ativar|usar)\\s+(?:o\\s+)?modo\\s+(?:visitantes|convidados)|^modo\\s+(?:visitantes|convidados)$)")
    private val setHomeRx = Regex("\\b(?:(?:esta|essa)\\s+(?:rede\\s+)?(?:e|eh|é)\\s+(?:a\\s+)?(?:rede\\s+)?(?:de|da\\s+minha)\\s+casa|(?:sair|desligar|tirar|desativar)\\s+(?:do\\s+|o\\s+)?modo\\s+(?:empresa|visitantes|convidados))")
    private val statusRx = Regex("\\b(?:(?:status|como\\s+esta|como\\s+ta|situacao)\\s+(?:d[aeo]\\s+)?(?:a\\s+)?rede\\s+(?:da\\s+empresa|de\\s+visitantes|dos\\s+visitantes)|^(?:a\\s+)?rede\\s+da\\s+empresa$|^(?:a\\s+)?rede\\s+de\\s+visitantes$|perfil\\s+da\\s+rede|qual\\s+o\\s+modo\\s+da\\s+rede|rede\\s+da\\s+empresa\\s+(?:esta|ta)\\s+segura)")
    private val fileRx = Regex("\\b(?:ficha\\s+do\\s+roteador|procedencia\\s+do\\s+roteador|de\\s+onde\\s+e\\s+(?:esse|este|o|meu)\\s+roteador|quem\\s+fabricou\\s+(?:esse|este|o|meu)\\s+roteador|(?:esse|este|o|meu)\\s+roteador\\s+e\\s+(?:confiavel|generico|original|de\\s+marca)|roteador\\s+generico|marca\\s+(?:e\\s+modelo\\s+)?do\\s+roteador|modelo\\s+do\\s+(?:meu\\s+)?roteador)")

    fun isSetCompany(q: String) = setCompanyRx.containsMatchIn(q)
    fun isSetGuest(q: String) = setGuestRx.containsMatchIn(q)
    fun isSetHome(q: String) = setHomeRx.containsMatchIn(q)
    fun isProfileStatus(q: String) = statusRx.containsMatchIn(q)
    fun isRouterFile(q: String) = fileRx.containsMatchIn(q)

    /**
     * 1.84.0: "varredura do meu ip", "meu ip", "ip público", "o que a internet vê de mim", "raio-z do ip",
     * "meu ip está exposto?", "shodan".
     */
    private val ipWord = Regex("\\bips?\\b")
    fun isMyIp(q: String): Boolean {
        if (has(q, "meu ip", "minha ip", "ip publico", "ip do helio", "ip de casa", "ip da casa", "ip da minha casa", "ip do celular", "ip do meu celular", "shodan")) return true
        if (has(q, "internet ve", "internet enxerga", "mundo ve", "visto de fora", "vista de fora") && has(q, "de mim", "da minha casa", "de casa", "do meu", "da minha rede", "meu", "minha")) return true
        return ipWord.containsMatchIn(q) && has(q, "varredura", "varrer", "varre", "verific", "checa", "cheque", "scan", "escane", "exposto", "raio", "analis", "testa")
    }

    fun myIp(a: LanAccess): Reply {
        val r = a.myIp()
        if (!r.ok) {
            val off = r.reason?.contains("conector") == true
            return Reply(r.reason ?: "Não consegui ver o seu IP agora.", null,
                if (off) listOf(ChatAction("Ligar conector IP público", ChatAction.Kind.ASK, query = "ligar conector ip publico")) else emptyList())
        }
        val f = com.coffeelabs.monitor.data.MyIpLogic.findings(r)
        val bad = f.count { it.level == LanLogic.Level.BAD }
        val warn = f.count { it.level == LanLogic.Level.WARN }
        return Reply(
            com.coffeelabs.monitor.data.MyIpLogic.headline(r, f) +
                " Eu não varro o IP nem bato em porta: mostro o que o Shodan já viu nele (varredura semanal dele) e o que o roteador conta.",
            ChatCard("Meu IP · ${r.ip}", f.map { "${icon(it.level)} ${it.text}" to "" }, if (bad > 0) Tone.BAD else if (warn > 0) Tone.NEUTRAL else Tone.GOOD, limit = 8),
            listOfNotNull(
                ChatAction("Portas do roteador", ChatAction.Kind.ASK, query = "portas do roteador").takeIf { r.via == com.coffeelabs.monitor.data.MyIpLogic.Via.WIFI },
                ChatAction("Quem está no meu Wi-Fi?", ChatAction.Kind.ASK, query = "quem está no meu wi-fi?").takeIf { bad > 0 && r.via == com.coffeelabs.monitor.data.MyIpLogic.Via.WIFI },
                ChatAction("Conferir de novo", ChatAction.Kind.ASK, query = "varredura do meu ip"),
            ),
        )
    }

    /** "portas do roteador", "portas abertas para a internet", "upnp", "o que está aberto para a internet?". */
    fun isRouterPorts(q: String) = !has(q, "celular", "aparelho", "telefone") && (
        has(q, "upnp") ||
            (has(q, "porta") && has(q, "roteador", "modem", "para a internet", "pra internet", "para internet", "de fora", "para fora", "pra fora")) ||
            (has(q, "aberto para a internet", "aberta para a internet", "abertos para a internet", "abertas para a internet", "aberto pra internet", "exposto na internet", "exposta na internet", "expostos na internet")))

    fun isRouter(q: String) = has(q, "roteador", "modem") &&
        has(q, "checa", "checar", "cheque", "verific", "segur", "analis", "porta", "upnp", "telnet", "invadid", "protegid", "vulnera", "teste", "testa")

    fun isList(q: String) = !has(q, "bluetooth", "fone", "relogio", "usb", "carro", "github", "dados moveis", "giga", "mega") && (
        (has(q, "aparelho", "dispositivo", "quem esta", "quem ta", "quem mais", "quantos aparelhos", "quantos dispositivos", "quantas pessoas",
            "quantos usuarios", "quantos estao conectados", "quantos tem conectado", "usuarios conectados", "gente conectada", "conectados no", "conectados na") &&
            has(q, "wi-fi", "rede", "roteador", "conectad", "casa", "minha internet", "na internet de casa")) ||
            has(q, "varrer a rede", "varre a rede", "varredura da rede", "escanear a rede", "escaneia a rede", "scan da rede", "mapear a rede",
                "mapa da rede", "minha rede de casa", "rede da casa", "rede de casa", "roubando meu wi-fi", "usando meu wi-fi", "usando minha internet", "roubando minha internet"))

    /** "tem alguém ligado/conectado/usando no wi-fi?" (sem contexto). */
    fun isSomeone(q: String) = !has(q, "bluetooth", "fone", "relogio", "usb", "carro", "github", "carregador", "tomada") &&
        has(q, "alguem", "gente", "mais alguem", "outra pessoa", "outras pessoas", "estranho", "vizinho") &&
        has(q, "ligado", "ligada", "conectado", "conectada", "usando", "pendurado", "dentro", "entrou", "logado") &&
        has(q, "wi-fi", "rede", "internet", "roteador", "casa")

    /** Logo depois de falar do Wi-Fi: "tem alguém ligado nele?", "quem está nele?", "quantos tem nela?". */
    fun isSomeoneHere(q: String) = !has(q, "bluetooth", "fone", "relogio", "usb", "carro", "carregador", "tomada") &&
        (has(q, "alguem", "gente", "quem", "quantos", "quantas", "pessoas", "aparelhos", "dispositivos", "outra pessoa", "vizinho") &&
            has(q, "nele", "nela", "nessa rede", "nesse wi-fi", "ligado", "ligada", "conectado", "conectada", "usando", "pendurado", "entrou"))

    fun isWatch(q: String) = (has(q, "avise", "avisa", "avisar", "alerta", "me fala") && has(q, "alguem", "aparelho novo", "dispositivo novo", "estranho", "vizinho") &&
        has(q, "rede", "wi-fi", "casa", "entrar", "conectar", "entrou")) || has(q, "vigiar", "vigia ", "vigie", "monitorar", "monitore", "monitora ", "cuidar", "cuide", "ficar de olho", "fica de olho", "fique de olho") &&
        has(q, "rede", "wi-fi", "casa", "roteador")

    fun isStop(q: String) = has(q, "parar de vigiar", "pare de vigiar", "para de vigiar", "nao vigiar", "nao vigie", "desliga a vigilancia", "desligar a vigilancia",
        "parar a vigilancia", "parar de monitorar a rede", "pare de monitorar a rede")

    fun isForget(q: String) = has(q, "esquecer os aparelhos", "esquece os aparelhos", "zerar a rede", "zera a rede", "apagar os aparelhos", "esquecer a rede")

    fun isAllKnown(q: String) = has(q, "todos sao de casa", "todos sao meus", "todos de casa", "conheco todos", "sao todos de casa", "todos os aparelhos sao de casa",
        "todos conhecidos", "pode confiar em todos", "sao todos meus")

    private val knownRx = Regex("^(?:eu )?(?:conheco|confio no|confio na) (?:o |a )?(?:aparelho |numero )?(\\d{1,3}(?:\\.\\d{1,3}){3}|\\d{1,3})$")
    private val knownRx2 = Regex("^(?:o |a )?(?:aparelho |numero )?(\\d{1,3}(?:\\.\\d{1,3}){3}|\\d{1,3}) (?:e de casa|e meu|e minha|e conhecido|eu conheco)$")
    private val unknownRx = Regex("^(?:eu )?nao conheco (?:o |a )?(?:aparelho |numero )?(\\d{1,3}(?:\\.\\d{1,3}){3}|\\d{1,3})$")

    private const val REF = "(\\d{1,3}(?:\\.\\d{1,3}){3}|\\d{1,3})"
    private val detailRx = Regex("^(?:(?:quero que |pode |consegue )?(?:voce )?)?(?:o que e|o que eh|o que seria|quem e|qual e|que aparelho e|detalhes?|detalha|identificar|identifica|identifique|investigar|investiga|investigue|mais sobre|informacoes|info|analisar|analisa|analise|verificar|verifica|verifique|conferir|confere|confira|checar|checa|cheque|examinar|examina|examine|procurar|procura|procure|buscar|busca|busque|achar|acha|ache|ficha)(?: d[oa]| sobre)? (?:o |a )?(?:aparelho |numero |dispositivo )?$REF$")
    private val kickRx = Regex("^(?:como )?(?:eu )?(?:posso |consigo |da para |da pra |quero |queria |pode )?(?:tirar|tira|tire|remover|remove|remova|expulsar|expulsa|expulse|bloquear|bloqueia|bloqueie|derrubar|derruba|derrube|desconectar|desconecta|desconecte|banir|bane|chutar)(?: o| a)?(?: aparelho| numero| dispositivo)? $REF(?: da rede| do wi-fi| do wifi| da internet| da minha rede| do meu wi-fi| do meu wifi)?$")
    private val kickWords = arrayOf("tirar", "tira ", "tire ", "remover", "remova", "expulsar", "expulsa", "expulse", "bloquear", "bloqueia", "bloqueie", "derrubar", "derruba", "desconectar", "desconecta", "banir", "chutar",
        "tiro ", "tiramos", "removo", "expulso", "derrubo", "desconecto", "bloqueio o", "bloqueio a", "bloqueio aparelho", "bloqueio alguem")

    /** "como tiro alguém da rede?", "bloquear aparelho estranho do wifi" (sem número). */
    fun isKickGeneric(q: String) = has(q, *kickWords) &&
        has(q, "da rede", "do wi-fi", "da internet", "da minha rede", "do meu wi-fi", "aparelho", "dispositivo", "intruso", "alguem", "desconhecido", "estranho") &&
        !has(q, "bluetooth", "chamada", "ligacao", "telefone", "contato", "app ", "aplicativo", "instalac", "bloqueador", "tela", "helio", "github")

    /** Texto com pontos (para IPs) e sem acentos. */
    fun simple(raw: String): String =
        com.coffeelabs.monitor.util.HelioText.plain(raw)
            .replace(Regex("[!?,;:]+"), " ").replace(Regex("\\s+"), " ").trim().trimEnd('.').trim()

    /** A frase é sobre a rede de casa? */
    fun matches(q: String, raw: String, afterList: Boolean, afterWifi: Boolean = false): Boolean {
        val t = simple(raw)
        val ref = afterList || "aparelho" in t || "dispositivo" in t || Regex("\\d{1,3}(?:\\.\\d{1,3}){3}").containsMatchIn(t)
        val ip = ipIn(t)
        return isMyIp(q) || (ref && (detailRx.matches(t) || kickRx.matches(t))) || isKickGeneric(q) || isSearch(q, t) ||
            isSetCompany(q) || isSetGuest(q) || isSetHome(q) || isProfileStatus(q) || isRouterFile(q) ||
            isRouterPorts(q) || isRouter(q) || isList(q) || isSomeone(q) || ((afterWifi || afterList) && isSomeoneHere(q)) || isWatch(q) || isStop(q) || isForget(q) ||
            isAllKnown(q) || ((afterList || ip) && (knownRx.matches(t) || knownRx2.matches(t) || unknownRx.matches(t))) ||
            (has(q, "apelido", "renome", "chame o", "chama o", "nomeie") && LanLogic.parseNick(t, afterList) != null) ||
            (afterList && LanLogic.parseNick(t, true) != null)
    }

    fun answer(q: String, raw: String, a: LanAccess, afterList: Boolean): Reply {
        if (isMyIp(q)) return myIp(a)
        val t = simple(raw)
        // ---------- vigiar / parar / esquecer ----------
        if (isStop(q)) { a.stopWatch(); return Reply("Parei de vigiar a rede. Seus apelidos ficam guardados; diga \"vigiar minha rede\" para voltar.") }
        if (isForget(q)) { a.forget(); return Reply("Pronto, esqueci os aparelhos desta rede. Na próxima varredura, quem estiver conectado vira a nova lista \"de casa\".") }
        if (isWatch(q)) {
            if (!a.hasLocation) return needLocation()
            val v = a.watch()
            if (!v.ok) return if (!v.canWatch && v.reason == "sem o nome do Wi-Fi") needLocation() else notOnWifi(v)
            return Reply(
                "Pronto, vou vigiar o Wi-Fi ${name(v)}. A cada 30 minutos (e sempre que você conectar nele) eu vejo quem está na rede e te aviso com pop-up se entrar um aparelho que nunca esteve aqui. " +
                    (if (v.firstTime) "Guardei os ${v.items.size} aparelhos de agora como \"de casa\". " else "") +
                    "Tudo fica só no celular.",
                listCard(v), actionsFor(v, a),
            )
        }
        // ---------- apelido / de casa ----------
        if (isAllKnown(q)) {
            val n = a.update(null, null, true).size
            return if (n == 0) Reply("Primeiro me deixa ver a rede: diga \"quem está no meu Wi-Fi?\".")
            else Reply("Combinado: os $n aparelhos da lista são de casa. ✓ Se entrar um novo, eu aviso.")
        }
        // ---------- buscar aparelhos (1.57.0) ----------
        if (isHelp(q)) return help()
        detailRx.find(t)?.let { m ->
            val d = item(a, m.groupValues[1]) ?: return notInList(m.groupValues[1])
            return detail(d)
        }
        if (isNewest(q)) return newest(a)
        if (isUnknownAsk(q, t)) return strangers(a)
        kindAsk(q, t)?.let { return byKind(a, it) }
        findRx.find(t)?.let { m -> find(a, m.groupValues[1])?.let { return it } }
        kickRx.find(t)?.let { m ->
            item(a, m.groupValues[1])
            val d = a.update(m.groupValues[1], null, false).firstOrNull() ?: return notInList(m.groupValues[1])
            return kick(a, d)
        }
        if (isKickGeneric(q)) return kick(a, null)
        unknownRx.find(t)?.let { m ->
            item(a, m.groupValues[1])
            val d = a.update(m.groupValues[1], null, false).firstOrNull() ?: return notInList(m.groupValues[1])
            return kick(a, d)
        }
        (knownRx.find(t) ?: knownRx2.find(t))?.let { m ->
            item(a, m.groupValues[1])
            val d = a.update(m.groupValues[1], null, true).firstOrNull() ?: return notInList(m.groupValues[1])
            return Reply("✓ ${d.display} (${d.ip}) fica como de casa. Quer dar um apelido? Diga \"o ${d.index} é a TV da sala\".")
        }
        LanLogic.parseNick(t, afterList || has(q, "apelido", "renome", "chame o", "chama o", "nomeie"))?.let { (ref, words) ->
            val nick = LanLogic.nickFromRaw(raw, words)
            val d = a.update(ref, nick, true).firstOrNull() ?: return notInList(ref)
            return Reply("✓ ${d.ip} agora se chama \"$nick\" e fica como de casa." +
                if (!a.hasLocation) " Para eu lembrar disso na próxima varredura, permita a localização (é como eu sei o nome do seu Wi-Fi)." else "")
        }
        // ---------- perfil da rede (casa, empresa, visitantes) e ficha do roteador ----------
        if (isSetHome(q)) return profileReply(a.setProfile(com.coffeelabs.monitor.data.NetProfileLogic.Profile.CASA), changed = true)
        if (isSetGuest(q)) return profileReply(a.setProfile(com.coffeelabs.monitor.data.NetProfileLogic.Profile.VISITANTES), changed = true)
        if (isSetCompany(q)) return profileReply(a.setProfile(com.coffeelabs.monitor.data.NetProfileLogic.Profile.EMPRESA), changed = true)
        if (isProfileStatus(q)) return profileReply(a.netProfile(), changed = false)
        if (isRouterFile(q)) return routerFile(a)
        // ---------- portas do roteador ----------
        if (isRouterPorts(q)) return routerPorts(a)
        // ---------- roteador ----------
        if (isRouter(q)) {
            val v = a.scan()
            if (!v.ok) return notOnWifi(v)
            val bad = v.router.count { it.level == LanLogic.Level.BAD }
            val warn = v.router.count { it.level == LanLogic.Level.WARN }
            val head = when {
                bad > 0 -> "🚨 Achei $bad problema(s) sério(s) no roteador."
                warn > 0 -> "⚠️ O roteador está ok, mas tem $warn ponto(s) para melhorar."
                else -> "✓ Roteador sem portas perigosas abertas."
            }
            return Reply(
                "$head Confira também: senha de administrador trocada (não a da etiqueta), Wi-Fi em WPA2 ou WPA3, WPS desligado e atualização do roteador em dia. Eu não tento senhas nem entro no roteador, só olho de fora.",
                ChatCard("Roteador ${v.gateway ?: ""}".trim(), v.router.take(8).map { f -> "${icon(f.level)} ${f.text}" to "" }, if (bad > 0) Tone.BAD else if (warn > 0) Tone.NEUTRAL else Tone.GOOD),
                listOfNotNull(
                    ChatAction("Portas do roteador", ChatAction.Kind.ASK, query = "portas do roteador"),
                    routerAction(a, v.gateway, v.routerBrand),
                    ChatAction("Esse Wi-Fi é seguro?", ChatAction.Kind.ASK, query = "Esse Wi-Fi é seguro?"),
                ),
            )
        }
        // ---------- quem está na rede ----------
        val v = a.scan()
        if (!v.ok) return notOnWifi(v)
        val total = v.items.size
        val fresh = v.newOnes
        val unknown = v.unknownOnes.filter { it.kind != LanLogic.Kind.SELF && it.kind != LanLogic.Kind.ROUTER }
        val routerBad = v.router.count { it.level == LanLogic.Level.BAD || it.level == LanLogic.Level.WARN }
        val text = buildString {
            append("Encontrei $total aparelhos no Wi-Fi ${name(v)}, contando este celular e o roteador.")
            if (fresh.isNotEmpty()) append(" 🆕 ${fresh.size} nunca tinha visto aqui: ${fresh.take(3).joinToString(", ") { it.display }}. Se não for de ninguém da casa, diga \"não conheço o ${fresh.first().index}\".")
            else if (unknown.isNotEmpty() && v.watched) append(" ${unknown.size} ainda não confirmado(s) como de casa.")
            append(" Celular em repouso às vezes não responde, então pode ter um ou dois a mais.")
            if (routerBad > 0) append(" O roteador tem $routerBad ponto(s) de atenção: diga \"checar roteador\".")
            if (!v.watched) append(if (v.canWatch) " Quer que eu vigie esta rede e te avise quando entrar alguém novo?" else " Para eu vigiar a sua casa, preciso do nome do Wi-Fi" + (a.nameBlocker()?.let { ", e $it." } ?: ", mas o Android não me entregou agora. Tente de novo em alguns segundos.") )
            else append(" Para dar apelido: \"o 3 é a TV da sala\".")
            append(" Para investigar um: \"o que é o 6?\". Para tirar: \"tirar o 6 da rede\".")
        }
        return Reply(text, listCard(v), actionsFor(v, a))
    }

    // =====================================================================================
    // Buscar aparelhos na rede (1.57.0): o que acabou de entrar, por tipo, desconhecidos, pelo nome,
    // e as respostas curtas logo depois de um aviso de aparelho novo trazido para a conversa.
    // =====================================================================================

    /** Pedido que o aviso de aparelho novo deixa como assunto: "verifique" roda este pedido com o endereço. */
    const val FOCUS = com.coffeelabs.monitor.brain.AlertTalk.LAN_FOCUS
    /** Assunto do aviso de vários aparelhos novos. */
    const val FOCUS_MANY = com.coffeelabs.monitor.brain.AlertTalk.LAN_MANY

    private val ipRx = Regex("\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b")
    private fun ipIn(t: String) = ipRx.containsMatchIn(t)

    private val notLan = arrayOf("bluetooth", "fone", "relogio", "usb", "carro", "github", "app ", "apps", "aplicativo", "instalad", "chamada", "ligacao")
    private val netWords = arrayOf("rede", "wi-fi", "internet", "roteador")

    /** "comandos da rede", "como procurar aparelhos?": a lista do que dá para pedir. */
    fun isHelp(q: String) = has(q, "comandos da rede", "comandos de rede", "comandos do wi-fi", "comandos da internet", "comandos dos aparelhos", "ajuda da rede", "ajuda com a rede",
        "o que voce faz na rede", "o que voce sabe fazer na rede", "como procurar aparelhos", "como buscar aparelhos", "como achar aparelhos", "como encontrar aparelhos",
        "como ver os aparelhos", "como vejo os aparelhos", "como vejo quem esta", "buscar aparelhos como")

    private val newWords = arrayOf("acabou de entrar", "acabaram de entrar", "acabou de conectar", "acabaram de conectar", "acabou de se conectar", "acabaram de se conectar",
        "entrou agora", "entraram agora", "conectou agora", "ultimo aparelho", "ultimo dispositivo", "ultimo que entrou", "ultimos que entraram", "ultimos aparelhos",
        "aparelho novo", "aparelhos novos", "dispositivo novo", "dispositivos novos", "novo aparelho", "novos aparelhos", "novo dispositivo", "novos dispositivos", "quem e o novo")

    /** "o aparelho que acabou de entrar na minha internet", "último que entrou no wi-fi", "aparelhos novos na rede". */
    fun isNewest(q: String) = !has(q, *notLan) && has(q, *newWords) &&
        has(q, "rede", "wi-fi", "internet", "roteador", "entrou", "entrar", "entraram", "conect") &&
        // período pedido é o histórico ("quem entrou hoje")
        !has(q, "hoje", "ontem", "semana", "madrugada", "historico", "avise", "avisa", "avisar", "alerta")

    private val kindWords = listOf(
        LanLogic.Kind.CAMERA to arrayOf(" camera", " cameras", " camerinha", " webcam"),
        LanLogic.Kind.TV to arrayOf(" tv ", " tvs ", " televis", " chromecast", " fire tv", " smart tv", " roku"),
        LanLogic.Kind.PRINTER to arrayOf(" impressora"),
        LanLogic.Kind.SPEAKER to arrayOf(" alexa", " echo ", " caixa de som", " caixas de som", " assistente de voz", " google home", " nest "),
        LanLogic.Kind.CONSOLE to arrayOf(" videogame", " video game", " playstation", " xbox", " nintendo", " console"),
        LanLogic.Kind.COMPUTER to arrayOf(" computador", " notebook", " pc ", " pcs ", " laptop", " desktop"),
        LanLogic.Kind.APPLE to arrayOf(" iphone", " ipad", " macbook", " aparelho apple", " aparelhos apple", " mac "),
        LanLogic.Kind.SMART_HOME to arrayOf(" lampada", " tomada inteligente", " tomadas inteligentes", " casa inteligente", " smart home", " sensor"),
        LanLogic.Kind.PHONE to arrayOf(" celulares", " smartphone", " telefones"),
        LanLogic.Kind.UNKNOWN to arrayOf(" sem nome"),
    )

    private fun kindIn(s: String): LanLogic.Kind? { val p = " $s "; return kindWords.firstOrNull { (_, w) -> w.any { it in p } }?.first }

    /** "tem câmera na rede?", "quais TVs estão no wi-fi", "procurar impressora na rede", "quantos celulares na rede". */
    fun kindAsk(q: String, t: String = q): LanLogic.Kind? {
        if (ipIn(t) || has(q, *notLan) || !has(q, *netWords)) return null
        if (!has(q, "tem ", "quais", "qual ", "quantos", "quantas", "procur", "busc", "ach", "encontr", "list", "mostr", "exist", "ver ", "veja", "conectad", "ligad", "escondid", "onde")) return null
        return kindIn(q)
    }

    /** "aparelhos desconhecidos na rede", "quem eu não conheço no wi-fi", "tem intruso na rede?". */
    fun isUnknownAsk(q: String, t: String = q) = !ipIn(t) && !Regex("\\b(?:o|a|numero) \\d{1,3}\\b").containsMatchIn(t) && !has(q, *notLan) && !has(q, *kickWords) &&
        has(q, "desconhecid", "estranho", "intruso", "nao sao de casa", "nao e de casa", "nao confirmad", "que eu nao conheco", "que nao conheco", "nao reconheco", "suspeito") &&
        has(q, *netWords) && has(q, "aparelho", "dispositivo", "quem", "quais", "tem ", "lista", "mostr", "procur", "busc", "ach", "algum", "alguem")

    private const val VERB = "(?:procurar|procura|procure|buscar|busca|busque|achar|acha|ache|encontrar|encontra|encontre|localizar|localiza|localize|verificar|verifica|verifique|checar|checa|cheque|examinar|examina|examine|investigar|investiga|investigue)"
    /** "procurar a fire tv na rede", "onde está a TV da sala no wi-fi?". */
    private val findRx = Regex("^(?:(?:quero que |pode |consegue |h[eé]lio )?(?:voce )?)?(?:onde (?:esta|fica|ta) |$VERB (?:o |a |os |as )?)(?:aparelho |dispositivo )?(?:o |a )?(.{2,40}?) (?:na rede(?: de casa)?|no wi-fi|na minha rede|no meu wi-fi|na internet|na minha internet|conectad[oa] na rede|conectad[oa] no wi-fi)$")

    /** Pedido de busca de aparelho (a busca na internet não pega: "procure a fire tv na rede" é aqui). */
    fun isSearch(q: String, t: String = simple(q)) = isHelp(q) || isNewest(q) || isUnknownAsk(q, t) || kindAsk(q, t) != null ||
        findRx.matches(t) || (ipIn(t) && detailRx.matches(t))

    /** É assunto da rede de casa (para "o 3 é a TV da sala" valer na resposta seguinte). */
    fun isTopic(q: String) = isList(q) || isSomeone(q) || isWatch(q) || isRouter(q) || isAllKnown(q) || isSearch(q)

    private val focusNo = Regex("^(?:(?:nao|nao,) )?(?:eu )?(?:nao conheco|nao reconheco|desconheco|nao e de casa|nao e meu|nao e minha|nao e nosso|nao e daqui|nao fui eu|nao foi ninguem(?: daqui| de casa)?|nao sei (?:o que e|quem e)|nunca vi)(?: (?:ele|ela|esse|essa|esse aparelho|isso))?$")
    private val focusYes = Regex("^(?:(?:sim|sim,) )?(?:e de casa|e meu|e minha|e nosso|e nossa|e da casa|fui eu|foi eu|eu conheco|conheco|e conhecido|pode confiar|e de confianca|e daqui)(?: (?:sim|ele|ela|esse|essa))?$")
    private val focusLook = Regex("^(?:(?:quero que |pode |consegue )?(?:voce )?)?(?:o que e|quem e|$VERB|ver|veja|mostra|mostre|abre|abra)(?: (?:esse|este|o|a|essa|esta))? (?:aparelho|dispositivo|novo)(?: novo)?$")

    /**
     * Resposta curta logo depois do aviso de aparelho novo trazido para a conversa (o assunto é [FOCUS] + endereço):
     * "não conheço", "é de casa", "o que é esse aparelho?" valem para ele. Devolve o pedido completo, ou null.
     */
    fun focus(q: String, topic: String?): String? {
        val ip = topic?.takeIf { it.startsWith(FOCUS) }?.removePrefix(FOCUS)?.trim()?.takeIf { ipIn(it) }
        val t = simple(q)
        if (ip == null) return if (topic == FOCUS_MANY && focusLook.matches(t)) FOCUS_MANY else null
        return when {
            focusNo.matches(t) -> "não conheço o aparelho $ip"
            focusYes.matches(t) -> "o aparelho $ip é de casa"
            focusLook.matches(t) -> FOCUS + ip
            else -> null
        }
    }

    /** Acha o aparelho pela lista mostrada por último; endereço que não está nela faz uma varredura (aviso que chegou com o app fechado). */
    private fun item(a: LanAccess, ref: String): LanLogic.Item? =
        LanLogic.findItem(ref, a.last()) ?: if (ipIn(ref)) runCatching { a.scan() }.getOrNull()?.takeIf { it.ok }?.let { LanLogic.findItem(ref, it.items) } else null

    private fun others(v: LanLogic.View) = v.items.filter { it.kind != LanLogic.Kind.SELF && it.kind != LanLogic.Kind.ROUTER }

    private val hourFmt get() = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR"))

    /** "o aparelho que acabou de entrar": o novo de agora, senão o último que entrou na vigia, senão o mais recente que conheço. */
    private fun newest(a: LanAccess, now: Long = System.currentTimeMillis()): Reply {
        val v = a.scan()
        if (!v.ok) return notOnWifi(v)
        val fresh = v.newOnes
        if (fresh.size > 1) return found(v, fresh, "🆕 ${fresh.size} aparelhos acabaram de aparecer no Wi-Fi ${name(v)}, nunca tinham estado aqui. Toque num para ver a ficha; se não for de ninguém da casa, diga \"não conheço o\" e o número.", a)
        fresh.firstOrNull()?.let { return detail(it, "🆕 Acabou de entrar: ${it.kind.emoji} ${it.display} (${it.ip}), nunca tinha estado no Wi-Fi ${name(v)}.", v.network) }
        val list = others(v)
        val ev = runCatching { a.history() }.getOrDefault(emptyList()).filter { it.joined && now - it.time < 6 * 3600_000L }.maxByOrNull { it.time }
        ev?.let { e ->
            list.firstOrNull { it.id == e.id || it.ip == e.ip }?.let { d ->
                return detail(d, "O último que entrou foi ${d.kind.emoji} ${d.display} (${d.ip}), por volta das ${hourFmt.format(java.util.Date(e.time))}" +
                    (if (e.isNew) ", e foi a primeira vez dele nesta rede 🆕." else ". Ele já tinha estado aqui antes."), v.network)
            }
        }
        if (list.isEmpty()) return Reply("No Wi-Fi ${name(v)} só achei este celular e o roteador agora.", listCard(v), actionsFor(v, a))
        if (v.firstTime || list.all { it.first == list.first().first }) return Reply(
            "É a primeira vez que eu olho o Wi-Fi ${name(v)}, então ainda não sei quem é novo: todos de agora viram a lista de base." +
                (if (!v.watched) " Diga \"vigiar minha rede\" e, daqui em diante, eu aviso e guardo a hora de quem entrar." else ""),
            listCard(v), actionsFor(v, a),
        )
        val d = list.maxByOrNull { it.first }!!
        return detail(d, "O mais recente que eu conheço nesta rede é ${d.kind.emoji} ${d.display} (${d.ip}), visto pela 1ª vez em ${dateFmt.format(java.util.Date(d.first))}." +
            (if (!v.watched) " A vigia desta rede está desligada, então não tenho a hora exata de quem entra." else ""), v.network)
    }

    /** Cartão com alguns aparelhos e um botão de ficha para cada (pelo endereço, vale fora da lista). */
    private fun found(v: LanLogic.View, hits: List<LanLogic.Item>, text: String, a: LanAccess, title: String? = null): Reply = Reply(
        text,
        ChatCard(title ?: "No Wi-Fi ${v.network ?: ""}".trim(), hits.map { i -> "${i.index}. ${i.kind.emoji} ${i.display}" to (if (i.isNew) "🆕 ${i.ip}" else if (!i.known) "❔ ${i.ip}" else i.ip) },
            if (hits.any { it.isNew }) Tone.BAD else Tone.NEUTRAL, limit = 8),
        hits.take(3).map { ChatAction("Ficha: ${it.display.take(18)}", ChatAction.Kind.ASK, query = FOCUS + it.ip) } +
            ChatAction("Quem está no Wi-Fi?", ChatAction.Kind.ASK, query = "quem está no meu wi-fi?"),
    )

    /** "aparelhos desconhecidos": quem ainda não foi confirmado como de casa. */
    private fun strangers(a: LanAccess): Reply {
        val v = a.scan()
        if (!v.ok) return notOnWifi(v)
        val hits = others(v).filter { !it.known }
        if (hits.isEmpty()) return Reply(
            if (v.watched) "✓ Todos os aparelhos no Wi-Fi ${name(v)} já são de casa (${others(v).size} além deste celular e do roteador)."
            else "Ainda não tenho a lista de casa do Wi-Fi ${name(v)}: na primeira olhada, todos de agora viram a base. Diga \"vigiar minha rede\" que, daqui em diante, quem for novo aparece aqui.",
            listCard(v), actionsFor(v, a),
        )
        return found(v, hits, "❔ ${hits.size} aparelho(s) no Wi-Fi ${name(v)} ainda não foram confirmados como de casa. Veja a ficha de cada um; se reconhecer, diga \"o\" e o número \"é de casa\", senão \"não conheço o\" e o número.", a, "Ainda não são de casa")
    }

    private fun plural(k: LanLogic.Kind, n: Int) = when (k) {
        LanLogic.Kind.CAMERA -> if (n == 1) "câmera" else "câmeras"
        LanLogic.Kind.TV -> if (n == 1) "TV" else "TVs"
        LanLogic.Kind.PRINTER -> if (n == 1) "impressora" else "impressoras"
        LanLogic.Kind.SPEAKER -> if (n == 1) "caixa de som ou assistente" else "caixas de som ou assistentes"
        LanLogic.Kind.CONSOLE -> if (n == 1) "videogame" else "videogames"
        LanLogic.Kind.COMPUTER -> if (n == 1) "computador" else "computadores"
        LanLogic.Kind.APPLE -> if (n == 1) "aparelho Apple" else "aparelhos Apple"
        LanLogic.Kind.SMART_HOME -> if (n == 1) "aparelho de casa inteligente" else "aparelhos de casa inteligente"
        LanLogic.Kind.PHONE -> if (n == 1) "outro celular" else "outros celulares"
        else -> if (n == 1) "aparelho sem nome" else "aparelhos sem nome"
    }

    /** "tem câmera na rede?": só os aparelhos daquele tipo. */
    private fun byKind(a: LanAccess, k: LanLogic.Kind): Reply {
        val v = a.scan()
        if (!v.ok) return notOnWifi(v)
        val hits = others(v).filter { it.kind == k }
        val blind = others(v).count { it.kind == LanLogic.Kind.UNKNOWN }
        val camTip = " Em casa alugada ou hotel, câmera que ninguém avisou é sinal de alerta: veja para onde ela aponta e fale com o responsável. Câmera também pede senha própria (não a de fábrica)."
        if (hits.isEmpty()) return Reply(
            "Nenhum(a) ${plural(k, 1)} respondeu no Wi-Fi ${name(v)} agora." +
                (if (blind > 0 && k != LanLogic.Kind.UNKNOWN) " Aparelho desligado, em outra rede (a de visitantes, por exemplo) ou que não diz o que é não aparece como ${plural(k, 1)}: tem $blind sem nome, vale ver a ficha deles." else "") +
                (if (k == LanLogic.Kind.CAMERA) camTip else ""),
            null,
            listOfNotNull(
                if (blind > 0 && k != LanLogic.Kind.UNKNOWN) ChatAction("Aparelhos sem nome", ChatAction.Kind.ASK, query = "quais aparelhos sem nome estão na rede") else null,
                ChatAction("Quem está no Wi-Fi?", ChatAction.Kind.ASK, query = "quem está no meu wi-fi?"),
            ),
        )
        return found(v, hits, "Achei ${hits.size} ${plural(k, hits.size)} no Wi-Fi ${name(v)}." + (if (k == LanLogic.Kind.CAMERA) camTip else ""), a,
            plural(k, hits.size).replaceFirstChar { it.uppercase() } + " na rede")
    }

    /** "procurar a fire tv na rede": pelo nome, apelido ou marca; número/endereço vira a ficha; tipo vira a busca por tipo. */
    private fun find(a: LanAccess, target: String): Reply? {
        val tg = target.trim().removePrefix("o ").removePrefix("a ").trim()
        if (ipIn(tg) || tg.toIntOrNull() != null) return item(a, tg)?.let { detail(it) } ?: notInList(tg)
        kindIn(tg)?.let { return byKind(a, it) }
        if (tg in setOf("aparelhos", "dispositivos", "todos", "todos os aparelhos", "tudo", "os aparelhos", "aparelhos conectados", "quem esta")) return null
        if (has(tg, "novo", "acabou de entrar", "entrou")) return newest(a)
        val v = a.scan()
        if (!v.ok) return notOnWifi(v)
        fun norm(s: String?) = s?.let { simple(it).replace("-", " ") } ?: ""
        val want = norm(tg)
        val hits = others(v).filter { i -> listOf(i.display, i.name, i.nick, i.hint, LanLogic.pretty(i.name)).any { norm(it).contains(want) } }
        return when {
            hits.size == 1 -> detail(hits.first(), "Achei: ${hits.first().kind.emoji} ${hits.first().display} (${hits.first().ip}).", v.network)
            hits.size > 1 -> found(v, hits, "Achei ${hits.size} aparelhos com \"$tg\" no Wi-Fi ${name(v)}.", a)
            else -> Reply(
                "Não achei \"$tg\" no Wi-Fi ${name(v)} agora. Pode estar desligado, em repouso ou com outro nome na rede: veja a lista e, quando achar, dê um apelido (\"o 5 é $tg\").",
                listCard(v), actionsFor(v, a),
            )
        }
    }

    /** "comandos da rede": o que dá para pedir sobre os aparelhos. */
    private fun help() = Reply(
        "Na rede eu só olho de dentro, sem entrar em nenhum aparelho e sem tentar senha. Dá para pedir assim:",
        ChatCard("Buscar aparelhos na rede", listOf(
            "\"quem está no meu Wi-Fi?\"" to "todos, com número",
            "\"o aparelho que acabou de entrar\"" to "o último que entrou",
            "\"aparelhos desconhecidos na rede\"" to "quem não é de casa",
            "\"tem câmera na rede?\"" to "câmera, TV, impressora, Alexa, videogame, computador, celulares",
            "\"procurar a Fire TV na rede\"" to "pelo nome ou apelido",
            "\"o que é o 6?\" ou \"o que é o 192.168.1.20?\"" to "a ficha",
            "\"o 6 é de casa\" · \"não conheço o 6\"" to "marcar",
            "\"o 6 é a TV da sala\"" to "apelido",
            "\"quem entrou hoje?\"" to "histórico",
            "\"vigiar minha rede\"" to "aviso de aparelho novo",
            "\"checar roteador\" · \"portas do roteador\"" to "o roteador",
            "\"tirar o 6 da rede\"" to "como bloquear",
        ), Tone.NEUTRAL, stacked = true),
        listOf(
            ChatAction("Quem está no Wi-Fi?", ChatAction.Kind.ASK, query = "quem está no meu wi-fi?"),
            ChatAction("O que acabou de entrar", ChatAction.Kind.ASK, query = "o aparelho que acabou de entrar na rede"),
            ChatAction("Desconhecidos", ChatAction.Kind.ASK, query = "aparelhos desconhecidos na rede"),
            ChatAction("Câmeras na rede", ChatAction.Kind.ASK, query = "tem câmera na rede?"),
        ),
    )

    private fun name(v: LanLogic.View) = v.network?.let { "\"$it\"" } ?: "atual"

    private fun icon(l: LanLogic.Level) = when (l) { LanLogic.Level.BAD -> "🚨"; LanLogic.Level.WARN -> "⚠️"; LanLogic.Level.INFO -> "ℹ️"; LanLogic.Level.GOOD -> "✓" }

    /** Todos os aparelhos; mostra 8 e expande com "Ver todos". */
    private fun listCard(v: LanLogic.View) = ChatCard(
        (if (v.network != null) "Rede ${v.network}" else "Rede") + ": ${v.items.size} aparelhos",
        v.items.map { i -> "${i.index}. ${i.kind.emoji} ${i.display}" to (if (i.isNew) "🆕 ${i.ip}" else i.ip) },
        if (v.newOnes.isNotEmpty()) Tone.BAD else Tone.NEUTRAL,
        limit = 8,
    )

    private val dateFmt get() = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))

    /** "O que é o 6?": tudo o que deu para ver do aparelho, e como descobrir o que é. */
    private fun detail(d: LanLogic.Item, intro: String? = null, network: String? = null): Reply {
        val rows = buildList {
            add("Tipo" to "${d.kind.emoji} ${d.kind.label}")
            add("Endereço" to d.ip)
            d.nick?.let { add("Apelido" to it) }
            d.name?.let { add("Nome que ele anuncia" to it) }
            d.hint?.let { add("Página/marca" to it.take(40)) }
            d.ports.sorted().forEach { add(LanLogic.portMeaning(it) to "aberta") }
            d.services.map { LanLogic.serviceMeaning(it) }.distinct().forEach { add(it to "anuncia") }
            if (d.first > 0) add("Visto pela 1ª vez" to dateFmt.format(java.util.Date(d.first)))
            add("De casa?" to if (d.known) "sim ✓" else "não confirmado")
        }
        val guess = when (d.kind) {
            LanLogic.Kind.UNKNOWN -> "Ele não diz o nome nem abre portas que eu reconheça. Costuma ser lâmpada ou tomada inteligente, aparelho da operadora, celular em repouso ou smartwatch."
            LanLogic.Kind.SELF -> "É este celular."
            else -> "Pelo que ele mostra, parece ${d.kind.label.lowercase()}."
        } + (LanLogic.brandNote(d.name)?.let { " $it" } ?: "")
        val web = d.ports.firstOrNull { it == 80 || it == 8080 || it == 5000 }
        return Reply(
            (intro?.let { "$it " } ?: "") + "$guess Para ter certeza: desligue (ou tire da tomada) o aparelho que você suspeita e me peça a lista de novo. Se o ${d.ip} sumir, é ele." +
                (if (web != null) " Ele tem página própria: abrindo, costuma aparecer a marca." else ""),
            // 1.57.0: a ficha vem como folha de relatório (o mesmo desenho do PDF), dentro da conversa; as linhas ficam para leitor de tela e testes
            ChatCard("Aparelho ${d.index}: ${d.display}", rows, if (d.known) Tone.NEUTRAL else Tone.BAD,
                sheet = Sheet(com.coffeelabs.monitor.data.DeviceSheet.lines(d, network, intro, guess, System.currentTimeMillis()), com.coffeelabs.monitor.data.DeviceSheet.FOOTER)),
            listOfNotNull(
                // pelo endereço: vale mesmo fora da lista (aviso trazido para a conversa, busca por nome)
                ChatAction("É de casa", ChatAction.Kind.ASK, query = "o aparelho ${d.ip} é de casa"),
                ChatAction("Não conheço", ChatAction.Kind.ASK, query = "não conheço o aparelho ${d.ip}"),
                web?.let { ChatAction("Abrir página dele", ChatAction.Kind.LINK, url = if (it == 80) "http://${d.ip}" else "http://${d.ip}:$it") },
                ChatAction("Tirar da rede", ChatAction.Kind.ASK, query = "tirar o ${d.ip} da rede"),
            ),
        )
    }

    /** Resposta do perfil da rede: o que ficou valendo e o que o Hélio vigia. */
    private fun profileReply(st: com.coffeelabs.monitor.data.NetProfileLogic.State, changed: Boolean): Reply {
        if (!st.ok) return Reply("Não consegui ler a rede: ${st.reason ?: "erro"}. Conecte no Wi-Fi e tente de novo.", failed = true)
        val line = com.coffeelabs.monitor.data.NetProfileLogic.statusLine(st.profile, st.network, st.learningLeft, st.devices, st.newToday)
        val extra = when {
            !changed -> ""
            st.profile == NetProfile.EMPRESA -> " Nos próximos ${com.coffeelabs.monitor.data.NetProfileLogic.LEARN_DAYS} dias eu aprendo o normal dela. Depois aviso de: aparelho novo (vermelho se for fora do expediente, antes das 7 h, depois das 20 h ou no fim de semana), aparelho com porta perigosa aberta, porta nova aberta para a internet e roteador trocado. Aqui eu varro até 1.022 endereços. Só observo: não entro em nenhum aparelho." +
                " Vale ter uma política interna avisando que a rede é monitorada (LGPD)."
            st.profile == NetProfile.VISITANTES -> " A cada vigia eu confiro se os visitantes se enxergam e se alcançam a rede interna da empresa (para isso, marque antes a rede interna como empresa)."
            else -> " Volto a avisar de aparelho novo como em casa."
        }
        val tone: (List<LanLogic.Finding>) -> Tone = { f -> when { f.any { it.level == LanLogic.Level.BAD } -> Tone.BAD; f.any { it.level == LanLogic.Level.WARN } -> Tone.NEUTRAL; else -> Tone.GOOD } }
        val cards = buildList {
            if (st.guest.isNotEmpty()) add(ChatCard("Rede de visitantes", st.guest.map { "${icon(it.level)} ${it.text}" to "" }, tone(st.guest)))
            if (st.risky.isNotEmpty() && st.profile != NetProfile.VISITANTES)
                add(ChatCard("Portas perigosas abertas", st.risky.map { (who, ports) -> "⚠️ $who" to com.coffeelabs.monitor.data.NetProfileLogic.describePorts(ports) }, Tone.BAD, limit = 6, stacked = true))
        }
        return Reply(
            line + extra, cards.firstOrNull(),
            listOfNotNull(
                ChatAction("Ficha do roteador", ChatAction.Kind.ASK, query = "ficha do roteador"),
                ChatAction("Portas do roteador", ChatAction.Kind.ASK, query = "portas do roteador"),
                if (st.profile == NetProfile.EMPRESA) ChatAction("Quem está na rede?", ChatAction.Kind.ASK, query = "quem está no meu Wi-Fi?") else null,
            ),
            cards = cards.drop(1),
        )
    }

    /** "ficha do roteador": quem ele é, se dá para confiar e o que fazer. */
    private fun routerFile(a: LanAccess): Reply {
        val (r, file) = a.routerFile()
        if (!r.ok || file == null) return Reply("Não consegui olhar o roteador: ${r.reason ?: "erro"}. Conecte no Wi-Fi e tente de novo.", failed = true)
        val worst = file.findings.maxOfOrNull { it.level.ordinal } ?: 0
        val tone = when { worst >= LanLogic.Level.BAD.ordinal -> Tone.BAD; worst >= LanLogic.Level.WARN.ordinal -> Tone.NEUTRAL; else -> Tone.GOOD }
        val rows = file.findings.map { x ->
            val cut = x.text.indexOf(": ").takeIf { it in 1..60 }
            if (cut != null) "${icon(x.level)} ${x.text.substring(0, cut)}" to x.text.substring(cut + 2) else "${icon(x.level)} ${x.text}" to ""
        }
        val head = when (file.origin) {
            com.coffeelabs.monitor.data.RouterFileLogic.Origin.CONHECIDO -> "Ficha do roteador: ${file.name}, ${file.origin.label}."
            com.coffeelabs.monitor.data.RouterFileLogic.Origin.GENERICO -> "⚠️ Ficha do roteador: ${file.name}, genérico (sem marca de verdade)."
            com.coffeelabs.monitor.data.RouterFileLogic.Origin.DESCONHECIDO -> "⚠️ Ficha do roteador: ele não diz quem fabricou."
        }
        return Reply(
            "$head Li só o que ele mostra para a rede (UPnP e a primeira página): não entrei, não tentei senha e não testei ataque.",
            ChatCard("Roteador ${r.gateway ?: ""}".trim(), rows, tone, limit = 8, stacked = true),
            listOf(
                ChatAction("Portas do roteador", ChatAction.Kind.ASK, query = "portas do roteador"),
                ChatAction("Checar roteador", ChatAction.Kind.ASK, query = "checar roteador"),
            ),
            cards = listOf(ChatCard("O que fazer", file.checklist.map { it to "" }, Tone.NEUTRAL)),
        )
    }

    /** "portas do roteador": o que está aberto no roteador e o que os aparelhos abriram para a internet. */
    private fun routerPorts(a: LanAccess): Reply {
        val r = a.routerPorts()
        if (!r.ok) return Reply("Não consegui olhar as portas do roteador: ${r.reason ?: "erro"}. Conecte no Wi-Fi de casa e tente de novo.", failed = true)
        val names = a.last().associate { it.ip to it.display }
        val f = com.coffeelabs.monitor.data.RouterPortsLogic.findings(r, names)
        val worst = f.maxOfOrNull { it.level.ordinal } ?: 0
        val tone = when { worst >= LanLogic.Level.BAD.ordinal -> Tone.BAD; worst >= LanLogic.Level.WARN.ordinal -> Tone.NEUTRAL; else -> Tone.GOOD }
        // cada achado em dois andares: o título curto em cima, a explicação embaixo
        val rows = f.map { x ->
            val cut = x.text.indexOf(": ").takeIf { it in 1..60 }
            if (cut != null) "${icon(x.level)} ${x.text.substring(0, cut)}" to x.text.substring(cut + 2)
            else "${icon(x.level)} ${x.text}" to ""
        }
        val (gw, brand) = a.router()
        return Reply(
            com.coffeelabs.monitor.data.RouterPortsLogic.headline(r, f) +
                " Olhei de dentro de casa, só batendo nas portas e lendo a lista do UPnP: não entro no roteador, não tento senha e não mudo nada." +
                " Portas abertas à mão na página do roteador (redirecionamento) não aparecem na lista do UPnP.",
            ChatCard("Portas do roteador ${r.gateway ?: ""}".trim(), rows, tone, limit = 8, stacked = true),
            listOfNotNull(
                ChatAction("Checar roteador", ChatAction.Kind.ASK, query = "checar roteador"),
                routerAction(a, r.gateway ?: gw, brand),
                ChatAction("Quem está no meu Wi-Fi?", ChatAction.Kind.ASK, query = "quem está no meu Wi-Fi?"),
            ),
        )
    }

    /** Tirar da rede: o Android não deixa app nenhum fazer isso; o caminho é o roteador (ou trocar a senha). */
    private fun kick(a: LanAccess, d: LanLogic.Item?): Reply {
        val (gw, brand) = a.router()
        val deco = brand == "TP-Link Deco"
        val who = d?.let { "${it.kind.emoji} ${it.display} (${it.ip})" }
        val steps = buildList {
            if (deco) add("1. Abra o app Deco → Clientes → toque no aparelho${d?.let { " com o endereço ${it.ip}" } ?: ""} → Bloquear." to "")
            else add("1. Abra a página do roteador${brand?.let { " ($it)" } ?: ""} → Dispositivos conectados (ou Controle de acesso) → bloqueie${d?.let { " o endereço ${it.ip}" } ?: " o aparelho"}." to "")
            add("2. Para derrubar todos os estranhos de uma vez: troque a senha do Wi-Fi. Os aparelhos da casa vão precisar da senha nova." to "")
            add("3. Use WPA2/WPA3 e desligue o WPS no roteador, para não entrarem de novo." to "")
            add("4. Visitas e aparelhos inteligentes: rede de convidados, separada da sua." to "")
        }
        val decoApp = "com.tplink.tpm5"
        return Reply(
            (if (who != null) "Anotei: $who não é de casa. " else "") +
                "Eu não consigo tirar um aparelho do Wi-Fi sozinho: o Android não deixa nenhum app fazer isso, só o roteador decide quem entra. " +
                "Antes de bloquear, confira se não é algo da casa (câmera, lâmpada, TV, caixa de som)" + (d?.let { ": diga \"o que é o ${it.index}?\"." } ?: ".") +
                (if (deco) " Seu roteador parece ser um TP-Link Deco." + (if (d != null && a.appInstalled(decoApp)) " Posso fazer por você: toque em \"Bloquear no Deco\", confirme com a digital e eu abro o app, acho o aparelho pelo endereço ${d.ip} (confiro antes de tocar) e bloqueio." else "") else ""),
            ChatCard("Como tirar da rede", steps, Tone.NEUTRAL),
            listOfNotNull(
                // Hélio Toque: abre o Deco, acha o aparelho pelo endereço e toca em Bloquear (com a sua digital antes)
                if (deco && d != null && a.appInstalled(decoApp)) ChatAction("🔒 Bloquear no Deco", ChatAction.Kind.TOUCH,
                    query = "DECO_BLOCK|${d.ip}|${(d.nick ?: d.name ?: "").replace("|", " ")}", danger = true) else null,
                if (deco && a.appInstalled(decoApp)) ChatAction("Abrir app Deco", ChatAction.Kind.OPEN_APP, pkg = decoApp)
                else if (deco) ChatAction("Baixar app Deco", ChatAction.Kind.LINK, url = "https://play.google.com/store/apps/details?id=$decoApp") else null,
                if (deco) null else routerAction(a, gw, brand),
                d?.let { ChatAction("O que é o ${it.index}?", ChatAction.Kind.ASK, query = "o que é o ${it.index}") },
                ChatAction("Checar roteador", ChatAction.Kind.ASK, query = "checar roteador"),
            ),
        )
    }

    private const val DECO_APP = "com.tplink.tpm5"

    /** "Abrir roteador": no Deco é o app (ele não tem página web de administração); nos outros, a página. */
    private fun routerAction(a: LanAccess, gateway: String?, brand: String?): ChatAction? = when {
        brand == "TP-Link Deco" && a.appInstalled(DECO_APP) -> ChatAction("Abrir app Deco", ChatAction.Kind.OPEN_APP, pkg = DECO_APP)
        brand == "TP-Link Deco" -> ChatAction("Baixar app Deco", ChatAction.Kind.LINK, url = "https://play.google.com/store/apps/details?id=$DECO_APP")
        gateway != null -> ChatAction("Abrir roteador", ChatAction.Kind.LINK, url = "http://$gateway")
        else -> null
    }

    private fun actionsFor(v: LanLogic.View, a: LanAccess): List<ChatAction> = buildList {
        if (!v.watched && v.canWatch) add(ChatAction("Vigiar esta rede", ChatAction.Kind.ASK, query = "vigiar minha rede"))
        if (!v.canWatch) add(ChatAction("Permitir localização", ChatAction.Kind.LOCATION))
        if (v.unknownOnes.any { it.kind != LanLogic.Kind.SELF && it.kind != LanLogic.Kind.ROUTER } && v.watched)
            add(ChatAction("Todos são de casa", ChatAction.Kind.ASK, query = "todos são de casa"))
        add(ChatAction("Checar roteador", ChatAction.Kind.ASK, query = "checar roteador"))
        routerAction(a, v.gateway, v.routerBrand)?.let { add(it) }
    }

    private fun needLocation() = Reply(
        "Para eu reconhecer a sua casa, preciso saber o nome do Wi-Fi, e o Android só mostra ele com a permissão de localização (eu não guardo onde você está). Toque em Permitir e me peça de novo.",
        null, listOf(ChatAction("Permitir localização", ChatAction.Kind.LOCATION)),
    )

    private fun notOnWifi(v: LanLogic.View) = Reply(
        "Não consegui ver a rede: ${v.reason ?: "erro desconhecido"}. Conecte no Wi-Fi de casa e me peça de novo.",
        null, listOf(ChatAction("Abrir Wi-Fi", ChatAction.Kind.ASK, query = "abrir wifi")),
    )

    private fun notInList(ref: String) = Reply(
        "Não achei o aparelho \"$ref\" na última lista. Diga \"quem está no meu Wi-Fi?\" e use o número que aparece do lado do nome.",
        null, listOf(ChatAction("Quem está no meu Wi-Fi?", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?")),
    )
}
