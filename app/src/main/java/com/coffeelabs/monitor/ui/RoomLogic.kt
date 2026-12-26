package com.coffeelabs.monitor.ui

/**
 * Os chats que ainda abriam no palco antigo e agora abrem no layout padrão (2.1.0): Casa, Segurança, Pesquisas, Storm,
 * Storage, Manual e Firewall. Aqui ficam só as contas e os pedidos de cada linha, sem Android, para dar para testar.
 * Toda linha faz um pedido que já existia: nenhuma passa por cima da digital nem muda uma regra.
 */
object RoomLogic {
    /**
     * O texto da faixa de chat. Com uma aba aberta por cima (Conectores, GitHub, Gavetas...), nunca mostra a última
     * mensagem do chat de baixo: ele pode ser um dos trancados.
     */
    fun strip(tabOver: Boolean, locked: Boolean, room: String, last: String): String = when {
        tabOver -> "Voltar para ${room.ifBlank { "o chat" }}"
        locked -> "Trancado: abra com a digital."
        else -> last
    }

    /** O rascunho que uma linha pôs no campo sai ao trocar de chat; o que você escreveu fica. */
    fun keepDraft(draft: String, seeded: String?): Boolean = seeded == null || draft != seeded

    val IDS = setOf("casa", "seguranca", "pesquisas", "storm", "storage", "manual", "firewall")

    /** Uma linha: [ask] = o que ela pede ao Hélio; [draft] = só escreve no campo, para você completar. */
    data class Line(val title: String, val sub: String, val ask: String = "", val draft: String = "")

    /** O chat [id] abre no layout padrão? (só com o Visual 2.0 e com as memórias destrancadas ou não: trancado mostra a digital) */
    fun has(id: String?, look2: Boolean): Boolean = look2 && id in IDS

    fun lines(id: String): List<Line> = when (id) {
        "casa" -> listOf(
            Line("Este Wi-Fi é seguro?", "Senha, DNS e clone por perto", "esse wi-fi é seguro?"),
            Line("Checar o roteador", "Portas, UPnP e páginas sem proteção", "checar roteador"),
            Line("Minhas câmeras", "Ver ao vivo ou cadastrar", "minhas câmeras"),
            Line("Quem entrou hoje", "Entradas e saídas da rede vigiada", "histórico da rede"),
        )
        "seguranca" -> listOf(
            Line("Radar Bluetooth", "Rastreador comigo? Quem está por perto", "radar"),
            Line("Redes por perto", "Aberta, antiga ou clone da sua", "radar wifi"),
            Line("O celular foi mexido?", "Raio-X do núcleo", "como está o núcleo?"),
            Line("Conferir um link ou mensagem", "Cole no campo de baixo", draft = "isso é golpe? "),
        )
        "pesquisas" -> listOf(
            Line("Pesquisa rápida", "Botões de busca, nada sai antes do toque", draft = "pesquisar "),
            Line("Minhas pesquisas", "A biblioteca, sem internet", "minhas pesquisas"),
            Line("Estudo da semana", "Os temas que eu estudo para você", "meus temas"),
            Line("Cotação do dólar", "", "cotação do dólar"),
            Line("Preço do Bitcoin", "", "qual o preço do btc?"),
        )
        "storm" -> listOf(
            Line("O que eu confiro", "Chaves, senhas, http, permissões e mais", "ajuda"),
            Line("Validar um app no GitHub", "Repositórios que o app usa", draft = "validar github do "),
        )
        "storage" -> listOf(
            Line("Cruzamentos", "Origens diferentes ao mesmo tempo", "cruzamentos"),
            Line("Buscar nos registros", "Pelo nome ou pelo assunto", draft = "buscar "),
            Line("Minhas notas", "O que você mandou anotar", "storage notas"),
        )
        "firewall" -> listOf(
            Line("O que foi barrado", "Hora, app e destino", "o que o firewall bloqueou?"),
            Line("Quem gasta escondido", "Internet em segundo plano hoje", "quem gasta internet em segundo plano?"),
            Line("Rede confiável", "Wi-Fi dos bancos e DNS privado", "rede confiável"),
        )
        else -> emptyList()
    }

    /** O botão principal: o texto e o pedido (vazio = quem desenha decide, como colar o código ou travar tudo). */
    fun cta(id: String): Pair<String, String> = when (id) {
        "casa" -> "Verificar a rede" to "varrer a rede"
        "seguranca" -> "Verificar agora" to "status de segurança"
        "pesquisas" -> "Pesquisa profunda" to ""
        "storm" -> "Colar código" to ""
        "storage" -> "O que entrou hoje" to "storage hoje"
        "manual" -> "O que há de novo" to "manual novidades"
        else -> "" to ""
    }

    /** O texto grande da Segurança: [high] riscos e [medium] pontos de atenção; null = ainda não conferi. */
    fun safety(high: Int, medium: Int, known: Boolean): String = when {
        !known -> "Conferindo…"
        high > 0 -> if (high == 1) "1 risco" else "$high riscos"
        medium > 0 -> if (medium == 1) "1 ponto de atenção" else "$medium pontos de atenção"
        else -> "Tudo certo"
    }

    /** Colar no Storm: corta o que passa do que o campo aguenta sem travar. */
    fun paste(text: String?): String = text.orEmpty().take(MAX_PASTE)
    const val MAX_PASTE = 60_000
}
