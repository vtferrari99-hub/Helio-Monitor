package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeReviewTest {
    private fun rules(code: String) = CodeReview.review(code).findings.map { it.rule }
    private fun has(code: String, rule: String) = assertTrue("esperava \"$rule\" em: $code → ${rules(code)}", rule in rules(code))
    private fun clean(code: String) = assertEquals("não devia achar nada em: $code", emptyList<String>(), rules(code))

    @Test fun segredoNoCodigoEMascarado() {
        val r = CodeReview.review("class Api {\n    val token = \"ghp_" + "abcdefghijklmnopqrstuvwxyz0123\"\n    val senha = \"Minha#Senha42\"\n}")
        assertEquals(listOf(2, 3), r.findings.filter { it.rule == "segredo" }.map { it.line })
        assertTrue(r.findings.all { it.risk == Risk.ALTO })
        // o segredo nunca aparece no trecho mostrado
        r.findings.forEach {
            assertFalse(it.snippet, "abcdefghijklmnop" in it.snippet)
            assertFalse(it.snippet, "Minha#Senha42" in it.snippet)
            assertTrue(it.snippet, "••••" in it.snippet)
        }
        has("// antigo: apiKey = \"AIza" + "SyA1234567890abcdefghijklmnopqrstu\"", "segredo") // comentado também conta
        has("String password = \"admin123\";", "segredo")
        has("-----BEGIN RSA " + "PRIVATE KEY-----", "segredo")
    }

    @Test fun nomeDeCampoNaoESegredo() {
        clean("const val PREF_TOKEN = \"pref_token\"")
        clean("val senha = \"\"")
        clean("val apiKey = BuildConfig.API_KEY")
        clean("val password = \"<sua senha aqui>\"")
        clean("val token = prefs.getString(\"token\", null)")
        clean("val chave = System.getenv(\"API_KEY\")")
    }

    @Test fun redeSemCifraECertificado() {
        has("val url = \"http://api.exemplo.com/login\"", "http")
        clean("val url = \"https://api.exemplo.com/login\"")
        clean("val roteador = \"http://192.168.0.1\"") // rede de casa
        clean("if (raw.startsWith(\"http://\", true)) avisar()") // só confere o começo do texto
        clean("val pagina = \"http://\$gateway\"") // endereço vem de variável
        clean("<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">")
        has("<application android:usesCleartextTraffic=\"true\">", "cleartext")
        has("builder.hostnameVerifier { _, _ -> true }", "tls-trust")
        has("override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}", "tls-trust")
        has("override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {\n}", "tls-trust")
        clean("override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {\n    padrao.checkServerTrusted(chain, authType)\n}")
        has("override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) {\n    h.proceed()\n}", "tls-webview")
        has("SSLContext.getInstance(\"TLSv1\")", "tls-old")
        clean("SSLContext.getInstance(\"TLS\")")
    }

    @Test fun criptografia() {
        has("val md = MessageDigest.getInstance(\"MD5\")", "hash")
        has("MessageDigest.getInstance(\"SHA-1\")", "hash")
        clean("MessageDigest.getInstance(\"SHA-256\")")
        has("Cipher.getInstance(\"AES\")", "cipher")
        has("Cipher.getInstance(\"AES/ECB/PKCS5Padding\")", "cipher")
        has("Cipher.getInstance(\"DES/CBC/PKCS5Padding\")", "cipher")
        clean("Cipher.getInstance(\"AES/GCM/NoPadding\")")
        clean("Cipher.getInstance(\"RSA/ECB/OAEPWithSHA-256AndMGF1Padding\")")
        has("c.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(ByteArray(16)))", "iv")
        has("val spec = GCMParameterSpec(128, ByteArray(12))", "iv")
        clean("c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))")
        has("val k = SecretKeySpec(\"1234567890123456\".toByteArray(), \"AES\")", "key-text")
        // Random comum só é problema perto de dado sensível
        has("val token = Random().nextInt()", "random")
        clean("val cor = Random().nextInt(255)")
        clean("val token = SecureRandom().nextInt()")
    }

    @Test fun dadosEExecucao() {
        has("db.rawQuery(\"SELECT * FROM u WHERE id = \" + id, null)", "sql")
        has("db.execSQL(\"DELETE FROM u WHERE nome = '\$nome'\")", "sql")
        clean("db.rawQuery(\"SELECT * FROM u WHERE id = ?\", arrayOf(id))")
        // SQL solto numa variável continua sendo pego
        has("val sql = \"SELECT * FROM u WHERE nome = '\$nome'\"", "sql")
        has("val sql = \"UPDATE u SET nome = '\$nome'\"", "sql")
        // texto comum com "delete", "update" ou "select" não é SQL (alarme falso visto no próprio Hélio)
        clean("ChatAction(\"Apagar\", query = \"delete:\${ids.joinToString()}\")")
        clean("val t = \"Update disponível: \$versao\"")
        clean("val t = \"Select \$n itens\"")
        has("Log.d(TAG, \"senha digitada: \$senha\")", "log")
        clean("Log.d(TAG, \"login ok\")")
        has("prefs.edit().putString(\"token\", t).apply()", "prefs")
        clean("val p = EncryptedSharedPreferences.create(ctx)\np.edit().putString(\"token\", t).apply()")
        has("openFileOutput(nome, Context.MODE_WORLD_READABLE)", "world")
        has("val f = File(Environment.getExternalStorageDirectory(), \"dados.txt\")", "external")
        // comando montado com texto é mais grave que comando fixo, e aparece uma vez só
        val v = CodeReview.review("Runtime.getRuntime().exec(\"ping \" + host)").findings
        assertEquals(listOf("exec-var"), v.map { it.rule })
        assertEquals(Risk.ALTO, v.single().risk)
        assertEquals(Risk.MEDIO, CodeReview.review("Runtime.getRuntime().exec(cmd)").findings.single().risk)
        has("val loader = DexClassLoader(path, dir, null, parent)", "dex")
        has("PendingIntent.getActivity(ctx, 0, intent, 0)", "pending")
        has("val pi = PendingIntent.getBroadcast(\n    ctx, 0, intent,\n    PendingIntent.FLAG_UPDATE_CURRENT,\n)\nval outro = PendingIntent.FLAG_IMMUTABLE", "pending")
        clean("PendingIntent.getActivity(\n    ctx, 0, intent,\n    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,\n)")
        // marcas guardadas numa variável logo acima
        clean("val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT\nreturn PendingIntent.getActivity(\n    ctx, id, intent, flags,\n)")
        has("return PendingIntent.getActivity(ctx, id, intent, flags)", "pending")
    }

    @Test fun webview() {
        has("web.settings.javaScriptEnabled = true", "webview-js")
        has("web.addJavascriptInterface(Ponte(), \"app\")", "webview-bridge")
        has("web.settings.allowUniversalAccessFromFileURLs = true", "webview-file")
        has("web.loadUrl(\"javascript:mostrar('\" + nome + \"')\")", "webview-js-url")
    }

    @Test fun manifesto() {
        val m = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.READ_SMS" />
                <application android:allowBackup="true" android:debuggable="true">
                    <activity android:name=".Main" android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                    <activity android:name=".Pagar" android:exported="true">
                        <intent-filter>
                            <data android:scheme="meuapp" android:host="pagar" />
                            <data android:scheme="content" />
                        </intent-filter>
                    </activity>
                    <service android:name=".Sync" android:exported="true" android:permission="android.permission.BIND_JOB_SERVICE" />
                    <provider
                        android:name=".Dados"
                        android:authorities="com.exemplo.dados"
                        android:exported="true" />
                    <receiver android:name=".Boot" android:exported="false" />
                </application>
            </manifest>
        """.trimIndent()
        val r = CodeReview.review(m)
        assertEquals("manifesto Android", r.lang)
        val exp = r.findings.filter { it.rule == "exported" }
        // a tela de abertura e o serviço com permissão ficam de fora; sobram a tela Pagar e o provedor
        assertEquals(listOf(10, 20), exp.map { it.line }.sorted())
        assertEquals(Risk.ALTO, exp.first { it.line == 20 }.risk)
        assertEquals(listOf(12), r.findings.filter { it.rule == "deeplink" }.map { it.line }) // "content" é abrir arquivo, não link próprio
        assertTrue(exp.first { it.line == 10 }.title.startsWith("Tela"))
        assertTrue(listOf("debuggable", "backup", "deeplink", "permission").all { it in r.findings.map { f -> f.rule } })
        // o mais grave vem primeiro
        assertEquals(r.findings.map { it.risk.ordinal }.sorted(), r.findings.map { it.risk.ordinal })
    }

    @Test fun codigoLimpoNaoAcusa() {
        val ok = """
            package com.exemplo

            import java.security.SecureRandom
            import javax.crypto.Cipher
            import javax.crypto.spec.GCMParameterSpec

            /** Cifra um texto com AES-GCM e IV novo a cada chamada. */
            fun cifrar(key: javax.crypto.SecretKey, texto: String): ByteArray {
                val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
                return iv + c.doFinal(texto.toByteArray())
            }
        """.trimIndent()
        val r = CodeReview.review(ok)
        assertEquals(emptyList<Finding>(), r.findings)
        assertEquals("Kotlin", r.lang)
        assertEquals(11, r.lines)
    }

    @Test fun reconheceCodigo() {
        assertTrue(CodeReview.looksLikeCode("fun soma(a: Int, b: Int): Int {\n    return a + b\n}"))
        assertTrue(CodeReview.looksLikeCode("val md = MessageDigest.getInstance(\"MD5\")"))
        assertTrue(CodeReview.looksLikeCode("public class A { private String s = \"x\"; void f() { s.trim(); } }"))
        assertTrue(CodeReview.looksLikeCode("<activity android:name=\".Main\" android:exported=\"true\" />"))
        assertTrue(CodeReview.looksLikeCode("token = \"ghp_" + "abcdefghijklmnopqrstuvwxyz0123\""))
        listOf(
            "como está a bateria?", "o que é uma data class?", "abrir chat casa", "lembre que a senha do wifi fica no roteador",
            "como uso val e var no kotlin?", "quem está no meu wifi", "oi", "meu código está seguro?", "corrigir 2",
            "o instagram é seguro?", "mostrar câmera da garagem e depois ligar o bluetooth",
        ).forEach { assertFalse(it, CodeReview.looksLikeCode(it)) }
    }

    /** Junta todos os padrões (Regex) guardados num objeto, inclusive dentro de listas e regras. */
    private fun patterns(o: Any?, out: MutableSet<String>, seen: MutableSet<Int>, depth: Int = 0) {
        if (o == null || depth > 4) return
        when (o) {
            is Regex -> { out += o.pattern; return }
            is String, is Number, is Boolean, is Enum<*> -> return
            is Iterable<*> -> { o.forEach { patterns(it, out, seen, depth + 1) }; return }
            is Pair<*, *> -> { patterns(o.first, out, seen, depth + 1); patterns(o.second, out, seen, depth + 1); return }
        }
        if (!o.javaClass.name.startsWith("com.coffeelabs") || !seen.add(System.identityHashCode(o))) return
        o.javaClass.declaredFields.forEach { f ->
            runCatching { f.isAccessible = true; patterns(f.get(if (java.lang.reflect.Modifier.isStatic(f.modifiers)) null else o), out, seen, depth + 1) }
        }
    }

    /**
     * O Android usa outro motor de regex (ICU), mais rígido que o do computador onde os testes rodam:
     * chave solta ("{" ou "}") fora de um contador como {3,} derruba o app na hora (foi o bug da 0.46.1).
     * Este teste não deixa um padrão assim passar de novo.
     */
    @Test fun padroesNaoTemChaveSoltaQueQuebraNoAndroid() {
        val all = sortedSetOf<String>()
        listOf("brain.CodeReview", "assistant.StormSkill", "assistant.MediaSkill", "assistant.PortsSkill").forEach {
            patterns(Class.forName("com.coffeelabs.monitor.$it").getField("INSTANCE").get(null), all, mutableSetOf())
        }
        assertTrue("achei só ${all.size} padrões", all.size > 50)
        val counter = Regex("^\\{\\d+(?:,\\d*)?\\}")
        val bad = all.filter { p ->
            var i = 0
            var loose = false
            while (i < p.length) {
                when (p[i]) {
                    '\\' -> i += 2
                    '{' -> { val m = counter.find(p.substring(i)); if (m == null) { loose = true; i++ } else i += m.value.length }
                    '}' -> { loose = true; i++ }
                    else -> i++
                }
            }
            loose
        }
        assertEquals("padrões com chave solta", emptyList<String>(), bad)
    }

    @Test fun codigoEmUmaLinhaSoELimites() {
        // colado num campo de uma linha: acha os pontos, sem número de linha
        val one = "class A { fun f() { val md = MessageDigest.getInstance(\"MD5\"); val u = \"http://api.exemplo.com/x\"; println(u) } }" + " ".repeat(80)
        val r = CodeReview.review(one)
        assertEquals(setOf("hash", "http"), r.findings.map { it.rule }.toSet())
        assertTrue(r.findings.all { it.line == 0 })
        // código enorme: corta e avisa
        val big = CodeReview.review((1..3000).joinToString("\n") { "val a$it = MessageDigest.getInstance(\"MD5\")" })
        assertTrue(big.truncated)
        assertEquals(CodeReview.MAX_FINDINGS, big.findings.size)
    }
}
