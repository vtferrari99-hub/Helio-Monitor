package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.util.HelioText

/**
 * Compreensão aguçada (0.99.0): o que o Hélio percebe na frase além das palavras.
 *
 * - **Negação:** "não bloqueia o WhatsApp", "nunca desliga o firewall" não podem virar a ação ao contrário.
 *   O Hélio não executa nada: confirma o que entendeu e oferece o pedido contrário como botão.
 * - **Pedido certeiro:** frases que as regras pegavam pelo lado errado ("qual a versão do Android" abria a versão do Hélio,
 *   "que apps eu instalei" abria a análise de APK). Viram o pedido certo, sempre um botão que o Hélio entende.
 * - **Escolher um botão falando:** "a primeira", "a segunda", "opção 3", "a última" tocam o botão da última resposta
 *   (só botões de pergunta; os que agem continuam só pelo toque).
 * - **Falta um detalhe:** "bloqueia a internet do app" → "Qual app?"; a resposta seguinte completa o pedido.
 * Tudo local e testável (sem Android).
 */
object Grasp {

    // ---------- negação ----------

    /** O verbo negado e o pedido contrário (null = não tem contrário que faça sentido; o Hélio só não faz). */
    data class Negated(val verb: String, val rest: String, val inverse: String?)

    private val verbs: Map<String, Pair<String, String?>> = buildMap {
        fun add(forms: String, base: String, inverse: String?) = forms.split(' ').forEach { put(it, base to inverse) }
        add("bloqueia bloquear bloqueie bloqueio barra barre barrar corta corte cortar", "bloquear", "liberar")
        add("libera liberar libere solta solte soltar permite permita permitir", "liberar", "bloquear")
        add("liga ligar ligue ativa ativar ative", "ligar", "desligar")
        add("desliga desligar desligue desativa desativar desative", "desligar", "ligar")
        add("apaga apagar apague exclui excluir exclua deleta deletar delete", "apagar", null)
        add("trava travar trave tranca trancar tranque", "travar", null)
        add("instala instalar instale", "instalar", null)
        add("desinstala desinstalar desinstale remove remover remova", "remover", null)
    }

    private val negRx = Regex(
        "^(?:h[eé]lio )?(?:nao|nunca|jamais)(?: (?:quero que(?: voce)?|precisa(?: de)?|e para|e pra|pode|vai|e pra voce|e para voce|voce|me))? ([a-z]+)\\b ?(.*)$",
    )

    /**
     * Pedido de ação negado. null = a frase não é uma ação com "não" (pergunta com "?", "não consigo ligar…" e
     * "não abrir ao desbloquear" seguem o caminho de sempre).
     */
    fun negated(raw: String): Negated? {
        if (raw.trim().endsWith("?")) return null
        val q = HelioText.words(raw)
        val m = negRx.matchEntire(q) ?: return null
        val (base, inverse) = verbs[m.groupValues[1]] ?: return null
        return Negated(base, m.groupValues[2].trim(), inverse)
    }

    /** A resposta para um pedido negado: não age; confirma e, se houver, oferece o contrário como botão. */
    fun negationReply(n: Negated): Reply {
        // "não liga não", "não liga pra isso": jeito de falar "deixa pra lá"
        if (n.rest.isBlank() || Regex("^(?:pra|para|nao|n)\\b").containsMatchIn(n.rest)) return Reply("Combinado, não faço nada.")
        val inverse = n.inverse ?: return Reply("Combinado: não vou ${n.verb} ${n.rest}.")
        val ask = "$inverse ${n.rest}"
        return Reply(
            "Combinado: não vou ${n.verb} ${n.rest}. Se a ideia era $ask, toque no botão; se não, deixo como está.",
            null,
            listOf(ChatAction(ask.replaceFirstChar { it.uppercase() }, ChatAction.Kind.ASK, query = ask)),
        )
    }

    // ---------- pedido certeiro ----------

    /** (trecho, pedido): frases que as regras pegavam pelo lado errado. O pedido é sempre um botão conhecido. */
    private val certain: List<Pair<Regex, String>> = listOf(
        "\\b(?:que|quais) (?:apps?|aplicativos?) (?:eu )?instalei\\b|\\bo que (?:eu )?instalei\\b|\\bapps? que (?:eu )?instalei\\b" to "apps instalados recentes",
        "\\bversao do (?:android|sistema)\\b" to "sistema",
        "\\b(?:atualizacao|patch) de seguranca\\b" to "protecoes do aparelho",
        "\\b(?:essa|esta) rede\\b.*\\b(?:confiavel|segura|perigosa)\\b|\\b(?:wi ?fi|wifi)\\b.*\\b(?:confiavel|perigoso|perigosa)\\b" to "esse wi-fi e seguro",
        "\\b(?:avisos|alertas|notificacoes) (?:que )?o h[eé]lio (?:manda|envia|da)\\b|\\bconfigurar (?:os |as )?(?:alertas|avisos|notificacoes) do h[eé]lio\\b" to "notificacoes do helio",
        "\\bo h[eé]lio (?:acessa|usa|fala com|conversa com)\\b.*\\bsites?\\b|\\bquais sites o h[eé]lio\\b" to "conectores do helio",
        "\\b(?:colocar|adicionar|cadastrar|botar) (?:mais )?uma (?:nova )?camera\\b" to "adicionar camera",
        "\\b(?:verifica|verificar|confere|conferir|valida|validar) (?:esse |este |o )?(?:arquivo|manual|documento) de api\\b" to "verificar manual de api",
        "\\b(?:arquivos|coisas) que (?:eu )?baixei\\b" to "vigiar downloads",
        "\\bhistorico de quem (?:conectou|entrou)\\b" to "historico da rede",
        "\\bgigas? livres?\\b|\\bespaco livre\\b" to "abra memoria",
    ).map { (pattern, into) -> Regex(pattern) to into }

