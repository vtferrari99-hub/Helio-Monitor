package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.CellLogic
import com.coffeelabs.monitor.data.CellReport
import com.coffeelabs.monitor.data.CellTech
import com.coffeelabs.monitor.data.CellView
import com.coffeelabs.monitor.data.DocCheck.Level
import com.coffeelabs.monitor.data.HeadingLogic
import com.coffeelabs.monitor.data.NearItem
import com.coffeelabs.monitor.data.NearKind
import com.coffeelabs.monitor.data.NearLogic
import com.coffeelabs.monitor.data.NearView
import com.coffeelabs.monitor.data.PathLoss
import com.coffeelabs.monitor.data.RadarHit
import com.coffeelabs.monitor.data.WalkFix
import com.coffeelabs.monitor.data.WalkMiss
import com.coffeelabs.monitor.util.HelioText

/** O que o celular ouviu por perto (Bluetooth + Wi-Fi de 2,4 GHz) e as torres da operadora. */
data class NearScan(val near: NearView, val cells: CellView, val areaFlips: Int = 0)

/** "Perto de mim" visto pela conversa. */
class NearAccess(
    /** Ouve Bluetooth e Wi-Fi (uns 8 s), lê as torres e acende os pontos no radar. */
    val scan: () -> NearScan,
    /** Só as torres (uns 3 s). */
    val cells: () -> Pair<CellView, Int>,
    /** Última lista do card, na mesma ordem (para "localizar o 2 andando"). */
    val last: () -> List<NearItem>,
    /** Começa a caminhada para localizar o aparelho Bluetooth [addr] ([label] = nome). false = não deu para começar. */
    val walk: (addr: String, label: String) -> Boolean,
    /** A conversa já está no chat Segurança (onde o radar aparece)? */
    val inSecurity: Boolean = true,
    /** Última lista do radar Bluetooth, na ordem do card (para "verificar o 4 andando" logo depois do "radar"). */
    val radar: () -> List<RadarHit> = { emptyList() },
)

/**
 * 1.65.0, pedido de 5/12: "um card na aba de radar, geolocalizador de aparelhos próximos de 1,5 a 3,5 GHz", com
 * "localizar andando" e o card de torre falsa logo abaixo dos aparelhos. O celular só ouve o que os próprios rádios
 * entendem: Bluetooth e Wi-Fi a 2,4 GHz (aparelhos) e as torres 4G/5G (operadora). Não conecta em nada e nada sai do celular.
 */
object NearSkill {
    const val TOPIC = "Perto de mim"
    const val ROOM = RadarSkill.ROOM
    const val ASK = "perto de mim"
    const val ASK_TOWERS = "torre falsa"
    const val WALK = "localizar andando"

    // os dois-pontos ficam: o endereço Bluetooth ("AA:BB:…") vem no botão "Localizar andando"
    private fun n(s: String) = HelioText.plain(s).lowercase().replace(Regex("[!?.,;\"]+|:(?![0-9a-f]{2})"), " ").replace(Regex("\\s+"), " ").trim()

    private val nearRx = Regex("\\bperto de mim\\b|\\bradar (?:completo|perto|de tudo|geral)\\b|\\b(?:geolocaliza\\w*|localizador) de aparelhos\\b")
    private val netRx = Regex("\\b(?:redes?|wi-?fi)\\b")
    private val towerRx = Regex(
        "\\btorres? (?:falsas?|clonadas?|da operadora|de celular|do celular|por perto|perto)\\b|\\b(?:estacao|estacoes|antena|antenas|erb) (?:falsas?|clonadas?)\\b" +
            "|\\bimsi ?catcher\\b|\\bstingray\\b|\\b(?:tem|ha|existe) (?:alguma )?torre falsa\\b",
    )
    // 1.70.2: "verificar o 4 andando" (print de 5/12) virava "isso eu não consigo": mais verbos, "caminhando" e o número depois
    private const val PICK = "(\\d{1,2}|[0-9a-f]{2}(?::[0-9a-f]{2}){5})"
    private val walkRx = Regex(
        "^(?:localizar|localiza|localize|achar|acha|ache|encontrar|encontra|encontre|verificar|verifica|verifique|conferir|confere|confira" +
            "|rastrear|rastreia|rastreie|procurar|procura|procure|buscar|busca|busque|cacar|caca|cace|seguir|segue|siga)" +
            "(?: o| a)?(?: aparelho| numero| item)?(?: $PICK)? (?:andando|caminhando)(?: (?:o|a|o aparelho|o numero))?(?: $PICK)?$",
    )

    fun isNear(q: String): Boolean = n(q).let { nearRx.containsMatchIn(it) && !netRx.containsMatchIn(it) }
    fun isTowers(q: String): Boolean = towerRx.containsMatchIn(n(q))
    fun isWalk(q: String): Boolean = walkRx.matches(n(q))

