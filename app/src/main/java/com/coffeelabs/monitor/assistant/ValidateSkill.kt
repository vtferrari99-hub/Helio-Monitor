package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.ApiScanLogic
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.BgNetLogic
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.Finding
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.Stores
import com.coffeelabs.monitor.data.XRayLogic

/** O que o Hélio lê para validar um app. Tudo no celular. */
class ValidateAccess(
    /** Kits e endereços no código do app (lê o APK instalado; null = não deu para ler). */
    val scan: (pkg: String) -> ApiScanLogic.Result?,
    /** Gasto fora da tela nos últimos 7 dias: (dia yyyyMMdd, bytes), do mais antigo a hoje. */
    val week: (pkg: String) -> List<Pair<Int, Long>>,
    /** O app está "só com o app na tela"? */
    val bgOnly: (pkg: String) -> Boolean,
    /** Achados de segurança do app (acessos especiais etc.). */
    val findings: (pkg: String) -> List<Finding>,
    /** Raio-X de rede atual (em andamento ou o último). */
    val xray: () -> XRayLogic.Run?,
    /** Começa o raio-X: devolve a fala da resposta. */
    val startXray: (pkg: String, label: String) -> Reply,
    /** Para o raio-X em andamento (null = não havia). */
    val stopXray: () -> XRayLogic.Run?,
    val hasUsage: Boolean = true,
)

/**
 * "valide o app instagram": ficha completa em 4 blocos (quem é, acessos ligados, APIs dentro dele, chamadas em
 * segundo plano) e o raio-X de rede de 30 min ("raio-x de rede do instagram", "parar raio-x", "resultado do raio-x").
 */
object ValidateSkill {
    const val TOPIC = "validar"

    private const val Z = "^(?:h[eé]lio )?(?:por favor )?(?:pode |quero |queria |consegue )?(?:me )?"
    private const val APP = "(?:o |a |do |da |de |no |na |esse |essa )?(?:app |aplicativo )?(?:do |da )?"
    private val validateRx = Regex(
        "$Z(?:valide|valida|validar|validacao|validacao completa|faz a validacao|faca a validacao|fazer a validacao|ficha completa|validar completo|valida completo)" +
            "(?: (?:d[oa]|de))? $APP(.+?)(?: (?:pra mim|para mim|por favor|h[eé]lio|agora|completo|completa))*$",
    )
    private const val XR = "raio[ -]?x de rede"
    private val startRx = Regex("$Z(?:faz |faca |fazer |iniciar |inicia |inicie |comecar |comeca |comece |ligar |liga |ligue |rodar |roda |rode )?(?:o |um )?$XR (?:d[oa] |no |na |em )?(?:app |aplicativo )?(.+)$")
    private val stopRx = Regex("$Z(?:parar|para|pare|encerrar|encerra|encerre|cancelar|cancela|cancele|desligar|desliga|terminar|termina) (?:o )?(?:$XR|raio[ -]?x)(?: .*)?$")
    private val stateRx = Regex("$Z(?:resultado|status|andamento|como (?:esta|ta|anda)|e o|cade o|ver o)(?: d[oa])? (?:o )?(?:$XR|raio[ -]?x)(?: .*)?$|^(?:h[eé]lio )?$XR$")

    fun norm(s: String): String =
        com.coffeelabs.monitor.util.HelioText.plain(s)
            .replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    enum class Kind { VALIDATE, XRAY_START, XRAY_STOP, XRAY_STATE }
    data class Ask(val kind: Kind, val name: String = "")

    /** O que a frase pede. null = não é comigo. */
    fun parse(raw: String): Ask? {
        val q = norm(raw)
        if (stopRx.matches(q)) return Ask(Kind.XRAY_STOP)
        if (stateRx.matches(q)) return Ask(Kind.XRAY_STATE)
        startRx.matchEntire(q)?.let { m -> return Ask(Kind.XRAY_START, m.groupValues[1].trim()) }
        validateRx.matchEntire(q)?.let { m -> m.groupValues[1].trim().takeIf { it.isNotEmpty() && it.split(' ').size <= 4 }?.let { return Ask(Kind.VALIDATE, it) } }
        return null
    }

    private fun find(name: String, apps: List<AppEntry>): AppEntry? =
        AppCheckSkill.resolve(AppCheckSkill.Ask(name, strict = false, saysApp = true), apps)

