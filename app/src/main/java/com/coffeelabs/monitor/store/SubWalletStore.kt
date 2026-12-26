package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.SubMode
import com.coffeelabs.monitor.data.SubWallet
import com.coffeelabs.monitor.data.SubWallets
import com.coffeelabs.monitor.data.WalletKeys

/**
 * Subcarteiras internas da Wallet (1.16.0). A lista (nomes, endereços públicos, limites) fica lacrada com a chave da
 * Wallet no chip. A chave de uma subcarteira só fica guardada quando um bot opera nela SOZINHO: lacrada por uma
 * chave do Keystore que NÃO pede digital (é o que deixa o bot assinar em segundo plano). A frase da Wallet continua
 * no cofre com digital, e é dela que tudo se recupera.
 *
 * Pânico e modo seguro: [lockAll] pausa todos os bots e apaga as chaves guardadas. O dinheiro fica parado nas
 * subcarteiras; para o bot voltar, você liga o modo sozinho de novo com a digital (a chave sai da frase outra vez).
 */
object SubWalletStore {
    private const val PREFS = "helio_wallet_subs"
    private val aadList = "helio-wallet-subs-v1".toByteArray()
    private val listSealer by lazy { KeystoreSealer("helio_wallet") }
    private val keySealer by lazy { KeystoreSealer("helio_bot_keys") }
    @Volatile private var app: Context? = null

    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun keyAad(w: SubWallet) = "helio-bot-key-v1:${w.address}".toByteArray()

