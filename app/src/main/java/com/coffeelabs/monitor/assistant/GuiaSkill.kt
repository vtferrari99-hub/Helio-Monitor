package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.Guia
import com.coffeelabs.monitor.util.HelioText

/**
 * O guia do app. No Zeus era um ajudante à parte (o Hélio); aqui é o próprio Hélio, o dono da conversa. Ele responde
 * onde fica cada coisa ("onde fica o firewall?"), conta o que reparou no seu jeito de usar ("o que você reparou?"),
 * esquece ("esquece o que você reparou") e para ou volta a observar ("pare de observar" / "pode observar").
 * A regra está em [Guia]; aqui é só a conversa.
 *
 * Como agora toda fala pode começar com "hélio", só as frases exatas daqui são do guia: o resto segue o pedido normal.
 */
object GuiaSkill {

    /** O que o guia precisa: o que ele já viu, como guardar, e que horas e que dia são. */
    class Access(val state: () -> Guia.State, val save: (Guia.State) -> Unit, val hour: Int, val day: Int)

    private val learnedRx = Regex("^(?:o que (?:voce|vc) (?:ja )?(?:reparou|aprendeu (?:do|sobre o|com o) meu jeito)(?: (?:do|sobre o) meu jeito| em mim| de mim)?|(?:quais (?:sao )?)?(?:os )?meus costumes|meu jeito de usar)$")
    private val forgetRx = Regex("^(?:esquec[ae]|apag[au]e?|limp[ae]) (?:tudo )?(?:o que (?:voce |vc )?(?:reparou|aprendeu (?:do|sobre o) meu jeito)|(?:os )?meus costumes)$")
    private val stopRx = Regex("^(?:pare|para|pode parar) de (?:observar|reparar)$|^nao (?:observe|repare)(?: mais)?$")
    private val resumeRx = Regex("^(?:pode|volta a|volte a|pode voltar a) (?:observar|reparar)$")
    private val aboutRx = Regex("^(?:guia|o guia|como funciona o guia|o que (?:e|faz) o guia)$")

    /** null = a fala não é com o guia: segue o pedido normal. */
    fun reply(raw: String, a: Access?): Reply? {
        if (a == null) return null
        // caminho: "onde fica X", "como chego em X", "em que chat fica X"
        Guia.asked(raw)?.let { rest -> return Guia.find(rest)?.let { Reply(Guia.where(it)) } }
        val t = HelioText.plain(raw).trim().trimEnd('?', '.', '!').replace(Regex("^helio[,:]?\\s+"), "").trim()
        val s = a.state()
        return when {
            forgetRx.matches(t) -> {
                a.save(Guia.State(s.on, emptyMap()))
                Reply("Pronto, esqueci tudo o que tinha reparado. " + (if (s.on) "Começo a aprender de novo a partir de agora." else "E continuo sem observar."))
            }
            stopRx.matches(t) -> {
                a.save(Guia.State(false, s.seen))
                Reply("Combinado: não reparo mais em nada. O que eu já aprendi continua guardado; para apagar, diga \"esquece o que você reparou\".")
            }
            resumeRx.matches(t) -> {
                a.save(Guia.State(true, s.seen))
                Reply("Voltei a reparar em quais chats e abas você abre. Só a contagem, nada de conversa.")
            }
            learnedRx.matches(t) -> {
                val lessons = Guia.lessons(s, a.day)
                Reply(
                    when {
                        !s.on && lessons.isEmpty() -> "Estou sem observar, e não tenho nada guardado."
                        lessons.isEmpty() -> "Ainda não deu para aprender um costume seu: preciso ver o mesmo lugar em pelo menos " + Guia.MIN_DAYS + " dias diferentes, na mesma parte do dia."
                        else -> "O que eu reparei no seu jeito:\n" + lessons.joinToString("\n") { "• $it" } + (if (s.on) "" else "\nNo momento estou sem observar.")
                    },
                )
            }
            aboutRx.matches(t) -> Reply(
                "Pergunte \"onde fica o firewall?\" que eu mostro o caminho. " +
                    "Também reparo em quais chats você abre e quando, para sugerir na hora certa. Guardo só a contagem, neste celular. " +
                    "\"O que você reparou?\" mostra; \"esquece o que você reparou\" apaga; \"pare de observar\" me desliga.",
            )
            else -> null
        }
    }
}
