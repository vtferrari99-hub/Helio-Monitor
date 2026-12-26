package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.optimize.RamJudge
import com.coffeelabs.monitor.optimize.RamReport

/** O que a conversa precisa para falar de quais apps pesam na RAM. */
class RamAccess(
    val report: () -> RamReport,
    val usedMb: Int,
    val totalMb: Int,
    /** O Hélio tem o "acesso ao uso" (sem ele não sabe quais apps estavam ativos)? */
    val usageAccess: Boolean,
    /** Nome do app a partir do pacote. */
    val label: (String) -> String,
)

/** "Quais apps usaram mais RAM?" — estimativa por comportamento (ver [RamJudge]). */
object RamSkill {
    fun matches(q: String) = RamJudge.asks(q)

    private fun gb(mb: Int) = String.format(java.util.Locale("pt", "BR"), "%.1f GB", mb / 1024.0)

    fun answer(r: RamAccess): Reply {
        val now = "Agora: ${gb(r.usedMb)} de ${gb(r.totalMb)} em uso."
        if (!r.usageAccess) return Reply(
            "$now O Android não me deixa ver a RAM de cada app. Para estimar quais pesam, preciso do \"acesso ao uso\", que diz quais apps estavam ativos.",
            null, listOf(ChatAction("Liberar acesso ao uso", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.USAGE_ACCESS)),
        )
        val rep = r.report()
        if (!rep.ready) {
            val hours = (RamJudge.MIN_SAMPLES - rep.samples) * 15 / 60.0
            val left = if (hours < 1) "menos de 1 hora" else "umas ${Math.round(hours)} horas"
            return Reply("$now Ainda estou aprendendo quais apps pesam: faço uma leitura a cada 15 minutos e tenho ${rep.samples} de ${RamJudge.MIN_SAMPLES}. Faltam $left com o celular em uso.")
        }
        if (rep.ranking.isEmpty()) return Reply(
            "$now Em ${rep.samples} leituras (${period(rep.hours)}) nenhum app se destacou: a memória ocupada fica parecida com ou sem cada um deles. " +
                "É uma estimativa, porque o Android não mostra a RAM por app.",
        )
        // top 5 na tela; "Ver todos" abre o resto do ranking
        val rows = rep.ranking.mapIndexed { i, s ->
            ("${i + 1}. ${r.label(s.pkg)}" + (if (s.backgroundOnly * 2 > s.seen) " · em segundo plano" else "")) to
                (if (s.sure) "+${mb(s.extraMb)}" + (if (s.strong) "" else " (?)") else "≈ +${mb(s.extraMb)}")
        }
        val hidden = rep.suspects.filter { it.backgroundOnly * 2 > it.seen }
        val warn = if (hidden.isEmpty()) "" else " Atenção: ${hidden.joinToString(", ") { r.label(it.pkg) }} pesa mesmo sem você abrir."
        val weak = rep.ranking.count { !it.sure }
        val how = when {
            rep.suspects.isEmpty() -> " Nenhum passou no meu teste de certeza: a lista toda (≈) são pistas fracas."
            weak > 0 -> " Os marcados com ≈ são pistas fracas, podem ser só coincidência."
            else -> ""
        }
        val all = if (rep.ranking.size > TOP) " Toque em \"Ver todos\" para ver os ${rep.ranking.size}." else ""
        return Reply(
            "$now Uso típico: ${gb(rep.typicalUsedMb)}. Pelos últimos ${period(rep.hours)} (${rep.samples} leituras), estes são os que mais pesam quando estão ativos.$warn$how$all " +
                "É estimativa: comparo a memória com e sem cada app, não é medição direta.",
            ChatCard("RAM a mais com o app ativo", rows, if (hidden.isEmpty()) Tone.NEUTRAL else Tone.BAD, limit = TOP),
        )
    }

    /** Quantos aparecem antes do "Ver todos". */
    const val TOP = 5

    private fun mb(v: Int) = if (v >= 1024) gb(v) else "$v MB"
    private fun period(hours: Int) = if (hours < 48) "$hours horas" else "${hours / 24} dias"
}
