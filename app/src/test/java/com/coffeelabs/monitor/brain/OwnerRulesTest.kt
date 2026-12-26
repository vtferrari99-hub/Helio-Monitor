package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.web.DriveClient
import com.coffeelabs.monitor.web.GoogleAccount
import com.coffeelabs.monitor.web.NetGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OwnerRulesTest {
    private fun id(sub: String = "100000000000000000001", email: String = "vitoria.exemplo@gmail.com", ok: Boolean = true) = OwnerRules.Identity(sub, email, ok)
    private fun google(code: Int, body: String) = DriveClient.Http { method, url, _, _ ->
        // o login também passa pelo portão de internet, com o conector dele
        NetGate.check(NetGate.Conn.GOOGLE, url, hasToken = true, offline = false, on = true)?.let { error("o portão barraria: $it") }
        assertEquals("GET", method)
        DriveClient.Resp(code, body.toByteArray())
    }

    @Test fun primeiroLoginViraDono() {
        val v = OwnerRules.judge(null, id(), 1000L) as OwnerRules.Verdict.First
        assertEquals("vitoria.exemplo@gmail.com", v.owner.email)
        assertEquals(1000L, v.owner.since)
        // o número da conta não é guardado, só o resumo dele
        assertFalse("100000000000000000001" in v.owner.subHash)
        assertEquals(64, v.owner.subHash.length)
    }
    @Test fun mesmoDonoEOutraConta() {
        val owner = (OwnerRules.judge(null, id(), 1L) as OwnerRules.Verdict.First).owner
        assertTrue(OwnerRules.judge(owner, id(), 2L) is OwnerRules.Verdict.Same)
        // o e-mail pode até mudar no Google: quem manda é o número da conta
        assertTrue(OwnerRules.judge(owner, id(email = "novo.endereco@gmail.com"), 2L) is OwnerRules.Verdict.Same)
        val other = OwnerRules.judge(owner, id(sub = "999999999999999999999", email = "intruso@gmail.com"), 2L) as OwnerRules.Verdict.Other
        assertEquals("vi***@gmail.com", other.ownerMasked)
        // mesmo e-mail escrito igual, mas outra conta: não entra
        assertTrue(OwnerRules.judge(owner, id(sub = "999999999999999999999"), 2L) is OwnerRules.Verdict.Other)
    }
    @Test fun emailNaoConfirmadoNaoViraDono() {
        assertTrue(OwnerRules.judge(null, id(ok = false), 1L) is OwnerRules.Verdict.Unverified)
    }
    @Test fun mascara() {
        assertEquals("vi***@gmail.com", OwnerRules.mask("vitoria.exemplo@gmail.com"))
        assertEquals("a***@x.com", OwnerRules.mask("a@x.com"))
        assertEquals("***", OwnerRules.mask("sem-arroba"))
    }
    @Test fun leRespostaDoGoogle() {
        val a = OwnerRules.parseUserInfo("""{"sub":"100000000000000000001","email":"Vitoria.Exemplo@Gmail.com","email_verified":true,"picture":"x"}""")!!
        assertEquals("vitoria.exemplo@gmail.com", a.email); assertTrue(a.verified)
        assertTrue(OwnerRules.parseUserInfo("""{"sub":"100000000000000000001","email":"a@b.com","email_verified":"true"}""")!!.verified)
        assertFalse(OwnerRules.parseUserInfo("""{"sub":"100000000000000000001","email":"a@b.com"}""")!!.verified)
        // resposta estranha nunca vira dono
        for (bad in listOf("", "não é json", "{}", """{"email":"a@b.com","email_verified":true}""", """{"sub":"100000000000000000001"}""",
            """{"sub":"1","email":"a@b.com"}""", """{"sub":"100000000000000000001","email":"sem arroba"}""", """{"sub":"11024849 5921238986420<script>","email":"a@b.com"}""")) {
            assertNull("aceitou: $bad", OwnerRules.parseUserInfo(bad))
        }
    }
    @Test fun perguntaAoGoogle() {
        val me = GoogleAccount.userInfo(google(200, """{"sub":"100000000000000000001","email":"vitoria.exemplo@gmail.com","email_verified":true}"""))
        assertEquals("vitoria.exemplo@gmail.com", me.email)
        try { GoogleAccount.userInfo(google(401, "{}")); fail() } catch (e: DriveClient.DriveError) { assertTrue("autorização" in e.message!!) }
        try { GoogleAccount.userInfo(google(200, "{}")); fail() } catch (e: DriveClient.DriveError) { }
        // o login pede o mínimo ao Google
        assertEquals(listOf("openid", "email"), GoogleAccount.LOGIN_SCOPES)
    }
    @Test fun backupSoNoDriveDoDono() {
        val owner = (OwnerRules.judge(null, id(), 1L) as OwnerRules.Verdict.First).owner
        assertTrue(OwnerRules.driveMatches(owner, "Vitoria.Exemplo@gmail.com "))
        assertFalse(OwnerRules.driveMatches(owner, "outra.pessoa@gmail.com"))
        // sem dono, ou quando o Drive não diz o e-mail, não há o que barrar
        assertTrue(OwnerRules.driveMatches(null, "qualquer@gmail.com"))
        assertTrue(OwnerRules.driveMatches(owner, null))
        val drive = DriveClient.Http { _, url, _, _ ->
            NetGate.check(NetGate.Conn.DRIVE, url, hasToken = true, offline = false, on = true)?.let { error("o portão barraria: $it") }
            DriveClient.Resp(200, """{"user":{"emailAddress":"Vitoria.Exemplo@gmail.com"}}""".toByteArray())
        }
        assertEquals("vitoria.exemplo@gmail.com", GoogleAccount.driveEmail(drive))
        assertNull(GoogleAccount.driveEmail(DriveClient.Http { _, _, _, _ -> DriveClient.Resp(200, """{"user":{}}""".toByteArray()) }))
    }
}
