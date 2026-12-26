package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.brain.HelioMemory

/**
 * Faz o Hélio entender o jeito que a gente escreve no celular:
 * - abreviações ("vc", "bat", "cel", "zap", "config", "hj"...)
 * - letras repetidas ("bateriaaa")
 * - erros de digitação ("bateira", "seguransa", "temperatuar")
 * E, quando mesmo assim não entende, acha as 2 opções mais parecidas.
 */
object Understand {

    /** Abreviações e gírias → palavra que o Hélio conhece. */
    private val abbrev = mapOf(
        "vc" to "voce", "vcs" to "voces", "ce" to "voce", "pq" to "porque", "q" to "que", "oq" to "o que",
        "tb" to "tambem", "tbm" to "tambem", "td" to "tudo", "tds" to "todos", "msm" to "mesmo",
        "mt" to "muito", "mto" to "muito", "mta" to "muita", "n" to "nao", "naum" to "nao", "nn" to "nao",
        "hj" to "hoje", "amnh" to "amanha", "amn" to "amanha", "agr" to "agora", "dps" to "depois",
        "qnt" to "quanto", "qnto" to "quanto", "qto" to "quanto", "qts" to "quantos", "qnd" to "quando", "qdo" to "quando", "qndo" to "quando",
        "cel" to "celular", "cll" to "celular", "celu" to "celular", "aparelio" to "aparelho",
        "bat" to "bateria", "bate" to "bateria", "batt" to "bateria", "batera" to "bateria",
        "temp" to "temperatura", "temperat" to "temperatura", "mem" to "memoria", "arm" to "armazenamento", "armaz" to "armazenamento",
        "net" to "internet", "wifi" to "wi-fi", "4g" to "dados moveis", "5g" to "dados moveis",
        "wpp" to "whatsapp", "zap" to "whatsapp", "zapzap" to "whatsapp", "whats" to "whatsapp", "insta" to "instagram", "ig" to "instagram",
        "face" to "facebook", "fb" to "facebook", "yt" to "youtube", "tt" to "tiktok", "spoti" to "spotify",
        "config" to "configuracoes", "configs" to "configuracoes", "conf" to "configuracoes", "ajuste" to "ajustes",
        "notif" to "notificacoes", "notifs" to "notificacoes", "perm" to "permissoes", "perms" to "permissoes",
        "seg" to "seguranca", "segur" to "seguranca", "gh" to "github", "git" to "github", "repo" to "repositorio", "repos" to "repositorios",
        "info" to "informacoes", "infos" to "informacoes", "cmd" to "comandos", "cmds" to "comandos", "msg" to "mensagem",
        "pfv" to "por favor", "pf" to "por favor", "pls" to "por favor", "plz" to "por favor", "obg" to "obrigado", "obgd" to "obrigado",
        "vlw" to "valeu", "blz" to "beleza", "tmj" to "tamo junto", "pdc" to "pode crer", "flw" to "falou", "fmz" to "firmeza", "sist" to "sistema", "graf" to "grafico", "hist" to "historico",
        "otimiza" to "otimizar", "limpa" to "limpar", "atualiza" to "atualizar", "apaga" to "apagar", "mostra" to "mostrar",
        "ram" to "ram", "proc" to "processador", "app" to "app", "apps" to "apps", "aplicativos" to "apps",
        "bloq" to "bloquear", "ligacoes" to "ligacoes", "tel" to "telefone",
        "previ" to "previsao", "chuv" to "chuva", "tempo" to "tempo", "varre" to "varredura", "scan" to "varredura", "escanear" to "varredura",
        "hack" to "hacker", "hackeado" to "hackeado", "virus" to "virus", "antivirus" to "seguranca",
        "digi" to "digital", "senha" to "senha", "biometria" to "digital", "pinzinho" to "pin",
        "bakcup" to "backup", "bacup" to "backup", "backp" to "backup", "bkp" to "backup", "becape" to "backup", "beckup" to "backup", "bekup" to "backup", "backups" to "backup",
        "loguin" to "login", "logim" to "login", "loggin" to "login",
        // dicionário do Hélio (0.98.0): gírias e abreviações de mensagem
        "vdd" to "verdade", "sla" to "sei la", "kd" to "cade", "fds" to "fim de semana", "qq" to "qualquer", "qlq" to "qualquer",
        "qualq" to "qualquer", "cmg" to "comigo", "ctg" to "contigo", "nd" to "nada", "ngm" to "ninguem", "alg" to "alguem",
        "aki" to "aqui", "aq" to "aqui", "eh" to "e", "tah" to "ta", "dnv" to "de novo", "tbem" to "tambem", "hrs" to "horas",
        "add" to "adicionar", "cfg" to "configuracoes", "tlg" to "ta ligado", "ent" to "entao", "intendi" to "entendi",
        "telegran" to "telegram", "tg" to "telegram", "nubak" to "nubank",
        "blutu" to "bluetooth", "bluetooh" to "bluetooth", "blutooth" to "bluetooth", "bluetoth" to "bluetooth", "bluetuth" to "bluetooth",
        "uaifai" to "wi-fi", "waifai" to "wi-fi", "wify" to "wi-fi",
        // cidades pelo apelido ("tá quente em SP?")
        "sp" to "sao paulo", "sampa" to "sao paulo", "rj" to "rio de janeiro", "bh" to "belo horizonte", "poa" to "porto alegre",
        "bsb" to "brasilia", "cwb" to "curitiba", "floripa" to "florianopolis", "ssa" to "salvador",
    )

