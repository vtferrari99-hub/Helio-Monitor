package com.coffeelabs.monitor.store

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.WalletLogic
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cofre da frase secreta da Wallet (1.2.0).
 *
 * A frase fica cifrada (AES-256-GCM) com uma chave que nasce e mora no chip de segurança do celular
 * (StrongBox quando o aparelho tem). Essa chave só funciona logo depois da SUA digital, a cada uso
 * (sem janela de tempo e sem PIN). Se uma digital nova for cadastrada no celular, a chave deixa de valer:
 * aí a carteira volta pelo backup do Drive ou pelas palavras no papel.
 *
 * O endereço (público) fica à parte, cifrado com a chave comum da Wallet, para a aba Receber abrir sem digital extra.
 * Nada disso vai para backup do Google nem para celular novo (data_extraction_rules).
 */
object SeedVault {
    private const val ALIAS = "helio_wallet_seed"
    private const val PREFS = "helio_wallet_seed"
    private val addrAad = "helio-wallet-own-v1".toByteArray()

    @Volatile private var app: Context? = null
    private val sealer by lazy { KeystoreSealer("helio_wallet") }

    fun init(ctx: Context) { app = ctx.applicationContext; WalletWatch.init(ctx); WalletSendStore.init(ctx); WalletBotStore.init(ctx); BotStrategyStore.init(ctx); SubWalletStore.init(ctx); SubWalletTrader.init(ctx); ReceiveSlotStore.init(ctx); ReceiveAuto.init(ctx) }

    /** Carrega a lista de palavras do BIP-39 (do APK, conferida pelo SHA-256). */
    fun words(ctx: Context) {
        if (!com.coffeelabs.monitor.data.WalletKeys.loaded()) {
            com.coffeelabs.monitor.data.WalletKeys.load(ctx.assets.open("helio/bip39-en.txt").use { it.readBytes().toString(Charsets.UTF_8) })
        }
    }
    /** As 2048 palavras como conjunto (para a régua da senha reconhecer a senha sorteada). Vazio se a lista não abrir. */
    fun wordSet(ctx: Context): Set<String> = runCatching { words(ctx); com.coffeelabs.monitor.data.WalletKeys.wordList().toSet() }.getOrDefault(emptySet())

    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    class Invalidated : Exception("Uma digital nova foi cadastrada no celular e a chave da Wallet deixou de valer. Restaure pelo backup do Drive ou pelas palavras.")

    fun exists(): Boolean = prefs()?.contains("seed") == true

