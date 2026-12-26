package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.data.AlertDesk
import com.coffeelabs.monitor.guard.AlertasBus

/**
 * Chat Alertas (1.106.0): tudo o que o Hélio viu e acha suspeito, numa lista, com a chave "Conheço / Não conheço"
 * ao lado de cada item ([AlertDesk]).
 *
 * - De qualquer chat: "abrir alertas", "chat alertas", "central de alertas", "lista de suspeitos", "o que você achou suspeito?".
 *   ("alertas", "algum alerta?" e "tem algo suspeito?" continuam com as respostas de sempre.)
 * - Dentro do Alertas: "resumo", "quantos", "silenciados", "ajuda".
 *
 * A chave age na tela: "Conheço" para o alerta; "Não conheço" abre a desinstalação do Android (app) ou, com a digital,
 * manda o arquivo para a quarentena. Pela conversa nada é excluído.
 */
object AlertasSkill {
    const val ROOM = ChatBook.ALERTAS

    private fun norm(s: String) = ChatBook.norm(s).removePrefix("helio ").trim()

    /** "tem algo suspeito?" (a varredura) e "lista de alertas" (os avisos ligados) continuam com os donos de sempre. */
    private val openRx = Regex(
        "^(?:(?:abrir|abre|abra|ir para|vai para|mostrar|mostra|ver)\\s+)?(?:o\\s+|os\\s+|a\\s+)?" +
            "(?:chat\\s+(?:dos\\s+|de\\s+)?alertas?|central\\s+de\\s+alertas|lista\\s+de\\s+suspeitos)$|" +
            "^(?:abrir|abre|abra|ir para|vai para)\\s+(?:os\\s+)?alertas$|" +
            "^o\\s+que\\s+voce\\s+(?:achou|acha|viu)\\s+(?:de\\s+)?suspeito$",
    )
    private val sumRx = Regex("^(?:resumo|quantos|quantos alertas|quantos sao|o que tem|o que tem aqui|lista|listar|atualizar|atualiza)$")
    private val mutedRx = Regex("^(?:silenciados|o que (?:esta|ta) silenciado|avisos silenciados|alertas silenciados)$")
    private val helpRx = Regex("^(?:ajuda|como funciona|como usa|como usar|o que (?:e|eh) isso|para que serve|pra que serve)$")

    fun hello(): Reply = Reply(
        "Alertas. Aqui fica tudo o que eu vi e achei suspeito. Ao lado de cada item tem uma chave: " +
            "\"Conheço\" e eu paro de avisar; \"Não conheço\" e eu excluo o app ou o arquivo.",
    )

    private fun help(): Reply = Reply(
        "\"Conheço\": o alerta para. O app entra nos conhecidos (se ganhar acesso novo, eu aviso de novo) e o arquivo fica marcado. " +
            "\"Não conheço\": app, eu abro a desinstalação do Android e você confirma lá; arquivo, com a sua digital ele sai do celular " +
            "e fica trancado na quarentena por ${com.coffeelabs.monitor.data.Quarantine.DAYS} dias. " +
            "Aviso que não é app nem arquivo (um aparelho na rede, um cabo) não tem o que excluir: eu digo o que fazer. " +
            "Sinal de invasão, câmera e microfone escondidos eu nunca silencio.",
    )

    fun matches(raw: String, inRoom: Boolean): Boolean = answer(raw, inRoom, dry = true) != null

    /**
     * [dry] = só diz se a frase é daqui. [items] e [mutes] = a lista e os silenciados de agora (null = ainda lendo).
     */
    fun answer(
        raw: String,
        inRoom: Boolean,
        dry: Boolean = false,
        items: List<AlertDesk.Item>? = AlertasBus.items.value,
        mutes: List<AlertDesk.Mute> = AlertasBus.mutes.value,
    ): Reply? {
        val q = norm(raw).trimEnd('?', '!', '.')
        if (q.isEmpty()) return null
        val ok = Reply("")
        fun summary() = items?.let { AlertDesk.summary(it) } ?: "Ainda estou lendo o celular."
        if (openRx.matches(q)) return if (dry) ok else if (inRoom) {
            AlertasBus.showChat.value = false
            Reply("A lista está na tela. ${summary()}")
        } else Reply("Abrindo os Alertas. ${summary()}", room = ROOM).also { AlertasBus.showChat.value = false }
        if (!inRoom) return null
        return when {
            sumRx.matches(q) -> if (dry) ok else Reply(summary() + if (items.isNullOrEmpty()) "" else " Use a chave ao lado de cada item.")
            mutedRx.matches(q) -> if (dry) ok else Reply(
                if (mutes.isEmpty()) "Nada silenciado. Quando você marca \"Conheço\" num aparelho ou cabo, ele aparece aqui."
                else "Silenciados (${mutes.size}): " + mutes.take(8).joinToString("; ") { it.title.ifBlank { it.key } } +
                    (if (mutes.size > 8) "; e mais ${mutes.size - 8}" else "") + ". Para voltar a avisar, toque em \"Voltar a avisar\" na lista.",
            )
            helpRx.matches(q) -> if (dry) ok else help()
            else -> null
        }
    }
}
