package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.weather.Place
import com.coffeelabs.monitor.weather.WeatherClient
import com.coffeelabs.monitor.weather.WeatherReport
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/** O que o Hélio usa para responder sobre o clima. */
class WeatherAccess(
    val city: Place?,
    val setCity: (Place) -> Unit,
    val find: (String) -> Place?,
    val report: (Place) -> WeatherReport,
)

/**
 * Clima: "como está o clima?", "vai chover amanhã?", "clima em Curitiba",
 * "minha cidade é Campinas". Usa internet só nessa hora.
 */
object WeatherSkill {

    const val TOPIC = "Como está o clima?"

    private val cityAfter = Regex("\\b(?:em|no|na|para|pra|de)\\s+([a-z][a-z .'-]{1,40})$")
    private val setCityRx = Regex("(?:minha cidade (?:e|eh)|moro em|estou em|to em|mude a cidade para|mudar cidade para|troque a cidade para)\\s+([a-z][a-z .'-]{1,40})$")

    fun matches(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        if (has("tempo de tela", "tempo de uso", "tempo de bateria", "quanto tempo")) return false
        return has("clima", "previsao", "chover", "chuva", "chovendo", "guarda-chuva", "guarda chuva", "umidade", "ventando", "protetor solar", "indice uv") ||
            setCityRx.containsMatchIn(q) ||
            (has("tempo") && has("hoje", "amanha", "agora", "la fora", "como esta o tempo", "como ta o tempo", "semana", "fim de semana")) ||
            (has("temperatura", "frio", "calor", "quente", "graus") && has("la fora", "na rua", "na cidade", "vai fazer", "esta fazendo", "ta fazendo", "amanha", " em "))
    }

    /** Resposta curta logo depois de o Hélio perguntar a cidade. */
    fun isCityReply(raw: String, lastTopic: String?, a: WeatherAccess): Boolean =
        lastTopic == TOPIC && a.city == null && raw.trim().length in 2..40 &&
            raw.trim().lowercase() !in setOf("ok", "nao", "não", "sim", "obrigado", "valeu", "tudo bem", "deixa", "esquece") && raw.trim().split(" ").size <= 4 && !raw.contains("?")

    fun answer(q: String, raw: String, a: WeatherAccess, cityOnly: Boolean = false): Reply {
        val named = when {
            cityOnly -> raw.trim()
            else -> setCityRx.find(q)?.groupValues?.get(1) ?: cityAfter.find(stripTime(q))?.groupValues?.get(1)
                ?.takeUnless { it.trim() in setOf("hoje", "amanha", "agora", "casa", "rua", "semana", "fim de semana", "minha cidade", "aqui", "cidade", "la fora") }
        }?.trim()
        val saving = cityOnly || setCityRx.containsMatchIn(q)

        val place = if (named != null) {
            a.find(named) ?: return Reply("Não achei a cidade \"$named\". Tente com o nome completo, por exemplo \"clima em São José dos Campos\".")
        } else {
            a.city ?: return Reply("De qual cidade? Me diga o nome (por exemplo \"São Paulo\") e eu guardo para as próximas vezes.")
        }
        if (saving || a.city == null) a.setCity(place)

        val r = a.report(place)
        val where = place.name + (place.region?.let { " ($it)" } ?: "")
        val (icon, sky) = WeatherClient.describe(r.code, r.isDay)
        val today = r.days.getOrNull(0)
        val tomorrow = r.days.getOrNull(1)
        fun has(vararg w: String) = w.any { it in q }

        val focus = if (has("amanha")) tomorrow else today
        val lead = when {
            has("amanha") && tomorrow != null -> {
                val (i, s) = WeatherClient.describe(tomorrow.code)
                "Amanhã em $where: $i $s, de ${t(tomorrow.min)} a ${t(tomorrow.max)}, chance de chuva de ${tomorrow.rainChance}%."
            }
            else -> "Agora em $where: $icon ${t(r.temp)}, $sky. Sensação de ${t(r.feels)}, umidade ${r.humidity}% e vento de ${r.wind.roundToInt()} km/h."
        }
        val tips = buildList {
            if (focus != null) {
                if (focus.rainChance >= 60) add("☂️ Leve guarda-chuva: chance de chuva alta (${focus.rainChance}%).")
                else if (has("chuva", "chover", "guarda") && focus.rainChance < 30) add("Pouca chance de chuva (${focus.rainChance}%).")
                if (focus.uv >= 8) add("🧴 Sol forte (UV ${focus.uv.roundToInt()}): use protetor.")
                if (focus.max >= 33) add("🥵 Dia quente: beba água e evite deixar o celular no sol.")
                if (focus.min <= 10) add("🧥 Vai esfriar: leve um casaco.")
            }
        }.joinToString(" ")
        val saved = if (saving) " Guardei $where como sua cidade." else ""
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val label = SimpleDateFormat("EEE dd", Locale("pt", "BR"))
        val rows = r.days.mapIndexed { i, d ->
            val name = when (i) {
                0 -> "Hoje"
                1 -> "Amanhã"
                else -> runCatching { label.format(dayFmt.parse(d.date)!!).replaceFirstChar { it.uppercase() } }.getOrDefault(d.date)
            }
            val (di, ds) = WeatherClient.describe(d.code)
            "$di $name · $ds" to "${t(d.min)} / ${t(d.max)} · ☂️ ${d.rainChance}%"
        }
        return Reply(
            listOf(lead, tips).filter { it.isNotBlank() }.joinToString(" ") + saved,
            ChatCard("Previsão · $where", rows, if (focus != null && focus.rainChance >= 60) Tone.BAD else Tone.NEUTRAL),
        )
    }

    /** Tira "hoje", "amanhã", "agora"... do fim para sobrar só a cidade. */
    private fun stripTime(q: String): String {
        var x = q.trimEnd('?', '!', '.', ' ')
        val tail = Regex("\\s+(?:hoje|amanha|agora|de manha|a tarde|a noite|essa semana|esta semana|nesta semana|no fim de semana|neste fim de semana)$")
        while (tail.containsMatchIn(x)) x = x.replace(tail, "").trimEnd('?', '!', '.', ' ')
        return x
    }

    private fun t(v: Double) = "${v.roundToInt()} °C"
}
