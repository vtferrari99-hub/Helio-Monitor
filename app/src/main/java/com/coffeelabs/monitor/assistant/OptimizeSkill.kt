package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.optimize.DrainStatus
import com.coffeelabs.monitor.optimize.OptReport
import com.coffeelabs.monitor.util.Fmt

/** O que o Hélio pode ver e mudar no aviso de carga. */
class ChargeAccess(
    val enabled: Boolean,
    val limit: Int,
    val setLimit: (Int) -> Unit,
    val setEnabled: (Boolean) -> Unit,
)

/**
 * Skill do Hélio: otimização de bateria e memória.
 * "otimizar o celular", "por que a bateria está acabando rápido?",
 * "me avise em 85% na tomada", "desliga o aviso de carga".
 */
object OptimizeSkill {

    fun isCharge(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        return has("tomada", "carregador", "carga", "carregando", "carregar") &&
            (Regex("\\d{2,3}").containsMatchIn(q) || has("avis", "limite", "alerta", "desliga", "para de", "parar de", "saudavel"))
    }

    /** "quem mais está usando a bateria?", "qual app gasta mais bateria?", "que app está puxando a bateria?" */
    private val whoRx = Regex("\\b(?:quem|qual app|quais apps|que app|que apps|qual aplicativo|quais aplicativos|o que)\\b")
    private val useRx = Regex("\\b(?:usa|usam|usando|usou|gasta|gastam|gastando|gastou|consome|consomem|consumindo|consumiu|come|comem|comendo|comeu|puxa|puxando|drena|drenando|chupando|sugando|acaba|acabando)\\b")

    fun isWho(q: String): Boolean = "bateria" in q && whoRx.containsMatchIn(q) && useRx.containsMatchIn(q)

    fun isDrain(q: String): Boolean = isWho(q) || listOf(
        "gastando rapido", "descarregando rapido", "acabando rapido", "consumo anormal", "bateria rapido",
        "bateria esta acabando", "bateria ta acabando", "por que a bateria", "porque a bateria", "gastando muita bateria",
        "gasta muita bateria", "comendo bateria", "comendo a bateria", "quem gasta bateria", "quem esta gastando",
    ).any { it in q }

    fun isOptimize(q: String): Boolean = listOf(
        "otimiz", "acelerar", "deixar mais rapido", "deixa mais rapido", "turbinar", "melhorar o desempenho",
        "celular lento", "esta lento", "ta lento", "travando", "melhorar a bateria", "economizar bateria",
    ).any { it in q }

    fun charge(q: String, a: ChargeAccess): Reply {
        fun has(vararg w: String) = w.any { it in q }
        if (has("desliga", "para de", "parar de", "nao quero", "sem aviso")) {
            a.setEnabled(false)
            return Reply("Ok, desliguei o aviso de carga. Se quiser de volta, diga \"me avise em 80% na tomada\".")
        }
        val n = Regex("(\\d{2,3})").find(q)?.value?.toIntOrNull()
        if (n != null) {
            val v = n.coerceIn(50, 100)
            a.setLimit(v)
            val tip = if (v > 85) " Dica: até 80–85% a bateria envelhece mais devagar." else ""
            return Reply("Combinado! Quando estiver na tomada e chegar em $v%, eu te aviso para tirar.$tip", ChatCard("Carga saudável", listOf("Aviso em" to "$v%", "Calor na carga" to "aviso acima de 40 °C"), Tone.GOOD))
        }
        return Reply(
            if (a.enabled) "O aviso de carga está ligado: eu aviso em ${a.limit}% e se esquentar carregando. Para mudar, diga por exemplo \"me avise em 85%\"."
            else "O aviso de carga está desligado. Diga \"me avise em 80% na tomada\" para ligar.",
        )
    }

    fun drain(d: DrainStatus, hasUsage: Boolean): Reply {
        if (d.nowRate == null && d.normalRate == null) {
            return Reply("Ainda estou juntando histórico da bateria. Em algumas horas fora da tomada eu consigo dizer o que é normal para você.")
        }
        val rows = mutableListOf<Pair<String, String>>()
        d.nowRate?.let { rows += "Agora" to "${Fmt.dec(it)} %/h" }
        d.normalRate?.let { rows += "Seu normal" to "${Fmt.dec(it)} %/h" }
        d.suspects.forEach { s -> rows += s.label to listOfNotNull(
            if (s.foregroundMs > 0) "${Fmt.duration(s.foregroundMs)} na tela" else null,
            if (s.bytes > 0) "${Fmt.bytes(s.bytes)} de internet" else null,
        ).joinToString(" · ") }
        val actions = mutableListOf<ChatAction>()
        d.suspects.firstOrNull()?.let { actions += ChatAction("Restringir ${it.label}", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = it.packageName) }
        if (!hasUsage) actions += ChatAction("Liberar acesso ao uso", ChatAction.Kind.FIX, fix = FixAction.USAGE_ACCESS)
        // a conta exata por app só o Android tem: a tela dele fica sempre à mão
        actions += ChatAction("Uso de bateria por app", ChatAction.Kind.BATTERY_USAGE)
        val now = d.nowRate?.let { Fmt.dec(it) }
        val normal = d.normalRate?.let { Fmt.dec(it) }
        val whoLine = when {
            d.suspects.isNotEmpty() -> " Quem mais usou na última hora (tela e internet) está abaixo."
            !hasUsage -> " Para eu dizer quais apps, libere o acesso ao uso."
            else -> " Nenhum app se destacou na última hora."
        }
        if (!d.abnormal) {
            // acima do normal, mas sem chegar a ser anormal: diz isso, em vez de "normal" com números que não batem
            val head = if (d.elevated && now != null && normal != null) "Está gastando um pouco acima do seu normal ($now contra $normal %/h), mas nada fora do comum."
            else if (now != null) "O consumo está normal agora ($now %/h" + (normal?.let { "; seu normal é $it" } ?: "") + ")."
            else "O consumo está normal agora."
            return Reply(head + whoLine, ChatCard("Bateria", rows, if (d.elevated) Tone.NEUTRAL else Tone.GOOD), actions)
        }
        actions += ChatAction("Otimizar agora", ChatAction.Kind.TAB, tab = 4)
        val who = if (d.suspects.isEmpty()) "Não achei um culpado claro: pode ser sinal fraco, tela muito clara ou o celular quente."
        else "Os suspeitos da última hora estão abaixo. Em \"Restringir\", escolha Bateria → Restrito."
        return Reply("A bateria está caindo mais rápido que o normal. $who", ChatCard("Consumo fora do normal", rows, Tone.BAD), actions)
    }

    fun optimize(r: OptReport): Reply {
        val bad = r.steps.filter { !it.ok }
        val head = if (bad.isEmpty()) "Tudo otimizado! ${r.steps.size} de ${r.steps.size} itens ok."
        else "${r.okCount} de ${r.steps.size} itens ok. Dá para melhorar: ${bad.joinToString { it.title.lowercase() }}."
        return Reply(
            head,
            ChatCard("Otimização", r.steps.map { it.title to if (it.ok) "ok" else "melhorar" }, if (bad.isEmpty()) Tone.GOOD else Tone.NEUTRAL),
            listOf(ChatAction("Abrir Otimizar", ChatAction.Kind.TAB, tab = 4)),
        )
    }
}
