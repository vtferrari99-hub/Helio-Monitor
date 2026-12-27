package com.coffeelabs.monitor.ui

/**
 * Medidas do chat inicial em conversa (1.42.0): o Hélio grande e centralizado no alto, e os comandos (chats, enviar
 * arquivo, configurações, tema e trava) numa coluna em pé no canto de baixo à direita, que abre e fecha pelo botão
 * azul ao lado do microfone. Aqui fica só a conta (sem tela), para poder ser testada.
 */
object TalkLayout {
    /** Tamanho do Hélio do topo, em fração do Hélio inteiro: grande com espaço, pequeno com o teclado aberto ou ao lado de um aviso. */
    const val HELIO_BIG = 0.62f
    const val HELIO_SMALL = 0.36f

    /**
     * Tamanho do Hélio agora. [open] = 1 com o teclado fechado (0 com ele aberto: sobra pouco espaço para as falas);
     * [notice] = 1 quando ele foi para o lado do balão de aviso (lá só cabe o pequeno).
     */
    fun helioScale(open: Float, notice: Float): Float =
        HELIO_SMALL + (HELIO_BIG - HELIO_SMALL) * open.coerceIn(0f, 1f) * (1f - notice.coerceIn(0f, 1f))

    /** Largura e altura (dp) do lugar que o Hélio ocupa no topo, para o tamanho [scale]. O Hélio inteiro mede 230 x 200. */
    fun helioBoxWidth(scale: Float): Float = 230f * scale + 5f
    fun helioBoxHeight(scale: Float): Float = 200f * scale - 10f

    /** Botão de comando (dp), distância entre eles e distância da borda direita (centrados em cima do botão dourado). */
    const val BUTTON = 44f
    const val GAP = 8f
    const val EDGE = 20f

    /**
     * A coluna de comandos fica escondida até você tocar no botão dourado ([open]). Com o teclado aberto ([typing]) a
     * conversa fica pequena, então ela só aparece depois que o teclado fecha.
     */
    fun commands(open: Boolean, typing: Boolean): Boolean = open && !typing

    /** O botão dourado vira "abrir/esconder comandos" no chat inicial. No Storm o campo tem várias linhas e o teclado não envia: lá ele continua enviando. */
    @Suppress("UNUSED_PARAMETER")
    fun menuButton(talk: Boolean, multiline: Boolean): Boolean = true

    /** Chats com cenário ou tela própria (e o Manual e as Pesquisas, que têm a leitura deles): continuam do jeito deles. */
    private val ownLook = setOf("manual", "wallet", "casa", "seguranca", "storm", "firewall", "storage", "campo", "pesquisas", "usbc", "fundos", "alertas", "earth")

    /**
     * 1.44.0: o chat usa o layout de conversa (Hélio minimizado no alto, balões, comandos no botão dourado)? Vale para o
     * chat inicial e para os chats individuais que você criou. [id] = chat aberto; [general] = é o chat inicial.
     */
    fun talkRoom(id: String?, general: Boolean): Boolean = general || (!id.isNullOrBlank() && id !in ownLook)

    // ---------- 1.46.0: botão Enviar. 1.47.0: o azul some, fundido no Enviar ----------
    /** Botão dourado (dp), largura do Enviar (retângulo de pontas curvas) e o canto dele. */
    const val ORB = 52f
    const val SEND_W = 108f
    const val SEND_CORNER = 16f

    /** Tocou no campo de escrever (só onde o azul abre os comandos): o azul se funde no Enviar. */
    fun raiseSend(menuButton: Boolean, focused: Boolean): Boolean = menuButton && focused

    /** [t] = quanto da fusão já aconteceu (0 = só o azul, 1 = só o Enviar). */
    private fun clamp(t: Float) = t.coerceIn(0f, 1f)

    /** Largura do botão na barra: o círculo azul (52) que se estica até o Enviar. */
    fun slotWidth(t: Float): Float = ORB + (SEND_W - ORB) * ease(t)

    /** Canto: começa redondo como o azul (26) e assenta em 16. */
    fun sendCorner(t: Float): Float = ORB / 2f + (SEND_CORNER - ORB / 2f) * ease(t)

    /** A seta do azul gira para a direita e se apaga na primeira metade da fusão... */
    fun orbIcon(t: Float): Float = (1f - clamp(t) / 0.45f).coerceIn(0f, 1f)
    fun orbTurn(t: Float): Float = 90f * ease(t)

    /** ...e "Enviar" chega só depois que o botão já se esticou (nada de texto espremido). */
    fun sendContent(t: Float): Float = ((clamp(t) - 0.45f) / 0.55f).coerceIn(0f, 1f)

    /**
     * Efeito de líquido no meio da fusão: o botão achata um pouco na altura (como uma gota que se espalha) e volta.
     * 1 nas pontas, mínimo de 0,90 no meio.
     */
    fun squash(t: Float): Float = 1f - 0.10f * kotlin.math.sin(Math.PI * clamp(t)).toFloat()

    /** Curva suave (começa e termina devagar), a mesma na ida e na volta. */
    fun ease(t: Float): Float { val x = clamp(t); return x * x * (3f - 2f * x) }

    // ---------- 2.8.0: Hélio embaixo, perto da barra de escrever ----------
    /** Tamanho do Hélio embaixo: com espaço e com o teclado aberto (ele sobe junto e encolhe). */
    const val LOW_BIG = 0.50f
    const val LOW_SMALL = 0.36f
    fun lowScale(open: Float): Float = LOW_SMALL + (LOW_BIG - LOW_SMALL) * open.coerceIn(0f, 1f)

    /**
     * O Hélio fica embaixo, ao lado da barra de escrever, com as falas saindo dele? Na tela grande ([side]: a lista de
     * chats fixa ao lado), sempre; com o celular fechado, só se você ligar nas Configurações ([closedToo]).
     */
    fun low(talk: Boolean, side: Boolean, closedToo: Boolean): Boolean = talk && (side || closedToo)

    /** A fila de cartões "Agora" na direita do chat (dp): inteira, mais estreita com a lista de chats aberta, e só ícone e valor. */
    const val CARDS_W = 98f
    const val CARDS_NARROW = 98f
    /** 2.9.0: os cartões ficaram quase quadrados e compactos (98 por 86 dp). */
    const val CARD_H = 86f
    const val CARDS_SLIM = 66f
    const val CARDS_EDGE = 12f

    /** Os cartões encolhem para ícone e valor com o teclado aberto, e com a lista de chats aberta durante a conversa. */
    fun slimCards(typing: Boolean, listOpen: Boolean, talking: Boolean): Boolean = typing || (listOpen && talking)

    fun cardsWidth(slim: Boolean, listOpen: Boolean): Float = if (slim) CARDS_SLIM else if (listOpen) CARDS_NARROW else CARDS_W

    /** Espaço (dp) que a conversa deixa à direita: o da fila de cartões, quando ela está na tela. */
    fun lowEnd(cards: Boolean, slim: Boolean, listOpen: Boolean): Float = if (cards) cardsWidth(slim, listOpen) + CARDS_EDGE * 2f else 14f

    /** Altura da coluna (dp) com [count] botões. */
    fun columnHeight(count: Int): Float = if (count <= 0) 0f else count * BUTTON + (count - 1) * GAP
}
