package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.DeepLogic
import com.coffeelabs.monitor.brain.DeepReport

/** O que a pesquisa profunda precisa: o conector, o modo offline e quem roda a busca (rede: fora da tela). */
class DeepAccess(
    val enabled: () -> Boolean,
    val offline: () -> Boolean,
    val enable: () -> Unit,
    val search: (String) -> DeepReport,
    /** Já estou no chat Pesquisas? (ou as memórias estão trancadas: aí respondo onde você está) */
    val inResearch: Boolean,
    /** O que a biblioteca já tem sobre o tema (null = nada, ou biblioteca trancada). */
    val known: (String) -> com.coffeelabs.monitor.brain.Study? = { null },
    /** Guarda a pesquisa na biblioteca. Devolve quantos trechos eram novidade, ou -1 se não guardou. */
    val save: (DeepReport, String) -> Int = { _, _ -> -1 },
    val now: () -> Long = { System.currentTimeMillis() },
)

/**
 * Pesquisa profunda: "pesquisa profunda sobre energia solar", "pesquisar a fundo ...".
 * O Hélio busca o tema, lê várias páginas e mostra os trechos principais com as fontes.
 * Não há IA: ele não interpreta nem confirma o que os sites dizem, só reúne e mostra de onde veio.
 */
object DeepSkill {
    const val ROOM = "pesquisas"
    const val TOPIC = "Pesquisa profunda"

    private const val P = "(?:pesquisa|busca|investigacao|analise)"
    private val askRx = listOf(
        Regex("^(?:h[eé]lio[, ]+)?(?:(?:fazer|faca|faz|quero|rodar|roda|rode|iniciar|inicia|comecar)\\s+)?(?:uma\\s+)?$P\\s+(?:profunda|completa|aprofundada|detalhada|a fundo)(?:\\s+(?:sobre|de|do|da|dos|das|em|no|na)\\b)?[\\s:]*(.*)$"),
        Regex("^(?:h[eé]lio[, ]+)?(?:pesquisar|pesquise|pesquisa|buscar|busque|investigar|investigue|investiga|estudar|estude)\\s+(?:a fundo|profundamente|em profundidade|detalhadamente|tudo)(?:\\s+(?:sobre|de|do|da|dos|das|em|no|na)\\b)?[\\s:]*(.*)$"),
        Regex("^(?:h[eé]lio[, ]+)?confirmar pesquisa profunda[\\s:]+(.+)$"),
    )

    /** O tema pedido. null = não é pedido de pesquisa profunda; "" = pediu, mas não disse o tema. */
    fun topicOf(q: String): String? {
        for (rx in askRx) rx.find(q.trim())?.let { return it.groupValues[1].trim().trimEnd('?', '.', '!').trim() }
        return null
    }

    fun matches(q: String) = topicOf(q) != null

    private fun norm(s: String) =
        com.coffeelabs.monitor.util.HelioText.plain(s).replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** O tema como você escreveu (com acentos e maiúsculas): o final da frase que corresponde ao tema achado. */
    private fun asWritten(raw: String, topic: String): String {
        val words = raw.trim().trimEnd('?', '.', '!').split(Regex("\\s+"))
        for (k in 1..words.size) {
            val tail = words.takeLast(k).joinToString(" ")
            if (norm(tail) == topic) return tail.trim(':', ',', ' ')
        }
        return topic
    }

    /** [q] = a frase sem acentos e pontuação (para reconhecer o pedido); [raw] = como você escreveu. */
    fun answer(q: String, a: DeepAccess, raw: String = q): Reply {
        val room = if (a.inResearch) null else ROOM
        val topic = topicOf(q).orEmpty().let { if (it.length < 3) it else asWritten(raw, it).take(DeepLogic.MAX_QUERY) }
        if (topic.length < 3 || DeepLogic.terms(topic).isEmpty()) return Reply(
            "Pesquisa profunda: eu busco o tema, leio várias páginas e te mostro os trechos principais com as fontes. Sobre o que você quer? Ex.: \"pesquisa profunda sobre energia solar\".",
        )
        val confirming = Regex("^(?:h[eé]lio )?confirmar pesquisa profunda\\b").containsMatchIn(q.trim())
        // já pesquisei isso há pouco: respondo do que tenho, sem ir à internet ("Pesquisar de novo" força)
        if (!confirming) a.known(topic)?.takeIf { it.quotes.isNotEmpty() && com.coffeelabs.monitor.brain.StudyBook.key(it.topic) == com.coffeelabs.monitor.brain.StudyBook.key(topic) && !com.coffeelabs.monitor.brain.StudyBook.stale(it, a.now()) }
            ?.let { return StudyView.render(it, a.now(), lead = "Já pesquisei \"${it.topic}\" e guardei", room = room) }
        if (a.offline()) return Reply("O modo offline do Hélio está ligado, então não pesquiso nada. Para voltar: \"ligar internet do Hélio\".")
        // 1.20.1: ligar o conector é com a digital, na aba APIs (nem o "confirmar" nem a voz ligam sozinhos)
        if (!a.enabled()) return Reply(
            "Para a pesquisa profunda eu preciso do conector \"Pesquisa profunda\" ligado. É o único que abre sites fora da minha lista fixa, então veja o que sai do celular:\n" +
                "• o tema \"$topic\" vai para o DuckDuckGo e a Wikipédia;\n" +
                "• os sites dos resultados veem só o endereço de internet do celular (como quando você abre no navegador).\n" +
                "O que eu NÃO faço: não rodo nada das páginas, não guardo cookies, não abro a sua rede de casa e não baixo arquivos. " +
                "Ligar é com a sua digital: abri as APIs. Ligue \"Pesquisa profunda\" e me peça de novo.",
            apis = true,
        )
        val r = a.search(topic)
        if (r.quotes.isEmpty()) return Reply(
            r.note ?: "Pesquisei \"$topic\" em ${pages(r.tried)}, mas nenhuma falava claramente do tema. Tente com outras palavras ou um tema mais específico.",
            room = room,
        )
        val body = StringBuilder("Pesquisa profunda: $topic\n")
        body.append("Li ${pages(r.tried)}; ${r.sources.size} ${if (r.sources.size == 1) "falava" else "falavam"} do tema.\n")
        r.note?.let { body.append(it).append('\n') }
        r.quotes.forEach { body.append("\n• ").append(it.text).append(" [").append(it.source).append(']') }
        body.append("\n\nSão trechos dos próprios sites: eu reúno e mostro a origem, não confirmo se é verdade. Confira nas fontes.")
        val news = runCatching { a.save(r, topic) }.getOrDefault(-1)
        if (news >= 0) body.append(" Guardei na biblioteca" + (if (news in 1 until r.quotes.size) " ($news ${if (news == 1) "trecho novo" else "trechos novos"})" else "") + ": \"o que você sabe sobre $topic\".")
        return Reply(
            body.toString(),
            ChatCard("Fontes", r.sources.map { "[${it.n}] ${it.title.take(60)}" to it.site }),
            r.sources.take(4).map { ChatAction("Abrir [${it.n}]", ChatAction.Kind.LINK, url = it.url) },
            room = room,
        )
    }

    private fun pages(n: Int) = if (n == 1) "1 página" else "$n páginas"
}
