package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.util.HelioText
import kotlin.math.exp
import kotlin.math.ln

/**
 * O que uma frase é para o Hélio:
 * - [COMMAND] = pedido ao Hélio (uma ação, ou uma informação do celular, da casa, da carteira…);
 * - [QUESTION] = pergunta do mundo ("quem descobriu o Brasil?"), que vai para a biblioteca ou para a busca;
 * - [CHAT] = conversa ("a pizza chegou fria", "tô cansado hoje"), que não pede nada.
 */
enum class Act { COMMAND, QUESTION, CHAT }

/** Uma frase com o rótulo certo. [mine] = veio de você (👍, correção, "era conversa"), não de fábrica. */
data class ActExample(val text: String, val act: Act, val mine: Boolean = false)

/**
 * A leitura de uma frase: o ato mais provável e a chance de cada um (somam 1, já calibradas).
 * [mine] = a frase é igual a uma que você mesmo rotulou (vale o seu rótulo, sem conta).
 */
data class ActRead(val act: Act, val pCommand: Float, val pQuestion: Float, val pChat: Float, val mine: Boolean = false) {
    /** Certeza de que é um pedido: as respostas do celular valem mesmo com a conversa livre ligada. */
    val sureCommand: Boolean get() = pCommand >= SpeechAct.COMMAND_AT
    /** Certeza de que NÃO é um pedido: palavra do celular solta na frase ("minha bateria social acabou") não abre cartão. */
    val sureNotCommand: Boolean get() = pCommand <= SpeechAct.OUT_AT
    /** Certeza de que é conversa (nem pedido, nem pergunta do mundo). */
    val sureChat: Boolean get() = act == Act.CHAT && sureNotCommand && pChat >= SpeechAct.CHAT_AT
}

/** A medida de um modelo nas frases de prova (que ele nunca viu no treino). */
data class ActReport(
    val total: Int,
    val right: Int,
    /** Quantas vezes ele disse "é pedido com certeza" e quantas dessas eram pedido mesmo. */
    val sureCommand: Int,
    val sureCommandRight: Int,
    /** Quantas vezes ele disse "é conversa com certeza" e quantas dessas eram conversa mesmo. */
    val sureChat: Int,
    val sureChatRight: Int,
    /** Acertos por ato: (certas, total). */
    val perAct: Map<Act, Pair<Int, Int>>,
) {
    val accuracy: Float get() = if (total == 0) 0f else right.toFloat() / total
    val commandPrecision: Float get() = if (sureCommand == 0) 1f else sureCommandRight.toFloat() / sureCommand
    val chatPrecision: Float get() = if (sureChat == 0) 1f else sureChatRight.toFloat() / sureChat
    /** De todas as conversas de prova, quantas ele pegou com certeza. */
    val chatFound: Float get() = (perAct[Act.CHAT]?.second ?: 0).let { if (it == 0) 0f else sureChatRight.toFloat() / it }
    /** De todos os pedidos de prova, quantos ele pegou com certeza. */
    val commandFound: Float get() = (perAct[Act.COMMAND]?.second ?: 0).let { if (it == 0) 0f else sureCommandRight.toFloat() / it }
}

/**
 * Um modelo treinado. Guarda só números (pesos): nenhuma frase sua fica dentro dele, fora a lista [memory] das frases que
 * você mesmo rotulou, que vive só na memória do app e some com a trava de pânico (o modelo é refeito sem elas).
 */