    /** Endereço da sua carteira (null = ainda não tem). */
    fun address(): String? = runCatching {
        val b64 = prefs()?.getString("addr", null) ?: return null
        String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), addrAad), Charsets.UTF_8).takeIf { WalletLogic.validAddress(it) }
    }.getOrNull()

    private val evmAad = "helio-wallet-evm-v1".toByteArray()

    /** Endereço Ethereum/Base da mesma frase (null = ainda não ligado). É público; fica lacrado como o da Solana. */
    fun evmAddress(): String? = runCatching {
        val b64 = prefs()?.getString("evm", null) ?: return null
        String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), evmAad), Charsets.UTF_8).takeIf { com.coffeelabs.monitor.data.EvmKeys.valid(it) }
    }.getOrNull()

    /**
     * Calcula o endereço Ethereum a partir da frase aberta pela digital e guarda só ele. A chave privada do caminho
     * é apagada dentro de [com.coffeelabs.monitor.data.EvmKeys.address]; a semente, aqui. Quem chama apaga [entropy].
     */
    fun enableEvm(entropy: ByteArray): String {
        val p = prefs() ?: error("Wallet sem contexto")
        val seed = com.coffeelabs.monitor.data.WalletKeys.seed(com.coffeelabs.monitor.data.WalletKeys.toWords(entropy))
        val address = try { com.coffeelabs.monitor.data.EvmKeys.address(seed) } finally { seed.fill(0) }
        p.edit().putString("evm", Base64.encodeToString(sealer.seal(address.toByteArray(Charsets.UTF_8), evmAad), Base64.NO_WRAP)).commit()
        return address
    }

    private val btcAad = "helio-wallet-btc-v1".toByteArray()

    /** Endereço Bitcoin (bc1q…) da mesma frase (null = ainda não ligado). É público; fica lacrado como o da Solana (1.100.0). */
    fun btcAddress(): String? = runCatching {
        val b64 = prefs()?.getString("btc", null) ?: return null
        String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), btcAad), Charsets.UTF_8).takeIf { com.coffeelabs.monitor.data.BtcKeys.valid(it) }
    }.getOrNull()

    /**
     * Calcula o endereço Bitcoin (m/84'/0'/0'/0/0) a partir da frase aberta pela digital e guarda só ele. A chave privada
     * do caminho é apagada dentro de [com.coffeelabs.monitor.data.BtcKeys.address]; a semente, aqui. Quem chama apaga [entropy].
     */
    fun enableBtc(entropy: ByteArray): String {
        val p = prefs() ?: error("Wallet sem contexto")
        val seed = com.coffeelabs.monitor.data.WalletKeys.seed(com.coffeelabs.monitor.data.WalletKeys.toWords(entropy))
        val address = try { com.coffeelabs.monitor.data.BtcKeys.address(seed) } finally { seed.fill(0) }
        p.edit().putString("btc", Base64.encodeToString(sealer.seal(address.toByteArray(Charsets.UTF_8), btcAad), Base64.NO_WRAP)).commit()
        return address
    }

    fun backedUpAt(): Long = prefs()?.getLong("bk_at", 0L) ?: 0L

    fun markBackup(at: Long) { prefs()?.edit()?.putLong("bk_at", at)?.apply() }

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun newKey(strongBox: Boolean): SecretKey {
        val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        else {
            @Suppress("DEPRECATION")
            b.setUserAuthenticationValidityDurationSeconds(-1)
        }
        if (strongBox && Build.VERSION.SDK_INT >= 28) b.setIsStrongBoxBacked(true)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(b.build()) }.generateKey()
    }

    /** Chave nova para uma carteira nova (a antiga, se houver, é trocada). */
    private fun freshKey(): SecretKey {
        runCatching { keystore().deleteEntry(ALIAS) }
        return try { newKey(strongBox = true) } catch (e: StrongBoxUnavailableException) { newKey(strongBox = false) }
    }

    /** Cifrador para guardar a frase: vai para a digital antes de usar. */
    /** O escudo da Wallet barrou (a mensagem diz o porquê). */
    class Blocked(msg: String) : Exception(msg)

    fun cipherToStore(): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, freshKey()) }

    /** Cifrador para abrir a frase guardada: vai para a digital antes de usar. */
    fun cipherToOpen(): Cipher {
        val p = prefs() ?: error("Wallet sem contexto")
        // 1.14.0: escudo da Wallet. App lendo a tela, administrador desconhecido ou Hélio que não está inteiro: não abre.
        app?.let { com.coffeelabs.monitor.guard.WalletShield.gate(it) }?.let { throw Blocked(it) }
        val iv = Base64.decode(p.getString("iv", null) ?: error("sem frase guardada"), Base64.NO_WRAP)
        val key = (keystore().getKey(ALIAS, null) as? SecretKey) ?: throw Invalidated()
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw Invalidated()
        }
    }

    /** Guarda a frase (como entropia) com o cifrador já liberado pela digital. */
    fun store(authed: Cipher, entropy: ByteArray, address: String) {
        val p = prefs() ?: error("Wallet sem contexto")
        authed.updateAAD(address.toByteArray(Charsets.UTF_8))
        val body = authed.doFinal(entropy)
        val addr = sealer.seal(address.toByteArray(Charsets.UTF_8), addrAad)
        p.edit()
            .putString("seed", Base64.encodeToString(body, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(authed.iv, Base64.NO_WRAP))
            .putString("addr", Base64.encodeToString(addr, Base64.NO_WRAP))
            .commit()
    }

    /** Abre a frase (entropia) com o cifrador liberado pela digital. Quem chama apaga da memória depois de usar. */
    fun open(authed: Cipher): ByteArray {
        val p = prefs() ?: error("Wallet sem contexto")
        val address = address() ?: error("sem endereço guardado")
        authed.updateAAD(address.toByteArray(Charsets.UTF_8))
        return authed.doFinal(Base64.decode(p.getString("seed", null), Base64.NO_WRAP))
    }

    /** Tira a carteira deste celular (o backup do Drive e as palavras no papel continuam valendo). */
    fun forget() {
        prefs()?.edit()?.clear()?.commit()
        runCatching { keystore().deleteEntry(ALIAS) }
        WalletWatch.reset()
        WalletSendStore.forget()
        WalletBotStore.forget()
        BotStrategyStore.forget()
        SubWalletStore.forget()
        ReceiveSlotStore.forget()
    }
}
