package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook

/** Voz do Hélio (resposta falada quando você fala com ele pelo microfone). */
class VoiceAccess(
    val on: Boolean,
    val set: (Boolean) -> Unit,
    /** Vozes offline em português (null = ainda carregando). */
    val voices: () -> List<com.coffeelabs.monitor.voice.VoiceInfo>? = { emptyList() },
    /** Nome da voz escolhida (null = automática). */
    val chosen: String? = null,
    val preview: (String) -> Unit = {},
    val choose: (String?) -> Unit = {},
    val rate: Float = 1f,
    val setRate: (Float) -> Unit = {},
    /** Escuta "Hélio, …" com o app fechado (null = este Hélio não tem, ex.: testes antigos). */
    val wake: WakeAccess? = null,
)

/** Escuta do chamado "Hélio" (0.54.0). */
class WakeAccess(
    /** Você deixou a escuta ligada. */
    val on: Boolean,
    /** Está ouvindo agora. */
    val running: Boolean,
    /** O ouvido (pacote offline em português) está instalado. */
    val installed: Boolean,
    /** O arquivo do ouvido está na pasta Download (instala sem internet). */
    val inDownloads: Boolean,
    /** Permissão do microfone concedida. */
    val mic: Boolean,
    /** Trava de abertura do Hélio ligada (por voz, com o app fechado, ele não passa da trava). */
    val appLock: Boolean,
    /** Último problema da escuta. */
    val problem: String?,
    /** Liga (null = ligou; senão, o motivo). */
    val start: () -> String?,
    val stop: () -> Unit,
    /** Instala o ouvido: da pasta Download ou pelo conector "Ouvido do Hélio" (null = deu certo). */
    val install: () -> String?,
    val remove: () -> Unit,
    /** Bateria do Hélio "sem restrição" (senão a Samsung pode congelar a escuta em segundo plano). */
    val batteryFree: Boolean = true,
    /** Diagnóstico da escuta (linhas do cartão). */
    val diag: () -> List<Pair<String, String>> = { emptyList() },
)

/** "desligar a voz", "ligar a voz", "voz do hélio". */
object VoiceSkill {
    private val offRx = Regex("^(?:h[eé]lio )?(?:desligar|desliga|desligue|tirar|tira|mutar|muta|silenciar|silencia) (?:a )?(?:sua )?voz(?: do h[eé]lio)?$|^(?:h[eé]lio )?(?:nao fale|nao fala|para de falar em voz alta|so por escrito|responde so escrito|responda so por escrito)$")
    private val onRx = Regex("^(?:h[eé]lio )?(?:ligar|liga|ligue|ativar|ativa|ative|voltar a|volta a) (?:a )?(?:sua )?(?:voz|falar)(?: do h[eé]lio)?$|^(?:h[eé]lio )?(?:pode falar|fala comigo|responde falando|responda falando)$")
    private val askRx = Regex("^(?:a )?voz do h[eé]lio$|^(?:voce fala|voce sabe falar|sabe falar)$|^(?:a )?sua voz$")

    private val listRx = Regex("^(?:h[eé]lio )?(?:trocar|troca|troque|mudar|muda|mude|escolher|escolha|ver|quais (?:sao )?as) (?:a |de |as )?(?:sua )?voz(?:es)?(?: do h[eé]lio)?$|^(?:outras )?vozes(?: do h[eé]lio)?$")
    private val tryRx = Regex("^(?:ouvir|ouve|ouca|testar|testa|teste|tocar|toca) (?:a )?voz (\\d{1,2})$")
    private val useRx = Regex("^(?:usar|usa|use|escolher|escolho|quero|fica com|ficar com|pode ser) (?:a )?voz (\\d{1,2})$")
    private val autoRx = Regex("^(?:voz automatica|voz padrao|voltar (?:para|pra) (?:a )?voz padrao|usar a voz padrao)$")
    private val slowRx = Regex("^(?:h[eé]lio )?(?:fala|falar|fale) (?:mais )?devagar$|^(?:mais devagar)$|^diminuir (?:a )?velocidade(?: da voz)?$")
    private val fastRx = Regex("^(?:h[eé]lio )?(?:fala|falar|fale) (?:mais )?rapido$|^(?:mais rapido)$|^aumentar (?:a )?velocidade(?: da voz)?$")
    private val normalRx = Regex("^(?:velocidade normal|fala(?:r)? normal|voltar a velocidade normal)$")

    private fun list(a: VoiceAccess, text: String? = null): Reply {
        val vs = a.voices() ?: return Reply("A voz ainda está carregando. Tente de novo em alguns segundos.")
        if (vs.isEmpty()) return Reply("Não achei vozes em português que funcionem sem internet neste celular. Dá para baixar em Configurações › Gerenciamento geral › Saída de conversão de texto em voz.")
        val cur = vs.indexOfFirst { it.name == a.chosen }.let { if (it < 0) 0 else it }
        return Reply(
            text ?: "Estas são as vozes em português que funcionam sem internet. Toque para ouvir.",
            ChatCard("Vozes", vs.mapIndexed { i, v -> com.coffeelabs.monitor.voice.VoiceText.label(i + 1, v) to (if (i == cur) (if (a.chosen == null) "em uso (automática)" else "em uso") else "") } +
                ("Velocidade" to speed(a.rate)), Tone.NEUTRAL),
            vs.indices.take(6).map { ChatAction("Ouvir ${it + 1}", ChatAction.Kind.ASK, query = "ouvir voz ${it + 1}") },
        )
    }

