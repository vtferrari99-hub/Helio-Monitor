package com.coffeelabs.monitor.data

/**
 * "Valide o app X", parte 3: o que tem DENTRO do app. Lê a tabela de textos do código (arquivos .dex do APK instalado)
 * e acha kits de terceiros conhecidos (anúncio, rastreio, notificações, erros, login, pagamentos) e os endereços de
 * servidor escritos no código. Também diz de quem é um endereço (Meta, Google, Amazon…), para o raio-X de rede.
 * Lógica pura (sem Android), para dar para testar. Nada sai do celular.
 *
 * Limite: mostra o que o app CONSEGUE chamar, não prova que chamou. Apps que compactam parte do código
 * (alguns apps grandes) mostram só o que dá para ler.
 */
object ApiScanLogic {

    /** Um kit de terceiros. [family] junta variações do mesmo dono (o kit geral some quando aparece um específico). */
    data class Sdk(val name: String, val kind: String, val family: String)

    data class Result(
        val sdks: List<Sdk>,
        /** Endereços de servidor no código, do mais citado ao menos citado. */
        val hosts: List<String>,
        val dexRead: Int,
        val strings: Int,
        /** Parte do código não deu para ler (compactada ou grande demais). */
        val partial: Boolean,
    )

    const val ADS = "Anúncio"
    const val TRACK = "Rastreio"
    const val PUSH = "Notificações"
    const val CRASH = "Erros"
    const val LOGIN = "Login"
    const val PAY = "Pagamentos"
    const val CLOUD = "Nuvem"

