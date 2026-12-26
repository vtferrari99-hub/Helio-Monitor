package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook

/** Dados de treino (frases → comandos) que o Hélio junta para um futuro modelo no celular. */
class TrainAccess(
    val confirmed: Int,
    val likely: Int,
    val missed: Int,
    val collecting: Boolean,
    val setCollecting: (Boolean) -> Unit,
    val clear: () -> Unit,
)

/** "dados de treino", "exportar dados de treino", "apagar dados de treino", "parar de guardar dados de treino". */
object TrainSkill {
    private val showRx = Regex("^(?:meus |ver |mostrar |mostra |como estao (?:os )?(?:meus )?)?dados de treino$|^treino do h[eé]lio$|^o que voce (?:ja )?juntou para (?:o )?treino$")
    private val exportRx = Regex("^(?:exportar|exporta|exporte|salvar|salva|salve|baixar|baixa|baixe|gerar|gera|gere) (?:os )?(?:meus )?dados de treino$")
    private val clearRx = Regex("^(confirmar )?(?:apagar|apaga|apague|zerar|zera|limpar|limpa) (?:os )?(?:meus )?dados de treino$")
    private val stopRx = Regex("^(?:parar|pare|para|desligar|desliga|nao) (?:de )?(?:guardar|juntar|coletar) (?:os )?dados de treino$")
    private val startRx = Regex("^(?:voltar a|volta a|voltar a|ligar|liga|pode|comecar a|começar a) (?:guardar|juntar|coletar) (?:os )?dados de treino$")

    private val exportBtn = ChatAction("Exportar dados de treino", ChatAction.Kind.TRAIN_EXPORT)

    fun answer(raw: String, a: TrainAccess): Reply? {
        val q = ChatBook.norm(raw)
        val total = a.confirmed + a.likely + a.missed
        when {
            exportRx.matches(q) -> return if (total == 0) Reply("Ainda não juntei nenhuma frase para treino.")
            else Reply("Escolha onde salvar o arquivo. Ele fica só onde você escolher: eu não envio para lugar nenhum. São frases suas em texto legível, então revise antes de compartilhar.", null, listOf(exportBtn))
            clearRx.matches(q) -> {
                if (total == 0) return Reply("Não há dados de treino guardados.")
                if (clearRx.find(q)!!.groupValues[1].isBlank()) return Reply(
                    "Apagar as $total frases de treino? Não tem volta (as correções do \"não era isso\" continuam valendo).",
                    null, listOf(ChatAction("Sim, apagar", ChatAction.Kind.ASK, danger = true, query = "confirmar apagar dados de treino")),
                )
                a.clear()
                return Reply("Pronto, apaguei os dados de treino.")
            }
            stopRx.matches(q) -> { a.setCollecting(false); return Reply("Parei de juntar frases para treino. O que já estava guardado continua (\"apagar dados de treino\" apaga).") }
            startRx.matches(q) -> { a.setCollecting(true); return Reply("Voltei a juntar frases para treino. ✓") }
            !showRx.matches(q) -> return null
        }
        return Reply(
            (if (a.collecting) "Estou juntando as suas frases e o que elas queriam dizer, para um dia treinar um modelo aqui no celular." else "A coleta de frases para treino está desligada.") +
                " Tudo fica só no celular até você exportar.",
            ChatCard(
                "Dados de treino",
                listOf(
                    "Confirmados (👍 ou corrigidos)" to "${a.confirmed}",
                    "Prováveis (entendi e você não corrigiu)" to "${a.likely}",
                    "Sem resposta (para rotular)" to "${a.missed}",
                ),
                Tone.NEUTRAL,
            ),
            listOfNotNull(
                exportBtn.takeIf { total > 0 },
                if (a.collecting) ChatAction("Parar de juntar", ChatAction.Kind.ASK, query = "parar de guardar dados de treino")
                else ChatAction("Voltar a juntar", ChatAction.Kind.ASK, query = "voltar a guardar dados de treino"),
            ),
        )
    }
}
