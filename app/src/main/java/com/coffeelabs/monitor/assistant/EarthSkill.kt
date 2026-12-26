package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.EarthPlaces
import com.coffeelabs.monitor.ui.kit.EarthLogic
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

/** Recados entre a conversa e a tela do chat Earth (2.5.0). */
object EarthBus {
    /** A conversa aberta por cima da Terra ("Voltar para a Terra" recolhe). */
    val showChat = MutableStateFlow(false)

    /** O que a tela tem de fazer. */
    sealed interface Order {
        data class Go(val lat: Double, val lon: Double, val z: Double) : Order
        data class ZoomTo(val z: Double) : Order
        data class ZoomBy(val k: Double) : Order
        /** Anda para um lado: [north] e [east] em -1, 0 ou 1 (o passo depende do zoom). */
        data class Turn(val north: Int, val east: Int) : Order
        data class Spin(val on: Boolean) : Order
        data class Day(val real: Boolean) : Order
        data class Clouds(val on: Boolean) : Order
        data object Home : Order
        data object Lesson : Order
    }

    /** Fica guardado até a tela abrir (o pedido pode vir de outro chat). */
    val orders = Channel<Order>(16, BufferOverflow.DROP_OLDEST)

    /** Quando o Hélio respondeu pelo Earth pela última vez (a resposta de quem veio de outro chat também sai no balão). */
    @Volatile var spokeAt = 0L
}

/**
 * Chat Earth (2.5.0): a Terra vista do satélite, para girar e dar zoom.
 *
 * - De qualquer chat: "earth", "abrir a terra", "globo", "mostra o Japão no globo".
 * - Dentro do Earth: "mostra o Japão", "vai para Paris", "mais perto de São Paulo", "chega mais perto", "afasta",
 *   "zoom 5x", "gira para a direita", "gira", "para", "de dia", "dia e noite", "tira as nuvens", "volta", "ajuda".
 *
 * Nada sai do celular: o mapa e a lista de lugares vêm no app. O Hélio não lê onde você está ("onde estou?" diz isso).
 * O que não é do mapa segue para o Hélio de sempre ("bateria", "abrir firewall"…).
 */
object EarthSkill {
    const val ROOM = ChatBook.EARTH

    /** O que ele diz e o que a tela faz. */
    class Plan(val text: String, val orders: List<EarthBus.Order> = emptyList())

    private val openRx = Regex(
        "^(?:(?:abrir|abre|abra|ir para|vai para|mostrar|mostra|ver|quero ver)\\s+)?(?:o\\s+|a\\s+)?" +
            "(?:chat\\s+)?(?:do\\s+|da\\s+)?(?:earth|terra ao vivo|planeta terra|globo(?: terrestre)?|mapa do mundo|mapa mundi|terra (?:de|do|por) satelite)$|" +
            "^(?:abrir|abre|abra)\\s+a\\s+terra$",
    )
    private val onMapRx = Regex("^(.+?) (?:no|na|pelo|pela) (?:earth|globo|mapa do mundo|mapa mundi|terra)$")
    private val helpRx = Regex("^(?:ajuda|me ajuda|me ensina|ensina|como (?:se )?usa|como usar|como funciona|como mexe|o que (?:voce faz|da para fazer|posso pedir)(?: aqui)?|tutorial)(?: .{0,24})?$")
    private val whereRx = Regex("\\bonde (?:eu )?(?:estou|to)\\b|\\bminha (?:casa|localizacao|posicao|rua)\\b|\\bme (?:acha|localiza)\\b")
    private val realRx = Regex("\\b(?:(?:mostra|deixa|poe|coloca|volta)\\w* )?(?:o |a )?(?:dia e (?:a )?noite|noite(?: real| de agora)?|luzes(?: das cidades)?|sol de agora)(?: agora)?\\b")
    private val dayRx = Regex("\\b(?:(?:deixa|poe|coloca|mostra|fica|quero|ver)\\w* )?(?:tudo |so )?(?:de dia|clareia|iluminad[oa]|so dia)(?: tudo)?\\b")
    private val noCloudRx = Regex("\\b(?:tira|sem|esconde|apaga|remove|some com|desliga)\\w* (?:as )?nuve(?:m|ns)\\b")
    private val cloudRx = Regex("\\b(?:(?:com|mostra|poe|coloca|liga|volta)\\w* )?(?:as )?nuve(?:m|ns)\\b")
    private val timesRx = Regex("\\b(?:zoom (?:de |em )?)?(\\d+(?:[.,]\\d+)?) ?(?:x|vezes)\\b|\\bzoom (?:de |em )?(\\d+(?:[.,]\\d+)?)\\b")
    private val maxRx = Regex("\\b(?:zoom maximo|maximo de zoom|o mais perto(?: possivel)?|bem de perto|bem perto)\\b")
    private val outRx = Regex("\\b(?:afast\\w*|(?:mais )?longe|diminu\\w*|zoom out|menos zoom|tira o zoom)\\b")
    private val inRx = Regex("\\b(?:(?:cheg|vai|vem)\\w* )?(?:mais )?perto\\b|\\b(?:aproxim\\w*|amplia\\w*|aument\\w*|zoom in|mais zoom|da zoom|zoom)\\b")
    private val stopRx = Regex("^(?:para|pare|parar|quieto|parado)(?: de girar| ai)?$")
    private val turnRx = Regex("^(?:gira|vira|anda|vai|roda|move|mexe)\\w* (?:mais )?(?:um pouco )?(?:para |pra )?(?:o |a )?(direita|esquerda|norte|sul|leste|oeste|cima|baixo)$")
    private val spinRx = Regex("^(?:gira|girar|roda|rodar)(?: sozinh\\w*| a terra| o planeta| o globo| devagar)*$")
    private val homeRx = Regex("^(?:volta|voltar|inicio|comeco|terra|planeta|globo|mundo|(?:(?:mostra|ver|volta|voltar) )?(?:para |pra |pro )?(?:a terra|o planeta|o globo|o mundo|o comeco|o inicio)(?: (?:tod[ao]|inteir[ao]))?)$")
    private val verbRx = Regex("^(?:me |quero |queria |pode |da pra )*(?:mostr\\w+|leva\\w*|vai|ir|voa\\w*|ver|procura\\w*|acha\\w*|busca\\w*|encontra\\w*|onde fica|onde e|cade|volta\\w*|vamos|bora|olha\\w*|foca\\w*)\\s+")

