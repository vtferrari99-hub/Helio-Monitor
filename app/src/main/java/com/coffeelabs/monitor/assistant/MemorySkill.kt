package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.AlertRule
import com.coffeelabs.monitor.brain.Topic
import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.util.Fmt

/**
 * Skill do Hélio: memória e alertas personalizados.
 * "aprenda: senha do wifi = está atrás do roteador", "esqueça a senha do wifi",
 * "me avise se a RAM passar de 90%", "meus alertas", "apaga o alerta de RAM",
 * "o que você lembra?", "o que é cache?".
 */
object MemorySkill {

    // ---------- explicar temas da base de conhecimento ----------
    fun explain(t: Topic): Reply {
        val text = buildString {
            append(t.explain)
            if (t.normal.isNotBlank()) append("\n\nNormal: ").append(t.normal)
            if (t.attention.isNotBlank()) append("\n\nAtenção: ").append(t.attention)
        }
        return Reply(text, if (t.tips.isEmpty()) null else ChatCard("Dicas · ${t.title}", t.tips.map { it to "" }))
    }

    // ---------- ensinar e lembrar ----------
    private val teachRx = Regex("^(?:h[eé]lio,?\\s*)?aprend[ae]r?\\s*(?:que)?\\s*:?\\s*(.+?)\\s*(?:=|->| e igual a )\\s*(.+)$")
    private val whenRx = Regex("^(?:h[eé]lio,?\\s*)?quando eu (?:perguntar|falar|disser)\\s+(.+?),?\\s+(?:responda|responde|diga|fala)\\s+(.+)$")

    /** Usa o texto original (com acentos) para guardar a resposta como você escreveu. */
    fun teach(q: String, raw: String, mem: HelioMemory): Reply? {
        val m = teachRx.find(q) ?: whenRx.find(q) ?: return null
        // recorta do texto original as mesmas partes (posição aproximada pelo separador)
        val sepIdx = listOf("=", "->", " é igual a ", " e igual a ").map { raw.indexOf(it) }.filter { it > 0 }.minOrNull()
        val question: String
        val answer: String
        if (sepIdx != null) {
            question = raw.substring(0, sepIdx).replace(Regex("(?i)^\\s*(h[eé]lio,?\\s*)?aprend[ae]r?\\s*(que)?\\s*:?"), "").trim()
            answer = raw.substring(sepIdx).replaceFirst(Regex("^\\s*(=|->| é igual a | e igual a )"), "").trim()
        } else {
            question = m.groupValues[1]
            val r = Regex("(?i)(responda|responde|diga|fala)\\s+").find(raw)
            answer = if (r != null) raw.substring(r.range.last + 1).trim() else m.groupValues[2]
        }
        if (question.isBlank() || answer.isBlank()) return null
        mem.teach(question, answer)
        return Reply("Aprendi! Quando você perguntar \"$question\", eu respondo: \"$answer\".", null)
    }

    fun forget(q: String, mem: HelioMemory): Reply? {
        val m = Regex("^(?:h[eé]lio,?\\s*)?(?:esqueca|esquece|desaprenda)\\s+(?:o que voce aprendeu sobre\\s+|sobre\\s+)?(.+)$").find(q) ?: return null
        return if (mem.forget(m.groupValues[1])) Reply("Pronto, esqueci.") else Reply("Não achei nada parecido com isso no que você me ensinou.")
    }

    fun recall(q: String, mem: HelioMemory): Reply? = mem.recall(q)?.let { Reply(it.answer) }

    fun aboutMe(mem: HelioMemory, tempLimit: Int, chargeLimit: Int?): Reply {
        val rows = mutableListOf<Pair<String, String>>()
        rows += "Conversas comigo" to "${mem.interactions}"
        rows += "Desde" to Fmt.date(mem.since)
        mem.topTopics(3).forEachIndexed { i, t -> rows += (if (i == 0) "Você mais pergunta" else "Depois") to t }
        rows += "Coisas que você me ensinou" to "${mem.taught().size}"
        rows += "Alertas seus" to "${mem.rules().size + 1}"
        rows += "Limite de temperatura" to "$tempLimit °C"
        chargeLimit?.let { rows += "Aviso de carga" to "$it%" }
        return Reply("Isto é o que eu guardo, só aqui no celular:", ChatCard("Minha memória", rows))
    }

