package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.Study
import com.coffeelabs.monitor.brain.StudyBook
import com.coffeelabs.monitor.brain.StudyFacts

/** A biblioteca do Hélio (o que ele já pesquisou) e os temas que ele estuda sozinho toda semana. */
class StudyAccess(
    val book: () -> StudyBook,
    /** Muda a biblioteca e grava (criptografada, só no celular). Devolve como ficou. */
    val update: ((StudyBook) -> StudyBook) -> StudyBook,
    /** Trancada pela trava de pânico, junto com as memórias. */
    val locked: Boolean,
    /** O conector "Pesquisa profunda" está ligado? (sem ele o Hélio não estuda sozinho) */
    val canSearch: () -> Boolean,
    /** Agenda (ou cancela) o estudo semanal conforme os temas que existem. */
    val schedule: () -> Unit,
    /** Estuda agora, em segundo plano, os temas que estão na vez. */
    val runNow: () -> Unit,
    val now: () -> Long = { System.currentTimeMillis() },
    /** O tema tem dado pessoal (e-mail, telefone, senha, endereço da rede)? Esses não viram tema de estudo. */
    val leaks: (String) -> Boolean = { false },
)

/**
 * Autodidata: "o que você sabe sobre X?" responde do que já foi pesquisado (sem internet);
 * "estude X" faz o Hélio refazer a pesquisa toda semana e avisar das novidades.
 * Ele só estuda os temas que VOCÊ deu. Tudo aqui veio de sites: aparece com fonte e data, e nunca vira ação.
 */
object StudySkill {
    private const val ABOUT = "(?:sobre|de|do|da|dos|das)"
    private val listRx = Regex("^(?:(?:ver|mostrar|mostra|abrir) )?(?:as )?(?:minhas pesquisas|minha biblioteca|biblioteca|pesquisas guardadas|pesquisas salvas)$|^o que (?:voce|vc) (?:ja )?(?:pesquisou|estudou|aprendeu)$")
    private val knowSoftRx = Regex("^o que (?:voce|vc) (?:ja )?sabe $ABOUT (.+)$")
    private val knowRx = Regex("^(?:o que (?:voce|vc) (?:ja )?(?:aprendeu|pesquisou|estudou|guardou)|lembra d?a pesquisa|(?:ver|mostrar|mostra|abrir|abre) (?:a )?pesquisa) $ABOUT (.+)$")
    private val forgetAllRx = Regex("^(confirmar )?(?:esquecer|esqueca|esquece|apagar|apaga|apague|limpar|limpa|limpe) (?:(?:todas )?(?:as )?(?:minhas )?pesquisas|(?:a |minha )?biblioteca)$")
    private val forgetRx = Regex("^(?:esquecer|esqueca|esquece|apagar|apaga|apague|remover|remove|remova) (?:a )?pesquisa (?:$ABOUT )?(.+)$")
    private val pinRx = Regex("^(des)?(?:fixar|fixa|fixe) (?:a )?pesquisa (?:$ABOUT )?(.+)$")
    private val stopRx = Regex("^(?:parar|pare|para) de (?:estudar|acompanhar) (?:$ABOUT |o tema )?(.+)$")
    private val topicsRx = Regex("^(?:o que (?:voce|vc) (?:esta estudando|estuda)|meus temas|temas de estudo|meus estudos|quais (?:sao )?(?:os )?(?:meus )?temas(?: de estudo)?)$")
    private val nowRx = Regex("^(?:estudar agora|estude agora|estuda agora|atualizar (?:os )?(?:meus )?estudos|atualizar (?:as )?(?:minhas )?pesquisas)$")
    private val studyRx = Regex("^(?:h[eé]lio )?(?:estudar|estude|estuda|acompanhe o tema|acompanhar o tema) (?:(?:toda semana|sempre) )?(?:$ABOUT |o tema )?(.+?)(?: toda semana| semanalmente| por conta propria| sozinho)?$")

    /** É com a biblioteca? ("o que você sabe sobre X" só conta quando X está guardado: senão segue o caminho de sempre). */
    fun matches(q: String, a: StudyAccess): Boolean {
        val t = q.trim()
        if (listOf(listRx, knowRx, forgetAllRx, forgetRx, pinRx, stopRx, topicsRx, nowRx, studyRx).any { it.matches(t) }) return true
        return knowSoftRx.find(t)?.let { m -> !a.locked && runCatching { a.book().find(m.groupValues[1])?.quotes?.isNotEmpty() == true }.getOrDefault(false) } ?: false
    }

    /** O tema como você escreveu (com acentos e maiúsculas). */
    private fun asWritten(raw: String, topic: String): String {
        val words = raw.trim().trimEnd('?', '.', '!').split(Regex("\\s+"))
        val want = StudyBook.key(topic)
        // qualquer trecho seguido da frase que seja o tema ("Estude golpes no WhatsApp toda semana")
        for (size in words.size downTo 1) for (start in 0..words.size - size) {
            val part = words.subList(start, start + size).joinToString(" ")
            if (StudyBook.key(part) == want) return part.trim(':', ',', ' ')
        }
        return topic
    }

