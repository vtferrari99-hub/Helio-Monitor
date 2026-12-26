package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.NearLogic
import com.coffeelabs.monitor.data.RadarHit
import com.coffeelabs.monitor.data.RadarLogic
import com.coffeelabs.monitor.data.RadarView
import com.coffeelabs.monitor.data.WifiRadarLogic
import com.coffeelabs.monitor.data.WifiRadarView

/** Radar Bluetooth visto pela conversa. */
class RadarAccess(
    /** Ouve os anúncios Bluetooth por uns 8 s e acende os pontos no radar do chat Segurança. */
    val scan: () -> RadarView,
    /** Última lista mostrada, na mesma ordem (para "o 2 é meu"). */
    val last: () -> List<RadarHit>,
    /** Marca como seu: deixa de aparecer como rastreador para conferir. */
    val markMine: (String) -> Unit,
    /** Apaga os pontos da tela (os átomos voltam a girar). */
    val clear: () -> Unit,
    /** A conversa já está no chat Segurança (é nele que o radar aparece)? */
    val inSecurity: Boolean = true,
    /** Varre as redes Wi-Fi ao redor (uns 4 s) e acende os pontos delas no radar. null = sem essa função. */
    val scanWifi: (() -> WifiRadarView)? = null,
)

/**
 * "radar", "escanear bluetooth", "aparelhos por perto", "tem rastreador comigo?", "tem airtag por perto?";
 * depois da lista: "o 2 é meu"; "limpar radar".
 * Só escuta o que os aparelhos anunciam para todo mundo: não conecta, não pareia e não envia nada.
 * Quem está conectado ao celular continua com o BtSkill.
 */
object RadarSkill {
    const val TOPIC = "Radar Bluetooth"
    const val TOPIC_WIFI = "Radar de redes Wi-Fi"
    const val ROOM = "seguranca"

    private fun has(q: String, vararg w: String) = w.any { it in q }

    private val radarRx = Regex("\\bradar\\b")
    // o corretor troca "escanear" por "varredura": as duas formas valem
    private val scanRx = Regex("\\b(escanear|escaneia|escaneie|scan|varredura|varrer|varre|varra|rastrear)\\b.*\\bbluetooth\\b")
    private val nearRx = Regex("\\b(aparelhos?|dispositivos?|bluetooth)\\b.*\\b(por perto|perto de mim|ao meu redor|em volta|a minha volta)\\b")
    private val trackerRx = Regex("\\b(rastreadores|rastreador|airtags?|air tags?|smarttags?|smart tags?)\\b")

    private val clearRx = Regex("\\b(limpar|limpa|limpe|apagar|apaga|apague|zerar|zera|desligar|desliga|desligue|parar|pare|fechar|fecha)\\b")

    fun isClear(q: String): Boolean = radarRx.containsMatchIn(q) && clearRx.containsMatchIn(q)

    private const val NETS = "(?:redes?|wi-?fi)"
    private const val AROUND = "(?:por perto|perto de mim|ao meu redor|ao redor|em volta|a minha volta)"
    private val wifiRx = Regex(
        "\\bradar\\b.*\\b$NETS\\b|\\b$NETS\\b.*\\bradar\\b|\\bredes?\\b.*\\b$AROUND\\b" +
            "|\\b(?:escanear|escaneia|varredura|varrer|varre|listar|lista|ver|mostrar|mostra) (?:as |das |de )?redes? (?:wi-?fi|sem fio|disponiveis|proximas|$AROUND)" +
            "|\\bredes? (?:clonadas?|falsas?|gemeas?|abertas?)\\b|\\bwi-?fi (?:clonado|falso)\\b",
    )

    /** A frase pede o radar de redes Wi-Fi (e não quem está na SUA rede, nem se o Wi-Fi atual é seguro)? */
    fun isWifi(q: String): Boolean = wifiRx.containsMatchIn(q) && !isClear(q) && !explainRx.containsMatchIn(q)