    fun hello(): Reply = Reply(
        "Earth. A Terra vista do satélite, com o dia e a noite de agora. Gire com um dedo, abra dois para chegar perto, " +
            "ou me peça: \"mostra o Japão\", \"deixa de dia\". Tocar em mim ensina a usar.",
    )

    /** Minúsculas, sem acento; fica o ponto e a vírgula dos números ("zoom 2,5x"). */
    private fun flat(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 .,]+"), " ").replace(Regex("[.,](?!\\d)"), " ").replace(Regex("\\s+"), " ").trim()

    private fun ask(raw: String): String = flat(raw).replace(Regex("^(?:(?:ei|oi|ola|h[eé]lio|por favor) )+"), "").removeSuffix(" por favor").trim()

    /** O pedido é do mapa? Sem efeito nenhum: só diz o que faria. null = não é daqui (segue para o Hélio de sempre). */
    fun plan(raw: String, inRoom: Boolean, places: EarthPlaces?, nowMs: Long): Plan? {
        val q0 = ask(raw)
        if (q0.isEmpty()) return null
        if (openRx.matches(q0)) return if (inRoom) Plan("A Terra inteira, com o Brasil no meio.", listOf(EarthBus.Order.Home)) else Plan("Abrindo a Terra.")
        val onMap = onMapRx.matchEntire(q0)
        if (onMap != null) inside(raw, onMap.groupValues[1], places, nowMs)?.let { return it }
        return if (inRoom) inside(raw, q0, places, nowMs) else null
    }

