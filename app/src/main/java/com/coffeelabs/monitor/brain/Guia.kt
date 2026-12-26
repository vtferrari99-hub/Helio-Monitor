package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.util.HelioText

/**
 * O guia do app: no Zeus era o Hélio, da Família Atômica, o ajudante que mostrava onde fica cada coisa. No Hélio Monitor
 * ele é o próprio app: mostra o caminho e repara em quais chats e abas você abre e em que parte do dia, para sugerir na
 * hora certa.
 *
 * O que ele guarda é só a contagem: qual lugar, em qual parte do dia, em quais dias (os últimos 21). Nenhuma conversa,
 * nenhum conteúdo, nada sai do celular. A contagem fica trancada com uma chave do chip. Dá para ver o que ele aprendeu,
 * mandar esquecer e mandar parar de observar.
 *
 * Aqui fica só a regra (sem tela e sem Android), para poder ser testada.
 */
object Guia {
    const val BOT = "Hélio"

    /** Parte do dia. Um costume vale para a parte do dia em que ele acontece. */
    enum class Period(val label: String) {
        MADRUGADA("de madrugada"), MANHA("de manhã"), TARDE("à tarde"), NOITE("à noite");

        companion object {
            fun of(hour: Int): Period = when (hour) {
                in 0..5 -> MADRUGADA
                in 6..11 -> MANHA
                in 12..17 -> TARDE
                else -> NOITE
            }
        }
    }

    /** Um lugar do app: [id] do chat ou da aba, o nome que aparece na lista de chats e as palavras que levam até ele. */
    class Place(val id: String, val label: String, val room: Boolean, val what: String, val keys: List<String>)

    val places: List<Place> = listOf(
        Place("wallet", "Wallet", true, "saldo, receber, enviar, trocar e o bot da carteira", listOf("wallet", "carteira", "saldo", "usdc", "solana", "cripto", "receber", "enviar", "trocar", "extrato", "estoque", "subcarteira")),
        Place("firewall", "Firewall", true, "os apps com a internet barrada", listOf("firewall", "barrar", "barrado", "barrados", "bloquear a internet", "internet do app", "apps bloqueados")),
        Place("storm", "Storm", true, "o revisor de código", listOf("storm", "codigo", "revisor", "revisar codigo", "kotlin", "java")),
        Place("campo", "Campo", true, "o detector de ímã, a caça ao rastreador e a varredura de quarto", listOf("campo", "ima", "magnetico", "detector", "cacar rastreador", "varredura de quarto", "varredura do carro")),
        Place("fundos", "Fundos", true, "a ordem dos visuais do botão de visual (dia, anoitecer, noite, espaço, chuva e buraco negro)", listOf("fundos", "fundo", "ordem dos fundos", "visuais", "plano de fundo", "planos de fundo")),
        Place("alertas", "Alertas", true, "tudo o que eu achei suspeito, com a chave \"conheço\" ou \"não conheço\" ao lado", listOf("chat alertas", "central de alertas", "suspeitos", "coisas suspeitas", "conheco ou nao conheco")),
        Place("earth", "Earth", true, "a Terra vista do satélite, para girar, dar zoom e ir a qualquer lugar", listOf("earth", "globo", "planeta terra", "mapa do mundo", "terra ao vivo")),
        Place("usbc", "USBc", true, "a porta USB-C: o que entra, o modo do cabo e a trava USB", listOf("usbc", "usb", "porta usb", "trava usb", "pen drive", "pendrive", "cabo usb")),
        Place("seguranca", "Segurança", true, "o radar Bluetooth, o NFC e as redes Wi-Fi por perto", listOf("seguranca", "radar", "bluetooth", "nfc", "rastreador")),
        Place("casa", "Casa", true, "o Wi-Fi de casa, os aparelhos conectados, o roteador e as câmeras", listOf("casa", "wifi", "wi-fi", "wi fi", "roteador", "aparelhos", "camera", "cameras", "rede de casa")),
        Place("storage", "Storage", true, "os dados que o Hélio guarda, as Gavetas e o que ele aprendeu", listOf("storage", "gavetas", "gaveta", "cofre", "arquivos guardados", "dados do helio")),
        Place("manual", "Manual", true, "todos os comandos e chats do Hélio, com busca", listOf("manual", "comandos", "lista de comandos", "ajuda")),
        Place("notificacoes", "Notificações", false, "as notificações das últimas 24 horas, trancadas", listOf("notificacoes", "notificacao", "avisos do celular")),
        Place("apis", "Conectores", false, "os conectores do Hélio (liga e desliga) e o diário de chamadas", listOf("apis", "api do helio", "apis do helio", "conector", "conectores", "diario de chamadas")),
        Place("segundo-plano", "Segundo plano", false, "o que cada app faz escondido e as portas abertas", listOf("segundo plano", "portas", "portas abertas", "apps escondidos", "consumo em segundo plano")),
    )

    fun place(id: String?): Place? = places.firstOrNull { it.id == id }

    /**
     * O que o Hélio já viu. [on] = pode observar. [seen] = para cada "lugar:parte do dia", os dias em que você abriu
     * (número do dia, sem hora), sem repetir, só os últimos [KEEP].
     */
    class State(val on: Boolean = true, val seen: Map<String, List<Int>> = emptyMap())

