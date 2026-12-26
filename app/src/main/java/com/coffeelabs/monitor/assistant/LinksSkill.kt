package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.LinkGate
import com.coffeelabs.monitor.util.HelioText

/** O que a conversa sabe do porteiro dos links: se o Hélio é o App de navegação, para onde os links seguem e o modo. */
class LinksAccess(
    val isDefault: Boolean,
    /** Nome do navegador de verdade ("Chrome"); null = não há outro navegador instalado. */
    val browser: String?,
    val mode: LinkGate.Mode,
    val setMode: (LinkGate.Mode) -> Unit,
)

/**
 * 1.58.0: "abrir links pelo hélio". O Hélio vira o "App de navegação" do Android (você escolhe, nos Apps padrão):
 * todo link que outro app manda abrir passa por ele, que confere o endereço e só então entrega ao navegador de verdade.
 */
object LinksSkill {
    const val ASK = "abrir links pelo helio"
    const val ASK_ALWAYS = "links: sempre perguntar antes de abrir"
    const val ASK_SMART = "links: parar só nos suspeitos"

    private fun n(s: String) = HelioText.plain(s)
    private fun has(q: String, vararg w: String) = w.any { it in q }

    private fun wantsAlways(q: String) = "link" in q && has(q, "sempre perguntar", "sempre pergunte", "sempre pergunta", "perguntar sempre", "pergunte sempre", "sempre mostrar", "sempre parar")
    private fun wantsSmart(q: String) = "link" in q && has(q, "so nos suspeitos", "so os suspeitos", "so parar nos suspeitos", "parar so nos suspeitos", "apenas nos suspeitos", "so nos perigosos", "so quando for suspeito")

    private fun isTopic(q: String) =
        has(q, "links pelo helio", "link pelo helio", "links com o helio", "links no helio", "links passarem pelo helio", "links passem pelo helio", "links passam pelo helio",
            "helio como navegador", "helio de navegador", "helio como app de navegacao", "app de navegacao", "navegador padrao", "porteiro de links", "porteiro dos links",
            "helio abrir links", "helio abrir os links", "helio abre os links", "helio abre links", "conferir links antes de abrir", "conferir os links antes de abrir")

    fun matches(raw: String): Boolean = n(raw).let { q -> wantsAlways(q) || wantsSmart(q) || isTopic(q) }

    private fun modeButton(m: LinkGate.Mode) =
        if (m == LinkGate.Mode.ASK) ChatAction("Parar só nos suspeitos", ChatAction.Kind.ASK, query = ASK_SMART)
        else ChatAction("Sempre perguntar", ChatAction.Kind.ASK, query = ASK_ALWAYS)

    private fun statusButton() = ChatAction("Links pelo Hélio", ChatAction.Kind.ASK, query = ASK)
    private fun settingsButton() = ChatAction("Abrir Apps padrão", ChatAction.Kind.LINKS_ROLE, query = "settings")

    private fun rows(a: LinksAccess?): List<Pair<String, String>> {
        val browser = a?.browser ?: "navegador"
        return listOfNotNull(
            a?.let { "Situação" to if (it.isDefault) "Ligado ✓ (o Hélio é o App de navegação)" else "Desligado (os links abrem direto no $browser)" },
            "Link limpo" to if (a?.mode == LinkGate.Mode.ASK) "mostra a folha e espera o seu toque" else "segue direto para o $browser, com um aviso curto do site",
            "Link suspeito" to "para numa folha com o motivo; você decide",
            "O que eu confiro" to "imitação de marca, letras disfarçadas, \"@\" no endereço, encurtador, sem HTTPS, download de programa",
            "O que eu não faço" to "não abro o site, não uso a internet para conferir e não guardo os links que passam",
            "Fica de fora" to "link que tem app próprio (YouTube, Instagram, banco): o Android entrega direto ao app",
            a?.takeIf { it.browser == null }?.let { "Atenção" to "não achei outro navegador instalado: sem ele não há para onde mandar o link" },
        )
    }

    fun answer(raw: String, a: LinksAccess?): Reply {
        val q = n(raw)
        if (wantsAlways(q) || wantsSmart(q)) {
            val m = if (wantsAlways(q)) LinkGate.Mode.ASK else LinkGate.Mode.SMART
            a?.setMode?.invoke(m)
            val text = if (m == LinkGate.Mode.ASK) "Feito: todo link para na folha do Hélio e só abre com o seu toque."
            else "Feito: link limpo segue direto para o ${a?.browser ?: "navegador"}; só o suspeito para na folha."
            val off = if (a != null && !a.isDefault) " Isso só vale quando o Hélio for o App de navegação." else ""
            return Reply(text + off, null, listOf(modeButton(m), statusButton()))
        }
        if (a != null && a.isDefault) {
            return Reply(
                "✓ Os links já passam por mim. Eu confiro o endereço, sem abrir o site, e entrego ao ${a.browser ?: "navegador"}. " +
                    "Para voltar atrás, escolha o ${a.browser ?: "outro navegador"} em Apps padrão › App de navegação.",
                ChatCard("Links pelo Hélio", rows(a), Tone.GOOD, stacked = true),
                listOf(modeButton(a.mode), settingsButton()),
            )
        }
        return Reply(
            "Posso ser o porteiro dos seus links. Escolha o Hélio em Apps padrão › App de navegação: daí todo link que outro app mandar abrir passa por mim primeiro. " +
                "Eu confiro o endereço, sem abrir o site: o limpo segue para o ${a?.browser ?: "navegador"} e o suspeito para, com o motivo.",
            ChatCard("Links pelo Hélio", rows(a), Tone.NEUTRAL, stacked = true),
            listOf(ChatAction("Escolher o Hélio", ChatAction.Kind.LINKS_ROLE), settingsButton()),
        )
    }
}
