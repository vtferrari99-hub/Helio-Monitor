package com.coffeelabs.monitor.voice

import java.text.Normalizer

/**
 * Regras da escuta "Hélio, …" que não dependem do Android (dá para testar):
 * achar a palavra Hélio no que o ouvido entendeu, separar o pedido e decidir o que a voz NÃO pode fazer.
 */
object WakeText {
    /** Gramática do vigia: só a palavra "hélio"; todo o resto vira [unk] e é ignorado. */
    const val GRAMMAR = "[\"hélio\", \"[unk]\"]"

    /** Resposta para o que não vale pela voz com o app fechado (pedido do dono). */
    const val OPEN_APP = "Abra o app para seguir com as travas de segurança."

    /** Pânico pelo microfone com o app aberto: só pelo botão. */
    const val PANIC_TOUCH = "Por voz eu não aciono o pânico. Toque em Travar agora para seguir com as travas de segurança."

    /** Pedido mais longo que isso é cortado (igual ao microfone do chat). */
    const val MAX_LEN = 300

    /** Palavras que o reconhecimento completo às vezes escreve no lugar de "Hélio" (procuradas nas 2 primeiras palavras). */
    private val soundAlike = setOf("elio", "helios", "helia", "elia", "helo", "hello", "elho", "eli", "lio", "ilio", "helium")
    fun norm(s: String): String =
        com.coffeelabs.monitor.util.HelioText.plain(s)
            .replace(Regex("[^a-z0-9\\[\\] ]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** Lê um campo de texto do JSON do ouvido ({"partial": "..."} / {"text": "..."}) sem precisar de biblioteca. */
    fun field(json: String?, name: String): String {
        if (json.isNullOrBlank()) return ""
        val m = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(json) ?: return ""
        return m.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\").trim()
    }

    /** O vigia ouviu "hélio"? */
    fun hasWake(text: String): Boolean = norm(text).split(' ').any { it == "helio" }

    /**
     * Do que o ouvido escreveu depois de ouvir "Hélio", tira o pedido.
     * "hélio preciso saber a bateria" → "preciso saber a bateria"; "ok hélio que horas" → "que horas";
     * "elio proxima musica" / "hello pausar musica" → o pedido (o vigia já ouviu Hélio; o reconhecimento completo trocou a palavra).
     * Sem nenhuma palavra parecida no começo, vale a frase toda (o vigia já confirmou o chamado).
     * Só "hélio" (ainda sem pedido) → null.
     */
    fun command(heard: String): String? {
        val words = norm(heard).replace("[unk]", " ").split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        val i = words.indexOf("helio")
        val rest = if (i >= 0) words.drop(i + 1) else {
            val j = words.take(2).indexOfFirst { it in soundAlike }
            if (j >= 0) words.drop(j + 1) else words
        }
        val out = rest.dropWhile { it == "helio" || it in soundAlike }.joinToString(" ").take(MAX_LEN).trim()
        return out.ifBlank { null }
    }

    // ---------- o que a voz não faz ----------

    private val panicWords = Regex("\\b(?:panico|modo trava|travar agora|trava agora|travar tudo|trava tudo|travar o celular|trava o celular|fui invadido|fui hackeado|me hackearam|me invadiram)\\b")

    /** Ações que mudam a segurança, apagam, abrem dados guardados ou mandam algo para fora: só com o app aberto. */
    private val sensitive = listOf(
        // apagar / restaurar / destrancar
        Regex("\\b(?:apagar|apaga|apague|excluir|exclui|exclua|deletar|deleta|delete|esvaziar|esvazia|restaurar|restaura|destrancar|destranca|desbloquear|desbloqueia|desinstalar|desinstala|formatar|resetar)\\b"),
        // dados guardados e contas
        Regex("\\b(?:senha|senhas|token|backup|drive|login|logout|conta google|memorias|lembra|lembrar|quarentena|correcoes|dados de treino)\\b"),
        // instalar e atualizar
        Regex("\\b(?:instalar|instala|instale|atualizar|atualiza|atualize|atualizacao)\\b"),
        // desligar defesas
        Regex("\\b(?:desligar|desliga|desligue|desativar|desativa|parar|pare|pausar|silenciar)\\b.*\\b(?:vigia|vigiar|monitor|monitorar|alerta|alertas|firewall|trava|travas|bloqueador|triagem|status de seguranca|portao|aviso|avisos|guarda|rastreador|rastreadores|radar em segundo plano)\\b"),
        // ligar conexões para fora
        Regex("\\b(?:ligar|liga|ligue|ativar|ativa)\\b.*\\b(?:internet do h[eé]lio|conector|conectores)\\b"),
        // 1.20.1: o que abre site fora da lista fixa (pesquisa profunda, baixar APK) só com o app aberto
        Regex("\\b(?:confirmar|confirma)\\s+(?:pesquisa profunda|baixar apk|baixa apk)\\b"),
        // Hélio Toque e bloquear aparelhos
        Regex("\\bh[eé]lio toque\\b|\\bbloquear (?:o |a |esse |este )?(?:aparelho|dispositivo|celular|notebook|tv)\\b"),
        // modo discreto (mexe nos ajustes pelo Hélio Toque) e o registro de tentativas da guarda
        Regex("\\b(?:ficar|fica|fique|deixa|deixe|ativar|ativa|ative|ligar|liga|ligue|entrar|entra)\\b.*\\b(?:invisivel|discreto|discreta|escondido|escondida)\\b|\\bme escond[ae]\\b|\\b(?:esconder|esconde|ocultar|oculta)\\b.*\\b(?:celular|sinal|aparelho)\\b|\\bsumir do radar\\b|\\bmodo invisivel\\b"),
        Regex("\\b(?:limpar|limpa|limpe|zerar|zera)\\b.*\\btentativas\\b"),
        // chats trancados e Storm
        Regex("\\b(?:storm|revisar codigo|revisor)\\b"),
    )

    /** A escuta pode ser desligada por voz a qualquer hora (é privacidade, nunca o contrário). */
    private val stopListening = Regex("^(?:h[eé]lio )?(?:desligar|desliga|desligue|parar|para|pare|pausar) (?:a )?escuta(?: do h[eé]lio)?$|^(?:h[eé]lio )?(?:para|pare|parar) de (?:me )?ouvir$")

    /**
     * O que a voz não pode fazer. null = pode seguir.
     * [background] = app fechado (veio do chamado "Hélio"); [panic] = a frase pede a trava (regra do PanicSkill);
     * [github] = pergunta do GitHub (trancado com a digital); [appLock] = a trava de abertura do Hélio está ligada.
     */
    fun refusal(text: String, background: Boolean, panic: Boolean = false, github: Boolean = false, appLock: Boolean = false): String? {
        val q = norm(text)
        if (panic || panicWords.containsMatchIn(q)) return if (background) OPEN_APP else PANIC_TOUCH
        if (!background) return null
        if (stopListening.matches(q)) return null
        // com a trava de abertura ligada, a voz não pode passar por cima da digital
        if (appLock || github) return OPEN_APP
        if (sensitive.any { it.containsMatchIn(q) }) return OPEN_APP
        return null
    }
}

/**
 * Estado compartilhado entre a escuta (serviço) e o resto do Hélio, no mesmo processo.
 * Enquanto o microfone do chat está aberto ou o Hélio está falando, a escuta não reage
 * (o microfone fica com o chat e o Hélio não "se chama" ao falar o próprio nome).
 */
object WakeState {
    @Volatile var chatMic = false
    @Volatile private var speakingUntil = 0L
    @Volatile private var speakingSince = 0L
    @Volatile var speaking = false
        private set

    /** Fala mais longa que isso é considerada travada (a voz do celular não avisou que acabou). */
    const val MAX_SPEAK_MS = 45_000L

    fun speaking(on: Boolean, now: Long = System.currentTimeMillis()) {
        if (on && !speaking) speakingSince = now
        speaking = on
        // depois de falar, mais um respiro para o eco da própria voz passar
        if (!on) speakingUntil = now + 800
    }

    /** A escuta deve ignorar o que ouvir agora? */
    fun muted(now: Long = System.currentTimeMillis()) =
        chatMic || (speaking && now - speakingSince < MAX_SPEAK_MS) || now < speakingUntil
}

/**
 * Diagnóstico da escuta (só na memória, nunca sai do celular): ajuda a descobrir por que o chamado não funcionou.
 */
object WakeDiag {
    @Volatile var startedAt = 0L
    @Volatile var frames = 0L
    @Volatile var lastSoundAt = 0L
    @Volatile var lastWakeAt = 0L
    @Volatile var lastDeliverAt = 0L
    @Volatile var reopens = 0
    @Volatile var silencedSeen = 0
    @Volatile var silencedNow = false
    @Volatile var source = ""
    @Volatile var hiddenSoundAt = 0L
    /** O que o ouvido entendeu depois do último chamado (só na memória, para o diagnóstico). */
    @Volatile var lastHeard = ""
    @Volatile var lastOutcome = ""
    /** O ouvido guiado (vocabulário do Hélio) abriu; o que ele entendeu no último chamado; se foi ele que valeu. */
    @Volatile var guided = false
    @Volatile var lastGuided = ""
    @Volatile var usedGuided = false

    fun reset(now: Long) {
        startedAt = now; frames = 0; lastSoundAt = 0; lastWakeAt = 0; lastDeliverAt = 0
        reopens = 0; silencedSeen = 0; silencedNow = false; source = ""; hiddenSoundAt = 0
        lastHeard = ""; lastOutcome = ""; guided = false; lastGuided = ""; usedGuided = false
    }

    /** "há 12 s", "há 3 min", "nunca". */
    fun ago(t: Long, now: Long = System.currentTimeMillis()): String = when {
        t <= 0L -> "nunca"
        now - t < 60_000 -> "há ${(now - t) / 1000} s"
        now - t < 3_600_000 -> "há ${(now - t) / 60_000} min"
        else -> "há ${(now - t) / 3_600_000} h"
    }

    /** O microfone parece mudo: ouvindo há um tempo e sem som algum (sala de verdade sempre tem ruído). */
    fun quiet(now: Long, sinceSound: Long = lastSoundAt, opened: Long): Boolean =
        now - maxOf(sinceSound, opened) > QUIET_MS

    const val QUIET_MS = 20_000L
}
