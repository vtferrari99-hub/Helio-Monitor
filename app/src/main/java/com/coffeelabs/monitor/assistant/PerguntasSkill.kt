package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.Classificador
import com.coffeelabs.monitor.brain.ClassificadorGemma
import com.coffeelabs.monitor.brain.ClassificadorSemModelo
import com.coffeelabs.monitor.brain.Interpretacao
import com.coffeelabs.monitor.brain.Interpretador
import com.coffeelabs.monitor.brain.Motivo
import com.coffeelabs.monitor.brain.Pergunta
import com.coffeelabs.monitor.brain.PoliticaDePerguntas
import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.brain.perguntaDeAmbiguidade
import com.coffeelabs.monitor.brain.perguntaDeEntendimento
import com.coffeelabs.monitor.brain.temaBloqueado
import com.coffeelabs.monitor.brain.perguntasDeConhecimento
import com.coffeelabs.monitor.util.HelioText

/**
 * Perguntas do Hélio (1.30.0) na conversa:
 * - de vez em quando, num "oi" com tudo calmo, ele faz UMA pergunta para te conhecer (estilo, horários, aparelhos,
 *   assuntos); nunca de tema sensível, no máximo 3 perguntas em 24 h, e só depois de 20 conversas;
 * - quando o roteador do cérebro fica em dúvida entre dois comandos, ele pergunta "Você quis dizer A, ou B?";
 * - botões: as respostas prontas e "Não perguntar sobre isso" (vale para sempre).
 * A sua resposta: se bate certinho com um botão, é anotada; se não, o Hélio mostra o que entendeu ("Entendi: X. Certo?")
 * e só anota com o seu "Sim" (com a conversa livre instalada, o Gemma ajuda a entender; sem ela, ele propõe o que você
 * escreveu). Se não entender, pergunta de outro jeito (conta no limite do dia).
 * Comandos: "pode me perguntar", "parar de perguntar", "o que você sabe de mim", "esquecer minhas respostas".
 * As respostas ficam na memória do Hélio, no celular. Com as memórias trancadas, ele não pergunta nem mostra.
 */
object PerguntasSkill {
    const val TOPIC = "Perguntas do Hélio"
    /** Só começa a perguntar depois de tantas conversas (antes disso ele ainda não tem o que perguntar). */
    const val MIN_CONVERSAS = 20
    /** Entre uma pergunta espontânea e outra. */
    private const val INTERVALO_MS = 12 * 3600_000L

    private const val RESP = "resposta pergunta "
    private val respRx = Regex("^resposta pergunta ([a-z]+): (.{1,120})$")
    private const val CONF = "confirmar resposta "
    private val confRx = Regex("^confirmar resposta ([a-z]+): (.{1,120})$")
    private const val NAO_ANOTAR = "nao anotar a resposta"
    private val recusaNaRespostaRx = Regex("^(?:nao|nem) (?:me )?pergunt(?:ar|e|a) (?:mais )?(?:sobre )?isso$")
    private val recusaRx = Regex("^(?:h[eé]lio )?nao (?:me )?pergunt(?:ar|e|a) (?:mais )?sobre (?!isso$)(.{2,120})$")
    private val pararRx = Regex("^(?:h[eé]lio )?(?:parar? de (?:me )?perguntar|para de me fazer perguntas|nao me (?:faca|faz) (?:mais )?perguntas|chega de perguntas)$")
    private val podeRx = Regex("^(?:h[eé]lio )?(?:pode (?:me )?perguntar|pode voltar a perguntar|volta a perguntar|voltar a perguntar|me (?:faz|faca) uma pergunta|me pergunta algo|quer me conhecer|me conhece melhor|pergunta (?:algo|alguma coisa) (?:pra|para) mim)$")
    private val perfilRx = Regex("^(?:h[eé]lio )?(?:o que (?:voce|vc) sabe de mim|minhas preferencias|minhas respostas|o que eu te respondi|meu perfil)\\??$")
    private val esquecerRx = Regex("^(?:h[eé]lio )?(?:esquecer?|esqueca|apagar?|apague) (?:as )?minhas respostas$")

