package com.coffeelabs.monitor.data

/** Uma rede ouvida na varredura (cada ponto de acesso é uma linha; a mesma rede pode ter vários). */
data class WifiSeen(val ssid: String, val bssid: String, val caps: String, val level: Int, val freq: Int)

enum class WifiSec(val label: String, val strength: Int) {
    OPEN("aberta, sem senha", 0),
    WEP("WEP (quebrável em minutos)", 1),
    WPA("WPA antiga", 2),
    OWE("aberta com cifra", 3),
    WPA2("WPA2", 4),
    ENTERPRISE("empresarial", 4),
    WPA3("WPA3", 5),
}

/**
 * Uma rede no radar, já somando os pontos de acesso de mesmo nome. [level] = sinal mais forte entre eles.
 * [twin] = mesmo nome de uma rede protegida, mas mais fraca na segurança: jeito clássico de rede clonada.
 */
data class WifiSpot(
    val ssid: String,
    val sec: WifiSec,
    val level: Int,
    val points: Int,
    val bands: List<String>,
    val current: Boolean = false,
    val twin: Boolean = false,
    /** A rede clonada imita a rede em que você está agora. */
    val twinOfCurrent: Boolean = false,
) {
    val weak: Boolean get() = sec == WifiSec.OPEN || sec == WifiSec.WEP || sec == WifiSec.WPA
}

data class WifiRadarView(
    val wifiOn: Boolean,
    /** Localização precisa liberada (o Android exige para listar as redes). */
    val allowed: Boolean,
    val locationOn: Boolean,
    val spots: List<WifiSpot>,
    val hidden: Int = 0,
)

/** Regras do radar de redes Wi-Fi. Lógica pura (sem Android). */
object WifiRadarLogic {
    /** Segurança da rede pelo que o ponto de acesso anuncia (ex.: "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"). */
    fun security(caps: String): WifiSec {
        val c = caps.uppercase()
        return when {
            "WEP" in c -> WifiSec.WEP
            "EAP" in c -> WifiSec.ENTERPRISE
            "SAE" in c -> WifiSec.WPA3
            // "aberta com cifra" também vem marcada como RSN: confere antes do WPA2
            "OWE" in c -> WifiSec.OWE
            "RSN" in c || "WPA2" in c -> WifiSec.WPA2
            "WPA" in c -> WifiSec.WPA
            else -> WifiSec.OPEN
        }
    }

    fun band(freq: Int): String = when {
        freq in 2400..2500 -> "2,4 GHz"
        freq in 4900..5899 -> "5 GHz"
        freq in 5925..7125 -> "6 GHz"
        else -> ""
    }

    fun signal(level: Int): String = when {
        level >= -55 -> "sinal forte"
        level >= -70 -> "sinal bom"
        level >= -82 -> "sinal fraco"
        else -> "sinal muito fraco"
    }

    // WPA2 e WPA3 convivem na mesma rede (modo de transição): não é sinal de clone
    private fun family(s: WifiSec) = if (s == WifiSec.WPA3) WifiSec.WPA2 else s

    /**
     * Junta os pontos de acesso por nome e segurança. Rede com o mesmo nome de outra mais protegida vira [WifiSpot.twin].
     * [currentBssid] = ponto de acesso em que você está conectado. Redes sem nome (ocultas) são só contadas, em [hidden].
     */
    fun spots(seen: List<WifiSeen>, currentBssid: String?): Pair<List<WifiSpot>, Int> {
        val named = seen.filter { it.ssid.isNotBlank() }
        val hidden = seen.count { it.ssid.isBlank() }
        val cur = named.firstOrNull { currentBssid != null && it.bssid.equals(currentBssid, true) }
        val out = named.groupBy { it.ssid }.flatMap { (ssid, list) ->
            val bySec = list.groupBy { family(security(it.caps)) }
            val best = bySec.keys.maxOf { it.strength }
            bySec.map { (fam, nets) ->
                // dentro da família fica o rótulo mais forte visto (WPA3 quando algum ponto oferece)
                val sec = nets.map { security(it.caps) }.maxBy { it.strength }
                val twin = bySec.size > 1 && fam.strength < best && fam.strength <= WifiSec.WPA.strength
                WifiSpot(
                    ssid, sec, nets.maxOf { it.level }, nets.map { it.bssid.lowercase() }.distinct().size,
                    nets.map { band(it.freq) }.filter { it.isNotEmpty() }.distinct().sorted(),
                    current = cur != null && cur.ssid == ssid && family(security(cur.caps)) == fam,
                    twin = twin, twinOfCurrent = twin && cur?.ssid == ssid,
                )
            }
        }
        return order(out) to hidden
    }

    /** Clonadas primeiro; depois as fracas (aberta, WEP, WPA antiga); depois do sinal mais forte para o mais fraco. */
    fun order(l: List<WifiSpot>): List<WifiSpot> =
        l.sortedWith(compareByDescending<WifiSpot> { it.twinOfCurrent }.thenByDescending { it.twin }.thenByDescending { it.weak }.thenByDescending { it.level }.thenBy { it.ssid })

    /** Pontos no radar: sinal forte perto do Hélio. Vermelho = clonada; com anel = aberta ou fraca. */
    fun blips(spots: List<WifiSpot>): List<RadarBlip> =
        order(spots).take(RadarLogic.MAX_BLIPS).map { RadarBlip(RadarLogic.ring(it.level), RadarLogic.seed(it.ssid + it.sec.name), if (it.twin) 2 else if (it.weak) 1 else 0) }
}
