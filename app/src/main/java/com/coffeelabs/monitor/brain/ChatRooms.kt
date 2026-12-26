package com.coffeelabs.monitor.brain

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/** Uma fala guardada no chat (só o texto: cartões e botões não são guardados). */
data class RoomLine(val fromUser: Boolean, val text: String, val time: Long)

/** Uma conversa que já terminou (você saiu do chat): fica nas lembranças do chat para consultar. [time] = quando começou. */
data class PastTalk(val time: Long, val lines: List<RoomLine>) {
    /** A primeira coisa que você perguntou (é o título da conversa na lista). */
    val title: String get() = (lines.firstOrNull { it.fromUser } ?: lines.firstOrNull())?.text?.replace(Regex("\\s+"), " ")?.take(80).orEmpty()
}

/** Um chat separado: tem as próprias falas, as próprias lembranças e as últimas conversas (1.0.0). */
data class Room(
    val id: String,
    val name: String,
    val about: String = "",
    val facts: List<String> = emptyList(),
    val log: List<RoomLine> = emptyList(),
    val past: List<PastTalk> = emptyList(),
)

/**
 * Chats separados do Hélio e a memória de cada um. Lógica pura (sem Android), para dar para testar.
 * Regras: o chat Geral começa sempre limpo e não guarda lembranças; os outros guardam
 * só o que você mandou lembrar (até 50) e as últimas 200 falas; no máximo 12 chats.
 */
data class ChatBook(val rooms: List<Room>, val current: String = GERAL) {

    val room: Room get() = rooms.firstOrNull { it.id == current } ?: rooms.first()
    val inGeneral: Boolean get() = room.id == GERAL
    /** No chat Manual (fixo): ele não guarda falas nem lembranças. */
    val inManual: Boolean get() = room.id == MANUAL

    /** Acha um chat pelo nome falado ("casa", "o de seguranca", "git"). */
    fun find(spoken: String): Room? {
        val s = norm(spoken).removePrefix("de ").removePrefix("do ").removePrefix("da ").trim()
        if (s.isEmpty()) return null
        return rooms.firstOrNull { norm(it.name) == s || it.id == s }
            ?: rooms.filter { norm(it.name).startsWith(s) || (s.length >= 4 && norm(it.name).contains(s)) }.singleOrNull()
    }

    /**
     * Entra em um chat. 1.0.0: o chat sempre recomeça limpo; a conversa que estava nele (da última vez que você
     * esteve lá) vai para as "últimas conversas" das lembranças dele. Conversa só com falas do Hélio não é guardada.
     */
    fun open(id: String): ChatBook {
        if (rooms.none { it.id == id }) return this
        return copy(rooms = rooms.map { if (it.id == id) archived(it) else it }, current = id)
    }

    /** Guarda a conversa do chat atual nas últimas conversas e começa uma limpa (ex.: ao abrir uma conversa antiga). */
    fun archiveCurrent(): ChatBook = edit { archived(it) }

    /** Volta uma conversa antiga ([i], 0 = a mais recente) para a tela; a de agora vai para a lista no lugar dela. */
    fun reopen(i: Int): ChatBook {
        val talk = room.past.getOrNull(i) ?: return this
        val rest = room.past.filterIndexed { k, _ -> k != i }
        return edit { r ->
            val now = r.copy(past = rest)
            archived(now).copy(log = talk.lines)
        }
    }

    /** Apaga uma conversa antiga do chat atual. */
    fun dropPast(i: Int): ChatBook =
        if (room.past.getOrNull(i) == null) this else edit { r -> r.copy(past = r.past.filterIndexed { k, _ -> k != i }) }

    private fun archived(r: Room): Room {
        if (r.log.isEmpty()) return r
        if (r.log.none { it.fromUser }) return r.copy(log = emptyList())
        return r.copy(log = emptyList(), past = (listOf(PastTalk(r.log.first().time, r.log)) + r.past).take(MAX_PAST))
    }

