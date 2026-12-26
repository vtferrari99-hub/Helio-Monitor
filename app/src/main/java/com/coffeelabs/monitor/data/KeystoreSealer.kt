package com.coffeelabs.monitor.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Chave AES-256 da quarentena, guardada no cofre do Android (Keystore): ela nunca sai do chip
 * de segurança, então a cópia cifrada não abre em outro aparelho nem fora do Hélio.
 * Formato de cada pedaço: IV (12 bytes) + texto cifrado com a etiqueta GCM.
 */
class KeystoreSealer(private val alias: String = "helio_quarentena") : Sealer {

    /**
     * 1.17.2: criar a chave é um passo só para o app inteiro. Antes, duas partes do Hélio abrindo o mesmo cofre ao
     * mesmo tempo (ex.: a vigia e a tela da Wallet no primeiro uso) podiam criar a chave duas vezes; a segunda apagava
     * a primeira e o que já tinha sido lacrado com ela não abria mais.
     */
    private fun key(): SecretKey = synchronized(LOCK) {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        gen.generateKey()
    }

    @Volatile private var cached: SecretKey? = null
    private fun k(): SecretKey = cached ?: key().also { cached = it }

    override fun seal(plain: ByteArray, aad: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k())
        c.updateAAD(aad)
        val body = c.doFinal(plain)
        val iv = c.iv
        check(iv.size == IV)
        return iv + body
    }

    override fun open(sealed: ByteArray, aad: ByteArray): ByteArray {
        require(sealed.size > IV)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k(), GCMParameterSpec(128, sealed, 0, IV))
        c.updateAAD(aad)
        return c.doFinal(sealed, IV, sealed.size - IV)
    }

    private companion object {
        const val IV = 12
        val LOCK = Any()
    }
}
