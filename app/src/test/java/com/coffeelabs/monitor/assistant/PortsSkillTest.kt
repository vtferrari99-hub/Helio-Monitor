package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.PortsLogic.Port
import com.coffeelabs.monitor.data.PortsLogic.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortsSkillTest {
    private val asked = mutableListOf<String>()
    private val access = PortsAccess(
        find = { s -> asked += s; when (s) { "spotify" -> "com.spotify.music" to "Spotify"; "banco" -> "br.banco" to "Banco"; else -> null } },
        read = { pkg, label ->
            if (pkg == "br.banco") PortsReport(pkg, label, emptyList(), 2, -1, 0, 1)
            else PortsReport(pkg, label, listOf("Tocar por busca", "Link próprio: spotify:"), 5, 2, 7, 0)
        },
    )
    private fun ask(s: String) = PortsSkill.answer(s, access)

    @Test fun mostraAsPortasDoApp() {
        listOf("portas do spotify", "o spotify tem api aberta?", "api do spotify", "mapa de portas do Spotify", "quais links o spotify aceita?", "hélio, quais são as portas abertas do spotify").forEach {
            val r = ask(it)
            assertTrue(it, r != null && r.text.startsWith("Spotify: 2 portas de comando e 14 componente(s)"))
            assertEquals(it, "spotify", asked.last())
        }
        val r = ask("portas do spotify")!!
        assertEquals("Tocar por busca" to "aberta", r.card!!.rows.first())
        assertEquals("Telas abertas a outros apps" to "5", r.card!!.rows[2])
        assertEquals(Tone.NEUTRAL, r.card!!.tone)
    }

    @Test fun provedorAbertoChamaAtencaoEContagemQueFalhouAparece() {
        val r = ask("portas do banco")!!
        assertTrue(r.text, r.text.startsWith("Banco: nenhuma porta de comando que eu conheça e 3 componente(s)"))
        assertEquals(Tone.BAD, r.card!!.tone)
        assertTrue(("Serviços abertos" to "não deu para ler") in r.card!!.rows)
    }

    @Test fun naoRoubaOutrosComandos() {
        // app que não existe: deixa os outros comandos tentarem
        assertNull(ask("portas do aplicativoinexistente"))
        // assuntos que têm dono
        listOf("portas do roteador", "api do github", "links da mensagem", "abrir spotify", "o spotify é seguro?", "quem está no meu wifi", "portas").forEach { assertNull(it, ask(it)) }
        assertNull(PortsSkill.answer("portas do spotify", null))
    }

    /** 23/11: "quais são as portas abertas?" — cada uma, com o risco, para medir a vulnerabilidade. */
    @Test fun cadaPortaComORisco() {
        val ports = listOf(
            Port("Provedor de dados", "Dados abertos a outros apps", "content://com.app.dados", Risk.HIGH, "Qualquer app pode pedir os dados dele por aqui, sem permissão."),
            Port("Tela", "Abre por link próprio", "meuapp://pagar", Risk.MEDIUM, "x"),
            Port("Tela", "Abre o app (ícone)", "Main", Risk.LOW, "y"),
        )
        val r = PortsSkill.detailed(PortsReport("com.app", "App X", listOf("Receber imagem compartilhada"), 2, 0, 0, 1, ports))
        assertTrue(r.text, r.text.startsWith("App X: 3 porta(s) aberta(s) (1 🟢, 1 🟡, 1 🔴). 🔴 1 séria(s): Qualquer app pode pedir os dados dele"))
        assertEquals("🔴 Dados abertos a outros apps: content://com.app.dados" to "", r.card!!.rows.first())
        assertEquals("Receber imagem compartilhada" to "aberta", r.card!!.rows.last())
        assertEquals(Tone.BAD, r.card!!.tone)
        // na ficha do "valide o app": resumo das portas, motivo no veredito e botão para ver
        val app = com.coffeelabs.monitor.data.AppEntry(
            packageName = "com.app", label = "App X", uid = 10_000, isSystem = false, enabled = true, versionName = "1.0",
            installer = "com.android.chrome", sideloaded = true, firstInstall = 0L, lastUpdate = System.currentTimeMillis(), targetSdk = 35,
            granted = emptySet(), sensitiveGranted = emptyList(), requestsOverlay = false, requestsInstallPackages = false, hasLauncher = true,
            sizeBytes = 1L, cacheBytes = 0L, foregroundMs24h = 0L, foregroundMs7d = 0L, lastUsed = null, dataBytes7d = 0L, risk = 0,
        )
        val f = ValidateSkill.ficha(app, emptyList(), null, emptyList(), false, null, PortsReport("com.app", "App X", emptyList(), 2, 0, 0, 1, ports), hasUsage = true)
        assertTrue(f.text, f.text.startsWith("⚠️ ATENÇÃO. Validei o App X: veio de fora da loja: Chrome (baixado de um site); e tem 1 porta(s) séria(s)"))
        assertTrue(f.text, "1 porta(s) séria(s)" in f.text)
        assertTrue(f.cards[0].rows.contains("Instalado por" to "Chrome (baixado de um site)"))
        assertTrue(f.cards[2].rows.contains("Portas abertas (outros apps chamam)" to "3 · 1 🟢, 1 🟡, 1 🔴"))
        assertTrue(f.actions.any { it.query == "portas do App X" })
    }
}
