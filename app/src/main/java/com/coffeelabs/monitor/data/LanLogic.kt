package com.coffeelabs.monitor.data

/**
 * Regras da vigilância da rede de casa, sem nada do Android (dá para testar no computador):
 * que tipo de aparelho é, quais endereços varrer, quem é novo, como achar o aparelho pelo número
 * e como entender "o 3 é a TV da sala".
 */
object LanLogic {

    enum class Kind(val label: String, val emoji: String) {
        SELF("Este celular", "📱"),
        ROUTER("Roteador", "📡"),
        PHONE("Celular", "📱"),
        APPLE("Aparelho Apple", "🍎"),
        COMPUTER("Computador", "💻"),
        TV("TV / Chromecast", "📺"),
        SPEAKER("Caixa de som / assistente", "🔊"),
        CAMERA("Câmera", "📷"),
        PRINTER("Impressora", "🖨️"),
        SMART_HOME("Casa inteligente", "💡"),
        CONSOLE("Videogame", "🎮"),
        UNKNOWN("Aparelho sem nome", "❔"),
    }

    /** O que a varredura achou de um aparelho. */
    data class Found(
        val ip: String,
        val name: String? = null,
        val ports: Set<Int> = emptySet(),
        val services: Set<String> = emptySet(),
        val server: String? = null,
        val gateway: Boolean = false,
        val self: Boolean = false,
        /** Título/servidor da página web do aparelho (ex.: "Intelbras", "TP-Link Deco"). */
        val title: String? = null,
    ) {
        val kind: Kind get() = guess(this)
        /** Identidade do aparelho: o nome (se ele diz) ou o endereço. */
        val id: String get() = when {
            self -> "self"
            gateway -> "router"
            !name.isNullOrBlank() -> "n:" + name.lowercase().trim()
            else -> "ip:$ip"
        }
        val signature: String get() = ports.sorted().joinToString(",") + "|" + services.sorted().joinToString(",")
    }

    /** Um aparelho que o Hélio já conhece nessa rede. */
    data class Known(
        val id: String,
        var ip: String,
        var name: String?,
        var kind: Kind,
        var nick: String?,
        var known: Boolean,
        val first: Long,
        var last: Long,
        var sig: String,
    ) {
        val display: String get() = nick ?: pretty(name) ?: kind.label
    }

    /** Uma linha da lista mostrada na conversa. */
    data class Item(
        val index: Int,
        val id: String,
        val display: String,
        val kind: Kind,
        val ip: String,
        val isNew: Boolean,
        val known: Boolean,
        val ports: Set<Int> = emptySet(),
        val services: Set<String> = emptySet(),
        /** O que a página web / UPnP do aparelho diz (marca, modelo). */
        val hint: String? = null,
        val first: Long = 0L,
        val name: String? = null,
        val nick: String? = null,
    )

    enum class Level { GOOD, INFO, WARN, BAD }
    data class Finding(val level: Level, val text: String)

    /** Tudo o que a conversa precisa sobre a rede. */
    data class View(
        val ok: Boolean,
        val reason: String? = null,
        val network: String? = null,
        val gateway: String? = null,
        val items: List<Item> = emptyList(),
        val router: List<Finding> = emptyList(),
        val watched: Boolean = false,
        val canWatch: Boolean = false,
        val firstTime: Boolean = false,
        val tookMs: Long = 0,
        /** Marca do roteador, se deu para saber (ex.: "TP-Link Deco"). */
        val routerBrand: String? = null,
    ) {
        val newOnes get() = items.filter { it.isNew }
        val unknownOnes get() = items.filter { !it.known }
    }

    // ---------- endereços ----------

