package com.coffeelabs.monitor.data

/** Um registro lido da tag NFC (formato NDEF), cru. [tnf] = família do tipo (1 = padrão, 2 = MIME, 3 = endereço, 4 = externo). */
class NfcRecord(val tnf: Int, val type: ByteArray, val payload: ByteArray)

enum class NfcKind { LINK, TEXT, WIFI, PHONE, SMS, EMAIL, CONTACT, APP, BLUETOOTH, PLACE, HELIO, OTHER }

/**
 * O que um registro da tag faz, em palavras. [url] = endereço a conferir (links); [pkg] = app que a tag manda abrir;
 * [warn] = cuidado que vale mesmo sem nada "errado" (a tag conecta num Wi-Fi, liga para um número…).
 */
data class NfcItem(val kind: NfcKind, val title: String, val detail: String, val url: String? = null, val pkg: String? = null, val warn: String? = null)

/** Uma tag lida. [techs] = tecnologias do chip; [writable]/[size]/[used] vêm quando a tag guarda dados (NDEF). */
data class NfcTag(
    val uid: String,
    val techs: List<String>,
    val items: List<NfcItem>,
    val writable: Boolean? = null,
    val size: Int? = null,
    val used: Int? = null,
)

/** Leitura de tags NFC. Lógica pura (sem Android): entende o conteúdo sem executar nada dele. */
object NfcLogic {
    /** Tipo próprio das tags que o Hélio grava (comandos dele mesmo). */
    const val HELIO_TYPE = "coffeelabs.com.br:helio"
    const val AAR_TYPE = "android.com:pkg"

    /** Comandos que uma tag do Hélio pode disparar: só consultas que não mudam nem desligam nada. id → (nome, pergunta fixa). */
    val COMMANDS: Map<String, Pair<String, String>> = linkedMapOf(
        "radar" to ("Radar Bluetooth" to "radar"),
        "redes" to ("Radar de redes Wi-Fi" to "radar wifi"),
        "firewall" to ("Estado do firewall" to "firewall"),
        "seguranca" to ("Checagem de segurança" to "tem algo suspeito?"),
    )

