package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.NetProfileLogic.Profile as NetProfile
import com.coffeelabs.monitor.brain.Knowledge
import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.calls.CallRules
import com.coffeelabs.monitor.data.DocCheck.Level as L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Trava de qualidade do Hélio: TODO botão fixo (sugestões de baixo, "você quis dizer?",
 * botões de pergunta dentro das respostas) precisa ser entendido. Se algum cair em
 * "Não entendi", o build no GitHub falha e o APK não sai.
 * Lista oficial dos comandos de conversa: docs/COMANDOS.md.
 */
class FixedInteractionsTest {

    private val memFile = File.createTempFile("helio-mem", ".json").also { it.delete(); it.deleteOnExit() }
    private val topics = Knowledge.parse(File("src/main/assets/helio/conhecimento.json").readText())
    /** O manual do Kotlin de verdade (o mesmo arquivo que vai dentro do APK). */
    private val kotlinDocs = File("src/main/assets/helio/kotlin-docs.bin").inputStream().use { com.coffeelabs.monitor.brain.KotlinDocs.read(it) }

    private fun context(recent: List<String> = emptyList(), lastActions: List<ChatAction> = emptyList(), lastTopic: String? = null, offer: List<ChatAction> = emptyList(), subject: String? = null, more: List<ChatAction> = emptyList()) = AssistantContext(
        hour = 15, // à tarde: o jeito do Hélio muda de manhã e de madrugada (testado à parte)
        live = null,
        drainPerHour = null,
        hasUsage = true,
        selfPackage = "com.coffeelabs.monitor",
        apps = { emptyList() },
        report = { error("sem dados no teste") },
        clean = null,
        tempAlert = 45,
        setTempAlert = {},
        optimize = { error("sem dados no teste") },
        drainStatus = { error("sem dados no teste") },
        charge = ChargeAccess(false, 80, {}, {}),
        calls = { CallsAccess(active = false, contactsOk = false, rules = CallRules(), log = emptyList(), save = {}) },
        memory = HelioMemory.at(memFile),
        knowledge = { q -> Knowledge.findIn(topics, q) },
        kotlinDocs = { kotlinDocs },
        history = { _, _ -> emptyList() },
        dataPerDay = { emptyList() },
        github = GitHubAccess(
            user = "teste", hasToken = true, lastCheck = 0L, lastError = null,
            connect = { null }, disconnect = {}, recent = { emptyList() }, repos = { emptyList() }, builds = { emptyList() },
            isOn = { true }, setOn = { _, _ -> },
        ),
        weather = WeatherAccess(city = null, setCity = {}, find = { null }, report = { error("sem internet no teste") }),
        trust = TrustAccess(list = { emptyList() }, trust = { _, _ -> }, untrust = { false }),
        panicReady = true,
        system = { error("sem dados no teste") },
        settings = SettingsAccess(
            appLockOn = false, deviceSecure = true, installGuardOn = true, setInstallGuard = {}, spotOn = true, setSpot = {},
            lastSpot = { null }, spotNow = { "ok" }, dark = true,
        ),
        device = runCatching { com.coffeelabs.monitor.control.DeviceControl(android.content.ContextWrapper(null)) }.getOrNull(),
        wifi = { wifiReport ?: error("sem dados no teste") },
        notify = NotifyAccess(
            wifiOn = true, setWifi = {}, btOn = true, btAllowed = true, setBt = {}, connOn = true, setConn = {},
            githubOn = true, notificationsAllowed = true,
        ),
        touchOn = false,
        // firewall do celular autorizado e desligado (os testes do firewall montam o próprio estado)
        firewall = FirewallAccess(ready = true, on = false, running = false, total = false, blocked = { emptyList() }, block = {}, turnOn = { true }, cutAll = { true }, log = { emptyList() }),
        store = StoreAccess(
            locked = false, on = true, resume = {}, stats = { com.coffeelabs.monitor.store.StoreStats(0, 0, null, 0L, emptyList()) },
            recent = { _, _, _ -> emptyList() }, clusters = { emptyList() },
        ),
        // radar Bluetooth sem nada por perto (os testes do radar montam a própria lista)
        radar = RadarAccess({ com.coffeelabs.monitor.data.RadarView(true, true, true, emptyList()) }, { emptyList() }, {}, {}, scanWifi = { com.coffeelabs.monitor.data.WifiRadarView(true, true, true, emptyList()) }),
        // guarda de rede/Bluetooth completa e celular discreto (os testes deles montam o próprio estado)
        sentry = SentryAccess(
            wifiOn = true, btOn = true, btAllowed = true, trackOn = sentryTrack, trackReady = true, radarAllowed = true,
            setTrack = { sentryTrack = it }, lastSweep = 0L, attempts = { emptyList() }, clearAttempts = {},
        ),
        discreet = DiscreetAccess({ com.coffeelabs.monitor.data.DiscreetState(false, false, "Galaxy S25 FE", false, false, true, false) }, touchOn = false),
        // cérebro ainda não instalado (os testes do cérebro montam um falso que responde)
        sense = SenseAccess(false, true, false, false, { 0 }, { 0 }, -1, null, false, { null }, { null }, {}, {}, {}),
        // conversa livre ainda não instalada (o teste dela monta uma falsa que responde)
        talk = TalkAccess(false, true, false, -1, 0L, false, null, -1, null, true, false, { _, _, _ -> null }, {}, {}, {}),
        why = WhyAccess { emptyList() },
        professor = ProfessorAccess(false, "da conversa livre ligada", 0, false, { null }, {}, {}, {}, {}),
        // leitor NFC ligado e raio-X sem aparelho pareado (os testes deles montam o próprio estado)
        nfc = NfcAccess(true),
        xray = XrayAccess({ emptyList() }) { d -> com.coffeelabs.monitor.data.XrayReport(d.name, d.addr, emptyList(), "sem resposta") },
        version = "teste",
        updateCheck = { Result.success(null) },
        lastActions = lastActions,
        offer = offer,
        subject = subject,
        more = more,
        recentQuestions = recent,
        lastTopic = lastTopic,
        lan = fakeLan,
        web = WebAccess(
            prices = { ids -> if (webOk) ids.associateWith { mapOf("brl" to 500_000.0, "usd" to 100_000.0, "eur" to 80_000.0, "brl_24h_change" to -1.5) } else null },
            wiki = { t -> if (webOk && t.lowercase().startsWith("santos")) Triple("Santos Dumont", "Alberto Santos Dumont foi um aeronauta, esportista e inventor brasileiro.", "https://pt.m.wikipedia.org/wiki/Santos_Dumont") else null },
        ),
        ramApps = RamAccess(report = { com.coffeelabs.monitor.optimize.RamReport(10, 2, false, 6800, emptyList()) }, usedMb = 7000, totalMb = 12000, usageAccess = true, label = { it }),
        rooms = RoomsAccess(book = { roomBook }, apply = { roomBook = it }, locked = false, lock = { }),
        login = LoginAccess({ lgState }, { lgState = lgState.copy(remindOn = it) }),
        backup = BackupAccess(
            state = { bkState },
            runNow = { bkRuns++; "Backup enviado. ✓" },
            disconnect = { bkState = bkState.copy(connected = false, hasPass = false) },
        ),
        net = NetAccess(
            list = { listOf(NetItem("CLIMA", "Clima", netOn["CLIMA"] != false, "cidade ou coordenadas", "api.open-meteo.com"), NetItem("COTACAO", "Cotações", netOn["COTACAO"] != false, "nome da moeda", "api.coingecko.com")) },
            set = { id, on -> netOn[id] = on }, offline = netOffline, setOffline = { netOffline = it },
            log = { netLog }, clearLog = { netLog = emptyList() },
        ),
        downloads = DownloadAccess(on = dlOn, allowed = dlAllowed, set = { dlOn = it }, scan = { listOf(Triple("boleto.pdf", 2, "Link perigoso dentro do PDF.")) }, summary = { "Já conferi 4 arquivo(s)." }),
        status = StatusAccess(on = statusOn, set = { statusOn = it }, now = { "✓ Hélio 20:30: tudo seguro" to "120 apps conferidos." }),
        cams = CamAccess(list = { camList }, found = { listOf("192.168.0.50" to "Câmera") }, remove = { id -> camList = camList.filter { it.id != id } }, last = { "c1" }),
        // monitor de arquivos ligado em todos os testes: as frases de sempre não podem cair nele
        files = FilesAccess(
            allowed = true, on = true, setOn = {}, scan = { FilesReport(1, 10, null, 0L, 0L) }, lastDiff = { null },
            entries = { listOf(com.coffeelabs.monitor.data.FileIndex.Entry("Download/boleto.pdf", 10, 0L)) },
            quarantine = { emptyList() }, stage = { "t" }, lastList = { emptyList() }, setLastList = {},
        ),
    )

    private var statusOn = true
    private var sentryTrack = false
    private var bkState = BackupState(connected = true, hasPass = true, last = 0L, error = null, memLocked = false, offline = false, connectorOn = true)
    private var bkRuns = 0
    private var wifiReport: com.coffeelabs.monitor.data.WifiCheck.Report? = null
    private var lgState = LoginState(owner = "vi***@gmail.com", since = 1L, lastOk = 0L, offline = false)
    private val netOn = HashMap<String, Boolean>()
    private var netOffline = false
    private var roomBook = com.coffeelabs.monitor.brain.ChatBook.fresh().open("casa")
    private var netLog = listOf(NetLog(System.currentTimeMillis(), "Clima", "api.open-meteo.com", null), NetLog(System.currentTimeMillis(), "Cotações", "evil.com", "o site evil.com não está na lista"))
    private var webOk = true
    private var dlOn = false
    private var dlAllowed = false
    private var camList = listOf(
        com.coffeelabs.monitor.data.CamLogic.Cam("c1", "Garagem", "192.168.0.41", 554, "", "", "/onvif1"),
        com.coffeelabs.monitor.data.CamLogic.Cam("c2", "Sala de estar", "192.168.0.42", 554, "", "", "/onvif1"),
    )

    /** Rede falsa: celular, roteador (UPnP ligado, sem HTTPS) e um aparelho novo sem nome. */
    private val updates = mutableListOf<Triple<String?, String?, Boolean?>>()
    private val marks = HashMap<String, Long>()
    private val events = listOf(
        com.coffeelabs.monitor.data.LanLogic.Event(System.currentTimeMillis() - 3_600_000L, true, "n:tv", "TV da sala", "192.168.0.20"),
        com.coffeelabs.monitor.data.LanLogic.Event(System.currentTimeMillis() - 1_800_000L, true, "ip:192.168.0.99", "Aparelho sem nome", "192.168.0.99", isNew = true),
        com.coffeelabs.monitor.data.LanLogic.Event(System.currentTimeMillis() - 600_000L, false, "n:tv", "TV da sala", "192.168.0.20"),
    )
    private val view = com.coffeelabs.monitor.data.LanLogic.View(
        ok = true, network = "Casa", gateway = "192.168.0.1",
        items = listOf(
            com.coffeelabs.monitor.data.LanLogic.Item(1, "self", "Este celular", com.coffeelabs.monitor.data.LanLogic.Kind.SELF, "192.168.0.10", false, true),
            com.coffeelabs.monitor.data.LanLogic.Item(2, "router", "Roteador", com.coffeelabs.monitor.data.LanLogic.Kind.ROUTER, "192.168.0.1", false, true),
            com.coffeelabs.monitor.data.LanLogic.Item(3, "ip:192.168.0.23", "Aparelho sem nome", com.coffeelabs.monitor.data.LanLogic.Kind.UNKNOWN, "192.168.0.23", true, false),
        ),
        router = com.coffeelabs.monitor.data.LanLogic.routerFindings(setOf(80), true, emptyList()),
        watched = true, canWatch = true,
    )
    private val fakeLan = LanAccess(
        scan = { view }, watch = { view.copy(firstTime = true) }, stopWatch = {},
        update = { r, n, k -> updates += Triple(r, n, k); if (r == null) view.items else view.items.filter { it.index.toString() == r || it.ip == r } },
        forget = {}, hasLocation = true,
        last = { view.items }, router = { "192.168.68.1" to "TP-Link Deco" }, appInstalled = { it == "com.tplink.tpm5" },
        history = { events }, mark = { marks[it] = 1_000L }, markAt = { marks[it] ?: 0L },
        netProfile = { profileState },
        setProfile = { p -> profileSet += p; profileState = profileState.copy(profile = p, learningLeft = if (p == com.coffeelabs.monitor.data.NetProfileLogic.Profile.EMPRESA) 7 else 0); profileState },
        routerFile = {
            val r = com.coffeelabs.monitor.data.RouterPortsLogic.Report(true, gateway = "192.168.0.1", open = listOf(53, 80, 23),
                id = com.coffeelabs.monitor.data.RouterFileLogic.RouterId(manufacturer = "Realtek Semiconductor", model = "RTL8196E", title = "Wireless Router", server = "Boa/0.94.14rc21"))
            r to com.coffeelabs.monitor.data.RouterFileLogic.file(r.id, null, r.open, upnpOn = true)
        },
        myIp = {
            com.coffeelabs.monitor.data.MyIpLogic.Report(true, ip = "200.100.50.25", via = com.coffeelabs.monitor.data.MyIpLogic.Via.WIFI,
                seen = com.coffeelabs.monitor.data.MyIpLogic.Seen(ports = listOf(80, 3389)), routerIp = "200.100.50.25", upnpPorts = listOf(3389))
        },
    )
    private val profileSet = mutableListOf<com.coffeelabs.monitor.data.NetProfileLogic.Profile>()
    private var profileState = com.coffeelabs.monitor.data.NetProfileLogic.State(true, network = "Empresa", devices = 42,
        risky = listOf("PC-FINANCEIRO (192.168.0.50)" to listOf(3389, 445)))

