package com.coffeelabs.monitor.data

/*
 * 1.75.0: "a minha rede é em malha?" (rede com vários pontos de acesso espalhados pela casa).
 * O Hélio não entra no roteador (nada de login nele); ele só ESCUTA o que os pontos
 * anunciam no ar, como o radar de redes. Daí sai:
 *  - quantos pontos (aparelhos) espalham o nome da sua rede, e em qual você está;
 *  - as faixas e o sinal de cada um;
 *  - se a rede troca você de ponto sozinha (802.11k, v e r) e se fala EasyMesh;
 *  - o que é perigoso: um ponto com o nome da sua rede e senha mais fraca, ou um ponto que não fala a "língua" dos
 *    outros (pode ser outro roteador imitando o nome), e pontos novos desde a última conferência.
 * Lógica pura (sem Android): testada em MeshLogicTest.
 */

/** Um rádio que anuncia o nome da rede (ScanResult), com o que ele diz que sabe fazer. */
data class MeshAp(
    val bssid: String,
    val ssid: String,
    val caps: String,
    val level: Int,
    val freq: Int,
    /** 802.11k: lista os pontos vizinhos para o celular trocar rápido. */
    val k: Boolean = false,
    /** 802.11v: o ponto pode sugerir ao celular ir para outro. */
    val v: Boolean = false,
    /** 802.11r: troca de ponto sem refazer a senha toda. */
    val r: Boolean = false,
    /** EasyMesh (Wi-Fi Alliance Multi-AP). */
    val easyMesh: Boolean = false,
)

/** Um ponto (aparelho): os rádios dele juntos. */
data class MeshNode(
    val key: String,
    val bssids: List<String>,
    val bands: List<String>,
    val level: Int,
    val sec: WifiSec,
    val current: Boolean,
    /** "kvr" + "m" (EasyMesh): o jeito de falar do ponto, para achar quem destoa. */
    val talk: String,
    /** Não estava na última conferência desta rede. */
    val new: Boolean = false,
)

data class MeshView(
    val ssid: String,
    val nodes: List<MeshNode>,
    val k: Boolean,
    val v: Boolean,
    val r: Boolean,
    val easyMesh: Boolean,
    /** Pontos com o nome da rede e senha mais fraca que a dos outros: possível clone. */
    val weaker: List<MeshNode>,
    /** Pontos que não falam como os outros (outra "língua" de malha): pode ser outro roteador com o mesmo nome. */
    val odd: List<MeshNode>,
) {
    val mesh: Boolean get() = nodes.size >= 2
    val roaming: Boolean get() = k || v || r
}

object MeshLogic {
    const val MAX_KNOWN = 16

    private val macRx = Regex("^[0-9a-f]{2}(:[0-9a-f]{2}){5}$")

    /** Os 6 bytes do endereço, ou null. */
    fun bytes(bssid: String): IntArray? {
        val b = bssid.trim().lowercase()
        if (!macRx.matches(b)) return null
        return b.split(':').map { it.toInt(16) }.toIntArray()
    }

    /**
     * A "chave" do aparelho: os rádios de um mesmo ponto saem de um bloco de 8 endereços seguidos, e alguns trocam
     * o primeiro byte (endereço "local"). Então: bytes 2 a 5 + o bloco de 8 do último byte.
     */
    fun unitKey(bssid: String): String? {
        val b = bytes(bssid) ?: return null
        return "%02x%02x%02x%02x-%02x".format(b[1], b[2], b[3], b[4], b[5] shr 3)
    }

    private fun family(s: WifiSec) = if (s == WifiSec.WPA3) WifiSec.WPA2 else s

    /** "kvr" + "m": o jeito de falar de um rádio. */
    fun talk(a: MeshAp): String = buildString {
        if (a.k) append('k'); if (a.v) append('v'); if (a.r) append('r'); if (a.easyMesh) append('m')
    }

    /**
     * Os pontos da rede [ssid] entre os rádios ouvidos. [currentBssid] = onde você está. [known] = chaves dos pontos da
     * última conferência (vazio = primeira vez: ninguém é "novo").
     */
    fun view(ssid: String, aps: List<MeshAp>, currentBssid: String?, known: Set<String> = emptySet()): MeshView? {
        val mine = aps.filter { it.ssid == ssid && unitKey(it.bssid) != null }
        if (mine.isEmpty()) return null
        val cur = currentBssid?.lowercase()
        val nodes = mine.groupBy { unitKey(it.bssid)!! }.map { (key, radios) ->
            MeshNode(
                key = key,
                bssids = radios.map { it.bssid.lowercase() }.distinct().sorted(),
                bands = radios.map { WifiRadarLogic.band(it.freq) }.filter { it.isNotEmpty() }.distinct().sortedBy { it.first() },
                level = radios.maxOf { it.level },
                sec = radios.map { WifiRadarLogic.security(it.caps) }.minBy { family(it).strength },
                current = cur != null && radios.any { it.bssid.equals(cur, true) },
                talk = radios.map { talk(it) }.maxBy { it.length },
                new = known.isNotEmpty() && key !in known,
            )
        }.sortedWith(compareByDescending<MeshNode> { it.current }.thenByDescending { it.level })
        val best = nodes.maxOf { family(it.sec).strength }
        val weaker = nodes.filter { family(it.sec).strength < best }
        // a "língua" da maioria: só vale quando 2 ou mais pontos falam igual e ela não é vazia
        val common = nodes.groupingBy { it.talk }.eachCount().filter { it.key.isNotEmpty() && it.value >= 2 }.maxByOrNull { it.value }?.key
        val odd = if (common == null) emptyList() else nodes.filter { it.talk != common && it !in weaker }
        return MeshView(
            ssid, nodes,
            k = mine.any { it.k }, v = mine.any { it.v }, r = mine.any { it.r }, easyMesh = mine.any { it.easyMesh },
            weaker = weaker, odd = odd,
        )
    }

