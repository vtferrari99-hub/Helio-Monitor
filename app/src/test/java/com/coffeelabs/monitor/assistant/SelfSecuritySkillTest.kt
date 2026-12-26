package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.50.0: "você é seguro?", a explicação da segurança do próprio Hélio. */
class SelfSecuritySkillTest {

    @Test fun entendeAPergunta() {
        for (f in listOf(
            "Você é seguro?", "hélio, você é seguro?", "o Hélio é seguro?", "posso confiar em você?", "Como você protege meus dados?",
            "meus dados estão seguros?", "você é criptografado?", "como funciona sua segurança?", "você vaza meus dados?",
        )) assertTrue(f, SelfSecuritySkill.matches(f))
    }

    @Test fun naoRoubaOutrasPerguntas() {
        // app, rede e site continuam com as habilidades deles
        for (f in listOf(
            "o instagram é seguro?", "esse wifi é seguro?", "essa rede é segura?", "o site é seguro?", "é seguro?",
            "quem é você?", "a bateria está boa?", "não me explique sua segurança",
        )) assertFalse(f, SelfSecuritySkill.matches(f))
    }

    @Test fun explicaSemExporNada() {
        val r = SelfSecuritySkill.reply()
        val card = r.card
        assertNotNull(card)
        val all = (r.text + " " + card!!.title + " " + card.rows.joinToString(" ") { it.first + " " + it.second }).lowercase()
        // nada do funcionamento por dentro: tipo de cifra, nome de chave, arquivo, cofre do Android
        for (no in listOf("aes", "gcm", "256", "keystore", "alias", ".bin", ".db", "helio_", "sha", "token", "senha é", "iv ")) {
            assertFalse(no, no in all)
        }
        // e diz o essencial em palavras simples
        assertTrue("chip" in all && "digital" in all && "trava" in all && "drive" in all)
        // e explica como: embaralha com a chave, só o chip desembaralha, cópia em outro aparelho não abre
        assertTrue("embaralh" in r.text && "outro aparelho" in r.text)
        assertTrue(card.rows.size in 5..10)
        assertTrue(card.rows.all { it.second.length <= 26 })
    }
}