    /**
     * Palavras de pedido que o Hélio conhece: as do corretor, as abreviações já traduzidas e os verbos que abrem um pedido.
     * A voz usa para escolher, entre as transcrições, a que "fala a língua do Hélio" (Lexicon.score).
     */
    val vocabWords: Set<String> by lazy {
        vocab + abbrev.values.flatMap { it.split(' ') }.filter { it.length >= 2 } + chatActionVerbs
    }

    /** Palavras que o Hélio usa para entender pedidos (alvo da correção de digitação). */
    private val vocab: Set<String> by lazy {
        setOf(
            "bateria", "carga", "carregando", "carregar", "carregamento", "carregador", "descarga", "autonomia", "energia",
            "memoria", "armazenamento", "espaco", "liberar", "limpar", "limpeza", "duplicados", "arquivos", "lixo", "cheio",
            "temperatura", "quente", "esquentando", "aquecendo", "calor",
            "seguranca", "suspeito", "suspeitos", "permissoes", "permissao", "varredura", "protecoes", "espiao", "malware", "golpe", "invadido", "hacker",
            "sistema", "processador", "nucleos", "rede", "internet", "dados", "moveis", "velocidade", "sinal", "sensores", "brilho",
            "clima", "chuva", "chover", "previsao", "temperatura", "frio", "guarda-chuva", "amanha", "cidade",
            "github", "repositorio", "repositorios", "visitas", "visualizacoes", "commits", "builds", "alertas", "dependabot", "segredos",
            "otimizar", "otimizacao", "lento", "travando", "acelerar", "desempenho",
            "bloquear", "bloqueador", "bloqueio", "chamadas", "ligacoes", "ligacao", "contatos", "spam", "golpista",
            "grafico", "graficos", "historico", "resumo", "ajuda", "comandos", "configuracoes", "ajustes", "opcoes",
            "trava", "travar", "panico", "digital", "biometria", "desbloquear", "instalar", "instalacao", "desinstalar", "instalados",
            "conheco", "confio", "conhecidos", "apps", "aplicativo", "abrir", "tema", "escuro", "claro", "notificacoes",
            "acessibilidade", "administrador", "microfone", "camera", "localizacao", "contatos", "tempo", "tela", "usados",
            "obrigado", "piada", "lembrar", "esquecer", "aprenda", "alerta", "avise", "avisar",
            "bluetooth", "conexoes", "conexao", "roteador", "clonada", "lanterna", "volume",
            "propaganda", "anuncio", "anuncios", "roubaram", "roubado", "furtado", "socorro", "esquisito", "estranho", "lento",
            "travando", "pesado", "descarrega", "codigo", "verificacao", "golpe",
            // só palavras longas e sem "vizinhas" comuns (uma palavra curta aqui faria "fala" virar "sala", "tentar" virar "deitar"…)
            "dolar", "euro", "bitcoin", "ethereum", "preco", "cotacao", "cripto", "quem", "significa",
            "pesquisar", "pesquisa", "pesquise", "buscar", "busque", "google", "youtube", "noticias", "videos", "imagens", "maps",
            "conector", "conectores", "conectar", "conectado", "conectados", "conectada", "offline", "firewall",
            "download", "downloads", "baixei", "baixados", "recebidos",
            "historico", "madrugada", "manual", "documentacao", "validar", "validacao", "documento",
            "escuta", "escutar", "espiona", "entediado", "entediada", "cheguei", "criador", "tentar", "tenta", "tente", "garagem",
            "ligado", "ligada", "ligados", "conectado", "conectada", "usando", "alguem", "vizinho", "nele", "nela",
            "vigiar", "vigie", "aparelho", "aparelhos", "dispositivos", "conectados", "apelido", "modem", "upnp", "telnet", "invadido",
            "bloqueado", "bloqueados", "bloqueada", "bloqueadas", "bloqueei", "atalhos", "usados",
            "feito", "pronto", "voltar", "volta", "novamente", "repete", "repetir", "menu", "inicio", "liberei", "ativei", "permiti",
            "kotlin", "programacao", "baixou", "baixaram", "clonou", "clonaram", "clone", "clones",
        )
    }

