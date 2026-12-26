package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.CamSuspects

/**
 * O que o Hélio precisa para responder "quem usou a câmera?": o acesso ao uso, a hora do último uso escondido
 * e a vasculhada de quem rodava por perto (ver [CamSuspects]).
 */
class CameraAccess(
    /** O Hélio tem o acesso ao uso do Android? (sem ele não dá para ver quem rodou) */
    val usage: Boolean,
    /** Hora do último uso de câmera com a tela apagada (null = nenhum nos últimos 7 dias). */
    val lastBad: () -> Long?,
    /** Quem rodava escondido perto dessa hora (null = não conseguiu ler o registro). */
    val suspects: (Long) -> CamSuspects.Result?,
)

/**
 * "quem usou a câmera?", "quem estava ativo na câmera", "vasculha a câmera": responde com os suspeitos do último uso
 * de câmera com a tela apagada. Só aponta quem merece uma olhada; não afirma quem foi. Nada sai do celular.
 */
object CamSuspectSkill {
    fun answer(c: CameraAccess): Reply {
        if (!c.usage) return Reply(
            "Para eu ver quem rodou escondido, o Hélio precisa do acesso ao uso do Android. Sem ele, não consigo apontar ninguém.",
        )
        val at = c.lastBad() ?: return Reply(
            "Nenhuma câmera ligou com a tela apagada nos últimos 7 dias. Quando acontecer, eu já vasculho quem estava rodando na hora.",
        )
        val r = c.suspects(at) ?: return Reply("Não consegui ler o registro de uso agora. Tente de novo em instantes.")
        val first = (r.main + r.others).firstOrNull()
        val actions = buildList {
            first?.let { add(ChatAction("Travar a internet do ${it.label}", ChatAction.Kind.ASK, query = "bloquear a internet do ${it.label}")) }
            add(ChatAction("Travar todos, menos o Hélio", ChatAction.Kind.ASK, query = "ligar bloqueio geral"))
        }
        return Reply(CamSuspects.text(r), null, actions)
    }
}