    private val nomes = mapOf("estilo" to "Respostas", "silencio" to "Não interromper", "aparelhos" to "Aparelhos que mais usa", "assuntos" to "Assunto para não trazer")

    private fun locked(c: AssistantContext) = c.rooms?.locked == true
    private fun politica(m: HelioMemory) = PoliticaDePerguntas(m.perguntasEstado())

    /** Os comandos das perguntas. null = a frase não é com ele. */
    fun answer(raw: String, c: AssistantContext): Reply? {
        val q = HelioText.plain(raw).trim().trimEnd('.', '!')
        val m = c.memory
        respRx.find(q)?.let { r ->
            val (tema, valor) = r.destructured
            if (locked(c)) return Reply("As memórias estão trancadas: não anoto nada agora.")
            val p = perguntasDeConhecimento().firstOrNull { it.tema == tema } ?: return Reply("Não reconheço essa pergunta; não anotei.")
            val original = raw.substringAfter(':', valor).trim().ifBlank { valor }
            if (recusaNaRespostaRx.matches(valor.trim())) {
                m.salvarPerguntas(politica(m).apply { recusarTema(tema) }.exportar())
                return Reply("Combinado: não pergunto mais sobre isso.", light = true)
            }
            return when (val i = Interpretador(classificador(c)).interpretar(p, original)) {
                is Interpretacao.Escolheu -> anotado(m, tema, i.opcao)
                is Interpretacao.Propor -> confirmar(i.entendimento, tema, m)
                Interpretacao.NaoEntendi -> reformular(p, m)
            }
        }
        confRx.find(q)?.let { r ->
            val tema = r.groupValues[1]
            if (locked(c)) return Reply("As memórias estão trancadas: não anoto nada agora.")
            val valor = raw.substringAfter(':', "").trim()
            if (perguntasDeConhecimento().none { it.tema == tema } || valor.isBlank() || temaBloqueado(valor)) return Reply("Não anotei.")
            return anotado(m, tema, valor)
        }
        if (q == NAO_ANOTAR) return Reply("Tudo bem, não anotei.", light = true)
        recusaRx.find(q)?.let { r ->
            val tema = r.groupValues[1].trim().trim('"')
            val p = politica(m).apply { recusarTema(tema) }
            m.salvarPerguntas(p.exportar())
            return Reply("Combinado: não pergunto mais sobre isso.", light = true)
        }
        if (pararRx.matches(q)) {
            m.salvarPerguntas(politica(m).apply { pararDePerguntar() }.exportar())
            return Reply("Tudo bem, paro de te fazer perguntas. Se mudar de ideia, diga \"pode me perguntar\".", light = true)
        }
        if (podeRx.matches(q)) {
            if (locked(c)) return Reply("As memórias estão trancadas agora; pergunto depois que você destrancar.")
            val p = politica(m).apply { voltarAPerguntar() }
            perguntasDeConhecimento().forEach { p.enfileirar(it) }
            val next = p.proxima()
            m.salvarPerguntas(p.exportar())
            return next?.let { ask(it) }
                ?: Reply(if (m.perfil().size >= perguntasDeConhecimento().size) "Já te perguntei tudo o que eu queria. Diga \"o que você sabe de mim\" para ver." else "Já fiz as perguntas de hoje. Amanhã eu pergunto mais.")
        }
        if (perfilRx.matches(q)) {
            if (locked(c)) return Reply("As memórias estão trancadas: não mostro agora.")
            val perfil = m.perfil()
            if (perfil.isEmpty()) return Reply("Você ainda não me contou nada sobre você. Quer que eu pergunte?", null, listOf(ChatAction("Pode perguntar", ChatAction.Kind.ASK, query = "pode me perguntar")))
            return Reply(
                "Isto é o que você me contou. Fica só no celular.",
                ChatCard("O que sei de você", perfil.map { (k, v) -> (nomes[k] ?: k) to v }),
                listOf(ChatAction("Esquecer minhas respostas", ChatAction.Kind.ASK, query = "esquecer minhas respostas")),
            )
        }
        if (esquecerRx.matches(q)) {
            m.esquecerPerfil()
            return Reply("Esqueci as suas respostas.", light = true)
        }
        return null
    }

