package com.coffeelabs.monitor.assistant

/**
 * Conversa do Hélio: entende quando você descreve um PROBLEMA com suas palavras
 * ("tá lento", "aparece propaganda do nada", "cliquei num link estranho", "roubaram meu celular"),
 * responde "sim"/"não" às sugestões dele e explica quando você pergunta "por quê?".
 */
object TalkSkill {

    private val yes = setOf(
        "sim", "s", "ss", "pode", "pode sim", "quero", "quero sim", "bora", "vamos", "faz", "faca", "faca isso", "faz isso",
        "manda", "pode fazer", "ok pode", "claro", "isso", "isso mesmo", "por favor", "positivo", "sim por favor", "pode ser",
        "uhum", "aham", "yes", "fechado", "manda ver", "fechou", "demorou", "pode crer", "partiu", "bora entao", "fechou entao", "demorou entao",
    )
    private val no = setOf(
        "nao", "n", "agora nao", "depois", "deixa", "deixa pra la", "nao precisa", "cancela", "esquece", "nao quero",
        "nao obrigado", "deixa quieto", "outra hora", "mais tarde",
    )
    private val ack = setOf("ok", "certo", "entendi", "beleza", "blz", "show", "perfeito", "otimo", "legal", "massa", "top", "boa", "tranquilo", "suave")

    private fun clean(q: String) = q.trim().trimEnd('!', '.', '?').replace(Regex("\\s+"), " ")

    private val done = setOf(
        "feito", "pronto", "prontinho", "ja fiz", "fiz", "ja liberei", "liberei", "ja ativei", "ativei", "ja permiti", "permiti",
        "ja autorizei", "autorizei", "concluido", "terminei", "ja terminei", "ja era", "foi", "ja foi", "ta feito", "esta feito", "voltei", "ja voltei",
        "ja liguei", "liguei", "ja desliguei", "desliguei", "ja", "acabei",
    )
    private val back = setOf(
        "voltar", "volta", "volta ai", "volte", "voltar um", "volta um", "anterior", "pergunta anterior", "passo anterior", "volta pra tras", "voltar pra tras",
    )
    private val home = setOf("inicio", "voltar ao inicio", "volta pro inicio", "voltar pro inicio", "menu", "menu inicial", "tela inicial", "comeco", "voltar ao comeco")
    private val retry = setOf(
        "tenta de novo", "tentar de novo", "tenta novamente", "tentar novamente", "tente de novo", "tente novamente", "de novo", "denovo",
        "novamente", "repete", "repetir", "repita", "mais uma vez", "outra vez", "refaz", "refazer", "faz de novo", "faca de novo",
        "executa de novo", "executar de novo", "executa novamente", "roda de novo", "tenta outra vez", "nao funcionou tenta de novo", "nao deu tenta de novo",
    )

    fun isDone(q: String) = clean(q) in done
    fun isBack(q: String) = clean(q) in back
    fun isHome(q: String) = clean(q) in home
    fun isRetry(q: String) = clean(q) in retry

    /** Comandos de navegação: não entram no histórico de pedidos (senão "feito" repetiria "feito"). */
    fun isMeta(q: String) = isDone(q) || isBack(q) || isHome(q) || isRetry(q) || isYes(q) || isNo(q) || isAck(q) || SlangSkill.isSlang(q)

    /** "feito": você fez o que eu pedi (liberar, ativar...). Confiro de novo o último pedido. */
    fun doneReply(last: String?, pending: Boolean, run: (String) -> Reply): Reply =
        // eu tinha pedido algo (liberar, permitir, ativar): refaço o pedido agora que está liberado
        if (last != null && pending) run(last).let { r -> r.copy(text = "Boa, vou conferir de novo. " + r.text) }
        else Reply(listOf("Boa! ✓ Precisa de mais alguma coisa?", "Feito! 👍 Quer que eu faça mais algo?").random())

    /** "tenta de novo": refaço o último pedido (e as ações dele, como abrir o painel). */
    fun retryReply(last: String?, run: (String) -> Reply): Reply =
        if (last == null) Reply("Ainda não tenho um pedido para repetir. O que você quer que eu faça?")
        else run(last).let { r -> r.copy(text = "Tentando de novo: \"$last\".\n" + r.text) }

