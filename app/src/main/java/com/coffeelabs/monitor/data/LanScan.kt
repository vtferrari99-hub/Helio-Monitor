package com.coffeelabs.monitor.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Varredura da rede Wi-Fi em que o celular está (só ela, só endereços privados, no máximo 254).
 * Como acha os aparelhos, sem precisar de root:
 *  1. "ping" em cada endereço e batida rápida em portas comuns (porta recusada também = aparelho ligado);
 *  2. aparelhos que se anunciam sozinhos (mDNS: TV, Chromecast, impressora, Apple, casa inteligente);
 *  3. UPnP/SSDP (TVs, roteador) — se o roteador responder, o UPnP dele está ligado;
 *  4. o nome que o roteador dá para cada endereço (DNS reverso).
 * Nunca tenta senha, nunca manda nada para fora da rede. Celulares em repouso podem não responder.
 */
object LanScan {

    data class Result(
        val ok: Boolean,
        val reason: String?,
        val ssid: String?,
        val gateway: String?,
        val selfIp: String?,
        val found: List<LanLogic.Found>,
        val gatewayPorts: Set<Int>,
        val upnp: Boolean,
        val tookMs: Long,
    )

    /** Portas que dizem o tipo do aparelho (só para saber se estão abertas). */
    private val kindPorts = listOf(80, 443, 22, 23, 21, 445, 139, 3389, 5900, 554, 631, 9100, 8008, 8009, 62078, 7000, 8080, 5000, 7547)
    /** Batida rápida para achar quem não responde ao ping. */
    private val alivePorts = listOf(80, 443, 62078, 445, 8008)

    private val mdnsTypes = listOf(
        "_googlecast._tcp", "_airplay._tcp", "_raop._tcp", "_ipp._tcp", "_printer._tcp", "_hap._tcp", "_spotify-connect._tcp",
        "_amzn-wplay._tcp", "_companion-link._tcp", "_smb._tcp", "_workstation._tcp", "_rtsp._tcp", "_sonos._tcp", "_androidtvremote2._tcp",
    )

    @Volatile private var running = false
    private val lock = Any()

    /** Rede Wi-Fi atual (mesmo com VPN ligada). */
    private fun wifi(cm: ConnectivityManager): Pair<Network, LinkProperties>? {
        @Suppress("DEPRECATION")
        val net = (listOfNotNull(cm.activeNetwork) + cm.allNetworks).firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: return null
        val lp = cm.getLinkProperties(net) ?: return null
        return net to lp
    }