    private const val KEEP = 21
    /** Um costume só vale com pelo menos [MIN_DAYS] dias diferentes dentro dos últimos [WINDOW]. */
    const val MIN_DAYS = 3
    const val WINDOW = 14

    private fun key(id: String, period: Period) = id + ":" + period.ordinal

    /** Guarda como texto curto: "1|wallet:1=20790,20791;bots:3=20788". */
    fun text(s: State): String =
        (if (s.on) "1" else "0") + "|" + s.seen.entries.filter { it.value.isNotEmpty() }.joinToString(";") { it.key + "=" + it.value.joinToString(",") }

    /** Lê o texto guardado. Qualquer pedaço estranho é ignorado (nunca quebra). */
    fun parse(text: String?): State {
        if (text.isNullOrBlank() || '|' !in text) return State()
        val on = text.substringBefore('|') != "0"
        val seen = HashMap<String, List<Int>>()
        for (part in text.substringAfter('|').split(';')) {
            val k = part.substringBefore('=', "")
            val id = k.substringBefore(':', "")
            val per = k.substringAfter(':', "").toIntOrNull()
            if (place(id) == null || per == null || per !in Period.values().indices) continue
            val days = part.substringAfter('=', "").split(',').mapNotNull { it.toIntOrNull() }.distinct().sorted().takeLast(KEEP)
            if (days.isNotEmpty()) seen[k] = days
        }
        return State(on, seen)
    }

    /** Você abriu o lugar [id] agora ([hour] 0..23, [day] = número do dia). Parado, ou lugar desconhecido, não anota. */
    fun record(s: State, id: String?, hour: Int, day: Int): State {
        val p = place(id) ?: return s
        if (!s.on) return s
        val k = key(p.id, Period.of(hour))
        val days = (s.seen[k].orEmpty() + day).distinct().sorted().takeLast(KEEP)
        return State(true, s.seen + (k to days))
    }

    private fun recent(s: State, id: String, period: Period, day: Int): List<Int> =
        s.seen[key(id, period)].orEmpty().filter { it in (day - WINDOW + 1)..day }

    /**
     * O seu costume nesta parte do dia: o lugar que você mais abriu nos últimos [WINDOW] dias, se foram pelo menos
     * [MIN_DAYS] dias diferentes. Empate: o aberto mais recentemente. null = ainda não dá para dizer.
     */
    fun habit(s: State, hour: Int, day: Int): Place? {
        val period = Period.of(hour)
        return places
            .map { it to recent(s, it.id, period, day) }
            .filter { it.second.size >= MIN_DAYS }
            .maxWithOrNull(compareBy({ it.second.size }, { it.second.last() }))
            ?.first
    }

    /** O que o Hélio aprendeu, em frases: um costume por parte do dia. */
    fun lessons(s: State, day: Int): List<String> = Period.values().toList().mapNotNull { per ->
        val hour = when (per) { Period.MADRUGADA -> 2; Period.MANHA -> 8; Period.TARDE -> 14; Period.NOITE -> 20 }
        val p = habit(s, hour, day) ?: return@mapNotNull null
        val days = recent(s, p.id, per, day).size
        per.label.replaceFirstChar { it.uppercaseChar() } + " você costuma abrir " + name(p) + " (" + days + " dias nas últimas duas semanas)."
    }

    private fun name(p: Place) = (if (p.room) "o chat " else "a aba ") + p.label

    /** Como chegar no lugar. */
    fun where(p: Place): String {
        val how = if (p.room) "Abra a lista de chats e toque em " + p.label + ", ou diga \"abrir chat " + p.label.lowercase() + "\"."
        else "Abra a lista de chats e toque em " + p.label + "."
        return p.label + ": " + p.what + ". " + how
    }

    /** O lugar de que a frase fala (frase já sem acento e em minúsculas). Vence a palavra mais comprida. null = não sei. */
    fun find(plain: String): Place? {
        val t = " " + plain.trim() + " "
        var best: Place? = null
        var size = 0
        for (p in places) for (k in p.keys) {
            if (k.length > size && (" $k " in t || " $k? " in t || " $k. " in t)) { best = p; size = k.length }
        }
        return best
    }

    /** Frase de navegação ("onde fica o firewall?"): devolve o que vem depois da pergunta. null = não é pergunta de caminho. */
    private val ASK = Regex("^(?:helio[,:]?\\s+)?(?:onde\\s+ficam?|como\\s+(?:eu\\s+)?(?:chego|abro|acesso|entro)|em\\s+(?:que|qual)\\s+(?:chat|aba)|qual\\s+(?:chat|aba))\\s+(.+)$")
    fun asked(raw: String): String? = ASK.find(HelioText.plain(raw).trim().trimEnd('?', '.', '!'))?.groupValues?.get(1)

    /** O aviso do costume, para o balão do Hélio. */
    fun hint(p: Place, period: Period): String =
        period.label.replaceFirstChar { it.uppercaseChar() } + " você costuma abrir " + name(p) + ". " +
            (if (p.room) "É só dizer \"abrir chat " + p.label.lowercase() + "\"." else "Ela está na lista de chats.")
}
