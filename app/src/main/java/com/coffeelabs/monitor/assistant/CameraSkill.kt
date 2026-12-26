package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.CamLogic

/** O que a conversa pode fazer com as câmeras (sem ver senha nenhuma). */
class CamAccess(
    /** Câmeras cadastradas (a senha vem vazia aqui). */
    val list: () -> List<CamLogic.Cam>,
    /** Câmeras vistas na última varredura da rede e ainda não cadastradas: (endereço, nome). */
    val found: () -> List<Pair<String, String>>,
    val remove: (String) -> Unit,
    /** Última câmera aberta. */
    val last: () -> String?,
)

/**
 * "Mostrar câmera da garagem", "mudar de câmera", "minhas câmeras",
 * "adicionar câmera", "remover câmera da sala".
 */
object CameraSkill {

    const val TOPIC = "Minhas câmeras"

    private fun has(q: String, vararg w: String) = w.any { it in q }

    fun matches(q: String, afterCam: Boolean = false): Boolean {
        if (afterCam && q.split(' ').size <= 3 && has(q, "proxima", "mudar", "muda", "trocar", "troca", "outra", "anterior", "voltar camera")) return true
        if (!has(q, "camera")) return false
        if (has(q, "microfone", "permiss", "quem usa", "app ", "apps", "aplicativo", "localiza", "da rede", "do wi-fi", "tirar", "bloquear")) return false
        // "tem câmera na rede?", "mostrar câmeras no wi-fi": busca por tipo na rede de casa (1.57.0)
        if (LanSkill.kindAsk(q) != null) return false
        return q.trim() in setOf("camera", "cameras") ||
            has(q, "mostr", "ver ", "veja", "abr", "exib", "assist", "olha", "adicion", "cadastr", "configur", "conect", "remov", "apag", "esquec", "exclu",
                "minhas", "lista", "mud", "troc", "proxim", "outra", "anterior", "ao vivo", "liga", "nova camera")
    }

    fun answer(q: String, a: CamAccess): Reply {
        val cams = a.list()
        val want = CamLogic.wanted(q.replace(Regex("\\b(mudar|muda|mude|trocar|troca|troque|proxima|outra|anterior|adicionar|adiciona|adicione|cadastrar|cadastra|configurar|configura|conectar|conecta|nova|minhas|lista|listar)\\b"), " "))
        // ---------- remover ----------
        if (has(q, "remov", "apag", "esquec", "exclu")) {
            val c = CamLogic.find(cams, want) ?: return list(cams, a, "Qual câmera você quer remover? Diga \"remover câmera\" e o nome.")
            a.remove(c.id)
            return Reply("Pronto, removi a câmera \"${c.name}\" e apaguei a senha dela do Hélio. ✓")
        }
        // ---------- adicionar ----------
        if (has(q, "adicion", "cadastr", "configur", "conect", "nova camera") || cams.isEmpty()) return add(a, cams.isEmpty())
        // ---------- mudar ----------
        if (has(q, "mud", "troc", "proxim", "outra", "anterior") && CamLogic.find(cams, want) == null) {
            val c = CamLogic.next(cams, a.last(), if (has(q, "anterior")) -1 else 1)!!
            return show(c, cams)
        }
        // ---------- mostrar ----------
        CamLogic.find(cams, want)?.let { return show(it, cams) }
        if (want.isNotBlank()) return list(cams, a, "Não achei uma câmera chamada \"$want\". Estas são as que eu tenho:")
        if (cams.size == 1 && !has(q, "cameras", "minhas", "lista")) return show(cams.first(), cams)
        return list(cams, a, "Você tem ${cams.size} câmera(s) aqui. Toque para ver, ou diga \"mostrar câmera\" e o nome. Com uma aberta, \"mudar de câmera\" passa para a próxima.")
    }

    private fun show(c: CamLogic.Cam, cams: List<CamLogic.Cam>) = Reply(
        "📷 Abrindo a câmera \"${c.name}\"…" + if (cams.size > 1) " Para trocar, use os botões do pop-up ou diga \"mudar de câmera\"." else "",
        camera = c.id,
    )

    private fun list(cams: List<CamLogic.Cam>, a: CamAccess, text: String) = Reply(
        text,
        ChatCard("Minhas câmeras", cams.mapIndexed { i, c -> "${i + 1}. 📷 ${c.name}" to c.ip }, Tone.NEUTRAL, limit = 8),
        cams.take(4).map { ChatAction("Ver ${it.name}", ChatAction.Kind.CAM_VIEW, query = it.id) } + ChatAction("Adicionar câmera", ChatAction.Kind.ASK, query = "adicionar câmera"),
    )

    private fun add(a: CamAccess, first: Boolean): Reply {
        val found = a.found()
        return Reply(
            (if (first) "Ainda não tenho nenhuma câmera cadastrada. " else "") +
                "Para mostrar uma câmera aqui, eu preciso do usuário e da senha DA CÂMERA (em muitas é \"admin\" e a senha ou o código da etiqueta; em algumas você cria no app dela, em \"conta da câmera\" ou \"RTSP/ONVIF\"). " +
                "Guardo criptografado só neste celular, e o vídeo vem direto da câmera, sem passar pela internet. " +
                if (found.isEmpty()) "Não tenho câmeras da última varredura: peça \"quem está no meu Wi-Fi?\" ou toque em \"Outra câmera\" e digite o endereço."
                else "Achei ${found.size} na sua rede:",
            null,
            found.take(5).map { (ip, label) -> ChatAction("Adicionar $ip", ChatAction.Kind.CAM_ADD, query = ip) } +
                ChatAction("Outra câmera", ChatAction.Kind.CAM_ADD) +
                (if (found.isEmpty()) listOf(ChatAction("Procurar câmeras", ChatAction.Kind.ASK, query = "Quem está no meu Wi-Fi?")) else emptyList()),
        )
    }
}
