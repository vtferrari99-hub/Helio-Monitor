package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.assistant.ManualAccess
import com.coffeelabs.monitor.assistant.ManualSkill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * O chat Manual lê `assets/helio/manual.md`. REGRA: toda versão nova atualiza o manual.
 * Este teste trava o build quando a versão do app muda e o manual não acompanha.
 */
class ManualTest {
    private fun file(vararg paths: String) = paths.map(::File).firstOrNull { it.exists() } ?: error("não achei ${paths.first()}")
    private val text = file("src/main/assets/helio/manual.md", "app/src/main/assets/helio/manual.md").readText()
    private val gradle = file("build.gradle.kts", "app/build.gradle.kts").readText()
    private val manual = ManualLogic.parse(text)
    private val appVersion = Regex("versionName\\s*=\\s*\"([^\"]+)\"").find(gradle)!!.groupValues[1]

    @Test fun manualAcompanhaAVersao() {
        assertEquals("Atualize a linha \"versao:\" de assets/helio/manual.md para a versão nova do app", appVersion, manual.version)
        val news = manual.sections.first { it.title == "Novidades" }.entries
        assertTrue("Ponha a versão $appVersion na seção Novidades do manual", news.any { it.say == appVersion && it.does.length >= 10 })
        assertEquals("A versão mais nova vem primeiro nas Novidades", appVersion, news.first().say)
    }

    @Test fun todoChatETodaAbaEstaoNoManual() {
        val chats = manual.sections.first { it.title == "Chats e abas" }.groups
        val rooms = chats.first { it.title == "Chats" }.entries.map { it.say }
        for (r in ChatBook.fresh().rooms) assertTrue("Falta o chat ${r.name} no manual", r.name in rooms)
        val tabs = chats.first { it.title == "Abas" }.entries.map { it.say }
        for (t in listOf("Notificações", "Gavetas", "Conectores", "Segundo plano")) assertTrue("Falta a aba $t no manual", t in tabs)
    }

    @Test fun formatoDoManual() {
        assertTrue(manual.sections.size >= 8)
        for (s in manual.sections) {
            assertTrue("Seção ${s.title} vazia", s.entries.isNotEmpty())
            for (e in s.entries) {
                assertTrue("Comando sem explicação em ${s.title}: ${e.say}", e.does.isNotBlank())
                assertTrue("Linha longa demais em ${s.title}: ${e.say}", e.say.length <= 120 && e.does.length <= 260)
            }
        }
        assertEquals(manual.sections.size, manual.sections.map { it.title }.distinct().size)
    }

    @Test fun achaSecaoGrupoEComando() {
        assertTrue(ManualLogic.find(manual, "Segurança") is ManualHit.Section)
        val fw = ManualLogic.find(manual, "firewall")
        assertTrue(fw is ManualHit.Group && fw.group.title == "Firewall")
        assertTrue(ManualLogic.find(manual, "manual Bluetooth").let { it is ManualHit.Group && it.group.title == "Bluetooth" })
        val bat = ManualLogic.find(manual, "como vejo a bateria?")
        assertTrue(bat is ManualHit.Found && bat.entries.first().say.contains("bateria"))
        val block = ManualLogic.find(manual, "como bloqueio um app")
        assertTrue(block is ManualHit.Found && block.entries.any { it.say.startsWith("bloquear internet") })
        assertEquals(ManualHit.None, ManualLogic.find(manual, "xyzw qwerty"))
        // sinônimos: "verificação" acha "valide"; palavra exata vence sinônimo
        val check = ManualLogic.find(manual, "verificação de app")
        assertTrue(check is ManualHit.Found && check.entries.first().say.startsWith("valide o app"))
        val wifi = ManualLogic.find(manual, "quem está no meu wifi")
        assertTrue(wifi is ManualHit.Found && wifi.entries.first().say.startsWith("quem está no meu Wi-Fi"))
        // novidades não entram na busca
        assertTrue((ManualLogic.find(manual, "teste de conexão") as? ManualHit.Found)?.entries?.none { it.section == ManualLogic.NEWS } ?: true)
    }

    private fun access(inRoom: Boolean) = ManualAccess(manual = { manual }, inRoom = inRoom)

    @Test fun skillForaDoChat() {
        assertTrue(ManualSkill.matches("manual"))
        assertTrue(ManualSkill.matches("quais são os seus comandos?"))
        assertTrue(ManualSkill.matches("lista de comandos"))
        assertFalse(ManualSkill.matches("manual do kotlin"))
        assertFalse(ManualSkill.matches("verificar manual de API"))
        assertFalse(ManualSkill.matches("como está a bateria?"))
        val r = ManualSkill.answer("manual", access(false))!!
        assertEquals(ChatBook.MANUAL, r.room)
        assertTrue(r.text.contains(appVersion))
        assertEquals(manual.sections.size, r.actions.size)
        assertEquals("Firewall", ManualSkill.answer("manual firewall", access(false))!!.card?.title)
        // fora do Manual, frase comum não é com ele
        assertNull(ManualSkill.answer("como está a bateria?", access(false)))
        // memórias trancadas: responde onde está
        assertNull(ManualSkill.answer("manual", ManualAccess({ manual }, false, room = null))!!.room)
    }

    @Test fun skillDentroDoChat() {
        val bat = ManualSkill.answer("bateria", access(true))!!
        assertNull(bat.room)
        assertNotNull(bat.card)
        assertTrue(bat.card!!.rows.any { it.first.contains("bateria") })
        // linhas longas: dois andares e "Ver todos"
        assertTrue(bat.card!!.stacked)
        assertEquals(ManualSkill.CARD, bat.card!!.limit)
        // trocar de chat continua valendo dentro do Manual
        assertNull(ManualSkill.answer("abrir chat geral", access(true)))
        // seção com grupos: botões para cada grupo
        val sec = ManualSkill.answer("manual Segurança", access(true))!!
        assertTrue(sec.actions.map(ChatAction::label).containsAll(listOf("Firewall", "Apps")))
        assertTrue(ManualSkill.answer("asdfgh", access(true))!!.text.startsWith("Não achei"))
        assertEquals(manual.sections.size, ManualSkill.answer("menu", access(true))!!.actions.size)
    }
}