class ActModel internal constructor(
    internal val w: FloatArray,
    internal val bias: FloatArray,
    val temperature: Float,
    internal val memory: Map<String, Act>,
    /** Palavras que o treino viu bem mais em pedidos do que no resto ("bloquear", "firewall", "saldo"). */
    internal val vocab: Set<String>,
    /** Todas as palavras que o treino já viu. Frase feita de palavra nunca vista não ganha "certeza". */
    internal val known: Set<String>,
    /** Quantos exemplos entraram no treino e quantos deles eram seus. */
    val trained: Int,
    val mine: Int,
) {
    internal fun logits(features: IntArray): FloatArray {
        val z = bias.copyOf()
        for (f in features) for (k in 0 until SpeechAct.K) z[k] += w[k * SpeechAct.DIM + f]
        return z
    }

    /** Lê uma frase. Frase vazia = conversa sem certeza nenhuma (quem chama decide pelo caminho de sempre). */
    fun read(raw: String): ActRead {
        val key = SpeechAct.key(raw)
        if (key.isEmpty()) return ActRead(Act.CHAT, 1f / 3, 1f / 3, 1f / 3)
        memory[key]?.let { act ->
            return ActRead(act, if (act == Act.COMMAND) 1f else 0f, if (act == Act.QUESTION) 1f else 0f, if (act == Act.CHAT) 1f else 0f, mine = true)
        }
        // metade ou mais das palavras nunca vistas ("giro 360", "corte total", um nome): o modelo não conhece o terreno,
        // então as chances são amansadas e nenhuma "certeza" sai daqui (vale o caminho de sempre)
        val all = SpeechAct.tokens(raw)
        val words = all.filter { it.length >= 3 }.ifEmpty { all }
        val unseen = words.count { it !in known }
        val t = if (unseen * 2 >= words.size || SpeechAct.fragile(raw, all)) temperature * SpeechAct.UNSEEN_DAMP else temperature
        val p = SpeechAct.softmax(logits(SpeechAct.features(raw, vocab)), t)
        val best = p.indices.maxByOrNull { p[it] } ?: 0
        return ActRead(Act.entries[best], p[0], p[1], p[2])
    }
}

/**
 * Comando ou conversa? (1.105.0) O Hélio aprende a diferença com exemplos, em vez de uma regra fixa de tamanho e de palavras.
 *
 * Como funciona, do jeito que se faz hoje em assistentes que rodam no aparelho:
 * - **Duas vistas da frase.** As palavras (e pedaços delas, que pegam "bloqueia/bloquear/bloqueie" de uma vez) e os sinais de
 *   função: começa mandando ("abre", "mostra"), começa perguntando, fala de algo do celular, conta algo que já aconteceu
 *   ("limpei", "cheguei"), fala de como você está. Modelos de sentido sozinhos erram quando a diferença está na função.
 * - **Uma cabeça leve por cima** (regressão logística de três saídas), treinada aqui mesmo em poucos milissegundos.
 *   Nada de modelo novo para baixar, nada sai do celular.
 * - **Conversa de fábrica como contraexemplo**, com frases difíceis de propósito ("esqueci o celular no carro"): é o que ensina
 *   a não abrir um cartão só porque apareceu uma palavra do celular.
 * - **Chances calibradas e cortes medidos.** A temperatura e os cortes abaixo saíram de frases de prova que o treino nunca viu;
 *   o teste `SpeechActTest` mede de novo a cada versão e trava o build se a medida cair.
 * - **Aprende com você, sem piorar.** O que você confirma (👍, correção, "era conversa") entra com peso maior. Antes de valer,
 *   o modelo novo é medido nas frases de prova: se piorar, o Hélio fica com o de fábrica ([adapt]).
 *
 * Lógica pura, sem Android.
 */
object SpeechAct {
    internal const val K = 3
    /** Tamanho da tabela de sinais (cada palavra ou sinal cai numa posição). */
    internal const val DIM = 1 shl 13

    // ---------- parâmetros do treino (medidos em SpeechActTest; mexer aqui pede rodar o teste) ----------
    const val EPOCHS = 60
    const val LEARN = 0.35f
    /** O passo diminui a cada volta: passo = LEARN / (1 + volta × DECAY). */
    const val DECAY = 0.08f
    /** Freio dos pesos (L2): sem ele o modelo decora as frases de fábrica. */
    const val L2 = 0.006f
    /** Suas frases contam mais que as de fábrica. */
    const val MINE_WEIGHT = 3f
    /** Temperatura da calibração: acima de 1 = o modelo estava confiante demais e as chances são amansadas. */
    const val TEMPERATURE = 1.8f

