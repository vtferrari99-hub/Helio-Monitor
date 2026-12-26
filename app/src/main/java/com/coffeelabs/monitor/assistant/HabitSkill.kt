package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.optimize.RoutineBook

/** A rotina que o Hélio aprendeu (só contagens por hora) e o que fugiu dela. */
class HabitAccess(
    val book: () -> RoutineBook,
    val enabled: Boolean,
    val setEnabled: (Boolean) -> Unit,
    val reset: () -> Unit,
    val now: () -> Long = { System.currentTimeMillis() },
)

/**
 * "minha rotina", "algo fora da rotina?", "parar de aprender minha rotina", "esquecer minha rotina".
 * O Hélio mostra o que aprendeu do seu normal e o que fugiu dele. Ele observa só a hora, a tela e o total de internet.
 */
object HabitSkill {
    private val showRx = Regex("^(?:(?:qual|como) (?:e )?(?:a )?minha rotina|minha rotina|ver minha rotina|mostra(?:r)? minha rotina|o que (?:voce|vc) (?:sabe|aprendeu) (?:da|sobre a|sobre) minha rotina|rotina do celular)$")
    private val oddRx = Regex("^(?:tem |teve |viu |achou )?(?:algo|alguma coisa|nada) (?:de )?(?:fora d[ao] (?:minha )?rotina|fora do normal na rotina)$|^(?:o que )?(?:fugiu|saiu) da (?:minha )?rotina$|^fora da rotina$")
    private val stopRx = Regex("^(?:parar|pare|para) de (?:aprender|observar|vigiar) (?:a )?minha rotina$|^desligar (?:a )?rotina$")
    private val startRx = Regex("^(?:voltar|volte|volta) a (?:aprender|observar|vigiar) (?:a )?minha rotina$|^(?:aprender|aprenda|observar|observe) (?:a )?minha rotina$|^ligar (?:a )?rotina$")
    private val resetRx = Regex("^(confirmar )?(?:esquecer|esqueca|esquece|apagar|apaga|apague|zerar|zera|zere) (?:a )?minha rotina$")

    fun matches(q: String): Boolean = q.trim().let { t -> listOf(showRx, oddRx, stopRx, startRx, resetRx).any { it.matches(t) } }

    fun answer(q: String, a: HabitAccess): Reply {
        val t = q.trim()
        val now = a.now()
        if (stopRx.matches(t)) { a.setEnabled(false); return Reply("Fechou, parei de observar a rotina. O que eu já aprendi continua guardado; para apagar: \"esquecer minha rotina\".") }
        if (startRx.matches(t)) { a.setEnabled(true); return Reply("Combinado, voltei a observar: hora, tela ligada ou apagada e o total de internet. Nada de conteúdo, site ou app.") }
        resetRx.find(t)?.let { m ->
            if (m.groupValues[1].isEmpty()) return Reply(
                "Apagar tudo que eu aprendi da sua rotina? Eu recomeço do zero e fico 7 dias sem avisar de nada.",
                null, listOf(ChatAction("Sim, esquecer", ChatAction.Kind.ASK, danger = true, query = "confirmar esquecer minha rotina")),
            )
            a.reset()
            return Reply("Pronto, esqueci a rotina. Recomeço a aprender agora.")
        }
        val b = a.book()
        val off = if (a.enabled) "" else " (Estou com a observação desligada: \"voltar a aprender minha rotina\".)"
        if (oddRx.matches(t)) {
            if (!b.ready(now)) return Reply(learning(b, now) + off)
            if (b.odd.isEmpty()) return Reply("Nada fugiu da sua rotina até agora. ✓$off")
            val rows = b.odd.take(8).map { o ->
                (when (o.kind) { "trafego" -> "Internet alta, tela apagada"; else -> "Em uso numa hora rara" } + " · ${o.hour}h") to
                    (ago(o.ts, now) + if (o.kind == "trafego") " · ${o.mb.toInt()} MB" else "")
            }
            return Reply(
                "O que fugiu da rotina, do mais novo para o mais antigo. \"Em uso numa hora rara\" costuma ser você acordado; o que merece atenção é internet alta com a tela apagada que você não reconhece.$off",
                ChatCard("Fora da rotina", rows, if (b.odd.any { it.kind == "trafego" && now - it.ts < 24 * 3600_000L }) Tone.BAD else Tone.NEUTRAL),
            )
        }
        if (b.samples() < 8) return Reply(learning(b, now) + off)
        val night = b.usualMb(3, false)
        val rows = buildList {
            add("Em uso (dias úteis)" to RoutineBook.ranges(b.activeHours(false)))
            add("Em uso (fim de semana)" to RoutineBook.ranges(b.activeHours(true)))
            if (night != null) add("Internet de madrugada, tela apagada" to "perto de ${night.toInt().coerceAtLeast(1)} MB / 15 min")
            add("Aprendendo há" to "${b.days(now)} ${if (b.days(now) == 1) "dia" else "dias"} · ${b.samples()} leituras")
            add("Fora da rotina" to if (b.odd.isEmpty()) "nada" else "${b.odd.size} (diga \"algo fora da rotina?\")")
        }
        return Reply(
            (if (b.ready(now)) "Isto é o que eu aprendi do seu normal. Aviso quando a internet com a tela apagada fugir muito disso." else learning(b, now)) +
                " Observo só a hora, a tela e o total de internet: nada de conteúdo, site ou app.$off",
            ChatCard("Sua rotina", rows),
        )
    }

    private fun learning(b: RoutineBook, now: Long): String {
        val left = (RoutineBook.MIN_DAYS - b.days(now)).coerceAtLeast(1)
        return "Ainda estou aprendendo a sua rotina: faltam $left ${if (left == 1) "dia" else "dias"} para eu começar a apontar o que foge dela."
    }

    private fun ago(ts: Long, now: Long): String {
        val h = ((now - ts) / 3600_000L).coerceAtLeast(0)
        return when { h < 1 -> "agora há pouco"; h < 24 -> "há $h h"; h < 48 -> "ontem"; else -> "há ${h / 24} dias" }
    }
}
