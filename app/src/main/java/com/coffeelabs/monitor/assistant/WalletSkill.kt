package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WalletPeriod
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Abas da Wallet, na ordem em que aparecem no alto da tela. [ready] = já funciona;
 * as outras mostram o que vem e em qual fase entra.
 */
enum class WalletTab(val label: String, val ready: Boolean, val phase: Int) {
    // 1.3.1: o saldo vem primeiro e o gráfico fica antes do bot
    SALDO("Saldo", true, 1),
    RECEBER("Receber", true, 2),
    ENVIAR("Enviar", true, 3),
    // 1.5.0: comprar e vender SOL na hora (pela Jupiter, com a digital)
    TROCAR("Trocar", true, 4),
    GRAFICO("Gráfico", true, 1),
    BOT("Bot", true, 4),
    // 1.12.0: rede Ethereum e Base, só ver e receber (o mesmo endereço nas duas)
    ETH("ETH", true, 5),
}

/** Rascunho de envio vindo da conversa: moeda, valor como foi dito e endereço (qualquer um pode faltar). */
data class SendDraft(val asset: com.coffeelabs.monitor.data.SendAsset?, val amount: String?, val to: String?)

/** Rascunho de troca vindo da conversa: comprar (true) ou vender SOL e o valor como foi dito (na moeda que entra). */
data class SwapDraft(val buy: Boolean, val amount: String?)

/** Rascunho de regra do bot vindo da conversa: % de ganho, % de perda e SOL como foi dito (qualquer um pode faltar). */
data class BotDraft(val gain: String?, val loss: String?, val amount: String?)

/**
 * Recados da conversa para a tela da Wallet. Nada daqui é gravado em arquivo.
 * [unlocked] só vira true depois da digital; a trava, sair do chat ou sair do Hélio voltam para false.
 */
object WalletBus {
    val tab = MutableStateFlow(WalletTab.SALDO)
    val period = MutableStateFlow(WalletPeriod.H4)
    /** Sobe 1 a cada "atualizar" (ou endereço novo): a tela busca de novo. */
    val reload = MutableStateFlow(0)
    /** 2.1.0: valores escondidos de fábrica; voltam a esconder a cada tranca. */
    val hideValues = MutableStateFlow(true)
    /** O total em reais já lido, para o alto do painel. Só na memória, some ao trancar. */
    val total = MutableStateFlow<String?>(null)
    val unlocked = MutableStateFlow(false)
    /** true = a faixa de chat abriu a conversa inteira; um pedido da Wallet volta para a tela dela. */
    val showChat = MutableStateFlow(false)
    /** true = anotando ou digitando a frase: a trava por falta de toque espera 10 min em vez de 2. */
    val longTask = MutableStateFlow(false)
    /** Pedido da conversa para a aba Enviar ("enviar 0,1 sol para <endereço>"): só preenche, nunca assina. */
    val sendDraft = MutableStateFlow<SendDraft?>(null)
    /** Pedido da conversa para a aba Trocar ("comprar sol com 10 usdc"): só preenche, nunca assina. */
    val swapDraft = MutableStateFlow<SwapDraft?>(null)
    /** Pedido da conversa para a aba Bot ("bot ganho 8 perda 4"): só preenche a regra, nunca liga sozinho. */
    val botDraft = MutableStateFlow<BotDraft?>(null)
    /** 1.7.0: pedido da conversa para um bot que compra ("bot compra 10 usdc quando cair 5%"): só monta, nasce em treino. */
    val stratDraft = MutableStateFlow<com.coffeelabs.monitor.data.StratDraft?>(null)
    /** Moeda do extrato aberto no Saldo. */
    val extrato = MutableStateFlow(com.coffeelabs.monitor.data.SendAsset.SOL)
    /** 1.12.2: extrato aberto na Ethereum ou na Base (null = o da Solana, em [extrato]). */
    val evmExtrato = MutableStateFlow<Pair<com.coffeelabs.monitor.data.EvmNet, com.coffeelabs.monitor.data.EvmAsset>?>(null)

