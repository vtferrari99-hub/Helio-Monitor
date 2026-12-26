package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Level
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Relatório da ficha do site (1.20.0), para levar à empresa. Lógica pura: monta as linhas, em ordem, com o estilo de cada
 * uma. Quem desenha o PDF é o [com.coffeelabs.monitor.ui.SiteReportPdf]. Traz tudo o que a ficha guardou, sem cortar a lista.
 */
object SiteReport {
    enum class Style { TITLE, SUB, H, P, ITEM, BAD, WARN, SMALL }
    data class Line(val style: Style, val text: String)

    private val day = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))

    fun fileName(f: SiteLogic.Ficha, now: Long): String =
        "relatorio-${f.host.replace(Regex("[^a-z0-9.-]"), "-")}-${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))}.pdf"

    fun lines(f: SiteLogic.Ficha, now: Long): List<Line> {
        val out = mutableListOf<Line>()
        fun add(st: Style, t: String) { out += Line(st, t) }
        add(Style.TITLE, "Relatório de segurança do site")
        add(Style.SUB, "${f.host} · ficha de ${day.format(Date(f.time))} · gerado em ${day.format(Date(now))} pelo Hélio")

        add(Style.H, "Resultado")
        add(if (f.verdict == SiteLogic.Verdict.NO) Style.BAD else if (f.verdict == SiteLogic.Verdict.CAREFUL) Style.WARN else Style.P, "${f.verdict.label} (${f.verdict.icon})")
        add(Style.P, "Endereço verificado: ${f.url}")
        if (!f.opened) add(Style.SMALL, "Ficha só do endereço: o site não foi aberto.")

        add(Style.H, "Achados")
        if (f.findings.isEmpty()) add(Style.ITEM, "Nada de estranho no que o site mostra por fora.")
        f.findings.forEach { x ->
            add(when (x.level) { Level.BAD -> Style.BAD; Level.WARN -> Style.WARN; else -> Style.ITEM }, "${tag(x.level)} ${x.text}")
        }

        val s = f.surface
        if (s == null) {
            add(Style.H, "Superfície exposta")
            add(Style.SMALL, "Não verificada nesta ficha.")
        } else {
            val ranked = s.ranked
            add(Style.H, "Falhas conhecidas no servidor (${s.vulns.size})")
            if (ranked.isEmpty()) add(Style.ITEM, "Nenhuma ligada ao servidor.")
            else {
                add(Style.SMALL, "Pela versão do programa do servidor: o site pode já ter aplicado a correção. Em ordem de risco: exploradas por atacantes, depois a nota CVSS.")
                ranked.forEach { c ->
                    val head = "${c.id} · ${SiteLogic.severity(c)}" + (if (c.kev) " · JÁ EXPLORADA (KEV)" else "") +
                        (c.epss?.let { " · chance de exploração ${String.format(Locale("pt", "BR"), "%.0f", it * 100)}%" } ?: "") +
                        (if (c.published.isNotEmpty()) " · publicada ${c.published}" else "")
                    add(if (c.kev || (c.cvss ?: 0.0) >= 9.0) Style.BAD else if ((c.cvss ?: 0.0) >= 7.0) Style.WARN else Style.ITEM, head)
                    if (c.summary.isNotEmpty()) add(Style.SMALL, c.summary)
                }
            }

            add(Style.H, "Portas abertas")
            val cdn = "cdn" in s.tags
            if (s.ports.isEmpty()) add(Style.ITEM, "Nenhuma vista pelo Shodan.")
            if (cdn) add(Style.SMALL, "O site fica atrás de uma CDN: as portas vistas são dela, não do servidor do site.")
            s.ports.forEach { p ->
                val name = SiteLogic.badPorts[p] ?: SiteLogic.notePorts[p] ?: when (p) { 80 -> "site sem cadeado"; 443 -> "site com cadeado"; else -> "" }
                add(if (!cdn && p in SiteLogic.badPorts) Style.BAD else Style.ITEM, "$p${if (name.isNotEmpty()) " · $name" else ""}")
            }
            if (s.tags.isNotEmpty()) add(Style.SMALL, "Marcas do servidor (Shodan): ${s.tags.joinToString(", ")}.")

            val site = SiteLogic.site(f.host)
            val risky = SiteLogic.riskySubs(s.subdomains, site).toSet()
            add(Style.H, "Subdomínios nos certificados públicos (${s.subTotal})")
            if (s.subdomains.isEmpty()) add(Style.ITEM, "Nenhum.")
            s.subdomains.forEach { add(if (it in risky) Style.WARN else Style.ITEM, (if (it in risky) "à mostra: " else "") + it) }
            if (s.subTotal > s.subdomains.size) add(Style.SMALL, "Guardados os ${s.subdomains.size} primeiros (os de risco vêm antes).")

            add(Style.H, "Vazamentos (${s.breaches.size})")
            if (s.breaches.isEmpty()) add(Style.ITEM, "Nenhum conhecido.")
            s.breaches.forEach { b -> add(Style.WARN, "${b.date} · ${b.title}${if (b.classes.isNotEmpty()) ": " + b.classes.joinToString(", ") else ""}") }

            add(Style.H, "Endereços de API citados na página inicial")
            if (s.apiHints.isEmpty()) add(Style.ITEM, "Nenhum.")
            s.apiHints.forEach { add(Style.ITEM, it) }

            add(Style.H, "Sites de fora que a página carrega")
            if (s.thirdParty.isEmpty()) add(Style.ITEM, "Nenhum.")
            s.thirdParty.forEach { add(Style.ITEM, it) }

            if (s.missing.isNotEmpty()) add(Style.SMALL, "Não responderam nesta verificação: ${s.missing.joinToString(", ")}.")
        }

        add(Style.H, "Como foi feito")
        add(Style.SMALL, "O Hélio abriu só a página inicial, como um navegador (sem senha, sem script e sem guardar cookies), e leu dados públicos. Não varreu portas nem testou endereços do site. Como o site guarda as senhas não é visível de fora.")
        add(Style.SMALL, "Fontes: certificados públicos (crt.sh), Shodan InternetDB e CVEDB (portas e falhas, uso não comercial), Have I Been Pwned (vazamentos, licença CC BY 4.0, haveibeenpwned.com) e a lista KEV da CISA.")
        return out
    }

    private fun tag(l: Level) = when (l) { Level.BAD -> "[GRAVE]"; Level.WARN -> "[ATENÇÃO]"; Level.INFO -> "[INFO]"; Level.GOOD -> "[OK]" }
}
