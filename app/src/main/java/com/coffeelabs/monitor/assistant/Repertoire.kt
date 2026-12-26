package com.coffeelabs.monitor.assistant

import kotlin.random.Random

/**
 * Repertório de conversa do Hélio (1.22.0): o papo do dia a dia, curiosidades de tecnologia, dicas de segurança que
 * mudam a cada pedido, os "gostos" dele, mini-jogos (moeda, dado, número, jokenpô, "escolhe entre A ou B")
 * e historinhas curtas.
 *
 * Regras da persona valem aqui: fala curta (no máximo 2 frases, historinha 3), uma ideia por fala, gíria leve,
 * nunca se gabar, nunca prometer o que não faz. Nada aqui mexe no celular: os botões só fazem perguntas.
 * Nunca repete uma fala que saiu há pouco neste chat (as 10 últimas), enquanto houver outra no grupo.
 * Lógica pura: sem Android, para dar para testar.
 */
object Repertoire {

    /** Fala do Hélio e, se couber, botões de pergunta (texto do botão, pergunta enviada). */
    data class Line(val text: String, val asks: List<Pair<String, String>> = emptyList())

    private const val NO_REPEAT = 10

    /** A frase sem acento, minúscula e sem pontuação (o que você escreveu, sem o corretor). */
    fun plain(raw: String): String = java.text.Normalizer.normalize(raw.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[!?.,;:\"“”()]+"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /** Palavra no começo de palavra: "frio" vale em "que frio", não em "arrefrio". */
    private fun starts(q: String, w: String): Boolean {
        var i = q.indexOf(w)
        while (i >= 0) {
            if (i == 0 || !q[i - 1].isLetterOrDigit()) return true
            i = q.indexOf(w, i + 1)
        }
        return false
    }

    /** Escolhe na lista uma fala que não saiu nas últimas 10, começando num ponto que muda a cada conversa. */
    fun fresh(options: List<String>, seed: Int, recent: List<String>): String {
        val r = recent.takeLast(NO_REPEAT).toSet()
        val start = Math.floorMod(seed, options.size)
        return options.indices.map { options[(start + it) % options.size] }.firstOrNull { it !in r } ?: options[start]
    }

    // ---------- falas ----------

    val tips = listOf(
        "Ligue a verificação em duas etapas no e-mail e no banco. Senha vazada sozinha não abre a porta.",
        "Código que chega por SMS é só seu. Banco, loja ou parente nunca precisam dele.",
        "Instale apps só da Play Store ou da Galaxy Store. APK mandado por link é a porta preferida do golpe.",
        "Mantenha o Android atualizado: cada atualização fecha falhas que já estão sendo usadas por aí.",
        "Use uma senha diferente em cada site. Se um vazar, os outros continuam fechados.",
        "Em Wi-Fi público, deixe o banco para os dados móveis. É mais difícil alguém espiar.",
        "Desconfie da pressa: \"última chance\" e \"sua conta será bloqueada\" são iscas clássicas.",
        "Revise quem usa o microfone e a localização. App de lanterna não precisa de nenhum dos dois.",
        "\"Banco\" ligando para pedir senha ou para você instalar um app é golpe. Desligue e ligue você no número do cartão.",
        "Bloqueio de tela com digital e senha forte segura muito se o celular sumir.",
        "Antes de pagar por link, confira o endereço do site letra por letra. Golpe adora trocar uma letrinha.",
        "Troque a senha de fábrica do roteador. A senha que vem de fábrica é a primeira que um invasor tenta.",
    )

    val facts = listOf(
        "O nome Bluetooth vem de um rei viking, Harald \"Dente-Azul\", que uniu a Dinamarca. O logo junta as iniciais dele em runas.",
        "O primeiro SMS foi mandado em 1992 e dizia \"Merry Christmas\". Feliz Natal, por mensagem.",
        "O QR Code nasceu em 1994, na Denso Wave, no Japão, para rastrear peças de carro.",
        "Em 1947 acharam uma mariposa presa num computador em Harvard. Ela foi colada no caderno como o primeiro \"bug\" de verdade.",
        "Phishing vem de fishing, pescar: o golpista joga a isca e espera alguém morder.",
        "CAPTCHA é um teste para separar gente de robô. Por isso ele te faz achar semáforos nas fotos.",
        "O Cabir, de 2004, foi o primeiro worm de celular conhecido. Ele se espalhava por Bluetooth.",
        "Wi-Fi não é abreviação de nada: foi um nome inventado por uma agência de marketing.",
        "A senha mais usada do mundo segue sendo \"123456\". Não seja estatística. 😄",
        "O Brain, de 1986, é tido como o primeiro vírus de PC. Foi feito por dois irmãos no Paquistão.",
        "O @ do e-mail foi escolhido em 1971 por Ray Tomlinson, no primeiro e-mail mandado entre computadores.",
        "O primeiro celular vendido, o Motorola DynaTAC, pesava quase 1 kg e a bateria durava uns 30 minutos de ligação.",
    )

    private val stories = listOf(
        "Era uma vez um celular que clicava em todo link. Um dia chegou um tal de Hélio… e o celular nunca mais caiu em golpe. Fim. 😄",
        "Um app de lanterna pediu acesso ao microfone. Eu perguntei \"pra quê?\" e ele nunca respondeu. Moral: permissão demais é pista.",
        "Um roteador viveu anos com a senha de fábrica. Até que o dono trocou, e o vizinho perdeu a internet de graça. Fim.",
        "Chegou um SMS: \"seu pacote está retido, pague aqui\". O dono me mostrou o link antes de clicar. O golpista ficou esperando até hoje.",
    )

    private val motivation = listOf(
        "Um passo de cada vez ainda é andar.",
        "Dia difícil passa. Você já passou por outros.",
        "Feito é melhor que perfeito. Bora?",
        "Quem cuida da própria segurança tem disciplina. Isso vale pra tudo.",
        "Respira, organiza e ataca uma coisa só. O resto espera.",
    )

    private val doing = listOf(
        "Vigiando a rede e os apps. O de sempre.",
        "De olho no seu celular. Rotina de guardião.",
        "Conferindo se tudo segue em ordem.",
        "Esperando você mandar. E vigiando enquanto isso.",
    )

    // ---------- reconhecer ----------

    private fun any(q: String, vararg w: String) = w.any { starts(q, it) }

    /** Fala do celular: aí não é papo, é pedido (calor do celular, bateria…). */
    private val deviceRx = Regex("\\b(?:celular|cel|aparelho|telefone|bateria|carregador|processador|cpu|tela)\\b")

    /** Frio e calor do tempo lá fora ficam com o clima ("que frio em SP", "vai fazer calor amanhã"). */
    private val weatherRx = Regex("\\b(?:em|la fora|na rua|na cidade|amanha|previsao|graus|vai fazer|esta fazendo|ta fazendo|hoje a noite)\\b")

    /** A fala do repertório para [raw] (o que você escreveu) ou para [clean] (já com o corretor). null = não é com ele. */
    fun answer(clean: String, raw: String, seed: Int, recent: List<String>, rnd: Random = Random.Default): Line? {
        val p = plain(raw)
        return match(p, raw, seed, recent, rnd) ?: if (clean != p) match(clean, raw, seed, recent, rnd) else null
    }

    private fun match(q: String, raw: String, seed: Int, recent: List<String>, rnd: Random): Line? {
        fun has(vararg w: String) = any(q, *w)
        fun pick(list: List<String>) = fresh(list, seed, recent)
        val words = q.split(' ').size
        return when {
            // ---- jogos ----
            has("cara ou coroa", "joga uma moeda", "jogar uma moeda", "jogar moeda", "joga a moeda", "lanca uma moeda", "tira cara ou coroa") ->
                Line(if (rnd.nextBoolean()) "Deu cara! 🪙" else "Deu coroa! 🪙", listOf("Jogar de novo" to "cara ou coroa"))
            has("rola um dado", "rolar um dado", "rola o dado", "rolar dado", "joga um dado", "jogar um dado", "joga o dado", "jogar dado", "lanca um dado") ->
                Line("🎲 Caiu ${rnd.nextInt(1, 7)}.", listOf("Rolar de novo" to "rola um dado"))
            has("sorteia um numero", "sortear um numero", "sorteia numero", "numero aleatorio", "escolhe um numero", "pensa num numero", "pense num numero", "sorteia de", "sortear de") ->
                range(q).let { (a, b) -> Line("Deu ${rnd.nextLong(a, b + 1)}. (de $a a $b)", listOf("Sortear de novo" to "sorteia um numero de $a a $b")) }
            has("jokenpo", "pedra papel e tesoura", "pedra papel tesoura", "pedra papel ou tesoura") -> jokenpo(q, rnd)
            choiceAsk(q) -> options(raw).let { opts ->
                if (opts.size < 2) Line("Me diz as opções assim: \"escolhe entre pizza ou hambúrguer\".")
                else Line(listOf("Vai de %s.", "Eu iria de %s.", "%s. Confia. 😄").let { it[rnd.nextInt(it.size)] }.format(opts[rnd.nextInt(opts.size)]).replaceFirstChar { it.uppercase() })
            }

            // ---- puxar papo, curiosidade, dica, história ----
            has("outra curiosidade", "mais uma curiosidade", "me conta uma curiosidade", "conta uma curiosidade", "uma curiosidade", "curiosidade", "fato curioso", "algo interessante", "me surpreende", "me ensina algo", "me ensina alguma coisa") && words <= 6 ->
                Line(pick(facts), listOf("Outra curiosidade" to "outra curiosidade"))
            has("outra dica", "mais uma dica", "alguma dica", "me da uma dica", "me de uma dica", "dica de seguranca", "o que voce recomenda", "o que me recomenda") && words <= 7 ->
                Line(pick(tips), listOf("Outra dica" to "outra dica", "Conferir o celular" to "Resumo do celular"))
            has("conta uma historia", "me conta uma historia", "conta uma historinha", "conta historia", "outra historia", "uma historinha") ->
                Line(pick(stories), listOf("Outra história" to "outra historia"))
            has("puxa assunto", "puxa um assunto", "vamos conversar", "bora conversar", "quero conversar", "fala alguma coisa", "diz alguma coisa", "conversa comigo", "papo") && words <= 5 ->
                Line(
                    pick(listOf("Bora! Quer uma curiosidade de tecnologia, uma dica ou uma piada?", "Tô dentro. Curiosidade, dica de segurança ou piada?", "Bora prosear! Escolhe um:")),
                    listOf("Curiosidade" to "me conta uma curiosidade", "Dica" to "me da uma dica", "Piada" to "piada"),
                )
            has("me anima", "me motiva", "preciso de motivacao", "frase motivacional", "me da forca", "uma frase boa", "fala algo bonito") -> Line(pick(motivation))

            // ---- o dia a dia de quem fala ----
            has("to feliz", "estou feliz", "to animado", "estou animado", "to animada", "estou animada", "dia bom", "hoje foi bom", "deu tudo certo", "to de boa", "estou de boa") && words <= 7 && !starts(q, "nao") ->
                Line(pick(listOf("Aí sim! Dia bom merece ser bem aproveitado.", "Que bom! Fico de olho aqui pra nada atrapalhar.", "Boa! Isso merece um café comemorativo. ☕")))
            has("to com fome", "estou com fome", "que fome", "bateu a fome", "morrendo de fome", "vou almocar", "vou jantar", "hora do almoco", "hora da janta") ->
                Line(pick(listOf("Vai comer tranquilo, que eu cuido daqui.", "Bom apetite! Se pedir delivery, confere o link do pagamento antes. 😉", "Comida primeiro. O celular fica comigo.")))
            has("to com sono", "estou com sono", "que sono", "morrendo de sono", "caindo de sono") ->
                Line(pick(listOf("Descansa. Eu não durmo, então pode deixar.", "Sono é sinal. Vai deitar que a vigia é comigo.")))
            has("nao consigo dormir", "to sem sono", "estou sem sono", "insonia", "perdi o sono") ->
                Line("Tenta deixar o celular um pouco de lado: tela acesa atrapalha o sono. Eu cuido dele daqui.")
            !deviceRx.containsMatchIn(q) && !weatherRx.containsMatchIn(q) &&
                has("to com calor", "estou com calor", "que calor", "ta um calor", "morrendo de calor", "calor do cao", "calorao", "que calorao") ->
                Line(pick(listOf("Calor, né? Só não deixa o celular no sol: ele sofre junto.", "Água e sombra! E o celular longe do painel do carro.")), listOf("Clima agora" to "clima hoje"))
            !deviceRx.containsMatchIn(q) && !weatherRx.containsMatchIn(q) &&
                has("to com frio", "estou com frio", "que frio", "ta um frio", "morrendo de frio") ->
                Line(pick(listOf("Se agasalha! Eu sigo de olho por aqui.", "Frio bom pra ficar em casa. E bateria cai mais rápido no frio, viu?")), listOf("Clima agora" to "clima hoje"))
            has("vou trabalhar", "indo trabalhar", "indo pro trabalho", "to no trabalho", "estou no trabalho", "cheguei no trabalho", "cheguei no servico", "to no servico") ->
                Line("Bom trabalho! Se for usar o Wi-Fi de lá, eu confiro se é seguro.", listOf("Esse Wi-Fi é seguro?" to "esse wi-fi é seguro?"))
            has("to dirigindo", "estou dirigindo", "vou dirigir", "pegando a estrada", "to no transito", "estou no transito") ->
                Line("Foco na pista! Celular depois, que eu seguro as pontas aqui.")
            has("vou pra academia", "vou para a academia", "vou para academia", "to na academia", "estou na academia", "vou treinar", "indo treinar", "vou correr", "indo correr") ->
                Line(pick(listOf("Bora! Treino bom. O celular fica comigo.", "Aí sim! Hidrata e manda ver.")))
            has("sextou", "hoje e sexta", "finalmente sexta") ->
                Line(pick(listOf("Sextou! 🎉 Aproveita, que a vigia é comigo.", "Sextou com segurança: eu cuido do celular, você cuida da diversão.")))
            has("odeio segunda", "segunda feira de novo", "segundou", "hoje e segunda") ->
                Line(pick(listOf("Segunda passa. Um café e bora. ☕", "Segunda é só o aquecimento da semana.")))
            has("bom fim de semana", "chegou o fim de semana", "fim de semana chegou") || q == "fim de semana" ->
                Line("Bom fim de semana! Descansa, que eu continuo de plantão.")
            has("hoje e meu aniversario", "e meu aniversario", "fiz aniversario", "to fazendo aniversario", "estou fazendo aniversario") ->
                Line("Parabéns! 🎉 Presente meu: mais um ano de celular protegido.")
            has("me deseja sorte", "me deseje sorte", "torce por mim", "torca por mim") -> Line("Boa sorte! Vai dar certo. 🍀")
            has("to sozinho", "estou sozinho", "to sozinha", "estou sozinha", "me sinto sozinho", "me sinto sozinha") ->
                Line("Tô aqui pra conversar. E chamar alguém de confiança pra um papo também faz bem, viu?")

            // ---- sobre o Hélio ----
            has("o que voce esta fazendo", "o que voce ta fazendo", "o que esta fazendo", "o que ta fazendo", "fazendo o que", "ta fazendo o que") && words <= 6 && !deviceRx.containsMatchIn(q) -> Line(pick(doing))
            has("sua cor favorita", "sua cor preferida", "qual sua cor", "qual a sua cor") -> Line("Amarelo de gás hélio aceso. Combina com o meu núcleo.")
            has("sua comida favorita", "sua comida preferida", "o que voce come", "voce come o que", "voce gosta de comer") -> Line("Cookies… mas só os de site confiável. 🍪")
            has("qual seu time", "qual o seu time", "voce torce", "torce pra quem", "torce para quem", "seu time do coracao") -> Line("Torço pro time da sua segurança: zero gol tomado. ⚽")
            has("quantos anos voce tem", "qual sua idade", "qual a sua idade", "voce e novo", "voce e velho") -> Line("Conto a idade em versões, não em anos. Cada atualização é um aniversário.")
            has("onde voce mora", "onde voce vive", "voce mora onde", "voce mora aonde", "onde voce fica") -> Line("Moro aqui, no seu celular. Não tenho casa na nuvem.")
            has("por que helio", "porque helio", "por que voce se chama helio", "porque voce se chama helio", "por que o nome helio", "por que seu nome e helio", "de onde vem seu nome", "por que esse nome") ->
                Line("Hélio é o gás nobre: leve, estável e não reage com ninguém. Eu vigio o seu celular do mesmo jeito, sem me misturar com o resto.")
            has("qual seu signo", "qual o seu signo", "voce tem signo") -> Line("Gás nobre com ascendente em firewall. Horóscopo eu deixo com você.")
            has("voce sonha", "voce tem sonhos", "qual seu sonho") -> Line("Se eu sonho, é com senha forte em todo lugar.")
            has("voce namora", "voce tem namorada", "voce tem namorado", "voce e casado", "voce e solteiro") -> Line("Minha relação séria é com a sua segurança. 😄")
            has("voce gosta do seu trabalho", "voce gosta de trabalhar", "voce gosta do que faz") -> Line("Gosto. Proteger é o que eu faço melhor.")
            has("se voce fosse humano", "se voce fosse gente", "se voce fosse uma pessoa") -> Line("Tomaria um café e trocaria todas as senhas fracas do mundo. ☕")
            has("voce acredita em deus", "voce tem religiao", "voce e deus") -> Line("Com esse nome, a pergunta é capciosa. 😄 Fé é com cada um; eu fico na segurança.")
            has("sentido da vida", "qual o sentido de tudo") -> Line("Tem quem diga que é 42. Pra mim, é você dormir tranquilo.")
            has("parabens helio", "feliz aniversario helio") -> Line("Valeu! Conto meus aniversários em versões. 🎂")
            has("voce morre", "voce vai morrer", "voce tem medo de morrer") -> Line("Enquanto eu estiver instalado, tô de vigia. É isso que importa.")
            else -> null
        }
    }

    // ---------- jogos ----------

    private val numberRx = Regex("-?\\d{1,9}")

    /** "de 1 a 10", "entre 5 e 50", "até 6": a faixa do sorteio (padrão 1 a 100). */
    fun range(q: String): Pair<Long, Long> {
        val n = numberRx.findAll(q).map { it.value.toLong() }.toList()
        return when {
            n.size >= 2 -> minOf(n[0], n[1]) to maxOf(n[0], n[1])
            n.size == 1 -> if (n[0] >= 1) 1L to n[0] else n[0] to 1L
            else -> 1L to 100L
        }
    }

    private val moves = listOf("pedra", "papel", "tesoura")

    private fun jokenpo(q: String, rnd: Random): Line {
        val asks = listOf("🪨 Pedra" to "jokenpo pedra", "📄 Papel" to "jokenpo papel", "✂️ Tesoura" to "jokenpo tesoura")
        val yours = moves.filter { starts(q, it) }.singleOrNull() ?: return Line("Bora! Escolhe a sua que eu jogo junto.", asks)
        val mine = moves[rnd.nextInt(3)]
        val beats = mapOf("pedra" to "tesoura", "papel" to "pedra", "tesoura" to "papel")
        val result = when {
            mine == yours -> "Empate!"
            beats[yours] == mine -> "Você ganhou! 🎉"
            else -> "Ganhei essa. 😄"
        }
        return Line("Eu fui de $mine. $result", asks)
    }

    private val choiceRx = Regex("^(?:h[eé]lio )?(?:me ajuda a escolher|me ajude a escolher|escolhe|escolha|escolher|decide|decida)\\b")

    /** "escolhe entre pizza ou hambúrguer", "decide: praia ou campo". */
    fun choiceAsk(q: String): Boolean = choiceRx.containsMatchIn(q) && (" ou " in q || " entre " in q)

    /** As opções como você escreveu ("Pizza", "hambúrguer"), sem o "escolhe entre". */
    fun options(raw: String): List<String> {
        var t = raw.trim().trimEnd('?', '!', '.')
        val low = t.lowercase()
        val cut = listOf(" entre ", ":").map { low.indexOf(it).let { i -> if (i < 0) -1 else i + it.length } }.filter { it > 0 }.minOrNull()
            ?: Regex("^(?:h[eé]lio,?\\s+)?(?:me ajud[ae] a escolher|escolh[ae]r?|decid[ae])\\s+(?:pra mim\\s+|para mim\\s+)?", RegexOption.IGNORE_CASE).find(t)?.range?.last?.plus(1)
            ?: 0
        t = t.substring(cut)
        return t.split(Regex("\\s+ou\\s+|\\s*,\\s*|\\s+e\\s+", RegexOption.IGNORE_CASE))
            .map { it.trim().trim('"', '“', '”', '\'').trim() }
            .filter { it.isNotBlank() && it.length <= 60 }
            .distinctBy { it.lowercase() }
            .take(6)
    }
}
