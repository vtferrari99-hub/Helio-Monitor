package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.AlertDesk
import com.coffeelabs.monitor.data.AlertDesk.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chat Alertas (1.106.0): o que abre o chat e o que ele responde. A chave age na tela; pela conversa nada é excluído. */
class AlertasSkillTest {
    private val items = listOf(
        AlertDesk.Item("app:com.x", Kind.APP, "Lanterna Pro", "Lê as suas notificações", 2, 0, pkg = "com.x"),
        AlertDesk.Item("file:/d/boleto.pdf", Kind.FILE, "boleto.pdf", "Tem um link escondido.", 1, 5, path = "/d/boleto.pdf"),
    )
    private fun ask(q: String, inRoom: Boolean, list: List<AlertDesk.Item>? = items, mutes: List<AlertDesk.Mute> = emptyList()) =
        AlertasSkill.answer(q, inRoom, items = list, mutes = mutes)

    @Test
    fun abreDeQualquerChat() {
        for (q in listOf("abrir alertas", "Abre os alertas", "chat alertas", "abrir o chat de alertas", "central de alertas", "lista de suspeitos", "o que você achou suspeito?", "Hélio, abrir alertas")) {
            assertTrue(q, AlertasSkill.matches(q, false))
            val r = ask(q, false)!!
            assertEquals(q, AlertasSkill.ROOM, r.room)
            assertTrue(q, r.text.contains("2 coisas suspeitas: 1 app e 1 arquivo (1 de risco)."))
        }
        // dentro do chat não troca de sala: lembra que a lista está na tela
        ask("abrir alertas", true)!!.let { assertNull(it.room); assertTrue(it.text.contains("na tela")) }
        // ainda lendo o celular: não inventa número
        assertTrue(ask("abrir alertas", false, list = null)!!.text.contains("Ainda estou lendo"))
        assertTrue(ask("abrir alertas", false, list = emptyList())!!.text.contains("Nada suspeito agora."))
    }

    @Test
    fun naoRoubaOsComandosDeSempre() {
        // o cartão de alertas, a varredura e os avisos ligados continuam com os donos de sempre
        for (q in listOf("alertas", "algum alerta?", "qual o alerta?", "tem algo suspeito?", "tem algo suspeito", "lista de alertas", "meus alertas", "apps suspeitos", "suspeitos", "ver alertas", "cadê meus alertas")) {
            assertFalse(q, AlertasSkill.matches(q, false))
            assertNull(q, ask(q, false))
        }
        // fora do chat, as frases curtas de dentro não valem
        for (q in listOf("resumo", "silenciados", "ajuda", "quantos")) assertFalse(q, AlertasSkill.matches(q, false))
    }

    @Test
    fun dentroDoChat() {
        assertTrue(ask("resumo", true)!!.text.startsWith("2 coisas suspeitas"))
        assertTrue(ask("quantos?", true)!!.text.contains("chave ao lado"))
        assertEquals("Nada suspeito agora.", ask("resumo", true, list = emptyList())!!.text)
        assertTrue(ask("silenciados", true)!!.text.startsWith("Nada silenciado"))
        val muted = ask("silenciados", true, mutes = listOf(AlertDesk.Mute("lan:aa", "Fire TV da sala", 1), AlertDesk.Mute("bt:11", "", 2)))!!.text
        assertTrue(muted, muted.contains("Silenciados (2): Fire TV da sala; bt:11") && muted.contains("Voltar a avisar"))
        val help = ask("como funciona?", true)!!.text
        assertTrue(help, help.contains("Conheço") && help.contains("Não conheço") && help.contains("digital") && help.contains("nunca silencio"))
        // frase que não é daqui segue para o resto do Hélio
        assertNull(ask("como está a bateria?", true))
        assertNull(ask("", true))
        // a apresentação do chat explica a chave
        assertTrue(AlertasSkill.hello().text.contains("Conheço") && AlertasSkill.hello().text.contains("Não conheço"))
    }
}
