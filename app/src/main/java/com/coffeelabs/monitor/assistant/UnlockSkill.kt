package com.coffeelabs.monitor.assistant

/**
 * "Abrir ao desbloquear", "abre sozinho quando eu desbloquear o celular", "fica aberto quando eu destravar",
 * "não abrir mais ao desbloquear".
 *
 * Quem percebe o desbloqueio é o Hélio Toque (guard/UnlockOpen.kt): sem ele ligado, o Android não deixa
 * o Hélio acordar nem se abrir sozinho. Vem desligado e só liga quando você pede.
 */
object UnlockSkill {

    private fun has(q: String, vararg w: String) = w.any { it in q }

    fun matches(q: String): Boolean =
        has(q, "desbloque", "destrav", "tirar o bloqueio", "tiro o bloqueio", "tela de bloqueio") &&
            has(q, "abr", "abert", "aparec", "inici", "sozinho", "automatic", "direto", "ja fic", "ja vem", "na tela") &&
            // "desbloquear memórias" e "desbloquear número" são outros comandos
            !has(q, "memoria", "lembranc", "chat", "numero", "chamada", "ligac", "contato", "aparelho d", "da rede", "wi-fi")

    private fun wantsOff(q: String) = has(q, "nao abr", "nao quero", "nao precisa", "parar", "pare ", "para de", "deslig", "desativ", "tira ", "tirar o helio", "cancel", "nao aparec", "sem abrir")

    fun answer(q: String, s: SettingsAccess, touchOn: Boolean): Reply = when {
        wantsOff(q) -> {
            s.setUnlockOpen(false)
            Reply("Pronto, não apareço mais sozinho quando você desbloquear.")
        }
        // sem o Hélio Toque não tem quem perceba o desbloqueio: guarda o pedido e mostra como ligar
        !touchOn -> {
            s.setUnlockOpen(true)
            ControlSkill.touchSetup().let { setup ->
                Reply(
                    "Anotado. Para eu aparecer assim que você desbloquear, o Hélio Toque precisa estar ligado: é ele que fica acordado e percebe o desbloqueio (não peço nenhuma permissão nova). Ligue e diga \"feito\".",
                    null, setup.actions,
                )
            }
        }
        else -> {
            s.setUnlockOpen(true)
            Reply(
                "Combinado: desbloqueou o celular, eu já estou na tela." +
                    (if (s.appLockOn) " A digital do Hélio continua valendo: eu abro e peço ela." else "") +
                    " Não entro por cima de ligação. Para parar: \"não abrir ao desbloquear\".",
            )
        }
    }
}