    /** Prefixo da classe no código → kit. Do mais específico ao mais geral dentro de cada família. */
    val CATALOG: List<Pair<String, Sdk>> = listOf(
        // anúncio
        "Lcom/google/android/gms/ads/" to Sdk("Google AdMob", ADS, "google-ads"),
        "Lcom/facebook/ads/" to Sdk("Meta Audience Network", ADS, "meta"),
        "Lcom/applovin/" to Sdk("AppLovin", ADS, "applovin"),
        "Lcom/unity3d/ads/" to Sdk("Unity Ads", ADS, "unity"),
        "Lcom/unity3d/services/" to Sdk("Unity Ads", ADS, "unity"),
        "Lcom/ironsource/" to Sdk("ironSource", ADS, "ironsource"),
        "Lcom/mbridge/" to Sdk("Mintegral", ADS, "mintegral"),
        "Lcom/bytedance/sdk/openadsdk/" to Sdk("Pangle (TikTok)", ADS, "bytedance"),
        "Lcom/vungle/" to Sdk("Vungle", ADS, "vungle"),
        "Lcom/chartboost/" to Sdk("Chartboost", ADS, "chartboost"),
        "Lcom/inmobi/" to Sdk("InMobi", ADS, "inmobi"),
        "Lcom/startapp/" to Sdk("Start.io", ADS, "startapp"),
        "Lcom/yandex/mobile/ads/" to Sdk("Yandex Ads", ADS, "yandex"),
        "Lcom/smaato/" to Sdk("Smaato", ADS, "smaato"),
        "Lcom/fyber/" to Sdk("Fyber", ADS, "fyber"),
        "Lcom/my/target/" to Sdk("myTarget", ADS, "mytarget"),
        "Lcom/criteo/" to Sdk("Criteo", ADS, "criteo"),
        "Lcom/taboola/" to Sdk("Taboola", ADS, "taboola"),
        "Lcom/huawei/hms/ads/" to Sdk("Huawei Ads", ADS, "huawei"),
        // rastreio / análise de uso
        "Lcom/appsflyer/" to Sdk("AppsFlyer", TRACK, "appsflyer"),
        "Lcom/adjust/sdk/" to Sdk("Adjust", TRACK, "adjust"),
        "Lcom/kochava/" to Sdk("Kochava", TRACK, "kochava"),
        "Lio/branch/" to Sdk("Branch", TRACK, "branch"),
        "Lcom/google/firebase/analytics/" to Sdk("Firebase Analytics", TRACK, "firebase"),
        "Lcom/google/android/gms/measurement/" to Sdk("Google Analytics", TRACK, "google-analytics"),
        "Lcom/google/android/gms/analytics/" to Sdk("Google Analytics", TRACK, "google-analytics"),
        "Lcom/facebook/appevents/" to Sdk("Meta App Events", TRACK, "meta"),
        "Lcom/amplitude/" to Sdk("Amplitude", TRACK, "amplitude"),
        "Lcom/mixpanel/" to Sdk("Mixpanel", TRACK, "mixpanel"),
        "Lcom/segment/analytics/" to Sdk("Segment", TRACK, "segment"),
        "Lcom/clevertap/" to Sdk("CleverTap", TRACK, "clevertap"),
        "Lcom/braze/" to Sdk("Braze", TRACK, "braze"),
        "Lcom/appboy/" to Sdk("Braze", TRACK, "braze"),
        "Lcom/moengage/" to Sdk("MoEngage", TRACK, "moengage"),
        "Lcom/flurry/" to Sdk("Flurry", TRACK, "flurry"),
        "Lcom/comscore/" to Sdk("comScore", TRACK, "comscore"),
        "Lcom/microsoft/clarity/" to Sdk("Microsoft Clarity", TRACK, "clarity"),
        "Lcom/hotjar/" to Sdk("Hotjar", TRACK, "hotjar"),
        "Lcom/smartlook/" to Sdk("Smartlook", TRACK, "smartlook"),
        "Lcom/uxcam/" to Sdk("UXCam", TRACK, "uxcam"),
        "Lcom/newrelic/" to Sdk("New Relic", TRACK, "newrelic"),
        "Lcom/datadog/" to Sdk("Datadog", TRACK, "datadog"),
        // notificações
        "Lcom/google/firebase/messaging/" to Sdk("Firebase Messaging", PUSH, "firebase"),
        "Lcom/onesignal/" to Sdk("OneSignal", PUSH, "onesignal"),
        // erros
        "Lcom/google/firebase/crashlytics/" to Sdk("Crashlytics", CRASH, "firebase"),
        "Lio/sentry/" to Sdk("Sentry", CRASH, "sentry"),
        "Lcom/bugsnag/" to Sdk("Bugsnag", CRASH, "bugsnag"),
        "Lcom/instabug/" to Sdk("Instabug", CRASH, "instabug"),
        // login
        "Lcom/facebook/login/" to Sdk("Login com Facebook", LOGIN, "meta"),
        "Lcom/google/android/gms/auth/" to Sdk("Login com Google", LOGIN, "google-auth"),
        // pagamentos
        "Lcom/android/billingclient/" to Sdk("Google Play Billing", PAY, "play-billing"),
        "Lcom/stripe/" to Sdk("Stripe", PAY, "stripe"),
        "Lcom/mercadopago/" to Sdk("Mercado Pago", PAY, "mercadopago"),
        "Lcom/paypal/" to Sdk("PayPal", PAY, "paypal"),
        // gerais (só aparecem quando nenhum específico da mesma família apareceu)
        "Lcom/facebook/" to Sdk("Meta (Facebook SDK)", CLOUD, "meta"),
        "Lcom/google/firebase/" to Sdk("Firebase (Google)", CLOUD, "firebase"),
        "Lcom/huawei/hms/" to Sdk("Huawei Mobile Services", CLOUD, "huawei"),
        "Lcom/tencent/" to Sdk("Tencent", CLOUD, "tencent"),
    )

    /** Kits gerais (o último de cada família no catálogo). */
    private val generalNames = setOf("Meta (Facebook SDK)", "Firebase (Google)", "Huawei Mobile Services", "Tencent")

    /** Endereços que aparecem em quase todo app e não são servidores dele (esquemas, padrões, exemplos). */
    private val noise = setOf(
        "schemas.android.com", "www.w3.org", "w3.org", "xmlpull.org", "www.xmlpull.org", "apache.org", "www.apache.org", "ns.adobe.com",
        "json-schema.org", "purl.org", "xml.org", "www.example.com", "example.com", "example.org", "localhost", "schema.org", "java.sun.com",
        "xml.apache.org", "javax.xml.xmlconstants", "www.slf4j.org", "relaxng.org", "www.relaxng.org", "jabber.org", "www.wapforum.org",
        "developer.android.com", "android.googlesource.com", "issuetracker.google.com", "goo.gl", "github.com", "www.github.com", "stackoverflow.com",
        "creativecommons.org", "www.apple.com", "ns.android.com", "sun.com", "openoffice.org", "www.openmobilealliance.org", "openmobilealliance.org",
    )

