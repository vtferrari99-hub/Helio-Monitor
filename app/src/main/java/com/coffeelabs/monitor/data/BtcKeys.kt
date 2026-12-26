package com.coffeelabs.monitor.data

import org.bouncycastle.crypto.digests.RIPEMD160Digest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Chaves da rede Bitcoin (1.100.0), saídas da MESMA frase da Wallet: o backup continua um só.
 *  - Caminho m/84'/0'/0'/0/0 (BIP-84, BIP-32 secp256k1), o padrão das carteiras de Bitcoin (Electrum, Sparrow,
 *    BlueWallet, Trezor, Ledger): mesma frase, mesmo endereço em qualquer uma delas.
 *  - Endereço SegWit nativo (P2WPKH, "bc1q…", BIP-173): HASH160 da chave pública comprimida, escrito em bech32.
 * Nesta fase o Hélio só calcula o ENDEREÇO (ver e receber). A chave privada é apagada da memória assim que a pública
 * sai; nada é assinado na rede Bitcoin.
 */
object BtcKeys {

    const val PATH = "m/84'/0'/0'/0/0"
    const val HRP = "bc"
    private const val HARD = 0x80000000.toInt()
    private val curve = CustomNamedCurves.getByName("secp256k1")
    private val n: BigInteger = curve.n
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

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

    private fun pubOf(priv: BigInteger): ByteArray = curve.g.multiply(priv).normalize().getEncoded(true)

    /** Chave privada (32 bytes) do endereço [index] de recebimento no caminho m/84'/0'/0'/0/index. Quem chama apaga. */
    fun derive(seed: ByteArray, index: Int = 0): ByteArray {
        require(index in 0..1_000) { "endereço fora da faixa" }
        var i = hmac512("Bitcoin seed".toByteArray(Charsets.US_ASCII), seed)
        var k = BigInteger(1, i.copyOfRange(0, 32))
        var c = i.copyOfRange(32, 64)
        for (step in intArrayOf(84 or HARD, 0 or HARD, 0 or HARD, 0, index)) {
            val data = if (step < 0) ByteBuffer.allocate(37).put(0).put(to32(k)).putInt(step).array()
            else ByteBuffer.allocate(37).put(pubOf(k)).putInt(step).array()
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

    /** HASH160 = RIPEMD-160 do SHA-256. */
    fun hash160(data: ByteArray): ByteArray {
        val sha = MessageDigest.getInstance("SHA-256").digest(data)
        return RIPEMD160Digest().let { d -> d.update(sha, 0, sha.size); ByteArray(20).also { d.doFinal(it, 0) } }
    }

    /** Chave privada → endereço bc1q… (P2WPKH). */
    fun addressOf(priv: ByteArray): String = segwit(hash160(pubOf(BigInteger(1, priv))))

    /** Semente (64 bytes da frase) → endereço. Apaga a chave privada do caminho. */
    fun address(seed: ByteArray, index: Int = 0): String {
        val k = derive(seed, index)
        return try { addressOf(k) } finally { k.fill(0) }
    }

    // ---------- bech32 (BIP-173), só a versão 0 com programa de 20 bytes (P2WPKH) ----------

    private fun polymod(values: IntArray): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (j in 0 until 5) if ((top ushr j) and 1 == 1) chk = chk xor gen[j]
        }
        return chk
    }

    private fun hrpExpand(hrp: String): IntArray =
        (hrp.map { it.code ushr 5 } + 0 + hrp.map { it.code and 31 }).toIntArray()

    private fun to5(bytes: ByteArray): IntArray {
        val out = ArrayList<Int>()
        var acc = 0; var bits = 0
        for (b in bytes) {
            acc = (acc shl 8) or (b.toInt() and 0xff); bits += 8
            while (bits >= 5) { bits -= 5; out += (acc ushr bits) and 31 }
        }
        if (bits > 0) out += (acc shl (5 - bits)) and 31
        return out.toIntArray()
    }

    private fun from5(data: IntArray): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var acc = 0; var bits = 0
        for (v in data) {
            if (v ushr 5 != 0) return null
            acc = (acc shl 5) or v; bits += 5
            while (bits >= 8) { bits -= 8; out.write((acc ushr bits) and 0xff) }
        }
        // sobra só preenchimento de zeros, menor que 5 bits
        if (bits >= 5 || ((acc shl (8 - bits)) and 0xff) != 0) return null
        return out.toByteArray()
    }

    /** Programa de testemunha de 20 bytes → endereço bc1q… (versão 0). */
    fun segwit(program20: ByteArray): String {
        require(program20.size == 20) { "programa SegWit precisa de 20 bytes" }
        val data = intArrayOf(0) + to5(program20)
        val mod = polymod(hrpExpand(HRP) + data + IntArray(6)) xor 1
        val sum = IntArray(6) { (mod ushr (5 * (5 - it))) and 31 }
        return HRP + "1" + (data + sum).joinToString("") { CHARSET[it].toString() }
    }

    /**
     * Endereço Bitcoin SegWit v0 de 20 bytes válido (bc1q…)? Confere a soma de conferência (pega letra trocada) e recusa
     * mistura de maiúsculas e minúsculas, rede de teste (tb1) e os outros tipos. É o único tipo que o Hélio gera.
     */
    fun valid(address: String): Boolean {
        val t = address.trim()
        if (t.length != 42 || (t != t.lowercase() && t != t.uppercase())) return false
        val low = t.lowercase()
        if (!low.startsWith(HRP + "1")) return false
        val body = low.substring(HRP.length + 1)
        if (body.any { it !in CHARSET }) return false
        val values = body.map { CHARSET.indexOf(it) }.toIntArray()
        if (polymod(hrpExpand(HRP) + values) != 1) return false
        val data = values.copyOfRange(0, values.size - 6)
        if (data.isEmpty() || data[0] != 0) return false
        return from5(data.copyOfRange(1, data.size))?.size == 20
    }
}
