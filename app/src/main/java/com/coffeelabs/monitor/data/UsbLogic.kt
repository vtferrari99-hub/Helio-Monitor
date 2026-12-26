package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Chat USBc (1.70.0): o que entra pela porta USB-C e a trava USB. Lógica pura (sem Android), para testar.
 *
 * - Cada aparelho vira UM card ([Seen]): plugar de novo só soma a contagem e a última vez.
 * - Certeza: o aparelho diz quem é (fabricante, modelo e, às vezes, número de série).
 * - Palpite: carregador e computador não se identificam; o Hélio junta potência (ou o modo do cabo) com o lugar.
 * - Alertas ([Event]) ficam em linha própria, 7 dias.
 */
object UsbLogic {

    /** O que o aparelho diz ser. */
    enum class Kind(val label: String) {
        STORAGE("armazenamento"),
        KEYBOARD("teclado"),
        POINTER("mouse ou controle"),
        AUDIO("áudio"),
        SERIAL("porta serial"),
        NETWORK("placa de rede"),
        CAMERA("câmera ou fotos"),
        PRINTER("impressora"),
        HUB("hub USB"),
        CHARGER("carregador"),
        COMPUTER("computador"),
        CAR("carro"),
        OTHER("aparelho USB"),
    }

    enum class Level { OK, WARN, BAD }

    /** Uma interface USB do aparelho: classe, subclasse e protocolo (números do padrão USB). */
    data class Iface(val cls: Int, val sub: Int, val proto: Int)

    /** Um aparelho que já passou pela porta. [trusted] = na sua lista de confiança (não gera aviso). */
    data class Seen(
        val key: String,
        val name: String,
        /** O que ele disse ser (ou o tipo que o Hélio deduziu). */
        val kind: Kind,
        /** true = ele se identificou; false = palpite (carregador, computador). */
        val sure: Boolean,
        /** Como o Hélio reconhece este aparelho, em palavras. */
        val how: String,
        /** Onde ele apareceu da primeira vez (rede, Bluetooth do carro…). */
        val where: String,
        val count: Int,
        val first: Long,
        val last: Long,
        val trusted: Boolean = false,
        /** true = você deu o nome. */
        val named: Boolean = false,
    )

    /** Um aviso que fica em linha própria. */
    data class Event(val time: Long, val key: String, val title: String, val detail: String, val level: Level)

    /** O que acabou de ser visto na porta. */
    data class Sighting(val key: String, val name: String, val kind: Kind, val sure: Boolean, val how: String, val where: String)

    const val MAX_SEEN = 60
    const val MAX_EVENTS = 200
    const val EVENT_KEEP_MS = 7 * 24 * 3_600_000L
    /** Plugar de novo dentro desse tempo não conta como outra vez (o cabo mexe, o Android avisa duas vezes). */
    const val SAME_PLUG_MS = 90_000L
    /** Trava desligada: volta sozinha depois disso. */
    const val RELOCK_MS = 10 * 60_000L

    // ---------- o que o aparelho diz ser ----------

    /**
     * Tipo pelo que as interfaces dizem. Teclado ganha de tudo (é o que pode digitar sozinho).
     * HID com protocolo 2 é mouse; HID sem protocolo de boot pode digitar, então conta como teclado.
     */
    fun kindOf(ifaces: List<Iface>): Kind {
        if (ifaces.any { it.cls == 3 && it.proto != 2 }) return Kind.KEYBOARD
        if (ifaces.any { it.cls == 3 }) return Kind.POINTER
        if (ifaces.any { it.cls == 8 }) return Kind.STORAGE
        // rede pelo cabo: RNDIS (0xE0/1/3), CDC ECM (2/6) e NCM (2/13)
        if (ifaces.any { (it.cls == 0xE0 && it.sub == 1 && it.proto == 3) || (it.cls == 2 && (it.sub == 6 || it.sub == 13)) }) return Kind.NETWORK
        if (ifaces.any { it.cls == 1 }) return Kind.AUDIO
        if (ifaces.any { it.cls == 2 || it.cls == 10 }) return Kind.SERIAL
        if (ifaces.any { it.cls == 6 }) return Kind.CAMERA
        if (ifaces.any { it.cls == 7 }) return Kind.PRINTER
        if (ifaces.any { it.cls == 9 }) return Kind.HUB
        return Kind.OTHER
    }

    /** Chave de um aparelho que se identifica: fabricante e produto, mais o número de série quando ele tem. */
    fun deviceKey(vendor: Int, product: Int, serial: String?): String =
        "usb:%04x:%04x".format(vendor and 0xFFFF, product and 0xFFFF) + (cleanSerial(serial)?.let { ":$it" } ?: "")

