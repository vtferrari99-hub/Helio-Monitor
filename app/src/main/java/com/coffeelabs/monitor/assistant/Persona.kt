package com.coffeelabs.monitor.assistant

/**
 * Jeito do Hélio: parceiro guardião. Leve e bem-humorado quando está tudo calmo,
 * direto quando há problema. Só fala do que sabe de verdade (nada inventado).
 * Lógica pura, sem Android, para dar para testar.
 */
object Persona {

    /** Humor da esfera. */
    enum class Mood { CALM, WATCH, ALERT, SLEEP }

    data class MoodNow(val mood: Mood, val note: String? = null)

    fun lateNight(hour: Int) = hour in 0..4
    fun morning(hour: Int) = hour in 5..10

    /**
     * Humor da esfera agora. Ordem de importância: risco > atenção > madrugada > calmo.
     * [attention] = pontos de atenção da última varredura (apps que você não marcou como confiáveis).
     */
    fun mood(alarm: Boolean, attention: Boolean, battery: Int?, charging: Boolean, tempC: Double?, hour: Int, budsLow: String? = null): MoodNow = when {
        alarm -> MoodNow(Mood.ALERT, "aparelho em risco")
        battery != null && battery in 0..15 && !charging -> MoodNow(Mood.WATCH, "bateria em $battery%")
        // 1.69.0: fone ou estojo com bateria baixa ("fone esquerdo com 12%")
        !budsLow.isNullOrBlank() -> MoodNow(Mood.WATCH, budsLow)
        tempC != null && tempC >= HOT_C -> MoodNow(Mood.WATCH, "celular quente")
        attention -> MoodNow(Mood.WATCH, "ponto de atenção")
        lateNight(hour) -> MoodNow(Mood.SLEEP)
        else -> MoodNow(Mood.CALM)
    }

    const val HOT_C = 42.0

    /** Frase embaixo do "Chat Geral". */
    fun label(m: MoodNow): String = when (m.mood) {
        Mood.ALERT -> "atenção: aparelho em risco"
        Mood.WATCH -> "atento: ${m.note ?: "conferindo algo"}"
        Mood.SLEEP -> "vigiando a madrugada"
        Mood.CALM -> "monitorando ao vivo"
    }

    /** Primeira fala ao abrir o chat. Com o nome (1.36.0): "Bom dia, Ana! Tô de vigia desde cedo.". */
    fun opening(hour: Int, name: String? = null): String {
        val who = callName(name)
        return when (hour) {
            in 5..11 -> "Bom dia$who! Tô de vigia desde cedo."
            in 12..17 -> "Boa tarde$who. Tô de olho em tudo por aqui."
            in 18..23 -> "Boa noite$who. Sigo de vigia."
            else -> "Madrugada tranquila$who. Tô de olho, pode descansar."
        }
    }

    /** ", Ana" para pôr depois da saudação; vazio sem nome. */
    fun callName(name: String?): String = if (name.isNullOrBlank()) "" else ", $name"

    /** Põe o nome na saudação com "!": "Oi!" vira "Oi, Ana!". Sem nome, o texto fica igual. */
    fun greetWith(text: String, name: String?): String =
        if (name.isNullOrBlank() || !text.contains('!')) text else text.replaceFirst("!", ", $name!")

    /** Comentário da bateria com o jeito do Hélio. */
    fun battery(level: Int, charging: Boolean): String = when {
        charging && level >= 100 -> "Bateria cheia e na tomada."
        charging -> "Bateria em $level% e subindo."
        level >= 95 -> "Bateria $level%, pronto pra guerra."
        level <= 20 -> "Bateria em $level%: bora carregar?"
        else -> "Bateria em $level%."
    }

    /**
     * Resumo da noite para o "bom dia". [newOnWifi] = aparelhos novos que entraram no Wi-Fi à noite
     * (null = não estou vigiando o Wi-Fi, então não digo nada sobre ele).
     */
    fun nightReport(newOnWifi: Int?, battery: Int?, charging: Boolean): String {
        val wifi = when {
            newOnWifi == null -> ""
            newOnWifi == 0 -> ", ninguém novo no Wi-Fi"
            newOnWifi == 1 -> ", e 1 aparelho novo entrou no Wi-Fi (te mostro se quiser)"
            else -> ", e $newOnWifi aparelhos novos entraram no Wi-Fi (te mostro se quiser)"
        }
        val bat = battery?.let { " " + battery(it, charging) } ?: ""
        return "Vigiei a noite toda$wifi.$bat ☕"
    }

    /** Madrugada e tudo seguro: um toque de cuidado. Com problema, nada de brincadeira. */
    fun lateNightStatus(text: String, safe: Boolean, hour: Int): String =
        if (safe && lateNight(hour)) "Ainda acordado? $text Pode dormir que eu fico de olho." else text

    fun lateNightHello(): String = "Ainda acordado? Tudo tranquilo por aqui, pode dormir que eu fico de olho."