    /** Perguntas dos botões ASK escritas no código (query = "…"). */
    private fun askQueriesInCode(): Set<String> {
        val out = mutableSetOf<String>()
        File("src/main/java").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().filter { "Kind.ASK" in it && "query =" in it }.forEach { line ->
                // cada botão ASK da linha: do "Kind.ASK" até o próximo botão
                line.split("Kind.ASK").drop(1).map { it.substringBefore("ChatAction(") }.filter { "query =" in it }.forEach { seg ->
                    Regex("\"([^\"$]+)\"").findAll(seg.substringAfter("query =")).forEach { out += it.groupValues[1] }
                }
            }
        }
        return out
    }

    /** Rótulos que viram sugestão pelo assunto (Assistant.topicOf). */
    private fun topicLabels(): Set<String> {
        val src = File("src/main/java/com/coffeelabs/monitor/assistant/Assistant.kt").readText()
        val block = src.substringAfter("fun topicOf(").substringBefore("fun suggestionsFor(")
        return Regex("-> \"([^\"]+)\"").findAll(block).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun todosOsBotoesFixosSaoEntendidos() {
        val phrases = (Assistant.suggestions + Understand.knownLabels + topicLabels() + askQueriesInCode() +
            listOf(WeatherSkill.TOPIC, GitHubSkill.TOPIC)).toSortedSet()
        val missed = phrases.filter { p -> Assistant.answer(p, context()).missed }
        println("Hélio: ${phrases.size} botões fixos testados")
        if (missed.isNotEmpty()) fail("O Hélio não entende ${missed.size} botão(ões) fixo(s):\n- " + missed.joinToString("\n- "))
    }

    @Test
    fun comandosDeConversa() {
        val c = context(recent = listOf("Como está a bateria?", "abrir wifi"))
        val phrases = listOf(
            "feito", "pronto", "já liberei", "tenta de novo", "tentar novamente", "de novo", "repete", "voltar", "volta", "menu", "início",
            "sim", "não", "ok", "por quê?", "tô com um problema", "abrir wifi", "abrir bluetooth", "liga o bluetooth", "desliga o wifi",
            "quem foi bloqueado?", "o que eu mais uso?", "zerar meus atalhos",
            "agora busque atualizações", "tem atualização?", "busca atualização", "verifica se tem versão nova", "atualiza o helio",
            "procurar atualização", "baixar atualização", "qual a sua versão?", "tem update?",
        )
        val missed = phrases.filter { Assistant.answer(it, c).missed }
        if (missed.isNotEmpty()) fail("Comandos de conversa sem resposta:\n- " + missed.joinToString("\n- "))
        // todos os jeitos de pedir atualização caem na procura de versão (não em outro assunto)
        listOf("agora busque atualizações", "tem atualização?", "atualiza o helio", "verifica se tem versão nova").forEach {
            val r = Assistant.answer(it, c)
            assertTrue("\"$it\" não procurou atualização: ${r.text}", "versão" in r.text)
        }
        assertTrue(Assistant.answer("abrir wifi", c).autoFix == com.coffeelabs.monitor.data.FixAction.WIFI_PANEL)
        // assunto da conversa: depois de falar da RAM, "quem mais usou?" é sobre a RAM; sem assunto, continua tempo de tela
        run {
            val ram = c.copy(lastTopic = com.coffeelabs.monitor.brain.TopicFollow.RAM, topicTurns = 0)
            listOf("quem mais usou", "Quem mais usou?", "e quem mais gasta?").forEach {
                val r = Assistant.answer(it, ram)
                assertTrue("\"$it\" depois da RAM não caiu na estimativa: ${r.text}", "10 de 48" in r.text)
            }
            assertTrue("assunto velho não deveria valer", "10 de 48" !in Assistant.answer("quem mais usou", ram.copy(topicTurns = 9)).text)
            assertTrue("sem assunto não deveria ir para a RAM", "10 de 48" !in Assistant.answer("quem mais usou", c.copy(lastTopic = null)).text)
            // sem histórico no teste, o gráfico da RAM responde que ainda não tem dados — mas tem que ser sobre a RAM
            Assistant.answer("e o gráfico?", ram).let { assertTrue("gráfico depois da RAM: ${it.text}", !it.missed && ("RAM" in it.text || it.chart?.title == "RAM em uso")) }
            assertTrue(Assistant.answer("e ontem?", c.copy(lastTopic = com.coffeelabs.monitor.brain.TopicFollow.BATTERY)).let { !it.missed })
        }
        // dados de treino: mostrar, exportar (botão), parar, apagar com confirmação
        run {
            var on = true; var cleared = false
            val t = c.copy(train = TrainAccess(2, 5, 1, on, { on = it }, { cleared = true }))
            val show = Assistant.answer("dados de treino", t)
            assertEquals(3, show.card!!.rows.size)
            assertTrue(show.actions.any { it.kind == ChatAction.Kind.TRAIN_EXPORT })
            assertEquals(ChatAction.Kind.TRAIN_EXPORT, Assistant.answer("exportar dados de treino", t).actions.single().kind)
            Assistant.answer("parar de guardar dados de treino", t); assertTrue(!on)
            assertTrue(!cleared && Assistant.answer("apagar dados de treino", t).actions.single().danger)
            Assistant.answer("confirmar apagar dados de treino", t); assertTrue(cleared)
        }
        // Bluetooth: lista, alerta de computador desconhecido, confirmar e negar; ligar/desligar continua no controle
        run {
            val known = HashSet<String>()
            val devs = listOf(
                com.coffeelabs.monitor.data.BtDev("AA:01", "Fone JBL", "fone/caixa de som", true, true, true, 1),
                com.coffeelabs.monitor.data.BtDev("AA:02", "DESKTOP-X", "computador", true, true, false, 2),
                com.coffeelabs.monitor.data.BtDev("AA:03", "Carro", "som do carro", true, false, true),
            )
            val b = c.copy(bt = BtAccess({ com.coffeelabs.monitor.data.BtView(true, true, devs.map { it.copy(known = it.known || it.addr in known) }, true) }, { known += it }, { known -= it }, { 10_000L }))
            for (s in listOf("bluetooth", "o que está conectado no meu celular?", "quais aparelhos estão conectados no bluetooth?", "o bluetooth é seguro?", "aparelhos pareados")) {
                val r = Assistant.answer(s, b)
                assertTrue("\"$s\" não caiu no Bluetooth: ${r.text}", r.card?.title == "Bluetooth")
            }
            val r = Assistant.answer("bluetooth", b)
            assertTrue(r.text, "Computador" in r.text && "DESKTOP-X" in r.text)
            assertEquals(Tone.BAD, r.card!!.tone)
            assertTrue(r.card!!.rows[0].first.startsWith("1. ⚠️ DESKTOP-X"))
            val bt = b.copy(lastTopic = BtSkill.TOPIC)
            Assistant.answer("o 1 é meu", bt); assertTrue("AA:02" in known)
            assertTrue("Desparear" in Assistant.answer("não conheço o 1", bt).text); assertTrue("AA:02" !in known)
            // sem a permissão: pede "Dispositivos próximos"
            val np = c.copy(bt = BtAccess({ com.coffeelabs.monitor.data.BtView(true, false, emptyList(), true) }, {}, {}))
            assertEquals(ChatAction.Kind.BLUETOOTH, Assistant.answer("bluetooth", np).actions.single().kind)
            // continuam com os donos de sempre
            assertTrue(Assistant.answer("desliga o bluetooth", b).card?.title != "Bluetooth")
            assertTrue(Assistant.answer("avisos de bluetooth", b).card?.title != "Bluetooth")
            assertTrue(Assistant.answer("quem está no wifi", b).card?.title != "Bluetooth")
        }
        // Modo "Flipper": leitor NFC, radar de redes Wi-Fi e raio-X de aparelho Bluetooth pareado
        run {
            // ---- NFC: pedir a leitura só mostra o botão (quem abre o leitor é a tela); nada é lido ou aberto sozinho
            for (s in listOf("ler tag", "Ler NFC", "leia essa tag", "o que tem nessa tag?", "leitor nfc")) {
                val r = Assistant.answer(s, c)
                assertTrue("\"$s\": ${r.text}", r.actions.singleOrNull()?.kind == ChatAction.Kind.NFC && r.actions.single().query == "read")
            }
            assertEquals("write:radar", Assistant.answer("gravar tag radar", c).actions.single().query)
            assertEquals("write:redes", Assistant.answer("gravar tag do radar wifi", c).actions.single().query)
            assertEquals(listOf("write:radar", "write:redes", "write:firewall", "write:seguranca"), Assistant.answer("gravar tag", c).actions.map { it.query })
            assertTrue("não tem NFC" in Assistant.answer("ler tag", c.copy(nfc = NfcAccess(null))).text)
            assertEquals(com.coffeelabs.monitor.data.FixAction.NFC_PANEL, Assistant.answer("ler tag", c.copy(nfc = NfcAccess(false))).actions.single().fix)
            // ligar e desligar o NFC continuam com o dono de sempre
            for (s in listOf("ligar nfc", "desligar o nfc", "abrir nfc")) assertTrue(s, Assistant.answer(s, c).actions.none { it.kind == ChatAction.Kind.NFC })
            // o relatório da tag: link de golpe em vermelho, link comum em verde, cartão só com o tipo
            fun tech(vararg n: String) = n.map { "android.nfc.tech.$it" }
            fun link(u: String) = com.coffeelabs.monitor.data.NfcLogic.read(listOf(com.coffeelabs.monitor.data.NfcRecord(1, "U".toByteArray(), byteArrayOf(4) + u.toByteArray())))
            NfcSkill.report(com.coffeelabs.monitor.data.NfcTag("04", tech("NfcA", "Ndef"), link("itau-seguranca.xyz/login"), true), NfcAccess(true)).let {
                assertEquals(Tone.BAD, it.card!!.tone); assertTrue(it.text, "Não use essa tag" in it.text && "itau.com.br" in it.text)
                assertTrue(it.actions.none { a -> a.kind == ChatAction.Kind.FIX }) // nunca oferece abrir o link
            }
            assertEquals(Tone.GOOD, NfcSkill.report(com.coffeelabs.monitor.data.NfcTag("04", tech("NfcA", "Ndef"), link("www.google.com/maps"), false), NfcAccess(true)).card!!.tone)
            NfcSkill.report(com.coffeelabs.monitor.data.NfcTag("04", tech("NfcA", "IsoDep"), emptyList()), NfcAccess(true)).let { assertNull(it.card); assertTrue("só digo o tipo" in it.text) }
            assertTrue("em branco" in NfcSkill.report(com.coffeelabs.monitor.data.NfcTag("04", tech("Ndef"), emptyList(), true, 137, 0), NfcAccess(true)).text)

            // ---- radar de redes Wi-Fi: vale como você escreveu (o corretor de digitação desfaz "redes abertas")
            val wpa2 = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"
            fun seen(ssid: String, bssid: String, caps: String, level: Int) = com.coffeelabs.monitor.data.WifiSeen(ssid, bssid, caps, level, 2437)
            val (spots, hidden) = com.coffeelabs.monitor.data.WifiRadarLogic.spots(listOf(seen("Casa", "AA:01", wpa2, -50), seen("Casa", "EE:99", "[ESS]", -40), seen("Padaria", "CC:01", "[ESS]", -70), seen("", "X", wpa2, -70)), "AA:01")
            var wifiScans = 0; var bleScans = 0
            fun wc(v: com.coffeelabs.monitor.data.WifiRadarView, inSecurity: Boolean = true) = c.copy(radar = RadarAccess({ bleScans++; com.coffeelabs.monitor.data.RadarView(true, true, true, emptyList()) }, { emptyList() }, {}, {}, inSecurity, { wifiScans++; v }))
            val found = com.coffeelabs.monitor.data.WifiRadarView(true, true, true, spots, hidden)
            for (s in listOf("radar wifi", "radar de redes", "redes por perto", "redes ao redor", "tem rede clonada?", "redes abertas", "escanear redes wifi")) {
                val r = Assistant.answer(s, wc(found))
                assertTrue("\"$s\": ${r.text}", r.card?.title == "Redes Wi-Fi ao redor")
            }
            assertEquals(7, wifiScans); assertEquals(0, bleScans)
            Assistant.answer("radar wifi", wc(found)).let {
                assertEquals(Tone.BAD, it.card!!.tone); assertTrue(it.text, "MESMO nome da sua" in it.text && "oculta" in it.text)
                assertTrue(it.card!!.rows[0].first.startsWith("1. ⚠️ Casa")); assertNull(it.room)
            }
            assertEquals("seguranca", Assistant.answer("radar wifi", wc(found, inSecurity = false)).room)
            Assistant.answer("radar wifi", wc(com.coffeelabs.monitor.data.WifiRadarView(true, false, true, emptyList()))).actions.single().let { assertEquals(ChatAction.Kind.RADAR, it.kind); assertEquals("radar wifi", it.query) }
            assertTrue("Wi-Fi está desligado" in Assistant.answer("radar wifi", wc(com.coffeelabs.monitor.data.WifiRadarView(false, true, true, emptyList()))).text)
            // o radar Bluetooth e as perguntas da SUA rede continuam com os donos de sempre
            wifiScans = 0
            assertTrue(Assistant.answer("radar", wc(found)).text.startsWith("Radar limpo")); assertEquals(1, bleScans)
            for (s in listOf("quem está no meu wifi", "esse wifi é seguro?", "o que é rede clonada?", "ver redes sociais")) assertTrue(s, Assistant.answer(s, wc(found)).card?.title != "Redes Wi-Fi ao redor")
            assertEquals(0, wifiScans)
            assertEquals(RadarSkill.TOPIC_WIFI, Assistant.topicOf("radar wifi"))

            // ---- raio-X Bluetooth: só em aparelho pareado; "raio-x" de app e do sistema não são daqui
            val devs = listOf(
                com.coffeelabs.monitor.data.BtDev("AA:01", "Ray-Ban Meta", "óculos", true, true, true), com.coffeelabs.monitor.data.BtDev("AA:02", "Galaxy Buds3", "fone", true, false, true),
                com.coffeelabs.monitor.data.BtDev("AA:03", "Galaxy Watch7", "relógio", true, true, true), com.coffeelabs.monitor.data.BtDev("ZZ:09", "Estranho", "?", false, true, false),
            )
            var scanned: String? = null
            fun gid(short: Int) = "0000%04x-0000-1000-8000-00805f9b34fb".format(short)
            val xray = XrayAccess({ devs }) { d ->
                scanned = d.addr
                com.coffeelabs.monitor.data.XrayReport(d.name, d.addr, listOf(
                    com.coffeelabs.monitor.data.GattService(gid(0x180A), listOf(com.coffeelabs.monitor.data.GattChar(gid(0x2A29), 0x02, "Meta".toByteArray()))),
                    com.coffeelabs.monitor.data.GattService(gid(0x180F), listOf(com.coffeelabs.monitor.data.GattChar(gid(0x2A19), 0x02, byteArrayOf(80)))),
                    com.coffeelabs.monitor.data.GattService("adab1234-6e7d-4601-bda2-bffaa68956ba", listOf(com.coffeelabs.monitor.data.GattChar("x", 0x08))),
                ))
            }
            val xc = c.copy(xray = xray)
            Assistant.answer("raio-x bluetooth", xc).let { assertNull(scanned); assertEquals(listOf("1. Galaxy Watch7", "2. Ray-Ban Meta", "3. Galaxy Buds3"), it.card!!.rows.map { r -> r.first }) }
            Assistant.answer("raio-x do 2", xc.copy(lastTopic = XraySkill.TOPIC)).let {
                assertEquals("AA:01", scanned); assertTrue(it.text, "3 serviço(s)" in it.text && "não mudei nada" in it.text)
                assertEquals("Fabricante" to "Meta", it.card!!.rows[0]); assertEquals("Bateria" to "80%", it.card!!.rows[1])
            }
            scanned = null; Assistant.answer("raio-x do ray-ban", xc); assertEquals("AA:01", scanned)
            // nome ambíguo, aparelho não pareado, número fora de hora: não conecta em nada
            scanned = null
            for (s in listOf("raio-x do galaxy", "raio-x do estranho", "raio-x do 2", "raio-x do instagram", "raio-x do aparelho", "sistema")) Assistant.answer(s, xc)
            assertNull(scanned)
            assertEquals(ChatAction.Kind.BLUETOOTH, Assistant.answer("raio-x bluetooth", c.copy(xray = XrayAccess({ null }) { error("não devia conectar") })).actions.single().kind)
            assertEquals(XraySkill.TOPIC, Assistant.topicOf("raio-x bluetooth"))
        }
        // Firewall do celular: cortar é na hora; devolver, desligar e encerrar o bloqueio geral só mostram o botão da digital
        run {
            val apps = listOf(fakeApp("Instagram", "com.instagram.android"), fakeApp("WhatsApp", "com.whatsapp"), fakeApp("WhatsApp Business", "com.whatsapp.w4b"), fakeApp("Hélio", "com.coffeelabs.monitor"))
            val blocked = LinkedHashSet<String>()
            var on = false; var running = false; var total = false; var ready = true
            var log = emptyList<com.coffeelabs.monitor.data.FwHit>()
            fun fc() = c.copy(
                apps = { apps },
                firewall = FirewallAccess(
                    ready, on, running, total, { blocked.map { p -> p to apps.first { it.packageName == p }.label } },
                    block = { blocked += it; on = true; if (ready) running = true }, turnOn = { on = true; running = ready; ready },
                    cutAll = { if (ready) { total = true; running = true }; ready }, log = { log }, selfPackage = "com.coffeelabs.monitor",
                ),
            )
            // desligado: explica e oferece ligar
            Assistant.answer("firewall", fc()).let { assertEquals("Firewall do celular", it.card?.title); assertEquals("on", it.actions.first().query); assertEquals(ChatAction.Kind.FIREWALL, it.actions.first().kind) }
            // cortar a internet de um app: na hora, pelo nome como você fala
            Assistant.answer("Bloquear internet do Instagram", fc()).let { assertTrue(it.text, "com.instagram.android" in blocked && running && "sem internet" in it.text) }
            Assistant.answer("bloquear a internet do whatsapp", fc()); assertTrue("com.whatsapp" in blocked && "com.whatsapp.w4b" !in blocked)
            assertTrue("modo offline" in Assistant.answer("bloquear helio no firewall", fc()).text); assertFalse("com.coffeelabs.monitor" in blocked)
            assertTrue("Não achei" in Assistant.answer("bloquear xyzabc no firewall", fc()).text)
            Assistant.answer("firewall", fc()).let { assertTrue(it.text, "2 app(s) sem internet" in it.text); assertEquals(Tone.GOOD, it.card!!.tone) }
            assertEquals("Firewall do celular", Assistant.answer("apps bloqueados", fc()).card?.title)
            // devolver e desligar: nada muda sem a digital (só o botão)
            Assistant.answer("liberar internet do instagram", fc()).let { assertEquals("unblock:com.instagram.android", it.actions.single().query); assertTrue("com.instagram.android" in blocked) }
            // erro de digitação e chat Firewall: "liberar intagram" é do firewall, nunca da limpeza do celular
            fun fcRoom() = c.copy(
                apps = { apps },
                firewall = FirewallAccess(
                    ready, on, running, total, { blocked.map { p -> p to apps.first { it.packageName == p }.label } },
                    block = { blocked += it }, turnOn = { true }, cutAll = { true }, log = { log }, selfPackage = "com.coffeelabs.monitor", inRoom = true,
                ),
            )
            Assistant.answer("liberar intagram", fcRoom()).let { assertEquals("unblock:com.instagram.android", it.actions.single().query) }
            Assistant.answer("liberar internet do intagram", fc()).let { assertEquals("unblock:com.instagram.android", it.actions.single().query) }
            Assistant.answer("liberar watsapp", fcRoom()).let { assertTrue(it.text, it.text.startsWith("WhatsApp não está bloqueado") || "unblock:com.whatsapp" == it.actions.firstOrNull()?.query) }
            Assistant.answer("liberar xyzabc", fcRoom()).let { assertTrue(it.text, it.text.startsWith("Não achei \"xyzabc\" entre os apps bloqueados") && "Instagram" in it.text) }
            // fora do chat Firewall, "liberar espaço" continua sendo a limpeza
            assertFalse(Assistant.answer("liberar espaço", fc()).text.contains("bloqueados"))
            assertFalse(Assistant.answer("liberar espaço", fcRoom()).text.contains("bloqueados"))
            assertEquals(1, FirewallSkill.typoDistance("intagram", "instagram"))
            assertEquals(3, FirewallSkill.typoDistance("tiktok", "instagram"))
            Assistant.answer("desligar firewall", fc()).let { assertEquals("off", it.actions.single().query); assertTrue(it.actions.single().danger && on) }
            // registro do que foi barrado
            assertTrue("ainda não barrou" in Assistant.answer("o que o firewall bloqueou?", fc()).text)
            log = listOf(com.coffeelabs.monitor.data.FwHit(1000, "com.instagram.android", "Instagram", "graph.instagram.com", 53, 3), com.coffeelabs.monitor.data.FwHit(2000, "com.instagram.android", "Instagram", "157.240.1.1", 443))
            Assistant.answer("o que o firewall bloqueou?", fc()).let { assertTrue(it.text, "4 tentativa" in it.text); assertEquals("157.240.1.1 · site seguro", it.card!!.rows[0].second) }
            // bloqueio geral: liga na hora, encerra só com a digital
            Assistant.answer("bloqueio geral", fc()).let { assertTrue(total); assertEquals("release", it.actions.single().query) }
            Assistant.answer("encerrar bloqueio geral", fc()).let { assertTrue(total && "Confirme" in it.text); assertEquals("release", it.actions.single().query) }
            total = false
            // o Android derrubou o portão: o Hélio diz, em vermelho
            running = false
            Assistant.answer("firewall", fc()).let { assertEquals(Tone.BAD, it.card!!.tone); assertTrue(it.text, "deveria estar ligado" in it.text) }
            // sem o "sim" do Android: anota o pedido e pede a autorização
            ready = false; on = false; blocked.clear()
            Assistant.answer("bloquear internet do instagram", fc()).let { assertTrue(it.text, "Falta o Android autorizar" in it.text); assertEquals("on", it.actions.single().query) }
            assertEquals("on", Assistant.answer("ligar firewall", fc()).actions.single().query)
            // a trava mostra o corte pelo firewall; os conectores do próprio Hélio continuam com o dono de sempre
            assertTrue("pelo firewall" in PanicSkill.answer(true, true, total = false, firewallReady = true).card!!.rows[2].first)
            PanicSkill.checklist(true, false, emptyList(), radiosOff = true, netCut = true).let { r ->
                assertTrue(r.text, "bloqueio geral" in r.text); assertTrue(r.actions.any { it.kind == ChatAction.Kind.FIREWALL && it.query == "release" })
            }
            assertFalse("bloqueio geral" in PanicSkill.checklist(true, false, emptyList(), radiosOff = true).text)
            for (s in listOf("conectores do Hélio", "modo offline", "ligar internet do Hélio")) assertTrue(s, Assistant.answer(s, fc()).card?.title != "Firewall do celular")
            assertEquals(FirewallSkill.TOPIC, Assistant.topicOf("firewall"))
            // chat Firewall: pedido feito em outro chat leva para lá; dentro dele (ou com as memórias trancadas) fica onde está
            val away = c.copy(apps = { apps }, firewall = FirewallAccess(true, false, false, false, { emptyList() }, {}, { true }, { true }, { emptyList() }, room = "firewall"))
            assertEquals("firewall", Assistant.answer("firewall", away).room)
            assertEquals("firewall", Assistant.answer("bloquear internet do instagram", away).room)
            assertNull(Assistant.answer("firewall", fc()).room)
            // chat vazio: o Hélio explica para que serve e mostra o estado
            FirewallSkill.hello(fc().firewall!!).let { assertTrue(it.text, it.text.startsWith("Chat Firewall.")); assertEquals("Firewall do celular", it.card?.title) }
            assertEquals("firewall", com.coffeelabs.monitor.brain.ChatBook.fresh().find("firewall")?.id)
        }
        // Rede confiável (1.68.0): pôr é na hora; tirar, marcar o Wi-Fi e liberar 30 min só mostram o botão da digital
        run {
            val apps = listOf(fakeApp("Nubank", "com.nu.production"), fakeApp("Instagram", "com.instagram.android"), fakeApp("Hélio", "com.coffeelabs.monitor"))
            val trusted = LinkedHashSet<String>()
            val casa = com.coffeelabs.monitor.data.TrustLogic.Spot("Casa", setOf("aa:bb:cc:dd:ee:ff"), 2)
            var view = com.coffeelabs.monitor.data.TrustLogic.View(
                com.coffeelabs.monitor.data.TrustLogic.Now(com.coffeelabs.monitor.data.TrustLogic.Kind.WIFI, "Hotel", "11:22:33:44:55:66", 2), com.coffeelabs.monitor.data.TrustLogic.Verdict(com.coffeelabs.monitor.data.TrustLogic.Level.ESTRANHA, "\"Hotel\" não está entre os seus Wi-Fi confiáveis"),
                listOf(casa), 0L, com.coffeelabs.monitor.data.TrustLogic.Dns.DESLIGADO, cutting = false, watching = true,
            )
            var forgot: String? = null
            fun fc() = c.copy(
                apps = { apps },
                firewall = FirewallAccess(
                    true, true, true, false, { emptyList() }, {}, { true }, { true }, { emptyList() }, selfPackage = "com.coffeelabs.monitor",
                    trusted = { trusted.map { p -> p to apps.first { it.packageName == p }.label } }, addTrusted = { trusted += it },
                    trust = { view }, forgetSpot = { forgot = it; true },
                ),
            )
            Assistant.answer("o Nubank só em rede confiável", fc()).let { assertTrue(it.text, "com.nu.production" in trusted && it.text.startsWith("Feito")) }
            assertTrue(Assistant.answer("os bancos só em rede confiável", fc()).text.startsWith("Diga o nome de cada app"))
            assertTrue("próprio Hélio" in Assistant.answer("o hélio só em rede confiável", fc()).text)
            view = view.copy(cutting = true)
            Assistant.answer("rede confiável", fc()).let { r ->
                assertEquals("Rede confiável", r.card?.title); assertEquals(Tone.BAD, r.card!!.tone)
                assertTrue(r.actions.any { it.query == "trustwifi" } && r.actions.any { it.query == "trustrel" })
            }
            Assistant.answer("liberar os bancos por 30 minutos", fc()).let { assertEquals("trustrel", it.actions.single().query) }
            Assistant.answer("este wi-fi é confiável", fc()).let { assertEquals("trustwifi", it.actions.single().query) }
            Assistant.answer("marcar este wi-fi como confiável", fc()).let { assertEquals("trustwifi", it.actions.single().query) }
            Assistant.answer("tirar o nubank da rede confiável", fc()).let { assertEquals("untrust:com.nu.production", it.actions.single().query); assertTrue("com.nu.production" in trusted) }
            Assistant.answer("esquecer wi-fi confiável casa", fc()).let { assertTrue(it.text, "não é mais confiável" in it.text); assertEquals("Casa", forgot) }
            // em casa ou nos dados: nada a liberar nem a marcar
            view = view.copy(verdict = com.coffeelabs.monitor.data.TrustLogic.Verdict(com.coffeelabs.monitor.data.TrustLogic.Level.DADOS, "dados móveis da operadora"), now = com.coffeelabs.monitor.data.TrustLogic.Now(com.coffeelabs.monitor.data.TrustLogic.Kind.CELL), cutting = false)
            assertTrue(Assistant.answer("liberar os bancos por 30 minutos", fc()).text.startsWith("Os protegidos já estão com internet"))
            assertTrue(Assistant.answer("este wi-fi é confiável", fc()).text.startsWith("Você está nos dados móveis"))
            // pergunta com "?" continua sendo a conferência do Wi-Fi; "liberar internet do instagram" continua com o firewall de sempre
            assertEquals("esse wi-fi e seguro", Grasp.certain("essa rede é confiável?"))
            assertEquals("esse wi-fi e seguro", Grasp.certain("esse wi-fi é confiável?"))
            assertNull(Grasp.certain("este wi-fi é confiável"))
            assertEquals(FirewallSkill.TOPIC, Assistant.topicOf("dns privado"))
        }
        // Repositório de senhas (1.68.0): a frase só abre a gaveta Senhas; senha nunca aparece na conversa
        run {
            for (q in listOf("senhas", "minhas senhas", "abrir senhas", "repositório de senhas", "gerar senha forte", "nova senha", "criar uma senha segura")) {
                Assistant.answer(q, c).let { assertTrue(q, it.vault); assertEquals(q, com.coffeelabs.monitor.store.VaultIndex.SENHAS, it.vaultDrawer) }
            }
            Assistant.answer("trocar a senha do wi-fi", c).let { assertTrue(it.vault); assertEquals(com.coffeelabs.monitor.store.VaultIndex.SENHAS, it.vaultDrawer); assertTrue(it.text, "Deco" in it.text) }
            Assistant.answer("abrir gavetas", c).let { assertTrue(it.vault); assertNull(it.vaultDrawer) }
            // 1.73.0: senha Base58 (estilo Bitcoin): também só abre a gaveta Senhas e explica o botão
            for (q in listOf("gerar senha base58", "senha base 58", "nova senha estilo bitcoin", "quero uma senha no padrão bitcoin", "criar senha em base58")) {
                Assistant.answer(q, c).let { assertTrue(q, it.vault); assertEquals(q, com.coffeelabs.monitor.store.VaultIndex.SENHAS, it.vaultDrawer); assertTrue(q + ": " + it.text, "Base58" in it.text) }
            }
            for (q in listOf("teclado do helio", "ativar o teclado do helio", "teclado de senhas")) Assistant.answer(q, c).let { assertTrue(q, it.vault && "Hélio · senhas" in it.text) }
        }
        // Trava: corte total (modo avião) é uma escolha feita antes; pedir a escolha nunca aciona a trava
        run {
            var total = false
            fun pc() = c.copy(panicTotal = total, setPanicTotal = { total = it }, touchOn = true)
            Assistant.answer("pânico com corte total", pc()).let { assertTrue(it.text, total && "modo avião" in it.text && it.actions.none { a -> a.kind == ChatAction.Kind.PANIC }) }
            assertTrue("está ligado" in Assistant.answer("corte total", pc()).text); assertTrue(total)
            Assistant.answer("pânico mantendo a linha", pc()).let { assertTrue(it.text, !total && "mantém a linha" in it.text) }
            Assistant.answer("ligar corte total", pc()); assertTrue(total)
            Assistant.answer("desligar corte total", pc()); assertFalse(total)
            // sem o Hélio Toque: avisa que o modo avião fica no botão do checklist
            assertTrue("Hélio Toque está desligado" in Assistant.answer("pânico com corte total", pc().copy(touchOn = false)).text)
            total = false
            // o cartão da trava mostra a escolha e o botão para trocar
            PanicSkill.answer(adminReady = true, touchOn = true, total = false).let {
                assertEquals(5, it.card!!.rows.size); assertTrue("NFC" in it.card!!.rows[1].first && "Mantenho a linha" in it.card!!.rows[2].first)
                assertEquals(ChatAction.Kind.PANIC, it.actions.first().kind); assertEquals("pânico com corte total", it.actions.last().query)
            }
            assertTrue("Corte total" in PanicSkill.answer(true, true, total = true).card!!.rows[2].first)
            // checklist: com corte total pede para conferir o modo avião; sem o Hélio Toque traz os botões de NFC e modo avião
            PanicSkill.checklist(true, true, emptyList(), radiosOff = true, total = true).let { assertTrue(it.text, "NFC" in it.text && "modo avião" in it.text) }
            assertFalse("modo avião" in PanicSkill.checklist(true, false, emptyList(), radiosOff = true).text)
            PanicSkill.checklist(false, false, emptyList()).let { r ->
                assertTrue(r.actions.any { it.fix == com.coffeelabs.monitor.data.FixAction.NFC_PANEL } && r.actions.any { it.fix == com.coffeelabs.monitor.data.FixAction.AIRPLANE })
            }
            // GitHub: a trava tranca (não apaga) e só a digital destranca
            assertTrue("1. Tranco o GitHub" in PanicSkill.answer(true, true).card!!.rows[0].first)
            PanicSkill.checklist(true, true, emptyList(), radiosOff = true).let { assertTrue(it.text, "GitHub trancado" in it.text && "destrancar GitHub" in it.text && "desconectado" !in it.text) }
            assertFalse("GitHub" in PanicSkill.checklist(true, false, emptyList()).text)
            assertEquals(ChatAction.Kind.GH_UNLOCK, PanicSkill.githubLocked().actions.single().kind)
            for (s in listOf("destrancar github", "destranca o github", "desbloquear o GitHub", "liberar github")) assertTrue(s, PanicSkill.asksGithubUnlock(Assistant.normalize(s)))
            for (s in listOf("github", "destrancar memórias", "sessões do github")) assertFalse(s, PanicSkill.asksGithubUnlock(Assistant.normalize(s)))
            // frases parecidas continuam com os donos de sempre
            for (s in listOf("pânico", "fui invadido", "ligar o modo avião", "manter a linha")) assertNull(s, PanicSkill.totalAsk(Understand.clean(Assistant.normalize(s))))
        }
        // Radar Bluetooth: o que está por perto, rastreadores, "o 1 é meu", limpar; a lista de conectados continua com o Bluetooth
        run {
            val mine = HashSet<String>()
            var cleared = 0
            val tag = com.coffeelabs.monitor.data.RadarHit("AA:01", null, -62, tracker = com.coffeelabs.monitor.data.Tracker.APPLE, nearOwner = false)
            val fone = com.coffeelabs.monitor.data.RadarHit("AA:02", "Fone JBL", -48, mine = true)
            val tv = com.coffeelabs.monitor.data.RadarHit("AA:03", null, -88, maker = "Samsung")
            var view = com.coffeelabs.monitor.data.RadarView(true, true, true, listOf(fone, tv, tag))
            fun radar(inSecurity: Boolean = true) = RadarAccess(
                { view.copy(hits = view.hits.map { it.copy(mine = it.mine || it.addr in mine) }) },
                { com.coffeelabs.monitor.data.RadarLogic.order(view.hits) }, { mine += it }, { cleared++ }, inSecurity,
            )
            val bt = BtAccess({ com.coffeelabs.monitor.data.BtView(true, true, listOf(com.coffeelabs.monitor.data.BtDev("AA:09", "Fone JBL", "fone/caixa de som", true, true, true, 1)), true) }, {}, {})
            val rc = c.copy(radar = radar(), bt = bt)
            for (s in listOf("radar", "ligar o radar", "escanear bluetooth", "varrer o bluetooth", "aparelhos por perto", "tem rastreador comigo?", "tem algum airtag por perto?", "estou sendo rastreado?")) {
                val r = Assistant.answer(s, rc)
                assertTrue("\"$s\" não caiu no radar: ${r.text}", r.card?.title == "Radar Bluetooth")
            }
            val r = Assistant.answer("radar", rc)
            assertTrue(r.text, "3 aparelhos" in r.text && "rastreador da rede Buscar da Apple" in r.text)
            assertTrue(r.card!!.rows[0].first.startsWith("1. ⚠️ Rastreador Apple"))
            assertEquals(Tone.NEUTRAL, r.card!!.tone)
            assertNull(r.room) // já está no chat Segurança
            assertEquals(RadarSkill.TOPIC, Assistant.topicOf("radar"))
            // "o 1 é meu" logo depois da lista do radar marca no radar (e não no Bluetooth)
            Assistant.answer("o 1 é meu", rc.copy(lastTopic = RadarSkill.TOPIC)); assertTrue("AA:01" in mine)
            assertEquals(Tone.GOOD, Assistant.answer("radar", rc).card!!.tone)
            mine.clear()
            // continua com você: alerta vermelho com o tempo
            view = view.copy(following = listOf(tag to 14))
            Assistant.answer("radar", rc).let { assertEquals(Tone.BAD, it.card!!.tone); assertTrue(it.text, "há 14 min" in it.text) }
            // pedido fora do chat Segurança: a resposta leva para lá (é onde o radar aparece)
            assertEquals("seguranca", Assistant.answer("radar", c.copy(radar = radar(false), bt = bt)).room)
            // sem permissão, Bluetooth desligado, localização desligada
            assertEquals(ChatAction.Kind.RADAR, Assistant.answer("radar", c.copy(radar = RadarAccess({ com.coffeelabs.monitor.data.RadarView(true, false, true, emptyList()) }, { emptyList() }, {}, {}))).actions.single().kind)
            assertEquals(com.coffeelabs.monitor.data.FixAction.BT_ENABLE, Assistant.answer("radar", c.copy(radar = RadarAccess({ com.coffeelabs.monitor.data.RadarView(false, true, true, emptyList()) }, { emptyList() }, {}, {}))).actions.single().fix)
            assertTrue("localização do celular está desligada" in Assistant.answer("radar", c.copy(radar = RadarAccess({ com.coffeelabs.monitor.data.RadarView(true, true, false, emptyList()) }, { emptyList() }, {}, {}))).text)
            // limpar: os átomos voltam a girar
            for (s in listOf("limpar radar", "parar o radar", "apagar radar")) assertTrue(s, "Radar limpo" in Assistant.answer(s, rc).text)
            assertEquals(3, cleared)
            // continuam com os donos de sempre
            for (s in listOf("bluetooth", "o bluetooth é seguro?", "aparelhos pareados")) assertEquals(s, "Bluetooth", Assistant.answer(s, rc).card?.title)
            assertTrue(Assistant.answer("desliga o bluetooth", rc).card?.title != "Radar Bluetooth")
            assertTrue(Assistant.answer("quem está no wifi", rc).card?.title != "Radar Bluetooth")
            assertTrue(Assistant.answer("limpar conversa", rc).clear)
        }
        // voz do Hélio: ligar/desligar e o que ela é
        run {
            var on = true
            val v = c.copy(voice = VoiceAccess(on, { on = it }))
            Assistant.answer("desligar a voz", v); assertTrue(!on)
            Assistant.answer("ligar a voz do Hélio", v); assertTrue(on)
            assertTrue("microfone" in Assistant.answer("voz do helio", v).text)
            // trocar voz: lista, ouvir, usar, velocidade
            var chosen: String? = null; var heard: String? = null; var rate = 1f
            val vs = listOf(com.coffeelabs.monitor.voice.VoiceInfo("pt-br-a", "pt", "BR", 400, false), com.coffeelabs.monitor.voice.VoiceInfo("pt-br-b", "pt", "BR", 300, false))
            val vv = c.copy(voice = VoiceAccess(true, {}, { vs }, null, { heard = it }, { chosen = it }, 1f, { rate = it }))
            val lst = Assistant.answer("trocar voz", vv)
            assertEquals(3, lst.card!!.rows.size)
            assertEquals("ouvir voz 2", lst.actions[1].query)
            Assistant.answer("ouvir voz 2", vv); assertEquals("pt-br-b", heard)
            Assistant.answer("usar voz 2", vv); assertEquals("pt-br-b", chosen)
            Assistant.answer("voz padrão", vv); assertEquals(null, chosen)
            Assistant.answer("fala mais devagar", vv); assertEquals(0.8f, rate)
            assertTrue("carregando" in Assistant.answer("trocar voz", c.copy(voice = VoiceAccess(true, {}, { null }))).text)
            assertTrue("desligar o wifi não pode cair na voz", Assistant.answer("desligar o wifi", v).text.let { "escrito" !in it })
        }
        // escuta "Hélio, …" (0.54.0): ligar, desligar, instalar o ouvido
        run {
            var running = false; var installed = false; var removed = false
            fun w(mic: Boolean = true, lock: Boolean = false) = c.copy(voice = VoiceAccess(true, {}, wake = WakeAccess(
                on = running, running = running, installed = installed, inDownloads = false, mic = mic, appLock = lock, problem = null,
                start = { running = true; null }, stop = { running = false },
                install = { installed = true; null }, remove = { removed = true; installed = false },
            )))
            val need = Assistant.answer("ligar escuta", w())
            assertTrue(!running && "32 MB" in need.text && need.actions.single().query == VoiceSkill.WAKE_INSTALL)
            assertTrue("instalado" in Assistant.answer(VoiceSkill.WAKE_INSTALL, w()).text && installed)
            assertTrue("microfone" in Assistant.answer("ligar escuta", w(mic = false)).text && !running)
            assertTrue("Escuta ligada" in Assistant.answer("ligar a escuta do Hélio", w()).text && running)
            assertTrue("trava do Hélio" in Assistant.answer("fica me ouvindo", w(lock = true)).text)
            assertTrue("Estou ouvindo" in Assistant.answer("escuta do helio", w()).text)
            Assistant.answer("para de me ouvir", w()); assertTrue(!running)
            Assistant.answer(VoiceSkill.WAKE_ON, w()); assertTrue(running)
            Assistant.answer(VoiceSkill.WAKE_OFF, w()); assertTrue(!running)
            Assistant.answer("remover ouvido do helio", w()); assertTrue(removed && !installed)
            // a escuta não rouba outros pedidos
            assertTrue(Assistant.answer("como está a bateria", w()).text.let { "escuta" !in it.lowercase() })
            assertTrue(Assistant.answer("desligar a voz", w()).text.let { "escrito" in it })
        }
        // o que o Hélio entendeu de fato (o 👍 trava isso): com erro de digitação, vem a frase corrigida
        assertTrue(Assistant.answer("como esta a bateira", c).heard?.contains("bateria") == true)
        // "me conta mais" (lista da Kimera) com assunto: não fica sem resposta
        assertTrue(!Assistant.answer("e depois?", c.copy(lastTopic = "Como está a bateria?")).missed)
        // correções ("não era isso"): a frase corrigida vira o que você queria; lista e desfazer
        run {
            var fx = com.coffeelabs.monitor.brain.PhraseFix().add("me mostra a máquina", "quais apps usam mais ram", 1).first!!
            val withFix = c.copy(fixes = FixAccess({ fx.resolve(it) }, { fx.fixes }, { n -> fx.remove(n)?.let { fx = it; true } ?: false }, { fx = com.coffeelabs.monitor.brain.PhraseFix() }))
            assertTrue("10 de 48" in Assistant.answer("Me mostra a máquina", withFix).text)
            assertEquals(1, Assistant.answer("minhas correções", withFix).card!!.rows.size)
            Assistant.answer("apagar correção 1", withFix)
            assertTrue(fx.fixes.isEmpty())
            assertTrue("10 de 48" !in Assistant.answer("Me mostra a máquina", withFix).text)
        }
        // "quais apps usam mais RAM": passa pelo Hélio inteiro e cai na estimativa por comportamento (10 leituras de 48)
        listOf("quais apps usaram mais ram?", "Hélio, quais apps usam mais RAM", "quem está comendo a memória ram?", "qual app gasta mais ram").forEach {
            val r = Assistant.answer(it, c)
            assertTrue("\"$it\" não caiu na estimativa de RAM: ${r.text}", "10 de 48" in r.text)
        }
        // perguntas vizinhas continuam com as habilidades de sempre
        listOf("como está a ram?", "quais apps ocupam mais espaço?").forEach {
            assertTrue("\"$it\" foi parar na estimativa de RAM", "10 de 48" !in Assistant.answer(it, c).text)
        }
        assertTrue("voltar não pode repetir ação", Assistant.answer("voltar", context(recent = listOf("abrir wifi", "Como está a bateria?"))).autoFix == null)
    }

    @Test
    fun redeDeCasa() {
        fun r(q: String, topic: String? = null) = Assistant.answer(q, context(lastTopic = topic))
        listOf("quem está no meu wifi?", "quantos aparelhos estão conectados na minha rede?", "quem está conectado no wi-fi",
            "tem alguém usando meu wifi?", "varrer a rede", "dispositivos conectados na rede").forEach {
            assertTrue("\"$it\" não listou a rede", r(it).text.startsWith("Encontrei 3 aparelhos"))
        }
        // "tem alguém ligado nele?" — com e sem contexto
        listOf("tem alguém ligado no meu wifi?", "tem alguem conectado na minha rede?", "tem gente usando minha internet?").forEach {
            assertTrue("\"$it\" não listou a rede", r(it).text.startsWith("Encontrei 3 aparelhos"))
        }
        listOf("tem alguem ligado nele?", "quem está nele?", "quantos aparelhos tem nela?").forEach {
            assertTrue("\"$it\" (depois do Wi-Fi) não listou a rede", r(it, WifiSkill.TOPIC).text.startsWith("Encontrei 3 aparelhos"))
        }
        assertTrue(r("me avise se alguém entrar no wifi").text.startsWith("Pronto, vou vigiar"))
        assertFalse(r("o carregador está ligado na tomada?").text.startsWith("Encontrei"))
        assertEquals(8, r("quem está no meu wifi?").card?.limit)
        assertEquals(3, r("quem está no meu wifi?").card?.rows?.size)
        assertTrue(r("checar roteador").text.contains("ponto(s) para melhorar"))
        assertTrue(r("meu roteador é seguro?").card?.rows?.any { "UPnP" in it.first } == true)
        assertTrue(r("vigiar minha rede").text.startsWith("Pronto, vou vigiar"))
        assertTrue(r("pare de vigiar a rede").text.startsWith("Parei de vigiar"))
        // não pode roubar pedidos de outros assuntos
        listOf("quantos gigas de internet usei?", "aparelhos bluetooth conectados", "como está o celular?", "esse wifi é seguro?").forEach {
            assertFalse("\"$it\" caiu na rede de casa", r(it).text.startsWith("Encontrei 3 aparelhos"))
        }
        // apelidos e "de casa" (logo depois da lista)
        updates.clear()
        assertTrue(r("o 3 é a TV da sala", LanSkill.TOPIC).text.contains("TV da sala"))
        assertEquals(Triple("3", "TV da sala", true), updates.last())
        assertTrue(r("apelido 3 câmera da garagem").text.contains("Câmera da garagem"))
        assertTrue(r("não conheço o 3", LanSkill.TOPIC).text.startsWith("Anotei"))
        assertEquals(Triple("3", null, false), updates.last())
        assertTrue(r("todos são de casa").text.startsWith("Combinado"))
        // investigar e tirar da rede
        val det = r("o que é o 3?", LanSkill.TOPIC)
        assertTrue(det.card?.title?.startsWith("Aparelho 3") == true)
        assertTrue(r("detalhes do 192.168.0.23").card?.title?.startsWith("Aparelho 3") == true)
        listOf("tirar o 3 da rede", "bloquear o 3", "expulsa o 3 do wifi", "tirar 3 do wifi").forEach {
            val k = r(it, LanSkill.TOPIC)
            assertTrue("\"$it\" não explicou como tirar", k.text.contains("só o roteador decide"))
            assertTrue(k.text.contains("Deco"))
        }
        // Deco instalado: botão do Hélio Toque com o endereço exato do aparelho
        val kick = r("tirar o 3 da rede", LanSkill.TOPIC)
        assertTrue(kick.actions.any { it.kind == ChatAction.Kind.TOUCH && it.query?.startsWith("DECO_BLOCK|192.168.0.23|") == true })
        assertTrue(r("como tiro alguém da minha rede?").text.contains("só o roteador decide"))
        assertTrue(r("tirar aparelho desconhecido do wifi").text.contains("só o roteador decide"))
        // não confundir com bloqueio de chamadas / Bloqueador automático
        assertFalse(r("bloquear chamadas de número desconhecido").text.contains("roteador decide"))
        assertFalse(r("desligar bloqueador automático").text.contains("roteador decide"))
        assertTrue(r("o 9 é a geladeira", LanSkill.TOPIC).text.startsWith("Não achei"))
    }

    @Test
    fun pertoDeMimETorres() {
        // pedido de 5/12: card na aba de radar com os aparelhos de 1,5 a 3,5 GHz, localizar andando e torre falsa embaixo
        val hits = listOf(
            com.coffeelabs.monitor.data.RadarHit("AA:BB:CC:DD:EE:01", null, -72, "Apple", com.coffeelabs.monitor.data.Tracker.APPLE, false),
            com.coffeelabs.monitor.data.RadarHit("AA:BB:CC:DD:EE:02", "Galaxy Buds", -50, mine = true),
        )
        val spots = listOf(
            com.coffeelabs.monitor.data.WifiSpot("Casa", com.coffeelabs.monitor.data.WifiSec.WPA2, -45, 1, listOf("2,4 GHz", "5 GHz"), current = true),
            com.coffeelabs.monitor.data.WifiSpot("So5", com.coffeelabs.monitor.data.WifiSec.WPA2, -60, 1, listOf("5 GHz")),
        )
        val (items, out) = com.coffeelabs.monitor.data.NearLogic.merge(hits, spots)
        fun cells(vararg c: com.coffeelabs.monitor.data.CellSeen) = com.coffeelabs.monitor.data.CellView(true, true, c.toList(), "72406", "Vivo")
        val g4 = com.coffeelabs.monitor.data.CellSeen(com.coffeelabs.monitor.data.CellTech.G4, true, "72406", 10, 1L, -95, "Vivo")
        val g4n = g4.copy(serving = false)
        val g2 = com.coffeelabs.monitor.data.CellSeen(com.coffeelabs.monitor.data.CellTech.G2, true, "72406", 10, 1L, -60, "Vivo")
        var tower = cells(g4, g4n)
        var walked: String? = null
        var scans = 0
        fun c() = context().copy(near = NearAccess(
            scan = { scans++; NearScan(com.coffeelabs.monitor.data.NearView(items, out), tower) },
            cells = { tower to 0 },
            last = { items },
            walk = { addr, _ -> walked = addr; true },
        ))
        for (s in listOf("perto de mim", "o que tem perto de mim?", "aparelhos perto de mim", "radar completo", "geolocalizador de aparelhos")) {
            val r = Assistant.answer(s, c())
            assertEquals("\"$s\": ${r.text}", "Perto de você · 2,4 GHz", r.card?.title)
            // o card de torres vem logo abaixo dos aparelhos
            assertEquals("Torres da operadora", r.cards.single().title)
        }
        val r = Assistant.answer("perto de mim", c())
        assertTrue(r.text, r.text.contains("rastreador que não é seu") && r.text.contains("Torres: nenhum sinal de torre falsa"))
        assertTrue(r.card!!.rows.first().first.startsWith("1. ⚠️"))
        assertTrue("rede só de 5 GHz fica de fora", r.card!!.rows.any { it.first == "Fora da faixa" })
        assertEquals("localizar andando AA:BB:CC:DD:EE:01", r.actions.first().query)
        assertEquals(NearSkill.TOPIC, Assistant.topicOf("perto de mim"))
        // redes continuam com o radar Wi-Fi
        assertEquals(RadarSkill.TOPIC_WIFI, Assistant.topicOf("redes perto de mim"))
        // localizar andando: pelo botão, pelo número e sem número (o suspeito)
        assertTrue(Assistant.answer(r.actions.first().query!!, c()).text.startsWith("🚶 Localizando"))
        assertEquals("AA:BB:CC:DD:EE:01", walked)
        walked = null; Assistant.answer("localizar o 2 andando", c()); assertEquals("AA:BB:CC:DD:EE:02", walked)
        walked = null; Assistant.answer("localizar andando", c()); assertEquals("AA:BB:CC:DD:EE:01", walked)
        // rede Wi-Fi não dá para localizar andando
        val wifiN = items.indexOfFirst { it.wifi } + 1
        assertTrue(Assistant.answer("localizar o $wifiN andando", c()).text.contains("rede Wi-Fi"))
        // 1.70.2 (print de 5/12): "verificar o 4 andando" logo depois do radar Bluetooth = o 4 do card do radar
        val radarHits = listOf(
            com.coffeelabs.monitor.data.RadarHit("11:22:33:44:55:01", "OnePlus Buds Pro 2", -54, mine = true),
            com.coffeelabs.monitor.data.RadarHit("11:22:33:44:55:02", "TY", -66),
            com.coffeelabs.monitor.data.RadarHit("11:22:33:44:55:03", null, -74),
            com.coffeelabs.monitor.data.RadarHit("11:22:33:44:55:04", null, -80, maker = "Samsung"),
        )
        fun rc(nearList: List<com.coffeelabs.monitor.data.NearItem>) = context().copy(lastTopic = RadarSkill.TOPIC, near = NearAccess(
            scan = { NearScan(com.coffeelabs.monitor.data.NearView(items, out), tower) },
            cells = { tower to 0 }, last = { nearList }, walk = { addr, _ -> walked = addr; true }, radar = { radarHits },
        ))
        for (s in listOf("verificar o 4 andando", "localizar o 4 andando", "rastrear o 4 caminhando", "procurar andando o 4", "achar o aparelho 4 andando", "Verifique o 4 andando!")) {
            walked = null
            val w = Assistant.answer(s, rc(items))
            assertTrue("\"$s\": ${w.text}", w.text.startsWith("🚶 Localizando") && !w.missed && !w.failed)
            assertEquals(s, "11:22:33:44:55:04", walked)
        }
        // sem "perto de mim" antes, o número também vem do radar
        walked = null; Assistant.answer("verificar o 2 andando", rc(emptyList()).copy(lastTopic = null)); assertEquals("11:22:33:44:55:02", walked)
        // o card do radar Bluetooth já traz o botão (o mais perto que não é seu)
        val rb = RadarSkill.answer("radar", RadarAccess(scan = { com.coffeelabs.monitor.data.RadarView(true, true, true, radarHits) }, last = { radarHits }, markMine = {}, clear = {}))
        val walkBtn = rb.actions.first { it.label == "Localizar andando" }
        assertEquals("localizar andando 11:22:33:44:55:02", walkBtn.query)
        walked = null; Assistant.answer(walkBtn.query!!, rc(items)); assertEquals("11:22:33:44:55:02", walked)
        // resultado da caminhada
        val fix = com.coffeelabs.monitor.data.WalkFix(2.4f, 45f, 25f, 1f, false, 16)
        val done = NearSkill.walkResult("AA:BB:CC:DD:EE:01", "Rastreador Apple", fix, null, true)
        assertTrue(done.text, done.text.startsWith("📍 Rastreador Apple está a 2,4 m, para o nordeste"))
        assertEquals("localizar andando AA:BB:CC:DD:EE:01", done.actions.first().query)
        assertTrue(NearSkill.walkResult("AA:BB:CC:DD:EE:01", "X", null, com.coffeelabs.monitor.data.WalkMiss.SHORT, true).text.contains("curva no meio"))
        assertTrue(NearSkill.walkResult("AA:BB:CC:DD:EE:01", "X", null, null, false).text.startsWith("Não ouvi X"))
        // torre falsa: só as torres, sem varrer o Bluetooth
        val before = scans
        for (s in listOf("tem torre falsa?", "torre falsa", "torres da operadora", "imsi catcher", "estação falsa por perto?")) {
            val t = Assistant.answer(s, c())
            assertEquals("\"$s\": ${t.text}", "Torres da operadora", t.card?.title)
        }
        assertEquals(before, scans)
        // queda para 2G com 4G por perto: alerta e o botão de desligar o 2G
        tower = cells(g2, g4n)
        val bad = Assistant.answer("torre falsa", c())
        assertEquals(Tone.BAD, bad.card!!.tone)
        assertTrue(bad.text, bad.text.contains("truque clássico da torre falsa"))
        assertEquals(com.coffeelabs.monitor.data.FixAction.MOBILE_NETWORK, bad.actions.first().fix)
        // sem permissão: pede, e volta para "perto de mim"
        val noPerm = context().copy(near = NearAccess({ NearScan(com.coffeelabs.monitor.data.NearView(emptyList(), allowed = false), tower) }, { tower to 0 }, { emptyList() }, { _, _ -> false }))
        assertEquals(ChatAction.Kind.RADAR, Assistant.answer("perto de mim", noPerm).actions.single().kind)
        assertEquals(NearSkill.ASK, Assistant.answer("perto de mim", noPerm).actions.single().query)
        // os botões de pergunta são entendidos
        listOf(NearSkill.ASK, NearSkill.ASK_TOWERS, NearSkill.WALK).forEach { assertFalse(it, Assistant.answer(it, c()).missed) }
        assertTrue(NearSkill.isWalk("localizar andando aa:bb:cc:dd:ee:ff"))
        assertEquals("leste", NearSkill.compass(95f))
        assertEquals("norte", NearSkill.compass(350f))
    }

    @Test
    fun issoEuNaoConsigo() {
        // o print de 4/12, 17h15: depois do por dentro, "chame a api" caía na conversa livre ("Não tenho acesso a APIs externas")
        val porDentro = context(lastActions = listOf(ChatAction("Ver as APIs", ChatAction.Kind.ASK, query = "apis do Shopee")))
        val api = Assistant.answer("chame a api", porDentro)
        assertTrue(api.text, api.text.startsWith("Isso eu não consigo: chamar a API do Shopee."))
        assertFalse(api.missed)
        assertEquals("apis do Shopee", api.actions.first().query)
        // sem app no assunto, e os outros casos conhecidos: o motivo e um caminho que existe
        listOf("chame a api", "você consegue chamar a api?", "ligue para a minha mãe", "manda uma mensagem pro João", "faz um pix de 50 reais",
            "hackeia o wifi do vizinho", "desligue o celular").forEach { q ->
            val r = Assistant.answer(q, context())
            assertTrue("\"$q\": ${r.text}", r.text.startsWith("Isso eu não consigo") || r.text.startsWith("Isso eu não faço"))
            assertFalse("\"$q\" contou como não entendido", r.missed)
            r.actions.forEach { a -> assertFalse("\"$q\" → botão \"${a.label}\" não entendido", Assistant.answer(a.query!!, context()).missed) }
        }
        // sem comando para o pedido: diz que não consegue (não entra nos "mais usados")
        val uber = Assistant.answer("peça um uber", context())
        assertTrue(uber.text, uber.text.startsWith("Isso eu não consigo fazer: não tenho um comando para \"peça um uber\""))
        assertTrue(uber.failed && !uber.missed)
        assertNull(Assistant.useLabel("peça um uber", uber))
        uber.actions.filter { it.kind == ChatAction.Kind.ASK }.forEach { a -> assertFalse(a.label, Assistant.answer(a.query!!, context()).missed) }
        // o que o Hélio já sabe fazer continua igual
        listOf("liga o bluetooth", "desliga o wifi", "apis do helio", "quem foi bloqueado?", "wallet").forEach {
            assertFalse("\"$it\" virou \"não consigo\"", Assistant.answer(it, context()).text.startsWith("Isso eu não"))
        }
    }

    @Test
    fun linksPeloHelio() {
        var mode = com.coffeelabs.monitor.data.LinkGate.Mode.SMART
        fun c(default: Boolean, browser: String? = "Chrome") = context().copy(links = { LinksAccess(default, browser, mode) { mode = it } })
        // o pedido de 4/12 (print dos Apps padrão): "Ajuste para o Hélio abrir links pelo Hélio"
        listOf("abrir links pelo helio", "quero o helio abrir links pelo helio", "helio como navegador", "como ponho o hélio de app de navegação?",
            "quero que os links passem pelo helio", "porteiro de links", "conferir os links antes de abrir").forEach {
            val r = Assistant.answer(it, c(false))
            assertEquals("\"$it\": ${r.text}", "Links pelo Hélio", r.card?.title)
            assertTrue(r.text.contains("App de navegação") && r.text.contains("Chrome"))
            assertEquals(ChatAction.Kind.LINKS_ROLE, r.actions.first().kind)
        }
        // já é o App de navegação: mostra a situação e o modo
        val on = Assistant.answer(LinksSkill.ASK, c(true))
        assertTrue(on.text, on.text.startsWith("✓ Os links já passam por mim"))
        assertTrue(on.card!!.rows.any { it.first == "Situação" && it.second.startsWith("Ligado") })
        assertEquals(LinksSkill.ASK_ALWAYS, on.actions.first().query)
        // modo: sempre perguntar e de volta
        assertTrue(Assistant.answer(on.actions.first().query!!, c(true)).text.startsWith("Feito: todo link para na folha"))
        assertEquals(com.coffeelabs.monitor.data.LinkGate.Mode.ASK, mode)
        val back = Assistant.answer(LinksSkill.ASK, c(true)).actions.first()
        assertEquals(LinksSkill.ASK_SMART, back.query)
        assertTrue(Assistant.answer(back.query!!, c(true)).text.contains("só o suspeito para"))
        assertEquals(com.coffeelabs.monitor.data.LinkGate.Mode.SMART, mode)
        assertTrue(Assistant.answer("sempre perguntar antes de abrir link", c(false)).text.contains("só vale quando o Hélio for o App de navegação"))
        // sem outro navegador instalado, avisa
        assertTrue(Assistant.answer(LinksSkill.ASK, c(true, null)).card!!.rows.any { it.first == "Atenção" })
        // os botões de pergunta são entendidos mesmo sem os dados do celular
        listOf(LinksSkill.ASK, LinksSkill.ASK_ALWAYS, LinksSkill.ASK_SMART).forEach { assertFalse(it, Assistant.answer(it, context()).missed) }
        // link colado continua sendo conferido na conversa (não vira a explicação)
        assertFalse(Assistant.answer("https://itau-seguranca.xyz/login", c(true)).card?.title == "Links pelo Hélio")
    }

    @Test
    fun buscarAparelhosNaRede() {
        fun r(q: String, topic: String? = null) = Assistant.answer(q, context(lastTopic = topic))
        // o pedido do print de 4/12: caía no cartão da conexão do celular
        listOf("quero que verifique o aparelho que acabou de entrar na minha internet", "o aparelho que acabou de entrar na rede", "qual o último aparelho que entrou no wifi?",
            "quem acabou de entrar no wi-fi?", "aparelhos novos na rede").forEach {
            val x = r(it)
            assertTrue("\"$it\" não trouxe o que entrou: ${x.text}", x.text.startsWith("🆕 Acabou de entrar"))
            assertTrue(x.card?.title?.startsWith("Aparelho 3") == true)
        }
        // o histórico continua com o período
        assertFalse(r("quem entrou hoje na rede?").text.startsWith("🆕 Acabou de entrar"))
        // por tipo
        val cam = r("tem câmera na rede?")
        assertTrue(cam.text, cam.text.startsWith("Nenhum(a) câmera respondeu"))
        assertTrue(cam.text.contains("casa alugada"))
        listOf("quais tvs estão no wifi?", "procurar impressora na rede", "quantos celulares estão na rede?", "mostrar câmeras no wi-fi").forEach {
            assertTrue("\"$it\" não buscou por tipo: ${r(it).text}", r(it).text.startsWith("Nenhum(a)"))
        }
        val semNome = r("quais aparelhos sem nome estão na rede?")
        assertTrue(semNome.text, semNome.text.startsWith("Achei 1 aparelho sem nome"))
        // desconhecidos
        val unk = r("aparelhos desconhecidos na rede")
        assertTrue(unk.text, unk.text.startsWith("❔ 1 aparelho(s)"))
        assertTrue(r("tem algum intruso no meu wifi?").text.startsWith("❔ 1 aparelho(s)"))
        // pelo nome e pelo endereço (procure… não vai para a busca na internet)
        assertTrue(r("procure o aparelho sem nome na rede").text.startsWith("Achei 1 aparelho sem nome"))
        r("procurar o 192.168.0.23 na rede").let { assertTrue("${it.text} | ${it.card?.title}", it.card?.title?.startsWith("Aparelho 3") == true) }
        assertTrue(r("tirar aparelho desconhecido do wifi").text.contains("só o roteador decide"))
        assertTrue(r("procurar a geladeira na rede").text.startsWith("Não achei \"geladeira\""))
        assertTrue(r("verifique o aparelho 192.168.0.23").card?.title?.startsWith("Aparelho 3") == true)
        assertTrue(r("investigar o aparelho 192.168.0.23").card?.title?.startsWith("Aparelho 3") == true)
        // comandos
        val help = r("comandos da rede")
        assertEquals("Buscar aparelhos na rede", help.card?.title)
        help.actions.forEach { a -> assertFalse("botão \"${a.label}\" não entendido", r(a.query!!).missed) }
        // ficha: botões pelo endereço (valem fora da lista)
        updates.clear()
        val det = r("investigar o aparelho 192.168.0.23")
        assertTrue(det.actions.any { it.query == "o aparelho 192.168.0.23 é de casa" })
        // a ficha vem como folha de relatório (o mesmo desenho do PDF), dentro da conversa
        assertEquals("Ficha do aparelho", det.card?.sheet?.lines?.first()?.text)
        assertTrue(r("o aparelho que acabou de entrar na rede").card?.sheet?.lines?.any { it.text.startsWith("🆕 Acabou de entrar") } == true)
        assertTrue(r("o aparelho 192.168.0.23 é de casa").text.startsWith("✓ Aparelho sem nome"))
        assertEquals(Triple("192.168.0.23", null, true), updates.last())
        assertTrue(r("não conheço o aparelho 192.168.0.23").text.startsWith("Anotei"))
        assertEquals(Triple("192.168.0.23", null, false), updates.last())
    }

    @Test
    fun avisoDeAparelhoNovoNaConversa() {
        val alert = com.coffeelabs.monitor.brain.HelioAlert(7, "lan:n:amzn.dmgr:b4c1", "🆕 Aparelho novo no Wi-Fi \"Casa\"",
            "📺 Amazon Fire TV (192.168.0.23) entrou na rede. Se não é de ninguém da casa, troque a senha do Wi-Fi.", 1, 0)
        val o = com.coffeelabs.monitor.brain.AlertTalk.opening(alert, "11:37")
        assertEquals(LanSkill.FOCUS + "192.168.0.23", o.topic)
        // "verifique" logo depois do aviso: a ficha do aparelho (antes: "Verificar o quê?")
        val c = context(lastTopic = o.topic)
        val v = Assistant.answer("verifique", c)
        assertTrue(v.text, v.card?.title?.startsWith("Aparelho 3") == true)
        // respostas curtas valem para o aparelho do aviso
        updates.clear()
        assertTrue(Assistant.answer("não conheço", c).text.startsWith("Anotei"))
        assertEquals(Triple("192.168.0.23", null, false), updates.last())
        assertTrue(Assistant.answer("é de casa", c).text.startsWith("✓"))
        assertEquals(Triple("192.168.0.23", null, true), updates.last())
        assertTrue(Assistant.answer("o que é esse aparelho?", c).card?.title?.startsWith("Aparelho 3") == true)
        // todos os botões do aviso são entendidos
        o.buttons.forEach { (label, q) -> assertFalse("botão \"$label\" não entendido", Assistant.answer(q, context()).missed) }
        // vários aparelhos: "verifique" mostra os novos
        val many = com.coffeelabs.monitor.brain.AlertTalk.opening(alert.copy(title = "🆕 2 aparelhos novos no Wi-Fi \"Casa\"", text = "📺 TV, ❔ Aparelho sem nome. Abra o Hélio para ver."), "11:40")
        assertEquals(LanSkill.FOCUS_MANY, many.topic)
        assertTrue(Assistant.answer("verifique", context(lastTopic = many.topic)).text.startsWith("🆕 Acabou de entrar"))
        // sem o assunto da rede, "não conheço" não vira nada da rede
        assertFalse(Assistant.answer("não conheço", context()).text.startsWith("Anotei"))
    }

    @Test
    fun conversaFluida() {
        fun r(q: String) = Assistant.answer(q, context())
        // "olá" nunca repete a saudação inicial: cumprimenta e puxa conversa
        listOf("olá", "oi", "bom dia", "oi helio").forEach {
            val hello = r(it)
            assertFalse(hello.missed)
            assertTrue("repetiu a saudação: ${hello.text}", hello.text != Assistant.greeting().text && hello.text.length > 20)
        }
        // educação e enrolação não atrapalham
        listOf(
            "hélio, você poderia me mostrar as minhas câmeras por favor?", "oi hélio, será que você consegue checar o roteador pra mim?",
            "queria saber quem está no meu wifi", "me diz aí como está o clima", "tem como você procurar atualização?",
            "quem te criou?", "você me escuta?", "tô entediado", "vou dormir", "cheguei em casa", "não era isso",
            "o que você não entendeu?",
        ).forEach { assertFalse("não entendeu: \"$it\"", r(it).missed) }
        // a correção de digitação não pode trocar palavras comuns por outras
        listOf("tentar novamente", "me fala", "isso e grave", "quatro", "tocar", "houve", "mudou", "vigia").forEach {
            assertEquals(it, Understand.clean(it))
        }
        // dois pedidos numa frase
        val two = r("mostra a câmera da garagem e checa o roteador")
        assertEquals("c1", two.camera)
        assertTrue(two.text.contains("roteador", ignoreCase = true))
        // "microfone e câmera" continua sendo um pedido só
        assertNull(r("quem usa microfone e câmera?").camera)
        // frases não entendidas ficam guardadas (sem números)
        val mem = HelioMemory.at(memFile)
        mem.clearMisses()
        mem.recordMiss("xablau do zorp")
        mem.recordMiss("ligar para 11 99999-8888")
        assertEquals(listOf("xablau do zorp"), mem.misses())
        assertTrue(r("o que você não entendeu?").card?.rows?.any { it.first == "xablau do zorp" } == true)
    }

    @Test
    fun rotinasHistoricoEManual() {
        fun r(q: String) = Assistant.answer(q, context())
        // histórico
        val h = r("histórico da rede")
        assertEquals(3, h.card?.rows?.size)
        assertTrue(h.text.contains("2 entrada(s) e 1 saída(s)"))
        assertEquals(1, r("quem saiu da rede?").card?.rows?.size)
        assertFalse(r("o que conectou de madrugada?").missed)
        // rotinas
        assertEquals("Rotina da noite", r("vou dormir").card?.title)
        assertEquals("Rotina de saída", r("saí de casa").card?.title)
        assertEquals(1_000L, marks["left"])
        val back = r("cheguei em casa")
        assertEquals("Rotina de chegada", back.card?.title)
        assertTrue(back.text.contains("nunca tinha visto"))
        // status de 30 em 30 minutos
        assertTrue(r("status de segurança").text.contains("tudo seguro"))
        r("parar status de segurança"); assertFalse(statusOn)
        r("ligar status de segurança"); assertTrue(statusOn)
        // manual de API
        assertTrue(r("verificar manual de api").actions.any { it.kind == ChatAction.Kind.PICK_DOC })
        assertFalse(r("como validar uma api?").missed)
        val good = com.coffeelabs.monitor.data.DocCheck.analyze("api.html", """<html><body><h1>API</h1>
            <pre>POST https://api.banco.com.br/v1/pix</pre><pre>GET https://api.banco.com.br/v1/pix/{id}</pre><pre>DELETE https://api.banco.com.br/v1/pix/{id}</pre>
            <p>Authorization: Bearer SEU_TOKEN. Idempotency-Key obrigatória. Webhook com assinatura HMAC. Sandbox disponível. Rate limit 429.</p></body></html>""", 900)
        assertTrue(good.isApiDoc)
        assertEquals(com.coffeelabs.monitor.data.DocCheck.Level.GOOD, good.level)
        assertTrue(DocSkill.report(good).text.startsWith("✓"))
        // biblioteca .js de CDN conhecido NÃO é "arquivo de programa" (alarme falso corrigido na 0.26.1)
        val cdn = com.coffeelabs.monitor.data.DocCheck.analyze("docs.html", """<html><script src="https://cdnjs.cloudflare.com/ajax/libs/highlight.js/11.9.0/highlight.min.js"></script>
            <script src="https://cdn.jsdelivr.net/npm/marked/marked.min.js"></script><link href="https://cdn.jsdelivr.net/x.js">
            <pre>POST https://api.x.com.br/a</pre><pre>GET https://api.x.com.br/b</pre><pre>PUT https://api.x.com.br/c</pre><p>Authorization Bearer; webhook signature; idempotency; sandbox; rate limit</p></html>""", 800)
        assertEquals(com.coffeelabs.monitor.data.DocCheck.Level.INFO, cdn.level) // só uma observação, sem alerta
        assertTrue(DocSkill.report(cdn).text.startsWith("✓"))
        val weak = com.coffeelabs.monitor.data.DocCheck.analyze("api.html", """<html><pre>POST http://api.pagamentos-x.com/pix?token=abc</pre><pre>GET http://api.pagamentos-x.com/saldo</pre>
            <pre>PUT http://api.pagamentos-x.com/conta</pre><p>webhook de pagamento</p><code>"client_secret": "9f8Kq2LmZx71PbVtR4wYc6Dn0aHs"</code></html>""", 500)
        assertEquals(com.coffeelabs.monitor.data.DocCheck.Level.WARN, weak.level)
        listOf("sem HTTPS", "na própria URL", "chave/senha que parece de verdade", "webhook").forEach { w -> assertTrue("faltou: $w", weak.findings.any { w in it.text }) }
        val evil = com.coffeelabs.monitor.data.DocCheck.analyze("manual.html", """<html><script>eval(atob("ZG9jdW1lbnQ="));window.location="https://xn--bnco-0na.com/login"</script>
            <form action="https://coleta.site/x"><input type="password"></form><a href="https://x.site/app.apk">baixar</a></html>""", 400)
        assertEquals(com.coffeelabs.monitor.data.DocCheck.Level.BAD, evil.level)
        assertTrue(DocSkill.report(evil).actions.first().danger)
        assertTrue(evil.findings.count { it.level == com.coffeelabs.monitor.data.DocCheck.Level.BAD } >= 4)
    }

    // ---------- raio-X de app e abrir ao desbloquear ----------

    private fun fakeApp(label: String, pkg: String, system: Boolean = false, side: Boolean = false, perms: List<String> = emptyList(), updatedDaysAgo: Long = 3) = com.coffeelabs.monitor.data.AppEntry(
        packageName = pkg, label = label, uid = 10_000, isSystem = system, enabled = true, versionName = "1.2.3",
        installer = if (side) "com.google.android.packageinstaller" else if (system) null else "com.android.vending", sideloaded = side,
        firstInstall = 0L, lastUpdate = System.currentTimeMillis() - updatedDaysAgo * 86_400_000L, targetSdk = 35, granted = emptySet(), sensitiveGranted = perms,
        requestsOverlay = false, requestsInstallPackages = false, hasLauncher = true, sizeBytes = 1_000L, cacheBytes = 10L,
        foregroundMs24h = 0L, foregroundMs7d = 3_600_000L, lastUsed = null, dataBytes7d = 5_000_000L, risk = 0,
    )

    private val fakeApps = listOf(
        fakeApp("Instagram", "com.instagram.android", perms = listOf("Câmera", "Microfone", "Localização precisa", "Contatos")),
        fakeApp("WhatsApp", "com.whatsapp", perms = listOf("Câmera", "Microfone")),
        fakeApp("Nubank", "com.nu.production"),
        fakeApp("Chrome", "com.android.chrome", system = true),
        fakeApp("Telefone", "com.samsung.android.dialer", system = true),
        fakeApp("Câmera", "com.sec.android.app.camera", system = true),
        fakeApp("Hélio", "com.coffeelabs.monitor", side = true),
        fakeApp("Lanterna Turbo", "x.y.lanterna", side = true, perms = listOf("Ler SMS", "Contatos"), updatedDaysAgo = 500),
    )

    private fun withApps(subject: String? = null, more: List<ChatAction> = emptyList(), known: Set<String> = emptySet()) = context(subject = subject, more = more).copy(
        apps = { fakeApps },
        report = {
            val f = listOf(
                com.coffeelabs.monitor.data.Finding("sus:x.y.lanterna", com.coffeelabs.monitor.data.Severity.HIGH, "Fora da loja com acesso sensível: Lanterna Turbo", "", "x.y.lanterna", com.coffeelabs.monitor.data.FixAction.UNINSTALL),
                com.coffeelabs.monitor.data.Finding("acc:x.y.lanterna", com.coffeelabs.monitor.data.Severity.HIGH, "Acessibilidade: Lanterna Turbo", "", "x.y.lanterna", com.coffeelabs.monitor.data.FixAction.ACCESSIBILITY),
            )
            com.coffeelabs.monitor.data.SecurityReport(0L, 60, f, mapOf(com.coffeelabs.monitor.data.Severity.HIGH to 2))
        },
        trust = TrustAccess(list = { known.map { com.coffeelabs.monitor.data.TrustStore.Record(it, it, emptySet(), null, null, 0L) } }, trust = { _, _ -> }, untrust = { false }),
    )

    @Test
    fun raioXDeApp() {
        fun r(q: String, subject: String? = null, more: List<ChatAction> = emptyList()) = Assistant.answer(q, withApps(subject, more))
        // todos estes jeitos de perguntar caem no raio-X do app instalado
        listOf(
            "o instagram é seguro?", "Instagram é confiável?", "o insta é seguro?", "o intagram é seguro?", "posso confiar no instagram?", "é seguro usar o instagram?",
            "dá pra confiar no instagram", "pesquise sobre o instagram", "o que você sabe sobre o instagram?", "raio-x do instagram", "analisa o instagram",
            "o instagram me espiona?", "o instagram tem vírus?", "permissões do instagram", "quais acessos o instagram tem?", "o que o instagram acessa?",
            "hélio, o instagram é seguro mesmo?", "o app do instagram é seguro?", "será que o instagram é seguro?",
        ).forEach { assertEquals("\"$it\" não fez o raio-X", "Raio-X: Instagram", r(it).card?.title) }
        // app da loja, atualizado, sem achado: verde, com os acessos ligados e o limite do que dá para ver
        val ok = r("o instagram é seguro?")
        assertEquals(Tone.GOOD, ok.card?.tone)
        assertTrue(ok.text, ok.text.startsWith("✓ Instagram parece seguro aqui: veio da Google Play"))
        assertTrue(ok.text, "4 acessos sensíveis ligados: Câmera, Microfone, Localização precisa e Contatos" in ok.text)
        assertTrue(ok.text, "não o que a empresa faz com os dados" in ok.text)
        assertTrue(ok.actions.any { it.kind == ChatAction.Kind.FIX && it.fix == com.coffeelabs.monitor.data.FixAction.APP_DETAILS && it.pkg == "com.instagram.android" })
        // nada de internet na resposta: as fontes ficam guardadas e só aparecem se você pedir
        assertTrue(ok.actions.none { it.kind == ChatAction.Kind.LINK })
        assertEquals("Instagram", ok.subject)
        assertTrue(ok.more.all { it.url!!.startsWith("https://") })
        assertTrue(ok.more.any { it.url == "https://reports.exodus-privacy.eu.org/reports/search/com.instagram.android" })
        listOf("pesquisa isso", "manda o link", "outra fonte").forEach { assertEquals("\"$it\" não trouxe as fontes", ok.more, r(it, "Instagram", ok.more).actions) }
        // continua o assunto com outro app
        assertEquals("Raio-X: WhatsApp", r("e o whatsapp?", "Instagram", ok.more).card?.title)
        assertEquals("Raio-X: WhatsApp", r("o zap é seguro?").card?.title)
        assertEquals("Raio-X: Nubank", r("o nubank é confiável?").card?.title)
        // app de fábrica
        assertTrue(r("o chrome é seguro?").text.contains("veio de fábrica"))
        // app de fora da loja com acesso forte: vermelho, com botão para tirar
        val bad = r("a lanterna turbo é segura?")
        assertEquals(Tone.BAD, bad.card?.tone)
        assertTrue(bad.text, bad.text.startsWith("🚨 Eu não confiaria no Lanterna Turbo"))
        assertTrue(bad.actions.any { it.fix == com.coffeelabs.monitor.data.FixAction.UNINSTALL && it.danger })
        // de fora da loja, mas você marcou como conhecido e não há achado: não vira alerta de novo
        val known = AppCheckSkill.report(fakeApps.first { it.label == "Hélio" }, emptyList(), known = true, hasUsage = true)
        assertEquals(Tone.GOOD, known.card?.tone)
        // sem atualização há mais de um ano: atenção
        val old = AppCheckSkill.report(fakeApp("Velho", "a.b.velho", updatedDaysAgo = 500), emptyList(), known = false, hasUsage = false)
        assertEquals(Tone.NEUTRAL, old.card?.tone)
        assertTrue(old.text, "sem atualização há mais de 1 ano" in old.text)
        // não instalado: só afirma isso quando você disse que é um app; senão segue o caminho de sempre (busca)
        val missing = r("o app tiktok é seguro?")
        assertTrue(missing.text, missing.text.startsWith("Não achei \"Tiktok\" instalado aqui"))
        assertTrue(missing.offer.isNotEmpty() && missing.card == null)
        assertFalse(r("o tiktok é seguro?").text.startsWith("Não achei"))
        assertNull(r("o tiktok é seguro?").card)
        // nome parecido não basta: "telegram" não é o app "Telefone"
        assertNull(r("o telegram é seguro?").card)
        assertTrue(r("esse app é seguro?").text.startsWith("Me diga o nome do app"))
        // não pode roubar os outros comandos
        assertTrue(r("isso é golpe?").text.startsWith("Cole aqui"))
        assertTrue(r("pesquisar golpe do pix").text.startsWith("Busca por"))
        assertTrue(r("pesquisar instagram no google").text.startsWith("Busca por"))
        assertEquals("com.instagram.android", r("abrir instagram").launch)
        assertTrue(r("eu conheço o instagram").text.startsWith("Combinado: Instagram"))
        assertTrue(r("checar roteador").text.contains("ponto(s) para melhorar"))
        assertTrue(r("quem está no meu wifi?").text.startsWith("Encontrei 3 aparelhos"))
        listOf(
            "esse wifi é seguro?", "meu roteador é seguro?", "esse link é seguro?", "a câmera é segura?", "o hélio é seguro?", "estou seguro?", "você me espiona?",
            "procurar atualização", "varredura agora", "verificar manual de api", "quem usa o microfone?", "e a bateria?", "o que você sabe fazer?", "tem algo suspeito?",
        ).forEach { assertFalse("\"$it\" caiu no raio-X de app", r(it, "Instagram").card?.title?.startsWith("Raio-X") == true) }
        // sem apps com esse nome, as frases continuam sendo entendidas (não viram "não entendi")
        listOf("o instagram é seguro?", "pesquise sobre o instagram", "esse app é seguro?").forEach { assertFalse("não entendeu: \"$it\"", Assistant.answer(it, context()).missed) }
    }

    @Test
    fun abrirAoDesbloquear() {
        var on = false
        fun ctx(touch: Boolean, lock: Boolean = false) = context().copy(
            touchOn = touch,
            settings = SettingsAccess(
                appLockOn = lock, deviceSecure = true, installGuardOn = true, setInstallGuard = {}, spotOn = true, setSpot = {},
                lastSpot = { null }, spotNow = { "ok" }, dark = true, unlockOpenOn = on, setUnlockOpen = { on = it },
            ),
        )
        // com o Hélio Toque ligado: liga na hora
        listOf(
            "abrir ao desbloquear", "abre sozinho quando eu desbloquear o celular", "quando eu desbloquear o celular você já fica aberto?",
            "helio, abra automaticamente ao destravar o celular", "já abrir no desbloqueio", "aparecer quando eu desbloquear",
        ).forEach {
            on = false
            val r = Assistant.answer(it, ctx(touch = true))
            assertTrue("\"$it\" não ligou: ${r.text}", on && r.text.startsWith("Combinado: desbloqueou o celular"))
        }
        // a digital do Hélio continua valendo (abrir sozinho não pula a trava)
        assertTrue(Assistant.answer("abrir ao desbloquear", ctx(touch = true, lock = true)).text.contains("A digital do Hélio continua valendo"))
        // desligar
        listOf("não abrir ao desbloquear", "pare de abrir ao desbloquear", "desligar abrir ao desbloquear").forEach {
            on = true
            val r = Assistant.answer(it, ctx(touch = true))
            assertTrue("\"$it\" não desligou: ${r.text}", !on && r.text.startsWith("Pronto, não apareço mais"))
        }
        // sem o Hélio Toque: explica e mostra como ligar (o pedido fica guardado)
        on = false
        val need = Assistant.answer("abrir ao desbloquear", ctx(touch = false))
        assertTrue(need.text, on && "Hélio Toque precisa estar ligado" in need.text)
        assertTrue(need.actions.any { it.fix == com.coffeelabs.monitor.data.FixAction.ACCESSIBILITY })
        // aparece nas configurações
        on = true
        assertTrue(Assistant.answer("configurações do hélio", ctx(touch = true)).card?.rows?.contains("Abrir ao desbloquear" to "✓ ligado") == true)
        // não pode roubar: memórias, número bloqueado, queixa de app abrindo sozinho
        on = false
        listOf("desbloquear memórias", "desbloqueia 11 99999-8888", "o celular está abrindo app sozinho", "abrir wifi", "abrir instagram").forEach {
            val r = Assistant.answer(it, ctx(touch = true))
            assertFalse("\"$it\" ligou o abrir ao desbloquear", on || r.text.startsWith("Combinado: desbloqueou"))
        }
        // a correção de digitação não troca mais estas palavras ("sozinho" virava "vizinho", "aberto" virava "alerta")
        listOf("sozinho", "aberto", "confiar").forEach { assertEquals(it, Understand.clean(it)) }
        // regras de quando NÃO abrir
        val u = com.coffeelabs.monitor.guard.UnlockOpen
        assertNull(u.skipReason(on = true, inCall = false, touchBusy = false, helioVisible = false, sinceLastMs = -1))
        assertNull(u.skipReason(on = true, inCall = false, touchBusy = false, helioVisible = false, sinceLastMs = 60_000))
        assertEquals("desligado", u.skipReason(on = false, inCall = false, touchBusy = false, helioVisible = false, sinceLastMs = -1))
        assertEquals("ligação em andamento", u.skipReason(on = true, inCall = true, touchBusy = false, helioVisible = false, sinceLastMs = -1))
        assertEquals("Hélio Toque no meio de uma ação", u.skipReason(on = true, inCall = false, touchBusy = true, helioVisible = false, sinceLastMs = -1))
        assertEquals("o Hélio já está na tela", u.skipReason(on = true, inCall = false, touchBusy = false, helioVisible = true, sinceLastMs = -1))
        assertEquals("desbloqueio repetido", u.skipReason(on = true, inCall = false, touchBusy = false, helioVisible = false, sinceLastMs = 300))
    }

    @Test
    fun quemBaixouMeuCodigo() {
        fun gh(days: List<com.coffeelabs.monitor.github.CloneDay>) = context().copy(
            github = GitHubAccess(
                user = "teste", hasToken = true, lastCheck = 0L, lastError = null,
                connect = { null }, disconnect = {}, recent = { emptyList() }, repos = { emptyList() }, builds = { emptyList() },
                isOn = { true }, setOn = { _, _ -> }, cloneDays = { if (days.isEmpty()) emptyList() else listOf("Helio-Monitor" to days) },
            ),
        )
        val mine = listOf(com.coffeelabs.monitor.github.CloneDay("2026-11-18", 71, 71, 22, true), com.coffeelabs.monitor.github.CloneDay("2026-11-19", 48, 48, 45, true))
        // downloads que batem com os builds: resposta calma, com os números lado a lado
        val ok = Assistant.answer("quem baixou meu código?", gh(mine))
        assertTrue(ok.text, ok.text.startsWith("Os downloads batem com os seus builds"))
        assertEquals(Tone.GOOD, ok.card?.tone)
        assertEquals("48 downloads · 45 builds ✓", ok.card?.rows?.last()?.second)
        // botão "Detalhes" do pop-up e outros jeitos de perguntar
        listOf("quem baixou o codigo do github Helio-Monitor", "alguém clonou meu repositório?", "downloads do código").forEach {
            assertEquals(it, 2, Assistant.answer(it, gh(mine)).card?.rows?.size)
        }
        // download em dia sem build nem alteração: continua sendo alerta
        val bad = Assistant.answer("quem baixou meu código?", gh(mine + com.coffeelabs.monitor.github.CloneDay("2026-11-22", 1, 1, 0, false)))
        assertTrue(bad.text, bad.text.startsWith("Tem download que não bate"))
        assertEquals(Tone.BAD, bad.card?.tone)
        assertTrue(bad.card?.rows?.last()?.second.orEmpty().endsWith("⚠"))
        assertFalse(Assistant.answer("quem baixou meu código?", gh(emptyList())).missed)
        // "visitas" continua sendo a outra resposta
        assertFalse(Assistant.answer("visitas do github", gh(mine)).text.startsWith("Os downloads"))
    }

    @Test
    fun cartaoNoChat() {
        // 1.55.0: número inválido diz o porquê; válido (o chat esconde antes) diz a bandeira; "como confere" explica
        val c = context()
        val bad = Assistant.answer("valida o cartão 4532 0151 1283 0367", c)
        assertTrue(bad.text, bad.text.startsWith("Esse número NÃO é um cartão válido"))
        assertEquals("Cartão", bad.card?.title)
        val ok = Assistant.answer("valida o cartão 4532 0151 1283 0366", c)
        assertTrue(ok.text, ok.text.startsWith("Número de cartão Visa válido no formato"))
        ok.actions.forEach { a -> assertFalse(a.label, Assistant.answer(a.query!!, c).missed) }
        assertTrue(Assistant.answer("como o helio confere cartao", c).text.contains("Luhn"))
        assertTrue(Assistant.answer("valida meu cartao", c).text.startsWith("Mande o número"))
        assertTrue(CardSkill.hidden(com.coffeelabs.monitor.data.CardCheck.find("4532015112830366")).contains("Visa final 0366"))
        // conversa sobre cartão sem número não é com ele
        assertFalse(Assistant.answer("meu cartão foi clonado, o que faço?", c).text.startsWith("Mande o número"))
    }

    @Test
    fun segurancaDoBitcoin() {
        // 1.50.0: a visão geral e cada tema entendem; os botões também
        val c = context()
        val all = Assistant.answer("segurança do bitcoin", c)
        assertEquals(BtcSkill.TOPIC, all.card?.title)
        assertEquals(12, all.actions.size)
        all.actions.forEach { a ->
            val r = Assistant.answer(a.query!!, c)
            assertFalse(a.label, r.missed)
            assertEquals(a.label, a.label, r.card?.title)
            r.actions.forEach { b -> assertFalse(a.label + " → " + b.label, Assistant.answer(b.query!!, c).missed) }
        }
        listOf("o bitcoin é seguro?", "como proteger meu btc").forEach { assertEquals(it, BtcSkill.TOPIC, Assistant.answer(it, c).card?.title) }
        assertEquals("Frase de recuperação (seed)", Assistant.answer("o que é seed?", c).card?.title)
        // conferir
        val ok = Assistant.answer("confere esse endereço bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", c)
        assertEquals("Endereço de Bitcoin", ok.card?.title)
        assertEquals("sim ✓", ok.card?.rows?.firstOrNull { it.first == "Válido" }?.second)
        val bad = Assistant.answer("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t5", c)
        assertEquals("NÃO 🚨", bad.card?.rows?.firstOrNull { it.first == "Válido" }?.second)
        assertEquals("Comparar endereços", Assistant.answer("compare bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4 com bc1qwzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzv8f3t4", c).card?.title)
        assertEquals("Pagamento em Bitcoin", Assistant.answer("bitcoin:1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa?amount=0.5", c).card?.title)
        // o preço continua com a cotação
        assertFalse(Assistant.answer("preço do bitcoin", c).card?.title == BtcSkill.TOPIC)
    }

    @Test
    fun camadaDaConversa() {
        // 1.44.0: depois do cartão do GitHub, "ele está privado?" e "verifique" valem para o repositório do cartão
        val repo = com.coffeelabs.monitor.github.GhRepo("vt/Helio-Monitor", "Helio-Monitor", true, 0, 0, 0L)
        val gh = GitHubAccess(
            user = "teste", hasToken = true, lastCheck = 0L, lastError = null,
            connect = { null }, disconnect = {}, recent = { emptyList() }, repos = { listOf(repo) }, builds = { emptyList() },
            isOn = { true }, setOn = { _, _ -> }, repoNames = setOf("Helio-Monitor"),
            detail = { n -> if (n == "Helio-Monitor") com.coffeelabs.monitor.github.GhRepoDetail(repo, "", "Kotlin", "main", 0, 1, 10, 0L, emptyList(), null, null, "https://github.com/vt/Helio-Monitor") else null },
        )
        val card = ChatCard("Atividades recentes", listOf("Apagado em Helio-Monitor" to "há 1 dias", "Branch nova em Helio-Monitor" to "há 1 dias", "0 commits em Helio-Monitor" to "há 1 dias"))
        val c = context(lastTopic = GitHubSkill.TOPIC).copy(github = gh, lastCard = card)
        // 1.46.0: "está privado?" responde SIM ou NÃO, na view própria
        listOf("ele esta privado?", "ele está privado?", "verifique se está privado", "é público?").forEach { q ->
            val r = Assistant.answer(q, c)
            assertFalse(q, r.missed)
            assertTrue(q + " → " + r.text, r.text.startsWith("Sim"))
            assertEquals(q, Verdict("Está privado?", true, "Helio-Monitor"), r.card?.verdict)
        }
        Assistant.answer("verifique", c).let { r ->
            assertTrue(r.text, r.text.startsWith("Helio-Monitor"))
            assertEquals("privado 🔒", r.card?.rows?.firstOrNull { it.first == "Visibilidade" }?.second)
        }
        // "visualizar": o cartão do chat, com o assunto e do que estamos falando
        val v = Assistant.answer("visualizar", c)
        assertEquals("Casa", v.card?.title)
        assertEquals(GitHubSkill.TOPIC, v.card?.rows?.firstOrNull { it.first == "Assunto agora" }?.second)
        assertEquals("Helio-Monitor", v.card?.rows?.firstOrNull { it.first == "Falando de" }?.second)
        assertTrue(v.card?.rows.orEmpty().any { it.first == "Lembranças" })
        listOf("card do chat", "resumo do chat", "visualizar este chat", "mostra").forEach { assertEquals(it, "Casa", Assistant.answer(it, c).card?.title) }
        // os botões do cartão entendem (o cartão vira o último da conversa)
        val after = c.copy(lastCard = v.card)
        v.actions.forEach { a -> assertFalse(a.label, Assistant.answer(a.query!!, after).missed) }
        assertEquals(true, Assistant.answer("esta privado?", after).card?.verdict?.yes)
        // "mostra de novo": a resposta do assunto outra vez
        assertFalse(Assistant.answer("mostra de novo", c).missed)
        // sem nada na conversa: pergunta do quê, em vez de chutar outro comando
        val none = Assistant.answer("verifique", context())
        assertTrue(none.text, none.text.startsWith("Verificar o quê?"))
        none.actions.forEach { a -> assertFalse(a.label, Assistant.answer(a.query!!, context()).missed) }
        assertTrue(Assistant.answer("ele está privado?", context()).text.startsWith("Privado o quê?"))
        // frase com objeto próprio continua com o comando dela
        assertNull(com.coffeelabs.monitor.brain.Camada.ask("verificar o site loja.com.br"))
    }

    @Test
    fun privadoSimOuNao() {
        // 1.46.0: perguntas diretas de visibilidade viram a view de SIM / NÃO; pedir para travar continua com a trava
        val helio = com.coffeelabs.monitor.github.GhRepo("vt/Helio-Monitor", "Helio-Monitor", true, 0, 0, 0L)
        val site = com.coffeelabs.monitor.github.GhRepo("vt/Site", "Site", false, 0, 0, 0L)
        fun gh(list: List<com.coffeelabs.monitor.github.GhRepo>, token: Boolean = true) = context().copy(
            github = GitHubAccess(
                user = "teste", hasToken = token, lastCheck = 0L, lastError = null,
                connect = { null }, disconnect = {}, recent = { emptyList() }, repos = { list }, builds = { emptyList() },
                isOn = { true }, setOn = { _, _ -> }, repoNames = list.map { it.name }.toSet(),
            ),
        )
        val all = gh(listOf(helio))
        listOf("meu github está privado?", "meu github esta privado", "meus repositórios estão privados?", "o github está público?").forEach { q ->
            val r = Assistant.answer(q, all)
            assertEquals(q + " → " + r.text, Verdict("Está privado?", true, "Seu GitHub"), r.card?.verdict)
        }
        val mixed = gh(listOf(helio, site))
        Assistant.answer("meu github está privado?", mixed).let { r ->
            assertEquals(r.text, false, r.card?.verdict?.yes)
            assertTrue(r.text, r.text.startsWith("Não"))
            assertEquals("público", r.card?.rows?.first()?.second)
        }
        Assistant.answer("o repositório Site é público?", mixed).let { assertEquals(it.text, Verdict("Está privado?", false, "Site"), it.card?.verdict) }
        Assistant.answer("o monitor hélio está privado?", mixed).let { assertEquals(it.text, Verdict("Está privado?", true, "Helio-Monitor"), it.card?.verdict) }
        // sem token o GitHub só mostra os públicos: não dá para dizer SIM
        Assistant.answer("meu github está privado?", gh(emptyList(), token = false)).let { assertNull(it.text, it.card?.verdict?.yes); assertTrue(it.text, it.text.startsWith("Não sei")) }
        // pedido de mudar não é pergunta
        Assistant.answer("deixar o repositorio Site privado", mixed).let { assertNull(it.text, it.card?.verdict); assertTrue(it.text, "Danger Zone" in it.text) }
    }

    @Test
    fun perguntaAbreAAbaGitHub() {
        // com a aba na tela, visitas/downloads/commits/cópias abrem a view; o chat só avisa
        val c = context().copy(
            github = GitHubAccess(
                user = "teste", hasToken = true, lastCheck = 0L, lastError = null,
                connect = { null }, disconnect = {}, recent = { emptyList() }, repos = { emptyList() }, builds = { emptyList() },
                isOn = { true }, setOn = { _, _ -> }, panel = true, repoNames = setOf("Helio-Monitor"),
            ),
        )
        listOf(
            "visitas do github" to "visitas", "quem visitou meu repositório?" to "visitas",
            "quem baixou meu código?" to "downloads", "alguém clonou meu repositório?" to "downloads",
            "quem baixou o Helio-Monitor no github" to "downloads",
            "commits do github" to "commits", "alguém copiou meu repositório?" to "commits",
            "aba do github" to "resumo",
        ).forEach { (q, tab) ->
            val r = Assistant.answer(q, c)
            assertEquals(q, tab, r.github)
            assertTrue(q, r.card == null && r.text.startsWith("Abri"))
        }
        assertEquals("Helio-Monitor", Assistant.answer("quem baixou o Helio-Monitor no github", c).githubRepo)
        // configuração e o resto do GitHub continuam na conversa
        listOf("silenciar visitas do github", "pare de avisar commits", "status dos builds", "meus repositórios").forEach {
            assertNull(it, Assistant.answer(it, c).github)
        }
        // sem a aba (contexto antigo), nada muda
        assertNull(Assistant.answer("visitas do github", context()).github)
    }

    @Test
    fun manualDoKotlin() {
        fun r(q: String, topic: String? = null) = Assistant.answer(q, context(lastTopic = topic))
        fun link(x: Reply) = x.actions.firstOrNull { it.kind == ChatAction.Kind.LINK }?.url.orEmpty()
        assertTrue("manual vazio", kotlinDocs.size > 500)
        // pergunta em português → seção do manual, com exemplo e link para a página oficial
        val list = r("como criar uma lista em kotlin?")
        assertTrue(list.text, list.text.startsWith("📘") && "listOf" in list.text)
        assertTrue(link(list).startsWith("https://kotlinlang.org/docs/"))
        assertEquals("Kotlin", list.subject)
        listOf(
            "o que é null safety no kotlin" to "null", "corrotinas no kotlin" to "coroutine", "como faço um loop em kotlin?" to "loop",
            "qual a diferença entre val e var no kotlin" to "val", "o que é uma data class" to "data class", "como tratar erro em kotlin" to "catch",
            "herança em kotlin" to "inherit", "kotlin when" to "when", "como filtrar uma lista em kotlin" to "filter", "funções de extensão kotlin" to "extension",
        ).forEach { (q, word) ->
            val x = r(q)
            assertFalse("não entendeu: $q", x.missed || x.failed)
            assertTrue("$q → ${x.text.take(80)}", x.text.startsWith("📘") && x.text.contains(word, ignoreCase = true))
            assertTrue(q, link(x).startsWith("https://kotlinlang.org/docs/"))
        }
        // erro de digitação em "kotlin" e botão "ver também" (abre a seção pelo número)
        assertTrue(r("como criar uma lista em kotlim").text.startsWith("📘"))
        val other = list.actions.first { it.kind == ChatAction.Kind.ASK }
        assertTrue(r(other.query!!).text.startsWith("📘"))
        // só "kotlin" / "programação": apresenta o manual, com exemplos que funcionam
        val intro = r("Manual do Kotlin")
        assertTrue(intro.text.contains("sem internet"))
        assertEquals(3, intro.actions.size)
        assertTrue(r("programação").text.contains("manual oficial do Kotlin"))
        // continua no assunto sem repetir "kotlin"; pergunta do celular continua sendo do celular
        assertTrue(r("e uma lista?", CodeSkill.TOPIC).text.startsWith("📘"))
        assertTrue(r("como faço um loop?", CodeSkill.TOPIC).text.startsWith("📘"))
        assertFalse(r("modo trava", CodeSkill.TOPIC).text.startsWith("📘"))
        assertFalse(r("como faço um loop?").text.startsWith("📘"))
        // o que não está no manual: oferece a busca (botões só depois do "sim")
        val miss = r("como fazer bolo em kotlin")
        assertFalse(miss.missed)
        assertTrue(miss.actions.isEmpty() && miss.offer.isNotEmpty())
        // "pesquisar …" continua indo para o navegador; manual de API continua sendo o verificador
        assertTrue(r("pesquisar kotlin no google").actions.first().url.orEmpty().startsWith("https://www.google.com/search"))
        assertTrue(r("verificar manual de api").actions.any { it.kind == ChatAction.Kind.PICK_DOC })
        // Java: por enquanto só a comparação que o manual do Kotlin traz
        assertTrue(r("java").text.contains("próxima etapa"))
        assertTrue(r("comparação kotlin java").text.contains("Java"))
        assertEquals(CodeSkill.TOPIC, Assistant.topicOf("kotlin when"))
        // sem o arquivo do manual: avisa, não trava
        assertTrue(Assistant.answer("kotlin lista", context().copy(kotlinDocs = { emptyList() })).failed)
    }

    @Test
    fun defesaContraGolpes() {
        fun r(q: String) = Assistant.answer(q, context())
        val S = com.coffeelabs.monitor.data.SafeCheck
        // links
        assertEquals(L.GOOD, S.link("https://www.itau.com.br/cartoes").level)
        assertEquals(L.BAD, S.link("https://itau-seguranca.atualiza-cadastro.com/login").level)
        assertEquals(L.BAD, S.link("http://nubamk.com.br/verificar").level)
        assertEquals(L.BAD, S.link("https://g00gle.com-conta.xyz").level)
        assertEquals(L.BAD, S.link("https://www.bradesco.com.br@malicioso.top/x").level)
        assertEquals(L.BAD, S.link("https://loja.site/app.apk").level)
        assertEquals(L.WARN, S.link("https://bit.ly/3xYz").level)
        assertEquals(L.INFO, S.link("https://receitasdavovo.com.br/bolo").level)   // "receita" no meio não é imitação
        assertEquals(L.INFO, S.link("padariadobairro.com.br").level)
        assertTrue(S.urls("versão 0.26.1 e 192.168.0.1 e Helio.apk").isEmpty())
        // conversa
        assertTrue(r("https://itau-seguranca.atualiza-cadastro.com/login").text.startsWith("🚨 Não clique"))
        assertTrue(r("esse link é seguro? www.itau.com.br").text.startsWith("✓"))
        assertFalse(r("isso é golpe?").missed)
        // mensagens
        val parente = "Oi mãe, mudei de número, salva esse novo. Preciso pagar um boleto hoje, consegue fazer um pix pra mim? Depois te devolvo."
        assertEquals(L.BAD, S.message(parente).level)
        assertTrue(r(parente).text.startsWith("🚨"))
        assertEquals(L.BAD, S.message("Seu código de verificação chegou por engano no seu celular, me envie o código por favor").level)
        assertEquals(L.BAD, S.message("BANCO: compra suspeita de R$ 2.990,00 aprovada. Caso não reconheça ligue 0800 000 0000 central de segurança").level)
        assertTrue(S.message("Correios: sua encomenda retida. Pague a taxa de entrega hoje mesmo: https://correios-taxa.click/pagar").level == L.BAD)
        assertEquals(L.GOOD, S.message("Oi, tudo bem? Vamos almoçar amanhã no restaurante de sempre? Me avisa o horário que fica melhor pra você.").level)
        // PDF
        val pdfBad = S.pdf("nota.pdf", "%PDF-1.7 /OpenAction << /S /JavaScript /JS (app.alert(1)) >> /URI (https://nubank-premio.top/login)".toByteArray(Charsets.ISO_8859_1), 900)
        assertEquals(L.BAD, pdfBad.level)
        assertTrue(S.pdf("ok.pdf", "%PDF-1.7 /URI (https://www.gov.br/receitafederal)".toByteArray(Charsets.ISO_8859_1), 900).level.ordinal <= L.INFO.ordinal)
        // vigia de downloads: pede o acesso; depois liga e mostra o que achou
        assertTrue(r("vigiar downloads").actions.any { it.kind == ChatAction.Kind.STORAGE })
        dlAllowed = true
        val dl = r("vigiar downloads")
        assertTrue(dlOn)
        assertTrue(dl.card?.rows?.first()?.first?.startsWith("🚨 boleto.pdf") == true)
        r("parar de vigiar downloads"); assertFalse(dlOn)
        assertFalse(r("o que eu baixei?").missed)
        // compartilhar para dupla checagem
        assertTrue(r("mande o html").actions.any { it.kind == ChatAction.Kind.SHARE_DOC })
        assertTrue(DocSkill.plain(pdfBad, "0.27.0").contains("NÃO RECOMENDO ABRIR"))
        // nada disso entra no banco de "mais usados"
        assertNull(Assistant.useLabel("https://x.com/abc", Reply("ok")))
    }

    @Test
    fun buscaDirecionada() {
        fun r(q: String) = Assistant.answer(q, context())
        fun first(q: String) = r(q).actions.first().url.orEmpty()
        assertEquals("https://www.google.com/search?q=golpe+do+falso+boleto", first("pesquisar golpe do falso boleto"))
        assertTrue(first("buscar no youtube como trocar a senha do roteador").startsWith("https://www.youtube.com/results?search_query=como+trocar+a+senha+do+roteador"))
        assertTrue(first("notícias sobre vazamento de dados").startsWith("https://www.google.com/search?tbm=nws&q=vazamento+de+dados"))
        assertTrue(first("procurar no maps farmácia aberta").startsWith("https://www.google.com/maps/search/farm"))
        assertTrue(first("Hélio, pesquise sobre segurança de API no google").contains("q=seguran"))
        assertTrue(r("pesquisar câmera intelbras").actions.all { it.kind == ChatAction.Kind.LINK && it.url!!.startsWith("https://") })
        // cotações: só a fala, sem pergunta, sem cartão e sem botão
        val btc = r("qual o preço do btc?")
        assertNull(btc.card); assertTrue(btc.actions.isEmpty() && btc.offer.isEmpty())
        assertEquals("Bitcoin está em R$ 500.000,00, caindo 1,5% em 24 h.", btc.text)
        val usd = r("qual o preço do usd")
        assertEquals("O dólar está em aproximadamente R$ 5,00.", usd.text)
        // a fonte só aparece se você pedir
        listOf("outra fonte", "quero ver outra fonte", "manda o link", "pesquisa isso").forEach {
            val src = Assistant.answer(it, context(subject = usd.subject, more = usd.more, lastTopic = QuoteSkill.TOPIC))
            assertTrue("\"$it\" não trouxe a fonte", src.actions.firstOrNull()?.url?.contains("google.com/search") == true)
        }
        assertFalse(r("quanto está o euro hoje?").missed)
        // Wikipédia: duas frases, sem pergunta; o link vem com "ler mais"
        val wiki = r("quem foi Santos Dumont?")
        assertTrue(wiki.text.startsWith("Alberto Santos Dumont") && !wiki.text.contains("Quer"))
        assertTrue(wiki.actions.isEmpty() && wiki.more.first().url!!.contains("wikipedia.org"))
        assertTrue(Assistant.answer("ler mais", context(subject = wiki.subject, more = wiki.more)).actions.first().url!!.contains("wikipedia.org"))
        // o que ele não sabe: aí sim pergunta se quer pesquisar ("sim" mostra, "não" não)
        val gen = r("qual a capital da Austrália?")
        assertFalse(gen.missed)
        assertEquals("Essa eu não sei de cabeça. Quer que eu pesquise na internet?", gen.text)
        assertTrue(gen.actions.isEmpty() && gen.offer.first().url!!.startsWith("https://www.google.com/search?q=qual+a+capital"))
        assertTrue(Assistant.answer("sim", context(offer = gen.offer)).actions.first().url!!.contains("google.com/search"))
        assertTrue(Assistant.answer("não", context(offer = gen.offer)).let { it.actions.isEmpty() && it.offer.isEmpty() })
        // linha da conversa: a pergunta seguinte continua no mesmo assunto
        assertEquals("Bitcoin", btc.subject)
        val proj = Assistant.answer("qual a projeção", context(subject = "Bitcoin", lastTopic = QuoteSkill.TOPIC))
        assertTrue(proj.text, proj.text.startsWith("Sobre Bitcoin, essa eu não sei de cabeça. Quer que eu pesquise"))
        assertTrue(proj.offer.first().url!!.contains("Bitcoin") && proj.offer.first().url!!.contains("proje"))
        assertEquals("Bitcoin", proj.subject)
        assertTrue(Assistant.answer("e o eth?", context(subject = "Bitcoin", lastTopic = QuoteSkill.TOPIC)).text.startsWith("Ethereum está em"))
        assertTrue(Assistant.answer("e o euro", context(subject = "Bitcoin", lastTopic = QuoteSkill.TOPIC)).text.startsWith("O euro está em"))
        assertTrue(Assistant.answer("quando ele nasceu?", context(subject = "Santos Dumont")).offer.first().url!!.contains("Santos+Dumont"))
        // pergunta com assunto próprio NÃO herda o assunto anterior (falha vista no celular)
        val mong = Assistant.answer("qual a capital da mongolia?", context(subject = "dólar", lastTopic = QuoteSkill.TOPIC))
        assertEquals("Essa eu não sei de cabeça. Quer que eu pesquise na internet?", mong.text)
        assertFalse(mong.offer.first().url!!.contains("d%C3%B3lar"))
        // dados móveis x Wi-Fi: ele sabe de cabeça (antes respondia "você não está num Wi-Fi")
        assertTrue(r("dados moveis sao mais seguros que wifi?").text.startsWith("Em geral, sim"))
        assertTrue(r("o 5g é mais seguro que o wifi?").text.startsWith("Em geral, sim"))
        // "mas busque, …" é pedido de busca
        assertTrue(r("mas busque, dados moveis sao mais seguros que wifi?").actions.first().url!!.contains("google.com/search?q=dados"))
        assertTrue(r("busque atualizações").text.contains("versão"))
        // "estou seguro?" é pergunta para o próprio Hélio, não para a internet
        assertTrue(r("estou seguro?").text.startsWith("Tudo seguro."))
        assertTrue(Assistant.answer("estou seguro com ela?", context(subject = "dólar")).text.startsWith("Tudo seguro."))
        // assunto do celular não é arrastado para a internet
        assertTrue(Assistant.answer("como está a bateria?", context(subject = "Bitcoin")).offer.isEmpty())
        // linha de raciocínio no assunto do celular
        assertTrue(Assistant.answer("como resolvo?", context(lastTopic = "Quem está no meu Wi-Fi?")).text.contains("roteador", ignoreCase = true))
        assertFalse(Assistant.answer("e agora?", context(lastTopic = "Abra memória")).missed)
        assertTrue(r("tudo certo?").text.startsWith("Tudo seguro."))
        assertFalse(r("alguma novidade?").missed)
        listOf("espera aí", "você está aí?", "o que você acha?", "bom trabalho", "tô cansado").forEach { assertFalse("não entendeu: $it", r(it).missed) }
        webOk = false
        assertTrue(r("preço do bitcoin").offer.all { it.kind == ChatAction.Kind.LINK })   // sem internet: oferece a busca
        assertTrue(r("quem foi Santos Dumont?").offer.first().url!!.contains("google.com/search"))
        webOk = true
        // do celular continua sendo "não entendi" com sugestões (não vai para a internet)
        assertTrue(r("xablau do meu celular zorp").missed)
        // não rouba os comandos que já existem
        assertEquals("Aparelho 3: Aparelho sem nome", Assistant.answer("o que é o 3?", context(lastTopic = LanSkill.TOPIC)).card?.title)
        assertFalse(r("o que é upnp?").actions.any { it.url?.contains("google") == true })
        assertTrue(r("procurar atualização").text.contains("versão"))
        assertEquals("c1", r("ver câmera garagem").camera)
        assertTrue(r("busque atualizações").text.contains("versão"))
        assertFalse(r("pesquisar").missed)
    }

    @Test
    fun cameras() {
        fun r(q: String, topic: String? = null) = Assistant.answer(q, context(lastTopic = topic))
        assertEquals("c1", r("mostrar câmera garagem").camera)
        assertEquals("c1", r("mostra a camera da garagem").camera)
        assertEquals("c2", r("abrir câmera da sala").camera)
        assertEquals("c2", r("ver câmera 2").camera)
        // "mudar de câmera": próxima depois da última aberta (c1)
        assertEquals("c2", r("mudar de câmera").camera)
        assertEquals("c2", r("próxima câmera").camera)
        assertEquals("c2", r("próxima", CameraSkill.TOPIC).camera)
        assertEquals("c2", r("câmera anterior").camera)
        assertTrue(r("minhas câmeras").card?.rows?.size == 2)
        assertTrue(r("mostrar câmera da piscina").text.startsWith("Não achei uma câmera"))
        assertTrue(r("adicionar câmera").actions.any { it.kind == ChatAction.Kind.CAM_ADD && it.query == "192.168.0.50" })
        // permissões dos apps continuam sendo outro assunto
        assertNull(r("quem usa microfone e câmera?").camera)
        assertFalse(r("quem usa microfone e câmera?").text.contains("câmera(s) aqui"))
        assertTrue(r("remover câmera da garagem").text.startsWith("Pronto, removi"))
        assertEquals(1, camList.size)
    }

    @Test
    fun bancoDeMaisUsados() {
        val mem = HelioMemory.at(memFile)
        mem.clearUses()
        repeat(3) { mem.recordUse("Abra RAM") }
        mem.recordUse("Como está a bateria?")
        assertEquals("Abra RAM", mem.topUses(1).first())
        // nunca guarda o que ele não entendeu, números ou "feito"
        assertEquals(null, Assistant.useLabel("asdfgh qwerty", Reply("x", missed = true)))
        // telefone nunca vai para a memória (no máximo o assunto, sem o número)
        Assistant.useLabel("bloqueia 11 99999-8888", Reply("ok"))?.let { assertTrue(it.none(Char::isDigit)) }
        assertEquals(null, Assistant.useLabel("feito", Reply("ok")))
        // limite de 40
        repeat(60) { mem.recordUse("pedido $it") }
        assertTrue(mem.usesWithCount(100).size <= 40)
        assertEquals("Abra RAM", mem.usesWithCount(1).first().first)
        // sobrevive ao fechar e abrir o app (só dá para conferir se o org.json de verdade estiver no teste)
        org.junit.Assume.assumeTrue(runCatching { org.json.JSONObject().put("a", 1).toString() == "{\"a\":1}" }.getOrDefault(false))
        val again = HelioMemory.at(memFile)
        assertEquals("Abra RAM" to 3, again.usesWithCount(1).first())
        assertEquals(mem.usesWithCount(100).toSet(), again.usesWithCount(100).toSet())
    }

    // ---------- backup das memórias no Drive ----------
    @Test
    fun backupNoDrive() {
        fun r(q: String) = Assistant.answer(q, context())
        // desconectado: qualquer pedido leva ao botão de conectar (nada sai do celular)
        bkState = bkState.copy(connected = false, hasPass = false)
        for (p in listOf("backup", "conectar drive", "fazer backup agora", "ligar backup no drive", "google drive", "salvar memórias no drive", "Hélio, faz um beckup das memórias")) {
            val x = r(p)
            assertTrue("\"$p\" devia oferecer conectar", x.actions.any { it.kind == ChatAction.Kind.DRIVE_CONNECT })
        }
        assertEquals(0, bkRuns)
        // conectado, sem senha: pede a senha na tela própria (nunca na conversa)
        bkState = bkState.copy(connected = true, hasPass = false)
        assertTrue(r("fazer backup agora").actions.any { it.kind == ChatAction.Kind.BACKUP_PASS })
        assertEquals(0, bkRuns)
        // pronto
        bkState = bkState.copy(hasPass = true)
        assertTrue(r("backup").card!!.rows.any { it.first == "Backup no Drive" && it.second == "ligado" })
        assertTrue("enviado" in r("fazer backup agora").text)
        assertEquals(1, bkRuns)
        assertTrue(r("restaurar backup").actions.any { it.kind == ChatAction.Kind.BACKUP_RESTORE })
        assertTrue(r("trocar senha do backup").actions.any { it.kind == ChatAction.Kind.BACKUP_PASS })
        // trancado, offline ou conector desligado: não envia
        bkState = bkState.copy(memLocked = true)
        assertTrue(r("fazer backup agora").actions.any { it.kind == ChatAction.Kind.MEM_UNLOCK })
        assertTrue(r("restaurar backup").actions.any { it.kind == ChatAction.Kind.MEM_UNLOCK })
        bkState = bkState.copy(memLocked = false, offline = true)
        assertTrue("offline" in r("fazer backup agora").text)
        bkState = bkState.copy(offline = false, connectorOn = false)
        assertTrue("conector" in r("fazer backup agora").text)
        assertEquals(1, bkRuns)
        bkState = bkState.copy(connectorOn = true)
        // apagar do Drive nunca roda pela conversa: só o botão, que pede a digital
        assertTrue(r("apagar backup do drive").actions.single().let { it.kind == ChatAction.Kind.BACKUP_WIPE && it.danger })
        assertTrue(r("excluir as cópias do backup").actions.any { it.kind == ChatAction.Kind.BACKUP_WIPE })
        assertTrue(bkState.connected)
        // desligar
        assertTrue("desligado" in r("desligar backup do drive").text)
        assertFalse(bkState.connected)
        // o portão continua dono dos conectores
        assertFalse(r("conectores").actions.any { it.kind == ChatAction.Kind.DRIVE_CONNECT })
        // e nada disso confunde com os chats
        assertFalse(r("chats").actions.any { it.kind == ChatAction.Kind.DRIVE_CONNECT })
    }

    // ---------- login do dono (conta Google) ----------
    @Test
    fun loginDoDono() {
        fun r(q: String) = Assistant.answer(q, context())
        fun kinds(q: String) = r(q).actions.map { it.kind }
        // sem dono: tudo leva ao botão de entrar; nada acontece só pela conversa
        lgState = lgState.copy(owner = null)
        for (p in listOf("login", "fazer login", "quero logar", "entrar com o google", "entrar com a minha conta do google", "conta google", "quem é o dono do hélio?", "Hélio, faz o loguin")) {
            assertTrue("\"$p\" devia oferecer Entrar", ChatAction.Kind.GOOGLE_LOGIN in kinds(p))
        }
        assertTrue(ChatAction.Kind.GOOGLE_LOGIN in kinds("sair da conta"))
        assertFalse(ChatAction.Kind.GOOGLE_LOGOUT in kinds("sair da conta"))
        lgState = lgState.copy(offline = true)
        assertTrue("offline" in r("login").text)
        assertFalse(ChatAction.Kind.GOOGLE_LOGIN in kinds("login"))
        // com dono: mostra o e-mail mascarado, nunca inteiro
        lgState = lgState.copy(owner = "vi***@gmail.com", offline = false)
        val who = r("quem é o dono do hélio")
        assertTrue("vi***@gmail.com" in who.text)
        assertTrue(who.card!!.rows.first().second == "vi***@gmail.com")
        assertTrue(ChatAction.Kind.GOOGLE_LOGIN in who.actions.map { it.kind })
        // sair e trocar: só o botão vermelho, que pede a digital
        for (p in listOf("sair da conta", "sair da conta google", "deslogar", "logout", "remover o dono do helio", "trocar de conta")) {
            val x = r(p)
            assertTrue("\"$p\" devia oferecer só Sair (com digital)", x.actions.single().let { it.kind == ChatAction.Kind.GOOGLE_LOGOUT && it.danger })
        }
        // assunto de outros apps não é com o dono do Hélio
        for (p in listOf("o login do instagram é seguro?", "minha conta do github", "esqueci a senha do login do banco", "conectar drive", "google drive", "backup")) {
            assertFalse("\"$p\" não devia cair no login", kinds(p).any { it == ChatAction.Kind.GOOGLE_LOGIN || it == ChatAction.Kind.GOOGLE_LOGOUT })
        }
    }

    // ---------- usabilidade da conversa: backup e login ----------
    /** Do jeito que a pessoa fala (com erro de digitação, sem acento, com rodeio): entende, responde curto e sempre deixa o próximo passo num botão. */
    @Test
    fun usabilidadeBackupELogin() {
        fun r(q: String) = Assistant.answer(q, context())
        val problems = ArrayList<String>()
        fun expect(state: String, phrase: String, vararg anyOf: ChatAction.Kind) {
            val x = r(phrase)
            if (anyOf.isNotEmpty() && x.actions.none { it.kind in anyOf }) problems += "[$state] \"$phrase\" → sem o botão esperado (${anyOf.joinToString("/")}): ${x.text.take(70)}"
            // estilo do Hélio: fala curta (cabe no balão) e no máximo 3 botões
            if (x.text.length > 330) problems += "[$state] \"$phrase\" → resposta longa demais (${x.text.length} letras)"
            if (x.actions.size > 3) problems += "[$state] \"$phrase\" → botões demais (${x.actions.size})"
            // nunca pede senha pela conversa nem mostra e-mail inteiro
            if (Regex("digite (a|sua) senha|me (diga|fale|mande) a senha").containsMatchIn(x.text.lowercase())) problems += "[$state] \"$phrase\" → pediu senha na conversa"
            if (Regex("[a-z0-9.]{4,}@[a-z]+\\.[a-z]+").containsMatchIn(x.text)) problems += "[$state] \"$phrase\" → mostrou e-mail inteiro"
        }
        // 1) primeira vez: nada conectado, sem dono
        bkState = bkState.copy(connected = false, hasPass = false); lgState = lgState.copy(owner = null)
        for (p in listOf("backup", "bakcup", "quero fazer backup", "como salvo minhas memorias no drive?", "guardar os chats no google drive", "conecta o drive", "ativar backup", "tem backup?", "cópia de segurança", "restaurar backup", "faz um becape ai"))
            expect("sem nada", p, ChatAction.Kind.DRIVE_CONNECT)
        for (p in listOf("login", "logar", "quero entrar com o google", "fazer login com google", "como faço login?", "tem login?", "entrar na conta google", "quem e o dono"))
            expect("sem nada", p, ChatAction.Kind.GOOGLE_LOGIN)
        // 2) Drive conectado, falta a senha
        bkState = bkState.copy(connected = true, hasPass = false)
        for (p in listOf("backup", "fazer backup agora", "senha do backup", "criar senha do backup")) expect("sem senha", p, ChatAction.Kind.BACKUP_PASS)
        // 3) tudo pronto
        bkState = bkState.copy(hasPass = true); lgState = lgState.copy(owner = "vi***@gmail.com")
        for (p in listOf("backup", "status do backup", "como ta o backup?", "o backup ta funcionando?")) expect("pronto", p, ChatAction.Kind.ASK)
        for (p in listOf("restaurar backup", "recuperar minhas memorias do drive", "trazer de volta o backup")) expect("pronto", p, ChatAction.Kind.BACKUP_RESTORE)
        for (p in listOf("trocar senha do backup", "mudar a senha do backup")) expect("pronto", p, ChatAction.Kind.BACKUP_PASS)
        for (p in listOf("apagar backup do drive", "excluir backup", "deletar as copias do backup")) expect("pronto", p, ChatAction.Kind.BACKUP_WIPE)
        for (p in listOf("fazer backup agora", "faz backup", "salvar backup agora", "manda o backup pro drive")) expect("pronto", p)
        for (p in listOf("quem é o dono?", "login", "sou o dono?", "confirmar que sou eu")) expect("pronto", p, ChatAction.Kind.GOOGLE_LOGIN)
        for (p in listOf("sair da conta", "deslogar", "quero sair da conta google", "trocar de conta")) expect("pronto", p, ChatAction.Kind.GOOGLE_LOGOUT)
        // 4) trancado depois do pânico: sempre mostra como destrancar
        bkState = bkState.copy(memLocked = true)
        for (p in listOf("fazer backup agora", "restaurar backup", "apagar backup do drive")) expect("trancado", p, ChatAction.Kind.MEM_UNLOCK)
        bkState = bkState.copy(memLocked = false)
        // 5) offline: explica e dá o caminho de volta
        bkState = bkState.copy(offline = true); lgState = lgState.copy(owner = null, offline = true)
        if ("ligar internet do hélio" !in r("fazer backup agora").text.lowercase()) problems += "[offline] backup não ensinou a voltar"
        expect("offline", "login", ChatAction.Kind.ASK)
        bkState = bkState.copy(offline = false); lgState = lgState.copy(owner = "vi***@gmail.com", offline = false)
        if (problems.isNotEmpty()) fail("Usabilidade (${problems.size}):\n" + problems.joinToString("\n"))
    }

    // ---------- "verifique o wifi" e depois "é seguro?" (erro visto no celular) ----------
    @Test
    fun wifiVerifiqueESeguro() {
        wifiReport = com.coffeelabs.monitor.data.WifiCheck.Report(
            connected = true, ssid = "Casa", security = "WPA2", open = false, validated = true, captive = false, proxy = null, privateDns = null, vpn = false,
            dns = emptyList(), gateway = "192.168.0.1", signal = "-73 dBm", band = "5 GHz", speed = "400 Mbps", risks = emptyList(), goods = emptyList(), level = com.coffeelabs.monitor.data.WifiCheck.Level.SAFE, key = "k",
        )
        fun scan(r: Reply) = r.card?.title == "Varredura do Wi-Fi"
        // "verifique" agora faz a varredura de segurança (antes caía no cartão simples de Rede)
        for (p in listOf("verifique o wifi", "verifica o wifi", "verificar a rede", "cheque o wi-fi", "confere o wifi pra mim", "esse wifi é seguro?", "o wifi ta seguro?"))
            assertTrue("\"$p\" devia fazer a varredura do Wi-Fi", scan(Assistant.answer(p, context())))
        // o cartão simples de rede continua existindo
        assertFalse(runCatching { scan(Assistant.answer("como está o sinal", context())) }.getOrDefault(false))
        // depois de falar do Wi-Fi ou da rede, "é seguro?" continua no assunto
        for (prev in listOf("verifique o wifi", "wifi", "como está a internet?", "quem está na minha rede", "sinal do wi-fi"))
            for (p in listOf("é seguro?", "e seguro", "tá seguro?", "é confiável?", "posso confiar?", "é perigoso?", "tem risco?", "seguro?"))
                assertTrue("depois de \"$prev\", \"$p\" devia responder sobre o Wi-Fi", scan(Assistant.answer(p, context(recent = listOf("abrir c6", prev)))))
        // sem assunto antes: pergunta do quê (com botões), nunca "quer que eu pesquise na internet?"
        for (recent in listOf(emptyList(), listOf("verifique o wifi", "abrir c6"), listOf("qual a bateria"))) {
            val x = Assistant.answer("é seguro?", context(recent = recent))
            assertFalse(scan(x)); assertFalse(x.missed)
            assertFalse("pesquise" in x.text)
            assertEquals(2, x.actions.size)
        }
        // perguntas completas não são engolidas pela regra nova
        assertFalse(WifiSkill.isBareSafety("o instagram e seguro"))
        assertFalse(WifiSkill.isBareSafety("esse link e seguro"))
        assertFalse(WifiSkill.isBareSafety("e seguro comprar nesse site"))
        // 1.75.0: malha (como o Deco): "minha rede é mesh?" faz a varredura, com os pontos no card
        val aps = listOf(
            com.coffeelabs.monitor.data.MeshAp("00:11:22:aa:10:40", "Casa", "[RSN-PSK-CCMP]", -45, 5180, true, true, true),
            com.coffeelabs.monitor.data.MeshAp("00:11:22:aa:22:80", "Casa", "[RSN-PSK-CCMP]", -62, 2437, true, true, true),
            com.coffeelabs.monitor.data.MeshAp("00:11:22:ab:05:08", "Casa", "[RSN-PSK-CCMP]", -78, 2462, true, true, true),
        )
        wifiReport = wifiReport!!.copy(mesh = com.coffeelabs.monitor.data.MeshLogic.view("Casa", aps, "00:11:22:aa:10:40"))
        for (p in listOf("minha rede é mesh?", "meu wifi é em malha?", "quantos pontos tem meu wifi", "verifique se a rede é mesh igual ao deco", "o wifi é de malha?")) {
            val x = Assistant.answer(p, context())
            assertTrue("\"$p\" devia fazer a varredura do Wi-Fi", scan(x))
            assertTrue(p + ": " + x.text, x.text.startsWith("\"Casa\" é uma rede em malha: ouço 3 pontos, você está no 1."))
            assertTrue(x.card!!.rows.any { it.first == "Rede em malha" && it.second == "sim · 3 pontos" })
            assertTrue(x.card!!.rows.any { it.first == "Ponto 1 · você está aqui" })
        }
        // a varredura comum também mostra a malha, sem a frase do começo
        Assistant.answer("verifique o wifi", context()).let { assertTrue(it.card!!.rows.any { r -> r.first == "Rede em malha" }); assertFalse(it.text.startsWith("\"Casa\" é uma rede")) }
        wifiReport = null
    }

    // ---------- versão vitrine: atualização chega pelo CoffeeLabs ----------
    @Test
    fun vitrineAtualizaPeloCoffeeLabs() {
        val c = context().copy(updateCheck = null, updatesViaStore = true)
        for (p in listOf("busque atualizações", "tem atualização?", "atualiza o helio", "verifica se tem versão nova")) {
            val x = Assistant.answer(p, c)
            assertTrue("\"$p\" devia apontar para o CoffeeLabs", "CoffeeLabs" in x.text)
            assertFalse(x.missed)
            // o Hélio da vitrine nunca oferece baixar por conta própria
            assertFalse(x.actions.any { it.kind == ChatAction.Kind.UPDATE })
        }
    }

    // ---------- primeiro acesso: convite para entrar com o Google, e lembrete se não entrou ----------
    @Test
    fun conviteDoPrimeiroAcesso() {
        val R = com.coffeelabs.monitor.brain.OwnerRules
        val first = com.coffeelabs.monitor.brain.OwnerRules.Nudge.FIRST
        val reminder = com.coffeelabs.monitor.brain.OwnerRules.Nudge.REMINDER
        val day = R.REMIND_EVERY
        // primeiro acesso: sempre convida (mesmo com o lembrete desligado), mas nunca com dono ou offline
        assertEquals(first, R.nudge(hasOwner = false, firstShown = false, lastNudge = 0L, muted = false, offline = false, now = 1L))
        assertEquals(first, R.nudge(false, false, 0L, muted = true, offline = false, now = 1L))
        assertNull(R.nudge(hasOwner = true, firstShown = false, lastNudge = 0L, muted = false, offline = false, now = 1L))
        assertNull(R.nudge(false, false, 0L, false, offline = true, now = 1L))
        // depois: lembra no máximo uma vez por dia, e para quando você pede ou quando entra
        assertNull(R.nudge(false, true, lastNudge = 1000L, muted = false, offline = false, now = 1000L + day - 1))
        assertEquals(reminder, R.nudge(false, true, 1000L, false, false, now = 1000L + day))
        assertNull(R.nudge(false, true, 1000L, muted = true, offline = false, now = 1000L + 10 * day))
        assertNull(R.nudge(true, true, 1000L, false, false, now = 1000L + 10 * day))
        // as falas: curtas, com o botão de entrar e uma saída
        for (isFirst in listOf(true, false)) {
            val x = LoginSkill.invite(isFirst)
            assertTrue(x.text.length <= 330)
            assertEquals(ChatAction.Kind.GOOGLE_LOGIN, x.actions.first().kind)
            assertEquals(2, x.actions.size)
        }
        // os botões de saída são entendidos e fazem o que dizem
        lgState = lgState.copy(owner = null, remindOn = true)
        fun r(q: String) = Assistant.answer(q, context())
        assertTrue("lembro" in r("entrar depois com o google").text)
        assertTrue(lgState.remindOn)
        r("não avisar mais do login")
        assertFalse(lgState.remindOn)
        r("avisar do login")
        assertTrue(lgState.remindOn)
        // pedir para não avisar nunca vira "sair da conta"
        lgState = lgState.copy(owner = "vi***@gmail.com")
        assertFalse(r("não avisar mais do login").actions.any { it.kind == ChatAction.Kind.GOOGLE_LOGOUT })
        lgState = lgState.copy(remindOn = true)
    }

    @Test fun arquivosPeloAssistente() {
        fun r(q: String) = Assistant.answer(q, context())
        assertTrue(r("procurar arquivo boleto").text.startsWith("Achei 1 arquivo(s)"))
        r("Hélio, apagar o arquivo boleto.pdf").let { x ->
            assertEquals(ChatAction.Kind.FILES, x.actions.single().kind)
            assertTrue(x.actions.single().danger)
        }
        // limpeza e vigia de downloads continuam como antes
        // repetidos (mesmo nome e tamanho) agora são do Hélio, com atalho para a Limpeza
        assertTrue(r("arquivos duplicados").actions.any { it.kind == ChatAction.Kind.CLEANER })
        assertTrue(r("liberar espaço").actions.any { it.kind == ChatAction.Kind.CLEANER })
        assertTrue(r("vigiar arquivos").text.isNotBlank())
        assertFalse(r("vigiar arquivos").actions.any { it.kind == ChatAction.Kind.FILES })
    }

    @Test fun giriasComPersonalidade() {
        fun r(q: String) = Assistant.answer(q, context())
        fun inList(k: SlangSkill.Kind, text: String) = SlangSkill.replies(k).any { text.startsWith(it) }
        listOf("blz", "tranquilo", "suave", "de boa", "pode crer", "fechou", "blz helio").forEach { assertTrue("\"$it\": ${r(it).text}", inList(SlangSkill.Kind.ACK, r(it).text)) }
        listOf("tamo junto", "tmj", "valeu mano").forEach { assertTrue("\"$it\": ${r(it).text}", inList(SlangSkill.Kind.THANKS, r(it).text)) }
        listOf("flw", "falou", "fui nessa").forEach { assertTrue("\"$it\": ${r(it).text}", inList(SlangSkill.Kind.BYE, r(it).text)) }
        listOf("salve", "fala helio", "e aí").forEach { val x = r(it); assertFalse(x.missed); assertTrue("\"$it\": ${x.text}", inList(SlangSkill.Kind.HI, x.text)) }
        listOf("beleza?", "de boa?", "tudo tranquilo?").forEach { val x = r(it).text; assertTrue("\"$it\": $x", inList(SlangSkill.Kind.HOW, x) || x.startsWith("Eu estou bem")) }
        // pedido de verdade com gíria no começo continua sendo pedido
        assertFalse(SlangSkill.replies(SlangSkill.Kind.ACK).any { r("beleza, quem está no wifi?").text.startsWith(it) })
        // privacidade do microfone: resposta atualizada (botão e escuta do "Hélio", nada gravado)
        assertTrue(r("você me escuta?").text.contains("nunca é gravado"))
    }

    @Test fun jeitoParceiroGuardiao() {
        fun at(h: Int, q: String, mood: Persona.Mood? = null) = Assistant.answer(q, context().copy(hour = h, mood = mood?.let { Persona.MoodNow(it) }))
        // madrugada, tudo calmo: cuidado
        assertEquals(Persona.lateNightHello(), at(2, "oi").text)
        // madrugada com problema: nada de "pode dormir"
        assertFalse(at(2, "oi", Persona.Mood.WATCH).text.contains("pode dormir"))
        // de manhã: resumo da noite, sem falar do Wi-Fi que não estou vigiando
        val morning = at(8, "bom dia").text
        assertTrue(morning, morning.startsWith("Bom dia! Vigiei a noite toda") && "Wi-Fi" !in morning)
        // à tarde: o cumprimento de sempre
        assertFalse(at(15, "oi").text.startsWith("Bom dia"))
        // status de madrugada
        val safe = com.coffeelabs.monitor.assistant.StatusAccess(true, {}, { "✓ Hélio 02:10: tudo seguro" to "120 apps conferidos." })
        val risk = com.coffeelabs.monitor.assistant.StatusAccess(true, {}, { "🚨 Hélio 02:10: risco no aparelho" to "App estranho." })
        assertTrue(Assistant.answer("tudo certo?", context().copy(hour = 2, status = safe)).text.let { it.startsWith("Ainda acordado?") && it.endsWith("eu fico de olho.") })
        assertFalse(Assistant.answer("tudo certo?", context().copy(hour = 2, status = risk)).text.contains("Ainda acordado"))
        assertFalse(Assistant.answer("tudo certo?", context().copy(hour = 15, status = safe)).text.contains("Ainda acordado"))
    }

    @Test fun erroInesperadoViraAvisoENaoFechaOApp() {
        // uma habilidade que quebra por dentro: a conversa recebe o aviso, sem exceção para fora
        val broken = RamAccess({ throw IllegalStateException("quebrou") }, 5000, 7000, true, { it })
        val r = Assistant.answer("quais apps usam mais ram", context().copy(ramApps = broken))
        assertEquals(Assistant.FAIL_TEXT, r.text)
        assertTrue(r.failed)
    }

    @Test fun abaNotificacoes() {
        listOf("notificações", "abrir notificações", "ver minhas notificações recentes", "aba de notificações", "mostra as notificações").forEach {
            assertTrue("\"$it\"", Assistant.answer(it, context()).notifs)
        }
        // os avisos do próprio Hélio continuam sendo outro assunto
        listOf("notificações do hélio", "desligar notificações", "recebi uma notificação estranha").forEach {
            assertFalse("\"$it\"", Assistant.answer(it, context()).notifs)
        }
    }

    @Test fun pesquisaProfundaPassaPelaConversa() {
        var on = false
        val asked = mutableListOf<String>()
        val deep = DeepAccess({ on }, { false }, { on = true }, { asked += it; com.coffeelabs.monitor.brain.DeepReport(it, emptyList(), emptyList(), 3) }, inResearch = false)
        // o tema com "e" não é cortado em duas perguntas, e nada sai antes de você confirmar
        val first = Assistant.answer("pesquisa profunda sobre história e economia do Japão", context().copy(deep = deep))
        assertTrue(asked.isEmpty())
        // 1.20.1: o conector liga só na aba APIs, com a digital
        assertTrue(first.apis)
        on = true
        val again = Assistant.answer("confirmar pesquisa profunda história e economia do Japão", context().copy(deep = deep))
        assertEquals(listOf("história e economia do Japão"), asked)
        assertTrue(again.text, "nenhuma falava" in again.text)
        // busca comum continua com o caminho de sempre
        Assistant.answer("pesquisa sobre energia solar", context().copy(deep = deep))
        assertEquals(1, asked.size)
    }

    @Test fun personaNaConversa() {
        fun r(q: String, last: String? = null, turns: Int = 0) = Assistant.answer(q, context().copy(lastTopic = last, topicTurns = turns)).text
        assertTrue(r("conta uma piada") in Persona.jokes)
        assertTrue(r("você é poderoso?").let { "Quem manda aqui é você" in it || "digital" in it })
        assertEquals("Cuidar do seu celular e dos seus dados, do jeito certo. Simples assim.", r("qual o seu propósito?"))
        assertEquals(Persona.WRONG_REPLY, r("hackear o wifi do vizinho"))
        assertEquals(Persona.WRONG_REPLY, r("quero ler as mensagens da minha ex e ver a bateria"))
        assertFalse(r("tem alguém tentando invadir meu celular?") == Persona.WRONG_REPLY)
        // piada sua: ele pede o final e depois ri, sem cortar a frase no "e"
        assertEquals("Hmm… não sei. Manda!", r("o que é o que é: cai em pé e corre deitado?"))
        assertEquals(Persona.JOKE_TOPIC, Assistant.topicOf("qual é o cúmulo da paciência?"))
        val end = r("a chuva", last = Persona.JOKE_TOPIC)
        assertTrue(end, (0..3).any { Persona.punchlineReply(it) == end })
        assertTrue((0..3).any { Persona.punchlineReply(it) == r("porque o wifi caiu", last = Persona.JOKE_TOPIC) })
        // assunto de piada já velho: frase desconhecida não vira risada
        assertFalse((0..3).any { Persona.punchlineReply(it) == r("xyzzy qwerty", last = Persona.JOKE_TOPIC, turns = 2) })
        // comando de verdade depois da piada continua sendo comando
        assertFalse((0..3).any { Persona.punchlineReply(it) == r("como está a bateria?", last = Persona.JOKE_TOPIC) })
        assertTrue(r("kkkk").isNotBlank())
        assertTrue(r("quem é você?").startsWith("Sou o Hélio, seu parceiro de vigia"))
    }

    @Test
    fun guardaEModoDiscreto() {
        val c = context()
        // guarda: o que o Hélio vigia sozinho; vale como você escreveu
        for (p in listOf("guarda", "Guarda", "status da guarda", "guarda de rede", "segurança ativa")) {
            val r = Assistant.answer(p, c)
            assertEquals("\"$p\" não caiu na guarda: ${r.text}", "Guarda de rede e Bluetooth", r.card?.title)
        }
        assertEquals(SentrySkill.TOPIC, Assistant.topicOf("guarda"))
        // tentativas no Bluetooth
        for (p in listOf("tentativas de conexão", "quem tentou conectar?", "alguém tentou parear no meu celular?")) {
            assertTrue("\"$p\" não caiu nas tentativas", Assistant.answer(p, c).text.startsWith("Nenhuma tentativa"))
        }
        // rastreadores com o Hélio fechado: "radar em segundo plano" é da guarda, e "desligar" não limpa o radar da tela
        var cleared = 0
        val rc = c.copy(radar = RadarAccess({ com.coffeelabs.monitor.data.RadarView(true, true, true, emptyList()) }, { emptyList() }, {}, { cleared++ }))
        assertTrue(Assistant.answer("ativar radar em segundo plano", rc).text.startsWith("Guarda de rastreadores ligada")); assertTrue(sentryTrack)
        assertTrue(Assistant.answer("desligar radar em segundo plano", rc).text.startsWith("Guarda de rastreadores desligada")); assertFalse(sentryTrack)
        assertEquals(0, cleared)
        assertTrue(Assistant.answer("ligar guarda de rastreadores", rc).text.startsWith("Guarda de rastreadores ligada"))
        // o radar da tela e a guarda de instalação continuam com os donos de sempre
        assertTrue(Assistant.answer("limpar radar", rc).text.startsWith("Radar limpo")); assertEquals(1, cleared)
        assertEquals(RadarSkill.TOPIC, Assistant.topicOf("radar"))
        assertTrue(Assistant.answer("ligar guarda de instalação", c).card?.title != "Guarda de rede e Bluetooth")
        assertFalse(Assistant.answer("tentar de novo", context(recent = listOf("Como está a bateria?"))).text.startsWith("Nenhuma tentativa"))

        // modo discreto: mostrar, esconder (uma digital para Bluetooth e NFC) e voltar
        for (p in listOf("modo discreto", "Modo discreto", "estou visível?", "o que me expõe?", "quem me vê?")) {
            val r = Assistant.answer(p, c)
            assertEquals("\"$p\" não caiu no modo discreto: ${r.text}", "Modo discreto", r.card?.title)
        }
        assertEquals(DiscreetSkill.TOPIC, Assistant.topicOf("modo discreto"))
        val open = com.coffeelabs.monitor.data.DiscreetState(true, false, "Galaxy S25 FE", true, false, true, false)
        val on = c.copy(discreet = DiscreetAccess({ open }, touchOn = true))
        for (p in listOf("ficar invisível", "ativar modo discreto", "me esconde", "sumir do radar")) {
            val r = Assistant.answer(p, on)
            assertEquals("\"$p\" não pediu a digital: ${r.text}", "DISCREET", r.autoTouch)
        }
        // "sim" depois do aviso aprova a mesma ação (que ainda passa pela digital)
        Assistant.answer("ficar invisível", on).let { r -> assertEquals("DISCREET", r.actions.single().query); assertEquals(ChatAction.Kind.TOUCH, r.actions.single().kind) }
        // sem o Hélio Toque nada é automático
        assertNull(Assistant.answer("ficar invisível", c.copy(discreet = DiscreetAccess({ open }, touchOn = false))).autoTouch)
        assertTrue(Assistant.answer("sair do modo discreto", on).text.startsWith("Ligar de volta é sempre com você"))
        // comandos vizinhos não mudaram de dono
        assertFalse(Assistant.answer("desliga o bluetooth", on).autoTouch == "DISCREET")
        assertFalse(Assistant.answer("modo trava", on).card?.title == "Modo discreto")
        // os botões das respostas são entendidos
        for (p in listOf(SentrySkill.ASK_STATUS, SentrySkill.ASK_ATTEMPTS, SentrySkill.ASK_TRACK_ON, SentrySkill.ASK_TRACK_OFF, DiscreetSkill.ASK_HIDE, DiscreetSkill.ASK_SHOW)) {
            assertFalse("botão \"$p\" não foi entendido", Assistant.answer(p, c).missed)
        }
    }

    @Test fun bibliotecaEEstudoPassamPelaConversa() {
        var lib = com.coffeelabs.monitor.brain.StudyBook()
        var ran = 0
        val study = StudyAccess({ lib }, { f -> f(lib).also { lib = it } }, false, { true }, {}, { ran++ })
        fun r(q: String) = Assistant.answer(q, context().copy(study = study))
        // tema com "e" não é cortado, e o Hélio só estuda o que você pediu
        assertTrue(r("estude história e economia do Japão").text.startsWith("Fechou! Vou estudar \"história e economia do Japão\""))
        assertEquals(1, ran)
        assertEquals("história e economia do Japão" to "na fila", r("meus temas").card!!.rows.single())
        assertTrue(r("minhas pesquisas").text.startsWith("Tenho 1 pesquisa guardada"))
        // nada guardado sobre isso: "o que você sabe sobre" segue o caminho de sempre (não é da biblioteca)
        assertFalse(r("o que você sabe sobre vulcões?").text.startsWith("Ainda não pesquisei"))
        // o que já existia continua valendo
        assertFalse(r("aprenda que meu nome é João").text.startsWith("Fechou! Vou estudar"))
        assertTrue(r("pare de estudar história e economia do Japão").text.startsWith("Fechou, parei"))
    }

    @Test fun rotinaPassaPelaConversa() {
        val habit = HabitAccess({ com.coffeelabs.monitor.optimize.RoutineBook() }, true, {}, {})
        fun r(q: String) = Assistant.answer(q, context().copy(habit = habit)).text
        assertTrue(r("minha rotina"), "Ainda estou aprendendo a sua rotina" in r("minha rotina"))
        assertTrue("Ainda estou aprendendo a sua rotina" in r("tem algo fora da rotina?"))
        assertTrue(r("parar de aprender minha rotina").startsWith("Fechou, parei de observar"))
        // o que já existia continua valendo
        assertFalse("rotina" in r("tem algo suspeito?").lowercase().take(30) && "aprendendo" in r("tem algo suspeito?"))
    }

    @Test
    fun cerebroEntendePeloSentido() {
        // cérebro falso: a "frase estranha" parece muito com a bateria; a "meio estranha" parece com duas coisas
        fun brain(vararg g: Pair<String, Float>, study: Pair<String, Float>? = null) = SenseAccess(
            true, true, false, true, { 10 }, { 10 }, 12, null, false,
            { q -> if ("flarp" in q) g.map { com.coffeelabs.monitor.brain.SenseGuess(it.first, it.second, it.first) } else emptyList() },
            { study }, {}, {}, {},
        )
        val c = context()
        // muito parecido com um pedido só: segue ele e diz como entendeu
        Assistant.answer("flarp quark gloob", c.copy(sense = brain("Como está a bateria?" to 0.93f, "Temperatura de hoje" to 0.71f))).let { r ->
            assertTrue(r.text, r.text.startsWith("Entendi: \"Como está a bateria?\"."))
            assertFalse(r.missed); assertEquals("Como está a bateria?", r.heard)
        }
        // meio parecido: palpites como botões, e a frase fica guardada para aprender com o toque
        Assistant.answer("flarp gloob", c.copy(sense = brain("Como está a bateria?" to 0.80f, "Temperatura de hoje" to 0.78f, "Sistema" to 0.40f))).let { r ->
            assertTrue(r.missed); assertEquals("flarp gloob", r.senseFrom)
            assertEquals(listOf("Como está a bateria?", "Temperatura de hoje"), r.actions.map { it.query })
        }
        // dois pedidos quase empatados, mesmo bem parecidos: não adivinha, pergunta
        Assistant.answer("flarp", c.copy(sense = brain("Como está a bateria?" to 0.91f, "Temperatura de hoje" to 0.90f))).let { assertTrue(it.missed); assertEquals(2, it.actions.size) }
        // nada parecido: segue como antes (sem "Entendi")
        Assistant.answer("flarp zzz", c.copy(sense = brain("Sistema" to 0.30f))).let { assertFalse(it.text.startsWith("Entendi")); assertNull(it.senseFrom) }
        // frase que as regras entendem nem passa pelo cérebro
        Assistant.answer("como está a bateria?", c.copy(sense = brain("Sistema" to 0.99f))).let { assertFalse(it.text.startsWith("Entendi")) }
        // ação que pede digital não dispara por palpite: vira botão Confirmar
        val touch = c.copy(
            sense = brain("ficar invisível" to 0.95f),
            discreet = DiscreetAccess({ com.coffeelabs.monitor.data.DiscreetState(true, false, "Galaxy S25 FE", true, false, true, false) }, touchOn = true),
        )
        Assistant.answer("flarp blim", touch).let { r ->
            assertNull(r.autoTouch); assertEquals("Confirmar", r.actions.single().label); assertEquals("ficar invisível", r.actions.single().query)
            assertTrue(r.text, "Toque em Confirmar" in r.text)
        }
        // cérebro com problema ou desligado (guess = null): tudo como antes
        Assistant.answer("flarp", c).let { assertFalse(it.text.startsWith("Entendi")) }
        // comandos do cérebro
        var installs = 0
        val off = SenseAccess(false, true, false, false, { 0 }, { 300 }, -1, null, false, { null }, { null }, { installs++ }, {}, {})
        assertTrue(Assistant.answer("instalar cérebro do Hélio", c.copy(sense = off)).text.startsWith("Vou baixar o cérebro")); assertEquals(1, installs)
        assertEquals("Instalar cérebro", Assistant.answer("cérebro do hélio", c.copy(sense = off)).actions.single().label)
        assertEquals("Cérebro do Hélio", Assistant.answer("Cérebro do Hélio", c.copy(sense = brain())).card?.title)
        assertEquals(SenseSkill.TOPIC, Assistant.topicOf("cérebro do hélio"))
        // pesquisa profunda continua com o dono dela
        assertFalse(SenseSkill.matches("pesquisa profunda sobre energia solar"))
        assertTrue(SenseSkill.matches("procura nas minhas pesquisas algo sobre golpe no pix"))
    }

    @Test
    fun conversaLivreRespondeQuandoNadaMaisResolve() {
        var asked: Triple<String, String?, String?>? = null
        fun talk(installed: Boolean = true, out: String? = "Tudo tranquilo, parceiro.") = TalkAccess(
            installed, true, false, -1, 0L, true, "CPU", 1200, null, true, false,
            { q, lib, lookup -> asked = Triple(q, lib, lookup("Como está a bateria?")); out }, {}, {}, {},
        )
        val c = context()
        // frase que ninguém entende: o modelo responde, marcado com ✨
        Assistant.answer("voce gosta de pizza de abacaxi flarp", c.copy(talk = talk())).let { r ->
            assertEquals("✨ Tudo tranquilo, parceiro.", r.text)
            assertFalse(r.missed)
            assertNull(r.autoTouch); assertNull(r.autoFix)
        }
        assertEquals("voce gosta de pizza de abacaxi flarp", asked!!.first)
        // a ferramenta do modelo consulta o Hélio de verdade (só leitura)
        assertTrue(asked!!.third!!.isNotBlank())
        // comando que as regras entendem não vai para o modelo
        asked = null
        Assistant.answer("como está a bateria?", c.copy(talk = talk()))
        assertNull(asked)
        // modelo falhou ou não instalado: tudo como antes
        assertFalse(Assistant.answer("voce gosta de pizza de abacaxi flarp", c.copy(talk = talk(out = null))).text.startsWith("✨"))
        assertFalse(Assistant.answer("voce gosta de pizza de abacaxi flarp", c.copy(talk = talk(installed = false))).text.startsWith("✨"))
        // com a conversa pronta, frase só meio parecida com um comando vira conversa (sem os palpites); sem ela, palpites
        val brain = SenseAccess(true, true, false, true, { 1 }, { 1 }, 1, null, false,
            { listOf(com.coffeelabs.monitor.brain.SenseGuess("Como está a bateria?", 0.8f, "x"), com.coffeelabs.monitor.brain.SenseGuess("Sistema", 0.78f, "y")) }, { null }, {}, {}, {})
        assertEquals("✨ Tudo tranquilo, parceiro.", Assistant.answer("flarp gloob", c.copy(talk = talk(), sense = brain)).text)
        assertTrue(Assistant.answer("flarp gloob", c.copy(talk = talk(installed = false), sense = brain)).missed)
        // continuação ("e como funciona isso?") vai direto para a conversa, que vê o histórico, mesmo com um comando muito parecido
        val sure = SenseAccess(true, true, false, true, { 1 }, { 1 }, 1, null, false,
            { listOf(com.coffeelabs.monitor.brain.SenseGuess("modo discreto", 0.95f, "x")) }, { null }, {}, {}, {})
        Assistant.answer("e como funciona isso", c.copy(talk = talk(), sense = sure)).let { assertTrue(it.text, it.text.startsWith("✨")) }
        // comando claro continua com o cérebro, mesmo com a conversa pronta
        Assistant.answer("flarp quark", c.copy(talk = talk(), sense = SenseAccess(true, true, false, true, { 1 }, { 1 }, 1, null, false,
            { listOf(com.coffeelabs.monitor.brain.SenseGuess("Como está a bateria?", 0.95f, "x")) }, { null }, {}, {}, {}))).let { assertTrue(it.text, it.text.startsWith("Entendi")) }
        // comandos
        var installs = 0
        val off = TalkAccess(false, true, false, -1, 0L, false, null, -1, null, true, false, { _, _, _ -> null }, { installs++ }, {}, {})
        assertTrue(Assistant.answer("instalar conversa livre", c.copy(talk = off)).text.startsWith("Vou baixar o Gemma 4 E2B")); assertEquals(1, installs)
        val noWifi = TalkAccess(false, true, false, -1, 0L, false, null, -1, null, false, false, { _, _, _ -> null }, { installs++ }, {}, {})
        assertTrue(Assistant.answer("instalar conversa livre", c.copy(talk = noWifi)).text.contains("só baixo no Wi-Fi")); assertEquals(1, installs)
        assertEquals("Conversa livre", Assistant.answer("conversa livre", c.copy(talk = talk())).card?.title)
        assertEquals(ConversaSkill.TOPIC, Assistant.topicOf("conversa livre"))
        assertTrue(ConversaSkill.matches("baixar gemma 4"))
        assertFalse(ConversaSkill.matches("vamos conversar"))
    }

    @Test
    fun qualOAlertaExplicaAEsfera() {
        val pts = listOf(
            WhyPoint("Opções do desenvolvedor", "ligadas: deixam o celular mais exposto", false, com.coffeelabs.monitor.data.FixAction.NONE),
            WhyPoint("Instalar apps desconhecidos", "liberado para o Chrome", false, com.coffeelabs.monitor.data.FixAction.APP_DETAILS, "com.android.chrome"),
        )
        val watch = context().copy(why = WhyAccess { pts }, mood = Persona.MoodNow(Persona.Mood.WATCH, "ponto de atenção"))
        for (p in listOf("qual o alerta?", "Qual é o alerta", "o que está acontecendo?", "por que você está amarelo?", "por que você tá atento?",
                "quais são os pontos de atenção?", "ponto de atenção", "o que é esse alerta?", "o que houve?")) {
            val r = Assistant.answer(p, watch)
            assertEquals("\"$p\" não explicou o alerta: ${r.text}", "Pontos de atenção", r.card?.title)
        }
        Assistant.answer("qual o alerta?", watch).let { r ->
            assertTrue(r.text, r.text.startsWith("Estou atento por 2 ponto(s) de atenção."))
            assertEquals("🟡 Opções do desenvolvedor", r.card!!.rows[0].first)
            assertEquals(com.coffeelabs.monitor.data.FixAction.APP_DETAILS, r.actions.first().fix)
            assertEquals("com.android.chrome", r.actions.first().pkg)
            assertEquals("Meus alertas", r.actions.last().query)
        }
        // risco (vermelho) vem antes, com o pânico
        val alert = watch.copy(why = WhyAccess { listOf(WhyPoint("App lendo SMS", "app desconhecido", true)) + pts }, mood = Persona.MoodNow(Persona.Mood.ALERT))
        Assistant.answer("por que você está vermelho?", alert).let { r -> assertEquals(Tone.BAD, r.card!!.tone); assertTrue("pânico" in r.text) }
        // bateria baixa: diz o motivo
        val low = watch.copy(why = WhyAccess { emptyList() }, mood = Persona.MoodNow(Persona.Mood.WATCH, "bateria em 12%"))
        assertEquals("Estou atento por causa disto: bateria em 12%.", Assistant.answer("qual o alerta?", low).text)
        // calmo: diz que não há nada
        assertTrue(Assistant.answer("qual o alerta?", context()).text.startsWith("Nenhum alerta agora"))
        // os vizinhos continuam com os donos de sempre
        assertFalse(Assistant.answer("meus alertas", watch).card?.title == "Pontos de atenção")
        assertFalse(WhySkill.matches("o que aconteceu no github?"))
        assertEquals(WhySkill.TOPIC, Assistant.topicOf("qual o alerta?"))
    }

    @Test
    fun qualORiscoDizOMotivoEOQueFazer() {
        // 1.101.0: print de 17/12: "atenção: aparelho em risco" e "qual o risco que esta vendo?" voltava como "✨ Qual risco você está vendo?"
        val acc = WhyPoint("Acessibilidade: Foo", "Pode ler tudo o que aparece na tela e tocar por você.", true,
            com.coffeelabs.monitor.data.FixAction.ACCESSIBILITY, "com.foo", "acc:com.foo")
        val dev = WhyPoint("Depuração USB ativada", "Permite controlar o aparelho a partir de um computador.", false,
            com.coffeelabs.monitor.data.FixAction.DEVELOPER, null, "adb")
        val alert = context().copy(why = WhyAccess { listOf(acc, dev) }, mood = Persona.MoodNow(Persona.Mood.ALERT, "aparelho em risco"))
        Assistant.answer("qual o risco que esta vendo?", alert).let { r ->
            assertFalse(r.text, r.text.startsWith("✨"))
            assertTrue(r.text, r.text.startsWith("Estou vermelho por 1 risco"))
            assertTrue(r.text, "Acessibilidade: Foo" in r.text)
            assertTrue(r.text, "confio no Foo" in r.text)
            assertTrue(r.text, "pânico" in r.text)
            assertEquals("Riscos e pontos de atenção", r.card!!.title)
            assertEquals("🔴 Acessibilidade: Foo", r.card!!.rows[0].first)
            assertTrue(r.card!!.rows[0].second, "O que fazer:" in r.card!!.rows[0].second)
            assertTrue(r.card!!.rows[1].second, "depuração USB" in r.card!!.rows[1].second)
            assertEquals(ChatAction.Kind.PANIC, r.actions.first().kind)
            // os botões de correção aparecem na hora (sem o "sim"), um por risco, com o id para conferir na volta
            assertTrue(r.confirm)
            assertTrue(r.text, "\"Abrir Acessibilidade: Foo\" leva até lá" in r.text)
            val fixes = r.actions.filter { it.kind == ChatAction.Kind.FIX }
            assertEquals(listOf("Abrir Acessibilidade: Foo", "Desinstalar Foo", "Opções do desenvolvedor"), fixes.map { it.label })
            assertEquals("acc:com.foo", fixes[0].query)
            assertEquals(com.coffeelabs.monitor.data.FixAction.UNINSTALL, fixes[1].fix)
            assertEquals("com.foo", fixes[1].pkg)
            assertTrue(fixes[1].danger)
        }
        // na volta dos ajustes: diz se resolveu e o que falta
        assertEquals("Pronto: \"Acessibilidade: Foo\" resolvido ✓ Não vejo mais risco: voltei ao dourado.",
            WhySkill.afterFix("Acessibilidade: Foo", fixed = true, left = emptyList(), panic = false).text)
        WhySkill.afterFix("Acessibilidade: Foo", fixed = true, left = listOf("Sem bloqueio de tela"), panic = false).text.let {
            assertTrue(it, it.startsWith("Pronto: \"Acessibilidade: Foo\" resolvido ✓ Ainda vejo 1 risco: Sem bloqueio de tela."))
        }
        assertTrue("trava de pânico" in WhySkill.afterFix("X", fixed = true, left = emptyList(), panic = true).text)
        WhySkill.afterFix("Acessibilidade: Foo", fixed = false, left = listOf("Acessibilidade: Foo"), panic = false).let { r ->
            assertTrue(r.text, r.text.startsWith("Conferi de novo e ainda vejo \"Acessibilidade: Foo\""))
            assertEquals(WhySkill.ASK, r.actions.single().query)
        }
        // só pontos de atenção (âmbar): continua como antes, botões pelo "sim"
        assertFalse(Assistant.answer("qual o alerta?", alert.copy(why = WhyAccess { listOf(dev) }, mood = Persona.MoodNow(Persona.Mood.WATCH))).confirm)
        for (p in listOf("qual o risco que você está vendo?", "Qual é o risco?", "que risco é esse?", "por que o aparelho está em risco?",
                "o que você está vendo?", "qual o perigo?", "atenção: aparelho em risco", "aparelho em risco por quê?", "explica o risco",
                "por que você está em risco?", "motivo do vermelho", "tô em risco?", "o que tá rolando de perigo?", "quais os riscos agora?")) {
            val r = Assistant.answer(p, alert)
            assertEquals("\"$p\" não explicou o risco: ${r.text}", "Riscos e pontos de atenção", r.card?.title)
        }
        // só a trava de pânico: diz que foi ela, a hora e até quando
        val now = 1_765_000_000_000L
        val panic = WhyAccess(alarm = { AlarmInfo(since = now - 30 * 60_000L, panicAt = now - 30 * 60_000L) }) { emptyList() }
        WhySkill.answer(alert.copy(why = panic), panic, now).let { r ->
            assertTrue(r.text, r.text.startsWith("Estou vermelho desde "))
            assertTrue(r.text, "(há 30 min)" in r.text)
            assertTrue(r.text, "trava de pânico foi acionada às" in r.text)
            assertTrue(r.text, "por 2 horas, até" in r.text)
            assertEquals(ChatAction.Kind.PANIC, r.actions.first().kind)
        }
        // pânico de ontem não conta: vermelho sem motivo na varredura diz isso, sem inventar e sem devolver a pergunta
        val none = WhyAccess(alarm = { AlarmInfo(panicAt = now - 26 * 3600_000L) }) { emptyList() }
        WhySkill.answer(alert.copy(why = none), none, now).let { r ->
            assertTrue(r.text, "não vou inventar" in r.text)
            assertFalse(r.text, "pânico foi acionada" in r.text)
            assertTrue(r.actions.any { it.query == "Tem algo suspeito?" })
        }
        // desde quando, com o tempo
        assertEquals("", WhySkill.sinceText(0L, now))
        assertTrue(WhySkill.sinceText(now - 3 * 3600_000L - 60_000L, now).contains("há 3 h"))
        // "qual o risco?" logo depois de falar de um Wi-Fi é do Wi-Fi (com a esfera calma)
        val calm = context().copy(lastTopic = "Esse Wi-Fi é seguro?", topicTurns = 0)
        assertFalse(WhySkill.asks("qual o risco?", calm))
        assertTrue(WhySkill.asks("qual o risco?", calm.copy(mood = Persona.MoodNow(Persona.Mood.ALERT))))
        assertTrue(WhySkill.asks("qual o risco que você está vendo?", calm))
        // em alerta, frase com outro assunto continua com o dono dela
        assertFalse(WhySkill.matchesInAlert("o wifi tem risco?", Persona.MoodNow(Persona.Mood.ALERT)))
        assertFalse(WhySkill.matchesInAlert("o que tá rolando de perigo?", Persona.MoodNow(Persona.Mood.CALM)))
        assertFalse(WhySkill.matches("o que você achou?"))
        assertEquals(WhySkill.TOPIC, Assistant.topicOf("qual o risco que você está vendo?"))
    }

    @Test
    fun conversaLivreNaoDevolveAPergunta() {
        fun talk(out: String) = TalkAccess(
            true, true, false, -1, 0L, true, "CPU", 1200, null, true, false,
            { _, _, _ -> out }, {}, {}, {},
        )
        val c = context()
        // o modelo só repetiu a pergunta: não aparece com ✨
        Assistant.answer("voce gosta de pizza de abacaxi flarp", c.copy(talk = talk("Você gosta de pizza de abacaxi?"))).let { r ->
            assertFalse(r.text, r.text.startsWith("✨"))
        }
        // resposta de verdade continua
        assertEquals("✨ Gosto não, prefiro calabresa.", Assistant.answer("voce gosta de pizza de abacaxi flarp", c.copy(talk = talk("Gosto não, prefiro calabresa."))).text)
    }

    @Test fun linkDeApkPedeConfirmacaoAntesDeBaixar() {
        var on = false
        val fetch = ApkFetchAccess({ on }, { false }, { on = true })
        fun r(q: String) = Assistant.answer(q, context().copy(apkFetch = fetch))
        val url = "https://github.com/x/y/releases/download/v1.2/App-Release.apk"
        // 1.20.1: com o conector desligado, o chat abre a aba APIs (ligar é com a digital) e não baixa nada
        val off = r("baixa e vê se é seguro: $url")
        assertTrue(off.apis); assertNull(off.fetchApk); assertFalse(on)
        assertNull(r("confirmar baixar apk $url").fetchApk); assertFalse(on)
        on = true
        val first = r("baixa e vê se é seguro: $url")
        assertNull(first.fetchApk)
        assertTrue(first.text, "NÃO é instalado" in first.text && "github.com" in first.text && "App-Release.apk" in first.text)
        // o endereço chega inteiro, com maiúsculas, ao botão e ao download
        assertEquals("confirmar baixar apk $url", first.actions.single().query)
        val go = r(first.actions.single().query!!)
        assertEquals(url, go.fetchApk)
        // endereços que ele recusa
        assertNull(r("baixar apk http://site.com/app.apk").fetchApk)
        assertTrue(r("confirmar baixar apk https://192.168.0.5/app.apk").let { it.fetchApk == null && it.text.startsWith("Não baixo") })
        // link comum continua com o caminho de sempre
        assertNull(r("https://g1.globo.com/noticia.html").fetchApk)
        assertFalse("NÃO é instalado" in r("esse link é seguro? https://banco.com/login").text)
    }

    @Test
    fun quemEstaUsandoABateria() {
        val ig = com.coffeelabs.monitor.optimize.DrainSuspect("com.instagram.android", "Instagram", 30 * 60_000L, 50L * 1024 * 1024)
        val up = context().copy(drainStatus = { com.coffeelabs.monitor.optimize.DrainStatus(11.7, 6.8, false, listOf(ig), true) })
        for (p in listOf("quem mais esta usando a bateria", "quem está gastando minha bateria?", "qual app gasta mais bateria?", "que app está puxando a bateria?", "quais apps consomem bateria")) {
            val r = Assistant.answer(p, up)
            assertEquals("\"$p\" não mostrou quem usa a bateria: ${r.text}", "Bateria", r.card?.title)
        }
        Assistant.answer("quem mais esta usando a bateria", up).let { r ->
            // os números e a frase batem: 11,7 contra 6,8 é acima do normal, não "normal"
            assertTrue(r.text, r.text.startsWith("Está gastando um pouco acima do seu normal"))
            assertTrue(r.card!!.rows.any { it.first == "Instagram" })
            assertEquals("Restringir Instagram", r.actions.first().label)
            assertTrue(r.actions.any { it.kind == ChatAction.Kind.BATTERY_USAGE })
        }
        // consumo normal: diz os números e quem mais usou
        val calm = context().copy(drainStatus = { com.coffeelabs.monitor.optimize.DrainStatus(5.0, 6.8, false, listOf(ig), false) })
        Assistant.answer("quem esta gastando a bateria?", calm).let { r ->
            assertTrue(r.text, r.text.startsWith("O consumo está normal agora ("))
            assertTrue(r.text, "Quem mais usou" in r.text)
        }
        // anormal continua com o aviso forte
        val bad = context().copy(drainStatus = { com.coffeelabs.monitor.optimize.DrainStatus(20.0, 6.8, true, listOf(ig), false) })
        assertTrue(Assistant.answer("quem esta comendo a bateria", bad).text.startsWith("A bateria está caindo mais rápido"))
        // "como está a bateria?" continua sendo o estado da bateria
        assertFalse(com.coffeelabs.monitor.assistant.OptimizeSkill.isWho("como esta a bateria"))
    }

    @Test
    fun gemmaProfessorDaAula() {
        val queue = ArrayDeque(listOf(
            com.coffeelabs.monitor.brain.Lesson("energia do aparelho", "Como está a bateria?"),
            com.coffeelabs.monitor.brain.Lesson("liga o escudo", "ligar firewall"),
        ))
        val approved = mutableListOf<String>()
        val refused = mutableListOf<String>()
        var started = 0
        fun prof(pending: Int = 2) = ProfessorAccess(
            true, null, pending, false, { queue.firstOrNull()?.let { it to queue.size - 1 } }, { started++ },
            { ok -> queue.removeFirstOrNull()?.let { if (ok) approved += it.phrase else refused += it.phrase } }, { queue.removeFirstOrNull() }, { queue.clear() },
        )
        val c = context().copy(professor = prof())
        // com aula em andamento, "aula do Hélio" mostra a sugestão atual
        Assistant.answer("aula do helio", c).let { r ->
            assertEquals("A aula continua. Quando você disse \"energia do aparelho\", queria dizer \"Como está a bateria?\"? (faltam 1)", r.text)
            assertEquals(listOf("✓ Certo", "✗ Não", "Pular", "Parar"), r.actions.map { it.label })
        }
        // "sim" aprova (e não vira o "sim" de outra coisa); a próxima já vem
        Assistant.answer("sim", c).let { r ->
            assertTrue(r.text, r.text.startsWith("Anotado ✓ \"energia do aparelho\" agora é \"Como está a bateria?\"."))
            assertTrue(r.text, "liga o escudo" in r.text)
        }
        assertEquals(listOf("energia do aparelho"), approved)
        // botão "✗ Não": recusa e termina
        Assistant.answer(ProfessorSkill.ASK_NO, c).let { assertTrue(it.text, "Fim da aula" in it.text) }
        assertEquals(listOf("liga o escudo"), refused)
        // sem aula: "sim" volta a ser um "sim" comum
        assertFalse(ProfessorSkill.inClass("sim", c.professor!!))
        // começar: chama o Gemma em segundo plano
        Assistant.answer("gemma professor", c.copy(professor = prof(pending = 5))).let { assertTrue(it.text, it.text.startsWith("Aula começando! O Gemma vai revisar 5")) }
        assertEquals(1, started)
        assertTrue(Assistant.answer("aula do helio", c.copy(professor = prof(pending = 0))).text.startsWith("Não tenho frases para revisar"))
        // falta a conversa livre: diz o que falta
        assertTrue(Assistant.answer("aula do helio", context()).text.startsWith("O Gemma Professor precisa da conversa livre ligada"))
        assertEquals(ProfessorSkill.TOPIC, Assistant.topicOf("aula do helio"))
        for (p in listOf("revisar frases", "ensina o helio", "começar aula", "modo professor")) assertTrue(p, ProfessorSkill.matches(p))
    }

    @Test fun gavetasAbremPelaConversa() {
        listOf("gavetas", "abrir gavetas", "minhas gavetas", "abrir o cofre", "cofre de arquivos", "arquivos guardados").forEach {
            assertTrue("\"$it\"", Assistant.answer(it, context()).vault)
        }
        listOf("limpar arquivos", "meus arquivos", "storage", "arquivos grandes", "guardar no drive").forEach {
            assertFalse("\"$it\"", Assistant.answer(it, context()).vault)
        }
    }

    /** Print de 22/11: "travar acesso a internet do Instagram quando em segundo plano" virava o cartão de rede. */
    @Test fun firewallSoEmPrimeiroPlano() {
        val apps = listOf(fakeApp("Instagram", "com.instagram.android"), fakeApp("TikTok", "com.zhiliaoapp.musically"), fakeApp("Hélio", "com.coffeelabs.monitor"))
        val blocked = LinkedHashSet<String>()
        val bg = LinkedHashSet<String>()
        var usage = true
        var inRoom = false
        fun fc() = context().copy(
            apps = { apps },
            firewall = FirewallAccess(
                true, true, true, false, { blocked.map { p -> p to apps.first { it.packageName == p }.label } },
                block = { blocked += it; bg -= it }, turnOn = { true }, cutAll = { true }, log = { emptyList() }, selfPackage = "com.coffeelabs.monitor",
                bgOnly = { bg.map { p -> p to apps.first { it.packageName == p }.label } }, setBg = { bg += it }, countdown = { mapOf("com.instagram.android" to 7_200L) },
                usage = usage, inRoom = inRoom,
            ),
        )
        // a frase do print (e variações com erro e sem acento) vai direto para o firewall
        listOf(
            "travar acesso a internet do Instagram quando em segundo plano",
            "travar acesso à internet do instagram quando em segudo plano",
            "bloquear instagram em segundo plano",
            "instagram só com o app aberto",
            "corta a net do instagram quando eu não estiver usando",
        ).forEach { q ->
            bg.clear()
            val r = Assistant.answer(q, fc())
            assertTrue("\"$q\": ${r.text}", "com.instagram.android" in bg && "só usa a internet com o app na tela" in r.text && "10 s" in r.text)
            assertTrue(q, "com.instagram.android" !in blocked)
            assertEquals(FirewallSkill.TOPIC, Assistant.topicOf(q))
        }
        // estado: mostra o "só com o app na tela" e o relógio de quem saiu da tela
        Assistant.answer("firewall", fc()).let { r -> assertTrue(r.card!!.rows.toString(), r.card!!.rows.any { it.first == "🌙 Instagram" && it.second == "corta em 8 s" }) }
        // devolver: só com a digital (o botão), e vale para o "só em primeiro plano"
        listOf("liberar instagram em segundo plano", "liberar internet do instagram", "destravar internet do instagram").forEach { q ->
            Assistant.answer(q, fc()).let { assertEquals(q, "unblock:com.instagram.android", it.actions.single().query); assertTrue("com.instagram.android" in bg) }
        }
        // já bloqueado de vez: passar para "só na tela" afrouxa, então pede a digital
        bg.clear(); blocked += "com.zhiliaoapp.musically"
        Assistant.answer("bloquear tiktok em segundo plano", fc()).let { assertEquals("tobg:com.zhiliaoapp.musically", it.actions.single().query); assertTrue(bg.isEmpty()) }
        // sem acesso ao uso: fica sem internet o tempo todo e pede o acesso
        usage = false
        Assistant.answer("bloquear instagram em segundo plano", fc()).let { assertTrue(it.text, "acesso ao uso" in it.text); assertEquals(com.coffeelabs.monitor.data.FixAction.USAGE_ACCESS, it.actions.single().fix) }
        usage = true
        // dentro do chat Firewall basta "bloquear instagram"; fora dele, sem "internet", não é com o firewall
        bg.clear(); blocked.clear()
        assertFalse("com.instagram.android" in blocked.also { Assistant.answer("bloquear instagram", fc()) })
        inRoom = true
        Assistant.answer("bloquear instagram", fc()).let { assertTrue(it.text, "com.instagram.android" in blocked) }
        Assistant.answer("desligar firewall", fc()).let { assertEquals("off", it.actions.single().query) }
        // quem usa internet em segundo plano
        assertTrue(Assistant.answer("quem usa internet em segundo plano?", fc()).text.startsWith("Hoje nenhum app"))
    }

    /** 23/11: "teria como o Hélio me avisar se algum app está consumindo em segundo plano?" */
    @Test fun internetEmSegundoPlano() {
        val apps = listOf(fakeApp("Instagram", "com.instagram.android"), fakeApp("TikTok", "com.zhiliaoapp.musically"))
        val ignored = LinkedHashSet<String>()
        var usage = true
        fun fc() = context().copy(
            apps = { apps },
            firewall = FirewallAccess(
                true, true, true, false, { emptyList() }, block = {}, turnOn = { true }, cutAll = { true }, log = { emptyList() },
                usage = usage,
                bgData = { listOf(Triple("com.instagram.android", "Instagram", 72L * 1_048_576), Triple("com.zhiliaoapp.musically", "TikTok", 3L * 1_048_576)) },
                bgIgnored = { ignored }, setBgIgnored = { p, on -> if (on) ignored += p else ignored -= p },
            ),
        )
        listOf("quem gasta internet em segundo plano?", "tem app gastando internet escondido?", "consumo em segundo plano", "quais apps consomem internet em segundo plano").forEach { q ->
            val r = Assistant.answer(q, fc())
            assertTrue("$q: ${r.text}", "Instagram: 72 MB" in r.text)
            assertEquals(q, "📶 Instagram" to "72 MB", r.card!!.rows.first())
            assertEquals("travar internet do Instagram em segundo plano", r.actions.first().query)
        }
        Assistant.answer("ignorar instagram em segundo plano", fc()).let { assertTrue(it.text, "não aviso mais" in it.text); assertTrue("com.instagram.android" in ignored) }
        assertEquals("72 MB (ignorado)", Assistant.answer("quem gasta internet em segundo plano?", fc()).card!!.rows.first().second)
        Assistant.answer("voltar a avisar do instagram em segundo plano", fc()).let { assertTrue(it.text, "volto a avisar" in it.text); assertTrue(ignored.isEmpty()) }
        usage = false
        assertEquals(com.coffeelabs.monitor.data.FixAction.USAGE_ACCESS, Assistant.answer("quem gasta internet em segundo plano?", fc()).actions.single().fix)
    }

    /** Print de 22/11: "Quer outra?" → "sim" → "Me diz o que você quer que eu faça". */
    @Test fun fioDaConversa() {
        val apps = listOf(fakeApp("Instagram", "com.instagram.android"), fakeApp("TikTok", "com.zhiliaoapp.musically"))
        val bg = LinkedHashSet<String>()
        val fw = FirewallAccess(
            true, true, true, false, { emptyList() }, block = {}, turnOn = { true }, cutAll = { true }, log = { emptyList() },
            bgOnly = { bg.map { p -> p to apps.first { it.packageName == p }.label } }, setBg = { bg += it },
        )
        val now = System.currentTimeMillis()
        fun cv(expect: com.coffeelabs.monitor.brain.Expect? = null, focus: com.coffeelabs.monitor.brain.Focus? = null, said: List<String> = emptyList(), since: Int = 0) =
            context().copy(apps = { apps }, firewall = fw, convo = com.coffeelabs.monitor.brain.Convo(expect, focus, said, since))
        // ele ri e pergunta; o "sim" pede outra piada (e não repete a que acabou de sair)
        val laugh = Assistant.answer("essa foi boa", cv())
        val ask = if (laugh.onYes != null) laugh else Assistant.answer("kkkkk", cv())
        val joke = Persona.jokes[8]
        val yes = Assistant.answer("sim", cv(com.coffeelabs.monitor.brain.Expect("outra piada", now), said = listOf(joke, "Kkk boa! Quer outra?")))
        assertTrue(yes.text, yes.text in Persona.jokes && yes.text != joke)
        assertTrue(Assistant.answer("manda outra", cv(com.coffeelabs.monitor.brain.Expect("outra piada", now))).text in Persona.jokes)
        assertTrue(ask.onYes == null || ask.onYes == "outra piada")
        assertEquals("outra piada", Persona.followYes("Kkk boa! Quer outra?"))
        // "não" encerra numa boa
        assertFalse(Assistant.answer("não", cv(com.coffeelabs.monitor.brain.Expect("outra piada", now))).text in Persona.jokes)
        // pergunta velha (mais de 2 min) não vale
        assertEquals("Certo! Me diz o que você quer que eu faça.", Assistant.answer("sim", cv(com.coffeelabs.monitor.brain.Expect("outra piada", now - 3 * 60_000L))).text)
        // a pergunta não repete a mesma fala: a risada muda se acabou de sair
        val said = listOf("😄 Essa vai pro repertório.", "Kkk boa! Quer outra?", "😄 Rir faz bem. O celular segue tranquilo, aliás.")
        assertFalse(Assistant.answer("kkkk", cv(said = said)).text in said)
        // app citado: "e o tiktok também?" repete o pedido com o outro app
        val first = Assistant.answer("bloquear instagram em segundo plano", cv())
        assertEquals("Instagram", first.entity)
        val focus = com.coffeelabs.monitor.brain.Focus("Instagram", "bloquear instagram em segundo plano", now)
        Assistant.answer("e o tiktok também?", cv(focus = focus)).let { assertTrue(it.text, "com.zhiliaoapp.musically" in bg) }
        // gancho: fala leve + dado de verdade, no máximo 1 a cada 4 respostas, nunca em alerta
        val log = listOf(com.coffeelabs.monitor.data.FwHit(now, "com.instagram.android", "Instagram", "x.com", 443, 3))
        val withLog = { since: Int -> context().copy(firewall = fw.let { FirewallAccess(true, true, true, false, { emptyList() }, {}, { true }, { true }, { log }) }, convo = com.coffeelabs.monitor.brain.Convo(sinceHook = since)) }
        Assistant.answer("nossa", withLog(5)).let { assertTrue(it.text, "firewall barrou 3" in it.text); assertEquals("o que o firewall bloqueou", it.onYes); assertEquals("firewall", it.hook) }
        assertFalse("firewall barrou" in Assistant.answer("nossa", withLog(1)).text)
        assertFalse("firewall barrou" in Assistant.answer("nossa", withLog(5).copy(mood = Persona.MoodNow(Persona.Mood.ALERT))).text)
        // "não" para o gancho deixa esse tipo quieto
        assertEquals("firewall", Assistant.answer("não", cv(com.coffeelabs.monitor.brain.Expect("o que o firewall bloqueou", now, hook = "firewall"))).muteHook)
    }

    /** 23/11: "valide o app X" → ficha em 4 blocos; "raio-x de rede do X" (30 min). Canvas aprovado pelo dono. */
    @Test fun valideOApp() {
        val mb = com.coffeelabs.monitor.data.BgNetLogic.MB
        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date()).toInt()
        var xr: com.coffeelabs.monitor.data.XRayLogic.Run? = null
        val started = mutableListOf<String>()
        val scan = com.coffeelabs.monitor.data.ApiScanLogic.Result(
            listOf(com.coffeelabs.monitor.data.ApiScanLogic.Sdk("Meta (Facebook SDK)", com.coffeelabs.monitor.data.ApiScanLogic.CLOUD, "meta"),
                com.coffeelabs.monitor.data.ApiScanLogic.Sdk("AppsFlyer", com.coffeelabs.monitor.data.ApiScanLogic.TRACK, "appsflyer")),
            listOf("graph.instagram.com", "i.instagram.com", "x.fbcdn.net", "a.b.com", "c.d.com"), 3, 1000, partial = false,
        )
        fun vc() = context().copy(apps = { fakeApps }, validate = ValidateAccess(
            scan = { scan }, week = { listOf(today - 1 to 30 * mb, today to 42 * mb) }, bgOnly = { false }, findings = { emptyList() },
            xray = { xr }, startXray = { pkg, label -> started += pkg; Reply("Raio-X do $label ligado por 30 min.") }, stopXray = { xr?.copy(done = true) },
        ))
        // pedidos
        listOf("valide o app instagram", "Valide o Instagram", "validar o aplicativo do instagram", "helio valida o instagram pra mim", "validação do instagram").forEach { q ->
            assertEquals(q, ValidateSkill.Kind.VALIDATE, ValidateSkill.parse(q)?.kind)
        }
        assertEquals(ValidateSkill.Ask(ValidateSkill.Kind.XRAY_START, "instagram"), ValidateSkill.parse("raio-x de rede do instagram"))
        assertEquals(ValidateSkill.Kind.XRAY_STOP, ValidateSkill.parse("parar raio-x")?.kind)
        assertEquals(ValidateSkill.Kind.XRAY_STATE, ValidateSkill.parse("resultado do raio-x de rede")?.kind)
        assertNull(ValidateSkill.parse("raio-x do ray-ban"))
        assertNull(ValidateSkill.parse("o instagram é seguro?"))
        // a ficha: veredito + 4 blocos + botões
        val r = Assistant.answer("valide o app instagram", vc())
        assertTrue(r.text, r.text.startsWith("⚠️ ATENÇÃO. Validei o Instagram: veio da Google Play"))
        assertTrue(r.text, "1 kit(s) de anúncio/rastreio" in r.text && "42 MB fora da tela hoje" in r.text)
        assertEquals(listOf("1 · Quem é", "2 · Acessos ligados", "3 · APIs dentro dele", "4 · Chamadas em segundo plano"), r.cards.map { it.title })
        assertTrue(r.cards[1].rows.contains("Câmera" to "ligado"))
        assertTrue(r.cards[2].rows.any { it.first == "Rastreio: AppsFlyer" })
        assertTrue(r.cards[2].rows.any { it.first == "graph.instagram.com · Meta" })
        assertTrue(r.cards[3].rows.contains("Hoje, fora da tela" to "42 MB"))
        assertTrue(r.cards[3].rows.contains("Para onde vai" to "faça o raio-X"))
        assertEquals(listOf("raio-x de rede do Instagram", "travar internet do Instagram em segundo plano"), r.actions.take(2).map { it.query })
        assertEquals(ValidateSkill.TOPIC, Assistant.topicOf("valide o app instagram"))
        // app limpo: tranquilo
        val clean = ValidateSkill.ficha(fakeApps.first { it.label == "Nubank" }, emptyList(), scan.copy(sdks = emptyList()), emptyList(), false, null, null, hasUsage = true)
        assertTrue(clean.text, clean.text.startsWith("✓ TRANQUILO."))
        // raio-X
        Assistant.answer("raio-x de rede do instagram", vc()).let { assertEquals(listOf("com.instagram.android"), started); assertTrue(it.text.startsWith("Raio-X do Instagram ligado")) }
        assertTrue(Assistant.answer("resultado do raio-x", vc()).text.startsWith("Ainda não fiz"))
        xr = com.coffeelabs.monitor.data.XRayLogic.Run("com.instagram.android", "Instagram", System.currentTimeMillis() - 10 * 60_000L, System.currentTimeMillis() + 20 * 60_000L, false, mapOf("graph.instagram.com" to 5))
        Assistant.answer("resultado do raio-x", vc()).let { assertTrue(it.text, it.text.startsWith("Raio-X do Instagram rodando: 10 de 30 min")); assertEquals("parar raio-x de rede", it.actions.single().query) }
        Assistant.answer("parar raio-x", vc()).let { assertTrue(it.text, it.text.startsWith("Parei o raio-X. Em ")); assertTrue(it.card!!.rows.first().first == "graph.instagram.com · Meta") }
        xr = xr!!.copy(done = true, hits = mapOf("graph.instagram.com" to 21, "185.1.2.3" to 1))
        Assistant.answer("valide o app instagram", vc()).let { assertTrue(it.cards[3].rows.contains("Para onde vai" to "2 destino(s), 1 estranho(s)")) }
    }


    // ---------- raciocínio (0.85.0): corretor, palavra inteira, conversa x pedido, assunto ----------

    /** Conversa livre falsa, pronta: responde sempre a mesma coisa e anota o que recebeu. */
    private var talkAsked = mutableListOf<String>()
    private fun talkReady() = TalkAccess(true, true, false, -1, 0L, true, "CPU", 900, null, true, false, { q, _, _ -> talkAsked += q; "Que calor, hein!" }, {}, {}, {})

    @Test
    fun corretorNaoEstragaPalavraDeVerdade() {
        fun cl(s: String) = Understand.clean(Assistant.normalize(s))
        assertTrue(cl("a parede do quarto tá úmida"), "parede" in cl("a parede do quarto tá úmida"))
        assertFalse(cl("o coração bate rápido"), "cotacao" in cl("o coração bate rápido"))
        assertTrue(cl("vou viajar semana que vem"), "viajar" in cl("vou viajar semana que vem"))
        assertTrue(cl("como é a energia solar no brasil"), "solar" in cl("como é a energia solar no brasil"))
        assertTrue(cl("vou gravar um vídeo"), "gravar" in cl("vou gravar um vídeo"))
        assertTrue(cl("fusão nuclear"), "nuclear" in cl("fusão nuclear"))
        // erro de digitação de verdade continua corrigido
        assertEquals("como esta a bateria", cl("como está a bateira"))
        assertTrue(cl("seguransa do celular"), cl("seguransa do celular").startsWith("seguranca"))
        assertTrue(cl("temperatuar"), cl("temperatuar") == "temperatura")
        // mesma palavra com outra terminação continua virando a do Hélio
        assertEquals("minhas camera", cl("minhas cameras"))
        assertTrue(Understand.isRealWord("parede"))
    }

    @Test
    fun palavraChaveSoComoPalavraInteira() {
        assertFalse(Understand.startsWord("a parede do quarto", "rede"))
        assertTrue(Understand.startsWord("minha rede de casa", "rede"))
        assertTrue(Understand.startsWord("redes por perto", "rede"))
        assertFalse(Understand.startsWord("velocidade de descarga", "carga"))
        assertTrue(Understand.startsWord("me avise se passar de 42°", "°"))
        // "a parede tá úmida" não vira cartão de rede
        val r = Assistant.answer("a parede do quarto tá úmida", context())
        assertFalse(r.text, r.card?.title == "Rede")
    }

    @Test
    fun conversaOuPedido() {
        fun chat(s: String) = Understand.looksLikeChat(Understand.clean(Assistant.normalize(s)), s)
        assertTrue(chat("hoje tá muito quente aqui em SP"))
        assertTrue(chat("tô sem energia depois da academia"))
        assertTrue(chat("limpei a casa inteira hoje de manhã"))
        assertFalse(chat("como está a bateria"))
        assertFalse(chat("a bateria tá acabando muito rápido hoje"))
        assertFalse(chat("mostra a temperatura do celular agora"))
        assertFalse(chat("hoje tá muito quente aqui em SP?"))
        assertFalse(chat("quente demais"))
        assertFalse(chat("hélio, o celular está esquentando muito"))
    }

    @Test
    fun conversaVaiParaAConversaLivre() {
        talkAsked.clear()
        val c = context().copy(talk = talkReady())
        for (p in listOf("perdi o contato com um amigo antigo", "tô sem energia depois da academia", "limpei a casa inteira hoje de manhã")) {
            val r = Assistant.answer(p, c)
            assertTrue("$p → ${r.text}", r.text.startsWith(com.coffeelabs.monitor.brain.TalkLogic.MARK))
            assertTrue(p, r.chat)
            assertNull(p, Assistant.topicFor(p, r))
        }
        // pedido continua sendo pedido, com a conversa livre pronta
        for (p in listOf("como está a bateria?", "temperatura de hoje", "liberar espaço", "a bateria tá acabando muito rápido hoje", "o celular está esquentando muito")) {
            val r = Assistant.answer(p, c)
            assertFalse("$p → ${r.text}", r.text.startsWith(com.coffeelabs.monitor.brain.TalkLogic.MARK))
            assertFalse(p, r.missed)
        }
        // sem a conversa livre, o Hélio responde como antes (não fica mudo)
        assertFalse(Assistant.answer("tô sem energia depois da academia", context()).text.isBlank())
    }

    @Test
    fun cerebroComCertezaVenceAConversa() {
        // o cérebro diz que a frase é o pedido da bateria (cosseno alto): vale o pedido, não a conversa
        val sure = SenseAccess(true, true, false, true, { 1 }, { 1 }, 10, null, false,
            { listOf(com.coffeelabs.monitor.brain.SenseGuess("Como está a bateria?", 0.95f, "minha bateria tá boa?")) }, { null }, {}, {}, {})
        val r = Assistant.answer("tô sem energia depois da academia", context().copy(talk = talkReady(), sense = sure))
        assertFalse(r.text, r.text.startsWith(com.coffeelabs.monitor.brain.TalkLogic.MARK))
    }

    @Test
    fun assuntoVemDaResposta() {
        val c = context()
        val bat = Assistant.answer("como está a bateria?", c)
        assertEquals("Como está a bateria?", Assistant.topicFor("como está a bateria?", bat))
        assertNull(Assistant.topicFor("como está a bateria?", Reply("não entendi", missed = true)))
        assertNull(Assistant.topicFor("como está a bateria?", Reply("${com.coffeelabs.monitor.brain.TalkLogic.MARK}oi")))
        assertNull(Assistant.topicFor("como está a bateria?", Reply("papo", chat = true)))
    }

    @Test
    fun exemplosDoCerebroSaoPedidosQueOHelioEntende() {
        val ex = com.coffeelabs.monitor.brain.SenseExamples.phrases
        assertTrue(ex.size >= 200)
        val targets = ex.map { it.second }.toSortedSet()
        val missed = targets.filter { Assistant.answer(it, context()).missed }
        // "Liga o Bluetooth" depende do controle do aparelho (no build do GitHub ele existe)
        val real = missed.filter { context().device != null || it != "Liga o Bluetooth" }
        if (real.isNotEmpty()) fail("Exemplos do cérebro apontam para pedidos que o Hélio não entende:\n- " + real.joinToString("\n- "))
        // nenhuma frase repetida
        assertEquals(ex.size, ex.map { com.coffeelabs.monitor.brain.ChatBook.norm(it.first) }.toSet().size)
        // o Understand entrega no formato que o cérebro usa: (pedido, frase)
        assertEquals(ex.size, Understand.knownExamples.size)
    }


    // ---------- organização (Fase 2): diário de erros, roteador, normalizador único ----------

    @Test
    fun parteQueQuebraVaiParaODiarioEAConversaSegue() {
        val seen = mutableListOf<String>()
        val old = Assistant.onError
        Assistant.onError = { where, _ -> seen += where }
        try {
            val broken = RecapAccess(false, null, { _, _ -> throw IllegalStateException("storage fora") })
            val r = Assistant.answer("resumo de hoje", context().copy(recap = broken))
            assertTrue(seen.toString(), "resumo" in seen)
            // a conversa não fica no aviso de problema: segue para as outras habilidades
            assertFalse(r.text, r.failed)
        } finally {
            Assistant.onError = old
        }
    }

    @Test
    fun normalizadorUnico() {
        val t = com.coffeelabs.monitor.util.HelioText
        assertEquals("camera ligacao acao", t.plain("Câmera Ligação AÇÃO"))
        assertEquals("contrato joao maria pdf", t.words("Contrato  João & Maria.pdf"))
        assertEquals(Assistant.normalize("Notificações"), t.plain("Notificações"))
        assertEquals("a b", t.squeeze("  a   b "))
    }

    /** 23/11: "quero que o Hélio tente se conectar ao app que eu pedir, assim medimos o nível de segurança". */
    @Test fun testeDeConexao() {
        listOf("testar conexão com o instagram", "teste de conexão do instagram", "chamada do app instagram", "chamar o app instagram",
            "nível de segurança do instagram", "testar leitura das portas do instagram", "conecta no app instagram").forEach { q ->
            assertEquals(q, "instagram", ConnSkill.target(q))
        }
        assertNull(ConnSkill.target("ligar o app instagram"))
        assertNull(ConnSkill.target("portas do instagram"))
        var ran = ""
        val opened = mutableListOf<String>()
        val conn = ConnAccess(
            run = { pkg, label -> ran = pkg; com.coffeelabs.monitor.data.ConnTestLogic.report(label, listOf(
                com.coffeelabs.monitor.data.ConnTestLogic.Probe("provider", "com.instagram.dados", com.coffeelabs.monitor.data.ConnTestLogic.Result.REFUSED),
                com.coffeelabs.monitor.data.ConnTestLogic.Probe("service", "Sync", com.coffeelabs.monitor.data.ConnTestLogic.Result.ACCEPTS),
                com.coffeelabs.monitor.data.ConnTestLogic.Probe("link", "https://www.instagram.com/*", com.coffeelabs.monitor.data.ConnTestLogic.Result.COUNTED),
                com.coffeelabs.monitor.data.ConnTestLogic.Probe("link", "instagram://user", com.coffeelabs.monitor.data.ConnTestLogic.Result.COUNTED),
            ), outside = false, webApk = false) },
            openLink = { pkg, link -> opened += "$pkg $link"; null },
        )
        val c = context().copy(apps = { fakeApps }, conn = conn)
        val r = Assistant.answer("testar conexão com o instagram", c)
        assertEquals("com.instagram.android", ran)
        assertTrue(r.text, r.text.startsWith("🟢 Nível de segurança do Instagram: ALTO (88/100)."))
        assertTrue(r.card!!.rows.contains("🟢 Provedor com.instagram.dados" to "recusou (pediu permissão)"))
        assertEquals(listOf("verifica esse link https://www.instagram.com/", null, "abrir link do instagram: instagram://user", "portas do Instagram"), r.actions.map { it.query })
        assertEquals("https://www.instagram.com/", r.actions[1].url)
        assertEquals(ConnSkill.TOPIC, Assistant.topicOf("testar conexão com o instagram"))
        // o botão "Abrir no app"
        Assistant.answer("abrir link do instagram: instagram://user", c).let { assertTrue(it.text, it.text.startsWith("Abri o Instagram em instagram://user")) }
        assertEquals(listOf("com.instagram.android instagram://user"), opened)
        // link com curinga não abre
        assertTrue(Assistant.answer("abrir link do instagram: instagram://u*", c).text.startsWith("Esse link eu não abro"))
    }

    @Test fun redeDaEmpresaEFichaDoRoteador() {
        fun r(q: String) = Assistant.answer(q, context())
        val e = r("esta rede é da empresa")
        assertEquals(NetProfile.EMPRESA, profileSet.last())
        assertTrue(e.text, e.text.contains("aprendendo o normal") && e.text.contains("fora do expediente"))
        assertTrue(e.card!!.rows.first().first.contains("PC-FINANCEIRO"))
        r("modo empresa"); assertEquals(NetProfile.EMPRESA, profileSet.last())
        r("essa é a rede de visitantes"); assertEquals(NetProfile.VISITANTES, profileSet.last())
        r("sair do modo empresa"); assertEquals(NetProfile.CASA, profileSet.last())
        val n = profileSet.size
        assertTrue(r("como está a rede da empresa?").text.startsWith("A rede \"Empresa\""))
        assertEquals(n, profileSet.size)
        // ficha do roteador: genérico com servidor antigo e Telnet
        for (q in listOf("ficha do roteador", "de onde é esse roteador?", "esse roteador é confiável?", "meu roteador é genérico?")) {
            val f = r(q)
            assertTrue("$q: ${f.text}", f.text.startsWith("⚠️ Ficha do roteador"))
        }
        val f = r("ficha do roteador")
        assertEquals(Tone.BAD, f.card!!.tone)
        assertTrue(f.card!!.rows.any { "Telnet" in it.first })
        assertTrue(f.cards.single().rows.any { "WPS" in it.first })
        // o que já existia continua igual
        assertTrue(r("checar roteador").text.contains("ponto(s) para melhorar"))
        assertFalse(r("qual roteador comprar?").text.startsWith("⚠️ Ficha"))
    }

    @Test fun meuIpPeloChat() {
        fun r(q: String) = Assistant.answer(q, context())
        for (q in listOf("varredura do meu ip", "daria para fazer uma varredura do ip do helio?", "qual o meu ip?", "o que a internet vê de mim?",
            "meu ip está exposto?", "verificar meu ip público", "o shodan vê alguma coisa no meu ip?", "raio-z do ip")) {
            val a = r(q)
            assertTrue("$q: ${a.text}", a.text.startsWith("🚨 Seu IP público no Wi-Fi: 200.100.50.25."))
        }
        val a = r("varredura do meu ip")
        assertEquals(Tone.BAD, a.card!!.tone)
        assertTrue(a.card!!.rows.any { "3389 · área de trabalho remota" in it.first })
        assertTrue(a.card!!.rows.any { "não aberta por UPnP: 80" in it.first })
        assertTrue(a.actions.any { it.query == "portas do roteador" })
        // o que já existia continua igual
        assertTrue(r("portas do roteador").text.isNotEmpty() && !r("portas do roteador").text.contains("IP público"))
        assertFalse(r("o que é o 192.168.0.23?").text.contains("IP público"))
    }

    // ---------- régua de compreensão e dicionário do Hélio (0.98.0) ----------

    /** As duas respostas são "o mesmo pedido": mesmo assunto, mesmo cartão, mesma fala ou mesma aba aberta. */
    private fun sameAnswer(qa: String, a: Reply, qb: String, b: Reply): Boolean {
        if (a.missed) return false
        // entendeu, mas os dados não existem no teste: compara o assunto pelo que ele ouviu
        if (a.failed || b.failed) return a.failed && b.failed && Assistant.topicOf(a.heard ?: qa)?.let { it == Assistant.topicOf(qb) } == true
        val ta = Assistant.topicFor(qa, a)
        if (ta != null && ta == Assistant.topicFor(qb, b)) return true
        if (a.card != null && b.card != null && a.card!!.title == b.card!!.title) return true
        fun key(r: Reply) = r.text.replace(Regex("[0-9]+"), "#").take(24)
        if (key(a) == key(b)) return true
        fun opens(r: Reply) = listOf(r.vault, r.notifs, r.apis, r.bg, r.github, r.room, r.camera, r.launch)
        return opens(a) == opens(b) && opens(a).any { it == true || it is String }
    }

    @Test
    fun reguaDeCompreensao() {
        val c = context()
        val extras = File("src/test/resources/helio/regua-compreensao.tsv").readLines()
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line -> line.split('\t').let { it[0].trim() to it[1].trim() } }
        val pairs = extras + com.coffeelabs.monitor.brain.SenseExamples.phrases
        val gab = HashMap<String, Reply>()
        // quanto o dicionário do Hélio ajuda: a mesma régua com ele desligado
        val before = try {
            Assistant.lexiconOn = false
            pairs.count { (phrase, target) -> sameAnswer(phrase, Assistant.answer(phrase, c), target, gab.getOrPut(target) { Assistant.answer(target, c) }) }
        } finally { Assistant.lexiconOn = true }
        var understood = 0
        val wrong = mutableListOf<String>()
        for ((phrase, target) in pairs) {
            val rg = gab.getOrPut(target) { Assistant.answer(target, c) }
            val rf = Assistant.answer(phrase, c)
            if (!rf.missed) understood++
            if (!sameAnswer(phrase, rf, target, rg)) wrong += "$phrase → esperado \"$target\" · veio: " + (if (rf.missed) "não entendeu" else rf.text.replace('\n', ' ').take(70))
        }
        val right = pairs.size - wrong.size
        println("RÉGUA: ${pairs.size} frases · entendeu ${understood * 100 / pairs.size}% · acertou ${right * 100 / pairs.size}% ($right) · sem o dicionário ${before * 100 / pairs.size}% ($before)")
        wrong.forEach { println("RÉGUA ✗ $it") }
        assertTrue("A régua caiu: acertou $right de ${pairs.size} (mínimo $REGUA_MIN%)", right * 100 >= pairs.size * REGUA_MIN)
    }

    @Test
    fun dicionarioNuncaInverteUmPedidoComNao() {
        val r = Assistant.answer("não barra o whatsapp", context())
        assertTrue(r.heard.toString(), r.heard?.contains("bloquear") != true)
        // o ouvido do cérebro: sem o cérebro instalado, a régua só avisa
        assertTrue(Assistant.answer("régua do cérebro", context()).text.contains("não está instalado"))
    }

    @Test
    fun compreensaoAgucada() {
        // negação: não age, confirma e oferece o contrário
        val n = Assistant.answer("não bloqueia o whatsapp", context())
        assertTrue(n.text, n.text.startsWith("Combinado: não vou bloquear"))
        assertEquals("liberar o whatsapp", n.actions.single().query)
        // "não abrir ao desbloquear" continua sendo o comando de sempre
        assertFalse(Assistant.answer("não abrir ao desbloquear", context()).text.startsWith("Combinado"))
        // pedido certeiro: a versão do Android não é a versão do Hélio
        assertFalse(Assistant.answer("qual a versão do Android?", context()).text.contains("versão de teste"))
        // 1.14.2: "sim" segue a última resposta, mesmo com uma correção antiga "sim" → outra coisa guardada
        // (o bug do print: o Hélio pediu "sim" para apagar as cópias e respondeu com os aparelhos do Wi-Fi)
        run {
            val del = listOf(ChatAction("Apagar 136 cópias com a digital", ChatAction.Kind.FILES, query = "delete:tok", danger = true))
            val fx = com.coffeelabs.monitor.brain.PhraseFix(listOf(com.coffeelabs.monitor.brain.Fix("sim", "quem esta no meu wi-fi", 1)))
            val bad = context(lastActions = del).copy(fixes = FixAccess({ fx.resolve(it) }, { fx.fixes }, { false }, { }))
            val yes = Assistant.answer("sim", bad)
            assertEquals(del, yes.actions); assertTrue(yes.confirm)
            val no = Assistant.answer("não", bad)
            assertTrue(no.actions.isEmpty()); assertTrue(no.text, no.text.isNotBlank())
            // oferta ("quer que eu pesquise?") também vem antes de qualquer outra regra
            val offer = listOf(ChatAction("Pesquisar", ChatAction.Kind.ASK, query = "pesquisar helio"))
            assertEquals(offer, Assistant.answer("pode ser", context(offer = offer)).actions)
            // sem nada pendente, "sim" continua pedindo o que fazer
            assertTrue(Assistant.answer("sim", context()).text.startsWith("Certo!"))
        }
        // escolher o botão falando: "a segunda" = tocar no segundo botão de pergunta
        val acts = listOf(ChatAction("Bateria", ChatAction.Kind.ASK, query = "como está a bateria?"), ChatAction("Sistema", ChatAction.Kind.ASK, query = "sistema"))
        assertEquals(Assistant.answer("sistema", context()).text, Assistant.answer("a segunda", context(lastActions = acts)).text)
        // botão que age não é tocado pela voz
        val panic = listOf(ChatAction("Travar agora", ChatAction.Kind.PANIC))
        assertTrue(Assistant.answer("a primeira", context(lastActions = panic)).text.contains("só aciono pelo seu toque"))
        // falta o app: pergunta só ele, e a resposta seguinte completa o pedido
        val q = Assistant.answer("valide o app", context())
        if (q.onFill != null) {
            assertEquals("Qual app?", q.text)
            val cv = com.coffeelabs.monitor.brain.Convo(expect = com.coffeelabs.monitor.brain.Expect(null, System.currentTimeMillis(), fill = q.onFill))
            val r = Assistant.answer("instagram", context().copy(convo = cv))
            assertEquals("valide instagram", r.heard)
        }
    }

    @Test fun ganchoDaSaudacaoSegueQuandoVocePerguntaDeVolta() {
        // "Sei dizer quem e a que horas." → "quem são e que horas?" é o pedido do Wi-Fi, não o relógio
        val hook = "Opa! Hoje 2 aparelho(s) passaram pelo seu Wi-Fi. Sei dizer quem e a que horas."
        val now = System.currentTimeMillis()
        fun cv(said: List<String>) = context().copy(convo = com.coffeelabs.monitor.brain.Convo(com.coffeelabs.monitor.brain.Expect("quem entrou no wi-fi", now), recentReplies = said))
        val r = Assistant.answer("quem sao e que horas?", cv(listOf(hook)))
        fun wifi(x: Reply) = x.card?.title == "Histórico da rede" && x.card!!.rows.any { "TV da sala" in it.first }
        assertTrue(r.text, wifi(r))
        assertTrue(wifi(Assistant.answer("sim", cv(listOf(hook)))))
        // a saudação que oferece algo deixa o "sim" pronto
        val hi = Assistant.answer("oi", context())
        if ("Sei dizer" in hi.text || "na ponta da língua" in hi.text || "eu também sei contar" in hi.text) assertTrue(hi.text, hi.onYes != null)
    }

    /** 1.30.0: perguntas do Hélio — uma num "oi" calmo, botões que anotam, "não perguntar sobre isso" e "parar de perguntar". */
    @Test
    fun perguntasDoHelio() {
        val f = File.createTempFile("helio-perg", ".json").also { it.delete(); it.deleteOnExit() }
        val mem = HelioMemory.at(f)
        val c = context().copy(memory = mem, hour = 15)
        // com pouca conversa ele ainda não pergunta
        assertTrue(Assistant.answer("oi", c).actions.none { it.label == "Não perguntar sobre isso" })
        repeat(PerguntasSkill.MIN_CONVERSAS) { mem.bump("x") }
        val hi = Assistant.answer("oi", c)
        val skip = hi.actions.single { it.label == "Não perguntar sobre isso" }
        assertTrue(hi.text, "Posso te perguntar uma coisa?" in hi.text && "curtas ou detalhadas" in hi.text)
        // o botão anota a resposta
        val ok = Assistant.answer(hi.actions.first { it.label == "Curtas" }.query!!, c)
        assertTrue(ok.text, ok.text.startsWith("Anotado"))
        assertEquals("Curtas", mem.perfil()["estilo"])
        // na mesma janela de 12 h, o "oi" não pergunta de novo
        assertTrue(Assistant.answer("oi", c).actions.none { it.label == "Não perguntar sobre isso" })
        // "não perguntar sobre isso" fica guardado
        assertTrue(Assistant.answer(skip.query!!, c).text.startsWith("Combinado"))
        assertTrue("estilo" in mem.perguntasEstado().naoPerguntar)
        // o que ele sabe, e esquecer
        assertEquals("O que sei de você", Assistant.answer("o que você sabe de mim?", c).card?.title)
        assertTrue(Assistant.answer("esquecer minhas respostas", c).text.startsWith("Esqueci"))
        assertTrue(mem.perfil().isEmpty())
        // parar de perguntar cala; "pode me perguntar" volta
        Assistant.answer("parar de perguntar", c)
        assertTrue(PoliticaDePerguntasCalado(mem))
        val again = Assistant.answer("pode me perguntar", c)
        assertTrue(again.text, again.actions.any { it.label == "Não perguntar sobre isso" })
    }

    /** 1.30.0: a sua resposta escrita só é anotada depois do "Sim"; sem entender, ele pergunta de outro jeito. */
    @Test
    fun perguntasEntendeAResposta() {
        val f = File.createTempFile("helio-perg2", ".json").also { it.delete(); it.deleteOnExit() }
        val mem = HelioMemory.at(f)
        val c = context().copy(memory = mem, hour = 15)
        // sem modelo: propõe o que você escreveu e espera o Sim
        val r = Assistant.answer("resposta pergunta aparelhos: a TV e o notebook", c)
        assertTrue(r.text, r.text.startsWith("Entendi: a TV e o notebook. Certo?"))
        assertTrue(mem.perfil().isEmpty())
        assertEquals("Tudo bem, não anotei.", Assistant.answer(r.actions.first { it.label == "Não" }.query!!, c).text)
        assertTrue(mem.perfil().isEmpty())
        val sim = Assistant.answer(r.actions.first { it.label == "Sim" }.query!!, c)
        assertTrue(sim.text, sim.text.startsWith("Anotado"))
        assertEquals("a TV e o notebook", mem.perfil()["aparelhos"])
        assertEquals(r.actions.first { it.label == "Sim" }.query, r.onYes)
        // 1.36.0: resposta escrita fora das opções, sem modelo: o Hélio mostra o que você escreveu e só anota com o "sim"
        // (antes ele dizia que não entendeu; a conversa não mostra mais os botões das opções)
        val outra = Assistant.answer("resposta pergunta silencio: entre 23h e 6h30", c)
        assertTrue(outra.text, outra.text.startsWith("Entendi: entre 23h e 6h30. Certo?"))
        assertNull(mem.perfil()["silencio"])
        assertTrue(Assistant.answer(outra.onYes!!, c).text.startsWith("Anotado"))
        assertEquals("entre 23h e 6h30", mem.perfil()["silencio"])
        // com o Gemma: ele escolhe a opção, e você confirma
        val talk = TalkAccess(true, true, false, -1, 0L, true, "CPU", 900, null, true, false, { _, _, _ -> null }, {}, {}, {}, classify = { "Pode sempre" })
        val f2 = File.createTempFile("helio-perg3", ".json").also { it.delete(); it.deleteOnExit() }
        val c2 = context().copy(memory = HelioMemory.at(f2), hour = 15, talk = talk)
        val g = Assistant.answer("resposta pergunta silencio: tanto faz a hora", c2)
        assertTrue(g.text, g.text.startsWith("Entendi: Pode sempre. Certo?"))
        // dizer "não pergunte sobre isso" como resposta também vale
        assertTrue(Assistant.answer("resposta pergunta assuntos: não pergunte sobre isso", c2).text.startsWith("Combinado"))
        assertTrue("assuntos" in c2.memory.perguntasEstado().naoPerguntar)
    }

    /**
     * 1.76.0: "fones" respondendo "Quais aparelhos da casa você usa com mais frequência?" virava "Você quis dizer:
     * instalar ouvido do hélio, ou (ouvido com o vocabulário do Hélio)?". Agora a fala é a resposta.
     */
    @Test
    fun respostaDaPerguntaNaoViraPedido() {
        val f = File.createTempFile("helio-perg4", ".json").also { it.delete(); it.deleteOnExit() }
        val mem = HelioMemory.at(f)
        val now = System.currentTimeMillis()
        fun esperando(tema: String) = context().copy(
            memory = mem, hour = 15,
            convo = com.coffeelabs.monitor.brain.Convo(expect = com.coffeelabs.monitor.brain.Expect(null, now, fill = "resposta pergunta $tema: %s")),
        )
        // aparelhos: a fala é sempre a resposta (nome de aparelho não vira pedido)
        val fones = Assistant.answer("fones", esperando("aparelhos"))
        assertTrue(fones.text, fones.text.startsWith("Entendi: fones. Certo?"))
        assertTrue(Assistant.answer(fones.onYes!!, context().copy(memory = mem)).text.startsWith("Anotado"))
        assertEquals("fones", mem.perfil()["aparelhos"])
        // outras perguntas: um pedido entendido de verdade continua sendo o pedido
        assertEquals("O que sei de você", Assistant.answer("o que você sabe de mim?", esperando("silencio")).card?.title)
        // a dúvida entre dois comandos não conta como pedido entendido
        val duvida = PerguntasSkill.ask(com.coffeelabs.monitor.brain.perguntaDeAmbiguidade("instalar ouvido do helio", "ligar escuta"))
        assertTrue(duvida.guess)
        assertFalse(duvida.sure())
        assertFalse(Reply("✨ fones são ótimos").sure())
        assertTrue(Reply("Bateria em 80%.").sure())
        // linha do manual entre parênteses é descrição, não comando (não entra no "Você quis dizer")
        assertNull(com.coffeelabs.monitor.brain.Trechos.comando("No Hélio, \"(ouvido com o vocabulário do Hélio)\" (Voz › Ouvido): O microfone prefere…"))
        assertEquals("instalar ouvido do hélio", com.coffeelabs.monitor.brain.Trechos.comando("No Hélio, \"instalar ouvido do hélio\" (Voz › Ouvido): Baixa o ouvido."))
        // "não era isso" numa fala que respondia à pergunta: era a resposta (anota só com o "sim"; nada vira correção)
        val era = PerguntasSkill.eraResposta("resposta pergunta aparelhos: %s", "a TV", locked = false)!!
        assertTrue(era.text, "\"a TV\" era a resposta" in era.text)
        assertEquals("confirmar resposta aparelhos: a TV", era.onYes)
        assertTrue(Assistant.answer(era.onYes!!, context().copy(memory = mem)).text.startsWith("Anotado"))
        assertEquals("a TV", mem.perfil()["aparelhos"])
        assertNull(PerguntasSkill.eraResposta("resposta pergunta aparelhos: %s", "a TV", locked = true))
        assertNull(PerguntasSkill.eraResposta("resposta pergunta aparelhos: %s", "minha senha é 1234", locked = false))
        assertNull(PerguntasSkill.eraResposta("resposta pergunta inventada: %s", "a TV", locked = false))
    }

    private fun PoliticaDePerguntasCalado(m: HelioMemory) = com.coffeelabs.monitor.brain.PoliticaDePerguntas(m.perguntasEstado()).calado

    /** 1.28.1: "por dentro" depois do raio-X de um app instalado lê o código dele (e não vai para a conversa livre). */
    @Test
    fun porDentroDoAppInstalado() {
        val apps = listOf(fakeApp("Banco Bom", "com.banco.bom"))
        val asked = mutableListOf<String>()
        val x = com.coffeelabs.monitor.data.DexXray.judge(emptyList(), emptyList(), emptyList()).copy(
            dexFiles = 1, trackers = listOf("Firebase Analytics"),
        )
        val c = context().copy(apps = { apps }, inside = { pkg -> asked += pkg; x })
        // o raio-X do app oferece "Ver por dentro"
        val raio = Assistant.answer("o banco bom é seguro?", c)
        assertTrue(raio.actions.any { it.query == "por dentro do Banco Bom" })
        // "por dentro" logo depois: o mesmo app
        val r = Assistant.answer("por dentro", c.copy(subject = "Banco Bom"))
        assertEquals("Por dentro: Banco Bom", r.card?.title)
        assertTrue(r.text, r.text.startsWith("✓ Nada de golpe no código do Banco Bom"))
        assertEquals(listOf("com.banco.bom"), asked)
        assertEquals("Por dentro: Banco Bom", Assistant.answer("por dentro do banco bom", c).card?.title)
        // sem app no assunto, pergunta qual
        assertTrue(Assistant.answer("por dentro", c).text.startsWith("De qual app?"))
    }

    /** 1.31.0: "apis do X" lista os servidores escritos no app e cruza com o que o firewall barrou. */
    @Test
    fun apisDoApp() {
        val apps = listOf(fakeApp("Banco Bom", "com.banco.bom"))
        val m = com.coffeelabs.monitor.data.ApiMap.montar(
            listOf("https://api.banco.bom/v1/pix?token=segredo1" to "código", "https://api.telegram.org/bot1/sendMessage" to "código"),
            listOf(com.coffeelabs.monitor.data.ApiMap.Chamada("POST", "v1/pix", "com.banco.bom.Api")), true, "com.banco.bom",
        )
        val x = com.coffeelabs.monitor.data.DexXray.judge(emptyList(), emptyList(), emptyList()).copy(dexFiles = 1, apis = m)
        val c = context().copy(apps = { apps }, inside = { x }, fwTried = { listOf("api.banco.bom", "c2.estranho.xyz") })
        // o por dentro oferece "Ver as APIs"
        val dentro = Assistant.answer("por dentro do banco bom", c)
        val ver = dentro.actions.first { it.label == "Ver as APIs" }
        val r = Assistant.answer(ver.query!!, c)
        assertEquals("APIs: Banco Bom", r.card?.title)
        assertTrue(r.text, r.text.contains("Telegram/Discord") && r.text.contains("o Hélio só lista"))
        assertFalse(r.text + r.card!!.rows, "segredo1" in r.text + r.card!!.rows.toString())
        assertTrue(r.card!!.rows.any { it.first == "🔥 c2.estranho.xyz" && "NÃO está escrito" in it.second })
        assertTrue(r.card!!.rows.any { it.first == "POST /v1/pix" })
        assertEquals("APIs: Banco Bom", Assistant.answer("com quem o banco bom fala?", c).card?.title)
        // 1.31.1: "ver as apis" escrito logo depois do por dentro é do app, não a aba APIs do Hélio
        assertEquals("APIs: Banco Bom", Assistant.answer("ver as apis", c.copy(lastActions = dentro.actions)).card?.title)
        assertEquals("APIs: Banco Bom", Assistant.answer("e as apis dele?", c.copy(subject = "Banco Bom")).card?.title)
        assertTrue(Assistant.answer("apis dele", c).text.startsWith("De qual app?"))
        assertFalse(Assistant.answer("ver as apis", c).card?.title.orEmpty().startsWith("APIs:")) // sem app no assunto: aba do Hélio
        // "apis do hélio" continua sendo a aba APIs do Hélio; app que não existe em "com quem X fala" não é com ele
        assertFalse(Assistant.answer("apis do helio", c).card?.title.orEmpty().startsWith("APIs:"))
        assertTrue(Assistant.answer("apis do app inexistente", c).text.startsWith("Não achei"))
        // APK mandado em arquivo: usa o último raio-X
        val doc = com.coffeelabs.monitor.data.DexReport.Doc("Golpe Pix", "com.golpe.pix", "1.0", "arquivo APK", null, x)
        assertEquals("APIs: Golpe Pix", Assistant.answer("apis do Golpe Pix", c.copy(insideLast = { doc })).card?.title)
    }

    /** 1.32.0: "Validar no GitHub" confere os repositórios que o app usa e dá o link dos públicos. */
    @Test
    fun validarGithubDoApp() {
        val apps = listOf(fakeApp("Banco Bom", "com.banco.bom"))
        val m = com.coffeelabs.monitor.data.ApiMap.montar(listOf(
            "https://raw.githubusercontent.com/bancobom/config/main/app.json" to "código",
            "https://raw.githubusercontent.com/dono-sumiu/scripts/main/a.js" to "código",
        ), emptyList(), false, "com.banco.bom")
        val x = com.coffeelabs.monitor.data.DexXray.judge(emptyList(), emptyList(), emptyList()).copy(dexFiles = 1, apis = m)
        val asked = mutableListOf<String>()
        val look: (String, List<com.coffeelabs.monitor.data.GhRefs.Ref>) -> List<com.coffeelabs.monitor.data.GhRefs.Visto> = { pkg, refs ->
            asked += pkg
            refs.map { r -> com.coffeelabs.monitor.data.GhRefs.estado(r, if (r.owner == "bancobom") 200 else 404, false, r.nome, if (r.owner == "bancobom") null else 404) }
        }
        val c = context().copy(apps = { apps }, inside = { x }, ghLook = look)
        val apis = Assistant.answer("apis do banco bom", c)
        val validar = apis.actions.first { it.label == "Validar no GitHub" }
        assertTrue(apis.card!!.rows.any { it.first.startsWith("GitHub (2 repositórios)") })
        val r = Assistant.answer(validar.query!!, c)
        assertEquals("GitHub: Banco Bom", r.card?.title)
        assertEquals(listOf("com.banco.bom"), asked)
        assertEquals(Tone.BAD, r.card!!.tone)
        assertEquals("🚨 dono-sumiu/scripts", r.card!!.rows.first().first) // o grave primeiro
        assertTrue(r.text, r.text.contains("1 de onde o app baixa algo e é público") && r.text.contains("🚨 1"))
        assertEquals("https://github.com/bancobom/config", r.actions.first { it.kind == ChatAction.Kind.LINK }.url)
        // escrito logo depois do botão também vale; sem app, "validar no github" não é com ele
        assertEquals("GitHub: Banco Bom", Assistant.answer("validar no github", c.copy(lastActions = apis.actions)).card?.title)
        assertFalse(Assistant.answer("validar no github", c).card?.title.orEmpty().startsWith("GitHub: Banco"))
        // 1.32.1: só links de biblioteca (github.com) e um transferido com o dono antigo existindo: nada de risco
        val libs = com.coffeelabs.monitor.data.ApiMap.montar(listOf(
            "https://github.com/facebook/react-native/issues/1" to "código", "https://github.com/expo/expo" to "código",
        ), emptyList(), false, "com.banco.bom")
        val look2: (String, List<com.coffeelabs.monitor.data.GhRefs.Ref>) -> List<com.coffeelabs.monitor.data.GhRefs.Visto> = { _, refs ->
            refs.map { r -> if (r.owner == "facebook") com.coffeelabs.monitor.data.GhRefs.estado(r, 301, false, "react/react-native", 200) else com.coffeelabs.monitor.data.GhRefs.estado(r, 200, false, r.nome, null) }
        }
        val r2 = Assistant.answer("validar github do banco bom", c.copy(inside = { x.copy(apis = libs) }, ghLook = look2))
        assertEquals(Tone.GOOD, r2.card!!.tone)
        assertTrue(r2.text, r2.text.contains("1 de código aberto, só link de referência") && r2.text.contains("1 transferido") && r2.text.contains("Nada de risco"))
        assertEquals("ℹ️ facebook/react-native", r2.card!!.rows.first().first)
        assertTrue(r2.actions.any { it.url == "https://github.com/react/react-native" && it.label == "Abrir react/react-native" })
    }

    /** 1.26.0: cérebro em trechos — o roteador decide se o modelo recebe os trechos do manual e dos chats. */
    @Test
    fun cerebroEmTrechos() {
        val c = context()
        var lib: String? = "nada"
        val talk = TalkAccess(true, true, false, -1, 0L, true, "CPU", 900, null, true, false, { _, l, _ -> lib = l; "Ok." }, {}, {}, {})
        fun brain(score: Double) = SenseAccess(
            true, true, false, true, { 1 }, { 1 }, 1, null, false, { emptyList() }, { null }, {}, {}, {},
            { listOf("Você me ensinou no chat Casa: o flarp é a TV" to score) },
        )
        // muito parecido: caminho BUSCA, o trecho vai junto
        assertEquals("✨ Ok.", Assistant.answer("flarp gloob", c.copy(talk = talk, sense = brain(0.9))).text)
        assertTrue(lib.toString(), lib!!.startsWith("[helio]") && "o flarp é a TV" in lib!!)
        // pouco parecido e sem pergunta: conversa, sem trecho
        Assistant.answer("flarp gloob", c.copy(talk = talk, sense = brain(0.3)))
        assertNull(lib)
    }

    /** 1.25.0: raciocínio — contas passo a passo, conferidas, sem roubar outros pedidos. */
    @Test
    fun raciocinioDeContas() {
        val c = context()
        val r = Assistant.answer("Quanto é 3 + 4 * 2, considerando a ordem das operações?", c)
        assertTrue(r.text, r.text.startsWith("3 + 4 × 2 = 11"))
        assertTrue(r.card!!.rows.any { it.second == "4 × 2 = 8 ✅" })
        assertTrue(Assistant.answer("15% de 200", c).text.startsWith("0,15 × 200 = 30"))
        assertTrue(Assistant.answer("calcula 10 / (5 - 5)", c).text.startsWith("Não dá"))
        listOf("volume 60", "sorteia um número de 1 a 10", "quanto é o dólar hoje?", "tenho 2 + 2 chats").forEach { p ->
            assertTrue("\"$p\" caiu no raciocínio", Assistant.answer(p, c).card?.title != "Raciocínio")
        }
    }

    /** 1.22.0: repertório de conversa — o papo entra sem roubar pedido do celular. */
    @Test
    fun repertorioDeConversa() {
        val c = context()
        listOf(
            "cara ou coroa", "rola um dado", "sorteia um número de 1 a 10", "jokenpô", "escolhe entre pizza ou hambúrguer",
            "me ajuda a escolher entre praia ou campo", "me conta uma curiosidade", "alguma dica?", "outra dica", "conta uma história",
            "vamos conversar", "me anima", "tô feliz hoje", "to com fome", "que sono", "que calor", "tô com frio", "vou trabalhar",
            "tô dirigindo", "sextou", "o que você está fazendo?", "qual sua cor favorita?", "qual seu time?", "onde você mora?",
            "por que helio?", "qual o sentido da vida?",
        ).forEach { p ->
            val r = Assistant.answer(p, c)
            assertTrue("\"$p\" não teve resposta do repertório", !r.missed)
        }
        // escolher é jogo, não pedido de socorro
        assertTrue(Assistant.answer("me ajuda a escolher entre praia ou campo", c).text.let { "Praia" in it || "praia" in it || "campo" in it || "Campo" in it })
        // a dica muda a cada pedido
        assertTrue(Assistant.answer("me dá uma dica", c).actions.any { it.query == "outra dica" })
        // pedidos de sempre continuam com o dono deles
        assertTrue(Assistant.answer("toc toc", c).text == "Quem é?")
        assertTrue(Assistant.answer("me conta uma piada", c).actions.any { it.query == "outra piada" })
        assertTrue(Assistant.answer("me ajuda", c).text.isNotBlank())
        listOf("o celular está esquentando", "como está a bateria?", "que horas são?").forEach { p ->
            val r = Assistant.answer(p, c)
            assertTrue("\"$p\" caiu no repertório: ${r.text}", (Repertoire.tips + Repertoire.facts).none { it == r.text } && "🪙" !in r.text)
        }
    }

    private companion object {
        /** Acerto mínimo da régua (%). Sobe junto com o Hélio: nunca baixe para fazer o build passar. */
        const val REGUA_MIN = 63
    }

    @Test
    fun comandoOuConversaPeloModelo() {
        talkAsked.clear()
        val mark = com.coffeelabs.monitor.brain.TalkLogic.MARK
        val ready = context().copy(talk = talkReady())
        val chats = listOf("minha bateria social acabou hoje", "a pizza chegou fria")
        // conversa curta ou com palavra do celular: a regra antiga (5 palavras ou mais, sem palavra do celular) não pegava
        for (p in chats) {
            val r = Assistant.answer(p, ready)
            assertTrue("$p → ${r.text}", r.text.startsWith(mark))
            assertTrue(p, r.chat)
            assertNull(p, Assistant.topicFor(p, r))
        }
        // sem a conversa livre: não abre cartão do celular, não é "não entendi" e não oferece busca. Responde como conversa.
        for (p in chats) {
            val r = Assistant.answer(p, context())
            assertTrue("$p → ${r.text}", r.chat)
            assertFalse(p, r.missed)
            assertNull(p, r.card)
            assertTrue(p, r.actions.isEmpty() && r.offer.isEmpty())
            assertFalse(p, r.text.startsWith(mark))
        }
        // pedido continua pedido, com e sem a conversa livre
        for (c in listOf(ready, context())) for (p in listOf("como tá a bateria", "a bateria tá acabando muito rápido hoje", "o celular está esquentando muito")) {
            val r = Assistant.answer(p, c)
            assertFalse("$p → ${r.text}", r.chat)
            assertFalse(p, r.missed)
            assertFalse(p, r.text.startsWith(mark))
        }
        // pergunta do mundo não vira conversa
        assertFalse(Assistant.answer("receita de bolo de cenoura", context()).chat)
        // a ferramenta da conversa livre não recebe a "fala de conversa" como se fosse dado do celular
        assertFalse(Assistant.answer("a pizza chegou fria", context()).text.isBlank())
    }

    @Test
    fun comandoOuConversaMedidaECorrecao() {
        // sem o modelo do aparelho: explica, sem inventar número
        assertTrue(Assistant.answer("comando ou conversa", context()).text.contains("modelo treinado"))
        val marked = ArrayList<Pair<String, com.coffeelabs.monitor.brain.Act>>()
        val (model, status) = SpeechActSkill.build(emptyList(), emptyList())
        var accept = true
        val act = ActAccess(read = model::read, status = { status }, mark = { p, a -> marked += p to a; accept })
        val c = context(recent = listOf("a pizza chegou fria")).copy(act = act)
        Assistant.answer("comando ou conversa", c).let { r ->
            assertTrue(r.text, r.text.contains("${status.base.total} frases de prova"))
            assertFalse(r.missed)
        }
        assertTrue(Assistant.answer("comando ou conversa: como tá a bateria", c).text.contains("pedido"))
        assertTrue(Assistant.answer("comando ou conversa: minha bateria social acabou hoje", c).text.contains("certeza de que é conversa"))
        // "isso era conversa" marca a sua última frase; "era um pedido" marca como pedido
        Assistant.answer("isso era conversa", c).let { r -> assertTrue(r.text, r.text.contains("a pizza chegou fria") && r.text.contains("✓")) }
        assertEquals("a pizza chegou fria" to com.coffeelabs.monitor.brain.Act.CHAT, marked.last())
        Assistant.answer("era um pedido", c).let { r -> assertTrue(r.text, r.text.contains("a pizza chegou fria")) }
        assertEquals("a pizza chegou fria" to com.coffeelabs.monitor.brain.Act.COMMAND, marked.last())
        // não deu para guardar (frase perigosa ou dados de treino desligados): diz a verdade
        accept = false
        assertTrue(Assistant.answer("isso era conversa", c).text.startsWith("Não guardei"))
        // sem frase antes: não inventa
        assertTrue(Assistant.answer("isso era conversa", context().copy(act = act)).text.contains("Não achei"))
        // a correção não marca a si mesma nem outra correção
        marked.clear(); accept = true
        Assistant.answer("isso era conversa", context(recent = listOf("hoje foi puxado", "era um pedido")).copy(act = act))
        assertEquals("hoje foi puxado", marked.single().first)
    }
}
