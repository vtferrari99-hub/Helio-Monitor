package com.coffeelabs.monitor.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.LanLogic
import com.coffeelabs.monitor.data.LanScan
import com.coffeelabs.monitor.data.RouterPorts
import com.coffeelabs.monitor.data.RouterPortsLogic
import com.coffeelabs.monitor.data.NetProfileLogic
import com.coffeelabs.monitor.data.RouterFileLogic
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Vigia da rede de casa: guarda (só no celular) os aparelhos de cada Wi-Fi que você mandou vigiar,
 * varre a cada 30 min no Wi-Fi e sempre que você conecta, e avisa com pop-up quando entra
 * um aparelho que nunca esteve na sua rede.
 */
object LanWatch {
    private const val WORK = "helio-rede"
    const val ACTION_KNOWN = "com.coffeelabs.monitor.LAN_KNOWN"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_lan", Context.MODE_PRIVATE)

    /** Rede = nome do Wi-Fi + roteador (sem o nome, não dá para saber se é a sua casa). */
    fun keyOf(ssid: String?, gateway: String?): String? = if (ssid.isNullOrBlank() || gateway.isNullOrBlank()) null else "$ssid|$gateway"

    fun watched(ctx: Context, key: String?) = key != null && prefs(ctx).getBoolean("watch:$key", false)
    fun anyWatched(ctx: Context) = prefs(ctx).all.keys.any { it.startsWith("watch:") && prefs(ctx).getBoolean(it, false) }

