package com.coffeelabs.monitor.data

/**
 * Uma tentativa no Bluetooth que a guarda anotou: aparelho não pareado que abriu conexão,
 * pedido de pareamento, pareamento concluído ou pareamento que não se completou.
 */
data class BtAttempt(val addr: String, val name: String, val type: String, val kind: Kind, val at: Long) {
    enum class Kind(val label: String) {
        CONNECT_UNPAIRED("conectou sem estar pareado"),
        PAIR_ASK("pediu pareamento"),
        PAIR_DONE("pareou"),
        PAIR_FAIL("pareamento não se completou"),
    }
}

/**
 * Um rastreador visto pela guarda em segundo plano. [places] = lugares diferentes em que ele apareceu
 * (só um código curto de cada rede; o nome da rede não é guardado). [rssi] = sinal da última vez.
 */
data class GuardSight(val addr: String, val kind: Tracker, val first: Long, val last: Long, val count: Int, val places: Set<String>, val rssi: Int)

/** O que o celular está mostrando para fora agora. null = o Android não deixou ler. */
data class DiscreetState(
    val btOn: Boolean?,
    /** Bluetooth aberto para qualquer aparelho ver e pedir pareamento. */
    val btVisible: Boolean?,
    /** Nome que o celular anuncia (Bluetooth, roteador, compartilhamento). */
    val name: String?,
    val nfcOn: Boolean?,
    /** Roteador do celular (compartilhar a internet). */
    val hotspotOn: Boolean?,
    val wifiOn: Boolean?,
    /** O celular procura redes mesmo com o Wi-Fi desligado. */
    val wifiScanAlways: Boolean?,
)

/** Um ponto do modo discreto. [level]: 0 = fechado, 1 = atenção, 2 = exposto, -1 = não deu para ler. */
data class Exposure(val id: String, val title: String, val level: Int, val detail: String)

/** Regras da guarda de rede/Bluetooth e do modo discreto. Lógica pura (sem Android). */
object GuardLogic {

    // ---------- DNS da rede ----------

    /** Só endereços IPv4 (os IPv6 mudam sozinhos com a operadora e dariam alarme falso). */
    fun ipv4(list: Collection<String>): List<String> =
        list.map { it.trim() }.filter { Regex("\\d{1,3}(?:\\.\\d{1,3}){3}").matches(it) }.distinct().sorted()

    /**
     * O DNS desta rede mudou? Só conta quando havia DNS guardado, há DNS agora e NENHUM dos de agora é dos de antes
     * (roteador que só troca a ordem ou acrescenta um reserva não é mudança).
     */
    fun dnsChanged(old: Collection<String>, now: Collection<String>): Boolean {
        val a = ipv4(old).toSet()
        val b = ipv4(now).toSet()
        return a.isNotEmpty() && b.isNotEmpty() && a.intersect(b).isEmpty()
    }

    /** Por quanto tempo a troca de DNS continua aparecendo na conferência do Wi-Fi. */
    const val DNS_NOTE_MS = 24 * 3_600_000L

    // ---------- tentativas no Bluetooth ----------

    private const val ATTEMPT_KEEP_MS = 7 * 24 * 3_600_000L
    private const val MAX_ATTEMPTS = 40
    /** O mesmo aparelho repetindo a mesma coisa em menos de 2 min é uma tentativa só. */
    private const val SAME_MS = 2 * 60_000L

    /** Junta a tentativa nova à lista (mais recente primeiro), sem repetir e sem guardar além de 7 dias. */
    fun addAttempt(old: List<BtAttempt>, a: BtAttempt): List<BtAttempt> {
        val fresh = old.filter { a.at - it.at < ATTEMPT_KEEP_MS }
        if (fresh.any { it.addr == a.addr && it.kind == a.kind && a.at - it.at < SAME_MS }) return fresh
        return (listOf(a) + fresh).sortedByDescending { it.at }.take(MAX_ATTEMPTS)
    }

    fun recentAttempts(list: List<BtAttempt>, now: Long): List<BtAttempt> = list.filter { now - it.at < ATTEMPT_KEEP_MS }.sortedByDescending { it.at }

    private fun safe(s: String) = s.replace('|', ' ').replace('\n', ' ').trim()

