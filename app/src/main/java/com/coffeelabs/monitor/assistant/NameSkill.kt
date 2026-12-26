package com.coffeelabs.monitor.assistant

/**
 * Como o Hélio te chama (1.36.0). Na primeira abertura, sem nome, ele pergunta uma vez; a sua resposta vira o nome.
 * "me chama de X" troca o nome quando você quiser. O nome fica só neste celular (preferências privadas do app).
 */
object NameSkill {

    /**
     * Acesso ao nome guardado no celular. [waiting] = o Hélio acabou de perguntar como te chamar,
     * e a próxima fala pode ser só o nome (a pergunta vale uma vez).
     */
    class Access(
        val name: String?,
        val waiting: Boolean,
        val save: (String) -> Unit,
        val setWaiting: (Boolean) -> Unit,
    )

    /** "me chama de Ana", "pode me chamar de Ana", "meu nome é Ana". */
    private val COMMAND = Regex("^(?:pode\\s+)?me\\s+cham[ae]r?\\s+de\\s+(.+)$|^meu\\s+nome\\s+[eé]\\s+(.+)$", RegexOption.IGNORE_CASE)

    /** Na pergunta do primeiro uso também vale "sou o Ana" / "sou a Ana". */
    private val INTRO = Regex("^(?:eu\\s+)?sou\\s+(?:o|a)\\s+(.+)$", RegexOption.IGNORE_CASE)

    /** Palavras comuns de conversa que nunca são nome (ex.: "oi", "sim", "não sei"). */
    private val NOT_A_NAME = setOf(
        "oi", "oie", "ola", "ei", "opa", "sim", "nao", "ok", "tudo", "bem", "bom", "boa", "dia", "tarde", "noite",
        "helio", "obrigado", "obrigada", "valeu", "tchau", "pode", "quero", "ajuda", "help", "nada", "talvez",
        "depois", "agora", "eu", "voce", "mano", "cara",
    )

    /** O texto como nome: 1 ou 2 palavras de letras (sem número, sem frase, sem palavra de conversa). null = não é nome. */
    fun clean(raw: String): String? {
        val words = raw.trim().trimEnd('.', '!', '?', ',', ' ').split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 2) return null
        if (words.any { w -> w.length !in 2..20 || !w.all { it.isLetter() || it == '-' || it == '\'' } }) return null
        if (words.any { com.coffeelabs.monitor.util.HelioText.plain(it) in NOT_A_NAME }) return null
        return words.joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercaseChar() } }
    }

    /**
     * O nome que a fala traz. Sem [afterQuestion], só vale o pedido ("me chama de Ana").
     * Com [afterQuestion] (o Hélio acabou de perguntar), vale também só o nome ou "sou o Ana".
     */
    fun nameIn(raw: String, afterQuestion: Boolean): String? {
        val t = raw.trim()
        COMMAND.find(t)?.let { m -> return m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.let { clean(it) } }
        if (!afterQuestion) return null
        INTRO.find(t)?.let { m -> return clean(m.groupValues[1]) }
        return clean(t)
    }

    /**
     * Resposta ao nome ou ao pedido de trocar. null = a fala não era sobre o nome: o Hélio segue o pedido normal.
     * A pergunta vale uma vez: quando estava esperando, a fala seguinte sai da espera, com nome ou não.
     */
    fun reply(raw: String, a: Access?): Reply? {
        if (a == null) return null
        val asked = a.waiting
        if (asked) a.setWaiting(false)
        val name = nameIn(raw, afterQuestion = asked) ?: return null
        a.save(name)
        return Reply(
            if (asked) "Prazer, $name! Daqui para frente eu te chamo assim. Se quiser mudar, é só dizer: me chama de outro nome."
            else "Pronto, $name. Daqui para frente eu te chamo assim.",
            chat = true,
        )
    }
}