    fun scan(ctx: Context): Result = synchronized(lock) {
        val started = System.currentTimeMillis()
        fun fail(why: String) = Result(false, why, null, null, null, emptyList(), emptySet(), false, System.currentTimeMillis() - started)
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return fail("não consegui ler a rede")
        val (net, lp) = wifi(cm) ?: return fail("o celular não está num Wi-Fi agora")
        val la = lp.linkAddresses.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress } ?: return fail("esse Wi-Fi não usa endereço de rede de casa")
        val selfIp = la.address.hostAddress ?: return fail("não achei o endereço do celular")
        val gateway = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        val ssid = runCatching { WifiCheck.check(ctx, net).ssid }.getOrNull()
        // rede marcada como da empresa: varre até 1.022 endereços e guarda mais aparelhos
        val profile = runCatching { com.coffeelabs.monitor.guard.LanWatch.profile(ctx, com.coffeelabs.monitor.guard.LanWatch.keyOf(ssid, gateway)) }
            .getOrDefault(NetProfileLogic.Profile.CASA)
        val hosts = LanLogic.hosts(selfIp, la.prefixLength, NetProfileLogic.minPrefix(profile))
        if (hosts.isEmpty()) return fail("essa rede não é uma rede de casa")
        running = true
        try {
            val alive = ConcurrentHashMap.newKeySet<String>()
            val names = ConcurrentHashMap<String, String>()
            val services = ConcurrentHashMap<String, MutableSet<String>>()
            val servers = ConcurrentHashMap<String, String>()
            val pool = Executors.newFixedThreadPool(48)
            fun task(block: () -> Unit) = pool.submit(java.util.concurrent.Callable { block() })
            try {
                // anúncios (mDNS) e UPnP rodam junto com a varredura
                val mdns = task { runCatching { mdns(ctx, alive, names, services) } }
                val ssdp = task { runCatching { ssdp(net, alive, servers) } }

                // 1. ping + batida rápida
                hosts.map { ip ->
                    task {
                        val addr = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return@task
                        if (runCatching { addr.isReachable(450) }.getOrDefault(false)) { alive += ip; return@task }
                        for (p in alivePorts) if (knock(net, ip, p, 160) != null) { alive += ip; return@task }
                    }
                }.forEach { runCatching { it.get(8, TimeUnit.SECONDS) } }
                runCatching { mdns.get(8, TimeUnit.SECONDS) }
                runCatching { ssdp.get(5, TimeUnit.SECONDS) }
                gateway?.let { alive += it }
                alive -= selfIp

                // 2. portas abertas e nome de cada aparelho achado
                val list = alive.filter { LanLogic.isPrivate(it) }.take(if (profile == NetProfileLogic.Profile.EMPRESA) 500 else 200)
                val ports = ConcurrentHashMap<String, MutableSet<Int>>()
                list.flatMap { ip ->
                    kindPorts.map { p -> task { if (knock(net, ip, p, 350) == true) ports.getOrPut(ip) { ConcurrentHashMap.newKeySet<Int>() } += p } }
                }.forEach { runCatching { it.get(6, TimeUnit.SECONDS) } }
                list.map { ip ->
                    task {
                        if (names[ip] == null) runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull()
                            ?.let { LanLogic.cleanName(it, ip) }?.let { names.putIfAbsent(ip, it) }
                    }
                }.forEach { runCatching { it.get(3, TimeUnit.SECONDS) } }

                // 3. aparelhos com página web: lê só o cabeçalho e o título (marca/modelo). Nunca manda senha.
                val titles = ConcurrentHashMap<String, String>()
                list.filter { ip -> ports[ip]?.any { it == 80 || it == 8080 || it == 5000 } == true }.map { ip ->
                    task {
                        val port = ports[ip]!!.first { it == 80 || it == 8080 || it == 5000 }
                        banner(net, ip, port)?.let { titles[ip] = it }
                    }
                }.forEach { runCatching { it.get(4, TimeUnit.SECONDS) } }

                val found = list.map { ip ->
                    LanLogic.Found(
                        ip = ip,
                        name = names[ip],
                        ports = ports[ip].orEmpty().toSet(),
                        services = services[ip].orEmpty().toSet(),
                        server = servers[ip],
                        gateway = ip == gateway,
                        title = titles[ip],
                    )
                } + LanLogic.Found(selfIp, name = null, self = true)
                Result(true, null, ssid, gateway, selfIp, found, gateway?.let { ports[it] }.orEmpty().toSet(), gateway != null && servers.containsKey(gateway), System.currentTimeMillis() - started)
            } finally {
                pool.shutdownNow()
            }
        } finally {
            running = false
        }
    }

    /** true = porta aberta, false = recusada (aparelho ligado), null = sem resposta. Sai pela rede Wi-Fi. */
    private fun knock(net: Network, ip: String, port: Int, timeout: Int): Boolean? = try {
        net.socketFactory.createSocket().use { s -> s.connect(InetSocketAddress(ip, port), timeout); true }
    } catch (e: ConnectException) {
        if (e.message?.contains("refused", true) == true) false else null
    } catch (e: Exception) {
        null
    }

    /** Pede a página inicial do aparelho e guarda só "Servidor" e o título (até 6 KB, 1,2 s). */
    private fun banner(net: Network, ip: String, port: Int): String? = runCatching {
        net.socketFactory.createSocket().use { s ->
            s.connect(InetSocketAddress(ip, port), 600)
            s.soTimeout = 1200
            s.getOutputStream().write("GET / HTTP/1.0\r\nHost: $ip\r\nUser-Agent: Helio\r\nConnection: close\r\n\r\n".toByteArray())
            val buf = ByteArray(6144)
            var n = 0
            val input = s.getInputStream()
            while (n < buf.size) {
                val r = try { input.read(buf, n, buf.size - n) } catch (_: SocketTimeoutException) { -1 }
                if (r <= 0) break
                n += r
            }
            val text = String(buf, 0, n, Charsets.ISO_8859_1)
            val server = Regex("(?im)^server:\\s*(.+)$").find(text)?.groupValues?.get(1)?.trim()
            val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(text)?.groupValues?.get(1)
                ?.replace(Regex("\\s+"), " ")?.trim()
            listOfNotNull(title?.takeIf { it.isNotBlank() && it.length <= 60 }, server?.takeIf { it.isNotBlank() })
                .joinToString(" · ").take(80).ifBlank { null }
        }
    }.getOrNull()

    /** UPnP: pergunta "quem está aí?" e anota quem responde (e o que diz ser). */
    private fun ssdp(net: Network, alive: MutableSet<String>, servers: MutableMap<String, String>) {
        val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n".toByteArray()
        DatagramSocket().use { sock ->
            net.bindSocket(sock)
            sock.soTimeout = 300
            val target = InetSocketAddress("239.255.255.250", 1900)
            repeat(2) { sock.send(DatagramPacket(msg, msg.size, target)) }
            val buf = ByteArray(2048)
            val end = System.currentTimeMillis() + 2600
            while (System.currentTimeMillis() < end) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    val ip = p.address?.hostAddress ?: continue
                    if (!LanLogic.isPrivate(ip)) continue
                    alive += ip
                    val text = String(p.data, 0, p.length)
                    val server = Regex("(?im)^server:\\s*(.+)$").find(text)?.groupValues?.get(1)?.trim()?.take(80)
                    servers.putIfAbsent(ip, server ?: "upnp")
                } catch (_: SocketTimeoutException) {
                }
            }
        }
    }

    /** mDNS: aparelhos que se anunciam (com nome). */
    @Suppress("DEPRECATION")
    private fun mdns(ctx: Context, alive: MutableSet<String>, names: MutableMap<String, String>, services: MutableMap<String, MutableSet<String>>) {
        val nsd = ctx.getSystemService(NsdManager::class.java) ?: return
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
        val mlock = runCatching { wm.createMulticastLock("helio-rede").apply { setReferenceCounted(false); acquire() } }.getOrNull()
        val seen = java.util.Collections.synchronizedList(mutableListOf<NsdServiceInfo>())
        val listeners = mdnsTypes.map { type ->
            object : NsdManager.DiscoveryListener {
                override fun onServiceFound(s: NsdServiceInfo) { if (seen.size < 60) seen += s }
                override fun onServiceLost(s: NsdServiceInfo) {}
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onStartDiscoveryFailed(t: String, e: Int) {}
                override fun onStopDiscoveryFailed(t: String, e: Int) {}
            }.also { l -> runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) } }
        }
        try {
            Thread.sleep(3000)
            listeners.forEach { l -> runCatching { nsd.stopServiceDiscovery(l) } }
            // descobre o endereço de cada anúncio (um por vez, no máximo ~5 s no total)
            val end = System.currentTimeMillis() + 5000
            for (s in seen.toList().distinctBy { it.serviceName + it.serviceType }) {
                if (System.currentTimeMillis() > end) break
                val latch = CountDownLatch(1)
                runCatching {
                    nsd.resolveService(s, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, e: Int) { latch.countDown() }
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val ip = info.host?.takeIf { it is Inet4Address }?.hostAddress
                            if (ip != null && LanLogic.isPrivate(ip)) {
                                alive += ip
                                val type = info.serviceType.trim('.').substringBefore("._tcp").let { "$it._tcp" }
                                services.getOrPut(ip) { java.util.Collections.synchronizedSet(mutableSetOf()) } += type
                                // Chromecast/TV: o nome amigável ("TV da Sala") vem no campo "fn"
                                val friendly = runCatching { info.attributes?.get("fn")?.let { String(it, Charsets.UTF_8) } }.getOrNull()
                                (friendly ?: info.serviceName)?.takeIf { it.isNotBlank() }?.let { n -> LanLogic.cleanName(n, ip)?.let { names[ip] = it } }
                            }
                            latch.countDown()
                        }
                    })
                }.onFailure { latch.countDown() }
                latch.await(1200, TimeUnit.MILLISECONDS)
            }
        } finally {
            runCatching { mlock?.release() }
        }
    }
}
