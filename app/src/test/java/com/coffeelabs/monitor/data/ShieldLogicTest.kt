package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldLogicTest {
    private val ok = IntegrityFacts(ShieldLogic.RELEASE_CERT_SHA256, release = true, debugger = false, debuggable = false, hooks = emptyList())
    private val spy = PowerApp("com.golpe.leitor", "Leitor", system = false, cert = "aa")
    private val talkback = PowerApp("com.google.android.marvin.talkback", "TalkBack", system = true, cert = "bb")
    private val self = "com.coffeelabs.monitor"

    @Test fun tudoLimpoNaoBarra() {
        val t = ShieldLogic.threats(self, listOf(talkback, PowerApp(self, "Hélio", false, "x")), emptyList(), emptySet(), ok)
        assertTrue(t.isEmpty()); assertNull(ShieldLogic.gateText(t))
    }

    @Test fun appQueLeATelaBarraAteVoceLiberar() {
        val t = ShieldLogic.threats(self, listOf(spy), emptyList(), emptySet(), ok)
        assertEquals(ThreatKind.SCREEN_READER, t.single().kind)
        assertTrue(ShieldLogic.gateText(t)!!.startsWith("Wallet em modo seguro: leitor pode ler a sua tela"))
        val key = t.single().allowKey!!
        assertTrue(ShieldLogic.threats(self, listOf(spy), emptyList(), setOf(key), ok).isEmpty())
        // o mesmo app com outra assinatura: pergunta de novo
        assertEquals(1, ShieldLogic.threats(self, listOf(spy.copy(cert = "cc")), emptyList(), setOf(key), ok).size)
    }

    @Test fun administradorTambem() {
        val t = ShieldLogic.threats(self, emptyList(), listOf(spy), emptySet(), ok)
        assertEquals(ThreatKind.ADMIN, t.single().kind)
        assertTrue(ShieldLogic.threats(self, emptyList(), listOf(spy.copy(system = true)), emptySet(), ok).isEmpty())
    }

    @Test fun helioQueNaoEOOficialNaoSeLibera() {
        val t = ShieldLogic.threats(self, emptyList(), emptyList(), emptySet(), ok.copy(certSha256 = "00ff"))
        assertEquals(ThreatKind.SIGNATURE, t.single().kind); assertNull(t.single().allowKey)
        // versão de desenvolvimento: assinatura e "debuggable" não contam
        assertTrue(ShieldLogic.threats(self, emptyList(), emptyList(), emptySet(), ok.copy(certSha256 = "00ff", release = false, debuggable = true)).isEmpty())
        assertEquals(ThreatKind.DEBUGGER, ShieldLogic.threats(self, emptyList(), emptyList(), emptySet(), ok.copy(debugger = true)).single().kind)
        assertEquals(ThreatKind.DEBUGGER, ShieldLogic.threats(self, emptyList(), emptyList(), emptySet(), ok.copy(debuggable = true)).single().kind)
        val hook = ShieldLogic.threats(self, listOf(spy), emptyList(), emptySet(), ok.copy(hooks = listOf("Frida")))
        assertEquals(listOf(ThreatKind.HOOK, ThreatKind.SCREEN_READER), hook.map { it.kind })
        assertEquals(listOf(ThreatKind.HOOK), ShieldLogic.integrityOnly(hook).map { it.kind })
        assertTrue(ShieldLogic.gateText(hook)!!.contains("(e mais 1)"))
    }

    @Test fun achaOsGanchos() {
        val clean = "7f00-7f01 r-xp 00000000 fd:00 1 /system/lib64/libc.so\n7f02-7f03 r--p 0 0 0 /data/app/com.coffeelabs.monitor/base.apk"
        assertTrue(ShieldLogic.hooks(clean, listOf("main", "RenderThread", "OkHttp Dispatch"), emptyList(), listOf("com.coffeelabs.monitor.MainActivity")).isEmpty())
        assertEquals(listOf("Frida"), ShieldLogic.hooks("7f00 r-xp /data/local/tmp/frida-agent-64.so", emptyList(), emptyList(), emptyList()))
        assertEquals(listOf("Frida"), ShieldLogic.hooks("", listOf("gum-js-loop"), emptyList(), emptyList()))
        assertEquals(listOf("LSPosed"), ShieldLogic.hooks("/data/adb/lspd/bin/liblspd.so", emptyList(), emptyList(), emptyList()))
        assertEquals(listOf("Xposed"), ShieldLogic.hooks("", emptyList(), listOf("de.robv.android.xposed.XposedBridge"), emptyList()))
        assertEquals(listOf("Xposed"), ShieldLogic.hooks("", emptyList(), emptyList(), listOf("de.robv.android.xposed.XposedBridge")))
    }
}
