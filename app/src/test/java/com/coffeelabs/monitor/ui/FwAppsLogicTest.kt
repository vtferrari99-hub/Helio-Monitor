package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.FwAppsLogic.App
import com.coffeelabs.monitor.ui.FwAppsLogic.Mark
import com.coffeelabs.monitor.ui.FwAppsLogic.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A lista do Firewall com todos os apps (2.2.0). */
class FwAppsLogicTest {
    private val apps = listOf(
        App("z.helio", "Hélio", 10_001, true, true),
        App("a.zap", "WhatsApp", 10_002, true, true),
        App("a.agua", "Água", 10_003, true, true),
        App("a.calc", "Calculadora", 10_004, true, false),
        App("g.gms", "Google Play Services", 10_010, false, true),
        App("g.gsf", "Google Services Framework", 10_010, false, false),
        App("android", "Sistema Android", 1_000, false, true),
    )
    private fun rules(blocked: Set<String> = emptySet(), screen: Set<String> = emptySet(), trusted: Set<String> = emptySet(), cut: Set<String> = emptySet()) = Rules(blocked, screen, trusted, cut)
    private fun rows(r: Rules = rules(), list: List<App> = apps) = FwAppsLogic.rows(list, r, "z.helio")
    private fun List<FwAppsLogic.Row>.of(pkg: String) = first { it.app.pkg == pkg }

    @Test fun todosMenosOHelioEmOrdem() {
        assertEquals(listOf("Água", "Calculadora", "Google Play Services", "Google Services Framework", "Sistema Android", "WhatsApp"), rows().map { it.app.label })
        // mexer na chave não tira a linha do lugar
        assertEquals(rows().map { it.app.pkg }, rows(rules(blocked = setOf("a.zap", "a.agua"))).map { it.app.pkg })
        val (mine, system) = FwAppsLogic.shown(rows(), "", false)
        assertEquals(listOf("a.agua", "a.calc", "a.zap"), mine.map { it.app.pkg })
        assertEquals(3, system.size)
    }

    @Test fun aChave() {
        val l = rows(rules(blocked = setOf("a.zap")))
        assertFalse(l.of("a.zap").on)
        assertTrue(l.of("a.agua").on && l.of("a.agua").hasKey)
        assertEquals(listOf("a.zap"), l.of("a.zap").holders)
        assertEquals(1, FwAppsLogic.off(l))
        // sem internet e parte do Android: sem chave
        assertFalse(l.of("a.calc").hasKey)
        assertFalse(l.of("android").hasKey)
        // mas o que já foi cortado (pelo chat) sempre dá para soltar
        assertTrue(rows(rules(blocked = setOf("android"))).of("android").hasKey)
    }

    @Test fun mesmoDonoCaiJunto() {
        val l = rows(rules(blocked = setOf("g.gsf")))
        val gms = l.of("g.gms")
        assertEquals(Mark.WITH, gms.mark)
        assertFalse(gms.on)
        assertEquals("sem internet, junto com Google Services Framework", FwAppsLogic.note(gms, running = true, total = false))
        // ligar a chave dele solta quem segura o corte
        assertEquals(listOf("g.gsf"), gms.holders)
        // o escudo da barra conta só o que você marcou
        assertEquals(1, FwAppsLogic.off(l))
    }

    @Test fun redeConfiavelESoNaTela() {
        val l = rows(rules(screen = setOf("a.agua"), trusted = setOf("a.zap"), cut = setOf("a.zap")))
        assertEquals("só com o app na tela", FwAppsLogic.note(l.of("a.agua"), true, false))
        assertEquals("sem internet: esta rede não é confiável", FwAppsLogic.note(l.of("a.zap"), true, false))
        assertEquals("só em rede confiável", FwAppsLogic.note(rows(rules(trusted = setOf("a.zap"))).of("a.zap"), true, false))
        // cortado de vez vale mais
        assertEquals(Mark.OFF, rows(rules(blocked = setOf("a.zap"), trusted = setOf("a.zap"), cut = setOf("a.zap"))).of("a.zap").mark)
        assertEquals(listOf("a.zap"), FwAppsLogic.shown(l, "", true).first.map { it.app.pkg })
    }

    /** Firewall parado não protege: nenhuma linha pode dizer "sem internet". */
    @Test fun paradoNuncaPromete() {
        val l = rows(rules(blocked = setOf("a.zap", "g.gsf"), screen = setOf("a.agua"), trusted = setOf("a.agua"), cut = setOf("a.agua")))
        for (total in listOf(true, false)) for (r in l) assertFalse(r.app.label, "sem internet" in FwAppsLogic.note(r, running = false, total = total))
        assertEquals("marcado, mas com internet", FwAppsLogic.note(l.of("a.zap"), false, false))
        assertEquals("sem internet · bloqueio geral", FwAppsLogic.note(l.of("a.agua"), true, true))
        assertEquals("", FwAppsLogic.note(rows().of("a.zap"), true, false))
    }

    @Test fun busca() {
        fun find(q: String) = FwAppsLogic.shown(rows(), q, false).let { it.first + it.second }.map { it.app.pkg }
        assertEquals(listOf("a.agua"), find("agua"))
        assertEquals(listOf("a.zap"), find(" WHATS "))
        assertEquals(listOf("g.gms"), find("g.gms"))
        assertEquals(emptyList<String>(), find("nubank"))
    }

    @Test fun nomeImitado() {
        val l = rows(list = apps + App("x.golpe", "Whats\u200BApp\n", 10_020, true, true) + App("y.golpe", "WhatsApp", 10_021, true, true))
        assertEquals("Whats App", l.of("x.golpe").app.label)
        assertEquals("y.golpe", FwAppsLogic.note(l.of("y.golpe"), true, false))
        assertEquals("a.zap", FwAppsLogic.note(l.of("a.zap"), true, false))
        assertEquals("s.nome", rows(list = listOf(App("s.nome", " ", 10_030, true, true))).single().app.label)
    }
}
