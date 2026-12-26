package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.UsbLogic
import kotlinx.coroutines.flow.MutableStateFlow

/** Recados entre a conversa e a tela do chat USBc (1.70.0). Nada aqui é gravado em arquivo. */
object UsbBus {
    /** A conversa aberta por cima da tela (a faixa de chat embaixo abre; "Voltar para o USBc" recolhe). */
    val showChat = MutableStateFlow(false)
    /** Aba da tela: 0 = porta (trava e plugado agora), 1 = aparelhos, 2 = confiança. */
    val tab = MutableStateFlow(0)
}

/** O que o chat USBc precisa do resto do Hélio (a tela e o celular). */
class UsbAccess(
    val lock: () -> UsbLogic.Lock,
    val checks: () -> List<UsbLogic.Check>,
    /** O que está plugado agora: (nome, detalhe). */
    val plugged: () -> List<Pair<String, String>>,
    val seen: () -> List<UsbLogic.Seen>,
    val events: () -> List<UsbLogic.Event>,
)

/**
 * Chat USBc (1.70.0): a porta USB-C e a trava USB.
 *
 * - Em qualquer chat: "usbc", "chat usbc", "porta usb" abrem o chat; "o que está plugado?" diz o que está na porta;
 *   "trava usb" mostra a trava; "ligar trava usb" e "desligar trava usb" pedem a sua digital (o Hélio Toque faz o resto);
 *   "histórico usb" lista os aparelhos (um por aparelho) e os alertas.
 * - Dentro do USBc: "ligar a trava", "desligar a trava", "aparelhos", "alertas", "ajuda".
 *
 * O botão de pânico ("trava", "modo trava") nunca passa por aqui.
 */
object UsbSkill {
    const val ROOM = ChatBook.USBC

    private fun norm(s: String) = ChatBook.norm(s).removePrefix("helio ").trim()

    private const val USB = "(?:usb ?-?c|usb|porta usb(?: ?c)?|porta do celular|cabo usb)"
    private val openRx = Regex("^(?:(?:abrir|abre|abra|ir para|vai para|mostrar|mostra|ver)\\s+)?(?:o\\s+)?(?:chat\\s+)?(?:usb ?c|usb|porta usb(?: ?c)?)$")
    private val pluggedRx = Regex("^(?:o que|oque|quem)\\s+(?:esta|ta|tem)\\s+(?:plugado|conectado|no cabo|na porta)(?:\\s+(?:na porta|no cabo|no usb|no celular|na porta usb(?: ?c)?))?$|^(?:tem\\s+)?(?:algo|alguma coisa)\\s+(?:plugado|conectado)\\s+(?:na porta|no cabo|no usb)$|^o que tem no cabo$")
    private val lockOnRx = Regex("^(?:ligar|liga|ligue|ativar|ativa|ative|religar|religa|religue)\\s+(?:a\\s+)?trava\\s+(?:do\\s+|da\\s+)?$USB$")
    private val lockOffRx = Regex("^(?:desligar|desliga|desligue|desativar|desativa|desative|pausar|pausa|pause)\\s+(?:a\\s+)?trava\\s+(?:do\\s+|da\\s+)?$USB$")
    private val lockAskRx = Regex("^(?:(?:como esta|como ta|status da|estado da)\\s+(?:a\\s+)?)?trava\\s+(?:do\\s+|da\\s+)?$USB$")
    private val historyRx = Regex("^(?:(?:ver|mostrar|mostra|abrir|abre)\\s+)?(?:o\\s+)?(?:historico\\s+(?:do\\s+|da\\s+)?$USB|aparelhos\\s+(?:do\\s+|da\\s+)?$USB|o que ja (?:foi )?plugado(?:\\s+no celular)?)$")
    // dentro do chat USBc
    private val inLockOn = Regex("^(?:ligar|liga|ligue|ativar|ativa|religar|religa)\\s+(?:a\\s+)?trava$")
    private val inLockOff = Regex("^(?:desligar|desliga|desligue|desativar|desativa|pausar|pausa)\\s+(?:a\\s+)?trava$")
    private val inDevices = Regex("^(?:aparelhos|historico|meus aparelhos|lista)$")
    private val inEvents = Regex("^(?:alertas|avisos|linha do tempo)$")
    private val eventsRx = Regex("^(?:(?:ver|mostrar|mostra)\\s+)?(?:os\\s+)?(?:alertas|avisos)\\s+(?:do\\s+|da\\s+)?$USB$")
    private val inPlugged = Regex("^(?:plugado|o que esta plugado|agora|porta)$")
    private val helpRx = Regex("^(?:ajuda|como funciona|o que voce ve|o que voce faz(?: aqui)?|para que serve)$")
    private val trustRx = Regex("^(?:confiar|confia|confie)\\s+(?:neste|nesse|no|em)\\s+(?:aparelho|carregador|computador|pc|pen ?drive|teclado|carro)$")

