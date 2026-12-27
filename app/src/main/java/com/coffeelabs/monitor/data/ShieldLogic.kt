package com.coffeelabs.monitor.data

/** Um app com poder sobre a tela ou sobre o aparelho. */
data class PowerApp(val pkg: String, val label: String, val system: Boolean, val cert: String?)

/** O que o Hélio sabe de si mesmo agora. */
data class IntegrityFacts(
    /** SHA-256 do certificado que assinou o Hélio instalado (null = não deu para ler). */
    val certSha256: String?,
    /** Versão de verdade (release); numa versão de desenvolvimento a assinatura e a depuração não contam. */
    val release: Boolean,
    val debugger: Boolean,
    val debuggable: Boolean,
    /** Ferramentas de "gancho" achadas dentro do Hélio (Frida, Xposed/LSPosed, Substrate...). */
    val hooks: List<String>,
)

enum class ThreatKind { SCREEN_READER, ADMIN, SIGNATURE, DEBUGGER, HOOK }

data class Threat(
    val kind: ThreatKind,
    val title: String,
    val detail: String,
    val pkg: String? = null,
    /** Chave para "conheço, pode liberar" (com a digital). null = não dá para liberar (só resolvendo a causa). */
    val allowKey: String? = null,
)

/**
 * Escudo da Wallet (1.14.0). Lógica pura, testada.
 *
 * A Wallet para de assinar (enviar, trocar, ligar rede) e de mostrar a frase secreta quando:
 * - Um app de fora do sistema está com a ACESSIBILIDADE ligada (pode ler a tela e tocar por você: é o recurso
 *   que os golpes bancários usam) ou é ADMINISTRADOR do aparelho, e você ainda não disse, com a digital, que conhece.
 *   A liberação vale para aquele app com aquela assinatura: se ele trocar de assinatura, pergunta de novo.
 * - O próprio Hélio não está inteiro: assinado por outra chave, com depurador ligado ou com ferramenta de gancho
 *   (Frida, Xposed, LSPosed...) dentro dele. Isso não se libera: só resolvendo (reinstalar a versão oficial).
 *
 * Limite honesto: quem tem o celular com root e controle total consegue tirar esta conferência. Ela é uma
 * barreira a mais, não uma garantia. A digital em cada assinatura continua valendo.
 */
object ShieldLogic {
    /** Certificado da versão oficial do Hélio (o mesmo das releases do GitHub). Chave própria do Hélio, separada da do Zeus. SHA-1 F4:8D:E7:C5:...:20:16. */
    const val RELEASE_CERT_SHA256 = "5a71c7a2562719f04b2c3eacb736cfd9a015cb2a69f0692e5b3f630f98404532"

    fun allowKey(kind: ThreatKind, pkg: String, cert: String?) = "${kind.name}:$pkg:${cert ?: "?"}"

    fun threats(self: String, screen: List<PowerApp>, admins: List<PowerApp>, allowed: Set<String>, f: IntegrityFacts): List<Threat> {
        val out = ArrayList<Threat>()
        if (f.release && f.certSha256 != null && !f.certSha256.equals(RELEASE_CERT_SHA256, ignoreCase = true)) out += Threat(
            ThreatKind.SIGNATURE, "Este Hélio não é o oficial",
            "Ele foi assinado por outra chave. Pode ser uma cópia modificada. Não use a Wallet nele: instale de novo pela release oficial e restaure a carteira pelas palavras.",
        )
        if (f.debugger || (f.release && f.debuggable)) out += Threat(
            ThreatKind.DEBUGGER, "Depurador ligado no Hélio",
            "Alguém pode estar lendo a memória do Hélio. Desligue a depuração USB (Opções do desenvolvedor) e abra o Hélio de novo.",
        )
        if (f.hooks.isNotEmpty()) out += Threat(
            ThreatKind.HOOK, "Ferramenta de gancho dentro do Hélio",
            "Achei ${f.hooks.joinToString(", ")} rodando dentro do Hélio. Esse tipo de ferramenta lê e muda o que o app faz. Não use a Wallet neste aparelho até remover.",
        )
        for (a in screen.filter { !it.system && it.pkg != self }) {
            val k = allowKey(ThreatKind.SCREEN_READER, a.pkg, a.cert)
            if (k !in allowed) out += Threat(
                ThreatKind.SCREEN_READER, "${a.label} pode ler a sua tela",
                "Está com a Acessibilidade ligada: vê tudo o que aparece e toca por você. Se não foi você que ligou, desligue em Acessibilidade.",
                a.pkg, k,
            )
        }
        for (a in admins.filter { !it.system && it.pkg != self }) {
            val k = allowKey(ThreatKind.ADMIN, a.pkg, a.cert)
            if (k !in allowed) out += Threat(
                ThreatKind.ADMIN, "${a.label} é administrador do aparelho",
                "Pode bloquear a tela, apagar dados e dificultar a própria remoção. Se não reconhece, tire em Configurações › Segurança › Apps de administrador.",
                a.pkg, k,
            )
        }
        return out
    }

    /** O que o Hélio fala quando a assinatura é barrada. null = pode seguir. */
    fun gateText(t: List<Threat>): String? {
        val first = t.firstOrNull() ?: return null
        val more = if (t.size > 1) " (e mais ${t.size - 1})" else ""
        return "Wallet em modo seguro: ${first.title.replaceFirstChar { it.lowercase() }}$more. Assinar e ver a frase ficam parados até resolver, no aviso do alto da Wallet."
    }

    /** Integridade só (para trancar as Gavetas): assinatura, depurador e ganchos. Apps com acessibilidade não contam aqui. */
    fun integrityOnly(t: List<Threat>) = t.filter { it.kind == ThreatKind.SIGNATURE || it.kind == ThreatKind.DEBUGGER || it.kind == ThreatKind.HOOK }

    private val mapMarks = listOf(
        "frida" to "Frida", "gum-js" to "Frida", "linjector" to "Frida", "gadget" to "Frida",
        "xposed" to "Xposed", "lspd" to "LSPosed", "lsposed" to "LSPosed", "edxp" to "EdXposed",
        "substrate" to "Substrate", "riru" to "Riru", "zygisk" to "Zygisk",
    )
    private val threadMarks = listOf("gum-js-loop" to "Frida", "gmain" to "Frida", "gdbus" to "Frida", "pool-frida" to "Frida", "linjector" to "Frida")

    /**
     * Ganchos achados. [maps] = /proc/self/maps; [threads] = nomes das threads do Hélio; [classes] = classes de gancho
     * que carregaram; [stack] = nomes de classes de uma pilha de chamadas do próprio Hélio.
     */
    fun hooks(maps: String, threads: List<String>, classes: List<String>, stack: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        val low = maps.lowercase()
        mapMarks.forEach { (m, name) -> if (m in low) out += name }
        threads.forEach { t -> threadMarks.forEach { (m, name) -> if (t.trim().equals(m, ignoreCase = true) || (m.length > 5 && m in t.lowercase())) out += name } }
        if (classes.any { "xposed" in it.lowercase() }) out += "Xposed"
        if (stack.any { "xposed" in it.lowercase() || "lsphooker" in it.lowercase() || "edhooker" in it.lowercase() }) out += "Xposed"
        return out.toList()
    }
}
