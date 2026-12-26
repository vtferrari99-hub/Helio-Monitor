package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook

/** Chats separados vistos pela conversa. */
class RoomsAccess(
    /** O livro de chats como está agora. */
    val book: () -> ChatBook,
    /** Guarda o livro mudado (lembrança nova, chat criado, apagado…). */
    val apply: (ChatBook) -> Unit,
    /** Memórias trancadas (depois da trava de pânico ou a seu pedido)? */
    val locked: Boolean,
    val lock: () -> Unit,
)

/**
 * "chats", "abrir chat casa", "novo chat Trabalho", "apagar chat X", "renomear chat para Y",
 * "lembre que …", "o que você lembra neste chat?", "esqueça a 2", "esquecer tudo deste chat",
 * "trancar memórias" / "destrancar memórias".
 */
object ChatsSkill {
    private const val VERB = "(?:lembre-se|lembre se|lembre|lembra|anote|anota|guarde|guarda|memorize|memoriza)"
    // texto original (com acentos e maiúsculas), para guardar como você escreveu
    private val rememberRaw = Regex("(?i)^\\s*(?:h[eé]lio[,:]?\\s+)?$VERB(?:\\s+a[ií])?(?:\\s+de)?(?:\\s+que\\s+|\\s*:\\s*)(.+)$")
    private val openRx = Regex("^(?:abrir|abra|abre|ir para|ir pro|vai para|va para|entrar no|entra no|entre no|trocar para|troca para|mudar para|muda para|voltar para|volta para|voltar ao|volta ao|voltar pro|volta pro)\\s+(?:o\\s+)?chat\\s+(.+)$")
    private val openShort = Regex("^chat\\s+(?:d[aeo]\\s+)?(.+)$")
    private val createRx = Regex("^(?:novo chat|criar chat|cria chat|crie chat|criar um chat|cria um chat|crie um chat|criar novo chat|abrir novo chat)(?:\\s+(?:chamado|com o nome|de nome|para|sobre|de))?(?:\\s+(.+))?$")
    private val deleteRx = Regex("^(confirmar\\s+)?(?:apagar|apaga|apague|excluir|exclui|exclua|remover|remove|remova|deletar|deleta|delete)\\s+(?:o\\s+)?chat\\s+(.+)$")
    private val renameRx = Regex("^(?:renomear|renomeia|renomeie|mudar o nome d[eo]|muda o nome d[eo]|trocar o nome d[eo])\\s+(?:o\\s+|este\\s+|esse\\s+)?chat\\s+(?:para\\s+)?(.+)$")
    private val forgetRx = Regex("^(?:(?:esqueca|esquece|esquecer)\\s+(?:a\\s+|o\\s+)?(?:(?:memoria|lembranca|item|numero)\\s+)?|(?:apagar|apaga|apague|remover|remove|remova)\\s+(?:a\\s+)?(?:memoria|lembranca)\\s+)(\\d{1,2})$")
    private val forgetAllRx = Regex("^(confirmar\\s+)?(?:esquecer|esqueca|esquece|apagar|apaga|apague|limpar|limpa|limpe)\\s+(?:tudo|todas|todas as|as|a)?\\s*(?:memorias?|lembrancas?)?\\s*(?:d[eo]|deste|desse|neste|nesse)\\s+chat$")

    private fun n(raw: String) = ChatBook.norm(raw)

    fun matches(raw: String): Boolean {
        val q = n(raw)
        return rememberRaw.containsMatchIn(raw) || openRx.matches(q) || createRx.matches(q) || deleteRx.matches(q) || renameRx.matches(q) ||
            forgetRx.matches(q) || forgetAllRx.matches(q) || isList(q) || isFacts(q) || isLock(q) || isUnlock(q) ||
            (openShort.matches(q) && q.split(' ').size <= 4)
    }