    fun answer(raw: String, c: AssistantContext, v: ValidateAccess): Reply? {
        val a = parse(raw) ?: return null
        return when (a.kind) {
            Kind.XRAY_STOP -> v.stopXray()?.let { result(it, stopped = true) } ?: Reply("Não tem raio-X de rede rodando agora.")
            Kind.XRAY_STATE -> v.xray()?.let { if (it.done) result(it) else running(it, System.currentTimeMillis()) }
                ?: Reply("Ainda não fiz nenhum raio-X de rede. Exemplo: \"raio-x de rede do instagram\".")
            Kind.XRAY_START, Kind.VALIDATE -> {
                val app = find(a.name, runCatching { c.apps() }.getOrDefault(emptyList()))
                    ?: return if (a.kind == Kind.VALIDATE) Reply("Não achei \"${a.name}\" instalado. Diga o nome como aparece na tela inicial.") else null
                if (app.packageName == c.selfPackage) return Reply("Esse sou eu. 😄 Eu não saio para a internet sem os conectores que você liga.")
                if (a.kind == Kind.XRAY_START) v.startXray(app.packageName, app.label)
                else ficha(app, v.findings(app.packageName), v.scan(app.packageName), v.week(app.packageName), v.bgOnly(app.packageName),
                    v.xray()?.takeIf { it.pkg == app.packageName }, c.ports?.let { p -> runCatching { p.read(app.packageName, app.label) }.getOrNull() }, v.hasUsage)
            }
        }
    }

    private val weekday = arrayOf("dom", "seg", "ter", "qua", "qui", "sex", "sáb")