    private fun octets(ip: String): IntArray? =
        ip.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull() ?: return null }?.takeIf { o -> o.all { it in 0..255 } }?.toIntArray()

    /** Só redes de casa/empresa (nunca endereços da internet). */
    fun isPrivate(ip: String): Boolean {
        val o = octets(ip) ?: return false
        return o[0] == 10 || (o[0] == 172 && o[1] in 16..31) || (o[0] == 192 && o[1] == 168)
    }

    /** Link para a página do roteador: só http(s) para endereço da rede de casa. */
    fun isPrivateUrl(url: String): Boolean {
        val m = Regex("^https?://(\\d{1,3}(?:\\.\\d{1,3}){3})(?::\\d{1,5})?/?$").find(url) ?: return false
        return isPrivate(m.groupValues[1])
    }

    /**
     * Endereços a varrer: a rede do celular, no máximo 254 (uma "/24").
     * Redes maiores: só a faixa /24 em volta do celular. Nunca fora da rede privada.
     */
    /** Endereços vizinhos do celular. [minPrefix] = maior rede aceita (24 = 254 endereços; 22 = 1.022, modo empresa). */
    fun hosts(selfIp: String, prefix: Int, minPrefix: Int = 24): List<String> {
        val o = octets(selfIp) ?: return emptyList()
        if (!isPrivate(selfIp)) return emptyList()
        val p = prefix.coerceIn(minPrefix.coerceIn(22, 24), 30)
        val self = (o[0] shl 24) or (o[1] shl 16) or (o[2] shl 8) or o[3]
        val mask = if (p == 32) -1 else (-1 shl (32 - p))
        val net = self and mask
        val size = 1 shl (32 - p)
        return (1 until size - 1).map { i ->
            val a = net + i
            "${(a ushr 24) and 255}.${(a ushr 16) and 255}.${(a ushr 8) and 255}.${a and 255}"
        }.filter { it != selfIp }
    }

    // ---------- tipo do aparelho ----------

    fun guess(f: Found): Kind {
        if (f.self) return Kind.SELF
        if (f.gateway) return Kind.ROUTER
        val n = ((f.name ?: "") + " " + (f.title ?: "")).lowercase()
        val s = f.services.joinToString(" ").lowercase()
        val srv = ((f.server ?: "") + " " + (f.title ?: "")).lowercase()
        fun name(vararg w: String) = w.any { it in n }
        fun svc(vararg w: String) = w.any { it in s }
        return when {
            name("iphone", "ipad") || 62078 in f.ports -> Kind.APPLE
            // Fire TV se anuncia como "amzn.dmgr:<número>" (1.57.0)
            name("amzn.dmgr", "fire tv", "firetv", "fire-tv", "aftmm", "aftt") -> Kind.TV
            svc("_googlecast", "_androidtvremote") || 8008 in f.ports || 8009 in f.ports -> Kind.TV
            name("cam", "ipc", "hikvision", "intelbras", "dahua", "tapo c", "wyze", "ezviz", "yi-", "imou", "nvr", "dvr", "webcam", "mibox camera") || svc("_rtsp") || 554 in f.ports -> Kind.CAMERA
            svc("_ipp", "_printer", "_pdl-datastream", "_scanner") || 631 in f.ports || 9100 in f.ports ||
                name("printer", "impressora", "epson", "deskjet", "laserjet", "brother", "canon") -> Kind.PRINTER
            name("echo", "alexa", "nest", "sonos", "homepod", "jbl") || svc("_amzn", "_spotify-connect", "_sonos") -> Kind.SPEAKER
            name("playstation", "ps4", "ps5", "xbox", "nintendo", "switch") -> Kind.CONSOLE
            name("tv", "bravia", "roku", "firetv", "fire-tv", "chromecast", "tizen", "webos") || srv.contains("roku") || srv.contains("dlnadoc") -> Kind.TV
            svc("_airplay", "_raop", "_companion-link") || name("macbook", "imac", "mac-mini", "apple") -> Kind.APPLE
            svc("_hap", "_hue", "_matter", "_meshcop") || name("tuya", "shelly", "sonoff", "esp_", "esp-", "smart", "lamp", "plug", "tomada", "lampada", "geladeira", "positivo casa", "ekaza", "tapo p", "tapo l", "kasa") -> Kind.SMART_HOME
            name("deco", "archer", "tp-link", "mercusys", "repetidor", "extender", "mesh", "huawei hg", "zte", "sagemcom", "mitrastar") -> Kind.ROUTER
            name("android", "galaxy", "samsung", "sm-", "xiaomi", "redmi", "poco", "motorola", "moto-", "pixel", "realme") -> Kind.PHONE
            name("desktop", "laptop", "notebook", "pc-", "windows", "-pc") || 445 in f.ports || 139 in f.ports || 3389 in f.ports || svc("_smb", "_workstation") -> Kind.COMPUTER
            22 in f.ports -> Kind.COMPUTER
            else -> Kind.UNKNOWN
        }
    }

    /** "Galaxy-S25.lan" → "Galaxy-S25". */
    private val genericNames = setOf("spotifyconnect", "spotify connect", "airplay", "raop", "googlecast", "chromecast", "upnp", "dlna", "device", "unknown", "localhost", "android", "esp", "printer")
    private val codeRx = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-|^[0-9a-f-]{16,}$|^[0-9a-f]{12}$", RegexOption.IGNORE_CASE)

    fun cleanName(raw: String?, ip: String): String? {
        var n = raw?.trim()?.trimEnd('.') ?: return null
        if ('@' in n) n = n.substringAfter('@').trim() // AirPlay: "A1B2C3D4E5F6@Sala"
        if (codeRx.containsMatchIn(n) || n.lowercase().replace("-", "").replace("_", "") in genericNames.map { it.replace(" ", "") }) return null
        if (n.isBlank() || n == ip || octets(n) != null) return null
        return n.removeSuffix(".local").removeSuffix(".lan").removeSuffix(".home").removeSuffix(".domain")
            .removeSuffix(".localdomain").removeSuffix(".gateway").removeSuffix(".router").take(40).ifBlank { null }
    }

    // ---------- nome para gente ----------

    /**
     * Nome de máquina que o aparelho anuncia, trocado por um que dá para entender (1.57.0). Só muda o que aparece:
     * a identidade do aparelho continua sendo o nome original, então nada vira "aparelho novo" por causa disso.
     */
    fun pretty(name: String?): String? {
        val n = name?.trim()?.ifBlank { null } ?: return null
        val l = n.lowercase()
        return when {
            l.startsWith("amzn.dmgr") -> "Amazon Fire TV"
            l.startsWith("amzn.") -> "Aparelho Amazon"
            Regex("^android-[0-9a-f]{8,}$").matches(l) -> "Celular Android"
            Regex("^esp[_-][0-9a-f]{6}$").matches(l) -> "Módulo ESP (casa inteligente)"
            l.startsWith("lgwebostv") -> "TV LG"
            else -> n
        }
    }

    /** O que o nome de máquina conta da marca (para "o que é o 6?"), ou null. */
    fun brandNote(name: String?): String? {
        val l = name?.trim()?.lowercase() ?: return null
        return when {
            l.startsWith("amzn.dmgr") -> "O nome \"amzn.dmgr:…\" é como a Amazon apresenta o Fire TV (o pendrive de TV ou TV com Fire TV) na rede. O número depois dos dois-pontos é a identificação do aparelho, não é senha."
            l.startsWith("amzn.") -> "O nome começa com \"amzn.\": é um aparelho da Amazon (Fire TV, Echo ou Kindle)."
            Regex("^android-[0-9a-f]{8,}$").matches(l) -> "\"android-…\" é o nome que celular ou TV Android usa quando o dono não deu nome."
            Regex("^esp[_-][0-9a-f]{6}$").matches(l) -> "\"ESP_…\" é o chip de lâmpadas, tomadas e sensores inteligentes baratos."
            l.startsWith("lgwebostv") -> "É uma TV LG (sistema webOS)."
            else -> null
        }
    }

    // ---------- quem é novo ----------

    /**
     * Junta o que foi achado agora com o que o Hélio já conhece nessa rede.
     * Primeira vez na rede: todo mundo vira "de casa" (linha de base). Depois, quem nunca foi visto é novo.
     * Aparelho sem nome que só mudou de endereço (mesmas portas) não conta como novo.
     */
    fun merge(store: MutableList<Known>, found: List<Found>, now: Long, max: Int = 150): Pair<List<Item>, Boolean> {
        val firstTime = store.isEmpty()
        val seen = mutableSetOf<String>()
        val rows = mutableListOf<Triple<Known, Boolean, Found>>()
        for (f in found.distinctBy { it.ip }) {
            var k = store.firstOrNull { it.id == f.id }
            if (k == null && f.id.startsWith("ip:")) {
                // mesmo aparelho sem nome que trocou de endereço
                k = store.firstOrNull { it.id.startsWith("ip:") && it.id !in seen && it.sig == f.signature && f.signature != "|" && store.none { o -> o.ip == f.ip && o !== it } }
            }
            val isNew = k == null
            if (k == null) {
                k = Known(f.id, f.ip, f.name, f.kind, null, known = firstTime || f.self || f.gateway, first = now, last = now, sig = f.signature)
                store += k
            } else {
                k.ip = f.ip
                if (!f.name.isNullOrBlank()) k.name = f.name
                if (f.kind != Kind.UNKNOWN) k.kind = f.kind
                k.last = now
                k.sig = f.signature
            }
            seen += k.id
            rows += Triple(k, isNew && !firstTime && !f.self && !f.gateway, f)
        }
        // guarda no máximo [max]: saem os vistos há mais tempo
        if (store.size > max) store.sortedBy { it.last }.take(store.size - max).forEach { store.remove(it) }
        val order = rows.sortedWith(compareBy({ it.first.kind != Kind.SELF }, { it.first.kind != Kind.ROUTER }, { !it.second }, { ipOrder(it.first.ip) }))
        val items = order.mapIndexed { i, (k, isNew, f) ->
            Item(i + 1, k.id, k.display, k.kind, k.ip, isNew, k.known, f.ports, f.services, listOfNotNull(f.title, f.server?.takeIf { it != "upnp" }).joinToString(" · ").ifBlank { null }?.take(80), k.first, k.name, k.nick)
        }
        return items to firstTime
    }

    private fun ipOrder(ip: String): Long = octets(ip)?.fold(0L) { acc, v -> acc * 256 + v } ?: Long.MAX_VALUE

    /** "3", "o 3", "192.168.0.23" → item da última lista. */
    fun findItem(ref: String, items: List<Item>): Item? {
        val r = ref.trim()
        r.toIntOrNull()?.let { n -> return items.firstOrNull { it.index == n } }
        return items.firstOrNull { it.ip == r }
    }

    // ---------- histórico: quem entrou e saiu ----------

    data class Event(val time: Long, val joined: Boolean, val id: String, val name: String, val ip: String, val isNew: Boolean = false)

    /**
     * Compara quem estava com quem está agora. [state] = aparelho → quantas varreduras seguidas sem responder.
     * Só conta "saiu" depois de 2 varreduras sem resposta (celular em repouso some e volta sozinho).
     */
    fun diff(state: MutableMap<String, Int>, items: List<Item>, names: Map<String, Pair<String, String>>, now: Long, first: Boolean): List<Event> {
        val out = mutableListOf<Event>()
        val present = items.filter { it.kind != Kind.SELF }.associateBy { it.id }
        for ((id, it) in present) {
            val prev = state[id]
            // voltou depois de ter "saído" (2+ faltas) ou nunca tinha sido visto
            if (!first && (prev == null || prev >= 2)) out += Event(now, true, id, it.display, it.ip, it.isNew)
            state[id] = 0
        }
        for (id in state.keys.toList()) {
            if (id in present) continue
            val misses = (state[id] ?: 0) + 1
            state[id] = misses
            if (misses == 2) names[id]?.let { (n, ip) -> out += Event(now, false, id, n, ip) }
            if (misses > 200) state.remove(id)
        }
        return out
    }

    // ---------- apelidos ----------

    private val refRx = "(\\d{1,3}(?:\\.\\d{1,3}){3}|\\d{1,3})"
    private val nickPatterns = listOf(
        Regex("^(?:da |de |coloca |coloque |poe |por )?apelidos? (?:do |no |para o |pro |pra o |ao )?(?:aparelho |numero |n )?$refRx(?: de| como| e|:|=| -)? (.{2,40})$"),
        Regex("^(?:o |a )?(?:aparelho|dispositivo|numero) $refRx (?:e|eh|sera|se chama|chama) (?:o |a |do |da |meu |minha )?(.{2,40})$"),
        Regex("^(?:chame|chama|renomeie|renomeia|renomear|nomeie|nomeia) (?:o |a )?(?:aparelho |numero )?$refRx (?:de|como|para) (?:o |a )?(.{2,40})$"),
    )
    /** Só vale logo depois de mostrar a lista: "o 3 é a TV da sala". */
    private val shortNick = Regex("^(?:o |a )?$refRx (?:e|eh) (?:o |a |do |da |meu |minha )?(.{2,40})$")

    /** Devolve (referência, quantas palavras tem o apelido no fim da frase). */
    fun parseNick(q: String, afterList: Boolean): Pair<String, Int>? {
        val t = q.trim()
        val m = nickPatterns.firstNotNullOfOrNull { it.find(t) } ?: (if (afterList) shortNick.find(t) else null) ?: return null
        val nick = m.groupValues[2].trim()
        if (nick in setOf("de casa", "meu", "minha", "nosso", "conhecido", "desconhecido", "novo")) return null
        return m.groupValues[1] to nick.split(' ').count { it.isNotBlank() }
    }

    /** Apelido com as palavras originais (acentos e maiúsculas que você escreveu). */
    fun nickFromRaw(raw: String, words: Int): String =
        raw.trim().trimEnd('.', '!', '?').split(Regex("\\s+")).takeLast(words).joinToString(" ")
            .replaceFirstChar { it.uppercase() }.take(40)

    // ---------- roteador ----------

    /** Marca do roteador pelo que ele diz (página/UPnP) ou pela faixa típica (Deco usa 192.168.68.x). */
    fun routerBrand(gateway: Found?): String? {
        val t = ((gateway?.title ?: "") + " " + (gateway?.server ?: "")).lowercase()
        return when {
            "deco" in t -> "TP-Link Deco"
            "tp-link" in t || "tplink" in t || "archer" in t -> "TP-Link"
            "mercusys" in t -> "Mercusys"
            "intelbras" in t -> "Intelbras"
            "huawei" in t -> "Huawei"
            "zte" in t -> "ZTE"
            "nokia" in t -> "Nokia"
            "sagemcom" in t -> "Sagemcom"
            "mitrastar" in t || "askey" in t -> "da operadora"
            "asus" in t -> "ASUS"
            "xiaomi" in t || "miwifi" in t -> "Xiaomi"
            gateway?.ip?.startsWith("192.168.68.") == true -> "TP-Link Deco"
            else -> null
        }
    }

    /** O que cada porta aberta costuma ser (para "o que é o 6?"). */
    fun portMeaning(p: Int): String = when (p) {
        80, 8080, 5000 -> "página web ($p)"
        443 -> "página web segura (443)"
        22 -> "acesso remoto SSH (22)"
        23 -> "⚠️ Telnet (23)"
        21 -> "⚠️ FTP (21)"
        445, 139 -> "compartilhamento Windows ($p)"
        3389 -> "área de trabalho remota (3389)"
        554 -> "vídeo ao vivo / câmera (554)"
        631, 9100 -> "impressão ($p)"
        8008, 8009 -> "Chromecast ($p)"
        62078 -> "sincronização Apple (62078)"
        7000 -> "AirPlay (7000)"
        7547 -> "gerência da operadora (7547)"
        else -> "porta $p"
    }

    fun serviceMeaning(s: String): String = when {
        "googlecast" in s -> "Chromecast / Google TV"
        "airplay" in s || "raop" in s -> "AirPlay (Apple)"
        "spotify" in s -> "Spotify Connect"
        "_hap" in s -> "Apple Casa"
        "ipp" in s || "printer" in s -> "impressão"
        "amzn" in s -> "Amazon (Alexa/Fire TV)"
        "smb" in s -> "compartilhamento de arquivos"
        "rtsp" in s -> "vídeo ao vivo"
        "sonos" in s -> "Sonos"
        "companion" in s -> "Apple (iPhone/iPad/Mac)"
        "androidtvremote" in s -> "Android TV"
        else -> s.trim('_').substringBefore("._")
    }

    /** Achados do roteador a partir das portas abertas e se ele responde UPnP. */
    fun routerFindings(ports: Set<Int>, upnp: Boolean, devices: List<Found>): List<Finding> = buildList {
        if (23 in ports) add(Finding(Level.BAD, "Telnet ligado no roteador: é um acesso antigo, sem criptografia, muito usado em invasões. Desligue na página do roteador."))
        if (21 in ports) add(Finding(Level.WARN, "FTP ligado no roteador: compartilhamento de arquivos sem criptografia. Se não usa, desligue."))
        if (upnp) add(Finding(Level.WARN, "UPnP ligado: aparelhos e apps da casa conseguem abrir portas para a internet sozinhos. Se não usa jogo online ou câmera remota, desligue."))
        if (80 in ports && 443 !in ports) add(Finding(Level.WARN, "A página do roteador é sem HTTPS: a senha de administrador passa aberta pela rede. Use uma senha forte e diferente da do Wi-Fi."))
        if (22 in ports) add(Finding(Level.INFO, "SSH ligado no roteador (acesso técnico). Se você não ligou, confira com a operadora."))
        devices.filter { !it.gateway && !it.self && 23 in it.ports }.forEach {
            add(Finding(Level.BAD, "${cleanName(it.name, it.ip) ?: it.kind.label} (${it.ip}) tem Telnet aberto: troque a senha dele ou desligue esse acesso."))
        }
        devices.filter { !it.gateway && it.kind == Kind.CAMERA }.forEach {
            add(Finding(Level.INFO, "Câmera em ${it.ip}: confira se ela tem senha própria (não a de fábrica) e atualização em dia."))
        }
        if (none { it.level == Level.BAD || it.level == Level.WARN }) add(Finding(Level.GOOD, "Nenhuma porta perigosa aberta no roteador."))
    }
}