    // ---------- cortes da decisão (uma chance só: a de ser pedido) ----------
    /** Daqui para cima é pedido com certeza. */
    const val COMMAND_AT = 0.80f
    /** Daqui para baixo não é pedido com certeza. Entre os dois cortes o Hélio segue o caminho de sempre. */
    const val OUT_AT = 0.10f
    /** Para "é conversa com certeza", a chance de conversa também precisa passar daqui. */
    const val CHAT_AT = 0.80f
    /** Frase com metade ou mais de palavras nunca vistas: a temperatura é multiplicada por isto (ninguém tem certeza do que não conhece). */
    const val UNSEEN_DAMP = 3f
    /** O modelo com as suas frases pode errar no máximo isto a mais que o de fábrica nas frases de prova (senão não vale). */
    const val GUARD = 0.02f
    /** E pode deixar de achar, com certeza, no máximo esta parte das conversas e dos pedidos de prova. */
    const val FOUND_GUARD = 0.08f

    // ---------- a frase ----------

    /** Abreviações de mensagem que mudam a função da frase ("vc pode…", "n quero"). */
    private val abbrev = mapOf(
        "vc" to "voce", "vcs" to "voces", "ce" to "voce", "pq" to "porque", "q" to "que", "oq" to "o que", "n" to "nao", "nn" to "nao",
        "hj" to "hoje", "tb" to "tambem", "tbm" to "tambem", "td" to "tudo", "mt" to "muito", "mto" to "muito", "mta" to "muita",
        "cel" to "celular", "zap" to "whatsapp", "wpp" to "whatsapp", "insta" to "instagram", "net" to "internet", "bat" to "bateria",
        "blz" to "beleza", "vlw" to "valeu", "obg" to "obrigado", "pfv" to "por favor", "pf" to "por favor", "agr" to "agora",
        "tô" to "to", "tá" to "ta", "wifi" to "wi fi", "qnt" to "quanto", "qto" to "quanto", "kd" to "cade", "dps" to "depois",
    )

    /** As palavras da frase, sem acento, em minúsculas, com as abreviações abertas. */
    fun tokens(raw: String): List<String> =
        HelioText.words(raw).split(' ').filter { it.isNotEmpty() }.flatMap { (abbrev[it] ?: it).split(' ') }.take(MAX_WORDS)

    /** Chave para comparar frases iguais ("Tô cansado hoje!" = "to cansado hoje"). */
    fun key(raw: String): String = tokens(raw).joinToString(" ")

    private const val MAX_WORDS = 40

    private val askOne = setOf("como", "qual", "quais", "quanto", "quantos", "quantas", "quanta", "quem", "onde", "cade", "porque", "quando", "sera")
    private val askTwo = setOf("por que", "o que", "tem como", "da pra", "da para", "sera que", "e se", "tem algum", "tem alguma", "tem algo", "tem alguem")

