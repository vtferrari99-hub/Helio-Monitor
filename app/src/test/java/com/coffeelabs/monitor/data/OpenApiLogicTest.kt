package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 1.37.0: APIs das empresas pelo arquivo OpenAPI. */
class OpenApiLogicTest {

    private val yaml = """
        openapi: 3.0.3
        info:
          title: ACME Pagamentos
          version: "1.4"
          description: |
            API de pagamentos.
            Uso interno: não divulgar.
        servers:
          - url: https://{env}.acme.com.br/v1   # produção
            variables:
              env:
                default: api
        components:
          securitySchemes:
            chave:
              type: apiKey
              in: header
              name: X-API-Key
          parameters:
            Conta:
              name: conta
              in: path
              required: true
              schema: { type: string, example: "123" }
        security:
          - chave: []
        paths:
          /health:
            get:
              summary: Saúde
          /contas/{conta}/saldo:
            parameters:
              - ${'$'}ref: '#/components/parameters/Conta'
            get:
              operationId: saldo
              summary: "Saldo da conta: atual"
          /pedidos:
            get:
              parameters:
                - name: status
                  in: query
                  required: true
                  schema:
                    type: string
                    enum: [aberto, pago]
                - name: pagina
                  in: query
                  schema: {type: integer}
            post:
              summary: Cria pedido
          /pedidos/{id}:
            get:
              parameters:
                - name: id
                  in: path
                  required: true
            delete:
              summary: Apaga
          /sessao/logout:
            get:
              summary: Sai
          /pix/transferir:
            get: {summary: x}
    """.trimIndent()

    @Test fun leOArquivoYaml() {
        val d = OpenApiLogic.parse(yaml)
        assertEquals("ACME Pagamentos", d.title)
        assertEquals("1.4", d.version)
        assertEquals("https://api.acme.com.br/v1", d.base)
        assertEquals("api.acme.com.br", d.host)
        assertEquals(OpenApiLogic.AuthType.API_KEY_HEADER, d.auth.type)
        assertEquals("X-API-Key", d.auth.name)
        assertEquals(listOf("/health", "/pedidos", "/contas/123/saldo"), d.endpoints.map { it.path })
        assertEquals(listOf("status" to "aberto"), d.endpoints.first { it.path == "/pedidos" }.query)
        assertEquals("Saldo da conta: atual", d.endpoints.last().summary)
        assertEquals(2, d.changes) // POST e DELETE: nunca chamados
        assertEquals(3, d.skipped) // /pedidos/{id} sem exemplo, /sessao/logout e /pix/transferir com cara de ação
        assertEquals("/health", d.health)
        assertEquals("https://api.acme.com.br/v1/pedidos?status=aberto", OpenApiLogic.url(d, d.endpoints[1]))
        assertEquals("segredo", OpenApiLogic.headers(d, "segredo")["X-API-Key"])
        assertEquals("application/json", OpenApiLogic.headers(d, null)["Accept"])
    }

    @Test fun leSwaggerEmJson() {
        val json = """{"swagger":"2.0","info":{"title":"Loja","version":"2"},"host":"api.loja.com","basePath":"/api","schemes":["http","https"],
            "securityDefinitions":{"b":{"type":"basic"}},"security":[{"b":[]}],
            "paths":{"/produtos":{"get":{"parameters":[{"name":"q","in":"query","required":false}]},"put":{}},"/status":{"get":{}}}}"""
        val d = OpenApiLogic.parse(json, empresa = "CoffeeLabs")
        assertEquals("CoffeeLabs", d.empresa)
        assertEquals("https://api.loja.com/api", d.base)
        assertEquals(OpenApiLogic.AuthType.BASIC, d.auth.type)
        assertEquals(listOf("/status", "/produtos"), d.endpoints.map { it.path })
        assertEquals(1, d.changes)
        assertTrue(OpenApiLogic.headers(d, "eu:minhasenha")["Authorization"]!!.startsWith("Basic "))
    }

    private fun erro(text: String): String = try { OpenApiLogic.parse(text); fail("devia recusar"); "" } catch (e: OpenApiLogic.SpecError) { e.message!! }