    private fun isList(q: String) = q in setOf("chats", "meus chats", "lista de chats", "trocar de chat", "mudar de chat", "trocar chat", "mudar chat", "outros chats", "ver chats", "abrir chats", "mostrar chats", "mostra os chats", "todos os chats") ||
        Regex("^(?:quais|que) (?:sao os |sao meus )?chats\\b.*").matches(q) || Regex("^em (?:qual|que) chat (?:eu )?(?:estou|to|tou)$").matches(q)
    private fun isFacts(q: String) = q in setOf("memorias", "lembrancas", "minhas memorias", "memoria do chat", "memorias do chat", "ver memorias", "mostrar memorias") ||
        ("chat" in q && Regex("\\b(lembra|lembrancas?|memorias?|anotou|guardou)\\b").containsMatchIn(q) && !forgetAllRx.matches(q) && !Regex("\\b(apag|limp|esquec)").containsMatchIn(q))
    private fun isLock(q: String) = Regex("^(?:trancar|tranca|tranque|bloquear|bloqueia|bloqueie)\\s+(?:as\\s+|minhas\\s+)?(?:memorias?|lembrancas?|chats)$").matches(q)
    private fun isUnlock(q: String) = Regex("^(?:destrancar|destranca|destranque|desbloquear|desbloqueia|desbloqueie|abrir|abre|abra|liberar|libera|libere)\\s+(?:as\\s+|minhas\\s+)?(?:memorias?|lembrancas?)$").matches(q)

