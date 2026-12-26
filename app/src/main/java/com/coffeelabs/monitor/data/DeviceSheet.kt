package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.SiteReport.Line
import com.coffeelabs.monitor.data.SiteReport.Style
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ficha do aparelho da rede como folha de relatório (1.57.0): as mesmas linhas e estilos do PDF dos sites
 * ([SiteReport.Line]), desenhadas como papel dentro da conversa. A folha não vira arquivo: fica só no Hélio.
 * Lógica pura (sem Android).
 */
object DeviceSheet {

    const val FOOTER = "Hélio · ficha do aparelho · só no Hélio"

    /** Portas que pedem atenção num aparelho de casa. */
    private val risky = setOf(21, 23)
    private val careful = setOf(139, 445, 3389, 554, 7547)

    private fun day(t: Long) = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(t))

    /**
     * [network] = nome do Wi-Fi (ou null); [intro] = a frase do pedido ("🆕 Acabou de entrar…"); [guess] = o que parece;
     * [now] = quando a ficha foi feita.
     */
    fun lines(d: LanLogic.Item, network: String?, intro: String?, guess: String, now: Long): List<Line> = buildList {
        fun add(s: Style, t: String) { add(Line(s, t)) }
        add(Style.TITLE, "Ficha do aparelho")
        add(Style.SUB, listOfNotNull(d.display, d.ip, network?.let { "Wi-Fi \"$it\"" }, "gerada em ${day(now)} pelo Hélio").joinToString(" · "))
        intro?.takeIf { it.isNotBlank() }?.let { add(if (d.isNew || !d.known) Style.WARN else Style.P, it) }

        add(Style.H, "Situação")
        add(if (d.known) Style.ITEM else Style.BAD, if (d.known) "De casa ✓" else "Ainda não confirmado como de casa")
        if (d.isNew) add(Style.WARN, "🆕 Nunca tinha estado nesta rede")
        if (d.first > 0) add(Style.ITEM, "Visto pela 1ª vez: ${day(d.first)}")

        add(Style.H, "Identificação")
        add(Style.ITEM, "Tipo: ${d.kind.emoji} ${d.kind.label}")
        add(Style.ITEM, "Endereço na rede: ${d.ip}")
        d.nick?.let { add(Style.ITEM, "Apelido: $it") }
        d.name?.let { add(Style.ITEM, "Nome que ele anuncia: $it") }
        d.hint?.let { add(Style.ITEM, "Página/marca: ${it.take(60)}") }

        add(Style.H, "O que ele abre na rede")
        val ports = d.ports.sorted()
        val services = d.services.map { LanLogic.serviceMeaning(it) }.distinct()
        if (ports.isEmpty() && services.isEmpty()) add(Style.ITEM, "Nenhuma porta conhecida aberta e nenhum serviço anunciado.")
        ports.forEach { p ->
            add(when (p) { in risky -> Style.BAD; in careful -> Style.WARN; else -> Style.ITEM }, "Porta aberta: ${LanLogic.portMeaning(p).removePrefix("⚠️ ")}")
        }
        services.forEach { add(Style.ITEM, "Anuncia: $it") }

        add(Style.H, "O que parece")
        add(Style.P, guess)

        add(Style.H, "Como confirmar")
        add(Style.ITEM, "Desligue (ou tire da tomada) o aparelho que você suspeita e peça a lista de novo: se o ${d.ip} sumir, é ele.")
        d.ports.firstOrNull { it == 80 || it == 8080 || it == 5000 }?.let { add(Style.ITEM, "Ele tem página própria (http://${d.ip}${if (it == 80) "" else ":$it"}): abrindo, costuma aparecer a marca.") }
        if (!d.known) add(Style.ITEM, "Não reconhece? Bloqueie no roteador ou troque a senha do Wi-Fi.")

        add(Style.SMALL, "O Hélio só olhou de dentro da rede: não entrou no aparelho e não tentou senha. Esta ficha não vira arquivo, fica só no Hélio.")
    }
}
