package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.util.Fmt
import java.util.Locale
import kotlin.math.abs

/**
 * Skill do Hélio: velocidade de descarga (e de carga) da bateria.
 * "consegue medir a velocidade de descarga?", "quanto gasta por segundo?",
 * "qual a corrente agora?", "quantos watts?", e o seguimento "por segundo" / "por minuto".
 */
object DischargeSkill {

    private val br = Locale("pt", "BR")
    private fun f(v: Double, d: Int) = String.format(br, "%.${d}f", v)

    private val timeWords = Regex("\\b(ultim[ao]s?|hoje|ontem|semana|mes|dias?|horas)\\b")

    fun matches(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        if (timeWords.containsMatchIn(q)) return false // "descarga nas últimas 6 horas" vira gráfico
        if (has("o que e", "o que significa", "explica")) return false // explicação vem da base de conhecimento
        return has(
            "velocidade de descarga", "velocidade da descarga", "taxa de descarga", "ritmo de descarga", "velocidade de carga",
            "corrente", "miliamper", "mah", "watts", "watt", "potencia", "quanto gasta por", "gasta por segundo", "gasta por minuto",
            "consumo por segundo", "consumo por minuto", "descarga por", "descarregando por", "quanto esta saindo", "quanto esta entrando",
        ) || (has("descarga") && has("medir", "mede", "velocidade", "quanto", "qual"))
    }

    /** "por segundo", "e por minuto?" logo depois de falar de bateria. */
    fun isFollowUp(q: String, lastTopic: String?): Boolean =
        lastTopic in setOf("Como está a bateria?", "Velocidade de descarga") &&
            Regex("^(e\\s+)?(por|em|no|na|a cada)\\s+(segundo|minuto|hora)s?\\s*\\??$").matches(q.trim())

    fun answer(q: String, c: AssistantContext): Reply {
        val b = c.live?.battery ?: return Reply("Ainda estou lendo a bateria. Tente de novo em um segundo.")
        val ma = b.currentMa
            ?: return Reply("Este aparelho não informa a corrente da bateria, então só consigo a média: ${c.drainPerHour?.let { "${Fmt.dec(it)} %/h" } ?: "ainda juntando histórico"}.")
        val cap = b.estimatedCapacityMah?.toDouble()
            ?: b.chargeCounterMah?.takeIf { b.level > 0 }?.let { it * 100.0 / b.level }
        val i = abs(ma).toDouble()
        val pctH = cap?.let { i / it * 100.0 }
        val measure = ChatAction("Medir 30 segundos", ChatAction.Kind.MEASURE)

        if (b.charging || ma > 0) {
            val rows = mutableListOf("Entrando agora" to "${ma.coerceAtLeast(0)} mA")
            b.powerW?.let { rows += "Potência" to "${f(it, 2)} W" }
            pctH?.let { rows += "Subindo" to "${f(it, 1)} %/h" }
            b.chargeTimeRemainingMs?.let { rows += "Cheia em" to Fmt.duration(it) }
            return Reply("Está carregando, então a bateria está ganhando carga, não perdendo. O quadro acompanha ao vivo, a cada segundo:", ChatCard("Velocidade de carga", rows, Tone.GOOD, live = ChatCard.LIVE_CHARGE), listOf(measure))
        }

        val unit = when {
            "segundo" in q -> "segundo"
            "minuto" in q -> "minuto"
            "hora" in q -> "hora"
            else -> null
        }
        val head = when (unit) {
            "segundo" -> "Agora está saindo ${f(i / 3600, 3)} mAh por segundo" + (pctH?.let { " (${f(it / 3600, 4)}% por segundo)" } ?: "") + "."
            "minuto" -> "Agora está saindo ${f(i / 60, 1)} mAh por minuto" + (pctH?.let { " (${f(it / 60, 2)}% por minuto)" } ?: "") + "."
            "hora" -> "Agora está saindo ${i.toInt()} mAh por hora" + (pctH?.let { " (${f(it, 1)}% por hora)" } ?: "") + "."
            else -> "Sim! Medindo agora: estão saindo ${i.toInt()} mA da bateria" + (pctH?.let { ", o que dá ${f(it, 1)}% por hora nesse ritmo" } ?: "") + "."
        }
        val rows = mutableListOf<Pair<String, String>>()
        rows += "Corrente agora" to "${i.toInt()} mA saindo"
        b.powerW?.let { rows += "Potência" to "${f(abs(it), 2)} W" }
        rows += "Por segundo" to (pctH?.let { "${f(it / 3600, 4)}% · " } ?: "") + "${f(i / 3600, 3)} mAh"
        rows += "Por minuto" to (pctH?.let { "${f(it / 60, 2)}% · " } ?: "") + "${f(i / 60, 1)} mAh"
        rows += "Por hora" to (pctH?.let { "${f(it, 1)}% · " } ?: "") + "${i.toInt()} mAh"
        c.drainPerHour?.let { rows += "Sua média (7 dias)" to "${f(it, 1)} %/h" }
        pctH?.takeIf { it > 0.1 }?.let { rows += "Acaba em (ritmo de agora)" to Fmt.duration((b.level / it * 3_600_000).toLong()) }
        c.drainPerHour?.takeIf { it > 0.1 }?.let { rows += "Acaba em (na média)" to Fmt.duration((b.level / it * 3_600_000).toLong()) }
        cap?.let { rows += "Capacidade estimada" to "${it.toInt()} mAh" }

        val note = " A corrente muda a cada segundo (tela, rede, apps); para uma medida mais justa, toque em Medir 30 segundos."
        return Reply(head + note, ChatCard("Velocidade de descarga", rows), listOf(measure))
    }
}