    fun setWatched(ctx: Context, key: String, on: Boolean) {
        prefs(ctx).edit().putBoolean("watch:$key", on).apply()
        if (on) schedule(ctx) else if (!anyWatched(ctx)) WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    // ---------- guardar e ler ----------

    @Synchronized fun load(ctx: Context, key: String): MutableList<LanLogic.Known> {
        val raw = prefs(ctx).getString("net:$key", null) ?: return mutableListOf()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                LanLogic.Known(
                    id = o.getString("id"), ip = o.getString("ip"), name = o.optString("n").ifBlank { null },
                    kind = runCatching { LanLogic.Kind.valueOf(o.getString("k")) }.getOrDefault(LanLogic.Kind.UNKNOWN),
                    nick = o.optString("a").ifBlank { null }, known = o.optBoolean("c", false),
                    first = o.optLong("f"), last = o.optLong("l"), sig = o.optString("s"),
                )
            }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    @Synchronized fun save(ctx: Context, key: String, list: List<LanLogic.Known>) {
        val a = JSONArray()
        list.forEach { k ->
            a.put(JSONObject().put("id", k.id).put("ip", k.ip).put("n", k.name ?: "").put("k", k.kind.name).put("a", k.nick ?: "")
                .put("c", k.known).put("f", k.first).put("l", k.last).put("s", k.sig))
        }
        prefs(ctx).edit().putString("net:$key", a.toString()).apply()
    }

    /** Ordem da última lista mostrada (para "o 3 é a TV"). */
    fun routerOf(ctx: Context): Pair<String?, String?> = prefs(ctx).let { it.getString("rGw", null) to it.getString("rBrand", null) }

    private fun saveOrder(ctx: Context, key: String?, items: List<LanLogic.Item>) {
        val a = JSONArray()
        items.forEach {
            a.put(JSONObject().put("i", it.index).put("id", it.id).put("d", it.display).put("k", it.kind.name).put("ip", it.ip).put("c", it.known)
                .put("p", JSONArray(it.ports.toList())).put("s", JSONArray(it.services.toList())).put("h", it.hint ?: "").put("f", it.first)
                .put("n", it.name ?: "").put("a", it.nick ?: ""))
        }
        val gw = items.firstOrNull { it.kind == LanLogic.Kind.ROUTER && it.id == "router" }
        prefs(ctx).edit().putString("order", a.toString()).putString("orderKey", key ?: "")
            .putString("rGw", gw?.ip).putString("rBrand", LanLogic.routerBrand(gw?.let { LanLogic.Found(it.ip, gateway = true, title = it.hint) })).apply()
    }

    fun lastItems(ctx: Context): Pair<String?, List<LanLogic.Item>> {
        val p = prefs(ctx)
        val key = p.getString("orderKey", "")?.ifBlank { null }
        val items = runCatching {
            val a = JSONArray(p.getString("order", "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val p = o.optJSONArray("p")
                val sv = o.optJSONArray("s")
                LanLogic.Item(o.getInt("i"), o.getString("id"), o.getString("d"),
                    runCatching { LanLogic.Kind.valueOf(o.getString("k")) }.getOrDefault(LanLogic.Kind.UNKNOWN), o.getString("ip"), false, o.optBoolean("c", true),
                    ports = if (p == null) emptySet() else (0 until p.length()).map { p.getInt(it) }.toSet(),
                    services = if (sv == null) emptySet() else (0 until sv.length()).map { sv.getString(it) }.toSet(),
                    hint = o.optString("h").ifBlank { null }, first = o.optLong("f"),
                    name = o.optString("n").ifBlank { null }, nick = o.optString("a").ifBlank { null })
            }
        }.getOrDefault(emptyList())
        return key to items
    }

    // ---------- histórico ----------

    /** Anota quem entrou/saiu desde a última varredura (só em rede vigiada). Guarda os últimos 300 eventos. */
    @Synchronized private fun track(ctx: Context, key: String, items: List<LanLogic.Item>, store: List<LanLogic.Known>, first: Boolean) {
        val p = prefs(ctx)
        val state = runCatching {
            val o = JSONObject(p.getString("pres:$key", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getInt(it) }.toMutableMap()
        }.getOrDefault(mutableMapOf())
        val firstRun = first || state.isEmpty()
        val ev = LanLogic.diff(state, items, store.associate { it.id to (it.display to it.ip) }, System.currentTimeMillis(), firstRun)
        val e = p.edit().putString("pres:$key", JSONObject(state as Map<*, *>).toString())
        if (ev.isNotEmpty()) {
            val a = runCatching { JSONArray(p.getString("hist:$key", "[]")) }.getOrDefault(JSONArray())
            ev.forEach { a.put(JSONObject().put("t", it.time).put("j", it.joined).put("id", it.id).put("n", it.name).put("ip", it.ip).put("w", it.isNew)) }
            val trimmed = JSONArray()
            for (i in maxOf(0, a.length() - 300) until a.length()) trimmed.put(a.get(i))
            e.putString("hist:$key", trimmed.toString())
        }
        e.apply()
    }

    /** Eventos da rede vigiada mostrada por último (ou de qualquer vigiada), do mais antigo ao mais novo. */
    /** Estou vigiando alguma rede (quem entra e sai)? */
    fun isWatching(ctx: Context): Boolean = prefs(ctx).all.keys.any { it.startsWith("watch:") }

    fun history(ctx: Context): List<LanLogic.Event> {
        val p = prefs(ctx)
        val key = lastItems(ctx).first?.takeIf { p.contains("hist:$it") }
            ?: p.all.keys.firstOrNull { it.startsWith("hist:") }?.removePrefix("hist:") ?: return emptyList()
        return runCatching {
            val a = JSONArray(p.getString("hist:$key", "[]"))
            (0 until a.length()).map { i -> a.getJSONObject(i).let { LanLogic.Event(it.getLong("t"), it.getBoolean("j"), it.getString("id"), it.getString("n"), it.getString("ip"), it.optBoolean("w")) } }
        }.getOrDefault(emptyList())
    }

    fun mark(ctx: Context, what: String) { prefs(ctx).edit().putLong("mark:$what", System.currentTimeMillis()).apply() }
    fun markAt(ctx: Context, what: String): Long = prefs(ctx).getLong("mark:$what", 0L)

    // ---------- varrer ----------

    /** Varre agora e junta com o que já conhece. [remember] = guardar (só em rede vigiada). */
    fun scanView(ctx: Context): LanLogic.View {
        val r = LanScan.scan(ctx)
        if (!r.ok) return LanLogic.View(false, r.reason)
        val key = keyOf(r.ssid, r.gateway)
        val watched = watched(ctx, key)
        val prof = profile(ctx, key)
        val store = if (key != null && watched) load(ctx, key) else (key?.let { load(ctx, it) } ?: mutableListOf())
        val (items, firstTime) = LanLogic.merge(store, r.found, System.currentTimeMillis(), NetProfileLogic.maxStore(prof))
        // empresa aprendendo e rede de visitantes: quem aparece entra no "normal"
        if (key != null && (prof == NetProfileLogic.Profile.VISITANTES ||
                (prof == NetProfileLogic.Profile.EMPRESA && NetProfileLogic.learningLeft(profileSince(ctx, key), System.currentTimeMillis()) > 0))) store.forEach { it.known = true }
        if (key != null && watched) { save(ctx, key, store); track(ctx, key, items, store, firstTime) }
        saveOrder(ctx, key, items)
        if (key != null && watched) prefs(ctx).edit().putLong("last:$key", System.currentTimeMillis()).apply()
        return LanLogic.View(
            ok = true, network = r.ssid, gateway = r.gateway,
            items = if (watched) items else items.map { it.copy(isNew = false) },
            router = LanLogic.routerFindings(r.gatewayPorts, r.upnp, r.found),
            watched = watched, canWatch = key != null, firstTime = firstTime && watched, tookMs = r.tookMs,
            routerBrand = LanLogic.routerBrand(r.found.firstOrNull { it.gateway }),
        )
    }

    /** Começa a vigiar a rede atual: a primeira varredura vira a lista "de casa". */
    fun startWatching(ctx: Context): LanLogic.View {
        val r = LanScan.scan(ctx)
        if (!r.ok) return LanLogic.View(false, r.reason)
        val key = keyOf(r.ssid, r.gateway) ?: return LanLogic.View(false, "sem o nome do Wi-Fi", canWatch = false)
        setWatched(ctx, key, true)
        val store = load(ctx, key)
        val (items, firstTime) = LanLogic.merge(store, r.found, System.currentTimeMillis(), NetProfileLogic.maxStore(profile(ctx, key)))
        save(ctx, key, store)
        track(ctx, key, items, store, firstTime)
        saveOrder(ctx, key, items)
        return LanLogic.View(true, network = r.ssid, gateway = r.gateway, items = items,
            router = LanLogic.routerFindings(r.gatewayPorts, r.upnp, r.found), watched = true, canWatch = true, firstTime = firstTime, tookMs = r.tookMs,
            routerBrand = LanLogic.routerBrand(r.found.firstOrNull { it.gateway }))
    }

    fun stopWatching(ctx: Context): Boolean {
        val (key, _) = lastItems(ctx)
        val keys = prefs(ctx).all.keys.filter { it.startsWith("watch:") }
        val target = key?.let { "watch:$it" }?.takeIf { it in keys }
        prefs(ctx).edit().apply { (if (target != null) listOf(target) else keys).forEach { putBoolean(it, false) } }.apply()
        if (!anyWatched(ctx)) WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
        return true
    }

    /** Dá apelido / marca como de casa (pela lista mostrada por último). */
    fun update(ctx: Context, ref: String?, nick: String?, known: Boolean?): List<LanLogic.Item> {
        val (key, items) = lastItems(ctx)
        val targets = if (ref == null) items.filter { it.kind != LanLogic.Kind.SELF } else listOfNotNull(LanLogic.findItem(ref, items))
        if (targets.isEmpty()) return emptyList()
        // sem o nome do Wi-Fi (sem localização) não dá para guardar, mas a resposta continua valendo
        if (key == null) return targets
        val store = load(ctx, key)
        targets.forEach { t -> store.firstOrNull { it.id == t.id }?.let { k -> nick?.let { k.nick = it }; known?.let { k.known = it } } }
        save(ctx, key, store)
        return targets
    }

    fun markKnownById(ctx: Context, key: String, id: String) {
        val store = load(ctx, key)
        store.firstOrNull { it.id == id }?.known = true
        save(ctx, key, store)
    }

    fun forget(ctx: Context) {
        val (key, _) = lastItems(ctx)
        if (key != null) prefs(ctx).edit().remove("net:$key").apply()
    }

    // ---------- vigiar sozinho ----------

    fun schedule(ctx: Context) {
        if (!anyWatched(ctx)) return
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LanWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                .build(),
        )
    }

    // ---------- portas do roteador ----------

    private fun mapKey(gw: String) = "upnpMap:$gw"

    /** Portas para a internet da última leitura neste roteador (null = nunca li). */
    private fun lastMaps(ctx: Context, gw: String): Set<String>? = prefs(ctx).getStringSet(mapKey(gw), null)?.toSet()

    private fun saveMaps(ctx: Context, r: RouterPortsLogic.Report) {
        val gw = r.gateway ?: return
        if (r.upnp != RouterPortsLogic.Upnp.READ) return
        prefs(ctx).edit().putStringSet(mapKey(gw), r.mappings.filter { it.enabled }.map { it.key }.toSet()).apply()
    }

    /** "portas do roteador": bate nas portas e lê o que está aberto para a internet (marca as novas). */
    fun routerPorts(ctx: Context): RouterPortsLogic.Report {
        val gw = routerOf(ctx).first
        val r = RouterPorts.check(ctx, gw?.let { lastMaps(ctx, it) })
        // primeira leitura neste roteador: nada é "novo"
        val fixed = if (r.gateway != null && r.gateway != gw) r.copy(fresh = RouterPortsLogic.newKeys(r.mappings, lastMaps(ctx, r.gateway))) else r
        saveMaps(ctx, fixed)
        return fixed
    }

    // ---------- perfil da rede: casa, empresa, visitantes ----------

    fun profile(ctx: Context, key: String?): NetProfileLogic.Profile =
        key?.let { prefs(ctx).getString("prof:$it", null) }?.let { runCatching { NetProfileLogic.Profile.valueOf(it) }.getOrNull() } ?: NetProfileLogic.Profile.CASA

    fun profileSince(ctx: Context, key: String): Long = prefs(ctx).getLong("profSince:$key", 0L)

    /** Marca a rede atual (a da última varredura) como casa, empresa ou visitantes. Empresa e visitantes ficam vigiadas. */
    fun setProfile(ctx: Context, p: NetProfileLogic.Profile): NetProfileLogic.State {
        val v = scanView(ctx)
        if (!v.ok) return NetProfileLogic.State(false, v.reason)
        val key = keyOf(v.network, v.gateway) ?: return NetProfileLogic.State(false, "sem o nome do Wi-Fi não sei que rede é esta (ligue a localização para o Hélio)")
        val e = prefs(ctx).edit()
        when (p) {
            NetProfileLogic.Profile.CASA -> e.remove("prof:$key").remove("profSince:$key")
            else -> {
                if (profile(ctx, key) != p) e.putLong("profSince:$key", System.currentTimeMillis())
                e.putString("prof:$key", p.name)
                // roteador da rede interna: na rede de visitantes eu confiro se ele responde (não deveria)
                if (p == NetProfileLogic.Profile.EMPRESA) v.gateway?.let { e.putString("empresaGw", it) }
            }
        }
        e.apply()
        if (p != NetProfileLogic.Profile.CASA) {
            setWatched(ctx, key, true)
            // na empresa, o que já está na rede entra no "normal" que estou aprendendo
            if (p == NetProfileLogic.Profile.EMPRESA) load(ctx, key).also { st -> st.forEach { it.known = true }; save(ctx, key, st) }
        }
        return state(ctx, v)
    }

    /** Como está a rede atual (varre agora). */
    fun profileState(ctx: Context): NetProfileLogic.State {
        val v = scanView(ctx)
        if (!v.ok) return NetProfileLogic.State(false, v.reason)
        return state(ctx, v)
    }

    private fun state(ctx: Context, v: LanLogic.View): NetProfileLogic.State {
        val key = keyOf(v.network, v.gateway)
        val p = profile(ctx, key)
        val now = System.currentTimeMillis()
        val newToday = if (key == null) 0 else history(ctx).count { it.isNew && it.joined && now - it.time < 24 * 3_600_000L }
        return NetProfileLogic.State(
            ok = true, profile = p, network = v.network,
            learningLeft = if (key != null && p == NetProfileLogic.Profile.EMPRESA) NetProfileLogic.learningLeft(profileSince(ctx, key), now) else 0,
            devices = key?.let { load(ctx, it).size } ?: v.items.size,
            newToday = newToday,
            risky = NetProfileLogic.riskyDevices(v.items).map { (i, ports) -> "${i.display} (${i.ip})" to ports },
            guest = if (p == NetProfileLogic.Profile.VISITANTES) guestFindings(ctx, v.gateway, v.items) else emptyList(),
        )
    }

    /** Rede de visitantes: isolamento entre aparelhos e alcance da rede interna. */
    private fun guestFindings(ctx: Context, gateway: String?, items: List<LanLogic.Item>): List<LanLogic.Finding> {
        val internal = prefs(ctx).getString("empresaGw", null)
        val self = items.firstOrNull { it.kind == LanLogic.Kind.SELF }?.ip
        val reach = if (NetProfileLogic.canTestReach(internal, gateway, self)) RouterPorts.reach(ctx, internal!!) else null
        return NetProfileLogic.guestCheck(items, reach)
    }

    /** "ficha do roteador": quem ele é, procedência e o que fazer. Guarda a identidade para notar troca de roteador. */
    fun routerFile(ctx: Context): Pair<RouterPortsLogic.Report, RouterFileLogic.File?> {
        val r = routerPorts(ctx)
        if (!r.ok) return r to null
        val (lastKey, _) = lastItems(ctx)
        val key = lastKey?.takeIf { it.endsWith("|${r.gateway}") }
        key?.let { k -> r.id?.udn?.let { prefs(ctx).edit().putString("rid:$k", it).apply() } }
        val brand = routerOf(ctx).second?.takeIf { routerOf(ctx).first == r.gateway }
        return r to RouterFileLogic.file(r.id, brand, r.open, r.upnp != RouterPortsLogic.Upnp.OFF)
    }

    /** Na vigia: roteador trocado e porta nova aberta para a internet viram aviso. */
    private fun routerChecks(ctx: Context, key: String, gw: String, network: String?, names: Map<String, String>) {
        val before = lastMaps(ctx, gw)
        val r = RouterPorts.check(ctx, before, ports = false)
        if (!r.ok || r.gateway != gw) return
        // roteador trocado: a identidade única do UPnP mudou na mesma rede
        val was = prefs(ctx).getString("rid:$key", null)
        val udn = r.id?.udn
        if (udn != null) {
            if (RouterFileLogic.swapped(was, udn)) {
                HelioPopup.show(
                    ctx, "rid:$key", "🚨 O roteador da rede ${network?.let { "\"$it\"" } ?: "vigiada"} mudou",
                    "Outro aparelho está respondendo como roteador (${RouterFileLogic.name(r.id, null)}). Se ninguém trocou o roteador, alguém pode estar se passando por ele: desconecte e confira. Diga \"ficha do roteador\" para ver.",
                    HelioPopup.Tone.BAD, listOf(HelioPopup.Btn.OpenHelio("Ver no Hélio")), force = true, channel = MonitorApp.CHANNEL_CONN,
                )
            }
            prefs(ctx).edit().putString("rid:$key", udn).apply()
        }
        if (r.upnp != RouterPortsLogic.Upnp.READ) return
        saveMaps(ctx, r)
        val fresh = r.mappings.filter { it.key in r.fresh }
        if (fresh.isEmpty()) return
        val m = fresh.first()
        val risky = fresh.any { RouterPortsLogic.exposedLevel(it.internalPort) == LanLogic.Level.BAD }
        HelioPopup.show(
            ctx, "upnp:${m.key}",
            if (fresh.size == 1) "🌐 Porta nova aberta para a internet" else "🌐 ${fresh.size} portas novas abertas para a internet",
            "${RouterPortsLogic.who(m.internalClient, names)} abriu a porta ${m.externalPort}/${m.protocol} " +
                "(${RouterPortsLogic.exposedWhat(m.internalPort, m.description)}). Se não foi você, desligue o UPnP no roteador. Diga \"portas do roteador\" para ver tudo.",
            if (risky) HelioPopup.Tone.BAD else HelioPopup.Tone.WARN,
            listOf(HelioPopup.Btn.OpenHelio("Ver no Hélio")),
            force = true, channel = MonitorApp.CHANNEL_CONN,
        )
    }

