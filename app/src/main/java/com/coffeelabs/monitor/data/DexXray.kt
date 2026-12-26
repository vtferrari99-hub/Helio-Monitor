package com.coffeelabs.monitor.data

import java.io.File
import java.util.zip.ZipFile

/**
 * Raio-X por dentro (1.28.0): a evolução do Raio-X do APK. Além de quem é e que acessos pede (manifesto), o Hélio
 * abre o código compilado (os arquivos DEX) e vê o que o app faz de verdade: manda SMS, age pela acessibilidade,
 * carrega código escondido, fala com um robô do Telegram, que rastreadores traz, para onde se conecta, se tem
 * chave esquecida no código.
 *
 * Engenharia reversa só para defesa: só lê o arquivo (nada roda, nada muda, nada sai do celular).
 * Não desbloqueia, não modifica e não reassina app nenhum. Lógica pura (java.util.zip + leitura do formato DEX).
 */
object DexXray {

    enum class Level { HIGH, MEDIUM, INFO }

    data class Finding(val id: String, val level: Level, val title: String, val detail: String = "")

    data class Result(
        val dexFiles: Int,
        val classes: Int,
        val methods: Int,
        val findings: List<Finding>,
        val hosts: List<String>,
        val trackers: List<String>,
        val nativeLibs: List<String>,
        /** Combinação típica de golpe (ex.: manda SMS + age pela acessibilidade). */
        val alarm: Boolean,
        /** O que não deu para ler (DEX grande demais, formato estranho). */
        val skipped: List<String> = emptyList(),
        /** Chaves privadas inteiras achadas (1.29.0): tipo, impressão digital, onde e se combinam com um certificado do app. */
        val keys: List<KeyFound> = emptyList(),
        /** Certificados que vêm no app (nome e impressão digital da chave pública). */
        val certs: List<KeyLook.Cert> = emptyList(),
        /** APIs do app (1.31.0): servidores, caminhos e chamadas declaradas no código. */
        val apis: ApiMap.Mapa = ApiMap.Mapa(emptyList(), emptyList(), false),
    ) {
        val high get() = findings.count { it.level == Level.HIGH }
        val medium get() = findings.count { it.level == Level.MEDIUM }
    }

    /**
     * O que sai de um DEX: textos, tipos (classes), métodos chamados ou declarados ("Lpacote/Classe;" + nome) e as
     * classes do próprio app com a classe-mãe de cada uma.
     */
    data class Tables(
        val strings: List<String>, val types: List<String>, val methods: List<Pair<String, String>>, val classDefs: List<Pair<String, String>>,
        /** Texto de chave privada → classe que usa esse texto ("Lcom/x/Config;"), quando deu para achar. */
        val keyClasses: Map<String, String> = emptyMap(),
        /** Chamadas que o Retrofit declara (`@GET("v1/pix")`), com a interface onde estão (1.31.0). */
        val calls: List<ApiMap.Chamada> = emptyList(),
    )

    /** Uma chave privada inteira achada no app. [where] = "código" ou o nome do arquivo. */
    data class KeyFound(
        val where: String,
        val info: KeyLook.Info,
        /** Classe onde o texto da chave é usado ("com.empresa.Config"). null = arquivo ou não achei. */
        val cls: String?,
        /** true = código de biblioteca (de terceiros); false = do próprio app; null = não sei. */
        val library: Boolean?,
        /** O nome da classe ou do arquivo fala em teste/exemplo. */
        val testLike: Boolean,
        /** Nome do certificado do app que usa esta chave (a chave é de um serviço de verdade). */
        val cert: String?,
    )

    const val MAX_DEX_BYTES = 48L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
    private const val MAX_STRINGS = 400_000
    private const val MAX_LIB_BYTES = 32L * 1024 * 1024
    private const val MAX_LIBS_TOTAL = 96L * 1024 * 1024
    private const val MAX_EXTRA_URLS = 1500

    // ---------- ler o APK ----------

