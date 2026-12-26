package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import kotlinx.coroutines.flow.MutableStateFlow

/** Telas do chat Campo. */
enum class FieldMode { BUSCA, CARRO, MAPA, CACA, QUARTO }

/**
 * Recados da conversa para a tela do Campo ("modo carro", "recalibrar", "desligar bip").
 * A tela lê daqui; nada é gravado em arquivo.
 */
object FieldBus {
    val mode = MutableStateFlow(FieldMode.BUSCA)
    /** Sobe 1 a cada "recalibrar": a tela mede a base de novo. */
    val recal = MutableStateFlow(0)
    val beep = MutableStateFlow(true)
    /** Sobe 1 a cada "nova varredura" / "limpar rastro". */
    val reset = MutableStateFlow(0)
    /** Endereço Bluetooth do aparelho que a caça ao rastreador está procurando (null = escolher na lista). */
    val target = MutableStateFlow<String?>(null)
    /** Sobe 1 a cada "giro 360": a caça começa o giro (precisa de um aparelho escolhido). */
    val spin = MutableStateFlow(0)
}

/**
 * Campo: o chat do detector magnético (magnetômetro do celular).
 *
 * - Em qualquer chat: "detector de ímã", "detector magnético", "magnetômetro", "procurar ímã" abrem o Campo;
 *   "varredura do carro" / "procurar rastreador no carro" abrem já no modo carro;
 *   "mapa do campo" / "mapa pela câmera" / "achar fio na parede" abrem já no mapa (ARCore);
 *   "caçar rastreador" / "onde está o rastreador?" / "achar a airtag" abrem a caça ao rastreador
 *   ("caçar rastreador AA:BB:CC:DD:EE:FF" já escolhe o aparelho, como no botão do radar);
 *   "varredura de quarto" / "tem câmera escondida no quarto?" abrem a varredura de quarto.
 * - Dentro do Campo: "busca", "modo carro", "mapa", "rastreador", "quarto", "recalibrar", "ligar bip", "desligar bip", "nova varredura", "ajuda".
 *
 * Só lê o sensor enquanto a tela do Campo está aberta. Nada sai do celular.
 */
object CampoSkill {
    const val ROOM = "campo"

    private val openRx = Regex("^(?:(?:abrir|abre|abra|ligar|liga|ligue|usar|usa|quero (?:o|usar o))\\s+)?(?:o\\s+)?(?:detector\\s+(?:de\\s+ima|magnetico|de\\s+campo(?:\\s+magnetico)?)|magnetometro|campo\\s+magnetico|procurar\\s+ima|achar\\s+ima|tem\\s+ima\\s+aqui)$")
    private val carRx = Regex("^(?:(?:fazer|faz|faca|abrir|abre|iniciar|comecar)\\s+(?:a\\s+|uma\\s+)?)?(?:varredura\\s+(?:do|no)\\s+carro|(?:procurar|achar|tem)\\s+rastreador\\s+(?:no|embaixo do|debaixo do)\\s+carro|rastreador\\s+no\\s+carro)$")
    private val mapRx = Regex("^(?:(?:abrir|abre|abra|ver|mostrar|mostra)\\s+(?:o\\s+)?)?(?:mapa\\s+(?:do\\s+campo|magnetico|pela\\s+camera)|(?:achar|procurar|desenhar|mostrar)\\s+(?:o\\s+)?fio\\s+(?:na|da)\\s+parede)$")

    private val huntRx = Regex("^(?:(?:abrir|abre|iniciar|comecar|fazer|faz)\\s+(?:a\\s+)?)?(?:cacar|caca|cacada|caca ao|cacar o|cacar a|achar|procurar|encontrar|localizar|onde esta|onde ta|cade)\\s+(?:o\\s+|a\\s+|ao\\s+|esse\\s+|essa\\s+|meu\\s+|minha\\s+)?(?:rastreador|airtag|air tag|smarttag|smart tag|tile|tag)(?:(?:\\s+[0-9a-f]{2}){1,6})?$")
    private val roomRx = Regex("^(?:(?:fazer|faz|faca|abrir|abre|iniciar|comecar)\\s+(?:a\\s+|uma\\s+)?)?(?:varredura\\s+(?:de|do|no)\\s+quarto|varrer\\s+o\\s+quarto|verificar\\s+o\\s+quarto|checar\\s+o\\s+quarto|conferir\\s+o\\s+quarto|(?:tem\\s+)?camera\\s+escondida(?:\\s+(?:no|nesse|neste)\\s+(?:quarto|hotel|airbnb|lugar)|\\s+aqui)?)$")
    private val spinRx = Regex("^(?:(?:fazer|faz|faca|comecar|iniciar)\\s+(?:o\\s+)?)?(?:giro(?:\\s+(?:de\\s+)?360)?|girar|dar uma volta|direcao do rastreador|(?:para|pra) que lado (?:esta|ta|fica) o rastreador|de que lado (?:esta|ta) o rastreador)$")
    private val macRx = Regex("(?i)\\b([0-9a-f]{2}(?::[0-9a-f]{2}){5})\\b")