    /** O pedido certo para uma frase que as regras pegariam pelo lado errado. null = segue o caminho de sempre. */
    fun certain(raw: String): String? {
        val q = HelioText.words(raw)
        if (q.isBlank() || negRx.matches(q)) return null
        // 1.68.0: "este wi-fi é confiável" (marcar) e "o Nubank só em wi-fi confiável" são da rede confiável, não do "é seguro?"
        if (FirewallSkill.isTrustCommand(raw)) return null
        val meant = certain.firstOrNull { it.first.containsMatchIn(q) }?.second ?: return null
        // o pedido certo já é a própria frase ("verificar manual de api"): segue o caminho de sempre, senão o
        // "certeiro" chamaria a si mesmo sem fim
        return meant.takeIf { HelioText.words(it) != q }
    }

    // ---------- escolher um botão falando ----------

    private val ordinals = mapOf(
        "primeira" to 0, "primeiro" to 0, "1" to 0, "um" to 0, "uma" to 0,
        "segunda" to 1, "segundo" to 1, "2" to 1, "dois" to 1, "duas" to 1,
        "terceira" to 2, "terceiro" to 2, "3" to 2, "tres" to 2,
        "quarta" to 3, "quarto" to 3, "4" to 3, "quatro" to 3,
        "quinta" to 4, "quinto" to 4, "5" to 4, "cinco" to 4,
        "ultima" to -1, "ultimo" to -1,
    )
    private val ordinalRx = Regex("^(?:h[eé]lio )?(?:(?:a|o|na|no|essa|esse) )?(?:(?:opcao|botao|numero) )?(?:(?:a|o) )?([a-z0-9]+)(?: (?:opcao|botao))?(?: (?:por favor|ai|h[eé]lio))?$")

    /** "a segunda", "opção 3", "o último" → posição do botão (0 = o primeiro, -1 = o último). null = não é escolha. */
    fun ordinal(raw: String): Int? {
        val q = HelioText.words(raw)
        if (q.isBlank() || q.split(' ').size > 5) return null
        val m = ordinalRx.matchEntire(q) ?: return null
        val word = m.groupValues[1]
        // "um", "uma" e "dois" sozinhos são ambíguos ("uma", "um"): só valem com "opção"/"número"/"botão"
        if (word in setOf("um", "uma", "dois", "duas", "tres") && !Regex("\\b(?:opcao|botao|numero)\\b").containsMatchIn(q)) return null
        return ordinals[word]
    }

    /**
     * O botão que você escolheu falando. Só botões de pergunta (Kind.ASK) rodam por aqui; os que agem (liberar com
     * digital, pânico, instalar…) continuam só pelo toque.
     */
    fun choose(pos: Int, actions: List<ChatAction>): ChatAction? {
        if (actions.isEmpty()) return null
        val i = if (pos < 0) actions.size - 1 else pos
        return actions.getOrNull(i)
    }

    // ---------- falta um detalhe ----------

    private val needAppRx = Regex(
        "^(?:h[eé]lio )?((?:bloquear|bloqueia|liberar|libera|travar|trava|valide|validar|valida|verificar|verifica|raio x d[oe]|abrir|abre)" +
            "(?: (?:a )?(?:internet|net|rede|acesso a internet|acesso) d[oe])?(?: (?:o|um|esse|este))?) (?:app|aplicativo)(?: (?:pra mim|por favor|agora))?$",
    )

    /** "bloqueia a internet do app" → "bloqueia a internet do %s" (o nome do app vem na resposta seguinte). null = não falta. */
    fun needsApp(raw: String): String? {
        val q = HelioText.words(raw)
        val m = needAppRx.matchEntire(q) ?: return null
        val head = m.groupValues[1].replace(Regex(" (?:o|um|esse|este)$"), "")
        return "$head %s"
    }

    /** Começo do pedido que anota a resposta a uma pergunta do Hélio (ver PerguntasSkill). */
    const val ANSWER_PREFIX = "resposta pergunta "

    /** A resposta curta ("instagram", "o tiktok") completa o pedido que esperava o nome do app. null = não parece um nome. */
    fun fill(template: String, raw: String): String? {
        val q = HelioText.words(raw).removePrefix("o ").removePrefix("a ").removePrefix("do ").removePrefix("da ").removePrefix("app ").trim()
        // nome de app é curto; a resposta a uma pergunta do Hélio ("entre 23h e 6h30 nos dias de semana") pode ser maior
        val answer = template.startsWith(ANSWER_PREFIX)
        val limit = if (answer) 12 else 4
        if (q.isBlank() || q.split(' ').size > limit || negRx.matches(q)) return null
        // a resposta vai como você escreveu ("23:00", "6h30"); o nome de app vai limpo
        return template.replace("%s", if (answer) HelioText.squeeze(raw).take(120) else q)
    }
}
