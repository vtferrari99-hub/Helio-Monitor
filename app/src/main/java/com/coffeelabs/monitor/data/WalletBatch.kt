package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject

/** Saldo de um endereço lido em lote: SOL (lamports) e o USDC da conta USDC padrão dele. */
data class BatchBal(val lamports: Long, val usdcUnits: Long)

/**
 * Leitura em lote (1.17.0): o saldo de vários endereços numa chamada só (getMultipleAccounts), para as subcarteiras,
 * o Estoque e os endereços de uso único não gastarem o limite de chamadas da Rede Solana. Para cada dono vão duas
 * contas: ele mesmo (SOL) e a conta USDC padrão dele (ATA). USDC numa conta fora do padrão não aparece aqui; o
 * recolher e o "levar" leem tudo na hora, conta por conta.
 */
object WalletBatch {
    /** A rede aceita até 100 contas por chamada: 50 donos. */
    const val MAX_OWNERS = 50

    fun accounts(owners: List<String>): List<String> =
        owners.flatMap { listOf(it, WalletKeys.base58(WalletTx.ata(WalletTx.key(it)))) }

    fun body(accounts: List<String>): String {
        require(accounts.size <= 2 * MAX_OWNERS)
        return JSONObject().put("jsonrpc", "2.0").put("id", 7).put("method", "getMultipleAccounts")
            .put("params", JSONArray().put(JSONArray(accounts)).put(JSONObject().put("encoding", "jsonParsed").put("commitment", "confirmed")))
            .toString()
    }

    /**
     * Junta a resposta por dono. Conta que não existe = 0. Conta USDC só vale se for do programa de tokens, do mint
     * do USDC e do próprio dono. Resposta estranha = null (quem chama mantém o que já sabia).
     */
    fun parse(json: String, owners: List<String>): Map<String, BatchBal>? = runCatching {
        val v = JSONObject(json).getJSONObject("result").getJSONArray("value")
        if (v.length() != owners.size * 2) return null
        owners.mapIndexed { i, owner ->
            val sys = v.optJSONObject(2 * i)
            val tok = v.optJSONObject(2 * i + 1)
            val lam = sys?.optLong("lamports", 0L) ?: 0L
            val usdc = tok?.takeIf { it.optString("owner") == WalletTx.TOKEN_PROGRAM }
                ?.optJSONObject("data")?.optJSONObject("parsed")?.optJSONObject("info")
                ?.takeIf { it.optString("mint") == WalletLogic.USDC_MINT && it.optString("owner") == owner }
                ?.optJSONObject("tokenAmount")?.optString("amount")?.toLongOrNull() ?: 0L
            owner to BatchBal(lam, usdc)
        }.toMap()
    }.getOrNull()
}
