package com.coffeelabs.monitor.guard

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.input.InputManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.InputDevice
import androidx.core.content.ContextCompat
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.UsbLogic
import com.coffeelabs.monitor.store.UsbStore
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.Executors

/**
 * Chat USBc (1.70.0): o que entra pela porta USB-C e a trava USB.
 *
 * O que o Hélio enxerga:
 * - o celular mandando no cabo (pen drive, teclado, fone, gadget): nome, fabricante e o que ele diz ser;
 * - o celular ligado em outro aparelho (computador, carro, carregador): só o modo do cabo e a potência. Quem é o outro lado
 *   vira palpite pelo lugar (rede Wi-Fi ou Bluetooth do carro).
 *
 * A trava (liga e desliga só com a digital, pelo Hélio Toque):
 * - ligada: Bloqueador automático da Samsung ligado e depuração USB desligada; se a depuração ligar por fora, aviso vermelho;
 *   teclado que chega pelo cabo e não está na sua lista tranca a tela na hora;
 * - desligada: volta sozinha em 10 minutos.
 * Limite: o Android não deixa um app cortar o USB por dentro; por isso a trava usa a da própria Samsung e vigia em volta.
 *
 * Tudo fica só no celular ([UsbStore], cifrado com a chave do chip).
 */
object UsbGuard {
    private const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
    private const val ADB_WIFI = "adb_wifi_enabled"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_usb", Context.MODE_PRIVATE)