    fun cleanSerial(serial: String?): String? = serial?.trim()?.filter { it.isLetterOrDigit() || it == '-' || it == '_' }?.take(40)?.takeIf { it.length >= 3 }

    /** Como o Hélio reconhece um aparelho que se identificou. */
    fun howDevice(serial: String?): String = if (cleanSerial(serial) != null) "Pelo número de série" else "Pelo modelo (sem número de série)"

    /** Nome para mostrar: o que ele disse, sem lixo, ou o tipo. */
    fun deviceName(product: String?, maker: String?, kind: Kind): String {
        val p = product?.trim()?.takeIf { it.isNotBlank() && it.length <= 60 }
        val m = maker?.trim()?.takeIf { it.isNotBlank() && it.length <= 40 }
        return when {
            p != null && m != null && !p.contains(m, ignoreCase = true) -> "$m $p"
            p != null -> p
            m != null -> "${kind.label.replaceFirstChar { it.uppercase() }} $m"
            else -> kind.label.replaceFirstChar { it.uppercase() }
        }.take(48)
    }

    // ---------- carregador, computador e carro (não se identificam) ----------

    /**
     * Potência máxima que o carregador ofereceu, em watts, pelos dados da bateria (µA e µV).
     * Sem tensão informada, conta 5 V. Fora do razoável = null (o aparelho não informou direito).
     */
    fun watts(maxMicroAmps: Int, maxMicroVolts: Int): Int? {
        if (maxMicroAmps <= 0) return null
        val volts = if (maxMicroVolts > 0) maxMicroVolts / 1_000_000.0 else 5.0
        val w = maxMicroAmps / 1_000_000.0 * volts
        return if (w in 0.5..250.0) Math.round(w).toInt() else null
    }

    /** Faixa da potência, para o mesmo carregador cair sempre na mesma chave (17 W e 18 W são o mesmo). */
    fun wattBand(w: Int?): String = when {
        w == null -> "x"
        w < 8 -> "5"
        else -> (((w + 2) / 5) * 5).toString()
    }

    /** Código curto do lugar (só o código fica guardado na chave). */
    fun placeCode(place: String?): String {
        val n = place?.trim().orEmpty()
        if (n.isEmpty()) return "movel"
        return (n.hashCode().toLong() and 0xFFFFFFL).toString(16)
    }

    fun chargerKey(w: Int?, place: String?, wireless: Boolean = false): String =
        (if (wireless) "chg:sf:" else "chg:${wattBand(w)}:") + placeCode(place)

    fun computerKey(place: String?): String = "pc:" + placeCode(place)

    fun carKey(serial: String?, model: String?): String =
        "car:" + (cleanSerial(serial) ?: placeCode(model?.takeIf { it.isNotBlank() } ?: "android auto"))

    fun chargerName(w: Int?, wireless: Boolean): String = when {
        wireless -> "Carregador sem fio"
        w != null -> "Carregador de ~$w W"
        else -> "Carregador"
    }

    fun howCharger(w: Int?, where: String, wireless: Boolean): String = when {
        wireless -> "Carregador sem fio em $where"
        w != null -> "~$w W em $where"
        else -> "Potência não informada; pelo lugar: $where"
    }

    // ---------- histórico ----------

    /**
     * Junta o que acabou de ser visto. Um card por aparelho: de novo = soma 1 e muda a última vez
     * (menos se foi agorinha, [SAME_PLUG_MS]). Devolve a lista nova e se ele é novo.
     * Passou de [MAX_SEEN]: sai o mais antigo que não está na sua lista.
     */
    fun record(list: List<Seen>, s: Sighting, now: Long): Pair<List<Seen>, Boolean> {
        val old = list.firstOrNull { it.key == s.key }
        if (old != null) {
            val again = now - old.last >= SAME_PLUG_MS
            val upd = old.copy(count = if (again) old.count + 1 else old.count, last = now)
            return list.map { if (it.key == s.key) upd else it } to false
        }
        val add = Seen(s.key, s.name, s.kind, s.sure, s.how, s.where, 1, now, now)
        var out = list + add
        while (out.size > MAX_SEEN) {
            val drop = out.filter { !it.trusted && it.key != s.key }.minByOrNull { it.last } ?: break
            out = out - drop
        }
        return out to true
    }

    fun addEvent(events: List<Event>, e: Event): List<Event> = keepEvents(events + e, e.time)

    fun keepEvents(events: List<Event>, now: Long): List<Event> =
        events.filter { now - it.time < EVENT_KEEP_MS }.sortedByDescending { it.time }.take(MAX_EVENTS)