    private fun speed(r: Float) = when { r < 0.95f -> "mais devagar (${"%.1f".format(r)})"; r > 1.05f -> "mais rápida (${"%.1f".format(r)})"; else -> "normal" }

    // ---------- escuta "Hélio, …" ----------
    /** Perguntas dos botões (constantes: só aparecem quando este Hélio tem a escuta). */
    const val WAKE_ON = "ligar escuta do helio"
    const val WAKE_INSTALL = "instalar ouvido do helio"
    const val WAKE_OFF = "desligar escuta do helio"

    private val wakeOnRx = Regex("^(?:h[eé]lio )?(?:ligar|liga|ligue|ativar|ativa|ative) (?:a )?(?:escuta|palavra h[eé]lio|chamado h[eé]lio|chamada h[eé]lio|escuta em segundo plano)(?: do h[eé]lio)?$|^(?:h[eé]lio )?(?:fica|ficar|fique) (?:me )?ouvindo(?: em segundo plano)?$|^(?:ligar|ativar) (?:o )?comando de voz(?: h[eé]lio)?$")
    private val wakeOffRx = Regex("^(?:h[eé]lio )?(?:desligar|desliga|desligue|desativar|desativa|desative|parar|para|pare|pausar) (?:a )?(?:escuta|palavra h[eé]lio|chamado h[eé]lio|chamada h[eé]lio|escuta em segundo plano)(?: do h[eé]lio)?$|^(?:h[eé]lio )?(?:para|pare|parar) de (?:me )?ouvir$|^(?:desligar|desativar) (?:o )?comando de voz(?: h[eé]lio)?$")
    private val wakeAskRx = Regex("^(?:a )?escuta(?: do h[eé]lio)?$|^(?:a )?escuta (?:esta|ta) ligada$|^(?:o )?chamado h[eé]lio$|^(?:o )?ouvido do h[eé]lio$|^diagnostico da escuta$")
    private val wakeInstallRx = Regex("^(?:baixar|baixa|baixe|instalar|instala|instale) (?:o )?(?:ouvido|pacote (?:da escuta|do ouvido))(?: do h[eé]lio)?$")
    private val wakeRemoveRx = Regex("^(?:remover|remove|tirar|tira|desinstalar) (?:o )?ouvido(?: do h[eé]lio)?$")

    private fun wake(q: String, w: WakeAccess): Reply? {
        if (wakeInstallRx.matches(q)) {
            if (w.installed) return Reply("O ouvido do Hélio já está instalado." + if (!w.running) " Para eu atender quando você disser \"Hélio\": \"ligar escuta\"." else "")
            val why = w.install()
            return if (why == null) Reply(
                "Ouvido instalado e conferido (SHA-256). Ele fica só no celular e funciona sem internet. ✓",
                null, listOf(ChatAction("Ligar escuta", ChatAction.Kind.ASK, query = WAKE_ON)),
            ) else Reply("Não instalei o ouvido: $why.")
        }
        if (wakeRemoveRx.matches(q)) {
            w.stop(); w.remove()
            return Reply("Removi o ouvido do Hélio e desliguei a escuta. O microfone do chat continua funcionando.")
        }
        if (wakeOffRx.matches(q)) {
            w.stop()
            return Reply("Escuta desligada: não ouço mais o chamado com o app fechado. Para voltar: \"ligar escuta\".")
        }
        if (wakeOnRx.matches(q)) {
            if (!w.installed) return Reply(
                "Para eu ouvir \"Hélio\" com o app fechado, preciso do ouvido em português (cerca de 32 MB, funciona sem internet). " +
                    (if (w.inDownloads) "Achei o arquivo na pasta Download." else "Posso baixar agora pelo conector \"Ouvido do Hélio\" (liga só para isso), ou você deixa o arquivo ${com.coffeelabs.monitor.voice.WakeModel.ZIP} na pasta Download."),
                null, listOf(ChatAction(if (w.inDownloads) "Instalar ouvido" else "Baixar ouvido (32 MB)", ChatAction.Kind.ASK, query = WAKE_INSTALL)),
            )
            if (!w.mic) return Reply("Falta liberar o microfone: toque no 🎤 ao lado do campo uma vez e depois diga \"ligar escuta\" de novo.")
            val why = w.start()
            if (why != null) return Reply("Não liguei a escuta: $why.")
            return Reply(
                "Escuta ligada. Com o app fechado, diga \"Hélio\" e o pedido. Eu respondo falando, pelo fone se ele estiver conectado. " +
                    "Pânico, apagar, destrancar e GitHub só com o app aberto." +
                    (if (w.appLock) " Como a trava do Hélio está ligada, por voz com o app fechado eu só peço para você abrir o app." else "") +
                    (if (!w.batteryFree) " Para a Samsung não congelar a escuta com o app fechado, deixe a bateria do Hélio sem restrição (botão abaixo)." else "") +
                    " Para parar: \"desligar escuta\" ou o botão na notificação.",
                null, if (!w.batteryFree) listOf(ChatAction("Liberar bateria", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.BATTERY_FREE)) else emptyList(),
            )
        }
        if (wakeAskRx.matches(q)) return Reply(
            when {
                w.running && !w.batteryFree -> "Estou ouvindo o chamado \"Hélio\", mas a bateria do Hélio está com restrição: com o app fechado a Samsung pode congelar a escuta. Toque em Liberar bateria."
                w.running -> "Estou ouvindo o chamado \"Hélio\" com o app fechado, sem internet. Nada é gravado: só a palavra Hélio acorda o resto."
                !w.installed -> "A escuta ainda não está pronta: falta o ouvido em português (cerca de 32 MB)."
                w.on && w.problem != null -> "A escuta parou: ${w.problem}."
                w.on -> "A escuta religa quando você abre o Hélio (o Android não deixa ligar o microfone sozinho depois de reiniciar)."
                else -> "A escuta está desligada."
            },
            w.diag().takeIf { w.running && it.isNotEmpty() }?.let { ChatCard("Diagnóstico da escuta", it, Tone.NEUTRAL) },
            listOfNotNull(
                if (w.running) ChatAction("Desligar escuta", ChatAction.Kind.ASK, query = WAKE_OFF) else ChatAction("Ligar escuta", ChatAction.Kind.ASK, query = WAKE_ON),
                if (!w.batteryFree) ChatAction("Liberar bateria", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.BATTERY_FREE) else null,
            ),
        )
        return null
    }