    fun matches(q: String): Boolean = isNear(q) || isTowers(q) || isWalk(q)

    /** [lastTopic] = assunto da conversa: logo depois do radar Bluetooth, "o 4" é o 4 do card do radar. */
    fun answer(q: String, a: NearAccess, lastTopic: String? = null): Reply {
        val room = if (a.inSecurity) null else ROOM
        if (isWalk(q)) return walkStart(n(q), a, room, lastTopic)
        if (isTowers(q) && !isNear(q)) {
            val (cells, flips) = a.cells()
            if (!cells.allowed) return permission(room)
            val r = CellLogic.check(cells, flips)
            return Reply(towerHead(r), towerCard(r), towerActions(r, cells) + ChatAction("Perto de mim", ChatAction.Kind.ASK, query = ASK), room = room, subject = TOPIC)
        }
        val s = a.scan()
        val v = s.near
        if (!v.allowed) return permission(room)
        val r = CellLogic.check(s.cells, s.areaFlips)
        val items = v.items
        val suspects = items.filter { it.suspect }
        val head = when {
            !v.btOn && !v.wifiOn -> "Bluetooth e Wi-Fi desligados: não dá para ouvir os aparelhos."
            items.isEmpty() && !v.locationOn -> "A lista veio vazia porque a localização do celular está desligada (o Android só entrega Bluetooth e Wi-Fi por perto com ela ligada)."
            items.isEmpty() -> "Nenhum aparelho anunciando por perto na faixa de 2,4 GHz agora. ✓"
            else -> {
                val close = items.count { it.meters < 3f }
                "${items.size} ${if (items.size == 1) "aparelho" else "aparelhos"} por perto" + (if (close > 0) ", $close a menos de 3 m." else ".") +
                    when {
                        suspects.any { it.kind == NearKind.TRACKER } -> " ⚠️ ${suspects.first { it.kind == NearKind.TRACKER }.name}: rastreador que não é seu. Toque em \"Localizar andando\" para achar onde ele está."
                        suspects.isNotEmpty() -> " ⚠️ ${suspects.first().name} tem cara de rede clonada: não conecte nela."
                        else -> " Nenhum rastreador para conferir. ✓"
                    }
            }
        } + (if (!v.btOn && v.wifiOn) " (Bluetooth desligado: só vi o Wi-Fi.)" else "") + (if (v.btOn && !v.wifiOn) " (Wi-Fi desligado: só vi o Bluetooth.)" else "") +
            " " + towerHead(r)
        val rows = items.take(NearLogic.MAX).mapIndexed { i, it -> NearLogic.row(i + 1, it) } +
            listOfNotNull(if (v.outOfBand > 0) "Fora da faixa" to "${v.outOfBand} rede(s) só em 5/6 GHz (acima de 3,5 GHz)" else null)
        val card = ChatCard(
            "Perto de você · 2,4 GHz",
            rows.ifEmpty { listOf("Nada por perto" to "nenhum aparelho anunciando agora") },
            if (suspects.isNotEmpty()) Tone.BAD else Tone.GOOD, limit = NearLogic.SHOW,
        )
        val target = NearLogic.walkTarget(items)
        return Reply(
            head.trim() + if (a.inSecurity && items.isNotEmpty()) " Os pontos ficam no radar por 5 min." else "",
            card,
            listOfNotNull(target?.let { ChatAction("Localizar andando", ChatAction.Kind.ASK, query = "$WALK ${it.id}") }) +
                towerActions(r, s.cells) + ChatAction("Varrer de novo", ChatAction.Kind.ASK, query = ASK) + ChatAction("Limpar radar", ChatAction.Kind.ASK, query = "limpar radar"),
            cards = listOf(towerCard(r)),
            room = room,
            subject = TOPIC,
        )
    }

    private fun permission(room: String?) = Reply(
        "Para ouvir o que está por perto e ler as torres, o Android pede \"Dispositivos próximos\" e a localização precisa (ele trata isso como pista de onde você está). " +
            "Eu só escuto: não conecto em nada e nada sai do celular.",
        null, listOf(ChatAction("Permitir radar", ChatAction.Kind.RADAR, query = ASK)), room = room,
    )

    // ---------- torres ----------

    private fun towerHead(r: CellReport): String = when (r.level) {
        Level.WARN, Level.BAD -> "📡 Torres: ⚠️ ${r.findings.first { it.level >= Level.WARN }.text}"
        Level.INFO -> "📡 Torres: nada claro de torre falsa."
        Level.GOOD -> "📡 Torres: nenhum sinal de torre falsa. ✓"
    }

