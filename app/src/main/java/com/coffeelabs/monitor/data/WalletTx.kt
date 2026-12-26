package com.coffeelabs.monitor.data

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest

/**
 * Transação Solana feita no próprio Hélio (fase 3, 1.3.0). Lógica pura, testada contra a biblioteca oficial (solders).
 *
 * - SOL: instrução "transfer" do System Program.
 * - USDC: "transferChecked" do Token Program (confere a moeda e as 6 casas), criando antes a conta USDC do destino
 *   se ela não existir ("create idempotent" da Associated Token Account; quem envia paga o aluguel dela).
 * - Mensagem no formato legado, uma assinatura (a sua), Ed25519 pelo Bouncy Castle.
 */
object WalletTx {
    const val SYSTEM_PROGRAM = "11111111111111111111111111111111"
    const val TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    const val ATA_PROGRAM = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
    const val USDC_DECIMALS = 6

    /** Taxa base da rede: 5.000 lamports por assinatura (uma só aqui). */
    const val FEE_LAMPORTS = 5_000L
    /** Mínimo para uma conta comum existir na rede (aluguel isento, 0 bytes de dados). */
    const val RENT_MIN_LAMPORTS = 890_880L
    /** Aluguel de uma conta de token (165 bytes): é o custo de criar a conta USDC do destino. */
    const val TOKEN_ACCOUNT_RENT = 2_039_280L

    class Meta(val key: ByteArray, val signer: Boolean, val writable: Boolean)
    class Instruction(val program: ByteArray, val accounts: List<Meta>, val data: ByteArray)

    fun key(b58: String): ByteArray = WalletLogic.base58(b58)?.takeIf { it.size == 32 } ?: error("endereço inválido: $b58")

    // ---------- instruções ----------

    fun transferSol(from: ByteArray, to: ByteArray, lamports: Long): Instruction {
        require(lamports > 0)
        val data = le32(2) + le64(lamports)
        return Instruction(key(SYSTEM_PROGRAM), listOf(Meta(from, true, true), Meta(to, false, true)), data)
    }

    fun createAtaIdempotent(payer: ByteArray, ata: ByteArray, owner: ByteArray, mint: ByteArray): Instruction =
        Instruction(
            key(ATA_PROGRAM),
            listOf(
                Meta(payer, true, true), Meta(ata, false, true), Meta(owner, false, false), Meta(mint, false, false),
                Meta(key(SYSTEM_PROGRAM), false, false), Meta(key(TOKEN_PROGRAM), false, false),
            ),
            byteArrayOf(1),
        )

    fun transferChecked(source: ByteArray, mint: ByteArray, dest: ByteArray, owner: ByteArray, amount: Long, decimals: Int): Instruction {
        require(amount > 0)
        val data = byteArrayOf(12) + le64(amount) + byteArrayOf(decimals.toByte())
        return Instruction(
            key(TOKEN_PROGRAM),
            listOf(Meta(source, false, true), Meta(mint, false, false), Meta(dest, false, true), Meta(owner, true, false)),
            data,
        )
    }

    /** Fecha uma conta de token vazia (1.16.0): o aluguel dela (0,00204 SOL) volta para [dest]. */
    fun closeAccount(account: ByteArray, dest: ByteArray, owner: ByteArray): Instruction =
        Instruction(key(TOKEN_PROGRAM), listOf(Meta(account, false, true), Meta(dest, false, true), Meta(owner, true, false)), byteArrayOf(9))

