package com.coffeelabs.monitor.data

/**
 * Perfil de cada rede vigiada: casa, empresa (rede interna) ou visitantes da empresa.
 * Na empresa o Hélio passa [LEARN_DAYS] dias aprendendo o normal (sem avisar de aparelho novo)
 * e depois avisa do que fugir disso. Na rede de visitantes ele confere o isolamento.
 * Sem Android (dá para testar). Só observa: não entra em aparelho, não tenta senha, não ataca.
 */
object NetProfileLogic {
    enum class Profile(val label: String) { CASA("casa"), EMPRESA("empresa"), VISITANTES("visitantes da empresa") }

    const val LEARN_DAYS = 7

    /** Como está a rede atual, para a conversa. [risky] = (aparelho, portas perigosas). */
    data class State(
        val ok: Boolean,
        val reason: String? = null,
        val profile: Profile = Profile.CASA,
        val network: String? = null,
        val learningLeft: Int = 0,
        val devices: Int = 0,
        val newToday: Int = 0,
        val risky: List<Pair<String, List<Int>>> = emptyList(),
        /** Só na rede de visitantes: o resultado do isolamento. */
        val guest: List<LanLogic.Finding> = emptyList(),
    )
    private const val DAY = 24 * 60 * 60_000L

    /** Lista de aparelhos guardados: na empresa cabe mais. */
    fun maxStore(p: Profile) = if (p == Profile.EMPRESA) 500 else 150

    /** Na empresa, a varredura pode ir até 1.022 endereços (rede /22); em casa, 254. */
    fun minPrefix(p: Profile) = if (p == Profile.EMPRESA) 22 else 24

    /** Dias que faltam para terminar de aprender (0 = já aprendeu). */
    fun learningLeft(since: Long, now: Long): Int {
        if (since <= 0L) return LEARN_DAYS
        val left = LEARN_DAYS - ((now - since) / DAY).toInt()
        return left.coerceIn(0, LEARN_DAYS)
    }

    /** Fora do expediente: antes das 7 h, depois das 20 h, sábado e domingo. */
    fun offHours(ts: Long, zone: java.util.TimeZone): Boolean {
        val c = java.util.Calendar.getInstance(zone).apply { timeInMillis = ts }
        val dow = c.get(java.util.Calendar.DAY_OF_WEEK)
        val h = c.get(java.util.Calendar.HOUR_OF_DAY)
        return dow == java.util.Calendar.SATURDAY || dow == java.util.Calendar.SUNDAY || h < 7 || h >= 20
    }

    /** Portas de um aparelho que deixam um vírus (ou um invasor) se espalhar pela rede. */
    val RISKY: Map<Int, String> = linkedMapOf(
        3389 to "área de trabalho remota", 5900 to "tela remota (VNC)", 445 to "pasta compartilhada (SMB)",
        139 to "pasta compartilhada antiga (NetBIOS)", 23 to "Telnet", 21 to "FTP",
    )

    /** Aparelhos (fora o roteador e o próprio celular) com portas perigosas abertas. */
    fun riskyDevices(items: List<LanLogic.Item>): List<Pair<LanLogic.Item, List<Int>>> =
        items.filter { it.kind != LanLogic.Kind.SELF && it.kind != LanLogic.Kind.ROUTER }
            .mapNotNull { i -> i.ports.filter { it in RISKY }.sorted().takeIf { it.isNotEmpty() }?.let { i to it } }

    /** Chave para lembrar que já avisei deste aparelho com estas portas. */
    fun riskKey(i: LanLogic.Item, ports: List<Int>) = "${i.id}:${ports.joinToString(",")}"

    fun describePorts(ports: List<Int>) = ports.joinToString(", ") { "${RISKY[it] ?: "porta $it"} ($it)" }

    /**
     * Rede de visitantes: os aparelhos se enxergam? A rede interna é alcançável daqui?
     * [internalReach] = consegui bater no roteador da rede interna (null = não sei qual é).
     */
    fun guestCheck(items: List<LanLogic.Item>, internalReach: Boolean?): List<LanLogic.Finding> = buildList {
        val peers = items.filter { it.kind != LanLogic.Kind.SELF && it.kind != LanLogic.Kind.ROUTER }
        if (internalReach == true) add(LanLogic.Finding(LanLogic.Level.BAD, "A rede de visitantes alcança a rede interna da empresa: um visitante consegue chegar nos computadores. Separe as duas no roteador (rede de convidados ou VLAN)."))
        riskyDevices(items).forEach { (i, p) ->
            add(LanLogic.Finding(LanLogic.Level.BAD, "Na rede de visitantes dá para ver ${i.display} (${i.ip}) com ${describePorts(p)} aberta: isso não deveria aparecer para visitantes."))
        }
        when {
            peers.isEmpty() -> add(LanLogic.Finding(LanLogic.Level.GOOD, "Aparelhos isolados: daqui não enxergo nenhum outro aparelho da rede de visitantes."))
            else -> add(LanLogic.Finding(LanLogic.Level.WARN, "Sem isolamento entre aparelhos: daqui enxergo ${peers.size} aparelho(s) de outros visitantes. Ligue o isolamento de clientes (\"AP isolation\") na rede de visitantes."))
        }
        if (internalReach == false) add(LanLogic.Finding(LanLogic.Level.GOOD, "A rede interna não responde daqui: visitantes separados dos computadores da empresa."))
    }.sortedByDescending { it.level.ordinal }

    /** Status do modo empresa, em uma frase. */
    fun statusLine(p: Profile, network: String?, learningLeft: Int, devices: Int, newToday: Int): String {
        val net = network?.let { "\"$it\"" } ?: "esta rede"
        return when (p) {
            Profile.CASA -> "A rede $net está como casa."
            Profile.VISITANTES -> "A rede $net está como visitantes da empresa: confiro o isolamento a cada vigia."
            Profile.EMPRESA ->
                if (learningLeft > 0) "A rede $net está como empresa, aprendendo o normal: faltam $learningLeft dia(s). Já conheço $devices aparelho(s); enquanto aprendo, não aviso de aparelho novo."
                else "A rede $net está como empresa. Conheço $devices aparelho(s)" + (if (newToday > 0) "; $newToday novo(s) nas últimas 24 h." else "; nenhum novo nas últimas 24 h.")
        }
    }

    /** "Este roteador da rede interna" está no mesmo endereço do roteador daqui? Aí não dá para testar o alcance. */
    fun canTestReach(internalGw: String?, guestGw: String?, guestSelf: String?): Boolean {
        if (internalGw.isNullOrBlank() || guestGw.isNullOrBlank() || internalGw == guestGw || !LanLogic.isPrivate(internalGw)) return false
        // mesma faixa /24 do visitante: seria a própria rede de visitantes
        val a = internalGw.substringBeforeLast('.')
        return a != guestGw.substringBeforeLast('.') && a != guestSelf?.substringBeforeLast('.')
    }
}
