package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.BotEvent
import com.coffeelabs.monitor.data.BotHit
import com.coffeelabs.monitor.data.BotLimits
import com.coffeelabs.monitor.data.BotRule
import com.coffeelabs.monitor.data.BotTrade
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.WalletBot
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import com.coffeelabs.monitor.work.Alerts

/**
 * Bot da Wallet (1.4.0): limites, a regra, o diário e as trocas feitas. Tudo só no celular, cifrado com a chave da
 * Wallet no chip. A vigia do Hélio (~15 min) e a aba Bot aberta (a cada 30 s) olham o preço; quando um alvo bate,
 * a regra fica "esperando a digital" e o Hélio avisa. Nada aqui assina: a troca é sempre na tela, com a digital.
 */
object WalletBotStore {
    private const val PREFS = "helio_wallet_bot"
    private val aadLimits = "helio-wallet-bot-limits-v1".toByteArray()
    private val aadRule = "helio-wallet-bot-rule-v1".toByteArray()
    private val aadEvents = "helio-wallet-bot-events-v1".toByteArray()
    private val aadTrades = "helio-wallet-bot-trades-v1".toByteArray()
    private val sealer by lazy { KeystoreSealer("helio_wallet") }
    @Volatile private var app: Context? = null

    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(key: String, aad: ByteArray): String? = runCatching {
        val b64 = prefs()?.getString(key, null) ?: return null
        String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), aad), Charsets.UTF_8)
    }.getOrNull()

    private fun write(key: String, aad: ByteArray, text: String?) {
        val p = prefs() ?: return
        if (text == null) { p.edit().remove(key).commit(); return }
        val sealed = sealer.seal(text.toByteArray(Charsets.UTF_8), aad)
        p.edit().putString(key, Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()
    }

    fun limits(): BotLimits? = read("limits", aadLimits)?.let(WalletBot::decodeLimits)
    /** Quem chama já pediu a digital. */
    fun setLimits(l: BotLimits) { write("limits", aadLimits, WalletBot.encodeLimits(l)); event("Limites: ${com.coffeelabs.monitor.data.WalletLogic.brl(l.perTradeBrl)} por troca, ${com.coffeelabs.monitor.data.WalletLogic.brl(l.perDayBrl)} por dia.") }

    fun rule(): BotRule? = read("rule", aadRule)?.let(WalletBot::decodeRule)
    @Synchronized fun setRule(r: BotRule?) = write("rule", aadRule, r?.let(WalletBot::encodeRule))

    fun events(): List<BotEvent> = read("events", aadEvents)?.let(WalletBot::decodeEvents) ?: emptyList()
    @Synchronized fun event(text: String, at: Long = System.currentTimeMillis()) {
        write("events", aadEvents, WalletBot.encodeEvents((events() + BotEvent(at, text)).takeLast(WalletBot.MAX_EVENTS)))
    }

    fun trades(): List<BotTrade> = read("trades", aadTrades)?.let(WalletBot::decodeTrades) ?: emptyList()
    @Synchronized fun recordTrade(t: BotTrade) {
        write("trades", aadTrades, WalletBot.encodeTrades((trades() + t).filter { t.at - it.at < 40L * 86_400_000 }.takeLast(200)))
    }

    /** Pausa a regra (você ou a trava). Nada é apagado. */
    @Synchronized fun pause(why: String) {
        val r = rule() ?: return
        if (!r.active || r.done) return
        setRule(r.copy(active = false))
        event("Pausado: $why.")
    }

    /**
     * Confere o preço contra a regra. Bateu: marca o alvo (esperando a digital), anota no diário e avisa.
     * Devolve o lado que bateu agora (ou null). Chamado pela vigia e pela aba Bot.
     */
    @Synchronized fun evaluate(priceUsd: Double, alerts: Alerts?, now: Long = System.currentTimeMillis()): com.coffeelabs.monitor.data.BotSide? {
        val r = rule() ?: return null
        val side = WalletBot.check(r, priceUsd) ?: return null
        setRule(r.copy(hit = BotHit(side, priceUsd, now)))
        val (title, text) = WalletBot.hitAlert(side, priceUsd, r)
        event("$title: ${com.coffeelabs.monitor.data.WalletLogic.usd(priceUsd)}. Esperando a sua digital.", now)
        alerts?.raise("wallet:bot", if (side == com.coffeelabs.monitor.data.BotSide.PERDA) Severity.MEDIUM else Severity.INFO, title, text, cooldownMs = 0)
        return side
    }

    /** Vigia em segundo plano (~15 min). Só lê o preço público do SOL; nunca assina. Nunca lança erro. */
    fun check(ctx: Context, alerts: Alerts) {
        runCatching {
            init(ctx)
            SeedVault.init(ctx)
            if (SeedVault.address() == null) return
            val r = rule() ?: return
            if (!r.active || r.done || r.hit != null) return
            NetGate.init(ctx)
            if (NetGate.offline() || !NetGate.enabled(NetGate.Conn.MERCADO)) return
            evaluate(WalletClient.solUsd(), alerts)
        }
    }

    /** Carteira tirada do celular: o bot vai junto. */
    fun forget() { prefs()?.edit()?.clear()?.commit() }
}