    fun encodeAttempt(a: BtAttempt): String = "${a.addr}|${a.kind.name}|${a.at}|${safe(a.type)}|${safe(a.name)}"

    fun decodeAttempt(line: String): BtAttempt? {
        val p = line.split('|', limit = 5)
        if (p.size != 5) return null
        val kind = BtAttempt.Kind.entries.firstOrNull { it.name == p[1] } ?: return null
        return BtAttempt(p[0], p[4], p[3], kind, p[2].toLongOrNull() ?: return null)
    }

    /** "há 5 min", "há 3 h", "há 2 dias". */
    fun ago(at: Long, now: Long): String {
        val min = ((now - at) / 60_000L).coerceAtLeast(0)
        return when {
            min < 1 -> "agora"
            min < 60 -> "há $min min"
            min < 48 * 60 -> "há ${min / 60} h"
            else -> "há ${min / (24 * 60)} dias"
        }
    }

    // ---------- guarda de rastreadores (radar em segundo plano) ----------

    private const val SIGHT_KEEP_MS = 48 * 3_600_000L
    private const val MAX_SIGHTS = 100
    /** Para virar aviso: 3 conferências ou mais, ao longo de 20 minutos ou mais, em 2 lugares ou mais, e perto de você agora. */
    const val FOLLOW_SCANS = 3
    const val FOLLOW_MS = 20 * 60_000L
    const val FOLLOW_PLACES = 2
    /** Depois de avisar de um rastreador, só repete o aviso dele passado esse tempo. */
    const val WARN_AGAIN_MS = 3 * 3_600_000L

    /** Código curto do lugar: não guarda o nome da rede, só um número que muda quando a rede muda. Fora do Wi-Fi: "movel". */
    fun placeKey(network: String?): String {
        val n = network?.trim().orEmpty()
        if (n.isEmpty()) return "movel"
        return "w" + (n.hashCode().toLong() and 0xFFFFFFL).toString(16)
    }

    /** Junta a conferência de agora (em [place]) com as anteriores. Só rastreador para conferir entra. */
    fun mergeSights(old: List<GuardSight>, hits: List<RadarHit>, place: String, now: Long): List<GuardSight> {
        val map = old.filter { now - it.last < SIGHT_KEEP_MS }.associateBy { it.addr }.toMutableMap()
        hits.filter { it.suspect }.distinctBy { it.addr }.forEach { h ->
            val s = map[h.addr]
            map[h.addr] = if (s == null) GuardSight(h.addr, h.tracker!!, now, now, 1, setOf(place), h.rssi)
            else s.copy(last = now, count = s.count + 1, places = (s.places + place).toList().takeLast(6).toSet(), rssi = h.rssi)
        }
        return map.values.sortedByDescending { it.last }.take(MAX_SIGHTS)
    }

    /**
     * Dos rastreadores ouvidos agora, quais continuam com você: vistos várias vezes, por bastante tempo,
     * em mais de um lugar (ficar parado ao lado do rastreador de um vizinho não conta) e com sinal de quem está junto.
     */
    fun followers(sights: List<GuardSight>, hits: List<RadarHit>): List<Pair<RadarHit, GuardSight>> {
        val by = sights.associateBy { it.addr }
        return hits.filter { it.suspect && RadarLogic.close(it.rssi) }.mapNotNull { h ->
            val s = by[h.addr] ?: return@mapNotNull null
            if (s.count >= FOLLOW_SCANS && s.last - s.first >= FOLLOW_MS && s.places.size >= FOLLOW_PLACES) h to s else null
        }
    }

    fun encodeSight(s: GuardSight): String = "${s.addr}|${s.kind.name}|${s.first}|${s.last}|${s.count}|${s.rssi}|${s.places.joinToString(",")}"

    fun decodeSight(line: String): GuardSight? {
        val p = line.split('|')
        if (p.size != 7) return null
        val kind = Tracker.entries.firstOrNull { it.name == p[1] } ?: return null
        return GuardSight(
            p[0], kind, p[2].toLongOrNull() ?: return null, p[3].toLongOrNull() ?: return null, p[4].toIntOrNull() ?: return null,
            p[6].split(',').filter { it.isNotBlank() }.toSet(), p[5].toIntOrNull() ?: return null,
        )
    }