    fun list(): List<SubWallet> = runCatching {
        val b64 = prefs()?.getString("list", null) ?: return emptyList()
        SubWallets.decode(String(listSealer.open(Base64.decode(b64, Base64.NO_WRAP), aadList), Charsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun save(list: List<SubWallet>) {
        val p = prefs() ?: error("Wallet sem contexto")
        val sealed = listSealer.seal(SubWallets.encode(list).toByteArray(Charsets.UTF_8), aadList)
        p.edit().putString("list", Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()
    }

    fun get(id: String): SubWallet? = list().firstOrNull { it.id == id }
    fun forBot(botId: String): SubWallet? = list().firstOrNull { it.botId == botId }
    fun addresses(): Set<String> = list().map { it.address }.toSet()

    @Synchronized fun upsert(w: SubWallet) { save(list().filter { it.id != w.id } + w) }

    /**
     * Cria a subcarteira a partir da frase aberta pela digital ([entropy], quem chama apaga). Se [botId] e
     * [alone], já guarda a chave para o bot operar sozinho.
     */
    @Synchronized fun create(entropy: ByteArray, name: String, botId: String?, alone: Boolean, maxTradeUsdc: Double, dayLossPct: Double, now: Long = System.currentTimeMillis(), fighter: String? = null): SubWallet {
        val all = list()
        SubWallets.nameProblem(name, all)?.let { error(it) }
        if (botId != null && all.any { it.botId == botId }) error("Esse bot já tem uma subcarteira.")
        if (fighter != null && (botId != null || all.any { it.fighter == fighter })) error("Esse bot do treino já tem uma subcarteira.")
        if (botId != null || fighter != null) SubWallets.limitsProblem(maxTradeUsdc, dayLossPct)?.let { error(it) }
        val idx = SubWallets.nextIndex(all) ?: error("Chegou no máximo de ${SubWallets.MAX} subcarteiras.")
        val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
        try {
            val addr = SubWallets.address(seed, idx)
            val w = SubWallet(
                id = "sub$idx-${now % 100_000}", name = name.trim(), index = idx, address = addr, botId = botId, fighter = fighter,
                mode = if (botId == null && fighter == null) SubMode.MANUAL else if (alone) SubMode.SOZINHO else SubMode.PAUSADO,
                maxTradeUsdc = maxTradeUsdc, dayLossPct = dayLossPct, createdAt = now,
            )
            if (w.mode == SubMode.SOZINHO) storeKey(w, seed)
            save(all + w)
            WalletBotStore.event("Subcarteira \"${w.name}\" criada${if (botId != null) " para o bot" else if (fighter != null) " para um bot do treino" else ""} (${addr.take(4)}…${addr.takeLast(4)}).", now)
            return w
        } finally { seed.fill(0) }
    }

    /**
     * 1.17.0: o bot do treino [fighter] acabou de ser promovido como [botId]. Se havia subcarteira reservada para ele,
     * ela passa a ser dele: no modo sozinho, já opera no próximo sinal. Devolve a subcarteira, se havia.
     */
    @Synchronized fun linkFighter(fighter: String, botId: String, now: Long = System.currentTimeMillis()): SubWallet? {
        val w = list().firstOrNull { it.fighter == fighter && it.botId == null } ?: return null
        val linked = w.copy(botId = botId, fighter = null)
        upsert(linked)
        WalletBotStore.event(
            "\"${w.name}\" era reservada para este bot no treino: agora ele é dela" +
                if (w.mode == SubMode.SOZINHO && hasKey(w)) " e já opera sozinho, até ${com.coffeelabs.monitor.data.WalletLogic.usdc(w.maxTradeUsdc)} por troca." else " (pausado: ligue com a digital).",
            now,
        )
        return linked
    }

    /** O Estoque (1.16.0), se já foi criado. */
    fun estoque(): SubWallet? = list().firstOrNull { it.estoque }

    /**
     * Cria o Estoque, a subcarteira secreta dos ativos (conta 2 da frase, m/44'/501'/1'/0'). Sempre o mesmo endereço:
     * depois de restaurar a frase, criar de novo traz o mesmo Estoque. Nunca guarda chave (nada assina sozinho nele).
     */
    @Synchronized fun createEstoque(entropy: ByteArray, now: Long = System.currentTimeMillis()): SubWallet {
        estoque()?.let { return it }
        val all = list()
        val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
        try {
            val addr = SubWallets.address(seed, SubWallets.ESTOQUE_INDEX)
            val name = if (all.any { it.name.equals("Estoque", ignoreCase = true) }) "Estoque secreto" else "Estoque"
            val w = SubWallet(id = "estoque", name = name, index = SubWallets.ESTOQUE_INDEX, address = addr, createdAt = now)
            save(all + w)
            return w
        } finally { seed.fill(0) }
    }

    private fun storeKey(w: SubWallet, seed: ByteArray) {
        require(!w.estoque) { "o Estoque nunca guarda chave" }
        val k = SubWallets.key(seed, w.index)
        try {
            check(WalletKeys.base58(WalletKeys.publicKey(k)) == w.address) { "a frase não bate com a subcarteira" }
            val sealed = keySealer.seal(k, keyAad(w))
            prefs()?.edit()?.putString("k_${w.id}", Base64.encodeToString(sealed, Base64.NO_WRAP))?.commit()
        } finally { k.fill(0) }
    }

    fun hasKey(w: SubWallet): Boolean = prefs()?.contains("k_${w.id}") == true

    /** Liga o modo sozinho (ou muda os limites) com a frase aberta pela digital. */
    @Synchronized fun setAlone(entropy: ByteArray, id: String, maxTradeUsdc: Double, dayLossPct: Double) {
        val w = get(id) ?: error("subcarteira não encontrada")
        if (w.estoque) error("O Estoque não tem bot: nada assina sozinho nele.")
        if (!w.hasBot) error("Essa subcarteira não tem bot.")
        SubWallets.limitsProblem(maxTradeUsdc, dayLossPct)?.let { error(it) }
        val seed = WalletKeys.seed(WalletKeys.toWords(entropy))
        try { storeKey(w, seed) } finally { seed.fill(0) }
        upsert(w.copy(mode = SubMode.SOZINHO, maxTradeUsdc = maxTradeUsdc, dayLossPct = dayLossPct, pausedWhy = null, dayStartUsd = null))
        WalletBotStore.event("\"${w.name}\": bot opera sozinho, até ${com.coffeelabs.monitor.data.WalletLogic.usdc(maxTradeUsdc)} por troca e perda de até ${com.coffeelabs.monitor.data.WalletLogic.signed(-dayLossPct)} no dia.")
    }

    /** Pausa o bot da subcarteira e apaga a chave guardada (para voltar, a digital de novo). */
    @Synchronized fun pause(id: String, why: String) {
        val w = get(id) ?: return
        prefs()?.edit()?.remove("k_${w.id}")?.commit()
        if (w.mode == SubMode.SOZINHO) {
            upsert(w.copy(mode = SubMode.PAUSADO, pausedWhy = why))
            WalletBotStore.event("\"${w.name}\": bot pausado ($why). O saldo continua na subcarteira.")
        }
    }

    /** Pânico, modo seguro: todos os bots param e as chaves guardadas somem. O dinheiro fica onde está. */
    @Synchronized fun lockAll(why: String) {
        val all = list()
        val p = prefs() ?: return
        p.edit().apply { all.forEach { remove("k_${it.id}") } }.commit()
        if (all.any { it.mode == SubMode.SOZINHO }) {
            save(all.map { if (it.mode == SubMode.SOZINHO) it.copy(mode = SubMode.PAUSADO, pausedWhy = why) else it })
            WalletBotStore.event("Bots das subcarteiras pausados: $why. O dinheiro ficou nas subcarteiras.")
        }
    }

    /** Usa a chave guardada do bot e apaga a cópia da memória no fim. */
    fun <T> withKey(w: SubWallet, use: (ByteArray) -> T): T {
        val b64 = prefs()?.getString("k_${w.id}", null) ?: error("a chave do bot não está guardada")
        val k = keySealer.open(Base64.decode(b64, Base64.NO_WRAP), keyAad(w))
        try {
            check(k.size == 32 && WalletKeys.base58(WalletKeys.publicKey(k)) == w.address) { "a chave guardada não bate com a subcarteira" }
            return use(k)
        } finally { k.fill(0) }
    }

    /** Tirou a subcarteira da lista (só vazia; o endereço volta pela frase se precisar). */
    @Synchronized fun remove(id: String) {
        prefs()?.edit()?.remove("k_$id")?.commit()
        save(list().filter { it.id != id })
    }

    /** Carteira tirada do celular: as subcarteiras e as chaves vão junto (a frase traz de volta). */
    fun forget() { prefs()?.edit()?.clear()?.commit() }
}
