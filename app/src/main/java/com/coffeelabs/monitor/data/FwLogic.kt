package com.coffeelabs.monitor.data

/** Um pacote de rede lido pelo firewall: só o cabeçalho (para onde ia), nunca o conteúdo. */
class FwPacket(
    val v6: Boolean,
    /** 6 = TCP, 17 = UDP; outros (ping etc.) não têm porta. */
    val proto: Int,
    val src: ByteArray,
    val srcPort: Int,
    val dst: ByteArray,
    val dstPort: Int,
    /** Nome do site, quando o pacote é a pergunta "qual o endereço de tal site?" (DNS). */
    val dnsName: String?,
)

/** Uma tentativa barrada: [label] tentou falar com [host] (nome do site, se deu para ler; senão o endereço). [count] = quantas vezes seguidas. */
data class FwHit(val time: Long, val pkg: String, val label: String, val host: String, val port: Int, val count: Int = 1)

/** Regras do firewall do Hélio. Lógica pura (sem Android). */
object FwLogic {
    const val TCP = 6
    const val UDP = 17

    /** Entre um aviso e outro do mesmo app (as tentativas do intervalo vão somadas no aviso seguinte). */
    const val NOTIFY_GAP_MS = 10 * 60_000L
    const val MAX_LOG = 200

    private fun u(b: Byte) = b.toInt() and 0xFF
    private fun u16(buf: ByteArray, off: Int) = (u(buf[off]) shl 8) or u(buf[off + 1])

    /** Lê o cabeçalho de um pacote IPv4 ou IPv6. null = não é um pacote que dê para entender. */
    fun parse(buf: ByteArray, len: Int): FwPacket? {
        if (len < 20 || len > buf.size) return null
        return when (u(buf[0]) shr 4) {
            4 -> {
                val ihl = (u(buf[0]) and 0x0F) * 4
                if (ihl < 20 || len < ihl) return null
                // pedaço do meio de um pacote partido: não traz as portas
                val fragment = (u16(buf, 6) and 0x1FFF) != 0
                transport(buf, len, false, u(buf[9]), buf.copyOfRange(12, 16), buf.copyOfRange(16, 20), if (fragment) -1 else ihl)
            }
            6 -> {
                if (len < 40) return null
                var next = u(buf[6])
                var off = 40
                // cabeçalhos extras do IPv6 (rota, opções, fragmento): pula até chegar no TCP/UDP
                var guard = 0
                while (next in setOf(0, 43, 44, 60) && guard++ < 6) {
                    if (off + 8 > len) return null
                    val size = if (next == 44) 8 else (u(buf[off + 1]) + 1) * 8
                    next = u(buf[off])
                    off += size
                }
                transport(buf, len, true, next, buf.copyOfRange(8, 24), buf.copyOfRange(24, 40), off)
            }
            else -> null
        }
    }

    private fun transport(buf: ByteArray, len: Int, v6: Boolean, proto: Int, src: ByteArray, dst: ByteArray, off: Int): FwPacket {
        if ((proto != TCP && proto != UDP) || off < 0 || off + 4 > len) return FwPacket(v6, proto, src, 0, dst, 0, null)
        val sport = u16(buf, off)
        val dport = u16(buf, off + 2)
        val name = if (proto == UDP && dport == 53) dnsName(buf, off + 8, len) else null
        return FwPacket(v6, proto, src, sport, dst, dport, name)
    }

    /** Nome perguntado num pacote DNS que começa em [off]. null se não der para ler com segurança. */
    fun dnsName(buf: ByteArray, off: Int, len: Int): String? {
        var p = off + 12 // 12 bytes de cabeçalho do DNS; depois vem o nome em pedaços "tamanho + letras"
        if (off < 0 || p >= len) return null
        val sb = StringBuilder()
        while (p < len) {
            val n = u(buf[p])
            if (n == 0) break
            if (n > 63 || p + 1 + n > len) return null // ponteiro ou pacote cortado
            if (sb.isNotEmpty()) sb.append('.')
            for (i in 1..n) {
                val c = u(buf[p + i]).toChar()
                if (!(c.isLetterOrDigit() || c == '-' || c == '_') || c.code > 127) return null
                sb.append(c.lowercaseChar())
            }
            p += n + 1
            if (sb.length > 253) return null
        }
        return sb.toString().takeIf { it.contains('.') }
    }

