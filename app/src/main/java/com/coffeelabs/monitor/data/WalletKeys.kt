package com.coffeelabs.monitor.data

import org.bouncycastle.crypto.generators.SCrypt
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.json.JSONObject
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Chaves da Wallet (fase 2, 1.2.0). Lógica pura, testável fora do celular.
 *
 * - Frase secreta: BIP-39 em inglês (a mesma lista da Phantom e da Solflare), 24 palavras ao criar,
 *   12 a 24 ao importar, sempre com a soma de conferência.
 * - Endereço: caminho m/44'/501'/0'/0' (SLIP-10 ed25519), o padrão da Phantom. Mesma frase = mesmo endereço em qualquer carteira.
 * - Backup: AES-256-GCM com chave tirada da senha do backup por scrypt (N = 2^17, r = 8, p = 1, o mínimo da OWASP; antes da 1.3.2 era 2^16,
 *   e esses backups continuam abrindo porque cada arquivo guarda o próprio custo). Só cifra simétrica,
 *   que já resiste ao computador quântico (a busca de Grover deixa a AES-256 com 128 bits). O ML-KEM entra quando
 *   houver um destinatário com chave própria (o servidor de casa, fase 5).
 */
object WalletKeys {
    /** SHA-256 da lista oficial (bitcoin/bips, bip-0039/english.txt). Lista diferente = o Hélio não usa. */
    const val WORDLIST_SHA256 = "2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda"
    const val PATH = "m/44'/501'/0'/0'"
    val COUNTS = setOf(12, 15, 18, 21, 24)
    const val CREATE_WORDS = 24
    const val MIN_PASS = 12

    class BadWords(message: String) : Exception(message)
    class BadBackup(message: String) : Exception(message)

    // ---------- lista de palavras ----------

    @Volatile private var list: List<String>? = null
    private var index: Map<String, Int> = emptyMap()

    /** Carrega a lista (o app lê do assets). Confere o SHA-256 antes de aceitar. */
    @Synchronized fun load(text: String) {
        val digest = sha256(text.toByteArray(Charsets.UTF_8)).toHex()
        check(digest == WORDLIST_SHA256) { "lista de palavras da Wallet alterada" }
        val words = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        check(words.size == 2048)
        list = words
        index = words.withIndex().associate { it.value to it.index }
    }

    fun loaded(): Boolean = list != null
    private fun words(): List<String> = list ?: error("lista de palavras não carregada")

    fun isWord(w: String): Boolean = w in index

    /** As 2048 palavras (para sortear a senha do backup). Vazia se a lista ainda não foi carregada. */
    fun wordList(): List<String> = list.orEmpty()

    /** Palavras da lista que começam com [prefix] (para ajudar a digitar). */
    fun suggest(prefix: String, max: Int = 4): List<String> {
        val p = prefix.trim().lowercase()
        if (p.length < 2) return emptyList()
        return words().filter { it.startsWith(p) }.take(max)
    }

    /** Texto colado parece uma frase secreta? (12 ou mais palavras, quase todas da lista do BIP-39) */
    fun looksLikeMnemonic(raw: String): Boolean {
        if (list == null) return WalletLogic.looksLikeSeed(raw)
        val w = normalize(raw)
        if (w.size < 12) return false
        return w.count { isWord(it) } * 4 >= w.size * 3
    }

    // ---------- BIP-39 ----------

    fun newEntropy(words: Int = CREATE_WORDS, rnd: SecureRandom = SecureRandom()): ByteArray {
        require(words in COUNTS)
        return ByteArray(words / 3 * 4).also { rnd.nextBytes(it) }
    }

    /** Entropia → palavras (com a soma de conferência no fim). */
    fun toWords(entropy: ByteArray): List<String> {
        require(entropy.size in setOf(16, 20, 24, 28, 32))
        val csBits = entropy.size * 8 / 32
        val hash = sha256(entropy)
        val bits = BooleanArray(entropy.size * 8 + csBits)
        for (i in 0 until entropy.size * 8) bits[i] = (entropy[i / 8].toInt() shr (7 - i % 8)) and 1 == 1
        for (i in 0 until csBits) bits[entropy.size * 8 + i] = (hash[i / 8].toInt() shr (7 - i % 8)) and 1 == 1
        val w = words()
        return (0 until bits.size / 11).map { g ->
            var v = 0
            for (b in 0 until 11) v = (v shl 1) or (if (bits[g * 11 + b]) 1 else 0)
            w[v]
        }
    }

