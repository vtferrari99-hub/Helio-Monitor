package com.coffeelabs.monitor.brain

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cifra da cópia de segurança dos chats (a que vai para o Drive). Lógica pura, para dar para testar.
 *
 * A chave do cofre do celular (ChatVault) nunca sai do aparelho, então ela não serve para o backup:
 * se o celular sumisse, a cópia ficaria ilegível para sempre. Por isso o backup usa uma chave
 * tirada da SENHA DO BACKUP (PBKDF2-HMAC-SHA256, 600 mil voltas: o mínimo da OWASP), que só você sabe.
 * O Google só guarda bytes cifrados. Cópias antigas (310 mil voltas) continuam abrindo: o arquivo guarda as próprias voltas.
 *
 * Arquivo: "ZEUSBK1\n" + voltas(4) + sal(16) + iv(12) + AES-256-GCM(texto). O cabeçalho entra na
 * conferência do GCM: se alguém mexer em qualquer byte, a abertura falha.
 */
object BackupCrypto {
    /** OWASP para PBKDF2-HMAC-SHA256 (1.3.2; antes 310 mil). */
    const val ITERATIONS = 600_000
    /** As voltas de antes da 1.3.2: chave guardada sem o número de voltas é dessa época. */
    const val LEGACY_ITERATIONS = 310_000
    const val MIN_PASS = 12
    private const val MAX_ITERATIONS = 2_000_000
    private val MAGIC = "ZEUSBK1\n".toByteArray(Charsets.US_ASCII)
    private const val SALT = 16
    private const val IV = 12
    private val HEADER = MAGIC.size + 4 + SALT

    class BadBackup(message: String) : Exception(message)

    fun newSalt(): ByteArray = ByteArray(SALT).also { SecureRandom().nextBytes(it) }

    /**
     * A senha serve? Devolve o problema ou null. 1.3.2: precisa de força de verdade (PassStrength), no mínimo
     * o mesmo que 5 palavras sorteadas. [wordList] = as 2048 palavras (para reconhecer a senha gerada).
     */
    fun passProblem(pass: String, wordList: Set<String> = emptySet()): String? = PassStrength.problem(pass, MIN_PASS, wordList)

    fun deriveKey(pass: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(pass, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun header(salt: ByteArray, iterations: Int): ByteArray =
        ByteBuffer.allocate(HEADER).put(MAGIC).putInt(iterations).put(salt).array()

    /** Fecha o texto com a chave já derivada ([salt] e [iterations] são os que geraram a chave). */
    fun seal(text: String, key: ByteArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        require(key.size == 32 && salt.size == SALT)
        val head = header(salt, iterations)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(IV).also { SecureRandom().nextBytes(it) }
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(head)
        return head + iv + c.doFinal(text.toByteArray(Charsets.UTF_8))
    }

    /** Sal e voltas guardados no arquivo (para derivar a chave a partir da senha). */
    fun params(data: ByteArray): Pair<ByteArray, Int> {
        if (data.size < HEADER + IV + 16 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw BadBackup("O arquivo não é um backup do Hélio.")
        val iterations = ByteBuffer.wrap(data, MAGIC.size, 4).int
        if (iterations < 100_000 || iterations > MAX_ITERATIONS) throw BadBackup("O backup está com um cabeçalho estranho.")
        return data.copyOfRange(MAGIC.size + 4, HEADER) to iterations
    }

    fun open(data: ByteArray, key: ByteArray): String {
        params(data)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, data, HEADER, IV))
            c.updateAAD(data, 0, HEADER)
            String(c.doFinal(data, HEADER + IV, data.size - HEADER - IV), Charsets.UTF_8)
        } catch (e: java.security.GeneralSecurityException) {
            throw BadBackup("A senha não confere com este backup (ou o arquivo foi alterado).")
        }
    }

    /** Abre com a senha. Devolve o texto e a chave (para o celular novo continuar o mesmo backup). */
    fun openWithPass(data: ByteArray, pass: CharArray): Triple<String, ByteArray, ByteArray> {
        val (salt, iterations) = params(data)
        val key = deriveKey(pass, salt, iterations)
        return Triple(open(data, key), key, salt)
    }
}
