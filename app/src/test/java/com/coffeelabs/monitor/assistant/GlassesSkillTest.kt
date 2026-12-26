package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.GlassesLogic
import com.coffeelabs.monitor.data.GlassesProblem
import com.coffeelabs.monitor.data.GlassesResult
import com.coffeelabs.monitor.data.GlassesView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassesSkillTest {
    private val ready = GlassesView(on = true, metaAi = true, btAllowed = true, ready = true, registered = true, name = "Ray-Ban Meta", connected = true, battery = 80)
    private val bcb = "00020126580014br.gov.bcb.pix0136123e4567-e12b-12d1-a456-4266554400005204000053039865802BR5913Fulano de Tal6008BRASILIA62070503***63041D3D"

    private var quiet = false
    private var guard = false
    private var released = 0
    private var photoDelay = -1

    private fun access(
        v: GlassesView = ready,
        photo: GlassesResult<String> = GlassesResult.Ok("Óculos 2026-11-25 10h49m05s.jpg"),
        text: GlassesResult<String> = GlassesResult.Ok("Cardápio do dia"),
        qr: GlassesResult<String> = GlassesResult.Ok(bcb),
        imported: GlassesResult<Pair<Int, Int>> = GlassesResult.Ok(3 to 1),
    ) = GlassesAccess(
        view = { v },
        photo = { s -> photoDelay = s; photo },
        readText = { text },
        readQr = { qr },
        importMeta = { imported },
        check = { GlassesResult.Ok("Ray-Ban Meta") },
        release = { released++ },
        quiet = quiet, setQuiet = { quiet = it },
        guard = guard, setGuard = { guard = it },
    )

    @Test fun entendeOsPedidos() {
        val k = GlassesSkill.Kind.values().associateBy { it }
        fun kind(s: String) = GlassesSkill.ask(s)?.kind
        assertEquals(k[GlassesSkill.Kind.PHOTO], kind("tirar foto"))
        assertEquals(GlassesSkill.Kind.PHOTO, kind("Hélio, tire uma foto pelos óculos"))
        assertEquals(3, GlassesSkill.ask("foto em 3 segundos")!!.seconds)
        assertEquals(5, GlassesSkill.ask("tirar foto em cinco segundos pro cofre")!!.seconds)
        assertEquals(10, GlassesSkill.ask("foto em 30 segundos")!!.seconds) // no máximo 10 s
        assertEquals(GlassesSkill.Kind.READ, kind("ler isso"))
        assertEquals(GlassesSkill.Kind.READ, kind("Lê isso"))
        assertEquals(GlassesSkill.Kind.QR, kind("ler QR"))
        assertEquals(GlassesSkill.Kind.QR, kind("Ler o QR code"))
        assertEquals(GlassesSkill.Kind.IMPORT, kind("fotos do Meta AI pro cofre"))
        assertEquals(GlassesSkill.Kind.QUIET_ON, kind("modo silencioso nos óculos"))
        assertEquals(GlassesSkill.Kind.QUIET_OFF, kind("desligar modo silencioso nos óculos"))
        assertEquals(GlassesSkill.Kind.GUARD_ON, kind("modo guarda"))
        assertEquals(GlassesSkill.Kind.GUARD_OFF, kind("desligar modo guarda"))
        assertEquals(GlassesSkill.Kind.REGISTER, kind("registrar óculos"))
        assertEquals(GlassesSkill.Kind.RELEASE, kind("soltar óculos"))
        assertEquals(GlassesSkill.Kind.CONNECT, kind("conectar óculos"))
        assertEquals(GlassesSkill.Kind.BATTERY, kind("bateria dos óculos"))
        assertEquals(GlassesSkill.Kind.STATUS, kind("óculos conectados?"))
        assertEquals(GlassesSkill.Kind.HELP, kind("o que os óculos fazem?"))
        // não é dos óculos: guarda de rede, radar, arquivos, alertas
        for (s in listOf("foto", "fotos repetidas", "guarda", "status da guarda", "radar", "ler tag", "bateria", "meus alertas", "o que foi?", "qual o alerta?"))
            assertNull(s, GlassesSkill.ask(s))
    }

    @Test fun conectorDesligadoMandaParaAsApis() {
        val r = GlassesSkill.answer("tirar foto", access(v = ready.copy(on = false)))!!
        assertTrue("desligado" in r.text)
        assertEquals("abrir apis", r.actions.single().query)
        assertEquals(-1, photoDelay) // não tentou fotografar
    }

    @Test fun cadaPassoQueFaltaTemSeuBotao() {
        assertEquals(ChatAction.Kind.LINK, GlassesSkill.answer("ler qr", access(v = ready.copy(metaAi = false)))!!.actions.first().kind)
        val bt = GlassesSkill.answer("ler isso", access(v = ready.copy(btAllowed = false)))!!.actions.single()
        assertEquals(ChatAction.Kind.GLASSES, bt.kind)
        assertEquals("bt:ler isso", bt.query)
        val reg = GlassesSkill.answer("tirar foto", access(v = ready.copy(registered = false)))!!
        assertTrue("Modo desenvolvedor" in reg.text)
        assertEquals("register", reg.actions.first().query)
        val far = GlassesSkill.answer("tirar foto", access(v = ready.copy(connected = false)))!!
        assertTrue("não estão conectados" in far.text)
        val hot = GlassesSkill.answer("tirar foto", access(v = ready.copy(hot = true)))!!
        assertTrue("quentes" in hot.text)
    }

    @Test fun fotoVaiParaOCofre() {
        val r = GlassesSkill.answer("foto em 3 segundos", access())!!
        assertEquals(3, photoDelay)
        assertTrue("Cofre" in r.text && "sem localização" in r.text)
        assertEquals("abrir gavetas", r.actions.single().query)
    }

    @Test fun cameraSemPermissaoPedeEVoltaAoPedido() {
        val r = GlassesSkill.answer("tirar foto", access(photo = GlassesResult.Fail(GlassesProblem.CAMERA_PERMISSION)))!!
        val a = r.actions.single()
        assertEquals(ChatAction.Kind.GLASSES, a.kind)
        assertEquals("camera:tirar foto", a.query)
        assertTrue("LED" in r.text)
    }

    @Test fun lerTextoEAvisarGolpe() {
        assertTrue(GlassesSkill.answer("ler isso", access())!!.text.contains("Cardápio do dia"))
        val nada = GlassesSkill.answer("ler isso", access(text = GlassesResult.Fail(GlassesProblem.NOTHING_FOUND)))!!
        assertTrue("Não achei texto" in nada.text)
        val golpe = GlassesSkill.answer(
            "ler isso",
            access(text = GlassesResult.Ok("URGENTE: seu cartão foi bloqueado. Para desbloquear acesse bit.ly/banco-seguro e informe o código que chegou por SMS")),
        )!!
        assertTrue(golpe.text, golpe.text.startsWith("⚠️"))
    }

    @Test fun pixConferido() {
        val r = GlassesSkill.answer("ler qr", access())!!
        assertEquals("Pix", r.card!!.title)
        assertTrue("Fulano de Tal" in r.text)
        assertTrue(r.card!!.rows.toMap()["Conferência do QR"] == "ok")
        val fake = bcb.replace("5913Fulano de Tal", "5913Golpista ABCD")
        val bad = GlassesSkill.answer("ler qr", access(qr = GlassesResult.Ok(fake)))!!
        assertTrue(bad.text.startsWith("⛔"))
        assertEquals(Tone.BAD, bad.card!!.tone)
    }

    @Test fun qrDeLinkPassaPeloDefensor() {
        val ok = GlassesSkill.answer("ler qr", access(qr = GlassesResult.Ok("https://www.itau.com.br/")))!!
        assertTrue(ok.text, ok.text.startsWith("✓"))
        val bad = GlassesSkill.answer("ler qr", access(qr = GlassesResult.Ok("http://itau-seguranca-atualizar.xyz/login")))!!
        assertFalse(bad.text, bad.text.startsWith("✓"))
        val nada = GlassesSkill.answer("ler qr", access(qr = GlassesResult.Fail(GlassesProblem.NOTHING_FOUND)))!!
        assertTrue("Não achei QR" in nada.text)
    }

    @Test fun importaDoMetaAi() {
        val r = GlassesSkill.answer("fotos do meta ai pro cofre", access())!!
        assertTrue("Trouxe 3" in r.text && "originais continuam" in r.text)
        val none = GlassesSkill.answer("fotos do meta ai pro cofre", access(imported = GlassesResult.Ok(0 to 5)))!!
        assertTrue("Nada novo" in none.text)
        val noFiles = GlassesSkill.answer("fotos do meta ai pro cofre", access(imported = GlassesResult.Fail(GlassesProblem.NO_FILES)))!!
        assertEquals(ChatAction.Kind.STORAGE, noFiles.actions.first().kind)
    }

    @Test fun chavesESessao() {
        GlassesSkill.answer("modo silencioso nos óculos", access())
        assertTrue(quiet)
        GlassesSkill.answer("modo guarda", access())
        assertTrue(guard)
        GlassesSkill.answer("desligar modo guarda", access())
        assertFalse(guard)
        GlassesSkill.answer("soltar óculos", access())
        assertEquals(1, released)
        assertTrue(GlassesSkill.answer("conectar óculos", access())!!.text.contains("prontos"))
    }

    @Test fun estadoEBateria() {
        val s = GlassesSkill.answer("óculos conectados?", access())!!
        assertTrue(s.text.startsWith("Óculos prontos"))
        assertNotNull(s.card)
        assertTrue("80%" in GlassesSkill.answer("bateria dos óculos", access())!!.text)
        val off = GlassesSkill.answer("óculos conectados?", access(v = ready.copy(registered = false, connected = false)))!!
        assertTrue("registrar" in off.text)
        assertEquals("register", off.actions.first().query)
        // registrar já registrado
        assertTrue("já está registrado" in GlassesSkill.answer("registrar óculos", access())!!.text)
        assertTrue(GlassesLogic.META_AI_PKG.isNotEmpty())
    }
}