    private fun inside(raw: String, asked: String, places: EarthPlaces?, nowMs: Long): Plan? {
        var q = asked
        // "modo claro", "tema": é o visual do Hélio, não a Terra
        if (Regex("\\b(?:modo|tema|visual)\\b").containsMatchIn(q)) return null
        if (helpRx.matches(q)) return Plan("Eu te mostro na tela.", listOf(EarthBus.Order.Lesson))
        if (whereRx.containsMatchIn(q)) return Plan("Eu não leio a sua localização. Me diga a cidade e eu te levo.")
        val todo = ArrayList<EarthBus.Order>()
        val said = ArrayList<String>()
        fun take(rx: Regex): MatchResult? = rx.find(q)?.also { q = (q.removeRange(it.range)).replace(Regex("\\s+"), " ").trim() }

        // "Pará" é o estado; "para" é parar de girar
        val para = Regex("(?i)pará(?![a-zà-ú])").containsMatchIn(raw)
        if (take(realRx) != null) { todo += EarthBus.Order.Day(true); said += "Dia e noite de agora." }
        else if (take(dayRx) != null) { todo += EarthBus.Order.Day(false); said += "Tudo de dia." }
        if (take(noCloudRx) != null) { todo += EarthBus.Order.Clouds(false); said += "Sem nuvens." }
        else if (take(cloudRx) != null) { todo += EarthBus.Order.Clouds(true); said += "Com nuvens. De perto elas somem." }

        var zoom: Double? = null
        var closer = false
        val times = take(timesRx)
        when {
            times != null -> zoom = (times.groupValues[1].ifEmpty { times.groupValues[2] }).replace(',', '.').toDoubleOrNull()?.coerceIn(EarthLogic.MIN_Z, EarthLogic.MAX_Z)
            take(maxRx) != null -> zoom = EarthLogic.MAX_Z
            take(outRx) != null -> { todo += EarthBus.Order.ZoomBy(1 / 2.2); said += "Afastando." }
            take(inRx) != null -> closer = true
        }
        q = q.replace(Regex("^e | e$"), "").trim()

        if (stopRx.matches(q) && !para) return Plan("Parei.", todo + EarthBus.Order.Spin(false))
        turnRx.matchEntire(q)?.let { m ->
            val side = m.groupValues[1]
            val (n, e) = when (side) { "norte", "cima" -> 1 to 0; "sul", "baixo" -> -1 to 0; "leste", "direita" -> 0 to 1; else -> 0 to -1 }
            val art = when (side) { "cima", "baixo" -> ""; "direita", "esquerda" -> "a "; else -> "o " }
            return Plan((said + "Indo para $art$side.").joinToString(" "), todo + EarthBus.Order.Turn(n, e))
        }
        if (spinRx.matches(q)) return Plan("Girando. Toque na Terra ou diga \"para\".", todo + EarthBus.Order.Spin(true))
        if (homeRx.matches(q)) return Plan("A Terra inteira, com o Brasil no meio.", todo + EarthBus.Order.Home)

        if (q.isNotEmpty()) {
            val bare = q.replace(verbRx, "")
            val asks = bare != q || closer || zoom != null || todo.isNotEmpty()
            // palavra que já é do Hélio ("campo", "clima") só vira lugar quando a frase é um pedido do mapa e o nome é exato
            val known = !para && EarthPlaces.core(bare) in Lexicon.knownWords()
            val spot = places?.find(bare, loose = asks && !known)?.takeIf { asks || !known } ?: return null
            return go(spot, zoom ?: if (closer) spot.zoom * 1.7 else spot.zoom, said, todo, nowMs)
        }
        if (zoom != null) {
            todo += EarthBus.Order.ZoomTo(zoom)
            said += if (zoom >= EarthLogic.MAX_Z) "O mais perto que dá." else "Zoom em ${zoom.toString().removeSuffix(".0").replace('.', ',')}×."
        } else if (closer) { todo += EarthBus.Order.ZoomBy(2.2); said += "Chegando mais perto." }
        return if (todo.isEmpty()) null else Plan(said.joinToString(" "), todo)
    }

    private fun go(s: EarthPlaces.Spot, z: Double, said: List<String>, todo: List<EarthBus.Order>, nowMs: Long): Plan {
        val sun = EarthLogic.sun(s.lat, s.lon, nowMs)
        val sky = when {
            s.kind == EarthPlaces.Kind.REGION -> ""
            sun > 0.05 -> "Lá é dia agora."
            sun > -0.12 -> "O sol está no horizonte lá agora."
            else -> "Lá é noite agora."
        }
        val name = s.name + (if (s.country.isNotEmpty() && s.country != s.name) ", ${s.country}" else "") + "."
        val text = (listOf(name, sky) + said.filterNot { it.startsWith("Dia e noite") || it.startsWith("Afastando") }).filter { it.isNotEmpty() }.joinToString(" ")
        return Plan(text, todo.filterNot { it is EarthBus.Order.ZoomBy } + EarthBus.Order.Go(s.lat, s.lon, z.coerceIn(EarthLogic.MIN_Z, EarthLogic.MAX_Z)))
    }

    fun answer(raw: String, inRoom: Boolean, places: EarthPlaces? = EarthPlaces.now, nowMs: Long = System.currentTimeMillis()): Reply? {
        val p = plan(raw, inRoom, places, nowMs) ?: return null
        p.orders.forEach { EarthBus.orders.trySend(it) }
        EarthBus.spokeAt = nowMs
        EarthBus.showChat.value = false
        return if (inRoom) Reply(p.text) else Reply(p.text, room = ROOM)
    }
}
