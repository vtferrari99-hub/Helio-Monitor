package com.coffeelabs.monitor.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Os lugares do chat Earth (2.5.0): países, cidades, estados do Brasil e regiões, com o nome em português, onde ficam e
 * o zoom que mostra cada um. A lista vem no app (Natural Earth, domínio público): nada é procurado na internet.
 */
class EarthPlaces(countries: List<Spot>, private val cities: List<Spot>) {

    enum class Kind { REGION, COUNTRY, CITY }

    data class Spot(val name: String, val lat: Double, val lon: Double, val zoom: Double, val kind: Kind, val country: String = "")

    private val byName = LinkedHashMap<String, Spot>()

    init { (REGIONS + countries + cities).forEach { byName.putIfAbsent(plain(it.name), it) } }

    val size: Int get() = byName.size
    fun names(): Set<String> = byName.keys

    /**
     * Acha o lugar falado ([said], sem acento). [loose] = aceita o começo do nome ("nova yo") e um errinho de digitação;
     * só vale quando a frase é claramente um pedido do mapa.
     */
    fun find(said: String, loose: Boolean): Spot? {
        var q = core(said)
        if (q.isEmpty()) return null
        q = ALIAS[q] ?: q
        byName[q]?.let { return it }
        if (!loose) return null
        if (q.length >= 4) byName.entries.firstOrNull { it.key.startsWith(q) }?.let { return it.value }
        if (q.length < 5) return null
        val max = if (q.length >= 8) 2 else 1
        var best: Spot? = null
        var bestD = max + 1
        for ((k, v) in byName) {
            if (abs(k.length - q.length) > max) continue
            val d = distance(q, k)
            if (d < bestD) { bestD = d; best = v }
        }
        return best
    }

    /** A cidade mais perto do centro da tela, se houver uma perto o bastante para este [zoom]. As grandes pesam mais de longe. */
    fun near(lat: Double, lon: Double, zoom: Double): Spot? {
        val c = cos(lat * PI / 180)
        var best: Spot? = null
        var bestD = Double.MAX_VALUE
        cities.forEachIndexed { i, s ->
            var dx = abs(s.lon - lon)
            if (dx > 180) dx = 360 - dx
            dx *= c
            val dy = s.lat - lat
            val d = sqrt(dx * dx + dy * dy) * (if (zoom > 7) 1.0 else 1 + minOf(1.5, i / 900.0))
            if (d < bestD) { bestD = d; best = s }
        }
        return best?.takeIf { bestD < maxOf(0.9, 9 / zoom) }
    }

