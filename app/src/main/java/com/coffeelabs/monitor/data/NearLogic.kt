package com.coffeelabs.monitor.data

import kotlin.math.pow

/** Que tipo de aparelho é, pelo que ele anuncia (nome, fabricante, tipo de rastreador ou nome da rede). */
enum class NearKind(val icon: String, val label: String) {
    TRACKER("📍", "rastreador"),
    CAMERA("📷", "câmera"),
    PHONE("📱", "celular"),
    HOTSPOT("📶", "celular roteando internet"),
    HEADPHONE("🎧", "fone"),
    WATCH("⌚", "relógio ou pulseira"),
    TV("📺", "TV ou caixa de som"),
    CAR("🚗", "carro"),
    COMPUTER("💻", "computador"),
    ROUTER("🛜", "roteador"),
    OTHER("·", "aparelho"),
}

/** Distância em faixas fáceis de entender. O sinal varia com parede, bolso e corpo: é noção, não medida. */
enum class NearRing(val label: String) {
    TOUCH("colado em você"),
    CLOSE("bem perto"),
    ROOM("na mesma sala"),
    FAR("mais longe"),
}

/**
 * Um aparelho perto de você, de qualquer rádio da faixa de 2,4 GHz (Bluetooth ou Wi-Fi).
 * [id] = endereço Bluetooth, ou "wifi:" + nome da rede. [meters] = estimativa pelo sinal.
 */
data class NearItem(
    val id: String,
    val name: String,
    val kind: NearKind,
    val rssi: Int,
    val meters: Float,
    val wifi: Boolean,
    /** Rastreador que não é seu nem está com o dono, ou rede com cara de clone. */
    val suspect: Boolean = false,
    val mine: Boolean = false,
    /** Wi-Fi: aberta ou com segurança antiga. */
    val weak: Boolean = false,
) {
    val ring: NearRing get() = NearLogic.ring(meters)
}

/** O card "Perto de você": aparelhos e o que ficou de fora da faixa. */
data class NearView(
    val items: List<NearItem>,
    /** Redes só em 5/6 GHz: fora da faixa de 1,5 a 3,5 GHz, só contadas. */
    val outOfBand: Int = 0,
    val btOn: Boolean = true,
    val wifiOn: Boolean = true,
    /** Localização liberada e ligada (o Android exige para entregar Bluetooth e Wi-Fi por perto). */
    val allowed: Boolean = true,
    val locationOn: Boolean = true,
)

/** Regras do card "Perto de você". Lógica pura (sem Android). */
object NearLogic {
    /** Quantas linhas o card mostra antes do "ver mais". */
    const val SHOW = 6
    const val MAX = 15

    private val phoneRx = Regex("(?i)\\b(iphone|galaxy|pixel|redmi|xiaomi|poco|moto|motorola|oneplus|realme|oppo|vivo|huawei|nokia|android)\\b")
    private val budsRx = Regex("(?i)(buds|airpods|pods|fone|headphone|headset|earbud|jbl tune|soundcore|wh-|wf-|beats|qcy|moondrop|realfit|edifier|sony wh|bose)")
    private val watchRx = Regex("(?i)(watch|band|relogio|relógio|amazfit|mi band|fitbit|garmin|galaxy fit|huawei band)")
    private val tvRx = Regex("(?i)(\\btv\\b|bravia|webos|tizen|chromecast|fire ?tv|roku|soundbar|echo|alexa|nest|homepod|caixa|speaker|jbl (?:flip|charge|go|boombox))")
    private val carRx = Regex("(?i)(\\bcar\\b|carplay|android auto|\\bbmw\\b|\\bvw\\b|volkswagen|toyota|honda|hyundai|chevrolet|\\bfiat\\b|jeep|\\bford\\b|renault|nissan|mercedes|\\baudi\\b|my car|multimidia|multimídia|pioneer|kenwood)")
    private val pcRx = Regex("(?i)(laptop|notebook|macbook|\\bpc\\b|desktop|thinkpad|surface|dell|lenovo|asus|acer|\\bhp\\b|imac|mac mini)")
    private val camRx = Regex("(?i)(\\bcam\\b|camera|câmera|ipc|ipcam|hdcam|v380|yoosee|icsee|ezviz|imou|tapo_?c|wyze|xmeye|dvr|nvr|blink|ring doorbell|eufycam|cctv)")
    private val hotspotRx = Regex("(?i)(iphone|galaxy|androidap|android_|redmi|xiaomi|poco|moto ?g|motorola|pixel|oneplus|realme|celular|hotspot|meu 4g|roteador movel|roteador móvel)")

    /** Tipo de um aparelho Bluetooth: rastreador pelo anúncio; o resto pelo nome que ele anuncia (ou pela marca). */
    fun kind(h: RadarHit): NearKind {
        if (h.tracker != null) return NearKind.TRACKER
        val n = h.name.orEmpty()
        return when {
            camRx.containsMatchIn(n) -> NearKind.CAMERA
            budsRx.containsMatchIn(n) -> NearKind.HEADPHONE
            watchRx.containsMatchIn(n) -> NearKind.WATCH
            tvRx.containsMatchIn(n) -> NearKind.TV
            carRx.containsMatchIn(n) -> NearKind.CAR
            pcRx.containsMatchIn(n) -> NearKind.COMPUTER
            phoneRx.containsMatchIn(n) -> NearKind.PHONE
            else -> NearKind.OTHER
        }
    }