    // "o que é rede clonada?" é pedido de explicação, não de varredura
    private val explainRx = Regex("^(?:o que (?:e|sao|significa)|oque e|como funciona|explica|explique|me explica|me explique)\\b")

    /**
     * O mesmo, para a frase como você escreveu (antes do corretor de digitação, que troca "redes abertas" por
     * "rede alertas" e "escanear" por "varredura"). Devolve a frase pronta para [answer], ou null se não é o radar de redes.
     */
    fun wifiAsk(raw: String): String? =
        HelioNorm.of(raw).replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim().takeIf { isWifi(it) }

    /** A frase pede o radar (e não a lista de conectados, nem ligar/desligar o Bluetooth)? */
    fun isAbout(q: String): Boolean =
        radarRx.containsMatchIn(q) || scanRx.containsMatchIn(q) || nearRx.containsMatchIn(q) || trackerRx.containsMatchIn(q) || isWifi(q) ||
            has(q, "me rastreando", "sendo rastreado", "sendo rastreada", "estao me rastreando")

    private val mineRx = Regex("^(?:o |a )?(\\d{1,2}) (?:e|eh) (?:meu|minha|meus|nosso|nossa|de casa|conhecido)\\b.*$|^(?:conheco|eu conheco|e meu|confirmo) (?:o |a )?(\\d{1,2})$")

    fun matches(q: String, afterList: Boolean): Boolean = isAbout(q) || (afterList && mineRx.matches(q))

