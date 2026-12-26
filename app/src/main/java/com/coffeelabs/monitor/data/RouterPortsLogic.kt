package com.coffeelabs.monitor.data

/**
 * Portas do roteador: o que está aberto nele (vendo de dentro de casa) e o que os aparelhos da casa abriram
 * para a internet pelo UPnP. Sem Android (dá para testar). Só leitura: nunca tenta senha, nunca muda nada.
 */
object RouterPortsLogic {

    /** Uma porta conhecida: o que costuma ser e o risco de estar aberta no roteador. */
    data class Port(val port: Int, val name: String, val level: LanLogic.Level, val why: String)

    private val G = LanLogic.Level.GOOD
    private val I = LanLogic.Level.INFO
    private val W = LanLogic.Level.WARN
    private val B = LanLogic.Level.BAD

    /** Portas que o Hélio bate no roteador (TCP). Comuns em roteador, da operadora e as já usadas em invasões. */
    val KNOWN: List<Port> = listOf(
        Port(21, "FTP", W, "compartilhamento de arquivos sem criptografia (pen drive no roteador). Se não usa, desligue."),
        Port(22, "SSH", I, "acesso técnico por linha de comando. Se você não ligou, confira com a operadora."),
        Port(23, "Telnet", B, "acesso antigo, sem criptografia, muito usado em invasões. Desligue na página do roteador."),
        Port(2323, "Telnet alternativo", B, "Telnet em outra porta, alvo de robôs de invasão. Desligue."),
        Port(53, "DNS", G, "traduz nomes de sites; normal estar aberto para a casa."),
        Port(80, "página de administração", I, "página do roteador sem HTTPS: a senha passa aberta pela rede de casa."),
        Port(443, "página de administração segura", G, "página do roteador com HTTPS."),
        Port(81, "página alternativa", I, "outra página web no roteador; confira se é dele mesmo."),
        Port(88, "página alternativa", I, "outra página web no roteador."),
        Port(8000, "página alternativa", I, "outra página web no roteador."),
        Port(8080, "página alternativa", I, "segunda página de administração; às vezes é a de acesso remoto."),
        Port(8081, "página alternativa", I, "outra página web no roteador."),
        Port(8443, "página segura alternativa", I, "segunda página com HTTPS; às vezes é a de acesso remoto."),
        Port(8888, "página alternativa", I, "outra página web no roteador."),
        Port(10000, "painel Webmin", W, "painel de administração completo. Se você não instalou, desligue."),
        Port(7547, "gerência da operadora (TR-069)", W, "a operadora mexe no roteador por aqui. Normal em roteador de operadora; em roteador seu, não deveria estar aberta."),
        Port(4567, "gerência da operadora", W, "porta de gerência remota de alguns roteadores de operadora."),
        Port(30005, "gerência da operadora", W, "porta de gerência remota (TR-069 alternativo)."),
        Port(1900, "UPnP", W, "aparelhos da casa conseguem abrir portas para a internet sozinhos."),
        Port(2869, "UPnP (descrição)", I, "parte do UPnP: o roteador conta o que oferece."),
        Port(5000, "UPnP (descrição)", I, "parte do UPnP (ou uma página extra)."),
        Port(49152, "UPnP (descrição)", I, "parte do UPnP."),
        Port(49153, "UPnP (descrição)", I, "parte do UPnP."),
        Port(49000, "UPnP (descrição)", I, "parte do UPnP (comum em Fritz!Box)."),
        Port(5431, "UPnP antigo (Broadcom)", W, "UPnP de chip antigo, com falhas conhecidas. Atualize o roteador."),
        Port(52869, "UPnP com falha conhecida (Realtek)", B, "porta de um UPnP com falha usada por robôs de invasão. Atualize o roteador ou desligue o UPnP."),
        Port(37215, "serviço com falha conhecida (Huawei)", B, "porta de serviço com falha antiga usada por robôs de invasão. Atualize o roteador."),
        Port(32764, "porta de fundo conhecida", B, "porta escondida achada em roteadores antigos que dá controle total. Troque ou atualize o roteador."),
        Port(139, "compartilhamento Windows", W, "pasta compartilhada (pen drive ou HD no roteador). Use senha ou desligue."),
        Port(445, "compartilhamento Windows", W, "pasta compartilhada (pen drive ou HD no roteador). Use senha ou desligue."),
        Port(548, "compartilhamento Apple", W, "pasta compartilhada para Mac. Use senha ou desligue."),
        Port(111, "RPC", W, "serviço técnico de Linux que não precisa ficar aberto."),
        Port(135, "RPC do Windows", W, "serviço técnico que não precisa ficar aberto no roteador."),
        Port(631, "impressão", I, "impressora ligada no roteador."),
        Port(9100, "impressão", I, "impressora ligada no roteador."),
        Port(3389, "área de trabalho remota", B, "controle de tela à distância; não deveria existir num roteador."),
        Port(5900, "VNC (tela remota)", B, "controle de tela à distância; não deveria existir num roteador."),
        Port(5555, "ADB (depuração Android)", B, "controle total de aparelho Android pela rede. Não deveria existir num roteador."),
        Port(1723, "VPN PPTP", W, "VPN antiga e fraca. Prefira WireGuard ou OpenVPN, ou desligue."),
        Port(1194, "VPN OpenVPN", I, "servidor de VPN do roteador. Se você não ligou, confira."),
        Port(51820, "VPN WireGuard", I, "servidor de VPN do roteador. Se você não ligou, confira."),
        Port(8291, "Winbox (MikroTik)", W, "painel do MikroTik. Senha forte e só para a rede de casa."),
        Port(8728, "API do MikroTik", W, "controle do MikroTik por programa. Desligue se não usa."),
        Port(2601, "roteamento (Zebra)", W, "serviço técnico de roteamento; não precisa ficar aberto."),
        Port(9999, "serviço de depuração", W, "porta de depuração de alguns roteadores e tomadas inteligentes."),
        Port(20001, "app TP-Link (Tether/Deco)", G, "conversa do app da TP-Link com o roteador, só dentro de casa."),
        Port(20002, "app TP-Link (Tether/Deco)", G, "conversa do app da TP-Link com o roteador, só dentro de casa."),
        Port(3000, "painel web", I, "outra página web no roteador."),
        Port(9000, "painel web", I, "outra página web no roteador."),
        Port(50000, "serviço extra", I, "serviço extra do roteador (mídia ou gerência)."),
        Port(554, "vídeo ao vivo", I, "vídeo ao vivo (câmera) passando pelo roteador."),
        Port(8200, "servidor de mídia (DLNA)", I, "o roteador serve fotos e vídeos do pen drive para a TV."),
        Port(3306, "banco de dados", B, "banco de dados aberto; não deveria existir num roteador."),
    )

