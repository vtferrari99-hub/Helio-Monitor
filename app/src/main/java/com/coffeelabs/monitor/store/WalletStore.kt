package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.data.WatchedAddress

/**
 * Lista de endereços que a Wallet olha (1.1.0). Fica só no celular, cifrada com uma chave do chip de
 * segurança (Keystore): a cópia não abre em outro aparelho. Não vai para backup do Google nem para o Drive.
 * Nesta fase não existe semente nem chave privada: só endereços públicos, para ler o saldo.
 */
object WalletStore {
    private const val PREFS = "helio_wallet"
    private const val KEY = "watched"
    private val aad = "helio-wallet-watch-v1".toByteArray()

    @Volatile private var app: Context? = null
    private val sealer by lazy { KeystoreSealer("helio_wallet") }

    fun init(ctx: Context) { app = ctx.applicationContext }

    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun watched(): List<WatchedAddress> = runCatching {
        val b64 = prefs()?.getString(KEY, null) ?: return emptyList()
        val plain = sealer.open(Base64.decode(b64, Base64.NO_WRAP), aad)
        WalletLogic.decode(String(plain, Charsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun save(list: List<WatchedAddress>) {
        val p = prefs() ?: return
        if (list.isEmpty()) { p.edit().remove(KEY).apply(); return }
        val sealed = sealer.seal(WalletLogic.encode(list).toByteArray(Charsets.UTF_8), aad)
        p.edit().putString(KEY, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    /** Põe um endereço. Devolve o motivo de não pôr (null = foi). */
    @Synchronized fun add(address: String, nick: String): String? {
        val (next, why) = WalletLogic.add(watched(), address, nick)
        if (next != null) runCatching { save(next) }.onFailure { return "Não consegui guardar: ${it.message}" }
        return why
    }

    @Synchronized fun remove(address: String) {
        runCatching { save(watched().filter { it.address != address }) }
    }
}
