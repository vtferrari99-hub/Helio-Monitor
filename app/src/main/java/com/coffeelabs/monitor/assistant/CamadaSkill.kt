package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.Camada
import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.TopicFollow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Camada da conversa (1.44.0): "visualizar" traz o cartão do chat em que você está (o chat, o assunto, do que estamos
 * falando, o que você pediu nesta conversa e as lembranças); "verifique", "mostra de novo" e "ele está privado?" valem
 * para esse assunto. Assim o Hélio não se perde num comando curto.
 */
object CamadaSkill {

    /** Pedido completo de cada chat fixo (o que ele mostra de cara). */
    private val roomMain = mapOf(
        ChatBook.GERAL to ("Resumo do celular" to "visao geral"),
        ChatBook.STORAGE to ("Estado do Storage" to "storage"),
        ChatBook.FIREWALL to ("Apps bloqueados" to "apps bloqueados"),
        ChatBook.WALLET to ("Gráfico do SOL" to "grafico do sol"),
    )

    private val hour = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))

    /**
     * [answer] roda um pedido completo pelo caminho de sempre (o Assistant). Devolve null quando a frase não é um
     * pedido curto da camada.
     */
    fun answer(raw: String, c: AssistantContext, answer: (String) -> Reply): Reply? {
        val ask = Camada.ask(raw) ?: return null
        val topic = c.lastTopic?.takeIf { c.topicTurns <= TopicFollow.MAX_TURNS }
        val repo = c.lastCard?.takeIf { topic == Camada.GITHUB }?.let { Camada.repoInCard(it.rows) }
        val layer = Camada.Layer(topic, repo, c.subject)
        return when (val p = Camada.plan(ask, layer)) {
            is Camada.Plan.Run -> answer(p.query).let { it.copy(heard = it.heard ?: p.query) }
            Camada.Plan.Card -> card(c, layer)
            Camada.Plan.What -> what(c, ask.kind)
        }
    }

    /** O cartão do chat em que você está: a camada da conversa. */
    fun card(c: AssistantContext, l: Camada.Layer): Reply {
        val book = c.rooms?.book()
        val room = book?.room
        val locked = c.rooms?.locked ?: false
        val rows = ArrayList<Pair<String, String>>()
        val name = when (room?.id) { null, ChatBook.GERAL -> "Chat inicial"; else -> room.name }
        rows += "Chat" to name + if (room != null && ChatBook.isFixed(room.id) && room.id != ChatBook.GERAL) " · fixo" else ""
        room?.about?.takeIf { it.isNotBlank() }?.let { rows += "Sobre" to it.take(80) }
        rows += "Assunto agora" to (l.topic ?: "nenhum")
        (l.repo ?: l.subject)?.let { rows += "Falando de" to it }
        val mine = room?.log.orEmpty().filter { it.fromUser }
        rows += "Nesta conversa" to "${room?.log?.size ?: 0} falas"
        mine.takeLast(3).reversed().forEach { rows += "Você pediu: ${it.text.replace(Regex("\\s+"), " ").take(48)}" to hour.format(Date(it.time)) }
        if (room != null && room.id != ChatBook.GERAL && room.id != ChatBook.MANUAL) {
            if (locked) rows += "Lembranças" to "trancadas 🔒"
            else {
                rows += "Lembranças" to "${room.facts.size}"
                rows += "Conversas guardadas" to "${room.past.size}"
                room.past.firstOrNull()?.let { rows += "Última: ${it.title.take(44)}" to hour.format(Date(it.time)) }
            }
        }
        rows += "Comandos curtos aqui" to "visualizar · mostra de novo · verifique · está privado?"

        val actions = ArrayList<ChatAction>()
        l.topic?.let { actions += ChatAction("Ver de novo: ${it.take(28)}", ChatAction.Kind.ASK, query = it) }
        if (l.topic != null || l.subject != null) actions += ChatAction("Verificar", ChatAction.Kind.ASK, query = "verifique")
        if (l.repo != null || l.topic == Camada.GITHUB || l.subject != null) actions += ChatAction("Está privado?", ChatAction.Kind.ASK, query = "esta privado?")
        roomMain[room?.id ?: ChatBook.GERAL]?.let { (label, q) -> actions += ChatAction(label, ChatAction.Kind.ASK, query = q) }
        if (room != null && room.id != ChatBook.GERAL && room.id != ChatBook.MANUAL && !locked && room.facts.isNotEmpty())
            actions += ChatAction("O que você lembra aqui?", ChatAction.Kind.ASK, query = "o que voce lembra neste chat")

        val text = when {
            l.topic != null && (l.repo ?: l.subject) != null -> "Estamos no $name, falando de ${l.repo ?: l.subject} (${l.topic}). \"verifique\" e \"está privado?\" valem para ele."
            l.topic != null -> "Estamos no $name, no assunto \"${l.topic}\". Comandos curtos valem para ele."
            else -> "Estamos no $name, sem assunto aberto. Peça algo e os comandos curtos (\"verifique\", \"mostra de novo\") passam a valer para ele."
        }
        return Reply(text, ChatCard(name, rows, Tone.NEUTRAL), actions.take(5))
    }

    /** "verifique" sem nada na conversa: em vez de chutar outro comando, pergunta do quê. */
    private fun what(c: AssistantContext, kind: Camada.Kind): Reply {
        val room = c.rooms?.book()?.room
        val opts = ArrayList<ChatAction>()
        opts += ChatAction("O celular", ChatAction.Kind.ASK, query = "tem algo suspeito")
        opts += ChatAction("Meus repositórios", ChatAction.Kind.ASK, query = "meus repositorios")
        opts += ChatAction("Um site", ChatAction.Kind.ASK, query = "verificar o site")
        opts += ChatAction("Um app", ChatAction.Kind.ASK, query = "valide o app")
        roomMain[room?.id]?.takeIf { room?.id != ChatBook.GERAL }?.let { (label, q) -> opts.add(0, ChatAction(label, ChatAction.Kind.ASK, query = q)) }
        val text = if (kind == Camada.Kind.PRIVATE) "Privado o quê? Ainda não estamos falando de nenhum repositório nem app. Escolha ou diga o nome (ex.: \"repositório Helio-Monitor\" ou \"validar github do AcmePay\")."
        else "Verificar o quê? Ainda não estamos falando de nada nesta conversa. Escolha ou diga o que é."
        return Reply(text, null, opts.take(5))
    }
}
