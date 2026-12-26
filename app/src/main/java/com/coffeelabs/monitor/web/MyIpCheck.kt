package com.coffeelabs.monitor.web

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.coffeelabs.monitor.data.MyIpLogic
import java.net.Inet6Address

/**
 * 1.84.0: "Raio-Z do meu IP". Pelo portão de internet (conector "IP público", nasce desligado):
 *  1. o ipify devolve o IP público (IPv4 e, se a rede tiver, IPv6);
 *  2. o InternetDB do Shodan diz o que ele já viu nesse IP (404 = nada visto).
 * No Wi-Fi, o roteador conta (UPnP, só leitura) que IP recebe e que portas os aparelhos abriram.
 * Nada é varrido: o Hélio não bate em porta nenhuma do IP. Guarda só o IP e as portas da última vez.
 */
object MyIpCheck {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_myip", Context.MODE_PRIVATE)

    private fun via(ctx: Context): MyIpLogic.Via {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return MyIpLogic.Via.OTHER
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return MyIpLogic.Via.OTHER
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> MyIpLogic.Via.VPN
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> MyIpLogic.Via.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> MyIpLogic.Via.MOBILE
            else -> MyIpLogic.Via.OTHER
        }
    }

    /** IPv6 públicos deste celular na rede atual (lido do Android, nada sai). */
    private fun phoneV6(ctx: Context): List<String> = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        cm.getLinkProperties(cm.activeNetwork)?.linkAddresses.orEmpty()
            .mapNotNull { (it.address as? Inet6Address)?.hostAddress?.substringBefore('%') }
            .filter { MyIpLogic.isGlobalV6(it) }.distinct()
    }.getOrDefault(emptyList())

    fun check(ctx: Context): MyIpLogic.Report {
        NetGate.init(ctx)
        if (NetGate.offline()) return MyIpLogic.Report(false, "O modo offline do Hélio está ligado: não falo com a internet agora.")
        if (!NetGate.enabled(NetGate.Conn.IP_PUBLICO)) return MyIpLogic.Report(false,
            "Para ver o que a internet enxerga do seu IP, ligue o conector \"IP público\" (pede a digital). Só o seu IP sai do celular, para o ipify e para o InternetDB do Shodan.")
        val via = via(ctx)
        val v4 = runCatching { MyIpLogic.parseIp(NetGate.fetch(NetGate.Conn.IP_PUBLICO, "https://api.ipify.org", "text/plain")) }.getOrNull()?.takeIf { MyIpLogic.isV4(it) }
        val v6 = runCatching { MyIpLogic.parseIp(NetGate.fetch(NetGate.Conn.IP_PUBLICO, "https://api64.ipify.org", "text/plain")) }.getOrNull()?.takeIf { MyIpLogic.isV6(it) }
        if (v4 == null && v6 == null) return MyIpLogic.Report(false, "Não consegui descobrir o seu IP agora (o ipify não respondeu). Tente de novo em instantes.")
        val ip = v4 ?: v6!!
        // InternetDB: 404 = o Shodan não viu nada neste IP
        val seen = if (v4 == null) null else runCatching {
            MyIpLogic.parseDb(NetGate.fetch(NetGate.Conn.IP_PUBLICO, "https://internetdb.shodan.io/$v4"))
        }.getOrElse { e -> if (e.message?.contains("404") == true) MyIpLogic.Seen() else null }
        // no Wi-Fi: o roteador conta o IP que recebe e as portas abertas por UPnP (só leitura, sem bater em porta)
        val router = if (via == MyIpLogic.Via.WIFI) runCatching { com.coffeelabs.monitor.data.RouterPorts.check(ctx, null, ports = false) }.getOrNull()?.takeIf { it.ok } else null
        val upnp = router?.takeIf { it.upnp == com.coffeelabs.monitor.data.RouterPortsLogic.Upnp.READ }?.mappings?.filter { it.enabled }?.map { it.externalPort }?.distinct()
        val before = MyIpLogic.fromJson(prefs(ctx).getString("last", null), ip)
        val fresh = seen?.let { MyIpLogic.fresh(it.ports, before) }.orEmpty()
        seen?.let { prefs(ctx).edit().putString("last", MyIpLogic.toJson(ip, it.ports)).apply() }
        return MyIpLogic.Report(
            ok = true, ip = ip, ip6 = v6?.takeIf { v4 != null }, via = via, seen = seen,
            routerIp = router?.externalIp, upnpPorts = upnp, phoneV6 = phoneV6(ctx), fresh = fresh,
        )
    }
}
