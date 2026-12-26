package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.BtAttempt
import com.coffeelabs.monitor.data.BtLogic
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.GuardLogic

/** A guarda de rede e Bluetooth vista pela conversa. */
class SentryAccess(
    /** Conferência a cada Wi-Fi conectado. */
    val wifiOn: Boolean,
    /** Aviso de aparelho Bluetooth novo e de pareamento. */
    val btOn: Boolean,
    /** Permissão "Dispositivos próximos" (sem ela o Android não conta o que conecta). */
    val btAllowed: Boolean,
    /** Guarda de rastreadores (radar com o Hélio fechado) ligada por você. */
    val trackOn: Boolean,
    /** O Android deixa ouvir com o Hélio fechado ("Dispositivos próximos" + localização "o tempo todo"). */
    val trackReady: Boolean,
    /** Permissões do radar da tela já dadas (falta só a localização "o tempo todo"). */
    val radarAllowed: Boolean,
    val setTrack: (Boolean) -> Unit,
    /** Quando a guarda de rastreadores conseguiu ouvir pela última vez (0 = nunca). */
    val lastSweep: Long,
    /** Tentativas anotadas nos últimos 7 dias, da mais recente para a mais antiga. */
    val attempts: () -> List<BtAttempt>,
    val clearAttempts: () -> Unit,
    val now: () -> Long = { System.currentTimeMillis() },
)

/**
 * "guarda": o que o Hélio vigia sozinho em redes e Bluetooth, e o que está ligado.
 * "tentativas de conexão", "quem tentou parear?": aparelhos que tentaram chegar no celular (7 dias). "limpar tentativas".
 * "ligar guarda de rastreadores" / "radar em segundo plano": avisa de rastreador que continua com você, com o Hélio fechado.
 * "desligar guarda de rastreadores".
 * Vale como você escreveu, antes do corretor de digitação. A guarda só escuta: não conecta nem transmite nada.
 */
object SentrySkill {
    const val TOPIC = "Guarda"
    const val ASK_STATUS = "guarda"
    const val ASK_ATTEMPTS = "tentativas de conexão"
    const val ASK_TRACK_ON = "ligar guarda de rastreadores"
    const val ASK_TRACK_OFF = "desligar guarda de rastreadores"

    private const val Z = "^(?:h[eé]lio )?"
    private const val TRACK = "(?:(?:a )?guarda (?:de|dos) rastreador(?:es)?|(?:o )?radar (?:em|de) segundo plano|(?:o )?radar (?:sozinho|automatico))"
    private const val ON = "(?:ligar?|ligue|ativar?|ative|iniciar?|comecar?)"
    private const val OFF = "(?:desligar?|desligue|desativar?|desative|parar?|pare|tirar?)"

    private val statusRx = Regex(Z + "(?:(?:status|estado|como esta) (?:da |a )?guarda|guarda(?: ativa)?|guarda (?:de|da|do|das) (?:rede|redes|sinal|conexoes|bluetooth)|seguranca ativa|" + TRACK + ")$")
    private val trackOnRx = Regex(
        Z + "(?:" + ON + " " + TRACK + "|vigi(?:ar|a|e) (?:os )?rastreador(?:es)?|" +
            "me avis[ae]r? (?:se|quando) (?:tiver|houver|aparecer|tem) (?:um |algum )?rastreador(?: comigo| me seguindo| por perto)?)$",
    )
    private val trackOffRx = Regex(Z + "(?:" + OFF + " (?:de )?" + TRACK + "|" + OFF + " de vigiar (?:os )?rastreador(?:es)?)$")
    private val clearRx = Regex(Z + "(?:limpar?|limpe|apagar?|apague|zerar?|zere) (?:as |o registro de |a lista de )?tentativas(?: de (?:conexao|pareamento))?$")
    private val attemptsRx = Regex(
        Z + "(?:(?:ver |mostrar? |quais (?:foram )?as |lista de |registro de )?tentativas(?: de (?:conexao|pareamento|conectar|parear))?(?: (?:no|do|pelo) bluetooth)?|" +
            "(?:quem|alguem|algo|algum aparelho|que aparelho) (?:tentou|tentaram|esta tentando|ta tentando) (?:se )?(?:conectar|parear|entrar|acessar)" +
            "(?: (?:no|ao|com o|em) (?:meu )?(?:celular|bluetooth|aparelho)| (?:em mim|comigo))?)$",
    )

    /** A frase como você escreveu → frase pronta para [answer], ou null se não é com a guarda. */
    fun ask(raw: String): String? {
        if (raw.length > 80) return null
        val q = HelioNorm.of(raw).replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()
        return q.takeIf { statusRx.matches(it) || trackOffRx.matches(it) || trackOnRx.matches(it) || clearRx.matches(it) || attemptsRx.matches(it) }
    }

    fun answer(q: String, a: SentryAccess): Reply = when {
        clearRx.matches(q) -> { a.clearAttempts(); Reply("Registro de tentativas apagado. As próximas voltam a ser anotadas.") }
        trackOffRx.matches(q) -> { a.setTrack(false); Reply("Guarda de rastreadores desligada. O radar continua funcionando quando você pedir (\"radar\").") }
        trackOnRx.matches(q) -> trackOn(a)
        attemptsRx.matches(q) -> attempts(a)
        else -> status(a)
    }