    /** "sáb" para um dia yyyyMMdd. */
    fun dayName(key: Int): String {
        val cal = java.util.Calendar.getInstance().apply { clear(); set(key / 10_000, (key / 100) % 100 - 1, key % 100) }
        return weekday[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
    }

    private fun ago(ms: Long, now: Long): String {
        if (ms <= 0) return "data desconhecida"
        val d = (now - ms) / 86_400_000L
        return when {
            d <= 0 -> "hoje"
            d == 1L -> "ontem"
            d < 60 -> "há $d dias"
            d < 365 -> "há ${d / 30} meses"
            else -> "há mais de ${d / 365} ano(s)"
        }
    }

    private fun special(f: Finding): String = when (f.id.substringBefore(':')) {
        "acc" -> "Acessibilidade"
        "adm" -> "Administrador"
        "lis" -> "Lê notificações"
        "ovl" -> "Desenha por cima"
        "inst" -> "Instala apps"
        "bgl" -> "Localização em 2º plano"
        "sms" -> "Lê SMS"
        else -> f.title.substringBefore(':').trim()
    }

    /** A ficha. Sem Android: dá para testar. */
    fun ficha(
        app: AppEntry, findings: List<Finding>, scan: ApiScanLogic.Result?, week: List<Pair<Int, Long>>, bgOnly: Boolean,
        xray: XRayLogic.Run?, ports: PortsReport?, hasUsage: Boolean, now: Long = System.currentTimeMillis(),
    ): Reply {
        val high = findings.filter { it.severity == Severity.HIGH }
        val medium = findings.filter { it.severity == Severity.MEDIUM }
        val specials = findings.filter { !it.id.startsWith("new:") && !it.id.startsWith("side:") && !it.id.startsWith("night:") }
        val kinds = scan?.let { ApiScanLogic.byKind(it.sdks) }.orEmpty()
        val ads = kinds.firstOrNull { it.first == ApiScanLogic.ADS }?.second.orEmpty()
        val track = kinds.firstOrNull { it.first == ApiScanLogic.TRACK }?.second.orEmpty()
        val today = week.lastOrNull()?.second ?: 0L
        val avg = if (week.isEmpty()) 0L else week.sumOf { it.second } / week.size

        // ---------- veredito ----------
        val reasons = buildList {
            medium.take(1).forEach { add(special(it).lowercase()) }
            if (ads.isNotEmpty() || track.isNotEmpty()) add("tem ${ads.size + track.size} kit(s) de anúncio/rastreio")
            if (today >= 20 * BgNetLogic.MB) add("usou ${BgNetLogic.size(today)} fora da tela hoje")
            if (xray?.done == true && xray.unknown > 0) add("tentou ir para ${xray.unknown} destino(s) que eu não reconheço")
            ports?.ports?.count { it.risk == com.coffeelabs.monitor.data.PortsLogic.Risk.HIGH }?.takeIf { it > 0 }?.let { add("tem $it porta(s) séria(s) (dados abertos a outros apps)") }
        }
        val level = when {
            high.isNotEmpty() -> 2
            reasons.isNotEmpty() || app.sideloaded -> 1
            else -> 0
        }
        val webApk = app.packageName.startsWith(com.coffeelabs.monitor.data.PortsLogic.WEBAPK_PREFIX)
        val origin = when {
            webApk -> "é um atalho de site criado pelo Chrome"
            app.isSystem -> "veio de fábrica"
            app.sideloaded -> "veio de fora da loja: ${Stores.name(app.installer)}"
            else -> "veio da ${Stores.name(app.installer)}"
        }
        val head = when (level) {
            2 -> "🚨 PERIGO. Validei o ${app.label}: ele tem ${high.take(2).joinToString(" e ") { special(it).lowercase() }}. Se não foi você que ligou isso, tire do celular."
            1 -> "⚠️ ATENÇÃO. Validei o ${app.label}: $origin" + when {
                reasons.isEmpty() -> ". App de fora da loja não passa pela checagem do Google."
                app.sideloaded -> "; e ${reasons.take(3).joinToString(", ")}."
                else -> ", mas ${reasons.take(3).joinToString(", ")}."
            }
            else -> "✓ TRANQUILO. Validei o ${app.label}: $origin e não achei nada fora do normal."
        }

        // ---------- 1 · quem é ----------
        val who = ChatCard("1 · Quem é", buildList {
            add("Versão" to (app.versionName?.take(18) ?: "—"))
            add("Instalado por" to when {
                app.isSystem -> "De fábrica"
                webApk -> "Chrome (atalho de site)"
                else -> Stores.name(app.installer)
            })
            add("Atualizado" to ago(app.lastUpdate, now))
            add("Origem" to when {
                webApk -> "✓ atalho do Chrome"
                app.isSystem -> "✓ de fábrica"
                app.sideloaded -> "⚠️ fora da loja"
                else -> "✓ loja oficial"
            })
        }, if (app.sideloaded) Tone.NEUTRAL else Tone.GOOD)

        // ---------- 2 · acessos ligados ----------
        val access = ChatCard("2 · Acessos ligados", buildList {
            if (app.sensitiveGranted.isEmpty()) add("Acessos sensíveis" to "nenhum")
            app.sensitiveGranted.take(8).forEach { add(it to "ligado") }
            if (app.sensitiveGranted.size > 8) add("… e mais ${app.sensitiveGranted.size - 8}" to "ligados")
            add("Acessos especiais" to if (specials.isEmpty()) "nenhum" else specials.take(3).joinToString(", ") { special(it) })
        }, if (high.isNotEmpty()) Tone.BAD else Tone.NEUTRAL)

        // ---------- 3 · APIs dentro dele ----------
        val apis = ChatCard("3 · APIs dentro dele", buildList {
            if (scan == null) add("Não consegui ler o código dele agora." to "")
            else {
                if (kinds.isEmpty()) add("Kits de terceiros" to "nenhum conhecido")
                kinds.forEach { (k, names) -> add("$k: ${names.joinToString(", ")}" to "") }
                add("Servidores no código" to scan.hosts.size.toString())
                scan.hosts.take(4).forEach { h -> add(h + (ApiScanLogic.owner(h)?.let { " · $it" } ?: "") to "") }
                if (scan.hosts.size > 4) add("+ ${scan.hosts.size - 4} outros" to "")
                if (scan.partial) add("Parte do código vem compactada: mostrei o que deu para ler." to "")
            }
            ports?.let { p ->
                add("Portas abertas (outros apps chamam)" to when {
                    p.ports.isNotEmpty() -> "${p.ports.size} · ${com.coffeelabs.monitor.data.PortsLogic.tally(p.ports)}"
                    p.open >= 0 -> p.open.toString()
                    else -> "não deu para ler"
                })
            }
            add("Isso mostra o que ele consegue chamar, não prova que chamou." to "")
        }, if (ads.isNotEmpty() || track.isNotEmpty()) Tone.NEUTRAL else Tone.GOOD)

        // ---------- 4 · chamadas em segundo plano ----------
        val bg = ChatCard("4 · Chamadas em segundo plano", buildList {
            if (!hasUsage) add("Libere o acesso ao uso para eu ver quanto ele gasta fora da tela." to "")
            else {
                add("Hoje, fora da tela" to BgNetLogic.size(today))
                if (week.size > 1) {
                    add("Média (${week.size} dias)" to "${BgNetLogic.size(avg)}/dia")
                    week.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.let { (d, b) -> add("Dia mais alto" to "${dayName(d)} · ${BgNetLogic.size(b)}") }
                    add(week.joinToString("  ") { (d, b) -> "${dayName(d)} ${BgNetLogic.size(b)}" } to "")
                }
            }
            add("Só com o app na tela" to if (bgOnly) "ligado" else "desligado")
            add("Para onde vai" to when {
                xray == null -> "faça o raio-X"
                !xray.done -> "raio-X rodando (${XRayLogic.minutesLeft(xray, now)} min)"
                else -> "${xray.dests().size} destino(s)" + if (xray.unknown > 0) ", ${xray.unknown} estranho(s)" else ""
            })
        }, if (today >= 20 * BgNetLogic.MB) Tone.NEUTRAL else Tone.GOOD)

        val actions = buildList {
            when {
                xray != null && !xray.done -> add(ChatAction("Ver raio-X", ChatAction.Kind.ASK, query = "resultado do raio-x de rede"))
                xray != null -> add(ChatAction("Resultado do raio-X", ChatAction.Kind.ASK, query = "resultado do raio-x de rede"))
                else -> Unit
            }
            if (xray == null || xray.done) add(ChatAction("Raio-X de rede (30 min)", ChatAction.Kind.ASK, query = "raio-x de rede do ${app.label}"))
            if (!bgOnly) add(ChatAction("Só com o app na tela", ChatAction.Kind.ASK, query = "travar internet do ${app.label} em segundo plano"))
            if ((ports?.ports?.size ?: 0) > 0 || (ports?.open ?: 0) > 0) add(ChatAction("Ver portas abertas", ChatAction.Kind.ASK, query = "portas do ${app.label}"))
            add(ChatAction("Testar conexão", ChatAction.Kind.ASK, query = "testar conexão com o ${app.label}"))
            add(ChatAction("Ver permissões", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = app.packageName))
        }
        return Reply(head, null, actions, cards = listOf(who, access, apis, bg), subject = app.label)
    }

    /** Raio-X em andamento. */
    fun running(r: XRayLogic.Run, now: Long): Reply = Reply(
        "Raio-X do ${r.label} rodando: ${XRayLogic.minutesDone(r, now)} de ${XRayLogic.MINUTES} min (${XRayLogic.progress(r, now)}%). " +
            "Na tela ele funciona normal; fora dela eu barro e anoto para onde ele tenta ir.",
        ChatCard("Raio-X: ${r.label.take(24)}", listOf(
            "Tentativas fora da tela" to r.tries.toString(),
            "Destinos diferentes" to r.hits.size.toString(),
            "Termina em" to "${XRayLogic.minutesLeft(r, now)} min",
        ), Tone.NEUTRAL),
        listOf(ChatAction("Parar raio-X", ChatAction.Kind.ASK, query = "parar raio-x de rede", danger = true)),
    )

    /** Raio-X terminado. */
    fun result(r: XRayLogic.Run, stopped: Boolean = false): Reply {
        val d = r.dests()
        val rows = buildList {
            d.take(10).forEach { x -> add("${x.host} · ${x.owner ?: "⚠️ não reconhecido"}" to "${x.count}×") }
            if (d.size > 10) add("… e mais ${d.size - 10} destinos" to "")
            add("Tentativas fora da tela" to r.tries.toString())
            add("Na tela" to "funcionou normal ✓")
            add("Eu vejo para onde ele vai, não o que ele manda: o conteúdo vai cifrado." to "")
        }
        val actions = buildList {
            if (!r.prevBg) add(ChatAction("Manter só com o app na tela", ChatAction.Kind.ASK, query = "travar internet do ${r.label} em segundo plano"))
            add(ChatAction("Novo raio-X", ChatAction.Kind.ASK, query = "raio-x de rede do ${r.label}"))
            add(ChatAction("Ver no Storage", ChatAction.Kind.ASK, query = "storage firewall"))
        }
        val back = if (r.prevBg) "" else " Ele voltou a ter internet fora da tela, como antes."
        return Reply(
            (if (stopped) "Parei o raio-X. " else "") + XRayLogic.summary(r) + back,
            ChatCard("Para onde ele tentou ir", rows, if (r.unknown > 0) Tone.NEUTRAL else Tone.GOOD),
            actions,
        )
    }
}