    fun answer(raw: String, a: VoiceAccess): Reply? {
        val q = ChatBook.norm(raw)
        a.wake?.let { w -> wake(q, w)?.let { return it } }
        tryRx.find(q)?.let { m ->
            val n = m.groupValues[1].toInt()
            val vs = a.voices() ?: return Reply("A voz ainda está carregando. Tente de novo em alguns segundos.")
            val v = vs.getOrNull(n - 1) ?: return list(a, "Não tenho a voz $n. Estas são as que existem:")
            a.preview(v.name)
            return Reply(
                "Essa é a voz $n.",
                null,
                listOfNotNull(
                    ChatAction("Usar esta", ChatAction.Kind.ASK, query = "usar voz $n"),
                    vs.getOrNull(n)?.let { ChatAction("Ouvir a próxima", ChatAction.Kind.ASK, query = "ouvir voz ${n + 1}") },
                ),
            )
        }
        useRx.find(q)?.let { m ->
            val n = m.groupValues[1].toInt()
            val vs = a.voices() ?: return Reply("A voz ainda está carregando. Tente de novo em alguns segundos.")
            val v = vs.getOrNull(n - 1) ?: return list(a, "Não tenho a voz $n. Estas são as que existem:")
            a.choose(v.name)
            return Reply("Pronto, agora eu falo com a voz $n. ✓" + if (!a.on) " A minha voz está desligada; para ouvir, diga \"ligar a voz\"." else "")
        }
        if (autoRx.matches(q)) { a.choose(null); return Reply("Voltei para a voz automática (a melhor em português offline). ✓") }
        if (slowRx.matches(q)) { val r = com.coffeelabs.monitor.voice.VoiceText.clampRate(a.rate - 0.2f); a.setRate(r); return Reply(if (r == a.rate) "Já estou na velocidade mais devagar." else "Certo, vou falar mais devagar.") }
        if (fastRx.matches(q)) { val r = com.coffeelabs.monitor.voice.VoiceText.clampRate(a.rate + 0.2f); a.setRate(r); return Reply(if (r == a.rate) "Já estou na velocidade mais rápida." else "Certo, vou falar mais rápido.") }
        if (normalRx.matches(q)) { a.setRate(1f); return Reply("Velocidade normal. ✓") }
        if (listRx.matches(q)) return list(a)
        return when {
            offRx.matches(q) -> { a.set(false); Reply("Pronto, respondo só por escrito. Para voltar: \"ligar a voz\".") }
            onRx.matches(q) -> { a.set(true); Reply("Voz ligada. Quando você falar comigo pelo microfone, eu respondo falando. ✓") }
            askRx.matches(q) -> Reply(
                if (a.on) "Quando você fala comigo pelo microfone, eu respondo falando, com a voz do próprio Android, sem internet. Digitando, fico em silêncio."
                else "A minha voz está desligada: respondo só por escrito.",
                null, listOf(if (a.on) ChatAction("Desligar a voz", ChatAction.Kind.ASK, query = "desligar a voz") else ChatAction("Ligar a voz", ChatAction.Kind.ASK, query = "ligar a voz")),
            )
            else -> null
        }
    }
}