    /** "voltar": volto ao pedido anterior. */
    fun backReply(previous: String?, run: (String) -> Reply, menu: () -> Reply): Reply =
        if (previous == null) menu().let { it.copy(text = "Voltamos ao começo. " + it.text) }
        // só mostra de novo: não reabre painel nem repete ação
        else run(previous).let { r -> r.copy(text = "Voltando para \"$previous\".\n" + r.text, autoFix = null, autoTouch = null, launch = null) }

    fun isYes(q: String) = clean(q) in yes
    fun isNo(q: String) = clean(q) in no
    fun isAck(q: String) = clean(q) in ack

    /** "Sim" para a última sugestão do Hélio. */
    fun yesTo(actions: List<ChatAction>, run: (String) -> Reply): Reply {
        val first = actions.first()
        return if (first.kind == ChatAction.Kind.ASK && first.query != null) run(first.query)
        // ações que mexem no celular sempre pedem o seu toque (e às vezes a digital)
        else Reply("Beleza! É só tocar aqui para confirmar:", null, listOf(first), confirm = true)
    }

    fun noReply() = Reply(listOf("Tudo bem, fica para depois. 👍", "Sem problema. Se mudar de ideia, é só falar.", "Combinado, deixo quieto.").random())

    fun ackReply() = Reply(SlangSkill.replies(SlangSkill.Kind.ACK).random())

    /** Tipos de problema que a pessoa descreve, ligados ao que o Hélio sabe fazer. */
    enum class Problem { STOLEN, PHISHING, ADWARE, SLOW, BATTERY, NO_INTERNET, HELP }

    fun problem(q: String): Problem? {
        fun has(vararg w: String) = w.any { it in q }
        return when {
            has("roubaram", "roubado", "roubada", "furtado", "furtaram", "perdi o celular", "perdi meu celular", "perdi o aparelho", "levaram meu celular") -> Problem.STOLEN
            has("link estranho", "link suspeito", "cliquei num link", "cliquei em um link", "cliquei no link", "mensagem estranha", "sms estranho",
                "pediram codigo", "pediram o codigo", "pediram senha", "pediram minha senha", "codigo de verificacao", "golpe no whatsapp", "clonaram meu whatsapp",
                "caí num golpe", "cai num golpe", "cai no golpe", "fui enganado") -> Problem.PHISHING
            has("propaganda", "anuncio", "anuncios", "pop-up estranho", "popup estranho", "abrindo sozinho", "abre sozinho", "abriu sozinho",
                "notificacao estranha", "tela piscando", "app sozinho", "mexendo sozinho", "digitando sozinho") -> Problem.ADWARE
            has("ta lento", "esta lento", "muito lento", "ficou lento", "travando", "demorando", "pesado", "engasgando", "congelando") -> Problem.SLOW
            has("bateria acabando", "acaba rapido", "descarrega rapido", "dura pouco", "bateria viciada", "nao segura carga", "bateria nao dura") -> Problem.BATTERY
            has("sem internet", "internet lenta", "internet caindo", "wi-fi caindo", "nao conecta", "nao esta conectando", "sem sinal") -> Problem.NO_INTERNET
            has("socorro", "me ajuda", "preciso de ajuda", "to com problema", "estou com problema", "com um problema", "tenho um problema", "nao sei o que fazer",
                "algo errado", "ta estranho", "esta estranho", "esquisito", "nao ta funcionando", "nao esta funcionando", "deu problema", "bugou") -> Problem.HELP
            else -> null
        }
    }