    /** Abre o APK, lê todos os DEX e olha os arquivos que vêm junto. null = não é um zip legível. */
    fun scan(apk: File, pkg: String? = null): Result? = runCatching {
        ZipFile(apk).use { z ->
            val entries = z.entries().asSequence().toList()
            val tables = mutableListOf<Tables>()
            val skipped = mutableListOf<String>()
            var total = 0L
            val dexes = entries.filter { !it.isDirectory && Regex("classes\\d*\\.dex").matches(it.name) }.sortedWith(compareBy({ it.name.length }, { it.name }))
            for (e in dexes) {
                val size = e.size
                if (size > MAX_DEX_BYTES || total + size > MAX_TOTAL_BYTES) { skipped += "${e.name} (grande demais)"; continue }
                val bytes = z.getInputStream(e).use { it.readBytes() }
                total += bytes.size
                val t = runCatching { read(bytes) }.getOrNull()
                if (t == null) skipped += "${e.name} (formato que não reconheci)" else tables += t
            }
            val names = entries.filter { !it.isDirectory }.map { it.name }
            // código escondido: DEX, JAR ou APK guardados em assets/ ou res/raw (o app carrega depois de instalado)
            val hidden = entries.filter { e ->
                !e.isDirectory && (e.name.startsWith("assets/") || e.name.startsWith("res/raw/")) && e.size in 64..MAX_DEX_BYTES &&
                    (e.name.endsWith(".dex") || e.name.endsWith(".jar") || e.name.endsWith(".apk") || magicOf(z, e)?.startsWith("dex\n") == true)
            }.map { it.name }
            // chaves e certificados guardados em arquivos do app (assets/ ou res/raw), não só no código
            val fileKeys = mutableListOf<Pair<String, String>>()
            val certs = mutableListOf<KeyLook.Cert>()
            val extraUrls = mutableListOf<Pair<String, String>>() // endereços fora do código: arquivos do app e bibliotecas nativas
            entries.asSequence()
                .filter { e -> !e.isDirectory && (e.name.startsWith("assets/") || e.name.startsWith("res/raw/")) && e.size in 100..256 * 1024 }
                .take(400)
                .forEach { e ->
                    val bytes = runCatching { z.getInputStream(e).use { it.readBytes() } }.getOrNull() ?: return@forEach
                    val text = bytes.toString(Charsets.ISO_8859_1)
                    if (fileKeys.size < 3 && privateKey(text) != null) fileKeys += e.name to text
                    if ("BEGIN CERTIFICATE" in text) certs += KeyLook.certsIn(text)
                    else if (Regex("\\.(cer|crt|der)$", RegexOption.IGNORE_CASE).containsMatchIn(e.name)) KeyLook.certOf(bytes)?.let { certs += it }
                    if (extraUrls.size < MAX_EXTRA_URLS) ApiMap.urlsIn(bytes, 100).forEach { extraUrls += it to "arquivo ${e.name.substringAfterLast('/')}" }
                }
            // bibliotecas nativas (.so): só os endereços escritos nelas, de uma arquitetura (as outras são cópias)
            val libs = entries.filter { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
            val abi = libs.map { it.name.split('/').getOrNull(1) }.distinct().let { a -> a.firstOrNull { it == "arm64-v8a" } ?: a.firstOrNull() }
            var libBytes = 0L
            libs.filter { it.name.split('/').getOrNull(1) == abi }.take(40).forEach { e ->
                if (e.size !in 1..MAX_LIB_BYTES || libBytes + e.size > MAX_LIBS_TOTAL || extraUrls.size >= MAX_EXTRA_URLS) return@forEach
                libBytes += e.size
                val bytes = runCatching { z.getInputStream(e).use { it.readBytes() } }.getOrNull() ?: return@forEach
                ApiMap.urlsIn(bytes, 200).forEach { extraUrls += it to "nativo ${e.name.substringAfterLast('/')}" }
            }
            judge(tables, names, hidden, skipped, fileKeys, pkg, certs, extraUrls.take(MAX_EXTRA_URLS))
        }
    }.getOrNull()

    private fun magicOf(z: ZipFile, e: java.util.zip.ZipEntry): String? = runCatching {
        if (e.size < 8) return null
        z.getInputStream(e).use { s -> ByteArray(4).also { s.read(it) } }.toString(Charsets.ISO_8859_1)
    }.getOrNull()

    // ---------- ler um DEX ----------

    private fun u4(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
        ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)
    private fun u2(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)

    /**
     * Lê as tabelas de um DEX (formato do Android: cabeçalho, string_ids, type_ids, method_ids, class_defs).
     * Confere cada posição antes de ler: arquivo quebrado ou de propósito estranho dá null, nunca trava.
     */
    fun read(b: ByteArray): Tables? {
        if (b.size < 0x70) return null
        if (!(b[0] == 'd'.code.toByte() && b[1] == 'e'.code.toByte() && b[2] == 'x'.code.toByte() && b[3] == '\n'.code.toByte())) return null
        if (u4(b, 0x28) != 0x12345678) return null // só little-endian
        fun ok(off: Int, count: Int, item: Int) = count >= 0 && off >= 0 && count.toLong() * item + off <= b.size
        val sSize = u4(b, 0x38); val sOff = u4(b, 0x3C)
        val tSize = u4(b, 0x40); val tOff = u4(b, 0x44)
        val mSize = u4(b, 0x58); val mOff = u4(b, 0x5C)
        val cSize = u4(b, 0x60); val cOff = u4(b, 0x64)
        if (!ok(sOff, sSize, 4) || !ok(tOff, tSize, 4) || !ok(mOff, mSize, 8) || !ok(cOff, cSize, 32)) return null
        if (sSize > MAX_STRINGS) return null
        val strings = ArrayList<String>(sSize)
        for (i in 0 until sSize) {
            var p = u4(b, sOff + i * 4)
            if (p < 0 || p >= b.size) return null
            // uleb128 com o tamanho em UTF-16 (não precisa: o texto termina no byte 0)
            var guard = 0
            while (p < b.size && (b[p].toInt() and 0x80) != 0 && guard < 5) { p++; guard++ }
            p++
            var end = p
            while (end < b.size && b[end] != 0.toByte()) end++
            if (end >= b.size) return null
            strings += String(b, p, end - p, Charsets.UTF_8)
        }
        fun str(i: Int) = strings.getOrNull(i) ?: ""
        val types = (0 until tSize).map { str(u4(b, tOff + it * 4)) }
        val methods = (0 until mSize).map { i ->
            val o = mOff + i * 8
            (types.getOrNull(u2(b, o)) ?: "") to str(u4(b, o + 4))
        }
        val classDefs = (0 until cSize).map { (types.getOrNull(u4(b, cOff + it * 32)) ?: "") to (types.getOrNull(u4(b, cOff + it * 32 + 8)) ?: "") }
        // onde a chave é usada: a classe cujo código carrega esse texto (const-string)
        val keyIdx = strings.indices.filter { "PRIVATE KEY" in strings[it] && privateKey(strings[it]) != null }.toSet()
        val keyClasses = if (keyIdx.isEmpty()) emptyMap() else runCatching { locate(b, keyIdx, cOff, cSize, types) }.getOrDefault(emptyMap())
            .mapKeys { strings[it.key] }
        // chamadas do Retrofit: as anotações @GET/@POST… dos métodos guardam o caminho da API
        val calls = if (types.none { it.startsWith("Lretrofit2/http/") || it.startsWith("Lretrofit/http/") }) emptyList()
            else runCatching { retrofit(b, cOff, cSize, types, strings, methods) }.getOrDefault(emptyList())
        // guarda só os textos que interessam (endereços, chaves, IPs…): um DEX grande tem centenas de milhares
        return Tables(strings.filter(::interesting), types, methods, classDefs, keyClasses, calls)
    }

    /** "Lretrofit2/http/GET;" → "GET". */
    private fun verbOf(type: String): String? =
        if (type.startsWith("Lretrofit2/http/") || type.startsWith("Lretrofit/http/")) type.substringAfterLast('/').removeSuffix(";")
            .takeIf { it in setOf("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS", "HTTP") } else null

    /** Pula um valor de anotação (encoded_value) e devolve a posição seguinte. */
    private fun skipValue(b: ByteArray, p0: Int, depth: Int = 0): Int {
        require(depth < 8 && p0 < b.size)
        val h = b[p0].toInt() and 0xff
        val t = h and 0x1f; val arg = h shr 5
        var p = p0 + 1
        when (t) {
            0x1c -> { val (n, q) = uleb(b, p); p = q; repeat(n) { p = skipValue(b, p, depth + 1) } }
            0x1d -> { val (_, q1) = uleb(b, p); val (n, q2) = uleb(b, q1); p = q2; repeat(n) { p = skipValue(b, uleb(b, p).second, depth + 1) } }
            0x1e, 0x1f -> Unit
            else -> p += arg + 1
        }
        require(p <= b.size)
        return p
    }

    /**
     * Lê as anotações dos métodos (annotations_directory → annotation_set → annotation_item) e guarda o caminho de
     * cada @GET/@POST/@HTTP do Retrofit. Só lê; confere cada posição; para em [ApiMap.MAX_CHAMADAS].
     */
    private fun retrofit(b: ByteArray, cOff: Int, cSize: Int, types: List<String>, strings: List<String>, methods: List<Pair<String, String>>): List<ApiMap.Chamada> {
        val out = ArrayList<ApiMap.Chamada>()
        fun inside(o: Int, n: Int) = o > 0 && o.toLong() + n <= b.size
        for (ci in 0 until cSize) {
            if (out.size >= ApiMap.MAX_CHAMADAS) break
            val dir = u4(b, cOff + ci * 32 + 20)
            if (!inside(dir, 16)) continue
            val fields = u4(b, dir + 4); val mCount = u4(b, dir + 8)
            if (fields < 0 || mCount <= 0 || fields > 100_000 || mCount > 100_000) continue
            var p = dir + 16 + fields * 8
            if (!inside(p, mCount * 8)) continue
            repeat(mCount) {
                val mIdx = u4(b, p); val set = u4(b, p + 4); p += 8
                if (!inside(set, 4)) return@repeat
                val n = u4(b, set)
                if (n !in 1..64 || !inside(set + 4, n * 4)) return@repeat
                for (k in 0 until n) runCatching {
                    val item = u4(b, set + 4 + k * 4)
                    if (!inside(item, 2)) return@runCatching
                    val (typeIdx, q1) = uleb(b, item + 1)
                    var verb = verbOf(types.getOrNull(typeIdx) ?: "") ?: return@runCatching
                    val (count, q2) = uleb(b, q1)
                    var q = q2
                    var path: String? = null
                    repeat(count) {
                        val (nameIdx, q3) = uleb(b, q)
                        val name = strings.getOrNull(nameIdx)
                        val h = b[q3].toInt() and 0xff
                        if ((h and 0x1f) == 0x17 && (name == "value" || name == "path" || name == "method")) {
                            val len = (h shr 5) + 1
                            require(inside(q3 + 1, len))
                            var idx = 0
                            for (j in 0 until len) idx = idx or ((b[q3 + 1 + j].toInt() and 0xff) shl (8 * j))
                            val v = strings.getOrNull(idx)
                            if (name == "method") { if (v != null) verb = v.uppercase().take(10) } else path = v
                        }
                        q = skipValue(b, q3)
                    }
                    val cls = methods.getOrNull(mIdx)?.first?.let(KeyLook::javaName) ?: ""
                    if (out.size < ApiMap.MAX_CHAMADAS) out += ApiMap.Chamada(verb, (path ?: "").ifBlank { "(endereço passado na hora)" }.take(120), cls)
                }
            }
        }
        return out
    }

    /** Lê um uleb128 em [p]: (valor, próxima posição). */
    private fun uleb(b: ByteArray, p0: Int): Pair<Int, Int> {
        var p = p0; var v = 0; var shift = 0
        while (p < b.size && shift <= 28) {
            val x = b[p++].toInt() and 0xff
            v = v or ((x and 0x7f) shl shift)
            if (x and 0x80 == 0) return v to p
            shift += 7
        }
        error("uleb128 quebrado")
    }

    /**
     * Procura no código de cada classe a instrução que carrega o texto (const-string 0x1a / const-string/jumbo 0x1b)
     * com um dos índices de [want]. Devolve índice do texto → classe. Só lê; confere cada posição.
     */
    private fun locate(b: ByteArray, want: Set<Int>, cOff: Int, cSize: Int, types: List<String>): Map<Int, String> {
        val out = HashMap<Int, String>()
        for (ci in 0 until cSize) {
            if (out.size == want.size) break
            val cls = types.getOrNull(u4(b, cOff + ci * 32)) ?: continue
            val dataOff = u4(b, cOff + ci * 32 + 24)
            if (dataOff <= 0 || dataOff >= b.size) continue
            var p = dataOff
            val (sf, p1) = uleb(b, p); val (inf, p2) = uleb(b, p1); val (dm, p3) = uleb(b, p2); val (vm, p4) = uleb(b, p3)
            p = p4
            repeat(sf + inf) { p = uleb(b, uleb(b, p).second).second }
            repeat(dm + vm) {
                p = uleb(b, p).second
                p = uleb(b, p).second
                val (codeOff, np) = uleb(b, p); p = np
                if (codeOff <= 0 || codeOff + 16 > b.size) return@repeat
                val n = u4(b, codeOff + 12)
                val start = codeOff + 16
                if (n <= 0 || start.toLong() + n.toLong() * 2 > b.size) return@repeat
                var j = 0
                while (j < n - 1) {
                    val at = start + j * 2
                    when (b[at].toInt() and 0xff) {
                        0x1a -> { val idx = u2(b, at + 2); if (idx in want) out.putIfAbsent(idx, cls) }
                        0x1b -> if (j < n - 2) { val idx = u4(b, at + 2); if (idx in want) out.putIfAbsent(idx, cls) }
                    }
                    j++
                }
            }
        }
        return out
    }

    private val secretHints = listOf("AKIA", "gh", "xox", "sk_live_", "AIza", "PRIVATE KEY", "BEGIN CERTIFICATE")

    /** Texto que algum sinal olha (o resto do DEX não precisa ficar na memória). */
    fun interesting(s: String): Boolean = s.length in 2..8000 && (
        "://" in s || s == "su" || s.endsWith("/su") ||
            (s.length <= 30 && s[0].isDigit() && s.count { it == '.' } == 3 && ':' in s) ||
            (s.length >= 20 && secretHints.any { it in s })
        )

    // ---------- o que procurar ----------

    private data class Api(val id: String, val cls: String, val names: Set<String>)

    private val apis = listOf(
        Api("sms_send", "Landroid/telephony/SmsManager;", setOf("sendTextMessage", "sendMultipartTextMessage", "sendDataMessage")),
        Api("a11y_act", "Landroid/accessibilityservice/AccessibilityService;", setOf("dispatchGesture", "performGlobalAction")),
        Api("a11y_act", "Landroid/view/accessibility/AccessibilityNodeInfo;", setOf("performAction")),
        Api("dyn_load", "Ldalvik/system/DexClassLoader;", setOf("<init>")),
        Api("dyn_load", "Ldalvik/system/InMemoryDexClassLoader;", setOf("<init>")),
        Api("admin", "Landroid/app/admin/DevicePolicyManager;", setOf("wipeData", "lockNow", "resetPassword", "resetPasswordWithToken")),
        Api("screen", "Landroid/media/projection/MediaProjectionManager;", setOf("createScreenCaptureIntent", "getMediaProjection")),
        Api("notif", "Landroid/service/notification/NotificationListenerService;", setOf("getActiveNotifications")),
        Api("exec", "Ljava/lang/Runtime;", setOf("exec")),
        Api("install", "Landroid/content/pm/PackageInstaller;", setOf("createSession")),
        Api("phone_id", "Landroid/telephony/TelephonyManager;", setOf("getDeviceId", "getImei", "getSubscriberId", "getLine1Number", "getSimSerialNumber")),
        Api("apps", "Landroid/content/pm/PackageManager;", setOf("getInstalledPackages", "getInstalledApplications")),
        Api("mic", "Landroid/media/AudioRecord;", setOf("<init>")),
        Api("mic", "Landroid/media/MediaRecorder;", setOf("setAudioSource")),
        Api("camera", "Landroid/hardware/camera2/CameraManager;", setOf("openCamera")),
        Api("camera", "Landroid/hardware/Camera;", setOf("open")),
        Api("location", "Landroid/location/LocationManager;", setOf("requestLocationUpdates", "getLastKnownLocation")),
        Api("location", "Lcom/google/android/gms/location/FusedLocationProviderClient;", setOf("getLastLocation", "requestLocationUpdates")),
        Api("clipboard", "Landroid/content/ClipboardManager;", setOf("getPrimaryClip")),
    )

    val trackerPrefixes = linkedMapOf(
        "Lcom/google/firebase/analytics/" to "Firebase Analytics", "Lcom/google/android/gms/ads/" to "Google AdMob",
        "Lcom/google/firebase/crashlytics/" to "Crashlytics", "Lcom/facebook/appevents/" to "Meta (Facebook) Analytics",
        "Lcom/facebook/ads/" to "Meta Audience Network", "Lcom/appsflyer/" to "AppsFlyer", "Lcom/adjust/sdk/" to "Adjust",
        "Lio/branch/" to "Branch", "Lcom/applovin/" to "AppLovin", "Lcom/unity3d/ads/" to "Unity Ads", "Lcom/mixpanel/" to "Mixpanel",
        "Lcom/amplitude/" to "Amplitude", "Lcom/onesignal/" to "OneSignal", "Lio/sentry/" to "Sentry",
        "Lcom/bytedance/sdk/openadsdk/" to "Pangle (TikTok)", "Lcom/ironsource/" to "ironSource", "Lcom/clevertap/" to "CleverTap",
        "Lcom/huawei/hms/analytics/" to "Huawei Analytics", "Lcom/yandex/metrica/" to "AppMetrica (Yandex)",
        "Lcom/microsoft/appcenter/analytics/" to "App Center", "Lcom/segment/analytics/" to "Segment", "Lcom/braze/" to "Braze",
        "Lcom/moengage/" to "MoEngage", "Lcom/inmobi/" to "InMobi", "Lcom/vungle/" to "Vungle", "Lcom/chartboost/" to "Chartboost",
        "Lcom/startapp/" to "Start.io", "Lcom/flurry/" to "Flurry",
    )

    private val packerMarks = listOf(
        "Lcom/secneo/", "Lcom/qihoo/util/", "Lcom/tencent/StubShell/", "Lcom/bangcle/", "Lcom/ijiami/", "Lcom/baidu/protect/",
    )
    private val packerLibs = listOf("libjiagu", "libsecexe", "libDexHelper", "libshell", "libprotectClass", "libexec.so", "libSecShell")

    /** Endereços que só são nomes de padrão (XML, Android), não conexão. */
    private val namespaceHosts = setOf(
        "schemas.android.com", "www.w3.org", "w3.org", "xml.org", "ns.adobe.com", "apache.org", "xml.apache.org", "purl.org",
        "schemas.microsoft.com", "www.apache.org", "localhost", "127.0.0.1", "example.com", "www.example.com", "schemas.xmlsoap.org",
        "ns.google.com", "www.android.com",
    )

    private val urlRx = Regex("https?://[^\\s\"'<>\\\\]{3,200}", RegexOption.IGNORE_CASE)
    private val ipRx = Regex("^(?:https?://)?((?:\\d{1,3}\\.){3}\\d{1,3})(?::\\d{1,5})?(?:/.*)?$")
    /** "45.33.12.7:8080": IP com porta fora de um endereço. */
    private val ipPortRx = Regex("^((?:\\d{1,3}\\.){3}\\d{1,3}):\\d{1,5}$")

    private data class Secret(val id: String, val level: Level, val label: String, val rx: Regex)
    private val secrets = listOf(
        Secret("key_aws", Level.MEDIUM, "Chave da AWS no código", Regex("\\bAKIA[0-9A-Z]{16}\\b")),
        Secret("key_github", Level.MEDIUM, "Token do GitHub no código", Regex("\\bgh[pousr]_[A-Za-z0-9]{36}\\b")),
        Secret("key_slack", Level.MEDIUM, "Token do Slack no código", Regex("\\bxox[baprs]-[0-9A-Za-z-]{10,}")),
        Secret("key_stripe", Level.MEDIUM, "Chave de pagamento (Stripe) no código", Regex("\\bsk_live_[0-9a-zA-Z]{24,}")),
        Secret("key_google", Level.INFO, "Chave do Google no código (comum em apps; precisa ser restrita)", Regex("\\bAIza[0-9A-Za-z\\-_]{35}\\b")),
    )

    private val pemRx = Regex("-----BEGIN ((?:RSA |EC |DSA |OPENSSH |ENCRYPTED )?PRIVATE KEY)-----([A-Za-z0-9+/=\\s]{120,})")

    /**
     * Chave privada DE VERDADE: o cabeçalho com o bloco da chave depois (120+ caracteres em base64).
     * Só o cabeçalho é texto normal de biblioteca de criptografia (ela guarda a linha para reconhecer chaves) e não conta.
     * Devolve o tipo e o tamanho ("RSA · ~1,2 KB"), nunca um pedaço da chave.
     */
    fun privateKey(s: String): String? {
        val m = pemRx.find(s) ?: return null
        val body = m.groupValues[2].count { !it.isWhitespace() && it != '=' }
        if (body < 120) return null
        val type = when (m.groupValues[1].substringBefore(" PRIVATE")) {
            "RSA" -> "RSA"; "EC" -> "EC"; "DSA" -> "DSA"; "OPENSSH" -> "OpenSSH"; "ENCRYPTED" -> "cifrada com senha"
            else -> "PKCS#8"
        }
        val bytes = body * 3 / 4
        val size = if (bytes >= 1024) "~%.1f KB".format(java.util.Locale("pt", "BR"), bytes / 1024.0) else "~$bytes bytes"
        return "$type · $size"
    }

    /** "AKIAABCD…XY": mostra só o começo e o fim. */
    fun mask(s: String): String = if (s.length <= 10) s.take(3) + "…" else s.take(6) + "…" + s.takeLast(2)

    fun host(url: String): String? = runCatching {
        val rest = url.substringAfter("://")
        rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':').lowercase().trimEnd('.')
    }.getOrNull()?.takeIf { it.isNotBlank() && it.length <= 120 && it.contains('.') && it.all { c -> c.isLetterOrDigit() || c == '.' || c == '-' } }