    /** Verbos que abrem um pedido (mandando ou no infinitivo). */
    private val actionVerbs: Set<String> = (
        "abre abrir abra mostra mostrar mostre liga ligar ligue desliga desligar desligue bloqueia bloquear bloqueie barra barrar corta cortar " +
            "desbloqueia desbloquear desbloqueie reinicia reiniciar reinicie confirma confirmar confirme cancela cancelar cancele " +
            "libera liberar libere solta trava travar trave tranca trancar tranque destranca destrancar destrava destravar valide valida validar " +
            "verifica verificar verifique checa checar cheque confere conferir confira procura procurar procure pesquisa pesquisar pesquise " +
            "busca buscar busque apaga apagar apague exclui excluir exclua deleta deletar limpa limpar limpe otimiza otimizar otimize " +
            "instala instalar instale desinstala desinstalar exporta exportar exporte salva salvar salve envia enviar envie manda mandar mande " +
            "toca tocar pausa pausar pause aumenta aumentar aumente diminui diminuir abaixa abaixar baixa baixar baixe vigia vigiar vigie " +
            "avisa avisar avise lista listar liste roda rodar rode testa testar teste zera zerar zere escaneia escanear varre varrer " +
            "cria criar crie gera gerar gere adiciona adicionar adicione cadastra cadastrar remove remover remova tira tirar tire " +
            "esquece esquecer esqueca lembra lembrar lembre aprenda aprende renomeia renomear troca trocar troque muda mudar mude " +
            "ativa ativar ative desativa desativar desative pare parar inicia iniciar inicie comeca comecar conecta conectar conecte " +
            "desconecta desconectar leia ler traduz traduzir calcula calcular compara comparar compare resume resumir estuda estudar estude " +
            "faz fazer faca ve ver veja atualiza atualizar atualize marca marcar marque usa usar use coloca colocar coloque poe por " +
            "ignora ignorar ignore silencia silenciar esconde esconder fecha fechar feche entra entrar sai sair copia copiar copie " +
            "caca cacar acha achar ache encontra encontrar encontre analisa analisar analise monitora monitorar define definir defina " +
            "guarda guardar guarde restaura restaurar repete repetir repita joga jogar revela revelar recebe receber escolhe escolher"
        ).split(' ').toSet()

    /** Jeitos educados de pedir ("pode abrir…", "quero ver…", "preciso que…"). */
    private val politeOne = setOf("pode", "poderia", "consegue", "quero", "queria", "preciso", "gostaria", "bora", "vamos", "favor")

    /** Coisas de que o Hélio cuida: aparecer uma delas não faz a frase ser pedido, mas pesa junto com os outros sinais. */
    private val domain: Set<String> = (
        "bateria carga memoria ram armazenamento espaco internet rede wi fi dados temperatura processador cpu tela permissoes permissao " +
            "seguranca notificacoes notificacao bluetooth camera cameras microfone arquivos arquivo firewall vpn roteador modem app apps " +
            "aplicativo aplicativos celular aparelho telefone android github repositorio repositorios wallet carteira saldo backup senha " +
            "senhas gavetas gaveta alertas alerta aviso avisos chat chats conector conectores radar nfc usb usbc link links apk varredura " +
            "helio panico trava digital portas porta raio cerebro treino manual jogos btc bitcoin solana usdc usdt eth ethereum dolar " +
            "storage drive downloads rastreador rastreadores airtag oculos volume musica lanterna brilho dns ip api apis conexao conexoes " +
            "virus malware golpe espiao suspeito suspeitos desbloquear bloqueio atualizacao versao configuracoes ajustes tema fundo visual " +
            "hades poseidon helio athenas dionisio apolo fanes bots bot extrato endereco qr relatorio pdf lembrancas memorias campo ima"
        ).split(' ').toSet()

    /** Contar algo que já aconteceu ("limpei", "cheguei", "foi", "tava"): marca de conversa. */
    private val pastWords = setOf(
        "fui", "foi", "era", "eram", "estava", "tava", "estive", "teve", "tive", "fiz", "fez", "ficou", "fiquei", "chegou", "acabou", "caiu", "passou",
        "comi", "vi", "dormi", "perdi", "perdeu", "ganhou", "saiu", "choveu", "disse", "falou", "veio", "vim", "deu", "quis", "soube", "ontem", "anteontem",
    )
    private val notPast = setOf("sei", "rei", "lei", "aqui", "ali", "oi", "ei", "hei", "frei", "meu", "seu")

