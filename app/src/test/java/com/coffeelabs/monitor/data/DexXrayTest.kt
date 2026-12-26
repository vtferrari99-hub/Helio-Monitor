package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DexXrayTest {

    /** Monta um DEX mínimo de verdade (cabeçalho + tabelas) com estes textos, classes e métodos. */
    private fun dex(strings: List<String>, methods: List<Pair<String, String>>, classes: List<Pair<String, String>>): ByteArray {
        val types = (methods.map { it.first } + classes.flatMap { listOf(it.first, it.second) }).distinct()
        val all = (strings + types + methods.map { it.second }).distinct()
        val sIdx = all.withIndex().associate { it.value to it.index }
        val tIdx = types.withIndex().associate { it.value to it.index }
        val hdr = 0x70
        val sOff = hdr; val tOff = sOff + all.size * 4; val mOff = tOff + types.size * 4; val cOff = mOff + methods.size * 8
        val dataOff = cOff + classes.size * 32
        val data = ByteArrayOutputStream()
        val strOffs = all.map { s ->
            val off = dataOff + data.size()
            val bytes = s.toByteArray(Charsets.UTF_8)
            var n = s.length
            do { var b = n and 0x7f; n = n ushr 7; if (n != 0) b = b or 0x80; data.write(b) } while (n != 0)
            data.write(bytes); data.write(0)
            off
        }
        val out = ByteArray(dataOff + data.size())
        fun w4(o: Int, v: Int) { for (i in 0..3) out[o + i] = (v ushr (8 * i)).toByte() }
        fun w2(o: Int, v: Int) { out[o] = v.toByte(); out[o + 1] = (v ushr 8).toByte() }
        "dex\n035\u0000".toByteArray(Charsets.ISO_8859_1).copyInto(out)
        w4(0x20, out.size); w4(0x24, 0x70); w4(0x28, 0x12345678)
        w4(0x38, all.size); w4(0x3C, sOff); w4(0x40, types.size); w4(0x44, tOff)
        w4(0x58, methods.size); w4(0x5C, mOff); w4(0x60, classes.size); w4(0x64, cOff)
        strOffs.forEachIndexed { i, o -> w4(sOff + i * 4, o) }
        types.forEachIndexed { i, t -> w4(tOff + i * 4, sIdx.getValue(t)) }
        methods.forEachIndexed { i, (c, n) -> w2(mOff + i * 8, tIdx.getValue(c)); w4(mOff + i * 8 + 4, sIdx.getValue(n)) }
        classes.forEachIndexed { i, (c, sup) -> w4(cOff + i * 32, tIdx.getValue(c)); w4(cOff + i * 32 + 8, tIdx.getValue(sup)) }
        data.toByteArray().copyInto(out, dataOff)
        return out
    }

    private fun apk(vararg files: Pair<String, ByteArray>): File {
        val f = File.createTempFile("xray", ".apk")
        ZipOutputStream(f.outputStream()).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        f.deleteOnExit()
        return f
    }

    private val trojan = dex(
        strings = listOf("https://api.telegram.org/bot123:abc/sendMessage", "content://sms/inbox", "http://45.33.12.7/painel", "ok"),
        methods = listOf(
            "Landroid/telephony/SmsManager;" to "sendTextMessage",
            "Landroid/accessibilityservice/AccessibilityService;" to "performGlobalAction",
            "Ldalvik/system/DexClassLoader;" to "<init>",
        ),
        classes = listOf("Lcom/banco/falso/Servico;" to "Landroid/accessibilityservice/AccessibilityService;"),
    )

    @Test fun leODexDeVerdade() {
        val t = DexXray.read(trojan)!!
        assertTrue("content://sms/inbox" in t.strings)
        assertTrue(("Landroid/telephony/SmsManager;" to "sendTextMessage") in t.methods)
        assertEquals(listOf("Lcom/banco/falso/Servico;" to "Landroid/accessibilityservice/AccessibilityService;"), t.classDefs)
    }

    @Test fun golpeBancarioDaAlarme() {
        val r = DexXray.scan(apk("AndroidManifest.xml" to ByteArray(10), "classes.dex" to trojan, "assets/payload.dex" to trojan))!!
        assertTrue(r.alarm)
        val ids = r.findings.map { it.id }.toSet()
        listOf("sms_send", "sms_read", "a11y_act", "dyn_load", "hidden", "telegram", "ip").forEach { assertTrue(it, it in ids) }
        assertEquals(DexXray.Level.HIGH, r.findings.first { it.id == "dyn_load" }.level) // com código escondido, sobe
        assertEquals(DexXray.Level.HIGH, r.findings.first().level) // os fortes primeiro
        assertEquals(1, r.dexFiles)
        assertTrue(DexXray.rows(r).any { it.first == "🚨 Por dentro" })
    }

    @Test fun appComumNaoAssusta() {
        val normal = dex(
            strings = listOf("https://api.meusite.com.br/v1", "http://schemas.android.com/apk/res/android", "1.2.3.4.5", "versão 2.0.1.3"),
            methods = listOf(
                "Landroid/view/accessibility/AccessibilityNodeInfo;" to "performAction",  // androidx faz isso
                "Ldalvik/system/DexClassLoader;" to "<init>",                            // Google Play faz isso
                "Lcom/google/firebase/analytics/FirebaseAnalytics;" to "logEvent",
            ),
            classes = listOf("Lcom/meuapp/Main;" to "Landroid/app/Activity;"),
        )
        val r = DexXray.scan(apk("classes.dex" to normal, "lib/arm64-v8a/libapp.so" to ByteArray(8)))!!
        assertFalse(r.alarm)
        assertEquals(0, r.high)
        assertEquals(0, r.medium)
        assertFalse(r.findings.any { it.id == "a11y_act" })
        assertEquals(listOf("api.meusite.com.br"), r.hosts)
        assertEquals(listOf("Firebase Analytics"), r.trackers)
        assertEquals(listOf("libapp.so"), r.nativeLibs)
        assertFalse(r.findings.any { it.id == "ip" }) // número de versão não é IP
    }

    @Test fun chaveEsquecidaApareceMascarada() {
        val d = dex(listOf("chave AKIA" + "ABCDEFGHIJKLMNOP aqui", "AIza" + "SyA1234567890abcdefghijklmnopqrstuv"), emptyList(), emptyList())
        val r = DexXray.judge(listOf(DexXray.read(d)!!), emptyList(), emptyList())
        val aws = r.findings.first { it.id == "key_aws" }
        assertEquals("AKIAAB…OP", aws.detail)
        assertFalse(r.findings.any { "AKIA" + "ABCDEFGHIJKLMNOP" in it.detail })
        assertEquals(DexXray.Level.INFO, r.findings.first { it.id == "key_google" }.level)
    }

    private val dash = "-----"
    private val rsa = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private fun pem(kind: String, der: ByteArray) =
        "${dash}BEGIN $kind$dash\n" + java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n${dash}END $kind$dash"
    private val pkcs1 get() = org.bouncycastle.asn1.pkcs.PrivateKeyInfo.getInstance(rsa.private.encoded).parsePrivateKey().toASN1Primitive().encoded

    @Test fun soChaveDeVerdadeDaAlerta() {
        // só o cabeçalho (o que bibliotecas de criptografia guardam): não é chave
        val lib = DexXray.read(dex(listOf("${dash}BEGIN PRIVATE KEY$dash", "${dash}BEGIN RSA PRIVATE KEY$dash"), emptyList(), emptyList()))!!
        assertFalse(DexXray.judge(listOf(lib), emptyList(), emptyList()).findings.any { it.id.startsWith("key_") })
        assertNull(DexXray.privateKey("${dash}BEGIN PRIVATE KEY$dash\n${dash}END PRIVATE KEY$dash"))
        // com o bloco da chave depois: alerta, com tipo, tamanho e impressão digital, e nenhum pedaço da chave
        val real = pem("RSA PRIVATE KEY", pkcs1)
        val r = DexXray.judge(listOf(DexXray.read(dex(listOf("${dash}BEGIN PRIVATE KEY$dash", real), emptyList(), emptyList()))!!), emptyList(), emptyList())
        val k = r.findings.single { it.id == "key_private" }
        assertEquals(DexXray.Level.HIGH, k.level)
        assertTrue(k.detail, k.detail.startsWith("RSA 2048 bits · SHA-256 "))
        assertFalse(real.lines()[1].take(12) in k.detail)
        assertEquals(com.coffeelabs.monitor.data.KeyLook.sha256(rsa.public.encoded), r.keys.single().info.fingerprint)
        // chave num arquivo do app (assets)
        val f = DexXray.scan(apk("classes.dex" to dex(listOf("ok"), emptyList(), emptyList()), "assets/server.pem" to pem("PRIVATE KEY", rsa.private.encoded).toByteArray()))!!
        val fk = f.findings.single { it.id == "key_file" }
        assertTrue(fk.detail, fk.detail.startsWith("RSA 2048 bits") && fk.detail.endsWith("server.pem"))
    }

    @Test fun ondeAChaveEstaNoCodigo() {
        // const-string com o índice do texto da chave dentro do código da classe com.acmepay.app.Config
        val key = pem("RSA PRIVATE KEY", pkcs1)
        val d = dexWithCode(key, "Lcom/acmepay/app/Config;")
        val t = DexXray.read(d)!!
        assertEquals("Lcom/acmepay/app/Config;", t.keyClasses[key])
        val r = DexXray.judge(listOf(t), emptyList(), emptyList(), pkg = "com.acmepay.app")
        val k = r.keys.single()
        assertEquals("com.acmepay.app.Config", k.cls)
        assertEquals(false, k.library)
        assertTrue(r.findings.single { it.id == "key_private" }.detail.contains("em com.acmepay.app.Config (código do app)"))
        // a mesma chave numa biblioteca de exemplo: não é alarme
        val lib = DexXray.judge(listOf(DexXray.read(dexWithCode(key, "Lorg/bouncycastle/test/SampleKeys;"))!!), emptyList(), emptyList(), pkg = "com.acmepay.app")
        assertEquals(DexXray.Level.INFO, lib.findings.single { it.id == "key_lib" }.level)
    }

    /** DEX com uma classe cujo único método faz const-string do texto [s]. */
    private fun dexWithCode(s: String, cls: String): ByteArray {
        val base = dex(listOf(s), emptyList(), listOf(cls to "Ljava/lang/Object;"))
        val out = java.io.ByteArrayOutputStream().apply { write(base) }
        fun u4(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)
        val strIdx = run {
            val n = u4(base, 0x38); val off = u4(base, 0x3C)
            (0 until n).first { i -> var p = u4(base, off + i * 4); while (base[p].toInt() and 0x80 != 0) p++; p++; String(base, p, minOf(30, base.size - p)).startsWith(s.take(20)) }
        }
        // code_item: 16 bytes de cabeçalho + 2 unidades (const-string v0, idx) + return-void
        val codeOff = out.size()
        val code = java.nio.ByteBuffer.allocate(16 + 6).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putShort(1).putShort(0).putShort(0).putShort(0).putInt(0).putInt(3)
            .putShort(0x001a.toShort()).putShort(strIdx.toShort()).putShort(0x000e.toShort()).array()
        out.write(code)
        // class_data: 0 campos, 1 método direto (idx 0, flags 1, code_off em uleb128)
        val dataOff = out.size()
        out.write(byteArrayOf(0, 0, 1, 0, 0, 1))
        var v = codeOff
        do { var x = v and 0x7f; v = v ushr 7; if (v != 0) x = x or 0x80; out.write(x) } while (v != 0)
        val b = out.toByteArray()
        val cOff = u4(b, 0x64)
        for (i in 0..3) b[cOff + 24 + i] = (dataOff ushr (8 * i)).toByte()
        return b
    }

    /** DEX com a interface com.acmepay.api.PixApi e o método pagar() anotado com @[verb]("[path]") do Retrofit. */
    private fun dexWithRetrofit(path: String, verb: String, extra: List<String> = emptyList()): ByteArray {
        val ann = "Lretrofit2/http/$verb;"
        val base = dex(listOf(path, "value") + extra, listOf("Lcom/acmepay/api/PixApi;" to "pagar", ann to "value"), listOf("Lcom/acmepay/api/PixApi;" to "Ljava/lang/Object;"))
        fun u4(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)
        fun strAt(i: Int): String { var p = u4(base, u4(base, 0x3C) + i * 4); while (base[p].toInt() and 0x80 != 0) p++; p++; var e = p; while (base[e] != 0.toByte()) e++; return String(base, p, e - p) }
        val nS = u4(base, 0x38)
        val sIdx = { t: String -> (0 until nS).first { strAt(it) == t } }
        val tIdx = (0 until u4(base, 0x40)).first { u4(base, u4(base, 0x44) + it * 4) == sIdx(ann) }
        val out = java.io.ByteArrayOutputStream().apply { write(base) }
        while (out.size() % 4 != 0) out.write(0)
        // annotation_item: visibilidade + encoded_annotation(tipo, 1 elemento: value = texto)
        val item = out.size()
        fun uleb(v0: Int) { var v = v0; do { var x = v and 0x7f; v = v ushr 7; if (v != 0) x = x or 0x80; out.write(x) } while (v != 0) }
        out.write(1); uleb(tIdx); uleb(1); uleb(sIdx("value")); out.write(0x17 or (3 shl 5))
        val pi = sIdx(path); for (i in 0..3) out.write(pi ushr (8 * i))
        while (out.size() % 4 != 0) out.write(0)
        val le = { v: Int -> ByteArray(4) { i -> (v ushr (8 * i)).toByte() } }
        val set = out.size(); out.write(le(1)); out.write(le(item))
        val dir = out.size(); out.write(le(0)); out.write(le(0)); out.write(le(1)); out.write(le(0)); out.write(le(0)); out.write(le(set))
        val b = out.toByteArray()
        val cOff = u4(b, 0x64)
        for (i in 0..3) b[cOff + 20 + i] = (dir ushr (8 * i)).toByte()
        return b
    }

    @Test fun apisDoAppComRetrofit() {
        val d = dexWithRetrofit("v1/pix/{id}/pagar", "POST", listOf(
            "https://api.acmepay.com.br/v1/login?token=abc123", "wss://stream.acmepay.com.br/ws", "http://cdn.parceiro.net/img",
            "https://app-measurement.com/a", "https://schemas.android.com/x",
        ))
        val t = DexXray.read(d)!!
        assertEquals(listOf(ApiMap.Chamada("POST", "v1/pix/{id}/pagar", "com.acmepay.api.PixApi")), t.calls)
        val so = "lixo https://hooks.acmepay.com.br/v2/eventos mais".toByteArray(Charsets.ISO_8859_1)
        val r = DexXray.scan(apk("classes.dex" to d, "lib/arm64-v8a/libbe.so" to so, "lib/armeabi-v7a/libbe.so" to so,
            "assets/config.json" to ("{\"base\":\"https://api.stripe.com/v1/charges\"}" + " ".repeat(120)).toByteArray()), "com.acmepay.app")!!
        val m = r.apis
        assertTrue(m.usaRetrofit)
        val hosts = m.servidores.map { it.host }
        assertEquals(listOf("api.acmepay.com.br", "hooks.acmepay.com.br", "stream.acmepay.com.br"), hosts.take(3)) // o próprio app primeiro
        assertTrue("schemas.android.com" !in hosts)
        val api = m.servidores.first { it.host == "api.acmepay.com.br" }
        assertEquals(listOf("/v1/login"), api.caminhos)
        assertEquals(listOf("token"), api.segredos)
        assertFalse(m.servidores.joinToString().contains("abc123")) // o valor do token nunca aparece
        assertTrue(m.servidores.first { it.host == "stream.acmepay.com.br" }.tempoReal)
        assertTrue(m.servidores.first { it.host == "cdn.parceiro.net" }.semCadeado)
        assertEquals(listOf("nativo libbe.so"), m.servidores.first { it.host == "hooks.acmepay.com.br" }.onde) // uma arquitetura só
        assertEquals(ApiMap.Servico.PAGAMENTO, m.servidores.first { it.host == "api.stripe.com" }.servico)
        assertEquals(ApiMap.Servico.RASTREIO, m.servidores.first { it.host == "app-measurement.com" }.servico)
        assertTrue(r.findings.any { it.id == "api_secret" && "abc123" !in it.detail })
        assertTrue(DexXray.rows(r).any { it.first.startsWith("APIs (") })
        assertTrue(DexXray.rows(r).any { it.first == "Chamadas no código (1)" && it.second == "POST /v1/pix/{id}/pagar" })
    }

    @Test fun anotacaoQuebradaNaoTrava() {
        val d = dexWithRetrofit("v1/x", "GET")
        // aponta o diretório de anotações para fora do arquivo e para o meio do cabeçalho
        for (bad in listOf(0x7f7f7f7f, 0x10)) {
            val b = d.copyOf(); val cOff = (b[0x64].toInt() and 0xff) or ((b[0x65].toInt() and 0xff) shl 8)
            for (i in 0..3) b[cOff + 20 + i] = (bad ushr (8 * i)).toByte()
            assertTrue(DexXray.read(b)!!.calls.size <= 1)
        }
        // arquivo cortado no meio das anotações: não trava
        assertTrue(runCatching { DexXray.read(d.copyOf(d.size - 6)) }.isSuccess)
    }

    @Test fun oidDeCertificadoNaoEhIp() {
        val d = dex(listOf("2.5.29.17", "2.5.29.19", "2.5.4.11", "45.33.12.7:8080", "http://ns.google.com/photos/1.0/", "http://filesystem.local/x"), emptyList(), emptyList())
        val r = DexXray.judge(listOf(DexXray.read(d)!!), emptyList(), emptyList())
        assertEquals("45.33.12.7", r.findings.single { it.id == "ip" }.detail)
        assertTrue(r.hosts.isEmpty())
        assertFalse(r.findings.any { it.id == "http" })
    }

    @Test fun arquivoQuebradoNaoTrava() {
        assertNull(DexXray.read(ByteArray(10)))
        assertNull(DexXray.read("dex\n035\u0000".toByteArray() + ByteArray(200)))
        val torto = trojan.copyOf().also { it[0x3C] = 0x7f; it[0x3D] = 0x7f } // string_ids fora do arquivo
        assertNull(DexXray.read(torto))
        val r = DexXray.scan(apk("classes.dex" to ByteArray(300) { 7 }))!!
        assertEquals(0, r.dexFiles)
        assertTrue(r.skipped.single().startsWith("classes.dex"))
        val notZip = File.createTempFile("naozip", ".apk").apply { writeText("oi"); deleteOnExit() }
        assertNull(DexXray.scan(notZip))
        assertNotNull(DexXray.host("https://a.b.com:8080/x?y"))
        assertEquals("a.b.com", DexXray.host("https://user@a.b.com:8080/x?y"))
    }
}
