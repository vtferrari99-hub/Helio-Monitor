package com.coffeelabs.monitor.assistant

/** Portão de internet visto pela conversa. */
class NetAccess(
    /** (nome interno, nome, ligado?, o que sai) */
    val list: () -> List<NetItem>,
    val set: (String, Boolean) -> Unit,
    val offline: Boolean,
    val setOffline: (Boolean) -> Unit,
    /** Registro: (hora, conector, site, motivo do bloqueio ou null) */
    val log: () -> List<NetLog>,
    val clearLog: () -> Unit,
)

data class NetItem(val id: String, val label: String, val on: Boolean, val what: String, val hosts: String)
data class NetLog(val time: Long, val conn: String, val host: String, val blocked: String?)

/**
 * "Conectores do Hélio", "o que saiu do celular hoje?", "desligar conector cotações",
 * "modo offline" / "ligar internet do Hélio".
 */
object NetSkill {
    private fun has(q: String, vararg w: String) = w.any { it in q }

    fun matches(q: String) = has(q, "conector", "conectores", "internet do helio", "modo offline", "ficar offline", "fica offline", "voltar online", "volta online",
        "o que saiu do celular", "o que saiu do aparelho", "o que voce enviou", "o que voce mandou", "o que voce manda", "registro de internet", "registro da internet",
        "portao de internet", "firewall", "para onde voce manda", "quais sites voce acessa", "quais sites voce usa", "o que sai do celular")

    private val hm get() = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))

    fun answer(q: String, n: NetAccess, now: Long = System.currentTimeMillis()): Reply {
        val off = has(q, "deslig", "desativ", "cortar", "corta ", "bloque", "parar", "pare ")
        val on = !off && has(q, "ligar", "liga ", "ativ", "liber", "voltar", "volta ")
        // ---------- tudo de uma vez ----------
        if (has(q, "modo offline", "ficar offline", "fica offline") || (has(q, "internet do helio") && off)) {
            n.setOffline(true)
            return Reply("Modo offline ligado: não falo mais com nenhum site (clima, GitHub, cotação, Wikipédia, atualização, backup no Drive). A vigia do celular e da casa continua. Para voltar: \"ligar internet do Hélio\".")
        }
        // 1.20.1: ligar abre porta para fora, então é com a digital (na aba APIs); desligar continua valendo na hora
        if (has(q, "voltar online", "volta online") || (has(q, "internet do helio") && on)) {
            return Reply("Ligar a internet do Hélio é com a sua digital. Abri as APIs: toque na chave de cima.", apis = true)
        }
        // ---------- um conector ----------
        val items = n.list()
        if (has(q, "conector") && (off || on)) {
            val target = items.firstOrNull { i -> HelioNorm.of(i.label).split(' ').any { it.length > 3 && it in q } }
                ?: return list(n, "Qual conector? Diga, por exemplo, \"desligar conector cotações\".")
            if (on) return Reply("Ligar o conector ${target.label} é com a sua digital. Abri as APIs: toque nele para ligar.", apis = true)
            n.set(target.id, false)
            return Reply("Conector ${target.label} desligado: não chamo mais ${target.hosts}. Para voltar: \"ligar conector ${target.label.lowercase()}\" (pede a digital).")
        }
        // ---------- registro ----------
        if (has(q, "o que saiu", "o que sai", "o que voce enviou", "o que voce mandou", "registro")) {
            if (has(q, "limpar", "limpa ", "apagar", "apaga ", "zerar")) { n.clearLog(); return Reply("Registro de internet apagado. ✓") }
            val day = now - 24 * 3600_000L
            val log = n.log().filter { it.time >= day }
            if (log.isEmpty()) return Reply("Nas últimas 24 horas eu não falei com nenhum site. ✓")
            val sent = log.filter { it.blocked == null }
            val blocked = log.filter { it.blocked != null }
            val rows = sent.groupBy { it.conn }.map { (c, l) -> "$c: ${l.size} chamada(s)" to l.map { it.host }.distinct().joinToString(", ").take(34) } +
                blocked.takeLast(4).map { "🚫 ${hm.format(java.util.Date(it.time))} ${it.conn}: ${it.blocked}" to "" }
            return Reply(
                "Nas últimas 24 horas: ${sent.size} chamada(s) para ${sent.map { it.host }.distinct().size} site(s)" + (if (blocked.isNotEmpty()) " e ${blocked.size} barrada(s) pelo portão" else "") +
                    ". Em cada uma vai só o mínimo (veja \"conectores\"). " +
                    (if (items.any { it.id == "DRIVE" && it.on }) "Das suas conversas só sai a cópia cifrada do backup, para a pasta do Hélio no seu Drive. Arquivos e câmeras não saem do celular."
                    else "Nada das suas conversas, arquivos ou câmeras sai do celular."),
                ChatCard("O que saiu (24 h)", rows, if (blocked.isNotEmpty()) Tone.NEUTRAL else Tone.GOOD, limit = 8),
            )
        }
        return list(n, if (n.offline) "Modo offline ligado: nenhum conector está falando com a internet." else "Estes são os únicos sites com que eu falo. Fora deles, o portão recusa.")
    }

    private fun list(n: NetAccess, text: String) = Reply(
        text,
        ChatCard("Conectores", n.list().flatMap { i -> listOf("${if (i.on && !n.offline) "✓" else "✕"} ${i.label}" to (if (i.on && !n.offline) "ligado" else "desligado"), "   envia: ${i.what}" to "") }, Tone.NEUTRAL),
        listOf(
            ChatAction("Abrir os Conectores", ChatAction.Kind.ASK, query = "abrir apis"),
            ChatAction("O que saiu hoje?", ChatAction.Kind.ASK, query = "o que saiu do celular hoje?"),
            ChatAction(if (n.offline) "Voltar online" else "Modo offline", ChatAction.Kind.ASK, query = if (n.offline) "ligar internet do Hélio" else "modo offline"),
        ),
    )
}

internal object HelioNorm {
    fun of(s: String): String = com.coffeelabs.monitor.util.HelioText.plain(s)
}