    // ---------- conta USDC (endereço derivado) ----------

    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val D: BigInteger = BigInteger.valueOf(-121665).mod(P).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)

    /** O ponto está na curva ed25519? (o mesmo teste da Solana: o y dá um x que existe) */
    fun onCurve(b: ByteArray): Boolean {
        require(b.size == 32)
        val le = b.copyOf().also { it[31] = (it[31].toInt() and 0x7f).toByte() }
        val y = BigInteger(1, le.reversedArray()).mod(P)
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        val x2 = u.multiply(v.modInverse(P)).mod(P)
        if (x2.signum() == 0) return true
        return x2.modPow(P.subtract(BigInteger.ONE).shiftRight(1), P) == BigInteger.ONE
    }

    /** Endereço de programa (PDA): o primeiro "bump" de 255 para baixo que cai fora da curva. */
    fun findProgramAddress(seeds: List<ByteArray>, program: ByteArray): Pair<ByteArray, Int> {
        for (bump in 255 downTo 0) {
            val md = MessageDigest.getInstance("SHA-256")
            seeds.forEach { md.update(it) }
            md.update(bump.toByte())
            md.update(program)
            md.update("ProgramDerivedAddress".toByteArray(Charsets.US_ASCII))
            val h = md.digest()
            if (!onCurve(h)) return h to bump
        }
        error("sem endereço derivado")
    }

    /** Conta USDC "oficial" (associada) de uma carteira. */
    fun ata(owner: ByteArray, mint: ByteArray = key(WalletLogic.USDC_MINT)): ByteArray =
        findProgramAddress(listOf(owner, key(TOKEN_PROGRAM), mint), key(ATA_PROGRAM)).first

    // ---------- mensagem e assinatura ----------

    /** Monta a mensagem legada: pagador primeiro, depois quem assina e escreve, só assina, só escreve e só lê (cada grupo em ordem de bytes). */
    fun message(payer: ByteArray, ixs: List<Instruction>, blockhash: ByteArray): ByteArray {
        require(blockhash.size == 32)
        class K(val key: ByteArray, var signer: Boolean, var writable: Boolean)
        val map = LinkedHashMap<String, K>()
        fun add(k: ByteArray, s: Boolean, w: Boolean) {
            val id = k.toHexKey()
            val e = map.getOrPut(id) { K(k, false, false) }
            e.signer = e.signer || s; e.writable = e.writable || w
        }
        add(payer, true, true)
        for (ix in ixs) { ix.accounts.forEach { add(it.key, it.signer, it.writable) }; add(ix.program, false, false) }
        val payerId = payer.toHexKey()
        val rest = map.values.filter { it.key.toHexKey() != payerId }.sortedWith { a, b -> cmp(a.key, b.key) }
        val ordered = listOf(map.getValue(payerId)) +
            rest.filter { it.signer && it.writable } + rest.filter { it.signer && !it.writable } +
            rest.filter { !it.signer && it.writable } + rest.filter { !it.signer && !it.writable }
        val index = ordered.withIndex().associate { it.value.key.toHexKey() to it.index }
        val out = ByteArrayOutputStream()
        out.write(ordered.count { it.signer })
        out.write(ordered.count { it.signer && !it.writable })
        out.write(ordered.count { !it.signer && !it.writable })
        out.write(compact(ordered.size))
        ordered.forEach { out.write(it.key) }
        out.write(blockhash)
        out.write(compact(ixs.size))
        for (ix in ixs) {
            out.write(index.getValue(ix.program.toHexKey()))
            out.write(compact(ix.accounts.size))
            ix.accounts.forEach { out.write(index.getValue(it.key.toHexKey())) }
            out.write(compact(ix.data.size))
            out.write(ix.data)
        }
        return out.toByteArray()
    }

    fun sign(message: ByteArray, privateKey: ByteArray): ByteArray =
        Ed25519Signer().run { init(true, Ed25519PrivateKeyParameters(privateKey, 0)); update(message, 0, message.size); generateSignature() }

    /** Transação pronta para a rede: [1 assinatura][assinatura][mensagem]. Devolve também a assinatura (é o "id" do envio). */
    fun signed(message: ByteArray, privateKey: ByteArray): Pair<ByteArray, String> {
        val sig = sign(message, privateKey)
        return (compact(1) + sig + message) to WalletKeys.base58(sig)
    }

    /**
     * Transação com mais de uma assinatura (1.16.0: o recebimento de uso único e o Estoque, que paga a taxa).
     * As assinaturas vão na ordem das chaves que assinam na mensagem; falta de chave = erro (nada é enviado).
     */
    fun signedAll(message: ByteArray, privateKeys: List<ByteArray>): Pair<ByteArray, String> {
        val n = message[0].toInt() and 0xff
        require(n >= 1) { "mensagem sem quem assina" }
        var off = 3
        var len = 0; var shift = 0
        while (true) { val b = message[off++].toInt() and 0xff; len = len or ((b and 0x7f) shl shift); if (b and 0x80 == 0) break; shift += 7 }
        require(len >= n)
        val byPub = privateKeys.associateBy { WalletKeys.publicKey(it).toHexKey() }
        val sigs = (0 until n).map { i ->
            val k = message.copyOfRange(off + 32 * i, off + 32 * (i + 1))
            sign(message, byPub[k.toHexKey()] ?: error("falta a chave de ${WalletKeys.base58(k)}"))
        }
        val out = ByteArrayOutputStream()
        out.write(compact(n)); sigs.forEach { out.write(it) }; out.write(message)
        return out.toByteArray() to WalletKeys.base58(sigs[0])
    }

    // ---------- miúdos ----------

    fun compact(n: Int): ByteArray {
        require(n in 0..0xffff)
        var v = n
        val out = ByteArrayOutputStream()
        while (true) {
            val b = v and 0x7f
            v = v shr 7
            if (v == 0) { out.write(b); break } else out.write(b or 0x80)
        }
        return out.toByteArray()
    }

    private fun le32(v: Int) = ByteArray(4) { ((v shr (8 * it)) and 0xff).toByte() }
    private fun le64(v: Long) = ByteArray(8) { ((v shr (8 * it)) and 0xff).toByte() }
    private fun ByteArray.toHexKey() = joinToString("") { "%02x".format(it) }
    private fun cmp(a: ByteArray, b: ByteArray): Int {
        for (i in a.indices) { val d = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff); if (d != 0) return d }
        return 0
    }
}
