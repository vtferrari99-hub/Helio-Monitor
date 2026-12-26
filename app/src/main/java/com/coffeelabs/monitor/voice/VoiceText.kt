package com.coffeelabs.monitor.voice

/** Uma voz do sistema, do jeito que o Hélio precisa (sem depender do Android, para dar para testar). */
data class VoiceInfo(val name: String, val language: String, val country: String, val quality: Int, val network: Boolean)

/** O que fazer com um problema do reconhecimento de voz. */
data class VoiceProblem(
    /** O que o Hélio diz (vazio = não diz nada, ex.: você mesmo cancelou). */
    val text: String,
    /** Falta o pacote de português para voz offline: oferece o botão de baixar. */
    val pack: Boolean = false,
)

/**
 * Regras da voz que não dependem do Android: escolher o texto reconhecido e traduzir os erros.
 * A voz do Hélio é só no aparelho (offline): ele nunca cai para o reconhecimento pela internet.
 */
object VoiceText {
    const val MAX_LEN = 300

    const val NO_OFFLINE = "Este celular não tem reconhecimento de voz offline disponível para mim, e eu não uso o reconhecimento pela internet. Continuo entendendo o que você digitar."
    const val NO_PERMISSION = "Sem a permissão do microfone eu não consigo ouvir. Se quiser liberar depois: Configurações › Apps › Hélio › Permissões › Microfone."

    /** Fica com a primeira opção que o reconhecedor devolveu, limpa e num tamanho de comando. */
    fun pick(results: List<String>?): String? =
        results.orEmpty().map { it.replace(Regex("\\s+"), " ").trim() }.firstOrNull { it.isNotEmpty() }?.take(MAX_LEN)

    // ---------- ouvido com o vocabulário do Hélio (0.98.0) ----------

    /** Quanto uma transcrição alternativa precisa "falar mais a língua do Hélio" para passar na frente da primeira. */
    const val SWITCH = 0.25

    /**
     * Entre as transcrições que o reconhecimento devolveu (a primeira é a que ele acha mais provável), fica com a
     * primeira, a não ser que outra tenha bem mais palavras de pedido do Hélio ([known]). Ex.: "pausa a mosca" x
     * "pausar a música" → "pausar a música".
     */
    fun best(results: List<String>?, known: Set<String>): String? {
        val opts = results.orEmpty().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.map { it.take(MAX_LEN) }
        val first = opts.firstOrNull() ?: return null
        val s0 = com.coffeelabs.monitor.assistant.Lexicon.score(first, known)
        val alt = opts.drop(1).maxByOrNull { com.coffeelabs.monitor.assistant.Lexicon.score(it, known) } ?: return first
        return if (com.coffeelabs.monitor.assistant.Lexicon.score(alt, known) >= s0 + SWITCH) alt else first
    }

    /**
     * Chamado "Hélio": o ouvido livre ([free], já sem o "Hélio") e o ouvido com o vocabulário do Hélio ([guidedRaw],
     * como veio, com as marcas [unk] do que ele não conhece). Vale o livre, a não ser que o guiado entenda bem
     * mais palavras de pedido. null = nenhum dos dois tem pedido.
     */
    fun pickWake(free: String?, guidedRaw: String?, known: Set<String>): String? {
        val raw = guidedRaw ?: return free
        val guided = WakeText.command(raw) ?: return free
        val gs = com.coffeelabs.monitor.assistant.Lexicon.score(raw, known)
        if (free == null) return guided.takeIf { gs >= 0.75 && guided.split(' ').size >= 2 }
        val fs = com.coffeelabs.monitor.assistant.Lexicon.score(free, known)
        return if (gs >= fs + SWITCH && guided.split(' ').size >= 2) guided else free
    }

    /** Até quantas palavras vão como "puxe para estas" no microfone do chat. */
    const val MAX_BIAS = 100

