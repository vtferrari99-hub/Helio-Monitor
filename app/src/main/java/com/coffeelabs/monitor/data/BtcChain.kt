package com.coffeelabs.monitor.data

import org.json.JSONObject

/** Saldo do endereço Bitcoin da Wallet, como a rede conta: confirmado e o que ainda está no mempool (pode ser negativo). */
data class BtcChainBalance(val confirmedSats: Long, val pendingSats: Long, val txCount: Int)

/**
 * Rede Bitcoin na Wallet, fase 1 (1.100.0): ver e receber. Conta pura (endereço da leitura e conferência da
 * resposta), testável sem Android. O saldo vem da API pública do mempool.space (sem chave), pelo conector
 * "Rede Bitcoin". Sai só o endereço Bitcoin da carteira (público). Nada é assinado nem enviado por aqui.
 *
 */
object BtcChain {

    const val API = "https://mempool.space/api/address/"
    const val EXPLORER = "https://mempool.space/address/"

    /** Endereço da leitura do saldo. Só um endereço bc1q… válido sai do celular. */
    fun balanceUrl(address: String): String {
        require(BtcKeys.valid(address)) { "endereço Bitcoin inválido" }
        return API + address.trim().lowercase()
    }

    fun explorer(address: String) = EXPLORER + address.trim().lowercase()

    /**
     * Lê a resposta do mempool.space. Recusa resposta de outro endereço, número negativo ou acima de 21 milhões de BTC
     * e gasto maior que o recebido: aí nada aparece como saldo.
     */
    fun parse(address: String, json: String): BtcChainBalance {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: error("resposta estranha da rede Bitcoin")
        require(o.optString("address").equals(address.trim(), ignoreCase = true)) { "a rede respondeu sobre outro endereço: não mostrei o saldo" }
        fun stats(name: String): Triple<Long, Long, Int> {
            val s = o.optJSONObject(name) ?: error("resposta sem $name")
            val funded = s.optLong("funded_txo_sum", -1)
            val spent = s.optLong("spent_txo_sum", -1)
            val count = s.optInt("tx_count", -1)
            require(funded in 0..BtcLogic.MAX_SATS && spent in 0..BtcLogic.MAX_SATS && count >= 0) { "números estranhos da rede Bitcoin" }
            return Triple(funded, spent, count)
        }
        val (cf, cs, cc) = stats("chain_stats")
        val (mf, ms, mc) = stats("mempool_stats")
        require(cs <= cf) { "números estranhos da rede Bitcoin" }
        val pending = mf - ms
        require(cf - cs + pending >= 0) { "números estranhos da rede Bitcoin" }
        return BtcChainBalance(cf - cs, pending, cc + mc)
    }

    /** Saldo confirmado: "0,00120000 BTC". */
    fun show(b: BtcChainBalance): String = BtcLogic.btc(b.confirmedSats)

    /** O que ainda está no mempool: "+0,00050000 BTC chegando" (vazio quando não há nada). */
    fun pendingNote(b: BtcChainBalance): String = when {
        b.pendingSats > 0 -> "+${BtcLogic.btc(b.pendingSats)} chegando"
        b.pendingSats < 0 -> "−${BtcLogic.btc(-b.pendingSats)} saindo"
        else -> ""
    }

    /** Aviso da tela de receber: o que pode e o que não pode chegar neste endereço. */
    const val RECEIVE_NOTE =
        "Receba só BTC, e só pela rede Bitcoin. Bitcoin por Lightning, WBTC na Ethereum ou BTC de outra rede não chega " +
            "aqui e pode se perder. Combine a rede com quem vai pagar."
}