    private val hostRx = Regex("(?:https?|wss?)://([A-Za-z0-9.-]+\\.[A-Za-z]{2,})")

    /** Endereços de servidor citados num texto do código. */
    fun hostsIn(s: String): List<String> = hostRx.findAll(s).map { it.groupValues[1].lowercase().trimEnd('.') }
        .filter { h -> h !in noise && !h.endsWith(".example.com") && !h.startsWith("www.w3.") && h.count { it == '.' } >= 1 && h.length <= 80 }
        .toList()

    // ---------- tabela de textos do .dex ----------

    private fun u32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    /**
     * Cada texto da tabela de textos de um .dex (só a parte em ASCII interessa: nomes de classe e endereços).
     * Arquivo que não é .dex ou corrompido: não chama [each] e devolve 0.
     */
    fun dexStrings(dex: ByteArray, each: (String) -> Unit): Int {
        if (dex.size < 0x70 || dex[0] != 'd'.code.toByte() || dex[1] != 'e'.code.toByte() || dex[2] != 'x'.code.toByte()) return 0
        val size = u32(dex, 0x38)
        val off = u32(dex, 0x3C)
        if (size <= 0 || off <= 0 || off.toLong() + size.toLong() * 4 > dex.size) return 0
        var n = 0
        for (i in 0 until size) {
            var p = u32(dex, off + i * 4)
            if (p <= 0 || p >= dex.size) continue
            // tamanho (uleb128, em unidades UTF-16): só pula
            var guard = 0
            while (p < dex.size && (dex[p].toInt() and 0x80) != 0 && guard < 5) { p++; guard++ }
            p++
            val start = p
            while (p < dex.size && dex[p] != 0.toByte() && p - start < 2048) p++
            if (p > start) {
                each(String(dex, start, p - start, Charsets.ISO_8859_1))
                n++
            }
        }
        return n
    }

    /** Junta o que achou em vários .dex. [partial] = sabia de antemão que parte do código ficou de fora. */
    fun scan(dexes: Sequence<ByteArray>, partial: Boolean = false): Result {
        val found = LinkedHashMap<String, Sdk>()
        val hostCount = HashMap<String, Int>()
        var dexRead = 0
        var strings = 0
        for (dex in dexes) {
            val n = dexStrings(dex) { s ->
                if (s.length > 4 && s[0] == 'L' && (s.startsWith("Lcom/") || s.startsWith("Lio/"))) {
                    for ((prefix, sdk) in CATALOG) if (s.startsWith(prefix)) { found.putIfAbsent(sdk.name, sdk); break }
                } else if ("://" in s) {
                    hostsIn(s).forEach { h -> hostCount[h] = (hostCount[h] ?: 0) + 1 }
                }
            }
            if (n > 0) dexRead++
            strings += n
        }
        // o geral da família some quando um específico apareceu (ex.: "Firebase (Google)" com "Crashlytics")
        val sdks = found.values.filter { s -> s.name !in generalNames || found.values.none { it.family == s.family && it.name !in generalNames } }
            .distinctBy { it.name }
        val hosts = hostCount.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
        return Result(sdks, hosts, dexRead, strings, partial || dexRead == 0)
    }

    /** Kits juntos por tipo, na ordem que mais importa para a sua privacidade. */
    fun byKind(sdks: List<Sdk>): List<Pair<String, List<String>>> =
        listOf(ADS, TRACK, LOGIN, PUSH, CRASH, PAY, CLOUD).mapNotNull { k -> sdks.filter { it.kind == k }.map { it.name }.takeIf { it.isNotEmpty() }?.let { k to it } }

    // ---------- de quem é um endereço ----------

