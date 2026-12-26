package com.coffeelabs.monitor.data

import java.math.BigDecimal
import java.math.BigInteger
import java.security.MessageDigest

/**
 * Conferência de Bitcoin (1.50.0), sem internet e sem chave: endereço (Base58Check e Bech32/Bech32m, com o tipo e a
 * rede), link "bitcoin:" (BIP-21), fatura Lightning (valor, rede e se já venceu) e a comparação de dois endereços
 * (o golpe do endereço parecido: mesmo começo e mesmo fim, meio diferente). O Hélio nunca guarda o que confere.
 * Lógica pura (sem Android).
 */
object BtcCheck {

    enum class Net(val label: String) { MAIN("rede principal (dinheiro de verdade)"), TEST("rede de teste (não é dinheiro de verdade)"), REGTEST("rede local de teste") }

    enum class Type(val label: String) {
        P2PKH("Legado (começa com 1)"),
        P2SH("Script/multisig (começa com 3)"),
        P2WPKH("SegWit nativo (bc1q)"),
        P2WSH("SegWit de script (bc1q, longo)"),
        TAPROOT("Taproot (bc1p)"),
        FUTURE("SegWit de versão nova"),
    }

    data class Address(val text: String, val valid: Boolean, val net: Net?, val type: Type?, val problem: String?)

    // ---------- endereço ----------

    private const val B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private const val B32 = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    /** Parece um endereço de Bitcoin (para saber se vale conferir)? */
    val addressRx = Regex("(?i)\\b(?:(?:bc|tb|bcrt)1[02-9ac-hj-np-z]{8,87}|[123mn][1-9A-HJ-NP-Za-km-z]{25,34})\\b")

    fun address(raw: String): Address {
        val a = raw.trim()
        val low = a.lowercase()
        return if (low.startsWith("bc1") || low.startsWith("tb1") || low.startsWith("bcrt1")) bech32Address(a) else base58Address(a)
    }

