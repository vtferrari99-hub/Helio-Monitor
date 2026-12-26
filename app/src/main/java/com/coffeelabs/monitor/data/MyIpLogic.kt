package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.LanLogic.Finding
import com.coffeelabs.monitor.data.LanLogic.Level
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.84.0: "Raio-Z do meu IP": o que a internet já enxerga do IP público deste celular, sem atacar nada.
 *  - o IP público (ipify) e se ele é da casa, da operadora (4G/5G, CGNAT) ou da VPN;
 *  - o que o Shodan já viu nele (InternetDB: portas, falhas conhecidas, marcas), da varredura semanal dele;
 *  - a comparação com o roteador (UPnP): porta vista de fora que nenhum aparelho abriu = redirecionamento manual,
 *    DMZ ou acesso remoto do roteador;
 *  - IPv6 público no celular (alcançável direto se o roteador não tiver firewall de IPv6);
 *  - portas novas desde a última conferência.
 * O Hélio não varre o IP: só lê o que já é público. Lógica pura (dá para testar no computador).
 */
object MyIpLogic {

    enum class Via { WIFI, MOBILE, VPN, OTHER }

    /** O que o Shodan já viu no IP. Vazio = nada visto (o InternetDB respondeu 404). */
    data class Seen(val ports: List<Int> = emptyList(), val vulns: List<String> = emptyList(), val tags: List<String> = emptyList(), val hostnames: List<String> = emptyList())

    data class Report(
        val ok: Boolean,
        val reason: String? = null,
        val ip: String? = null,
        /** IPv6 público visto de fora (null = a rede não sai por IPv6). */
        val ip6: String? = null,
        val via: Via = Via.OTHER,
        /** null = não deu para ler o InternetDB agora. */
        val seen: Seen? = null,
        /** IP que o roteador diz receber da operadora (UPnP). null = não disse ou não é Wi-Fi. */
        val routerIp: String? = null,
        /** Portas que os aparelhos abriram para a internet pelo UPnP (null = não deu para ler a lista). */
        val upnpPorts: List<Int>? = null,
        /** IPv6 públicos deste celular na rede atual. */
        val phoneV6: List<String> = emptyList(),
        /** Portas vistas agora que não estavam na última conferência deste IP. */
        val fresh: List<Int> = emptyList(),
    )

    // ---------- endereços ----------

    private val v4Rx = Regex("""^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$""")

    fun isV4(s: String) = v4Rx.matches(s)
    fun isV6(s: String) = ':' in s && s.length in 3..45 && Regex("^[0-9a-fA-F:.]+$").matches(s)

    /** Resposta de texto do ipify ("200.100.50.25"). null = não é um IP. */
    fun parseIp(text: String): String? = text.trim().takeIf { it.length <= 45 && (isV4(it) || isV6(it)) }?.lowercase()

