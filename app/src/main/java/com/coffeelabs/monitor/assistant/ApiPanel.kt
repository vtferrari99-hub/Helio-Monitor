package com.coffeelabs.monitor.assistant

/**
 * Aba APIs: cada conector do portão de internet com o estado, o que envia, para onde
 * e quando foi usado pela última vez. Sem Android: dá para testar.
 */
data class ApiRow(
    val id: String,
    val label: String,
    /** A chave do conector está ligada. */
    val on: Boolean,
    /** Ligada e o modo offline desligado: pode falar com a internet agora. */
    val live: Boolean,
    val state: String,
    val what: String,
    val hosts: String,
    /** Detalhe de como o conector se comporta (liga sozinho, anda junto com o backup…). */
    val note: String?,
    /** Última chamada que saiu (24 h). */
    val lastUse: Long?,
    val calls24h: Int,
    /** Última chamada barrada pelo portão (24 h), com o motivo. */
    val lastBlocked: String?,
)

data class ApisUi(
    val offline: Boolean,
    val rows: List<ApiRow>,
    /** Portas de apps que você mandou chamar e funcionaram (Validar app). */
    val appApis: List<com.coffeelabs.monitor.data.AppApiBook.Entry> = emptyList(),
    /** A aba só mostra o conteúdo depois da digital. */
    val unlocked: Boolean = true,
    /** Diário de chamadas (internet do Hélio e portas de apps), do mais novo ao mais velho. */
    val diary: List<ApiTools.Line> = emptyList(),
    /** Conectores ligados e parados há 30 dias (faxina). */
    val idle: List<NetItem> = emptyList(),
    val note: String? = null,
)

object ApiPanel {
    private const val DAY = 24 * 3600_000L

    /** Como cada conector se comporta, em uma linha. */
    private val NOTES = mapOf(
        "OUVIDO" to "Liga sozinho só durante o download do pacote de voz e desliga no fim.",
        "CEREBRO" to "Liga sozinho só durante o download dos modelos e desliga no fim.",
        "GOOGLE" to "Liga quando você toca em Entrar com o Google.",
        "DRIVE" to "Anda junto com o backup das memórias: desligada, o backup para.",
        "GAVETAS" to "Anda junto com o backup das Gavetas: desligada, o backup para.",
        "PESQUISA" to "Único que abre sites fora de uma lista fixa (os resultados da busca).",
        "APK" to "Só baixa para análise, nunca instala.",
        "ATUALIZACAO" to "Desligada, o Hélio não procura versão nova.",
        "MERCADO" to "Gráfico da Wallet: velas públicas do SOL na Coinbase, sem login.",
        "SOLANA" to "Saldo da Wallet: só lê SOL e USDC dos endereços que você pôs lá.",
        "ONCHAIN" to "Bots: velas do par SOL/USDC negociado dentro da rede Solana (GeckoTerminal, sem chave). Vai só o endereço público do pool.",
        "MACRO" to "Bots: os quatro sinais do dólar (USDC no 1:1, dinheiro nas stablecoins, força do dólar e agenda do Fed). Nada seu sai; 2 pedidos por hora no máximo.",
        "ETHEREUM" to "Wallet: saldo (PublicNode) e extrato (Blockscout) de ETH e USDC do seu endereço na Ethereum e na Base, sem chave. Só leitura.",
        "JUPITER" to "Bot da Wallet: cotação da troca SOL → USDC. Só chama quando você abre a proposta; nada assina sozinho.",
    )

    fun state(on: Boolean, offline: Boolean) = when {
        on && offline -> "cortada pelo modo offline"
        on -> "ligada"
        else -> "desligada"
    }

    fun rows(items: List<NetItem>, offline: Boolean, log: List<NetLog>, now: Long = System.currentTimeMillis()): List<ApiRow> {
        val recent = log.filter { now - it.time in 0..DAY }
        return items.map { i ->
            val mine = recent.filter { it.conn == i.label }
            val sent = mine.filter { it.blocked == null }
            ApiRow(
                id = i.id, label = i.label, on = i.on, live = i.on && !offline,
                state = state(i.on, offline), what = i.what, hosts = i.hosts, note = NOTES[i.id],
                lastUse = sent.maxOfOrNull { it.time }, calls24h = sent.size,
                lastBlocked = mine.filter { it.blocked != null }.maxByOrNull { it.time }?.blocked,
            )
        }
    }

    /** Linha de baixo do título: quantas estão falando com a internet agora. */
    fun summary(ui: ApisUi): String = when {
        !ui.unlocked -> "trancada: pede a digital"
        ui.offline -> "modo offline: nenhuma fala com a internet"
        else -> "${ui.rows.count { it.live }} de ${ui.rows.size} ligadas"
    }

    /** Ligar abre uma porta para fora: só com a digital. Desligar fecha: vale na hora. */
    fun needsFingerprint(turningOn: Boolean): Boolean = turningOn

    /** "agora", "há 5 min", "há 3 h". */
    fun age(time: Long, now: Long): String {
        val m = ((now - time).coerceAtLeast(0) / 60_000).toInt()
        return when {
            m < 1 -> "agora"
            m < 60 -> "há $m min"
            else -> "há ${m / 60} h"
        }
    }

    /** Uso nas últimas 24 h, numa linha. */
    fun usage(r: ApiRow, now: Long): String = when (r.lastUse) {
        null -> "Sem uso nas últimas 24 h"
        else -> "Último uso ${age(r.lastUse, now)} · ${r.calls24h} chamada${if (r.calls24h == 1) "" else "s"} em 24 h"
    }

    // "abrir apis", "apis do hélio", "painel de apis", "aba apis", "quais apis estao ligadas"; 1.54.0: "conectores", "abrir conectores"
    private val ASK_RX = Regex(
        "^(?:h[eé]lio\\s+)?(?:(?:abrir|abre|abra|ver|veja|mostrar|mostra|mostre|quais(?:\\s+sao)?(?:\\s+as)?)\\s+)?(?:(?:a\\s+)?(?:aba|painel|tela|chaves?)\\s+(?:de\\s+|das\\s+|da\\s+)?)?" +
            "(?:as\\s+|minhas\\s+)?apis(?:\\s+do\\s+h[eé]lio)?(?:\\s+(?:estao\\s+)?(?:ligadas|ativas|desligadas))?$",
    )
    // 1.54.0: a aba se chama Conectores. Só com verbo ou "aba": "conectores" sozinho continua listando no chat.
    private val CONN_RX = Regex(
        "^(?:h[eé]lio\\s+)?(?:(?:abrir|abre|abra|ver|veja|mostrar|mostra|mostre)\\s+(?:a\\s+)?(?:(?:aba|painel|tela)\\s+(?:de\\s+|dos\\s+)?)?(?:os\\s+|meus\\s+)?conectores(?:\\s+do\\s+h[eé]lio)?|(?:a\\s+)?(?:aba|painel|tela)\\s+(?:de\\s+|dos\\s+)?conectores)$",
    )

    /** Pedido para abrir a aba (texto já sem acento e sem pontuação). */
    fun isAsk(q: String): Boolean = ASK_RX.matches(q.trim()) || CONN_RX.matches(q.trim())
}
