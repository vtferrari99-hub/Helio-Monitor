package com.coffeelabs.monitor.data

/**
 * Rede confiável (1.68.0): os apps que você escolher (bancos, por exemplo) só usam a internet no Wi-Fi que você marcou
 * como confiável (o de casa) ou nos dados móveis da operadora. Em qualquer outro Wi-Fi ficam sem internet.
 * Tudo aqui é conta pura, sem Android: quem lê a rede é o [com.coffeelabs.monitor.guard.HelioFirewall].
 */
object TrustLogic {
    /** Por onde a internet sai agora (sem contar VPN). */
    enum class Kind { WIFI, CELL, NONE }

    enum class Level(val label: String) {
        CONFIAVEL("Wi-Fi confiável"),
        DADOS("dados móveis"),
        ESTRANHA("Wi-Fi não confiável"),
        SEM_REDE("sem rede"),
    }

    /** Um Wi-Fi que você marcou como confiável: o nome, os pontos de acesso (o Deco tem vários) e a força da senha. */
    data class Spot(val ssid: String, val bssids: Set<String>, val strength: Int)

    /** A rede de agora. [strength]: -1 = não sei, 0 = aberta, 1 = fraca (WEP), 2 = WPA2, 3 = WPA3 / empresarial. */
    data class Now(val kind: Kind, val ssid: String? = null, val bssid: String? = null, val strength: Int = -1)

    /** [clone] = 1.86.0: o motivo é um possível Wi-Fi clone (ponto de acesso desconhecido ou senha mais fraca com o nome de um confiável). */
    data class Verdict(val level: Level, val why: String, val clone: Boolean = false)

    /** O que a conversa mostra: a rede de agora, o veredito, os Wi-Fi confiáveis, a liberação, o DNS e se está cortando. */
    data class View(
        val now: Now,
        val verdict: Verdict,
        val spots: List<Spot>,
        val releaseLeftMs: Long,
        val dns: Dns?,
        val cutting: Boolean,
        /** O portão está de pé (só com ele a rede é vigiada e o corte vale). */
        val watching: Boolean,
    )

    const val MAX_BSSIDS = 16
    const val RELEASE_MS = 30 * 60_000L