    private val domainOwners: List<Pair<String, String>> = listOf(
        "facebook.com" to "Meta", "facebook.net" to "Meta", "fbcdn.net" to "Meta", "fbsbx.com" to "Meta", "instagram.com" to "Meta", "cdninstagram.com" to "Meta",
        "whatsapp.net" to "Meta", "whatsapp.com" to "Meta", "threads.net" to "Meta", "meta.com" to "Meta",
        "googleapis.com" to "Google", "google.com" to "Google", "gstatic.com" to "Google", "googleusercontent.com" to "Google", "googlevideo.com" to "Google",
        "gvt1.com" to "Google", "gvt2.com" to "Google", "ggpht.com" to "Google", "youtube.com" to "Google", "ytimg.com" to "Google",
        "doubleclick.net" to "Google (anúncios)", "googlesyndication.com" to "Google (anúncios)", "googleadservices.com" to "Google (anúncios)",
        "app-measurement.com" to "Google (análise de uso)", "google-analytics.com" to "Google (análise de uso)", "crashlytics.com" to "Google (erros)",
        "firebaseio.com" to "Google (Firebase)", "firebaseinstallations.googleapis.com" to "Google (Firebase)",
        "amazonaws.com" to "Amazon (AWS)", "cloudfront.net" to "Amazon (AWS)", "amazon.com" to "Amazon",
        "cloudflare.com" to "Cloudflare", "cloudflare-dns.com" to "Cloudflare",
        "akamai.net" to "Akamai", "akamaized.net" to "Akamai", "akamaihd.net" to "Akamai", "edgekey.net" to "Akamai", "edgesuite.net" to "Akamai",
        "microsoft.com" to "Microsoft", "live.com" to "Microsoft", "msn.com" to "Microsoft", "azure.com" to "Microsoft", "azureedge.net" to "Microsoft", "windows.net" to "Microsoft",
        "tiktokv.com" to "TikTok (ByteDance)", "tiktok.com" to "TikTok (ByteDance)", "byteoversea.com" to "TikTok (ByteDance)", "ibytedtos.com" to "TikTok (ByteDance)",
        "pangle.io" to "TikTok (anúncios)", "pangleglobal.com" to "TikTok (anúncios)",
        "apple.com" to "Apple", "icloud.com" to "Apple", "samsung.com" to "Samsung", "samsungcloud.com" to "Samsung", "samsungapps.com" to "Samsung",
        "spotify.com" to "Spotify", "scdn.co" to "Spotify", "nflxvideo.net" to "Netflix", "netflix.com" to "Netflix",
        "appsflyer.com" to "AppsFlyer (rastreio)", "appsflyersdk.com" to "AppsFlyer (rastreio)", "adjust.com" to "Adjust (rastreio)", "branch.io" to "Branch (rastreio)",
        "unity3d.com" to "Unity", "applovin.com" to "AppLovin (anúncios)", "applvn.com" to "AppLovin (anúncios)", "onesignal.com" to "OneSignal", "sentry.io" to "Sentry (erros)",
    )

    /** Começos de endereço numérico (IPv4) conhecidos. */
    private val ipOwners: List<Pair<String, String>> = listOf(
        "157.240." to "Meta", "31.13." to "Meta", "69.171." to "Meta", "66.220." to "Meta", "129.134." to "Meta", "102.132." to "Meta",
        "179.60.192." to "Meta", "179.60.193." to "Meta", "179.60.194." to "Meta", "179.60.195." to "Meta", "185.60.216." to "Meta", "185.60.217." to "Meta",
        "142.250." to "Google", "142.251." to "Google", "172.217." to "Google", "216.58." to "Google", "172.253." to "Google", "74.125." to "Google",
        "173.194." to "Google", "64.233." to "Google", "209.85." to "Google", "108.177." to "Google", "216.239." to "Google",
        "34." to "Google Cloud", "35." to "Google Cloud",
        "104.16." to "Cloudflare", "104.17." to "Cloudflare", "104.18." to "Cloudflare", "104.19." to "Cloudflare", "104.20." to "Cloudflare", "104.21." to "Cloudflare",
        "172.64." to "Cloudflare", "172.65." to "Cloudflare", "172.66." to "Cloudflare", "172.67." to "Cloudflare", "162.158." to "Cloudflare", "1.1.1.1" to "Cloudflare",
        "17." to "Apple",
        "8.8.8.8" to "Google (DNS)", "8.8.4.4" to "Google (DNS)",
    )

    /** De quem é o endereço (nome ou número). null = não reconheço. */
    fun owner(host: String): String? {
        val h = host.lowercase().trimEnd('.')
        if (h.isEmpty()) return null
        if (h[0].isDigit() && h.all { it.isDigit() || it == '.' }) return ipOwners.firstOrNull { h.startsWith(it.first) || h == it.first }?.second
        return domainOwners.firstOrNull { (d, _) -> h == d || h.endsWith(".$d") }?.second
    }
}
