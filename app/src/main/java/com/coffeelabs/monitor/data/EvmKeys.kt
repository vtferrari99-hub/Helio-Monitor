package com.coffeelabs.monitor.data

import org.bouncycastle.crypto.digests.KeccakDigest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import java.math.BigInteger
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Chaves da rede Ethereum (1.12.0), saídas da MESMA frase da Wallet: o backup continua um só.
 *  - Caminho m/44'/60'/0'/0/0 (BIP-32 secp256k1), o padrão da MetaMask e das outras carteiras: mesma frase, mesmo
 *    endereço em qualquer uma delas.
 *  - Endereço: os 20 últimos bytes do Keccak-256 da chave pública, escrito com as maiúsculas de conferência (EIP-55).
 *  - O mesmo endereço vale na Ethereum e na Base (e nas outras redes do mesmo tipo).
 * Nesta fase o Hélio só calcula o ENDEREÇO (ver e receber). A chave privada é apagada da memória assim que a pública
 * sai; nada é assinado na rede Ethereum ainda.
 */
object EvmKeys {

    const val PATH = "m/44'/60'/0'/0/0"
    private const val HARD = 0x80000000.toInt()
    private val curve = CustomNamedCurves.getByName("secp256k1")
    private val n: BigInteger = curve.n

    private fun hmac512(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA512").run { init(SecretKeySpec(key, "HmacSHA512")); doFinal(data) }

    private fun to32(v: BigInteger): ByteArray {
        val b = v.toByteArray()
        return when {
            b.size == 32 -> b
            b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
            else -> ByteArray(32 - b.size) + b
        }
    }

    private fun point(priv: BigInteger, compressed: Boolean): ByteArray = curve.g.multiply(priv).normalize().getEncoded(compressed)

    /** Chave privada (32 bytes) da conta [index] no caminho m/44'/60'/0'/0/index. */
    fun derive(seed: ByteArray, index: Int = 0): ByteArray {
        require(index in 0..1_000) { "conta fora da faixa" }
        var i = hmac512("Bitcoin seed".toByteArray(Charsets.US_ASCII), seed)
        var k = BigInteger(1, i.copyOfRange(0, 32))
        var c = i.copyOfRange(32, 64)
        for (step in intArrayOf(44 or HARD, 60 or HARD, 0 or HARD, 0, index)) {
            val data = if (step < 0) ByteBuffer.allocate(37).put(0).put(to32(k)).putInt(step).array()
            else ByteBuffer.allocate(37).put(point(k, true)).putInt(step).array()
            val next = hmac512(c, data)
            data.fill(0); i.fill(0)
            val il = BigInteger(1, next.copyOfRange(0, 32))
            check(il < n) { "derivação inválida" }
            k = il.add(k).mod(n)
            check(k.signum() != 0) { "derivação inválida" }
            c = next.copyOfRange(32, 64)
            i = next
        }
        i.fill(0); c.fill(0)
        return to32(k)
    }

    fun keccak(data: ByteArray): ByteArray = KeccakDigest(256).let { d -> d.update(data, 0, data.size); ByteArray(32).also { d.doFinal(it, 0) } }

    /** Chave privada → endereço com as maiúsculas de conferência (0x…). */
    fun addressOf(priv: ByteArray): String {
        val pub = point(BigInteger(1, priv), false) // 0x04 + X + Y
        val h = keccak(pub.copyOfRange(1, 65))
        return checksum(h.copyOfRange(12, 32).joinToString("") { "%02x".format(it) })
    }

    /** Semente (64 bytes da frase) → endereço. Apaga a chave privada do caminho. */
    fun address(seed: ByteArray, index: Int = 0): String {
        val k = derive(seed, index)
        return try { addressOf(k) } finally { k.fill(0) }
    }

    /** EIP-55: letra maiúscula onde o Keccak do endereço em minúsculas tem dígito ≥ 8. Recebe 40 letras hex, sem 0x. */
    fun checksum(hex40: String): String {
        val low = hex40.lowercase()
        require(Regex("^[0-9a-f]{40}$").matches(low)) { "endereço Ethereum inválido" }
        val h = keccak(low.toByteArray(Charsets.US_ASCII))
        return "0x" + low.mapIndexed { i, ch ->
            val nib = (h[i / 2].toInt() shr (if (i % 2 == 0) 4 else 0)) and 0xF
            if (ch in 'a'..'f' && nib >= 8) ch.uppercaseChar() else ch
        }.joinToString("")
    }

    /**
     * Endereço Ethereum válido? Tudo minúsculo ou tudo maiúsculo passa (sem conferência); com letras misturadas, as
     * maiúsculas têm de bater com a conferência (pega erro de digitação e troca de letra).
     */
    fun valid(address: String): Boolean {
        val t = address.trim()
        if (!Regex("^0x[0-9a-fA-F]{40}$").matches(t)) return false
        val body = t.substring(2)
        if (body == body.lowercase() || body == body.uppercase()) return true
        return checksum(body) == t
    }
}
