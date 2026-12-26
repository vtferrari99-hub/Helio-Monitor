package com.coffeelabs.monitor.brain

/**
 * Camada da conversa (1.44.0): comandos curtos que não dizem do que falam ("visualizar", "verifique", "ele está
 * privado?") valem para o que está na conversa agora (o assunto da última resposta, o cartão que ela mostrou e o
 * chat em que você está), em vez de virar um palpite de outro comando. Lógica pura (sem Android).
 */
object Camada {

    enum class Kind {
        /** "visualizar", "ver", "mostra", "card do chat": o cartão da conversa (chat, assunto, do que estamos falando). */
        VIEW,
        /** "visualizar isso", "mostra de novo", "ver o assunto": a resposta do assunto outra vez, atualizada. */
        AGAIN,
        /** "verifique", "confere", "checa isso", "dá uma olhada": a conferência do assunto. */
        CHECK,
        /** "ele está privado?", "é público?", "verifique se está privado": visibilidade do que estamos falando. */
        PRIVATE,
    }

    data class Ask(val kind: Kind)

    private const val LEAD = "(?:(?:e|mas|entao|ta|ok|h[eé]lio|por favor|agora|pode|consegue|voce pode) )*"
    private const val TAIL = "(?: (?:isso|isto|ai|aqui|ele|ela|esse|essa|este|esta|pra mim|para mim|por favor|agora|tudo|direito|melhor|rapidinho|ja))*"

    private val chatCard = Regex("^$LEAD(?:(?:me )?(?:mostra|mostre|mostrar|ver|veja|visualizar|visualize|visualiza|abre|abra|abrir) )?(?:o |um |a )?(?:card|cartao|visao|visualizacao|resumo|camada)(?: (?:do|deste|desse|da|dessa|desta) (?:chat|conversa))$")
    private val chatSelf = Regex("^$LEAD(?:(?:me )?(?:mostra|mostre|mostrar)|visualizar|visualize|visualiza|ver|veja) (?:este|esse|o|a|essa|esta) (?:chat|conversa)(?: (?:aqui|atual|de agora))?$")
    private val view = Regex("^$LEAD(?:(?:me )?(?:mostra|mostre|mostrar)|visualizar|visualize|visualiza|visualizacao|quero ver|ver|veja|exibir|exibe)(?: (?:aqui|tudo|agora|por favor))?$")
    private val again = Regex("^$LEAD(?:(?:me )?(?:mostra|mostre|mostrar)|visualizar|visualize|visualiza|ver|veja|abre|abra|abrir)(?: (?:isso|isto|ele|ela|esse|essa|o assunto|de novo|denovo|outra vez|novamente|o cartao|o card|melhor))+$")
    private val check = Regex("^$LEAD(?:verifique|verifica|verificar|verifiquei|confere|confira|conferir|checa|cheque|checar|valida|valide|validar|analisa|analise|analisar|(?:da|de) uma olhada|olha|olhe)$TAIL$")
    private val private = Regex("^$LEAD(?:(?:verifique|verifica|verificar|confere|confira|veja|ve|checa) )?(?:se )?(?:(?:ele|ela|isso|esse|essa|o repositorio|o repo|o projeto|o codigo|o app) )?(?:esta|ta|e|eh|ficou|continua|segue|ainda esta|ainda e) (?:privado|privada|publico|publica|aberto|aberta|fechado|fechada|visivel)(?: (?:ou (?:publico|privado|nao)|pra todo mundo|para todos|para todo mundo))?$")

    /** O pedido curto, se for um desses (frase com objeto próprio, "verificar o site x", fica com o comando dela). */
    fun ask(raw: String): Ask? {
        val q = ChatBook.norm(raw).trim()
        if (q.isEmpty() || q.split(' ').size > 8) return null
        return when {
            chatCard.matches(q) || chatSelf.matches(q) -> Ask(Kind.VIEW)
            private.matches(q) -> Ask(Kind.PRIVATE)
            again.matches(q) -> Ask(Kind.AGAIN)
            view.matches(q) -> Ask(Kind.VIEW)
            check.matches(q) -> Ask(Kind.CHECK)
            else -> null
        }
    }

    /** Um repositório no cartão do GitHub ("Apagado em Helio-Monitor"): o que mais aparece. */
    fun repoInCard(rows: List<Pair<String, String>>): String? =
        rows.firstOrNull { it.first == "Falando de" }?.second ?: rows.mapNotNull { (k, v) -> Regex("\\bem ([A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+)?)\\s*$").find(k)?.groupValues?.get(1) ?: Regex("^([A-Za-z0-9._-]+/[A-Za-z0-9._-]+)$").find(v)?.groupValues?.get(1) }
            .map { it.substringAfter('/') }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    /** O que a camada sabe agora. [topic] vale se recente; [repo] = repositório no último cartão do GitHub; [subject] = app em conversa. */
    data class Layer(val topic: String?, val repo: String?, val subject: String?)

    sealed class Plan {
        /** Roda este pedido completo (é o mesmo que você tivesse escrito). */
        data class Run(val query: String) : Plan()
        /** Mostra o cartão da conversa. */
        object Card : Plan()
        /** Sem assunto na conversa: pergunta do quê, com sugestões. */
        object What : Plan()
    }

    const val GITHUB = "O que aconteceu no GitHub?"

    /** O que fazer com o pedido curto, dado o que está na conversa. */
    fun plan(a: Ask, l: Layer): Plan = when (a.kind) {
        Kind.VIEW -> Plan.Card
        Kind.AGAIN -> l.topic?.let { Plan.Run(it) } ?: Plan.Card
        // 1.46.0: a pergunta vai inteira para o GitHub, que responde SIM ou NÃO na view própria
        Kind.PRIVATE -> when {
            l.repo != null -> Plan.Run("repositorio ${l.repo} esta privado")
            l.topic == GITHUB -> Plan.Run("meu github esta privado")
            l.subject != null -> Plan.Run("validar github do ${l.subject}")
            else -> Plan.What
        }
        Kind.CHECK -> when {
            l.topic == GITHUB && l.repo != null -> Plan.Run("repositorio ${l.repo}")
            l.topic == GITHUB -> Plan.Run("seguranca do github")
            l.topic != null -> Plan.Run(checks[l.topic] ?: l.topic)
            l.subject != null -> Plan.Run("validar ${l.subject}")
            else -> Plan.What
        }
    }

    /** Assuntos em que "verifique" é uma conferência diferente de repetir a resposta. */
    private val checks = mapOf(
        "Como está a bateria?" to "por que a bateria esta acabando rapido",
        "Velocidade de descarga" to "por que a bateria esta acabando rapido",
        "Abra RAM" to "quais apps usam mais ram",
        "Abra memória" to "o que esta ocupando espaco",
        "Abra internet" to "quais apps usam mais dados",
        "Otimizar o celular" to "tem algo suspeito",
    )
}
