package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.Lesson

/** O Gemma Professor visto pela conversa. */
class ProfessorAccess(
    /** O professor precisa dos dois cérebros: o entendimento (acha as opções) e a conversa (escolhe). */
    val ready: Boolean,
    /** O que falta para ele funcionar (null = nada). */
    val missing: String?,
    /** Frases esperando aula. */
    val pending: Int,
    /** A aula está sendo preparada agora (o Gemma está estudando). */
    val studying: Boolean,
    /** A sugestão que está esperando a sua resposta, e quantas faltam depois dela. */
    val current: () -> Pair<Lesson, Int>?,
    /** Prepara a aula em segundo plano; a primeira sugestão chega como mensagem. */
    val start: () -> Unit,
    /** Sua resposta à sugestão atual: true = certo (vira aprendizado), false = não (o professor não pergunta de novo). */
    val answer: (Boolean) -> Unit,
    /** Deixa a sugestão atual para outra aula. */
    val skip: () -> Unit,
    /** Encerra a aula (as que faltaram voltam na próxima). */
    val stop: () -> Unit,
)

/**
 * Gemma Professor (0.72.0): "aula do Hélio" / "gemma professor" / "revisar frases".
 * O Gemma revisa as frases que o Hélio não entendeu e sugere, para cada uma, um dos pedidos que o Hélio sabe fazer.
 * Você responde ✓ Certo (vira correção na hora) ou ✗ Não; só o que você aprovar ensina o Hélio.
 */
object ProfessorSkill {
    const val TOPIC = "Gemma Professor"
    const val ASK_START = "aula do Hélio"
    const val ASK_YES = "aprovar aula"
    const val ASK_NO = "recusar aula"
    const val ASK_SKIP = "pular aula"
    const val ASK_STOP = "parar aula"

    private val startRx = Regex(
        "^(?:h[eé]lio )?(?:(?:comecar|começar|iniciar|abrir|dar|ter|bora|vamos)(?: a| uma| de)? )?(?:aula(?: do h[eé]lio| com o gemma)?|gemma professor|professor(?: gemma)?|modo professor)$|" +
            "^(?:h[eé]lio )?(?:revisar|revise|revisa) (?:as )?frases(?: que (?:voce|vc) nao entendeu)?$|^(?:h[eé]lio )?(?:ensina|ensinar|treina|treinar) o h[eé]lio$",
    )
    private val yesRx = Regex("^(?:aprovar aula|aprovo|certo|isso|isso mesmo|sim|correto|exato|pode ser)$")
    private val noRx = Regex("^(?:recusar aula|recuso|nao|não|errado|nada a ver|nao e isso|não é isso)$")
    private val skipRx = Regex("^(?:pular aula|pula|pular|proxima|próxima|depois)$")
    private val stopRx = Regex("^(?:parar aula|para a aula|parar a aula|encerrar aula|chega|acabou a aula|fim da aula)$")

    private fun norm(q: String) = ChatBook.norm(q).replace(Regex("[!?.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** "aula do Hélio" e afins. Sim/não/pular só valem com uma sugestão esperando (ver [inClass]). */
    fun matches(q: String): Boolean = startRx.matches(norm(q)) || norm(q) in setOf(ASK_YES, ASK_NO, ASK_SKIP, ASK_STOP).map { norm(it) }

    /** Com uma aula em andamento, "sim", "não", "pula" e "chega" respondem à sugestão. */
    fun inClass(q: String, p: ProfessorAccess): Boolean {
        if (p.current() == null) return false
        val n = norm(q)
        return yesRx.matches(n) || noRx.matches(n) || skipRx.matches(n) || stopRx.matches(n)
    }

    fun answer(question: String, p: ProfessorAccess): Reply {
        val n = norm(question)
        val cur = p.current()
        if (cur != null) when {
            yesRx.matches(n) -> { val l = cur.first; p.answer(true); return next(p, "Anotado ✓ \"${l.phrase}\" agora é \"${l.target}\".") }
            noRx.matches(n) -> { p.answer(false); return next(p, "Ok, não é isso. Não pergunto mais dessa frase.") }
            skipRx.matches(n) -> { p.skip(); return next(p, "Pulei, fica para a próxima aula.") }
            stopRx.matches(n) -> { p.stop(); return Reply("Aula encerrada. As frases que faltaram voltam na próxima (\"$ASK_START\").") }
        }
        if (stopRx.matches(n) || n in setOf(norm(ASK_YES), norm(ASK_NO), norm(ASK_SKIP))) return Reply("Não tem aula em andamento. Para começar: \"$ASK_START\".")
        if (cur != null) return show(cur, "A aula continua.")
        p.missing?.let { return Reply("O Gemma Professor precisa $it.") }
        if (p.studying) return Reply("O Gemma já está estudando as suas frases. Eu mando a primeira sugestão aqui em instantes.")
        if (p.pending == 0) return Reply(
            "Não tenho frases para revisar: tudo o que você disse eu entendi ou já foi corrigido. 🎓 Quando eu não entender algo, a frase fica guardada para a próxima aula.",
        )
        p.start()
        return Reply(
            "Aula começando! O Gemma vai revisar ${p.pending} frase(s) que eu não entendi e sugerir o comando de cada uma. " +
                "Você aprova ou recusa: só o que você aprovar me ensina. Leva alguns segundos por frase; mando a primeira já já.",
        )
    }

    private fun next(p: ProfessorAccess, before: String): Reply {
        val cur = p.current() ?: return Reply("$before Fim da aula! 🎓 Diga \"$ASK_START\" quando quiser outra.")
        return show(cur, before)
    }

    /** Uma sugestão: a frase, o comando que o Gemma escolheu e os botões. */
    fun show(cur: Pair<Lesson, Int>, before: String? = null): Reply {
        val (l, left) = cur
        return Reply(
            listOfNotNull(before, "Quando você disse \"${l.phrase}\", queria dizer \"${l.target}\"?" + if (left > 0) " (faltam $left)" else "").joinToString(" "),
            null,
            listOf(
                ChatAction("✓ Certo", ChatAction.Kind.ASK, query = ASK_YES),
                ChatAction("✗ Não", ChatAction.Kind.ASK, query = ASK_NO),
                ChatAction("Pular", ChatAction.Kind.ASK, query = ASK_SKIP),
                ChatAction("Parar", ChatAction.Kind.ASK, query = ASK_STOP),
            ),
        )
    }
}