    fun answer(q: String, a: RadarAccess): Reply {
        val room = if (a.inSecurity) null else ROOM
        if (isClear(q)) {
            a.clear()
            return Reply("Radar limpo. Os átomos voltaram a girar. Para varrer de novo: \"radar\".", room = room)
        }
        if (isWifi(q) && a.scanWifi != null) return wifi(a.scanWifi.invoke(), room, a.inSecurity)
        mineRx.find(q)?.let { m ->
            val n = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toInt() ?: return@let
            val h = a.last().getOrNull(n - 1) ?: return Reply("Não achei o aparelho $n na última lista do radar. Peça \"radar\" para varrer de novo.")
            a.markMine(h.addr)
            return Reply(
                "Anotado: ${RadarLogic.label(h)} é seu. ✓" +
                    if (h.tracker != null) " Rastreadores trocam de endereço de tempos em tempos para proteger o dono, então eu posso perguntar de novo outro dia." else "",
            )
        }
        val v = a.scan()
        if (!v.allowed) return Reply(
            "Para o radar ouvir o que está por perto, o Android pede \"Dispositivos próximos\" e a localização (ele trata Bluetooth por perto como pista de onde você está). " +
                "Eu só escuto os anúncios: não conecto em nada e nada sai do celular.",
            null, listOf(ChatAction("Permitir radar", ChatAction.Kind.RADAR)), room = room,
        )
        if (!v.enabled) return Reply(
            "O Bluetooth está desligado, então o radar não ouve nada. Ligue e peça \"radar\" de novo.",
            null, listOf(ChatAction("Ligar Bluetooth", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.BT_ENABLE)), room = room,
        )
        val list = RadarLogic.order(v.hits)
        if (list.isEmpty()) return Reply(
            if (!v.locationOn) "O radar voltou vazio porque a localização do celular está desligada (o Android só entrega a varredura com ela ligada). Ligue no painel rápido e peça \"radar\" de novo."
            else "Radar limpo: nenhum aparelho Bluetooth anunciando por perto agora. ✓",
            room = room,
        )
        val suspects = list.filter { it.suspect }
        val near = list.count { RadarLogic.close(it.rssi) }
        val head = (if (list.size == 1) "Radar: 1 aparelho por perto" else "Radar: ${list.size} aparelhos por perto") +
            (if (near > 0) ", $near perto de você." else ".")
        val following = v.following
        val body = when {
            following.isNotEmpty() -> {
                val (h, min) = following.first()
                " ⚠️ ${RadarLogic.label(h)} continua com você há $min min e não é seu. Procure nas suas coisas (bolsa, mochila, bolsos, carro). " +
                    "Se achar, o app do fabricante mostra como desativar; em caso de ameaça, guarde o rastreador e procure a polícia."
            }
            suspects.isNotEmpty() && com.coffeelabs.monitor.data.BearingBook.get(suspects.first().addr) != null -> {
                // direção já medida no chat Campo (giro de 360° ou caça pela câmera): o ponto do radar fica no lado certo
                val h = suspects.first()
                val b = com.coffeelabs.monitor.data.BearingBook.get(h.addr)!!
                val far = b.meters?.let { " a uns ${com.coffeelabs.monitor.data.PathLoss.fmt(it)}" } ?: ""
                " ⚠️ ${h.tracker!!.label}: a seta no radar aponta para ele$far (direção medida pelo ${b.source}). Gire o celular: o radar acompanha. " +
                    "Para achar o ponto exato: \"caçar rastreador\"."
            }
            suspects.isNotEmpty() -> {
                val h = suspects.first()
                val more = if (suspects.size > 1) " e mais ${suspects.size - 1}" else ""
                " ⚠️ Achei um ${h.tracker!!.label}$more, ${RadarLogic.band(h.rssi)}. Pode ser de alguém ao lado. " +
                    "Para tirar a dúvida: vá para outro lugar e peça \"radar\" de novo. Se ele continuar aparecendo, eu aviso que está com você. Se for seu: \"o 1 é meu\"."
            }
            list.any { it.tracker != null } -> " Os rastreadores que vi são seus ou estão com o dono por perto. ✓"
            else -> " Nenhum rastreador. ✓"
        }
        val rows = list.take(10).mapIndexed { i, h -> row(i + 1, h) }
        return Reply(
            head + body + if (a.inSecurity) " Os pontos ficam fixos no radar por 5 min." else "",
            ChatCard("Radar Bluetooth", rows, if (following.isNotEmpty()) Tone.BAD else if (suspects.isEmpty()) Tone.GOOD else Tone.NEUTRAL, limit = 6),
            // rastreador para conferir: a caça (chat Campo) mostra ONDE ele está
            listOfNotNull(
                suspects.firstOrNull()?.let { ChatAction("Caçar o rastreador", ChatAction.Kind.ASK, query = "caçar rastreador ${it.addr}") },
                // 1.70.2: localizar andando direto do radar (o suspeito, senão o mais perto que não é seu)
                NearLogic.walkTarget(NearLogic.fromRadar(list))?.let { ChatAction("Localizar andando", ChatAction.Kind.ASK, query = "${NearSkill.WALK} ${it.id}") },
                ChatAction("Varrer de novo", ChatAction.Kind.ASK, query = "radar"),
                ChatAction("Limpar radar", ChatAction.Kind.ASK, query = "limpar radar"),
                // 1.65.0: Bluetooth e Wi-Fi juntos, com distância, e as torres da operadora logo abaixo
                ChatAction("Perto de mim + torres", ChatAction.Kind.ASK, query = NearSkill.ASK),
            ),
            room = room,
        )
    }