    /** Falar de si e de como está ("tô cansado", "acho que", "adoro"): marca de conversa. */
    private val selfWords = setOf(
        "to", "estou", "ando", "acho", "penso", "sinto", "adoro", "amo", "odeio", "gosto", "curto", "detesto", "cansado", "cansada", "feliz", "triste",
        "animado", "animada", "ansioso", "ansiosa", "estressado", "estressada", "chateado", "chateada", "preocupado", "preocupada", "fome", "sono",
        "saudade", "saudades", "preguica", "tedio", "entediado", "entediada", "orgulhoso", "orgulhosa", "nervoso", "nervosa",
    )
    private val laughRx = Regex("(?i)\\b(?:k{3,}|(?:ha){2,}h?|(?:he){2,}|rs(?:rs)+|kkk+)\\b")

    /** Gente e bichos da sua vida ("meu pai", "o chefe", "o cachorro"): marca de conversa. */
    private val people = setOf(
        "pai", "mae", "filho", "filha", "filhos", "irmao", "irma", "esposa", "marido", "mulher", "namorada", "namorado", "chefe", "vizinho", "vizinha",
        "amigo", "amiga", "amigos", "sogra", "sogro", "tia", "tio", "vo", "avo", "sobrinho", "sobrinha", "primo", "prima", "cachorro", "gato",
        "pessoal", "galera", "gente", "familia", "criancas", "bebe", "professor", "professora", "colega", "colegas",
    )
    /** Lugares e momentos de história contada ("no carro", "na praia", "semana passada"): marca de conversa. */
    private val scene = setOf(
        "carro", "moto", "onibus", "estrada", "viagem", "hotel", "pousada", "praia", "festa", "trabalho", "escritorio", "firma", "empresa", "escola",
        "mercado", "padaria", "shopping", "cinema", "aeroporto", "academia", "churrasco", "almoco", "jantar", "ferias", "feriado", "aniversario",
        "natal", "passado", "passada", "antigamente", "infancia", "sabado", "domingo", "sexta", "segunda", "semana", "fim",
    )
    /** Palavrinhas que não contam como "palavra de pedido". */
    private val stop = setOf(
        "que", "para", "pra", "com", "uma", "uns", "umas", "por", "dos", "das", "nos", "nas", "meu", "minha", "meus", "minhas", "seu", "sua", "esse", "essa",
        "isso", "este", "esta", "isto", "ele", "ela", "eles", "elas", "voce", "mais", "muito", "muita", "hoje", "agora", "aqui", "bem", "nao", "sim", "tem",
        "ser", "foi", "era", "esta", "estao", "como", "qual", "quais", "quem", "onde", "quando", "quanto", "porque", "tambem", "ainda", "sem", "ate", "the",
    )

    private val linkRx = Regex("(?i)://|\\b[\\w-]+\\.(?:com|br|net|org|io|app|dev)\\b|\\d")

    /**
     * Frases em que o modelo não deve ter certeza, mesmo conhecendo as palavras: com número ou endereço ("a.com", "o 1 é meu"),
     * continuação curta ("e ontem?") e frase de uma ou duas palavras sem marca de conversa ("minha rotina").
     * Nessas vale o caminho de sempre, que conhece o assunto da conversa.
     */
    internal fun fragile(raw: String, t: List<String>): Boolean {
        if (linkRx.containsMatchIn(raw)) return true
        if (t.size <= 3 && t.firstOrNull() == "e") return true
        return t.size <= 2 && t.none { it in selfWords || it in people } && !laughRx.containsMatchIn(raw)
    }

    private fun slot(feature: String): Int = (feature.hashCode() and Int.MAX_VALUE) % DIM