    private val insideMode = mapOf(
        FieldMode.BUSCA to Regex("^(?:busca|busca livre|voltar (?:a|para a) busca|procurar)$"),
        FieldMode.CARRO to Regex("^(?:modo carro|carro|varredura|varrer o carro)$"),
        FieldMode.MAPA to Regex("^(?:mapa|modo mapa|camera|pela camera|abrir mapa)$"),
        FieldMode.CACA to Regex("^(?:rastreador|caca|cacar|caca ao rastreador)$"),
        FieldMode.QUARTO to Regex("^(?:quarto|varredura de quarto|varrer quarto)$"),
    )
    private val recalRx = Regex("^(?:re)?calibr(?:ar|a|e)(?: de novo)?$")
    private val beepOnRx = Regex("^(?:ligar|liga|ligue)\\s+(?:o\\s+)?(?:bip|som)$")
    private val beepOffRx = Regex("^(?:desligar|desliga|desligue|tirar|tira)\\s+(?:o\\s+)?(?:bip|som)$|^(?:sem\\s+(?:bip|som)|silencio)$")
    private val resetRx = Regex("^(?:nova varredura|limpar rastro|limpar o rastro|limpar mapa|recomecar)$")
    private val helpRx = Regex("^(?:ajuda|como funciona|o que voce faz(?: aqui)?|para que serve)$")

    fun hello(): Reply = Reply(
        "Campo. Eu leio o magnetômetro e mostro só a variação. Passa o celular devagar, a uns 5 cm, que eu aviso quando subir.",
        null,
        listOf(
            ChatAction("Modo carro", ChatAction.Kind.ASK, query = "varredura do carro"),
            ChatAction("Mapa pela câmera", ChatAction.Kind.ASK, query = "mapa pela câmera"),
            ChatAction("Como funciona?", ChatAction.Kind.ASK, query = "campo ajuda"),
        ),
    )

    private fun help(): Reply = Reply(
        "Meço o campo do ambiente (a base) e mostro quanto ele muda. Ímã forte aparece a uns 5 a 15 cm: é assim que acho fixação de rastreador no carro. " +
            "Fio na parede só aparece ligado e com algo consumindo (chuveiro, ar-condicionado), porque aí ele vibra a 60 Hz. " +
            "Não acho câmera escondida pelo campo: para isso, a câmera do celular vendo o infravermelho funciona melhor. Só leio o sensor com esta tela aberta e nada sai do celular.",
    )

    private fun go(mode: FieldMode, text: String, inCampo: Boolean, exists: Boolean): Reply {
        FieldBus.mode.value = mode
        return when {
            inCampo -> Reply(text)
            exists -> Reply(text, room = ROOM)
            else -> Reply("O chat Campo foi apagado. Crie de novo com \"novo chat Campo\" e eu volto a mostrar o detector lá.")
        }
    }

    fun answer(raw: String, rooms: RoomsAccess?): Reply? {
        val q = ChatBook.norm(raw).removePrefix("helio ").trim()
        if (q.isEmpty()) return null
        val book = rooms?.book()
        val inCampo = book?.room?.id == ROOM
        val exists = book?.rooms?.any { it.id == ROOM } == true

        if (q == "campo ajuda" || (inCampo && helpRx.matches(q))) return help()
        if (carRx.matches(q)) return go(FieldMode.CARRO, "Modo carro: 7 pontos. Toca em Medir e passa o celular devagar no ponto por 3 segundos.", inCampo, exists)
        if (mapRx.matches(q)) return go(FieldMode.MAPA, mapText(), inCampo, exists)
        if (huntRx.matches(q)) {
            macRx.find(raw)?.groupValues?.get(1)?.uppercase()?.let { FieldBus.target.value = it }
            return go(FieldMode.CACA, huntText(), inCampo, exists)
        }
        if (roomRx.matches(q)) return go(FieldMode.QUARTO, roomText(), inCampo, exists)
        // giro de 360°: de fora do Campo só a pergunta pela direção; dentro, "giro" também
        if (spinRx.matches(q) && (inCampo || q.contains("rastreador"))) {
            FieldBus.spin.value += 1
            return go(FieldMode.CACA, if (FieldBus.target.value == null) "Escolhe o rastreador na lista e toca em Giro 360°." else spinText(), inCampo, exists)
        }
        if (openRx.matches(q)) return go(FieldMode.BUSCA, "Detector ligado. Passa devagar, a uns 5 cm.", inCampo, exists)
        if (!inCampo) return null

        insideMode.entries.firstOrNull { it.value.matches(q) }?.let { (mode, _) ->
            return go(mode, when (mode) {
                FieldMode.BUSCA -> "Busca livre."
                FieldMode.CARRO -> "Modo carro: 7 pontos. Toca em Medir e passa o celular devagar no ponto por 3 segundos."
                FieldMode.MAPA -> mapText()
                FieldMode.CACA -> huntText()
                FieldMode.QUARTO -> roomText()
            }, true, true)
        }
        if (recalRx.matches(q)) { FieldBus.recal.value += 1; return Reply("Recalibrando: deixa o celular parado, longe de metal.") }
        if (beepOnRx.matches(q)) { FieldBus.beep.value = true; return Reply("Bip ligado.") }
        if (beepOffRx.matches(q)) { FieldBus.beep.value = false; return Reply("Bip desligado. O número e a barra continuam.") }
        if (resetRx.matches(q)) { FieldBus.reset.value += 1; return Reply("Zerado. Pode começar de novo.") }
        return null
    }

    private fun huntText() =
        "Caça ao rastreador: escolhe o aparelho e anda devagar em volta. O bip acelera quando esquenta; pela câmera eu pinto onde o sinal foi mais forte."

    private fun spinText() =
        "Giro de 360°: encosta o celular no peito, tela virada para você, e gira devagar uma volta. Seu corpo faz sombra no sinal e eu acho o lado dele."

    private fun roomText() =
        "Varredura de quarto: rede, Bluetooth, câmera com lanterna (reflexo de lente e ímã) e os lugares para olhar. No fim sai o relatório."

    private fun mapText() =
        "Mapa pela câmera: passa o celular rente à superfície e depois dá um passo para trás para ver o rastro pintado. A câmera fica só no celular."
}
