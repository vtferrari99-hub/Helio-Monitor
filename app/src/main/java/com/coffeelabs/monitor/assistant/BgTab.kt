package com.coffeelabs.monitor.assistant

/** Pedidos da aba "Segundo plano" (texto já sem acento e sem pontuação). Sem Android: dá para testar. */
object BgTab {
    private val openRx = Regex(
        "^(?:h[eé]lio\\s+)?(?:(?:abrir|abre|abra|ver|veja|mostrar|mostra|mostre)\\s+)?(?:(?:a\\s+)?(?:aba|tela|painel)\\s+(?:de\\s+|do\\s+|da\\s+)?)?(?:o\\s+)?segundo\\s+plano$",
    )
    private val portsRx = Regex(
        "^(?:h[eé]lio\\s+)?(?:(?:fazer|faz|faca|rodar|roda|rode)\\s+(?:o\\s+|um\\s+)?)?(?:teste\\s+de\\s+portas|testar\\s+(?:as\\s+)?portas|testa\\s+(?:as\\s+)?portas|teste\\s+as\\s+portas|portas\\s+abertas)" +
            "(?:\\s+(?:do|no|deste|desse)\\s+(?:celular|aparelho|telefone))?$",
    )

    /** null = não é daqui; false = abrir a aba; true = abrir e testar as portas. */
    fun ask(q: String): Boolean? = when {
        portsRx.matches(q.trim()) -> true
        openRx.matches(q.trim()) -> false
        else -> null
    }
}