    /**
     * As palavras de pedido de um conjunto de exemplos: aparecem em pelo menos 4 pedidos e nunca fora deles, ou pelo menos
     * 4 vezes mais (em proporção) em pedido do que em pergunta e conversa (regra escolhida na validação cruzada). Sai do treino: comando novo no manual traz as palavras dele.
     */
    fun vocabOf(examples: List<ActExample>): Set<String> {
        val inCommand = HashMap<String, Int>(); val inOther = HashMap<String, Int>()
        var nCommand = 0; var nOther = 0
        for (ex in examples) {
            val words = tokens(ex.text).filter { it.length >= 3 && it !in stop }.toSet()
            if (ex.act == Act.COMMAND) { nCommand++; words.forEach { inCommand[it] = (inCommand[it] ?: 0) + 1 } }
            else { nOther++; words.forEach { inOther[it] = (inOther[it] ?: 0) + 1 } }
        }
        if (nCommand == 0) return emptySet()
        return inCommand.filter { (w, c) ->
            val other = inOther[w] ?: 0
            c >= 4 && (other == 0 || nOther == 0 || c.toFloat() / nCommand >= 4f * other / nOther)
        }.keys
    }

    /** Os sinais da frase (posições na tabela, sem repetir). [vocab] = as palavras de pedido do modelo. */
    fun features(raw: String, vocab: Set<String> = emptySet()): IntArray {
        val t = tokens(raw)
        val out = LinkedHashSet<Int>()
        fun on(f: String) { out += slot(f) }
        if (t.isEmpty()) return IntArray(0)

        // vista 1: as palavras e pedaços delas
        t.forEach { w ->
            on("w:$w")
            if (w.length >= 6) on("p:${w.take(5)}")
        }
        for (i in 0 until t.size - 1) on("b:${t[i]} ${t[i + 1]}")
        on("s:${t[0]}")
        if (t.size >= 2) on("s2:${t[0]} ${t[1]}")
        on("e:${t.last()}")

        // vista 2: a função da frase
        // o começo de verdade: sem "hélio", "ei", "por favor", "me", "voce"
        val head = t.dropWhile { it in setOf("helio", "ei", "oi", "ola", "opa", "por", "favor", "me", "voce", "ai", "entao", "agora", "e") }.ifEmpty { t }
        val first = head[0]
        val two = if (head.size >= 2) "${head[0]} ${head[1]}" else ""
        val question = raw.trim().endsWith("?")
        val ask = first in askOne || two in askTwo
        val imperative = first in actionVerbs || (first in politeOne && head.getOrNull(1) in actionVerbs) ||
            (first in politeOne && head.getOrNull(1) in setOf("que", "me", "de") && head.drop(2).take(2).any { it in actionVerbs })
        val polite = first in politeOne
        val dom = t.count { it in domain }
        val past = t.any { it in pastWords || (it.length >= 5 && it.endsWith("ei") && it !in notPast) || (it.length >= 5 && (it.endsWith("aram") || it.endsWith("eram"))) }
        val self = t.any { it in selfWords }
        val laugh = laughRx.containsMatchIn(raw)
        val you = t.any { it == "voce" || it == "tu" || it == "te" } && "helio" !in t.take(1)
        val folks = t.any { it in people }
        val story = t.any { it in scene }
        val voc = t.count { it in vocab }

        if (question) on("c:?")
        if (ask) on("c:ask")
        if (imperative) on("c:imp")
        if (polite) on("c:polite")
        if (dom > 0) on("c:dom")
        if (dom >= 2) on("c:dom2")
        if (past) on("c:past")
        if (self) on("c:self")
        if (laugh) on("c:laugh")
        if (you) on("c:you")
        if ("nao" in t) on("c:neg")
        if (folks) on("c:folks")
        if (story) on("c:story")
        on("c:voc:" + if (voc >= 3) "3+" else voc.toString())
        on(
            "c:len:" + when (t.size) {
                1 -> "1"
                2 -> "2"
                3, 4 -> "3-4"
                in 5..7 -> "5-7"
                in 8..12 -> "8-12"
                else -> "13+"
            },
        )
        // combinações: é aqui que "palavra do celular" deixa de bastar
        on("c:dom=${dom > 0}&imp=$imperative")
        on("c:dom=${dom > 0}&ask=${ask || question}")
        on("c:dom=${dom > 0}&past=$past")
        on("c:dom=${dom > 0}&self=$self")
        on("c:ask=${ask || question}&you=$you")
        if (!imperative && !ask && !question) on("c:statement")
        if (!imperative && !ask && !question && dom == 0) on("c:statement&nodom")
        if (!imperative && !ask && !question) on("c:statement&voc=${voc.coerceAtMost(2)}")
        if (ask || question) on("c:ask&voc=${voc.coerceAtMost(2)}")
        on("c:dom=${dom > 0}&folks=$folks&story=$story")
        if (!imperative && past) on("c:past&voc=${voc.coerceAtMost(2)}")
        return out.toIntArray()
    }

