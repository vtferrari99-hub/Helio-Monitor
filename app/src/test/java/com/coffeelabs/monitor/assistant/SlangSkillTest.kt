package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.assistant.SlangSkill.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlangSkillTest {

    @Test fun entendeGirias() {
        mapOf(
            "blz" to Kind.ACK, "Beleza!" to Kind.ACK, "tranquilo" to Kind.ACK, "suave" to Kind.ACK, "de boa" to Kind.ACK, "fechou" to Kind.ACK,
            "pode crer" to Kind.ACK, "show de bola" to Kind.ACK, "blz helio" to Kind.ACK, "ok então" to Kind.ACK,
            "tamo junto" to Kind.THANKS, "tmj" to Kind.THANKS, "valeu mano" to Kind.THANKS, "vlw helio" to Kind.THANKS, "valeuuu" to Kind.THANKS, "é nóis" to Kind.THANKS,
            "flw" to Kind.BYE, "falou" to Kind.BYE, "fui nessa" to Kind.BYE, "vlw flw" to Kind.BYE,
            "salve" to Kind.HI, "fala helio" to Kind.HI, "e aí" to Kind.HI, "eae" to Kind.HI, "qual é a boa?" to Kind.HI,
            "beleza?" to Kind.HOW, "blz?" to Kind.HOW, "de boa?" to Kind.HOW, "tudo tranquilo?" to Kind.HOW, "e aí, beleza?" to Kind.HOW, "como cê tá?" to Kind.HOW,
            "tô de boa" to Kind.USER_OK, "tudo de boa" to Kind.USER_OK, "tudo tranquilo por aqui" to Kind.USER_OK,
        ).forEach { (q, k) -> assertEquals("\"$q\"", k, SlangSkill.kind(norm(q))) }
    }

    @Test fun pedidoDeVerdadeNaoViraGiria() {
        listOf(
            "deixa o celular tranquilo à noite", "valeu, agora mostra a bateria", "fala a temperatura", "beleza, quem está no wifi?",
            "salve meus arquivos no drive", "tamo junto nessa de limpar o celular", "e aí, como está a bateria?", "show me the money", "tudo certo?", "",
        ).forEach { assertNull("\"$it\" virou gíria", SlangSkill.kind(norm(it))) }
    }

    @Test fun respostasComPersonalidade() {
        assertTrue(SlangSkill.replies(Kind.THANKS).any { "Tamo junto" in it })
        assertTrue(SlangSkill.replies(Kind.ACK).any { it.startsWith("Blz") })
        assertTrue(SlangSkill.replies(Kind.ACK).any { it.startsWith("Tranquilo") })
        Kind.values().forEach { k ->
            // varia, mas sempre dentro da lista e sem quebrar com contador negativo
            (-3..10).forEach { assertTrue(SlangSkill.reply(k, it) in SlangSkill.replies(k)) }
        }
    }

    // o mesmo que Assistant.normalize: minúsculas e sem acento (mantém o "?")
    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
}