    /** Quem entende a resposta: o Gemma (conversa livre pronta) ou, sem ele, só a comparação + a sua confirmação. */
    private fun classificador(c: AssistantContext): Classificador {
        val f = c.talk?.classify
        return if (f != null && ConversaSkill.ready(c)) ClassificadorGemma(f) else ClassificadorSemModelo
    }

    private fun anotado(m: HelioMemory, tema: String, valor: String): Reply {
        m.anotar(tema, valor)
        return Reply("Anotado: ${nomes[tema]?.lowercase() ?: tema}, \"$valor\". Obrigado por me contar.", light = true)
    }

    /** "Entendi: X. Certo?" — só anota com o seu Sim. A confirmação conta no limite do dia. */
    private fun confirmar(entendimento: String, tema: String, m: HelioMemory): Reply {
        val p = politica(m)
        if (!p.enfileirar(perguntaDeEntendimento(entendimento, tema))) return Reply("Não anotei.")
        val next = p.proxima() ?: return Reply("Entendi \"$entendimento\", mas já fiz as perguntas de hoje, então não anotei. Depois a gente vê isso.")
        m.salvarPerguntas(p.exportar())
        return ask(next)
    }

    /** Não entendeu: pergunta de outro jeito (conta no limite do dia). Nada é anotado. */
    private fun reformular(original: Pergunta, m: HelioMemory): Reply {
        val p = politica(m)
        val outra = original.copy(id = java.util.UUID.randomUUID().toString(), texto = "Não entendi. Pode dizer de outro jeito? ${original.texto}", motivo = Motivo.FALTA_DADO, livre = true)
        if (!p.enfileirar(outra)) return Reply("Não entendi a resposta; não anotei.")
        val next = p.proxima() ?: return Reply("Não entendi a resposta e já fiz as perguntas de hoje. Não anotei nada; deixo para depois.")
        m.salvarPerguntas(p.exportar())
        return ask(next)
    }

    /** A pergunta como resposta do Hélio: o texto, as respostas prontas e "Não perguntar sobre isso". */
    fun ask(p: Pergunta, lead: String? = null): Reply {
        if (p.motivo == Motivo.CONFIRMAR_APRENDIZADO && p.valor != null) {
            val sim = "$CONF${p.tema}: ${p.valor}"
            return Reply(
                listOfNotNull(lead, p.texto).joinToString("\n\n"), null,
                listOf(
                    ChatAction("Sim", ChatAction.Kind.ASK, query = sim),
                    ChatAction("Não", ChatAction.Kind.ASK, query = NAO_ANOTAR),
                    ChatAction("Não perguntar sobre isso", ChatAction.Kind.ASK, query = "nao perguntar sobre ${p.tema}"),
                ),
                onYes = sim,
            )
        }
        val actions = buildList {
            p.opcoes.forEach { o ->
                // ambiguidade: o botão já faz o pedido; conhecer você: o botão anota a resposta
                add(ChatAction(o, ChatAction.Kind.ASK, query = if (p.motivo == Motivo.AMBIGUIDADE) o else "$RESP${p.tema}: $o"))
            }
            add(ChatAction("Não perguntar sobre isso", ChatAction.Kind.ASK, query = "nao perguntar sobre ${p.tema}"))
        }
        // 1.36.0: a conversa não mostra mais os botões, então a pergunta para te conhecer diz as opções no texto e
        // aceita a resposta escrita do seu jeito ("entre 23h e 6h30"): ela é mostrada de volta e só fica anotada com o seu "sim"
        val conhecer = p.motivo == Motivo.CONHECER_DONO
        val hint = when {
            conhecer && p.opcoes.isNotEmpty() -> " (${p.opcoes.joinToString(", ")}, ou escreva do seu jeito)"
            p.livre -> " (pode responder escrevendo)"
            else -> ""
        }
        val text = listOfNotNull(lead, p.texto + hint).joinToString("\n\n")
        return Reply(text, null, actions, onFill = if (p.livre || conhecer) "$RESP${p.tema}: %s" else null, guess = p.motivo == Motivo.AMBIGUIDADE)
    }

