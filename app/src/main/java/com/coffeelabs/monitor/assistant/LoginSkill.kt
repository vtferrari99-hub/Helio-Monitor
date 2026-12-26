package com.coffeelabs.monitor.assistant

/** Login do dono (conta Google) visto pela conversa. */
class LoginAccess(
    val state: () -> LoginState,
    /** Liga/desliga o lembrete "você ainda não entrou com o Google". */
    val setRemind: (Boolean) -> Unit = {},
)

data class LoginState(
    /** E-mail do dono já mascarado ("vi***@gmail.com"), ou null se ainda não há dono. */
    val owner: String?,
    val since: Long,
    /** Última vez que o Google confirmou que é o dono (0 = só no primeiro login). */
    val lastOk: Long,
    val offline: Boolean,
    /** O lembrete diário de "ainda não entrou" está ligado? */
    val remindOn: Boolean = true,
)

/**
 * "login", "entrar com o google", "quem é o dono?", "confirmar que sou eu", "sair da conta".
 * Entrar e sair acontecem sempre por botão (digital/PIN + tela do Google), nunca só pela conversa.
 */
object LoginSkill {
    private fun has(q: String, vararg w: String) = w.any { it in q }

    /** Assuntos de outros apps e contas ("login do instagram", "conta do github"): não é com o dono do Hélio. */
    private val elsewhere = Regex("github|instagram|whatsapp|facebook|banco|nubank|site|roteador|wi-?fi|camera|e-?mail|senha|link|\\bapp\\b(?! h[eé]lio)|aplicativo(?! h[eé]lio)")

    fun matches(q: String): Boolean {
        if (has(q, "dono do helio", "dono do app", "dono do aplicativo", "dono deste", "dono desse", "quem e o dono", "quem e dono", "sou o dono", "remover dono", "remover o dono", "tirar o dono", "trocar dono", "trocar de dono", "trocar o dono", "confirmar que sou eu", "confirmar dono", "confirmar o dono")) return true
        if (has(q, "drive") || elsewhere.containsMatchIn(q)) return false
        return has(q, "login", "loguin", "logar", "logado", "logout", "deslog", "sair da conta", "trocar de conta", "trocar a conta", "entrar depois", "entro depois") ||
            (has(q, "google") && has(q, "entrar", "conta", "sair", "acessar", "conectar"))
    }

    private val enter = ChatAction("Entrar com o Google", ChatAction.Kind.GOOGLE_LOGIN)
    private val hm get() = java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR"))
    private fun offlineReply() = Reply(
        "O modo offline do Hélio está ligado, e o login precisa falar com o Google. Para voltar: \"ligar internet do Hélio\".",
        null, listOf(ChatAction("Ligar internet do Hélio", ChatAction.Kind.ASK, query = "ligar internet do helio")),
    )

    /** Fala do Hélio ao abrir o app sem dono definido (primeiro acesso ou lembrete do dia). */
    fun invite(first: Boolean): Reply = if (first) Reply(
        "Primeiro acesso: entre com a sua conta Google para este Hélio ficar no seu nome. Depois disso outra conta não entra aqui. " +
            "Do Google eu recebo só o seu e-mail. Se preferir deixar para depois, eu continuo funcionando e te lembro.",
        null, listOf(enter, ChatAction("Agora não", ChatAction.Kind.ASK, query = "entrar depois com o google")),
    ) else Reply(
        "Você ainda não entrou com o Google, então este Hélio está sem dono definido.",
        null, listOf(enter, ChatAction("Não avisar mais", ChatAction.Kind.ASK, query = "não avisar mais do login")),
    )

    fun answer(q: String, l: LoginAccess): Reply {
        val s = l.state()
        // ---------- lembrete de "ainda não entrou" ----------
        if (has(q, "avis", "lembr") && has(q, "nao", "para", "pare", "deslig", "chega")) {
            l.setRemind(false)
            return Reply("Combinado, não aviso mais. Quando quiser entrar, é só dizer \"login\".")
        }
        if (has(q, "avis", "lembr")) {
            l.setRemind(true)
            return Reply(if (s.owner == null) "Combinado. Enquanto este Hélio estiver sem dono, eu te lembro uma vez por dia." else "Você já entrou (${s.owner}), então não há o que lembrar. ✓")
        }
        if (s.owner == null && has(q, "depois", "agora nao", "mais tarde")) return Reply("Tudo bem. Eu sigo funcionando normal e te lembro amanhã. Quando quiser, diga \"login\".")
        val out = has(q, "sair", "deslog", "logout", "remover", "tirar", "apagar", "excluir", "esquecer")
        val swap = has(q, "trocar", "mudar", "outra conta")
        // ---------- sem dono ainda ----------
        if (s.owner == null) {
            if (out || swap) return Reply("Ainda não há nenhuma conta ligada ao Hélio.", null, listOf(enter))
            if (s.offline) return offlineReply()
            return Reply(
                "Ainda não tenho dono definido. Entrando com a sua conta Google, eu fico preso a ela: outra conta não entra aqui nem conecta o backup. " +
                    "Do Google eu recebo só o seu e-mail. A digital continua sendo a chave do dia a dia.",
                null, listOf(enter),
            )
        }
        // ---------- sair / trocar ----------
        if (out || swap) return Reply(
            (if (swap) "Para trocar de conta, primeiro tire o dono atual (${s.owner}) e depois entre com a outra. " else "Tirar ${s.owner} como dono do Hélio? ") +
                "Eu peço a sua digital antes. As memórias e o backup continuam como estão.",
            null, listOf(ChatAction("Sair da conta", ChatAction.Kind.GOOGLE_LOGOUT, danger = true)),
        )
        // ---------- situação / confirmar ----------
        if (s.offline && has(q, "confirmar", "entrar", "logar", "login")) return offlineReply()
        val rows = listOf(
            "Dono" to s.owner!!,
            "Desde" to hm.format(java.util.Date(s.since)),
            "Última confirmação" to (if (s.lastOk > 0) hm.format(java.util.Date(s.lastOk)) else "no primeiro login"),
        )
        return Reply(
            "Este Hélio é de ${s.owner}. Outra conta Google não entra aqui, e o backup no Drive só conecta nessa conta.",
            ChatCard("Dono do Hélio", rows, Tone.GOOD),
            listOf(ChatAction("Confirmar que sou eu", ChatAction.Kind.GOOGLE_LOGIN), ChatAction("Sair da conta", ChatAction.Kind.ASK, query = "sair da conta google")),
        )
    }
}
