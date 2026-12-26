package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.SendLimits
import com.coffeelabs.monitor.data.SentRecord
import com.coffeelabs.monitor.data.WalletSend

/**
 * Limites de envio e envios feitos (1.3.0). Ficam só no celular, cifrados com a chave da Wallet no chip.
 * Os envios servem para o limite do dia e para saber quais endereços você já usou (endereço novo pede conferência).
 */
object WalletSendStore {
    private const val PREFS = "helio_wallet_send"
    private val aadLimits = "helio-wallet-limits-v1".toByteArray()
    private val aadLog = "helio-wallet-sent-v1".toByteArray()
    private val sealer by lazy { KeystoreSealer("helio_wallet") }
    @Volatile private var app: Context? = null

    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(key: String, aad: ByteArray): String? = runCatching {
        val b64 = prefs()?.getString(key, null) ?: return null
        String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), aad), Charsets.UTF_8)
    }.getOrNull()

    private fun write(key: String, aad: ByteArray, text: String) {
        val sealed = sealer.seal(text.toByteArray(Charsets.UTF_8), aad)
        prefs()?.edit()?.putString(key, Base64.encodeToString(sealed, Base64.NO_WRAP))?.commit()
    }

    fun limits(): SendLimits? = read("limits", aadLimits)?.let(WalletSend::decodeLimits)

    /** Quem chama já pediu a digital. */
    fun setLimits(l: SendLimits) = write("limits", aadLimits, WalletSend.encodeLimits(l))

    fun log(): List<SentRecord> = read("log", aadLog)?.let(WalletSend::decodeLog) ?: emptyList()

    @Synchronized fun record(r: SentRecord) {
        write("log", aadLog, WalletSend.encodeLog(WalletSend.trim(log() + r, r.at)))
    }

    /** Endereços que você já usou ou que estão na lista do Saldo (não pedem a conferência das letras). */
    fun known(): Set<String> = log().map { it.to }.toSet() + WalletStore.watched().map { it.address } + SubWalletStore.addresses() + ReceiveSlotStore.addresses()

    // ---------- 1.14.0: escudo contra o endereço parecido ----------
    private val aadPeers = "helio-wallet-peers-v1".toByteArray()
    private val aadPoison = "helio-wallet-poison-v1".toByteArray()
    private const val MAX_SET = 500

    private fun readSet(key: String, aad: ByteArray): List<String> = read(key, aad)?.lines()?.filter { it.isNotBlank() } ?: emptyList()

    /** Quem já moveu valor de verdade com você (lido do extrato). Entra na comparação, mas ainda pede a conferência das letras. */
    fun peers(): Set<String> = readSet("peers", aadPeers).toSet()

    /** Endereços que o extrato marcou como golpe. Enviar para eles é barrado. */
    fun poison(): Set<String> = readSet("poison", aadPoison).toSet()

    @Synchronized fun addPeers(list: Collection<String>) {
        val cur = readSet("peers", aadPeers)
        val add = list.filter { it !in cur }
        if (add.isNotEmpty()) write("peers", aadPeers, (cur + add).takeLast(MAX_SET).joinToString("\n"))
    }

    @Synchronized fun addPoison(list: Collection<String>) {
        val cur = readSet("poison", aadPoison)
        val add = list.filter { it !in cur }
        if (add.isNotEmpty()) write("poison", aadPoison, (cur + add).takeLast(MAX_SET).joinToString("\n"))
    }

    /**
     * Aprende com o que o extrato mostrou: golpes ficam marcados (envio barrado) e quem moveu valor de verdade com você
     * entra na comparação. [lines] = (contraparte, é poeira/zero/falhou, marca).
     */
    fun learn(lines: List<Triple<String?, Boolean, com.coffeelabs.monitor.data.MoveFlag?>>) {
        runCatching {
            addPoison(lines.filter { it.third == com.coffeelabs.monitor.data.MoveFlag.POISON }.mapNotNull { it.first })
            addPeers(com.coffeelabs.monitor.data.AddressGuard.peers(lines))
        }
    }

    /** Tudo o que serve de comparação para pegar o parecido (o que você usou, a lista do Saldo e quem já te pagou). */
    fun compareSet(): Set<String> = known() + peers()

    /** Carteira tirada do celular: limites e histórico vão junto. */
    fun forget() { prefs()?.edit()?.clear()?.commit() }
}
