package com.coffeelabs.monitor.assistant

/**
 * Lê os pedidos do firewall do jeito que a gente fala: "travar acesso a internet do Instagram quando em segundo plano",
 * "corta a net do tiktok", "instagram só com o app aberto", "liberar instagram em segundo plano".
 * Lógica pura (sem Android), para dar para testar.
 */
object FwAsk {

    enum class Kind { BLOCK, UNBLOCK, BG_LIST, IGNORE, UNIGNORE }

    /** [name] = o app como você escreveu (sem acento, minúsculas). [bg] = "só quando não está na tela". */
    data class Ask(val kind: Kind, val name: String = "", val bg: Boolean = false, val bare: Boolean = false)

    private const val BLOCK_V = "(?:bloquear|bloqueia|bloqueie|cortar|corta|corte|tirar|tira|tire|travar|trava|trave|barrar|barra|barre|" +
        "impedir|impede|impeca|proibir|proibe|proiba|segurar|segura|segure|desligar|desliga|desligue|negar|nega|negue)"
    private const val UNBLOCK_V = "(?:liberar|libera|libere|desbloquear|desbloqueia|desbloqueie|devolver|devolve|devolva|destravar|destrava|destrave|" +
        "soltar|solta|solte|permitir|permite|permita|religar|religa|religue)"
    private const val NET = "(?:(?:o |a )?(?:acesso (?:a |de |na |da )?(?:(?:a )?internet|rede|net)|internet|net|rede|acesso|conexao|dados(?: moveis)?))"
    private const val OF = "(?:do|da|dos|das|de|no|na|para o|para a|pro|pra|ao)"

    private val netRx = Regex("^(?:h[eé]lio )?(?:voce )?(?:pode )?($BLOCK_V|$UNBLOCK_V) $NET $OF (?:o |a )?(?:app |aplicativo )?(.+)$")
    private val fwRx = Regex("^(?:h[eé]lio )?($BLOCK_V|$UNBLOCK_V) (?:o |a )?(?:app |aplicativo )?(.+?) no firewall$")
    private val bareRx = Regex("^(?:h[eé]lio )?($BLOCK_V|$UNBLOCK_V) (?:o |a )?(?:app |aplicativo )?(.+)$")
    private val onlyOpenRx = Regex(
        "^(?:h[eé]lio )?(?:deixar |deixa |deixe )?(?:(?:a )?(?:internet|net|acesso a internet) (?:do|da) )?(?:o |a )?(?:app |aplicativo )?(.+?) " +
            "(?:so|somente|apenas) (?:com o app aberto|com ele aberto|com o aplicativo aberto|quando (?:estiver |ta |esta )?(?:aberto|na tela|usando)|em primeiro plano|na tela|aberto)$",
    )
    private val listRx = Regex(
        "\\b(?:quem|quais apps|que apps|qual app|quais aplicativos|algum app|tem app)\\b.*\\b(?:usa|usam|usou|usando|tenta|tentam|tentou|tentaram|acessa|acessam|sai|saem|saiu|" +
            "gasta|gastam|gastou|gastando|consome|consomem|consumiu|consumindo|puxa|puxam|puxando)\\b.*\\b(?:segundo plano|escondido|fora da tela|background)\\b" +
            "|^(?:apps|aplicativos) (?:so )?em (?:primeiro|segundo) plano(?: no firewall)?$|^segundo plano no firewall$|^tentativas em segundo plano$" +
            "|^(?:consumo|gasto|uso)(?: de internet| de dados)? (?:em|no) segundo plano(?: hoje)?$|^internet em segundo plano(?: hoje)?$",
    )
    private const val ABOUT = "(?: (?:do|da|dos|das|sobre o|sobre a|sobre|o|a))?"
    private const val BGSUF = "(?: (?:em|no) seg\\w{0,5} plano| fora da tela| escondido| gastando(?: internet)?(?: em segundo plano)?)"
    private val ignoreRx = Regex("^(?:h[eé]lio )?(?:ignorar|ignora|ignore)$ABOUT (.+?)$BGSUF$")
    private val stopRx = Regex("^(?:h[eé]lio )?(?:parar de avisar|para de avisar|pare de avisar|nao avisar mais|nao me avise mais|nao precisa avisar)$ABOUT (.+?)$BGSUF$")
    private val againRx = Regex("^(?:h[eé]lio )?(?:voltar a avisar|volta a avisar|voltar a vigiar|avisar de novo|avisa de novo|pode avisar)$ABOUT (.+?)$BGSUF$")

