package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Level

/**
 * 1.58.0: o Hélio como "App de navegação" do Android. Todo link que outro app manda abrir passa aqui primeiro.
 * Lógica pura (sem Android): decide se o link segue direto para o navegador de verdade, se para numa folha
 * com o motivo, ou se nem é um link da web. O Hélio só olha o endereço ([SafeCheck.link]): não abre o site,
 * não usa a internet e não guarda os links que passam.
 */
object LinkGate {
    /** Endereço maior que isso não é conferido nem repassado. */
    const val MAX_LEN = 4000

    /** SMART: só para nos suspeitos. ASK: mostra a folha em todo link, antes de abrir. */
    enum class Mode { SMART, ASK }

    /** REFUSE: não é link da web. PASS: segue direto para o navegador. SHOW: para na folha e você decide. */
    enum class Step { REFUSE, PASS, SHOW }

    data class Verdict(val step: Step, val url: String, val report: SafeCheck.LinkReport?)

    const val NOTE = "O Hélio analisou só o endereço, sem abrir o site."

    private val webRx = Regex("(?i)^https?://[^\\s/?#]+")
    private val ipRx = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /** O endereço como veio, se for um link da web aceitável (só http e https; sem caractere de controle; tamanho razoável). */
    fun clean(raw: String?): String? {
        val s = raw?.trim() ?: return null
        if (s.isEmpty() || s.length > MAX_LEN) return null
        if (s.any { it.isISOControl() }) return null
        if (!webRx.containsMatchIn(s)) return null
        // espaço no nome do site: endereço quebrado (ou montado para o Hélio ler um site e o navegador outro)
        if (s.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' && it != '\\' }.any { it.isWhitespace() || it == '\u00A0' }) return null
        return s
    }

    private fun lan(r: SafeCheck.LinkReport) = ipRx.matches(r.host) && LanLogic.isPrivate(r.host)

    /** Só a página inicial do aparelho (sem caminho, sem "?"): é o que um app de casa abre. */
    private fun frontPage(url: String): Boolean =
        url.substringAfter("://").dropWhile { it != '/' && it != '?' && it != '#' && it != '\\' }.let { it.isEmpty() || it == "/" }

    /** "http://" sem cadeado é o normal na página do roteador e dos aparelhos de casa: sozinho, não para o link. */
    private fun lanHttpOnly(r: SafeCheck.LinkReport): Boolean =
        lan(r) && frontPage(r.url) && r.findings.filter { it.level >= Level.WARN }.all { it.text.startsWith("Sem HTTPS") }

    const val LAN_ORDER = "O link vai para um aparelho da sua rede com um caminho ou comando junto. Um link de fora pode tentar mudar a configuração do roteador assim. Só abra se foi você que pediu."

    fun decide(raw: String?, mode: Mode): Verdict {
        val url = clean(raw) ?: return Verdict(Step.REFUSE, raw.orEmpty().take(200), null)
        var r = SafeCheck.link(url)
        // 1.62.0: link de fora com caminho ou "?" para um aparelho de casa pode ser uma ordem para o roteador (trocar DNS, senha)
        if (lan(r) && !frontPage(url)) r = r.copy(findings = listOf(DocCheck.Finding(Level.WARN, LAN_ORDER)) + r.findings)
        val stop = r.level >= Level.WARN && !lanHttpOnly(r)
        return Verdict(if (stop || mode == Mode.ASK) Step.SHOW else Step.PASS, url, r)
    }

    /** O site que o navegador abre de verdade, para a tela (quando o link só repassa, é o destino). */
    fun site(r: SafeCheck.LinkReport): String = r.dest ?: r.host

    /** Aviso curto do link que seguiu direto. Diz o que acontece, sem soar como aprovação: só o endereço foi olhado. */
    fun opening(r: SafeCheck.LinkReport): String =
        "Hélio: abrindo ${site(r).take(60)}" + (if (r.dest != null) " (passando por ${r.host.take(30)})" else "")

    fun icon(l: Level): String = when (l) { Level.BAD -> "🚨"; Level.WARN -> "⚠️"; Level.INFO -> "ℹ️"; Level.GOOD -> "✓" }

    fun head(l: Level): String = when (l) {
        Level.BAD -> "Não abra: esse link tem cara de golpe"
        Level.WARN -> "Cuidado com esse link"
        Level.GOOD -> "O endereço é de site oficial"
        Level.INFO -> "Não achei sinais de golpe no endereço (o conteúdo eu não vejo)"
    }

    /** O endereço para a tela: sem "https://" e sem "www.", cortado (o endereço inteiro pode ser enorme). */
    fun short(url: String, max: Int = 160): String {
        val s = url.replace(Regex("(?i)^https://"), "").replace(Regex("(?i)^www\\."), "")
        return if (s.length <= max) s else s.take(max - 1) + "…"
    }

    /** Navegadores conhecidos, na ordem de preferência quando não há um padrão guardado. */
    val preferred = listOf(
        "com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.brave.browser",
        "com.microsoft.emmx", "com.opera.browser", "com.duckduckgo.mobile.android",
    )

    /**
     * O navegador de verdade, para onde os links seguem: o padrão do celular (se não for o Hélio), senão o que era
     * o padrão antes de o Hélio assumir ([saved]), senão um conhecido, senão o primeiro. Nunca o próprio Hélio ([self]).
     */
    fun pick(installed: List<String>, default: String?, saved: String?, self: String): String? {
        val others = installed.filter { it != self }.distinct()
        if (others.isEmpty()) return null
        default?.takeIf { it in others }?.let { return it }
        saved?.takeIf { it in others }?.let { return it }
        return preferred.firstOrNull { it in others } ?: others.first()
    }
}
