package com.coffeelabs.monitor.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * "portas do roteador": bate nas portas do roteador (de dentro de casa) e lê, pelo UPnP, quais portas os aparelhos
 * da casa abriram para a internet. Só leitura e só na rede de casa: nunca tenta senha, nunca abre nem fecha porta,
 * e só conversa com o endereço do próprio roteador (um aparelho estranho não consegue se passar por ele).
 */
object RouterPorts {
    private const val MAX_MAPPINGS = 64
    private const val MAX_BODY = 64 * 1024

    private val lock = Any()

    /** Rede Wi-Fi atual (mesmo com VPN ligada) e o endereço do roteador. */
    private fun wifi(ctx: Context): Pair<Network, String>? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        val net = (listOfNotNull(cm.activeNetwork) + cm.allNetworks).firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: return null
        val gw = cm.getLinkProperties(net)?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress ?: return null
        return if (LanLogic.isPrivate(gw)) net to gw else null
    }

    /**
     * Lê tudo. [ports] = bater nas portas (false = só a lista do UPnP, para o aviso em segundo plano).
     * [before] = portas para a internet da leitura anterior (null = primeira vez: nada é "novo").
     */
    fun check(ctx: Context, before: Set<String>?, ports: Boolean = true): RouterPortsLogic.Report = synchronized(lock) {
        val started = System.currentTimeMillis()
        val (net, gw) = wifi(ctx) ?: return RouterPortsLogic.Report(false, "o celular não está num Wi-Fi de casa agora")
        val open = if (ports) knockAll(net, gw) else emptyList()
        val u = runCatching { upnp(net, gw) }.getOrDefault(Upnp(RouterPortsLogic.Upnp.OFF, emptyList(), null))
        // quem ele diz que é: descrição UPnP + página de administração (só a primeira página, sem login)
        val page = runCatching { page(net, gw, open) }.getOrNull()
        val id = (u.id ?: RouterFileLogic.RouterId()).copy(server = page?.first, title = page?.second).takeIf { !it.empty || !it.udn.isNullOrBlank() }
        RouterPortsLogic.Report(
            ok = true, gateway = gw, open = open, upnp = u.state, mappings = u.maps,
            fresh = RouterPortsLogic.newKeys(u.maps, before), tookMs = System.currentTimeMillis() - started, id = id,
            externalIp = u.external,
        )
    }

    /**
     * Rede de visitantes: o roteador da rede interna responde daqui? (bate em 4 portas comuns, meio segundo cada)
     * true = alcançou (visitantes chegam na rede interna); false = não respondeu; null = não estou num Wi-Fi.
     */
    fun reach(ctx: Context, ip: String): Boolean? {
        if (!LanLogic.isPrivate(ip)) return null
        val (net, _) = wifi(ctx) ?: return null
        return listOf(80, 443, 22, 53).any { knock(net, ip, it, 600) }
    }

    /** Bate em cada porta da lista (meio segundo cada, em paralelo) e fecha na hora. */
    private fun knockAll(net: Network, ip: String): List<Int> {
        val open = ConcurrentHashMap.newKeySet<Int>()
        val pool = Executors.newFixedThreadPool(24)
        try {
            RouterPortsLogic.PORTS.map { p ->
                pool.submit(java.util.concurrent.Callable { if (knock(net, ip, p, 500)) open += p })
            }.forEach { runCatching { it.get(4, TimeUnit.SECONDS) } }
        } finally {
            pool.shutdownNow()
        }
        return open.sorted()
    }

    private fun knock(net: Network, ip: String, port: Int, timeout: Int): Boolean = try {
        net.socketFactory.createSocket().use { s -> s.connect(InetSocketAddress(ip, port), timeout); true }
    } catch (_: ConnectException) {
        false
    } catch (_: Exception) {
        false
    }

    private class Upnp(val state: RouterPortsLogic.Upnp, val maps: List<RouterPortsLogic.Mapping>, val id: RouterFileLogic.RouterId?, val external: String? = null)

    /** UPnP: lê quem o roteador diz que é, acha o serviço de portas e lê a lista, uma por uma. */
    private fun upnp(net: Network, gw: String): Upnp {
        val (locations, gwAnswered) = ssdp(net, gw)
        val trusted = locations.filter { RouterPortsLogic.trusted(it, gw) }
        if (trusted.isEmpty()) return Upnp(if (gwAnswered) RouterPortsLogic.Upnp.NO_LIST else RouterPortsLogic.Upnp.OFF, emptyList(), null)
        var id: RouterFileLogic.RouterId? = null
        var ctrlFound: Pair<String, String>? = null
        for (loc in trusted.take(4)) {
            val desc = http(net, loc, null, null) ?: continue
            if (id == null) id = RouterFileLogic.fromDescription(desc)
            ctrlFound = RouterPortsLogic.controlUrl(desc, loc)?.takeIf { RouterPortsLogic.trusted(it.first, gw) }
            if (ctrlFound != null) break
        }
        val (ctrl, service) = ctrlFound ?: return Upnp(RouterPortsLogic.Upnp.NO_LIST, emptyList(), id)
        // 1.84.0: o IP que o roteador recebe da operadora (para saber se o IP público é só da casa)
        val external = runCatching { http(net, ctrl, RouterPortsLogic.soapExternal(service), "\"$service#GetExternalIPAddress\"")?.let(RouterPortsLogic::parseExternal) }.getOrNull()
        val out = ArrayList<RouterPortsLogic.Mapping>()
        for (i in 0 until MAX_MAPPINGS) {
            val body = http(net, ctrl, RouterPortsLogic.soapGet(i, service), "\"$service#GetGenericPortMappingEntry\"") ?: break
            val m = RouterPortsLogic.parseMapping(body)
            if (m == null) {
                if (i == 0 && RouterPortsLogic.refused(body)) return Upnp(RouterPortsLogic.Upnp.REFUSED, emptyList(), id, external)
                break
            }
            out += m
        }
        return Upnp(RouterPortsLogic.Upnp.READ, out.distinctBy { it.key }, id, external)
    }

    /** Primeira página do roteador (sem login): programa (Server) e título. Tenta 80 e 8080. */
    private fun page(net: Network, gw: String, open: List<Int>): Pair<String?, String?>? {
        val ports = (listOf(80, 8080).filter { open.isEmpty() || it in open }).ifEmpty { return null }
        for (p in ports) {
            val raw = httpRaw(net, "http://$gw:$p/", null, null) ?: continue
            val r = RouterFileLogic.fromPage(raw.first, raw.second)
            if (r.first != null || r.second != null) return r
        }
        return null
    }

    /** Pergunta "quem guarda as portas da internet?" e junta as respostas (só endereços da casa). */
    private fun ssdp(net: Network, gw: String): Pair<List<String>, Boolean> {
        val locs = LinkedHashSet<String>()
        var gwAnswered = false
        DatagramSocket().use { sock ->
            net.bindSocket(sock)
            sock.soTimeout = 300
            val target = InetSocketAddress("239.255.255.250", 1900)
            (RouterPortsLogic.WAN_SERVICES + "urn:schemas-upnp-org:device:InternetGatewayDevice:1" + "upnp:rootdevice").forEach { st ->
                val msg = RouterPortsLogic.search(st)
                repeat(2) { runCatching { sock.send(DatagramPacket(msg, msg.size, target)) } }
            }
            val buf = ByteArray(2048)
            val end = System.currentTimeMillis() + 2500
            while (System.currentTimeMillis() < end) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    val ip = p.address?.hostAddress ?: continue
                    if (ip != gw) continue
                    gwAnswered = true
                    RouterPortsLogic.location(String(p.data, 0, p.length))?.let { locs += it }
                } catch (_: SocketTimeoutException) {
                }
            }
        }
        return locs.toList() to gwAnswered
    }

    /** HTTP mínimo pela rede Wi-Fi (GET, ou POST com SOAP). Devolve o corpo (até 64 KB) ou null. */
    private fun http(net: Network, url: String, soap: String?, action: String?): String? = httpRaw(net, url, soap, action)?.second

    /** Igual a [http], devolvendo (cabeçalhos, corpo). */
    private fun httpRaw(net: Network, url: String, soap: String?, action: String?): Pair<String, String>? = runCatching {
        val (host, port, path) = RouterPortsLogic.splitUrl(url) ?: return null
        net.socketFactory.createSocket().use { s ->
            s.connect(InetSocketAddress(host, port), 1500)
            s.soTimeout = 2500
            val body = soap?.toByteArray(Charsets.UTF_8)
            val head = buildString {
                append(if (body != null) "POST " else "GET ").append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(host).append(':').append(port).append("\r\n")
                append("User-Agent: Helio\r\nConnection: close\r\n")
                if (body != null) {
                    append("Content-Type: text/xml; charset=\"utf-8\"\r\n")
                    append("SOAPAction: ").append(action).append("\r\n")
                    append("Content-Length: ").append(body.size).append("\r\n")
                }
                append("\r\n")
            }
            val o = s.getOutputStream()
            o.write(head.toByteArray(Charsets.ISO_8859_1))
            body?.let { o.write(it) }
            o.flush()
            val buf = java.io.ByteArrayOutputStream()
            val input = s.getInputStream()
            val chunk = ByteArray(4096)
            while (buf.size() < MAX_BODY) {
                val r = try { input.read(chunk) } catch (_: SocketTimeoutException) { -1 }
                if (r <= 0) break
                buf.write(chunk, 0, r)
            }
            // byte a byte (ISO-8859-1) para o "chunked" contar certo; o corpo volta para UTF-8 no fim
            val text = buf.toString("ISO-8859-1")
            val split = text.indexOf("\r\n\r\n").takeIf { it >= 0 } ?: return null
            val headers = text.substring(0, split)
            val rest = text.substring(split + 4)
            val raw = if (Regex("(?im)^transfer-encoding:\\s*chunked").containsMatchIn(headers)) dechunk(rest) else rest
            headers to String(raw.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
        }
    }.getOrNull()

    /** Junta um corpo "chunked" (tamanho em hexa + pedaço, até o 0). */
    private fun dechunk(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val eol = s.indexOf("\r\n", i).takeIf { it >= 0 } ?: break
            val size = s.substring(i, eol).substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) break
            val start = eol + 2
            val stop = (start + size).coerceAtMost(s.length)
            out.append(s, start, stop)
            i = stop + 2
        }
        return out.toString()
    }
}
