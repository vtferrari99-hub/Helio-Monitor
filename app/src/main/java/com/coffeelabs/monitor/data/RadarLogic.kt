package com.coffeelabs.monitor.data

import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Rastreadores de localização que o radar reconhece pelo anúncio Bluetooth. [short] = nome curto para a lista. */
enum class Tracker(val short: String, val label: String) {
    APPLE("Rastreador Apple", "rastreador da rede Buscar da Apple (AirTag ou parecido)"),
    SAMSUNG("Galaxy SmartTag", "Galaxy SmartTag"),
    GOOGLE("Rastreador Google", "rastreador da rede Localizador do Google"),
    TILE("Tile", "rastreador Tile"),
    CHIPOLO("Chipolo", "rastreador Chipolo"),
    OTHER("Rastreador", "rastreador de localização"),
}

/** Um aparelho que o radar ouviu por perto. [rssi] = força do sinal em dBm (quanto mais perto de 0, mais perto de você). */
data class RadarHit(
    val addr: String,
    val name: String?,
    val rssi: Int,
    /** Fabricante que aparece no anúncio (Apple, Samsung...), quando dá para saber. */
    val maker: String? = null,
    val tracker: Tracker? = null,
    /** O rastreador diz que o dono está por perto (aí não é perseguição). null = ele não informa. */
    val nearOwner: Boolean? = null,
    /** Pareado com este celular ou confirmado por você ("o 2 é meu"). */
    val mine: Boolean = false,
) {
    /** Rastreador que não é seu e que não disse estar com o dono: é o que merece atenção. */
    val suspect: Boolean get() = tracker != null && !mine && nearOwner != true
}

/** Um rastreador visto em mais de uma varredura: [first] e [last] em milissegundos, [count] = em quantas varreduras apareceu. */
data class RadarSight(val addr: String, val kind: Tracker, val first: Long, val last: Long, val count: Int)

/** Resultado de uma varredura do radar. */
data class RadarView(
    val enabled: Boolean,
    /** Permissões "Dispositivos próximos" e localização (o Android exige as duas para ouvir os anúncios). */
    val allowed: Boolean,
    /** Localização do celular ligada (sem ela o Android entrega a varredura vazia). */
    val locationOn: Boolean,
    val hits: List<RadarHit>,
    /** Rastreadores que continuam com você: (aparelho, há quantos minutos). */
    val following: List<Pair<RadarHit, Int>> = emptyList(),
)

/**
 * Um ponto fixo no radar da tela. [r] = distância do centro (0..1 do raio), [seed] = posição em volta (0..1),
 * [level]: 0 = aparelho comum, 1 = rastreador seu ou com o dono por perto, 2 = rastreador para conferir.
 */
data class RadarBlip(
    val r: Float, val seed: Float, val level: Int,
    /** Direção medida (graus a partir do norte) pelo giro ou pela caça; null = o Bluetooth sozinho não sabe a direção. */
    val bearing: Float? = null,
)

/** Regras do radar Bluetooth. Lógica pura (sem Android). */
object RadarLogic {
    /** Quanto tempo os pontos ficam na tela depois da varredura. */
    const val KEEP_MS = 5 * 60_000L

    /** Quantos pontos cabem no radar sem virar bagunça. */
    const val MAX_BLIPS = 12

    private const val APPLE = 0x004C
    /** Número da Apple nos dados por fabricante (a rede Buscar usa o tipo 0x12 logo em seguida). */
    const val APPLE_ID = APPLE
    private const val UNWANTED = 0xFCB2 // padrão Apple + Google contra rastreamento indesejado
    private const val EDDYSTONE = 0xFEAA // a rede do Google usa este serviço com quadro 0x40/0x41
    private const val SMARTTAG = 0xFD5A
    private val TILE = setOf(0xFEED, 0xFEEC)
    private const val CHIPOLO = 0xFE33

    /** Serviços Bluetooth que só rastreador anuncia: é por eles que a guarda filtra a escuta em segundo plano. */
    val TRACKER_SERVICES: List<Int> = listOf(UNWANTED, SMARTTAG, EDDYSTONE, CHIPOLO) + TILE.sorted()

    private val makers = mapOf(
        0x004C to "Apple", 0x0075 to "Samsung", 0x00E0 to "Google", 0x0006 to "Microsoft",
        0x0087 to "Garmin", 0x012D to "Sony", 0x009E to "Bose", 0x038F to "Xiaomi",
    )

