package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.util.HelioText

/**
 * Dicionário do Hélio (0.98.0): os jeitos diferentes de pedir a mesma coisa viram o jeito que as regras conhecem.
 *
 * - Sinônimos de ação: "barra", "impede", "veta" → "bloquear"; "exibe" → "mostrar"; "examina", "inspeciona" → "verificar".
 * - Fala do dia a dia: "tá" → "está", "pra" → "para", "cadê" → "onde está", "dá uma olhada no" → "verificar o".
 * - Nomes escritos separados ou "de ouvido": "wi fi", "uai fai" → "wi-fi"; "tik tok" → "tiktok"; "whats app" → "whatsapp".
 * - Coisas de segurança: "spyware", "keylogger" → "espião"; "phishing" → "golpe"; "invadiram meu celular" → "fui hackeado".
 *
 * Só entra quando o Hélio NÃO entendeu a frase como você escreveu (o que já funciona não muda).
 * Segurança: frase com "não", "nunca", "nem", "sem" ou "jamais" não é reescrita, para um sinônimo nunca inverter
 * um pedido ("não barra o WhatsApp" continua como você escreveu).
 * Tudo aqui é local: nenhuma palavra sai do celular.
 */
object Lexicon {

    /** Frase com negação: o dicionário não mexe (o sentido depende do "não"). */
    private val negation = Regex("\\b(?:nao|nunca|jamais|nem|sem|naum|n)\\b")

    /** "dá uma olhada", "faz uma checagem", "dar uma conferida" (vira "verificar"). */
    private const val LOOK = "\\b(?:da|de|dar|faz|faca|fazer) uma (?:olhada|olhadinha|conferida|checada|checagem|verificada|analisada|geral|varrida)"

    /** Regras em ordem: (procura, troca). A frase já chega sem acento, minúscula e sem pontuação. */
    private val rules: List<Pair<Regex, String>> = listOf(
        // nomes escritos separados ou de ouvido
        "\\b(?:wi fi|wai fai|uai fai|uaifai|uai-fai|waifai|wify|wifii)\\b" to "wi-fi",
        "\\btik tok\\b" to "tiktok",
        "\\bwhats app\\b|\\bwhats\\b|\\bzap zap\\b" to "whatsapp",
        "\\byou tube\\b" to "youtube",
        "\\bg mail\\b" to "gmail",
        "\\bchat gpt\\b" to "chatgpt",
        "\\b(?:blutu|blututi|blutufi|bluetooh|blutooth|bluetoth|bluetoot|bluetuth|blue tooth)\\b" to "bluetooth",
        "\\brouter\\b" to "roteador",
        "\\b(?:cel|celu|cll)\\b" to "celular",
        "\\b(?:lerdo|lerda|lerdao|arrastando)\\b" to "lento",
        // fala do dia a dia
        "\\b(?:cade|kd)\\b" to "onde esta",
        "\\bqual que e\\b" to "qual e",
        "\\bo que que\\b" to "o que",
        "\\b(?:ta|tah)\\b" to "esta",
        "\\btao\\b(?= (?:ligad|conectad|abert|instalad|rodando|usando|gastando|consumindo))" to "estao",
        "\\bto\\b" to "estou",
        "\\btava\\b" to "estava",
        "\\btamo\\b(?! junto)" to "estamos",
        "\\bpras\\b" to "para as",
        "\\bpros\\b" to "para os",
        "\\bpra\\b" to "para",
        "\\bpro\\b" to "para o",
        "\\bnum\\b" to "em um",
        "\\bnuma\\b" to "em uma",
        // "dá uma olhada no Wi-Fi", "faz uma checagem no celular"
        "$LOOK no\\b" to "verificar o",
        "$LOOK na\\b" to "verificar a",
        "$LOOK nos\\b" to "verificar os",
        "$LOOK nas\\b" to "verificar as",
        "$LOOK(?: em)?\\b" to "verificar",
        // sinônimos de ação
        "\\b(?:barra|barre|barrar|impede|impeca|impedir|veta|vete|vetar)\\b" to "bloquear",
        "\\b(?:corta|corte|cortar)\\b(?= (?:a |o )?(?:internet|net|rede|conexao|acesso|dados|wi-fi))" to "bloquear",
        "\\b(?:solta|solte|soltar|permite|permita|permitir|autoriza|autorize|autorizar)\\b(?= (?:a |o )?(?:internet|net|rede|conexao|acesso|dados))" to "liberar",
        "\\b(?:exibe|exiba|exibir|apresenta|apresente|apresentar)\\b" to "mostrar",
        "\\b(?:examina|examine|examinar|inspeciona|inspecione|inspecionar|averigua|averigue|averiguar|vasculha|vasculhe|vasculhar)\\b" to "verificar",
        "\\b(?:acende|acenda|acender)\\b" to "ligar",
        "\\b(?:sobe|suba|subir|aumenta|aumente) (?:o )?(?:som|volume)\\b" to "aumentar o volume",
        "\\b(?:baixa|abaixa|abaixe|diminui|diminua) (?:o )?(?:som|volume)\\b" to "diminuir o volume",
        // nomes do aparelho e da conexão
        "\\b(?:smartphone|telefone celular|aparelho celular)\\b" to "celular",
        "\\b(?:rede movel|internet movel|internet do chip|dados do chip|plano de dados)\\b" to "dados moveis",
        "\\b(?:conexao de internet|sinal de internet|sinal da internet)\\b" to "internet",
        "\\baplicativo\\b" to "app",
        // segurança
        "\\b(?:spyware|stalkerware|keylogger|trojan|cavalo de troia|rastreador escondido)\\b" to "espiao",
        "\\b(?:phishing|fishing|pishing)\\b" to "golpe",
        "\\b(?:invadiram|hackearam|entraram no|entraram em) (?:o |meu |no meu )?(?:celular|telefone|aparelho)\\b" to "fui hackeado",
    ).map { (pattern, into) -> Regex(pattern) to into }

