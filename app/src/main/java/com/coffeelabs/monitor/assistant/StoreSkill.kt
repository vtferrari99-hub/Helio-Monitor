package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.store.StoreCluster
import com.coffeelabs.monitor.store.StoreLogic
import com.coffeelabs.monitor.store.StoreRow
import com.coffeelabs.monitor.store.StoreStats
import com.coffeelabs.monitor.util.Fmt

/** O Storage (módulo de dados do Hélio) visto pela conversa. */
class StoreAccess(
    /** Memórias trancadas (trava de pânico)? O Storage continua gravando, mas não mostra nada. */
    val locked: Boolean,
    /** A gravação automática está ligada? */
    val on: Boolean,
    /** Liga a gravação de novo (pausar e limpar pedem a digital: botões Kind.FILES). */
    val resume: () -> Unit,
    val stats: () -> StoreStats,
    /** Últimos registros: (origem ou null = todas, a partir de quando, quantos), do mais novo para o mais antigo. */
    val recent: (String?, Long, Int) -> List<StoreRow>,
    /** Momentos em que origens diferentes registraram algo juntas, a partir de quando. */
    val clusters: (Long) -> List<StoreCluster>,
    /** Registros de um período: (de, até sem incluir, quantos), do mais novo para o mais antigo, sem a rotina. */
    val range: (Long, Long, Int) -> List<StoreRow> = { _, _, _ -> emptyList() },
    /** Procura um texto nos registros: (texto, quantos). */
    val search: (String, Int) -> List<StoreRow> = { _, _ -> emptyList() },
    /** Guarda uma nota sua. false = não guardou (gravação pausada). */
    val note: (String) -> Boolean = { false },
    val now: () -> Long = { System.currentTimeMillis() },
    /** Fuso do celular (para saber onde começa "hoje", "ontem" e "dia 20"). */
    val zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
    /** Chat para onde a resposta leva (o chat Storage). null = fica onde está (já está nele, ou as memórias estão trancadas). */
    val room: String? = null,
)

/**
 * Chat Storage: "storage", "storage hoje", "storage ontem", "storage dia 20", "últimos registros", "registros do firewall",
 * "storage buscar instagram", "anotar no storage: …", "cruzamentos", "pausar gravação", "retomar gravação", "limpar storage".
 * Fora do chat Storage o pedido precisa dizer "storage" ("storage hoje", "storage do wifi"); dentro dele basta o pedido.
 * Ver é na hora. Pausar a gravação e limpar pedem a sua digital/PIN (botões Kind.FILES com [PAUSE] e [CLEAR]).
 */
object StoreSkill {
    const val ROOM = "storage"
    const val TOPIC = "Storage"
    /** Pedidos que só valem depois da digital (MainActivity.approveFiles → MonitorViewModel.filesApproved). */
    const val CLEAR = "storage-clear"
    const val PAUSE = "storage-pause"

    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    private const val LIST = 15

