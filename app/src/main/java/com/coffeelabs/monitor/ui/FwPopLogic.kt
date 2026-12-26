package com.coffeelabs.monitor.ui

/**
 * As regras do pop-up do firewall na barra do Hélio (1.72.0), sem Android, para dar para testar. Tocando no escudo,
 * aparecem os apps que já passaram pelo firewall, cada um com On (tem internet) e Off (sem internet). Um app que foi
 * bloqueado fica fixo na lista: liberado, ele continua ali com On, pronto para bloquear de novo num toque.
 * Bloquear é na hora; liberar pede a digital (como no chat Firewall).
 */
object FwPopLogic {

    enum class State { ON, OFF, SCREEN }

    /** O alto da tela do Firewall: (número grande, linha de baixo). Só diz "sem internet" com o firewall rodando. */
    fun head(off: Int, total: Boolean, running: Boolean): Pair<String, String> = when {
        !running && (total || off > 0) -> "Sem proteção" to
            (if (total) "Bloqueio geral marcado, mas parado" else if (off == 1) "1 app marcado, mas com internet" else "$off apps marcados, mas com internet")
        !running -> "Desligado" to "Nenhum app barrado agora"
        total -> "Tudo travado" to "Ninguém usa a internet, menos o Hélio"
        off == 0 -> "Todos com internet" to "Nenhum app barrado agora"
        else -> (if (off == 1) "1 app" else "$off apps") to "sem internet agora"
    }

    /** O estado de uma linha, dito pelo que vale agora. */
    fun note(e: Entry, running: Boolean): String = if (running || e.state == State.ON) e.note else "marcado, mas com internet"

    /** Uma linha do pop-up. [SCREEN] = internet só com o app na tela (conta como On; Off bloqueia de vez). */
    data class Entry(val pkg: String, val label: String, val state: State) {
        val on: Boolean get() = state != State.OFF
        val note: String get() = when (state) {
            State.ON -> "com internet"
            State.OFF -> "sem internet"
            State.SCREEN -> "só com o app na tela"
        }
    }

    /**
     * A lista: fixos + bloqueados + "só na tela", sem o próprio Hélio e sem app que não está mais instalado.
     * Os sem internet vêm primeiro; dentro de cada grupo, por nome.
     */
    fun entries(
        pinned: Set<String>,
        blocked: Set<String>,
        screenOnly: Set<String>,
        self: String,
        installed: (String) -> Boolean,
        label: (String) -> String,
    ): List<Entry> = (pinned + blocked + screenOnly)
        .filter { it != self && it.isNotBlank() && installed(it) }
        .map { p ->
            Entry(p, label(p), when {
                p in blocked -> State.OFF
                p in screenOnly -> State.SCREEN
                else -> State.ON
            })
        }
        .sortedWith(compareBy<Entry> { it.on }.thenBy { it.label.lowercase() })

    /** O título: "8 apps sem internet", "1 app sem internet", "Todos com internet", ou o bloqueio geral. */
    fun title(entries: List<Entry>, total: Boolean, running: Boolean): String = when {
        // sem o firewall rodando, nada está barrado de verdade: nunca dizer "sem internet"
        !running -> "Firewall desligado"
        total -> "Bloqueio geral: todos sem internet, menos o Hélio"
        else -> entries.count { !it.on }.let { n ->
            when (n) { 0 -> "Todos com internet"; 1 -> "1 app sem internet"; else -> "$n apps sem internet" }
        }
    }

    /** Liberar devolve a internet: pede a digital. Bloquear corta: vale na hora. */
    fun needsFingerprint(turningOn: Boolean): Boolean = turningOn

    /** Para o leitor de tela no escudo. */
    fun spoken(entries: List<Entry>, total: Boolean, running: Boolean, open: Boolean): String =
        "Firewall. ${title(entries, total, running)}. ${if (open) "Toque para fechar" else "Toque para abrir a lista"}"
}