    fun answer(p: Problem, run: (String) -> Reply): Reply = when (p) {
        Problem.STOLEN -> Reply(
            "Sinto muito. Faça agora, nesta ordem: 1) pelo computador ou outro celular, bloqueie ou apague o aparelho no Encontre Meu Dispositivo; 2) troque a senha do Google e do banco; 3) avise a operadora para bloquear o chip. Se o celular ainda está com você e acha que alguém mexeu, aperte o botão de pânico.",
            ChatCard("Celular roubado ou perdido", listOf("1. Encontre Meu Dispositivo" to "bloquear/apagar", "2. Senhas do Google e do banco" to "trocar", "3. Operadora" to "bloquear o chip"), Tone.BAD),
            listOf(
                ChatAction("Encontrar dispositivo", ChatAction.Kind.LINK, url = "https://www.google.com/android/find"),
                ChatAction("Conta Google", ChatAction.Kind.LINK, url = "https://myaccount.google.com/security-checkup"),
                ChatAction("🔒 Pânico", ChatAction.Kind.PANIC, danger = true),
            ),
        )
        Problem.PHISHING -> Reply(
            "Calma, vamos resolver. Nunca passe código que chega por SMS: banco e WhatsApp não pedem. Se você clicou no link ou digitou alguma senha: troque essa senha agora e deixe eu fazer uma varredura no celular. Se instalou algo depois do link, me diga que eu verifico.",
            null,
            listOf(
                ChatAction("Varredura agora", ChatAction.Kind.ASK, query = "Varredura agora"),
                ChatAction("Conta Google", ChatAction.Kind.LINK, url = "https://myaccount.google.com/security-checkup"),
                ChatAction("🔒 Pânico", ChatAction.Kind.PANIC, danger = true),
            ),
        )
        Problem.ADWARE -> run("Tem algo suspeito?").let { r ->
            r.copy(text = "Propaganda do nada ou app abrindo sozinho costuma ser um app com sobreposição ou acessibilidade. Já olhei: " + r.text)
        }
        Problem.SLOW -> run("Otimizar o celular").let { r -> r.copy(text = "Vamos ver o que está pesando. " + r.text) }
        Problem.BATTERY -> run("Quem está gastando bateria?").let { r -> r.copy(text = "Vamos achar quem está comendo a bateria. " + r.text) }
        Problem.NO_INTERNET -> run("Esse Wi-Fi é seguro?").let { r -> r.copy(text = "Vou checar sua conexão. " + r.text) }
        Problem.HELP -> Reply(
            "Tô aqui para ajudar. Me conta um pouco mais: o que está acontecendo? Toque no que for mais parecido, ou escreva do seu jeito.",
            null,
            listOf(
                ChatAction("Está lento", ChatAction.Kind.ASK, query = "O celular está lento"),
                ChatAction("Bateria acaba rápido", ChatAction.Kind.ASK, query = "A bateria acaba rápido"),
                ChatAction("Algo suspeito", ChatAction.Kind.ASK, query = "Tem algo suspeito?"),
                ChatAction("Internet ruim", ChatAction.Kind.ASK, query = "Estou sem internet"),
                ChatAction("Esquentando", ChatAction.Kind.ASK, query = "Temperatura do celular"),
                ChatAction("Espaço cheio", ChatAction.Kind.ASK, query = "Liberar espaço"),
            ),
        )
    }

    /** "Por quê?", "como assim?": explica o último assunto. */
    fun isWhy(q: String): Boolean {
        val t = clean(q)
        return t in setOf("por que", "porque", "pq", "como assim", "explica", "explica melhor", "nao entendi", "o que isso significa", "o que significa", "e dai", "e isso e ruim", "isso e ruim", "isso e grave", "e grave")
    }