    fun towerCard(r: CellReport): ChatCard =
        ChatCard("Torres da operadora", r.rows, when (r.level) { Level.WARN, Level.BAD -> Tone.BAD; Level.INFO -> Tone.NEUTRAL; Level.GOOD -> Tone.GOOD }, limit = 3)

    private fun towerActions(r: CellReport, v: CellView): List<ChatAction> =
        if (r.level >= Level.INFO && (r.serving?.tech == CellTech.G2 || v.cells.any { it.tech == CellTech.G2 }))
            listOf(ChatAction("Desligar 2G", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.MOBILE_NETWORK))
        else emptyList()

    // ---------- localizar andando ----------

    private fun walkStart(q: String, a: NearAccess, room: String?, lastTopic: String?): Reply {
        val m = walkRx.matchEntire(q)
        val pick = m?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
        val near = a.last()
        val radar = NearLogic.fromRadar(a.radar())
        val list = if (radar.isNotEmpty() && (lastTopic == RadarSkill.TOPIC || near.isEmpty())) radar else near
        val item = when {
            pick == null -> NearLogic.walkTarget(list)
            pick.contains(':') -> list.firstOrNull { it.id.equals(pick, true) } ?: NearItem(pick.uppercase(), "o aparelho", NearKind.OTHER, -127, 30f, wifi = false)
            else -> list.getOrNull(pick.toInt() - 1)
        } ?: return Reply("Primeiro preciso ver o que está por perto. Peça \"perto de mim\" e depois toque em \"Localizar andando\".", null,
            listOf(ChatAction("Perto de mim", ChatAction.Kind.ASK, query = ASK)), room = room)
        if (item.wifi) return Reply(
            "\"${item.name}\" é uma rede Wi-Fi. O Android só deixa varrer o Wi-Fi 4 vezes a cada 2 minutos, pouco para localizar andando. Isso funciona com aparelhos Bluetooth.",
            room = room,
        )
        if (!a.walk(item.id, item.name)) return Reply(
            "Não consegui começar: confira se o Bluetooth está ligado e se o radar tem permissão. O celular também precisa de bússola e acelerômetro.",
            null, listOf(ChatAction("Permitir radar", ChatAction.Kind.RADAR, query = ASK)), room = room,
        )
        return Reply(
            "🚶 Localizando ${item.name}. Segure o celular deitado na mão, com o topo apontando para onde você anda, e ande devagar uns 15 passos " +
                "fazendo uma curva no meio (em L). Eu conto os passos e ouço o sinal sozinho; paro em até 45 s.",
            room = room, subject = TOPIC,
        )
    }

    /** Resposta do fim da caminhada. [heard] = o aparelho foi ouvido no caminho. */
    fun walkResult(addr: String, label: String, fix: WalkFix?, miss: WalkMiss?, heard: Boolean): Reply {
        val again = ChatAction("Tentar de novo", ChatAction.Kind.ASK, query = "$WALK $addr")
        if (!heard) return Reply(
            "Não ouvi $label durante a caminhada. Ele pode ter trocado de endereço (rastreadores fazem isso para proteger o dono) ou estar longe. Peça \"perto de mim\" e tente de novo.",
            null, listOf(ChatAction("Perto de mim", ChatAction.Kind.ASK, query = ASK)),
        )
        if (fix == null) return Reply(
            "Não deu para localizar $label: ${(miss ?: WalkMiss.FEW).text}", null, listOf(again),
        )
        val side = when {
            fix.meters < 1f -> "praticamente onde você está"
            else -> "a ${PathLoss.fmt(fix.meters)}, para o ${compass(fix.azimuth)}"
        }
        val rows = listOf(
            "Onde está" to side,
            "Dúvida" to "num raio de ~${PathLoss.fmt(fix.radius)} (± ${fix.spread.toInt()}°)",
            "Medidas" to "${fix.samples} pontos no caminho",
        ) + listOfNotNull(if (fix.mirror) "⚠️ Caminho reto" to "pode estar do outro lado da linha que você andou. Vire 90° e ande mais uns passos para tirar a dúvida." else null)
        return Reply(
            "📍 $label está $side. A seta no radar aponta para ele; gire o celular e ela acompanha." +
                if (fix.meters < 3f) " Ele está perto: procure em volta, em bolsas, mochilas e embaixo de móveis." else "",
            ChatCard("Localizar andando", rows, if (fix.mirror) Tone.NEUTRAL else Tone.GOOD),
            listOf(again.copy(label = "Localizar de novo"), ChatAction("Perto de mim", ChatAction.Kind.ASK, query = ASK)),
            subject = TOPIC,
        )
    }

    /** "norte", "nordeste"… pela direção em graus. */
    fun compass(az: Float): String {
        val names = listOf("norte", "nordeste", "leste", "sudeste", "sul", "sudoeste", "oeste", "noroeste")
        return names[(((HeadingLogic.norm(az) + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)]
    }
}
