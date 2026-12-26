package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.SenseLogic
import com.coffeelabs.monitor.brain.TalkLogic
import com.coffeelabs.monitor.brain.Caminho
import com.coffeelabs.monitor.brain.Roteador
import com.coffeelabs.monitor.brain.Trechos

/** A conversa livre (Gemma 4 E2B no celular) vista pela conversa. */
class TalkAccess(
    val installed: Boolean,
    val enabled: Boolean,
    val installing: Boolean,
    /** Progresso do download/conferência (0 a 100; -1 = parado). */
    val progress: Int,
    /** Quanto já foi baixado de um download que parou no meio. */
    val partial: Long,
    val loaded: Boolean,
    /** "GPU" ou "CPU", conforme o motor abriu (null = ainda não abriu). */
    val backend: String?,
    val lastMs: Long,
    val lastError: String?,
    val onWifi: Boolean,
    val inDownloads: Boolean,
    /**
     * Escreve a resposta. Recebe a sua frase, os trechos da biblioteca (ou null) e a consulta ao Hélio (só leitura).
     * null = não respondeu (motor fora ou falhou).
     */
    val reply: (question: String, library: String?, lookup: (String) -> String?) -> String?,
    val install: () -> Unit,
    val remove: () -> Unit,
    val setEnabled: (Boolean) -> Unit,
    /**
     * Conversa avulsa e curta com o modelo (sem histórico, temperatura 0), para entender a sua resposta a uma pergunta
     * do Hélio (1.30.0). null = sem modelo: o Hélio pede para você confirmar ou dizer de outro jeito.
     */
    val classify: ((String) -> String?)? = null,
)

/**
 * Conversa livre (cérebro, camada 2, 0.70.0): quando nem as regras nem o entendimento pelo sentido resolvem, o Hélio responde
 * com o Gemma 4 E2B, no jeito dele, marcando a resposta com ✨ (escrita pelo modelo: pode errar).
 * O modelo não age: só conversa e consulta o Hélio (bateria, alertas, Wi-Fi, guarda, firewall…), sempre só leitura.
 * Comandos: "instalar conversa livre", "conversa livre", "ligar/desligar conversa livre", "remover conversa livre".
 */
object ConversaSkill {
    const val TOPIC = "Conversa livre"
    /** O caminho que o roteador escolheu na última resposta (para o cartão "Conversa livre"). */
    @Volatile var lastRoute: Caminho? = null
    const val ASK_INSTALL = "instalar conversa livre"
    const val ASK_STATUS = "conversa livre"
    const val ASK_ON = "ligar conversa livre"

    private const val TALK = "(?:a )?(?:conversa livre|conversa do h[eé]lio|gemma(?: 4)?(?: e2b)?|modo conversa)"
    private val installRx = Regex("^(?:h[eé]lio )?(?:instalar|instala|instale|baixar|baixa|baixe|colocar|coloca|continuar|continua|continue) (?:o download d[ae] )?$TALK$")
    private val removeRx = Regex("^(?:h[eé]lio )?(?:remover|remove|remova|tirar|tira|desinstalar|desinstala|apagar|apaga) $TALK$")
    private val onRx = Regex("^(?:h[eé]lio )?(?:ligar|liga|ligue|ativar|ativa|ative) $TALK$")
    private val offRx = Regex("^(?:h[eé]lio )?(?:desligar|desliga|desligue|desativar|desativa|desative|pausar|pausa) $TALK$")
    private val statusRx = Regex("^(?:h[eé]lio )?(?:(?:status|estado) d[ae] |como (?:esta|ta) (?:a |o )?)?$TALK$")

