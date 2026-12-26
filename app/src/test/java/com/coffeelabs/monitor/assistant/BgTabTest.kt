package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BgTabTest {
    @Test fun pedidos() {
        listOf("segundo plano", "abrir segundo plano", "abrir a aba segundo plano", "helio mostra o segundo plano", "aba de segundo plano").forEach { assertEquals(it, false, BgTab.ask(it)) }
        listOf("teste de portas", "testar portas do celular", "fazer teste de portas", "portas abertas no celular", "testa as portas").forEach { assertEquals(it, true, BgTab.ask(it)) }
        // os da vigia de internet e do firewall continuam com eles
        listOf("apps em segundo plano", "quem gasta internet em segundo plano", "bloquear instagram em segundo plano", "portas do spotify", "radar em segundo plano").forEach { assertNull(it, BgTab.ask(it)) }
    }
}
