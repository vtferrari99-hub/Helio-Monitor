package com.coffeelabs.monitor.data

/**
 * Portas abertas de um app, uma a uma, com o risco de cada uma. "Porta" = componente que outro app consegue chamar
 * sem precisar de permissão. Aberta não é falha por si só; o risco depende do tipo:
 * 🟢 normal (ícone, compartilhar, aviso do sistema) · 🟡 atenção (link de fora, serviço ou receptor que qualquer app aciona,
 * provedor de dados sem permissão) · 🔴 séria (provedor de dados sem permissão num app de FORA da loja).
 * Provedor aberto é comum em app grande, que confere no próprio código quem pede (o Hélio não vê isso sem atacar o app):
 * por isso só vira 🔴 quando o app não passou por loja oficial (decisão do dono, 23/11: o 🔴 em tudo virava barulho).
 * Lógica pura (sem Android), para dar para testar.
 */
object PortsLogic {

    enum class Risk(val icon: String, val label: String) { LOW("🟢", "normal"), MEDIUM("🟡", "atenção"), HIGH("🔴", "séria") }

    /** Uma porta. [what] = o que ela faz, em palavras; [detail] = o link, a ação ou o nome do componente. */
    data class Port(val kind: String, val what: String, val detail: String, val risk: Risk, val why: String)

    /** Componente aberto segundo o Android (exportado e sem permissão). [kind] = activity/service/receiver/provider. */
    data class Open(val kind: String, val name: String, val authority: String? = null)

    private const val MAIN = "android.intent.action.MAIN"
    private const val LAUNCHER = "android.intent.category.LAUNCHER"
    private const val VIEW = "android.intent.action.VIEW"
    private const val BROWSABLE = "android.intent.category.BROWSABLE"
    private val SHARE = setOf("android.intent.action.SEND", "android.intent.action.SEND_MULTIPLE")

    /** Avisos que só o sistema consegue mandar: outro app não aciona o receptor por eles. */
    private fun systemOnly(action: String) = action.startsWith("android.intent.action.") || action.startsWith("android.net.") ||
        action.startsWith("android.bluetooth.") || action.startsWith("android.app.action.") || action.startsWith("android.provider.Telephony.") ||
        action.startsWith("android.appwidget.action.") || action.startsWith("com.android.vending.INSTALL_REFERRER") || action.startsWith("android.media.")

    private fun short(name: String) = name.substringAfterLast('.')

    private fun shortAction(a: String) = a.substringAfterLast('.')

    private fun link(d: ManifestLogic.Data): String? {
        val s = d.scheme ?: return null
        return buildString {
            append(s).append("://")
            d.host?.let { append(it.takeIf { h -> !h.startsWith("@") } ?: "(nome no app)") }
            d.path?.let { append(if (it.startsWith("/")) it else "/$it") }
        }
    }

    /** As portas de um app. [open] vem do Android (a verdade sobre aberto/fechado); [manifest] traz os filtros de cada um. */
    /** Pacote de atalho de site do Chrome ("Adicionar à tela inicial"). */
    const val WEBAPK_PREFIX = "org.chromium.webapk."