    private val unlockAction = ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)
    private fun lockedReply() = Reply(
        "As memórias dos chats estão trancadas. Nada foi apagado: elas só abrem com a sua digital ou o PIN do celular.",
        null, listOf(unlockAction),
    )

    fun answer(raw: String, r: RoomsAccess): Reply? {
        val q = n(raw)
        if (isUnlock(q)) return if (r.locked) lockedReply() else Reply("As memórias já estão abertas. ✓")
        if (isLock(q)) {
            if (r.locked) return lockedReply()
            r.lock()
            return Reply("Memórias trancadas. Os chats voltam vazios até você destrancar com a digital ou o PIN. Nada foi apagado.", null, listOf(unlockAction), room = ChatBook.GERAL)
        }
        if (r.locked) return lockedReply()
        val book = r.book()
        val here = book.room

        // ---------- lembrar ----------
        rememberRaw.find(raw)?.let { m ->
            val (next, why) = book.remember(m.groupValues[1])
            if (next == null) return Reply(why ?: "Não consegui guardar.")
            r.apply(next)
            return Reply("Anotado no chat ${here.name}: \"${next.room.facts.last()}\". Lembro de ${next.room.facts.size} coisa(s) aqui.")
        }
        // ---------- esquecer ----------
        forgetAllRx.find(q)?.let { m ->
            if (book.inGeneral) return Reply("O chat Geral não guarda lembranças.")
            if (here.facts.isEmpty()) return Reply("Não há lembranças no chat ${here.name}.")
            if (m.groupValues[1].isBlank()) return Reply(
                "Apagar as ${here.facts.size} lembrança(s) do chat ${here.name}? Isso não tem volta.",
                null, listOf(ChatAction("Sim, esquecer tudo", ChatAction.Kind.ASK, danger = true, query = "confirmar esquecer tudo deste chat")),
            )
            r.apply(book.forgetAll())
            return Reply("Pronto. Esqueci tudo do chat ${here.name}.")
        }
        forgetRx.find(q)?.let { m ->
            if (book.inGeneral) return Reply("O chat Geral não guarda lembranças.")
            val num = m.groupValues[1].toInt()
            val gone = here.facts.getOrNull(num - 1)
            val (next, why) = book.forget(num)
            if (next == null) return Reply(why ?: "Não achei.")
            r.apply(next)
            return Reply("Esqueci: \"$gone\". Restam ${next.room.facts.size} lembrança(s) neste chat.")
        }
        if (isFacts(q)) return facts(book)

        // ---------- chats ----------
        createRx.find(q)?.let { m ->
            val name = Regex("(?i)chat\\s+(?:chamado\\s+|com o nome\\s+|de nome\\s+|para\\s+|sobre\\s+|de\\s+)?(.+)$").find(raw.trim())?.groupValues?.get(1) ?: m.groupValues[1]
            if (name.isBlank()) return Reply("Como quer chamar? Diga, por exemplo: \"novo chat Trabalho\".")
            val (next, why) = book.create(name)
            if (next == null) return Reply(why ?: "Não consegui criar.")
            r.apply(next.open(book.current))
            return Reply("Chat ${next.room.name} criado. Aqui dentro eu guardo o que você mandar lembrar (\"lembre que …\").", room = next.room.id)
        }
        deleteRx.find(q)?.let { m ->
            val target = book.find(m.groupValues[2]) ?: return list(book, "Não achei esse chat. Estes são os que existem:")
            if (target.id == ChatBook.GERAL) return Reply("O chat Geral não pode ser apagado. Ele já começa limpo toda vez.")
            if (target.id == ChatBook.MANUAL) return Reply("O chat Manual é fixo e não pode ser apagado: é onde ficam todos os comandos do Hélio, atualizados a cada versão. Ele não guarda nada seu.")
            // os chats fixos (Wallet, API…) não têm a opção de apagar
            if (ChatBook.isFixed(target.id)) return Reply("O chat ${target.name} é fixo e não tem a opção de apagar. Para guardar o que está nele, use a trava: ela tranca, não apaga.")
            if (m.groupValues[1].isBlank()) return Reply(
                "Apagar o chat ${target.name} com ${target.log.size} fala(s) e ${target.facts.size} lembrança(s)? Isso não tem volta.",
                null, listOf(ChatAction("Sim, apagar", ChatAction.Kind.ASK, danger = true, query = "confirmar apagar chat ${target.name}")),
            )
            val wasHere = target.id == book.current
            r.apply(book.delete(target.id))
            return Reply("Chat ${target.name} apagado.", room = if (wasHere) ChatBook.GERAL else null)
        }
        renameRx.find(q)?.let {
            val name = Regex("(?i)chat\\s+(?:para\\s+)?(.+)$").find(raw.trim())?.groupValues?.get(1).orEmpty()
            val (next, why) = book.rename(here.id, name)
            if (next == null) return Reply(why ?: "Não consegui renomear.")
            r.apply(next)
            return Reply("Pronto. Este chat agora se chama ${next.room.name}.")
        }
        openShort.find(q)?.let { m -> if (!openRx.matches(q) && !isList(q) && book.find(m.groupValues[1]) == null) return null } // "chat gpt…" não é comigo
        (openRx.find(q) ?: openShort.find(q))?.let { m ->
            val target = book.find(m.groupValues[1]) ?: return list(book, "Não achei esse chat. Estes são os que existem:")
            if (target.id == book.current) return Reply("Você já está no chat ${target.name}.")
            return Reply("Abrindo o chat ${target.name}.", room = target.id)
        }
        return list(book, "Você está no chat ${here.name}. Cada chat tem as próprias falas e lembranças.")
    }

    private fun facts(book: ChatBook): Reply {
        val here = book.room
        if (book.inGeneral) return Reply(
            "O chat Geral começa limpo toda vez e não guarda lembranças. Nos outros chats eu guardo o que você mandar lembrar.",
            null, listOf(ChatAction("Ver chats", ChatAction.Kind.ASK, query = "chats")),
        )
        if (here.facts.isEmpty()) return Reply("Ainda não guardei nada no chat ${here.name}. Diga \"lembre que …\" e eu anoto aqui.")
        return Reply(
            "No chat ${here.name} eu lembro de ${here.facts.size} coisa(s). Para tirar uma, diga \"esqueça a 2\".",
            ChatCard("Lembranças · ${here.name}", here.facts.mapIndexed { i, f -> "${i + 1}. $f" to "" }, Tone.NEUTRAL, limit = 8),
        )
    }

    private fun list(book: ChatBook, text: String): Reply = Reply(
        text,
        ChatCard("Chats", book.rooms.map { (if (it.id == book.current) "▸ " else "") + it.name to (if (it.id == ChatBook.GERAL) "sem memória" else "${it.facts.size} lembrança(s)") }, Tone.NEUTRAL),
        book.rooms.filter { it.id != book.current }.take(5).map { ChatAction(it.name, ChatAction.Kind.ASK, query = "abrir chat ${it.name}") },
    )

    /** Pergunta que nenhuma habilidade respondeu: bate com algo que você mandou lembrar neste chat? */
    fun recall(raw: String, r: RoomsAccess?): Reply? {
        if (r == null || r.locked) return null
        val book = r.book()
        val f = book.recall(raw) ?: return null
        return Reply("Neste chat você me pediu para lembrar: \"$f\".")
    }
}
