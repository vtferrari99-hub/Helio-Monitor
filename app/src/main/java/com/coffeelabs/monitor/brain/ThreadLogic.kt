package com.coffeelabs.monitor.brain

/** Pergunta do Hélio esperando resposta: o que fazer no "sim" ([yes] = pedido a rodar) e de qual gancho ela veio. */
data class Expect(val yes: String?, val at: Long, val hook: String? = null, val fill: String? = null)

/** Do que se está falando: o último app citado ([entity], como ele se chama) e o pedido em que ele apareceu. */
data class Focus(val entity: String, val command: String, val at: Long, val turns: Int = 0)

/** Um dado de verdade do celular que pode virar gancho ("o firewall barrou 3 tentativas hoje. Quer ver?"). */
data class HookFact(val kind: String, val text: String, val ask: String, val weight: Int)

/**
 * Estado curto da conversa de um chat (fica só na memória; a trava de pânico zera).
 * [recentReplies] = últimas falas do Hélio neste chat. [sinceHook] = respostas desde o último gancho.
 * [hooksToday] = tipos de gancho já usados hoje. [muted] = tipos que você recusou (24 h). [quiet] = sem ganchos agora.
 */
data class Convo(
    val expect: Expect? = null,
    val focus: Focus? = null,
    val recentReplies: List<String> = emptyList(),
    val sinceHook: Int = 99,
    val hooksToday: Set<String> = emptySet(),
    val muted: Set<String> = emptySet(),
    val quiet: Boolean = false,
)

/**
 * Fio da conversa do Hélio, sem modelo: lembra da própria pergunta ("Quer outra?" → "sim"), de qual app se está
 * falando ("e o tiktok também", "bloqueia ele"), não repete as últimas falas e, de vez em quando, puxa assunto
 * com um dado de verdade do celular. Lógica pura (sem Android), para dar para testar.
 */
object ThreadLogic {

    /** A pergunta do Hélio vale por 2 minutos. */
    const val EXPECT_MS = 2 * 60_000L
    /** O app citado vale por 10 minutos ou 3 respostas. */
    const val FOCUS_MS = 10 * 60_000L
    const val FOCUS_TURNS = 3
    /** No máximo 1 gancho a cada 4 respostas. */
    const val HOOK_EVERY = 4
    /** Não repete nenhuma das últimas 10 falas do chat. */
    const val NO_REPEAT = 10

    fun norm(s: String): String =
        com.coffeelabs.monitor.util.HelioText.plain(s)
            .replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    // ---------- B1: fio da conversa ----------

    enum class Answer { YES, NO }

    private val yes = setOf(
        "sim", "s", "ss", "sim sim", "sim helio", "sim por favor", "claro", "claro que sim", "com certeza", "certeza", "pode", "pode sim", "pode ser",
        "quero", "quero sim", "quero mais", "bora", "bora la", "bora entao", "simbora", "vamos", "vamo", "manda", "manda ai", "manda ver", "manda bala",
        "manda outra", "outra", "mais uma", "mais", "conta outra", "conta mais", "mais uma ai", "outra ai", "uhum", "aham", "ahan", "isso", "isso mesmo",
        "yes", "fechado", "fechou", "demorou", "pode crer", "partiu", "opa", "ok pode", "positivo", "faz", "faca", "faz isso", "faca isso", "mostra",
        "mostra ai", "quero ver", "deixa eu ver", "ver", "👍", "👍🏻", "👍🏼", "👍🏽", "👍🏾", "👍🏿", "✅",
    )
    private val no = setOf(
        "nao", "n", "nn", "nao obrigado", "nao valeu", "nao precisa", "agora nao", "depois", "mais tarde", "outra hora", "deixa", "deixa pra la",
        "deixa quieto", "esquece", "chega", "ja deu", "por hoje chega", "nao quero", "cancela", "dispenso", "passo", "👎",
    )