    private val prefixes = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:", "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://",
        "sftp://", "smb://", "nfs://", "ftp://", "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:",
        "btspp://", "btl2cap://", "btgoep://", "tcpobex://", "irdaobex://", "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:", "urn:epc:raw:",
        "urn:epc:", "urn:nfc:",
    )

    private fun u(b: Byte) = b.toInt() and 0xFF
    private fun text(b: ByteArray, from: Int = 0, to: Int = b.size) = String(b, from.coerceIn(0, b.size), (to.coerceIn(0, b.size) - from.coerceIn(0, b.size)).coerceAtLeast(0), Charsets.UTF_8)

    /** Mensagem NDEF crua → registros. Usado para o "cartaz" (um registro que guarda outros dentro). */
    fun parseMessage(b: ByteArray): List<NfcRecord> {
        val out = ArrayList<NfcRecord>()
        var p = 0
        while (p < b.size && out.size < 16) {
            val flags = u(b[p++])
            val short = flags and 0x10 != 0
            val hasId = flags and 0x08 != 0
            if (p >= b.size) break
            val typeLen = u(b[p++])
            val payloadLen = if (short) { if (p >= b.size) break; u(b[p++]) } else {
                if (p + 4 > b.size) break
                ((u(b[p]) shl 24) or (u(b[p + 1]) shl 16) or (u(b[p + 2]) shl 8) or u(b[p + 3])).also { p += 4 }
            }
            val idLen = if (hasId) { if (p >= b.size) break; u(b[p++]) } else 0
            if (payloadLen < 0 || p + typeLen + idLen + payloadLen > b.size) break
            val type = b.copyOfRange(p, p + typeLen); p += typeLen + idLen
            out += NfcRecord(flags and 0x07, type, b.copyOfRange(p, p + payloadLen)); p += payloadLen
            if (flags and 0x40 != 0) break // último registro
        }
        return out
    }

    fun uri(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        return (prefixes.getOrNull(u(payload[0])) ?: "") + text(payload, 1)
    }

    /** O que cada registro faz. Registro vazio não entra. */
    fun read(records: List<NfcRecord>): List<NfcItem> = records.flatMap { one(it) }

    private fun one(r: NfcRecord): List<NfcItem> {
        val type = text(r.type)
        return when (r.tnf) {
            1 -> when (type) {
                "U" -> listOf(fromUri(uri(r.payload)))
                "T" -> {
                    if (r.payload.isEmpty()) return emptyList()
                    val status = u(r.payload[0])
                    val from = 1 + (status and 0x3F)
                    val t = if (status and 0x80 != 0) String(r.payload, from.coerceAtMost(r.payload.size), (r.payload.size - from).coerceAtLeast(0), Charsets.UTF_16) else text(r.payload, from)
                    listOf(NfcItem(NfcKind.TEXT, "Texto", t.trim().take(300)))
                }
                // "cartaz": um título e, dentro, o que realmente é aberto
                "Sp" -> read(parseMessage(r.payload)).filter { it.kind != NfcKind.TEXT }.ifEmpty { read(parseMessage(r.payload)) }
                else -> listOf(other("tipo padrão \"$type\"", r.payload.size))
            }
            2 -> when (type.lowercase()) {
                "application/vnd.wfa.wsc" -> listOf(wifi(r.payload))
                "text/vcard", "text/x-vcard", "text/directory" -> listOf(contact(text(r.payload)))
                "application/vnd.bluetooth.ep.oob", "application/vnd.bluetooth.le.oob" -> listOf(
                    NfcItem(NfcKind.BLUETOOTH, "Pareamento Bluetooth", "Encostar pede para parear o celular com um aparelho Bluetooth.", warn = "Só aceite o pareamento se o aparelho for seu."),
                )
                else -> listOf(other("dados \"$type\"", r.payload.size))
            }
            3 -> listOf(fromUri(type))
            4 -> when (type.lowercase()) {
                AAR_TYPE -> listOf(NfcItem(NfcKind.APP, "Abre um app", text(r.payload).trim(), pkg = text(r.payload).trim()))
                HELIO_TYPE -> {
                    val id = text(r.payload).trim()
                    val cmd = COMMANDS[id]
                    listOf(if (cmd != null) NfcItem(NfcKind.HELIO, "Tag do Hélio", "Abre o Hélio e pede: ${cmd.first}.") else NfcItem(NfcKind.HELIO, "Tag do Hélio", "Comando que eu não conheço (\"${id.take(30)}\"): não faço nada com ele."))
                }
                else -> listOf(other("dado próprio de um app (\"$type\")", r.payload.size))
            }
            0 -> emptyList()
            else -> listOf(other("dado sem tipo declarado", r.payload.size))
        }
    }

    private fun other(what: String, size: Int) = NfcItem(NfcKind.OTHER, "Outros dados", "$what, $size bytes. Não é link, contato nem comando que eu conheça.")

    /** Um endereço (de tag ou de QR) em palavras, sem abrir nada. */
    fun fromUri(u: String): NfcItem {
        val low = u.lowercase()
        return when {
            low.startsWith("http://") || low.startsWith("https://") -> NfcItem(NfcKind.LINK, "Link", u, url = u)
            low.startsWith("tel:") -> NfcItem(NfcKind.PHONE, "Ligação", u.substring(4), warn = "Encostar abre o discador com esse número. Números 0900/0300 e internacionais cobram caro.")
            low.startsWith("sms:") || low.startsWith("smsto:") -> NfcItem(NfcKind.SMS, "Mensagem SMS", u.substringAfter(':').substringBefore('?'), warn = "Encostar abre um SMS já preenchido. Há golpes que assinam serviços pagos assim.")
            low.startsWith("mailto:") -> NfcItem(NfcKind.EMAIL, "E-mail", u.substring(7).substringBefore('?'))
            low.startsWith("geo:") -> NfcItem(NfcKind.PLACE, "Lugar no mapa", u.substring(4).substringBefore('?'))
            low.startsWith("wifi:") -> NfcItem(NfcKind.WIFI, "Rede Wi-Fi", wifiQr(u), warn = WIFI_WARN)
            // intent:, market:, esquemas próprios: mandam o celular abrir um app direto
            else -> NfcItem(NfcKind.APP, "Abre um app", u.take(200), warn = "Esse endereço não é de site: ele manda o celular abrir um app direto (\"${u.substringBefore(':').take(20)}:\").")
        }
    }

    private const val WIFI_WARN = "Encostar conecta o celular nessa rede. Quem controla a rede vê para onde seus apps falam. Só aceite se confia em quem pôs a tag."

    private fun wifiQr(u: String): String {
        val f = u.substring(5).split(';').mapNotNull { p -> p.indexOf(':').takeIf { it > 0 }?.let { p.substring(0, it).uppercase() to p.substring(it + 1) } }.toMap()
        val sec = when (f["T"]?.uppercase()) { null, "", "NOPASS" -> "aberta (sem senha)"; "WEP" -> "WEP (fraca)"; else -> f["T"]!! }
        return "\"${f["S"] ?: "?"}\", segurança $sec" + (f["P"]?.takeIf { it.isNotEmpty() }?.let { ", senha de ${it.length} caracteres" } ?: "")
    }

    /** Configuração de Wi-Fi gravada na tag (padrão WSC): nome da rede, tipo de segurança e o tamanho da senha (a senha em si eu não mostro). */
    private fun wifi(b: ByteArray): NfcItem {
        var ssid: String? = null; var auth: Int? = null; var key: Int? = null
        fun walk(from: Int, to: Int, depth: Int) {
            var p = from
            while (p + 4 <= to) {
                val t = (u(b[p]) shl 8) or u(b[p + 1]); val n = (u(b[p + 2]) shl 8) or u(b[p + 3]); p += 4
                if (p + n > to) return
                when (t) {
                    0x100E -> if (depth < 2) walk(p, p + n, depth + 1) // credencial: os campos vêm dentro
                    0x1045 -> ssid = text(b, p, p + n)
                    0x1003 -> if (n >= 2) auth = (u(b[p]) shl 8) or u(b[p + 1])
                    0x1027 -> key = n
                }
                p += n
            }
        }
        walk(0, b.size, 0)
        val a = auth
        val sec = when {
            a == null -> "não informada"
            a == 0x0001 -> "aberta (sem senha)"
            a and 0x0040 != 0 -> "WPA3"
            a and 0x0020 != 0 -> "WPA2"
            a and 0x0002 != 0 -> "WPA (antiga)"
            a and 0x0004 != 0 -> "compartilhada (WEP, fraca)"
            else -> "empresarial ou outra"
        }
        return NfcItem(NfcKind.WIFI, "Rede Wi-Fi", "\"${ssid ?: "?"}\", segurança $sec" + (key?.takeIf { it > 0 }?.let { ", senha de $it caracteres" } ?: ""), warn = WIFI_WARN)
    }

    private fun contact(v: String): NfcItem {
        fun field(name: String) = v.lineSequence().firstOrNull { it.uppercase().startsWith(name) }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
        val who = field("FN") ?: field("N")?.replace(';', ' ')?.trim() ?: "sem nome"
        val tel = field("TEL")
        return NfcItem(NfcKind.CONTACT, "Contato", who.take(80) + (tel?.let { " · ${it.take(30)}" } ?: ""))
    }

    /** Uma tag do Hélio: qual pergunta fixa ela dispara. null = não é tag do Hélio ou o comando não está na lista. */
    fun helioCommand(records: List<NfcRecord>): String? =
        records.firstOrNull { it.tnf == 4 && text(it.type).lowercase() == HELIO_TYPE }?.let { COMMANDS[text(it.payload).trim()]?.second }

    /** O que o Hélio grava numa tag de comando: o comando e o "abrir com o Hélio" (para outro app não pegar a tag). */
    fun helioRecords(id: String, pkg: String): List<NfcRecord>? {
        if (id !in COMMANDS) return null
        return listOf(NfcRecord(4, HELIO_TYPE.toByteArray(Charsets.US_ASCII), id.toByteArray(Charsets.UTF_8)), NfcRecord(4, AAR_TYPE.toByteArray(Charsets.US_ASCII), pkg.toByteArray(Charsets.UTF_8)))
    }

    /** Qual comando o pedido "gravar tag …" quer. [q] já sem acentos e em minúsculas. */
    fun commandFor(q: String): String? = when {
        Regex("\\b(redes?|wi-?fi)\\b").containsMatchIn(q) -> "redes"
        Regex("\\bradar\\b|\\bbluetooth\\b|\\brastreador").containsMatchIn(q) -> "radar"
        Regex("\\bfirewall\\b").containsMatchIn(q) -> "firewall"
        Regex("\\bseguranca\\b|\\bsuspeit|\\bchecagem\\b").containsMatchIn(q) -> "seguranca"
        else -> null
    }

    /** Tecnologia do chip em palavras (os nomes do Android vêm como "android.nfc.tech.IsoDep"). */
    fun chip(techs: List<String>): String {
        val t = techs.map { it.substringAfterLast('.') }
        return when {
            "IsoDep" in t -> "cartão com chip inteligente (banco, transporte, documento)"
            "MifareClassic" in t -> "cartão MIFARE Classic (transporte, crachá, fechadura)"
            "MifareUltralight" in t -> "tag simples MIFARE Ultralight / NTAG"
            "NfcF" in t -> "cartão FeliCa"
            "NfcV" in t -> "etiqueta de leitura mais longa (NFC-V)"
            "Ndef" in t || "NdefFormatable" in t -> "tag NFC comum"
            else -> "tag NFC"
        }
    }

    /** É um cartão (pagamento, transporte, documento) e não uma tag de dados? Desses eu só digo o tipo: não leio nada de dentro. */
    fun isCard(tag: NfcTag): Boolean = tag.items.isEmpty() && tag.techs.any { it.endsWith("IsoDep") || it.endsWith("MifareClassic") || it.endsWith("NfcF") }
}
