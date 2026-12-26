package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook

/**
 * Mapa de portas de um app: por onde outros apps (inclusive o Hélio) conseguem chamá-lo.
 * [doors] = portas úteis achadas ("Tocar por busca", "Link próprio: spotify:").
 * Contadores = componentes abertos a outros apps sem exigir permissão (-1 = o Android não deixou ler).
 */
data class PortsReport(
    val pkg: String, val label: String, val doors: List<String>, val screens: Int, val services: Int, val receivers: Int, val providers: Int,
    /** Cada porta aberta, com o risco (lida do manifesto do app). Vazio = não deu para ler o manifesto. */
    val ports: List<com.coffeelabs.monitor.data.PortsLogic.Port> = emptyList(),
) {
    val open: Int get() = listOf(screens, services, receivers, providers).filter { it > 0 }.sum()
}

class PortsAccess(
    /** Acha um app instalado pelo nome falado: (pacote, nome). */
    val find: (spoken: String) -> Pair<String, String>?,
    /** Lê as portas do app. Leitura local: nada sai do celular. */
    val read: (pkg: String, label: String) -> PortsReport?,
)

/**
 * "portas do spotify", "o spotify tem api aberta?", "api do spotify", "mapa de portas do instagram",
 * "quais links o spotify aceita?".
 * Serve para duas coisas: saber o que o Hélio consegue acionar direto no app, e ver o quanto ele fica exposto.
 */
object PortsSkill {
    private const val Z = "^(?:h[eé]lio )?"
    private const val ART = "(?:o |a |os |as |app |aplicativo |do |da |no |na )*"
    private const val THING = "(?:portas?|apis?|entradas?|links?)(?: abert[ao]s?)?"
    private val ofRx = Regex("$Z(?:quais (?:sao )?(?:as |os )?|ver |mostrar |mostra |mapa de |mapa das |mapa d[eo]s? )?$THING (?:d[oae]|no|na|que) $ART(.+?)(?: (?:tem|aceita|possui|usa))?$")
    private val whichRx = Regex("$Z(?:quais|que) (?:sao )?(?:as |os )?$THING $ART(.+?) (?:tem|aceita|possui|usa)$")
    private val hasRx = Regex("$Z$ART(.+?) (?:tem|possui|aceita|usa) (?:alguma |uma |quais )?$THING$")

    fun target(raw: String): String? {
        val q = ChatBook.norm(raw)
        if (raw.length > 80) return null
        val t = (ofRx.find(q) ?: whichRx.find(q) ?: hasRx.find(q))?.groupValues?.get(1)?.trim() ?: return null
        // "portas do roteador", "api do github", "links da mensagem" têm dono em outros comandos
        return t.takeIf { it.isNotBlank() && it.split(' ').size <= 4 && it !in setOf("roteador", "modem", "wifi", "wi fi", "rede", "github", "mensagem", "celular", "aparelho", "helio", "casa", "kotlin", "java") }
    }

    /** Cada porta aberta, uma por linha, com o risco (🟢 normal, 🟡 atenção, 🔴 séria). */
    fun detailed(r: PortsReport): Reply {
        val ps = r.ports
        val high = ps.filter { it.risk == com.coffeelabs.monitor.data.PortsLogic.Risk.HIGH }
        val medium = ps.filter { it.risk == com.coffeelabs.monitor.data.PortsLogic.Risk.MEDIUM }
        val worst = when {
            high.isNotEmpty() -> "🔴 ${high.size} séria(s): ${high.first().why}"
            medium.isNotEmpty() -> "🟡 ${medium.size} de atenção: ${medium.first().why}"
            else -> "Todas são portas normais."
        }
        val rows = ps.map { "${it.risk.icon} ${it.what}: ${it.detail}" to "" } + r.doors.map { it to "aberta" }
        return Reply(
            "${r.label}: ${ps.size} porta(s) aberta(s) (${com.coffeelabs.monitor.data.PortsLogic.tally(ps)}). $worst " +
                "Aberta não é falha por si só: eu mostro por onde outros apps chegam nele, não testo se dá para explorar.",
            ChatCard("Portas abertas · ${r.label.take(24)}", rows, if (high.isNotEmpty()) Tone.BAD else Tone.NEUTRAL, limit = 10),
            actions(r),
        )
    }

    /** Os "toques" nas portas: conferir ou abrir os links e testar a conexão com o app. */
    fun actions(r: PortsReport): List<ChatAction> = buildList {
        val links = r.ports.map { it.detail }
        links.firstOrNull { it.startsWith("https://") }?.let { l ->
            val url = l.substringBefore('*').ifBlank { l }
            add(ChatAction("Conferir link", ChatAction.Kind.ASK, query = "verifica esse link $url"))
            add(ChatAction("Abrir site", ChatAction.Kind.LINK, url = url))
        }
        links.firstOrNull { !it.startsWith("http") && "://" in it && com.coffeelabs.monitor.data.PortsLogic.callableLink(it) }?.let { l ->
            add(ChatAction("Abrir no app", ChatAction.Kind.ASK, query = "abrir link do ${r.label.lowercase()}: $l"))
        }
        add(ChatAction("Testar conexão", ChatAction.Kind.ASK, query = "testar conexão com o ${r.label}"))
    }

    fun answer(raw: String, p: PortsAccess?): Reply? {
        val t = target(raw) ?: return null
        if (p == null) return null
        val (pkg, label) = runCatching { p.find(t) }.getOrNull() ?: return null
        val r = runCatching { p.read(pkg, label) }.getOrNull() ?: return Reply("Não consegui ler as portas do $label agora.", failed = true)
        fun n(v: Int) = if (v < 0) "não deu para ler" else v.toString()
        if (r.ports.isNotEmpty()) return detailed(r)
        val rows = r.doors.map { it to "aberta" } + listOf(
            "Telas abertas a outros apps" to n(r.screens),
            "Serviços abertos" to n(r.services),
            "Receptores abertos" to n(r.receivers),
            "Provedores de dados abertos" to n(r.providers),
        )
        val doors = when (r.doors.size) { 0 -> "nenhuma porta de comando que eu conheça"; 1 -> "1 porta de comando"; else -> "${r.doors.size} portas de comando" }
        return Reply(
            "$label: $doors e ${r.open} componente(s) aberto(s) sem exigir permissão. Aberto não é falha por si só: é por onde outros apps conseguem chamar esse.",
            ChatCard("Portas · $label", rows, if (r.providers > 0) Tone.BAD else Tone.NEUTRAL, limit = 8),
        )
    }
}