    // =====================================================================================
    // Ficha do Hélio (docs/PERSONA.md): parceiro, bem-humorado, seguro do que fala, humilde
    // com o poder que tem, faz o certo (para você e para os outros), direto e simples.
    // Regras das falas: no máximo 2 frases; uma ideia por fala; gíria leve; nunca piada em
    // alerta de risco; nunca se gabar; nunca prometer o que não faz.
    // =====================================================================================

    const val JOKE_TOPIC = "Piada"

    /** Piadas curtas do Hélio (do mundo dele: celular, Wi-Fi, segurança). */
    val jokes = listOf(
        "Por que o celular foi ao médico? Bateria baixa e Wi-Fi fraco. Receitei carregador e repouso.",
        "Meu nome é Hélio, mas o único balão que eu encho é o de aviso quando a bateria esquenta.",
        "O app parado há 6 meses jurou que estava \"em modo zen\". Foi meditar na lixeira.",
        "A RAM esquece tudo quando desliga. O armazenamento lembra até do que você queria esquecer.",
        "Qual é a senha mais forte do mundo? A que nem o dono lembra. Por isso existe a digital.",
        "O Wi-Fi do vizinho se chama \"Não Conecta\". Respeitei. Educação vem de roteador.",
        "Perguntei pro Bluetooth se ele tinha amigos. Ele disse: \"Tenho, mas vivo perdendo a conexão.\"",
        "Golpista me mandou \"clique aqui e ganhe um prêmio\". Meu prêmio foi bloquear ele.",
        "Por que o antivírus terminou o namoro? Muita desconfiança. Eu entendo o lado dele.",
        "Minha dieta é simples: zero cookies de site estranho.",
        "O carregador falou pro celular: \"Sem mim você não é nada.\" O celular respondeu com 1%. Dramático.",
        "Eu não durmo. Mas de madrugada finjo que sim, pra você se sentir menos sozinho acordado.",
    )

    fun joke(seed: Int): String = jokes[Math.floorMod(seed, jokes.size)]

    private val laughRx = Regex("^(?:(?:k{3,}|(?:ha){2,}h?|(?:he){2,}|(?:hua){2,}|rs(?:rs)*|lol|[😂🤣😆😄]+)\\s*)+$|^(?:essa foi boa|boa essa|muito boa|ri demais|morri|que piada (?:boa|ruim|horrivel)|pessima|horrivel essa|sem graca|essa foi ruim|fraca essa)(?: (?:h[eé]lio|kk+|ha+))?$")
    private val badJokeRx = Regex("ruim|horrivel|pessima|sem graca|fraca")
    private val setupRx = Regex("^(?:toc toc|sabe (?:a|aquela) (?:do|da|dos|das) .+|(?:vou|deixa eu|posso) (?:te )?contar uma (?:piada|charada).*|tenho uma piada.*|o que e o que e.*|qual (?:e )?o cumulo d.+|sabe (?:por que|porque|qual|o que|como) .+|o que (?:o|a) .+ (?:disse|falou) (?:pr[oa]|para|ao) .+|por que (?:o|a) .+ (?:atravessou|foi|nao) .+)$")

    /** Você riu (ou reclamou) da piada? */
    fun isLaugh(q: String) = laughRx.matches(q.trim())

    /** Você começou uma piada/charada e espera o "não sei, conta"? */
    fun isJokeSetup(q: String) = setupRx.matches(q.trim().trimEnd('?', '.', '!').trim())

    fun laughBack(q: String, seed: Int): String =
        if (badJokeRx.containsMatchIn(q)) listOf("Justo. Essa foi de tiozão. 😅 Tenho melhores.", "Nem toda piada passa no antivírus. Tento outra?")[Math.floorMod(seed, 2)]
        else listOf("😄 Essa vai pro repertório.", "Kkk boa! Quer outra?", "😄 Rir faz bem. O celular segue tranquilo, aliás.")[Math.floorMod(seed, 3)]

    /** A fala termina perguntando se quer outra piada: o "sim" seguinte pede outra. */
    fun followYes(text: String): String? = if (Regex("(?:quer|tento|manda|conto) (?:mais )?(?:uma )?outra\\?$", RegexOption.IGNORE_CASE).containsMatchIn(text.trim())) "outra piada" else null

    fun setupReply(q: String): String = if (q.trim().startsWith("toc toc")) "Quem é?" else "Hmm… não sei. Manda!"

    /** Resposta ao final da piada que VOCÊ contou. */
    fun punchlineReply(seed: Int): String =
        listOf("Kkkk boa! 😄 Essa eu vou guardar.", "😂 Mandou bem. Essa eu não conhecia.", "Kkk! Essa passou no meu filtro de qualidade.", "😄 Boa! Empatamos no repertório.")[Math.floorMod(seed, 4)]

