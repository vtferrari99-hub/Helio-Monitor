package com.coffeelabs.monitor.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import org.json.JSONObject

/**
 * Varredura de segurança do Wi-Fi conectado:
 * senha da rede (aberta / WEP / WPA2 / WPA3), internet confirmada, página de login,
 * proxy escondido, DNS privado, VPN, sinal/faixa/velocidade, rede clonada
 * (mesmo nome, mas sem senha ou de outro roteador) e DNS trocado em relação à última vez nesta rede.
 */
object WifiCheck {

    enum class Level { SAFE, CAUTION, DANGER }

    data class Report(
        val connected: Boolean,
        val ssid: String?,
        val security: String,
        val open: Boolean,
        val validated: Boolean,
        val captive: Boolean,
        val proxy: String?,
        val privateDns: String?,
        val vpn: Boolean,
        val dns: List<String>,
        val gateway: String?,
        val signal: String,
        val band: String,
        val speed: String,
        val risks: List<String>,
        val goods: List<String>,
        val level: Level,
        val key: String,
        /** 1.68.0: ponto de acesso (null quando o Android escondeu) e força da senha (-1 = não sei), para a rede confiável. */
        val bssid: String? = null,
        val strength: Int = -1,
        /** 1.75.0: os pontos (aparelhos) que espalham o nome desta rede: malha como a do Deco. Null = não deu para ouvir. */
        val mesh: MeshView? = null,
    )

