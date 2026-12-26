package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.BtDev
import com.coffeelabs.monitor.data.BtLogic
import com.coffeelabs.monitor.data.BtView

/** Bluetooth visto pela conversa. */
class BtAccess(
    val view: () -> BtView,
    /** Marca como seu (não avisa mais quando ele conectar). */
    val markKnown: (String) -> Unit,
    /** Tira da lista de conhecidos. */
    val unmark: (String) -> Unit,
    val now: () -> Long = { System.currentTimeMillis() },
)

/**
 * "bluetooth", "o que está conectado no meu celular?", "o bluetooth é seguro?", "aparelhos pareados";
 * depois da lista: "o 2 é meu", "conheço o 2", "não conheço o 3".
 * Ligar e desligar o Bluetooth continua com o ControlSkill; avisos, com o NotifySkill.
 */
object BtSkill {
    const val TOPIC = "Bluetooth"

    private fun has(q: String, vararg w: String) = w.any { it in q }

    /** A frase é sobre os aparelhos Bluetooth (e não para ligar/desligar ou mexer nos avisos)? */
    fun isAbout(q: String): Boolean {
        if (has(q, "aviso", "avise", "avisar", "notifica", "pop-up", "popup")) return false
        val toggle = Regex("\\b(liga|ligar|ligue|desliga|desligar|desligue|ativa|ativar|ative|desativa|desativar|desative|acende|apaga)\\b").containsMatchIn(q)
        if (has(q, "bluetooth")) return !toggle || has(q, "conectad", "pareado", "aparelho", "dispositivo", "seguro", "valid", "verific", "checar", "quem")
        return Regex("\\b(o que|quem|quais aparelhos|que aparelhos|dispositivos)\\b.*\\b(conectad[oa]s?|pareados?)\\b.*\\b(meu celular|ao celular|no celular|em mim|comigo|ao meu|no meu telefone)\\b").containsMatchIn(q) ||
            Regex("^(?:aparelhos|dispositivos) (?:conectados|pareados)$").matches(q)
    }

    private val mineRx = Regex("^(?:o |a )?(\\d{1,2}) (?:e|eh) (?:meu|minha|meus|nosso|nossa|de casa|conhecido)\\b.*$|^(?:conheco|eu conheco|e meu|fui eu no|confirmo) (?:o |a )?(\\d{1,2})$")
    private val notMineRx = Regex("^(?:nao conheco|desconheco|nao e meu|nao e minha) (?:o |a )?(\\d{1,2})$|^(?:o |a )?(\\d{1,2}) nao e meu$")

    fun matches(q: String, afterList: Boolean): Boolean = isAbout(q) || (afterList && (mineRx.matches(q) || notMineRx.matches(q)))

    private fun num(m: MatchResult) = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toInt()

    fun answer(q: String, a: BtAccess): Reply {
        val v = a.view()
        if (!v.allowed) return Reply(
            "Para ver os aparelhos Bluetooth, o Android pede a permissão \"Dispositivos próximos\" (uma vez). Eu só leio nome e tipo; não conecto em nada.",
            null, listOf(ChatAction("Permitir", ChatAction.Kind.BLUETOOTH)),
        )
        val list = BtLogic.order(v.items)
        (mineRx.find(q) ?: notMineRx.find(q))?.let { m ->
            val n = num(m) ?: return@let
            val d = list.getOrNull(n - 1) ?: return Reply("Não achei o aparelho $n na última lista do Bluetooth.")
            return if (notMineRx.matches(q)) {
                a.unmark(d.addr)
                Reply(
                    "Então desconecte e remova o pareamento de ${d.name}: abra o Bluetooth, toque na engrenagem dele e em \"Desparear\". " +
                        (if (d.type in BtLogic.SENSITIVE) "Como é um ${d.type}, troque também as senhas que você usou enquanto ele estava conectado." else ""),
                    null, listOf(ChatAction("Abrir Bluetooth", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.BLUETOOTH_SETTINGS)),
                )
            } else {
                a.markKnown(d.addr)
                Reply("Anotado: ${d.name} é seu. Não aviso mais quando ele conectar. ✓")
            }
        }
        if (!v.enabled) return Reply(
            "O Bluetooth está desligado, então nada está conectado por ele agora." + if (v.bonded.isNotEmpty()) " Há ${v.bonded.size} aparelho(s) pareado(s) que podem reconectar quando você ligar." else "",
        )
        val alerts = BtLogic.alerts(v)
        val now = a.now()
        val conn = v.connected
        val head = when {
            conn.isEmpty() -> "Nenhum aparelho Bluetooth conectado agora."
            conn.size == 1 -> "1 aparelho conectado agora: ${conn[0].name}."
            else -> "${conn.size} aparelhos conectados agora."
        } + if (v.bonded.isNotEmpty()) " ${v.bonded.size} pareado(s) no total." else ""
        val tail = when {
            alerts.isEmpty() -> " Tudo certo: só aparelhos seus. ✓"
            else -> " " + alerts.joinToString(" ")
        }
        val rows = list.take(10).mapIndexed { i, d -> row(i + 1, d, now) }
        val unknownConn = conn.filter { !it.known }
        return Reply(
            head + tail + if (list.isNotEmpty()) " Para confirmar um: \"o 2 é meu\". Para um estranho: \"não conheço o 2\"." else "",
            if (rows.isEmpty()) null else ChatCard("Bluetooth", rows, if (unknownConn.any { it.type in BtLogic.SENSITIVE }) Tone.BAD else if (alerts.isEmpty()) Tone.GOOD else Tone.NEUTRAL, limit = 6),
            listOfNotNull(
                ChatAction("Abrir Bluetooth", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.BLUETOOTH_SETTINGS),
                if (!v.notifyOn) ChatAction("Ligar aviso de aparelho novo", ChatAction.Kind.ASK, query = "ligar avisos de bluetooth") else null,
            ),
        )
    }

    private fun row(n: Int, d: BtDev, now: Long): Pair<String, String> {
        val icon = when {
            d.connected && !d.known && d.type in BtLogic.SENSITIVE -> "⚠️"
            d.connected -> "🔷"
            else -> "·"
        }
        val state = when {
            d.connected -> "conectado " + BtLogic.age(d.since, now)
            else -> "pareado"
        }.trim() + if (d.known) "" else " · não confirmado"
        return "$n. $icon ${d.name} (${d.type})" to state
    }
}
