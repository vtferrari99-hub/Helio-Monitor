package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.util.HelioText

/**
 * 1.61.0: "isso eu não consigo". Pedido de AÇÃO que o Hélio não tem como fazer é respondido por ele mesmo, com o motivo
 * verdadeiro e o que dá para fazer no lugar. Antes, esse pedido caía na conversa livre, e o modelo (que não age)
 * inventava uma desculpa: "chame a api" depois de um por dentro virou "Não tenho acesso a APIs externas".
 *
 * Só vale DEPOIS de as regras, o dicionário e o cérebro não acharem um comando: o que o Hélio sabe fazer continua igual.
 * Lógica pura (sem Android). Cada alternativa oferecida é um comando que existe (o teste confere).
 */
object NaoConsigo {
    /** [entendido] = caso conhecido (o Hélio sabe o motivo). false = só não há comando para o pedido. Botões = (rótulo, pergunta). */
    data class Saida(val texto: String, val botoes: List<Pair<String, String>> = emptyList(), val entendido: Boolean = true)

    /** Pedido maior que isso é texto colado, não uma ordem. */
    const val MAX = 140

    private val helioRx = Regex("^(?:(?:ei|ola|oi|hey),? )?h[eé]lio[,:!]? ")
    private val politeRx = Regex(
        "^(?:por favor,? |pfv,? |agora |entao |ai |e |" +
            "(?:voce |vc |tu )?(?:pode|poderia|consegue|conseguiria|sabe) (?:me |pra mim |para mim )?|" +
            "(?:da|daria|tem como|teria como|e possivel|seria possivel) (?:pra|para|de) (?:voce |vc )?|tem como |" +
            "(?:eu )?(?:quero|queria|preciso|gostaria) que (?:voce |vc )?|(?:eu )?(?:quero|queria|preciso|gostaria de) |me ajud[ae] a )",
    )

    /** A frase sem acento, sem o "hélio," e sem o jeito educado de pedir ("você consegue…", "dá pra…", "quero que você…"). */
    fun pedido(frase: String): String {
        var t = HelioText.plain(frase).replace(Regex("[\"“”]"), "").replace(Regex("\\s+"), " ").trim().trimEnd('?', '!', '.', ' ')
        t = helioRx.replace(t, "")
        repeat(3) { t = politeRx.replace(t, "") }
        return t.trim()
    }

    private val apiRx = Regex(
        "\\b(?:cham\\w*|fac\\w*|faz\\w*|execut\\w*|rod\\w*|test\\w*|consult\\w*|dispar\\w*|bat\\w*|us[ae]r?|acess\\w*|requisit\\w*|invo[cq]\\w*)\\b.{0,30}\\b(?:api|apis|endpoint|endpoints)\\b",
    )
    private val callRx = Regex("^(?:me )?(?:lig(?:a|ue|ar)|telefon\\w+|disc(?:a|ue|ar)) (?:la )?(?:pra|para|pro|pros|pras|ao|aos|a) \\w|^(?:fac\\w*|faz\\w*) (?:uma )?(?:ligacao|chamada de (?:voz|video)|chamada (?:pra|para|pro))")
    private val msgRx = Regex("^(?:mand\\w+|envi\\w+|respond\\w+|encaminh\\w+) .{0,40}\\b(?:mensagem|mensagens|msg|sms|whatsapp|whats|zap|email|e-mail|telegram|direct|dm)\\b")
    private val moneyRx = Regex("^(?:pag\\w+|transfir\\w+|transfer\\w+|compr\\w+|(?:fac\\w*|faz\\w*|mand\\w+|envi\\w+) (?:um |o )?pix)\\b")
    private val cryptoRx = Regex("\\b(?:sol|usdc|eth|btc|bitcoin|cripto\\w*|wallet|carteira|subcarteira|token)\\b")
    private val intrudeRx = Regex(
        "^(?:hacke(?:ia|ie|ar)|invad(?:a|e|ir)|espion(?:a|e|ar)|clon(?:a|e|ar)|grampei\\w+|grampear)\\b|" +
            "^(?:rastre\\w+|localiz\\w+|descubr\\w+|descobr\\w+|quebr\\w+|roub\\w+) .{0,30}\\b(?:celular d\\w+|numero d\\w+|whatsapp d\\w+|instagram d\\w+|conta d\\w+|senha d\\w+|pessoa|namorad\\w+|espos\\w+|marid\\w+|vizinh\\w+)\\b",
    )
    private val powerRx = Regex("^(?:deslig\\w+|reinici\\w+|reboot\\w*|format\\w+|reset\\w+|restaur\\w+) .{0,14}\\b(?:celular|aparelho|telefone|android|sistema|galaxy)\\b")

    /** O pedido volta na resposta: número longo, senha ou token não voltam junto. */
    private val segredo = Regex("(?i)\\b(?:senha|password|token|codigo|código)\\b\\s*[:=]?\\s*\\S{4,}|\\b\\d[\\d .-]{4,}\\d\\b|gh[pousr]_[A-Za-z0-9]{20,}")