    /** Palavras comuns que NUNCA são "corrigidas" (para não trocar o sentido). */
    private val common = setOf(
        // "entrar" virava "tentar" e "trazer" virava "travar": no login e no backup isso muda o sentido
        "entrar", "entra", "entrei", "trazer", "traga", "backup", "drive", "login", "logar", "dono", "copia", "copias",
        // radar Bluetooth: "radar" não pode virar outra palavra parecida
        "radar", "rastreador", "rastreadores", "rastreando", "rastreado", "rastreada", "airtag", "airtags", "smarttag", "smarttags", "escanear", "escaneia", "perto",
        // guarda e modo discreto: palavras certas que o corretor não pode trocar por uma parecida
        "cerebro", "embeddinggemma", "biblioteca", "conversa", "gemma", "aula", "professor", "comendo", "comem", "comeu", "puxando", "drenando", "sugando", "chupando", "consomem", "consumindo", "gastando", "guarda", "discreto", "discreta", "invisivel", "visivel", "exposto", "exposta", "tentativas", "tentativa", "tentou", "pareamento", "parear", "pareado", "pareados",
        // "cheque o wifi" virava "cheguei o wifi"
        "cheque", "checa", "checar", "confere", "conferir", "confira", "verifique", "verifica", "verificar",
        "como", "esta", "estou", "estamos", "estao", "quero", "queria", "fazer", "pode", "poderia", "voce", "voces", "isso", "esse",
        "essa", "este", "aqui", "agora", "hoje", "ontem", "sempre", "nunca", "muito", "muita", "pouco", "mais", "menos", "quando",
        "quanto", "quantos", "quantas", "onde", "qual", "quais", "porque", "para", "pela", "pelo", "sobre", "entre", "depois",
        "antes", "ainda", "tambem", "tudo", "todos", "todas", "nada", "algo", "alguem", "alguma", "algum", "minha", "meus",
        "minhas", "dele", "dela", "tenho", "temos", "ficou", "fica", "ficar", "vamos", "sera", "seria", "posso", "deve", "devo",
        "preciso", "precisa", "sabe", "saber", "conta", "diga", "dizer", "mostrar", "mostre", "veja", "olha", "olhe", "favor",
        "certo", "errado", "ruim", "melhor", "pior", "coisa", "coisas", "cima", "baixo", "dentro", "fora", "casa", "trabalho",
        "semana", "noite", "tarde", "manha", "hora", "horas", "minuto", "minutos", "segundo", "segundos", "vezes", "volta",
        "novo", "nova", "velho", "antigo", "grande", "pequeno", "rapido", "devagar", "forte", "fraco", "alto", "baixa", "ligado",
        "desligado", "ligar", "desligar", "fechar", "quem", "nome", "talvez", "entao", "assim", "tipo", "jeito", "forma",
        "parte", "toda", "todo", "mesmo", "outra", "outro", "cada", "pois", "porem", "desde", "contra", "durante", "apos",
        "perto", "longe", "maior", "menor", "primeiro", "ultimo", "ultima", "proximo", "proxima", "deixa", "deixar", "manter",
        "usar", "usando", "usei", "vejo", "acho", "achei", "sinto", "parece", "quer", "querem", "gosto", "gostei", "isto",
        "aquilo", "aquele", "aquela", "comigo", "nossa", "nosso", "lado", "fala", "falar", "falou", "pergunta", "resposta",
        "responde", "responda", "verdade", "claro", "aprenda", "aprender", "esqueca", "lembra", "lembre", "celular", "aparelho",
        "telefone", "whatsapp", "instagram", "facebook", "youtube", "tiktok", "spotify", "beleza", "valeu", "helio", "oque",
        "fazendo", "funciona", "funcionando", "problema", "mensagem", "dinheiro", "banco", "conta", "senha", "pessoa", "gente",
        // formas de verbo e adjetivo (são palavras certas, não erros)
        "bloqueado", "bloqueada", "bloqueados", "instalado", "instalada", "conectado", "conectar", "desconectar", "atualizado",
        "atualizar", "atualizacao", "suspeita", "suspeitas", "seguro", "segura", "visitou", "chamada", "ligou", "rodando",
        "gastando", "gasta", "gastou", "consumo", "consome", "esquentou", "esquenta", "carregou", "carrega", "descarregando",
        "descarregou", "limpo", "otimizado", "travou", "travado", "lenta", "demora", "demorando", "notificacao", "alarme",
        "aviso", "avisos", "abre", "abra", "fecha", "feche", "liga", "desliga", "ativa", "ative", "ativar", "desativa",
        "desative", "desativar", "instala", "instale", "remove", "remova", "remover", "apaga", "apague", "apagar", "melhora",
        "melhorar", "verifica", "verificar", "verifique", "checa", "checar", "analisa", "analise", "analisar", "procura",
        "procurar", "encontra", "encontrar", "acha", "achar", "manda", "mande", "mandar", "envia", "enviar", "baixar", "baixei",
        "subir", "escolher", "escolhe", "trocar", "troca", "muda", "mudar", "liberar", "libera", "gasto", "gastos", "dias",
        // viravam outra palavra: "sozinho" → "vizinho", "aberto" → "alerta", "confiar" → "confio", "invasivo" → "invadido"
        "sozinho", "sozinha", "aberto", "aberta", "confiar", "invasivo", "iniciar",
    )