    fun answer(q: String, a: StudyAccess, raw: String = q): Reply {
        val t = q.trim()
        if (a.locked) return Reply(
            "A biblioteca está trancada junto com as memórias. Nada foi apagado: abre com a sua digital.",
            null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)),
        )
        val now = a.now()
        val book = a.book()
        fun topicOf(m: MatchResult, g: Int = 1) = asWritten(raw, m.groupValues[g].trim()).take(120)

        if (listRx.matches(t)) return list(book, now)
        if (topicsRx.matches(t)) return topics(book, now, a.canSearch())
        if (nowRx.matches(t)) {
            if (book.weekly.isEmpty()) return Reply("Ainda não tenho tema de estudo. Me dê um: \"estude golpes no WhatsApp\".")
            if (!a.canSearch()) return needConnector()
            a.runNow()
            return Reply("Fechou, comecei a estudar ${book.weekly.joinToString(", ") { "\"${it.topic}\"" }} em segundo plano. Se aparecer novidade, eu te aviso por notificação.")
        }
        forgetAllRx.find(t)?.let { m ->
            if (book.items.isEmpty()) return Reply("A biblioteca já está vazia.")
            if (m.groupValues[1].isEmpty()) return Reply(
                "Apagar as ${book.items.size} pesquisas guardadas e parar todos os estudos?",
                null, listOf(ChatAction("Sim, apagar tudo", ChatAction.Kind.ASK, danger = true, query = "confirmar apagar todas as pesquisas")),
            )
            a.update { it.cleared() }
            a.schedule()
            return Reply("Pronto. Biblioteca vazia e nenhum tema em estudo.")
        }
        forgetRx.find(t)?.let { m ->
            val s = book.find(m.groupValues[1]) ?: return Reply("Não tenho pesquisa guardada sobre \"${topicOf(m)}\". Diga \"minhas pesquisas\" para ver a lista.")
            a.update { it.removed(s.topic) }
            a.schedule()
            return Reply("Pronto, esqueci a pesquisa sobre \"${s.topic}\"." + if (s.weekly) " Também parei de estudar esse tema." else "")
        }
        pinRx.find(t)?.let { m ->
            val on = m.groupValues[1].isEmpty()
            val s = book.find(m.groupValues[2]) ?: return Reply("Não tenho pesquisa guardada sobre \"${topicOf(m, 2)}\".")
            a.update { it.pinned(s.topic, on) }
            return Reply(if (on) "Fixei \"${s.topic}\": o limite da biblioteca não apaga essa." else "Desafixei \"${s.topic}\".")
        }
        stopRx.find(t)?.let { m ->
            val s = book.find(m.groupValues[1])?.takeIf { it.weekly } ?: return Reply("Não estou estudando \"${topicOf(m)}\". Diga \"meus temas\" para ver o que eu estudo.")
            a.update { it.weekly(s.topic, false, now) ?: it }
            a.schedule()
            return Reply("Fechou, parei de estudar \"${s.topic}\". O que eu já guardei continua na biblioteca.")
        }
        (knowRx.find(t) ?: knowSoftRx.find(t))?.let { m ->
            val s = book.find(m.groupValues[1])?.takeIf { it.quotes.isNotEmpty() }
            val topic = topicOf(m)
            return if (s != null) StudyView.render(s, now)
            else Reply(
                "Ainda não pesquisei \"$topic\". Quer que eu pesquise agora?",
                null, listOf(ChatAction("Pesquisar agora", ChatAction.Kind.ASK, query = "pesquisa profunda sobre $topic")),
            )
        }
        studyRx.find(t)?.let { m ->
            val topic = topicOf(m)
            if (topic.length < 3 || com.coffeelabs.monitor.brain.DeepLogic.terms(topic).isEmpty()) return Reply("Qual tema eu estudo? Ex.: \"estude golpes no WhatsApp\".")
            if (a.leaks(topic)) return Reply("Esse tema tem um dado pessoal (e-mail, telefone, senha ou endereço da sua rede). Não estudo isso: iria para a internet toda semana.")
            if (book.find(topic)?.takeIf { StudyBook.key(it.topic) == StudyBook.key(topic) }?.weekly == true) return Reply("Já estou estudando \"$topic\" toda semana. Para ver o que eu sei: \"o que você sabe sobre $topic\".")
            val next = book.weekly(topic, true, now) ?: return Reply(
                "Já estudo ${StudyBook.MAX_WEEKLY} temas, que é o meu limite. Tire um antes: \"pare de estudar <tema>\". Hoje: ${book.weekly.joinToString(", ") { it.topic }}.",
            )
            a.update { it.weekly(topic, true, now) ?: next }
            a.schedule()
            if (!a.canSearch()) return Reply(
                "Anotei \"$topic\" como tema de estudo. Só falta ligar o conector \"Pesquisa profunda\": sem ele eu não vou à internet.",
                null, listOf(ChatAction("Ligar conector", ChatAction.Kind.ASK, query = "ligar conector pesquisa")),
            )
            a.runNow()
            return Reply("Fechou! Vou estudar \"$topic\" toda semana, no Wi-Fi e carregando, e te aviso quando aparecer novidade. O primeiro estudo já começou. Para parar: \"pare de estudar $topic\".")
        }
        return Reply("Diga \"minhas pesquisas\" para ver a biblioteca ou \"estude <tema>\" para eu estudar um tema toda semana.")
    }

    private fun needConnector() = Reply(
        "Para estudar eu preciso do conector \"Pesquisa profunda\" ligado. Sem ele eu não vou à internet.",
        null, listOf(ChatAction("Ligar conector", ChatAction.Kind.ASK, query = "ligar conector pesquisa")),
    )

    private fun list(book: StudyBook, now: Long): Reply {
        if (book.items.isEmpty()) return Reply("A biblioteca está vazia. Faça uma \"pesquisa profunda sobre <tema>\" e eu guardo, ou diga \"estude <tema>\" para eu estudar sozinho toda semana.")
        val rows = book.items.sortedByDescending { it.time }.map { s ->
            ((if (s.weekly) "📚 " else if (s.pinned) "📌 " else "") + s.topic.take(48)) to (StudyBook.age(s.time, now) + if (StudyBook.stale(s, now)) " ⚠" else "")
        }
        val weekly = book.weekly.size
        return Reply(
            "Tenho ${book.items.size} ${if (book.items.size == 1) "pesquisa guardada" else "pesquisas guardadas"}" + (if (weekly > 0) ", $weekly em estudo semanal (📚)" else "") +
                ". Para abrir uma: \"o que você sabe sobre <tema>\". Para apagar: \"esquecer pesquisa sobre <tema>\".",
            ChatCard("Biblioteca do Hélio", rows, limit = 8),
        )
    }

    private fun topics(book: StudyBook, now: Long, canSearch: Boolean): Reply {
        if (book.weekly.isEmpty()) return Reply("Ainda não estudo nenhum tema sozinho. Me dê um: \"estude golpes no WhatsApp\". Eu refaço a pesquisa toda semana e te aviso das novidades.")
        val rows = book.weekly.map { s -> s.topic.take(48) to (if (s.time <= 0) "na fila" else StudyBook.age(s.time, now) + if (s.lastNew > 0) " · ${s.lastNew} ${if (s.lastNew == 1) "novidade" else "novidades"}" else "") }
        return Reply(
            "Estudo ${book.weekly.size} de ${StudyBook.MAX_WEEKLY} temas, uma vez por semana, no Wi-Fi e carregando." + if (canSearch) "" else " Atenção: o conector \"Pesquisa profunda\" está desligado, então estou parado.",
            ChatCard("Temas de estudo", rows),
            listOf(ChatAction("Estudar agora", ChatAction.Kind.ASK, query = "estudar agora")),
        )
    }
}

