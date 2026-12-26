package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.web.DriveClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Drive de mentira: guarda os arquivos na memória e confere o que o Hélio manda. */
class FakeDrive : DriveClient.Http {
    class F(val id: String, val name: String, val created: String, val data: ByteArray)
    val files = ArrayList<F>()
    val calls = ArrayList<String>()
    var failWith: Int? = null
    private var n = 0

    override fun call(method: String, url: String, contentType: String?, body: ByteArray?): DriveClient.Resp {
        calls += "$method $url"
        // tudo o que sai tem de passar pelo portão de internet com o conector do Drive
        com.coffeelabs.monitor.web.NetGate.check(com.coffeelabs.monitor.web.NetGate.Conn.DRIVE, url, hasToken = true, offline = false, on = true)?.let { error("o portão barraria: $it") }
        failWith?.let { return DriveClient.Resp(it, """{"error":{"message":"falha de teste"}}""".toByteArray()) }
        val path = url.substringAfter("googleapis.com").substringBefore('?')
        return when {
            method == "GET" && path == "/drive/v3/files" -> {
                check("spaces=appDataFolder" in url) { "tem de listar só a pasta do Hélio" }
                val a = JSONArray()
                files.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("createdTime", it.created).put("size", it.data.size.toString())) }
                DriveClient.Resp(200, JSONObject().put("files", a).toString().toByteArray())
            }
            method == "POST" && path == "/upload/drive/v3/files" -> {
                val boundary = contentType!!.substringAfter("boundary=")
                val raw = String(body!!, Charsets.ISO_8859_1)
                val parts = raw.split("--$boundary")
                val meta = JSONObject(parts[1].substringAfter("\r\n\r\n").trim())
                check(meta.getJSONArray("parents").getString(0) == "appDataFolder") { "tem de gravar na pasta do Hélio" }
                val data = parts[2].substringAfter("\r\n\r\n").removeSuffix("\r\n").toByteArray(Charsets.ISO_8859_1)
                n++
                val f = F("fileId_%08d".format(n), meta.getString("name"), "2026-11-20T10:%02d:00.000Z".format(n), data)
                files += f
                DriveClient.Resp(200, JSONObject().put("id", f.id).put("name", f.name).put("createdTime", f.created).put("size", data.size.toString()).toString().toByteArray())
            }
            method == "GET" && path.startsWith("/drive/v3/files/") -> {
                check("alt=media" in url)
                files.firstOrNull { it.id == path.substringAfterLast('/') }?.let { DriveClient.Resp(200, it.data) } ?: DriveClient.Resp(404, ByteArray(0))
            }
            method == "DELETE" && path.startsWith("/drive/v3/files/") -> {
                if (files.removeAll { it.id == path.substringAfterLast('/') }) DriveClient.Resp(204, ByteArray(0)) else DriveClient.Resp(404, ByteArray(0))
            }
            else -> error("chamada inesperada: $method $url")
        }
    }
}

class BackupTest {
    private val pass = "cafe-com-leite-42".toCharArray()
    // poucas voltas só para o teste ser rápido (no app são 310 mil)
    private val iter = 100_000
    private val salt = BackupCrypto.newSalt()
    private val key = BackupCrypto.deriveKey(pass, salt, iter)

    private fun book(vararg facts: String): ChatBook {
        var b = ChatBook.fresh().open("casa")
        facts.forEach { b = b.remember(it).first!! }
        return b.say(true, "qual a câmera da garagem?", 1L).say(false, "É a c1.", 2L)
    }

    // ---------- cifra ----------
    @Test fun fechaEAbre() {
        val data = BackupCrypto.seal("olá, memória", key, salt, iter)
        assertEquals("olá, memória", BackupCrypto.open(data, key))
        assertEquals("olá, memória", BackupCrypto.openWithPass(data, pass).first)
    }
    @Test fun nadaLegivelNoArquivo() {
        val json = book("o portão da garagem fecha às 22h").toJson()
        val raw = String(BackupCrypto.seal(json, key, salt, iter), Charsets.ISO_8859_1)
        listOf("garagem", "rooms", "casa", "22h").forEach { assertFalse("vazou \"$it\"", it in raw) }
    }
    @Test fun senhaErradaNaoAbre() {
        val data = BackupCrypto.seal("segredo", key, salt, iter)
        try { BackupCrypto.openWithPass(data, "outra-senha-qualquer".toCharArray()); fail("abriu com a senha errada") } catch (e: BackupCrypto.BadBackup) { }
    }
    @Test fun arquivoAlteradoNaoAbre() {
        val data = BackupCrypto.seal("segredo", key, salt, iter)
        for (i in listOf(3, 9, 14, 30, data.size - 1)) {
            val bad = data.clone().also { it[i] = (it[i] + 1).toByte() }
            try { BackupCrypto.open(bad, key); fail("abriu com o byte $i alterado") } catch (e: BackupCrypto.BadBackup) { }
        }
        try { BackupCrypto.open("qualquer coisa que não é backup do hélio, com tamanho".toByteArray(), key); fail("aceitou lixo") } catch (e: BackupCrypto.BadBackup) { }
        try { BackupCrypto.open(ByteArray(5), key); fail("aceitou arquivo curto") } catch (e: BackupCrypto.BadBackup) { }
    }
    @Test fun cadaCopiaSaiDiferente() {
        assertFalse(BackupCrypto.seal("igual", key, salt, iter).contentEquals(BackupCrypto.seal("igual", key, salt, iter)))
    }
    @Test fun regrasDaSenha() {
        assertNotNull(BackupCrypto.passProblem("curta1"))
        assertNotNull(BackupCrypto.passProblem("12345678901234"))
        assertNotNull(BackupCrypto.passProblem("aaaaaaaaaaaaaa"))
        // 1.3.2: frase de palavras comuns e as senhas do relatório não passam; senha sorteada ou aleatória longa passa
        for (fraca in listOf("cafe-com-leite-42", "abcdef123456", "senha1234567", "qwertyuiop12")) assertNotNull(fraca, BackupCrypto.passProblem(fraca))
        assertNull(BackupCrypto.passProblem("Xk9#mP2\$qL7!vR4&"))
        assertNull(BackupCrypto.passProblem("orbit pencil glory faint kitchen", setOf("orbit", "pencil", "glory", "faint", "kitchen") + (1..2043).map { "w$it" }))
        // OWASP: 600 mil voltas nas cópias novas; as de antes (310 mil) continuam abrindo
        assertEquals(600_000, BackupCrypto.ITERATIONS)
        assertEquals(310_000, BackupCrypto.LEGACY_ITERATIONS)
    }

