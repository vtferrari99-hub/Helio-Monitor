package com.coffeelabs.monitor.assistant

/** Estado dos avisos do Hélio, para o painel "notificações do Hélio". */
class NotifyAccess(
    val wifiOn: Boolean, val setWifi: (Boolean) -> Unit,
    val btOn: Boolean, val btAllowed: Boolean, val setBt: (Boolean) -> Unit,
    val connOn: Boolean, val setConn: (Boolean) -> Unit,
    val githubOn: Boolean,
    val notificationsAllowed: Boolean,
)

/**
 * "Notificações do Hélio", "avisos de bluetooth", "desligar aviso de conexões"...
 * Alertas de segurança e calor ficam sempre ligados.
 */
object NotifySkill {

    fun matches(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        return has("notificacoes do helio", "avisos do helio", "pop-ups do helio", "popups do helio", "seus avisos", "suas notificacoes") ||
            (has("aviso", "avisos", "avise", "avisar", "notifica", "pop-up", "popup") && has("bluetooth", "conexao", "conexoes", "vpn", "usb"))
    }

    fun answer(q: String, n: NotifyAccess): Reply {
        fun has(vararg w: String) = w.any { it in q }
        val off = has("deslig", "desativ", "para ", "pare", "parar", "nao quero", "tira", "sem ")
        return when {
            has("bluetooth") -> when {
                off -> { n.setBt(false); Reply("Avisos de Bluetooth desligados.") }
                !n.btAllowed -> {
                    n.setBt(true)
                    Reply(
                        "Para eu saber quando um aparelho Bluetooth conecta, o Android pede a permissão \"Dispositivos próximos\" (uma vez). Eu só aviso de aparelhos novos; os que você já conhece ficam em silêncio.",
                        null, listOf(ChatAction("Permitir", ChatAction.Kind.BLUETOOTH)),
                    )
                }
                else -> { n.setBt(true); Reply("Avisos de Bluetooth ligados ✓ Aparelho novo conectando = pop-up com \"Fui eu\". Os conhecidos ficam em silêncio.") }
            }
            has("conex", "vpn", "usb") -> if (off) { n.setConn(false); Reply("Avisos de VPN e USB desligados.") }
            else { n.setConn(true); Reply("Avisos de conexões ligados ✓ Te aviso quando uma VPN ligar ou algo for conectado na porta USB.") }
            else -> Reply(
                if (n.notificationsAllowed) "Estes são os avisos do Hélio. Todos aparecem como pop-up no topo, mesmo com o app fechado:"
                else "⚠️ As notificações do Hélio estão bloqueadas no Android, então nenhum pop-up aparece. Libere em Configurações → Notificações → Hélio.",
                ChatCard(
                    "Notificações do Hélio",
                    listOf(
                        "Alertas (segurança, calor, bateria)" to "✓ sempre",
                        "Wi-Fi (varredura a cada conexão)" to if (n.wifiOn) "✓ ligado" else "desligado",
                        "Bluetooth (aparelho novo)" to when { !n.btOn -> "desligado"; !n.btAllowed -> "falta permissão"; else -> "✓ ligado" },
                        "Conexões (VPN e USB)" to if (n.connOn) "✓ ligado" else "desligado",
                        "GitHub" to if (n.githubOn) "✓ ligado" else "conecte o GitHub",
                    ),
                    if (n.notificationsAllowed) Tone.GOOD else Tone.BAD,
                ),
                buildList {
                    add(ChatAction(if (n.wifiOn) "Parar Wi-Fi" else "Ligar Wi-Fi", ChatAction.Kind.ASK, query = if (n.wifiOn) "parar aviso de wi-fi" else "avise a cada wi-fi"))
                    if (n.btOn && !n.btAllowed) add(ChatAction("Permitir Bluetooth", ChatAction.Kind.BLUETOOTH))
                    else add(ChatAction(if (n.btOn) "Parar Bluetooth" else "Ligar Bluetooth", ChatAction.Kind.ASK, query = if (n.btOn) "desligar aviso de bluetooth" else "ligar aviso de bluetooth"))
                    add(ChatAction(if (n.connOn) "Parar conexões" else "Ligar conexões", ChatAction.Kind.ASK, query = if (n.connOn) "desligar aviso de conexoes" else "ligar aviso de conexoes"))
                },
            )
        }
    }
}
