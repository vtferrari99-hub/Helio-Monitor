package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.FixAction

/**
 * Um motivo do estado do Hélio: [risk] = risco (vermelho); senão, ponto de atenção (âmbar).
 * [id] = o código do achado da varredura ("lock", "acc:pacote"...): diz o que fazer em cada caso ([WhySkill.todo]).
 */
data class WhyPoint(
    val title: String,
    val detail: String,
    val risk: Boolean,
    val fix: FixAction = FixAction.NONE,
    val pkg: String? = null,
    val id: String = "",
)

/**
 * 1.101.0: de onde veio o vermelho. [since] = quando ficou vermelho (0 = não sei), [panicAt] = quando a trava de pânico
 * foi acionada (0 = não foi). O vermelho do pânico dura [WhySkill.PANIC_HOURS] horas.
 */
data class AlarmInfo(val since: Long = 0L, val panicAt: Long = 0L)

/**
 * O que está deixando o Hélio atento ou vermelho agora. [points] = da última varredura, sem os apps que você marcou
 * como conhecidos (os mesmos achados que acendem a esfera). [alarm] = desde quando e se foi o pânico.
 */
class WhyAccess(val alarm: () -> AlarmInfo = { AlarmInfo() }, val points: () -> List<WhyPoint>)

/**
 * "Qual o alerta?", "qual o risco que você está vendo?", "por que você está vermelho?", "quais os pontos de atenção?":
 * explica por que a esfera está âmbar ou vermelha, item por item, com o que fazer em cada um e desde quando.
 * Nunca devolve a pergunta: sem detalhe, diz que não tem e o que fazer. (Histórico de avisos continua em "meus alertas".)
 */
object WhySkill {
    const val TOPIC = "Por que estou atento"
    const val ASK = "qual o alerta?"
    /** O pânico deixa o Hélio vermelho por este tempo (o mesmo de [com.coffeelabs.monitor.MonitorViewModel.refreshDanger]). */
    const val PANIC_HOURS = 2

    private const val Z = "^(?:h[eé]lio )?"
    private const val COLOR = "(?:amarelo|amarela|laranja|dourado|dourada|ambar|vermelho|vermelha|atento|em alerta|alerta|preocupado|ligado|em risco|em perigo)"
    private const val YOU = "(?:voce |vc |o h[eé]lio |tu )?"
    private const val SEE = "(?:esta|ta|estas) (?:vendo|achando|detectando|percebendo)|(?:viu|achou|detectou|encontrou|percebeu)"
    private const val DEVICE = "(?:o )?(?:aparelho|celular|telefone)"
    private val rx = Regex(
        Z + "(?:" +
            "(?:qual|quais) (?:e |sao |foi )?(?:o |a |os |as )?(?:alerta|alertas|aviso|problema|ponto de atencao|pontos de atencao)(?: de agora| agora| ai)?|" +
            "(?:o )?que (?:alerta|aviso|problema) (?:e esse|e esse ai|e|foi esse)|" +
            "(?:o )?que (?:esta|ta|tá) acontecendo(?: com o celular| no celular| ai)?|" +
            "(?:o )?que (?:houve|aconteceu|foi)(?: ai)?|" +
            "(?:por ?que|pq|porque) $YOU(?:esta|ta|ficou|esta ficando) $COLOR|" +
            "(?:por ?que|pq|porque) (?:o )?(?:alerta|aviso|ponto de atencao)|" +
            "(?:qual o )?motivo do (?:alerta|aviso|risco|vermelho)|" +
            "pontos? de atencao|" +
            "(?:o )?que (?:e|significa) (?:esse |o )?(?:alerta|aviso|ponto de atencao|atento)|" +
            // 1.101.0: o risco, com as palavras do dia a dia ("qual o risco que está vendo?", "que perigo é esse?")
            "(?:qual|quais) (?:e |sao |foi )?(?:o |os )?(?:risco|riscos|perigo|perigos)(?: (?:que|q) $YOU(?:$SEE)| de agora| agora| ai| ?e esse| do (?:aparelho|celular))?|" +
            "(?:o )?que (?:risco|riscos|perigo) (?:e esse|e esse ai|e|sao esses|$YOU(?:$SEE))|" +
            "(?:o )?que $YOU(?:(?:esta|ta) (?:vendo|detectando)(?: de (?:risco|perigo|errado|estranho))?|(?:viu|detectou|encontrou|achou|percebeu) de (?:risco|perigo|errado|estranho))(?: no celular| no aparelho| ai)?|" +
            "(?:por ?que|pq|porque|como assim) $DEVICE (?:esta |ta )?em (?:risco|perigo)|" +
            "(?:por ?que|pq|porque) (?:o |esse )?(?:risco|perigo|vermelho)|" +
            "(?:o )?que (?:e|significa) (?:esse |o )?(?:risco|perigo|vermelho|aparelho em risco)|" +
            "(?:atencao )?(?:o )?aparelho em risco(?: por que| porque| pq)?|" +
            "(?:me )?(?:explica|explique|fala|diga|diz|conta) (?:o |qual (?:e )?o )?(?:risco|alerta|perigo|vermelho)" +
            ")$",
    )