    private fun clean(q: String) = q.replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    private val namedRx = Regex("\\bstorage\\b")
    private val stripRx = Regex("\\b(?:(?:do|no|o|pro|ao|para o) )?storage\\b")
    private const val Z = "(?:h[eé]lio )?"
    private const val SHOW = "(?:ver |mostrar |mostra |me mostra )?"
    private const val REC = "(?:gravacao|coleta)(?: automatica)?(?: de dados)?"
    private val pauseRx = Regex("^$Z(?:pausar|pausa|pause|parar|pare|desligar|desliga|desligue|desativar|desativa|desative)(?: (?:a )?($REC))?$")
    private val resumeRx = Regex("^$Z(?:ligar|liga|ligue|retomar|retoma|retome|ativar|ativa|ative|continuar|continua|continue|voltar|volta|volte)(?: (?:a )?($REC))?$")
    private val clearRx = Regex("^$Z(?:limpar|limpa|limpe|apagar|apaga|apague|esvaziar|esvazia|esvazie|zerar|zera|zere)(?: tudo)?(?: (?:todos )?(?:os )?(registros|dados))?$")
    private val todayRx = Regex("^$Z$SHOW(?:(?:o que (?:entrou|voce guardou|foi guardado)|(?:os )?registros|(?:os )?dados)(?: de)? )?hoje$")
    private val recentRx = Regex("^$Z$SHOW(?:os )?(?:ultimos(?: registros)?|registros(?: recentes)?|o que entrou|o que (?:voce )?guardou)$")
    private val crossRx = Regex("^$Z$SHOW(?:os )?(?:cruzamentos?|cruzar(?: os)?(?: dados)?|o que aconteceu junto)(?: (?:da|na|de uma) semana| (?:de |dos )?(?:ultimos )?(?:7|sete) dias)?$")
    private val weekRx = Regex("\\b(?:semana|7 dias|sete dias)\\b")
    private val sourceRx = Regex("^$Z$SHOW(?:os )?(?:ultimos )?(?:registros|dados|historico) d[oae]s? (.+)$")
    private const val DATE = "(ontem|anteontem|dia (\\d{1,2})(?:/(\\d{1,2}))?(?:/(\\d{2,4}))?|(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?)"
    private val dateRx = Regex("^$Z$SHOW(?:(?:o que (?:entrou|voce guardou|foi guardado)|(?:os )?registros|(?:os )?dados) )?(?:de |do |em |no )?$DATE$")
    private const val FIND = "(?:buscar|busca|busque|procurar|procura|procure|achar|acha|ache)"
    private val searchRx = Regex("^$Z$FIND (?:(?:os |nos )?registros? )?(?:por |com |sobre |de |do |da )?(.+)$")
    // dentro do chat, sem dizer "storage": estes pedidos de busca são de outras habilidades (arquivos, internet, apps)
    private val notMineRx = Regex("^(?:(?:o |a |um |uma |meu |minha |meus |minhas )?(?:arquivos?|fotos?|videos?|musicas?|apps?|aplicativos?|celular|aparelhos?|virus|atualizac\\w*|redes?|wifi)\\b|na internet|no google|na web)")
    // nota: o texto vale como você escreveu (com acento e maiúscula). Fora do chat a frase precisa dizer "no storage".
    private val noteAnyRx = Regex("(?i)^\\s*(?:h[eé]lio[,!]?\\s+)?(?:anotar|anota|anote|registrar|registra|registre)\\s+(?:isso\\s+|isto\\s+)?no\\s+storage\\s*[:–-]?\\s*(?:que\\s+)?(.+)$")
    private val noteRoomRx = Regex("(?i)^\\s*(?:h[eé]lio[,!]?\\s+)?(?:anotar|registrar|registra|registre|nota)\\s*[:–-]?\\s+(?:que\\s+)?(.+)$")
    private val helpRx = Regex("^$Z(?:ajuda|comandos|como funciona|o que voce faz(?: aqui)?)$")
    private val statusRx = Regex("^$Z(?:status|resumo|estado|como esta|quanto (?:tem|ocupa)|quanto espaco ocupa)$")

    private fun todayButton() = ChatAction("O que entrou hoje", ChatAction.Kind.ASK, query = "storage hoje")
    private fun crossButton() = ChatAction("Cruzamentos", ChatAction.Kind.ASK, query = "storage cruzamentos")
    private fun statusButton() = ChatAction("Ver Storage", ChatAction.Kind.ASK, query = "storage")
    private fun resumeButton() = ChatAction("Retomar gravação", ChatAction.Kind.ASK, query = "retomar storage")

    /**
     * "anotar no storage: troquei a senha do Wi-Fi" (de qualquer chat) ou "anotar: …" (dentro do chat Storage).
     * Fica separado de [answer] porque precisa vir antes das lembranças dos chats, que também entendem "anote".
     * null = a frase não é uma nota para o Storage.
     */
    fun note(raw: String, a: StoreAccess?, here: String?): Reply? {
        a ?: return null
        val text = (noteAnyRx.find(raw) ?: if (here == ROOM) noteRoomRx.find(raw) else null)?.groupValues?.get(1)
            ?.trim()?.trim('"', '“', '”')?.replace(Regex("\\s+"), " ")?.trim() ?: return null
        val r = when {
            a.locked -> lockedReply()
            text.length < 3 -> Reply("Não entendi o que é para anotar. Exemplo: \"anotar no storage: troquei a senha do Wi-Fi\".")
            text.length > StoreLogic.MAX_TITLE -> Reply("Ficou longo demais para uma nota. Me diga em uma frase curta (até ${StoreLogic.MAX_TITLE} letras).")
            StoreLogic.secret(text) -> Reply("Isso parece um token, senha ou número de cartão. Esse tipo de dado eu não guardo no Storage.")
            !a.on -> Reply("A gravação do Storage está pausada, então não anotei. Retome e mande de novo.", null, listOf(resumeButton()))
            !a.note(text) -> Reply("Não consegui anotar agora. Tente de novo em alguns segundos.", failed = true)
            else -> Reply("Anotado no Storage. ✓ Para achar depois: \"storage notas\" ou \"storage buscar …\".", null, listOf(ChatAction("Ver notas", ChatAction.Kind.ASK, query = "storage notas")))
        }
        return if (a.room != null && r.room == null) r.copy(room = a.room) else r
    }