    internal fun softmax(z: FloatArray, temperature: Float): FloatArray {
        val t = if (temperature <= 0f) 1f else temperature
        val m = z.maxOrNull() ?: 0f
        val e = FloatArray(z.size) { exp(((z[it] - m) / t).toDouble()).toFloat() }
        val s = e.sum()
        return FloatArray(z.size) { e[it] / s }
    }

    // ---------- treino ----------

    /**
     * Treina com os exemplos. Sempre dá o mesmo resultado para a mesma lista (a ordem das voltas é sorteada com semente fixa).
     * Cada ato pesa igual no treino, mesmo com muito mais pedidos que conversas na lista.
     */
    fun train(
        examples: List<ActExample>, epochs: Int = EPOCHS, temperature: Float = TEMPERATURE, remember: Boolean = true,
        learn: Float = LEARN, l2: Float = L2,
    ): ActModel {
        val vocab = vocabOf(examples)
        val data = examples.mapNotNull { ex -> features(ex.text, vocab).takeIf { it.isNotEmpty() }?.let { Triple(it, ex.act.ordinal, ex.mine) } }
        val w = FloatArray(K * DIM)
        val bias = FloatArray(K)
        val known = examples.flatMapTo(HashSet()) { tokens(it.text) }
        if (data.isEmpty()) return ActModel(w, bias, temperature, emptyMap(), vocab, known, 0, 0)
        val count = IntArray(K).also { c -> data.forEach { c[it.second]++ } }
        val classWeight = FloatArray(K) { k -> if (count[k] == 0) 0f else (data.size.toFloat() / (K * count[k])).coerceIn(0.3f, 6f) }
        val order = IntArray(data.size) { it }
        var seed = 0x5EED5EEDL
        fun next(bound: Int): Int {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            return ((seed ushr 33) % bound).toInt()
        }
        for (epoch in 0 until epochs) {
            for (i in order.size - 1 downTo 1) { val j = next(i + 1); val tmp = order[i]; order[i] = order[j]; order[j] = tmp }
            val lr = learn / (1f + epoch * DECAY)
            for (idx in order) {
                val (f, y, mine) = data[idx]
                val z = bias.copyOf()
                for (x in f) for (k in 0 until K) z[k] += w[k * DIM + x]
                val p = softmax(z, 1f)
                val scale = lr * classWeight[y] * (if (mine) MINE_WEIGHT else 1f)
                for (k in 0 until K) {
                    val g = (p[k] - (if (k == y) 1f else 0f)) * scale
                    if (g == 0f) continue
                    bias[k] -= g
                    val base = k * DIM
                    for (x in f) w[base + x] -= g
                }
            }
            val keep = 1f - lr * l2 * data.size / 100f
            for (i in w.indices) w[i] *= keep
        }
        // as suas frases valem na hora, do jeito que você rotulou (a última vence)
        return ActModel(w, bias, temperature, if (remember) memoryOf(examples) else emptyMap(), vocab, known, data.size, data.count { it.third })
    }

    /** As suas frases, do jeito que você rotulou (a última vence). */
    private fun memoryOf(examples: List<ActExample>): Map<String, Act> =
        examples.filter { it.mine }.associate { key(it.text) to it.act }.filterKeys { it.isNotEmpty() }