    /**
     * 1.75.0: ouve os rádios ao redor (o mesmo que o radar de redes; nada sai do celular) e junta os desta rede em pontos.
     * [fresh] = pede uma varredura nova e espera ~2,5 s (só quando você pergunta; o Android limita a 4 a cada 2 min).
     */
    @Suppress("DEPRECATION")
    private fun hear(ctx: Context, wm: WifiManager, fresh: Boolean): List<MeshAp> {
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()
        if (fresh && android.os.Looper.myLooper() != android.os.Looper.getMainLooper() && runCatching { wm.startScan() }.getOrDefault(false)) {
            try { Thread.sleep(2_500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        return runCatching { wm.scanResults }.getOrNull().orEmpty().map { s ->
            var k = false; var v = false; var r = false; var m = false
            if (Build.VERSION.SDK_INT >= 30) runCatching {
                val ids = s.informationElements.map { it.id }
                k = MeshLogic.hasK(ids); r = MeshLogic.hasR(ids)
                fun raw(e: android.net.wifi.ScanResult.InformationElement): ByteArray = e.bytes.duplicate().let { b -> ByteArray(b.remaining()).also { b.get(it) } }
                v = MeshLogic.hasV(s.informationElements.firstOrNull { it.id == 127 }?.let { raw(it) })
                m = s.informationElements.any { it.id == 221 && MeshLogic.isEasyMesh(raw(it)) }
            }
            MeshAp(s.BSSID.orEmpty(), s.SSID.orEmpty().trim('"'), s.capabilities.orEmpty(), s.level, s.frequency, k, v, r, m)
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_wifi", Context.MODE_PRIVATE)

    /** Força da senha (para comparar com a rede "de sempre"). 0 = aberta. */
    internal fun strength(sec: Int): Int = when (sec) {
        -1 -> -1
        0 -> 0 // aberta
        1 -> 1 // WEP
        6 -> 1 // aberta "melhorada" (OWE)
        2, 7 -> 2 // WPA2 / WAPI
        4, 3, 5, 8, 9, 13 -> 3 // WPA3 / empresarial
        else -> 2
    }

    private fun secName(sec: Int): String = when (sec) {
        0 -> "aberta (sem senha)"
        1 -> "WEP (antiga, quebrável)"
        2 -> "WPA2 (com senha)"
        3 -> "WPA2 empresarial"
        4 -> "WPA3 (com senha, a mais forte)"
        5, 9 -> "WPA3 empresarial"
        6 -> "aberta com criptografia (OWE)"
        7, 8 -> "WAPI"
        11, 12 -> "Passpoint"
        else -> "não identificada"
    }

    /** Nome do Wi-Fi, ou null quando o Android escondeu ("<unknown ssid>"). */
    private fun validSsid(raw: String?): String? =
        raw?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" && it != WifiManager.UNKNOWN_SSID.trim('"') }

    /**
     * Android 12+: pede ao sistema o WifiInfo COM os dados de localização (nome do Wi-Fi), pelo caminho oficial
     * (NetworkCallback com FLAG_INCLUDE_LOCATION_INFO). Só funciona com a permissão de localização precisa.
     * Espera no máximo 1,5 s e nunca roda na thread da tela (lá devolve null).
     */
    private fun withLocation(cm: ConnectivityManager, net: Network?): WifiInfo? {
        if (Build.VERSION.SDK_INT < 31 || android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return null
        val latch = java.util.concurrent.CountDownLatch(1)
        var got: WifiInfo? = null
        val thread = android.os.HandlerThread("helio-wifi-nome").apply { start() }
        val cb = object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
                if (net != null && n != net) return
                (c.transportInfo as? WifiInfo)?.let { got = it; latch.countDown() }
            }
        }
        return try {
            val req = android.net.NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            cm.registerNetworkCallback(req, cb, android.os.Handler(thread.looper))
            latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
            got
        } catch (e: Exception) {
            null
        } finally {
            runCatching { cm.unregisterNetworkCallback(cb) }
            thread.quitSafely()
        }
    }

    /**
     * Por que o nome do Wi-Fi não aparece, em palavras: falta a localização precisa, a localização do celular está desligada,
     * ou null (as duas coisas estão certas).
     */
    fun nameBlocker(ctx: Context): String? {
        val fine = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!fine) return "o Hélio está só com a localização aproximada; o nome do Wi-Fi precisa da localização precisa"
        val lm = ctx.getSystemService(android.location.LocationManager::class.java)
        val on = runCatching { if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else true }.getOrDefault(true)
        if (!on) return "a localização do celular está desligada"
        return null
    }

    @Suppress("DEPRECATION")
    fun check(ctx: Context, network: Network? = null, fresh: Boolean = false): Report {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val net = network ?: cm.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val lp = net?.let { cm.getLinkProperties(it) }
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
        // No Android 12+ o WifiInfo que vem do getNetworkCapabilities sempre esconde o nome do Wi-Fi, mesmo com a localização
        // liberada: o nome só vem num "callback com localização". Por isso tenta as fontes em ordem e fica com a que trouxer o nome.
        val fromCaps = if (Build.VERSION.SDK_INT >= 31) caps?.transportInfo as? WifiInfo else null
        val legacy = runCatching { wm.connectionInfo }.getOrNull()
        val candidates = listOfNotNull(fromCaps, legacy)
        val info: WifiInfo? = candidates.firstOrNull { validSsid(it.ssid) != null }
            ?: (if (isWifi) withLocation(cm, net) else null)?.takeIf { validSsid(it.ssid) != null }
            ?: candidates.firstOrNull()

        val ssid = validSsid(info?.ssid)
        val bssid = info?.bssid?.takeIf { it != "02:00:00:00:00:00" }
        val sec = if (Build.VERSION.SDK_INT >= 31) info?.currentSecurityType ?: -1 else -1
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val captive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true
        // 1.67.0: só a VPN de outro app conta. A do firewall do Hélio é local: não esconde os sites da rede.
        val vpn = com.coffeelabs.monitor.guard.ConnWatch.foreignVpn(ctx)
        val proxy = lp?.httpProxy?.let { p -> p.host?.takeIf { it.isNotBlank() }?.let { "$it:${p.port}" } ?: p.pacFileUrl?.toString()?.takeIf { it != "null" && it.isNotBlank() } }
        val privateDns = if (lp?.isPrivateDnsActive == true) (lp.privateDnsServerName ?: "automático") else null
        // IPv4 primeiro (curto e é o que aparece na página do roteador); IPv6 só se não tiver
        val dns = lp?.dnsServers.orEmpty().sortedBy { it !is java.net.Inet4Address }.mapNotNull { it.hostAddress?.substringBefore('%') }.take(2)
        // todos os DNS IPv4 que a rede entregou: é com eles que a guarda percebe uma troca
        val dns4 = GuardLogic.ipv4(lp?.dnsServers.orEmpty().mapNotNull { it.hostAddress })
        val gateway = lp?.routes.orEmpty().filter { it.isDefaultRoute && it.gateway != null }
            .sortedBy { it.gateway !is java.net.Inet4Address }.firstOrNull()?.gateway?.hostAddress?.substringBefore('%')
        val rssi = info?.rssi ?: -127
        val signal = when {
            rssi >= -55 -> "ótimo"
            rssi >= -67 -> "bom"
            rssi >= -75 -> "fraco"
            rssi > -127 -> "muito fraco"
            else -> "—"
        }
        val freq = info?.frequency ?: 0
        val band = when { freq >= 5925 -> "6 GHz"; freq >= 4900 -> "5 GHz"; freq > 0 -> "2,4 GHz"; else -> "—" }
        val speed = info?.linkSpeed?.takeIf { it > 0 }?.let { "$it Mbps" } ?: "—"

        val risks = mutableListOf<String>()
        val goods = mutableListOf<String>()
        var level = Level.SAFE
        fun bump(l: Level) { if (l.ordinal > level.ordinal) level = l }

        if (!isWifi) return Report(false, null, "—", false, validated, false, null, privateDns, vpn, dns, gateway, "—", "—", "—", emptyList(), emptyList(), Level.SAFE, "none")

        when (strength(sec)) {
            0 -> { risks += "Rede sem senha: qualquer pessoa por perto pode ver o que não estiver criptografado"; bump(if (vpn) Level.CAUTION else Level.DANGER) }
            1 -> { risks += if (sec == 1) "Senha WEP: é antiga e quebrada em minutos" else "Rede aberta com criptografia básica (OWE)"; bump(if (sec == 1) Level.DANGER else Level.CAUTION) }
            2 -> goods += "Senha WPA2"
            3 -> goods += "Senha WPA3 (a mais forte)"
        }
        if (proxy != null) { risks += "O tráfego passa por um proxy ($proxy). Se não foi você que configurou, desconecte"; bump(Level.DANGER) }
        if (captive) { risks += "Rede com página de login (hotel, aeroporto). Não digite senhas pessoais nela"; bump(Level.CAUTION) }
        else if (!validated) { risks += "Não confirmou acesso à internet: pode ser rede falsa ou com problema"; bump(Level.CAUTION) } else goods += "Internet confirmada"
        if (privateDns != null) goods += "DNS privado ativo" else if (strength(sec) <= 1 && !vpn) risks += "Sem DNS privado nem VPN: os sites que você abre ficam visíveis na rede"
        if (vpn) goods += "VPN ligada"

        // rede "de sempre": mesmo nome, mas mais fraca ou de outro roteador = possível clone
        if (ssid != null) {
            val p = prefs(ctx)
            val old = p.getString("net:$ssid", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (old != null) {
                val oldStrength = old.optInt("s", -1)
                val oldGw = old.optString("gw")
                val oldBss = old.optString("b").split(',').filter { it.isNotBlank() }.toSet()
                if (oldStrength > 0 && strength(sec) in 0 until oldStrength) {
                    risks += "\"$ssid\" sempre teve senha mais forte e agora está mais fraca: pode ser uma rede clonada"; bump(Level.DANGER)
                } else if (bssid != null && bssid !in oldBss && gateway != null && oldGw.isNotBlank() && gateway != oldGw) {
                    risks += "\"$ssid\" veio de outro roteador e outro endereço: confira se é mesmo a sua rede"; bump(Level.CAUTION)
                }
                // DNS: quem controla o DNS decide para onde os sites levam. Se os desta rede mudaram todos de uma vez,
                // avisa (e continua avisando por 24 h, para a conferência seguinte não esconder a troca).
                val oldDns = old.optString("d").split(',').filter { it.isNotBlank() }
                val now = System.currentTimeMillis()
                val changedNow = GuardLogic.dnsChanged(oldDns, dns4)
                val changedAt = if (changedNow) now else old.optLong("dc", 0L)
                val before = if (changedNow) oldDns else old.optString("dp").split(',').filter { it.isNotBlank() }
                if (privateDns == null && before.isNotEmpty() && dns4.isNotEmpty() && now - changedAt < GuardLogic.DNS_NOTE_MS) {
                    risks += "O DNS de \"$ssid\" mudou (era ${before.joinToString(" e ")}, agora ${dns4.joinToString(" e ")}): confira no roteador se foi você. DNS trocado pode levar a sites falsos"
                    bump(Level.CAUTION)
                }
                val bss = (oldBss + listOfNotNull(bssid)).toList().takeLast(8).joinToString(",")
                p.edit().putString(
                    "net:$ssid",
                    JSONObject().put("s", maxOf(oldStrength, strength(sec))).put("gw", gateway ?: oldGw).put("b", bss)
                        .put("d", (if (dns4.isNotEmpty()) dns4 else oldDns).joinToString(",")).put("dc", changedAt).put("dp", before.joinToString(",")).toString(),
                ).apply()
            } else {
                p.edit().putString("net:$ssid", JSONObject().put("s", strength(sec)).put("gw", gateway ?: "").put("b", bssid ?: "").put("d", dns4.joinToString(",")).toString()).apply()
            }
        }
        // 1.75.0: malha (os pontos que espalham este nome) e quem destoa dela
        val mesh = if (ssid == null) null else runCatching {
            val p = prefs(ctx)
            val known = p.getStringSet("mesh:$ssid", emptySet()).orEmpty()
            MeshLogic.view(ssid, hear(ctx, wm, fresh), bssid, known)?.also { v ->
                MeshLogic.risks(v).forEach { (text, danger) -> risks += text; bump(if (danger) Level.DANGER else Level.CAUTION) }
                if (v.mesh) goods += "Rede em malha com ${v.nodes.size} pontos"
                // só aprende os pontos quando a malha está limpa (um clone não vira "conhecido")
                if (fresh && v.weaker.isEmpty() && v.odd.isEmpty()) p.edit().putStringSet("mesh:$ssid", MeshLogic.remember(known, v)).apply()
            }
        }.getOrNull()
        val key = "${ssid ?: "?"}|${bssid ?: gateway ?: "?"}"
        return Report(true, ssid, secName(sec), strength(sec) <= 1, validated, captive, proxy, privateDns, vpn, dns, gateway, signal, band, speed, risks, goods, level, key, bssid, strength(sec), mesh)
    }
}
