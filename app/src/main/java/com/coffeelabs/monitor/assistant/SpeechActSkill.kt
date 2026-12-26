package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.Act
import com.coffeelabs.monitor.brain.ActExample
import com.coffeelabs.monitor.brain.ActModel
import com.coffeelabs.monitor.brain.ActRead
import com.coffeelabs.monitor.brain.ActReport
import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.Fix
import com.coffeelabs.monitor.brain.SpeechAct
import com.coffeelabs.monitor.brain.SpeechActData
import com.coffeelabs.monitor.brain.TrainBook
import com.coffeelabs.monitor.brain.TrainPair

/** Como está o "comando ou conversa?" neste celular. */
data class ActStatus(
    /** A medida do modelo de fábrica nas frases de prova. */
    val base: ActReport,
    /** A medida do modelo com as suas frases (null = você ainda não tem frases confirmadas). */
    val personal: ActReport?,
    /** O treino com as suas frases está valendo (false = foi recusado porque piorava a medida). */
    val usedMine: Boolean,
    /** Quantas frases suas entraram e quantas delas você marcou como conversa. */
    val mine: Int,
    val mineChat: Int,
    /** Quantos exemplos o modelo viu no treino. */
    val trained: Int,
)

/** O "comando ou conversa?" do aparelho: o modelo com as suas frases, a medida e o jeito de ensinar. */
class ActAccess(
    val read: (String) -> ActRead,
    val status: () -> ActStatus,
    /** Marca uma frase sua como conversa ([Act.CHAT]) ou como pedido ([Act.COMMAND]). false = não guardou. */
    val mark: (phrase: String, act: Act) -> Boolean,
)

/**
 * Comando ou conversa? (1.105.0) Liga o [SpeechAct] à conversa do Hélio.
 *
 * - [isChat]: a decisão que antes era a regra fixa "5 palavras, sem ?, sem verbo de ação, sem palavra do celular".
 *   Agora o modelo treinado decide quando tem certeza; em dúvida, vale a regra de sempre.
 * - "comando ou conversa": mostra a medida. "comando ou conversa: <frase>": lê uma frase na sua frente.
 * - "isso era conversa" / "isso era um pedido": corrige a última frase. O 👍 numa resposta de conversa também ensina.
 * Tudo no celular.
 */
object SpeechActSkill {
    /** Assunto das respostas sobre a medida (entra nos "mais usados" como um pedido comum). */
    const val TOPIC = "Comando ou conversa"

    /** O modelo de fábrica (sem o manual e sem frases suas): vale nos testes e até o aparelho montar o dele. */
    val factory: ActModel by lazy { SpeechAct.train(SpeechActData.builtIn()) }

    /**
     * Lê a frase. [cleaned] = a frase já sem erro de digitação e abreviação (Understand.clean); o "?" vem de [raw].
     * Frase igual a uma que você rotulou vale o seu rótulo.
     */
    fun read(raw: String, cleaned: String?, c: AssistantContext): ActRead {
        val reader: (String) -> ActRead = c.act?.read ?: factory::read
        val first = reader(raw)
        if (first.mine || cleaned.isNullOrBlank()) return first
        return reader(if (raw.trim().endsWith("?")) "$cleaned?" else cleaned)
    }

    /**
     * A frase é conversa, não pedido? Certeza de pedido = não. Certeza de conversa = sim (pega frase curta e frase com
     * palavra do celular, que a regra antiga deixava passar: "tô cansado", "esqueci o celular no carro ontem").
     * Sem certeza: a regra antiga.
     */
    fun isChat(cleaned: String, raw: String, c: AssistantContext): Boolean {
        val r = runCatching { read(raw, cleaned, c) }.getOrNull() ?: return Understand.looksLikeChat(cleaned, raw)
        if (r.sureCommand) return false
        if (r.sureChat) return true
        return Understand.looksLikeChat(cleaned, raw)
    }

    /** Só a certeza do modelo (sem a regra antiga): usada quando a conversa livre não está pronta para responder. */
    fun sureChat(cleaned: String, raw: String, c: AssistantContext): Boolean =
        runCatching { read(raw, cleaned, c).sureChat }.getOrDefault(false)

    // ---------- conversa sem a conversa livre ----------

    private val lines = listOf(
        "Tô te ouvindo. 🙂 Li isso como conversa, não como pedido.",
        "Entendi como papo, então não mexi em nada. Se era um pedido, diga \"era um pedido\".",
        "Peguei: isso é conversa. 🙂 Me conta mais.",
        "Tô aqui. Li como conversa, não como pedido. Se eu errei, diga \"era um pedido\".",
    )