    fun lock() { unlocked.value = false; hideValues.value = true; total.value = null }
}

/**
 * Wallet: o chat de cripto do Hélio. Fase 1 (1.1.0): gráfico do SOL (Coinbase, sem login) e saldo de endereços Solana.
 * Fase 2 (1.2.0): a sua carteira, criada ou importada na aba Receber, com a frase secreta no chip (digital a cada uso),
 * backup cifrado no Drive antes de valer, endereço e QR para receber e aviso quando chega cripto.
 *
 * - Em qualquer chat: "wallet", "abrir carteira", "gráfico do sol", "gráfico da solana 1d", "saldo da wallet",
 *   "receber sol", "meu endereço solana".
 * - Dentro da Wallet: "gráfico", "saldo", "receber", "1h", "4h", "1d", "atualizar", "esconder valores", "mostrar valores",
 *   "adicionar endereço <endereço> [apelido]", "tirar endereço 2", "criar carteira", "importar carteira",
 *   "restaurar do drive", "ver frase secreta", "ajuda".
 * - A frase secreta nunca passa pela conversa: tudo dela é feito na aba Receber, com a digital.
 * Fase 3 (1.3.0): aba Enviar. A conversa só abre e preenche ("enviar 0,1 sol para <endereço>"); assinar é na tela, com a digital.
 * Fase 4 (1.4.0): aba Bot, "proteger o que eu tenho". "bot ganho 8 perda 4" preenche a regra; "pausar bot" pausa (de qualquer chat,
 *   também por voz); ligar, retomar e trocar são sempre na tela, com a digital.
 */
object WalletSkill {
    const val ROOM = ChatBook.WALLET
    private const val TOKEN = "(?:sol|solana)"
    private const val PERIOD = "(1\\s*h|uma hora|hora|por hora|4\\s*h|quatro horas|1\\s*d|um dia|dia|diario|por dia)"
    private val openRx = Regex("^(?:(?:abrir|abre|abra|ver|mostrar|mostra|entrar na|ir para a|ir pra)\\s+)?(?:a\\s+|minha\\s+)?(?:wallet|carteira(?:\\s+(?:cripto|de cripto|de criptomoedas|de criptoativos))?)$")
    private val chartRx = Regex("^(?:(?:ver|mostrar|mostra|abrir|abre|abra)\\s+(?:o\\s+)?)?grafico\\s+(?:do\\s+|da\\s+)?$TOKEN(?:\\s+(?:de\\s+|em\\s+|no\\s+)?$PERIOD)?$")
    private val usdcChartRx = Regex("^(?:(?:ver|mostrar|mostra|abrir|abre|abra)\\s+(?:o\\s+)?)?grafico\\s+(?:do\\s+|da\\s+)?usdc.*$")
    private val balanceAnyRx = Regex("^(?:(?:ver|mostrar|mostra|qual|qual o|qual e o)\\s+)?(?:o\\s+)?saldo\\s+(?:da|na|de)\\s+(?:minha\\s+)?(?:wallet|carteira)$|^quanto (?:eu )?tenho na (?:wallet|carteira)$")