    private val byPort = KNOWN.associateBy { it.port }

    /** Portas para bater (sem repetir). */
    val PORTS: List<Int> = KNOWN.map { it.port }.distinct()

    fun port(p: Int): Port = byPort[p] ?: Port(p, "porta $p", I, "serviço desconhecido. Se não sabe o que é, confira na página do roteador.")

    /** Porta aberta para a internet levando a este serviço do aparelho: o risco sobe. */
    fun exposedLevel(internalPort: Int): LanLogic.Level = when (internalPort) {
        23, 2323, 3389, 5900, 5555, 3306, 445, 139, 21 -> B
        22, 80, 8080, 554, 8000, 8443, 443, 37777, 34567 -> W
        else -> W
    }

    /** O que costuma ser uma porta do aparelho aberta para fora (câmera, jogo, acesso remoto…). */
    fun exposedWhat(internalPort: Int, desc: String?): String {
        val d = desc.orEmpty().lowercase()
        return when {
            internalPort in setOf(554, 37777, 34567, 8000) || "cam" in d || "rtsp" in d || "dvr" in d || "nvr" in d -> "câmera"
            internalPort in setOf(3074, 3478, 3479, 3480, 9306, 9308) || "xbox" in d || "playstation" in d || "psn" in d || "steam" in d || "teredo" in d -> "jogo online"
            internalPort in setOf(3389, 5900) -> "tela remota"
            internalPort in setOf(22, 23, 2323) -> "acesso remoto"
            internalPort in setOf(445, 139, 21) -> "pasta compartilhada"
            internalPort in setOf(80, 443, 8080, 8443) -> "página web"
            "torrent" in d || "utorrent" in d || "qbittorrent" in d -> "torrent"
            "whatsapp" in d || "skype" in d || "zoom" in d || "teams" in d -> "chamada de vídeo"
            else -> "serviço"
        }
    }

    // ---------- UPnP: lista de portas abertas para a internet ----------

    /** Uma porta que um aparelho da casa abriu para a internet (pelo UPnP). */
    data class Mapping(
        val externalPort: Int,
        val protocol: String,
        val internalClient: String,
        val internalPort: Int,
        val description: String,
        val enabled: Boolean,
        /** Vazio = qualquer endereço da internet pode chegar. */
        val remoteHost: String,
        /** Segundos até fechar (0 = fica aberta até alguém tirar). */
        val lease: Long,
    ) {
        /** Identidade estável (para saber se é nova). */
        val key: String get() = "$protocol:$externalPort>$internalClient:$internalPort"
    }

    /** Serviços do roteador que guardam as portas abertas pelo UPnP. */
    val WAN_SERVICES = listOf(
        "urn:schemas-upnp-org:service:WANIPConnection:2",
        "urn:schemas-upnp-org:service:WANIPConnection:1",
        "urn:schemas-upnp-org:service:WANPPPConnection:1",
    )

