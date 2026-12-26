package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.BtcSeguranca
import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.BtcCheck
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Segurança do Bitcoin (1.50.0). Duas partes:
 *  - conferir: endereço colado (válido? rede? tipo?), link "bitcoin:", fatura Lightning (valor, venceu?) e dois
 *    endereços (iguais ou parecidos de propósito). Tudo aqui dentro, sem internet; o Hélio não guarda o que confere.
 *  - explicar: "segurança do bitcoin" e os temas (frase, corretora, hardware, endereço, confirmações, taxas, golpes,
 *    celular e contas, privacidade, Lightning, herança).
 */
object BtcSkill {

    const val TOPIC = "Segurança do Bitcoin"

    private val checkWords = Regex("(?i)\\b(confer|confira|valid|verific|checa|cheque|e valido|esta certo|ta certo|endereco|endereço|fatura|invoice|bitcoin|btc|esse|essa|isso)")
    private val compareWords = Regex("(?i)\\b(compar|igual|iguais|mesmo|mesma|bate|batem|diferen)")
    private val hour = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))

    fun answer(raw: String, nowSec: Long = System.currentTimeMillis() / 1000): Reply? {
        check(raw, nowSec)?.let { return it }
        val q = ChatBook.norm(raw)
        BtcSeguranca.pick(q)?.let { return explain(it) }
        return if (BtcSeguranca.overview(q)) overview() else null
    }

    // ---------- conferir ----------

    private fun check(raw: String, nowSec: Long): Reply? {
        val t = raw.trim()
        Regex("(?i)bitcoin:[^\\s]+").find(t)?.let { m -> BtcCheck.uri(m.value)?.let { return uri(it) } }
        BtcCheck.invoiceRx.find(t)?.let { return invoice(BtcCheck.invoice(it.groupValues[1], nowSec), it.groupValues[1]) }
        val found = BtcCheck.addressRx.findAll(t).map { it.value }.distinct().toList()
        if (found.isEmpty()) return null
        // um endereço solto, ou com pedido de conferência; sem isso, é só uma frase que cita um
        val rest = found.fold(t) { acc, a -> acc.replace(a, " ") }.trim()
        if (rest.isNotEmpty() && !checkWords.containsMatchIn(rest) && !compareWords.containsMatchIn(rest)) return null
        if (found.size >= 2) return compare(found[0], found[1])
        return address(BtcCheck.address(found[0]))
    }

    private fun address(a: BtcCheck.Address): Reply {
        val rows = ArrayList<Pair<String, String>>()
        rows += "Endereço" to BtcCheck.short(a.text)
        if (!a.valid) {
            rows += "Válido" to "NÃO 🚨"
            rows += "Por quê" to (a.problem ?: "")
            return Reply(
                "Esse endereço de Bitcoin NÃO é válido: ${a.problem}. Não envie nada para ele; peça o endereço de novo, copiado direto da carteira de quem vai receber.",
                ChatCard("Endereço de Bitcoin", rows, Tone.BAD), next(),
            )
        }
        rows += "Válido" to "sim ✓"
        rows += "Rede" to (a.net?.label ?: "?")
        rows += "Tipo" to (a.type?.label ?: "?")
        rows += "Confira de olho" to "${a.text.take(6)} … ${a.text.takeLast(6)} e o meio também"
        val test = a.net != BtcCheck.Net.MAIN
        val text = if (test) "Endereço válido, mas da ${a.net?.label}. Se alguém está te cobrando dinheiro de verdade nele, tem algo errado."
        else "Endereço válido de Bitcoin (${a.type?.label}). Válido quer dizer sem erro de digitação, não quer dizer que é da pessoa certa: confira o endereço inteiro com quem vai receber, por outro canal, e mande um teste pequeno se o valor for alto."
        return Reply(text, ChatCard("Endereço de Bitcoin", rows, if (test) Tone.NEUTRAL else Tone.GOOD), next())
    }

    private fun compare(a: String, b: String): Reply {
        val va = BtcCheck.address(a); val vb = BtcCheck.address(b)
        val same = BtcCheck.compare(a, b)
        val rows = listOf(
            "1º" to BtcCheck.short(a) + if (va.valid) " ✓" else " (inválido)",
            "2º" to BtcCheck.short(b) + if (vb.valid) " ✓" else " (inválido)",
            "Resultado" to when (same) { BtcCheck.Same.SAME -> "iguais ✓"; BtcCheck.Same.LOOKALIKE -> "PARECIDOS DE PROPÓSITO 🚨"; BtcCheck.Same.DIFFERENT -> "diferentes" },
        )
        val text = when (same) {
            BtcCheck.Same.SAME -> "Os dois endereços são exatamente iguais."
            BtcCheck.Same.LOOKALIKE -> "🚨 Mesmo começo e mesmo fim, mas o meio é diferente. É o golpe do endereço parecido: alguém mandou um valor minúsculo de um endereço que imita o verdadeiro para você copiar do histórico. Use só o endereço que a pessoa te passou direto, nunca o do histórico."
            BtcCheck.Same.DIFFERENT -> "São endereços diferentes (não é o mesmo destino)."
        }
        return Reply(text, ChatCard("Comparar endereços", rows, when (same) { BtcCheck.Same.SAME -> Tone.GOOD; BtcCheck.Same.LOOKALIKE -> Tone.BAD; else -> Tone.NEUTRAL }), next())
    }

    private fun uri(u: BtcCheck.Uri): Reply {
        val rows = ArrayList<Pair<String, String>>()
        rows += "Para" to BtcCheck.short(u.address.text) + if (u.address.valid) " ✓" else " 🚨 inválido"
        rows += "Valor" to (u.amountBtc?.let { "${it.stripTrailingZeros().toPlainString()} BTC (${sats(it)} sats)" } ?: "você escolhe")
        u.label?.let { rows += "Nome" to it }
        u.message?.let { rows += "Recado" to it }
        if (u.lightning != null) rows += "Lightning" to "o link também traz uma fatura Lightning"
        u.warnings.forEach { rows += "⚠️" to it }
        val bad = !u.address.valid
        val text = when {
            bad -> "Esse link de pagamento em Bitcoin aponta para um endereço inválido (${u.address.problem}). Não pague."
            u.warnings.isNotEmpty() -> "Link de pagamento em Bitcoin com ${u.warnings.size} ponto(s) de atenção. O Hélio não paga nada: só confere."
            else -> "Link de pagamento em Bitcoin com endereço válido. Confira o endereço e o valor com quem cobrou antes de pagar."
        }
        return Reply(text, ChatCard("Pagamento em Bitcoin", rows, if (bad) Tone.BAD else if (u.warnings.isNotEmpty()) Tone.NEUTRAL else Tone.GOOD), next())
    }

    private fun invoice(i: BtcCheck.Invoice, raw: String): Reply {
        if (!i.valid) return Reply("Essa fatura Lightning não fecha: ${i.problem}. Peça outra a quem cobrou.", ChatCard("Fatura Lightning", listOf("Fatura" to BtcCheck.short(raw), "Válida" to "NÃO 🚨"), Tone.BAD), next())
        val rows = ArrayList<Pair<String, String>>()
        rows += "Fatura" to BtcCheck.short(raw)
        rows += "Rede" to (i.net?.label ?: "?")
        rows += "Valor" to (i.amountSat?.let { "%,d sats".format(Locale("pt", "BR"), it) + " (" + BigDecimal(it).movePointLeft(8).stripTrailingZeros().toPlainString() + " BTC)" } ?: "sem valor: você escolhe (cuidado)")
        i.created?.let { rows += "Criada" to hour.format(Date(it * 1000)) }
        i.expires?.let { rows += "Vence" to hour.format(Date(it * 1000)) + if (i.problem != null) " (VENCIDA)" else "" }
        val text = when {
            i.problem != null -> "Essa fatura Lightning já venceu. Não tente pagar; peça outra."
            i.amountSat == null -> "Fatura Lightning válida, mas sem valor: quem paga escolhe quanto. Confirme o valor com quem cobrou."
            i.net != BtcCheck.Net.MAIN -> "Fatura válida, mas da ${i.net?.label}."
            else -> "Fatura Lightning válida. Confira se o valor é o combinado: pagou, não volta."
        }
        return Reply(text, ChatCard("Fatura Lightning", rows, if (i.problem != null) Tone.BAD else Tone.GOOD), next())
    }

    private fun sats(btc: BigDecimal) = "%,d".format(Locale("pt", "BR"), btc.movePointRight(8).toLong())

    private fun next() = listOf(
        ChatAction("Conferir endereço", ChatAction.Kind.ASK, query = "segurança do bitcoin: endereço"),
        ChatAction("Golpes com Bitcoin", ChatAction.Kind.ASK, query = "golpes de bitcoin"),
    )

    // ---------- explicar ----------

    private val actionQuery = mapOf(
        "frase" to "frase de recuperacao do bitcoin", "custodia" to "bitcoin na corretora ou carteira propria",
        "hardware" to "hardware wallet do bitcoin", "endereco" to "segurança do bitcoin: endereço",
        "tipos" to "bitcoin legado segwit taproot", "confirmacoes" to "confirmacoes do bitcoin", "taxas" to "taxas do bitcoin",
        "golpes" to "golpes de bitcoin", "celular" to "2fa e sim swap no bitcoin", "privacidade" to "privacidade do bitcoin",
        "lightning" to "lightning do bitcoin", "heranca" to "heranca do bitcoin",
    )

    fun overview(): Reply = Reply(
        "O básico da segurança do Bitcoin, em seis regras. Toque num tema para o resto, ou cole um endereço, um link \"bitcoin:\" ou uma fatura Lightning que eu confiro.",
        ChatCard(TOPIC, BtcSeguranca.basics.mapIndexed { i, b -> "${i + 1}. $b" to "" }, Tone.NEUTRAL, limit = 6),
        BtcSeguranca.topics.map { ChatAction(it.title, ChatAction.Kind.ASK, query = actionQuery[it.id] ?: it.title) },
    )

    fun explain(t: BtcSeguranca.Topic): Reply {
        val others = BtcSeguranca.topics.filter { it.id != t.id }.take(3)
        return Reply(
            t.answer,
            ChatCard(t.title, t.todo.map { "• $it" to "" }, Tone.NEUTRAL, limit = 8),
            others.map { ChatAction(it.title, ChatAction.Kind.ASK, query = actionQuery[it.id] ?: it.title) } +
                ChatAction("Tudo sobre segurança do Bitcoin", ChatAction.Kind.ASK, query = "segurança do bitcoin"),
        )
    }
}