    /**
     * Pedidos inteiros ditos de outro jeito: se a frase (já com os sinônimos trocados) tem o trecho, ela vira o pedido
     * (sempre um botão que o Hélio entende; o teste dos botões fixos confere).
     */
    private val intents: List<Pair<Regex, String>> = listOf(
        "\\bquantos graus\\b.*\\b(?:celular|aparelho|telefone)\\b|\\b(?:celular|aparelho|telefone)\\b.*\\b(?:fervendo|pegando fogo)\\b|\\b(?:fervendo|pegando fogo)\\b.*\\b(?:celular|aparelho|telefone)\\b" to "temperatura do celular",
        "\\b(?:deixa|deixe|deixar|faz|faca) (?:o |meu )?(?:celular|aparelho) (?:mais )?(?:leve|rapido|veloz)\\b|\\bda (?:um )?gas\\b|\\bmelhora(?:r)? o desempenho\\b" to "otimizar o celular",
        "\\bquanto tempo (?:eu )?(?:fiquei|passei|usei|gastei)\\b|\\bqual app (?:eu )?mais usei\\b|\\bhoras de tela\\b" to "tempo de tela",
        "\\b(?:escaneia|escaneie|escanear|verificar|analisa|analisar) (?:o |meu |todo o )?(?:celular|aparelho)\\b|\\bverificar tudo\\b" to "varredura agora",
        "\\b(?:celular|aparelho) (?:esta|e) seguro\\b|\\bestou seguro\\b|\\bme (?:espionando|vigiando|espiando)\\b" to "tem algo suspeito",
        "\\bapps? (?:que |em que |de )?(?:eu )?(?:confio|marquei como conhecido)" to "apps conhecidos",
        "\\b(?:vigia|vigie|vigiar|monitora|monitorar) (?:a pasta de |a pasta |os |meus )?downloads\\b" to "vigiar downloads",
        "\\b(?:tentou|tentaram) (?:se )?(?:parear|conectar)\\b.*\\bbluetooth\\b|\\bparear (?:comigo|com meu)\\b" to "guarda",
        "\\b(?:como esta|status d[oe]) (?:o )?seu cerebro\\b" to "cerebro do helio",
        "\\b(?:abrir|abre|abra|trocar de|mudar de) (?:outro )?chat\\b|\\bconversas separadas\\b" to "meus chats",
        "\\b(?:acabei de chegar|cheguei agora) em casa\\b" to "cheguei em casa",
        "\\bcomo eu te uso\\b|\\bo que voce consegue fazer\\b|\\bquais comandos voce entende\\b" to "o que voce sabe fazer",
        "\\bo que eu mais te peco\\b" to "o que eu mais uso",
        "\\b(?:confere|conferir|verificar) o modem\\b" to "checar roteador",
        "\\bcomo esta (?:a |minha )conexao\\b" to "rede e wi-fi",
        "\\bquem tentou (?:me )?ligar\\b" to "quem foi bloqueado",
        "\\bcompartilhar o relatorio\\b" to "mande o arquivo",
        "\\bvalidar documento\\b|\\bverificar esse arquivo de api\\b" to "verificar manual de api",
        "\\bfotos? (?:repetidas|duplicadas|iguais)\\b|\\bcopias repetidas\\b|\\barquivos? (?:repetidos|em dobro)\\b" to "arquivos duplicados",
        "\\bquantos por cento por hora\\b" to "velocidade de descarga",
    ).map { (pattern, into) -> Regex(pattern) to into }

