package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.CoreLogic.Mark
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Enumerated
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Boolean
import org.bouncycastle.asn1.DEROctetString
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.DERTaggedObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CoreLogicTest {
    private val today = LocalDate.of(2026, 11, 30)
    private val goodChip = CoreLogic.Attest(bootState = 0, locked = true, level = 1, osPatch = 202611)
    private fun facts(threats: List<Threat> = emptyList(), d: CoreLogic.Device = CoreLogic.Device(securityPatch = "2026-11-01", attest = goodChip)) =
        CoreLogic.Facts(threats, d, "1.21.0")

    @Test fun nucleoInteiro() {
        val r = CoreLogic.report(facts(), today, 1L)
        assertEquals(Mark.OK, r.mark)
        assertTrue(r.items.any { it.area == "Chip" && "Bootloader travado" in it.text })
        assertTrue(r.items.any { "novembro de 2026" in it.text })
        assertTrue(CoreLogic.speak(r).startsWith("✅ Núcleo inteiro"))
    }

    @Test fun atencaoEGrave() {
        // patch velho e depuração USB: atenção
        val warn = CoreLogic.report(facts(d = CoreLogic.Device(securityPatch = "2026-01-01", adb = true, attest = goodChip)), today, 1L)
        assertEquals(Mark.WARN, warn.mark)
        assertTrue(warn.items.any { "há 10 meses" in it.text })
        assertTrue(CoreLogic.speak(warn).startsWith("⚠️ Núcleo inteiro, com 2 ponto(s)"))
        // bootloader aberto e root: grave, e a fala diz que trancou
        val bad = CoreLogic.report(facts(d = CoreLogic.Device(rootSigns = listOf("Magisk"), attest = goodChip.copy(locked = false, bootState = 2))), today, 1L)
        assertEquals(Mark.BAD, bad.mark)
        assertEquals(3, bad.items.count { it.mark == Mark.BAD })
        assertTrue(CoreLogic.speak(bad).let { it.startsWith("🚨 Núcleo mexido") && "Tranquei" in it })
        // ameaça do próprio app (gancho) também é grave; a de acessibilidade não entra aqui
        val hook = Threat(ThreatKind.HOOK, "Gancho no Hélio", "Frida rodando junto.")
        val screen = Threat(ThreatKind.SCREEN_READER, "App lendo a tela", "x")
        assertEquals(Mark.BAD, CoreLogic.report(facts(listOf(hook)), today, 1L).mark)
        assertEquals(Mark.OK, CoreLogic.report(facts(listOf(screen)), today, 1L).mark)
        // sem atestação: só informação; atestação de software: atenção
        assertEquals(Mark.OK, CoreLogic.report(facts(d = CoreLogic.Device(securityPatch = "2026-11-01", attestError = "sem suporte")), today, 1L).mark)
        assertEquals(Mark.WARN, CoreLogic.report(facts(d = CoreLogic.Device(securityPatch = "2026-11-01", attest = goodChip.copy(level = 0))), today, 1L).mark)
    }

    @Test fun leAAtestacaoDoChip() {
        fun seq(vararg x: org.bouncycastle.asn1.ASN1Encodable) = DERSequence(ASN1EncodableVector().apply { x.forEach { add(it) } })
        val rot = seq(DEROctetString(ByteArray(32)), ASN1Boolean.TRUE, ASN1Enumerated(0), DEROctetString(ByteArray(32)))
        val hw = seq(DERTaggedObject(true, 704, rot), DERTaggedObject(true, 706, ASN1Integer(202611)))
        val desc = seq(ASN1Integer(4), ASN1Enumerated(2), ASN1Integer(41), ASN1Enumerated(2), DEROctetString("nonce".toByteArray()), DEROctetString(ByteArray(0)), seq(), hw)
        assertEquals(CoreLogic.Attest(0, true, 2, 202611), CoreLogic.parseAttestation(desc.encoded))
        // como vem do getExtensionValue (embrulhada num OCTET STRING)
        assertEquals(CoreLogic.Attest(0, true, 2, 202611), CoreLogic.parseAttestation(DEROctetString(desc.encoded).encoded))
        // bootloader aberto
        val open = seq(DEROctetString(ByteArray(32)), ASN1Boolean.FALSE, ASN1Enumerated(2))
        val d2 = seq(ASN1Integer(3), ASN1Enumerated(1), ASN1Integer(4), ASN1Enumerated(1), DEROctetString(ByteArray(1)), DEROctetString(ByteArray(0)), seq(), seq(DERTaggedObject(true, 704, open)))
        assertEquals(CoreLogic.Attest(2, false, 1, null), CoreLogic.parseAttestation(d2.encoded))
        assertNull(CoreLogic.parseAttestation(byteArrayOf(1, 2, 3)))
    }

    @Test fun patch() {
        assertEquals(10L, CoreLogic.patchMonths("2026-01-01", today))
        assertEquals("março de 2026", CoreLogic.patchName("2026-03-01"))
        assertNull(CoreLogic.patchMonths("lixo", today))
    }
}