    /** Número curto (16 bits) de um serviço Bluetooth padrão; null se o serviço for de 128 bits próprio. */
    fun uuid16(u: UUID): Int? {
        val msb = u.mostSignificantBits
        if (u.leastSignificantBits != BASE_LSB || (msb ushr 48) != 0L || (msb and 0xFFFFFFFFL) != 0x1000L) return null
        return ((msb ushr 32) and 0xFFFF).toInt()
    }

    private val BASE_LSB = UUID.fromString("00000000-0000-1000-8000-00805f9b34fb").leastSignificantBits

    /**
     * É um rastreador? Lê só o que o aparelho anuncia para todo mundo (não conecta em nada).
     * [mfr] = dados por fabricante, [uuids] = serviços anunciados, [serviceData] = dados por serviço.
     * Devolve (tipo, dono por perto?).
     */
    fun classify(mfr: Map<Int, ByteArray>, uuids: Set<Int>, serviceData: Map<Int, ByteArray>): Pair<Tracker?, Boolean?> {
        fun has(id: Int) = id in uuids || id in serviceData
        // padrão novo: o próprio rastreador diz de que rede é e se o dono está por perto
        serviceData[UNWANTED]?.let { d ->
            val kind = when (d.getOrNull(0)?.toInt()) { 1 -> Tracker.APPLE; 2 -> Tracker.GOOGLE; else -> Tracker.OTHER }
            return kind to d.getOrNull(1)?.let { (it.toInt() and 1) == 1 }
        }
        // rede Buscar da Apple: tipo 0x12; tamanho 0x19 = longe do dono, 0x02 = dono por perto
        mfr[APPLE]?.let { d ->
            if (d.size >= 2 && d[0].toInt() == 0x12) return Tracker.APPLE to when (d[1].toInt() and 0xFF) { 0x19 -> false; 0x02 -> true; else -> null }
        }
        if (has(SMARTTAG)) return Tracker.SAMSUNG to null
        serviceData[EDDYSTONE]?.let { d ->
            when (d.getOrNull(0)?.toInt()) { 0x40 -> return Tracker.GOOGLE to null; 0x41 -> return Tracker.GOOGLE to false }
        }
        if (TILE.any { has(it) }) return Tracker.TILE to null
        if (has(CHIPOLO)) return Tracker.CHIPOLO to null
        return null to null
    }

    fun maker(mfr: Set<Int>): String? = mfr.firstNotNullOfOrNull { makers[it] }

    /** Nome para mostrar: o que o aparelho anuncia; senão o tipo de rastreador; senão a marca. */
    fun label(h: RadarHit): String =
        h.name?.trim()?.takeIf { it.isNotEmpty() }?.take(28) ?: h.tracker?.short ?: h.maker?.let { "Aparelho $it" } ?: "Aparelho sem nome"

    /** Sinal que o Android não conseguiu medir (ele devolve 127 nesses casos). */
    const val NO_RSSI = -127

    /** Leitura do Android → sinal de verdade, ou null quando ele não mediu (127) ou veio um valor impossível. */
    fun validRssi(raw: Int): Int? = raw.takeIf { it in -126..20 }

    /** Distância em palavras. O sinal varia com parede, bolso e corpo: é uma noção, não uma medida. */
    fun band(rssi: Int): String = when {
        rssi <= NO_RSSI -> "distância não medida"
        rssi >= -55 -> "bem perto"
        rssi >= -70 -> "perto"
        rssi >= -85 -> "a alguns metros"
        else -> "longe"
    }

    /** Sinal forte o bastante para estar com você (bolso, bolsa, mochila). */
    fun close(rssi: Int) = rssi >= -70 && rssi <= 20

    /** Para conferir primeiro; depois os outros rastreadores; depois do sinal mais forte para o mais fraco. */
    fun order(hits: List<RadarHit>): List<RadarHit> =
        hits.sortedWith(compareByDescending<RadarHit> { it.suspect }.thenByDescending { it.tracker != null }.thenByDescending { it.rssi }.thenBy { it.addr })

    // ---------- pontos na tela ----------

    /** Onde o ponto fica entre o centro e a borda do radar: sinal forte perto do Hélio, fraco na borda. */
    fun ring(rssi: Int): Float = (0.30f + (-45 - rssi) / 55f * 0.67f).coerceIn(0.30f, 0.97f)