    /**
     * A frase com os sinônimos trocados pelo jeito que o Hélio conhece. null = não mudou nada ou tem negação.
     * Ex.: "da uma olhada no wi fi" → "verificar wi-fi"; "barra a net do insta" → "bloquear a net do insta".
     */
    fun rewrite(text: String): String? {
        val q = HelioText.words(text)
        if (q.isBlank() || negation.containsMatchIn(q)) return null
        var said = q
        for ((rx, into) in rules) said = rx.replace(said, into)
        said = HelioText.squeeze(said)
        intents.firstOrNull { it.first.containsMatchIn(said) }?.let { said = it.second }
        return said.takeIf { it.isNotBlank() && it != q }
    }

    // ---------- palavras que o Hélio conhece (para a voz) ----------

    /** Palavras de ligação: não contam a favor nem contra quando a voz escolhe entre duas transcrições. */
    val glue: Set<String> = setOf(
        "o", "a", "os", "as", "um", "uma", "de", "do", "da", "dos", "das", "e", "que", "no", "na", "nos", "nas", "em",
        "me", "meu", "minha", "meus", "minhas", "para", "pra", "com", "por", "se", "eu", "voce", "helio", "isso", "esse",
        "essa", "ele", "ela", "ai", "la", "aqui", "agora", "hoje", "ja", "so", "mais", "tem", "ta", "esta", "estou",
        "como", "qual", "quais", "quanto", "quantos", "quem", "onde", "quando", "porque", "pq", "sim", "nao", "ok",
    )

    /** Palavras de pedido que o dicionário traz (além das do corretor): os verbos e nomes de cima. */
    private val own: Set<String> = setOf(
        "bloquear", "bloqueia", "liberar", "libera", "mostrar", "mostra", "verificar", "verifica", "ligar", "liga", "desligar",
        "desliga", "abrir", "abre", "aumentar", "diminuir", "volume", "musica", "proxima", "pausar", "tocar", "voltar",
        "wi-fi", "wifi", "bluetooth", "internet", "dados", "moveis", "celular", "app", "apps", "rede", "roteador", "golpe",
        "espiao", "hackeado", "seguro", "segura", "seguranca", "bateria", "carga", "memoria", "ram", "espaco", "temperatura",
        "clima", "chuva", "previsao", "alerta", "alertas", "firewall", "radar", "rastreador", "camera", "cameras", "github",
        "visitas", "notificacoes", "resumo", "varredura", "suspeito", "portas", "porta", "segundo", "plano", "fundo",
        "valide", "validar", "raio-x", "conectados", "aparelhos", "quem", "storage", "manual", "comandos", "cerebro",
        "conversa", "aula", "pesquisa", "pesquisar", "escuta", "lanterna", "otimizar", "lento", "travando", "cotacao",
        "dolar", "bitcoin", "whatsapp", "instagram", "youtube", "tiktok", "spotify", "telegram", "facebook", "gmail",
        "chrome", "nfc", "guarda", "discreto", "invisivel", "campo", "ima", "gavetas", "cofre", "arquivos", "duplicados",
        // 2.5.0: chat Earth
        "earth", "globo", "nuvens", "gira", "girar", "aproxima", "afasta",
        // 1.106.0: chat Alertas
        "suspeitos", "suspeitas", "silenciados", "conheco", "central",
        // o nome dele
        "helio",
        // 1.88.0: chat Fundos
        "fundos", "buraco", "negro", "chuvosa", "anoitecer", "ordem", "pular",
        // 1.70.0: chat USBc
        "usb", "usbc", "plugado", "pendrive", "trava",
        // Bitcoin
        "btc", "sats", "satoshis", "transacoes",
    )

    /**
     * As palavras que valem como "do Hélio" para a voz: as do dicionário, as que o corretor protege e as de [extra]
     * (nomes dos apps instalados). Sem acento e minúsculas.
     */
    fun knownWords(extra: Collection<String> = emptyList()): Set<String> =
        own + Understand.vocabWords + extra.flatMap { HelioText.words(it).split(' ') }.filter { it.length >= 2 }

    /**
     * Quanto a frase "fala a língua do Hélio" (0 a 1): das palavras que não são de ligação, quantas ele conhece.
     * Marcas [unk] do ouvido contam como palavra que ele não entendeu. Frase vazia = 0.
     */
    fun score(text: String, known: Set<String>): Double {
        val words = HelioText.plain(text).replace(Regex("[^a-z0-9\\[\\]\\- ]+"), " ").split(' ').filter { it.isNotBlank() }
        val content = words.filter { it !in glue }
        if (content.isEmpty()) return if (words.isEmpty()) 0.0 else 0.3
        val hits = content.count { it != "[unk]" && it in known }
        return hits.toDouble() / content.size
    }
}