    private val insideChart = Regex("^(?:grafico|o grafico|ver grafico|mostrar grafico|velas)$")
    private val extratoAnyRx = Regex("^(?:ver |mostrar |mostra |abrir |abre )?(?:o )?extrato\\s+(?:da wallet|da carteira|de cripto|do sol|de sol|da solana|do usdc|de usdc|do eth|de eth|do ether|da ethereum|da rede ethereum|da base|na base|na ethereum)(?:\\s+(?:da wallet|da carteira|na base|da base|na ethereum|da ethereum|na solana))?$")
    private val insideExtrato = Regex("^(?:ver |mostrar |mostra |abrir |abre )?(?:o )?(?:extrato|movimentos|historico|entradas e saidas)(?:\\s+(?:do |de |da |na )?(?:sol|solana|usdc|eth|ether|ethereum|base))?(?:\\s+(?:na |da )?(?:base|ethereum|solana))?$")
    private val insideBalance = Regex("^(?:saldo|saldos|meu saldo|ver saldo|enderecos|meus enderecos|lista de enderecos)$")
    private val periodRx = Regex("^(?:(?:velas\\s+)?(?:de\\s+)?)?$PERIOD$")
    private val reloadRx = Regex("^(?:atualizar|atualiza|atualize|recarregar|recarrega|de novo)$")
    private val hideRx = Regex("^(?:esconder|esconde|ocultar|oculta)\\s+(?:os\\s+)?(?:valores|saldo|saldos)$")
    private val showRx = Regex("^(?:mostrar|mostra|exibir)\\s+(?:os\\s+)?(?:valores|saldo|saldos)$")
    private val addRx = Regex("^(?:adicionar|adiciona|adicione|por|poe|olhar|olha|vigiar|acompanhar|incluir)\\s+(?:o\\s+)?endereco\\b.*")
    private val removeRx = Regex("^(?:tirar|tira|remover|remove|apagar|apaga|excluir)\\s+(?:o\\s+)?endereco\\s+(\\d{1,2})$")
    private val sendRx = Regex("\\b(?:enviar|envia|mandar|manda|transferir|transfere|pix de cripto|sacar|pagar)\\b")
    private val laterRx = Regex("\\b(?:comprar|compra|vender|vende|swap|trocar)\\b")
    // bot (1.4.0)
    private val botOpenRx = Regex("^(?:(?:abrir|abre|abra|ver|mostrar|mostra|ir para o|ir pro)\\s+)?(?:o\\s+)?(?:bot|robo)(?:\\s+(?:da wallet|da carteira|de cripto|do sol))?$|^(?:diario|historico|regra|regras|ordens)(?:\\s+(?:abertas|ativas))?\\s+do\\s+bot$|^(?:minha\\s+)?regra\\s+do\\s+bot$")
    private val botPauseRx = Regex("^(?:pausar|pausa|pause|parar|para|pare|desligar|desliga|desligue)\\s+(?:o\\s+|os\\s+|as\\s+)?(?:bot|bots|robo|robos|estrategias)(?:\\s+(?:da wallet|da carteira))?$")
    private val botResumeRx = Regex("^(?:retomar|retoma|retome|ligar|liga|ligue|voltar|volta)\\s+(?:o\\s+)?bot(?:\\s+(?:da wallet|da carteira))?$")
    private val botRuleRx = Regex("^(?:bot|proteger|protege|protecao)\\b.*\\b(?:ganho|perda|lucro|stop)\\b.*")
    private val gainRx = Regex("(?:ganho|lucro|alvo)\\s*(?:de\\s*)?(\\d+(?:[.,]\\d+)?)\\s*%?")
    private val lossRx = Regex("(?:perda|stop|prejuizo|prejuízo)\\s*(?:de\\s*)?(\\d+(?:[.,]\\d+)?)\\s*%?")
    // trocar (1.5.0): de qualquer chat só a frase fechada ("comprar sol com 10 usdc", "vender 0,1 sol")
    private const val ASSET = "(?:sol|solana|usdc)"
    /** Na frase normalizada a vírgula vira espaço: "0,1 sol" chega como "0 1 sol". */
    private const val NUM = "(?:\\d+(?: \\d+)? )?"
    private val swapAnyRx = Regex("^(?:comprar|compra|compre|vender|vende|venda|trocar|troca|troque)\\s+$NUM$ASSET(?:\\s+(?:com|por|de|em|pra|para)\\s+$NUM$ASSET)?$")
    private val swapOpenRx = Regex("^(?:(?:abrir|abre|abra|ver|ir para a|ir pra)\\s+)?(?:a\\s+)?(?:aba\\s+)?(?:trocar|troca|trocas|swap)(?:\\s+(?:da wallet|da carteira|de cripto))?$")
    private val numAssetRx = Regex("(\\d+(?:[.,]\\d+)?)\\s*(sol|solana|usdc)\\b")
    private val solAmountRx = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:sol|solana)\\b")
    private val sendAnyRx = Regex("^(?:enviar|envia|mandar|manda|transferir|transfere)\\s+(?:[\\d ]+)?(?:sol|solana|usdc)\\b.*")
    private val amountRx = Regex("(\\d+(?:[.,]\\d+)?)\\s*(sol|solana|usdc|usdt)\\b")
    private val receiveAnyRx = Regex("^(?:receber|recebe|quero receber)\\s+(?:sol|usdc|solana|cripto)$|^(?:qual (?:e )?)?(?:o )?meu endereco\\s+(?:solana|da wallet|da carteira|de solana)$|^qr\\s+(?:da wallet|da carteira|do meu endereco)$")
    // 1.12.0: aba ETH (rede Ethereum e Base). Frase inteira, para não pegar "base" ou "eth" no meio de outra conversa.
    private val ethRx = Regex("^(?:(?:abrir |abre |ver |mostrar |mostra )?(?:a )?(?:aba |rede )?(?:eth|ethereum|etherium)|(?:receber|recebe|quero receber)\\s+(?:eth|ethereum|ether)|(?:qual (?:e )?)?(?:o )?(?:meu )?(?:saldo|endereco)\\s+(?:de |em |na |da )?(?:rede )?(?:eth|ethereum|etherium|base))$")
    private val insideReceive = Regex("^(?:receber|recebe|qr|qr code|meu endereco|endereco|minha carteira)$")
    private val seedRx = Regex("\\b(?:semente|seed|frase secreta|frase de recuperacao|palavras secretas|chave privada|criar carteira|criar uma carteira|nova carteira|carteira nova|importar|restaurar|backup da wallet|backup da carteira|apagar carteira|apagar a carteira|tirar a carteira)\\b")
    private val helpRx = Regex("^(?:ajuda|como funciona|o que voce faz(?: aqui)?|para que serve)$")

    fun hello(): Reply = Reply(
        "Wallet. Gráfico do SOL, saldo e, na aba Receber, a sua carteira Solana: criar, importar ou restaurar do Drive, com o QR para receber. " +
            "Enviar fica na aba Enviar, com os seus limites e a digital. Trocar compra ou vende SOL na hora. O Bot protege o seu SOL (no seu % de ganho ou de perda, deixa pronta a troca por USDC). Cada troca valendo pede a digital.",
    )

    private fun help(): Reply = Reply(
        "Gráfico: velas do SOL em dólar (Coinbase, sem login), com as médias de 20 e 50 velas e o RSI. Diga \"1h\", \"4h\" ou \"1d\". " +
            "Saldo: cola um endereço Solana na aba Saldo e eu leio SOL, USDC e USDT pela rede pública, com o total em reais. " +
            "Receber: crie ou importe a sua carteira (frase de 24 palavras). A frase fica no chip e só abre com a sua digital; " +
            "antes de valer, uma cópia cifrada com a senha do backup vai para o Drive. Aí aparecem o endereço e o QR. " +
            "Bot: diga \"bot ganho 8 perda 4\" e eu preencho a regra; quando um alvo bate, aviso e a troca de SOL por USDC espera a sua digital. " +
            "\"pausar bot\" para a proteção. " +
            "Entrar pede a sua digital. Liga os conectores Mercado, Rede Solana, Cotações e Jupiter na aba Conectores. Gráfico é passado, não previsão.",
    )

    fun periodOf(q: String): WalletPeriod? = when {
        Regex("4\\s*h|quatro horas").containsMatchIn(q) -> WalletPeriod.H4
        Regex("1\\s*d|um dia|\\bdia\\b|diario|por dia").containsMatchIn(q) -> WalletPeriod.D1
        Regex("1\\s*h|uma hora|\\bhora\\b").containsMatchIn(q) -> WalletPeriod.H1
        else -> null
    }

    private fun go(tab: WalletTab, text: String, inWallet: Boolean, exists: Boolean): Reply {
        WalletBus.tab.value = tab
        WalletBus.showChat.value = false
        return when {
            inWallet -> Reply(text)
            exists -> Reply(text, room = ROOM)
            else -> Reply("O chat Wallet foi apagado. Crie de novo com \"novo chat Wallet\" e eu volto a mostrar o gráfico e o saldo lá.")
        }
    }

    /**
     * [watched] = endereços da lista (para "tirar endereço 2"); [add] guarda um endereço e devolve o motivo de não guardar;
     * [remove] tira. Os três só valem com a Wallet destrancada pela digital (o pôr vale sempre: é só um endereço público).
     */
    fun answer(
        raw: String,
        rooms: RoomsAccess?,
        watched: () -> List<String> = { emptyList() },
        add: (String, String) -> String? = { _, _ -> "A lista de endereços não está pronta agora." },
        remove: (String) -> Unit = { },
        hasWallet: () -> Boolean = { false },
        /** Pausa a regra do bot (seguro: só para de vigiar). Devolve a frase do que aconteceu. */
        pauseBot: () -> String = { "O bot não está pronto agora." },
    ): Reply? {
        val q = ChatBook.norm(raw).removePrefix("helio ").trim()
        if (q.isEmpty()) return null
        val book = rooms?.book()
        val inWallet = book?.room?.id == ROOM
        val exists = book?.rooms?.any { it.id == ROOM } == true

        if (q == "wallet ajuda" || q == "ajuda da wallet" || (inWallet && helpRx.matches(q))) return help()
        if (openRx.matches(q)) return go(WalletBus.tab.value, "Wallet aberta. Entrar pede a digital.", inWallet, exists)
        if (chartRx.matches(q)) {
            periodOf(q.substringAfter("grafico"))?.let { WalletBus.period.value = it }
            return go(WalletTab.GRAFICO, "Gráfico do SOL, velas de ${WalletBus.period.value.label}.", inWallet, exists)
        }
        if (usdcChartRx.matches(q)) return go(
            WalletTab.SALDO,
            "O USDC segue o dólar, 1 para 1: o gráfico dele seria uma linha reta. Mostro ele no Saldo, em reais.",
            inWallet, exists,
        )
        if (balanceAnyRx.matches(q)) return go(WalletTab.SALDO, "Saldo da Wallet.", inWallet, exists)
        if (ethRx.containsMatchIn(q)) return go(
            WalletTab.ETH,
            "Aba Receber, na rede Ethereum: seu endereço (o mesmo na Base) e o QR. O saldo de ETH e USDC dessas redes fica no Saldo. É só ver e receber; enviar por lá ainda não existe.",
            inWallet, exists,
        )
        if (receiveAnyRx.matches(q)) return go(WalletTab.RECEBER, receiveText(hasWallet()), inWallet, exists)
        if (extratoAnyRx.matches(q) || (inWallet && insideExtrato.matches(q))) return extrato(q, hasWallet(), inWallet, exists)
        if (sendAnyRx.matches(q)) return send(raw, q, hasWallet(), inWallet, exists)
        // bot: pausar vale de qualquer chat (e por voz); ligar, retomar e trocar são sempre na tela, com a digital
        if (botPauseRx.matches(q)) return Reply(pauseBot())
        if (botResumeRx.matches(q)) return go(WalletTab.BOT, "Aba Bot aberta. Retomar a regra pede a sua digital, na tela.", inWallet, exists)
        if (com.coffeelabs.monitor.data.BotStrategy.wants(raw)) return strategy(raw, rooms)
        if (botRuleRx.matches(q)) return botRule(raw, hasWallet(), inWallet, exists)
        if (botOpenRx.matches(q)) return go(WalletTab.BOT, botText(hasWallet()), inWallet, exists)
        if (swapOpenRx.matches(q)) return go(WalletTab.TROCAR, tradeText(hasWallet()), inWallet, exists)
        if (swapAnyRx.matches(q)) return trade(raw, q, hasWallet(), inWallet, exists)
        if (!inWallet) return null

        if (insideChart.matches(q)) return go(WalletTab.GRAFICO, "Gráfico do SOL.", true, true)
        if (insideBalance.matches(q)) return go(WalletTab.SALDO, "Saldo.", true, true)
        if (insideReceive.matches(q)) return go(WalletTab.RECEBER, receiveText(hasWallet()), true, true)
        if (periodRx.matches(q)) {
            val p = periodOf(q) ?: return null
            WalletBus.period.value = p
            return go(WalletTab.GRAFICO, "Velas de ${p.label}.", true, true)
        }
        if (reloadRx.matches(q)) { WalletBus.reload.value += 1; return Reply("Atualizando.") }
        if (hideRx.matches(q)) { WalletBus.hideValues.value = true; return Reply("Valores escondidos. Diga \"mostrar valores\" para ver de novo.") }
        if (showRx.matches(q)) { WalletBus.hideValues.value = false; return Reply("Valores à mostra.") }
        if (addRx.matches(q)) {
            val addr = WalletLogic.findAddress(raw) ?: return Reply("Cola o endereço Solana junto (ex.: \"adicionar endereço 7xKX…AsU meu\"), ou cola direto na aba Saldo.")
            val nick = raw.substring(raw.indexOf(addr) + addr.length).trim().trim('"', '“', '”', '.', ',', ' ')
            val why = add(addr, nick)
            if (why != null) return Reply(why)
            WalletBus.reload.value += 1
            return go(WalletTab.SALDO, "Pronto: ${WalletLogic.short(addr)} na lista. Agora eu leio o saldo dele.", true, true)
        }
        removeRx.find(q)?.let { m ->
            if (!WalletBus.unlocked.value) return Reply("Abre a Wallet com a digital antes de mexer na lista.")
            val list = watched()
            val n = m.groupValues[1].toInt()
            val addr = list.getOrNull(n - 1) ?: return Reply("Não achei o endereço $n. A lista tem ${list.size}.")
            remove(addr)
            WalletBus.reload.value += 1
            return go(WalletTab.SALDO, "Tirei ${WalletLogic.short(addr)} da lista.", true, true)
        }
        if (sendRx.containsMatchIn(q)) return send(raw, q, hasWallet(), true, true)
        if (laterRx.containsMatchIn(q)) return trade(raw, q, hasWallet(), true, true)
        // tudo que mexe na frase secreta é feito na tela, com a digital (nunca pela conversa)
        if (seedRx.containsMatchIn(q)) return go(WalletTab.RECEBER, seedText(q, hasWallet()), true, true)
        return null
    }

    /** Envio pela conversa: só abre a aba Enviar (preenchida, se deu para entender). Assinar é sempre na tela, com a digital. */
    private fun send(raw: String, q: String, has: Boolean, inWallet: Boolean, exists: Boolean): Reply {
        if (!has) return go(WalletTab.RECEBER, "Ainda não há carteira neste celular. Crie ou importe na aba Receber; depois o envio fica na aba Enviar.", inWallet, exists)
        // o valor vem do texto como foi escrito (a conversa normalizada perde a vírgula de "0,1")
        val m = amountRx.find(raw.lowercase())
        val asset = when (m?.groupValues?.get(2)) {
            "usdc" -> com.coffeelabs.monitor.data.SendAsset.USDC
            "usdt" -> com.coffeelabs.monitor.data.SendAsset.USDT
            null -> if ("usdc" in q) com.coffeelabs.monitor.data.SendAsset.USDC else if ("usdt" in q) com.coffeelabs.monitor.data.SendAsset.USDT else if (Regex("\\b(?:sol|solana)\\b").containsMatchIn(q)) com.coffeelabs.monitor.data.SendAsset.SOL else null
            else -> com.coffeelabs.monitor.data.SendAsset.SOL
        }
        WalletBus.sendDraft.value = SendDraft(asset, m?.groupValues?.get(1), WalletLogic.findAddress(raw))
        return go(WalletTab.ENVIAR, "Aba Enviar aberta. Confira o resumo na tela e assine com a digital: nada sai sem ela.", inWallet, exists)
    }

    /**
     * Bot que compra, pela conversa ("bot compra 10 usdc de sol quando cair 5%", "bot rsi"): no Hélio Monitor ainda não
     * existe. Só a proteção (aba Bot) e a troca na hora (aba Trocar), sempre com a digital.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun strategy(raw: String, rooms: RoomsAccess?): Reply =
        Reply("Bot que compra e vende sozinho não existe aqui. Na Wallet, a aba Bot protege o seu SOL (ganho e perda) e a aba Trocar compra ou vende na hora, sempre com a sua digital.")

    /** Regra pela conversa ("bot ganho 8 perda 4", "proteger 0,5 sol ganho 10 perda 5"): só preenche a aba Bot. */
    private fun botRule(raw: String, has: Boolean, inWallet: Boolean, exists: Boolean): Reply {
        if (!has) return go(WalletTab.RECEBER, "O bot protege o SOL da sua carteira, e ainda não há uma neste celular. Crie ou importe na aba Receber.", inWallet, exists)
        val low = raw.lowercase()
        val g = gainRx.find(low)?.groupValues?.get(1)
        val l = lossRx.find(low)?.groupValues?.get(1)
        val a = solAmountRx.find(low)?.groupValues?.get(1)
        WalletBus.botDraft.value = BotDraft(g, l, a)
        val got = listOfNotNull(g?.let { "ganho $it%" }, l?.let { "perda $it%" }, a?.let { "$it SOL" }).joinToString(", ")
        return go(
            WalletTab.BOT,
            (if (got.isNotEmpty()) "Preenchi a regra na aba Bot ($got). " else "Aba Bot aberta. ") + "Confira os campos e ligue com a digital: nada liga sozinho.",
            inWallet, exists,
        )
    }

    /**
     * Troca pela conversa: só abre a aba Trocar, preenchida se deu para entender. Assinar é sempre na tela, com a digital.
     * Comprar SOL = gastar USDC; vender SOL = receber USDC. O valor é o da moeda que sai.
     */
    private fun trade(raw: String, q: String, has: Boolean, inWallet: Boolean, exists: Boolean): Reply {
        if (!has) return go(WalletTab.RECEBER, "A troca é com a sua carteira, e ainda não há uma neste celular. Crie ou importe na aba Receber.", inWallet, exists)
        val low = raw.lowercase()
        val verb = Regex("\\b(comprar|compra|compre|vender|vende|venda|trocar|troca|troque|swap)\\b").find(q)?.groupValues?.get(1).orEmpty()
        val first = Regex("\\b(sol|solana|usdc)\\b").find(q)?.groupValues?.get(1)
        val firstIsUsdc = first == "usdc"
        val buy = when {
            verb.startsWith("compr") -> !firstIsUsdc            // comprar sol (com usdc); "comprar usdc" = vender sol
            verb.startsWith("vend") -> firstIsUsdc              // vender sol; "vender usdc" = comprar sol
            else -> firstIsUsdc                                  // trocar 10 usdc por sol = comprar
        }
        val inputAsset = if (buy) "usdc" else "sol"
        val amount = numAssetRx.findAll(low).firstOrNull { (it.groupValues[2] == "usdc") == (inputAsset == "usdc") }?.groupValues?.get(1)
        WalletBus.swapDraft.value = SwapDraft(buy, amount)
        val what = if (buy) "Comprar SOL" + (amount?.let { " com $it USDC" } ?: "") else "Vender" + (amount?.let { " $it" } ?: "") + " SOL"
        return go(WalletTab.TROCAR, "Aba Trocar aberta ($what). Confira a cotação na tela e troque com a digital: nada sai sem ela.", inWallet, exists)
    }

    private fun tradeText(has: Boolean): String =
        if (has) "Aba Trocar: comprar SOL com USDC ou vender SOL por USDC, na hora, com a cotação conferida e a sua digital."
        else "A troca é com a sua carteira, e ainda não há uma neste celular. Crie ou importe na aba Receber."

    private fun botText(has: Boolean): String =
        if (has) "Aba Bot: proteger o seu SOL (no seu % de ganho ou de perda). Trocar é sempre na tela, com a digital."
        else "O bot protege o SOL da sua carteira, e ainda não há uma neste celular. Crie ou importe na aba Receber."

    /** Extrato: abre o Saldo com a moeda escolhida (SOL se não disse). */
    private fun extrato(q: String, has: Boolean, inWallet: Boolean, exists: Boolean): Reply {
        if (!has) return go(WalletTab.RECEBER, "O extrato é da sua carteira, e ainda não há uma neste celular. Crie ou importe na aba Receber.", inWallet, exists)
        // 1.12.2: Ethereum e Base têm extrato próprio (ETH e USDC de cada rede)
        val evmNet = when {
            Regex("\\bbase\\b").containsMatchIn(q) -> com.coffeelabs.monitor.data.EvmNet.BASE
            Regex("\\b(?:eth|ether|ethereum)\\b").containsMatchIn(q) -> com.coffeelabs.monitor.data.EvmNet.ETHEREUM
            else -> null
        }
        if (evmNet != null) {
            val ea = if ("usdc" in q) com.coffeelabs.monitor.data.EvmAsset.USDC else if ("usdt" in q && evmNet.usdt != null) com.coffeelabs.monitor.data.EvmAsset.USDT else com.coffeelabs.monitor.data.EvmAsset.ETH
            WalletBus.evmExtrato.value = evmNet to ea
            return go(WalletTab.SALDO, "Extrato de ${ea.label} na ${evmNet.label} no Saldo, lido do explorador da rede. Toque numa linha para ver a transação.", inWallet, exists)
        }
        val a = if ("usdc" in q) com.coffeelabs.monitor.data.SendAsset.USDC else if ("usdt" in q) com.coffeelabs.monitor.data.SendAsset.USDT else com.coffeelabs.monitor.data.SendAsset.SOL
        WalletBus.extrato.value = a
        WalletBus.evmExtrato.value = null
        return go(WalletTab.SALDO, "Extrato de ${a.label} no Saldo, lido da rede Solana. Toque numa linha para ver no explorador.", inWallet, exists)
    }

    private fun receiveText(has: Boolean): String =
        if (has) "Aba Receber: o seu endereço Solana e o QR. Confira o começo e o fim do endereço antes de passar para alguém."
        else "Aba Receber: primeiro crie ou importe a sua carteira (ou restaure do Drive). Aí aparecem o endereço e o QR."

    private fun seedText(q: String, has: Boolean): String = when {
        Regex("\\b(?:apagar|tirar)\\b").containsMatchIn(q) ->
            if (has) "Na aba Receber, \"Tirar a carteira deste celular\" (pede a digital). O backup do Drive e as palavras no papel continuam valendo."
            else "Não há carteira neste celular."
        Regex("\\b(?:restaurar|backup)\\b").containsMatchIn(q) ->
            if (has) "O backup da carteira já está no Drive. Na aba Receber dá para mandar uma cópia nova."
            else "Na aba Receber, toque em \"Restaurar do Drive\" e digite a senha do backup da Wallet."
        Regex("\\b(?:importar)\\b").containsMatchIn(q) ->
            if (has) "Já existe uma carteira neste celular. Para trocar, tire esta primeiro (na aba Receber)."
            else "Na aba Receber, toque em \"Importar frase\". Digite lá, nunca aqui na conversa."
        Regex("\\b(?:criar|nova|novo)\\b").containsMatchIn(q) ->
            if (has) "Já existe uma carteira neste celular. Para trocar, tire esta primeiro (na aba Receber)."
            else "Na aba Receber, toque em \"Criar carteira\". Vou mostrar 24 palavras para você anotar no papel."
        else ->
            if (has) "A frase secreta só aparece na aba Receber, em \"Ver frase secreta\", com a sua digital. Nunca na conversa."
            else "Ainda não há carteira neste celular. Crie ou importe na aba Receber."
    }
}