    // ---------- modo discreto ----------

    private val genericName = Regex("^(?:galaxy|samsung|sm-|android|pixel|iphone|moto|motorola|redmi|xiaomi|poco|realme|oneplus|celular|phone|telefone|[a-z]{1,2}\\d{1,3})\\b")
    private val ownerHint = Regex("\\b(?:de|do|da)\\s+\\p{L}{2,}|\\p{L}{2,}['’]s\\b")

    /**
     * O nome do aparelho parece dizer de quem ele é? ("Galaxy S25 FE de Ana", "Ana's S25", "Celular do João").
     * Nome só de modelo ("Galaxy S25 FE") não revela.
     */
    fun nameReveals(name: String?): Boolean {
        val n = name?.trim()?.lowercase().orEmpty()
        if (n.isEmpty()) return false
        if (ownerHint.containsMatchIn(n)) return true
        return !genericName.containsMatchIn(n)
    }

    /** Os pontos do modo discreto, do mais exposto para o mais fechado. */
    fun exposures(s: DiscreetState): List<Exposure> = listOf(
        when (s.btOn) {
            true -> Exposure("bt", "Bluetooth", 2, "ligado: o celular responde a acessórios e pode ser notado por quem escaneia por perto")
            false -> Exposure("bt", "Bluetooth", 0, "desligado")
            null -> Exposure("bt", "Bluetooth", -1, "não deu para ler")
        },
        when {
            s.btOn == false -> Exposure("btvis", "Visível para parear", 0, "não (Bluetooth desligado)")
            s.btVisible == true -> Exposure("btvis", "Visível para parear", 2, "sim: qualquer aparelho pode ver e pedir pareamento (feche a tela do Bluetooth)")
            s.btVisible == false -> Exposure("btvis", "Visível para parear", 0, "não")
            else -> Exposure("btvis", "Visível para parear", -1, "não deu para ler (falta \"Dispositivos próximos\")")
        },
        s.name?.trim().orEmpty().take(40).let { nm ->
            when {
                nm.isEmpty() -> Exposure("name", "Nome do aparelho", -1, "não deu para ler")
                nameReveals(nm) -> Exposure("name", "Nome do aparelho", 1, "\"$nm\" pode dizer de quem é o celular; aparece no Bluetooth e no roteador")
                else -> Exposure("name", "Nome do aparelho", 0, "\"$nm\" (genérico)")
            }
        },
        when (s.nfcOn) {
            true -> Exposure("nfc", "NFC", 1, "ligado: responde a tags e maquininhas encostadas (poucos centímetros)")
            false -> Exposure("nfc", "NFC", 0, "desligado")
            null -> Exposure("nfc", "NFC", -1, "este celular não tem ou não deu para ler")
        },
        when (s.hotspotOn) {
            true -> Exposure("hotspot", "Roteador do celular", 2, "ligado: o celular anuncia uma rede Wi-Fi com o nome dele")
            false -> Exposure("hotspot", "Roteador do celular", 0, "desligado")
            null -> Exposure("hotspot", "Roteador do celular", -1, "não deu para ler")
        },
        when {
            s.wifiOn == true -> Exposure("wifi", "Wi-Fi", 1, "ligado: o celular procura redes conhecidas; o endereço aleatório por rede esconde quem você é")
            s.wifiOn == false && s.wifiScanAlways == true -> Exposure("wifi", "Wi-Fi", 1, "desligado, mas a \"Busca por Wi-Fi\" da localização continua procurando redes")
            s.wifiOn == false -> Exposure("wifi", "Wi-Fi", 0, "desligado")
            else -> Exposure("wifi", "Wi-Fi", -1, "não deu para ler")
        },
    ).sortedByDescending { it.level }

    /** Quantos pontos estão expostos (nível 2) e quantos pedem atenção (nível 1). */
    fun counts(list: List<Exposure>): Pair<Int, Int> = list.count { it.level == 2 } to list.count { it.level == 1 }

    /** O que o "ficar discreto" consegue desligar sozinho agora: Bluetooth e NFC, se estiverem ligados. */
    fun canCut(s: DiscreetState): List<String> = buildList {
        if (s.btOn != false) add("Bluetooth")
        if (s.nfcOn == true) add("NFC")
    }
}
