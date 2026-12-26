package com.coffeelabs.monitor.data

import java.math.BigDecimal
import java.net.URLDecoder

/** O que saiu de um QR de pagamento: para quem, em qual moeda, quanto (se o QR disser) e o recado de quem gerou. */
data class QrPayment(val to: String, val asset: SendAsset? = null, val amount: String? = null, val note: String? = null)

/**
 * Leitura do QR na aba Enviar (1.11.2). O QR só PREENCHE o formulário: nada é enviado por causa dele, e todas as
 * travas de sempre continuam (limites em reais, conferência das 4 primeiras e 4 últimas letras de endereço novo,
 * revisão e digital). Aceita:
 *  - um endereço Solana puro;
 *  - o pedido de transferência do Solana Pay: solana:<endereço>?amount=1.5&spl-token=<moeda>&label=…&message=…
 * Qualquer outro QR é lido e explicado ([explain]): Pix, Ethereum/Base, Bitcoin, link, texto. O Hélio diz qual
 * pagamento o QR pede (para quem, quanto, por onde) e não preenche nada.
 * Recusa, com o motivo:
 *  - QR que pede para abrir um link e assinar o que o site mandar (solana:https://…): o Hélio nunca assina transação
 *    montada por terceiros a partir de um QR;
 *  - moeda que a Wallet não envia, outra rede (Ethereum, Bitcoin), Pix, site ou texto solto.
 * O recado que vem no QR é texto de quem gerou: aparece marcado como tal e cortado, e não muda nada no envio.
 * Conta pura: dá para testar sem Android.
 */
object QrPay {

    const val MAX_LEN = 600
    const val NOTE_LEN = 80

    fun parse(raw: String): Pair<QrPayment?, String?> {
        val text = raw.trim()
        if (text.isEmpty()) return null to "O QR veio vazio."
        if (text.length > MAX_LEN) return null to "Esse QR é grande demais para ser um endereço: não usei."
        if (WalletLogic.validAddress(text)) return QrPayment(text) to null

        // não é da rede Solana: o Hélio diz qual pagamento o QR pede (Pix, Ethereum, Bitcoin…) e por que não preencheu
        if (!text.lowercase().startsWith("solana:")) return null to explain(text)

        val body = text.substring(7)
        if (body.lowercase().let { it.startsWith("http") || it.startsWith("//") } || body.contains("://"))
            return null to "Esse QR pede para abrir um link e assinar o que o site mandar. O Hélio não assina transação montada por terceiros: não usei."

        val to = body.substringBefore('?').trim()
        if (!WalletLogic.validAddress(to)) return null to "O endereço desse QR não é um endereço Solana válido."

        val params = LinkedHashMap<String, String>()
        for (part in body.substringAfter('?', "").split('&')) {
            if (part.isEmpty()) continue
            val k = part.substringBefore('=').lowercase()
            val v = runCatching { URLDecoder.decode(part.substringAfter('=', ""), "UTF-8") }.getOrNull() ?: return null to "Esse QR veio mal escrito: não usei."
            // parâmetro repetido é jeito de confundir quem lê: recusa
            if (params.put(k, v) != null) return null to "Esse QR repete o campo \"$k\": não usei."
        }

        val token = params["spl-token"]
        val asset = when {
            token == null -> SendAsset.SOL
            token == WalletLogic.USDC_MINT -> SendAsset.USDC
            token == WalletLogic.USDT_MINT -> SendAsset.USDT
            else -> return null to "Esse QR pede uma moeda que a Wallet do Hélio não envia (só SOL, USDC e USDT; cópias do USDT com outro endereço não valem)."
        }

        val amount = params["amount"]?.let { a ->
            // o padrão manda número com ponto, sem sinal e sem notação científica
            if (!Regex("^\\d{1,12}(\\.\\d{1,9})?$").matches(a)) return null to "O valor desse QR não é um número simples: não usei."
            val bd = BigDecimal(a)
            if (bd.signum() <= 0) return null to "O valor desse QR é zero: não usei."
            if (bd.stripTrailingZeros().scale() > asset.decimals) return null to "O valor desse QR tem casas demais para ${asset.label}: não usei."
            bd.stripTrailingZeros().toPlainString().replace('.', ',')
        }

        val note = listOfNotNull(params["label"], params["message"]).joinToString(" · ") { clean(it) }.trim().take(NOTE_LEN).ifEmpty { null }
        return QrPayment(to, asset, amount, note) to null
    }

