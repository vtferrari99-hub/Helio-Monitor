package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Level

enum class CellTech(val label: String) { G2("2G"), G3("3G"), G4("4G"), G5("5G"), OTHER("?") }

/**
 * Uma torre que o modem enxerga. [serving] = a que está atendendo o celular agora.
 * [mccMnc] = país + operadora que a torre anuncia; [area] = área (LAC/TAC); [dbm] = sinal.
 * Nada disso sai do celular nem é guardado em arquivo.
 */
data class CellSeen(
    val tech: CellTech,
    val serving: Boolean,
    val mccMnc: String?,
    val area: Int?,
    val id: Long?,
    val dbm: Int?,
    val operator: String? = null,
)

/** O que o modem mostrou. [simMccMnc] = a operadora do seu chip; [roaming] = o Android diz que está em roaming. */
data class CellView(
    val allowed: Boolean,
    val hasSim: Boolean,
    val cells: List<CellSeen>,
    val simMccMnc: String? = null,
    val simName: String? = null,
    val roaming: Boolean = false,
    val airplane: Boolean = false,
)

/** Resultado do card de torres: [level] geral, os achados e as linhas do card. */
data class CellReport(val level: Level, val findings: List<DocCheck.Finding>, val rows: List<Pair<String, String>>, val serving: CellSeen?)

/**
 * Sinais de torre falsa (o golpe da "estação clonada", IMSI catcher). O celular comum não vê a cifra do rádio,
 * então são indícios, nunca prova: queda para 2G com 4G/5G por perto, torre de outra operadora sem roaming,
 * sinal forte demais sem nenhuma vizinha, e troca de área várias vezes em poucos minutos. Lógica pura.
 */
object CellLogic {
    /** Sinal forte demais para uma torre de verdade a céu aberto (dBm): 4G/5G pelo RSRP, 2G/3G pelo RSSI. */
    const val TOO_STRONG_LTE = -60
    const val TOO_STRONG_GSM = -51

    /** Quantas trocas de área em [AREA_MS] contam como esquisitas. */
    const val AREA_FLIPS = 3
    const val AREA_MS = 10 * 60_000L

    fun signal(c: CellSeen): String {
        val d = c.dbm ?: return "sinal não medido"
        val lte = c.tech == CellTech.G4 || c.tech == CellTech.G5
        val word = when {
            lte && d >= -85 -> "sinal forte"
            lte && d >= -100 -> "sinal bom"
            lte && d >= -110 -> "sinal fraco"
            lte -> "sinal muito fraco"
            d >= -70 -> "sinal forte"
            d >= -85 -> "sinal bom"
            d >= -100 -> "sinal fraco"
            else -> "sinal muito fraco"
        }
        return "$word ($d dBm)"
    }

    private fun tooStrong(c: CellSeen): Boolean {
        val d = c.dbm ?: return false
        return if (c.tech == CellTech.G4 || c.tech == CellTech.G5) d >= TOO_STRONG_LTE else d >= TOO_STRONG_GSM
    }