    /** Pergunta SSDP: "quem guarda as portas da internet?". */
    fun search(st: String): ByteArray =
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n".toByteArray()

    /** Endereço da descrição do roteador na resposta SSDP (cabeçalho LOCATION). */
    fun location(ssdpReply: String): String? = Regex("(?im)^location:\\s*(\\S+)").find(ssdpReply)?.groupValues?.get(1)?.trim()

    /** (host, porta, caminho) de uma URL http://. null = não é http ou é inválida. */
    fun splitUrl(url: String): Triple<String, Int, String>? {
        val m = Regex("^http://([^/:]+)(?::(\\d{1,5}))?(/.*)?$", RegexOption.IGNORE_CASE).find(url.trim()) ?: return null
        val port = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 80
        if (port !in 1..65535) return null
        return Triple(m.groupValues[1], port, m.groupValues[3].ifEmpty { "/" })
    }

    /**
     * Só aceita falar com o próprio roteador: a descrição tem que vir do endereço do gateway, num endereço privado.
     * Assim um aparelho estranho da rede não consegue se passar pelo roteador.
     */
    fun trusted(url: String, gateway: String?): Boolean {
        val (host) = splitUrl(url) ?: return false
        return gateway != null && host == gateway && LanLogic.isPrivate(host)
    }

    private fun tag(xml: String, name: String): String? =
        Regex("<(?:[a-zA-Z0-9]+:)?$name>\\s*([^<]*?)\\s*</(?:[a-zA-Z0-9]+:)?$name>").find(xml)?.groupValues?.get(1)

    /** Na descrição do roteador, o endereço de controle do serviço de portas (com o tipo do serviço). */
    fun controlUrl(descXml: String, descUrl: String): Pair<String, String>? {
        val services = Regex("(?s)<service>(.*?)</service>").findAll(descXml).map { it.groupValues[1] }.toList()
        for (want in WAN_SERVICES) {
            val s = services.firstOrNull { tag(it, "serviceType") == want } ?: continue
            val ctrl = tag(s, "controlURL")?.takeIf { it.isNotBlank() } ?: continue
            return resolve(ctrl, tag(descXml, "URLBase")?.takeIf { it.isNotBlank() } ?: descUrl) to want
        }
        return null
    }

    /** Junta um caminho relativo com a base (só http). */
    fun resolve(path: String, base: String): String {
        if (path.startsWith("http://", true)) return path
        val (host, port) = splitUrl(base) ?: return path
        return "http://$host:$port" + (if (path.startsWith("/")) path else "/$path")
    }

    /** Pedido SOAP de leitura: a porta número [index] da lista. */
    fun soapGet(index: Int, service: String): String =
        "<?xml version=\"1.0\"?>\r\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:GetGenericPortMappingEntry xmlns:u=\"$service\"><NewPortMappingIndex>$index</NewPortMappingIndex></u:GetGenericPortMappingEntry></s:Body></s:Envelope>"

    /** Lê uma resposta de GetGenericPortMappingEntry. null = acabou a lista (ou erro). */
    fun parseMapping(xml: String): Mapping? {
        if ("Fault" in xml || "GetGenericPortMappingEntryResponse" !in xml) return null
        val ext = tag(xml, "NewExternalPort")?.toIntOrNull() ?: return null
        val client = tag(xml, "NewInternalClient").orEmpty()
        return Mapping(
            externalPort = ext,
            protocol = tag(xml, "NewProtocol").orEmpty().uppercase().ifEmpty { "TCP" },
            internalClient = client,
            internalPort = tag(xml, "NewInternalPort")?.toIntOrNull() ?: ext,
            description = tag(xml, "NewPortMappingDescription").orEmpty().take(60),
            enabled = tag(xml, "NewEnabled")?.trim() != "0",
            remoteHost = tag(xml, "NewRemoteHost").orEmpty(),
            lease = tag(xml, "NewLeaseDuration")?.toLongOrNull() ?: 0L,
        )
    }

    /** Erro "acesso negado" do roteador: ele não deixa ler a lista. */
    /** 1.84.0: pedido SOAP do IP que o roteador recebe da operadora (só leitura). */
    fun soapExternal(service: String): String =
        "<?xml version=\"1.0\"?>\r\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:GetExternalIPAddress xmlns:u=\"$service\"></u:GetExternalIPAddress></s:Body></s:Envelope>"

    /** Resposta de GetExternalIPAddress → "200.1.2.3" (null = erro ou não é IPv4). */
    fun parseExternal(xml: String): String? {
        if ("Fault" in xml) return null
        val ip = Regex("<NewExternalIPAddress>\\s*([0-9.]+)\\s*</NewExternalIPAddress>").find(xml)?.groupValues?.get(1) ?: return null
        return ip.takeIf { MyIpLogic.isV4(it) && it != "0.0.0.0" }
    }