    /**
     * [outside] = app instalado por fora da loja (APK baixado de site, recebido…): provedor aberto nele vira 🔴.
     * [webApk] = atalho de site do Chrome: as portas dele são as que todo atalho tem (o Chrome usa), viram 🟢 explicadas.
     */
    fun classify(open: List<Open>, manifest: List<ManifestLogic.Component>, outside: Boolean = false, webApk: Boolean = false): List<Port> {
        val byName = manifest.associateBy { it.name }
        val out = ArrayList<Port>()
        for (o in open) {
            val c = byName[o.name]
            val filters = c?.filters.orEmpty()
            val std = if (webApk && o.kind != "receiver") webApkPort(o, filters) else null
            if (std != null) { out += std; continue }
            when (o.kind) {
                "provider" -> out += Port(
                    "Provedor de dados", "Dados abertos a outros apps", "content://${o.authority ?: c?.authorities ?: short(o.name)}",
                    if (outside) Risk.HIGH else Risk.MEDIUM,
                    if (outside) "App de fora da loja com dados abertos: qualquer app pode pedir os dados dele por aqui, sem permissão."
                    else "Outro app pode pedir dados por aqui sem permissão. Muitos apps conferem no código quem pede; isso eu não consigo ver.",
                )
                "service" -> out += Port(
                    "Serviço", "Qualquer app pode acionar", filters.flatMap { it.actions }.firstOrNull()?.let(::shortAction) ?: short(o.name), Risk.MEDIUM,
                    "Outro app consegue mandar ele fazer algo em segundo plano.",
                )
                "receiver" -> {
                    val actions = filters.flatMap { it.actions }
                    if (actions.isNotEmpty() && actions.all(::systemOnly)) out += Port(
                        "Receptor", "Escuta aviso do sistema", actions.take(2).joinToString(", ") { shortAction(it) }, Risk.LOW,
                        "Só o Android manda esses avisos.",
                    ) else out += Port(
                        "Receptor", "Qualquer app pode acionar", actions.firstOrNull { !systemOnly(it) }?.let(::shortAction) ?: short(o.name), Risk.MEDIUM,
                        "Outro app consegue disparar uma ação dele.",
                    )
                }
                else -> { // tela
                    if (c == null) {
                        // manifesto ilegível: não dá para saber o que ela aceita
                        out += Port("Tela", "Tela aberta a outros apps", short(o.name), Risk.LOW, "Não deu para ler o que ela aceita.")
                        continue
                    }
                    val launcher = filters.any { MAIN in it.actions && LAUNCHER in it.categories }
                    val share = filters.any { f -> f.actions.any { it in SHARE } }
                    val links = filters.filter { VIEW in it.actions && BROWSABLE in it.categories }.flatMap { it.data }.mapNotNull(::link).distinct()
                    val web = links.filter { it.startsWith("http://") || it.startsWith("https://") }
                    val own = links - web.toSet()
                    var added = false
                    if (launcher) { out += Port("Tela", "Abre o app (ícone)", short(o.name), Risk.LOW, "É a porta de entrada normal do app."); added = true }
                    if (share) { out += Port("Tela", "Recebe compartilhamento", short(o.name), Risk.LOW, "Recebe o que você compartilha com ele."); added = true }
                    own.take(4).forEach { out += Port("Tela", "Abre por link próprio", it, Risk.MEDIUM, "Um link mandado por alguém pode abrir essa tela com dados escolhidos por quem mandou."); added = true }
                    web.take(4).forEach { out += Port("Tela", "Abre por link da web", it, Risk.MEDIUM, "Um link de site pode abrir o app direto nessa tela."); added = true }
                    if (!added) out += if (filters.isEmpty()) Port(
                        "Tela", "Tela aberta sem filtro", short(o.name), Risk.MEDIUM, "Qualquer app consegue abrir essa tela direto.",
                    ) else Port(
                        "Tela", "Recebe pedido de outros apps", filters.flatMap { it.actions }.firstOrNull()?.let(::shortAction) ?: short(o.name), Risk.LOW,
                        "Pedido comum entre apps.",
                    )
                }
            }
        }
        return out.sortedByDescending { it.risk.ordinal }
    }

    /** Portas padrão de todo atalho de site do Chrome. null = não é das padrão (segue a régua normal). */
    private fun webApkPort(o: Open, filters: List<ManifestLogic.Filter>): Port? = when (o.kind) {
        "provider" -> Port("Provedor de dados", "Imagem de abertura do site", "content://${o.authority ?: short(o.name)}", Risk.LOW,
            "Todo atalho do Chrome tem: entrega só a imagem de abertura do site para o Chrome.")
        "service" -> Port("Serviço", "O Chrome confere o atalho", filters.flatMap { it.actions }.firstOrNull()?.let(::shortAction) ?: short(o.name), Risk.LOW,
            "Todo atalho do Chrome tem: é como o Chrome confirma que o atalho é dele.")
        else -> {
            val links = filters.filter { VIEW in it.actions }.flatMap { it.data }.mapNotNull(::link).filter { it.startsWith("https://") }.distinct()
            when {
                links.isNotEmpty() -> Port("Tela", "Páginas do site no atalho", links.first(), Risk.LOW, "As páginas desse site abrem no atalho em vez do navegador.")
                filters.any { MAIN in it.actions } -> Port("Tela", "Abre o atalho (ícone)", short(o.name), Risk.LOW, "É a porta de entrada normal do atalho.")
                else -> null
            }
        }
    }

    const val LINK_OWN = "Link próprio: "
    const val LINK_WEB = "Link da web: "

    /** Link que dá para chamar do jeito que está (sem curinga e sem nome guardado em recurso do app). */
    fun callableLink(link: String): Boolean =
        link.length <= 200 && '*' !in link && "(nome no app)" !in link && !link.any { it.isWhitespace() } &&
            Regex("^[a-z][a-z0-9+.-]{1,30}://[^/@]*(/.*)?$").matches(link)

    /**
     * Portas de link que o Hélio consegue chamar (aba APIs › Validar app): "Link próprio: meuapp://pagar",
     * "Link da web: https://app.com/convite". Chamar só abre o app nesse link; nada é enviado.
     */
    fun doors(ports: List<Port>): List<String> = ports.mapNotNull { p ->
        when {
            p.what == "Abre por link próprio" && callableLink(p.detail) -> LINK_OWN + p.detail
            p.what == "Abre por link da web" && callableLink(p.detail) -> LINK_WEB + p.detail
            else -> null
        }
    }.distinct().take(8)

    /** "5 portas: 2 🟢, 2 🟡, 1 🔴". */
    fun tally(ports: List<Port>): String {
        val n = ports.groupingBy { it.risk }.eachCount()
        return Risk.values().filter { (n[it] ?: 0) > 0 }.joinToString(", ") { "${n[it]} ${it.icon}" }
    }
}