    /**
     * Resposta a uma conversa quando a conversa livre não está instalada: curta, sem fingir que entendeu o assunto,
     * e dizendo como corrigir se era um pedido. Não é "não entendi": a frase não vai para a lista do que ele não pegou.
     */
    fun chatReply(c: AssistantContext): Reply {
        return Reply(lines[Math.floorMod(c.memory.interactions, lines.size)], chat = true, light = true)
    }

    // ---------- comandos ----------

    private fun norm(q: String) = ChatBook.norm(q).replace(Regex("\\s+"), " ").trim()

    private val statusRx = Regex(
        "^(?:(?:regua|medida|teste) (?:da|de) conversa|comando ou conversa|conversa ou comando|pedido ou conversa|" +
            "(?:como )?voce (?:separa|diferencia|distingue|sabe (?:a diferenca entre|o que e)) (?:um )?(?:comando|pedido)s? (?:de|e|ou) (?:uma )?conversas?|" +
            "(?:qual )?(?:a )?diferenca entre (?:um )?(?:comando|pedido)s? e (?:uma )?conversas?)$",
    )
    private val readRx = Regex("^(?:(?:isso|isto) e )?(?:comando ou conversa|conversa ou comando|pedido ou conversa|classifi(?:que|ca|car))\\s*:?\\s+(.+)$")
    private val wasChatRx = Regex(
        "^(?:(?:isso|isto|aquilo|essa|a ultima) )?(?:era|foi|e) (?:so |apenas )?(?:uma |um )?(?:conversa|papo|bate papo|comentario|desabafo)" +
            "(?: (?:e )?nao (?:era |foi |e )?(?:um )?(?:pedido|comando))?$|^(?:eu )?so (?:estava|tava|to|estou) (?:conversando|comentando|falando)$",
    )
    private val wasCommandRx = Regex(
        "^(?:(?:isso|isto|aquilo|essa|a ultima) )?(?:era|foi|e) (?:um )?(?:pedido|comando)(?: (?:e )?nao (?:era |foi |e )?(?:uma )?(?:conversa|papo))?$",
    )

    /** A frase pede a medida ou a leitura de uma frase (não é uma correção). */
    fun isStatus(q: String): Boolean = norm(q).let { n -> statusRx.matches(n) || readRx.matches(n) }

    fun matches(q: String): Boolean = norm(q).let { n -> statusRx.matches(n) || readRx.matches(n) || wasChatRx.matches(n) || wasCommandRx.matches(n) }

    private fun pct(x: Float) = "${Math.round(x * 100)}%"

    private fun name(a: Act) = when (a) {
        Act.COMMAND -> "pedido"
        Act.QUESTION -> "pergunta do mundo"
        Act.CHAT -> "conversa"
    }

    /** null = a frase não é sobre isso. */
    fun answer(question: String, c: AssistantContext): Reply? {
        val n = norm(question)
        readRx.matchEntire(n)?.let { m ->
            // a frase como você escreveu (com acento e "?"), tirando o começo do pedido
            val phrase = question.substringAfter(':', "").trim().ifBlank { m.groupValues[1] }
            return Reply(describe(phrase, read(phrase, null, c)))
        }
        if (statusRx.matches(n)) return Reply(statusText(c.act?.status?.invoke()))
        val last = c.recentQuestions.lastOrNull { !matches(it) }
        if (wasChatRx.matches(n)) {
            val access = c.act ?: return Reply("Ainda não consigo guardar isso aqui. Pelo 👍 e pelo \"não era isso\" eu continuo aprendendo.")
            if (last == null) return Reply("Não achei uma frase sua antes dessa para marcar como conversa.")
            return if (access.mark(last, Act.CHAT)) Reply("Anotado: \"${last.take(80)}\" era conversa, não pedido. Frases parecidas eu passo a tratar como papo. ✓")
            else Reply("Não guardei: essa frase não pode virar exemplo (é longa demais, tem link ou número, ou os dados de treino estão desligados).")
        }
        if (wasCommandRx.matches(n)) {
            val access = c.act ?: return Reply("Diga o pedido de novo com outras palavras, ou toque em \"não era isso\" na minha resposta.")
            if (last == null) return Reply("Não achei uma frase sua antes dessa.")
            return if (access.mark(last, Act.COMMAND)) Reply("Anotado: \"${last.take(80)}\" era um pedido, não conversa. Da próxima vez eu trato como pedido. Se eu não achar qual, diga com outras palavras. ✓")
            else Reply("Não guardei: essa frase não pode virar exemplo (é longa demais, tem link ou número, ou os dados de treino estão desligados). Diga o pedido com outras palavras.")
        }
        return null
    }

