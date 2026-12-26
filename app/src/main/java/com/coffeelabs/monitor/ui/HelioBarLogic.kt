package com.coffeelabs.monitor.ui

/**
 * As regras da barra do Hélio (1.63.0), sem Android, para dar para testar. Com o Hélio aberto, a barra de cima do
 * Android some e entra esta, no visual do Hélio: hora no canto de cima à esquerda; firewall, rede e bateria à direita.
 */
object HelioBarLogic {

    /** "00:02" ou "12:02 AM", como o celular estiver configurado. */
    fun clock(hour: Int, minute: Int, h24: Boolean): String {
        val m = minute.toString().padStart(2, '0')
        if (h24) return "${hour.toString().padStart(2, '0')}:$m"
        val h = (hour % 12).let { if (it == 0) 12 else it }
        return "$h:$m ${if (hour < 12) "AM" else "PM"}"
    }

    /** Porcentagem da bateria (0 a 100) a partir do que o Android informa. */
    fun battery(level: Int, scale: Int): Int = if (level < 0 || scale <= 0) -1 else (level * 100 / scale).coerceIn(0, 100)

    /** Bateria baixa: em vermelho (sem carregar, 15% ou menos). */
    fun low(percent: Int, charging: Boolean): Boolean = !charging && percent in 0..15

    enum class Net { WIFI, DADOS, NADA }

    /** O que aparece no firewall: nada desligado; escudo sozinho de prontidão; o número de apps barrados; "geral" no bloqueio total. */
    fun firewall(running: Boolean, total: Boolean, blocked: Int): String? = when {
        total -> "geral"
        !running -> null
        blocked > 0 -> blocked.toString()
        else -> ""
    }

    /** O texto para leitor de tela (a barra é só para ver; nada nela é tocável). */
    fun spoken(clock: String, battery: Int, charging: Boolean, net: Net, fw: String?): String = buildList {
        add(clock)
        when (fw) {
            null -> Unit
            "geral" -> add("firewall em bloqueio geral")
            "" -> add("firewall de prontidão")
            else -> add("firewall: $fw ${if (fw == "1") "app" else "apps"} sem internet")
        }
        add(when (net) { Net.WIFI -> "Wi-Fi"; Net.DADOS -> "dados móveis"; Net.NADA -> "sem internet" })
        if (battery >= 0) add("bateria $battery%" + if (charging) ", carregando" else "")
    }.joinToString(", ")
}
