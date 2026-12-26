package com.coffeelabs.monitor.ui

/**
 * O modo minimalista (1.97.1), sem Android, para dar para testar: cada parte liga e desliga sozinha, e o interruptor
 * geral liga ou desliga todas de uma vez. Nenhuma parte esconde aviso de risco: o alerta sempre aparece.
 */
object MinimalLogic {

    /** Uma parte do modo minimalista: chave nas preferências, nome e o que ela faz. */
    enum class Part(val key: String, val title: String, val note: String) {
        AUTO_CLOSE("min_comandos", "Comandos fecham sozinhos", "Os botões da direita (trava, visual, ajustes, arquivo e chats) se escondem depois de uns segundos sem uso. O botão dourado abre de novo."),
        MIC_INSIDE("min_microfone", "Microfone dentro do campo", "O microfone fica dentro da barra de escrever, em vez de um botão ao lado."),
        QUIET_STATUS("min_status", "Status só na cor", "O \"monitorando ao vivo\" some quando está tudo bem; fica só a bolinha colorida. \"Pensando\" e o alerta de risco continuam aparecendo."),
        PLAIN_TEXT("min_baloes", "Mensagens sem balão", "Na conversa do Hélio, as respostas aparecem como texto direto no fundo e as suas ficam só com um contorno fino."),
        NO_FLOOR("min_chao", "Noite sem chão quadriculado", "À noite, só céu, Lua e estrelas: o chão em grade some."),
        NO_EDGES("min_bordas", "Sem bordas escuras", "Tira o escurecido das bordas da tela e o halo atrás da esfera do Hélio."),
        CLEAN_ORBITS("min_orbitas", "Lista de chats limpa", "Na lista de chats: ícones numa cor só (o Hélio e o chat aberto mantêm a cor deles)."),
        CALM("min_calmo", "Modo calmo", "Menos movimento: a Lua, as estrelas e o reflexo no chão param de piscar."),
    }

    /** O interruptor geral fica ligado só quando todas as partes estão ligadas. */
    fun allOn(on: Set<Part>): Boolean = on.containsAll(Part.values().toList())

    /** Mudar o interruptor geral: liga todas ou desliga todas. */
    fun master(value: Boolean): Set<Part> = if (value) Part.values().toSet() else emptySet()

    /** Mudar uma parte. */
    fun set(on: Set<Part>, part: Part, value: Boolean): Set<Part> = if (value) on + part else on - part

    /** Quantas partes estão ligadas, em texto. */
    fun countText(on: Set<Part>): String {
        val n = on.size
        val total = Part.values().size
        return when (n) {
            0 -> "Nenhuma parte ligada"
            total -> "Todas as partes ligadas"
            1 -> "1 de $total partes ligada"
            else -> "$n de $total partes ligadas"
        }
    }
}