    /** Palavras que o microfone do chat deve preferir (Android 13+): os pedidos do Hélio e os nomes dos seus apps. */
    fun biasWords(appLabels: List<String>): ArrayList<String> {
        val apps = appLabels.map { it.trim() }.filter { it.length in 2..30 }.distinct().take(40)
        return ArrayList((BIAS + apps).distinct().take(MAX_BIAS))
    }

    /** Pedidos e nomes do Hélio que o reconhecimento costuma errar. */
    private val BIAS = listOf(
        "Hélio", "Wi-Fi", "Bluetooth", "firewall", "radar", "rastreador", "varredura", "segundo plano", "portas", "roteador",
        "bateria", "memória RAM", "armazenamento", "temperatura", "notificações", "alertas", "câmeras", "GitHub", "Storage",
        "gavetas", "manual", "cérebro", "conversa livre", "pesquisa profunda", "modo discreto", "guarda", "raio-x",
        "valide o app", "bloquear", "liberar", "verificar", "otimizar", "pânico", "Storm", "Campo", "NFC", "APIs", "Conectores",
        "golpe", "suspeito", "espião", "hackeado", "dados móveis", "cotação", "dólar", "bitcoin", "clima", "previsão",
    )

    /**
     * Gramática para o ouvido guiado (Vosk): uma lista JSON de palavras + "[unk]" para o resto.
     * Com acento, como o ouvido escreve ("música", "câmera"); só palavras de letras (o ouvido ignora o que não conhece).
     */
    fun grammar(words: Collection<String>, max: Int = 1500): String {
        val ok = words.flatMap { it.lowercase().split(' ', '-') }.map { it.trim() }
            .filter { w -> w.length in 1..24 && w.all { it.isLetter() } }
            .distinct().sorted().take(max)
        return (ok.map { "\"$it\"" } + "\"[unk]\"").joinToString(", ", "[", "]")
    }

    /** As palavras do ouvido guiado: as de ligação e as de pedido do Hélio, escritas com acento (como o ouvido conhece). */
    val VOICE_WORDS: List<String> = (
        "o a os as um uma de do da dos das e é que no na nos nas em me meu minha meus minhas para pra pro com por se eu " +
            "você ele ela isso esse essa este esta está estão estou tá tem tenho qual quais quanto quantos quantas quem onde " +
            "quando como porque sim não ok agora hoje amanhã ontem ainda mais menos muito tudo todos algum alguma alguém nada aqui " +
            "abrir abre abra mostrar mostra mostre ver veja verificar verifica verifique checar checa conferir confere " +
            "ligar liga ligue desligar desliga desligue ativar ativa desativar desativa bloquear bloqueia bloqueie liberar libera " +
            "libere travar trava tocar toca toque pausar pausa parar para pare próxima anterior voltar volta aumentar aumenta " +
            "diminuir diminui abaixar abaixa limpar limpa otimizar otimiza procurar procura pesquisar pesquisa buscar busca " +
            "validar valide valida escanear escaneia avisar avise fala falar diz dizer saber quero preciso queria pode consegue " +
            "hélio celular aparelho bateria carga memória ram armazenamento espaço temperatura internet rede wi fi dados móveis " +
            "bluetooth firewall radar rastreador rastreadores varredura segurança seguro segura suspeito vírus golpe link " +
            "mensagem app apps aplicativo aplicativos instagram whatsapp spotify youtube tiktok telegram facebook gmail chrome " +
            "música músicas volume som lanterna câmera câmeras garagem sala casa porta portas roteador aparelhos conectados " +
            "notificações notificação alerta alertas aviso avisos github visitas clima tempo chuva previsão frio calor quente " +
            "dólar bitcoin cotação resumo sistema tela brilho escuta guarda discreto invisível campo ímã nfc storage gavetas " +
            "cofre arquivos fotos vídeos duplicados manual comandos cérebro conversa aula profunda segundo plano fundo raio x " +
            "horas minutos gastando usando consumindo"
        ).split(' ').filter { it.isNotBlank() }.distinct()