    /** DNS públicos conhecidos (Cloudflare, Google, Quad9, OpenDNS): normal aparecerem no código. */
    private val knownIps = setOf("1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9", "149.112.112.112", "208.67.222.222", "208.67.220.220")

    private fun publicIp(ip: String): Boolean {
        if (ip in knownIps) return false
        val p = ip.split('.').map { it.toIntOrNull() ?: return false }
        if (p.any { it > 255 }) return false
        return !(p[0] == 10 || p[0] == 127 || p[0] == 0 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) ||
            (p[0] == 169 && p[1] == 254) || p[0] >= 224)
    }

    // ---------- juntar e dar o veredito ----------

    fun judge(
        tables: List<Tables>, files: List<String>, hidden: List<String>, skipped: List<String> = emptyList(),
        fileKeys: List<Pair<String, String>> = emptyList(), pkg: String? = null, fileCerts: List<KeyLook.Cert> = emptyList(),
        extraUrls: List<Pair<String, String>> = emptyList(),
    ): Result {
        val ids = mutableSetOf<String>()
        val methodsByClass = HashMap<String, MutableSet<String>>()
        for (t in tables) for ((cls, name) in t.methods) methodsByClass.getOrPut(cls) { HashSet() } += name
        for (a in apis) if (methodsByClass[a.cls]?.any { it in a.names } == true) ids += a.id

        val types = tables.flatMap { it.types }.toHashSet()
        val classDefs = tables.flatMap { it.classDefs }.map { it.first }
        val supers = tables.flatMap { it.classDefs }.map { it.second }.toHashSet()
        // androidx e outras bibliotecas chamam a acessibilidade e as notificações sem ser um serviço: só vale com o serviço no código
        if ("Landroid/accessibilityservice/AccessibilityService;" !in supers) ids -= "a11y_act"
        if ("Landroid/service/notification/NotificationListenerService;" !in supers) ids -= "notif"
        val hosts = linkedMapOf<String, Boolean>() // host → só por http (sem cadeado)
        val ips = linkedSetOf<String>()
        val found = mutableListOf<Finding>()
        val seenSecret = mutableSetOf<String>()
        val keyTexts = mutableListOf<Pair<String, String?>>()
        val certs = fileCerts.toMutableList()
        var exec_su = false
        var smsUri = false; var contactsUri = false; var callLogUri = false
        var telegram = false; var discord = false
        val codeUrls = ArrayList<Pair<String, String>>()

        for (t in tables) for (s in t.strings) {
            if (s.length < 2 || s.length > 8000) continue
            if (s == "su" || s.endsWith("/bin/su") || s.endsWith("/xbin/su")) exec_su = true
            if (s.startsWith("content://sms")) smsUri = true
            if (s.startsWith("content://com.android.contacts")) contactsUri = true
            if (s.startsWith("content://call_log")) callLogUri = true
            if ("api.telegram.org/bot" in s) telegram = true
            if ("discord.com/api/webhooks" in s || "discordapp.com/api/webhooks" in s) discord = true
            if ("://" in s && codeUrls.size < 3000) ApiMap.urls(s).forEach { codeUrls += it to "código" }
            if ("://" in s) for (m in urlRx.findAll(s)) {
                val u = m.value
                val ip = ipRx.find(u)?.groupValues?.get(1)
                if (ip != null) { if (publicIp(ip)) ips += ip; continue }
                val h = host(u) ?: continue
                if (h in namespaceHosts || h.endsWith(".example.com") || h.endsWith(".local")) continue
                val plain = u.startsWith("http://", ignoreCase = true)
                hosts[h] = (hosts[h] ?: true) && plain
            } else if (':' in s && s.length <= 30) ipPortRx.find(s)?.groupValues?.get(1)?.let { if (publicIp(it)) ips += it }
            // "2.5.29.17" sozinho não conta: é número de identificação de certificado (OID), não IP
            if ("PRIVATE KEY" in s && keyTexts.size < 5 && privateKey(s) != null) keyTexts += s to t.keyClasses[s]
            if ("BEGIN CERTIFICATE" in s) certs += KeyLook.certsIn(s)
            if (s.length >= 20) for (sec in secrets) sec.rx.find(s)?.let { m ->
                if (seenSecret.add(sec.id)) found += Finding(sec.id, sec.level, sec.label, mask(m.value))
            }
        }
        if (smsUri) ids += "sms_read"
        if (contactsUri || types.any { it.startsWith("Landroid/provider/ContactsContract") }) ids += "contacts"
        if (callLogUri) ids += "call_log"
        if (types.any { it.startsWith("Landroid/provider/Telephony\$Sms") }) ids += "sms_read"

        // o que o código faz
        fun add(id: String, level: Level, title: String, detail: String = "") { if (id in ids) found += Finding(id, level, title, detail) }
        add("sms_send", Level.HIGH, "Manda SMS pelo código", "pode mandar mensagem paga ou repassar códigos sem você ver")
        add("sms_read", Level.HIGH, "Lê suas mensagens SMS", "códigos de banco chegam por SMS")
        add("a11y_act", Level.HIGH, "Age sozinho pela acessibilidade", "toca na tela e aperta botões no seu lugar")
        add("admin", Level.HIGH, "Pode travar ou apagar o aparelho", "usa os poderes de administrador")
        // muitas bibliotecas (ex.: Google Play) carregam código assim; com código escondido dentro, é sinal forte
        add("dyn_load", if (hidden.isNotEmpty()) Level.HIGH else Level.INFO, "Carrega código depois de instalado", "o que roda pode não ser o que foi analisado")
        add("screen", Level.MEDIUM, "Pode gravar a tela", "")
        add("notif", Level.MEDIUM, "Lê suas notificações", "inclusive códigos que chegam por notificação")
        add("call_log", Level.MEDIUM, "Lê o histórico de ligações", "")
        add("install", Level.MEDIUM, "Instala outros apps", "")
        add("phone_id", Level.MEDIUM, "Lê o número ou o IMEI do chip", "identifica o aparelho para sempre")
        if ("exec" in ids) found += if (exec_su) Finding("exec", Level.MEDIUM, "Roda comandos do sistema e procura root", "")
            else Finding("exec", Level.INFO, "Roda comandos do sistema", "")
        add("apps", Level.INFO, "Lista os apps instalados", "")
        add("contacts", Level.INFO, "Lê seus contatos", "")
        add("mic", Level.INFO, "Grava áudio", "")
        add("camera", Level.INFO, "Usa a câmera", "")
        add("location", Level.INFO, "Pega a localização", "")
        add("clipboard", Level.INFO, "Lê a área de transferência", "")
        // chaves privadas inteiras: tipo, força, impressão digital, onde e se combinam com um certificado do app
        val certByFp = certs.associateBy { it.fingerprint }
        val keys = (keyTexts.map { (text, cls) -> Triple("código", text, cls) } + fileKeys.map { (name, text) -> Triple(name, text, null) })
            .distinctBy { it.second.hashCode() }
            .mapNotNull { (where, text, cls) ->
                val info = KeyLook.inspect(text) ?: return@mapNotNull null
                val lib = cls?.let { KeyLook.inLibrary(it, pkg) }
                KeyFound(where, info, cls?.let(KeyLook::javaName), lib, KeyLook.looksTest(cls ?: where), info.fingerprint?.let { certByFp[it]?.subject })
            }
        keys.forEach { k ->
            val inFile = k.where != "código"
            val (id, level, title) = when {
                k.cert != null -> Triple("key_cert", Level.HIGH, "Chave privada do certificado \"${k.cert}\" dentro do app")
                k.library == true && k.testLike -> Triple("key_lib", Level.INFO, "Chave de exemplo dentro de biblioteca")
                k.library == true -> Triple("key_lib", Level.MEDIUM, "Chave privada dentro de biblioteca de terceiros")
                k.info.encrypted -> Triple("key_locked", Level.MEDIUM, "Chave privada protegida por senha no app")
                inFile -> Triple("key_file", Level.HIGH, "Chave privada guardada num arquivo do app")
                else -> Triple("key_private", Level.HIGH, "Chave privada guardada no código")
            }
            val detail = listOfNotNull(
                k.info.label, k.info.weak?.let { "⚠️ $it" }, KeyLook.short(k.info.fingerprint)?.let { "SHA-256 $it" },
                if (inFile) k.where.substringAfterLast('/') else k.cls?.let { "em $it" + when (k.library) { true -> " (biblioteca)"; false -> " (código do app)"; null -> "" } },
                if (k.testLike) "parece de teste" else null,
            ).joinToString(" · ")
            found += Finding(id, level, title, detail)
        }
        if (hidden.isNotEmpty()) found += Finding("hidden", Level.HIGH, "Traz código escondido dentro", hidden.take(3).joinToString { it.substringAfterLast('/') })
        if (telegram) found += Finding("telegram", Level.HIGH, "Manda dados para um robô do Telegram", "canal muito usado por golpe para levar dados")
        if (discord) found += Finding("discord", Level.HIGH, "Manda dados para um webhook do Discord", "canal muito usado por golpe para levar dados")
        if (ips.isNotEmpty()) found += Finding("ip", Level.MEDIUM, "Fala direto com IP, sem nome de site", ips.take(3).joinToString())
        val plainHosts = hosts.filter { it.value }.keys
        if (plainHosts.isNotEmpty()) found += Finding("http", Level.INFO, "Endereços sem cadeado (http) no código", plainHosts.take(3).joinToString())
        // APIs do app (1.31.0): código + arquivos + bibliotecas nativas + Retrofit
        val apis = ApiMap.montar(codeUrls + extraUrls, tables.flatMap { it.calls }, types.any { it.startsWith("Lretrofit2/") || it.startsWith("Lretrofit/") }, pkg)
        apis.servidores.filter { it.segredos.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { s ->
            found += Finding("api_secret", Level.MEDIUM, "Link de API com chave ou senha escrita no app", s.take(3).joinToString { "${it.host} (${it.segredos.joinToString("/")})" })
        }

        // embalagem e ofuscação
        val libs = files.filter { it.startsWith("lib/") && it.endsWith(".so") }.map { it.substringAfterLast('/') }.distinct()
        val packed = packerMarks.any { m -> types.any { it.startsWith(m) } } || libs.any { l -> packerLibs.any { l.startsWith(it) } }
        if (packed) found += Finding("packer", Level.MEDIUM, "Embalado com protetor (packer)", "esconde o código de verdade; parte do que ele faz não aparece aqui")
        val own = classDefs.filter { c -> listOf("Landroid/", "Landroidx/", "Lkotlin/", "Lkotlinx/", "Ljava/", "Lcom/google/", "Lorg/").none { c.startsWith(it) } }
        val short = own.count { c -> c.removeSuffix(";").substringAfterLast('/').length <= 2 }
        if (own.size >= 50 && short * 100 / own.size >= 40) found += Finding("obfuscated", Level.INFO, "Código ofuscado (nomes embaralhados)", "comum em app de loja; dificulta a análise")
        if (libs.isNotEmpty()) found += Finding("native", Level.INFO, "Tem código nativo (${libs.size} bibliotecas .so)", "essa parte o Raio-X não lê por dentro")

        val trackers = trackerPrefixes.filter { (p, _) -> types.any { it.startsWith(p) } }.values.distinct()

        val has = { id: String -> found.any { it.id == id } }
        // combinações de golpe bancário (carregar código sozinho não conta: muitas bibliotecas fazem)
        val alarm = (has("sms_send") && has("a11y_act")) || has("telegram") || has("discord") ||
            (has("hidden") && has("dyn_load")) || (has("a11y_act") && has("screen") && (has("sms_read") || has("notif")))

        val order = compareBy<Finding> { it.level.ordinal }
        return Result(
            dexFiles = tables.size,
            classes = classDefs.size,
            methods = tables.sumOf { it.methods.size },
            findings = found.sortedWith(order),
            hosts = hosts.keys.toList().sortedBy { it }.take(40),
            trackers = trackers,
            nativeLibs = libs.take(20),
            alarm = alarm,
            skipped = skipped,
            keys = keys,
            certs = certs.distinctBy { it.fingerprint }.take(20),
            apis = apis,
        )
    }

    /** As linhas do cartão: um resumo e os achados mais fortes primeiro. */
    fun rows(r: Result): List<Pair<String, String>> = buildList {
        val icon = { l: Level -> when (l) { Level.HIGH -> "🚨"; Level.MEDIUM -> "⚠️"; Level.INFO -> "ℹ️" } }
        add("Por dentro" to "${r.dexFiles} DEX · ${r.classes} classes · ${r.methods} métodos")
        if (r.alarm) add("🚨 Por dentro" to "combinação típica de golpe")
        r.findings.forEach { f -> add("${icon(f.level)} ${f.title}" to f.detail) }
        if (r.trackers.isNotEmpty()) add("Rastreadores (${r.trackers.size})" to r.trackers.take(8).joinToString())
        if (r.apis.servidores.isNotEmpty()) add("APIs (${r.apis.servidores.size} servidores)" to r.apis.servidores.take(6).joinToString { it.host })
        else if (r.hosts.isNotEmpty()) add("Endereços (${r.hosts.size})" to r.hosts.take(8).joinToString())
        if (r.apis.chamadas.isNotEmpty()) add("Chamadas no código (${r.apis.chamadas.size})" to r.apis.chamadas.take(3).joinToString { ApiMap.linha(it) })
        if (r.nativeLibs.isNotEmpty()) add("Bibliotecas nativas" to r.nativeLibs.take(6).joinToString())
        r.skipped.forEach { add("Não li" to it) }
    }
}
