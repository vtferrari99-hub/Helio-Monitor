package com.coffeelabs.monitor.data

/**
 * Portas abertas DENTRO do celular (127.0.0.1): apps que ficam "escutando" para outros apps e sites falarem com eles.
 * Foi assim que Facebook/Instagram e apps da Yandex ligavam o que você via no navegador à sua conta (LocalMess, 2025).
 * Lógica pura (sem Android): tabela das portas conhecidas, dono provável e o que mudou entre dois testes.
 *
 * O teste só tenta conectar e fecha na hora: não manda dados. O Android não mostra a um app comum de quem é a porta;
 * o dono só aparece quando a porta é conhecida e o app dela está instalado.
 */
object LocalPortsLogic {
    /** Faixa testada (abaixo de 1024 app comum não consegue abrir). */
    val RANGE = 1024..65535

    data class Known(val what: String, val danger: Boolean, val owners: List<String>)

    private val META = listOf("com.facebook.katana", "com.instagram.android", "com.facebook.lite", "com.facebook.orca", "com.instagram.barcelona")
    private val YANDEX = listOf("ru.yandex.", "com.yandex.")

    private val KNOWN: Map<Int, Known> = buildMap {
        listOf(12387, 12388).forEach { put(it, Known("rastreio do Meta: liga o navegador à sua conta do Facebook/Instagram", true, META)) }
        listOf(29009, 29010, 30102, 30103).forEach { put(it, Known("rastreio da Yandex: liga o navegador ao seu celular", true, YANDEX)) }
        put(5555, Known("depuração do Android pela rede (ADB): dá controle do celular a quem estiver na rede", true, emptyList()))
        listOf(8080, 8000, 8888).forEach { put(it, Known("servidor web local", false, emptyList())) }
    }

    fun known(port: Int): Known? = KNOWN[port]

    /**
     * Dono provável entre os apps instalados ([installed] = pacotes). Só para porta conhecida.
     * Prefixo terminado em "." vale para a família inteira (ru.yandex.*).
     */
    fun owner(port: Int, installed: Collection<String>): String? {
        val k = KNOWN[port] ?: return null
        return k.owners.firstNotNullOfOrNull { o -> if (o.endsWith(".")) installed.firstOrNull { it.startsWith(o) } else installed.firstOrNull { it == o } }
    }

    /** Portas que apareceram desde o último teste. */
    fun fresh(before: Collection<Int>, now: Collection<Int>): List<Int> = (now.toSet() - before.toSet()).sorted()

    /** Rótulo curto de uma porta para a tela. */
    fun label(port: Int): String = KNOWN[port]?.let { "Porta $port · ${it.what}" } ?: "Porta $port · dono não identificado (o Android não mostra)"

    fun encode(ports: Collection<Int>): String = ports.sorted().joinToString(",")
    fun decode(s: String?): List<Int> = s.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in RANGE }.distinct().sorted()
}
