package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.CardCheck

/**
 * Cartão no chat (1.55.0). Número de cartão válido escrito na conversa: o Hélio esconde o número (não mostra nem
 * guarda) e diz a bandeira, o tamanho, o Luhn e se é número de teste. "valida o cartão …" com número inválido diz o
 * porquê. Válido quer dizer só o formato: não diz se o cartão existe, se está ativo ou se tem limite.
 */
object CardSkill {

    /** O balão do que você escreveu, sem o número. */
    fun hidden(cards: List<CardCheck.Card>) = "•••• (número de cartão escondido: " + cards.joinToString(", ") { "${it.brand?.label ?: "?"} final ${it.last4}" } + ")"

    /** Resposta para cartão(ões) válido(s) que você escreveu. */
    fun valid(cards: List<CardCheck.Card>): Reply {
        val rows = cards.flatMap { c ->
            listOf(
                "Bandeira" to (c.brand?.label ?: "?"),
                "Final" to c.last4,
                "Tamanho" to "${c.length} dígitos ✓",
                "Luhn" to "confere ✓",
                "Teste" to if (c.test) "sim: número de teste público" else "não: parece cartão de verdade",
            )
        }
        val real = cards.any { !it.test }
        val text = (if (cards.size == 1) "Número de cartão ${cards[0].brand?.label} válido no formato" else "${cards.size} números de cartão válidos no formato (${CardCheck.brands(cards)})") +
            (if (real) ". Escondi o número: não mostrei nem guardei na conversa. Válido quer dizer bandeira, tamanho e conta de Luhn certos; não diz se o cartão existe, está ativo ou tem limite. Nunca mande número de cartão por mensagem, e-mail ou print."
            else ". É número de teste público (Stripe, Cielo…): não serve para comprar nada. Escondi mesmo assim.")
        return Reply(text, ChatCard("Cartão", rows, if (real) Tone.NEUTRAL else Tone.GOOD), listOf(ChatAction("Como o Hélio confere cartão", ChatAction.Kind.ASK, query = "como o helio confere cartao")))
    }

    private val verbRx = Regex("^(?:h[eé]lio )?(?:valida|valide|validar|confere|confira|conferir|verifica|verifique|checa|cheque) (?:o |esse |este |meu |um )?(?:numero (?:do |de )?)?(?:cartao|card)\\b")
    private val howRx = Regex("^(?:como (?:o h[eé]lio )?(?:confere|valida|verifica) (?:o )?cartao|o que e (?:o )?luhn|luhn)\\??$")
    private val numRx = Regex("\\d[\\d -]{10,24}\\d")

    /** "valida o cartão 1234…" com número inválido, ou "como o hélio confere cartão?". Número válido não chega aqui (o chat esconde antes). */
    fun answer(raw: String): Reply? {
        val q = ChatBook.norm(raw)
        if (howRx.matches(q)) return how()
        val m = numRx.find(raw)
        val asks = verbRx.containsMatchIn(q)
        if (m == null) return if (asks) Reply("Mande o número do cartão (com ou sem espaços) que eu confiro bandeira, tamanho e a conta de Luhn, sem guardar. Melhor ainda: confira só no app do banco.") else null
        // número sem pedido nem a palavra cartão: é outra coisa (telefone, pedido, código)
        if (!asks && "cartao" !in q && "card" !in q) return null
        val c = CardCheck.check(m.value.trim()) ?: return if (asks) Reply("Isso não tem formato de cartão (cartão tem de 12 a 19 dígitos).") else null
        if (c.valid) return valid(listOf(c))
        return Reply(
            "Esse número NÃO é um cartão válido: ${c.problem}.",
            ChatCard("Cartão", listOf("Bandeira" to (c.brand?.label ?: "nenhuma conhecida"), "Tamanho" to "${c.length} dígitos", "Luhn" to if (c.luhn) "confere" else "NÃO confere ✗"), Tone.BAD),
        )
    }

    fun how() = Reply(
        "O Hélio confere três coisas, sem internet e sem guardar o número: a bandeira pelo começo (Visa 4; Mastercard 51–55 e 2221–2720; " +
            "Amex 34/37; Elo, Hipercard, Diners, Discover, JCB, UnionPay), o tamanho certo da bandeira e a conta de Luhn (o último dígito confere os outros; " +
            "pega digitação errada). Também reconhece os números de teste públicos. Isso aparece no Raio-Z das APIs, no Console, no arquivo OpenAPI, nos documentos enviados e aqui no chat.",
    )
}
