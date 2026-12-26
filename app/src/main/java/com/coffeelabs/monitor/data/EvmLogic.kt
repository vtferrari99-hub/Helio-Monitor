package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * Redes do tipo Ethereum na Wallet. O endereço é o mesmo nas duas, mas o dinheiro NÃO: ETH ou USDC mandado pela Base
 * só aparece na Base. [usdc] é o contrato oficial do USDC (Circle) em cada rede; token com o mesmo nome em outro
 * contrato não é contado.
 */
enum class EvmNet(val label: String, val chainId: Long, val rpc: String, val usdc: String, val explorer: String, val feeNote: String, val usdt: String? = null) {
    // 1.85.0: USDT oficial da Tether só na Ethereum (na Base não há USDT oficial da Tether: não aparece lá)
    ETHEREUM("Ethereum", 1L, "https://ethereum-rpc.publicnode.com", "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48", "https://etherscan.io/address/", "taxa de alguns dólares por envio", usdt = "0xdAC17F958D2ee523a2206206994597C13D831ec7"),
    BASE("Base", 8453L, "https://base-rpc.publicnode.com", "0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913", "https://basescan.org/address/", "taxa de centavos por envio"),
}

/** Saldo lido de uma rede: ETH em wei, USDC e (1.85.0, só Ethereum) USDT em unidades de 6 casas. */
data class EvmBalance(val net: EvmNet, val wei: BigInteger, val usdcUnits: BigInteger, val usdtUnits: BigInteger = BigInteger.ZERO)

/**
 * Rede Ethereum, fase 1 (1.12.0): ver e receber. Conta pura (pedidos e leitura das respostas), testável sem Android.
 * Antes de confiar num saldo, o Hélio pergunta ao servidor qual é a rede dele ([chainIdBody]): servidor que responde
 * outra rede é recusado, para saldo de uma rede nunca aparecer como se fosse da outra.
 */
object EvmLogic {

    const val ETH_DECIMALS = 18
    const val USDC_DECIMALS = 6
    /** balanceOf(address) do padrão ERC-20. */
    const val BALANCE_OF = "0x70a08231"
    private val MAX_SANE = BigInteger.TEN.pow(40)

    private fun rpc(id: Int, method: String, params: JSONArray) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString()

    fun chainIdBody() = rpc(1, "eth_chainId", JSONArray())
    fun balanceBody(address: String): String { require(EvmKeys.valid(address)); return rpc(2, "eth_getBalance", JSONArray().put(address).put("latest")) }
    fun usdcBody(net: EvmNet, address: String): String = tokenBody(net.usdc, address)

    /** balanceOf de um contrato de token ([contract]: o USDC ou o USDT oficial da rede). */
    fun tokenBody(contract: String, address: String): String {
        require(EvmKeys.valid(address))
        val data = BALANCE_OF + "0".repeat(24) + address.substring(2).lowercase()
        return rpc(3, "eth_call", JSONArray().put(JSONObject().put("to", contract).put("data", data)).put("latest"))
    }

    /** Contrato oficial da moeda nesta rede (null = ETH, que não é contrato, ou moeda que não existe nesta rede). */
    fun contract(net: EvmNet, asset: EvmAsset): String? = when (asset) {
        EvmAsset.ETH -> null
        EvmAsset.USDC -> net.usdc
        EvmAsset.USDT -> net.usdt
    }

    /** As moedas que a Wallet mostra nesta rede. */
    fun assets(net: EvmNet): List<EvmAsset> = EvmAsset.values().filter { it == EvmAsset.ETH || contract(net, it) != null }

    /** O "result" de uma resposta, ou erro com o motivo que a rede deu. */
    fun result(json: String): String {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: error("resposta ilegível da rede")
        o.optJSONObject("error")?.let { error("a rede recusou: ${it.optString("message").take(120)}") }
        val r = o.opt("result")
        if (r !is String) error("a rede respondeu sem resultado")
        return r
    }

    /** Número em hexadecimal da rede (0x…) → inteiro. "0x" sozinho vale zero (conta sem o token). */
    fun quantity(hex: String): BigInteger {
        val t = hex.trim().lowercase()
        require(t.startsWith("0x") && t.length <= 66 && Regex("^0x[0-9a-f]*$").matches(t)) { "número inválido da rede" }
        val v = if (t.length == 2) BigInteger.ZERO else BigInteger(t.substring(2), 16)
        require(v < MAX_SANE) { "número absurdo vindo da rede" }
        return v
    }

    /** O servidor é mesmo desta rede? */
    fun chainOk(net: EvmNet, json: String): Boolean = runCatching { quantity(result(json)) == BigInteger.valueOf(net.chainId) }.getOrDefault(false)

    fun amount(units: BigInteger, decimals: Int): BigDecimal = BigDecimal(units, decimals)

    /** "0,0123 ETH": até [places] casas, cortando (nunca arredonda para cima o que você tem). */
    fun show(units: BigInteger, decimals: Int, symbol: String, places: Int): String {
        val v = amount(units, decimals).setScale(places, RoundingMode.DOWN).stripTrailingZeros()
        val s = (if (v.signum() == 0) BigDecimal.ZERO else v).toPlainString().replace('.', ',')
        return "$s $symbol"
    }
    fun eth(wei: BigInteger) = show(wei, ETH_DECIMALS, "ETH", 6)
    fun usdc(units: BigInteger) = show(units, USDC_DECIMALS, "USDC", 2)
    fun usdt(units: BigInteger) = show(units, USDC_DECIMALS, "USDT", 2)
    fun show(asset: EvmAsset, units: BigInteger): String = when (asset) { EvmAsset.ETH -> eth(units); EvmAsset.USDC -> usdc(units); EvmAsset.USDT -> usdt(units) }

    fun explorer(net: EvmNet, address: String) = net.explorer + address

    /** Aviso da tela de receber: o que pode e o que não pode chegar neste endereço, nesta rede. */
    fun receiveNote(net: EvmNet) =
        "Receba só ${assets(net).joinToString(", ") { it.label }.replace(Regex(", (?=[^,]*$)"), " e ")}, e só pela rede ${net.label} (${net.feeNote}). O endereço é igual na Ethereum e na Base, " +
            "mas o que chega por uma rede não aparece na outra. Combine a rede com quem vai pagar."
}
