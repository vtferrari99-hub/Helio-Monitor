package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.calls.BlockEntry
import com.coffeelabs.monitor.calls.CallRules
import com.coffeelabs.monitor.calls.CallStore
import com.coffeelabs.monitor.calls.UnknownMode
import com.coffeelabs.monitor.util.Fmt

/** O que o Hélio pode ver e mudar no bloqueador de chamadas. */
class CallsAccess(
    /** O Monitor Hub é o app de triagem de chamadas do Android? */
    val active: Boolean,
    /** Pode ler os contatos? (necessário para a regra de desconhecidos) */
    val contactsOk: Boolean,
    val rules: CallRules,
    val log: List<BlockEntry>,
    val save: (CallRules) -> Unit,
)

/**
 * Skill do Hélio: bloqueador de chamadas suspeitas ou indesejadas.
 * Exemplos: "bloqueia 11 99999-8888", "bloqueia números que começam com 0303",
 * "silencia desconhecidos", "libera ocultos", "quem foi bloqueado?", "bloqueia o último".
 */
object CallSkill {

    /** A frase é sobre ligações? (cuidado para não roubar "bloqueio de tela" ou "apps desconhecidos") */
    fun matches(q: String, raw: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        if (has("bloqueio de tela", "apps desconhecidos", "app desconhecido", "instalar")) return false
        if (has("quem foi bloq", "quem bloqueei", "quem eu bloqueei", "quem foi barrad", "numeros bloqueados", "numero bloqueado",
                "bloqueados hoje", "quem foi silenciad", "quem ligou")) return true
        if (has("ligac", "chamad", "telefonema", "telemarketing", "0303", "spam", "bloqueador", "numero oculto", "numeros ocultos", "internaciona")) return true
        val action = has("bloq", "desbloq", "silenc", "liber")
        return action && (digits(raw) != null || has("numero", "desconhecid", "oculto", "privad", "o ultimo", "a ultima"))
    }

    /** Primeiro número de telefone na frase, já normalizado (ou null). */
    private fun digits(raw: String): String? {
        val m = Regex("\\+?\\d[\\d\\s().-]{2,}\\d").find(raw) ?: return null
        return CallStore.normalize(m.value).takeIf { it.count(Char::isDigit) >= 3 }
    }

    private fun pretty(n: String): String {
        val d = n.removePrefix("+55")
        return when {
            n.startsWith("+") && !n.startsWith("+55") -> n
            d.length == 11 -> "(${d.take(2)}) ${d.substring(2, 7)}-${d.takeLast(4)}"
            d.length == 10 -> "(${d.take(2)}) ${d.substring(2, 6)}-${d.takeLast(4)}"
            else -> n
        }
    }

    private fun statusCard(a: CallsAccess, r: CallRules): ChatCard {
        val today = a.log.count { it.time > System.currentTimeMillis() - 24 * 3600_000L }
        return ChatCard(
            "Bloqueador de chamadas",
            listOf(
                "Situação" to if (a.active) "ativo" else "desligado",
                "Números ocultos" to if (r.hidden) "rejeitar" else "deixar tocar",
                "Desconhecidos" to if (r.unknown != UnknownMode.OFF && !a.contactsOk) "${r.unknown.label} (falta acesso aos contatos)" else r.unknown.label,
                "Internacionais" to if (r.international) "rejeitar" else "deixar tocar",
                "Número falsificado" to if (r.unverified) "rejeitar" else "deixar tocar",
                "Sua lista" to "${r.numbers.size} número(s), ${r.prefixes.size} começo(s)",
                "Últimas 24 h" to "$today barrada(s)",
            ),
            if (a.active) Tone.GOOD else Tone.NEUTRAL,
        )
    }

    /** Botões que faltam para o bloqueador funcionar de verdade. */
    private fun setupActions(a: CallsAccess, needContacts: Boolean): List<ChatAction> = buildList {
        if (!a.active) add(ChatAction("Ativar bloqueador", ChatAction.Kind.CALLS_ROLE))
        if (needContacts && !a.contactsOk) add(ChatAction("Permitir contatos", ChatAction.Kind.CONTACTS))
    }

    private fun tail(a: CallsAccess, needContacts: Boolean = false): String = when {
        !a.active -> " Para valer, toque em Ativar bloqueador e escolha o Hélio."
        needContacts && !a.contactsOk -> " Para eu saber quem é desconhecido, preciso ver seus contatos (eles nunca são bloqueados)."
        else -> ""
    }

