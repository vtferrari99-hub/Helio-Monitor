package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.MeshLogic
import com.coffeelabs.monitor.data.WifiCheck

/** "Esse Wi-Fi é seguro?", "validar wi-fi", "varredura na rede", "parar aviso de wi-fi". */
object WifiSkill {

    const val TOPIC = "Esse Wi-Fi é seguro?"

    /** 1.75.0: "minha rede é mesh?", "é em malha?", "quantos pontos tem meu wi-fi?", "igual ao deco". */
    private val meshRx = Regex("\\b(?:mesh|malha|deco)\\b|quantos pontos|pontos de acesso|pontos do (?:wi-?fi|roteador)")

    fun aboutMesh(q: String): Boolean = meshRx.containsMatchIn(q)

    fun matches(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        if (aboutMesh(q) && Regex("wi-?fi|\\brede\\b|roteador|mesh|malha|pontos").containsMatchIn(q)) return true
        return (has("wi-fi", "wifi", "rede", "roteador") &&
            // "verifi" pega "verifica", "verificar" e também "verifique" (que não tem "verific")
            has("segur", "valid", "verifi", "cheque", "confer", "analis", "confi", "checa", "checar", "perig", "golpe", "clonad", "falso", "falsa", "varredura", "teste", "testar", "scan", "aviso", "avisar", "avise", "protegid")) ||
            has("esse wi-fi", "este wi-fi", "essa rede", "nessa rede", "nesse wi-fi")
    }

    private val bareSafetyRx = Regex(
        "^(?:e ai |mas |h[eé]lio )?(?:e |ele |ela |isso |essa |esse |aqui )?(?:e |eh |esta |ta |parece |sera que e |sera que esta )?(?:mesmo |bem )?" +
            "(?:segur[oa]|confiavel|perigos[oa]|arriscad[oa]|protegid[oa])(?: mesmo| aqui| agora| usar| de usar)?$" +
            "|^(?:posso|da pra|da para|devo) (?:confiar|usar|ficar tranquilo)(?: nel[ea]| nisso| aqui)?$" +
            "|^tem (?:algum )?(?:risco|perigo)(?: nel[ea]| nisso| aqui)?$",
    )

    /** "é seguro?", "tá seguro?", "posso confiar?", "tem risco?": pergunta de segurança sem dizer do quê. */
    fun isBareSafety(q: String): Boolean = bareSafetyRx.matches(q.trim())

    /** A pergunta anterior era sobre o Wi-Fi ou a rede? (então o "é seguro?" que vem depois é sobre ele) */
    fun aboutNetwork(previous: String?): Boolean =
        previous != null && Regex("wi-?fi|\\brede\\b|roteador|internet|\\bsinal\\b|conexao|conectad").containsMatchIn(previous)

    fun answer(q: String, r: WifiCheck.Report, hasLocation: Boolean, watchOn: Boolean, setWatch: (Boolean) -> Unit): Reply {
        fun has(vararg w: String) = w.any { it in q }
        if (has("aviso", "avisar", "avise") && has("para", "pare", "deslig", "desativ", "nao quero")) {
            setWatch(false)
            return Reply("Ok, não te aviso mais a cada Wi-Fi. Você ainda pode perguntar \"esse Wi-Fi é seguro?\" quando quiser.")
        }
        if (has("aviso", "avisar", "avise") && has("liga", "ativ", "volta", "sempre", "toda vez")) {
            setWatch(true)
            return Reply("Combinado ✓ Toda vez que você conectar num Wi-Fi, eu faço a varredura da rede e te aviso com um pop-up.")
        }
        if (!r.connected) return Reply("Você não está num Wi-Fi agora. Quando conectar, eu faço a varredura e te aviso" + if (watchOn) " sozinho." else ". Peça \"avise a cada Wi-Fi\" para ligar o aviso automático.")
        val name = r.ssid?.let { "\"$it\"" } ?: "este Wi-Fi"
        val meshHead = r.mesh?.takeIf { aboutMesh(q) }?.let { MeshLogic.headline(it) + " " }.orEmpty()
        val head = meshHead + when (r.level) {
            WifiCheck.Level.SAFE -> "✓ $name parece seguro."
            WifiCheck.Level.CAUTION -> "⚠️ $name pede cuidado."
            WifiCheck.Level.DANGER -> "🚨 $name é perigoso. Evite banco e senhas aqui" + if (!r.vpn) ", ou ligue uma VPN." else "."
        }
        val rows = buildList {
            add("Rede" to (r.ssid ?: "nome oculto"))
            add("Senha da rede" to r.security)
            add("Internet" to when { r.captive -> "⚠️ página de login"; r.validated -> "✓ confirmada"; else -> "⚠️ não confirmada" })
            add("Proxy" to (r.proxy?.let { "⚠️ $it" } ?: "nenhum ✓"))
            add("DNS privado" to (r.privateDns ?: "desligado"))
            add("VPN" to if (r.vpn) "✓ ligada" else "desligada")
            add("Sinal" to "${r.signal} · ${r.band} · ${r.speed}")
            r.mesh?.let { addAll(MeshLogic.rows(it)) }
            r.gateway?.let { add("Roteador" to it) }
            if (r.dns.isNotEmpty()) add("Servidores DNS" to r.dns.joinToString(", "))
            r.risks.forEach { add(it to "") }
        }
        val actions = buildList {
            if (r.level != WifiCheck.Level.SAFE) add(ChatAction("Trocar de rede", ChatAction.Kind.FIX, fix = FixAction.WIFI_PANEL))
            if (!r.vpn && r.level != WifiCheck.Level.SAFE) add(ChatAction("Ligar VPN", ChatAction.Kind.FIX, fix = FixAction.VPN))
            if (!hasLocation) add(ChatAction("Ver nome da rede", ChatAction.Kind.LOCATION))
        }
        val foot = buildString {
            if (!hasLocation) append(" Para eu ver o nome da rede, contar os pontos da malha e detectar Wi-Fi clonado, o Android pede a permissão de localização (uso só para isso).")
            else if (r.mesh == null && aboutMesh(q)) append(" Não consegui ouvir os pontos agora (o Android limita as varreduras): tente de novo em 1 minuto.")
            if (!watchOn) append(" Quer que eu faça isso toda vez que conectar? Diga \"avise a cada Wi-Fi\".")
        }
        return Reply(head + foot, ChatCard("Varredura do Wi-Fi", rows, when (r.level) { WifiCheck.Level.SAFE -> Tone.GOOD; WifiCheck.Level.CAUTION -> Tone.NEUTRAL; else -> Tone.BAD }), actions)
    }
}
