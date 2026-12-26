package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.DiscreetState
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.GuardLogic

/** Modo discreto visto pela conversa. */
class DiscreetAccess(
    /** O que o celular está mostrando para fora agora (só leitura). */
    val state: () -> DiscreetState,
    /** Hélio Toque ligado? (é ele quem desliga Bluetooth e NFC, depois da digital) */
    val touchOn: Boolean,
)

/**
 * "modo discreto", "estou visível?", "o que me expõe?", "quem me vê?": mostra o que o celular anuncia para fora.
 * "ficar invisível", "ativar modo discreto", "me esconde": desliga Bluetooth e NFC pelo Hélio Toque (uma digital para os dois).
 * "sair do modo discreto": mostra como religar (ligar é sempre com você).
 * Vale como você escreveu, antes do corretor de digitação. Só corta; nunca liga nada sozinho.
 */
object DiscreetSkill {
    const val TOPIC = "Modo discreto"
    /** Pergunta do botão "Ficar discreto" (o teste confere que o Hélio entende). */
    const val ASK_HIDE = "ficar invisível"
    const val ASK_SHOW = "modo discreto"

    private const val Z = "^(?:h[eé]lio )?"
    private const val MY = "(?:o |a )?(?:meu |minha )?"

    private val showRx = Regex(
        Z + "(?:(?:ver |mostrar? |abrir? |como esta (?:o )?)?modo discreto|" +
            "(?:eu )?(?:estou|to|tou) (?:visivel|exposto|exposta|escondido|escondida|discreto|discreta|invisivel)|" +
            "(?:o que|oque|quem) (?:me )?(?:expoe|ve|enxerga|detecta)(?: " + MY + "(?:celular|sinal|aparelho))?|" +
            "(?:o )?(?:meu )?(?:celular|aparelho) esta (?:visivel|exposto|escondido|invisivel)|" +
            "o que " + MY + "(?:celular|aparelho) (?:mostra|emite|anuncia|expoe)(?: para fora| pra fora)?|" +
            "(?:minha )?(?:exposicao|visibilidade)(?: do celular| do aparelho)?)$",
    )
    private val hideRx = Regex(
        Z + "(?:(?:quero )?fi(?:car|ca|que) (?:invisivel|discreto|discreta|escondido|escondida)|" +
            "me (?:deixa|deixe|deixar) (?:invisivel|discreto|discreta|escondido|escondida)|" +
            "(?:ativar?|ative|ligar?|ligue|iniciar?|comecar?) (?:o )?modo (?:discreto|invisivel)|" +
            "entr(?:ar|a|e) no modo (?:discreto|invisivel)|modo invisivel|" +
            "me escond[ae]|(?:escond[ae]r?|ocultar?|oculte|oculta) " + MY + "(?:celular|sinal|aparelho)|" +
            "sumir do radar)$",
    )
    private val leaveRx = Regex(
        Z + "(?:(?:sair|saia|sai) do modo (?:discreto|invisivel)|" +
            "(?:desligar?|desligue|desativar?|desative|parar?|pare|encerrar?) (?:o )?modo (?:discreto|invisivel)|" +
            "(?:voltar? a )?ficar visivel|aparecer de novo)$",
    )

    /** A frase como você escreveu → frase pronta para [answer], ou null se não é o modo discreto. */
    fun ask(raw: String): String? {
        if (raw.length > 80) return null
        val q = HelioNorm.of(raw).replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()
        return q.takeIf { showRx.matches(it) || hideRx.matches(it) || leaveRx.matches(it) }
    }

    fun answer(q: String, a: DiscreetAccess): Reply = when {
        leaveRx.matches(q) -> leave()
        hideRx.matches(q) -> hide(a)
        else -> show(a)
    }

    private fun mark(level: Int) = when (level) { 2 -> "🔴"; 1 -> "🟡"; 0 -> "✓"; else -> "?" }

    private fun show(a: DiscreetAccess): Reply {
        val s = a.state()
        val list = GuardLogic.exposures(s)
        val (open, care) = GuardLogic.counts(list)
        val head = when {
            open == 0 && care == 0 -> "Você está discreto: nada do que eu consigo ler está anunciando o celular. ✓"
            open == 0 -> "Nada escancarado, mas $care ponto(s) pedem atenção."
            else -> "$open ponto(s) deixam o celular visível agora" + (if (care > 0) " e $care pedem atenção." else ".")
        }
        val cut = GuardLogic.canCut(s)
        return Reply(
            head + " O Quick Share eu não consigo ler: confira se está em \"Ninguém\" ou \"Só contatos\". " +
                "Com Wi-Fi ou Bluetooth ligados o celular sempre emite algum sinal; sumir de verdade é desligar os dois.",
            ChatCard("Modo discreto", list.map { "${mark(it.level)} ${it.title}" to it.detail }, if (open > 0) Tone.BAD else if (care > 0) Tone.NEUTRAL else Tone.GOOD),
            buildList {
                if (cut.isNotEmpty()) add(ChatAction("Ficar discreto", ChatAction.Kind.ASK, query = ASK_HIDE))
                if (list.any { it.id == "name" && it.level > 0 }) add(ChatAction("Trocar nome", ChatAction.Kind.FIX, fix = FixAction.DEVICE_NAME))
                if (s.btOn == true) add(ChatAction("Abrir Bluetooth", ChatAction.Kind.FIX, fix = FixAction.BLUETOOTH_SETTINGS))
            },
        )
    }

    private fun hide(a: DiscreetAccess): Reply {
        val s = a.state()
        val cut = GuardLogic.canCut(s)
        if (cut.isEmpty()) return Reply(
            "Bluetooth e NFC já estão desligados: você já está discreto. ✓ Para ver o resto (nome do aparelho, Wi-Fi, roteador do celular): \"modo discreto\".",
        )
        val what = cut.joinToString(" e ") { "o $it" }
        val lose = "Fones, relógio e óculos Bluetooth desconectam até você religar."
        return if (a.touchOn) Reply(
            "Vou desligar $what por você. $lose Confirme com sua digital ou PIN.",
            null, listOf(ChatAction("Aprovar", ChatAction.Kind.TOUCH, query = "DISCREET")), autoTouch = "DISCREET",
        ) else Reply(
            "Para ficar discreto, desligue $what. $lose O Android não deixa app desligar sozinho: use os botões. Se quiser que eu toque por você, diga \"ativar Hélio Toque\".",
            null,
            buildList {
                if ("Bluetooth" in cut) add(ChatAction("Desligar Bluetooth", ChatAction.Kind.FIX, fix = FixAction.BT_DISABLE))
                if ("NFC" in cut) add(ChatAction("Desligar NFC", ChatAction.Kind.FIX, fix = FixAction.NFC_PANEL))
            },
        )
    }

    private fun leave(): Reply = Reply(
        "Ligar de volta é sempre com você: eu só corto sozinho. Peça \"ligar bluetooth\" ou use os botões.",
        null,
        listOf(
            ChatAction("Ligar Bluetooth", ChatAction.Kind.ASK, query = "ligar bluetooth"),
            ChatAction("NFC", ChatAction.Kind.FIX, fix = FixAction.NFC_PANEL),
        ),
    )
}