    fun hello(): Reply = Reply(
        "USBc. Eu vigio a porta: o que entra, o modo do cabo e a trava USB. Ligar e desligar a trava pede a sua digital.",
        null,
        listOf(
            ChatAction("Ligar a trava", ChatAction.Kind.ASK, query = "ligar trava usb"),
            ChatAction("O que está plugado?", ChatAction.Kind.ASK, query = "o que está plugado?"),
            ChatAction("Como funciona?", ChatAction.Kind.ASK, query = "usbc ajuda"),
        ),
    )

    private fun help(): Reply = Reply(
        "Plugado no celular (pen drive, teclado, fone): eu vejo o nome e o que ele diz ser. Celular ligado num computador, carro ou carregador: " +
            "vejo só o modo do cabo e a potência; quem é o outro lado eu reconheço pelo lugar, como palpite. A trava liga o Bloqueador automático " +
            "da Samsung e desliga a depuração USB pelo Hélio Toque; com ela ligada, teclado estranho no cabo tranca a tela. Desligada, volta sozinha em 10 min. " +
            "Teclado de tela (o seu e o de senhas do Hélio) não conta. Tudo fica só no celular, cifrado.",
    )

    fun matches(raw: String, inRoom: Boolean): Boolean = answer(raw, inRoom, null, dry = true) != null

    /** [dry] = só diz se a frase é daqui, sem montar a resposta. */
    fun answer(raw: String, inRoom: Boolean, a: UsbAccess?, dry: Boolean = false): Reply? {
        val q = norm(raw).trimEnd('?', '!', '.')
        if (q.isEmpty()) return null
        val ok = Reply("")
        when {
            q == "usbc ajuda" || (inRoom && helpRx.matches(q)) -> return if (dry) ok else help()
            lockOnRx.matches(q) || (inRoom && inLockOn.matches(q)) -> return if (dry) ok else lockOn(inRoom)
            lockOffRx.matches(q) || (inRoom && inLockOff.matches(q)) -> return if (dry) ok else lockOff(inRoom)
            lockAskRx.matches(q) -> return if (dry) ok else status(a, inRoom)
            pluggedRx.matches(q) || (inRoom && inPlugged.matches(q)) -> return if (dry) ok else plugged(a, inRoom)
            historyRx.matches(q) || (inRoom && inDevices.matches(q)) -> return if (dry) ok else devices(a, inRoom)
            eventsRx.matches(q) || (inRoom && inEvents.matches(q)) -> return if (dry) ok else events(a)
            trustRx.matches(q) -> return if (dry) ok else Reply(
                "Confiar pede a sua digital: toque no card do aparelho no chat USBc e em \"Confiar\". O que está na lista não gera aviso.",
                room = if (inRoom) null else ROOM,
            ).also { if (!dry) UsbBus.tab.value = 1 }
            openRx.matches(q) -> return if (dry) ok else if (inRoom) status(a, true) else Reply("Abrindo o USBc.", room = ROOM).also { UsbBus.showChat.value = false; UsbBus.tab.value = 0 }
        }
        return null
    }

