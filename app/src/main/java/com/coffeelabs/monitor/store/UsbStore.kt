package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.UsbLogic

/**
 * Chat USBc (1.70.0): os aparelhos que passaram pela porta e os alertas. Dizem por onde você anda (rede, carro),
 * então ficam só no celular, cifrados com uma chave do chip. Nada vai para o backup nem sai do Hélio.
 */
object UsbStore {
    private const val PREFS = "helio_usb_hist"
    private val aad = "helio-usb-v1".toByteArray()
    private val sealer by lazy { KeystoreSealer("helio_usb") }
    @Volatile private var app: Context? = null

    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized private fun load(): Pair<List<UsbLogic.Seen>, List<UsbLogic.Event>> = runCatching {
        val b64 = prefs()?.getString("h", null) ?: return emptyList<UsbLogic.Seen>() to emptyList()
        UsbLogic.decode(String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), aad), Charsets.UTF_8))
    }.getOrDefault(emptyList<UsbLogic.Seen>() to emptyList())

    @Synchronized private fun save(seen: List<UsbLogic.Seen>, events: List<UsbLogic.Event>) {
        runCatching {
            val sealed = sealer.seal(UsbLogic.encode(seen, events).toByteArray(Charsets.UTF_8), aad)
            prefs()?.edit()?.putString("h", Base64.encodeToString(sealed, Base64.NO_WRAP))?.apply()
        }
    }

    fun seen(): List<UsbLogic.Seen> = UsbLogic.ordered(load().first)

    fun events(): List<UsbLogic.Event> = UsbLogic.keepEvents(load().second, System.currentTimeMillis())

    fun get(key: String): UsbLogic.Seen? = load().first.firstOrNull { it.key == key }

    /**
     * Registra o que acabou de aparecer. Devolve o card atualizado e se ele é novo.
     * Cada plugada que conta vira uma linha "Plugado" na linha do tempo dele ([detail] = o que ele disse ser, a potência ou o modo do cabo).
     */
    @Synchronized fun record(s: UsbLogic.Sighting, detail: String, now: Long = System.currentTimeMillis()): Pair<UsbLogic.Seen, Boolean> {
        val (seen, events) = load()
        val old = seen.firstOrNull { it.key == s.key }
        val (out, isNew) = UsbLogic.record(seen, s, now)
        val upd = out.first { it.key == s.key }
        val counted = isNew || (old != null && upd.count > old.count)
        save(out, if (counted) UsbLogic.addEvent(events, UsbLogic.Event(now, s.key, "Plugado", detail, UsbLogic.Level.OK)) else events)
        return upd to isNew
    }

    @Synchronized fun event(e: UsbLogic.Event) {
        val (seen, events) = load()
        save(seen, UsbLogic.addEvent(events, e))
    }

    @Synchronized fun trust(key: String, on: Boolean) { val (s, e) = load(); save(UsbLogic.trust(s, key, on), e) }

    @Synchronized fun rename(key: String, name: String) { val (s, e) = load(); save(UsbLogic.rename(s, key, name), e) }

    @Synchronized fun forget(key: String) { val (s, e) = load(); save(UsbLogic.forget(s, key), e.filter { it.key != key }) }

    /** Apaga a linha do tempo (alertas); os cards e a sua lista de confiança ficam. */
    @Synchronized fun clearEvents() { val (s, _) = load(); save(s, emptyList()) }
}
