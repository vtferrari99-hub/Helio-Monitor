package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.SenseDecision
import com.coffeelabs.monitor.brain.SenseGuess
import com.coffeelabs.monitor.brain.SenseLogic

/** O cérebro do Hélio (EmbeddingGemma) visto pela conversa. */
class SenseAccess(
    val installed: Boolean,
    val enabled: Boolean,
    val installing: Boolean,
    /** O motor está carregado agora (na memória do celular). */
    val loaded: Boolean,
    /** Quantos exemplos e pesquisas já têm vetor. */
    val learned: () -> Int,
    /** Quantos exemplos ele tem para comparar (de fábrica + seus). */
    val examples: () -> Int,
    /** Tempo da última pergunta ao cérebro, em ms (-1 = ainda não perguntou). */
    val lastMs: Long,
    /** Último problema do motor (ex.: não abriu neste celular). */
    val lastError: String?,
    /** O arquivo do modelo está na pasta Download (instala sem internet). */
    val inDownloads: Boolean,
    /** Pedidos mais parecidos com a frase. null = cérebro fora (não instalado, desligado ou o motor não abriu). */
    val guess: (String) -> List<SenseGuess>?,
    /** Pesquisa guardada mais parecida com a frase: (tema, quanto parece). null = cérebro fora ou biblioteca vazia/trancada. */
    val study: (String) -> Pair<String, Float>?,
    /** Instala em segundo plano (pasta Download ou download); o resultado chega como mensagem do Hélio. */
    val install: () -> Unit,
    val remove: () -> Unit,
    val setEnabled: (Boolean) -> Unit,
    /** Cérebro em trechos (1.26.0): os trechos do manual e dos chats mais parecidos com a frase. null = cérebro fora. */
    val passages: (String) -> List<Pair<String, Double>>? = { null },
)

/**
 * Cérebro do Hélio, camada 1 (0.69.0): entende pelo SENTIDO o que as regras não entenderam.
 * - Muito parecido com um pedido só: segue ele, avisando como entendeu ("Entendi: …"). Ação que pede toque ou digital
 *   não dispara sozinha: vira botão "Confirmar".
 * - Meio parecido: até 3 palpites como botões; o que você tocar vira exemplo (correção) na hora.
 * - Nada parecido: procura na biblioteca de pesquisas pelo sentido; senão segue para a busca de sempre.
 * Comandos: "instalar cérebro do Hélio", "cérebro do Hélio", "ligar/desligar cérebro", "remover cérebro do Hélio",
 * "procura nas minhas pesquisas <assunto>".
 */
object SenseSkill {
    const val TOPIC = "Cérebro"
    const val ASK_INSTALL = "instalar cérebro do Hélio"
    const val ASK_STATUS = "cérebro do Hélio"
    const val ASK_ON = "ligar cérebro"

    private const val BRAIN = "(?:o )?cerebro(?: do h[eé]lio)?"
    private val installRx = Regex("^(?:h[eé]lio )?(?:instalar|instala|instale|baixar|baixa|baixe|colocar|coloca) $BRAIN$")
    private val removeRx = Regex("^(?:h[eé]lio )?(?:remover|remove|remova|tirar|tira|desinstalar|desinstala|apagar|apaga) $BRAIN$")
    private val onRx = Regex("^(?:h[eé]lio )?(?:ligar|liga|ligue|ativar|ativa|ative) $BRAIN$")
    private val offRx = Regex("^(?:h[eé]lio )?(?:desligar|desliga|desligue|desativar|desativa|desative|pausar|pausa) $BRAIN$")
    /** "régua do cérebro", "medir o cérebro", "testar o cérebro do Hélio" (0.98.0). */
    private val rulerRx = Regex("^(?:h[eé]lio )?(?:regua|medir|medicao|teste|testar|calibrar|calibra)(?: d[oe])? (?:o )?cerebro(?: do h[eé]lio)?$")
    private val statusRx = Regex("^(?:h[eé]lio )?(?:(?:status|estado) d[oe] |como (?:esta|ta) (?:o )?)?$BRAIN$|^(?:h[eé]lio )?modelo de (?:entendimento|linguagem)(?: do h[eé]lio)?$")
    private val searchRx = Regex(
        "^(?:h[eé]lio )?(?:procura|procure|procurar|acha|ache|achar|busca|busque|buscar|pesquisa|pesquise) " +
            "(?:na minha biblioteca|na biblioteca|nas minhas pesquisas|nas pesquisas|na (?:sua |minha )?memoria)(?: sobre| de| do| da| o que| algo sobre)? (.{2,120})$",
    )

