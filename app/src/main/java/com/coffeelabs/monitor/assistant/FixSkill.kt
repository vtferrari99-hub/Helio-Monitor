package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.Fix

/** O que o Hélio aprendeu com os próprios erros ("não era isso"). */
class FixAccess(
    /** A frase tem correção? Devolve o que você queria dizer. */
    val resolve: (String) -> String?,
    val list: () -> List<Fix>,
    val remove: (Int) -> Boolean,
    val clear: () -> Unit,
)

/** "minhas correções", "apagar correção 2", "apagar todas as correções". */
object FixSkill {
    private val listRx = Regex("^(?:minhas |ver |mostrar |mostra |quais (?:sao )?as )?correcoes$|^o que voce aprendeu com (?:os |seus )?erros$|^(?:o que )?voce (?:ja )?aprendeu com (?:os |seus )?erros$")
    private val removeRx = Regex("^(?:apagar|apaga|apague|esquecer|esqueca|esquece|remover|remove|remova|desfazer|desfaz|desfaca) (?:a )?correcao (\\d{1,3})$")
    private val clearRx = Regex("^(confirmar )?(?:apagar|apaga|apague|esquecer|esqueca|zerar|limpar|limpa) (?:todas )?(?:as )?(?:minhas )?correcoes$")

    fun answer(raw: String, a: FixAccess): Reply? {
        val q = ChatBook.norm(raw)
        removeRx.find(q)?.let { m ->
            val n = m.groupValues[1].toInt()
            val f = a.list().getOrNull(n - 1) ?: return Reply("Não achei a correção $n. Diga \"minhas correções\" para ver a lista.")
            a.remove(n)
            return Reply("Desfeito: \"${f.said}\" volta a ser entendido do jeito normal.")
        }
        clearRx.find(q)?.let { m ->
            val all = a.list()
            if (all.isEmpty()) return Reply("Não tenho nenhuma correção guardada.")
            if (m.groupValues[1].isBlank()) return Reply(
                "Apagar as ${all.size} correção(ões)? Eu volto a entender essas frases do jeito normal.",
                null, listOf(ChatAction("Sim, apagar todas", ChatAction.Kind.ASK, danger = true, query = "confirmar apagar todas as correções")),
            )
            a.clear()
            return Reply("Pronto, apaguei todas as correções.")
        }
        if (!listRx.matches(q)) return null
        val all = a.list()
        if (all.isEmpty()) return Reply("Ainda não tenho correções. Quando eu entender algo errado, toque em \"não era isso\" embaixo da minha resposta e me diga o que você queria.")
        return Reply(
            "Estas são as frases que você me corrigiu. Para desfazer uma: \"apagar correção 2\".",
            ChatCard("Correções", all.mapIndexed { i, f -> "${i + 1}. \"${f.said}\"" to "→ ${f.meant}" }, Tone.NEUTRAL, limit = 8),
        )
    }
}