    // ---------- alertas personalizados ----------
    fun isAlertRule(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        return has("avis", "alert", "notifi") && Regex("\\d").containsMatchIn(q) &&
            (Regex("\\bram\\b").containsMatchIn(q) || has("bateria", "espaco", "armazen", "memoria"))
    }

    fun alertRule(q: String, mem: HelioMemory): Reply {
        fun has(vararg w: String) = w.any { it in q }
        val n = Regex("(\\d+(?:[.,]\\d+)?)").find(q)?.value?.replace(',', '.')?.toDoubleOrNull()
            ?: return Reply("Me diga um número, por exemplo: \"me avise se a RAM passar de 90%\".")
        val rule = when {
            Regex("\\bram\\b").containsMatchIn(q) -> AlertRule("ram", ">", n.coerceIn(10.0, 99.0), "%")
            has("bateria") -> AlertRule("bateria", "<", n.coerceIn(1.0, 99.0), "%")
            has("gb", "giga") -> AlertRule("espaco", "<", n, " GB")
            else -> AlertRule("espaco", "<", n.coerceIn(1.0, 90.0), "%")
        }
        mem.addRule(rule)
        return Reply(
            "Combinado! Vou te avisar quando: ${rule.describe()}. Eu confiro a cada ~15 minutos, mesmo com o app fechado.",
            ChatCard("Alerta criado", listOf("Quando" to rule.describe(), "Como" to "notificação e aviso aqui"), Tone.GOOD),
        )
    }

    fun isListAlerts(q: String) = listOf("meus alertas", "quais alertas", "lista de alertas", "alertas ligados", "alertas ativos", "o que voce avisa").any { it in q }

    fun listAlerts(mem: HelioMemory, tempLimit: Int, chargeOn: Boolean, chargeLimit: Int): Reply {
        val rows = mutableListOf<Pair<String, String>>()
        mem.rules().forEach { rows += it.describe() to "seu" }
        rows += "Temperatura acima de $tempLimit °C" to "seu"
        if (chargeOn) rows += "Carga chegou em $chargeLimit%" to "seu"
        rows += "Bateria gastando rápido" to "sempre"
        rows += "Superaquecimento" to "sempre"
        rows += "Espaço abaixo de 10%" to "sempre"
        rows += "App novo ou permissão perigosa" to "sempre"
        rows += "Certificado, VPN, depuração USB" to "sempre"
        return Reply(
            "Estes são os alertas ligados. Para criar outro, diga por exemplo \"me avise se a bateria cair abaixo de 15%\". Para tirar, \"apaga o alerta de RAM\".",
            ChatCard("Alertas", rows),
        )
    }

    fun isRemoveAlert(q: String) = listOf("apaga", "apague", "remove", "remova", "tira", "tire", "desliga", "desligue", "cancela").any { it in q } && "alerta" in q

    fun removeAlert(q: String, mem: HelioMemory): Reply {
        val metric = when {
            Regex("\\bram\\b").containsMatchIn(q) -> "ram"
            "bateria" in q -> "bateria"
            "espaco" in q || "armazen" in q || "memoria" in q -> "espaco"
            "todos" in q -> null
            else -> return Reply("Qual alerta? Diga, por exemplo, \"apaga o alerta de RAM\". Para o de temperatura, mude o limite: \"me avise se passar de 45 °C\".")
        }
        val n = mem.removeRules(metric)
        return Reply(if (n == 0) "Não tinha alerta seu desse tipo." else "Pronto, tirei $n alerta(s).")
    }
}
