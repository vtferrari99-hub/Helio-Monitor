package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.ReceiveSlot
import com.coffeelabs.monitor.data.SlotState
import com.coffeelabs.monitor.data.WalletAccounts
import com.coffeelabs.monitor.data.WalletKeys

/**
 * Endereços de uso único para receber (1.16.0). Guarda os endereços (públicos), o estado e a anotação de quem paga,
 * lacrados com a chave da Wallet no chip.
 * 1.17.0 (escolha do dono): o que chega volta sozinho para a sua carteira. Para isso, a chave SÓ de cada endereço
 * entregue fica lacrada no chip sem digital ([storeKey]), e só até o repasse. Ela não serve para mais nada: quem a usa
 * ([ReceiveAuto]) só monta a transação que esvazia o endereço na sua carteira. A trava, o modo seguro e o "esquecer
 * a carteira" apagam essas chaves ([dropKeys]); aí levar pede a digital.
 */
object ReceiveSlotStore {
    private const val PREFS = "helio_wallet_recv"
    private val aad = "helio-wallet-recv-v1".toByteArray()
    private val sealer by lazy { KeystoreSealer("helio_wallet") }
    @Volatile private var app: Context? = null

    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun slots(): List<ReceiveSlot> = runCatching {
        val b64 = prefs()?.getString("slots", null) ?: return emptyList()
        WalletAccounts.decode(String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), aad), Charsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun save(list: List<ReceiveSlot>) {
        val p = prefs() ?: error("Wallet sem contexto")
        p.edit().putString("slots", Base64.encodeToString(sealer.seal(WalletAccounts.encode(list).toByteArray(Charsets.UTF_8), aad), Base64.NO_WRAP)).commit()
    }

    fun addresses(): Set<String> = slots().map { it.address }.toSet()

    /** Calcula mais um lote de endereços com a frase aberta pela digital ([entropy], quem chama apaga). */
    @Synchronized fun addBatch(entropy: ByteArray) {
        val have = slots()
        val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
        try { save(WalletAccounts.merge(have, WalletAccounts.batch(seed, WalletAccounts.nextIndex(have)))) } finally { seed.fill(0) }
    }

    /** Entrega o próximo endereço livre para [label]. null = acabaram os calculados (pede a digital para mais). */
    @Synchronized fun give(label: String, now: Long = System.currentTimeMillis()): ReceiveSlot? {
        val (list, got) = WalletAccounts.give(slots(), label, now)
        if (got != null) save(list)
        return got
    }

    /** O saldo lido na rede muda o estado. Devolve o novo (e se virou "recebeu" agora). */
    @Synchronized fun onBalance(index: Int, lamports: Long, usdcUnits: Long): Pair<ReceiveSlot?, Boolean> {
        val all = slots()
        val old = all.firstOrNull { it.index == index } ?: return null to false
        val new = WalletAccounts.onBalance(old, lamports, usdcUnits)
        if (new != old) save(all.map { if (it.index == index) new else it })
        return new to (new.state == SlotState.RECEIVED && old.state != SlotState.RECEIVED)
    }

    /** Tira da lista um endereço que ninguém pagou (1.17.0); a rede já foi conferida por quem chama. */
    @Synchronized fun cancel(index: Int) { save(WalletAccounts.cancel(slots(), index)) }

    // ---------- chaves dos endereços entregues (1.17.0) ----------
    private const val KEYS = "helio_recv_keys"
    private val keySealer by lazy { KeystoreSealer("helio_recv_keys") }
    private fun keyAad(address: String) = "helio-recv-key-v1:$address".toByteArray()
    private fun keyPrefs() = app?.getSharedPreferences(KEYS, Context.MODE_PRIVATE)

    fun storeKey(slot: ReceiveSlot, priv: ByteArray) {
        require(WalletKeys.base58(WalletKeys.publicKey(priv)) == slot.address) { "a chave não bate com o endereço" }
        val p = keyPrefs() ?: error("Wallet sem contexto")
        p.edit().putString("k_${slot.index}", Base64.encodeToString(keySealer.seal(priv, keyAad(slot.address)), Base64.NO_WRAP)).commit()
    }

    fun hasKey(index: Int): Boolean = keyPrefs()?.contains("k_$index") == true

    /** Usa a chave guardada (confere que é do endereço) e zera a cópia em seguida. */
    fun <T> withKey(slot: ReceiveSlot, use: (ByteArray) -> T): T {
        val b64 = keyPrefs()?.getString("k_${slot.index}", null) ?: error("sem a chave guardada deste endereço (leve com a digital)")
        val k = keySealer.open(Base64.decode(b64, Base64.NO_WRAP), keyAad(slot.address))
        try {
            check(WalletKeys.base58(WalletKeys.publicKey(k)) == slot.address) { "a chave guardada não bate com o endereço" }
            return use(k)
        } finally { k.fill(0) }
    }

    fun dropKey(index: Int) { keyPrefs()?.edit()?.remove("k_$index")?.commit() }

    /** Trava, modo seguro, esquecer a carteira: apaga todas as chaves guardadas (os endereços continuam; levar pede a digital). */
    fun dropKeys() { keyPrefs()?.edit()?.clear()?.commit() }

    /** Marca quanto SOL a sua carteira pôs no endereço (para a taxa). */
    @Synchronized fun setFunded(index: Int, lamports: Long) {
        save(slots().map { if (it.index == index) it.copy(funded = lamports) else it })
    }

    fun forget() { prefs()?.edit()?.clear()?.commit(); dropKeys() }
}