    /** Tipo de uma rede Wi-Fi pelo nome: celular roteando, câmera que cria a própria rede, ou roteador. */
    fun kind(s: WifiSpot): NearKind = when {
        camRx.containsMatchIn(s.ssid) -> NearKind.CAMERA
        hotspotRx.containsMatchIn(s.ssid) -> NearKind.HOTSPOT
        else -> NearKind.ROUTER
    }

    /** Bluetooth: rastreador e fone comuns (−59 dBm a 1 m, o lugar "come" o sinal como 2,5). */
    fun btMeters(rssi: Int): Float = if (rssi <= RadarLogic.NO_RSSI) 30f else PathLoss.DEFAULT.meters(rssi.toFloat())

    /** Wi-Fi a 2,4 GHz: roteador transmite mais forte (~−40 dBm a 1 m) e dentro de casa o sinal cai rápido (3). */
    fun wifiMeters(level: Int): Float = 10f.pow((-40f - level) / 30f).coerceIn(0.5f, 60f)

    fun ring(m: Float): NearRing = when {
        m < 1f -> NearRing.TOUCH
        m < 3f -> NearRing.CLOSE
        m < 8f -> NearRing.ROOM
        else -> NearRing.FAR
    }

    /** "~1,2 m", "~6 m", "+30 m". */
    fun fmt(m: Float): String = when {
        m >= 30f -> "+30 m"
        m < 1f -> "~${PathLoss.fmt(m)}"
        m < 10f -> "~${PathLoss.fmt(m)}"
        else -> "~${m.toInt()} m"
    }

    /** A rede tem a faixa de 2,4 GHz (dentro de 1,5 a 3,5 GHz)? */
    fun inBand(s: WifiSpot): Boolean = s.bands.isEmpty() || "2,4 GHz" in s.bands

    /**
     * Junta Bluetooth e Wi-Fi de 2,4 GHz numa lista só: primeiro o que merece atenção, depois do mais perto para o mais longe.
     * Redes só de 5/6 GHz ficam fora (contadas em [NearView.outOfBand]).
     */
    fun merge(bt: List<RadarHit>, wifi: List<WifiSpot>): Pair<List<NearItem>, Int> {
        val b = bt.distinctBy { it.addr }.map { h ->
            NearItem(h.addr, RadarLogic.label(h), kind(h), h.rssi, btMeters(h.rssi), wifi = false, suspect = h.suspect, mine = h.mine)
        }
        val (inside, outside) = wifi.partition { inBand(it) }
        val w = inside.map { s ->
            NearItem("wifi:" + s.ssid, s.ssid.take(28), kind(s), s.level, wifiMeters(s.level), wifi = true, suspect = s.twin, mine = s.current, weak = s.weak)
        }
        return order(b + w).take(MAX) to outside.size
    }

    /** A lista do radar Bluetooth como itens do "perto de mim", na MESMA ordem do card (para "verificar o 4 andando"). */
    fun fromRadar(hits: List<RadarHit>): List<NearItem> = hits.map { h ->
        NearItem(h.addr, RadarLogic.label(h), kind(h), h.rssi, btMeters(h.rssi), wifi = false, suspect = h.suspect, mine = h.mine)
    }

    fun order(l: List<NearItem>): List<NearItem> =
        l.sortedWith(compareByDescending<NearItem> { it.suspect }.thenBy { it.meters }.thenBy { it.id })

    /** Linha do card: "1. 📍 AirTag" → "~1,2 m · colado em você · rastreador para conferir · Bluetooth". */
    fun row(n: Int, it: NearItem): Pair<String, String> {
        val icon = if (it.suspect) "⚠️" else it.kind.icon
        val what = when {
            it.suspect && it.kind == NearKind.TRACKER -> "rastreador para conferir"
            it.suspect && it.wifi -> "possível rede clonada"
            it.mine && it.wifi -> "a sua rede"
            it.mine -> "seu"
            it.kind == NearKind.TRACKER -> "rastreador com o dono"
            it.weak -> it.kind.label + " · rede aberta ou antiga"
            else -> it.kind.label
        }
        return "$n. $icon ${it.name}" to "${fmt(it.meters)} · ${it.ring.label} · $what · ${if (it.wifi) "Wi-Fi" else "Bluetooth"}"
    }

    /** Pontos no radar: o mesmo desenho dos radares de Bluetooth e Wi-Fi, com a distância estimada. */
    fun blips(items: List<NearItem>, bearing: (String) -> Bearing? = { null }): List<RadarBlip> =
        items.take(RadarLogic.MAX_BLIPS).map { i ->
            val b = if (i.wifi) null else bearing(i.id)
            val m = b?.meters ?: i.meters
            RadarBlip(
                (0.30f + (m.coerceAtMost(15f) - 0.3f) / 14.7f * 0.67f).coerceIn(0.30f, 0.97f), RadarLogic.seed(i.id),
                if (i.suspect) 2 else if (i.kind == NearKind.TRACKER || i.weak) 1 else 0, b?.azimuth,
            )
        }

    /** O primeiro aparelho Bluetooth bom para "localizar andando": o suspeito; senão o mais perto que não é seu. */
    fun walkTarget(items: List<NearItem>): NearItem? =
        items.firstOrNull { !it.wifi && it.suspect } ?: items.filter { !it.wifi && !it.mine && it.rssi > RadarLogic.NO_RSSI }.minByOrNull { it.meters }
}
