package com.coffeelabs.monitor.assistant

/**
 * Gírias do dia a dia: "blz", "tranquilo", "tamo junto", "salve", "flw".
 * Dá um pouco de personalidade ao Hélio nas conversas rápidas.
 *
 * Regras:
 * - Só vale quando a mensagem INTEIRA é a gíria (com "hélio", "mano"... em volta).
 *   "tranquilo" sozinho é gíria; "deixa o celular tranquilo à noite" é pedido e segue o caminho normal.
 * - Alertas de segurança nunca usam gíria: isto só responde conversa leve.
 */
object SlangSkill {

    enum class Kind { HI, HOW, THANKS, BYE, ACK, USER_OK }

    // palavras de enfeite em volta da gíria: "blz hélio", "valeu mano", "salve parceiro"
    private val filler = setOf("helio", "mano", "parceiro", "parca", "irmao", "brother", "bro", "cara", "meu", "ai", "entao", "chefe", "amigo", "fi", "vei", "veio")

    private val hi = setOf(
        "salve", "salve salve", "fala", "fala ai", "fala tu", "e ai", "eai", "eae", "iae", "iai", "coe", "qual e a boa", "qual a boa", "opa opa",
    )
    private val how = setOf(
        "tudo nos conformes", "como ce ta", "como c ta", "como que ta",
        "como que ce ta", "como ce esta", "e ai beleza", "e ai blz", "eai blz", "eae blz", "e ai tudo bem", "e ai tudo certo", "e ai de boa", "fala beleza",
        "salve beleza", "salve tudo certo", "suave na nave", "de boa na lagoa",
    )
    // só viram "como você está?" se vierem com "?" ("beleza?"); sem "?" são um "ok"
    private val howIfAsked = setOf("beleza", "blz", "tranquilo", "suave", "sussa", "de boa", "firmeza", "firme", "joia", "tudo bem", "tudo bom")
    // respostas ao "e com você?": sem "?" é você contando que está bem
    private val userOk = setOf(
        "to bem", "to de boa", "to suave", "to tranquilo", "to otimo", "to firme", "estou bem", "estou otimo", "tudo certo aqui", "tudo certo por aqui",
        "tudo tranquilo aqui", "tudo tranquilo por aqui", "de boa aqui", "suave aqui", "tranquilo aqui", "tudo de boa aqui", "tamo bem", "tamo ai", "na paz", "tudo na paz",
    )
    // "tudo certo?" fica de fora: é a pergunta do status de segurança ("Tudo seguro.")
    private val userOkIfNotAsked = setOf("tudo tranquilo", "tudo suave", "tudo de boa", "tudo em cima", "tudo joia")
    private val thanks = setOf(
        "tamo junto", "tmj", "e nois", "eh nois", "valeu", "vlw", "valeuzao", "valeu mesmo", "valeu demais", "obrigadao", "brigadao", "brigado", "obg", "obgd",
        "valeu tmj", "vlw tmj", "valeu tamo junto", "show valeu", "fechou valeu", "top valeu", "boa valeu", "salvou", "me salvou", "salvou demais",
    )
    private val bye = setOf(
        "flw", "falou", "fui", "fui nessa", "vou nessa", "to indo", "inte", "valeu falou", "vlw flw", "flw tmj", "falou tmj", "tmj fui", "abraco", "abs",
        "ate mais", "ate logo", "ate", "fui la",
    )
    private val ack = setOf(
        "blz", "beleza", "tranquilo", "suave", "sussa", "de boa", "firmeza", "firme", "fechou", "pode crer", "pdc", "demorou", "show", "show de bola", "top",
        "massa", "da hora", "dahora", "joia", "ok", "okay", "certo", "entendi", "perfeito", "otimo", "legal", "boa", "ta bom", "ta certo", "ta beleza",
        "ta tranquilo", "beleza entao", "blz entao", "suave entao", "de boa entao", "fechou entao", "ok entao", "certinho", "entendido", "anotado",
        "tranquilo entao", "fmz", "tlgd", "ta ligado", "to ligado", "sei", "saquei",
    )

    /** Que tipo de gíria é a mensagem inteira (null = não é gíria, segue o caminho normal). */
    fun kind(text: String): Kind? {
        val asked = text.trim().endsWith("?")
        val t = text.lowercase()
            .replace(Regex("[!?.,;:🙂👍👊🤜🤛😄]+"), " ")
            .replace(Regex("([a-z])\\1{2,}"), "$1") // "valeuuu" → "valeu"
            .replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return null
        if (t.split(' ').size > 7) return null
        // primeiro a frase como veio ("e ai"), depois sem os enfeites ("valeu mano" → "valeu")
        return match(t, asked) ?: t.split(' ').filter { it !in filler }.takeIf { it.isNotEmpty() && it.size <= 5 }?.let { match(it.joinToString(" "), asked) }
    }

    private fun match(core: String, asked: Boolean): Kind? =
        when {
            core in how -> Kind.HOW
            asked && (core in howIfAsked || core in userOkIfNotAsked) -> Kind.HOW
            core in userOk || core in userOkIfNotAsked -> Kind.USER_OK
            core in thanks -> Kind.THANKS
            core in bye -> Kind.BYE
            core in hi -> Kind.HI
            core in ack -> Kind.ACK
            else -> null
        }

    fun isSlang(text: String) = kind(text) != null

    /** Respostas leves do Hélio. A de "como você está?" e a de "oi" usam dados de verdade e ficam no Assistant. */
    fun replies(k: Kind): List<String> = when (k) {
        Kind.THANKS -> listOf("Tamo junto! 🤜🤛", "É nóis! Qualquer coisa, tô aqui.", "Tranquilo, é pra isso que eu tô aqui.", "Por nada! Sigo de olho.")
        Kind.BYE -> listOf("Falou! Sigo de olho por aqui. 👊", "Tmj! Qualquer coisa, me chama.", "Vai lá! O celular fica comigo.", "Até! Se algo mudar, eu te aviso.")
        Kind.ACK -> listOf("Blz! Tô de olho. 👍", "Fechou. 👊", "Tranquilo! Qualquer coisa, me chama.", "Suave, sigo vigiando por aqui.", "Combinado!")
        Kind.USER_OK -> listOf("Que bom! 👊 Se precisar, tô por aqui.", "Boa! Então seguimos de boa.", "Show! Qualquer coisa, é só chamar.")
        Kind.HI -> listOf("Salve! 👊", "Fala! 👊", "E aí, beleza?", "Opa, tranquilo?")
        Kind.HOW -> listOf("De boa por aqui!", "Tudo tranquilo por aqui!", "Suave por aqui!")
    }

    /** Escolhe uma resposta variando com o número de conversas (sem sortear: fica previsível nos testes). */
    fun reply(k: Kind, seed: Int): String = replies(k).let { it[Math.floorMod(seed, it.size)] }
}