    /** Cria um chat e já entra nele. Devolve o livro novo ou o motivo de não criar. */
    fun create(name: String): Pair<ChatBook?, String?> {
        val n = cleanName(name)
        if (n.length < 2) return null to "O nome precisa ter pelo menos 2 letras."
        if (rooms.count { it.id !in OUTSIDE_LIMIT } >= MAX_ROOMS) return null to "Já são $MAX_ROOMS chats, que é o limite. Apague um para criar outro."
        if (rooms.any { norm(it.name) == norm(n) }) return null to "Já existe um chat chamado ${rooms.first { norm(it.name) == norm(n) }.name}."
        var id = norm(n).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "chat" }
        while (rooms.any { it.id == id }) id += "2"
        return copy(rooms = rooms + Room(id, n), current = id) to null
    }

    fun rename(id: String, name: String): Pair<ChatBook?, String?> {
        val n = cleanName(name)
        if (n.length < 2) return null to "O nome precisa ter pelo menos 2 letras."
        if (rooms.any { it.id != id && norm(it.name) == norm(n) }) return null to "Já existe um chat com esse nome."
        if (rooms.none { it.id == id }) return null to "Não achei esse chat."
        return copy(rooms = rooms.map { if (it.id == id) it.copy(name = n) else it }) to null
    }

    /** Apaga o chat com as falas e lembranças dele. Os fixos (Geral, Manual, Wallet e os demais fixos) nunca saem. */
    fun delete(id: String): ChatBook =
        if (isFixed(id) || rooms.none { it.id == id }) this
        else copy(rooms = rooms.filter { it.id != id }, current = if (current == id) GERAL else current)

    /** Guarda uma lembrança no chat atual. Devolve o livro novo ou o motivo de não guardar. */
    fun remember(fact: String): Pair<ChatBook?, String?> {
        val f = fact.trim().trim('"', '“', '”', '.', ' ').replace(Regex("\\s+"), " ")
        if (inManual) return null to "O chat Manual não guarda lembranças: ele só mostra os comandos. Entre em outro chat (ex.: \"abrir chat casa\") e eu anoto lá."
        if (inGeneral) return null to "O chat Geral não guarda lembranças. Entre em um chat (ex.: \"abrir chat casa\") ou crie um (\"novo chat Trabalho\") e eu anoto lá."
        if (f.length < 3) return null to "Não entendi o que é para lembrar."
        if (f.length > MAX_FACT_LEN) return null to "Ficou longo demais. Me diga em uma frase curta (até $MAX_FACT_LEN letras)."
        if (secretRx.containsMatchIn(f)) return null to "Isso parece um token, senha ou número de cartão. Esse tipo de dado eu não guardo na memória."
        if (room.facts.any { norm(it) == norm(f) }) return null to "Isso eu já lembro neste chat."
        if (room.facts.size >= MAX_FACTS) return null to "Este chat já tem $MAX_FACTS lembranças, que é o limite. Diga \"o que você lembra neste chat?\" e mande esquecer alguma."
        return edit { it.copy(facts = it.facts + f) } to null
    }

    /** Esquece a lembrança de número [n] (começa em 1) do chat atual. */
    fun forget(n: Int): Pair<ChatBook?, String?> {
        val f = room.facts.getOrNull(n - 1) ?: return null to "Não achei a lembrança $n neste chat."
        return edit { it.copy(facts = it.facts - f) } to null
    }

    fun forgetAll(): ChatBook = edit { it.copy(facts = emptyList()) }

    /** Acrescenta uma fala ao chat atual (o Geral não guarda nada). */
    fun say(fromUser: Boolean, text: String, time: Long): ChatBook =
        if (inGeneral || inManual || text.isBlank()) this
        else edit { it.copy(log = (it.log + RoomLine(fromUser, text.take(MAX_LINE_LEN), time)).takeLast(MAX_LINES)) }

    fun clearLog(): ChatBook = edit { it.copy(log = emptyList()) }

    /** Tira a última fala do chat atual se ela for sua (ex.: o pedido "abrir chat casa" não fica no chat de onde você saiu). */
    fun dropDangling(): ChatBook =
        if (room.log.lastOrNull()?.fromUser == true) edit { it.copy(log = it.log.dropLast(1)) } else this

    /**
     * A pergunta bate com alguma lembrança deste chat? Devolve a lembrança.
     * Precisa de duas palavras fortes em comum (ou uma só, longa, em pergunta curta).
     */
    fun recall(question: String): String? {
        val qw = keywords(question)
        if (qw.isEmpty()) return null
        return room.facts.map { f -> f to keywords(f).count { it in qw } }
            .filter { (f, n) -> n >= 2 || (n == 1 && qw.size <= 2 && keywords(f).any { it in qw && it.length >= 6 }) }
            .maxByOrNull { it.second }?.first
    }

    private fun edit(f: (Room) -> Room): ChatBook = copy(rooms = rooms.map { if (it.id == room.id) f(it) else it })

    fun toJson(): String {
        val a = JSONArray()
        rooms.forEach { r ->
            val l = JSONArray()
            r.log.forEach { l.put(JSONObject().put("u", it.fromUser).put("t", it.text).put("h", it.time)) }
            val p = JSONArray()
            r.past.forEach { t ->
                val tl = JSONArray()
                t.lines.forEach { tl.put(JSONObject().put("u", it.fromUser).put("t", it.text).put("h", it.time)) }
                p.put(JSONObject().put("h", t.time).put("l", tl))
            }
            a.put(JSONObject().put("id", r.id).put("n", r.name).put("a", r.about).put("f", JSONArray(r.facts)).put("l", l).put("p", p))
        }
        return JSONObject().put("v", VERSION).put("rooms", a).toString()
    }

    companion object {
        const val GERAL = "geral"
        const val STORM = "storm"
        const val FIREWALL = "firewall"
        const val STORAGE = "storage"
        /** Chat Campo: detector magnético (magnetômetro). */
        const val CAMPO = "campo"
        /** Chat Wallet (1.1.0): gráfico do SOL e saldo de endereços Solana, só leitura. */
        const val WALLET = "wallet"
        /**
         * Chat Orfeu (1.22.0 a 1.42.0). Saiu na 1.43.0: a música foi para o próprio Hélio, no chat inicial (ele dança e
         * abre o pop-up do som). O chat some da lista; se você tinha escrito algo nele, ele fica como um chat comum,
         * com as suas falas, e você apaga quando quiser.
         */
        const val ORFEU = "orfeu"
        /** Chat Manual: fixo (não apaga, volta sozinho), não conta no limite de chats e não guarda nada. */
        const val MANUAL = "manual"
        /** Chat USBc (1.70.0): a porta USB-C e a trava USB. Fixo, sempre presente (antes do Manual) e não conta no limite de chats. */
        const val USBC = "usbc"
        /** Chat Fundos (1.88.0): a ordem do botão de visual. Fixo, sempre presente (antes do Manual) e não conta no limite de chats. */
        const val FUNDOS = "fundos"
        /** Chat Alertas (1.106.0): tudo o que o Hélio achou suspeito, com a chave "Conheço / Não conheço". Fixo, sempre presente (depois dos Fundos) e não conta no limite de chats. */
        const val ALERTAS = "alertas"
        /** Chat Earth (2.5.0): a Terra vista do satélite, para girar e dar zoom. Fixo, sempre presente (depois dos Alertas) e não conta no limite de chats. */
        const val EARTH = "earth"
        /** Versão do arquivo dos chats. 2 = já passou pela chegada do chat Storm; 3 = pela do chat Firewall; 4 = pela do chat Storage; 5 = pela do chat Campo; 6 = pela do chat Wallet. 7 = pela do chat Bots training. 8 = pela do chat Segurança dos sites. 9 = pela do chat Orfeu. 11 = o chat Orfeu saiu (1.43.0). 13 = chegou o chat USBc (1.70.0). 14 = chegou o chat BTC (1.71.0). */
        const val VERSION = 15
        const val MAX_ROOMS = 13
        /** Chats fixos do Zeus que não existem no Hélio Monitor (treino dos bots, sites, BTC e Jogos). Num arquivo vindo de lá, o vazio some. */
        private val ZEUS_ONLY = setOf("bots", "sites", "btc", "jogos")

        /** 1.18.0: chats que não têm a opção de apagar. */
        private val FIXED = setOf(GERAL, MANUAL, WALLET, USBC, FUNDOS, ALERTAS, EARTH)
        /** Chats que não contam no limite (o USBc, os Fundos, os Alertas, o Earth e o Manual). */
        val OUTSIDE_LIMIT = setOf(MANUAL, USBC, FUNDOS, ALERTAS, EARTH)
        fun isFixed(id: String): Boolean = id in FIXED
        const val MAX_FACTS = 50
        const val MAX_LINES = 200
        const val MAX_FACT_LEN = 160
        const val MAX_LINE_LEN = 1200
        /** Últimas conversas guardadas por chat (1.0.0). */
        const val MAX_PAST = 10

        private val secretRx = Regex("(?i)(ghp_|gho_|ghs_|github_pat_|(?:\\d[ .-]?){13,})")
        private val stop = setOf(
            "para", "como", "qual", "quais", "quem", "onde", "quando", "esta", "esse", "essa", "este", "isso", "aqui", "voce", "helio", "sobre", "minha", "meus", "minhas",
            "pela", "pelo", "numa", "mais", "muito", "tambem", "porque", "fica", "ficam", "tenho", "temos", "seja", "sera", "mesmo", "entao", "favor", "pode", "sabe", "dizer", "disse", "lembra", "mesma",
        )

        fun norm(s: String): String =
            com.coffeelabs.monitor.util.HelioText.words(s)

        private fun keywords(s: String): Set<String> = norm(s).split(' ').filter { it.length >= 4 && it !in stop }.toSet()

        private fun cleanName(s: String): String =
            s.trim().trim('"', '“', '”', '.', ',', '!', '?').replace(Regex("\\s+"), " ").take(24).trim().replaceFirstChar { it.uppercase() }

        /** Os chats que já vêm prontos. */
        fun fresh(): ChatBook = ChatBook(
            listOf(
                Room(GERAL, "Geral", "Conversa do dia a dia"),
                Room("casa", "Casa", "Wi-Fi, aparelhos e câmeras"),
                Room("seguranca", "Segurança", "Links, arquivos e alertas"),
                Room(STORM, "Storm", "Revisão de segurança de código"),
                Room(FIREWALL, "Firewall", "Apps barrados e avisos do firewall"),
                Room(STORAGE, "Storage", "Tudo o que o Hélio registra, num lugar só"),
                Room(CAMPO, "Campo", "Detector magnético: ímã, rastreador e fio"),
                Room(WALLET, "Wallet", "Gráfico do SOL e saldo de Solana (só olhar)"),
                Room(USBC, "USBc", "Porta USB-C: o que entra, o modo do cabo e a trava USB"),
                Room(FUNDOS, "Fundos", "A ordem dos visuais do botão de visual"),
                Room(ALERTAS, "Alertas", "O que eu achei suspeito: conheço ou não conheço"),
                Room(EARTH, "Earth", "A Terra vista do satélite: gire, dê zoom ou peça um lugar"),
                Room(MANUAL, "Manual", "Todos os comandos e chats do Hélio"),
            ),
        )

        /**
         * Lê o que foi guardado. Sempre abre no Geral. Qualquer coisa estranha é cortada nos limites.
         * Arquivo de antes do Storm (v1, inclusive backup antigo): ganha o chat Storm uma vez, se couber.
         * Arquivo de antes do chat Firewall (v1 ou v2): ganha o Firewall uma vez, do mesmo jeito.
         * Arquivo de antes do chat Storage (v1 a v3): ganha o Storage uma vez, do mesmo jeito.
         * Arquivo de antes do chat Campo (v1 a v4): ganha o Campo uma vez, do mesmo jeito.
         * Arquivo de antes do chat Wallet (v1 a v5): ganha a Wallet uma vez, do mesmo jeito.
         * Depois disso, se você apagar um deles, ele não volta sozinho.
         * 1.43.0: o chat Orfeu saiu. Nenhum arquivo ganha ele; o que veio guardado vazio some, e o que tem falas ou
         * lembranças suas fica como um chat comum (nada seu é apagado sem você pedir). Um chat seu chamado "Orfeu" fica o seu.
         */
        fun fromJson(s: String): ChatBook {
            val root = JSONObject(s)
            val a = root.getJSONArray("rooms")
            val parsed = (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val f = o.optJSONArray("f") ?: JSONArray()
                val l = o.optJSONArray("l") ?: JSONArray()
                val p = o.optJSONArray("p") ?: JSONArray()
                fun lines(arr: JSONArray) = (0 until arr.length()).map { arr.getJSONObject(it) }.map { RoomLine(it.optBoolean("u"), it.optString("t"), it.optLong("h")) }.takeLast(MAX_LINES)
                Room(
                    o.getString("id"), o.getString("n"), o.optString("a"),
                    (0 until f.length()).map { f.getString(it) }.take(MAX_FACTS),
                    lines(l),
                    (0 until p.length()).map { p.getJSONObject(it) }.map { PastTalk(it.optLong("h"), lines(it.optJSONArray("l") ?: JSONArray())) }
                        .filter { it.lines.isNotEmpty() }.take(MAX_PAST),
                )
            }.distinctBy { it.id }
                // o Orfeu de fábrica, sem nada seu dentro, sai da lista
                .filterNot { it.id == ORFEU && it.facts.isEmpty() && it.log.isEmpty() && it.past.isEmpty() }
                .map { if (it.id == ORFEU) it.copy(about = "Conversas guardadas do antigo chat Orfeu") else it }
                // chats do Zeus que não vieram para o Hélio Monitor: vazios somem; com falas ou lembranças suas, ficam como chat comum
                .filterNot { it.id in ZEUS_ONLY && it.facts.isEmpty() && it.log.isEmpty() && it.past.isEmpty() }
            // o Manual é fixo: o guardado (com o nome que você deu) ou o de fábrica, sempre no fim e sem falas
            val rooms = parsed.filter { it.id !in OUTSIDE_LIMIT }.take(MAX_ROOMS)
            val manual = (parsed.firstOrNull { it.id == MANUAL } ?: fresh().rooms.first { it.id == MANUAL }).copy(facts = emptyList(), log = emptyList(), past = emptyList())
                // você já tinha um chat seu chamado Manual: o fixo vira "Manual do Hélio"
                .let { m -> if (rooms.any { norm(it.name) == norm(m.name) }) m.copy(name = "Manual do Hélio") else m }
            val general = rooms.firstOrNull { it.id == GERAL }?.copy(facts = emptyList(), log = emptyList(), past = emptyList()) ?: fresh().rooms.first()
            val others = rooms.filter { it.id != GERAL }
            val storm = fresh().rooms.first { it.id == STORM }
            val addStorm = root.optInt("v", 1) < 2 && others.none { it.id == STORM || norm(it.name) == norm(storm.name) } && others.size + 1 < MAX_ROOMS
            val withStorm = others + if (addStorm) listOf(storm) else emptyList()
            val wall = fresh().rooms.first { it.id == FIREWALL }
            val addWall = root.optInt("v", 1) < 3 && withStorm.none { it.id == FIREWALL || norm(it.name) == norm(wall.name) } && withStorm.size + 1 < MAX_ROOMS
            val withWall = withStorm + if (addWall) listOf(wall) else emptyList()
            val store = fresh().rooms.first { it.id == STORAGE }
            val addStore = root.optInt("v", 1) < 4 && withWall.none { it.id == STORAGE || norm(it.name) == norm(store.name) } && withWall.size + 1 < MAX_ROOMS
            val withStore = withWall + if (addStore) listOf(store) else emptyList()
            val campo = fresh().rooms.first { it.id == CAMPO }
            val addCampo = root.optInt("v", 1) < 5 && withStore.none { it.id == CAMPO || norm(it.name) == norm(campo.name) } && withStore.size + 1 < MAX_ROOMS
            val withCampo = withStore + if (addCampo) listOf(campo) else emptyList()
            val wallet = fresh().rooms.first { it.id == WALLET }
            val addWallet = root.optInt("v", 1) < 6 && withCampo.none { it.id == WALLET || norm(it.name) == norm(wallet.name) } && withCampo.size + 1 < MAX_ROOMS
            val withWallet = withCampo + if (addWallet) listOf(wallet) else emptyList()
            // USBc (1.70.0): fixo, sempre presente (depois da Wallet). Um chat seu com o mesmo nome fica o seu e o fixo vira "USBc do Hélio".
            val usbc = (parsed.firstOrNull { it.id == USBC } ?: fresh().rooms.first { it.id == USBC })
                .let { u -> if (rooms.any { it.id != USBC && norm(it.name) == norm(u.name) }) u.copy(name = "USBc do Hélio") else u }
            // Fundos (1.88.0): fixo, sempre presente (depois do USBc). Um chat seu com o mesmo nome fica o seu e o fixo vira "Fundos do Hélio".
            val fundos = (parsed.firstOrNull { it.id == FUNDOS } ?: fresh().rooms.first { it.id == FUNDOS })
                .let { f -> if (rooms.any { it.id != FUNDOS && norm(it.name) == norm(f.name) }) f.copy(name = "Fundos do Hélio") else f }
            // Alertas (1.106.0): fixo, sempre presente (depois dos Fundos). Um chat seu com o mesmo nome fica o seu e o fixo vira "Alertas do Hélio".
            val alertas = (parsed.firstOrNull { it.id == ALERTAS } ?: fresh().rooms.first { it.id == ALERTAS })
                .let { a -> if (rooms.any { it.id != ALERTAS && norm(it.name) == norm(a.name) }) a.copy(name = "Alertas do Hélio") else a }
            // Earth (2.5.0): fixo, sempre presente (depois dos Alertas). Um chat seu com o mesmo nome fica o seu e o fixo vira "Earth do Hélio".
            val earth = (parsed.firstOrNull { it.id == EARTH } ?: fresh().rooms.first { it.id == EARTH })
                .let { e -> if (rooms.any { it.id != EARTH && norm(it.name) == norm(e.name) }) e.copy(name = "Earth do Hélio") else e }
            return ChatBook(listOf(general) + withWallet + usbc + fundos + alertas + earth + manual)
        }
    }
}