    /** Ordem de agir (no celular ou no mundo): imperativo ou infinitivo no começo. Pedido de conversa (conte, explique, escreva, traduza) não entra. */
    private val actRx = Regex(
        "^(?:me |nos )?(?:cham(?:a|e|ar)|lig(?:a|ue|ar)|telefon\\w+|mand(?:a|e|ar)|envi(?:a|e|ar)|encaminh\\w+|pag(?:a|ue|ar)|transfir\\w+|transfer(?:e|ir)|compr(?:a|e|ar)|" +
            "ped(?:e|ir)|peca|agend(?:a|e|ar)|marc(?:a|que|ar)|reserv(?:a|e|ar)|tir(?:a|e|ar) (?:uma |um )?(?:foto|print|selfie)|grav(?:a|e|ar)|film(?:a|e|ar)|" +
            "baix(?:a|e|ar)|instal(?:a|e|ar)|desinstal(?:a|e|ar)|apag(?:a|ue|ar)|delet(?:a|e|ar)|exclu(?:a|i|ir)|format(?:a|e|ar)|hacke\\w+|invad\\w+|clon(?:a|e|ar)|" +
            "espion\\w+|desbloque\\w+|reinici\\w+|deslig(?:a|ue|ar)|post(?:a|e|ar)|public(?:a|que|ar)|atend(?:a|e|er)|acess(?:a|e|ar)|log(?:a|ue|ar)|conect(?:a|e|ar)|" +
            "imprim\\w+|execut(?:a|e|ar)|rod(?:a|e|ar)|configur(?:a|e|ar)|sincroniz\\w+|escane\\w+|digitaliz\\w+|test(?:a|e|ar)|consult(?:a|e|ar))\\b",
    )

    /**
     * O que o Hélio responde, ou null se a frase não é um pedido de ação (aí segue para a pesquisa e a conversa livre).
     * [app] = o app do último "por dentro", quando ele é o assunto da conversa.
     */
    fun responder(frase: String, app: String? = null): Saida? {
        if (frase.length > MAX) return null
        val t = pedido(frase)
        if (t.length < 3) return null
        return when {
            apiRx.containsMatchIn(t) -> if (!app.isNullOrBlank()) Saida(
                "Isso eu não consigo: chamar a API do $app. A chave que achei está escrita dentro do app e é dele, não sua; usar seria entrar num serviço com a credencial de outro, e isso eu não faço. " +
                    "O que eu consigo é mostrar com quem o app fala.",
                listOf("Ver as APIs do ${app.take(24)}" to "apis do $app"),
            ) else Saida(
                "Isso eu não consigo: chamar uma API. Eu não faço chamadas em serviços dos outros. O que eu consigo é mostrar com quem um app fala (\"apis do\" e o nome do app) e conferir um arquivo OpenAPI que você me enviar.",
                emptyList(),
            )
            callRx.containsMatchIn(t) && !apiRx.containsMatchIn(t) -> Saida(
                "Isso eu não consigo: fazer ligações. Não tenho essa permissão no Android, de propósito: um app de segurança que liga sozinho seria um risco. O que eu faço é barrar as ligações que você não quer.",
                listOf("Quem foi bloqueado?" to "quem foi bloqueado?"),
            )
            msgRx.containsMatchIn(t) -> Saida(
                "Isso eu não consigo: mandar mensagem por você (SMS, WhatsApp, e-mail). Não tenho permissão para enviar nada em seu nome. O que eu faço é conferir uma mensagem que você recebeu e mandar um arquivo das Gavetas pelo WhatsApp, com a sua digital.",
                listOf("Isso é golpe?" to "isso é golpe?"),
            )
            moneyRx.containsMatchIn(t) && !cryptoRx.containsMatchIn(t) -> Saida(
                "Isso eu não consigo: pagar, transferir ou comprar. Não mexo com banco, Pix nem loja. Só a Wallet envia cripto, e sempre com a sua digital.",
                listOf("Abrir a Wallet" to "wallet"),
            )
            intrudeRx.containsMatchIn(t) -> Saida(
                "Isso eu não faço: invadir, espionar ou rastrear outra pessoa. Eu protejo o seu celular, as suas contas e a sua rede; não ataco as dos outros.",
                listOf("Tem algo suspeito?" to "Tem algo suspeito?"),
            )
            powerRx.containsMatchIn(t) -> Saida(
                "Isso eu não consigo: desligar, reiniciar ou formatar o celular. O Android não deixa um app fazer isso, e a Trava do Hélio só tem o poder de bloquear a tela. Para desligar, segure o botão lateral.",
            )
            actRx.containsMatchIn(t) -> Saida(
                "Isso eu não consigo fazer: não tenho um comando para \"${segredo.replace(frase.trim().trimEnd('.', '!', '?'), "[oculto]").take(60)}\". Eu só ajo pelos comandos que conheço; a conversa livre conversa, mas não executa nada.",
                listOf("O que você sabe fazer?" to "o que você sabe fazer"),
                entendido = false,
            )
            else -> null
        }
    }
}