    private fun octets(ip: String) = ip.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }

    /** 100.64.0.0/10: faixa da operadora para IP compartilhado (CGNAT). */
    fun isCgnat(ip: String): Boolean = octets(ip)?.let { it[0] == 100 && it[1] in 64..127 } == true

    /** IPv6 público (2000::/3), não o local (fe80::) nem o privado (fc00::/7). */
    fun isGlobalV6(ip: String): Boolean {
        val first = ip.substringBefore(':').padStart(4, '0').lowercase()
        return isV6(ip) && (first.startsWith("2") || first.startsWith("3"))
    }

    /** "2804:14c:5b80:…" (os primeiros blocos: dá para conferir sem mostrar o aparelho inteiro). */
    fun shortV6(ip: String) = ip.split(':').filter { it.isNotEmpty() }.take(3).joinToString(":") + ":…"

    // ---------- InternetDB ----------

    fun parseDb(json: String): Seen = runCatching {
        val o = JSONObject(json)
        fun ints(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
        fun strs(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        Seen(
            ints("ports").filter { it in 1..65535 }.distinct().sorted(),
            strs("vulns").filter { it.startsWith("CVE-") }.sorted(),
            strs("tags").map { it.take(30) },
            strs("hostnames").map { it.take(80) }.take(5),
        )
    }.getOrDefault(Seen())

    // ---------- portas vistas de fora ----------

    data class Door(val name: String, val level: Level, val why: String)

    private val doors: Map<Int, Door> = mapOf(
        23 to Door("Telnet", Level.BAD, "acesso antigo sem criptografia, o mais atacado por robôs"),
        2323 to Door("Telnet alternativo", Level.BAD, "Telnet em outra porta, alvo de robôs"),
        3389 to Door("área de trabalho remota", Level.BAD, "controle de tela de um computador, alvo de ransomware"),
        5900 to Door("VNC (tela remota)", Level.BAD, "controle de tela, muitas vezes sem senha forte"),
        5555 to Door("ADB (Android)", Level.BAD, "controle total de um aparelho Android"),
        445 to Door("compartilhamento Windows (SMB)", Level.BAD, "pastas do computador; foi a porta do WannaCry"),
        139 to Door("compartilhamento Windows (NetBIOS)", Level.BAD, "pastas do computador"),
        3306 to Door("banco MySQL", Level.BAD, "banco de dados direto na internet"),
        5432 to Door("banco PostgreSQL", Level.BAD, "banco de dados direto na internet"),
        1433 to Door("banco SQL Server", Level.BAD, "banco de dados direto na internet"),
        6379 to Door("banco Redis", Level.BAD, "banco que costuma vir sem senha"),
        27017 to Door("banco MongoDB", Level.BAD, "banco que costuma vir sem senha"),
        9200 to Door("Elasticsearch", Level.BAD, "busca de dados que costuma vir sem senha"),
        11211 to Door("Memcached", Level.BAD, "cache sem senha, usado em ataques de negação"),
        2375 to Door("Docker sem senha", Level.BAD, "controle total do servidor"),
        32764 to Door("porta de fundo de roteador", Level.BAD, "porta escondida de roteadores antigos que dá controle total"),
        37215 to Door("serviço com falha (Huawei)", Level.BAD, "falha antiga usada por robôs de invasão"),
        52869 to Door("UPnP com falha (Realtek)", Level.BAD, "falha usada por robôs de invasão"),
        554 to Door("câmera (RTSP)", Level.WARN, "vídeo de câmera; sem senha forte, qualquer um assiste"),
        37777 to Door("gravador de câmeras (Dahua)", Level.WARN, "DVR/NVR, alvo frequente de invasão"),
        34567 to Door("gravador de câmeras (XMeye)", Level.WARN, "DVR genérico com falhas conhecidas"),
        8000 to Door("câmera ou gravador (Hikvision)", Level.WARN, "câmeras e DVR, alvo frequente"),
        21 to Door("FTP", Level.WARN, "arquivos sem criptografia"),
        22 to Door("SSH", Level.WARN, "acesso técnico; só com chave, nunca senha"),
        80 to Door("página web", Level.WARN, "provavelmente o acesso remoto do roteador ou de uma câmera, sem HTTPS"),
        8080 to Door("página web alternativa", Level.WARN, "acesso remoto do roteador ou de outro aparelho"),
        443 to Door("página segura", Level.WARN, "acesso remoto do roteador ou de outro aparelho"),
        8443 to Door("página segura alternativa", Level.WARN, "acesso remoto do roteador"),
        8291 to Door("Winbox (MikroTik)", Level.WARN, "painel do MikroTik; não devia ficar para a internet"),
        10000 to Door("painel Webmin", Level.WARN, "painel de administração completo"),
        161 to Door("SNMP", Level.WARN, "gerência de rede que conta muito sobre o aparelho"),
        1900 to Door("UPnP", Level.WARN, "UPnP respondendo para a internet (usado em ataques de amplificação)"),
        5000 to Door("UPnP ou página extra", Level.WARN, "serviço do roteador ou de um NAS"),
        7547 to Door("gerência da operadora (TR-069)", Level.WARN, "a operadora mexe no roteador por aqui; já foi usada pelo robô Mirai"),
        4567 to Door("gerência da operadora", Level.WARN, "gerência remota de roteador de operadora"),
        30005 to Door("gerência da operadora", Level.WARN, "gerência remota (TR-069 alternativo)"),
        1723 to Door("VPN PPTP", Level.WARN, "VPN antiga e fraca"),
        1194 to Door("VPN OpenVPN", Level.INFO, "servidor de VPN da casa"),
        51820 to Door("VPN WireGuard", Level.INFO, "servidor de VPN da casa"),
        500 to Door("VPN IPsec", Level.INFO, "VPN (IKE)"),
        4500 to Door("VPN IPsec", Level.INFO, "VPN (IPsec atrás de NAT)"),
    )

    fun door(p: Int): Door = doors[p] ?: Door("porta $p", Level.WARN, "serviço desconhecido aberto para a internet")

    // ---------- o laudo ----------

    /** O IP é da casa (o roteador recebe o mesmo IP)? null = não dá para saber (sem UPnP). */
    fun ownIp(r: Report): Boolean? {
        val rip = r.routerIp ?: return null
        return rip == r.ip
    }

    fun findings(r: Report): List<Finding> = buildList {
        if (!r.ok) return@buildList
        // roteador com IP da rede interna (192.168.x): há outro na frente (o modem da operadora); aí não dá para saber
        val behind = r.routerIp?.let { LanLogic.isPrivate(it) } == true
        val shared = r.via == Via.MOBILE || r.via == Via.VPN || (!behind && r.routerIp?.let { isCgnat(it) || (r.ip != null && it != r.ip) } == true)
        // de quem é o IP
        when (r.via) {
            Via.MOBILE -> add(Finding(Level.INFO, "Este é o IP da operadora (dados móveis): é dividido com muita gente. O que aparece aqui fala da operadora, não de você. Para ver a sua casa, confira no Wi-Fi de casa."))
            Via.VPN -> add(Finding(Level.INFO, "VPN ligada: este é o IP da VPN. Para ver a sua casa, desligue a VPN por um momento ou confira de novo depois."))
            Via.WIFI -> when {
                r.routerIp == null -> add(Finding(Level.INFO, "O roteador não disse qual IP recebe da operadora (UPnP desligado ou fechado): não dá para saber se o IP é só da sua casa."))
                behind -> add(Finding(Level.INFO, "Há outro aparelho na frente do seu roteador (o modem da operadora): o roteador recebe ${r.routerIp}, da rede interna. O IP público pode ser só da sua casa; as portas abertas no modem também contam."))
                shared -> add(Finding(Level.GOOD, "IP compartilhado pela operadora (CGNAT): o roteador recebe ${r.routerIp}, e a internet vê ${r.ip}. Ninguém de fora chega na sua casa por porta aberta no roteador."))
                else -> add(Finding(Level.INFO, "IP só da sua casa: o roteador está direto na internet. Toda porta aberta nele (ou por UPnP) chega em qualquer pessoa."))
            }
            Via.OTHER -> Unit
        }
        val s = r.seen
        if (s == null) add(Finding(Level.INFO, "Não consegui ler agora o que o Shodan viu neste IP. Tente de novo mais tarde."))
        else if (s.ports.isEmpty() && s.vulns.isEmpty()) add(Finding(Level.GOOD, "O Shodan não viu nada aberto neste IP na última varredura dele."))
        else {
            s.ports.forEach { p ->
                val d = door(p)
                val tag = if (p in r.fresh) " (nova)" else ""
                // IP da operadora: nada disso é da sua casa
                val lvl = if (shared) Level.INFO else if (p in r.fresh && d.level == Level.INFO) Level.WARN else d.level
                add(Finding(lvl, "$p · ${d.name}$tag: ${d.why}" + if (shared) " (no IP compartilhado, não na sua casa)." else "."))
            }
            if (s.vulns.isNotEmpty()) add(Finding(if (shared) Level.INFO else Level.BAD,
                "${s.vulns.size} falha(s) conhecida(s) no que responde neste IP: ${s.vulns.take(4).joinToString(", ")}${if (s.vulns.size > 4) " e mais ${s.vulns.size - 4}" else ""}. " +
                    if (shared) "É do equipamento da operadora ou da VPN." else "Atualize o roteador e o aparelho que responde nessa porta."))
        }
        s?.tags?.firstOrNull { it.equals("compromised", true) || it.equals("malware", true) }?.let {
            add(Finding(if (shared) Level.WARN else Level.BAD, "O Shodan marcou este IP como comprometido ($it)." +
                if (shared) " Pode ser outro cliente da operadora ou da VPN." else " Algum aparelho da casa pode estar infectado: diga \"quem está no meu wi-fi?\" e confira cada um."))
        }
        // comparação com o roteador (só faz sentido com IP só da casa)
        if (!shared && !behind && r.via == Via.WIFI && s != null && r.upnpPorts != null) {
            s.ports.filter { it !in r.upnpPorts }.takeIf { it.isNotEmpty() }?.let { l ->
                add(Finding(Level.WARN, "Vista de fora e não aberta por UPnP: ${l.joinToString(", ")}. Foi aberta à mão na página do roteador (redirecionamento ou DMZ) ou é o acesso remoto dele. Se ninguém da casa usa, feche."))
            }
            r.upnpPorts.filter { it !in s.ports }.takeIf { it.isNotEmpty() }?.let { l ->
                add(Finding(Level.INFO, "Aberta por UPnP e ainda não vista pelo Shodan: ${l.joinToString(", ")} (a varredura dele é semanal). Diga \"portas do roteador\" para ver quem abriu."))
            }
        }
        // IPv6
        r.phoneV6.firstOrNull()?.let { v6 ->
            add(Finding(Level.INFO, "Este celular tem IPv6 público (${shortV6(v6)}): com IPv6, cada aparelho tem endereço próprio na internet. Confira se o \"firewall IPv6\" do roteador está ligado (o normal é bloquear quem chega de fora)."))
        }
        s?.hostnames?.firstOrNull()?.let { add(Finding(Level.INFO, "Nome do IP: $it.")) }
    }.sortedByDescending { it.level.ordinal }

    fun headline(r: Report, f: List<Finding>): String {
        if (!r.ok) return r.reason ?: "Não consegui ver o seu IP agora."
        val bad = f.count { it.level == Level.BAD }
        val warn = f.count { it.level == Level.WARN }
        val where = when (r.via) { Via.WIFI -> "no Wi-Fi"; Via.MOBILE -> "nos dados móveis"; Via.VPN -> "pela VPN"; Via.OTHER -> "" }
        val ip = listOfNotNull(r.ip, r.ip6?.let { shortV6(it) }).joinToString(" e ")
        val open = r.seen?.ports?.size ?: 0
        val seen = when {
            r.seen == null -> "não consegui ler o Shodan agora"
            open == 0 -> "nada aberto visto de fora"
            else -> "$open porta(s) vista(s) de fora"
        }
        val head = "Seu IP público $where: $ip. $seen.".replace("  ", " ")
        return when {
            bad > 0 -> "🚨 $head $bad ponto(s) sério(s)."
            warn > 0 -> "⚠️ $head $warn ponto(s) de atenção."
            else -> "✓ $head"
        }
    }

    /** Portas vistas agora que não estavam na última conferência do mesmo IP (primeira vez = nenhuma nova). */
    fun fresh(now: List<Int>, before: List<Int>?): List<Int> = if (before == null) emptyList() else now.filter { it !in before }

    // ---------- guardar a última conferência (só o IP e as portas) ----------

    fun toJson(ip: String, ports: List<Int>): String = JSONObject().put("ip", ip).put("ports", JSONArray(ports)).toString()

    fun fromJson(s: String?, ip: String): List<Int>? = runCatching {
        val o = JSONObject(s!!)
        if (o.getString("ip") != ip) return null
        o.getJSONArray("ports").let { a -> (0 until a.length()).map { a.getInt(it) } }
    }.getOrNull()
}