    internal fun describe(phrase: String, r: ActRead): String {
        val shown = phrase.take(80)
        if (r.mine) return "\"$shown\": ${name(r.act)}. Essa você mesmo me ensinou, então vale o que você disse."
        val sure = when {
            r.sureCommand -> "Tenho certeza de que é pedido."
            r.sureChat -> "Tenho certeza de que é conversa."
            r.sureNotCommand -> "Tenho certeza de que não é pedido."
            else -> "Não tenho certeza: nesse caso eu sigo as regras de sempre."
        }
        return "\"$shown\": ${name(r.act)}. Pedido ${pct(r.pCommand)} · pergunta do mundo ${pct(r.pQuestion)} · conversa ${pct(r.pChat)}. $sure"
    }

    internal fun statusText(s: ActStatus?): String {
        if (s == null) return "Eu separo pedido de conversa com um modelo treinado aqui no celular, com frases de exemplo. A medida aparece depois que o Hélio termina de montar o modelo deste aparelho; tente de novo em instantes."
        val r = s.personal?.takeIf { s.usedMine } ?: s.base
        return buildString {
            append("Comando ou conversa: eu leio cada frase e calculo a chance de ser pedido, pergunta do mundo ou conversa. ")
            append("Treinei com ${s.trained} frases de exemplo, aqui no celular.\n")
            append("Nas ${r.total} frases de prova (que não entram no treino) acertei ${r.right} (${pct(r.accuracy)}). ")
            append("Quando digo \"é pedido com certeza\", acerto ${r.sureCommandRight} de ${r.sureCommand}; ")
            append("quando digo \"é conversa com certeza\", ${r.sureChatRight} de ${r.sureChat}. Sem certeza, sigo as regras de sempre.\n")
            when {
                s.mine == 0 -> append("Ainda não tenho frases suas confirmadas.")
                s.usedMine -> append("Aprendi com ${s.mine} frase(s) sua(s) (${s.mineChat} de conversa) e a medida continuou boa.")
                else -> append("Tenho ${s.mine} frase(s) sua(s) (${s.mineChat} de conversa). O treino com elas piorava a medida, então fiquei com o de fábrica; as suas frases continuam valendo palavra por palavra.")
            }
            append("\nPara testar: \"comando ou conversa: <frase>\". Para me ensinar: 👍 quando eu acertar, \"não era isso\" quando eu errar e \"isso era conversa\" quando eu tratar papo como pedido.")
        }
    }

    // ---------- as suas frases ----------

    /**
     * As suas frases confirmadas, com o rótulo: correção, 👍 e "era um pedido" = pedido; "conversa" = conversa. O que o Hélio só "entendeu"
     * sozinho fica de fora (seria ele treinar com os próprios palpites). Um 👍 antigo numa frase que o modelo de fábrica
     * lê como conversa com certeza também fica de fora: antes da 1.105.0 o 👍 numa conversa era guardado como pedido.
     * [locked] = memórias trancadas pela trava: nenhuma frase sua entra.
     */
    fun mine(pairs: List<TrainPair>, fixes: List<Fix>, locked: Boolean, base: ActModel = factory): List<ActExample> {
        if (locked) return emptyList()
        val out = ArrayList<ActExample>()
        for (p in pairs) when (p.source) {
            TrainBook.CHAT -> out += ActExample(p.phrase, Act.CHAT, mine = true)
            TrainBook.ASK -> out += ActExample(p.phrase, Act.COMMAND, mine = true)
            "correcao" -> out += ActExample(p.phrase, Act.COMMAND, mine = true)
            "joinha" -> {
                val self = p.cmd == null || ChatBook.norm(p.cmd) == ChatBook.norm(p.phrase)
                if (!(self && base.read(p.phrase).sureChat)) out += ActExample(p.phrase, Act.COMMAND, mine = true)
            }
        }
        fixes.forEach { out += ActExample(it.said, Act.COMMAND, mine = true) }
        // a mesma frase rotulada duas vezes: vale a última
        return out.associateBy { SpeechAct.key(it.text) }.filterKeys { it.isNotEmpty() }.values.toList()
    }

    /** Monta o modelo deste aparelho e o estado dele. Leva de dezenas a poucas centenas de ms: quem chama guarda o resultado. */
    fun build(manualSays: List<String>, mine: List<ActExample>): Pair<ActModel, ActStatus> {
        val a = SpeechAct.adapt(SpeechActData.builtIn(manualSays), mine, SpeechActData.probes)
        return a.model to ActStatus(a.base, a.personal, a.usedMine, mine.size, mine.count { it.act == Act.CHAT }, a.model.trained)
    }
}
