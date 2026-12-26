package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniYamlTest {
    @Test fun basico() {
        val y = MiniYaml.parse("""
            a: 1
            b: "dois # não é comentário"
            c: 'it''s'   # comentário
            lista:
              - x
              - y: 1
                z: 2
              -
                w: 3
            mesmo_recuo:
            - um
            - dois
            flow: [a, "b, c", {d: e}]
            mapa: {k: v, n: [1, 2]}
            vazio:
            bloco: |
              linha 1
              linha 2
            dobrado: >-
              uma
              frase
            url: https://api.x.com/v1
            "/caminho/{id}": ok
            texto longo: continua
              na linha de baixo
        """.trimIndent()) as Map<*, *>
        assertEquals("1", y["a"])
        assertEquals("dois # não é comentário", y["b"])
        assertEquals("it's", y["c"])
        assertEquals(listOf("x", mapOf("y" to "1", "z" to "2"), mapOf("w" to "3")), y["lista"])
        assertEquals(listOf("um", "dois"), y["mesmo_recuo"])
        assertEquals(listOf("a", "b, c", mapOf("d" to "e")), y["flow"])
        assertEquals(mapOf("k" to "v", "n" to listOf("1", "2")), y["mapa"])
        assertTrue(y.containsKey("vazio")); assertNull(y["vazio"])
        assertEquals("linha 1\nlinha 2\n", y["bloco"])
        assertEquals("uma frase", y["dobrado"])
        assertEquals("https://api.x.com/v1", y["url"])
        assertEquals("ok", y["/caminho/{id}"])
        assertEquals("continua na linha de baixo", y["texto longo"])
    }

    @Test fun recusaOQueNaoLe() {
        assertTrue(runCatching { MiniYaml.parse("a: &ancora 1\nb: *ancora") }.isSuccess) // âncora no meio do valor vira texto
        assertTrue(runCatching { MiniYaml.parse("&x\na: 1") }.isFailure)
        assertNull(MiniYaml.parse("# só comentário\n---\n"))
    }
}