    companion object {
        private val leadRx = Regex("^(?:(?:a|o|as|os|um|uma|de|do|da|no|na|em|ate|para|pra|pro|cidade de|pais) )+")
        private val tailRx = Regex(" (?:por favor|ai|agora|h[eé]lio|de perto|do alto|la)$")

        /** O pedido sem os enfeites: "o japao por favor" → "japao". */
        fun core(said: String): String = said.replace(leadRx, "").replace(tailRx, "").trim()

        /** Sem acento, minúsculas, só letras e números. */
        fun plain(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
                .replace(Regex("[^a-z0-9]+"), " ").trim()

        private fun distance(a: String, b: String): Int {
            var p = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val n = IntArray(b.length + 1)
                n[0] = i
                for (j in 1..b.length) n[j] = minOf(p[j] + 1, n[j - 1] + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                p = n
            }
            return p[b.length]
        }

        private val ALIAS = mapOf(
            "eua" to "estados unidos", "usa" to "estados unidos", "inglaterra" to "londres", "holanda" to "paises baixos",
            "sampa" to "sao paulo", "sp" to "sao paulo", "rio" to "rio de janeiro", "rj" to "rio de janeiro", "bh" to "belo horizonte",
            "bsb" to "brasilia", "nova iorque" to "nova york", "ny" to "nova york", "coreia" to "coreia do sul", "coreia sul" to "coreia do sul",
            "emirados" to "emirados arabes unidos", "antartica" to "antartida", "sahara" to "saara", "atlantico" to "oceano atlantico",
            "pacifico" to "oceano pacifico", "indico" to "oceano indico", "floripa" to "florianopolis", "poa" to "porto alegre", "zurich" to "zurique",
        )

        private fun r(n: String, lat: Double, lon: Double, z: Double) = Spot(n, lat, lon, z, Kind.REGION)
        private val REGIONS = listOf(
            r("África", 2.0, 20.0, 1.15), r("Europa", 50.0, 14.0, 2.4), r("América do Sul", -17.0, -60.0, 1.25), r("América do Norte", 45.0, -100.0, 1.2),
            r("América Central", 14.0, -86.0, 3.2), r("Ásia", 35.0, 95.0, 1.1), r("Oceania", -25.0, 140.0, 1.5), r("Antártida", -84.0, 0.0, 1.4),
            r("Polo Sul", -84.0, 0.0, 2.0), r("Polo Norte", 84.0, 0.0, 1.6), r("Amazônia", -5.0, -62.0, 2.8), r("Himalaia", 28.5, 85.0, 6.0),
            r("Everest", 27.99, 86.93, 14.0), r("Saara", 23.0, 10.0, 1.9), r("Andes", -20.0, -68.0, 2.4), r("Alpes", 46.3, 9.0, 9.0),
            r("Caribe", 17.0, -72.0, 3.0), r("Mediterrâneo", 38.0, 16.0, 2.8), r("Oceano Atlântico", 5.0, -30.0, 1.0), r("Oceano Pacífico", 0.0, -150.0, 1.0),
            r("Oceano Índico", -20.0, 80.0, 1.0), r("Pantanal", -17.8, -57.2, 8.0), r("Nordeste", -8.5, -39.5, 3.6), r("Sudeste", -20.5, -45.0, 4.4),
            r("Patagônia", -45.0, -70.0, 3.0), r("Galápagos", -0.6, -90.7, 12.0), r("Fernando de Noronha", -3.85, -32.42, 14.0), r("Ilhabela", -23.8, -45.35, 14.0),
            r("Canal de Suez", 30.6, 32.4, 12.0), r("Grande Barreira de Corais", -18.0, 147.3, 6.0), r("Escandinávia", 63.0, 16.0, 2.6), r("Oriente Médio", 28.0, 45.0, 2.4),
            r("Acre", -9.1, -70.5, 8.0), r("Alagoas", -9.6, -36.6, 13.0), r("Amapá", 1.4, -51.9, 9.0), r("Amazonas", -4.2, -64.7, 3.6), r("Bahia", -12.5, -41.7, 4.6),
            r("Ceará", -5.2, -39.5, 9.0), r("Espírito Santo", -19.6, -40.6, 12.0), r("Goiás", -15.9, -49.6, 6.5), r("Maranhão", -5.1, -45.3, 6.0),
            r("Mato Grosso", -12.9, -55.9, 4.0), r("Mato Grosso do Sul", -20.4, -54.8, 6.0), r("Minas Gerais", -18.5, -44.6, 4.8), r("Pará", -4.2, -52.8, 3.6),
            r("Paraíba", -7.1, -36.8, 12.0), r("Paraná", -24.6, -51.5, 7.5), r("Pernambuco", -8.4, -37.8, 8.0), r("Piauí", -7.6, -42.9, 5.5),
            r("Rio Grande do Norte", -5.8, -36.6, 12.0), r("Rio Grande do Sul", -29.8, -53.3, 6.0), r("Rondônia", -10.9, -63.0, 7.0), r("Roraima", 2.0, -61.4, 8.0),
            r("Santa Catarina", -27.2, -50.4, 9.0), r("Sergipe", -10.6, -37.4, 14.0), r("Tocantins", -10.2, -48.3, 5.5),
        )

        /** Lê a lista guardada: {"p": países [nome, lat, lon, zoom], "c": cidades [nome, lat, lon, zoom, país]}, das maiores para as menores. */
        fun parse(json: String): EarthPlaces {
            val o = JSONObject(json)
            fun spots(a: JSONArray, k: Kind) = (0 until a.length()).map { i ->
                val s = a.getJSONArray(i)
                Spot(s.getString(0), s.getDouble(1), s.getDouble(2), s.getDouble(3), k, s.optString(4))
            }
            return EarthPlaces(spots(o.getJSONArray("p"), Kind.COUNTRY), spots(o.getJSONArray("c"), Kind.CITY))
        }

        @Volatile private var kept: EarthPlaces? = null
        val now: EarthPlaces? get() = kept

        fun load(ctx: Context): EarthPlaces? = kept ?: runCatching {
            parse(ctx.applicationContext.assets.open("earth/lugares.json").use { it.readBytes().toString(Charsets.UTF_8) })
        }.getOrNull()?.also { kept = it }
    }
}