    /** Velocidade da fala: 0,6 (bem devagar) a 1,6 (rápida); 1 = normal. */
    fun clampRate(r: Float) = (Math.round(r.coerceIn(0.6f, 1.6f) * 10) / 10f)

    /**
     * Vozes que o Hélio pode usar: só em português e só as que funcionam sem internet.
     * Brasil primeiro, depois as de melhor qualidade; no máximo 8, sempre na mesma ordem (o número da voz não muda).
     */
    fun choices(all: List<VoiceInfo>): List<VoiceInfo> =
        all.filter { it.language == "pt" && !it.network }
            .distinctBy { it.name }
            .sortedWith(compareByDescending<VoiceInfo> { it.country == "BR" }.thenByDescending { it.quality }.thenBy { it.name })
            .take(8)

    /** "Voz 2 · Brasil · qualidade alta" */
    fun label(n: Int, v: VoiceInfo): String =
        "Voz $n · " + (when (v.country) { "BR" -> "Brasil"; "PT" -> "Portugal"; "" -> "português"; else -> v.country }) +
            " · qualidade " + (if (v.quality >= 400) "muito alta" else if (v.quality >= 300) "alta" else "normal")

    /** Até onde o Hélio lê em voz alta (o resto fica na tela). */
    const val MAX_SPEECH = 400

    /**
     * Texto da resposta pronto para a voz: sem emojis e setas, unidades por extenso, sem o "✓",
     * cortado numa frase inteira perto de [MAX_SPEECH] letras.
     */
    fun forSpeech(text: String): String {
        var t = text
            .replace(Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2190}-\\x{21FF}\\x{FE0F}\\x{200D}✓✕•▾▸]"), " ")
            .replace(Regex("(\\d)\\s*°C"), "$1 graus")
            .replace(Regex("(\\d)\\s*%/h"), "$1 por cento por hora")
            .replace(Regex("(\\d)\\s*%"), "$1 por cento")
            .replace(Regex("(\\d)\\s*km/h"), "$1 quilômetros por hora")
            .replace(Regex("(\\d)\\s*GB\\b"), "$1 gigas")
            .replace(Regex("(\\d)\\s*MB\\b"), "$1 megas")
            .replace("\"", "")
            .replace(Regex("\\s+"), " ").trim()
        if (t.length > MAX_SPEECH) {
            val cut = t.take(MAX_SPEECH)
            val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf("! "), cut.lastIndexOf("? "))
            t = if (end > 80) cut.take(end + 1) else cut.substringBeforeLast(' ') + "…"
        }
        return t
    }

    /** Códigos de erro do SpeechRecognizer do Android. */
    fun problem(code: Int): VoiceProblem = when (code) {
        5 -> VoiceProblem("")                                                      // ERROR_CLIENT: cancelado por você ou pelo app
        6, 7 -> VoiceProblem("Não ouvi nada. Toque no microfone e fale de novo.")  // SPEECH_TIMEOUT, NO_MATCH
        8 -> VoiceProblem("O reconhecimento de voz está ocupado. Tente de novo em alguns segundos.")
        9 -> VoiceProblem(NO_PERMISSION)
        3 -> VoiceProblem("Não consegui usar o microfone. Outro app pode estar usando agora.")
        12, 13 -> VoiceProblem("Falta o pacote de português para a voz offline neste celular.", pack = true) // LANGUAGE_NOT_SUPPORTED / UNAVAILABLE
        1, 2 -> VoiceProblem("O reconhecimento offline não respondeu, e eu não uso o da internet. Tente de novo; se continuar, o pacote de voz offline pode estar faltando.", pack = true)
        10 -> VoiceProblem("Muitas tentativas seguidas. Espere um pouco e tente de novo.")
        else -> VoiceProblem("O reconhecimento de voz falhou (erro $code). Tente de novo.")
    }
}