    fun trust(list: List<Seen>, key: String, on: Boolean): List<Seen> = list.map { if (it.key == key) it.copy(trusted = on) else it }

    fun rename(list: List<Seen>, key: String, name: String): List<Seen> {
        val n = name.trim().replace(Regex("\\s+"), " ").take(40)
        if (n.length < 2) return list
        return list.map { if (it.key == key) it.copy(name = n, named = true) else it }
    }

    fun forget(list: List<Seen>, key: String): List<Seen> = list.filter { it.key != key }

    /** Palpite que ainda não tem nome seu: o Hélio pergunta "que carregador é esse?". */
    fun needsName(s: Seen): Boolean = !s.sure && !s.named && (s.kind == Kind.CHARGER || s.kind == Kind.COMPUTER)

    /** Mais recente primeiro. */
    fun ordered(list: List<Seen>): List<Seen> = list.sortedByDescending { it.last }

    // ---------- risco ----------

    /** Selo do card: na lista, conhecido, novo ou teclado estranho. */
    fun level(s: Seen): Level = when {
        s.trusted -> Level.OK
        s.kind == Kind.KEYBOARD -> Level.BAD
        s.count <= 1 -> Level.WARN
        else -> Level.OK
    }

    fun badge(s: Seen): String = when {
        s.trusted -> "Na sua lista"
        s.kind == Kind.KEYBOARD -> "Teclado estranho"
        s.count <= 1 -> "Novo"
        else -> "Conhecido"
    }

    fun sureLabel(s: Seen): String = if (s.sure) "Certeza" else "Palpite"

    // ---------- o cabo (o celular ligado num computador, no carro ou num carregador) ----------

    /** O que o Android conta do cabo (a transmissão de estado do USB). */
    data class Cable(
        /** Há um computador (ou carro) do outro lado conversando com o celular. */
        val connected: Boolean,
        val files: Boolean = false,
        val adb: Boolean = false,
        val tether: Boolean = false,
        val accessory: Boolean = false,
        val midi: Boolean = false,
    )

    enum class Mode(val label: String) {
        NONE("nada no cabo"),
        CHARGE("só carregar"),
        FILES("transferência de arquivos"),
        TETHER("internet pelo cabo"),
        ACCESSORY("acessório (Android Auto)"),
        MIDI("MIDI"),
    }

    /** Lê o estado do cabo pelos nomes da transmissão do Android ("mtp", "ptp", "adb", "rndis", "ncm", "accessory", "midi"). */
    fun cable(flag: (String) -> Boolean): Cable = Cable(
        connected = flag("connected"),
        files = flag("mtp") || flag("ptp"),
        adb = flag("adb"),
        tether = flag("rndis") || flag("ncm"),
        accessory = flag("accessory"),
        midi = flag("midi"),
    )

    fun mode(c: Cable?, powered: Boolean): Mode = when {
        c == null || !c.connected -> if (powered) Mode.CHARGE else Mode.NONE
        c.accessory -> Mode.ACCESSORY
        c.files -> Mode.FILES
        c.tether -> Mode.TETHER
        c.midi -> Mode.MIDI
        else -> Mode.CHARGE
    }

    /** Dados abertos para o outro lado do cabo (arquivos, internet ou depuração). */
    fun dataOpen(c: Cable?): Boolean = c != null && c.connected && (c.files || c.tether || c.adb)

    // ---------- teclado no cabo ----------

    /**
     * É um teclado físico chegando pelo cabo? Teclados de tela (Samsung, o teclado de senhas do Hélio) não são aparelhos e
     * nunca chegam aqui; aparelhos virtuais (o próprio sistema, a acessibilidade) ficam de fora; teclado Bluetooth
     * (conexão Bluetooth há menos de 20 s, ou o mesmo nome de um aparelho Bluetooth ligado) fica com a guarda Bluetooth.
     */
    fun cableKeyboard(virtual: Boolean, external: Boolean, alphabetic: Boolean, msSinceBluetooth: Long?, sameNameOnBluetooth: Boolean): Boolean =
        !virtual && external && alphabetic && !sameNameOnBluetooth && (msSinceBluetooth == null || msSinceBluetooth > 20_000L)

    // ---------- a trava ----------

    /** Estado da trava. [blocker] = Bloqueador automático da Samsung pelo que o Hélio Toque conferiu (null = ainda não conferido). */
    data class Lock(val on: Boolean, val offAt: Long, val blocker: Boolean?, val blockerAt: Long)

