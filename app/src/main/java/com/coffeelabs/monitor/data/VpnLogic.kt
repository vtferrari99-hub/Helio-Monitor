package com.coffeelabs.monitor.data

/**
 * De quem é a VPN ligada (1.67.0).
 *
 * O firewall do Hélio é uma VPN local: ela nunca leva nada para fora do celular. Até a 1.66.1 o vigia de VPN não
 * reconhecia a própria VPN do Hélio e avisava "VPN ligada" toda vez que o portão do firewall era refeito.
 *
 * O Android só mostra o dono de uma VPN para o próprio dono: para o Hélio, a VPN dele vem com o número do Hélio,
 * e a de qualquer outro app vem sem dono (-1). Por isso "qualquer número diferente do Hélio" = outro app.
 */
object VpnLogic {
    enum class Owner { HELIO, OTHER, UNKNOWN }

    /**
     * @param owners o dono de cada VPN olhada (a que acabou de ligar ou, se ela já sumiu, as que estão de pé agora)
     * @param myUid o número do Hélio
     * @param helioFirewallUp o firewall do Hélio está de pé neste momento
     */
    fun owner(owners: List<Int>, myUid: Int, helioFirewallUp: Boolean): Owner = when {
        owners.any { it != myUid } -> Owner.OTHER
        owners.isNotEmpty() -> Owner.HELIO
        // a VPN que avisou já sumiu e não há outra de pé: era o portão antigo do Hélio sendo trocado
        helioFirewallUp -> Owner.HELIO
        else -> Owner.UNKNOWN
    }

    /** Há VPN de outro app de pé? (a do Hélio não esconde nem protege nada: só barra apps) */
    fun foreign(owners: List<Int>, myUid: Int): Boolean = owners.any { it != myUid }

    data class Alert(val title: String, val text: String, val strong: Boolean)

    /** O aviso para cada caso. A VPN do próprio Hélio não gera aviso. */
    fun alert(owner: Owner, firewallWanted: Boolean): Alert? = when (owner) {
        Owner.HELIO -> null
        Owner.OTHER -> Alert(
            "🚨 VPN de outro app ligada",
            "Sua internet agora passa pela VPN de outro app, não pelo Hélio. Se você não ligou nenhuma, desconecte já em " +
                "\"Ver VPN\": quem controla a VPN vê para onde você navega." +
                (if (firewallWanted) " O firewall do Hélio saiu do ar, porque o Android só deixa uma VPN por vez." else ""),
            strong = true,
        )
        Owner.UNKNOWN -> Alert(
            "🔐 VPN ligada",
            "Uma VPN ligou e desligou logo em seguida, e não consegui ver de qual app era. Se não foi você, confira em VPN.",
            strong = false,
        )
    }
}
