package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.43.0: conferência de arquivo OpenAPI/Swagger enviado pelo chat. */
class OpenApiCheckTest {

    private val good = """
        openapi: 3.0.3
        info:
          title: ACME
          version: "1.0"
        servers:
          - url: https://api.acme.com.br/v1
        security:
          - bearerAuth: []
        components:
          securitySchemes:
            bearerAuth:
              type: http
              scheme: bearer
        paths:
          /health:
            get:
              security: []
              responses:
                "200": {description: ok}
          /accounts:
            get:
              responses:
                "200": {description: ok}
                "401": {description: sem chave}
                "429": {description: calma}
          /pix:
            post:
              parameters:
                - name: Idempotency-Key
                  in: header
                  required: true
                  schema: {type: string}
              responses:
                "201": {description: criado}
    """.trimIndent()

    private fun text(r: DocCheck.Report) = r.findings.joinToString("\n") { it.text }

    @Test fun apiBemDescrita() {
        val r = OpenApiCheck.analyze("acme-openapi.yaml", good, good.length.toLong())!!
        assertEquals("OpenAPI 3.0.3", r.openApi)
        assertEquals(3, r.endpoints)
        assertTrue(r.isApiDoc)
        assertEquals(listOf("api.acme.com.br"), r.hosts)
        assertFalse(r.findings.any { it.level == Level.BAD || it.level == Level.WARN })
        val t = text(r)
        assertTrue(t, t.contains("Os servidores usam HTTPS"))
        assertTrue(t, t.contains("Todas as operações pedem chave"))
        assertTrue(t, t.contains("idempotência (não cobra em dobro)"))
        assertTrue(t, t.contains("3 operações (2 leituras, 1 que mudam dados)"))
    }

    @Test fun apiComFalhas() {
        val bad = """
            {"swagger": "2.0", "info": {"title": "Loja", "version": "2"},
             "host": "api.loja.com.br", "schemes": ["http"], "basePath": "/v2",
             "securityDefinitions": {"chave": {"type": "apiKey", "in": "query", "name": "api_key"}},
             "paths": {
               "/clientes": {"get": {"security": [{"chave": []}], "parameters": [{"name": "cpf", "in": "query", "type": "string", "example": "529.982.247-25"}]}},
               "/pedidos": {"post": {"parameters": []}, "delete": {"security": []}},
               "/config": {"get": {}}
             },
             "x-contato": "ana.souza@loja.com.br",
             "x-teste": {"aws": "${"AKIA"}2E0A8F3B244C9986"}
            }
        """.trimIndent()
        val r = OpenApiCheck.analyze("loja.json", bad, 900)!!
        assertEquals("Swagger 2.0", r.openApi)
        assertEquals(Level.BAD, r.level)
        val t = text(r)
        assertTrue(t, t.contains("Servidor sem HTTPS (api.loja.com.br)"))
        assertTrue(t, t.contains("2 operação(ões) que mudam dados sem chave: POST /pedidos, DELETE /pedidos"))
        assertTrue(t, t.contains("1 leitura(s) sem chave: GET /config"))
        assertTrue(t, t.contains("vai na URL (?api_key=…)"))
        assertTrue(t, t.contains("Dado sensível no endereço: GET /clientes (cpf)"))
        assertTrue(t, t.contains("uma chave de acesso da AWS"))
        assertTrue(t, t.contains("1 CPF(s) válido(s)"))
        assertTrue(t, t.contains("@loja.com.br"))
        assertTrue(t, t.contains("Não descreve limite de requisições"))
        // o mais grave vem primeiro
        assertEquals(Level.BAD, r.findings.first().level)
    }

    @Test fun semAutenticacaoEPlaceholders() {
        val none = """
            openapi: 3.1.0
            info: {title: Aberta, version: "1"}
            servers: [{url: "http://localhost:8080"}]
            paths:
              /itens:
                get: {}
                put: {}
            webhooks:
              pagamento:
                post: {}
            x-exemplo:
              apiKey: "SUA_CHAVE_AQUI_xxxxxxxxxxxxxxxxxxxxxxxx"
              email: dev@example.com
              cpf: 111.111.111-11
        """.trimIndent()
        val r = OpenApiCheck.analyze("aberta.yml", none, 300)!!
        val t = text(r)
        assertTrue(t, t.contains("Nenhuma forma de autenticação descrita") && t.contains("inclusive 1 operação(ões) que mudam dados"))
        assertEquals(Level.BAD, r.level)
        assertFalse(t, t.contains("Servidor sem HTTPS")) // localhost é teste, não falha
        assertTrue(t, t.contains("rede interna ou de teste (localhost)"))
        assertTrue(t, t.contains("1 webhook(s)/callback(s) sem dizer como validar"))
        assertFalse(t, t.contains("parece de verdade")) // placeholder
        assertFalse(t, t.contains("CPF(s) válido(s)")) // 111.111.111-11 não é válido
        assertFalse(t, t.contains("@example.com"))
    }

    @Test fun cartaoNoArquivo() {
        val y = "openapi: 3.0.0\ninfo: {title: P, version: \"1\"}\npaths: {}\nx-ex:\n  a: \"4532 0151 1283 0366\"\n  b: \"4111111111111111\"\n"
        val t = OpenApiCheck.analyze("p.yaml", y, 100)!!.findings.joinToString("\n") { it.text }
        assertTrue(t, t.contains("1 número(s) de cartão válido(s) (Visa)"))
        val onlyTest = OpenApiCheck.analyze("p.yaml", y.replace("4532 0151 1283 0366", "5555555555554444"), 100)!!.findings.joinToString("\n") { it.text }
        assertTrue(onlyTest, onlyTest.contains("cartões de teste públicos"))
        val doc = DocCheck.analyze("a.txt", "Cliente: 5529 0014 0123 4561", 30).findings.map { it.text }
        assertTrue(doc.toString(), doc.any { "cartão válido(s) (Mastercard)" in it })
    }

    @Test fun naoEOpenApi() {
        assertNull(OpenApiCheck.analyze("dados.json", """{"nome": "Ana", "idade": 30}""", 30))
        assertNull(OpenApiCheck.analyze("config.yaml", "porta: 8080\nnome: teste", 20))
        assertNull(OpenApiCheck.analyze("quebrado.json", "{ isso não é json", 20))
        assertNotNull(OpenApiCheck.analyze("min.yaml", "swagger: \"2.0\"\ninfo: {title: X, version: \"1\"}\npaths: {}", 50))
    }

    @Test fun nomeDoArquivo() {
        assertTrue(OpenApiCheck.isSpecName("acme-openapi.yaml", null))
        assertTrue(OpenApiCheck.isSpecName("API.YML", "application/octet-stream"))
        assertTrue(OpenApiCheck.isSpecName("x", "application/json"))
        assertTrue(OpenApiCheck.isSpecName("x", "text/yaml"))
        assertTrue(OpenApiCheck.isSpecName("x", "application/vnd.oai.openapi+json"))
        assertFalse(OpenApiCheck.isSpecName("notas.txt", "text/plain"))
        assertFalse(OpenApiCheck.isSpecName("manual.html", "text/html"))
    }
}