    /** Empresa: aparelho com porta perigosa aberta (área de trabalho remota, pasta compartilhada, Telnet…). Avisa uma vez por aparelho e portas. */
    private fun warnRisky(ctx: Context, key: String, net: String, items: List<LanLogic.Item>) {
        val seenKey = "riskSeen:$key"
        val seen = prefs(ctx).getStringSet(seenKey, emptySet())!!.toMutableSet()
        val fresh = NetProfileLogic.riskyDevices(items).filter { (i, p) -> NetProfileLogic.riskKey(i, p) !in seen }
        if (fresh.isEmpty()) return
        fresh.forEach { (i, p) -> seen += NetProfileLogic.riskKey(i, p) }
        prefs(ctx).edit().putStringSet(seenKey, seen.toList().takeLast(300).toSet()).apply()
        val (d, ports) = fresh.first()
        HelioPopup.show(
            ctx, "risk:${d.id}",
            if (fresh.size == 1) "⚠️ Porta perigosa aberta na rede da empresa" else "⚠️ ${fresh.size} aparelhos com porta perigosa na rede da empresa",
            "${d.display} (${d.ip}) está com ${NetProfileLogic.describePorts(ports)} aberta no Wi-Fi $net. É por portas assim que vírus de sequestro de dados se espalham: feche no aparelho se ninguém usa.",
            if (ports.any { it == 23 || it == 3389 || it == 5900 }) HelioPopup.Tone.BAD else HelioPopup.Tone.WARN,
            listOf(HelioPopup.Btn.OpenHelio("Ver no Hélio")), force = true, channel = MonitorApp.CHANNEL_CONN,
        )
    }