    /** 1.76.0: perguntas cuja resposta é nome de coisa ("a TV", "câmeras", "fones"): a sua fala é a resposta, nunca um pedido. */
    private val RESPOSTA_PRIMEIRO = setOf("aparelhos")

    /** [fill] = "resposta pergunta <tema>: %s". true = a fala seguinte é sempre a resposta. */
    fun respostaPrimeiro(fill: String): Boolean = fill.removePrefix(RESP).substringBefore(':').trim() in RESPOSTA_PRIMEIRO

    /**
     * 1.76.0: você tocou em "não era isso" numa fala que respondia à pergunta do Hélio e ele leu como pedido. Ela era a
     * resposta: o Hélio mostra o que vai anotar e só anota com o seu "sim" (nada vira correção de frase).
     * null = não dá para anotar (memórias trancadas, tema desconhecido ou dado sensível): segue o "não era isso" de sempre.
     */
    fun eraResposta(fill: String, frase: String, locked: Boolean): Reply? {
        if (locked) return null
        val tema = fill.removePrefix(RESP).substringBefore(':').trim()
        val valor = HelioText.squeeze(frase).take(120).trim()
        if (perguntasDeConhecimento().none { it.tema == tema } || valor.isBlank() || temaBloqueado(valor)) return null
        val sim = "$CONF$tema: $valor"
        return Reply(
            "Foi mal, li errado: \"$valor\" era a resposta da minha pergunta. Anoto em ${nomes[tema]?.lowercase() ?: tema}? (sim ou não)",
            onYes = sim,
        )
    }

    /**
     * Num "oi" com tudo calmo: anexa UMA pergunta para te conhecer, se a política deixar
     * (20+ conversas, 12 h desde a última, tema nunca perguntado nem recusado, até 3 por dia).
     */
    fun withQuestion(r: Reply, c: AssistantContext, now: Long = System.currentTimeMillis()): Reply {
        val m = c.memory
        if (locked(c) || m.interactions < MIN_CONVERSAS || r.actions.isNotEmpty() || r.card != null) return r
        val st = m.perguntasEstado()
        if (st.enviadasEm.any { now - it < INTERVALO_MS }) return r
        val p = PoliticaDePerguntas(st, agora = { now })
        perguntasDeConhecimento().forEach { p.enfileirar(it) }
        val next = p.proxima() ?: return r
        m.salvarPerguntas(p.exportar())
        // só o cumprimento ("Oi!", "Boa tarde!"): o gancho dele daria duas perguntas seguidas
        val hello = r.text.split(Regex("(?<=[!.?])\\s")).first()
        return ask(next, lead = "$hello Posso te perguntar uma coisa?")
    }

    /** O roteador ficou em dúvida entre dois comandos do manual: pergunta qual (se a política deixar). */
    fun ambiguity(a: String, b: String, c: AssistantContext): Reply? {
        if (a.equals(b, ignoreCase = true)) return null
        val p = politica(c.memory)
        if (!p.enfileirar(perguntaDeAmbiguidade(a, b))) return null
        val next = p.proxima() ?: return null
        c.memory.salvarPerguntas(p.exportar())
        return ask(next)
    }
}