    private fun base58Address(a: String): Address {
        if (a.length !in 25..35 || a.any { it !in B58 }) return Address(a, false, null, null, "tem letra que não existe em endereço de Bitcoin (0, O, I ou l)")
        var n = BigInteger.ZERO
        for (c in a) n = n.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(B58.indexOf(c).toLong()))
        var bytes = n.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
        val zeros = a.takeWhile { it == '1' }.length
        bytes = ByteArray(zeros) + bytes
        if (bytes.size != 25) return Address(a, false, null, null, "o tamanho não fecha: falta ou sobra letra")
        val body = bytes.copyOfRange(0, 21)
        val check = sha256(sha256(body)).copyOfRange(0, 4)
        if (!check.contentEquals(bytes.copyOfRange(21, 25))) return Address(a, false, null, null, "o código de conferência não bate: alguma letra está errada ou foi trocada")
        return when (bytes[0].toInt() and 0xff) {
            0x00 -> Address(a, true, Net.MAIN, Type.P2PKH, null)
            0x05 -> Address(a, true, Net.MAIN, Type.P2SH, null)
            0x6f -> Address(a, true, Net.TEST, Type.P2PKH, null)
            0xc4 -> Address(a, true, Net.TEST, Type.P2SH, null)
            else -> Address(a, false, null, null, "não é de Bitcoin (pode ser de outra moeda parecida)")
        }
    }

    private fun bech32Address(a: String): Address {
        if (a != a.lowercase() && a != a.uppercase()) return Address(a, false, null, null, "mistura maiúscula e minúscula: endereço bc1 é todo de um jeito só")
        val s = a.lowercase()
        val pos = s.lastIndexOf('1')
        val hrp = s.substring(0, pos)
        val data = s.substring(pos + 1).map { B32.indexOf(it) }
        if (data.any { it < 0 } || data.size < 7) return Address(a, false, null, null, "tem letra que não existe em endereço bc1 (b, i, o ou 1 no meio)")
        val pm = polymod(hrpExpand(hrp) + data)
        val variant = when (pm) { 1 -> 1; 0x2bc830a3 -> 2; else -> 0 }
        if (variant == 0) return Address(a, false, null, null, "o código de conferência não bate: alguma letra está errada ou foi trocada")
        val net = when (hrp) { "bc" -> Net.MAIN; "tb" -> Net.TEST; "bcrt" -> Net.REGTEST; else -> null }
        val ver = data[0]
        val prog = convert(data.subList(1, data.size - 6), 5, 8, false) ?: return Address(a, false, null, null, "o conteúdo do endereço não fecha")
        if (ver > 16 || prog.size !in 2..40) return Address(a, false, null, null, "o conteúdo do endereço não fecha")
        if (ver == 0 && variant != 1 || ver != 0 && variant != 2) return Address(a, false, null, null, "versão e conferência não combinam (endereço montado errado)")
        val type = when {
            ver == 0 && prog.size == 20 -> Type.P2WPKH
            ver == 0 && prog.size == 32 -> Type.P2WSH
            ver == 0 -> return Address(a, false, null, null, "tamanho errado para um endereço bc1q")
            ver == 1 && prog.size == 32 -> Type.TAPROOT
            else -> Type.FUTURE
        }
        return Address(a, true, net, type, null)
    }

    private fun polymod(v: List<Int>): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (x in v) {
            val b = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor x
            for (i in 0 until 5) if ((b shr i) and 1 == 1) chk = chk xor gen[i]
        }
        return chk
    }

    private fun hrpExpand(h: String) = h.map { it.code shr 5 } + 0 + h.map { it.code and 31 }

    private fun convert(data: List<Int>, from: Int, to: Int, pad: Boolean): List<Int>? {
        var acc = 0; var bits = 0
        val out = ArrayList<Int>()
        val maxv = (1 shl to) - 1
        for (v in data) {
            if (v < 0 || v shr from != 0) return null
            acc = (acc shl from) or v; bits += from
            while (bits >= to) { bits -= to; out += (acc shr bits) and maxv }
        }
        if (pad) { if (bits > 0) out += (acc shl (to - bits)) and maxv }
        else if (bits >= from || ((acc shl (to - bits)) and maxv) != 0) return null
        return out
    }

    private fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

    // ---------- link bitcoin: (BIP-21) ----------

    data class Uri(val address: Address, val amountBtc: BigDecimal?, val label: String?, val message: String?, val lightning: String?, val warnings: List<String>)

    private val pressure = Regex("(?i)(urgente|agora|imediat|bloquead|suspens|multa|receita federal|policia|dobr|duplic|lucro garantido|garantid|premio|prêmio|sorteio|ganhou|airdrop|resgate|recuper|suporte|verifica[cç][aã]o|libera[cç][aã]o)")

    fun uri(raw: String): Uri? {
        val t = raw.trim()
        if (!t.lowercase().startsWith("bitcoin:")) return null
        val body = t.substring(8)
        val addr = address(body.substringBefore('?'))
        val q = body.substringAfter('?', "").split('&').filter { '=' in it }.associate {
            it.substringBefore('=').lowercase() to runCatching { java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault(it.substringAfter('='))
        }
        val amount = q["amount"]?.let { runCatching { BigDecimal(it) }.getOrNull() }
        val w = ArrayList<String>()
        if (amount != null && amount > BigDecimal("0.1")) w += "Valor alto: ${amount.stripTrailingZeros().toPlainString()} BTC. Confira com quem pediu por outro canal."
        if (q.keys.any { it.startsWith("req-") }) w += "O link exige um recurso que nenhuma carteira comum entende (req-…). Não pague por ele."
        listOfNotNull(q["label"], q["message"]).firstOrNull { pressure.containsMatchIn(it) }?.let { w += "O recado tem cara de pressão ou promessa (\"${it.take(40)}\"). Golpe costuma apressar." }
        return Uri(addr, amount, q["label"]?.take(60), q["message"]?.take(120), q["lightning"], w)
    }

    // ---------- fatura Lightning (BOLT-11) ----------

    data class Invoice(val net: Net?, val amountSat: Long?, val created: Long?, val expires: Long?, val valid: Boolean, val problem: String?)

    val invoiceRx = Regex("(?i)\\b(?:lightning:)?(ln(?:bc|tb|bcrt)[0-9a-z]{20,})\\b")

    fun invoice(raw: String, nowSec: Long): Invoice {
        val s = raw.trim().lowercase().removePrefix("lightning:")
        val pos = s.lastIndexOf('1')
        if (pos < 4) return Invoice(null, null, null, null, false, "não é uma fatura Lightning")
        val hrp = s.substring(0, pos)
        val data = s.substring(pos + 1).map { B32.indexOf(it) }
        if (data.any { it < 0 } || data.size < 7 + 104 + 6) return Invoice(null, null, null, null, false, "a fatura está cortada ou tem letra errada")
        if (polymod(hrpExpand(hrp) + data) != 1) return Invoice(null, null, null, null, false, "o código de conferência não bate: a fatura foi cortada ou mexida")
        val m = Regex("^ln(bcrt|bc|tb)(\\d+)?([munp])?$").find(hrp) ?: return Invoice(null, null, null, null, false, "o começo da fatura não é de Bitcoin")
        val net = when (m.groupValues[1]) { "bc" -> Net.MAIN; "tb" -> Net.TEST; else -> Net.REGTEST }
        val amountSat = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { n ->
            val btc = BigDecimal(n).multiply(when (m.groupValues[3]) { "m" -> BigDecimal("0.001"); "u" -> BigDecimal("0.000001"); "n" -> BigDecimal("0.000000001"); "p" -> BigDecimal("0.000000000001"); else -> BigDecimal.ONE })
            btc.movePointRight(8).setScale(0, java.math.RoundingMode.DOWN).toLong()
        }
        val words = data.subList(0, data.size - 6 - 104)
        var ts = 0L
        for (i in 0 until 7) ts = (ts shl 5) or words[i].toLong()
        var expiry = 3600L
        var i = 7
        while (i + 3 <= words.size) {
            val type = words[i]; val len = (words[i + 1] shl 5) or words[i + 2]
            if (i + 3 + len > words.size) break
            if (type == 6) { var v = 0L; for (k in 0 until len) v = (v shl 5) or words[i + 3 + k].toLong(); expiry = v }
            i += 3 + len
        }
        return Invoice(net, amountSat, ts, ts + expiry, true, if (ts + expiry < nowSec) "já venceu" else null)
    }

    // ---------- dois endereços: o golpe do endereço parecido ----------

    enum class Same { SAME, LOOKALIKE, DIFFERENT }

    /** Mesmo endereço? Parecido de propósito (começo e fim iguais, meio diferente)? Ou outro? */
    fun compare(a: String, b: String): Same = when {
        a.trim() == b.trim() || (a.trim().lowercase().startsWith("bc1") && a.trim().lowercase() == b.trim().lowercase()) -> Same.SAME
        a.trim().take(5).equals(b.trim().take(5), true) && a.trim().takeLast(4).equals(b.trim().takeLast(4), true) -> Same.LOOKALIKE
        else -> Same.DIFFERENT
    }

    /** "bc1qar0s…5mdq": começo e fim, o jeito certo de conferir de olho. */
    fun short(a: String) = if (a.length > 16) a.take(8) + "…" + a.takeLast(6) else a
}
