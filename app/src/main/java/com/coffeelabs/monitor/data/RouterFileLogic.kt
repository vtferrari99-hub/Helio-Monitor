package com.coffeelabs.monitor.data

/**
 * Ficha do roteador: quem ele diz que é (UPnP, página, servidor web) e se dá para confiar na procedência.
 * Sem Android (dá para testar). Só lê o que o roteador já mostra para a rede: não entra, não tenta senha, não ataca.
 */
object RouterFileLogic {

    /** O que o roteador declara sobre si. */
    data class RouterId(
        val manufacturer: String? = null,
        val model: String? = null,
        val modelNumber: String? = null,
        val friendly: String? = null,
        /** Identidade única do aparelho no UPnP (muda se trocarem o roteador). */
        val udn: String? = null,
        /** Programa da página de administração (cabeçalho Server). */
        val server: String? = null,
        /** Título da página de administração. */
        val title: String? = null,
    ) {
        val empty: Boolean get() = listOf(manufacturer, model, friendly, server, title).all { it.isNullOrBlank() }
    }

    enum class Origin(val label: String) { CONHECIDO("marca conhecida"), GENERICO("genérico"), DESCONHECIDO("não se identifica") }

    data class File(val origin: Origin, val name: String, val findings: List<LanLogic.Finding>, val checklist: List<String>)

    /** Marcas conhecidas (com suporte e atualização). Chave = como aparece em minúsculas. */
    private val brands = linkedMapOf(
        "deco" to "TP-Link Deco", "tp-link" to "TP-Link", "tplink" to "TP-Link", "archer" to "TP-Link", "mercusys" to "Mercusys",
        "intelbras" to "Intelbras", "asus" to "ASUS", "netgear" to "Netgear", "linksys" to "Linksys", "d-link" to "D-Link", "dlink" to "D-Link",
        "huawei" to "Huawei", "zte" to "ZTE", "nokia" to "Nokia", "sagemcom" to "Sagemcom", "mitrastar" to "Mitrastar (operadora)",
        "askey" to "Askey (operadora)", "fritz" to "AVM Fritz!Box", "avm" to "AVM Fritz!Box", "xiaomi" to "Xiaomi", "miwifi" to "Xiaomi",
        "mikrotik" to "MikroTik", "routeros" to "MikroTik", "ubiquiti" to "Ubiquiti", "unifi" to "Ubiquiti", "cisco" to "Cisco",
        "meraki" to "Cisco Meraki", "fortinet" to "Fortinet", "fortigate" to "Fortinet", "sophos" to "Sophos", "pfsense" to "pfSense",
        "opnsense" to "OPNsense", "aruba" to "Aruba", "ruckus" to "Ruckus", "tenda" to "Tenda", "multilaser" to "Multilaser",
        "positivo" to "Positivo", "eero" to "eero", "google" to "Google", "nest" to "Google Nest", "motorola" to "Motorola",
        "arris" to "Arris", "technicolor" to "Technicolor", "sercomm" to "Sercomm", "openwrt" to "OpenWrt", "zyxel" to "Zyxel",
        "edimax" to "Edimax", "keenetic" to "Keenetic", "grandstream" to "Grandstream", "draytek" to "DrayTek", "peplink" to "Peplink",
    )

    /** Marcas conhecidas da linha barata: valem, mas pedem atualização sempre. */
    private val budget = setOf("Tenda", "Multilaser", "Mercusys", "Positivo")

    /** Nomes de chip ou genéricos: o aparelho não diz a marca de verdade. */
    private val chipOnly = listOf(
        "realtek", "mediatek", "ralink", "broadcom", "qualcomm", "atheros", "marvell", "econet", "airoha",
        "linux", "wireless router", "wifi router", "wi-fi router", "ap router", "home gateway", "wireless-n", "n300", "ac1200",
        "router", "gateway", "smart router", "4g router", "cpe",
    )

    private fun brandIn(text: String?): String? {
        val t = text?.lowercase() ?: return null
        return brands.entries.firstOrNull { (k, _) -> Regex("(?<![a-z])${Regex.escape(k)}(?![a-z])").containsMatchIn(t) }?.value
    }