    private fun br(v: java.math.BigDecimal): String = v.stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }.toPlainString().replace('.', ',')
    private fun short(addr: String): String = if (addr.length > 14) addr.take(6) + "…" + addr.takeLast(4) else addr
    private fun query(q: String): Map<String, String> = q.split('&').filter { it.isNotEmpty() }.associate {
        it.substringBefore('=').lowercase() to (runCatching { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrNull() ?: "")
    }
    private fun number(s: String?): java.math.BigDecimal? =
        s?.takeIf { Regex("^\\d{1,40}(\\.\\d{1,30})?([eE]\\+?\\d{1,2})?$").matches(it) }?.let { runCatching { java.math.BigDecimal(it) }.getOrNull() }?.takeIf { it.signum() > 0 }

    /**
     * 1.12.1: lê QUALQUER QR e diz qual pagamento ele pede, sem abrir nada e sem pagar nada. Para o que a Wallet
     * não envia (Pix, Ethereum, Bitcoin), explica para quem, quanto e por onde pagar.
     */
    fun explain(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return "O QR veio vazio."
        val lower = text.lowercase()

        // Pix (BR Code)
        if (GlassesLogic.isPix(text)) {
            val pix = GlassesLogic.parsePix(text)
            if (pix == null || !pix.crcOk) return "Esse QR é um Pix, mas o número de conferência não bate: pode estar adulterado, cortado ou mal impresso. Não pague por ele."
            return buildString {
                append("Esse QR é um Pix")
                append(pix.amount?.let { " de R$ ${it.replace('.', ',')}" } ?: " sem valor fixo (você digita o valor no banco)")
                pix.name?.let { append(" para ${clean(it).take(40)}") }
                pix.city?.let { append(", ${clean(it).take(30)}") }
                append(".")
                pix.key?.let { append(" Chave${pix.keyKind?.let { k -> " ($k)" } ?: ""}: ${clean(it).take(60)}.") }
                GlassesLogic.pixWarnings(pix).take(2).forEach { append(" $it") }
                append(" Pague no app do seu banco e confira o nome antes de confirmar: a Wallet do Hélio não faz Pix.")
            }
        }

        // Ethereum e redes do mesmo tipo (EIP-681) ou endereço 0x puro
        if (lower.startsWith("ethereum:") || Regex("^0x[0-9a-fA-F]{40}$").matches(text)) {
            val body = if (lower.startsWith("ethereum:")) text.substring(9).removePrefix("pay-") else text
            val target = body.substringBefore('?').substringBefore('/').substringBefore('@')
            val chain = body.substringBefore('?').substringBefore('/').substringAfter('@', "").toLongOrNull()
            val fn = body.substringBefore('?').substringAfter('/', "")
            val q = query(body.substringAfter('?', ""))
            if (!EvmKeys.valid(target)) return "Esse QR diz ser da rede Ethereum, mas o endereço não passa na conferência (letra trocada ou QR adulterado). Não use."
            val net = when (chain) { null -> "Ethereum (o QR não diz a rede: confirme com quem cobra)"; 1L -> "Ethereum"; 8453L -> "Base"; else -> "rede nº $chain (o Hélio não conhece)" }
            val what = when {
                fn.equals("transfer", ignoreCase = true) -> {
                    val to = q["address"].orEmpty()
                    if (!EvmKeys.valid(to)) return "Esse QR pede o envio de um token na rede Ethereum, mas sem um destino válido. Não use."
                    // 1.85.0: USDC ou USDT oficial da rede (o mesmo símbolo em outro contrato não vale)
                    val known = EvmNet.values().firstNotNullOfOrNull { n ->
                        if (chain != null && n.chainId != chain) null
                        else if (n.usdc.equals(target, ignoreCase = true)) "USDC" else if (n.usdt?.equals(target, ignoreCase = true) == true) "USDT" else null
                    }
                    val units = number(q["uint256"])
                    val amount = when {
                        units == null -> "sem valor fixo"
                        known != null -> br(units.movePointLeft(EvmLogic.USDC_DECIMALS)) + " " + known
                        else -> "valor " + br(units) + " na menor unidade do token"
                    }
                    (known ?: "um token do contrato ${short(target)} (o Hélio não conhece)") + ", $amount, para ${short(to)}"
                }
                fn.isNotEmpty() -> return "Esse QR pede para chamar a função \"${clean(fn).take(30)}\" de um contrato na rede Ethereum. Isso não é um pagamento simples: não use sem saber exatamente o que faz."
                else -> "ETH, " + (number(q["value"])?.let { br(it.movePointLeft(EvmLogic.ETH_DECIMALS)) + " ETH" } ?: "sem valor fixo") + ", para ${short(target)}"
            }
            return "Esse QR pede um pagamento na rede $net: $what. A Wallet do Hélio ainda não envia por essa rede (só vê e recebe); pague por uma carteira que envie nela e confira o endereço inteiro."
        }

        // Bitcoin (BIP-21)
        if (lower.startsWith("bitcoin:") || Regex("^(bc1[0-9a-z]{20,80}|[13][1-9A-HJ-NP-Za-km-z]{25,34})$").matches(text)) {
            val body = if (lower.startsWith("bitcoin:")) text.substring(8) else text
            val amount = number(query(body.substringAfter('?', ""))["amount"])
            // 1.50.0: confere o endereço (código de conferência, rede e tipo)
            val addr = BtcCheck.address(clean(body.substringBefore('?')).take(90))
            val check = when {
                !addr.valid -> " 🚨 O endereço do QR não é válido (${addr.problem}): não pague."
                addr.net != BtcCheck.Net.MAIN -> " O endereço é da ${addr.net?.label}."
                else -> " Endereço válido (${addr.type?.label}); confira o endereço inteiro com quem cobrou."
            }
            return "Esse QR pede um pagamento em Bitcoin" + (amount?.let { " de ${br(it)} BTC" } ?: " sem valor fixo") +
                " para ${short(clean(body.substringBefore('?')).take(80))}. A Wallet do Hélio não tem a rede Bitcoin." + check
        }

        // o resto: link, Wi-Fi, contato, texto… (o mesmo leitor dos óculos e das tags NFC)
        val item = GlassesLogic.readQr(text).item
        return if (item == null) "Não achei um pagamento nesse QR."
        else "Esse QR não é um pagamento: é ${item.title.lowercase()} (${clean(item.detail).take(80)}). Não abri nem preenchi nada." + (item.warn?.let { " $it" } ?: "")
    }

    /** Tira quebra de linha e caractere de controle do recado (ele só é mostrado, nunca usado). */
    private fun clean(s: String): String = s.map { if (it.isISOControl()) ' ' else it }.joinToString("").replace(Regex("\\s+"), " ").trim()

    /** O que a tela diz depois de ler: lembra que o QR só preencheu. */
    fun summary(q: QrPayment): String = buildString {
        append("Li o QR e preenchi o endereço")
        if (q.amount != null) append(" e o valor (${q.amount} ${q.asset?.label ?: ""})".replace(" )", ")"))
        append(". Confira antes de continuar: QR pode ser trocado ou colado por cima.")
        q.note?.let { append(" Recado de quem gerou o QR: \"$it\".") }
    }
}