    /** Frases de "quando não está na tela". */
    private val bgRx = Regex(
        "\\s*\\b(?:(?:quando|enquanto|se) (?:ele |ela |o app )?(?:estiver |esta |ta |ficar |for |tiver )?(?:em|no) (?:seg\\w{0,5} plano|background)" +
            "|(?:em|no) (?:seg\\w{0,5} plano|background)" +
            "|quando (?:eu )?nao (?:estiver |tiver |to |estou |esta |ta )?(?:usando(?: ele| o app)?|com ele aberto|com o app aberto|nele|aberto|na tela)" +
            "|fora (?:do app|da tela)" +
            "|quando (?:ele |o app )?(?:estiver |ta |esta |for )?(?:fechado|minimizado)" +
            "|quando (?:eu )?(?:fechar|sair|minimizar)(?: (?:o app|dele|ele|do app))?" +
            "|minimizado|por tras)\\b",
    )

    private fun norm(s: String): String =
        com.coffeelabs.monitor.util.HelioText.plain(s)
            .replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun tidy(name: String): String = name
        .replace(Regex("\\s+(?:tambem|tb|tbm|por favor|pfv|h[eé]lio|agora|pra mim|para mim)$"), "")
        .replace(Regex("\\s+(?:tambem|tb|tbm|por favor|pfv|h[eé]lio|agora|pra mim|para mim)$"), "")
        .trim()

    private fun isUnblock(verb: String) = Regex("^$UNBLOCK_V$").matches(verb)

    /**
     * null = a frase não é pedido de internet de app. [inRoom] = você está no chat Firewall (lá basta "bloquear instagram").
     * Um nome que não é app instalado é descartado depois, por quem conhece os apps.
     */
    fun parse(raw: String, inRoom: Boolean = false): Ask? {
        val q = norm(raw)
        if ("internet do helio" in q || "conector" in q) return null
        if (listRx.containsMatchIn(q)) return Ask(Kind.BG_LIST)
        (ignoreRx.matchEntire(q) ?: stopRx.matchEntire(q))?.let { m -> tidy(m.groupValues[1]).takeIf { it.isNotEmpty() }?.let { return Ask(Kind.IGNORE, it) } }
        againRx.matchEntire(q)?.let { m -> tidy(m.groupValues[1]).takeIf { it.isNotEmpty() }?.let { return Ask(Kind.UNIGNORE, it) } }
        onlyOpenRx.matchEntire(q)?.let { m -> return Ask(Kind.BLOCK, tidy(m.groupValues[1]), bg = true) }
        val bg = bgRx.containsMatchIn(q)
        val plain = q.replace(bgRx, " ").replace(Regex("\\s+"), " ").trim()
        (netRx.matchEntire(plain) ?: fwRx.matchEntire(plain))?.let { m ->
            val name = tidy(m.groupValues[2])
            if (name.isEmpty()) return null
            return Ask(if (isUnblock(m.groupValues[1])) Kind.UNBLOCK else Kind.BLOCK, name, bg)
        }
        // sem "internet": só com "em segundo plano" ou dentro do chat Firewall ("bloquear instagram")
        if (bg || inRoom) bareRx.matchEntire(plain)?.let { m ->
            val name = tidy(m.groupValues[2])
            if (name.isEmpty() || name.split(' ').size > 4) return null
            // "liberar espaço", "liberar memórias", "desligar firewall", "desligar wifi": não são apps
            if (Regex("^(?:o |a |as |os )?(?:espaco|memoria|memorias|lembrancas|armazenamento|github|cofre|gavetas?|tela|celular|firewall|bloqueio|wi ?fi|bluetooth|nfc|voz|escuta|guarda|radar|storage|h[eé]lio|modo)\\b").containsMatchIn(name)) return null
            return Ask(if (isUnblock(m.groupValues[1])) Kind.UNBLOCK else Kind.BLOCK, name, bg, bare = true)
        }
        return null
    }
}
