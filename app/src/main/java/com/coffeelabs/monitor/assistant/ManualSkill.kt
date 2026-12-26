package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.Manual
import com.coffeelabs.monitor.brain.ManualHit
import com.coffeelabs.monitor.brain.ManualLogic
import com.coffeelabs.monitor.brain.ManualSection

/** O que o chat Manual precisa. */
class ManualAccess(
    /** O manual lido do app (null = não carregou). */
    val manual: () -> Manual?,
    /** Você está no chat Manual? */
    val inRoom: Boolean,
    /** Dá para levar você ao chat Manual? (null = responde onde está, ex.: memórias trancadas) */
    val room: String? = ChatBook.MANUAL,
)

/**
 * Chat Manual: todos os comandos e chats do Hélio, lidos de `assets/helio/manual.md`.
 * Fora dele: "manual", "manual do hélio", "comandos", "lista de comandos", "manual firewall" levam ao chat.
 * Dentro dele: qualquer frase procura no manual (menos trocar de chat).
 */
object ManualSkill {
    const val TOPIC = "Manual do Hélio"
    /** Linhas que o cartão mostra antes do "Ver todos". */
    const val CARD = 6

    private val askRx = Regex(
        "^(?:(?:abrir|abre|abra|ver|mostrar|mostra|mostre|me mostra|me de|me da|quero)\\s+)?(?:o\\s+|a\\s+)?" +
            "(?:manual(?:\\s+(?:do|de)\\s+h[eé]lio)?|comandos(?:\\s+do\\s+h[eé]lio)?|lista\\s+de\\s+comandos|todos\\s+os\\s+comandos|quais\\s+(?:sao\\s+)?(?:os\\s+)?(?:seus\\s+)?comandos|guia\\s+do\\s+h[eé]lio)" +
            "(?:\\s+(.+))?$",
    )
    // "manual do kotlin" e "manual de api" são de outras habilidades
    private val notMine = Regex("\\b(?:kotlin|java|api|apis)\\b")

    private fun norm(s: String) = ChatBook.norm(s).replace(Regex("[?!.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun matches(question: String): Boolean = norm(question).let { askRx.matches(it) && !notMine.containsMatchIn(it) }

    /** Primeira fala ao entrar no chat Manual. */
    fun hello(m: Manual?): Reply {
        if (m == null || m.sections.isEmpty()) return Reply("O manual não carregou nesta versão do Hélio. Atualize o app e tente de novo.", failed = true)
        // as novidades não são comandos: ficam fora da conta
        val own = m.sections.filter { it.title != ManualLogic.NEWS }
        val n = own.sumOf { it.entries.size }
        return Reply(
            "Manual do Hélio ${m.version}: $n comandos em ${own.size} seções. Toque numa seção ou escreva o que procura (\"firewall\", \"bateria\", \"como bloqueio um app?\").",
            null,
            m.sections.map { ChatAction(it.title, ChatAction.Kind.ASK, query = "manual ${it.title}") },
        )
    }

    fun answer(question: String, a: ManualAccess): Reply? {
        val q = norm(question)
        val asked = askRx.matchEntire(q)?.takeIf { !notMine.containsMatchIn(q) }
        if (!a.inRoom && asked == null) return null
        // dentro do Manual, trocar de chat continua valendo
        if (a.inRoom && asked == null && ChatsSkill.matches(question)) return null
        val m = a.manual() ?: return Reply("O manual não carregou nesta versão do Hélio. Atualize o app e tente de novo.", failed = true)
        val what = if (asked != null) asked.groupValues[1].trim() else q
        val reply = if (what.isEmpty() || what in setOf("inicio", "menu", "ajuda", "secoes", "indice")) hello(m) else show(m, what)
        // fora do chat Manual: leva para lá (com as memórias trancadas, responde onde está)
        return if (!a.inRoom && a.room != null) reply.copy(room = a.room) else reply
    }

    private fun sectionButtons(m: Manual, only: List<String>? = null, skip: String? = null) =
        m.sections.filter { (only == null || it.title in only) && it.title != skip }.take(6).map { ChatAction(it.title, ChatAction.Kind.ASK, query = "manual ${it.title}") }

    private fun rows(entries: List<com.coffeelabs.monitor.brain.ManualEntry>) = entries.map { it.say to it.does.ifEmpty { "—" } }

    private fun section(m: Manual, s: ManualSection): Reply {
        val own = s.groups.singleOrNull()?.takeIf { it.title == s.title }
        if (own != null) return Reply(
            s.intro.ifEmpty { s.title + "." },
            ChatCard(s.title, rows(own.entries), limit = CARD, stacked = true),
            sectionButtons(m, skip = s.title).take(3),
        )
        val list = s.groups.joinToString(", ") { it.title }
        return Reply(
            (if (s.intro.isNotEmpty()) s.intro + " " else "") + "${s.title}: $list. Toque num grupo.",
            null,
            s.groups.map { ChatAction(it.title, ChatAction.Kind.ASK, query = "manual ${it.title}") },
        )
    }

    private fun show(m: Manual, what: String): Reply = when (val hit = ManualLogic.find(m, what)) {
        is ManualHit.Section -> section(m, hit.section)
        is ManualHit.Group -> Reply(
            "${hit.section.title} › ${hit.group.title}." + if (hit.group.intro.isNotEmpty()) " " + hit.group.intro else "",
            ChatCard(hit.group.title, rows(hit.group.entries), limit = CARD, stacked = true),
            hit.section.groups.filter { it.title != hit.group.title }.take(3).map { ChatAction(it.title, ChatAction.Kind.ASK, query = "manual ${it.title}") },
        )
        is ManualHit.Found -> Reply(
            "Achei ${hit.entries.size} comando" + (if (hit.entries.size == 1) "" else "s") + " para \"$what\".",
            ChatCard("Manual", rows(hit.entries), limit = CARD, stacked = true),
            hit.entries.map { it.group }.distinct().take(3).map { ChatAction("Ver ${it}", ChatAction.Kind.ASK, query = "manual $it") },
        )
        ManualHit.None -> Reply(
            "Não achei \"$what\" no manual. Tente outra palavra ou escolha uma seção.",
            null,
            sectionButtons(m),
        )
    }
}