    /** "sim"/"não" (e jeitos parecidos) para a pergunta do Hélio. null = a frase é outra coisa. */
    fun classify(raw: String): Answer? {
        val q = norm(raw).removeSuffix(" helio").removePrefix("helio ").trim()
        return when (q) {
            in yes -> Answer.YES
            in no -> Answer.NO
            else -> null
        }
    }

    private val filler = setOf(
        "e", "o", "a", "os", "as", "de", "do", "da", "dos", "das", "que", "sao", "e ai", "ai", "entao", "me", "diz", "dizer", "fala", "falar", "conta",
        "contar", "mostra", "mostrar", "isso", "esse", "esses", "essa", "essas", "pra", "para", "helio", "por", "favor", "um", "uma", "eles", "elas",
        "ele", "ela", "foi", "foram", "era", "eram", "quais", "qual", "quem", "quando", "como", "onde", "quanto", "quantos", "ver", "sabe", "sei",
    )
    private val askWords = setOf("quem", "quais", "qual", "quando", "como", "onde", "quanto", "quantos", "mostra", "mostrar", "ver", "conta", "fala", "diz")

    /**
     * A pergunta curta só repete o que o Hélio acabou de oferecer ("Sei dizer quem e a que horas." → "quem são e que horas?").
     * Vale como "sim": todas as palavras de conteúdo da pergunta aparecem na oferta; sem conteúdo, precisa ser uma pergunta ("quem?").
     */
    fun echoes(raw: String, offer: String?): Boolean {
        if (offer.isNullOrBlank()) return false
        val cut = Regex("[^a-z0-9-]+")
        val q = norm(raw).split(cut).filter { it.isNotEmpty() }
        if (q.isEmpty() || q.size > 8) return false
        val o = norm(offer).split(cut).filter { it.isNotEmpty() }.toSet()
        fun inOffer(w: String) = w in o || w.removeSuffix("s") in o || "${w}s" in o
        val content = q.filter { it !in filler }
        if (content.isEmpty()) return q.any { it in askWords } && q.any { it in o }
        return content.all { inOffer(it) } && q.any { it in askWords }
    }

    /** A pergunta ainda vale? */
    fun live(e: Expect?, now: Long): Expect? = e?.takeIf { now - it.at in 0..EXPECT_MS }

    private val noLines = listOf("Beleza, fica pra próxima. 👍", "Tranquilo, deixo quieto.", "Combinado. Tô por aqui se precisar.", "Firmeza, sem problema.")

    fun noLine(seed: Int, recent: List<String>): String = pickFresh(noLines, seed, recent)

    // ---------- B2: lembrar do que está falando ----------

    /** Nomes de app que também são palavras comuns: não viram "o app de que estamos falando". */
    private val generic = setOf(
        "helio", "camera", "telefone", "mensagens", "contatos", "configuracoes", "relogio", "calendario", "calculadora", "galeria", "arquivos",
        "internet", "clima", "notas", "lembretes", "musica", "fotos", "email", "jogos", "loja", "tv", "radio", "saude", "carteira", "dicionario",
        "gravador", "tempo", "mapas", "maps", "chrome", "drive", "google", "play store", "galaxy store", "meus arquivos", "samsung notes", "bixby",
        "assistente", "game launcher", "smartthings", "modo", "teclado", "dados", "rede", "bateria", "seguranca",
    )

    private fun wordIn(hay: String, w: String) = Regex("(?:^| )${Regex.escape(w)}(?: |$)").containsMatchIn(hay)

    /** O app citado na frase (o nome mais longo que aparece inteiro). null = nenhum. [labels] = nomes dos apps instalados. */
    fun findApp(raw: String, labels: List<String>): String? {
        val q = norm(raw)
        return labels.asSequence().map { it to norm(it) }
            .filter { (_, n) -> n.length >= 3 && n !in generic && wordIn(q, n) }
            .maxByOrNull { it.second.length }?.first
    }

    fun liveFocus(f: Focus?, now: Long): Focus? = f?.takeIf { now - it.at in 0..FOCUS_MS && it.turns <= FOCUS_TURNS }