    fun answer(q: String, raw: String, a: CallsAccess): Reply {
        fun has(vararg w: String) = w.any { it in q }
        val r = a.rules
        val off = has("liber", "desliga", "desativ", "para de", "parar de", "nao bloq", "permit", "deixa tocar", "deixar tocar")
        val num = digits(raw)

        // 1. histórico
        if (has("quem foi", "quem ligou", "historico", "bloqueadas", "bloqueados", "silenciadas", "silenciados", "barrad")) {
            if (a.log.isEmpty()) return Reply("Ainda não barrei nenhuma ligação." + tail(a), statusCard(a, r), setupActions(a, false))
            return Reply(
                "Estas foram as últimas que eu barrei. Se alguma era importante, diga \"desbloqueia\" e o número.",
                ChatCard("Chamadas barradas", a.log.take(6).map { e ->
                    "${pretty(e.number)} · ${Fmt.ago(e.time)}" to (if (e.silenced) "silenciada" else "rejeitada") + " · ${e.reason.lowercase()}"
                }, Tone.NEUTRAL),
            )
        }

        // 2. "bloqueia o último"
        if (has("o ultimo", "a ultima", "ultimo numero", "ultima ligacao") && !off) {
            val last = a.log.firstOrNull { it.number != "Oculto" }
                ?: return Reply("Não tenho nenhuma ligação recente com número para bloquear. Me diga o número, por exemplo: \"bloqueia 11 99999-8888\".")
            val n = CallStore.normalize(last.number)
            a.save(r.copy(numbers = r.numbers + n))
            return Reply("Pronto! ${pretty(n)} agora é sempre rejeitado." + tail(a), null, setupActions(a, false))
        }

        // 3. desbloquear um número ou começo
        if (num != null && (has("desbloq", "remov", "tira ", "tirar") || off)) {
            val nr = r.copy(numbers = r.numbers - num - num.removePrefix("+55"), prefixes = r.prefixes - num)
            if (nr == r) return Reply("${pretty(num)} não estava na sua lista.")
            a.save(nr)
            return Reply("Feito, ${pretty(num)} saiu da lista e pode ligar de novo.")
        }

        // 4. bloquear um número ou começo
        if (num != null && has("bloq", "barr", "rejeit")) {
            val prefix = has("comec", "prefixo", "inicio", "inicia") || num.count(Char::isDigit) <= 5
            return if (prefix) {
                a.save(r.copy(prefixes = r.prefixes + num))
                Reply("Pronto! Qualquer ligação que comece com $num vai ser rejeitada (contatos salvos também, se começarem assim)." + tail(a), null, setupActions(a, false))
            } else {
                a.save(r.copy(numbers = r.numbers + num))
                Reply("Pronto! ${pretty(num)} vai ser rejeitado sempre, sem tocar." + tail(a), null, setupActions(a, false))
            }
        }

        // 5. telemarketing
        if (has("telemarketing", "0303")) {
            a.save(r.copy(prefixes = r.prefixes + "0303"))
            return Reply(
                "Bloqueei o 0303, usado por telemarketing. Ele não é mais obrigatório, então muitas empresas ligam de números comuns: para essas, a regra de desconhecidos ajuda mais." + tail(a, true),
                null, setupActions(a, true),
            )
        }

        // 6. ocultos
        if (has("oculto", "privad", "restrit", "sem numero", "sem identific")) {
            a.save(r.copy(hidden = !off))
            return Reply(if (off) "Ok, números ocultos voltam a tocar." else "Pronto! Números ocultos serão rejeitados." + tail(a), null, setupActions(a, false))
        }

        // 7. desconhecidos
        if (has("desconhecid", "nao salvo", "fora dos contatos", "quem nao esta")) {
            val mode = when {
                off -> UnknownMode.OFF
                has("rejeit", "bloq", "barr", "recus") -> UnknownMode.REJECT
                else -> UnknownMode.SILENCE
            }
            a.save(r.copy(unknown = mode))
            val text = when (mode) {
                UnknownMode.OFF -> "Ok, desconhecidos voltam a tocar normalmente."
                UnknownMode.SILENCE -> "Pronto! Quem não está nos contatos vai ligar no silencioso. A ligação aparece no histórico, então nada importante se perde."
                UnknownMode.REJECT -> "Pronto! Quem não está nos contatos vai ser rejeitado. Cuidado: entregas e médicos podem ligar de números novos."
            }
            return Reply(text + tail(a, mode != UnknownMode.OFF), null, setupActions(a, mode != UnknownMode.OFF))
        }

        // 8. internacionais
        if (has("internaciona", "exterior", "de fora do pais", "estrangeir")) {
            a.save(r.copy(international = !off))
            return Reply(if (off) "Ok, ligações internacionais voltam a tocar." else "Pronto! Ligações de fora do Brasil serão rejeitadas. Muito golpe vem assim." + tail(a), null, setupActions(a, false))
        }

        // 9. número falsificado (Origem Verificada)
        if (has("falsific", "clonad", "verificad", "falso")) {
            a.save(r.copy(unverified = !off))
            return Reply(
                if (off) "Ok, não vou mais olhar a verificação da operadora."
                else "Pronto! Quando a operadora marcar que o número mostrado é falso, eu rejeito. Nem toda ligação vem marcada ainda." + tail(a),
                null, setupActions(a, false),
            )
        }

        // 10. lista
        if (has("lista", "bloqueei", "quais numeros")) {
            val rows = r.numbers.map { pretty(it) to "número" } + r.prefixes.map { "$it…" to "começo" }
            if (rows.isEmpty()) return Reply("Sua lista está vazia. Diga \"bloqueia\" e o número para adicionar.")
            return Reply("Esta é a sua lista. Para tirar alguém, diga \"desbloqueia\" e o número.", ChatCard("Sua lista de bloqueio", rows.take(10)))
        }

        // 11. ativar / status
        val head = when {
            !a.active -> "Posso barrar ligações antes de o celular tocar, sem internet. Seus contatos sempre tocam. Toque em Ativar bloqueador e escolha o Hélio."
            else -> "O bloqueador está ativo. Peça, por exemplo: \"bloqueia 11 99999-8888\", \"silencia desconhecidos\" ou \"quem foi bloqueado?\"."
        }
        return Reply(head, statusCard(a, r), setupActions(a, r.unknown != UnknownMode.OFF))
    }
}