    /** Posição em volta do Hélio: sempre a mesma para o mesmo aparelho (o Bluetooth não diz a direção). */
    fun seed(addr: String): Float = ((addr.hashCode().toLong() and 0xFFFFFFFFL) % 3600L) / 3600f

    fun blips(hits: List<RadarHit>, bearing: (String) -> Bearing? = { null }): List<RadarBlip> =
        order(hits).take(MAX_BLIPS).map { h ->
            val b = bearing(h.addr)
            // com a distância medida na caça, o ponto fica na distância de verdade (0,3 m no centro, 5 m na borda)
            val r = b?.meters?.let { m -> (0.30f + (m - 0.3f) / 4.7f * 0.67f).coerceIn(0.30f, 0.97f) } ?: ring(h.rssi)
            RadarBlip(r, seed(h.addr), if (h.suspect) 2 else if (h.tracker != null) 1 else 0, b?.azimuth)
        }

    /**
     * Ângulo (graus) do ponto: começa no [seed] e gira de 20 em 20 graus até caber na tela
     * ([w] x [h], com as margens), a [rPx] do centro ([ox], [oy]). Se não couber em lugar nenhum, fica no primeiro.
     */
    fun place(seed: Float, rPx: Float, ox: Float, oy: Float, w: Float, h: Float, side: Float, top: Float, bottom: Float): Float {
        val start = seed * 360f
        for (i in 0 until 18) {
            val deg = (start + i * 20f) % 360f
            val a = deg * PI.toFloat() / 180f
            val x = ox + rPx * cos(a)
            val y = oy + rPx * sin(a)
            if (x >= side && x <= w - side && y >= top && y <= h - bottom) return deg
        }
        return start
    }

    /** Brilho do ponto conforme o feixe passou por ele: 1 na hora, apagando até um terço de volta depois. */
    fun echo(beamDeg: Float, blipDeg: Float): Float {
        val since = (((beamDeg - blipDeg) % 360f) + 360f) % 360f
        return (1f - since / 120f).coerceIn(0f, 1f)
    }

    // ---------- "continua com você?" ----------

    private const val FORGET_MS = 48 * 3_600_000L
    private const val MAX_SIGHTS = 100
    /** Rastreador visto em 3 varreduras ou mais, espalhadas por 10 minutos ou mais: continua com você. */
    private const val FOLLOW_SCANS = 3
    private const val FOLLOW_MS = 10 * 60_000L

    /** Junta a varredura de agora com as anteriores. Só rastreadores para conferir entram; o resto não é guardado. */
    fun merge(old: List<RadarSight>, hits: List<RadarHit>, now: Long): List<RadarSight> {
        val map = old.filter { now - it.last < FORGET_MS }.associateBy { it.addr }.toMutableMap()
        hits.filter { it.suspect }.distinctBy { it.addr }.forEach { h ->
            val s = map[h.addr]
            map[h.addr] = if (s == null) RadarSight(h.addr, h.tracker!!, now, now, 1) else s.copy(last = now, count = s.count + 1)
        }
        return map.values.sortedByDescending { it.last }.take(MAX_SIGHTS)
    }

    /** Dos que estão aqui agora, quais continuam com você: (aparelho, há quantos minutos). */
    fun following(sights: List<RadarSight>, hits: List<RadarHit>): List<Pair<RadarHit, Int>> {
        val by = sights.associateBy { it.addr }
        return hits.filter { it.suspect }.mapNotNull { h ->
            val s = by[h.addr] ?: return@mapNotNull null
            if (s.count >= FOLLOW_SCANS && s.last - s.first >= FOLLOW_MS) h to ((s.last - s.first) / 60_000L).toInt() else null
        }
    }

    fun encode(s: RadarSight): String = "${s.addr}|${s.kind.name}|${s.first}|${s.last}|${s.count}"

    fun decode(line: String): RadarSight? {
        val p = line.split('|')
        if (p.size != 5) return null
        val kind = Tracker.entries.firstOrNull { it.name == p[1] } ?: return null
        return RadarSight(p[0], kind, p[2].toLongOrNull() ?: return null, p[3].toLongOrNull() ?: return null, p[4].toIntOrNull() ?: return null)
    }
}