    /** Perguntas sobre o próprio Hélio, em tom de conversa. */
    fun smallTalk(q: String): Reply? {
        fun has(vararg w: String) = w.any { it in q }
        return when {
            has("voce e inteligente", "vc e inteligente", "voce me entende", "voce entende", "voce aprende", "voce pensa") -> Reply(
                "Eu entendo bastante coisa do seu celular e do jeito que você escreve, até abreviação e erro de digitação. E aprendo com você: diga \"aprenda que X é Y\" e eu guardo.",
            )
            has("quem te criou", "quem te fez", "quem criou voce", "quem fez voce", "quem e seu criador", "quem e seu dono") -> Reply(
                "Fui feito pela CoffeeLabs, para cuidar deste celular e da casa junto com você.",
            )
            has("voce me escuta", "voce me ouve", "voce me espiona", "voce me vigia", "voce grava", "voce ve minhas mensagens", "voce le minhas mensagens", "voce ve minhas fotos") -> Reply(
                "Só quando você deixa: ao tocar no microfone, ou se você ligou a escuta do \"Hélio\". O som fica só na memória por um instante, nunca é gravado e não sai do celular. " +
                    "Suas mensagens e fotos eu não vejo: olho o estado do celular (bateria, apps, rede) e o que você me pede.",
            )
            has("voce dorme", "voce descansa", "voce cansa") -> Reply("Não durmo. 🙂 Mesmo com o app fechado eu acordo para as varreduras e para avisar se algo mudar.")
            has("to entediado", "estou entediado", "to entediada", "estou entediada", "sem nada pra fazer", "to atoa", "to a toa") -> Reply(
                "Então bora aproveitar: quer que eu faça um check-up do celular ou veja quem está no seu Wi-Fi?",
                null,
                listOf(ChatAction("Check-up", ChatAction.Kind.ASK, query = "Resumo do celular"), ChatAction("Quem está no Wi-Fi?", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?")),
            )
            has("vou dormir", "indo dormir", "ja vou deitar", "vou deitar") -> Reply(
                "Boa noite! Eu fico de vigia. Se quiser, antes de dormir eu confiro a rede de casa e o celular.",
                null,
                listOf(ChatAction("Conferir a rede", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?"), ChatAction("Conferir o celular", ChatAction.Kind.ASK, query = "Resumo do celular")),
            )
            has("cheguei em casa", "to em casa", "estou em casa", "ja cheguei") -> Reply(
                "Bem-vindo! Quer ver quem está no Wi-Fi ou abrir as câmeras?",
                null,
                listOf(ChatAction("Quem está no Wi-Fi?", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?"), ChatAction("Minhas câmeras", ChatAction.Kind.ASK, query = "Minhas câmeras")),
            )
            has("voce e de verdade", "voce e uma pessoa", "voce e humano", "voce e um robo", "voce e uma ia") -> Reply(
                "Sou um assistente que vive só neste celular. Não sou uma pessoa e não converso sobre tudo, mas do celular e da sua casa eu entendo bem.",
            )
            has("nao gostei", "voce errou", "ta errado", "esta errado", "resposta errada", "nao era isso", "nao foi isso que pedi") -> Reply(
                "Desculpa, entendi errado. Me diz de novo com outras palavras?",
            )
            has("espera", "calma ai", "um minuto", "um momento", "ja volto", "perai", "pera ai", "aguenta ai") -> Reply(listOf("Sem pressa. Estou aqui.", "Tranquilo, eu espero.").random())
            has("o que voce acha", "qual sua opiniao", "voce recomenda comprar", "devo comprar", "devo vender", "vale a pena comprar", "vale a pena investir") -> Reply(
                "Opinião sobre investimento ou compra eu não dou: não tenho como avaliar o seu caso. Posso trazer a cotação ou as notícias para você decidir.",
            )
            has("voce esta ai", "ta ai", "esta ai", "alo", "ei helio", "helio?") -> Reply(listOf("Estou aqui.", "Sempre por aqui.", "Presente. O que precisa?").random())
            has("bom trabalho", "mandou bem", "muito bom", "gostei", "ficou otimo", "ficou bom", "excelente", "perfeito") && q.split(' ').size <= 4 -> Reply(listOf("Valeu! 🙂", "Fico feliz em ajudar.", "Estamos juntos.").random())
            has("to cansado", "estou cansado", "dia dificil", "to estressado", "estou estressado", "to triste", "estou triste") -> Reply(
                "Sinto muito pelo dia puxado. Do celular e da casa eu cuido; descansa um pouco.",
            )
            has("quem sou eu", "voce me conhece", "sabe quem eu sou") -> Reply("Sei o que você me ensina e o que mais me pede. Não sei seu nome nem leio suas conversas. Se quiser, me ensine: \"aprenda que meu nome é …\".")
            has("desculpa", "foi mal", "me desculpe") -> Reply("Tranquilo! Do que você precisa?")
            q.trim() in setOf("kkk", "kkkk", "kkkkk", "haha", "hahaha", "rs", "rsrs") -> Reply("😄 Se precisar de algo, tô aqui.")
            has("estou com medo", "to com medo", "fiquei com medo", "preocupado", "preocupada", "nervoso", "nervosa") -> Reply(
                "Entendo, mas fica tranquilo: estou de olho. Me conta o que aconteceu que a gente resolve junto. Se achar que alguém está mexendo no celular agora, aperte o cadeado vermelho.",
                null,
                listOf(ChatAction("Tem algo suspeito?", ChatAction.Kind.ASK, query = "Tem algo suspeito?"), ChatAction("🔒 Pânico", ChatAction.Kind.PANIC, danger = true)),
            )
            // dicas de segurança: no Repertoire (1.22.0), uma diferente a cada pedido
            else -> null
        }
    }
}
