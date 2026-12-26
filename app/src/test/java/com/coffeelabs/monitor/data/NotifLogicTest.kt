package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifLogicTest {
    private val t0 = 1_000_000_000_000L

    @Test fun achaCodigos() {
        assertEquals("482913", NotifLogic.codeIn("Banco", "Seu código de verificação é 482913. Não compartilhe."))
        assertEquals("123456", NotifLogic.codeIn("Google", "G-123456 is your Google verification code"))
        assertEquals("123456", NotifLogic.codeIn("WhatsApp", "Seu código do WhatsApp: 123-456"))
        assertEquals("9041", NotifLogic.codeIn("", "Use o token 9041 para confirmar"))
        assertEquals("2026", NotifLogic.codeIn("", "Código: 2026"))
    }

    @Test fun naoConfundeComConversaValorOuData() {
        assertNull(NotifLogic.codeIn("Maria", "Chego às 18:30, me espera"))
        assertNull(NotifLogic.codeIn("Banco", "Compra aprovada de R$ 1250,00 no cartão final 1234"))   // sem palavra de código
        assertNull(NotifLogic.codeIn("Loja", "Confirmação: pedido entregue em 22/11/2026"))
        assertNull(NotifLogic.codeIn("Banco", "Pix de R$ 5000 recebido. Confirme no app."))
        assertNull(NotifLogic.codeIn("Segurança", "Novo login na sua conta em 2026"))
        assertNull(NotifLogic.codeIn("João", "meu telefone é 11987654321, código de área 11"))
    }

    @Test fun codigoFicaSemAppESemTexto() {
        val b = NotifBook().posted("0|com.banco|1", "com.banco", "Meu Banco", "Meu Banco", "Seu código de acesso é 778812", t0)
        val n = b.items.single()
        assertEquals("778812", n.code)
        assertTrue(n.key.isEmpty() && n.pkg.isEmpty() && n.app.isEmpty() && n.title.isEmpty() && n.text.isEmpty())
        // nada no arquivo liga o código ao app
        assertFalse(b.toJson().contains("banco", ignoreCase = true))
        // o mesmo código chegando de novo não duplica
        assertEquals(1, b.posted("x", "com.banco", "Meu Banco", "", "código 778812", t0 + 1000).items.size)
    }

    @Test fun chegaAtualizaSaiApaga() {
        var b = NotifBook().posted("k1", "com.zap", "Zap", "Maria", "oi", t0)
        b = b.posted("k1", "com.zap", "Zap", "Maria", "oi", t0 + 5)            // repetida: nada muda
        b = b.posted("k1", "com.zap", "Zap", "Maria", "tudo bem?", t0 + 10)    // atualizou: mesma linha
        b = b.posted("k2", "com.mail", "Mail", "Fatura", "vence amanhã", t0 + 20)
        assertEquals(2, b.items.size)
        assertEquals("tudo bem?", b.items.first { it.key == "k1" }.text)
        b = b.gone("k1")
        assertFalse(b.items.first { it.key == "k1" }.active)
        assertTrue(b.items.first { it.key == "k2" }.active)
        // depois que saiu da barra, uma nova com a mesma chave é outra linha
        b = b.posted("k1", "com.zap", "Zap", "Maria", "cadê você", t0 + 30)
        assertEquals(3, b.items.size)
        val id = b.items.first { it.key == "k2" }.id
        b = b.removed(id)
        assertTrue(b.items.none { it.id == id })
        assertTrue(b.synced(emptySet()).items.none { it.active })
        assertTrue(b.cleared().items.isEmpty())
        assertEquals(b, b.posted("k9", "p", "App", " ", "", t0))                // vazia: ignora
    }

    @Test fun guardaSo24hELimite() {
        var b = NotifBook().posted("a", "p", "App", "velha", "x", t0)
        b = b.posted("b", "p", "App", "nova", "y", t0 + NotifLogic.KEEP_MS + 1)
        assertEquals(listOf("nova"), b.items.map { it.title })
        repeat(NotifLogic.MAX_ITEMS + 20) { b = b.posted("k$it", "p", "App", "t$it", "x", t0 + NotifLogic.KEEP_MS + 2 + it) }
        assertEquals(NotifLogic.MAX_ITEMS, b.items.size)
    }

    @Test fun gravaELeDeVolta() {
        var b = NotifBook().posted("k1", "com.zap", "Zap", "Maria \"oi\"", "linha1\nlinha2", t0)
        b = b.posted("k2", "p", "Banco", "", "código 554433", t0 + 1).gone("k1")
        val back = NotifBook.fromJson(b.toJson())
        assertEquals(b, back)
        assertEquals("2 nas últimas 24 h · 1 código", NotifLogic.summary(back))
        assertEquals("nenhuma nas últimas 24 h", NotifLogic.summary(NotifBook()))
        assertEquals("há 5 min", NotifLogic.age(t0, t0 + 5 * 60_000 + 3))
        assertEquals("agora", NotifLogic.age(t0, t0 + 20_000))
        assertEquals("há 3 h", NotifLogic.age(t0, t0 + 3 * 3600_000L + 5))
    }
}