    /** As chaves para guardar (as de antes + as de agora, no máximo [MAX_KNOWN]). */
    fun remember(known: Set<String>, v: MeshView): Set<String> = (known + v.nodes.map { it.key }).toList().takeLast(MAX_KNOWN).toSet()

    private fun signal(level: Int) = WifiRadarLogic.signal(level)

    /** Linhas do card: "Rede em malha", um ponto por linha (no máximo 6) e a troca de ponto. */
    fun rows(v: MeshView): List<Pair<String, String>> = buildList {
        add("Rede em malha" to if (v.mesh) "sim · ${v.nodes.size} pontos" else "não · 1 ponto só")
        v.nodes.take(6).forEachIndexed { i, n ->
            val tag = when {
                n in v.weaker -> " ⚠️ senha mais fraca"
                n in v.odd -> " ⚠️ fala diferente dos outros"
                n.new -> " · novo"
                else -> ""
            }
            add("Ponto ${i + 1}${if (n.current) " · você está aqui" else ""}" to "${n.bands.joinToString(" + ").ifEmpty { "—" }} · ${signal(n.level)}$tag")
        }
        if (v.nodes.size > 6) add("Mais pontos" to "+${v.nodes.size - 6}")
        if (v.mesh || v.roaming) add(
            "Troca de ponto sozinho" to if (v.roaming) "✓ " + listOfNotNull("11k".takeIf { v.k }, "11v".takeIf { v.v }, "11r".takeIf { v.r }).joinToString(" · ") + if (v.easyMesh) " · EasyMesh" else ""
            else "não anunciada",
        )
    }

    /** Riscos para a varredura do Wi-Fi: (texto, perigo?). Pontos novos sozinhos não são risco: só aparecem no card. */
    fun risks(v: MeshView): List<Pair<String, Boolean>> = buildList {
        if (v.weaker.isNotEmpty()) add("${plural(v.weaker.size, "ponto", "pontos")} com o nome \"${v.ssid}\" e senha mais fraca que os outros: pode ser uma rede clonada perto de você" to true)
        if (v.odd.isNotEmpty()) add("${plural(v.odd.size, "ponto", "pontos")} com o nome \"${v.ssid}\" não ${if (v.odd.size == 1) "fala" else "falam"} como os outros da malha: pode ser outro roteador usando o mesmo nome. Confira no app do roteador quantos pontos você tem" to false)
    }

    /** Frase curta para o começo da resposta ("rede em malha com 3 pontos; você está no 1"). */
    fun headline(v: MeshView): String =
        if (v.mesh) "\"${v.ssid}\" é uma rede em malha: ouço ${v.nodes.size} pontos" + (v.nodes.indexOfFirst { it.current }.takeIf { it >= 0 }?.let { ", você está no ${it + 1}" } ?: "") + "."
        else "\"${v.ssid}\" tem 1 ponto só por perto: não é malha (ou os outros pontos estão longe daqui)."

    private fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

    // ---------- leitura dos "elementos de informação" do anúncio (Android 11+) ----------

    /** 802.11k: o anúncio tem o elemento 70 (RM Enabled Capabilities). */
    fun hasK(ids: Collection<Int>) = 70 in ids

    /** 802.11r: elemento 54 (Mobility Domain). */
    fun hasR(ids: Collection<Int>) = 54 in ids

    /** 802.11v: elemento 127 (Extended Capabilities), bit 19 = BSS Transition. */
    fun hasV(extCaps: ByteArray?): Boolean = extCaps != null && extCaps.size > 2 && (extCaps[2].toInt() and 0x08) != 0

    /** EasyMesh: elemento 221 do fabricante Wi-Fi Alliance (50:6F:9A) do tipo 0x1B (Multi-AP). */
    fun isEasyMesh(vendor: ByteArray): Boolean =
        vendor.size >= 4 && (vendor[0].toInt() and 0xff) == 0x50 && (vendor[1].toInt() and 0xff) == 0x6f && (vendor[2].toInt() and 0xff) == 0x9a && (vendor[3].toInt() and 0xff) == 0x1b
}