    /** [areaFlips] = quantas vezes a área da torre que atende mudou nos últimos [AREA_MS] (memória da sessão). */
    fun check(v: CellView, areaFlips: Int = 0): CellReport {
        val f = mutableListOf<DocCheck.Finding>()
        val rows = mutableListOf<Pair<String, String>>()
        if (v.airplane) return CellReport(Level.INFO, listOf(DocCheck.Finding(Level.INFO, "Modo avião ligado: sem torre para conferir.")), listOf("Torres" to "modo avião"), null)
        if (!v.hasSim) return CellReport(Level.INFO, listOf(DocCheck.Finding(Level.INFO, "Sem chip ativo: o celular não está falando com torre nenhuma.")), listOf("Torres" to "sem chip"), null)
        val serving = v.cells.firstOrNull { it.serving }
        val others = v.cells.filter { !it.serving }
        if (serving == null) {
            f += DocCheck.Finding(Level.INFO, "O modem não disse qual torre está atendendo agora. Tente de novo em alguns segundos.")
            rows += "Torre atual" to "o Android não informou"
        } else {
            val op = serving.operator ?: v.simName ?: "operadora"
            rows += "Torre atual" to "$op · ${serving.tech.label} · ${signal(serving)}"
            val modern = others.any { it.tech == CellTech.G4 || it.tech == CellTech.G5 }
            if (serving.tech == CellTech.G2 && modern) f += DocCheck.Finding(Level.WARN,
                "O celular está no 2G mesmo com torre 4G/5G por perto. É o truque clássico da torre falsa: o 2G não confere se a torre é de verdade. Desligue o 2G nas configurações.")
            else if (serving.tech == CellTech.G2) f += DocCheck.Finding(Level.INFO,
                "O celular está no 2G e não há 4G por perto: pode ser só área sem cobertura. O 2G não protege bem a conversa; se puder, desligue o 2G.")
            val sim = v.simMccMnc?.takeIf { it.length >= 5 }
            if (sim != null && serving.mccMnc != null && serving.mccMnc != sim && !v.roaming) {
                // no mesmo país as operadoras dividem antenas (comum no Brasil): só informa; de outro país sem roaming é alerta
                if (serving.mccMnc.take(3) == sim.take(3)) f += DocCheck.Finding(Level.INFO,
                    "A torre que atende é de outra operadora do país (${serving.mccMnc}; o seu chip é $sim). Operadoras dividem antenas, então isso costuma ser normal.")
                else f += DocCheck.Finding(Level.WARN, "A torre que atende diz ser de outro país (${serving.mccMnc}; o seu chip é $sim) e o celular não está em roaming.")
            }
            if (tooStrong(serving) && others.isEmpty()) f += DocCheck.Finding(Level.WARN,
                "Sinal forte demais (${serving.dbm} dBm) e nenhuma torre vizinha. Torre falsa costuma ficar perto e esconder as vizinhas. Pode ser só uma antena pequena (prédio, shopping).")
            if (serving.area == 0 || serving.area == Int.MAX_VALUE) f += DocCheck.Finding(Level.INFO, "A torre anuncia uma área inválida (${serving.area}). Costuma ser falha do modem; vale conferir de novo.")
        }
        if (areaFlips >= AREA_FLIPS) f += DocCheck.Finding(Level.WARN, "A área da torre mudou $areaFlips vezes em 10 minutos. Se você ficou parado, isso não é normal.")
        val byTech = others.groupBy { it.tech }.toSortedMap(compareBy { it.ordinal }).map { (t, l) -> "${t.label}: ${l.size}" }
        rows += "Torres vizinhas" to if (others.isEmpty()) "nenhuma informada" else "${others.size} (${byTech.joinToString(", ")})"
        val level = f.maxOfOrNull { it.level } ?: Level.GOOD
        rows += "Torre falsa" to when (level) {
            Level.WARN, Level.BAD -> "⚠️ indício (veja abaixo)"
            Level.INFO -> "nada claro"
            Level.GOOD -> "nenhum sinal ✓"
        }
        f.filter { it.level >= Level.INFO }.forEach { rows += (if (it.level >= Level.WARN) "⚠️" else "ℹ️") to it.text }
        rows += "O que eu não vejo" to "a cifra do rádio: o Android não mostra isso aos apps. Por isso são indícios, não prova."
        return CellReport(level, f, rows, serving)
    }

    /** Memória da sessão (só na RAM): quando a área da torre que atende mudou. */
    class AreaMemory {
        private val flips = ArrayDeque<Long>()
        private var last: Int? = null

        fun add(area: Int?, now: Long): Int {
            if (area != null && area != 0 && area != Int.MAX_VALUE) {
                if (last != null && last != area) flips.addLast(now)
                last = area
            }
            while (flips.isNotEmpty() && now - flips.first() > AREA_MS) flips.removeFirst()
            return flips.size
        }
    }
}
