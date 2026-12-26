package com.coffeelabs.monitor.brain

/**
 * Linha do assunto: uma pergunta curta que não diz do que fala ("quem mais usou?", "e o gráfico?", "ontem?")
 * vale para o assunto da conversa. Devolve a pergunta completa, ou null quando a frase já se explica sozinha.
 * Lógica pura (sem Android). Os assuntos são os nomes que o Assistant.topicOf já usa.
 */
object TopicFollow {
    /** Depois de tantas respostas sem voltar ao assunto, ele deixa de valer. */
    const val MAX_TURNS = 3

    const val RAM = "Abra RAM"
    const val BATTERY = "Como está a bateria?"
    const val DRAIN = "Velocidade de descarga"
    const val TEMP = "Temperatura de hoje"
    const val STORAGE = "Abra memória"
    const val NET = "Abra internet"

    private data class Plan(val who: String?, val chart: String?, val now: String)

    private val plans = mapOf(
        RAM to Plan("quais apps usam mais ram", "grafico da ram", "como esta a ram"),
        BATTERY to Plan("por que a bateria esta acabando rapido", "grafico da bateria", "como esta a bateria"),
        DRAIN to Plan("por que a bateria esta acabando rapido", "grafico da descarga", "velocidade de descarga"),
        TEMP to Plan(null, "grafico da temperatura", "temperatura"),
        STORAGE to Plan("o que esta ocupando espaco", "grafico do espaco", "espaco"),
        NET to Plan("quais apps usam mais dados", "grafico da internet", "uso de dados"),
    )

    private const val E = "(?:e |mas |entao |ta |tá |h[eé]lio )*"
    private val whoRx = Regex(
        "^$E(?:quem|qual app|quais apps|que apps?|qual aplicativo|quais aplicativos|qual deles|quais deles|o que)" +
            "(?: (?:que|foi que|e que|e o que|mais))*" +
            " (?:(?:esta|ta|estao|tao|ficou|fica) )?(?:usou|usa|usando|gastou|gasta|gastando|consumiu|consome|consumindo|comeu|come|comendo|pesa|pesou|puxa|puxou|puxando|ocupa|ocupou|ocupando)" +
            "(?: mais)?(?: ai| isso| tudo)?$",
    )
    private val culpritRx = Regex("^$E(?:quem (?:e|foi) o culpado|qual o culpado|o culpado|quem e o vilao|quem foi)$")
    private val chartRx = Regex("^$E(?:me )?(?:(?:mostra|mostre|mostrar|ver|abre|abra|quero ver)(?: o| um)? )?(?:o |um )?(?:grafico|historico|evolucao)(?: disso| dele| dela)?$")
    private val timeRx = Regex("^$E(?:e )?((?:de )?ontem|hoje|(?:na |nessa |esta |essa |nesta |da )?(?:ultima )?semana|(?:no |nesse |esse |neste )?mes|(?:nas )?ultimas \\d{1,3} horas|(?:na )?ultima hora|(?:nos )?ultimos \\d{1,2} dias)$")
    private val nowRx = Regex("^$E(?:e )?(?:agora|e agora|como (?:esta|ta) agora|ainda (?:esta|ta) assim|melhorou|piorou|ta alto|esta alto|ta normal|esta normal)$")

    // pedidos de "quero mais" que dependem do que veio antes (lista trazida da Kimera, sem piada/curiosidade/história)
    private val moreRx = Regex(
        "^(?:e |entao |ta |ok |legal |hum )?(?:(?:me )?(?:conta|conte|fala|fale|diz|diga|explica|explique) (?:mais|outra coisa|mais um pouco)(?: sobre isso| disso| sobre ele| sobre ela| dele| dela)?" +
            "|(?:o que|que|tem|sabe) mais|continua|continue|pode continuar|e mais|prossiga|e depois|fala mais sobre isso|quero saber mais|sabe mais alguma coisa|tem mais alguma coisa|explica melhor|detalha|mais detalhes)$",
    )

    /** "me conta mais", "continua", "e depois?", "tem mais alguma coisa?" (vale só com um assunto na conversa). */
    fun asksMore(question: String): Boolean = moreRx.matches(clean(question))

    /** Tira o "?" e o resto da pontuação, deixa minúsculo e sem acento. */
    private fun clean(s: String) = ChatBook.norm(s)

    fun resolve(question: String, topic: String?, turns: Int): String? {
        if (topic == null || turns > MAX_TURNS) return null
        val plan = plans[topic] ?: return null
        val q = clean(question)
        if (q.isEmpty() || q.split(' ').size > 7) return null
        return when {
            whoRx.matches(q) || culpritRx.matches(q) -> plan.who
            chartRx.matches(q) -> plan.chart
            timeRx.matches(q) -> plan.chart?.let { "$it ${timeRx.find(q)!!.groupValues[1]}" }
            nowRx.matches(q) -> plan.now
            else -> null
        }
    }
}
