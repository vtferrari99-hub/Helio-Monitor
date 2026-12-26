package com.coffeelabs.monitor.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Quem estava rodando escondido perto de um uso de câmera com a tela apagada. Lógica pura (sem Android), para dar para testar.
 *
 * O Android não diz qual app usou a câmera. O Hélio só aponta suspeitos, com o que o próprio Android anota:
 * serviço em primeiro plano rodando na hora (FGS_START/FGS_STOP do acesso ao uso) e a permissão de câmera do app.
 * Desde o Android 14, app em segundo plano usa a câmera com serviço do tipo câmera; por isso esse serviço pesa mais.
 * Não é prova: é a lista de quem merece uma olhada.
 */
object CamSuspects {
    /** Um serviço em primeiro plano, de [start] a [end] (ms). */
    data class Span(val pkg: String, val start: Long, val end: Long)

    /** Um evento cru do acesso ao uso: tipo, pacote e hora. */
    data class Raw(val type: Int, val pkg: String, val time: Long)

    /** Um suspeito: [cameraPerm] = tem permissão de câmera; [fgsCamera] = declarou o serviço de câmera; [ms] = tempo dentro da janela. */
    data class Suspect(val pkg: String, val label: String, val cameraPerm: Boolean, val fgsCamera: Boolean, val ms: Long)

    /** [main] = com permissão de câmera; [others] = rodaram escondidos na hora, sem a permissão. */
    data class Result(val at: Long, val main: List<Suspect>, val others: List<Suspect>)

    // tipos de evento do acesso ao uso (constantes públicas a partir do Android 10; iguais às do BgScan)
    const val FGS_START = 19
    const val FGS_STOP = 20

    /** Janela de cada lado do uso da câmera. */
    const val WINDOW_MS = 2 * 60_000L

    /** Quanto antes da janela o Hélio olha, para achar serviços que já estavam rodando. */
    const val LOOKBACK_MS = 60 * 60_000L

    private const val MAIN_MAX = 5
    private const val OTHERS_MAX = 3

    /** Serviços em primeiro plano que cruzam [from, to]. Um serviço que já rodava antes de [from] conta desde [from]. */
    fun spans(events: List<Raw>, from: Long, to: Long): List<Span> {
        val open = HashMap<String, Long>()
        val out = ArrayList<Span>()
        for (e in events.sortedBy { it.time }) {
            when (e.type) {
                FGS_START -> open.putIfAbsent(e.pkg, e.time)
                FGS_STOP -> out += Span(e.pkg, open.remove(e.pkg) ?: from, e.time)
            }
        }
        open.forEach { (p, t) -> out += Span(p, t, to) }
        return out.filter { it.end > it.start && it.end >= from && it.start <= to }
    }

    /**
     * Quem rodava na janela de [at] (± [WINDOW_MS]). [self] fica de fora. [perms] devolve (permissão de câmera,
     * serviço de câmera declarado) do app; [label] o nome que você conhece.
     */
    fun judge(
        at: Long,
        spans: List<Span>,
        self: String,
        perms: (String) -> Pair<Boolean, Boolean>,
        label: (String) -> String,
    ): Result {
        val from = at - WINDOW_MS
        val to = at + WINDOW_MS
        val byPkg = LinkedHashMap<String, Long>()
        for (s in spans) {
            if (s.pkg == self) continue
            val ms = minOf(s.end, to) - maxOf(s.start, from)
            if (ms > 0) byPkg[s.pkg] = (byPkg[s.pkg] ?: 0L) + ms
        }
        val all = byPkg.map { (p, ms) ->
            val (cam, fgs) = perms(p)
            Suspect(p, label(p), cam, fgs, ms)
        }
        val main = all.filter { it.cameraPerm }
            .sortedWith(compareByDescending<Suspect> { it.fgsCamera }.thenByDescending { it.ms }.thenBy { it.label.lowercase() })
            .take(MAIN_MAX)
        val others = all.filter { !it.cameraPerm }.sortedByDescending { it.ms }.take(OTHERS_MAX)
        return Result(at, main, others)
    }

    /** O texto para o chat e o aviso. Sem suspeito, diz isso (e que o Android não aponta quem foi). */
    fun text(r: Result): String {
        val hm = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(r.at))
        if (r.main.isEmpty() && r.others.isEmpty()) {
            return "Perto das $hm (± 2 min) nenhum app rodou escondido com serviço em primeiro plano. " +
                "O Android não diz quem usou a câmera, então não tenho quem apontar."
        }
        val parts = ArrayList<String>()
        parts += "Perto das $hm (± 2 min) estavam rodando escondidos. Não é prova: o Android não diz quem usou a câmera."
        if (r.main.isNotEmpty()) {
            parts += "Com permissão de câmera: " + r.main.joinToString(", ") { it.label + if (it.fgsCamera) " (serviço de câmera)" else "" } + "."
        }
        if (r.others.isNotEmpty()) {
            parts += "Sem permissão de câmera, mas rodando: " + r.others.joinToString(", ") { it.label } + "."
        }
        parts += "Se não reconhecer, trave a internet deles."
        return parts.joinToString(" ")
    }

    /** A frase pede quem usou a câmera escondida? [norm] = como o Hélio lê a frase (sem acento, minúsculas). */
    fun isAsk(norm: String): Boolean =
        Regex("\\bcamera\\b.*\\b(quem|vasculh\\w*|escondid\\w*|ativ[oa]s?|ligou|usou|mexeu)\\b|\\b(quem|vasculh\\w*)\\b.*\\bcamera\\b").containsMatchIn(norm)
}