    /** Redes ao redor: clonadas primeiro, depois abertas e fracas. O Hélio só escuta o que elas anunciam. */
    private fun wifi(v: WifiRadarView, room: String?, inSecurity: Boolean): Reply {
        if (!v.allowed) return Reply(
            "Para listar as redes ao redor, o Android pede a localização precisa (ele trata as redes por perto como pista de onde você está). Eu só escuto o que elas anunciam: não conecto em nenhuma.",
            null, listOf(ChatAction("Permitir radar", ChatAction.Kind.RADAR, query = "radar wifi")), room = room,
        )
        if (!v.wifiOn) return Reply("O Wi-Fi está desligado, então não dá para ouvir as redes. Ligue e peça \"radar wifi\" de novo.", null, listOf(ChatAction("Ligar Wi-Fi", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.WIFI_PANEL)), room = room)
        val list = WifiRadarLogic.order(v.spots)
        if (list.isEmpty()) return Reply(
            if (!v.locationOn) "A lista veio vazia porque a localização do celular está desligada (o Android só entrega as redes com ela ligada). Ligue no painel rápido e peça \"radar wifi\" de novo."
            else "Nenhuma rede Wi-Fi com nome por perto agora." + if (v.hidden > 0) " Há ${v.hidden} rede(s) oculta(s)." else "",
            room = room,
        )
        val twins = list.filter { it.twin }
        val weak = list.filter { it.weak && !it.twin }
        val body = when {
            twins.any { it.twinOfCurrent } -> " ⚠️ Há uma rede com o MESMO nome da sua (\"${twins.first { it.twinOfCurrent }.ssid}\"), mas ${twins.first { it.twinOfCurrent }.sec.label}. É o jeito clássico de rede clonada: não conecte nela e, se o celular trocar sozinho, esqueça essa rede nas configurações."
            twins.isNotEmpty() -> " ⚠️ \"${twins.first().ssid}\" aparece duas vezes: uma protegida e outra ${twins.first().sec.label}. A mais fraca pode ser clone da outra: não conecte nela."
            weak.isNotEmpty() -> " ${weak.size} dela(s) é aberta ou usa segurança antiga: quem estiver na mesma rede pode ver para onde seus apps falam. Nenhuma tem cara de clone. ✓"
            else -> " Todas usam segurança atual e nenhuma tem cara de clone. ✓"
        }
        val rows = list.take(12).mapIndexed { i, s ->
            val icon = when { s.twin -> "⚠️"; s.current -> "🔷"; s.weak -> "🔓"; else -> "·" }
            val what = when { s.twinOfCurrent -> "mesmo nome da sua · "; s.twin -> "possível clone · "; s.current -> "a sua · "; else -> "" }
            "${i + 1}. $icon ${s.ssid.take(26)}" to (what + s.sec.label + " · " + WifiRadarLogic.signal(s.level) + (if (s.points > 1) " · ${s.points} pontos" else ""))
        }
        return Reply(
            (if (list.size == 1) "Radar de redes: 1 rede ao redor" else "Radar de redes: ${list.size} redes ao redor") + (if (v.hidden > 0) " (mais ${v.hidden} oculta(s))." else ".") + body +
                if (inSecurity) " Os pontos ficam fixos no radar por 5 min." else "",
            ChatCard("Redes Wi-Fi ao redor", rows, if (twins.isNotEmpty()) Tone.BAD else if (weak.isEmpty()) Tone.GOOD else Tone.NEUTRAL, limit = 6),
            listOf(ChatAction("Varrer de novo", ChatAction.Kind.ASK, query = "radar wifi"), ChatAction("Limpar radar", ChatAction.Kind.ASK, query = "limpar radar")),
            room = room,
        )
    }

    private fun row(n: Int, h: RadarHit): Pair<String, String> {
        val icon = when {
            h.suspect -> "⚠️"
            h.tracker != null -> "📍"
            h.mine -> "🔷"
            else -> "·"
        }
        val what = when {
            h.suspect -> "rastreador · "
            h.tracker != null && h.mine -> "rastreador seu · "
            h.tracker != null -> "rastreador com o dono · "
            h.mine -> "seu · "
            else -> ""
        }
        // sem medida de sinal, não mostra número (o Android devolve um valor sem sentido nesses casos)
        val signal = if (h.rssi <= RadarLogic.NO_RSSI) "" else " · ${h.rssi} dBm"
        return "$n. $icon ${RadarLogic.label(h)}" to "$what${RadarLogic.band(h.rssi)}$signal"
    }
}