    // ---------- plano ----------
    @Test fun chatsVaziosNaoSobem() {
        val d = FakeDrive()
        assertTrue(BackupPlan.run(DriveClient(d), ChatBook.fresh(), key, salt, null, 1L, iter) is BackupPlan.Outcome.Empty)
        assertTrue(d.calls.isEmpty())
    }
    @Test fun enviaERestaura() {
        val d = FakeDrive()
        val original = book("a câmera da garagem é a c1", "o roteador é o Deco")
        val out = BackupPlan.run(DriveClient(d), original, key, salt, null, 1700000000000L, iter) as BackupPlan.Outcome.Sent
        assertEquals(1, d.files.size)
        assertTrue(d.files[0].name.startsWith("helio-chats-"))
        val back = BackupPlan.restore(DriveClient(d), pass)
        assertEquals(original.rooms.first { it.id == "casa" }.facts, back.book.rooms.first { it.id == "casa" }.facts)
        assertEquals(original.rooms.first { it.id == "casa" }.log, back.book.rooms.first { it.id == "casa" }.log)
        assertTrue(back.key.contentEquals(key))
        assertEquals(iter, back.iterations)
        // logo depois de restaurar não precisa enviar de novo
        assertEquals(out.digest, back.digest)
    }
    @Test fun semMudancaNaoEnviaDeNovo() {
        val d = FakeDrive()
        val b = book("uma coisa para lembrar")
        val first = BackupPlan.run(DriveClient(d), b, key, salt, null, 1L, iter) as BackupPlan.Outcome.Sent
        val n = d.calls.size
        assertTrue(BackupPlan.run(DriveClient(d), b, key, salt, first.digest, 2L, iter) is BackupPlan.Outcome.Same)
        assertEquals(n, d.calls.size)
    }
    @Test fun ficamSoAsTresUltimas() {
        val d = FakeDrive()
        var last: String? = null
        for (i in 1..6) {
            val o = BackupPlan.run(DriveClient(d), book("lembrança número $i do teste"), key, salt, last, i.toLong(), iter) as BackupPlan.Outcome.Sent
            last = o.digest
            assertEquals(minOf(i, 3), o.kept)
        }
        assertEquals(3, d.files.size)
        assertEquals(listOf("fileId_00000004", "fileId_00000005", "fileId_00000006"), d.files.map { it.id })
        assertTrue("lembrança número 6 do teste" in BackupPlan.restore(DriveClient(d), pass).book.rooms.first { it.id == "casa" }.facts)
    }
    @Test fun envioQueFalhaNaoApagaNada() {
        val d = FakeDrive()
        BackupPlan.run(DriveClient(d), book("primeira lembrança boa"), key, salt, null, 1L, iter)
        d.failWith = 500
        try { BackupPlan.run(DriveClient(d), book("segunda lembrança"), key, salt, null, 2L, iter); fail("devia falhar") } catch (e: DriveClient.DriveError) { assertEquals(500, e.code) }
        d.failWith = null
        assertEquals(1, d.files.size)
        assertTrue("primeira lembrança boa" in BackupPlan.restore(DriveClient(d), pass).book.rooms.first { it.id == "casa" }.facts)
    }
    @Test fun errosViramFraseSimples() {
        val d = FakeDrive().apply { failWith = 401 }
        try { DriveClient(d).list(); fail() } catch (e: DriveClient.DriveError) { assertTrue("autorização" in e.message!!) }
    }
    @Test fun restaurarSemCopia() {
        try { BackupPlan.restore(DriveClient(FakeDrive()), pass); fail() } catch (e: BackupCrypto.BadBackup) { }
    }
    @Test fun arquivoDeOutroAppNaPastaEIgnorado() {
        val d = FakeDrive()
        d.files += FakeDrive.F("fileId_estranho1", "outro.txt", "2027-01-01T00:00:00.000Z", "x".toByteArray())
        assertTrue(DriveClient(d).list().isEmpty())
    }
}
