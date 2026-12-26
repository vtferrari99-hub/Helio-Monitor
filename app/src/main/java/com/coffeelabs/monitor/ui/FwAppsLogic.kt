package com.coffeelabs.monitor.ui

import java.text.Normalizer

/**
 * A lista do chat Firewall (2.2.0): todos os apps instalados, cada um com a sua chave. Só as contas, sem Android, para
 * dar para testar. Ligada = o app tem internet; desligada = sem internet. A ordem é sempre a do alfabeto: a linha não
 * foge do dedo quando você mexe na chave.
 *
 * O Android corta a internet por "dono" (uid), não por app: apps que dividem o mesmo dono caem e voltam juntos
 * ([Mark.WITH]). A tela diz isso em vez de mostrar como liberado um app que na verdade está cortado.
 */
object FwAppsLogic {
    /** Abaixo disso o dono é o próprio Android (rede, telefone, sistema): cortar por engano derruba o celular. */
    const val FIRST_APP_UID = 10_000

    /** Um app instalado. [mine] = você instalou ou ele tem ícone na tela; [internet] = ele pede a permissão de internet. */
    data class App(val pkg: String, val label: String, val uid: Int, val mine: Boolean, val internet: Boolean)

    enum class Mark {
        ON,
        /** Você cortou este app. */
        OFF,
        /** Cortado junto com outro app do mesmo dono. */
        WITH,
        /** Internet só com o app na tela. */
        SCREEN,
        /** Só em rede confiável, e a rede de agora serve. */
        TRUST,
        /** Só em rede confiável, e a rede de agora não serve. */
        TRUST_CUT,
        /** Não pede internet. */
        NONE,
        /** Parte do Android: sem chave. */
        CORE,
    }

    /** O que vale agora no firewall. [trustCut] = os cortados pela rede de agora. */
    data class Rules(val blocked: Set<String>, val screen: Set<String>, val trusted: Set<String>, val trustCut: Set<String>)

    /** [holders] = os apps marcados que seguram o corte desta linha: ligar a chave solta todos. [mate] = com quem ele caiu. */
    data class Row(val app: App, val mark: Mark, val holders: List<String> = emptyList(), val mate: String = "", val twin: Boolean = false) {
        val on: Boolean get() = mark != Mark.OFF && mark != Mark.WITH
        val hasKey: Boolean get() = mark != Mark.NONE && mark != Mark.CORE
    }

    fun rows(apps: List<App>, rules: Rules, self: String): List<Row> {
        val clean = apps.filter { it.pkg != self && it.pkg.isNotBlank() }.distinctBy { it.pkg }.map { it.copy(label = tidy(it.label).ifEmpty { it.pkg }) }
        val byUid = clean.groupBy { it.uid }
        val twins = clean.groupingBy { fold(it.label) }.eachCount()
        return clean.map { a ->
            val mates = byUid[a.uid].orEmpty()
            val holders = mates.filter { it.pkg in rules.blocked }
            val mark = when {
                a.pkg in rules.blocked -> Mark.OFF
                holders.isNotEmpty() -> Mark.WITH
                a.uid < FIRST_APP_UID -> Mark.CORE
                mates.none { it.internet } -> Mark.NONE
                a.pkg in rules.trustCut -> Mark.TRUST_CUT
                a.pkg in rules.screen -> Mark.SCREEN
                a.pkg in rules.trusted -> Mark.TRUST
                else -> Mark.ON
            }
            Row(a, mark, holders.map { it.pkg }, holders.firstOrNull()?.label.orEmpty(), (twins[fold(a.label)] ?: 0) > 1)
        }.sortedWith(compareBy<Row> { fold(it.app.label) }.thenBy { it.app.pkg })
    }

    /** O que a busca e a aba deixam ver: primeiro os seus apps, depois os do sistema. */
    fun shown(rows: List<Row>, query: String, onlyOff: Boolean): Pair<List<Row>, List<Row>> {
        val q = fold(query.trim())
        return rows.filter { r -> (!onlyOff || !r.on || r.mark == Mark.TRUST_CUT) && (q.isEmpty() || q in fold(r.app.label) || q in r.app.pkg.lowercase()) }
            .partition { it.app.mine }
    }

    /** Quantos você cortou (o mesmo número do escudo da barra). */
    fun off(rows: List<Row>): Int = rows.count { it.mark == Mark.OFF }

    /**
     * A linha pequena embaixo do nome: vazia quando não há nada a dizer. Com o firewall parado, nunca diz que um app
     * está sem internet. Dois apps com o mesmo nome mostram o pacote, para um não se passar pelo outro.
     */
    fun note(r: Row, running: Boolean, total: Boolean): String {
        val state = when {
            r.mark == Mark.NONE -> "não usa internet"
            total && running -> "sem internet · bloqueio geral"
            r.mark == Mark.CORE -> "parte do Android"
            r.mark == Mark.ON -> ""
            !running -> if (r.mark == Mark.TRUST || r.mark == Mark.TRUST_CUT) "só em rede confiável, mas o firewall está parado" else "marcado, mas com internet"
            r.mark == Mark.OFF -> "sem internet"
            r.mark == Mark.WITH -> "sem internet, junto com ${r.mate}"
            r.mark == Mark.SCREEN -> "só com o app na tela"
            r.mark == Mark.TRUST -> "só em rede confiável"
            else -> "sem internet: esta rede não é confiável"
        }
        return listOf(state, if (r.twin) r.app.pkg else "").filter { it.isNotEmpty() }.joinToString(" · ")
    }

    /** O nome que o app dá a si mesmo, sem quebra de linha nem caractere invisível (dá para imitar outro nome com eles). */
    fun tidy(label: String): String = label.replace(Regex("[\\p{Cntrl}\\p{Cf}]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Sem acento e em minúsculas, para buscar e ordenar. */
    fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
}