    /** Endereço em texto ("157.240.12.35" ou "2a03:2880:f10c:…"). */
    fun ip(b: ByteArray): String = when (b.size) {
        4 -> b.joinToString(".") { u(it).toString() }
        16 -> (0 until 8).joinToString(":") { Integer.toHexString(u16(b, it * 2)) }
        else -> "?"
    }

    /** Para onde o app tentou ir, em palavras: o nome do site quando deu para ler; senão o endereço. */
    fun target(p: FwPacket): String = p.dnsName ?: ip(p.dst)

    /** Junta a tentativa nova ao registro: repetição do mesmo app para o mesmo lugar só soma no contador. */
    fun addHit(log: List<FwHit>, hit: FwHit): List<FwHit> {
        val last = log.lastOrNull()
        val merged = if (last != null && last.pkg == hit.pkg && last.host == hit.host && last.port == hit.port)
            log.dropLast(1) + last.copy(time = hit.time, count = last.count + 1)
        else log + hit
        return merged.takeLast(MAX_LOG)
    }

    /** Já dá para avisar de novo deste app? (o primeiro aviso é na hora) */
    fun due(lastNotice: Long?, now: Long): Boolean = lastNotice == null || now - lastNotice >= NOTIFY_GAP_MS

    fun encode(h: FwHit): String = listOf(h.time, h.pkg, h.label.replace('|', ' ').replace('\n', ' '), h.host, h.port, h.count).joinToString("|")

    fun decode(line: String): FwHit? {
        val p = line.split('|')
        if (p.size != 6) return null
        return FwHit(p[0].toLongOrNull() ?: return null, p[1], p[2], p[3], p[4].toIntOrNull() ?: return null, p[5].toIntOrNull() ?: return null)
    }

    // ---------- "só em primeiro plano": internet só enquanto o app está na tela ----------

    /** Folga de cada app "só em primeiro plano" depois que ELE sai da tela (decisão do dono: 10 s por app). */
    const val BG_GRACE_MS = 10_000L

    /**
     * Apps que devem estar no portão agora: os bloqueados de vez, mais os "só em primeiro plano" que não estão na tela
     * e já passaram da folga. Sem hora de saída conhecida (o Hélio acabou de subir) conta como fora da tela há tempo: corta.
     */
    fun gate(blocked: Set<String>, bgOnly: Set<String>, foreground: String?, leftAt: Map<String, Long>, now: Long): Set<String> =
        blocked + bgOnly.filter { p -> p != foreground && (leftAt[p]?.let { now - it >= BG_GRACE_MS } ?: true) }

    /** Quanto falta (ms) para cortar cada app que saiu da tela há menos de 10 s. Cada um tem o próprio relógio. */
    fun countdown(bgOnly: Set<String>, foreground: String?, leftAt: Map<String, Long>, now: Long): Map<String, Long> =
        bgOnly.filter { it != foreground }.mapNotNull { p -> leftAt[p]?.let { t -> (t + BG_GRACE_MS - now).takeIf { it > 0 }?.let { p to it } } }.toMap()

    /**
     * Trocou o app na tela ([prev] → [next]; null = tela apagada ou nenhum app). Quem saiu ganha a hora da saída
     * (o relógio dele começa); quem voltou perde a dele (o relógio é cancelado e a internet volta).
     */
    fun onSwitch(prev: String?, next: String?, bgOnly: Set<String>, leftAt: Map<String, Long>, now: Long): Map<String, Long> {
        var m = leftAt
        if (prev != null && prev != next && prev in bgOnly) m = m + (prev to now)
        if (next != null && next in bgOnly) m = m - next
        return m
    }

    /** Tentativas barradas desde [since] dos apps "só em primeiro plano" (rótulo → vezes), da maior para a menor. */
    fun bgSummary(log: List<FwHit>, bgOnly: Set<String>, since: Long): List<Pair<String, Int>> =
        log.filter { it.pkg in bgOnly && it.time >= since }.groupBy { it.label }
            .map { (label, hits) -> label to hits.sumOf { it.count } }.sortedByDescending { it.second }

    /** Porta em palavras, para o aviso ficar legível. */
    fun portName(port: Int): String = when (port) {
        443 -> "site seguro"
        80 -> "site sem cadeado"
        53, 853 -> "busca de endereço"
        5228, 5229, 5230 -> "notificações do Google"
        0 -> ""
        else -> "porta $port"
    }
}
