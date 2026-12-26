package com.coffeelabs.monitor.data

/**
 * Número de cartão (1.55.0): bandeira pelo começo do número (BIN), tamanho certo da bandeira e conta de Luhn. Os três
 * juntos = "cartão válido" no formato (não diz se o cartão existe, se está ativo ou se tem limite). Separa os números
 * de teste conhecidos (Stripe, Adyen, Cielo, PayPal…) dos de verdade. Nada é guardado: quem chama recebe a bandeira e
 * os 4 últimos, nunca o número. Lógica pura (sem Android).
 */
object CardCheck {

    enum class Brand(val label: String, val lengths: IntRange) {
        ELO("Elo", 16..16),
        HIPERCARD("Hipercard", 16..19),
        AMEX("American Express", 15..15),
        DINERS("Diners", 14..19),
        DISCOVER("Discover", 16..19),
        JCB("JCB", 16..19),
        UNIONPAY("UnionPay", 16..19),
        MASTER("Mastercard", 16..16),
        VISA("Visa", 13..19),
    }

    data class Card(val brand: Brand?, val length: Int, val luhn: Boolean, val test: Boolean, val last4: String) {
        /** Bandeira conhecida, tamanho dela e Luhn certo. */
        val valid get() = brand != null && luhn && length in brand.lengths
        val problem: String? get() = when {
            !luhn -> "a conta de conferência (Luhn) não fecha: algum dígito está errado"
            brand == null -> "o começo do número não é de nenhuma bandeira conhecida"
            length !in brand.lengths -> "${brand.label} tem ${brand.lengths.first}${if (brand.lengths.last != brand.lengths.first) " a ${brand.lengths.last}" else ""} dígitos, este tem $length"
            else -> null
        }
    }

    /** Elo vem antes de Visa e Master: os começos dela caem dentro deles. */
    private val elo = listOf("401178", "401179", "438935", "457631", "457632", "431274", "451416", "457393", "504175", "506699", "5067", "509", "627780", "636297", "636368", "650", "6516", "6550")

    fun brand(d: String): Brand? {
        fun p(n: Int) = d.take(n).toIntOrNull() ?: -1
        return when {
            elo.any { d.startsWith(it) } -> Brand.ELO
            d.startsWith("606282") || d.startsWith("3841") -> Brand.HIPERCARD
            d.startsWith("34") || d.startsWith("37") -> Brand.AMEX
            d.startsWith("36") || d.startsWith("38") || d.startsWith("39") || p(3) in 300..305 -> Brand.DINERS
            d.startsWith("6011") || d.startsWith("65") || p(3) in 644..649 -> Brand.DISCOVER
            p(4) in 3528..3589 -> Brand.JCB
            d.startsWith("62") -> Brand.UNIONPAY
            p(2) in 51..55 || p(4) in 2221..2720 -> Brand.MASTER
            d.startsWith("4") -> Brand.VISA
            else -> null
        }
    }

    fun luhn(d: String): Boolean {
        if (d.length < 12 || d.any { !it.isDigit() } || d.all { it == d[0] }) return false
        var sum = 0
        d.reversed().forEachIndexed { i, c -> var n = c - '0'; if (i % 2 == 1) { n *= 2; if (n > 9) n -= 9 }; sum += n }
        return sum % 10 == 0
    }

    /** Números de teste públicos (Stripe, Adyen, Cielo, PayPal, Braintree, Visa/Master de homologação). */
    private val tests = setOf(
        "4111111111111111", "4242424242424242", "4000056655665556", "4012888888881881", "4222222222222", "4000000000000002",
        "4000000000009995", "4000002500003155", "4000000000003220", "4917610000000000", "4988438843884305", "4444333322221111",
        "4012001037141112", "4000000000000077", "4000000000000010", "4005550000000001", "4917484589897107",
        "5555555555554444", "5200828282828210", "5105105105105100", "2223003122003222", "5454545454545454", "5431111111111111",
        "5555444433331111", "2222400010000008", "5101180000000007", "5100290029002909",
        "378282246310005", "371449635398431", "378734493671000", "370000000000002", "343434343434343",
        "6011111111111117", "6011000990139424", "6445644564456445", "3056930009020004", "36227206271667", "30569309025904",
        "3566002020360505", "3530111333300000", "6200000000000005", "6062825624254001", "6062826786276634",
        "6362970000457013", "5066991111111118", "4389351648020055", "5067224275805500",
    )

    /** O número limpo (só dígitos) de um texto que é só o cartão, com espaço ou traço entre os blocos. */
    private val shape = Regex("^\\d{4}([ -]?\\d{2,6}){2,4}$|^\\d{12,19}$")

    fun check(raw: String): Card? {
        val t = raw.trim()
        if (!shape.matches(t)) return null
        val d = t.filter { it.isDigit() }
        if (d.length !in 12..19) return null
        return Card(brand(d), d.length, luhn(d), d in tests, d.takeLast(4))
    }

    /** Cartões válidos (bandeira + tamanho + Luhn) soltos num texto. Repetidos contam uma vez. */
    fun find(text: String): List<Card> {
        val rx = Regex("(?<![\\d.,/])(\\d{4}(?:[ -]\\d{4}){2}[ -]\\d{1,7}|\\d{4}[ -]\\d{6}[ -]\\d{4,5}|\\d{13,19})(?![\\d.,/]\\d)")
        return rx.findAll(text).mapNotNull { m -> check(m.value)?.takeIf { it.valid } }
            .distinctBy { it.brand to it.last4 to it.length }.toList()
    }

    /** "Visa (2), Mastercard": as bandeiras de uma lista. */
    fun brands(cards: List<Card>): String = cards.groupBy { it.brand?.label ?: "?" }.entries.joinToString(", ") { (b, l) -> if (l.size > 1) "$b (${l.size})" else b }
}