    private fun trackOn(a: SentryAccess): Reply {
        a.setTrack(true)
        if (a.trackReady) return Reply(
            "Guarda de rastreadores ligada ✓ A cada 15 min, mesmo com o Hélio fechado, eu escuto por uns 6 s só os anúncios de rastreador (AirTag, SmartTag e parecidos). " +
                "Se um que não é seu continuar com você em mais de um lugar, aviso na hora. Só escuto: nada sai do celular.",
        )
        return if (!a.radarAllowed) Reply(
            "Deixei a guarda de rastreadores marcada, mas falta o Android liberar: primeiro \"Dispositivos próximos\" e a localização (botão abaixo); " +
                "depois, na localização do Hélio, escolha \"Permitir o tempo todo\" (com o Hélio fechado ele só entrega os anúncios assim). Eu só escuto: nada sai do celular.",
            null, listOf(ChatAction("Permitir radar", ChatAction.Kind.RADAR), ChatAction("Abrir permissões do Hélio", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = "self")),
        ) else Reply(
            "Deixei a guarda de rastreadores marcada, mas falta um passo: com o Hélio fechado, o Android só entrega os anúncios se a localização estiver em \"Permitir o tempo todo\". " +
                "Toque abaixo → Permissões → Localização → Permitir o tempo todo. Depois diga \"guarda\" para conferir.",
            null, listOf(ChatAction("Abrir permissões do Hélio", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = "self")),
        )
    }

    private fun attempts(a: SentryAccess): Reply {
        val list = a.attempts()
        if (list.isEmpty()) return Reply(
            "Nenhuma tentativa anotada nos últimos 7 dias. Eu anoto aparelho que conecta sem estar pareado, pedido de pareamento e pareamento novo. " +
                "Quem só escuta o seu sinal de longe não deixa rastro: isso nenhum celular consegue ver.",
        )
        val now = a.now()
        val risky = list.count { it.kind == BtAttempt.Kind.CONNECT_UNPAIRED || it.kind == BtAttempt.Kind.PAIR_ASK || it.kind == BtAttempt.Kind.PAIR_FAIL }
        return Reply(
            "${list.size} registro(s) nos últimos 7 dias" + (if (risky > 0) ", $risky de aparelho que tentou chegar sem estar pareado." else ", todos de pareamento concluído.") +
                " Se algum não foi você: abra o Bluetooth e remova o pareamento. Para apagar o registro: \"limpar tentativas\".",
            ChatCard(
                "Tentativas no Bluetooth",
                list.take(15).map { t -> "${t.name} (${t.type}) · ${BtLogic.shortAddr(t.addr)}" to "${t.kind.label} · ${GuardLogic.ago(t.at, now)}" },
                if (risky > 0) Tone.NEUTRAL else Tone.GOOD, limit = 6,
            ),
            listOf(ChatAction("Abrir Bluetooth", ChatAction.Kind.FIX, fix = FixAction.BLUETOOTH_SETTINGS), ChatAction("Radar", ChatAction.Kind.ASK, query = "radar")),
        )
    }

    private fun status(a: SentryAccess): Reply {
        val now = a.now()
        val tries = a.attempts().size
        val track = when {
            !a.trackOn -> "desligada"
            !a.trackReady -> "falta permissão"
            a.lastSweep <= 0L -> "✓ ligada (ainda sem conferência)"
            else -> "✓ ligada · ouviu ${GuardLogic.ago(a.lastSweep, now)}"
        }
        val bt = when { !a.btAllowed -> "falta permissão"; !a.btOn -> "desligado"; else -> "✓ ligado" }
        val gaps = listOf(!a.wifiOn, !a.btOn || !a.btAllowed, !a.trackOn || !a.trackReady).count { it }
        return Reply(
            (if (gaps == 0) "A guarda está completa: eu aviso sozinho, mesmo com o Hélio fechado." else "A guarda está de pé, com $gaps parte(s) desligada(s) ou sem permissão.") +
                " Quem só escuta o seu sinal não deixa rastro; o que eu pego é quem tenta conectar, parear ou te seguir.",
            ChatCard(
                "Guarda de rede e Bluetooth",
                listOf(
                    "Wi-Fi (a cada conexão: senha, clone, login, DNS)" to if (a.wifiOn) "✓ ligado" else "desligado",
                    "Bluetooth (aparelho novo e pareamento)" to bt,
                    "Rastreadores (com o Hélio fechado)" to track,
                    "Tentativas anotadas (7 dias)" to tries.toString(),
                ),
                if (gaps == 0) Tone.GOOD else Tone.NEUTRAL,
            ),
            buildList {
                if (!a.wifiOn) add(ChatAction("Ligar Wi-Fi", ChatAction.Kind.ASK, query = "avise a cada wi-fi"))
                if (!a.btAllowed) add(ChatAction("Permitir Bluetooth", ChatAction.Kind.BLUETOOTH))
                else if (!a.btOn) add(ChatAction("Ligar Bluetooth", ChatAction.Kind.ASK, query = "ligar aviso de bluetooth"))
                if (!a.trackOn || !a.trackReady) add(ChatAction("Ligar rastreadores", ChatAction.Kind.ASK, query = ASK_TRACK_ON))
                if (tries > 0) add(ChatAction("Ver tentativas", ChatAction.Kind.ASK, query = ASK_ATTEMPTS))
                add(ChatAction("Modo discreto", ChatAction.Kind.ASK, query = DiscreetSkill.ASK_SHOW))
            },
        )
    }
}