    /** Visitantes: rede sem isolamento ou alcançando a rede interna. No máximo um aviso por dia. */
    private fun warnGuest(ctx: Context, key: String, net: String, gateway: String?, items: List<LanLogic.Item>) {
        val f = guestFindings(ctx, gateway, items).filter { it.level == LanLogic.Level.BAD || it.level == LanLogic.Level.WARN }
        if (f.isEmpty()) return
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - p.getLong("guestWarn:$key", 0L) < 24 * 3_600_000L) return
        p.edit().putLong("guestWarn:$key", now).apply()
        val bad = f.any { it.level == LanLogic.Level.BAD }
        HelioPopup.show(
            ctx, "guest:$key", if (bad) "🚨 Rede de visitantes aberta demais" else "⚠️ Rede de visitantes sem isolamento",
            "No Wi-Fi $net: " + f.first().text,
            if (bad) HelioPopup.Tone.BAD else HelioPopup.Tone.WARN,
            listOf(HelioPopup.Btn.OpenHelio("Ver no Hélio")), force = true, channel = MonitorApp.CHANNEL_CONN,
        )
    }

    /** Varre a rede atual (se for vigiada) e avisa dos aparelhos novos. No máximo a cada 20 min. */
    fun checkAndWarn(ctx: Context) {
        val r = LanScan.scan(ctx)
        if (!r.ok) return
        val key = keyOf(r.ssid, r.gateway) ?: return
        if (!watched(ctx, key)) return
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - p.getLong("last:$key", 0L) < 20 * 60_000L) return
        p.edit().putLong("last:$key", now).apply()
        val profile = profile(ctx, key)
        val learning = profile == NetProfileLogic.Profile.EMPRESA && NetProfileLogic.learningLeft(profileSince(ctx, key), now) > 0
        val store = load(ctx, key)
        val (items, firstTime) = LanLogic.merge(store, r.found, now, NetProfileLogic.maxStore(profile))
        // empresa aprendendo e rede de visitantes: quem aparece entra no "normal" sem aviso
        if (learning || profile == NetProfileLogic.Profile.VISITANTES) store.forEach { it.known = true }
        save(ctx, key, store)
        track(ctx, key, items, store, firstTime)
        r.gateway?.let { gw -> runCatching { routerChecks(ctx, key, gw, r.ssid, items.associate { it.ip to it.display }) } }
        val net = r.ssid?.let { "\"$it\"" } ?: "sua rede"
        when (profile) {
            NetProfileLogic.Profile.VISITANTES -> { runCatching { warnGuest(ctx, key, net, r.gateway, items) }; return }
            NetProfileLogic.Profile.EMPRESA -> {
                r.gateway?.let { p.edit().putString("empresaGw", it).apply() }
                runCatching { warnRisky(ctx, key, net, items) }
                if (learning) return
            }
            NetProfileLogic.Profile.CASA -> {}
        }
        val fresh = items.filter { it.isNew }
        if (fresh.isEmpty()) return
        val company = profile == NetProfileLogic.Profile.EMPRESA
        val late = company && NetProfileLogic.offHours(now, java.util.TimeZone.getDefault())
        // Deco não tem página web de administração: sem botão de roteador no pop-up
        val routerUrl = r.gateway?.takeIf { LanLogic.routerBrand(r.found.firstOrNull { f -> f.gateway }) != "TP-Link Deco" }?.let { "http://$it" }
        if (fresh.size == 1) {
            val d = fresh.first()
            HelioPopup.show(
                ctx, "lan:${d.id}",
                if (company) "🏢 Aparelho novo na rede da empresa${if (late) " fora do expediente" else ""}" else "🆕 Aparelho novo no Wi-Fi $net",
                if (company) "${d.kind.emoji} ${d.display} (${d.ip}) entrou no Wi-Fi $net. Se ninguém da equipe reconhece, troque a senha do Wi-Fi interno e confira o roteador."
                else "${d.kind.emoji} ${d.display} (${d.ip}) entrou na rede. Se não é de ninguém da casa, troque a senha do Wi-Fi.",
                if (late) HelioPopup.Tone.BAD else HelioPopup.Tone.WARN,
                listOfNotNull(
                    HelioPopup.Btn.LanKnown(if (company) "É da empresa" else "É de casa", key, d.id),
                    HelioPopup.Btn.OpenHelio("Ver rede"),
                    routerUrl?.let { HelioPopup.Btn.Router("Abrir roteador", it) },
                ),
                force = true, channel = MonitorApp.CHANNEL_CONN,
            )
        } else {
            HelioPopup.show(
                ctx, "lan:many",
                if (company) "🏢 ${fresh.size} aparelhos novos na rede da empresa${if (late) " fora do expediente" else ""}" else "🆕 ${fresh.size} aparelhos novos no Wi-Fi $net",
                fresh.take(3).joinToString(", ") { "${it.kind.emoji} ${it.display}" } + if (company) ". Abra o Hélio para ver e dizer quais são da empresa." else ". Abra o Hélio para ver e dizer quais são de casa.",
                if (late) HelioPopup.Tone.BAD else HelioPopup.Tone.WARN,
                listOfNotNull(HelioPopup.Btn.OpenHelio("Ver rede"), routerUrl?.let { HelioPopup.Btn.Router("Abrir roteador", it) }),
                force = true, channel = MonitorApp.CHANNEL_CONN,
            )
        }
    }
}

class LanWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { LanWatch.checkAndWarn(applicationContext) }
        return Result.success()
    }
}

/** Botão "É de casa" do pop-up: marca sem abrir o Hélio. */
class LanReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != LanWatch.ACTION_KNOWN) return
        val key = intent.getStringExtra("key") ?: return
        val id = intent.getStringExtra("dev") ?: return
        val notif = intent.getIntExtra("id", 0)
        val app = ctx.applicationContext
        val done = goAsync()
        thread {
            try {
                LanWatch.markKnownById(app, key, id)
                NotificationManagerCompat.from(app).cancel(notif)
            } finally {
                done.finish()
            }
        }
    }
}