    fun refused(xml: String): Boolean = Regex("<errorCode>\\s*(606|401|501)\\s*</errorCode>").containsMatchIn(xml)

    // ---------- relatório ----------

    /** Como ficou a leitura da lista UPnP. */
    enum class Upnp { OFF, READ, REFUSED, NO_LIST }

    /** O resultado de "portas do roteador". */
    data class Report(
        val ok: Boolean,
        val reason: String? = null,
        val gateway: String? = null,
        val open: List<Int> = emptyList(),
        val upnp: Upnp = Upnp.OFF,
        val mappings: List<Mapping> = emptyList(),
        /** Chaves das portas para a internet que não estavam lá da última vez. */
        val fresh: Set<String> = emptySet(),
        val tookMs: Long = 0,
        /** Quem o roteador diz que é (UPnP + página). null = não se identificou. */
        val id: RouterFileLogic.RouterId? = null,
        /** 1.84.0: IP que o roteador recebe da operadora (UPnP GetExternalIPAddress). null = não disse. */
        val externalIp: String? = null,
    )

    /** Nome do aparelho da casa que abriu a porta (apelido ou tipo), pelo endereço. */
    fun who(ip: String, names: Map<String, String>): String = names[ip]?.let { "$it ($ip)" } ?: ip.ifEmpty { "aparelho desconhecido" }

    /** Os achados em ordem (pior primeiro) para o cartão. */
    fun findings(r: Report, names: Map<String, String>): List<LanLogic.Finding> = buildList {
        r.mappings.filter { it.enabled }.forEach { m ->
            val lvl = exposedLevel(m.internalPort)
            val what = exposedWhat(m.internalPort, m.description)
            val newTag = if (m.key in r.fresh) " (nova)" else ""
            val anyone = if (m.remoteHost.isBlank()) "qualquer um na internet chega" else "só ${m.remoteHost} chega"
            val label = m.description.takeIf { it.isNotBlank() }?.let { " \"$it\"" } ?: ""
            add(LanLogic.Finding(lvl, "Porta ${m.externalPort}/${m.protocol} para a internet$newTag: leva a ${who(m.internalClient, names)}, porta ${m.internalPort} ($what$label); $anyone."))
        }
        r.open.map(::port).forEach { p ->
            // página comum (80) com a segura (443) aberta junto: normalmente só leva para a segura
            if (p.port == 80 && 443 in r.open) add(LanLogic.Finding(LanLogic.Level.GOOD, "80 · página comum: costuma só levar para a página segura (443)."))
            else add(LanLogic.Finding(p.level, "${p.port} · ${p.name}: ${p.why}"))
        }
        when (r.upnp) {
            Upnp.READ -> if (r.mappings.none { it.enabled }) add(LanLogic.Finding(LanLogic.Level.GOOD, "UPnP ligado, mas nenhum aparelho abriu porta para a internet."))
            Upnp.REFUSED -> add(LanLogic.Finding(LanLogic.Level.INFO, "O roteador não deixa ler a lista de portas abertas para a internet (UPnP fechado para leitura)."))
            Upnp.NO_LIST -> add(LanLogic.Finding(LanLogic.Level.INFO, "O roteador responde UPnP, mas não mostra a lista de portas abertas para a internet."))
            Upnp.OFF -> add(LanLogic.Finding(LanLogic.Level.GOOD, "UPnP desligado: nenhum aparelho abre porta para a internet sozinho."))
        }
    }.sortedByDescending { it.level.ordinal }

    /** Frase de abertura da resposta. */
    fun headline(r: Report, f: List<LanLogic.Finding>): String {
        val out = r.mappings.count { it.enabled }
        val bad = f.count { it.level == LanLogic.Level.BAD }
        val warn = f.count { it.level == LanLogic.Level.WARN }
        val inside = "${r.open.size} porta(s) aberta(s) no roteador"
        val outside = when {
            r.upnp != Upnp.READ -> null
            out == 0 -> "nenhuma aberta para a internet"
            out == 1 -> "1 aberta para a internet"
            else -> "$out abertas para a internet"
        }
        val head = listOfNotNull(inside, outside).joinToString(", ")
        return when {
            bad > 0 -> "🚨 $head. $bad ponto(s) sério(s)."
            warn > 0 -> "⚠️ $head. $warn ponto(s) de atenção."
            else -> "✓ $head. Nada perigoso."
        }
    }

    /** Portas para a internet que apareceram desde a última leitura (para o aviso). */
    fun newKeys(now: List<Mapping>, before: Set<String>?): Set<String> =
        if (before == null) emptySet() else now.filter { it.enabled }.map { it.key }.filter { it !in before }.toSet()
}