    private fun chipIn(text: String?): Boolean {
        val t = text?.lowercase()?.trim() ?: return false
        return chipOnly.any { c -> t == c || Regex("(?<![a-z])${Regex.escape(c)}(?![a-z])").containsMatchIn(t) }
    }

    /** O programa da página do roteador: antigo e com falhas conhecidas? */
    fun serverRisk(server: String?): LanLogic.Finding? {
        val s = server?.lowercase()?.trim() ?: return null
        fun ver(rx: String) = Regex(rx).find(s)?.groupValues?.get(1)?.split('.')?.mapNotNull { it.toIntOrNull() }
        return when {
            "rompager" in s -> {
                val v = ver("rompager/(\\d+(?:\\.\\d+)*)")
                val old = v != null && (v.getOrElse(0) { 0 } < 4 || (v[0] == 4 && v.getOrElse(1) { 0 } < 34))
                if (old || v == null) LanLogic.Finding(LanLogic.Level.BAD, "Página feita com RomPager antigo: tem a falha \"Misfortune Cookie\", que dá controle do roteador. Atualize o sistema ou troque o roteador.")
                else LanLogic.Finding(LanLogic.Level.INFO, "Página feita com RomPager ${v.joinToString(".")}.")
            }
            Regex("(?<![a-z])boa(?![a-z])").containsMatchIn(s) -> LanLogic.Finding(LanLogic.Level.WARN, "Página feita com o servidor Boa, abandonado desde 2005 e comum em roteadores genéricos; tem falhas conhecidas.")
            "goahead" in s -> LanLogic.Finding(LanLogic.Level.WARN, "Página feita com GoAhead: versões antigas têm falhas conhecidas e são alvo de robôs. Mantenha o sistema atualizado.")
            "micro_httpd" in s || "mini_httpd" in s -> LanLogic.Finding(LanLogic.Level.WARN, "Página feita com micro/mini_httpd, servidor simples de roteador barato; costuma vir com sistema antigo.")
            "lighttpd" in s -> {
                val v = ver("lighttpd/(\\d+(?:\\.\\d+)*)")
                if (v != null && v.getOrElse(0) { 0 } == 1 && v.getOrElse(1) { 0 } <= 4 && v.getOrElse(2) { 0 } < 35)
                    LanLogic.Finding(LanLogic.Level.WARN, "Página feita com lighttpd ${v.joinToString(".")}, versão antiga: o sistema do roteador está desatualizado.")
                else null
            }
            "uhttpd" in s || "openwrt" in s -> LanLogic.Finding(LanLogic.Level.GOOD, "Página do OpenWrt: sistema aberto e com atualizações.")
            else -> null
        }
    }

    /** Nome para mostrar (marca + modelo quando houver). */
    fun name(id: RouterId?, brandHint: String?): String {
        if (id == null || id.empty) return brandHint ?: "roteador sem nome"
        val brand = brandIn(id.manufacturer) ?: brandIn(id.friendly) ?: brandIn(id.model) ?: brandIn(id.title) ?: brandIn(id.server) ?: brandHint
        val model = listOfNotNull(id.model, id.modelNumber).filter { it.isNotBlank() }.distinct().joinToString(" ").take(40)
        return listOfNotNull(brand ?: id.manufacturer?.takeIf { it.isNotBlank() }?.take(30), model.ifBlank { null }).joinToString(" ").ifBlank { "roteador sem nome" }
    }

