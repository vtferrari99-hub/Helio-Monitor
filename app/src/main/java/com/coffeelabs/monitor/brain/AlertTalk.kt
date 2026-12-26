package com.coffeelabs.monitor.brain

/**
 * "Falar com o Hélio" num aviso: o Hélio traz o aviso para a conversa, explica e já vai atrás dos fatos.
 * Lógica pura (sem Android), para dar para testar.
 *
 * - abre com o aviso inteiro (hora, gravidade, título e texto), para a conversa saber do que se trata;
 * - os pedidos citados no aviso ('me diga "o que mudou nos arquivos"') viram botões, e o primeiro já roda sozinho;
 * - sem pedido citado, oferece o status de segurança;
 * - fica no histórico da conversa: "foi o whatsapp?", "isso é perigoso?" seguem o assunto.
 */
object AlertTalk {
    private val quoted = Regex("[\"“]([^\"”\\n]{3,60})[\"”]")

    /** Pedidos citados no texto do aviso (até 3). */
    fun commands(text: String): List<String> =
        quoted.findAll(text).map { it.groupValues[1].trim().trimEnd('.', '!', '?') }
            .filter { it.isNotBlank() && it.split(' ').size <= 8 }.distinct().take(3).toList()

    /** [topic] = pedido que vira o assunto da conversa ("verifique" roda ele). */
    data class Opening(val text: String, val buttons: List<Pair<String, String>>, val run: String?, val topic: String? = null)

    private val ipRx = Regex("\\((\\d{1,3}(?:\\.\\d{1,3}){3})\\)")

    /** Aviso de aparelho novo na rede (1.57.0): o endereço dele, "" quando são vários, null quando é outro aviso. */
    fun lanNew(a: HelioAlert): String? {
        if (!a.key.startsWith("lan:")) return null
        val t = a.title.lowercase()
        if ("aparelho novo" !in t && "aparelhos novos" !in t) return null
        return ipRx.find(a.text)?.groupValues?.get(1) ?: ""
    }

    /** O aviso de aparelho novo: a conversa fica nele ("verifique", "não conheço", "é de casa" valem para o aparelho). */
    private fun lanOpening(a: HelioAlert, hhmm: String, ip: String): Opening {
        val one = ip.isNotEmpty()
        val text = buildString {
            append("Sobre o aviso das $hhmm (${AlertBook.toneLabel(a.tone).lowercase()}): ${a.title}")
            if (a.text.isNotBlank()) append("\n").append(a.text)
            append("\n\n")
            append(
                if (one) "Foi alguém da casa? Se não reconhece, eu investigo esse aparelho agora: diga \"verifique\" ou toque em \"O que é esse aparelho?\". Se for de casa, diga \"é de casa\"; se não, \"não conheço\"."
                else "Quer ver quem são? Diga \"verifique\" que eu mostro os aparelhos novos, com a ficha de cada um.",
            )
        }
        val buttons = if (one) listOf(
            "O que é esse aparelho?" to LAN_FOCUS + ip,
            "É de casa" to "o aparelho $ip é de casa",
            "Não conheço" to "não conheço o aparelho $ip",
            "Quem está no Wi-Fi?" to "quem está no meu wi-fi?",
        ) else listOf(
            "Ver os novos" to LAN_MANY,
            "Quem está no Wi-Fi?" to "quem está no meu wi-fi?",
            "Histórico da rede" to "histórico da rede",
        )
        // nada roda sozinho: a varredura leva uns segundos e a pergunta "foi alguém da casa?" vem antes
        return Opening(text, buttons, null, if (one) LAN_FOCUS + ip else LAN_MANY)
    }

    /** Os mesmos de LanSkill.FOCUS e LanSkill.FOCUS_MANY (o cérebro não depende da conversa). */
    const val LAN_FOCUS = "investigar o aparelho "
    const val LAN_MANY = "aparelhos novos na rede"

    /** [hhmm] = hora do aviso já formatada ("08:24"). */
    fun opening(a: HelioAlert, hhmm: String): Opening {
        lanNew(a)?.let { return lanOpening(a, hhmm, it) }
        val cmds = commands(a.text)
        val run = cmds.firstOrNull()
        val text = buildString {
            append("Sobre o aviso das $hhmm (${AlertBook.toneLabel(a.tone).lowercase()}): ${a.title}")
            if (a.text.isNotBlank()) append("\n").append(a.text)
            append("\n\n")
            append(
                when {
                    run != null -> "Vou ver agora o que aconteceu. Depois me conta: foi você ou algum app que você usa?"
                    a.tone >= 2 -> "Isso pede atenção já. Foi você? Se não reconhece, eu faço o status de segurança agora."
                    else -> "Foi você? Se não reconhece, eu verifico a segurança do celular."
                },
            )
        }
        val buttons = cmds.drop(1).map { it.replaceFirstChar { c -> c.uppercase() } to it } +
            ("Status de segurança" to "status de segurança")
        return Opening(text, buttons.distinctBy { it.second }.take(4), run)
    }
}