    @Volatile private var attached = false
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "helio-usb").apply { isDaemon = true } }

    /** Sobe 1 a cada mudança (a tela do USBc relê). */
    val changed = MutableStateFlow(0)
    private fun bump() { changed.value = changed.value + 1 }
    /** A tela mudou algo guardado (nome, confiança): relê. */
    fun refresh() = bump()

    // ---------- a trava ----------

    fun lock(ctx: Context): UsbLogic.Lock {
        val p = prefs(ctx)
        return UsbLogic.Lock(
            p.getBoolean("on", false), p.getLong("offAt", 0L),
            if (p.contains("blocker")) p.getBoolean("blocker", false) else null, p.getLong("blockerAt", 0L),
        )
    }

    /** Liga ou desliga a trava do Hélio. Só é chamado depois da sua digital (ou pela volta sozinha, que só liga). */
    fun setOn(ctx: Context, on: Boolean, why: String? = null) {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        prefs(app).edit().putBoolean("on", on).putLong("offAt", if (on) 0L else now).apply()
        UsbStore.init(app)
        UsbStore.event(
            UsbLogic.Event(
                now, "lock", if (on) "Trava USB ligada" else "Trava USB desligada",
                why ?: if (on) "Com a digital" else "Com a digital · religa sozinha em 10 min",
                if (on) UsbLogic.Level.OK else UsbLogic.Level.WARN,
            ),
        )
        scheduleRelock(app)
        bump()
    }

    /** O Hélio Toque conferiu o Bloqueador automático (o interruptor estava como pedido). */
    fun noteBlocker(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("blocker", on).putLong("blockerAt", System.currentTimeMillis()).apply()
        bump()
    }

    /**
     * Resultado de cada ação do Hélio Toque. O Bloqueador desligado com a sua digital (ex.: para instalar uma atualização)
     * deixa a trava em pausa: ela volta sozinha em 10 minutos.
     */
    fun onTouch(ctx: Context, t: HelioTouch.Task, ok: Boolean) {
        if (!ok) return
        when (t) {
            HelioTouch.Task.AUTO_BLOCKER_ON -> noteBlocker(ctx, true)
            HelioTouch.Task.AUTO_BLOCKER_OFF -> {
                noteBlocker(ctx, false)
                if (lock(ctx).on) setOn(ctx, false, "Bloqueador desligado com a digital · religa sozinha em 10 min")
            }
            else -> {}
        }
    }

    fun adbOn(ctx: Context): Boolean = runCatching { Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1 }.getOrDefault(false)
    fun adbWifiOn(ctx: Context): Boolean = runCatching { Settings.Global.getInt(ctx.contentResolver, ADB_WIFI, 0) == 1 }.getOrDefault(false)
    fun touchOn(): Boolean = HelioTouchService.instance != null

    fun checks(ctx: Context): List<UsbLogic.Check> =
        UsbLogic.checks(lock(ctx), adbOn(ctx), adbWifiOn(ctx), touchOn(), System.currentTimeMillis())

    /** O que o Hélio Toque precisa fazer para ligar a trava (em ordem). Vazio = já está tudo no lugar. */
    fun lockTasks(ctx: Context): List<HelioTouch.Task> = buildList {
        if (lock(ctx).blocker != true) add(HelioTouch.Task.AUTO_BLOCKER_ON)
        if (adbOn(ctx)) add(HelioTouch.Task.ADB_OFF)
    }

    private val relock = Runnable { appRef?.let { checkRelock(it) } }
    @Volatile private var appRef: Context? = null

    private fun scheduleRelock(ctx: Context) {
        appRef = ctx.applicationContext
        main.removeCallbacks(relock)
        val l = lock(ctx)
        if (l.on || l.offAt <= 0L) return
        val left = (UsbLogic.RELOCK_MS - (System.currentTimeMillis() - l.offAt)).coerceAtLeast(1_000L)
        main.postDelayed(relock, left)
    }

    /** Passou o tempo da pausa: a trava volta sozinha (só liga, nunca desliga nada). */
    fun checkRelock(ctx: Context) {
        val app = ctx.applicationContext
        val l = lock(app)
        if (!UsbLogic.relockDue(l, System.currentTimeMillis())) return
        setOn(app, true, "Voltou sozinha depois de 10 min")
        if (l.blocker == false) HelioPopup.show(
            app, "usb:relock", "🔒 Trava USB religada",
            "Passaram os 10 minutos. O Bloqueador automático da Samsung continua desligado: toque em Religar e confirme com a digital.",
            HelioPopup.Tone.WARN,
            listOf(HelioPopup.Btn.Touch("Religar Bloqueador", HelioTouch.Task.AUTO_BLOCKER_ON.name), HelioPopup.Btn.OpenHelio("Abrir Hélio")),
            force = true, channel = MonitorApp.CHANNEL_CONN,
        )
    }

    // ---------- vigia (o Android avisa enquanto o Hélio está de pé) ----------

    /** Liga a vigia uma vez por processo (o app ao abrir e o Hélio Toque, que fica acordado). */
    fun attach(ctx: Context) {
        val app = ctx.applicationContext
        appRef = app
        if (attached) return
        attached = true
        UsbStore.init(app)
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    ACTION_USB_STATE, Intent.ACTION_POWER_CONNECTED, UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> {
                        // espera o cabo assentar (o Android manda o estado em etapas e a potência chega depois)
                        main.removeCallbacks(cableCheck)
                        main.postDelayed(cableCheck, 2_500L)
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> { main.removeCallbacks(cableCheck); warnedPlug = null; bump() }
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> bump()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_STATE)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        // transmissões do sistema (ninguém de fora consegue mandar)
        runCatching { ContextCompat.registerReceiver(app, rx, filter, ContextCompat.RECEIVER_EXPORTED) }
        runCatching { app.getSystemService(InputManager::class.java)?.registerInputDeviceListener(keys, main) }
        val adbWatch = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) { onDebugChange(app) }
        }
        runCatching {
            app.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, adbWatch)
            app.contentResolver.registerContentObserver(Settings.Global.getUriFor(ADB_WIFI), false, adbWatch)
        }
        checkRelock(app)
        scheduleRelock(app)
    }

    private val cableCheck = Runnable { appRef?.let { a -> work.execute { runCatching { onCable(a) } } } }

    private val keys = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            val a = appRef ?: return
            val d = InputDevice.getDevice(deviceId) ?: return
            work.execute { runCatching { onInput(a, d) } }
        }
        override fun onInputDeviceRemoved(deviceId: Int) { bump() }
        override fun onInputDeviceChanged(deviceId: Int) {}
    }

    // ---------- o celular mandando no cabo ----------

    /** Aparelho ligado na porta (o Android avisa pelo manifesto, mesmo com o Hélio fechado). */
    fun onDevice(ctx: Context, d: UsbDevice?) {
        val app = ctx.applicationContext
        UsbStore.init(app)
        d ?: return
        val ifaces = (0 until d.interfaceCount).map { i -> d.getInterface(i).let { UsbLogic.Iface(it.interfaceClass, it.interfaceSubclass, it.interfaceProtocol) } } +
            listOf(UsbLogic.Iface(d.deviceClass, d.deviceSubclass, d.deviceProtocol)).filter { it.cls != 0 }
        val kind = UsbLogic.kindOf(ifaces)
        // o número de série só vem com a permissão do aparelho: sem ela, o Hélio reconhece pelo modelo
        val serial = runCatching { d.serialNumber }.getOrNull()
        val key = UsbLogic.deviceKey(d.vendorId, d.productId, serial)
        val name = UsbLogic.deviceName(runCatching { d.productName }.getOrNull(), runCatching { d.manufacturerName }.getOrNull(), kind)
        if (kind == UsbLogic.Kind.KEYBOARD) { keyboard(app, key, name, UsbLogic.howDevice(serial), serial != null); return }
        val (seen, isNew) = UsbStore.record(UsbLogic.Sighting(key, name, kind, true, UsbLogic.howDevice(serial), "porta USB-C"), "Diz ser: ${kind.label}")
        bump()
        if (seen.trusted || !isNew || !ConnWatch.connOn(app)) return
        UsbStore.event(UsbLogic.Event(System.currentTimeMillis(), key, "Aparelho novo: ${seen.name}", "Diz ser: ${kind.label}", UsbLogic.Level.WARN))
        HelioPopup.show(
            app, "usb:$key", "🔌 Aparelho USB novo: ${seen.name}",
            "Diz ser: ${kind.label}. Se não foi você, puxe o cabo." +
                if (kind == UsbLogic.Kind.STORAGE) " Antes de abrir um arquivo dele, mande pelo Hélio (Enviar arquivo) que eu confiro." else " Se é seu, confie nele no chat USBc.",
            HelioPopup.Tone.WARN,
            listOf(HelioPopup.Btn.OpenHelio("Abrir Hélio")),
            force = true, channel = MonitorApp.CHANNEL_CONN,
        )
    }

    /** Um teclado físico apareceu. Teclado de tela e aparelho virtual nunca chegam aqui; Bluetooth fica com a guarda Bluetooth. */
    private fun onInput(ctx: Context, d: InputDevice) {
        val since = ConnWatch.lastBtConnect(ctx).takeIf { it > 0L }?.let { System.currentTimeMillis() - it }
        val btNames = runCatching { ConnWatch.btView(ctx).items.filter { it.connected }.map { it.name.lowercase() } }.getOrDefault(emptyList())
        val alphabetic = d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        if (!UsbLogic.cableKeyboard(d.isVirtual, d.isExternal, alphabetic, since, d.name.orEmpty().lowercase() in btNames)) { bump(); return }
        val key = UsbLogic.deviceKey(d.vendorId, d.productId, null)
        keyboard(ctx, key, UsbLogic.deviceName(d.name, null, UsbLogic.Kind.KEYBOARD), UsbLogic.howDevice(null), false)
    }

    @Volatile private var lastKeyboard: Pair<String, Long>? = null

    /** Teclado pelo cabo: na sua lista = silêncio; fora dela = alerta, e com a trava ligada a tela tranca na hora. */
    private fun keyboard(ctx: Context, key: String, name: String, how: String, sure: Boolean) {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        // o mesmo teclado chega pelos dois caminhos (porta e teclado do sistema): conta uma vez só
        lastKeyboard?.let { (k, t) -> if (k == key && now - t < 30_000L) return }
        lastKeyboard = key to now
        val (seen, _) = UsbStore.record(UsbLogic.Sighting(key, name, UsbLogic.Kind.KEYBOARD, sure, how, "porta USB-C"), "Diz ser: teclado", now)
        bump()
        if (seen.trusted) return
        val l = lock(app)
        val locked = l.on && lockScreen(app)
        val text = if (locked) "Não está na sua lista. Tranquei a tela na hora. Puxe o cabo antes de destravar."
        else if (l.on) "Não está na sua lista e não consegui trancar a tela (ligue o Hélio Toque). Puxe o cabo."
        else "Não está na sua lista. A trava USB está desligada: se não foi você, puxe o cabo."
        UsbStore.event(UsbLogic.Event(now, key, "Teclado estranho no cabo: ${seen.name}", if (locked) "Tela trancada" else "Avisado", UsbLogic.Level.BAD))
        HelioPopup.show(
            app, "usb:kbd:$key", "🚨 Um teclado apareceu no cabo",
            "${seen.name}. $text",
            HelioPopup.Tone.BAD,
            listOf(HelioPopup.Btn.OpenHelio("Abrir Hélio"), HelioPopup.Btn.Panic("Trava")),
            force = true, channel = MonitorApp.CHANNEL_ALERTS,
        )
    }

    /** Tranca a tela: pelo Hélio Toque; sem ele, pelo administrador do aparelho (se o Hélio for). */
    fun lockScreen(ctx: Context): Boolean =
        runCatching { HelioTouchService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true }.getOrDefault(false) ||
            Panic.lockScreen(ctx)

    // ---------- o celular ligado em outro aparelho ----------

    /** Estado do cabo agora (null = o Android não contou). */
    fun cable(ctx: Context): UsbLogic.Cable? = runCatching {
        val i = ctx.applicationContext.registerReceiver(null, IntentFilter(ACTION_USB_STATE)) ?: return null
        UsbLogic.cable { i.getBooleanExtra(it, false) }
    }.getOrNull()

    /** 0 = sem energia; senão o tipo do Android (AC, USB, sem fio). */
    private fun plugged(ctx: Context): Pair<Int, Int?> = runCatching {
        val i = ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0 to null
        i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) to UsbLogic.watts(i.getIntExtra("max_charging_current", 0), i.getIntExtra("max_charging_voltage", 0))
    }.getOrDefault(0 to null)

    /** Lugar de agora: o Bluetooth do carro ligado ou a rede Wi-Fi (o código vai na chave; o nome fica cifrado). */
    private fun place(ctx: Context): Pair<String?, String> {
        runCatching { ConnWatch.btView(ctx).items.firstOrNull { it.connected && it.type == "som do carro" } }.getOrNull()?.let {
            return "bt:${it.addr}" to "Bluetooth do carro"
        }
        val net = runCatching { com.coffeelabs.monitor.data.WifiCheck.check(ctx) }.getOrNull()
        if (net?.connected == true) {
            val id = net.ssid ?: net.gateway ?: "wifi"
            return id to (net.ssid?.let { "Wi-Fi $it" } ?: "Wi-Fi")
        }
        return null to "dados móveis"
    }

    /** Já avisei deste cabo (para não repetir a cada mudança de modo). */
    @Volatile private var warnedPlug: String? = null

    private fun onCable(ctx: Context) {
        val app = ctx.applicationContext
        UsbStore.init(app)
        val c = cable(app)
        val (pluggedType, w) = plugged(app)
        val powered = pluggedType != 0
        if (c?.connected != true && !powered) { bump(); return }
        val (placeId, where) = place(app)
        val acc = runCatching { app.getSystemService(UsbManager::class.java)?.accessoryList?.firstOrNull() }.getOrNull()
        val sighting = when {
            acc != null || c?.accessory == true -> {
                val model = listOfNotNull(acc?.manufacturer, acc?.model).joinToString(" ").trim()
                val serial = runCatching { acc?.serial }.getOrNull()
                UsbLogic.Sighting(
                    UsbLogic.carKey(serial, model.ifBlank { null }),
                    if (model.isBlank() || model.equals("Android Android Auto", ignoreCase = true)) "Carro (Android Auto)" else "Carro · $model",
                    UsbLogic.Kind.CAR, UsbLogic.cleanSerial(serial) != null,
                    "O carro se apresentou pelo cabo" + if (UsbLogic.cleanSerial(serial) != null) " (com número de série)" else "", where,
                )
            }
            c?.connected == true -> UsbLogic.Sighting(UsbLogic.computerKey(placeId), "Computador", UsbLogic.Kind.COMPUTER, false, "Cabo de dados em $where", where)
            else -> {
                val wireless = pluggedType == BatteryManager.BATTERY_PLUGGED_WIRELESS
                UsbLogic.Sighting(
                    UsbLogic.chargerKey(w, placeId, wireless), UsbLogic.chargerName(w, wireless), UsbLogic.Kind.CHARGER, false,
                    UsbLogic.howCharger(w, where, wireless), where,
                )
            }
        }
        val mode = UsbLogic.mode(c, powered)
        val detail = when (sighting.kind) {
            UsbLogic.Kind.CHARGER -> "Só energia" + (w?.let { " · ~$it W" } ?: "")
            else -> "Modo do cabo: ${mode.label}" + (if (c?.adb == true) " · depuração aberta" else "")
        }
        val (seen, isNew) = UsbStore.record(sighting, detail)
        bump()
        if (seen.trusted) return
        when {
            // computador que não está na lista com dados abertos: avisa uma vez por plugada
            seen.kind == UsbLogic.Kind.COMPUTER && UsbLogic.dataOpen(c) && warnedPlug != "${seen.key}:${mode.name}" -> {
                warnedPlug = "${seen.key}:${mode.name}"
                val what = if (c?.adb == true) "depuração USB" else mode.label
                UsbStore.event(UsbLogic.Event(System.currentTimeMillis(), seen.key, "Computador fora da lista: $what aberta", where, UsbLogic.Level.WARN))
                if (ConnWatch.connOn(app)) HelioPopup.show(
                    app, "usb:pc", "⚠️ Cabo de dados num computador que não conheço",
                    "Está aberto: $what. Se não foi você, puxe o cabo e escolha \"Só carregar\" na notificação do USB. Se é o seu PC, confie nele no chat USBc.",
                    HelioPopup.Tone.WARN, listOf(HelioPopup.Btn.OpenHelio("Abrir Hélio")),
                    force = true, channel = MonitorApp.CHANNEL_CONN,
                )
            }
            isNew && ConnWatch.connOn(app) && (seen.kind == UsbLogic.Kind.CHARGER || seen.kind == UsbLogic.Kind.CAR) ->
                HelioNotices.add(app, "usb:new:${seen.key}", "Aparelho novo no cabo: ${seen.name}", "Em $where. Que ${if (seen.kind == UsbLogic.Kind.CAR) "carro" else "carregador"} é esse? Dê o nome no chat USBc.", 0)
        }
    }

    /** A depuração (USB ou sem fio) mudou. Com a trava ligada, ligar é aviso vermelho. */
    @Volatile private var lastDebugWarn = 0L

    private fun onDebugChange(ctx: Context) {
        bump()
        val reason = UsbLogic.violation(lock(ctx), adbOn(ctx), adbWifiOn(ctx)) ?: return
        val now = System.currentTimeMillis()
        if (now - lastDebugWarn < 60_000L) return
        lastDebugWarn = now
        UsbStore.event(UsbLogic.Event(now, "adb", "Depuração ligada com a trava ligada", reason, UsbLogic.Level.BAD))
        HelioPopup.show(
            ctx, "usb:adb", "🚨 Depuração ligada com a trava USB ligada",
            "$reason Um computador no cabo (ou na rede) pode mexer no celular. Se não foi você, desligue agora.",
            HelioPopup.Tone.BAD,
            listOf(HelioPopup.Btn.Touch("Desligar depuração", HelioTouch.Task.ADB_OFF.name), HelioPopup.Btn.OpenHelio("Abrir Hélio")),
            force = true, channel = MonitorApp.CHANNEL_ALERTS,
        )
    }

    // ---------- o que está plugado agora (tela e conversa) ----------

    /** Um item de "plugado agora". [seen] = o card dele no histórico (null = ainda não registrado). */
    data class Now(val title: String, val kind: UsbLogic.Kind, val detail: String, val seen: UsbLogic.Seen?)

    fun now(ctx: Context): List<Now> {
        val app = ctx.applicationContext
        UsbStore.init(app)
        val all = UsbStore.seen()
        val out = ArrayList<Now>()
        val devices = runCatching { app.getSystemService(UsbManager::class.java)?.deviceList?.values?.toList() }.getOrNull().orEmpty()
        devices.forEach { d ->
            val ifaces = (0 until d.interfaceCount).map { i -> d.getInterface(i).let { UsbLogic.Iface(it.interfaceClass, it.interfaceSubclass, it.interfaceProtocol) } }
            val kind = UsbLogic.kindOf(ifaces)
            val serial = runCatching { d.serialNumber }.getOrNull()
            val key = UsbLogic.deviceKey(d.vendorId, d.productId, serial)
            val s = all.firstOrNull { it.key == key }
            out += Now(s?.name ?: UsbLogic.deviceName(runCatching { d.productName }.getOrNull(), runCatching { d.manufacturerName }.getOrNull(), kind), kind, "Diz ser: ${kind.label}", s)
        }
        val c = cable(app)
        val (pluggedType, w) = plugged(app)
        val powered = pluggedType != 0
        val linked = c?.connected == true
        if (devices.isEmpty() && (linked || powered)) {
            val mode = UsbLogic.mode(c, powered)
            val debug = c?.adb == true
            // o último card do cabo (carregador, computador ou carro) visto nesta plugada
            val s = all.filter { it.kind == UsbLogic.Kind.CHARGER || it.kind == UsbLogic.Kind.COMPUTER || it.kind == UsbLogic.Kind.CAR }
                .maxByOrNull { it.last }?.takeIf { System.currentTimeMillis() - it.last < 6 * 3_600_000L }
            val kind = when {
                !linked -> UsbLogic.Kind.CHARGER
                c?.accessory == true -> UsbLogic.Kind.CAR
                else -> UsbLogic.Kind.COMPUTER
            }
            val same = s?.takeIf { it.kind == kind }
            val fallback = when (kind) {
                UsbLogic.Kind.CHARGER -> UsbLogic.chargerName(w, pluggedType == BatteryManager.BATTERY_PLUGGED_WIRELESS)
                UsbLogic.Kind.CAR -> "Carro (Android Auto)"
                else -> "Cabo de dados num computador"
            }
            val detail = if (kind == UsbLogic.Kind.CHARGER) "Só energia, sem dados" + (w?.let { " · ~$it W" } ?: "")
            else "Modo do cabo: ${mode.label}" + (if (debug) " · depuração aberta" else "")
            out += Now(same?.name ?: fallback, kind, detail, same)
        }
        return out
    }
}