    /** Mede o modelo em frases que ele não viu. */
    fun measure(model: ActModel, probes: List<ActExample>): ActReport {
        var right = 0; var sureCommand = 0; var sureCommandRight = 0; var sureChat = 0; var sureChatRight = 0
        val per = HashMap<Act, IntArray>()
        for (p in probes) {
            val r = model.read(p.text)
            val cell = per.getOrPut(p.act) { IntArray(2) }
            cell[1]++
            if (r.act == p.act) { right++; cell[0]++ }
            if (r.sureCommand) { sureCommand++; if (p.act == Act.COMMAND) sureCommandRight++ }
            if (r.sureChat) { sureChat++; if (p.act == Act.CHAT) sureChatRight++ }
        }
        return ActReport(probes.size, right, sureCommand, sureCommandRight, sureChat, sureChatRight, per.mapValues { it.value[0] to it.value[1] })
    }

    /** Quanto o modelo erra nas chances (quanto menor, melhor calibrado). Usado para escolher a temperatura. */
    fun loss(model: ActModel, probes: List<ActExample>, temperature: Float): Float {
        if (probes.isEmpty()) return 0f
        var sum = 0.0
        for (p in probes) {
            val f = features(p.text, model.vocab)
            if (f.isEmpty()) continue
            val pr = softmax(model.logits(f), temperature)
            sum -= ln(pr[p.act.ordinal].toDouble().coerceAtLeast(1e-6))
        }
        return (sum / probes.size).toFloat()
    }

    /** A temperatura que melhor calibra o modelo nas frases de prova (de 0,6 a 4,0, de 0,1 em 0,1). */
    fun fitTemperature(model: ActModel, probes: List<ActExample>): Float =
        (6..40).map { it / 10f }.minByOrNull { loss(model, probes, it) } ?: TEMPERATURE

    /** O resultado de [adapt]: o modelo que vale e por quê. */
    data class Adapted(val model: ActModel, val base: ActReport, val personal: ActReport?, val usedMine: Boolean)

    /**
     * Treina com as frases de fábrica + as suas e só fica com o resultado se ele não piorar nas frases de prova.
     * Personalizar com poucos exemplos pode desregular a rejeição (o modelo passa a "ter certeza" errada): por isso a conferência.
     * Mesmo quando o modelo com as suas frases é recusado, as suas frases continuam valendo palavra por palavra (memória).
     */
    fun adapt(builtIn: List<ActExample>, mine: List<ActExample>, probes: List<ActExample>): Adapted {
        // a mesma frase rotulada duas vezes conta uma vez só, com o último rótulo
        val clean = mine.filter { it.mine && key(it.text).length >= 2 && !PhraseFix.unsafe(it.text) && it.text.length <= PhraseFix.MAX_LEN }
            .associateBy { key(it.text) }.values.toList().takeLast(MAX_MINE)
        val baseModel = train(builtIn)
        val baseReport = measure(baseModel, probes)
        if (clean.isEmpty()) return Adapted(baseModel, baseReport, null, false)
        // a medida do modelo novo não usa a memória das suas frases (seria medir a cola, não o que ele aprendeu)
        val learned = train(builtIn + clean, remember = false)
        val personalReport = measure(learned, probes)
        val ok = personalReport.accuracy >= baseReport.accuracy - GUARD &&
            personalReport.chatPrecision >= baseReport.chatPrecision - GUARD &&
            personalReport.commandPrecision >= baseReport.commandPrecision - GUARD &&
            // e não pode "desaprender": continuar achando as conversas e os pedidos que o de fábrica achava
            personalReport.chatFound >= baseReport.chatFound - FOUND_GUARD &&
            personalReport.commandFound >= baseReport.commandFound - FOUND_GUARD
        val kept = if (ok) learned else baseModel
        // aceito ou recusado, as suas frases continuam valendo palavra por palavra
        return Adapted(ActModel(kept.w, kept.bias, kept.temperature, memoryOf(clean), kept.vocab, kept.known, kept.trained, if (ok) clean.size else 0), baseReport, personalReport, ok)
    }

    const val MAX_MINE = 400
}