    /** Distância de edição com troca de letras vizinhas ("bateira" → "bateria" = 1). */
    private fun dist(a: String, b: String, max: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            var rowMin = Int.MAX_VALUE
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
                d[i][j] = v
                rowMin = minOf(rowMin, v)
            }
            if (rowMin > max) return max + 1
        }
        return d[a.length][b.length]
    }

    /**
     * Palavras de verdade do português (lista de frequência, sem acento; licenses/CC-BY-SA-4.0-wordfreq.txt).
     * Uma palavra desta lista não é erro de digitação: o corretor não troca "parede" por "rede", "solar" por "dolar",
     * "viajar" por "vigiar" nem "modelo" por "modem". Vazio se o arquivo não abrir (aí vale o corretor de antes).
     */
    private val dictionary: Set<String> by lazy {
        runCatching {
            Understand::class.java.getResourceAsStream("/helio/palavras-pt.txt")?.bufferedReader(Charsets.UTF_8)?.useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toHashSet()
            }
        }.getOrNull() ?: emptySet()
    }

    /** Palavras reais que só se parecem com uma do Hélio pelo começo ("nuclear" não é "núcleos", "interno" não é "internet"). */
    private val neverFix = setOf(
        "nuclear", "interno", "interna", "internos", "internas", "segurando", "segurou", "pesadelo", "pesadelos", "carreira", "carreiras",
        "liberal", "liberais", "historia", "historias", "inicial", "iniciais",
    )

    /** Palavra que está na lista do português (sem acento, minúsculas). */
    fun isRealWord(w: String): Boolean = w in dictionary

    /**
     * Palavra real só vira outra se for a mesma palavra com outra terminação ("cameras" → "camera", "chamado" → "chamadas"):
     * o começo em comum cobre quase as duas inteiras.
     */
    private fun sameStem(a: String, b: String): Boolean {
        val n = a.zip(b).takeWhile { (x, y) -> x == y }.size
        return n >= maxOf(5, maxOf(a.length, b.length) - 3)
    }

    /** Corrige uma palavra digitada errado, se houver UMA palavra conhecida bem perto. */
    private fun fix(w: String, keep: Set<String>): String {
        if (w.length < 4 || w in vocab || w in common || w in keep || w in neverFix || w.any { it.isDigit() }) return w
        val max = if (w.length <= 5) 1 else 2
        val near = vocab.map { it to dist(w, it, max) }.filter { it.second <= max }
        if (near.isEmpty()) return w
        val best = near.minOf { it.second }
        val winners = near.filter { it.second == best }.map { it.first }.distinct()
        if (winners.size != 1) return w
        // palavra que existe em português: só troca se for a mesma palavra com outra terminação
        if (isRealWord(w) && !sameStem(w, winners[0])) return w
        return winners[0]
    }

    /**
     * [w] aparece em [q] no começo de uma palavra: "rede" vale em "minha rede" e "redes", não em "parede";
     * "carga" não vale em "descarga". Termo que não começa com letra ("°", " e ") vale em qualquer lugar.
     */
    fun startsWord(q: String, w: String): Boolean {
        if (w.isEmpty()) return false
        if (!w[0].isLetterOrDigit()) return w in q
        var i = q.indexOf(w)
        while (i >= 0) {
            if (i == 0 || !q[i - 1].isLetterOrDigit()) return true
            i = q.indexOf(w, i + 1)
        }
        return false
    }

    /**
     * Texto já sem acentos e em minúsculas → versão que o Hélio entende melhor.
     * [keep] = palavras que nunca devem ser trocadas (nomes de apps, repositórios...).
     * Ex.: "qnt de bat vc acha q tem hj??" → "quanto de bateria voce acha que tem hoje"
     */
    fun clean(q: String, keep: Set<String> = emptySet()): String {
        val squeezed = com.coffeelabs.monitor.util.HelioText.squeeze(punct.replace(repeated.replace(q, "$1"), " ")) // "bateriaaa" → "bateria"
        return squeezed.split(' ').joinToString(" ") { w -> abbrev[w] ?: fixCached(w, keep) }.trim()
    }

    private val repeated = Regex("([a-z])\\1{2,}")
    private val punct = Regex("[!?.,;:]+")

    /**
     * A mesma palavra é corrigida muitas vezes por mensagem (cada habilidade limpa a frase de novo): guarda as
     * últimas respostas do corretor. Só quando não há nomes protegidos ([keep]), que mudam de celular para celular.
     */
    private val fixMemo = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 2000
    }

    private fun fixCached(w: String, keep: Set<String>): String {
        if (keep.isNotEmpty() && w in keep) return w
        synchronized(fixMemo) { fixMemo[w] }?.let { return it }
        val out = fix(w, emptySet())
        synchronized(fixMemo) { fixMemo[w] = out }
        return out
    }

    // ---------- conversa x pedido ----------

    /** A frase fala do celular ("meu celular", "minha bateria", "do aparelho", "os apps"). */
    private val deviceRx = Regex(
        "\\b(?:celular|cel|aparelho|telefone|smartphone|android|apps?|aplicativos?)\\b|" +
            "\\b(?:meu|minha|meus|minhas|o|a|os|as|do|da|dos|das|no|na)\\s+(?:bateria|carga|memoria|ram|armazenamento|espaco|internet|rede|wi-fi|dados|" +
            "temperatura|processador|cpu|tela|permiss\\w*|seguranca|notificac\\w*|bluetooth|camera|cameras|microfone|arquivos?)\\b",
    )
    private val askStart = Regex("^(?:como|qual|quais|quanto|quantos|quantas|quanta|quem|onde|cade|por que|porque|pq|o que|oque|sera que|tem como|da pra|da para)\\b")

    /**
     * A frase parece conversa, não pedido: afirmação (sem "?"), com 5 palavras ou mais, que não começa com verbo de ação
     * nem com pergunta e não fala do celular. Ex.: "hoje tá muito quente aqui em SP", "a pizza chegou fria", "limpei a casa hoje".
     * Com a conversa livre pronta, essas frases vão para ela em vez de cair num cartão do celular pela palavra-chave.
     * [q] = já limpa (sem acento, minúsculas); [raw] = como você escreveu (para ver o "?").
     */
    fun looksLikeChat(q: String, raw: String): Boolean {
        if (raw.trim().endsWith("?")) return false
        val plain = stripPolite(q) ?: q
        val words = plain.split(' ').filter { it.isNotBlank() }
        if (words.size < 5) return false
        if (askStart.containsMatchIn(plain)) return false
        if (words.first() in chatActionVerbs) return false
        return !deviceRx.containsMatchIn(plain)
    }

    /** Verbos que abrem um pedido ("mostra…", "liga…", "abre…"): frase que começa assim é comando, não conversa. */
    private val chatActionVerbs = setOf(
        "liga", "ligar", "ligue", "desliga", "desligar", "desligue", "mostra", "mostrar", "mostre", "abre", "abrir", "abra", "checa", "checar", "cheque",
        "verifica", "verificar", "verifique", "procura", "procurar", "procure", "ve", "ver", "veja", "ativa", "ativar", "desativa", "desativar",
        "aumenta", "aumentar", "diminui", "diminuir", "abaixa", "otimiza", "otimizar", "limpa", "limpar", "faz", "faca", "vigia", "vigiar",
        "confere", "conferir", "confira", "bloqueia", "bloquear", "bloqueie", "libera", "liberar", "libere", "apaga", "apagar", "apague",
        "me", "manda", "mande", "envia", "envie", "pesquisa", "pesquise", "busca", "busque", "lista", "listar", "avisa", "avise", "trava", "travar",
        "zera", "zerar", "roda", "rodar", "testa", "testar", "valida", "validar", "valide", "instala", "instalar", "remove", "remover", "toca", "tocar",
    )

    private val politeStart = Regex(
        "^(?:(?:oi|ola|ei|hey|opa|e ai|bom dia|boa tarde|boa noite)\\s+)?(?:h[eé]lio\\s+)?(?:por favor\\s+|por gentileza\\s+)?" +
            "(?:(?:sera que\\s+)?voce\\s+(?:pode|poderia|consegue|sabe)\\s+(?:me\\s+)?|(?:sera que\\s+)?(?:pode|poderia|consegue|da pra|da para|tem como|teria como)\\s+(?:voce\\s+)?(?:me\\s+)?|" +
            "(?:eu\\s+)?(?:queria|quero|gostaria|preciso)\\s+(?:de\\s+)?(?:que voce\\s+)?(?:saber\\s+)?(?:me\\s+)?|sabe me dizer\\s+|me (?:diz|diga|fala|fale|conta|conte|informa|informe)\\s+(?:ai\\s+)?)?",
    )
    private val politeEnd = Regex("(?:\\s+(?:por favor|por gentileza|pra mim|para mim|ai|agora|rapidinho|h[eé]lio))+$")

    /** "hélio voce poderia me mostrar a bateria por favor" → "mostrar a bateria". null se não mudou nada. */
    fun stripPolite(q: String): String? {
        val out = politeEnd.replace(politeStart.replace(q.trim(), ""), "").trim()
        return out.takeIf { it.isNotBlank() && it != q.trim() }
    }

    // ---------- "você quis dizer?" ----------

    /** Pedidos que o Hélio sabe fazer: (texto do botão, pergunta enviada). */
    private val known = listOf(
        "Como está a bateria?" to "como esta a bateria",
        "Velocidade de descarga" to "velocidade de descarga",
        "Abra RAM" to "abra ram",
        "Abra memória" to "abra memoria",
        "Liberar espaço" to "liberar espaco",
        "Arquivos duplicados" to "arquivos duplicados",
        "Otimizar o celular" to "otimizar o celular",
        "Temperatura do celular" to "temperatura do celular",
        "Uso de dados" to "uso de dados",
        "Tempo de tela" to "tempo de tela",
        "Apps instalados recentes" to "apps instalados recentes",
        "Tem algo suspeito?" to "tem algo suspeito",
        "Varredura agora" to "varredura agora",
        "Quem usa microfone e câmera?" to "permissoes dos apps microfone camera localizacao",
        "Proteções do aparelho" to "protecoes do aparelho",
        "Sistema" to "sistema",
        "Saúde da bateria" to "saude da bateria",
        "Rede e Wi-Fi" to "sistema rede wi-fi internet",
        "Esse Wi-Fi é seguro?" to "wi-fi rede seguro seguranca validar verificar",
        "Notificações do Hélio" to "notificacoes avisos pop-up bluetooth conexoes vpn usb",
        "Como está o clima?" to "como esta o clima",
        "Vai chover amanhã?" to "vai chover amanha",
        "O que aconteceu no GitHub?" to "o que aconteceu no github",
        "Visitas do GitHub" to "visitas do github",
        "Alertas de segurança do GitHub" to "alertas de seguranca do github",
        "Quem foi bloqueado?" to "quem foi bloqueado chamadas",
        "Bloquear chamadas suspeitas" to "bloquear chamadas suspeitas golpe spam",
        "Modo trava" to "modo trava",
        "Configurações do Hélio" to "configuracoes do helio",
        "Travar o Hélio com digital" to "travar o helio com digital",
        "Ligar guarda de instalação" to "ligar guarda de instalacao",
        "Vou instalar um app" to "vou instalar um app apk",
        "Apps conhecidos" to "apps conhecidos",
        "Esse app é seguro?" to "app aplicativo seguro confiavel perigoso espiona raio-x pesquisar sobre",
        "Abrir ao desbloquear" to "abrir sozinho ao desbloquear destravar celular aparecer automatico",
        "Meus alertas" to "meus alertas",
        "Resumo do celular" to "resumo do celular",
        "O que você sabe fazer?" to "o que voce sabe fazer comandos ajuda",
        "Estou com um problema" to "problema ajuda socorro estranho errado",
        "Liga o Bluetooth" to "ligar desligar bluetooth",
        "Procurar atualização" to "procurar atualizacao versao nova atualizar helio",
        "O que eu mais uso?" to "o que eu mais uso atalhos favoritos mais usados",
        "Quem está no meu Wi-Fi?" to "quem esta no meu wi-fi aparelhos conectados rede casa quantos dispositivos",
        "Checar roteador" to "checar roteador modem seguranca portas upnp",
        "O que você não entendeu?" to "o que voce nao entendeu frases lista",
        "Status de segurança" to "status de seguranca varredura 30 minutos aviso",
        "Histórico da rede" to "historico da rede quem entrou saiu conectou madrugada",
        "Vou dormir" to "vou dormir rotina noite deitar",
        "Saí de casa" to "sai de casa saindo rotina saida",
        "Cheguei em casa" to "cheguei em casa rotina chegada",
        "Cotação do dólar e do Bitcoin" to "cotacao preco dolar euro bitcoin btc cripto quanto esta",
        "Pesquisar na internet" to "pesquisar buscar no google internet chrome youtube noticias sobre",
        "Meus chats" to "chats trocar de chat mudar conversa separada lembrancas memoria do chat",
        "Quais apps usam mais RAM?" to "quais apps usam mais ram quem esta comendo a memoria ram app pesado",
        "Conectores do Hélio" to "conectores internet do helio sites portao firewall",
        "O que saiu do celular hoje?" to "o que saiu do celular enviou registro internet",
        "Vigiar downloads" to "vigiar downloads arquivos recebidos baixados conferir pasta",
        "Isso é golpe?" to "isso e golpe link mensagem suspeita analisar verificar seguro",
        "Mande o arquivo" to "mande o html arquivo relatorio compartilhar enviar",
        "Verificar manual de API" to "verificar manual de api html arquivo documento validar",
        "Minhas câmeras" to "minhas cameras mostrar camera ver camera ao vivo",
        "Mudar de câmera" to "mudar trocar proxima camera",
        "Adicionar câmera" to "adicionar cadastrar nova camera",
        "Vigiar minha rede" to "vigiar minha rede casa aparelho novo avisar",
        "Guarda" to "guarda tentativas pareamento rastreadores",
        "Cérebro do Hélio" to "cerebro modelo entendimento embeddinggemma",
        "Conversa livre" to "conversa livre gemma conversar bate papo",
        "Aula do Hélio" to "aula professor ensinar treinar revisar frases",
        "Modo discreto" to "discreto invisivel visivel exposto esconder ocultar",
        "Manual do Kotlin" to "manual do kotlin programacao programar codigo linguagem java",
    )

    /** Textos dos botões de "você quis dizer?" (o teste confere que todos funcionam). */
    val knownLabels: List<String> get() = known.map { it.first }

    /**
     * Exemplos de fábrica do cérebro: (pedido, frase natural), várias frases por pedido (brain/SenseExamples.kt).
     * Frase compara melhor com frase do que com a lista de palavras do "você quis dizer?".
     */
    val knownExamples: List<Pair<String, String>> get() = com.coffeelabs.monitor.brain.SenseExamples.phrases.map { (phrase, label) -> label to phrase }

    private val stop = setOf("o", "a", "os", "as", "um", "uma", "de", "do", "da", "dos", "das", "e", "que", "no", "na", "em", "me", "meu", "minha", "pra", "para", "com", "por", "voce", "helio", "eu", "se", "ta", "esta", "como", "qual", "quero")

    private fun words(s: String) = s.split(' ').filter { it.length > 1 && it !in stop }

    /** Parecença entre duas palavras (0 a 1), tolerando erro de digitação. */
    fun wordSim(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length >= 4 && b.length >= 4 && (a.startsWith(b.take(4)) || b.startsWith(a.take(4)))) return 0.8
        val m = maxOf(a.length, b.length)
        val d = dist(a, b, 3)
        return if (d > 3) 0.0 else (1.0 - d.toDouble() / m).coerceAtLeast(0.0) * 0.9
    }

    /** As 2 opções mais próximas do que você pediu. */
    fun didYouMean(q: String, recent: List<String> = emptyList()): List<Pair<String, String>> {
        val qw = words(q)
        if (qw.isEmpty()) return emptyList()
        val scored = known.map { (label, query) ->
            val kw = words(query)
            val s = qw.sumOf { w -> kw.maxOfOrNull { wordSim(w, it) }?.takeIf { it >= 0.6 } ?: 0.0 } / qw.size
            Triple(label, query, s)
        }.filter { it.third >= 0.3 }.sortedByDescending { it.third }
        val picks = scored.take(2).map { it.first to it.second }.toMutableList()
        // completa com o que você mais pergunta
        recent.filter { r -> picks.none { it.first == r } }.take(2 - picks.size).forEach { picks += it to it }
        return picks.take(2)
    }

    /** "abrir instagran": apps com nome parecido (para sugerir quando não achou certinho). */
    fun nearApps(target: String, apps: List<AppEntry>): List<AppEntry> =
        apps.asSequence().filter { it.hasLauncher && it.enabled }
            .map { a ->
                val l = HelioMemory.norm(a.label)
                a to maxOf(wordSim(l, target), l.split(' ').maxOf { wordSim(it, target) })
            }
            .filter { it.second >= 0.5 }
            .sortedByDescending { it.second }
            .take(2).map { it.first }.toList()
}