    private fun norm(q: String) = ChatBook.norm(q).replace(Regex("[!?.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** A conversa livre está pronta para responder? (instalada, ligada e sem problema na última vez) */
    fun ready(c: AssistantContext): Boolean = c.talk?.let { it.installed && it.enabled && it.lastError == null } == true

    fun matches(q: String): Boolean = norm(q).let { n -> listOf(installRx, removeRx, onRx, offRx, statusRx).any { it.matches(n) } }

    fun answer(question: String, t: TalkAccess): Reply {
        val q = norm(question)
        return when {
            installRx.matches(q) -> install(t)
            removeRx.matches(q) -> {
                if (!t.installed && t.partial <= 0) Reply("A conversa livre não está instalada.")
                else { t.remove(); Reply("Removi a conversa livre (uns ${TalkLogic.gb(com.coffeelabs.monitor.brain.TalkBrain.SIZE)} GB de volta). As regras e o entendimento continuam.") }
            }
            onRx.matches(q) -> if (!t.installed) install(t) else { t.setEnabled(true); Reply("Conversa livre ligada ✓ Quando eu não tiver um comando para a sua frase, eu converso. ✨ marca o que o modelo escreveu.") }
            offRx.matches(q) -> { t.setEnabled(false); Reply("Conversa livre desligada (o modelo continua instalado). Para voltar: \"$ASK_ON\".") }
            else -> status(t)
        }
    }

    private fun install(t: TalkAccess): Reply {
        if (t.installing) return Reply("Já estou instalando a conversa livre" + (if (t.progress >= 0) " (${t.progress}%)" else "") + ". Deixe o Hélio aberto no Wi-Fi; aviso aqui quando terminar.")
        if (t.installed) return Reply("A conversa livre já está instalada." + if (!t.enabled) " Está desligada: \"$ASK_ON\"." else " Diga \"$ASK_STATUS\" para ver como ela está.")
        if (!t.inDownloads && !t.onWifi) return Reply(
            "A conversa livre tem uns ${TalkLogic.gb(com.coffeelabs.monitor.brain.TalkBrain.SIZE)} GB: só baixo no Wi-Fi. Conecte num Wi-Fi seguro e peça \"$ASK_INSTALL\" de novo.",
        )
        t.install()
        return Reply(
            when {
                t.inDownloads -> "Achei o arquivo do Gemma na pasta Download. Estou conferindo a digital (SHA-256, leva uns minutos) e instalando; aviso aqui quando terminar."
                t.partial > 0 -> "Continuando o download de onde parou (${TalkLogic.gb(t.partial)} de ${TalkLogic.gb(com.coffeelabs.monitor.brain.TalkBrain.SIZE)} GB). Deixe o Hélio aberto no Wi-Fi; aviso aqui quando terminar."
                else -> "Vou baixar o Gemma 4 E2B (uns ${TalkLogic.gb(com.coffeelabs.monitor.brain.TalkBrain.SIZE)} GB) do Hugging Face, só desta vez e só no Wi-Fi, e conferir a digital (SHA-256). " +
                    "Nada seu sai do celular. Leva uns minutos: deixe o Hélio aberto. Se cair, eu continuo de onde parou."
            },
        )
    }

    private fun status(t: TalkAccess): Reply {
        if (!t.installed) return Reply(
            if (t.installing) "Instalando a conversa livre" + (if (t.progress >= 0) ": ${t.progress}%." else ".")
            else "A conversa livre ainda não está instalada. Com ela eu converso de verdade quando não tenho um comando para a sua frase, " +
                "sempre no celular (Gemma 4 E2B, uns ${TalkLogic.gb(com.coffeelabs.monitor.brain.TalkBrain.SIZE)} GB, só no Wi-Fi)." +
                (if (t.partial > 0) " Já baixei ${TalkLogic.gb(t.partial)} GB: peça de novo que eu continuo." else ""),
            null, if (t.installing) emptyList() else listOf(ChatAction("Instalar conversa", ChatAction.Kind.ASK, query = ASK_INSTALL)),
        )
        val ok = t.enabled && t.lastError == null
        val rows = buildList {
            add("Modelo" to "Gemma 4 E2B (no celular)")
            add("Estado" to when { !t.enabled -> "desligada"; t.lastError != null -> "com problema"; t.loaded -> "✓ carregada"; else -> "✓ pronta (carrega quando precisar)" })
            t.backend?.let { add("Motor" to it) }
            if (t.lastMs >= 0) add("Última resposta" to "${"%.1f".format(t.lastMs / 1000.0)} s")
            lastRoute?.let { add("Último caminho" to when (it) { Caminho.BUSCA -> "busca (com trechos do manual e dos chats)"; Caminho.COMANDO -> "comando (sugere o comando certo)"; Caminho.CONVERSA -> "conversa" }) }
            t.lastError?.let { add("Problema" to it) }
        }
        return Reply(
            if (ok) "A conversa livre está de pé. Ela só conversa: quem age sou eu, pelos comandos e com a sua digital." else "A conversa livre está instalada, mas não está respondendo agora.",
            ChatCard("Conversa livre", rows, if (ok) Tone.GOOD else Tone.NEUTRAL),
            buildList { if (!t.enabled) add(ChatAction("Ligar conversa", ChatAction.Kind.ASK, query = ASK_ON)) },
        )
    }

    // ---------- quando nada mais resolveu ----------

    /**
     * Responde com o modelo. [web] = o que a busca diria ("não sei, quer pesquisar?"): os botões dela continuam.
     * null = a conversa livre está fora (não instalada, desligada ou falhou): o Hélio segue como antes.
     */
    fun reply(question: String, c: AssistantContext, web: Reply?): Reply? {
        val t = c.talk ?: return null
        if (!t.installed || !t.enabled) return null
        val text = question.trim()
        if (text.length < 2 || text.length > TalkLogic.MAX_TURN) return null
        // trechos da biblioteca sobre o assunto (se o entendimento achou algo parecido); trancada pela trava: nada
        val library = if (c.study?.locked == true) null else runCatching {
            c.sense?.study?.invoke(text)?.takeIf { it.second >= SenseLogic.STUDY_AT - 0.08f }?.let { (topic, _) ->
                c.study?.book?.invoke()?.find(topic)?.let { s -> "${s.topic}: " + s.quotes.take(3).joinToString(" ") { q -> q.text } }
            }
        }.getOrNull()
        // a ferramenta do modelo: pergunta fixa ao Hélio, sem conversa livre nem cérebro (não volta para cá), só o texto
        val quiet = c.copy(talk = null, sense = null).withoutActions()
        val lookup: (String) -> String? = { ask ->
            Assistant.answer(ask, quiet).takeIf { !it.missed && !it.failed && !it.chat }?.let { r ->
                (listOf(r.text) + r.card?.rows.orEmpty().map { "${it.first}: ${it.second}" }).joinToString("\n")
            }
        }
        // cérebro em trechos (1.26.0): o roteador decide se o modelo recebe os trechos do manual e dos chats
        val achados = runCatching { c.sense?.passages?.invoke(text) }.getOrNull().orEmpty()
        val roteador = Roteador()
        val top = achados.firstOrNull()?.second ?: 0.0
        // perguntas do Hélio (1.30.0): em dúvida entre dois comandos quase empatados, pergunta em vez de chutar
        if (roteador.ambiguo(text, top) && achados.size >= 2 && achados[0].second >= Trechos.MIN_SCORE && achados[0].second - achados[1].second < 0.03) {
            val a = Trechos.comando(achados[0].first)
            val b = Trechos.comando(achados[1].first)
            if (a != null && b != null) PerguntasSkill.ambiguity(a, b, c)?.let { return it }
        }
        val caminho = roteador.escolher(text, top)
        // 1.101.0: com a esfera vermelha ou âmbar, o modelo sabe disso e de onde tirar o motivo (não chuta, não ecoa)
        val estado = when (c.mood?.mood) {
            Persona.Mood.ALERT -> listOf("Agora o Hélio está vermelho (aparelho em risco). Se perguntarem do risco, consulte o assunto \"risco\".")
            Persona.Mood.WATCH -> listOf("Agora o Hélio está atento (${c.mood?.note ?: "ponto de atenção"}). Se perguntarem do alerta, consulte o assunto \"risco\".")
            else -> emptyList()
        }
        val trechos = estado + Trechos.escolhidos(caminho, achados)
        lastRoute = caminho
        val out = t.reply(text, TalkLogic.context(library, trechos), lookup) ?: return null
        // 1.101.0: o modelo só devolveu a pergunta: não mostra (o Hélio segue com o "não entendi" e os palpites dele)
        if (TalkLogic.echoes(text, out)) return null
        return Reply(
            TalkLogic.MARK + out,
            more = web?.offer.orEmpty().take(2),
        )
    }
}