    /** A ficha: procedência, sinais de alerta e o que fazer. [open] = portas abertas no roteador. */
    fun file(id: RouterId?, brandHint: String?, open: List<Int>, upnpOn: Boolean): File {
        val f = ArrayList<LanLogic.Finding>()
        val declared = id?.let { brandIn(it.manufacturer) ?: brandIn(it.friendly) ?: brandIn(it.model) }
        val shown = id?.let { brandIn(it.title) ?: brandIn(it.server) }
        val brand = declared ?: shown ?: brandHint
        val chip = id != null && (chipIn(id.manufacturer) || (id.manufacturer.isNullOrBlank() && chipIn(id.model)))
        val origin = when {
            id == null || id.empty -> if (brand != null) Origin.CONHECIDO else Origin.DESCONHECIDO
            brand != null && !chip -> Origin.CONHECIDO
            chip || (id.manufacturer.isNullOrBlank() && brand == null) -> Origin.GENERICO
            else -> Origin.DESCONHECIDO
        }
        val nm = name(id, brandHint)
        when (origin) {
            Origin.CONHECIDO -> f += LanLogic.Finding(
                if (brand in budget) LanLogic.Level.INFO else LanLogic.Level.GOOD,
                "Procedência: $nm, marca conhecida" + (if (brand in budget) " da linha de entrada; atualize o sistema sempre." else ", com suporte e atualizações."),
            )
            Origin.GENERICO -> f += LanLogic.Finding(
                LanLogic.Level.WARN,
                "Procedência: genérico. Ele se apresenta só pelo chip ou por um nome comum (${listOfNotNull(id?.manufacturer, id?.model).joinToString(" ").ifBlank { "sem marca" }}), sem marca de verdade. Genéricos raramente recebem atualização de segurança.",
            )
            Origin.DESCONHECIDO -> f += LanLogic.Finding(LanLogic.Level.WARN, "Procedência: desconhecida. O roteador não diz quem fabricou (nem pelo UPnP, nem pela página).")
        }
        // a página diz uma marca e o sistema diz outra: cópia ou genérico com etiqueta
        if (declared != null && shown != null && declared != shown && !(declared.startsWith("TP-Link") && shown.startsWith("TP-Link")))
            f += LanLogic.Finding(LanLogic.Level.WARN, "A página diz $shown, mas o sistema diz $declared: pode ser cópia ou genérico com etiqueta.")
        if (chip && shown != null) f += LanLogic.Finding(LanLogic.Level.WARN, "A página usa o nome $shown, mas por dentro ele só se apresenta pelo chip (${id?.manufacturer}).")
        serverRisk(id?.server)?.let { f += it }
        // portas sérias abertas no roteador
        open.map(RouterPortsLogic::port).filter { it.level == LanLogic.Level.BAD || it.level == LanLogic.Level.WARN }
            .forEach { p -> f += LanLogic.Finding(p.level, "${p.port} · ${p.name}: ${p.why}") }

        val todo = buildList {
            add("Trocar a senha de fábrica da página do roteador e a do Wi-Fi.")
            add("Atualizar o sistema (firmware) pelo site oficial do fabricante.")
            add("Desligar o WPS (o botão de parear sem senha).")
            if (upnpOn || 1900 in open || 5000 in open || 49152 in open) add("Desligar o UPnP, se nenhum aparelho precisar.")
            if (7547 in open || 8080 in open || 8443 in open || 4567 in open || 30005 in open) add("Desligar o acesso remoto e a gerência pela internet.")
            if (23 in open || 2323 in open || 21 in open) add("Desligar Telnet e FTP.")
            add("Deixar visitantes numa rede separada da rede principal.")
            if (origin != Origin.CONHECIDO) add("Genérico ou sem marca: prefira um roteador de marca com atualização. Se for manter, use-o só como ponto de acesso atrás de um roteador confiável.")
        }
        return File(origin, nm, f.sortedByDescending { it.level.ordinal }, todo)
    }

    /** O roteador desta rede foi trocado? (pela identidade única do UPnP) */
    fun swapped(before: String?, now: String?): Boolean = !before.isNullOrBlank() && !now.isNullOrBlank() && !before.equals(now, ignoreCase = true)

    private fun tag(xml: String, name: String): String? =
        Regex("<(?:[a-zA-Z0-9]+:)?$name>\\s*([^<]*?)\\s*</(?:[a-zA-Z0-9]+:)?$name>").find(xml)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.take(80)

    /** Lê quem o roteador diz que é na descrição UPnP (o primeiro aparelho da descrição é ele). */
    fun fromDescription(xml: String): RouterId = RouterId(
        manufacturer = tag(xml, "manufacturer"),
        model = tag(xml, "modelName"),
        modelNumber = tag(xml, "modelNumber"),
        friendly = tag(xml, "friendlyName"),
        udn = tag(xml, "UDN"),
    )

    /** Título da página (HTML) e programa (cabeçalho Server). */
    fun fromPage(headers: String, body: String): Pair<String?, String?> {
        val server = Regex("(?im)^server:\\s*(.+)$").find(headers)?.groupValues?.get(1)?.trim()?.take(80)
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(body)?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim()?.take(80)?.ifBlank { null }
        return server to title
    }
}