    /** null = a frase não é comigo (segue para as outras habilidades). [raw] = como você escreveu; [here] = id do chat aberto. */
    fun answer(raw: String, a: StoreAccess?, here: String?): Reply? {
        a ?: return null
        return reply(raw, a, here == ROOM)?.let { r -> if (a.room != null && r.room == null) r.copy(room = a.room) else r }
    }

    /** Chat Storage vazio: o Hélio diz para que ele serve e como o Storage está. */
    fun hello(a: StoreAccess): Reply {
        if (a.locked) return lockedReply()
        return status(a).let { s -> Reply("Chat Storage. Tudo o que eu registro fica guardado aqui, cifrado e só neste celular. " + s.text, s.card, s.actions) }
    }

    private fun lockedReply() = Reply(
        "O Storage está trancado junto com as memórias. Nada foi apagado e eu continuo gravando. Para ver, confirme com a digital ou o PIN.",
        null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)),
    )

    private fun reply(raw: String, a: StoreAccess, inRoom: Boolean): Reply? {
        val q = clean(HelioNorm.of(raw))
        val named = namedRx.containsMatchIn(q)
        if (!named && !inRoom) return null
        // "storage hoje", "o que entrou no storage hoje", "cruzamentos do storage": tira a palavra e sobra o pedido
        val core = if (named) clean(stripRx.replace(q, " ")) else q

        // com a trava ativa nada do Storage é mostrado nem mudado
        fun guarded(r: () -> Reply): Reply = if (a.locked) lockedReply() else r()

        // pausar, retomar e limpar: fora do chat (ou sem dizer "storage") a frase precisa dizer o que é ("pausar gravação")
        pauseRx.find(core)?.let { m -> if (named || m.groupValues[1].isNotEmpty()) return guarded { pause(a) } }
        resumeRx.find(core)?.let { m -> if (m.groupValues[1].isNotEmpty() || (named && !core.contains("volt"))) return guarded { resume(a) } }
        clearRx.find(core)?.let { m -> if (named || m.groupValues[1].isNotEmpty()) return guarded { clear(a) } }
        if (helpRx.matches(core)) return help()
        if (todayRx.matches(core)) return guarded { today(a) }
        dateRx.find(core)?.let { m -> return guarded { dayOf(a, m) } }
        searchRx.find(core)?.let { m ->
            val term = m.groupValues[1].trim()
            if (named || !notMineRx.containsMatchIn(term)) return guarded { search(a, term) }
        }
        if (recentRx.matches(core)) return guarded { list(a, null) }
        if (crossRx.matches(core)) return guarded { cross(a, weekRx.containsMatchIn(core)) }
        sourceRx.find(core)?.let { m -> StoreLogic.find(m.groupValues[1])?.let { src -> return guarded { list(a, src.id) } } }
        if (named) StoreLogic.find(core.removePrefix("helio ").trim())?.let { src -> return guarded { list(a, src.id) } }
        if (statusRx.matches(core)) return guarded { status(a) }
        // disse "storage" e mais nada que eu conheça ("abrir storage", "como está o storage"): mostro como ele está
        return if (named) guarded { status(a) } else null
    }

    private fun mark(level: Int) = when (level) { 2 -> "🔴 "; 1 -> "🟡 "; else -> "" }

    private fun rowsOf(rows: List<StoreRow>): List<Pair<String, String>> = rows.map { r ->
        "${Fmt.dateTime(r.ts)} · ${StoreLogic.icon(r.source)} ${StoreLogic.label(r.source)}" to (mark(r.level) + r.title.ifBlank { r.kind })
    }

    private fun card(title: String, rows: List<StoreRow>) =
        ChatCard(title, rowsOf(rows), if (rows.any { it.level == 2 }) Tone.BAD else Tone.NEUTRAL, limit = 6)

    private fun paused(a: StoreAccess) = if (a.on) "" else " A gravação está pausada."

    fun status(a: StoreAccess): Reply {
        val s = a.stats()
        if (s.total == 0) return Reply(
            if (a.on) "Ainda não guardei nada. A gravação é automática: a cada 15 minutos entra uma amostra do celular, e cada alerta ou aviso meu (firewall, Bluetooth, rede, apps, arquivos, GitHub) vira um registro. Os pares de treino entram também."
            else "O Storage está vazio e a gravação está pausada. Nada entra até você retomar.",
            null, if (a.on) emptyList() else listOf(resumeButton()),
        )
        val head = if (a.on) "${s.total} registro(s) guardado(s), ${s.today} de hoje. A gravação é automática."
        else "⏸️ Gravação pausada. ${s.total} registro(s) guardado(s); nada novo entra até você retomar."
        val rows = buildList {
            s.first?.let { add("Desde" to Fmt.date(it)) }
            add("Espaço no celular" to Fmt.bytes(s.bytes))
            add("Gravação automática" to if (a.on) "ligada" else "pausada")
            s.bySource.forEach { (id, n) -> add("${StoreLogic.icon(id)} ${StoreLogic.label(id)}" to n.toString()) }
        }
        val actions = buildList {
            add(todayButton())
            add(crossButton())
            if (a.on) add(ChatAction("Pausar gravação", ChatAction.Kind.FILES, query = PAUSE, danger = true)) else add(resumeButton())
        }
        return Reply(head, ChatCard("Storage", rows, if (a.on) Tone.GOOD else Tone.NEUTRAL), actions)
    }

    private fun dayStart(a: StoreAccess, ts: Long) = StoreLogic.dayStart(ts, a.zone.getOffset(ts).toLong())

    /** "ontem", "anteontem", "dia 20", "20/11", "20/11/2026": o que entrou naquele dia. Dia sem mês = o mais recente que já passou. */
    private fun dayOf(a: StoreAccess, m: MatchResult): Reply {
        val now = a.now()
        val g = m.groupValues
        val cal = java.util.Calendar.getInstance(a.zone).apply { timeInMillis = dayStart(a, now) + DAY / 2 }
        when {
            g[1] == "ontem" -> cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
            g[1] == "anteontem" -> cal.add(java.util.Calendar.DAY_OF_MONTH, -2)
            else -> {
                val d = (g[2].ifEmpty { g[5] }).toIntOrNull() ?: 0
                val mo = (g[3].ifEmpty { g[6] }).toIntOrNull()
                val y = (g[4].ifEmpty { g[7] }).toIntOrNull()?.let { if (it < 100) 2000 + it else it }
                if (d !in 1..31 || (mo != null && mo !in 1..12)) return Reply("Não entendi a data. Exemplos: \"storage ontem\", \"storage dia 20\", \"storage 20/11\".")
                val today = cal.clone() as java.util.Calendar
                cal.isLenient = false
                val ok = runCatching {
                    if (y != null) cal.set(java.util.Calendar.YEAR, y)
                    if (mo != null) cal.set(java.util.Calendar.MONTH, mo - 1)
                    // sem mês: se o dia ainda não chegou neste mês, é o do mês passado; sem ano: se a data ainda não chegou, é a do ano passado
                    if (mo == null && d > today.get(java.util.Calendar.DAY_OF_MONTH)) cal.add(java.util.Calendar.MONTH, -1)
                    cal.set(java.util.Calendar.DAY_OF_MONTH, d)
                    cal.timeInMillis
                    if (mo != null && y == null && cal.after(today)) { cal.add(java.util.Calendar.YEAR, -1); cal.timeInMillis }
                }.isSuccess
                if (!ok) return Reply("Essa data não existe. Exemplos: \"storage ontem\", \"storage dia 20\", \"storage 20/11\".")
                if (cal.after(today)) return Reply("Esse dia ainda não chegou.")
            }
        }
        val from = dayStart(a, cal.timeInMillis)
        val to = dayStart(a, from + DAY + DAY / 2)
        val label = Fmt.date(from + DAY / 2)
        val rows = a.range(from, to, LIST)
        if (rows.isEmpty()) return Reply("Nenhum aviso guardado em $label (fora as amostras de rotina).", null, listOf(statusButton()))
        val many = if (rows.size >= LIST) "Os $LIST registros mais recentes de $label" else "${rows.size} registro(s) de $label"
        return Reply("$many, fora as amostras de rotina. Os mais novos primeiro.", card("Entrou em $label", rows))
    }

    private fun search(a: StoreAccess, term: String): Reply {
        if (term.length < 2) return Reply("Me diga o que procurar. Exemplo: \"storage buscar instagram\".")
        val rows = a.search(term, LIST)
        if (rows.isEmpty()) return Reply("Não achei \"$term\" nos registros mais recentes do Storage.", null, listOf(statusButton()))
        return Reply(
            (if (rows.size >= LIST) "Os $LIST registros mais recentes com \"$term\"." else "${rows.size} registro(s) com \"$term\".") + " Os mais novos primeiro.",
            card("Busca: $term", rows),
        )
    }

    private fun today(a: StoreAccess): Reply {
        val rows = a.recent(null, dayStart(a, a.now()), LIST)
        if (rows.isEmpty()) return Reply(
            "Hoje ainda não entrou nenhum aviso." + if (a.on) " As amostras do celular seguem entrando a cada 15 minutos." else paused(a),
            null, listOf(statusButton()),
        )
        val many = if (rows.size >= LIST) "Os $LIST registros mais recentes de hoje" else "${rows.size} registro(s) de hoje"
        return Reply("$many, fora as amostras de rotina. Os mais novos primeiro." + paused(a), card("Entrou hoje", rows))
    }

    private fun list(a: StoreAccess, source: String?): Reply {
        val rows = a.recent(source, 0L, LIST)
        val of = if (source == null) "" else " de ${StoreLogic.label(source)}"
        if (rows.isEmpty()) return Reply("Ainda não há registros$of no Storage." + paused(a), null, listOf(statusButton()))
        return Reply(
            (if (rows.size >= LIST) "Os $LIST registros mais recentes$of." else "${rows.size} registro(s)$of.") + " Os mais novos primeiro." + paused(a),
            card(if (source == null) "Últimos registros" else "${StoreLogic.icon(source)} ${StoreLogic.label(source)}", rows),
        )
    }

    private fun cross(a: StoreAccess, week: Boolean): Reply {
        val span = if (week) "nos últimos 7 dias" else "nas últimas 24 horas"
        val found = a.clusters(a.now() - if (week) 7 * DAY else DAY)
        if (found.isEmpty()) return Reply(
            "Nenhum cruzamento $span: não houve momento em que origens diferentes registraram algo juntas. Esse é o normal.",
            null, if (week) emptyList() else listOf(ChatAction("Ver a semana", ChatAction.Kind.ASK, query = "storage cruzamentos da semana")),
        )
        val rows = found.map { c ->
            "${Fmt.dateTime(c.start)} · ${c.sources.joinToString(" + ") { StoreLogic.label(it) }}" to
                StoreLogic.tidy(mark(c.level) + c.rows.joinToString(" → ") { it.title.ifBlank { StoreLogic.label(it.source) } }, 220)
        }
        val risky = found.count { it.level == 2 }
        return Reply(
            "${found.size} momento(s) $span em que origens diferentes registraram algo com menos de 5 minutos de diferença." +
                (if (risky > 0) " $risky com alerta grave (🔴): vale olhar primeiro." else " Nenhum com alerta grave."),
            ChatCard("Cruzamentos", rows, if (risky > 0) Tone.BAD else Tone.NEUTRAL, limit = 6),
        )
    }

    private fun pause(a: StoreAccess): Reply =
        if (!a.on) Reply("A gravação já está pausada.", null, listOf(resumeButton()))
        else Reply(
            "Pausar deixa o Storage sem registros novos até você retomar (o que já está guardado fica). Confirme que é você.",
            null, listOf(ChatAction("Pausar gravação", ChatAction.Kind.FILES, query = PAUSE, danger = true)),
        )

    private fun resume(a: StoreAccess): Reply {
        if (a.on) return Reply("A gravação automática já está ligada.", null, listOf(statusButton()))
        a.resume()
        return Reply("Gravação automática ligada de novo. ✓", null, listOf(statusButton()))
    }

    private fun clear(a: StoreAccess): Reply {
        val n = a.stats().total
        if (n == 0) return Reply("O Storage já está vazio.")
        return Reply(
            "Limpar apaga de vez os $n registro(s) do Storage (não passa pela quarentena). Confirme que é você.",
            null, listOf(ChatAction("Limpar com a digital", ChatAction.Kind.FILES, query = CLEAR, danger = true)),
        )
    }

    private fun help(): Reply = Reply(
        "No Storage fica tudo o que eu registro: amostras do celular a cada 15 minutos, cada alerta ou aviso meu, os pares de treino e o que você mandar anotar. É cifrado e não sai deste celular.",
        ChatCard(
            "O que pedir aqui",
            listOf(
                "storage" to "como ele está",
                "hoje" to "o que entrou hoje",
                "ontem" to "ou \"dia 20\", \"20/11\"",
                "últimos registros" to "os mais recentes",
                "registros do firewall" to "por origem (sistema, segurança, apps, rede, bluetooth, firewall, github, arquivos, treino, notas)",
                "buscar instagram" to "procura um texto nos registros",
                "anotar: troquei a senha do Wi-Fi" to "guarda uma nota sua",
                "cruzamentos" to "origens diferentes registrando juntas",
                "pausar gravação" to "com a digital",
                "limpar storage" to "com a digital",
            ),
        ),
        listOf(statusButton()),
    )
}