/** Como uma pesquisa guardada aparece na conversa (usado pela biblioteca e pela pesquisa profunda). */
object StudyView {
    const val SHOWN = 4

    fun render(s: Study, now: Long, lead: String? = null, room: String? = null): Reply {
        val facts = StudyFacts.of(s, SHOWN)
        if (facts.isEmpty()) return Reply(
            "Tenho a pesquisa sobre \"${s.topic}\" (${StudyBook.age(s.time, now)}), mas guardei só trechos cortados no meio. Pesquise de novo para guardar frases inteiras.",
            null,
            listOf(ChatAction("Pesquisar de novo", ChatAction.Kind.ASK, query = "confirmar pesquisa profunda ${s.topic}")),
            room = room,
        )
        val total = StudyFacts.count(s)
        val urls = facts.map { it.url }.distinct()
        val body = StringBuilder(lead ?: "O que eu guardei sobre \"${s.topic}\"")
        body.append(" (pesquisado ${StudyBook.age(s.time, now)}").append(if (s.weekly) ", em estudo semanal" else "").append("):\n")
        facts.forEach { q -> body.append("\n• ").append(q.text).append(" [").append(urls.indexOf(q.url) + 1).append(']') }
        if (total > facts.size) body.append("\n\nTenho $total frases inteiras sobre o tema; mostro as ${facts.size} que mais falam dele.")
        body.append("\n\nSão frases dos próprios sites, sem reescrever: eu guardo e mostro a origem, não confirmo se é verdade.")
        if (StudyBook.stale(s, now)) body.append(" Tem mais de 30 dias: pode estar desatualizado.")
        val sources = urls.mapIndexed { i, u -> facts.first { it.url == u }.let { "[${i + 1}] ${it.title.take(60)}" to it.site } }
        return Reply(
            body.toString(),
            ChatCard("Fontes", sources),
            urls.take(3).mapIndexed { i, u -> ChatAction("Abrir [${i + 1}]", ChatAction.Kind.LINK, url = u) } +
                ChatAction("Pesquisar de novo", ChatAction.Kind.ASK, query = "confirmar pesquisa profunda ${s.topic}"),
            room = room,
        )
    }
}