    private val andRx = Regex("^(?:e |mas e |e agora )?(?:(?:o|a|no|na|do|da|pro|pra) )?(?:app |aplicativo )?(.+?)(?: tambem| tb| tbm| tambem h[eé]lio)?$")
    private val pronRx = Regex("(?:^| )(dele|dela|nele|nela|ele|ela|esse app|esse aplicativo|esse ai|esse aplicativo ai|esse app ai)(?= |$)")

    /**
     * Frase que só faz sentido com o assunto anterior vira o pedido inteiro:
     * - "e o tiktok também?" depois de "bloquear instagram em segundo plano" → "bloquear tiktok em segundo plano"
     * - "libera ele" / "bloqueia ele também" → com o nome do último app citado.
     * null = a frase se entende sozinha.
     */
    fun rewrite(raw: String, focus: Focus?, labels: List<String>, now: Long): String? {
        val f = liveFocus(focus, now) ?: return null
        val q = norm(raw)
        if (q.isEmpty() || q.split(' ').size > 8 || "voce" in q) return null
        val ent = norm(f.entity)
        val cmd = norm(f.command)
        if (!wordIn(cmd, ent)) return null
        // "e o tiktok também", "o kwai também", "e no whatsapp?"
        val chained = q.startsWith("e ") || q.endsWith(" tambem") || q.endsWith(" tb") || q.endsWith(" tbm")
        if (chained) andRx.matchEntire(q)?.let { m ->
            val other = m.groupValues[1].trim()
            val app = findApp(other, labels)
            if (app != null && norm(app) == other && norm(app) != ent) return cmd.replace(Regex("(?:^| )${Regex.escape(ent)}(?= |$)")) { it.value.replace(ent, norm(app)) }
        }
        // "bloqueia ele", "libera ele também", "e a internet dele?"
        val p = pronRx.find(q) ?: return null
        val rest = q.replace(pronRx, " ").replace(Regex("\\b(?:tambem|tb|tbm)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        if (rest.isEmpty() || rest == "e") return null
        val with = when (p.groupValues[1]) {
            "dele", "dela" -> "do ${f.entity.lowercase()}"
            "nele", "nela" -> "no ${f.entity.lowercase()}"
            else -> f.entity.lowercase()
        }
        return q.replace(pronRx) { " $with" }.replace(Regex("\\b(?:tambem|tb|tbm)\\b"), " ").replace(Regex("\\s+"), " ").trim().removePrefix("e ").trim()
    }

    // ---------- B3: conversa solta com variação ----------

    /** Falas que são "a mesma coisa": quando uma acabou de sair, o Hélio usa outra do grupo. */
    val groups: List<List<String>> = listOf(
        // risada
        listOf("😄 Essa vai pro repertório.", "Kkk boa! Quer outra?", "😄 Rir faz bem. O celular segue tranquilo, aliás.", "Kkkk fico feliz que curtiu.", "😂 Tô ficando bom nisso. Quer outra?", "Hahaha, essa é das boas."),
        // não
        listOf("Tudo bem, fica para depois. 👍", "Sem problema. Se mudar de ideia, é só falar.", "Combinado, deixo quieto.") + noLines,
        // "tá aí?"
        listOf("Estou aqui.", "Sempre por aqui.", "Presente. O que precisa?", "Na escuta.", "Tô aqui, de olho em tudo."),
        // elogio
        listOf("Valeu! 🙂", "Fico feliz em ajudar.", "Estamos juntos.", "Tamo junto! 👊", "Opa, valeu! É pra isso que eu tô aqui."),
        // espera
        listOf("Sem pressa. Estou aqui.", "Tranquilo, eu espero.", "De boa, fico na espera."),
        // "sim" sem pergunta
        listOf("Certo! Me diz o que você quer que eu faça.", "Bora! O que vai ser?", "Tô pronto. Manda o pedido."),
    )

    private fun pickFresh(options: List<String>, seed: Int, recent: List<String>): String {
        val r = recent.takeLast(NO_REPEAT).toSet()
        val start = Math.floorMod(seed, options.size)
        return (options.indices).map { options[(start + it) % options.size] }.firstOrNull { it !in r } ?: options[start]
    }

    /** Se a fala saiu há pouco neste chat, troca por outra do mesmo grupo. Fala fora dos grupos fica como está. */
    fun vary(text: String, recent: List<String>, seed: Int): String {
        if (text !in recent.takeLast(NO_REPEAT)) return text
        val g = groups.firstOrNull { text in it } ?: return text
        return pickFresh(g, seed, recent)
    }

    /** Escolhe, numa lista, uma fala que não saiu nas últimas 10 (piadas, por exemplo). */
    fun fresh(options: List<String>, seed: Int, recent: List<String>): String = pickFresh(options, seed, recent)

    /** Reação solta ("nada", "aff", "sério?", "nossa"): uma frase curta no jeito do Hélio. null = não é reação. */
    fun reaction(raw: String, seed: Int, recent: List<String>): String? {
        val q = norm(raw)
        val lines = when (q) {
            "nada", "nada nao", "nada demais", "nada nao helio", "so isso", "era so isso" ->
                listOf("Beleza. Tô de vigia por aqui.", "Suave. Se precisar, só chamar.", "Tranquilo, sigo de olho.")
            "tanto faz", "sei la", "sla", "whatever", "qualquer um", "qualquer coisa" ->
                listOf("Então eu escolho: tá tudo seguro, bora manter assim. 😄", "Justo. Quando bater a dúvida, me chama.", "Sem pressão. Tô aqui.")
            "hmm", "hm", "hum", "humm", "hmmm", "ah", "ahh", "aham entendi", "ata", "ah ta", "ah ok", "ahh ta" ->
                listOf("Ficou alguma dúvida? Pode mandar.", "Se quiser, eu explico de outro jeito.", "Tô aqui se precisar de mais alguma coisa.")
            "aff", "afe", "affe", "pff", "putz", "poxa", "poxa vida", "que saco", "droga" ->
                listOf("Eita. O que rolou? Se for coisa do celular, eu resolvo.", "Xi. Me conta que eu vejo o que dá pra fazer.", "Respira. Me diz o que pegou.")
            "serio", "serio mesmo", "jura", "e mesmo", "mentira", "nao acredito", "e serio" ->
                listOf("Sério. Eu só falo do que eu vi de verdade.", "Juro. Se quiser, te mostro os dados.", "Palavra de guardião.")
            "nossa", "caramba", "eita", "vish", "vixe", "oxe", "uau", "wow", "que isso", "caraca", "nossa senhora", "mds", "meu deus" ->
                listOf("Pois é! 😄", "Eu também me surpreendo às vezes.", "Né? Tô de olho em tudo isso por você.")
            "pois e", "ne", "verdade", "faz sentido", "interessante", "que massa", "show de bola", "legal isso", "bom saber" ->
                listOf("É isso aí. 👊", "Fico feliz que ajudou.", "Tamo junto. Qualquer coisa, chama.")
            else -> return null
        }
        return pickFresh(lines, seed, recent)
    }

    // ---------- B4: gancho que puxa assunto ----------

    private val hookLead = listOf("Falando nisso,", "Aliás,", "Ah, e", "E olha só:")

    /** Escolhe o gancho: segurança antes de estado do celular, um de cada tipo por dia, nunca em alerta. */
    fun pickHook(facts: List<HookFact>, c: Convo, alert: Boolean): HookFact? {
        if (alert || c.quiet || c.sinceHook < HOOK_EVERY) return null
        return facts.filter { it.kind !in c.hooksToday && it.kind !in c.muted }.maxByOrNull { it.weight }
    }

    /** Junta o gancho à resposta: "😄 Essa vai pro repertório. Falando nisso, o firewall barrou 3 tentativas hoje. Quer ver?" */
    fun withHook(text: String, h: HookFact, seed: Int): String = "$text ${hookLead[Math.floorMod(seed, hookLead.size)]} ${h.text}"
}