    /** O Android esconde o ponto de acesso como 02:00:00:00:00:00 quando falta a localização. */
    fun cleanBssid(raw: String?): String? = raw?.lowercase()?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }

    fun cleanSsid(raw: String?): String? = raw?.trim()?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }

    /**
     * Rede de agora (sem VPN): Wi-Fi com internet confirmada vence; senão os dados móveis; senão um Wi-Fi sem internet
     * confirmada (o celular pode usar ele mesmo assim, então ele é que é julgado).
     */
    fun pick(nets: List<Pair<Kind, Boolean>>): Kind = when {
        nets.any { it.first == Kind.WIFI && it.second } -> Kind.WIFI
        nets.any { it.first == Kind.CELL } -> Kind.CELL
        nets.any { it.first == Kind.WIFI } -> Kind.WIFI
        else -> Kind.NONE
    }

    /** A rede de agora é confiável? Na dúvida, não: melhor o banco ficar sem internet do que sair por um Wi-Fi estranho. */
    fun judge(now: Now, spots: List<Spot>): Verdict = when (now.kind) {
        Kind.NONE -> Verdict(Level.SEM_REDE, "o celular está sem rede")
        Kind.CELL -> Verdict(Level.DADOS, "dados móveis da operadora")
        Kind.WIFI -> {
            val ssid = cleanSsid(now.ssid)
            val bssid = cleanBssid(now.bssid)
            val spot = ssid?.let { s -> spots.firstOrNull { it.ssid == s } }
            when {
                ssid == null -> Verdict(Level.ESTRANHA, "não consegui ler o nome deste Wi-Fi (o Hélio precisa da localização precisa, o tempo todo)")
                spot == null -> Verdict(Level.ESTRANHA, "\"$ssid\" não está entre os seus Wi-Fi confiáveis")
                bssid == null -> Verdict(Level.ESTRANHA, "não consegui ler o ponto de acesso de \"$ssid\" (falta a localização precisa)")
                bssid !in spot.bssids -> Verdict(
                    Level.ESTRANHA,
                    "\"$ssid\" veio de um ponto de acesso que eu não conheço: pode ser outro ponto do seu roteador ou um clone com o mesmo nome",
                    clone = true,
                )
                now.strength in 0 until spot.strength -> Verdict(Level.ESTRANHA, "\"$ssid\" está com a senha mais fraca que o normal: pode ser um clone", clone = true)
                else -> Verdict(Level.CONFIAVEL, "\"$ssid\", ponto de acesso conhecido")
            }
        }
    }

    /** Liberação de 30 min (com a digital) ainda valendo? */
    fun released(until: Long, now: Long): Boolean = until > now

    /** Quem fica sem internet por causa da rede agora: os apps da lista, se a rede não for confiável nem houver liberação. */
    fun cut(trustedOnly: Set<String>, level: Level, releaseUntil: Long, now: Long): Set<String> =
        if (level == Level.CONFIAVEL || level == Level.DADOS || released(releaseUntil, now)) emptySet() else trustedOnly

    /** Marca a rede de agora como confiável: cria o Wi-Fi ou acrescenta o ponto de acesso (e guarda a senha mais forte vista). */
    fun mark(spots: List<Spot>, now: Now): List<Spot>? {
        val ssid = cleanSsid(now.ssid) ?: return null
        val bssid = cleanBssid(now.bssid) ?: return null
        if (now.kind != Kind.WIFI) return null
        val old = spots.firstOrNull { it.ssid == ssid }
        val next = if (old == null) Spot(ssid, setOf(bssid), now.strength.coerceAtLeast(-1))
        else old.copy(bssids = (old.bssids + bssid).toList().takeLast(MAX_BSSIDS).toSet(), strength = maxOf(old.strength, now.strength))
        return spots.filter { it.ssid != ssid } + next
    }

    fun forget(spots: List<Spot>, ssid: String): List<Spot> = spots.filter { it.ssid != ssid }

    // ---------- guardar (uma linha por Wi-Fi: nome, força e pontos de acesso, separados por tabulação) ----------
    fun encode(spots: List<Spot>): String =
        spots.joinToString("\n") { s -> listOf(s.ssid.replace('\t', ' ').replace('\n', ' '), s.strength.toString(), s.bssids.joinToString(",")).joinToString("\t") }

    fun decode(text: String): List<Spot> = text.lines().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 3 || p[0].isBlank()) return@mapNotNull null
        Spot(p[0], p[2].split(',').mapNotNull { cleanBssid(it) }.toSet(), p[1].toIntOrNull() ?: -1)
    }

    // ---------- DNS privado ----------
    enum class Dns { ATIVO, DESLIGADO, BLOQUEADO }

    /**
     * DNS privado do Android na rede de agora. [serverName] = o nome escolhido em "DNS privado" (null no modo automático
     * ou desligado). Com nome escolhido e mesmo assim inativo, a rede está impedindo o DNS cifrado.
     */
    fun dns(active: Boolean, serverName: String?): Dns = when {
        active -> Dns.ATIVO
        !serverName.isNullOrBlank() -> Dns.BLOQUEADO
        else -> Dns.DESLIGADO
    }

    /** Texto do aviso de DNS (null = está tudo certo, não avisa). */
    fun dnsNote(d: Dns): String? = when (d) {
        Dns.ATIVO -> null
        Dns.DESLIGADO -> "O DNS privado está desligado nesta rede: quem controla a rede vê o nome dos sites que você abre. " +
            "Ligue em Configurações › Conexões › Mais configurações de conexão › DNS privado."
        Dns.BLOQUEADO -> "Esta rede está impedindo o seu DNS privado. Evite banco e senhas aqui, ou use os dados móveis."
    }
}
