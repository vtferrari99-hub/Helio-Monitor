package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortsLogicTest {

    /** Escreve um AndroidManifest.xml binário de mentira (o formato que vem dentro do APK). */
    private class Axml {
        private val strings = ArrayList<String>()
        private val ids = ArrayList<Int>()
        private val body = java.io.ByteArrayOutputStream()
        private fun idx(s: String): Int { val i = strings.indexOf(s); if (i >= 0) return i; strings += s; return strings.size - 1 }
        /** Atributos android: com id de recurso (nome embaralhado = ""), para testar a leitura pelo id. */
        private fun attrIdx(id: Int): Int = ids.indexOf(id).also { require(it >= 0) }

        /** Os ids de atributo vêm antes de qualquer texto (os primeiros textos do pool são os nomes ligados aos ids). */
        fun ids(vararg all: Int) { all.forEach { ids += it; strings += "" } }
        private fun w16(o: java.io.ByteArrayOutputStream, v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF) }
        private fun w32(o: java.io.ByteArrayOutputStream, v: Int) { w16(o, v and 0xFFFF); w16(o, (v ushr 16) and 0xFFFF) }
        private val pending = ArrayList<() -> Unit>()

        fun start(tag: String, attrs: List<Pair<Any, String>>) = pending.add {
            val n = attrs.size
            w16(body, 0x0102); w16(body, 16); w32(body, 36 + n * 20)
            w32(body, 1); w32(body, -1)
            w32(body, -1); w32(body, idx(tag)); w16(body, 20); w16(body, 20); w16(body, n); w16(body, 0); w16(body, 0); w16(body, 0)
            attrs.forEach { (k, v) ->
                val nameIdx = if (k is Int) attrIdx(k) else idx(k as String)
                w32(body, -1); w32(body, nameIdx)
                if (v == "true" || v == "false") { w32(body, -1); w16(body, 8); body.write(0); body.write(0x12); w32(body, if (v == "true") -1 else 0) }
                else { val si = idx(v); w32(body, si); w16(body, 8); body.write(0); body.write(0x03); w32(body, si) }
            }
        }
        fun end(tag: String) = pending.add { w16(body, 0x0103); w16(body, 16); w32(body, 24); w32(body, 1); w32(body, -1); w32(body, -1); w32(body, idx(tag)) }

        fun bytes(): ByteArray {
            pending.forEach { it() }
            val sp = java.io.ByteArrayOutputStream()
            val data = java.io.ByteArrayOutputStream()
            val offs = strings.map { s -> val o = data.size(); w16(data, s.length); data.write(s.toByteArray(Charsets.UTF_16LE)); w16(data, 0); o }
            while (data.size() % 4 != 0) data.write(0)
            val header = 28
            w16(sp, 0x0001); w16(sp, header); w32(sp, header + offs.size * 4 + data.size())
            w32(sp, strings.size); w32(sp, 0); w32(sp, 0); w32(sp, header + offs.size * 4); w32(sp, 0)
            offs.forEach { w32(sp, it) }
            sp.write(data.toByteArray())
            val rm = java.io.ByteArrayOutputStream()
            w16(rm, 0x0180); w16(rm, 8); w32(rm, 8 + ids.size * 4); ids.forEach { w32(rm, it) }
            val all = java.io.ByteArrayOutputStream()
            val total = 8 + sp.size() + rm.size() + body.size()
            w16(all, 0x0003); w16(all, 8); w32(all, total)
            all.write(sp.toByteArray()); all.write(rm.toByteArray()); all.write(body.toByteArray())
            return all.toByteArray()
        }
    }

    private val NAME = 0x01010003
    private val EXPORTED = 0x01010010
    private val SCHEME = 0x01010027
    private val HOST = 0x01010028

    private fun manifest(): ByteArray = Axml().apply {
        ids(NAME, EXPORTED, SCHEME, HOST, 0x01010018)
        start("manifest", listOf<Pair<Any, String>>("package" to "com.app"))
        start("application", emptyList())
        start("activity", listOf(NAME to ".Main", EXPORTED to "true"))
        start("intent-filter", emptyList()); start("action", listOf(NAME to "android.intent.action.MAIN")); end("action")
        start("category", listOf(NAME to "android.intent.category.LAUNCHER")); end("category"); end("intent-filter")
        end("activity")
        start("activity", listOf(NAME to ".Link", EXPORTED to "true"))
        start("intent-filter", emptyList()); start("action", listOf(NAME to "android.intent.action.VIEW")); end("action")
        start("category", listOf(NAME to "android.intent.category.BROWSABLE")); end("category")
        start("data", listOf(SCHEME to "meuapp", HOST to "pagar")); end("data"); end("intent-filter")
        end("activity")
        start("receiver", listOf(NAME to "com.app.Boot", EXPORTED to "true"))
        start("intent-filter", emptyList()); start("action", listOf(NAME to "android.intent.action.BOOT_COMPLETED")); end("action"); end("intent-filter")
        end("receiver")
        start("receiver", listOf(NAME to ".Cmd", EXPORTED to "true"))
        start("intent-filter", emptyList()); start("action", listOf(NAME to "com.app.APAGAR_TUDO")); end("action"); end("intent-filter")
        end("receiver")
        start("provider", listOf(NAME to ".Dados", EXPORTED to "true", 0x01010018 to "com.app.dados")); end("provider")
        end("application"); end("manifest")
    }.bytes()

    @Test fun leOManifestoBinario() {
        val c = ManifestLogic.parse(manifest())
        assertEquals(listOf("com.app.Main", "com.app.Link", "com.app.Boot", "com.app.Cmd", "com.app.Dados"), c.map { it.name })
        assertEquals(true, c[0].exported)
        assertEquals(ManifestLogic.Data("meuapp", "pagar"), c[1].filters.single().data.single())
        assertEquals("com.app.dados", c[4].authorities)
        assertEquals(emptyList<ManifestLogic.Component>(), ManifestLogic.parse("lixo".toByteArray()))
    }

    @Test fun classificaCadaPorta() {
        val open = listOf(
            PortsLogic.Open("activity", "com.app.Main"), PortsLogic.Open("activity", "com.app.Link"),
            PortsLogic.Open("receiver", "com.app.Boot"), PortsLogic.Open("receiver", "com.app.Cmd"),
            PortsLogic.Open("provider", "com.app.Dados", "com.app.dados"), PortsLogic.Open("service", "com.app.Sync"),
        )
        val ports = PortsLogic.classify(open, ManifestLogic.parse(manifest()))
        val byWhat = ports.map { "${it.risk.icon} ${it.what}: ${it.detail}" }
        // app da loja: provedor aberto é 🟡 (muitos conferem no código quem pede)
        assertTrue(byWhat.toString(), "🟡 Dados abertos a outros apps: content://com.app.dados" in byWhat)
        assertTrue(byWhat.toString(), "🟢 Abre o app (ícone): Main" in byWhat)
        assertTrue(byWhat.toString(), "🟡 Abre por link próprio: meuapp://pagar" in byWhat)
        assertTrue(byWhat.toString(), "🟢 Escuta aviso do sistema: BOOT_COMPLETED" in byWhat)
        assertTrue(byWhat.toString(), "🟡 Qualquer app pode acionar: APAGAR_TUDO" in byWhat)
        assertTrue(byWhat.toString(), "🟡 Qualquer app pode acionar: Sync" in byWhat)
        assertEquals("2 🟢, 4 🟡", PortsLogic.tally(ports))
        // app de fora da loja: o mesmo provedor vira 🔴
        val outside = PortsLogic.classify(open, ManifestLogic.parse(manifest()), outside = true)
        assertEquals("🔴 Dados abertos a outros apps: content://com.app.dados", outside.first().let { "${it.risk.icon} ${it.what}: ${it.detail}" })
        assertEquals("2 🟢, 3 🟡, 1 🔴", PortsLogic.tally(outside))
    }

    /** Aba APIs › Validar app: os links exatos do manifesto viram portas que dá para chamar. */
    @Test fun linksQueDaParaChamar() {
        val ports = PortsLogic.classify(listOf(PortsLogic.Open("activity", "com.app.Link"), PortsLogic.Open("activity", "com.app.Main")), ManifestLogic.parse(manifest()))
        assertEquals(listOf("Link próprio: meuapp://pagar"), PortsLogic.doors(ports))
        assertTrue(PortsLogic.callableLink("https://app.com/convite"))
        assertTrue(!PortsLogic.callableLink("https://app.com/p*"))
        assertTrue(!PortsLogic.callableLink("meuapp://(nome no app)"))
        assertTrue(!PortsLogic.callableLink("javascript alert(1)"))
    }

    /** Atalho de site do Chrome: as portas padrão viram 🟢 explicadas (o caso do "Zenite" de 23/11). */
    @Test fun atalhoDoChrome() {
        val open = listOf(
            PortsLogic.Open("provider", "org.chromium.webapk.a1.SplashContentProvider", "org.chromium.webapk.a1.SplashContentProvider"),
            PortsLogic.Open("service", "org.chromium.webapk.shell_apk.WebApkServiceImplWrapper"),
            PortsLogic.Open("receiver", "com.app.Cmd"),
        )
        val ports = PortsLogic.classify(open, ManifestLogic.parse(manifest()), outside = false, webApk = true)
        assertEquals("Imagem de abertura do site", ports.first { it.kind == "Provedor de dados" }.what)
        assertTrue(ports.filter { it.kind != "Receptor" }.all { it.risk == PortsLogic.Risk.LOW })
        // receptor continua com a régua normal
        assertEquals(PortsLogic.Risk.MEDIUM, ports.first { it.kind == "Receptor" }.risk)
    }
}
