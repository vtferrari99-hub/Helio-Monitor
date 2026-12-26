package com.coffeelabs.monitor.data

/**
 * 1.86.0: quais avisos do firewall saem do chat Firewall. Lógica pura (sem Android).
 *
 * Regra do dono: "as notificações do Firewall apenas no chat Firewall, não precisa me avisar toda vez que barra um app,
 * o Hélio precisa me avisar só quando for algum risco de invasão".
 * Todo aviso continua caindo no chat Firewall (e no Storage). Na barra do celular e no cartão de notificações do Hélio
 * só entra o que é risco de invasão: alguém podendo entrar, escutar ou desviar o tráfego, ou a proteção caindo sem você saber.
 */
object FwAlert {
    enum class Kind(val risk: Boolean) {
        // rotina: o firewall fez o trabalho dele, nada passou
        /** App bloqueado tentou usar a internet e foi barrado. */
        BARROU_APP(false),
        /** Tentativa barrada durante o bloqueio geral. */
        BLOQUEIO_GERAL(false),
        /** App "só com o app na tela" tentou sair em segundo plano e foi barrado. */
        SEGUNDO_PLANO(false),
        /** App da rede confiável tentou sair por um Wi-Fi não confiável e foi barrado. */
        PROTEGIDO_BARRADO(false),
        /** Wi-Fi fora da lista de confiáveis (hotel, shopping): os protegidos ficam sem internet. */
        WIFI_ESTRANHO(false),
        /** DNS privado desligado no celular. */
        DNS_DESLIGADO(false),
        /** App gastando internet escondido (acima do normal dele). */
        GASTO_ESCONDIDO(false),
        /** Fim do raio-X de rede que você pediu. */
        RAIO_X(false),
        /** Relatório da madrugada sem câmera/microfone nem porta nova. */
        MADRUGADA_CALMA(false),

        // risco de invasão: vai para a barra
        /** Wi-Fi com o nome de um confiável vindo de outro ponto de acesso ou com senha mais fraca (pode ser clone). */
        WIFI_CLONE(true),
        /** A rede está impedindo o DNS privado (alguém pode estar no meio da conexão). */
        DNS_IMPEDIDO(true),
        /** Outra VPN tomou o lugar do firewall (quem controla a VPN vê para onde você navega). */
        VPN_TOMADA(true),
        /** O firewall caiu ou não subiu: os apps bloqueados podem estar com internet. */
        PORTAO_CAIU(true),
        /** Relatório da madrugada com câmera/microfone escondidos ou porta nova aberta no celular. */
        MADRUGADA_RISCO(true),
    }

    /** Vai para a barra do celular (e para o cartão de notificações do Hélio)? Só risco de invasão. */
    fun bar(kind: Kind): Boolean = kind.risk

    /** O Wi-Fi não confiável é risco (possível clone) ou só um Wi-Fi fora da lista? */
    fun wifi(v: TrustLogic.Verdict): Kind = if (v.clone) Kind.WIFI_CLONE else Kind.WIFI_ESTRANHO

    /** O relatório da madrugada é risco quando câmera/microfone foram usados escondidos ou uma porta nova abriu. */
    fun madrugada(camMic: Int, newPorts: Int): Kind = if (camMic > 0 || newPorts > 0) Kind.MADRUGADA_RISCO else Kind.MADRUGADA_CALMA
}