    /** Texto digitado → palavras (sem números, vírgulas, maiúsculas ou espaços a mais). */
    fun normalize(raw: String): List<String> =
        raw.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }

    /** Palavras → entropia. Lança [BadWords] com a frase do problema. */
    fun toEntropy(words: List<String>): ByteArray {
        if (words.size !in COUNTS) throw BadWords("A frase tem ${words.size} palavras. Precisa ter 12, 15, 18, 21 ou 24.")
        words.withIndex().firstOrNull { !isWord(it.value) }?.let { throw BadWords("A palavra ${it.index + 1} (\"${it.value}\") não é da lista. Confira a grafia.") }
        val bits = BooleanArray(words.size * 11)
        words.forEachIndexed { i, w ->
            val v = index.getValue(w)
            for (b in 0 until 11) bits[i * 11 + b] = (v shr (10 - b)) and 1 == 1
        }
        val csBits = words.size * 11 / 33
        val entBytes = (bits.size - csBits) / 8
        val ent = ByteArray(entBytes)
        for (i in 0 until entBytes * 8) if (bits[i]) ent[i / 8] = (ent[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
        val hash = sha256(ent)
        for (i in 0 until csBits) {
            val want = (hash[i / 8].toInt() shr (7 - i % 8)) and 1 == 1
            if (bits[entBytes * 8 + i] != want) throw BadWords("As palavras são da lista, mas a frase não fecha (alguma está trocada ou fora de ordem).")
        }
        return ent
    }

    /** Semente BIP-39 (PBKDF2-HMAC-SHA512, 2048 voltas, sem senha extra). */
    fun seed(words: List<String>): ByteArray {
        val chars = words.joinToString(" ").toCharArray()
        val spec = PBEKeySpec(chars, "mnemonic".toByteArray(Charsets.UTF_8), 2048, 512)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    // ---------- SLIP-10 ed25519 e endereço ----------

    private const val HARD = 0x80000000.toInt()
    private val solanaPath = intArrayOf(44, 501, 0, 0)

    private fun hmac512(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA512").run { init(SecretKeySpec(key, "HmacSHA512")); doFinal(data) }

    /** Chave privada (32 bytes) no caminho dado; só índices endurecidos, como manda o ed25519. */
    fun derive(seed: ByteArray, path: IntArray = solanaPath): ByteArray {
        var i = hmac512("ed25519 seed".toByteArray(Charsets.US_ASCII), seed)
        for (n in path) {
            val data = ByteBuffer.allocate(37).put(0).put(i, 0, 32).putInt(n or HARD).array()
            val next = hmac512(i.copyOfRange(32, 64), data)
            i.fill(0); data.fill(0)
            i = next
        }
        return i.copyOfRange(0, 32).also { i.fill(0) }
    }

    fun publicKey(privateKey: ByteArray): ByteArray = Ed25519PrivateKeyParameters(privateKey, 0).generatePublicKey().encoded

    /** Frase → endereço Solana. Apaga da memória o que calculou no caminho. */
    fun address(words: List<String>): String {
        val s = seed(words)
        val k = derive(s)
        s.fill(0)
        return try { base58(publicKey(k)) } finally { k.fill(0) }
    }

    private const val B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    fun base58(bytes: ByteArray): String {
        var n = BigInteger(1, bytes)
        val sb = StringBuilder()
        val b58 = BigInteger.valueOf(58)
        while (n.signum() > 0) {
            val qr = n.divideAndRemainder(b58)
            sb.append(B58[qr[1].toInt()])
            n = qr[0]
        }
        for (b in bytes) if (b == 0.toByte()) sb.append('1') else break
        return sb.reverse().toString()
    }

    /** Endereço em blocos de 4 letras, para conferir de olho (o golpe troca o meio). */
    fun groups(address: String): String = address.chunked(4).joinToString(" ")

    /** Três posições para conferir se a frase foi anotada (sem repetir). */
    fun quiz(count: Int, rnd: SecureRandom = SecureRandom()): List<Int> =
        (0 until count).shuffled(java.util.Random(rnd.nextLong())).take(3).sorted()

    // ---------- backup (vai para o Drive) ----------

    private val MAGIC = "ZEUSWL1\n".toByteArray(Charsets.US_ASCII)
    private const val SALT = 16
    private const val IV = 12
    /** Custo do scrypt (OWASP: N = 2^17, r = 8, p = 1 = 128 MB de memória por tentativa). */
    const val LOG_N = 17
    private const val R = 8
    private const val P = 1
    /** Se o celular não tiver os 128 MB na hora: N = 2^16 com p = 2, que a OWASP lista como equivalente (mesmo trabalho, metade da memória). */
    const val LOG_N_LOW_MEM = 16
    private const val P_LOW_MEM = 2
    private val HEADER = MAGIC.size + 3 + SALT

    /**
     * A senha serve? 1.3.2: não basta ter 12 caracteres; ela precisa de força de verdade (PassStrength: sem sequência,
     * linha do teclado, palavra comum ou ano), no mínimo o mesmo que 5 palavras sorteadas. [wordList] = as 2048 palavras.
     */
    fun passProblem(pass: String, again: String? = null, wordList: Set<String> = index.keys): String? =
        com.coffeelabs.monitor.brain.PassStrength.problem(pass, MIN_PASS, wordList)
            ?: if (again != null && again != pass) "As duas senhas não são iguais." else null

    private fun key(pass: CharArray, salt: ByteArray, logN: Int, p: Int = P): ByteArray {
        val bytes = String(pass).toByteArray(Charsets.UTF_8)
        return try { SCrypt.generate(bytes, salt, 1 shl logN, R, p, 32) } finally { bytes.fill(0) }
    }

    /** O que vai dentro do backup. Só a entropia (dela saem as palavras e o endereço) e o endereço, para conferir. */
    data class Payload(val entropy: ByteArray, val address: String, val created: Long)

    fun seal(p: Payload, pass: CharArray, logN: Int = LOG_N, rnd: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT).also(rnd::nextBytes)
        val iv = ByteArray(IV).also(rnd::nextBytes)
        // sem memória para os 128 MB: cai para o par equivalente da OWASP (2^16 com p = 2); o cabeçalho guarda qual foi
        var n = logN
        var par = P
        val k = try {
            key(pass, salt, n, par)
        } catch (oom: OutOfMemoryError) {
            if (logN <= LOG_N_LOW_MEM) throw oom
            n = LOG_N_LOW_MEM; par = P_LOW_MEM
            key(pass, salt, n, par)
        }
        val head = ByteBuffer.allocate(HEADER).put(MAGIC).put(n.toByte()).put(R.toByte()).put(par.toByte()).put(salt).array()
        val json = JSONObject().put("v", 1).put("chain", "solana").put("path", PATH)
            .put("entropy", p.entropy.toHex()).put("address", p.address).put("created", p.created).toString().toByteArray(Charsets.UTF_8)
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv))
            c.updateAAD(head)
            return head + iv + c.doFinal(json)
        } finally {
            k.fill(0); json.fill(0)
        }
    }

    fun open(data: ByteArray, pass: CharArray): Payload {
        if (data.size < HEADER + IV + 16 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw BadBackup("Esse arquivo não é um backup da Wallet do Hélio.")
        val logN = data[MAGIC.size].toInt()
        val par = data[MAGIC.size + 2].toInt()
        // cada arquivo guarda o próprio custo: os backups de antes (2^16) continuam abrindo
        if (logN !in 14..20 || data[MAGIC.size + 1].toInt() != R || par !in 1..10) throw BadBackup("O backup está com um cabeçalho estranho.")
        val salt = data.copyOfRange(MAGIC.size + 3, HEADER)
        val k = key(pass, salt, logN, par)
        val plain = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, data, HEADER, IV))
            c.updateAAD(data, 0, HEADER)
            c.doFinal(data, HEADER + IV, data.size - HEADER - IV)
        } catch (e: java.security.GeneralSecurityException) {
            throw BadBackup("A senha não confere com este backup (ou o arquivo foi alterado).")
        } finally {
            k.fill(0)
        }
        val o = JSONObject(String(plain, Charsets.UTF_8))
        plain.fill(0)
        val ent = o.getString("entropy").fromHex() ?: throw BadBackup("O backup está corrompido.")
        val address = o.getString("address")
        // confere: a frase guardada tem que dar o mesmo endereço
        if (address(toWords(ent)) != address) throw BadBackup("O backup não bate com o endereço guardado nele.")
        return Payload(ent, address, o.optLong("created"))
    }

    // ---------- miúdos ----------

    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    fun String.fromHex(): ByteArray? {
        if (length % 2 != 0 || !all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ByteArray(length / 2) { ((this[it * 2].digitToInt(16) shl 4) or this[it * 2 + 1].digitToInt(16)).toByte() }
    }
}