    fun matches(q: String): Boolean {
        val n = ChatBook.norm(q).replace(Regex("[!?.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()
        return listOf(installRx, removeRx, onRx, offRx, statusRx, searchRx, rulerRx).any { it.matches(n) }
    }

    fun answer(question: String, s: SenseAccess, c: AssistantContext): Reply {
        val q = ChatBook.norm(question).replace(Regex("[!?.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()
        return when {
            installRx.matches(q) -> install(s)
            removeRx.matches(q) -> {
                if (!s.installed) Reply("O cérebro não está instalado. Para instalar: \"$ASK_INSTALL\".")
                else { s.remove(); Reply("Removi o cérebro do Hélio e os vetores das suas frases. Eu continuo entendendo pelas regras de sempre.") }
            }
            onRx.matches(q) -> {
                if (!s.installed) install(s)
                else { s.setEnabled(true); Reply("Cérebro ligado ✓ Quando as regras não entenderem, eu comparo pelo sentido.") }
            }
            offRx.matches(q) -> { s.setEnabled(false); Reply("Cérebro desligado (o modelo continua instalado). Para voltar: \"$ASK_ON\".") }
            searchRx.matches(q) -> search(searchRx.find(q)!!.groupValues[1], s, c)
            rulerRx.matches(q) -> ruler(s)
            else -> status(s)
        }
    }

    private fun install(s: SenseAccess): Reply {
        if (s.installing) return Reply("Já estou instalando o cérebro. Eu aviso aqui quando terminar.")
        if (s.installed) return Reply(
            "O cérebro já está instalado." + if (!s.enabled) " Está desligado: \"$ASK_ON\"." else " Diga \"$ASK_STATUS\" para ver como ele está.",
        )
        s.install()
        return Reply(
            if (s.inDownloads) "Achei o arquivo do modelo na pasta Download. Estou conferindo a digital (SHA-256) e instalando; aviso aqui quando terminar."
            else "Vou baixar o cérebro (EmbeddingGemma 2, uns 165 MB) do Hugging Face, só desta vez, e conferir a digital (SHA-256). " +
                "Nada seu sai do celular: o conector \"Cérebro do Hélio\" liga só para o download e desliga no fim. Aviso aqui quando terminar.",
        )
    }

    /**
     * Régua do cérebro: as frases de prova (fora dos exemplos) passam pelo cérebro e ele diz quantas acertou e que cortes
     * sugere para este celular. Leva alguns segundos (cada frase é uma comparação). Só mede: não muda nada.
     */
    private fun ruler(s: SenseAccess): Reply {
        if (!s.installed) return Reply("O cérebro ainda não está instalado, então não tenho o que medir. Para instalar: \"$ASK_INSTALL\".")
        if (!s.enabled) return Reply("O cérebro está desligado. Ligue (\"$ASK_ON\") e peça a régua de novo.")
        val results = ArrayList<com.coffeelabs.monitor.brain.SenseRuler.Result>()
        for ((phrase, expected) in com.coffeelabs.monitor.brain.SenseRuler.probes) {
            val g = runCatching { s.guess(phrase) }.getOrNull() ?: break
            results += com.coffeelabs.monitor.brain.SenseRuler.Result(expected, g)
        }
        if (results.isEmpty()) return Reply("O cérebro não respondeu agora" + (s.lastError?.let { " ($it)" } ?: "") + ". Tente de novo em instantes.")
        val report = com.coffeelabs.monitor.brain.SenseRuler.measure(results)
        val pending = (runCatching { s.examples() - s.learned() }.getOrDefault(0)).coerceAtLeast(0)
        return Reply(
            com.coffeelabs.monitor.brain.SenseRuler.text(report, pending),
            ChatCard(
                "Régua do cérebro",
                listOf(
                    "Acertos" to "${report.right} de ${report.total}",
                    "Seguir sozinho" to "hoje %.2f → sugiro %.2f".format(com.coffeelabs.monitor.brain.SenseLogic.RUN_AT, report.runAt),
                    "Palpites" to "hoje %.2f → sugiro %.2f".format(com.coffeelabs.monitor.brain.SenseLogic.OFFER_AT, report.offerAt),
                ),
                if (report.right * 10 >= report.total * 8) Tone.GOOD else Tone.NEUTRAL,
            ),
        )
    }

    private fun status(s: SenseAccess): Reply {
        if (!s.installed) return Reply(
            "O cérebro ainda não está instalado. Com ele eu entendo pelo sentido o que as regras não pegam, mostro palpites e procuro nas suas pesquisas. " +
                "Roda só no celular (~165 MB).",
            null, listOf(ChatAction("Instalar cérebro", ChatAction.Kind.ASK, query = ASK_INSTALL)),
        )
        val rows = buildList {
            add("Modelo" to "EmbeddingGemma 2 (270M)")
            add("Onde roda" to "no celular, CPU")
            add("Estado" to when { !s.enabled -> "desligado"; s.lastError != null -> "com problema"; s.loaded -> "✓ carregado"; else -> "✓ pronto (carrega quando precisar)" })
            add("Exemplos" to "${s.examples()}")
            // vetores guardados: exemplos + pesquisas da biblioteca (por isso pode passar do número de exemplos)
            add("Vetores guardados" to "${s.learned()}")
            if (s.lastMs >= 0) add("Última comparação" to "${s.lastMs} ms")
            s.lastError?.let { add("Problema" to it) }
        }
        return Reply(
            if (s.enabled && s.lastError == null) "O cérebro está de pé. Cada palpite que você toca e cada 👍 viram exemplo na hora." else "O cérebro está instalado, mas não está entendendo agora.",
            ChatCard("Cérebro do Hélio", rows, if (s.enabled && s.lastError == null) Tone.GOOD else Tone.NEUTRAL),
            buildList {
                if (!s.enabled) add(ChatAction("Ligar cérebro", ChatAction.Kind.ASK, query = ASK_ON))
                else add(ChatAction("Régua do cérebro", ChatAction.Kind.ASK, query = com.coffeelabs.monitor.brain.SenseRuler.ASK))
            },
        )
    }

    private fun search(what: String, s: SenseAccess, c: AssistantContext): Reply {
        if (c.study?.locked == true) return Reply("A biblioteca está trancada pela trava de pânico. Destranque as memórias para eu procurar.")
        val hit = s.study(what)
        if (hit == null) return Reply(
            if (!s.installed || !s.enabled) "Para procurar pelo sentido eu preciso do cérebro ligado (\"$ASK_INSTALL\"). Pelo nome, tente: \"o que você sabe sobre $what?\"."
            else "Não tenho pesquisas guardadas para procurar. Peça \"pesquisa profunda sobre $what\" e eu guardo.",
        )
        if (hit.second < SenseLogic.STUDY_AT) return Reply("Nada nas suas pesquisas parece com \"$what\". A mais perto é \"${hit.first}\".", null,
            listOf(ChatAction("Ver \"${hit.first.take(30)}\"", ChatAction.Kind.ASK, query = "o que você sabe sobre ${hit.first}")))
        return Assistant.answer("o que você sabe sobre ${hit.first}", c.copy(sense = null)).let { it.copy(heard = it.heard ?: "o que você sabe sobre ${hit.first}") }
    }

    // ---------- quando as regras não entendem ----------

    /**
     * Frase que as regras não entenderam ([missed] = a resposta delas). Devolve a resposta pelo sentido,
     * ou null para o Hélio seguir como antes (busca, Wikipédia, "não entendi").
     */
    /** Pergunta que depende da conversa ("e como funciona isso?", "e ele?", "por quê?"): quem responde é a conversa livre, que vê o histórico. */
    private val followRx = Regex("^(?:e |mas |entao |tipo )|\\b(?:isso|isto|disso|nisso|desse|dessa|esse|essa|ele|ela|dele|dela|aquilo|la|ai)\\b|^(?:por ?que|como assim|serio|explica|explique|me explica)\\b")

    /** A conversa livre está pronta para responder? (instalada, ligada e sem problema na última vez) */
    private fun talkReady(c: AssistantContext) = ConversaSkill.ready(c)

    fun fallback(question: String, missed: Reply, c: AssistantContext): Reply? {
        val s = c.sense ?: return null
        val text = SenseLogic.clean(question)
        if (text.length < 3 || text.length > SenseLogic.MAX_LEN) return null
        val talk = talkReady(c)
        // continuação da conversa: deixa para o modelo, que sabe do que vocês estavam falando
        if (talk && followRx.containsMatchIn(ChatBook.norm(text))) return null
        val guesses = s.guess(text) ?: return null
        when (val d = SenseLogic.decide(guesses)) {
            is SenseDecision.Run -> {
                val r = Assistant.answer(d.target, c.copy(sense = null))
                if (r.missed || r.failed) return null
                // ação que pede toque, digital ou abre algo: não dispara por um palpite; fica o botão para você confirmar
                val acted = r.autoTouch != null || r.autoFix != null || r.launch != null || r.camera != null
                val confirm = if (acted) listOf(ChatAction("Confirmar", ChatAction.Kind.ASK, query = d.target)) else emptyList()
                return r.copy(
                    text = "Entendi: \"${d.target}\". " + if (acted) "Toque em Confirmar para seguir." else r.text,
                    actions = if (acted) confirm else r.actions,
                    card = if (acted) null else r.card,
                    autoTouch = null, autoFix = null, launch = null, camera = null,
                    heard = d.target,
                )
            }
            // com a conversa livre pronta, frase meio parecida com um comando é conversa: o modelo responde (e sugere o comando, se for o caso)
            is SenseDecision.Offer -> if (talk) return null else return Reply(
                "Não entendi direito. 🤔 Você quis dizer:",
                null,
                d.targets.map { ChatAction(it.take(40), ChatAction.Kind.ASK, query = it) },
                missed = true,
                senseFrom = text,
            )
            SenseDecision.Nothing -> {
                // não é comando: talvez você esteja perguntando de algo que já pesquisou
                // (com a conversa livre pronta, ela mesma usa os trechos da biblioteca e responde no assunto)
                if (talk || c.study?.locked == true) return null
                val hit = s.study(text) ?: return null
                if (hit.second < SenseLogic.STUDY_AT) return null
                val r = Assistant.answer("o que você sabe sobre ${hit.first}", c.copy(sense = null))
                return if (r.missed || r.failed) null else r.copy(heard = "o que você sabe sobre ${hit.first}")
            }
        }
    }
}
