package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.ConnTestLogic
import com.coffeelabs.monitor.data.PortsLogic

/** O que o Hélio usa para se conectar a um app. Tudo no celular. */
class ConnAccess(
    /** Testa a conexão com as portas do app (null = app não encontrado). */
    val run: (pkg: String, label: String) -> ConnTestLogic.Report?,
    /** Abre o app num link próprio dele ("meuapp://pagar"). null = abriu; senão, o motivo. */
    val openLink: (pkg: String, link: String) -> String?,
)

/**
 * "testar conexão com o zenite", "chamada do app zenite", "nível de segurança do zenite": o Hélio tenta se conectar
 * às portas abertas do app (ler provedor, conectar em serviço, bater na porta do celular) e dá a nota de segurança.
 * "abrir link do zenite: meuapp://x" abre o app no link (vem dos botões das portas).
 */
object ConnSkill {
    const val TOPIC = "conexao"

    private const val Z = "^(?:h[eé]lio )?(?:por favor )?(?:pode |quero |queria |consegue )?(?:me )?"
    private const val APP = "(?:o |a )?(?:app |aplicativo )?"
    private val runRx = Regex(
        "$Z(?:testar|testa|teste|fazer|faz|faca|rodar|roda|rode)? ?(?:o |um )?(?:teste de )?(?:conexao|conectar|ligacao|chamada|leitura)" +
            "(?: (?:das portas|nas portas))? (?:com|do|da|no|na|ao|a|de) $APP(.+?)$" +
            "|$Z(?:chama|chame|chamar|conecta|conecte|conectar) (?:no |na |ao |a |com o |com a |o |a )?(?:app|aplicativo) (.+?)$" +
            "|$Z(?:qual (?:e |o )?)?(?:o )?nivel de seguranca (?:do|da|de) $APP(.+?)$",
    )
    private val linkRx = Regex("^abrir link d[oa] (.+?): ([a-z][a-z0-9+.-]{1,30}://\\S*)$")

    private fun norm(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[!?,;\"]+"), " ").replace(Regex("\\.+$"), "").replace(Regex("\\s+"), " ").trim()

    /** Nome do app pedido para o teste. null = não é pedido de teste de conexão. */
    fun target(raw: String): String? {
        val q = norm(raw)
        val m = runRx.matchEntire(q) ?: return null
        return m.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim()?.takeIf { it.isNotEmpty() && it.split(' ').size <= 4 }
    }

    fun answer(raw: String, c: AssistantContext, a: ConnAccess): Reply? {
        // botão "Abrir no app" de uma porta de link próprio (o link é conferido de novo antes de abrir)
        linkRx.matchEntire(raw.trim().lowercase())?.let { m ->
            val app = AppCheckSkill.resolve(AppCheckSkill.Ask(m.groupValues[1], strict = false, saysApp = true), runCatching { c.apps() }.getOrDefault(emptyList())) ?: return null
            val link = m.groupValues[2]
            if (!PortsLogic.callableLink(link)) return Reply("Esse link eu não abro: ele tem curinga ou parte escondida no app.")
            return a.openLink(app.packageName, link)?.let { Reply("Não consegui abrir ${app.label} em $link: $it.", failed = true) }
                ?: Reply("Abri o ${app.label} em $link. Se ele pedir alguma coisa estranha, volte aqui e me conte.")
        }
        val name = target(raw) ?: return null
        val app = AppCheckSkill.resolve(AppCheckSkill.Ask(name, strict = false, saysApp = true), runCatching { c.apps() }.getOrDefault(emptyList()))
            ?: return Reply("Não achei \"$name\" instalado. Diga o nome como aparece na tela inicial.")
        if (app.packageName == c.selfPackage) return Reply("Esse sou eu. 😄 Minhas portas ficam fechadas para outros apps.")
        val r = a.run(app.packageName, app.label) ?: return Reply("Não consegui ler o ${app.label} agora.", failed = true)
        return reply(r)
    }

    /** A resposta do teste: nível, nota, cada porta testada e os botões dos links. */
    fun reply(r: ConnTestLogic.Report): Reply {
        val tested = r.probes.filter { it.kind == "provider" || it.kind == "service" || it.kind == "port" }
        val counted = r.probes - tested.toSet()
        val rows = buildList {
            tested.forEach { add(ConnTestLogic.row(it)) }
            counted.groupBy { it.kind }.forEach { (k, l) ->
                if (k == "link") l.forEach { add(ConnTestLogic.row(it)) }
                else add(ConnTestLogic.row(l.first()).let { (a, b) -> (if (l.size > 1) "$a (+${l.size - 1})" else a) to b })
            }
            if (isEmpty()) add("Nenhuma porta aberta para testar." to "")
            add("Leio só se respondeu e quantas linhas; nunca o conteúdo. Receptores e telas eu não aciono." to "")
        }
        val links = r.probes.filter { it.kind == "link" }.map { it.name }
        val actions = buildList {
            links.firstOrNull { it.startsWith("https://") }?.let { l ->
                val url = l.substringBefore('*').ifBlank { l }
                add(ChatAction("Conferir link", ChatAction.Kind.ASK, query = "verifica esse link $url"))
                add(ChatAction("Abrir site", ChatAction.Kind.LINK, url = url))
            }
            links.firstOrNull { !it.startsWith("http") && PortsLogic.callableLink(it) }?.let { l ->
                add(ChatAction("Abrir no app", ChatAction.Kind.ASK, query = "abrir link do ${r.label.lowercase()}: $l"))
            }
            add(ChatAction("Ver portas abertas", ChatAction.Kind.ASK, query = "portas do ${r.label}"))
        }
        val tone = when (r.level) {
            ConnTestLogic.Level.HIGH -> Tone.GOOD
            ConnTestLogic.Level.MEDIUM -> Tone.NEUTRAL
            ConnTestLogic.Level.LOW -> Tone.BAD
        }
        return Reply(ConnTestLogic.headline(r), ChatCard("Teste de conexão · ${r.label.take(22)}", rows, tone, limit = 10), actions, subject = r.label)
    }
}