    @Test fun recusaOQueNaoServe() {
        assertTrue(erro("{\"nome\": 1}").contains("OpenAPI"))
        assertTrue(erro("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: http://api.x.com\npaths: {}").contains("HTTPS"))
        assertTrue(erro("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: https://192.168.0.10/api\npaths: {}").contains("público"))
        assertTrue(erro("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: https://api.x.com:8443\npaths: {}").contains("público"))
        assertTrue(erro("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: /v1\npaths: {}").contains("endereço completo"))
        assertTrue(erro("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: https://api.x.internal\npaths: {}").contains("público"))
    }

    @Test fun tiposDeAcesso() {
        fun auth(sec: String) = OpenApiLogic.parse("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: https://api.x.com\ncomponents:\n  securitySchemes:\n    s:\n$sec\nsecurity:\n  - s: []\npaths: {}").auth
        assertEquals(OpenApiLogic.AuthType.BEARER, auth("      type: http\n      scheme: bearer").type)
        assertEquals(OpenApiLogic.AuthType.API_KEY_QUERY, auth("      type: apiKey\n      in: query\n      name: k").type)
        assertEquals(OpenApiLogic.AuthType.UNSUPPORTED, auth("      type: oauth2").type)
        assertEquals(OpenApiLogic.AuthType.NONE, OpenApiLogic.parse("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: https://api.x.com\npaths: {}").auth.type)
        // chave em query vai no endereço só da leitura, pelo nome que a API pede
        val d = OpenApiLogic.parse("openapi: 3.0.0\ninfo: {title: x}\nservers:\n  - url: https://api.x.com\ncomponents:\n  securitySchemes:\n    s: {type: apiKey, in: query, name: token}\nsecurity:\n  - s: []\npaths:\n  /a:\n    get: {}")
        assertEquals("https://api.x.com/a?token=abc", OpenApiLogic.url(d, d.endpoints.single(), "abc"))
        assertFalse(OpenApiLogic.headers(d, "abc").values.contains("abc"))
    }

    @Test fun resumoEscondeDadoSensivel() {
        val p = OpenApiLogic.preview("""{"status":"ok","saldo":1520.5,"cpf":"123.456.789-00","accessToken":"abc","company":"ACME","contato":"joao@acme.com","fone":"11 98765-4321","itens":[1,2,3],"conta":{"id":1}}""")
        assertTrue(p.contains("status: ok"))
        assertTrue(p.contains("saldo: 1520.5"))
        assertTrue(p.contains("cpf: •••"))
        assertTrue(p.contains("accessToken: •••"))
        assertTrue(p.contains("company: ACME")) // "company" não é "pan"
        assertTrue(p.contains("contato: •••")) // e-mail pelo valor
        assertTrue(p.contains("fone: •••")) // telefone pelo valor
        assertTrue(p.contains("itens: lista com 3"))
        assertTrue(p.contains("conta: {1 campos}"))
        assertEquals(setOf("lista com 2 itens", "  nome: a", "  senha: •••"), OpenApiLogic.preview("""[{"nome":"a","senha":"x"},{"nome":"b"}]""").toSet())
        assertEquals(listOf("página HTML, não JSON"), OpenApiLogic.preview("<html>oi</html>"))
        assertEquals(listOf("(resposta vazia)"), OpenApiLogic.preview(""))
    }

    @Test fun sinal() {
        assertEquals(OpenApiLogic.Level.GREEN, OpenApiLogic.level(200, 120).first)
        assertEquals(OpenApiLogic.Level.YELLOW, OpenApiLogic.level(200, 4000).first)
        assertEquals(OpenApiLogic.Level.RED, OpenApiLogic.level(401, 50).first)
        assertEquals(OpenApiLogic.Level.RED, OpenApiLogic.level(503, 50).first)
        assertEquals(OpenApiLogic.Level.YELLOW, OpenApiLogic.level(404, 50).first)
        assertEquals(OpenApiLogic.Level.RED, OpenApiLogic.level(-1, 0).first)
    }

    @Test fun guardaEVoltaIgual() {
        val d = OpenApiLogic.parse(yaml, "ACME")
        assertEquals(listOf(d), OpenApiLogic.fromJson(OpenApiLogic.toJson(listOf(d))))
        assertTrue(OpenApiLogic.fromJson("lixo").isEmpty())
        assertTrue(OpenApiLogic.fromJson(null).isEmpty())
    }
}