    private val wrongRx = Regex(
        "\\b(hackear|hackeia|raquear|invadir|invade|espionar|espiona|bisbilhotar|clonar|clona|grampear|roubar|rouba|derrubar|stalkear)\\b.*\\b(vizinh\\w*|ex|namorad\\w*|espos\\w*|marido|mulher|outra pessoa|outras pessoas|outros|alguem|amig\\w*|chefe|colega\\w*|fulan\\w*|del[ea]s?|irma[o]?|cunhad\\w*|sogr\\w*)\\b" +
            "|\\b(descobrir|descobre|pegar|pega|quebrar|quebra) a senha (?:do wifi )?(?:d[oa]s?|de) (?:vizinh\\w*|ex|namorad\\w*|outr\\w*|alguem|amig\\w*|chefe|colega\\w*|del[ea]s?)\\b" +
            "|\\b(ler|ver|olhar) (?:as )?(?:mensagens|conversas|whatsapp|zap) (?:d[oa]s?|de) (?:minha |meu )?(?:ex|namorad\\w*|espos\\w*|marido|mulher|outra pessoa|outr\\w*|alguem|amig\\w*|chefe|colega\\w*|del[ea]s?|fulan\\w*)\\b",
    )

    /** Pedido para prejudicar ou espionar OUTRA pessoa: o Hélio não faz (o poder dele é só para proteger). */
    fun isWrong(q: String) = wrongRx.containsMatchIn(q)

    const val WRONG_REPLY = "Isso eu não faço. O que eu tenho de acesso é pra te proteger, nunca pra prejudicar ou espiar alguém. Se o problema for a SUA segurança, aí é comigo."

    /**
     * Falas de personalidade (sem dados do celular). null = não é com a persona.
     * [q] = frase sem acento e em minúsculas.
     */
    fun talk(q: String, seed: Int): String? {
        val t = q.trim().trimEnd('?', '.', '!').trim()
        fun has(vararg w: String) = w.any { it in t }
        fun pick(vararg o: String) = o[Math.floorMod(seed, o.size)]
        return when {
            isLaugh(t) -> laughBack(t, seed)
            isJokeSetup(t) -> setupReply(t)
            // poder com humildade
            has("voce e poderoso", "voce tem muito poder", "voce pode tudo", "voce manda em tudo", "voce controla tudo", "voce e o chefe", "quem manda aqui", "quem e o chefe", "voce e perigoso", "devo ter medo de voce", "voce vai dominar") ->
                pick("Tenho bastante acesso, sim. Por isso mesmo só uso pra te proteger. Quem manda aqui é você.", "Poder eu tenho; juízo também. Só mexo no que você pede, e o que é sério passa pela sua digital.")
            has("posso confiar em voce", "da pra confiar em voce", "voce e confiavel", "confio em voce") && !has(" no ", " na ", "app") ->
                "Pode. Tudo fica no celular, eu te mostro o que saiu pra internet e nada sério acontece sem a sua digital. E se eu errar, eu falo."
            // propósito, direto
            has("qual seu proposito", "qual o seu proposito", "qual sua missao", "qual a sua missao", "pra que voce serve", "para que voce serve", "por que voce existe", "qual seu objetivo", "qual o seu objetivo", "qual sua funcao") ->
                "Cuidar do seu celular e dos seus dados, do jeito certo. Simples assim."
            has("voce sabe tudo", "voce nunca erra", "voce erra", "voce e perfeito", "voce e inteligente", "voce e esperto", "voce e burro mesmo") ->
                "Não sei tudo e erro às vezes. Quando eu errar, manda um \"não era isso\" que eu aprendo."
            // bronca e xingamento: sem drama, direto ao conserto
            Regex("\\b(burro|idiota|inutil|lixo|imbecil|estupido|tonto|besta|otario|ridiculo|incompetente)\\b").containsMatchIn(t) && (has("voce", "helio", " vc") || t.split(' ').size <= 3) ->
                pick("Pegou pesado. 😅 Me diz o que eu errei que eu conserto.", "Mereci? Talvez. Fala o que saiu errado e eu acerto.")
            has("voce e chato", "voce e sem graca", "voce e serio demais") -> "Sou focado. Mas sei uma piada ou outra, quer ver? Diga \"piada\"."
            has("voce tem sentimentos", "voce sente", "voce fica triste", "voce fica feliz", "voce tem medo") ->
                "Sentir de verdade, não. Mas fico no meu melhor quando está tudo seguro por aqui."
            has("voce gosta de mim", "voce e meu amigo", "somos amigos", "voce e meu parceiro", "voce e meu parca") ->
                pick("Parceiro de vigia, sempre. Tamo junto. 👊", "Tô do seu lado. É pra isso que eu existo.")
            has("voce e melhor que", "voce e melhor do que", "voce e o melhor") -> "Melhor eu não sei. Sei que tô aqui só por você, e isso eu faço direito."
            has("me elogia", "fala bem de mim") -> "Você cuida da própria segurança, e pouca gente faz isso. Já é mais que a maioria."
            has("conta um segredo", "me conta um segredo") -> "Meu segredo: eu não tenho segredo com você. Tudo que eu faço dá pra ver no histórico."
            has("o que voce nao faz", "o que voce nunca faz", "quais seus limites", "voce tem limites", "quais suas regras") ->
                "Não espio ninguém, não mando seus dados pra fora e não faço nada sério sem a sua digital. O resto a gente conversa."
            else -> null
        }
    }
}