    private fun norm(q: String) = ChatBook.norm(q).replace(Regex("[!?.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun matches(q: String): Boolean {
        val n = norm(q)
        return n.length <= 80 && rx.matches(n)
    }

    private val bare = Regex("^(?:h[eé]lio )?(?:(?:qual|quais) (?:e |sao )?(?:o |os )?(?:risco|riscos|perigo|perigos)|(?:o )?que (?:risco|perigo) e esse)$")

    /** "qual o risco?" solto: logo depois de falar de um Wi-Fi, site ou app, é sobre ele (o dono daquele assunto responde). */
    fun bareRisk(q: String): Boolean = bare.matches(norm(q))

    /** A pergunta é sobre a esfera? [matches], ou, com a esfera em alerta/atenta, [matchesInAlert]. */
    fun asks(q: String, c: AssistantContext): Boolean {
        val alertish = c.mood?.mood == Persona.Mood.ALERT || c.mood?.mood == Persona.Mood.WATCH
        if (matches(q)) return alertish || !bareRisk(q) || c.lastTopic == null || c.lastTopic == TOPIC || c.topicTurns > 1
        return matchesInAlert(q, c.mood)
    }

    // em alerta (vermelho ou âmbar), pergunta curta sobre risco/perigo/o que ele vê também vale (sem falar de outra coisa)
    private val riskWord = Regex("\\b(?:risco|riscos|perigo|perigos|vermelho|vermelha|amarelo|amarela|alerta|ameaca|ameacas|problema)\\b|\\bo que (?:voce |vc )?(?:esta |ta )?vendo\\b")
    private val askWord = Regex("\\b(?:qual|quais|que|por ?que|pq|porque|motivo|explica|explique|como assim|o que)\\b")
    private val otherSubject = Regex("\\b(?:wi ?-?fi|wifi|rede|bluetooth|site|link|github|app|aplicativo|apk|arquivo|bateria|senha|email|e-mail|sms|mensagem|camera|roteador|chip|wallet|carteira|bitcoin|btc|instalar|confio|conheco)\\b")

    /**
     * Com a esfera em alerta ou atenta, "o que tá rolando de risco?", "que perigo você vê?", "tô em risco?" são sobre ela.
     * Só frase curta (até 10 palavras) e sem outro assunto (Wi-Fi, app, site...), que tem dono próprio.
     */
    fun matchesInAlert(q: String, mood: Persona.MoodNow?): Boolean {
        if (mood == null || (mood.mood != Persona.Mood.ALERT && mood.mood != Persona.Mood.WATCH)) return false
        val n = norm(q)
        if (n.isEmpty() || n.split(' ').size > 10 || otherSubject.containsMatchIn(n)) return false
        val inRisk = Regex("\\b(?:estou|to|tou|estamos|corro|correndo) (?:em )?(?:risco|perigo)\\b").containsMatchIn(n)
        return inRisk || (riskWord.containsMatchIn(n) && askWord.containsMatchIn(n))
    }

    /** O nome do app no fim do título do achado ("Acessibilidade: Foo" → "Foo"). */
    private fun appOf(p: WhyPoint): String? = p.title.substringAfterLast(": ", "").trim().takeIf { p.pkg != null && it.isNotEmpty() }

    /** Botão que leva à correção de um ponto; o rótulo diz de qual app quando há app. */
    internal fun fixButton(p: WhyPoint): ChatAction {
        val base = p.fix.label.ifBlank { "Resolver" }
        val app = appOf(p)?.take(18)
        return ChatAction(if (app != null && p.fix != FixAction.UNINSTALL) "$base: $app" else if (app != null) "Desinstalar $app" else base,
            ChatAction.Kind.FIX, fix = p.fix, pkg = p.pkg, danger = p.fix == FixAction.UNINSTALL, query = p.id.ifBlank { null })
    }

    /**
     * 1.101.0: depois do botão de correção, ao voltar dos ajustes o Hélio confere de novo.
     * [fixed] = o achado sumiu; [left] = riscos que ainda acendem o vermelho; [panic] = a trava ainda segura o vermelho.
     */
    fun afterFix(title: String, fixed: Boolean, left: List<String>, panic: Boolean): Reply = when {
        !fixed -> Reply(
            "Conferi de novo e ainda vejo \"$title\". Se não achou a opção, pergunte \"qual o risco?\" que eu te levo lá outra vez.",
            null, listOf(ChatAction("Qual o risco?", ChatAction.Kind.ASK, query = ASK)),
        )
        left.isNotEmpty() -> Reply(
            "Pronto: \"$title\" resolvido ✓ Ainda vejo ${if (left.size == 1) "1 risco" else "${left.size} riscos"}: ${left.take(3).joinToString("; ")}. Pergunte \"qual o risco?\" para o próximo.",
            null, listOf(ChatAction("Qual o risco?", ChatAction.Kind.ASK, query = ASK)),
        )
        panic -> Reply("Pronto: \"$title\" resolvido ✓ Não vejo mais risco no celular; sigo vermelho só por causa da trava de pânico, que dura $PANIC_HOURS horas.")
        else -> Reply("Pronto: \"$title\" resolvido ✓ Não vejo mais risco: voltei ao dourado.")
    }

    /** O que fazer com este ponto, em uma frase simples (null = o próprio detalhe já diz). */
    fun todo(p: WhyPoint): String? {
        val app = appOf(p)
        return when {
            p.id == "lock" -> "Coloque PIN, senha ou digital nas configurações de segurança."
            p.id == "root" -> "Se não foi você que fez root, leve o celular a uma assistência autorizada para restaurar o sistema."
            p.id == "patch" -> "Procure atualização do sistema nas configurações."
            p.id == "adb" -> "Desligue a depuração USB nas opções do desenvolvedor."
            p.id.startsWith("cert:") -> "Se não foi você (VPN ou Wi-Fi do trabalho), remova esse certificado."
            app != null && p.risk -> "Se foi você que instalou, diga \"confio no $app\" e eu paro de acender o vermelho por isso. Se não reconhece, desinstale."
            app != null -> "Se foi você que instalou, diga \"confio no $app\". Se não reconhece, desinstale."
            p.fix != FixAction.NONE && p.risk -> "Toque em \"${fixButton(p).label}\"."
            p.fix != FixAction.NONE && p.fix.label.isNotBlank() -> "Diga \"sim\" que eu trago o botão \"${p.fix.label}\"."
            else -> null
        }
    }

    /** "08:05" no fuso do celular. */
    private fun clock(t: Long): String {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
        return String.format(java.util.Locale.ROOT, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }

    /** "desde 08:05 (há 40 min)", "desde ontem às 22:10", "" quando não sei. */
    internal fun sinceText(since: Long, now: Long): String {
        if (since <= 0L || since > now) return ""
        val min = (now - since) / 60_000L
        val ago = when {
            min < 1 -> "agora há pouco"
            min < 60 -> "há $min min"
            min < 48 * 60 -> "há ${min / 60} h"
            else -> "há ${min / (24 * 60)} dias"
        }
        val day = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.DAY_OF_YEAR)
        val sameDay = java.util.Calendar.getInstance().apply { timeInMillis = since }.get(java.util.Calendar.DAY_OF_YEAR) == day
        return if (sameDay) "desde ${clock(since)} ($ago)" else "$ago (desde ${clock(since)})"
    }

    fun answer(c: AssistantContext, w: WhyAccess, now: Long = System.currentTimeMillis()): Reply {
        val mood = c.mood
        val points = runCatching { w.points() }.getOrDefault(emptyList())
        val alarm = runCatching { w.alarm() }.getOrDefault(AlarmInfo())
        val risks = points.filter { it.risk }
        val watch = points.filter { !it.risk }
        val red = mood?.mood == Persona.Mood.ALERT || risks.isNotEmpty()
        val panicUntil = alarm.panicAt + PANIC_HOURS * 3600_000L
        val panic = alarm.panicAt > 0L && now < panicUntil
        // motivos que não são da varredura: bateria baixa e calor
        val note = mood?.note?.takeIf { mood.mood == Persona.Mood.WATCH && it != "ponto de atenção" }
        val since = sinceText(alarm.since, now).let { if (it.isEmpty()) "" else " $it" }
        val panicLine = if (panic) "A trava de pânico foi acionada às ${clock(alarm.panicAt)}: depois dela eu fico vermelho por $PANIC_HOURS horas, até ${clock(panicUntil)}, mesmo sem risco novo." else null

        val head = when {
            risks.isNotEmpty() -> buildString {
                append(if (risks.size == 1) "Estou vermelho por 1 risco$since: ${risks[0].title}." else "Estou vermelho por ${risks.size} riscos$since.")
                if (watch.isNotEmpty()) append(" Tem também ${watch.size} ponto(s) de atenção, menos graves.")
                panicLine?.let { append(" ").append(it) }
                // o que fazer: o primeiro risco por extenso; os outros estão no cartão
                todo(risks[0])?.let { append(" ").append(if (risks.size == 1) it else "No primeiro: $it") }
                // 1.101.0: o botão leva à tela certa; na volta eu confiro de novo e digo se resolveu
                if (risks[0].fix != FixAction.NONE) append(" O botão \"${fixButton(risks[0]).label}\" leva até lá; quando você voltar, eu confiro de novo.")
                append(if (risks.size == 1) " Se você não reconhece isso, toque no cadeado vermelho (pânico)." else " Se você não reconhece algum deles, toque no cadeado vermelho (pânico).")
            }
            red && panicLine != null -> "Estou vermelho$since por causa da trava, não de um risco no celular. $panicLine" +
                (if (watch.isNotEmpty()) " Fora isso, tem ${watch.size} ponto(s) de atenção:" else " A última varredura não achou risco.")
            red -> "Estou em alerta$since, mas a última varredura não me mostra o motivo agora, então não vou inventar um. " +
                "Peça \"tem algo suspeito?\" que eu varro de novo e te digo o que achar; se não achar nada, eu volto ao dourado sozinho."
            note != null && watch.isEmpty() -> "Estou atento por causa disto: $note."
            note != null -> "Estou atento por causa disto: $note. E tem ${watch.size} ponto(s) de atenção:"
            watch.isNotEmpty() -> "Estou atento por ${watch.size} ponto(s) de atenção. Nada disso é invasão: são ajustes que deixam o celular mais exposto." +
                " Se foi de propósito, pode deixar; eu só aviso."
            else -> return Reply(
                "Nenhum alerta agora: a última varredura não achou nada. Tudo calmo do meu lado. ✓",
                null, listOf(ChatAction("Meus alertas", ChatAction.Kind.ASK, query = "Meus alertas")),
            )
        }
        val shown = (risks + watch).take(8)
        val actions = buildList {
            if (risks.isNotEmpty() || panic) add(ChatAction("🔒 Travar agora", ChatAction.Kind.PANIC, danger = true))
            if (red && risks.isEmpty() && !panic) add(ChatAction("Varrer agora", ChatAction.Kind.ASK, query = "Tem algo suspeito?"))
            // 1.101.0: um botão por risco, que leva à tela do Android onde ele se resolve (query = id do achado:
            // ao voltar dos ajustes o Hélio confere de novo e diz se resolveu); depois os pontos de atenção, até 4 no total
            // (app instalado por fora: também o "Desinstalar", que é a saída quando você não reconhece o app)
            val fixes = buildList {
                risks.forEach { r ->
                    if (r.fix != FixAction.NONE) add(fixButton(r))
                    if (r.pkg != null && r.fix != FixAction.UNINSTALL) add(fixButton(r.copy(fix = FixAction.UNINSTALL)))
                }
                watch.filter { it.fix != FixAction.NONE }.forEach { add(fixButton(it)) }
            }
            addAll(fixes.distinctBy { it.fix to it.pkg }.take(4))
            add(ChatAction("Meus alertas", ChatAction.Kind.ASK, query = "Meus alertas"))
        }
        return Reply(
            head,
            if (shown.isEmpty()) null else ChatCard(
                if (risks.isNotEmpty()) "Riscos e pontos de atenção" else "Pontos de atenção",
                shown.map { p -> (if (p.risk) "🔴 " else "🟡 ") + p.title to (todo(p)?.let { "${p.detail} O que fazer: $it" } ?: p.detail) },
                if (risks.isNotEmpty()) Tone.BAD else Tone.NEUTRAL,
            ),
            actions,
            // com risco os botões aparecem na hora, sem precisar do "sim": cada um só abre a tela do Android, o toque final é seu
            confirm = risks.isNotEmpty(),
        )
    }
}