    fun relockDue(l: Lock, now: Long): Boolean = !l.on && l.offAt > 0L && now - l.offAt >= RELOCK_MS

    /** Minutos até religar sozinha (arredonda para cima, mínimo 1). */
    fun minutesLeft(l: Lock, now: Long): Int =
        if (l.on || l.offAt <= 0L) 0 else (((RELOCK_MS - (now - l.offAt)).coerceAtLeast(0L) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)

    /** Uma conferência da trava. [ok]: true = certo, false = aberto, null = não deu para conferir. */
    data class Check(val label: String, val ok: Boolean?, val value: String)

    fun checks(l: Lock, adb: Boolean, adbWifi: Boolean, touchOn: Boolean, now: Long): List<Check> {
        val out = ArrayList<Check>()
        out += when (l.blocker) {
            true -> Check("Bloqueador automático da Samsung", true, "ligado")
            false -> Check("Bloqueador automático da Samsung", false, "desligado")
            null -> Check("Bloqueador automático da Samsung", null, "ainda não conferido")
        }
        out += Check("Depuração USB", !adb, if (adb) "ligada" else "desligada")
        if (adbWifi) out += Check("Depuração sem fio", false, "ligada")
        out += when {
            !l.on -> Check("Religa sozinha", false, "em ${minutesLeft(l, now)} min")
            touchOn -> Check("Teclado novo no cabo", true, "tranca a tela")
            else -> Check("Teclado novo no cabo", null, "só avisa (Hélio Toque desligado)")
        }
        return out
    }

    /** O que está fora do lugar com a trava ligada (para o aviso vermelho), ou null. */
    fun violation(l: Lock, adb: Boolean, adbWifi: Boolean): String? = when {
        !l.on -> null
        adb && adbWifi -> "A depuração USB e a sem fio foram ligadas com a trava ligada."
        adb -> "A depuração USB foi ligada com a trava ligada."
        adbWifi -> "A depuração sem fio foi ligada com a trava ligada."
        else -> null
    }

    // ---------- texto ----------

    fun ago(t: Long, now: Long): String {
        val m = (now - t) / 60_000L
        return when {
            m < 1 -> "agora"
            m < 60 -> "há $m min"
            m < 24 * 60 -> "há ${m / 60} h"
            m < 48 * 60 -> "ontem"
            else -> "há ${m / (24 * 60)} d"
        }
    }

    fun times(n: Int): String = if (n == 1) "1 vez" else "$n vezes"

    // ---------- arquivo (cifrado pelo UsbStore) ----------

    fun encode(seen: List<Seen>, events: List<Event>): String {
        val s = JSONArray()
        seen.forEach {
            s.put(
                JSONObject().put("k", it.key).put("n", it.name).put("t", it.kind.name).put("s", it.sure).put("h", it.how).put("w", it.where)
                    .put("c", it.count).put("f", it.first).put("l", it.last).put("tr", it.trusted).put("nm", it.named),
            )
        }
        val e = JSONArray()
        events.forEach { e.put(JSONObject().put("t", it.time).put("k", it.key).put("ti", it.title).put("d", it.detail).put("lv", it.level.name)) }
        return JSONObject().put("v", 1).put("seen", s).put("ev", e).toString()
    }

    fun decode(text: String): Pair<List<Seen>, List<Event>> = runCatching {
        val o = JSONObject(text)
        val s = o.optJSONArray("seen") ?: JSONArray()
        val seen = (0 until s.length()).mapNotNull { i ->
            val x = s.optJSONObject(i) ?: return@mapNotNull null
            val kind = runCatching { Kind.valueOf(x.optString("t")) }.getOrDefault(Kind.OTHER)
            Seen(
                x.optString("k").takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                x.optString("n").take(48).ifBlank { kind.label },
                kind, x.optBoolean("s"), x.optString("h").take(120), x.optString("w").take(80),
                x.optInt("c", 1).coerceAtLeast(1), x.optLong("f"), x.optLong("l"), x.optBoolean("tr"), x.optBoolean("nm"),
            )
        }.distinctBy { it.key }.take(MAX_SEEN)
        val e = o.optJSONArray("ev") ?: JSONArray()
        val events = (0 until e.length()).mapNotNull { i ->
            val x = e.optJSONObject(i) ?: return@mapNotNull null
            Event(
                x.optLong("t"), x.optString("k"), x.optString("ti").take(80), x.optString("d").take(200),
                runCatching { Level.valueOf(x.optString("lv")) }.getOrDefault(Level.WARN),
            )
        }.take(MAX_EVENTS)
        seen to events
    }.getOrDefault(emptyList<Seen>() to emptyList())
}