    private fun lockOn(inRoom: Boolean): Reply =
        Reply("Pedindo a sua digital para ligar a trava USB. O Hélio Toque religa o Bloqueador automático e desliga a depuração USB.", autoTouch = "USB_LOCK", room = if (inRoom) null else ROOM)

    private fun lockOff(inRoom: Boolean): Reply =
        Reply("Pedindo a sua digital para pausar a trava USB. O Bloqueador automático desliga e tudo volta sozinho em 10 minutos.", autoTouch = "USB_UNLOCK", room = if (inRoom) null else ROOM)

    fun status(a: UsbAccess?, inRoom: Boolean): Reply {
        if (a == null) return Reply("Não consegui ler a trava agora. Abra o chat USBc.", room = if (inRoom) null else ROOM)
        val l = a.lock()
        val rows = a.checks().map { c -> (if (c.ok == true) "✓ " else if (c.ok == false) "⚠️ " else "· ") + c.label to c.value }
        val head = if (l.on) "Trava USB ligada." else "Trava USB desligada."
        return Reply(
            head + if (l.on) " Teclado estranho no cabo tranca a tela." else " Para ligar, diga \"ligar trava usb\" (pede a digital).",
            ChatCard("Trava USB", rows, if (l.on && rows.none { it.first.startsWith("⚠️") }) Tone.GOOD else Tone.NEUTRAL),
            listOf(if (l.on) ChatAction("Desligar (10 min)", ChatAction.Kind.ASK, query = "desligar trava usb") else ChatAction("Ligar a trava", ChatAction.Kind.ASK, query = "ligar trava usb")),
            room = if (inRoom) null else ROOM,
        )
    }

    fun plugged(a: UsbAccess?, inRoom: Boolean): Reply {
        val now = a?.plugged?.invoke().orEmpty()
        if (now.isEmpty()) return Reply("Porta livre: nada plugado agora.")
        return Reply(
            if (now.size == 1) "Na porta agora: ${now.first().first}." else "Na porta agora: ${now.size} aparelhos.",
            ChatCard("Plugado agora", now),
            listOf(ChatAction("Aparelhos", ChatAction.Kind.ASK, query = "histórico usb")),
            room = if (inRoom) null else ROOM,
        )
    }

    fun devices(a: UsbAccess?, inRoom: Boolean): Reply {
        val list = a?.seen?.invoke().orEmpty()
        if (inRoom) UsbBus.tab.value = 1
        if (list.isEmpty()) return Reply("Nada passou pela porta ainda. O que for plugado entra sozinho, um card por aparelho.", room = if (inRoom) null else ROOM)
        val now = System.currentTimeMillis()
        return Reply(
            "${list.size} ${if (list.size == 1) "aparelho" else "aparelhos"} na lista (um card por aparelho; plugar de novo só soma).",
            ChatCard(
                "Aparelhos da porta",
                list.map { s -> s.name to "${UsbLogic.badge(s)} · ${UsbLogic.sureLabel(s)} · ${UsbLogic.times(s.count)} · ${UsbLogic.ago(s.last, now)}" },
                limit = 6,
            ),
            listOf(ChatAction("Alertas", ChatAction.Kind.ASK, query = "alertas usb")),
            room = if (inRoom) null else ROOM,
        )
    }

    private fun events(a: UsbAccess?): Reply {
        val list = a?.events?.invoke().orEmpty().filter { it.level != UsbLogic.Level.OK }
        if (list.isEmpty()) return Reply("Nenhum alerta da porta nos últimos 7 dias.")
        val now = System.currentTimeMillis()
        return Reply(
            "${list.size} ${if (list.size == 1) "alerta" else "alertas"} nos últimos 7 dias.",
            ChatCard("Alertas da porta", list.map { e -> (if (e.level == UsbLogic.Level.BAD) "🚨 " else "⚠️ ") + e.title to "${e.detail} · ${UsbLogic.ago(e.time, now)}" }, Tone.NEUTRAL, limit = 6),
        )
    }
}
