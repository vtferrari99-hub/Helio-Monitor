package com.coffeelabs.monitor.assistant

import android.Manifest
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.Sample
import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.brain.Topic
import com.coffeelabs.monitor.optimize.OptReport
import com.coffeelabs.monitor.optimize.DrainStatus
import com.coffeelabs.monitor.data.CleanScan
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.LiveSnapshot
import com.coffeelabs.monitor.data.SecurityReport
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.Stores
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt
import com.coffeelabs.monitor.util.HOUR
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class Tone { NEUTRAL, GOOD, BAD }

data class ChatAction(
    val label: String,
    val kind: Kind,
    val tab: Int = 0,
    val fix: FixAction = FixAction.NONE,
    val pkg: String? = null,
    val danger: Boolean = false,
    /** Link (só https) para Kind.LINK. */
    val url: String? = null,
    /** Pergunta enviada ao Hélio (Kind.ASK) ou "on"/"off" (Kind.APPLOCK). */
    val query: String? = null,
) {
    enum class Kind { TAB, CLEANER, FIX, BATTERY_USAGE, CALLS_ROLE, CONTACTS, MEASURE, OPEN_APP, TRUST, DISTRUST, PANIC, ADMIN, LINK, ASK, APPLOCK, THEME, PICK_APK, INSTALL_APK, LOCATION, BLUETOOTH, RADAR, TOUCH, UPDATE, CAM_ADD, CAM_VIEW, PICK_DOC, OPEN_DOC, SHARE_DOC, SAVE_DOC_DRIVE, STORAGE, MEM_UNLOCK, GH_UNLOCK, FIREWALL, NFC, VOICE_PACK, TRAIN_EXPORT, DRIVE_CONNECT, BACKUP_PASS, BACKUP_RESTORE, BACKUP_WIPE, GOOGLE_LOGIN, GOOGLE_LOGOUT, FILES, GLASSES, XRAY_PDF, LINKS_ROLE }
}

/** [limit] > 0: mostra só as primeiras linhas, com "Ver todos" para expandir. */
/**
 * Cartão da resposta. [limit] > 0 = mostra só as primeiras linhas, com "Ver todos".
 * [stacked] = cada linha em dois andares (o nome em cima, o texto embaixo), para linhas longas como as do Manual.
 * Linha com texto longo já vira dois andares sozinha.
 */
data class ChatCard(
    val title: String,
    val rows: List<Pair<String, String>>,
    val tone: Tone = Tone.NEUTRAL,
    val limit: Int = 0,
    val stacked: Boolean = false,
    /** 1.46.0: resposta de sim ou não. Com ele, o cartão vira a view grande de SIM / NÃO (as [rows] ficam embaixo, se houver mais de uma). */
    val verdict: Verdict? = null,
    /** 1.57.0: folha de relatório (mesmas linhas do PDF) desenhada como papel dentro da conversa. Não vira arquivo. */
    val sheet: Sheet? = null,
    /** 1.79.0: quadro ao vivo (relê a cada segundo). [LIVE_CHARGE] = velocidade de carga com a energia correndo. */
    val live: String? = null,
) {
    companion object { const val LIVE_CHARGE = "carga" }
}

/** Folha de relatório dentro da conversa: [lines] com os estilos do PDF; [footer] no pé da folha. */
data class Sheet(val lines: List<com.coffeelabs.monitor.data.SiteReport.Line>, val footer: String)

/**
 * 1.46.0: a view de sim ou não. [question] = a pergunta curta ("Está privado?"); [yes] = true (SIM), false (NÃO) ou
 * null (não dá para saber); [subject] = do que é a resposta (o repositório, ou "Seu GitHub").
 */
data class Verdict(val question: String, val yes: Boolean?, val subject: String)

/** Gráfico que o Hélio desenha dentro da resposta. [labels] = início, meio e fim do eixo do tempo. */
data class ChatChart(
    val title: String,
    val values: List<Float>,
    val min: Float,
    val max: Float,
    val unit: String,
    val labels: List<String>,
    val limit: Float? = null,
    /** Aviso curto que aparece embaixo do gráfico só quando há algo fora do normal. */
    val alert: String? = null,
)

data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val card: ChatCard? = null,
    val actions: List<ChatAction> = emptyList(),
    val chart: ChatChart? = null,
    val cards: List<ChatCard> = emptyList(),
    /** 1.0.0: true = os botões aparecem (você pediu por eles: "sim", "a segunda", "manda o link"). Sem isso, só os de atualização. */
    val confirm: Boolean = false,
)

data class Reply(
    val text: String,
    val card: ChatCard? = null,
    val actions: List<ChatAction> = emptyList(),
    /** true = começar uma conversa nova (apagar as mensagens anteriores). */
    val clear: Boolean = false,
    val chart: ChatChart? = null,
    /** Pacote de um app para abrir logo depois da resposta ("abrir instagram"). */
    val launch: String? = null,
    /** Painel do Android para abrir na hora, por cima do Hélio (Wi-Fi, NFC, internet). */
    val autoFix: com.coffeelabs.monitor.data.FixAction? = null,
    /** Ação do Hélio Toque para pedir aprovação (digital/PIN) na hora. */
    val autoTouch: String? = null,
    /** Pedido de backup/Drive para o chat: a tela pede a sua digital antes ("savedoc" = salvar o arquivo conferido no Drive). */
    val autoBackup: String? = null,
    /** Câmera para abrir no pop-up ao vivo (id). */
    val camera: String? = null,
    /** Assunto desta resposta (ex.: "Bitcoin"), para a próxima pergunta continuar nele ("qual a projeção?"). */
    val subject: String? = null,
    /** Mais para mostrar deste assunto (fontes, links): o Hélio não oferece; aparece se você pedir ("outra fonte", "manda o link"). */
    val more: List<ChatAction> = emptyList(),
    /** Botões guardados: só aparecem se você responder "sim" à pergunta do Hélio. */
    val offer: List<ChatAction> = emptyList(),
    /** true = o Hélio não entendeu (não entra no banco de "mais usados"). */
    val missed: Boolean = false,
    /** true = entendeu, mas deu erro ao ler os dados (também fica fora dos "mais usados"). */
    val failed: Boolean = false,
    /** Trocar para este chat (id) depois da resposta. */
    val room: String? = null,
    /** O que o Hélio entendeu de fato (frase corrigida, sem erro de digitação ou sem a enrolação). O 👍 trava isso. */
    val heard: String? = null,
    /** Abrir a aba Notificações. */
    val notifs: Boolean = false,
    /** Abrir as Gavetas (cofre de arquivos do Storage). */
    val vault: Boolean = false,
    /** Abrir a aba APIs (chaves dos conectores de internet). */
    val apis: Boolean = false,
    /** Abre a aba Segundo plano ([bgPorts] = e já roda o teste de portas). */
    val bg: Boolean = false,
    val bgPorts: Boolean = false,
    /** Baixar este APK (endereço já confirmado por você) para análise. */
    val fetchApk: String? = null,
    /** Abrir a aba GitHub neste bloco ("resumo", "visitas", "downloads", "commits"). */
    val github: String? = null,
    /** Repositório para abrir na aba GitHub (null = o mais recente). */
    val githubRepo: String? = null,
    /** Palpites do cérebro para esta frase: o palpite que você tocar vira correção dela (aprende na hora). */
    val senseFrom: String? = null,
    /** O Hélio fez uma pergunta: o pedido que roda se você responder "sim" (fio da conversa). */
    val onYes: String? = null,
    /** Fala leve (risada, reação, conversa solta): pode ganhar um gancho com dado do celular. */
    val light: Boolean = false,
    /** Tipo do gancho que entrou nesta resposta (um por tipo por dia). */
    val hook: String? = null,
    /** Você disse "não" para um gancho deste tipo: ele fica quieto por 24 h. */
    val muteHook: String? = null,
    /** App citado no seu pedido ("e o tiktok também?", "libera ele" usam isto). */
    val entity: String? = null,
    /** Cartões a mais, um embaixo do outro (ex.: a ficha do "valide o app" em 4 blocos). */
    val cards: List<ChatCard> = emptyList(),
    /** Era conversa, não pedido (a conversa livre respondeu): não vira assunto, nem frase para a aula do Gemma Professor. */
    val chat: Boolean = false,
    /** O Hélio perguntou um detalhe ("Qual app?"): a próxima resposta curta completa este pedido (%s = a resposta). */
    val onFill: String? = null,
    /** 1.0.0: true = mostrar os botões desta resposta (você pediu por eles). Sem isso, a conversa só mostra os de atualização. */
    val confirm: Boolean = false,
    /** 1.68.0: abre as gavetas já nesta gaveta (ex.: Senhas). */
    val vaultDrawer: Long? = null,
    /** 1.76.0: o Hélio ficou em dúvida e perguntou ("Você quis dizer A, ou B?"): não é um pedido entendido. */
    val guess: Boolean = false,
)

/**
 * 1.76.0: o Hélio entendeu um pedido de verdade (não é "não entendi", palpite, dúvida entre dois comandos nem conversa
 * livre). Só assim uma fala logo depois de uma pergunta do Hélio vira pedido em vez de resposta.
 */
fun Reply.sure(): Boolean =
    !missed && !failed && !guess && !chat && senseFrom == null && !text.startsWith(com.coffeelabs.monitor.brain.TalkLogic.MARK)

/** O que o assistente pode consultar. As partes pesadas só rodam se a pergunta precisar delas. */
/** Mesmo contexto, sem os botões da última resposta (evita "sim" em cadeia). */
fun AssistantContext.withoutActions(): AssistantContext =
    if (lastActions.isEmpty() && recentQuestions.isEmpty() && offer.isEmpty() && more.isEmpty() && convo?.expect == null) this
    else copy(lastActions = emptyList(), recentQuestions = emptyList(), offer = emptyList(), more = emptyList(), convo = convo?.copy(expect = null))

data class AssistantContext(
    val live: LiveSnapshot?,
    val drainPerHour: Double?,
    val hasUsage: Boolean,
    val selfPackage: String,
    val apps: () -> List<AppEntry>,
    val report: () -> SecurityReport,
    val clean: CleanScan?,
    val tempAlert: Int,
    val setTempAlert: (Int) -> Unit,
    val optimize: () -> OptReport,
    val drainStatus: () -> DrainStatus,
    val charge: ChargeAccess,
    val calls: () -> CallsAccess,
    /** Memória do Hélio (ensinado, alertas seus, assuntos mais pedidos). */
    val memory: HelioMemory,
    /** Tema da base de conhecimento que a pergunta pede para explicar. */
    val knowledge: (String) -> Topic?,
    /** Amostras gravadas no período (bateria, temperatura, RAM, espaço). */
    val history: (Long, Long) -> List<Sample>,
    /** Internet por dia (rótulo do dia, bytes), do mais antigo para hoje. */
    val dataPerDay: (Int) -> List<Pair<String, Long>>,
    /** Assunto da pergunta anterior (para entender "e por segundo?"). */
    val lastTopic: String? = null,
    /** 1.44.0: o último cartão mostrado na conversa (a camada: "verifique", "está privado?" valem para ele). */
    val lastCard: ChatCard? = null,
    val github: GitHubAccess? = null,
    val weather: WeatherAccess? = null,
    val trust: TrustAccess? = null,
    /** O bloqueio de tela da trava já está ativado? */
    val panicReady: Boolean = false,
    /** Corte total da trava: também liga o modo avião (sem dados móveis, ligações e SMS). */
    val panicTotal: Boolean = false,
    val setPanicTotal: (Boolean) -> Unit = {},
    val system: (() -> com.coffeelabs.monitor.data.SystemInfo)? = null,
    val settings: SettingsAccess? = null,
    val device: com.coffeelabs.monitor.control.DeviceControl? = null,
    /** Varredura do Wi-Fi: (relatório, tem localização, aviso ligado, ligar/desligar aviso). */
    val wifi: (() -> com.coffeelabs.monitor.data.WifiCheck.Report)? = null,
    val wifiHasLocation: Boolean = false,
    val wifiWatchOn: Boolean = true,
    val setWifiWatch: (Boolean) -> Unit = {},
    val notify: NotifyAccess? = null,
    /** Hélio Toque (acessibilidade) está ligado? */
    val touchOn: Boolean = false,
    /** Versão instalada e procura de versão nova (GitHub). */
    val version: String = "",
    val updateCheck: (() -> Result<com.coffeelabs.monitor.github.SelfUpdate.Info?>)? = null,
    /** Versão vitrine: o Hélio não se atualiza sozinho; quem avisa e atualiza é o app CoffeeLabs. */
    val updatesViaStore: Boolean = false,
    /** Botões da última resposta do Hélio (para "sim"/"não"). */
    val lastActions: List<ChatAction> = emptyList(),
    /** Há um arquivo conferido que dá para salvar no Drive (não é de perigo): o "sim" da pergunta salva. */
    val docReady: Boolean = false,
    /** Como o Hélio te chama (1.36.0): o nome guardado e a espera da primeira resposta. */
    val name: NameSkill.Access? = null,
    /** O Hélio como guia do app (1.44.0): o que ele já reparou do seu jeito de usar e como guardar. */
    val guia: GuiaSkill.Access? = null,
    val downloads: DownloadAccess? = null,
    /** Portão de internet: conectores, modo offline e registro do que saiu. */
    val net: NetAccess? = null,
    /** Chats separados e a memória de cada um. */
    val rooms: RoomsAccess? = null,
    /** 1.58.0: o Hélio como "App de navegação" (porteiro dos links): situação e modo. */
    val links: (() -> LinksAccess)? = null,
    /** Estimativa de quais apps pesam na RAM. */
    val ramApps: RamAccess? = null,
    /** Correções que você ensinou ("não era isso"). */
    val fixes: FixAccess? = null,
    /** Quantas respostas desde que o assunto [lastTopic] foi falado (perguntas curtas só seguem o assunto se ele for recente). */
    val topicTurns: Int = 0,
    /** Dados de treino para o modelo no celular. */
    val train: TrainAccess? = null,
    /** Resposta falada. */
    val voice: VoiceAccess? = null,
    /** Aparelhos Bluetooth (validação e quem está conectado). */
    val bt: BtAccess? = null,
    /** Leitor NFC: lê a tag antes de o celular agir; grava tags de comando do Hélio. */
    val nfc: NfcAccess? = null,
    /** Raio-X de aparelho Bluetooth pareado: o que ele oferece e diz de si. */
    val xray: XrayAccess? = null,
    /** Firewall do celular (VPN local): internet por app e bloqueio geral. */
    val firewall: FirewallAccess? = null,
    /** 1.98.0: "quem usou a câmera?" (suspeitos do último uso com a tela apagada). */
    val camera: CameraAccess? = null,
    /** Storage: tudo o que o Hélio registra, num lugar só (chat Storage). */
    val store: StoreAccess? = null,
    /** Radar Bluetooth: o que está anunciando por perto e rastreadores. */
    val radar: RadarAccess? = null,
    /** 1.65.0: "perto de mim" (Bluetooth + Wi-Fi de 2,4 GHz), localizar andando e torres da operadora. */
    val near: NearAccess? = null,
    /** Guarda de rede e Bluetooth: o que o Hélio vigia sozinho, tentativas de conexão e rastreadores em segundo plano. */
    val sentry: SentryAccess? = null,
    /** Modo discreto: o que o celular mostra para fora, e desligar Bluetooth e NFC de uma vez. */
    val discreet: DiscreetAccess? = null,
    /** Baixar APK por link para análise. null = indisponível. */
    val apkFetch: ApkFetchAccess? = null,
    /** Pesquisa profunda (busca + leitura de várias páginas). null = indisponível. */
    val deep: DeepAccess? = null,
    /** Raio-X do núcleo (1.21.0): integridade do app, do aparelho e do chip. null = indisponível. */
    val core: CoreAccess? = null,
    /** Biblioteca das pesquisas e temas de estudo semanal. null = indisponível. */
    val study: StudyAccess? = null,
    /** Cérebro do Hélio (EmbeddingGemma no celular): entende pelo sentido o que as regras não pegam. null = indisponível. */
    val sense: SenseAccess? = null,
    /** Conversa livre (Gemma 4 E2B no celular): responde quando nada mais resolveu. null = indisponível. */
    val talk: TalkAccess? = null,
    /** Comando ou conversa? (1.105.0): o modelo deste aparelho, com as suas frases. null = vale o de fábrica (SpeechActSkill.factory). */
    val act: ActAccess? = null,
    /** Por que o Hélio está atento ou em alerta agora (pontos da última varredura). null = indisponível. */
    val why: WhyAccess? = null,
    /** Gemma Professor: aula em que o Gemma sugere o comando das frases não entendidas e você aprova. null = indisponível. */
    val professor: ProfessorAccess? = null,
    /** Resumos do que aconteceu (desde que você saiu, hoje, ontem, últimas horas). null = indisponível. */
    val recap: RecapAccess? = null,
    /** Chat Manual: os comandos e chats do Hélio. null = indisponível. */
    val manual: ManualAccess? = null,
    /** Rotina aprendida do celular (hora, tela, total de internet) e o que fugiu dela. null = indisponível. */
    val habit: HabitAccess? = null,
    /** Humor atual da esfera (risco, atenção, madrugada, calmo). null = não sei. */
    val mood: Persona.MoodNow? = null,
    /** Hora do dia para o jeito do Hélio (null = relógio do celular). Os testes fixam. */
    val hour: Int? = null,
    /** Apps de música: tocar por busca e botões de mídia. */
    val media: MediaAccess? = null,
    /** Mapa de portas dos apps instalados. */
    val ports: PortsAccess? = null,
    /** Monitor de arquivos, busca e apagar com quarentena. */
    val files: FilesAccess? = null,
    /** Backup cifrado das memórias no Google Drive. */
    val backup: BackupAccess? = null,
    /** Login do dono com a conta Google. */
    val login: LoginAccess? = null,
    /** Assunto da conversa nas últimas respostas (ex.: "Bitcoin"). */
    val subject: String? = null,
    /** Fontes/links do assunto atual, para quando você pedir. */
    val more: List<ChatAction> = emptyList(),
    /** Oferta pendente da última resposta ("quer consultar outra fonte?"). */
    val offer: List<ChatAction> = emptyList(),
    /** Cotações e Wikipédia (só para perguntas que não são do celular). */
    val web: WebAccess? = null,
    /** Status de segurança a cada 30 min: (ligado?, ligar/desligar, varrer agora → título e texto). */
    val status: StatusAccess? = null,
    /** Câmeras da casa (ao vivo no pop-up). */
    val cams: CamAccess? = null,
    /** Rede de casa: quem está no Wi-Fi, vigiar, apelidos, roteador. */
    val lan: LanAccess? = null,
    /** Seus últimos pedidos (mais recente por último), sem "feito"/"voltar"/"de novo". */
    val recentQuestions: List<String> = emptyList(),
    /** Manual do Kotlin guardado no celular (consulta sem internet). */
    val kotlinDocs: (() -> List<com.coffeelabs.monitor.brain.DocSection>)? = null,
    /** Fio da conversa deste chat: pergunta pendente do Hélio, app citado, últimas falas e ganchos. null = sem (Storm, testes). */
    val convo: com.coffeelabs.monitor.brain.Convo? = null,
    /** Últimas falas do Hélio neste chat (para piada e reação não se repetirem). */
    val said: List<String> = emptyList(),
    /** "valide o app X" e raio-X de rede. */
    val validate: ValidateAccess? = null,
    /** "testar conexão com o app X": o Hélio tenta se conectar às portas do app e dá a nota de segurança. */
    val conn: ConnAccess? = null,
    /** Óculos Ray-Ban Meta (0.99.0): foto para o Cofre, ler isso, ler QR, avisos no ouvido. null = indisponível. */
    val glasses: GlassesAccess? = null,
    /** Chat USBc (1.70.0): a trava USB, o que está plugado e os aparelhos da porta. null = indisponível. */
    val usb: UsbAccess? = null,
    /** Raio-X por dentro de um app instalado (1.28.1): lê o APK dele com o DexXray. null = indisponível. */
    val inside: ((String) -> com.coffeelabs.monitor.data.DexXray.Result?)? = null,
    /** O último Raio-X por dentro (app instalado ou APK mandado), para "apis do X" (1.31.0). */
    val insideLast: (() -> com.coffeelabs.monitor.data.DexReport.Doc?)? = null,
    /** Hosts que o app (pacote) tentou acessar e o firewall barrou (1.31.0). null = sem firewall. */
    val fwTried: ((String) -> List<String>)? = null,
    /** Confere repositórios do GitHub que um app usa (pacote, repositórios), só leitura e sem o token (1.32.0). */
    val ghLook: ((String, List<com.coffeelabs.monitor.data.GhRefs.Ref>) -> List<com.coffeelabs.monitor.data.GhRefs.Visto>)? = null,
)

/** Vigia dos arquivos recebidos (Downloads, documentos do WhatsApp/Telegram). scan → (nome, nível 0-2, texto). */
class DownloadAccess(val on: Boolean, val allowed: Boolean, val set: (Boolean) -> Unit, val scan: () -> List<Triple<String, Int, String>>, val summary: () -> String)

class StatusAccess(val on: Boolean, val set: (Boolean) -> Unit, val now: () -> Pair<String, String>)

/**
 * Hélio, o assistente local: entende pedidos de monitoramento e conversas simples
 * em português, sem internet e sem enviar nada para fora do aparelho.
 * Funciona por intenções (palavras-chave).
 */
object Assistant {

    const val NAME = "Hélio"

    val suggestions = listOf(
        "Resumo do celular",
        "Como está a bateria?",
        "Tem algo suspeito?",
        "Quem está no meu Wi-Fi?",
        "Minhas câmeras",
        "Sistema",
        "Modo trava",
        "Minhas proteções estão ok?",
        "Otimizar o celular",
        "Abra RAM",
        "Uso da RAM nas últimas 6 horas",
        "Temperatura de hoje",
        "Meus alertas",
        "Como está o clima?",
        "Vai chover amanhã?",
        "Monitorar meu GitHub",
        "Por que a bateria está acabando?",
        "Me avise em 80% na tomada",
        "Bloquear chamadas",
        "Quem foi bloqueado?",
        "Liberar espaço",
        "Quem usa o microfone?",
        "Me avise se passar de 42 °C",
        "O que você sabe fazer?",
        "Quem é você?",
    )

    /** Em que assunto a pergunta cai (vira sugestão quando você pergunta muito). */
    fun topicOf(question: String): String? {
        val q = Understand.clean(normalize(question))
        // palavra inteira: "rede" não vale dentro de "parede", "carga" não vale dentro de "descarga"
        fun has(vararg w: String) = w.any { Understand.startsWord(q, it) }
        return when {
            Persona.isJokeSetup(com.coffeelabs.monitor.brain.ChatBook.norm(question)) -> Persona.JOKE_TOPIC
            ValidateSkill.parse(question) != null -> ValidateSkill.TOPIC
            ConnSkill.target(question) != null -> ConnSkill.TOPIC
            CodeSkill.matches(q) -> CodeSkill.TOPIC
            QuoteSkill.matches(q) -> QuoteSkill.TOPIC
            CameraSkill.matches(q) -> CameraSkill.TOPIC
            // guarda e modo discreto valem como você escreveu (antes do radar: "radar em segundo plano" é da guarda)
            SentrySkill.ask(question) != null -> SentrySkill.TOPIC
            DiscreetSkill.ask(question) != null -> DiscreetSkill.TOPIC
            SenseSkill.matches(question) -> SenseSkill.TOPIC
            SpeechActSkill.isStatus(question) -> SpeechActSkill.TOPIC
            ConversaSkill.matches(question) -> ConversaSkill.TOPIC
            WhySkill.matches(question) -> WhySkill.TOPIC
            ProfessorSkill.matches(question) -> ProfessorSkill.TOPIC
            RecapSkill.matches(question) -> RecapSkill.TOPIC
            NearSkill.matches(question) -> NearSkill.TOPIC
            RadarSkill.isWifi(q) -> RadarSkill.TOPIC_WIFI
            RadarSkill.isAbout(q) -> RadarSkill.TOPIC
            NfcSkill.isAbout(q) -> NfcSkill.TOPIC
            GlassesSkill.isAbout(question) -> GlassesSkill.TOPIC
            Regex("\\braio[- ]?x\\b").containsMatchIn(q) && "bluetooth" in q -> XraySkill.TOPIC
            FirewallSkill.isAbout(q) -> FirewallSkill.TOPIC
            BtSkill.isAbout(q) -> BtSkill.TOPIC
            LanSkill.isTopic(q) -> LanSkill.TOPIC
            WifiSkill.matches(q) -> WifiSkill.TOPIC
            WeatherSkill.matches(q) -> WeatherSkill.TOPIC
            Regex("\\bram\\b").containsMatchIn(q) -> "Abra RAM"
            has("temperatura", "quente", "calor") -> "Temperatura de hoje"
            GitHubSkill.matches(q) -> GitHubSkill.TOPIC
            DischargeSkill.matches(q) -> "Velocidade de descarga"
            has("bateria", "carga") -> "Como está a bateria?"
            has("memoria", "espaco", "armazen") -> "Abra memória"
            has("suspeit", "seguran", "varredura", "permiss") -> "Tem algo suspeito?"
            has("otimiz", "lento") -> "Otimizar o celular"
            has("bloque", "ligac", "chamad") -> "Quem foi bloqueado?"
            has("internet", "dados", "rede") -> "Abra internet"
            has("alerta", "avis") -> "Meus alertas"
            else -> null
        }
    }

    /** Sugestões: primeiro o que você mais pergunta, depois as fixas. */
    fun suggestionsFor(mem: HelioMemory): List<String> = (mem.topUses(4) + suggestions).distinct()

    /**
     * O que entra no banco de "mais usados": o assunto (se tiver) ou a sua frase, só se o Hélio entendeu.
     * Nunca guarda números (telefones), tokens, ensinamentos, "sim/não/feito/voltar" nem continuações ("e amanhã?").
     */
    fun useLabel(question: String, r: Reply): String? {
        if (r.missed || r.failed || r.clear) return null
        val q = Understand.clean(normalize(question))
        if (TalkSkill.isMeta(q)) return null
        // links e mensagens coladas nunca vão para o banco de "mais usados"
        if (question.length > 60 || com.coffeelabs.monitor.data.SafeCheck.urls(question).isNotEmpty()) return null
        topicOf(question)?.let { return it }
        val words = q.split(' ').filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 6 || q.startsWith("e ") || question.any { it.isDigit() } || '•' in question) return null
        if (listOf("aprend", "lembr", "esquec", "token", "senha", "meu github e", "minha cidade").any { it in q }) return null
        return question.trim().trimEnd('.', '!').replaceFirstChar { it.uppercase() }.take(40)
    }

    /** "O que eu mais uso?" */
    fun myUses(mem: HelioMemory): Reply {
        val top = mem.usesWithCount(5)
        if (top.isEmpty()) return Reply("Ainda estou aprendendo o que você mais usa. Conforme você me pede as coisas, eu guardo seus favoritos.")
        return Reply(
            "O que você mais me pede:",
            ChatCard("Seus mais usados", top.map { (label, n) -> label to "${n}x" }, Tone.NEUTRAL),
            top.take(3).map { (label, _) -> ChatAction(label, ChatAction.Kind.ASK, query = label) },
        )
    }

    /** Vitrine: "busque atualizações" aponta para o app CoffeeLabs (o Hélio não baixa nada sozinho). */
    private fun storeUpdateReply(c: AssistantContext): Reply {
        val store = runCatching { c.apps() }.getOrDefault(emptyList()).firstOrNull { normalize(it.label).replace(" ", "") == "coffeelabs" }
        val v = if (c.version.isNotBlank()) " Você está na versão ${c.version}." else ""
        return if (store != null) Reply(
            "As atualizações do Hélio chegam pelo CoffeeLabs: quando sai versão nova, ele te avisa e você atualiza por lá.$v",
            null, listOf(ChatAction("Abrir CoffeeLabs", ChatAction.Kind.OPEN_APP, pkg = store.packageName)),
        ) else Reply("As atualizações do Hélio chegam pelo app CoffeeLabs, que avisa quando sai versão nova. Não achei o CoffeeLabs neste celular: instale-o para receber as próximas versões.$v")
    }

    private fun isUpdate(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        // "busque atualizações", "tem atualização?", "verifica se tem versão nova", "atualiza o hélio"
        if (has("github", "repositorio", "commit", "grafico")) return false
        if (has("atualizac", "versao nova", "nova versao", "ultima versao", "update")) return true
        if (has("atualiz") && has("helio", "app", "aplicativo", "voce", "se atualiza", "atualize-se", "atualiza-se")) return true
        return has("atualizacao do helio", "atualizar o helio", "atualiza o helio", "atualize o helio", "procurar atualizacao", "procura atualizacao",
            "versao nova", "nova versao", "qual a versao", "qual versao", "sua versao", "versao do helio", "tem atualizacao", "buscar atualizacao")
    }

    /** "Procurar atualização" / "qual a versão?": confere o GitHub e oferece atualizar. */
    private fun updateReply(q: String, c: AssistantContext): Reply {
        val r = c.updateCheck!!.invoke()
        val err = r.exceptionOrNull()
        val info = r.getOrNull()
        return when {
            err != null -> Reply("Estou na versão ${c.version}. Não consegui procurar versão nova: ${com.coffeelabs.monitor.web.NetGate.explain(err)}.")
            info == null -> Reply("Você já está na última versão de teste (${c.version}). ✓")
            else -> Reply(
                "Tem versão nova de teste: ${info.name} (você está na ${c.version}).${if (info.notes.isNotBlank()) " Novidade: ${info.notes.trim().trimEnd('.')}." else ""} Quer atualizar? Eu baixo, confiro a assinatura e o código do arquivo e peço sua digital. Se o Bloqueador automático estiver ligado, desligue antes pelo botão (eu te lembro de religar depois).",
                null,
                listOf(
                    ChatAction("Atualizar", ChatAction.Kind.UPDATE),
                    ChatAction("Desligar Bloqueador", ChatAction.Kind.TOUCH, query = "AUTO_BLOCKER_OFF"),
                ),
            )
        }
    }

    /** Não entendeu: oferece as 2 opções mais parecidas com o que você escreveu. */
    private fun notUnderstood(q: String, c: AssistantContext): Reply {
        // "abrir instagran": apps com nome parecido
        OpenAppSkill.target(q)?.let { t ->
            val near = Understand.nearApps(t, runCatching { c.apps() }.getOrDefault(emptyList()))
            if (near.isNotEmpty()) return Reply(
                "Não achei um app chamado \"$t\". Você quis dizer:",
                null,
                near.map { ChatAction("Abrir ${it.label}", ChatAction.Kind.OPEN_APP, pkg = it.packageName) },
                missed = true,
            )
        }
        val options = Understand.didYouMean(q, c.memory.topUses(3))
        if (options.isEmpty()) return Reply(
            "Não entendi essa. 🤔 Tente com outras palavras. Se quiser, me ensine: \"aprenda que X é Y\".",
            missed = true,
        )
        return Reply(
            "Não entendi direito. 🤔 Você quis dizer:",
            null,
            options.map { (label, _) -> ChatAction(label, ChatAction.Kind.ASK, query = label) },
            missed = true,
        )
    }

    /**
     * Resposta a um "oi": nunca repete a saudação. Devolve o cumprimento e solta um gancho
     * (um dado de verdade ou um convite indireto) para a conversa continuar.
     */
    /** Resposta às gírias: leve, com a personalidade do Hélio. Alerta de verdade continua sério. */
    private fun slangReply(k: SlangSkill.Kind, q: String, c: AssistantContext): Reply {
        val said = SlangSkill.reply(k, c.memory.interactions)
        return when (k) {
            SlangSkill.Kind.HI -> PerguntasSkill.withQuestion(greetBack(q, c, said), c)
            SlangSkill.Kind.HOW -> howAreYou(c, said)
            SlangSkill.Kind.THANKS -> thanks(c, said)
            else -> Reply(said)
        }
    }

    private fun greetBack(q: String, c: AssistantContext, casual: String? = null): Reply {
        // 1.36.0: a saudação leva o seu nome ("Oi, Ana!"), se você já disse como quer ser chamado
        val name = c.name?.name
        val hi = Persona.greetWith(when {
            casual != null -> casual
            "bom dia" in q -> "Bom dia!"
            "boa tarde" in q -> "Boa tarde!"
            "boa noite" in q -> "Boa noite!"
            else -> listOf("Olá!", "Oi!", "Opa!", "E aí!")[c.memory.interactions % 4]
        }, name)
        val hour = hourOf(c)
        val calm = c.mood == null || c.mood.mood == Persona.Mood.CALM || c.mood.mood == Persona.Mood.SLEEP
        // madrugada e tudo calmo: um toque de cuidado
        if (Persona.lateNight(hour) && calm) return Reply(Persona.lateNightHello())
        // de manhã: o resumo da noite, só com o que eu sei de verdade
        if (Persona.morning(hour) && calm && casual == null && ("bom dia" in q || !Regex("boa (tarde|noite)").containsMatchIn(q))) {
            val since = System.currentTimeMillis() - 10 * 3600_000L
            val newOnWifi = c.lan?.takeIf { runCatching { it.watching() }.getOrDefault(false) }?.let { l -> runCatching { l.history() }.getOrNull()?.count { it.joined && it.isNew && it.time >= since } }
            val b = c.live?.battery
            return Reply("${Persona.greetWith("Bom dia!", name)} ${Persona.nightReport(newOnWifi, b?.level, b?.charging == true)}")
        }
        // cada gancho leva o pedido que ele oferece: "sim" (ou "quem são?") faz o que o Hélio prometeu
        val hooks = mutableListOf<Pair<String, String?>>()
        val status = "como está o celular"
        // ganchos com dados de verdade
        c.live?.battery?.let { b -> hooks += "${Persona.battery(b.level, b.charging)} Do resto do celular eu também sei contar." to status }
        runCatching { c.lan?.history?.invoke() }.getOrNull().orEmpty().count { it.joined && System.currentTimeMillis() - it.time < 24 * 3600_000L }.takeIf { it > 0 }?.let {
            hooks += "Hoje $it aparelho(s) passaram pelo seu Wi-Fi. Sei dizer quem e a que horas." to "quem entrou no wi-fi"
        }
        runCatching { c.cams?.list()?.size }.getOrNull()?.takeIf { it > 0 }?.let { hooks += "As câmeras estão no ar. Uma espiada está a um pedido de distância." to "mostrar câmeras" }
        c.memory.topUses(1).firstOrNull()?.let { hooks += "Você costuma me pedir \"$it\". Hoje pode ser outra coisa." to it }
        // convites indiretos
        hooks += listOf(
            "Estava conferindo o celular agora mesmo. Sei dizer como ele está." to status,
            "Dia calmo do meu lado. E por aí, o que anda acontecendo?" to null,
            "Que bom te ver. Estou com o resumo do celular na ponta da língua." to status,
            "Pode falar. Hoje estou afiado para pergunta difícil." to null,
            "Estava de vigia. Aposto que você veio com alguma missão para mim." to null,
        )
        val (line, ask) = hooks[c.memory.interactions % hooks.size]
        return Reply("$hi $line", onYes = ask)
    }

    /** Saudação simples: você já sabe usar; sem dicas nem botões. */
    fun greeting(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY), name: String? = null): Reply = Reply(Persona.opening(hour, name))

    private fun hourOf(c: AssistantContext) = c.hour ?: Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    fun normalize(s: String): String = com.coffeelabs.monitor.util.HelioText.plain(s)

    /** Nomes que não podem ser "corrigidos": apps instalados e repositórios do GitHub. */
    private fun keepWords(c: AssistantContext): Set<String> {
        // a mesma mensagem passa por aqui várias vezes (frase inteira, sem a educação, cada parte de um pedido duplo):
        // a lista de apps é a mesma enquanto o contexto for o mesmo
        synchronized(keepMemo) { keepMemo[c.apps]?.let { return it } }
        val out = buildSet {
            runCatching { c.apps() }.getOrDefault(emptyList()).forEach { a -> normalize(a.label).split(' ').forEach { add(it) } }
            c.github?.repoNames?.forEach { r -> normalize(r).split(Regex("[^a-z0-9]+")).forEach { add(it) }; add(normalize(r)) }
        }
        synchronized(keepMemo) { keepMemo[c.apps] = out }
        return out
    }

    /** Nomes protegidos por contexto (a chave é a lista de apps dele: some sozinha quando a mensagem acaba). */
    private val keepMemo = java.util.WeakHashMap<Any, Set<String>>()

    private val actionVerbs = setOf(
        "liga", "ligar", "ligue", "desliga", "desligar", "desligue", "mostra", "mostrar", "mostre", "abre", "abrir", "abra", "checa", "checar", "cheque",
        "verifica", "verificar", "verifique", "procura", "procurar", "procure", "ve", "ver", "veja", "ativa", "ativar", "desativa", "desativar",
        "aumenta", "aumentar", "diminui", "diminuir", "abaixa", "otimiza", "otimizar", "limpa", "limpar", "faz", "faca", "vigia", "vigiar",
    )

    /** Dois pedidos numa frase ("liga o bluetooth e mostra a câmera da garagem"): faz os dois, em ordem. */
    private fun compound(question: String, c: AssistantContext): Reply? {
        val parts = question.trim().trimEnd('.', '!', '?')
            .split(Regex("\\s+e\\s+depois\\s+|\\s+e\\s+tamb[eé]m\\s+|\\s*;\\s*|\\s+depois\\s+|\\s+e\\s+", RegexOption.IGNORE_CASE))
            .map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size !in 2..3) return null
        // só quando cada parte é um pedido de ação (começa com verbo), para não quebrar "microfone e câmera"
        if (!parts.all { normalize(it).split(' ').firstOrNull() in actionVerbs }) return null
        val rs = parts.map { answerOne(it, c.withoutActions()) }
        if (rs.any { it.missed || it.clear }) return null
        return Reply(
            text = rs.joinToString("\n\n") { it.text },
            card = rs.firstNotNullOfOrNull { it.card },
            actions = rs.flatMap { it.actions }.distinctBy { it.label }.take(6),
            chart = rs.firstNotNullOfOrNull { it.chart },
            launch = rs.firstNotNullOfOrNull { it.launch },
            autoFix = rs.firstNotNullOfOrNull { it.autoFix },
            autoTouch = rs.firstNotNullOfOrNull { it.autoTouch },
            camera = rs.firstNotNullOfOrNull { it.camera },
            offer = rs.flatMap { it.offer }.distinctBy { it.label }.take(5),
            more = rs.flatMap { it.more }.distinctBy { it.label }.take(5),
            subject = rs.firstNotNullOfOrNull { it.subject },
        )
    }

    /**
     * Entende o pedido. Além do caminho normal: dois pedidos numa frase, e — se não entendeu —
     * tenta de novo sem as palavras de educação/enrolação ("hélio, você poderia me mostrar…").
     */
    /**
     * Resposta do Hélio. Rede de proteção: se qualquer parte falhar por um erro inesperado,
     * a conversa recebe um aviso em vez de o app fechar.
     */
    fun answer(question: String, c: AssistantContext): Reply = try {
        if (c.convo == null) answerInner(question, c) else converse(question, c, c.convo)
    } catch (e: Exception) {
        report("resposta", e)
        Reply(FAIL_TEXT, failed = true)
    }

    // ---------- diário de erros ----------

    /**
     * Quem fica sabendo quando uma parte do Hélio quebra. Padrão: uma linha no Storage (cifrado, só no celular) e no log
     * do Android, no máximo uma vez a cada 10 minutos por parte. Antes o erro sumia calado e parecia "não entendi".
     * Os testes trocam por uma lista.
     */
    @Volatile var onError: (where: String, e: Throwable) -> Unit = { where, e -> diary(where, e) }

    private val lastReport = HashMap<String, Long>()

    /** Anota o erro de [where] (nunca quebra a conversa). */
    fun report(where: String, e: Throwable) {
        runCatching { onError(where, e) }
    }

    private fun diary(where: String, e: Throwable) {
        val now = System.currentTimeMillis()
        synchronized(lastReport) {
            if (now - (lastReport[where] ?: 0L) < 10 * 60_000L) return
            lastReport[where] = now
        }
        val kind = e.javaClass.simpleName.ifBlank { "Erro" }
        runCatching {
            com.coffeelabs.monitor.store.HelioStore.record(
                com.coffeelabs.monitor.store.StoreLogic.SISTEMA, com.coffeelabs.monitor.store.StoreLogic.KIND_ERROR, 1,
                "Uma parte do Hélio falhou: $where",
                // sem a sua frase: só o tipo do erro e a mensagem dele, sem números longos nem chaves
                mapOf("parte" to where, "erro" to kind, "detalhe" to com.coffeelabs.monitor.brain.TalkLogic.scrub(e.message.orEmpty()).take(120)),
            )
        }
        runCatching { android.util.Log.w("Hélio", "falha em $where: $kind") }
    }

    // ---------- fio da conversa (sem modelo): pergunta pendente, app citado, sem repetir, ganchos ----------

    private fun converse(question: String, c: AssistantContext, cv: com.coffeelabs.monitor.brain.Convo): Reply {
        val tl = com.coffeelabs.monitor.brain.ThreadLogic
        val now = System.currentTimeMillis()
        val seed = c.memory.interactions
        val inner = c.copy(convo = null, said = cv.recentReplies)
        // 1) o Hélio tinha perguntado algo ("Quer outra?"): "sim" faz, "não" encerra. A aula do Professor tem o "sim" dela.
        val inClass = c.professor != null && runCatching { ProfessorSkill.inClass(question, c.professor) }.getOrDefault(false)
        val e = tl.live(cv.expect, now)
        // o Hélio perguntou um detalhe ("Qual app?"): a resposta curta completa o pedido
        // 1.36.0: o Hélio fez uma pergunta para te conhecer: a sua fala vira a resposta, a não ser que seja um pedido
        // que ele reconhece ("bateria" logo depois da pergunta continua sendo o pedido da bateria)
        // 1.76.0: só um pedido entendido de verdade passa na frente. Palpite, dúvida ("Você quis dizer…?") e conversa
        // livre não contam: "fones" respondendo "quais aparelhos você usa?" virava "instalar ouvido do hélio".
        // E nas perguntas em que a resposta é nome de coisa ("aparelhos": TV, câmera, fone), a resposta vem primeiro.
        if (e?.fill?.startsWith(Grasp.ANSWER_PREFIX) == true && Grasp.fill(e.fill, question) != null &&
            !PerguntasSkill.respostaPrimeiro(e.fill)
        ) {
            val direct = answerInner(question, inner)
            if (direct.sure()) return polish(direct, question, c, cv, allowHook = true)
        }
        e?.fill?.let { f -> Grasp.fill(f, question) }?.let { full ->
            val r = answerInner(full, inner)
            if (!r.missed) return polish(r.copy(heard = r.heard ?: full), full, c, cv, allowHook = false)
        }
        if (e != null && !inClass) {
            val said = tl.classify(question)
            val then = e.yes
            if (said == com.coffeelabs.monitor.brain.ThreadLogic.Answer.YES && then != null) return polish(answer(then, inner.withoutActions()), then, c, cv, allowHook = false)
            if (said == com.coffeelabs.monitor.brain.ThreadLogic.Answer.NO) return Reply(tl.noLine(seed, cv.recentReplies), muteHook = e.hook)
            // "quem são e que horas?" logo depois de "Sei dizer quem e a que horas": é o mesmo pedido, não o relógio
            if (said == null && then != null && tl.echoes(question, cv.recentReplies.lastOrNull())) return polish(answer(then, inner.withoutActions()), then, c, cv, allowHook = false)
        }
        // 2) frase que depende do app de que se falava ("e o tiktok também?", "libera ele")
        val labels by lazy { runCatching { c.apps() }.getOrDefault(emptyList()).map { it.label } }
        if (tl.liveFocus(cv.focus, now) != null) tl.rewrite(question, cv.focus, labels, now)?.let { full ->
            val r = answerInner(full, inner)
            if (!r.missed) return polish(r.copy(heard = r.heard ?: full), full, c, cv, allowHook = false)
        }
        // 3) o caminho de sempre
        val r = answerInner(question, inner)
        return polish(r, question, c, cv, allowHook = true)
    }

    /** Acabamento: guarda o app citado, troca fala repetida e, se couber, emenda um gancho com dado de verdade. */
    private fun polish(r: Reply, asked: String, c: AssistantContext, cv: com.coffeelabs.monitor.brain.Convo, allowHook: Boolean): Reply {
        val tl = com.coffeelabs.monitor.brain.ThreadLogic
        val seed = c.memory.interactions
        var out = r
        if (!r.missed && !r.failed && out.entity == null) {
            val labels = runCatching { c.apps() }.getOrDefault(emptyList()).map { it.label }
            tl.findApp(asked, labels)?.let { out = out.copy(entity = it) }
        }
        tl.vary(out.text, cv.recentReplies, seed).let { if (it != out.text) out = out.copy(text = it, onYes = if (out.onYes == "outra piada") Persona.followYes(it) else out.onYes) }
        if (allowHook && out.light && out.actions.isEmpty() && out.offer.isEmpty() && out.onYes == null && out.room == null) {
            val alert = c.mood?.mood == Persona.Mood.ALERT
            if (!alert && !cv.quiet && cv.sinceHook >= com.coffeelabs.monitor.brain.ThreadLogic.HOOK_EVERY) {
                tl.pickHook(hookFacts(c), cv, alert)?.let { h -> out = out.copy(text = tl.withHook(out.text, h, seed), onYes = h.ask, hook = h.kind) }
            }
        }
        return out
    }

    /** Dados de verdade que podem virar gancho. Segurança vale mais que estado do celular. */
    private fun hookFacts(c: AssistantContext): List<com.coffeelabs.monitor.brain.HookFact> {
        val day = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val out = mutableListOf<com.coffeelabs.monitor.brain.HookFact>()
        c.firewall?.let { fw ->
            runCatching { fw.log().filter { it.time >= day }.sumOf { it.count } }.getOrNull()?.takeIf { it > 0 }?.let { n ->
                out += com.coffeelabs.monitor.brain.HookFact("firewall", "o firewall barrou $n tentativa(s) hoje. Quer ver?", "o que o firewall bloqueou", 4)
            }
        }
        c.sentry?.let { s ->
            runCatching { s.attempts().count { it.at >= day } }.getOrNull()?.takeIf { it > 0 }?.let { n ->
                out += com.coffeelabs.monitor.brain.HookFact("bluetooth", "teve $n tentativa(s) de conexão Bluetooth hoje. Quer ver?", "tentativas de conexão", 3)
            }
        }
        c.lan?.let { l ->
            runCatching { l.history().count { it.joined && it.isNew && it.time >= day } }.getOrNull()?.takeIf { it > 0 }?.let { n ->
                out += com.coffeelabs.monitor.brain.HookFact("wifi", "$n aparelho(s) novo(s) passaram pelo seu Wi-Fi hoje. Quer ver quem?", "quem está no meu wi-fi", 2)
            }
        }
        c.live?.battery?.takeIf { it.level <= 30 && !it.charging }?.let { b ->
            out += com.coffeelabs.monitor.brain.HookFact("bateria", "a bateria está em ${b.level}%. Quer ver quem está gastando?", "quem está gastando bateria?", 1)
        }
        return out
    }

    /** "notificações", "abrir notificações", "ver minhas notificações recentes", "aba de notificações". */
    /** "gavetas", "abrir gavetas", "minhas gavetas", "cofre de arquivos", "abrir o cofre", "arquivos guardados". */
    private val VAULT_RX = Regex("^(?:(?:abrir|abre|abra|ver|mostrar|mostra)\\s+)?(?:(?:as|minhas|o|meu|os|meus)\\s+)?(?:gavetas?|cofre(?:\\s+de\\s+arquivos)?|arquivos\\s+guardados|repositorio(?:\\s+de\\s+arquivos)?)$")
    /** 1.68.0: repositório de senhas nas Gavetas. A senha nunca é escrita na conversa: a frase só abre a gaveta Senhas. */
    internal val SENHAS_RX = Regex("^(?:(?:abrir|abre|abra|ver|mostrar|mostra)\\s+)?(?:(?:as|minhas|o|meu|os|meus|a)\\s+)?(?:senhas|repositorio de senhas|cofre de senhas|gerenciador de senhas|gaveta (?:de |das )?senhas)$|^(?:(?:quero|preciso de)\\s+)?(?:nova|gerar|gera|gere|criar|cria|crie|sortear|sorteia)\\s+(?:uma\\s+)?(?:nova\\s+)?senha(?:\\s+(?:forte|segura|aleatoria))?$")
    /** 1.73.0: senha no alfabeto dos endereços de Bitcoin (Base58). Também só abre a gaveta Senhas. */
    internal val BASE58_PW_RX = Regex("^(?:(?:quero|preciso de)\\s+)?(?:(?:nova|gerar|gera|gere|criar|cria|crie|sortear|sorteia)\\s+)?(?:uma\\s+)?(?:nova\\s+)?senha\\s+(?:(?:em|no|na)\\s+)?(?:base ?58|(?:(?:estilo|padrao|formato|jeito)\\s+(?:do\\s+|de\\s+)?)?(?:bitcoin|btc|endereco (?:de |do )?bitcoin))$")
    internal val WIFI_PW_RX = Regex("^(?:(?:quero|preciso)\\s+)?(?:trocar|troca|troque|mudar|muda|mude|alterar|altera|altere)\\s+(?:a\\s+)?senha\\s+do\\s+(?:wi ?-?fi|wifi)(?:\\s+de casa)?$")
    internal val KEYS_RX = Regex("^(?:(?:ativar|ativa|ative|ligar|liga|usar|usa|como uso|como usar)\\s+)?(?:o\\s+)?teclado (?:do h[eé]lio|de senhas?|das senhas)$")

    private val NOTIFS_RX = Regex("^(?:(?:abrir|abre|abra|ver|veja|mostrar|mostra|mostre|quais(?: sao)?)\\s+)?(?:(?:a\\s+)?aba\\s+(?:de\\s+|das\\s+)?)?(?:as\\s+|minhas\\s+|as minhas\\s+)?notificac(?:ao|oes)(?:\\s+recentes)?$")

    const val FAIL_TEXT = "Tive um problema para responder isso agora. Tente de novo em alguns segundos."

    /** As formas da sua frase, calculadas uma vez por mensagem (antes cada etapa normalizava de novo). */
    private class Said(val raw: String) {
        /** Sem acento e sem pontuação, como você escreveu (nomes e frases intactos). */
        val norm by lazy { com.coffeelabs.monitor.brain.ChatBook.norm(raw) }
        /** Passada pelo corretor de digitação. */
        val clean by lazy { Understand.clean(normalize(raw)) }
    }

    /**
     * Uma etapa do roteador. [guarded] = se ela quebrar, a conversa segue para a próxima etapa (o erro vai para o diário);
     * senão o erro sobe e a resposta é o aviso de problema (como antes).
     */
    private class Route(val name: String, val guarded: Boolean, val run: (Said, AssistantContext) -> Reply?)

    private fun route(name: String, guarded: Boolean = false, run: (Said, AssistantContext) -> Reply?) = Route(name, guarded, run)

    /**
     * O roteador do Hélio, em ordem: as habilidades que precisam ver a frase como você escreveu (antes do corretor de
     * digitação e antes de a frase ser dividida no " e "). A primeira que responder vence. Cada etapa tem nome, que vai
     * para o diário de erros quando ela quebra.
     */
    private val routes: List<Route> = listOf(
        // como te chamar (1.36.0): a resposta à pergunta do primeiro uso, ou "me chama de X" a qualquer hora
        route("nome") { s, c -> NameSkill.reply(s.raw, c.name) },
        // o guia (1.44.0): "onde fica X?" e as falas com o Hélio ("hélio, o que você aprendeu?")
        route("guia") { s, c -> GuiaSkill.reply(s.raw, c.guia) },
        // "você é seguro?" (1.50.0): como o Hélio tranca o que é seu, sem expor nada por dentro
        route("seguranca do helio") { s, _ -> if (SelfSecuritySkill.matches(s.raw)) SelfSecuritySkill.reply() else null },
        // 1.58.0: "abrir links pelo hélio" (o Hélio como App de navegação) e o modo do porteiro
        route("links") { s, c -> if (LinksSkill.matches(s.raw)) LinksSkill.answer(s.raw, c.links?.invoke()) else null },
        // link de APK: vale como você mandou (o endereço não pode passar por corretor nem ser cortado)
        // 1.60.0: "ligar/desligar notificação de música" (antes de quem entende "notificação")
        route("notificacao de musica") { s, c -> if (MediaSkill.isBar(s.raw)) MediaSkill.answer(s.raw, c.media) else null },
        route("apk") { s, c -> if (c.apkFetch != null && ApkFetchSkill.matches(s.raw)) ApkFetchSkill.answer(s.raw, c.apkFetch) else null },
        // salvar o arquivo conferido no Drive: o "sim" da pergunta do Hélio cai aqui. A digital é pedida na tela, antes de salvar.
        route("salvar no drive") { s, c ->
            when {
                !DocSkill.isSaveToDrive(s.norm) -> null
                !c.docReady -> Reply("Não tenho um arquivo conferido que eu possa salvar no seu Drive agora. Me mande um (Abrir com → Hélio) e eu confiro antes.", null, listOf(ChatAction("Escolher arquivo", ChatAction.Kind.PICK_DOC)))
                else -> Reply("Pedindo a sua digital para salvar no seu Drive.", autoBackup = "savedoc")
            }
        },
        // Raio-X do núcleo (1.21.0): "como está o núcleo?", "integridade do Hélio", "o celular foi mexido?" (antes do "núcleo" do processador)
        route("nucleo", guarded = true) { s, c -> c.core?.takeIf { CoreSkill.matches(s.norm) }?.let { CoreSkill.answer(it) } },
        // USBc (1.70.0): "trava usb", "ligar trava usb", "o que está plugado?", "histórico usb"; dentro do chat, "ligar a trava".
        // Vale como você escreveu (o corretor não pode trocar "usbc"). O pânico ("trava", "modo trava") nunca cai aqui.
        route("usb", guarded = true) { s, c ->
            val inUsb = c.rooms?.book?.invoke()?.room?.id == UsbSkill.ROOM
            if (UsbSkill.matches(s.raw, inUsb)) UsbSkill.answer(s.raw, inUsb, c.usb) else null
        },
        // Fundos (1.88.0): "fundos", "ordem dos fundos"; dentro do chat, "buraco negro depois do dia", "pular a chuva", "voltar ao padrão".
        route("fundos", guarded = true) { s, c ->
            val inFundos = c.rooms?.book?.invoke()?.room?.id == FundosSkill.ROOM
            if (FundosSkill.matches(s.raw, inFundos)) FundosSkill.answer(s.raw, inFundos) else null
        },
        // Alertas (1.106.0): "abrir alertas", "o que você achou suspeito?"; dentro do chat, "resumo", "silenciados", "ajuda".
        route("alertas", guarded = true) { s, c ->
            val inAlertas = c.rooms?.book?.invoke()?.room?.id == AlertasSkill.ROOM
            if (AlertasSkill.matches(s.raw, inAlertas)) AlertasSkill.answer(s.raw, inAlertas) else null
        },
        // Earth (2.5.0): "earth", "mostra o Japão no globo"; dentro do chat, "mostra o Japão", "chega mais perto", "deixa de dia".
        // O que não é do mapa volta null e segue para o Hélio de sempre.
        route("earth", guarded = true) { s, c ->
            EarthSkill.answer(s.raw, c.rooms?.book?.invoke()?.room?.id == EarthSkill.ROOM)
        },
        // Storm: código colado para revisão de segurança (só leitura, sem internet), antes de tudo
        route("storm", guarded = true) { s, c -> StormSkill.answer(s.raw, c.rooms) },
        // Raciocínio (1.25.0): contas passo a passo, cada passo conferido ("quanto é 3 + 4 × 2?", "15% de 200").
        // Vale como você escreveu (o corretor não pode mexer em número nem em sinal); só pega frase que é conta.
        route("raciocinio") { s, _ -> ReasonSkill.answer(s.raw) },
        // Perguntas do Hélio (1.30.0): respostas dos botões, "parar de perguntar", "o que você sabe de mim"
        route("perguntas") { s, c -> PerguntasSkill.answer(s.raw, c) },
        // Campo (detector magnético): "detector de ímã", "varredura do carro", "mapa pela câmera"; dentro dele, "recalibrar", "modo carro"
        route("campo", guarded = true) { s, c -> CampoSkill.answer(s.raw, c.rooms) },
        // Wallet (1.1.0, só olhar): "wallet", "gráfico do sol", "saldo da carteira"; dentro dela, "1h", "4h", "1d", "saldo", "atualizar"
        route("wallet", guarded = true) { s, c ->
            val W = com.coffeelabs.monitor.store.WalletStore
            WalletSkill.answer(s.raw, c.rooms, watched = { W.watched().map { it.address } }, add = W::add, remove = W::remove, hasWallet = { com.coffeelabs.monitor.store.SeedVault.exists() },
                pauseBot = {
                    val B = com.coffeelabs.monitor.store.WalletBotStore
                    val S = com.coffeelabs.monitor.store.BotStrategyStore
                    val r = B.rule()
                    // 1.7.0: "pausa o bot" para tudo, a proteção e os bots que compram
                    val strat = S.list().count { it.active }
                    if (strat > 0) S.pauseAll("pela conversa")
                    val stratTxt = if (strat > 0) " ${if (strat == 1) "O bot de estratégia também parou" else "Os $strat bots de estratégia também pararam"}." else ""
                    when {
                        r == null || r.done || !r.active -> if (strat > 0) "Bots pausados.$stratTxt Retomar pede a digital, na aba Bot." else when {
                            r == null -> "Não há bot ligado."
                            r.done -> "A regra do bot já terminou (a troca foi feita)."
                            else -> "O bot já está pausado. Retomar pede a digital, na aba Bot."
                        }
                        else -> { B.pause("pela conversa"); "Bot pausado: parei de vigiar o preço.$stratTxt Retomar pede a digital, na aba Bot." }
                    }
                },
            )
        },
        // chat Manual: "manual", "comandos" em qualquer chat; dentro dele, qualquer frase procura no manual (menos trocar de chat)
        route("manual", guarded = true) { s, c -> c.manual?.let { ManualSkill.answer(s.raw, it) } },
        // Gemma Professor: durante a aula, "sim", "não", "pula" e "chega" respondem à sugestão
        route("professor", guarded = true) { s, c ->
            if (c.professor != null && (ProfessorSkill.inClass(s.raw, c.professor) || ProfessorSkill.matches(s.raw))) ProfessorSkill.answer(s.raw, c.professor) else null
        },
        // 1.14.2: "sim"/"não" para a última resposta do Hélio vem antes de tudo (correções, assunto, Wi-Fi…).
        // Antes uma correção antiga ou outra regra podia pegar o "sim" e o Hélio fazia outra coisa.
        route("sim") { s, c ->
            val pending = c.offer.isNotEmpty() || c.lastActions.isNotEmpty()
            when {
                !pending -> null
                c.offer.isNotEmpty() && TalkSkill.isYes(s.norm) -> Reply(listOf("Aqui está:", "Pronto, é só tocar:", "Claro:").random(), null, c.offer, confirm = true)
                c.lastActions.isNotEmpty() && TalkSkill.isYes(s.norm) -> TalkSkill.yesTo(c.lastActions) { answer(it, c.withoutActions()) }
                TalkSkill.isNo(s.norm) -> if (c.offer.isNotEmpty()) Reply(listOf("Combinado. 👍", "Tudo bem!", "Beleza, fico por aqui.").random()) else TalkSkill.noReply()
                else -> null
            }
        },
        // compreensão (0.99.0): "a segunda", "opção 3" tocam o botão da última resposta (só botões de pergunta)
        route("escolha") { s, c ->
            if (c.lastActions.isEmpty()) null
            else Grasp.ordinal(s.raw)?.let { pos ->
                Grasp.choose(pos, c.lastActions)?.let { a ->
                    val q = a.query
                    if (a.kind == ChatAction.Kind.ASK && q != null) answer(q, c.withoutActions()).let { it.copy(heard = it.heard ?: q) }
                    else Reply("Esse (\"${a.label}\") eu só aciono pelo seu toque, porque ele mexe no celular. É só tocar aqui:", null, listOf(a), confirm = true)
                }
            }
        },
        // camada da conversa (1.44.0): "visualizar", "verifique", "mostra de novo", "ele está privado?" valem para o que
        // está na conversa agora (assunto, cartão e chat), em vez de virar palpite de outro comando
        route("camada") { s, c -> CamadaSkill.answer(s.raw, c) { full -> answer(full, c.withoutActions()) } },
        // aviso de aparelho novo trazido para a conversa (1.57.0): "não conheço", "é de casa", "o que é esse aparelho?" valem para ele
        route("rede-foco") { s, c ->
            if (c.lan == null) null
            else LanSkill.focus(s.norm, c.lastTopic?.takeIf { c.topicTurns <= com.coffeelabs.monitor.brain.TopicFollow.MAX_TURNS })?.let { full -> answer(full, c.withoutActions()).let { it.copy(heard = it.heard ?: full) } }
        },
        // segurança do Bitcoin (1.50.0): confere endereço, link "bitcoin:", fatura Lightning e explica os temas
        route("btc") { s, _ -> BtcSkill.answer(s.raw) },
        // cartão (1.55.0): "valida o cartão …" (número válido o chat já escondeu antes) e "como o hélio confere cartão"
        route("cartao") { s, _ -> CardSkill.answer(s.raw) },
        // "não bloqueia o WhatsApp", "nunca desliga o firewall": o Hélio não faz o contrário; confirma e oferece o pedido inverso
        route("negacao") { s, _ -> Grasp.negated(s.raw)?.let { Grasp.negationReply(it) } },
        // frases que as regras pegavam pelo lado errado ("qual a versão do Android" abria a versão do Hélio)
        route("certeiro") { s, c -> Grasp.certain(s.raw)?.let { meant -> answer(meant, c).let { it.copy(heard = it.heard ?: meant) } } },
        // resumo do que aconteceu ("desde que eu saí", "hoje", "ontem"): antes das saudações ("boa noite, me dá um resumo…")
        route("resumo", guarded = true) { s, c -> c.recap?.let { RecapSkill.answer(s.raw, it) } },
        route("treino", guarded = true) { s, c -> c.train?.let { TrainSkill.answer(s.raw, it) } },
        route("voz", guarded = true) { s, c -> c.voice?.let { VoiceSkill.answer(s.raw, it) } },
        // APIs de um app (1.31.0): "apis do AcmePay", "com quem o Instagram fala" ("apis do hélio" segue para a aba APIs)
        route("apis do app") { s, c -> if (c.inside != null || c.insideLast != null) InsideSkill.apis(s.norm, c.apps, c.insideLast?.invoke(), c.inside, c.fwTried, c.subject, c.lastActions, c.ghLook) else null },
        // aba APIs: antes do corretor (que trocaria "apis" por "apps") e das portas dos apps (que entendem "api")
        route("apis") { s, c -> if (c.net != null && ApiPanel.isAsk(s.norm)) Reply("Abrindo as APIs do Hélio. Desligar vale na hora; ligar pede a sua digital. Para as APIs de um app, diga \"apis do\" e o nome.", apis = true) else null },
        // aba Segundo plano e teste de portas do celular
        route("segundo plano") { s, _ ->
            BgTab.ask(s.norm)?.let { ports ->
                if (ports) Reply("Testando as portas do celular: bato em cada uma e fecho na hora, sem mandar nada. Leva alguns segundos.", bg = true, bgPorts = true)
                else Reply("Abrindo o Segundo plano: o que cada app faz fora da tela.", bg = true)
            }
        },
        // 1.98.0: "quem usou a câmera?" (antes do roteamento geral, que leria "câmera" como o app Câmera)
        route("camera escondida") { s, c -> if (com.coffeelabs.monitor.data.CamSuspects.isAsk(s.norm)) c.camera?.let { CamSuspectSkill.answer(it) } else null },
        // 1.105.0: comando ou conversa? A medida, a leitura de uma frase e "isso era conversa" / "era um pedido"
        route("comando ou conversa", guarded = true) { s, c -> if (SpeechActSkill.matches(s.raw)) SpeechActSkill.answer(s.raw, c) else null },
        // correções que você ensinou: a lista e desfazer
        route("correcoes", guarded = true) { s, c -> c.fixes?.let { FixSkill.answer(s.raw, it) } },
        // a frase corrigida vira o que você queria dizer
        route("correcao") { s, c -> if (TalkSkill.isMeta(s.norm)) null else c.fixes?.resolve(s.raw)?.let { meant -> answer(meant, c.copy(fixes = null)).let { it.copy(heard = it.heard ?: meant) } } },
        // óculos Ray-Ban Meta: "tirar foto", "ler isso", "ler QR" (antes do assunto, que reescreveria "ler isso")
        route("oculos", guarded = true) { s, c -> c.glasses?.let { GlassesSkill.answer(s.raw, it) } },
        // pergunta curta que não diz do que fala ("quem mais usou?", "e o gráfico?"): vale para o assunto recente
        route("assunto") { s, c -> com.coffeelabs.monitor.brain.TopicFollow.resolve(s.raw, c.lastTopic, c.topicTurns)?.let { full -> answer(full, c.copy(lastTopic = null)) } },
        // nota para o Storage ("anotar no storage: …"): antes das lembranças dos chats, que também entendem "anote"
        route("nota", guarded = true) { s, c -> c.store?.let { StoreSkill.note(s.raw, it, c.rooms?.book()?.room?.id) } },
        // chats separados e lembranças: texto como você escreveu
        route("chats") { s, c -> if (c.rooms != null && ChatsSkill.matches(s.raw)) ChatsSkill.answer(s.raw, c.rooms) else null },
        // Storage: "storage hoje", "storage do wifi", "cruzamentos" (antes de quem entende "parar", "apagar" e "firewall")
        route("storage", guarded = true) { s, c -> c.store?.let { StoreSkill.answer(s.raw, it, c.rooms?.book()?.room?.id) } },
        // "quais apps usam mais RAM": antes do corretor (ele trocava "comendo" por "comando")
        route("ram") { s, c -> if (c.ramApps != null && RamSkill.matches(s.norm)) RamSkill.answer(c.ramApps) else null },
        // persona, antes de qualquer divisão da frase
        route("persona") { s, c ->
            val pq = s.norm
            when {
                // pedir para prejudicar ou espiar outra pessoa: o Hélio não faz
                Persona.isWrong(pq) -> Reply(Persona.WRONG_REPLY)
                // você começou uma piada ("qual é o cúmulo…", "toc toc"): ele entra na brincadeira e espera o final
                Persona.isJokeSetup(pq) -> Reply(Persona.setupReply(pq))
                // o final da piada da fala anterior: ele ri (o final pode ter palavra de comando). Pergunta continua pergunta.
                c.lastTopic == Persona.JOKE_TOPIC && c.topicTurns == 0 && !s.raw.trim().endsWith("?") && pq.split(' ').size <= 14 ->
                    Reply(Persona.punchlineReply(c.memory.interactions))
                else -> null
            }
        },
        // cérebro do Hélio ("instalar cérebro do Hélio", "procura nas minhas pesquisas X"): antes da pesquisa profunda
        route("cerebro") { s, c -> if (c.sense != null && SenseSkill.matches(s.raw)) SenseSkill.answer(s.raw, c.sense, c) else null },
        route("conversa livre") { s, c -> if (c.talk != null && ConversaSkill.matches(s.raw)) ConversaSkill.answer(s.raw, c.talk) else null },
        // "qual o alerta?", "por que você está amarelo?", "qual o risco que você está vendo?": o motivo da esfera âmbar ou vermelha
        route("alerta") { s, c -> if (c.why != null && WhySkill.asks(s.raw, c)) WhySkill.answer(c, c.why) else null },
        // pesquisa profunda: o tema vale como você escreveu (sem corretor e sem cortar no "e")
        route("pesquisa") { s, c -> if (c.deep != null && DeepSkill.matches(s.norm)) DeepSkill.answer(s.norm, c.deep, s.raw) else null },
        // rotina aprendida: "minha rotina", "algo fora da rotina?"
        route("rotina") { s, c -> if (c.habit != null && HabitSkill.matches(s.norm)) HabitSkill.answer(s.norm, c.habit) else null },
        // biblioteca e estudo semanal ("o que você sabe sobre X", "estude X", "minhas pesquisas")
        route("biblioteca") { s, c -> if (c.study != null && StudySkill.matches(s.norm, c.study)) StudySkill.answer(s.norm, c.study, s.raw) else null },
        // guarda de rede/Bluetooth e modo discreto: antes do corretor e do radar ("desligar radar" seria limpar a tela)
        route("guarda") { s, c -> c.sentry?.let { st -> SentrySkill.ask(s.raw)?.let { SentrySkill.answer(it, st) } } },
        route("discreto") { s, c -> c.discreet?.let { d -> DiscreetSkill.ask(s.raw)?.let { DiscreetSkill.answer(it, d) } } },
        // "valide o app instagram" e "raio-x de rede do instagram": antes do raio-X Bluetooth e do raio-X de app
        route("valide", guarded = true) { s, c -> c.validate?.let { ValidateSkill.answer(s.raw, c, it) } },
        // "testar conexão com o zenite", "nível de segurança do zenite", "abrir link do zenite: x://y"
        route("conexao", guarded = true) { s, c -> c.conn?.let { ConnSkill.answer(s.raw, c, it) } },
        // leitor NFC e raio-X de aparelho Bluetooth pareado: nome de aparelho não é erro de digitação
        route("nfc", guarded = true) { s, c -> c.nfc?.let { NfcSkill.answer(s.raw, it) } },
        // 1.65.0: "perto de mim", "torre falsa?", "localizar andando": antes do radar Bluetooth e do corretor
        route("perto de mim") { s, c ->
            if (!NearSkill.matches(s.raw)) null
            else c.near?.let { NearSkill.answer(s.raw, it, c.lastTopic) } ?: Reply("O \"perto de mim\" e as torres ficam no chat Segurança. Peça lá.", room = NearSkill.ROOM)
        },
        // radar de redes Wi-Fi ("radar wifi", "redes abertas"): antes do corretor, que desfaz essas frases
        route("radar wifi") { s, c -> if (c.radar?.scanWifi != null) RadarSkill.wifiAsk(s.raw)?.let { RadarSkill.answer(it, c.radar) } else null },
        route("raio-x", guarded = true) { s, c -> c.xray?.let { XraySkill.answer(s.raw, it, c.lastTopic == XraySkill.TOPIC) } },
        // firewall do celular: o nome do app vale como você escreveu (os conectores do Hélio continuam com o NetSkill)
        route("firewall", guarded = true) { s, c -> if (c.firewall != null) FirewallSkill.answer(s.raw, c) else null },
        // "pânico com corte total" / "pânico mantendo a linha": antes de tudo que entende "ligar" e "desligar"
        route("panico") { s, c -> PanicSkill.totalAsk(s.clean)?.let { on -> PanicSkill.setTotal(on, c) } },
        // "parar radar" / "apagar radar": antes da música (que entende "parar") e dos arquivos (que entendem "apagar")
        route("limpar radar") { s, c -> if (c.radar != null && RadarSkill.isClear(s.clean)) RadarSkill.answer(s.clean, c.radar) else null },
        // música e portas dos apps: antes de a frase ser dividida no " e " ("Chitãozinho e Xororó")
        route("musica", guarded = true) { s, c -> MediaSkill.answer(s.raw, c.media) },
        route("portas", guarded = true) { s, c -> PortsSkill.answer(s.raw, c.ports) },
        // arquivos: nomes de arquivo podem ter " e " ("contrato joão e maria.pdf")
        route("arquivos", guarded = true) { s, c -> FileSkill.answer(s.raw, c.files) },
    )

    /** Dicionário do Hélio ligado (os testes desligam para medir quanto ele ajuda na régua). */
    @Volatile var lexiconOn = true

    /** [relexed] = esta frase já é a versão do dicionário (Lexicon): não reescreve de novo nem cai no cérebro/conversa/busca. */
    private fun answerInner(question: String, c: AssistantContext, relexed: Boolean = false): Reply {
        val said = Said(question)
        for (r in routes) {
            val out = try {
                r.run(said, c)
            } catch (t: Throwable) {
                report(r.name, t)
                if (r.guarded) null else throw t
            }
            if (out != null) return out
        }
        compound(question, c)?.let { return it }
        val r = answerOne(question, c)
        if (!r.missed) return r.copy(heard = r.heard ?: runCatching { Understand.clean(normalize(question), keepWords(c)) }.getOrNull())
        ChatsSkill.recall(question, c.rooms)?.let { return it }
        val cleaned = said.clean
        Understand.stripPolite(cleaned)?.let { plain -> answerOne(plain, c).takeIf { !it.missed }?.let { return it.copy(heard = plain) } }
        // dicionário do Hélio: o mesmo pedido dito de outro jeito ("barra a net do insta", "dá uma olhada no wi fi", "cadê meus alertas").
        // Só depois de as regras não entenderem a frase original, e nunca em frase com "não" (o sinônimo não pode inverter o pedido).
        if (relexed || !lexiconOn) return r
        runCatching { Lexicon.rewrite(question) }.getOrNull()?.let { alt ->
            val r2 = answerInner(alt, c, relexed = true)
            if (!r2.missed) return r2.copy(heard = r2.heard ?: alt)
        }
        // falta só um detalhe ("bloqueia a internet do app"): pergunta só ele; a resposta seguinte completa o pedido
        Grasp.needsApp(question)?.let { t -> return Reply("Qual app?", onFill = t) }
        // cérebro do Hélio: entende pelo sentido o que as regras não pegaram (segue, oferece palpites ou acha na biblioteca)
        if (c.sense != null) runCatching { SenseSkill.fallback(question, r, c) }.getOrNull()?.let { return it }
        // 1.61.0: pedido de ação que o Hélio não tem como fazer: ele mesmo diz que não consegue, com o motivo (a conversa livre não age e inventava desculpa)
        runCatching { cant(question, r, c) }.getOrNull()?.let { return it }
        // não é do celular nem da casa: Wikipédia ("quem é / o que é") ou botões de busca
        // 1.105.0: conversa com certeza ("tô cansado hoje") não ganha botão de busca nem vira frase "não entendida"
        // (pergunta curta que continua o assunto, "e o euro?", segue para a busca como antes)
        val chatSure = !WebFallback.followsUp(cleaned, c.subject) && runCatching { SpeechActSkill.read(question, cleaned, c).sureChat }.getOrDefault(false)
        val web = if (chatSure) null else WebFallback.answer(cleaned, question, c.web, c.subject)
        // conversa livre (Gemma no celular): responde no lugar do "não entendi" e do "não sei, quer pesquisar?" (os botões de busca ficam).
        // Resposta da Wikipédia continua valendo: é fonte, não palpite.
        if (c.talk != null && (web == null || com.coffeelabs.monitor.brain.TalkLogic.webIsDontKnow(web.text, web.offer.size, web.more.size))) {
            runCatching { ConversaSkill.reply(question, c, web) }.getOrNull()?.let { return it.copy(chat = chatSure || SpeechActSkill.isChat(cleaned, question, c)) }
        }
        // 1.105.0: conversa com certeza e sem a conversa livre para responder: uma fala curta e honesta, em vez de "não entendi" com palpites de comando
        if (chatSure) return SpeechActSkill.chatReply(c)
        return web ?: r
    }

    /**
     * "Isso eu não consigo" (1.61.0, [com.coffeelabs.monitor.brain.NaoConsigo]). Caso conhecido: o motivo e o que dá para fazer no lugar.
     * Só sem comando para o pedido: leva junto os palpites do "não entendi" e fica fora dos "mais usados" ([Reply.failed]:
     * o Hélio entendeu que era um pedido de ação, só não tem como fazer; não vira pergunta dele nem frase "não entendida").
     */
    private fun cant(question: String, r: Reply, c: AssistantContext): Reply? {
        val app = c.lastActions.firstNotNullOfOrNull { a -> a.query?.takeIf { it.startsWith("apis do ") }?.removePrefix("apis do ") }
            ?: runCatching { c.insideLast?.invoke()?.label }.getOrNull()?.takeIf { it.equals(c.subject, ignoreCase = true) }
        val s = com.coffeelabs.monitor.brain.NaoConsigo.responder(question, app) ?: return null
        val buttons = s.botoes.map { (label, ask) -> ChatAction(label, ChatAction.Kind.ASK, query = ask) }
        if (s.entendido) return Reply(s.texto, null, buttons, subject = c.subject)
        val guesses = r.actions.filter { it.kind == ChatAction.Kind.ASK || it.kind == ChatAction.Kind.OPEN_APP }
        return Reply(s.texto, null, (guesses + buttons).distinctBy { it.label }.take(4), failed = true)
    }

    /** O cérebro tem certeza de que a frase é um pedido do Hélio (bem parecida com um exemplo, cosseno ≥ RUN_AT). */
    private fun senseSure(question: String, c: AssistantContext): Boolean = runCatching {
        c.sense?.guess?.invoke(com.coffeelabs.monitor.brain.SenseLogic.clean(question))?.firstOrNull()?.let { it.score >= com.coffeelabs.monitor.brain.SenseLogic.RUN_AT }
    }.getOrNull() == true

    /**
     * Assunto desta resposta, calculado uma vez, para o fio da conversa, os "mais usados" e os dados de treino.
     * Vem do que o Hélio de fato entendeu ([Reply.heard]) e fica vazio quando ele não entendeu, deu erro,
     * recomeçou a conversa ou foi a conversa livre que respondeu (✨): antes cada parte adivinhava o assunto de novo
     * pela sua frase e podia gravar um rótulo que não era o da resposta.
     */
    fun topicFor(question: String, r: Reply): String? {
        if (r.missed || r.failed || r.clear || r.chat || r.text.startsWith(com.coffeelabs.monitor.brain.TalkLogic.MARK)) return null
        return runCatching {
            // "heard" diferente da sua frase = o Hélio entendeu outra coisa (correção sua, "e o gráfico?" que seguiu o assunto)
            val heard = r.heard?.takeIf { it.isNotBlank() && it != Understand.clean(normalize(question)) }
            (heard?.let { topicOf(it) }) ?: topicOf(question)
        }.getOrNull()
    }

    private fun answerOne(question: String, c: AssistantContext): Reply {
        // entende abreviações ("vc", "bat", "zap") e erros de digitação ("bateira")
        val q = Understand.clean(normalize(question), keepWords(c))
        // palavra inteira: "rede" não vale dentro de "parede", "limp" não vale dentro de "deslimpar"
        fun has(vararg words: String) = words.any { Understand.startsWord(q, it) }
        fun word(vararg words: String) = words.any { Regex("\\b$it\\b").containsMatchIn(q) }
        return try {
            // o que você ensinou vem primeiro: ensinar, esquecer ou lembrar
            // (tudo "by lazy": só roda quando a resposta chega nessa linha. Antes o raio-X de app, a busca de app e a
            // base de conhecimento rodavam em toda mensagem, até num "oi")
            val learned by lazy {
                MemorySkill.teach(q, question, c.memory)
                    ?: MemorySkill.forget(q, c.memory)
                    ?: MemorySkill.recall(q, c.memory)
            }
            val topic by lazy { c.knowledge(q) }
            // "abrir instagram": só se existir um app com nome bem parecido
            val openApp by lazy { if (OpenAppSkill.target(q) != null) OpenAppSkill.find(q, c.apps()) else null }
            val problem by lazy { TalkSkill.problem(q) }
            val routine by lazy { RoutineSkill.mode(q) }
            val personaTalk by lazy { Persona.talk(q, c.memory.interactions) }
            val small by lazy { TalkSkill.smallTalk(q) }
            val reaction by lazy { com.coffeelabs.monitor.brain.ThreadLogic.reaction(question, c.memory.interactions, c.said) }
            // repertório (1.22.0): papo do dia a dia, curiosidades, dicas que mudam, jogos e historinhas
            val repertoire by lazy { Repertoire.answer(q, question, c.memory.interactions, c.said) }
            // "o instagram é seguro?": raio-X do app instalado (só responde se achar um app com esse nome)
            val appCheck by lazy { AppCheckSkill.answer(
                q, c.apps,
                findings = { pkg -> runCatching { c.report().findings }.getOrDefault(emptyList()).filter { it.packageName == pkg } },
                isKnown = { pkg -> runCatching { c.trust?.list()?.any { it.pkg == pkg } }.getOrNull() == true },
                hasUsage = c.hasUsage, selfPackage = c.selfPackage, subject = c.subject,
            ) }
            val inside by lazy { InsideSkill.answer(q, c.apps, c.subject, c.inside) }
            // gírias ("blz", "tamo junto", "salve", "flw"): só quando a mensagem inteira é a gíria
            val slang = SlangSkill.kind(normalize(question))
            // conversa, não pedido ("hoje tá muito quente aqui em SP", "limpei a casa hoje"): com a conversa livre pronta,
            // as respostas genéricas do celular (bateria, temperatura, espaço, rede…) não pegam a frase pela palavra-chave.
            // O cérebro desempata: se ele tem certeza de que é um pedido, vale o pedido.
            // 1.105.0: quem decide se é conversa é o modelo treinado (SpeechAct); sem certeza, vale a regra de antes.
            // Com a conversa livre pronta, vale a decisão inteira; sem ela, só a certeza do modelo ("minha bateria social acabou"
            // não abre o cartão da bateria). O cérebro continua desempatando a favor do pedido.
            val chatty by lazy {
                (if (ConversaSkill.ready(c)) SpeechActSkill.isChat(q, question, c) else SpeechActSkill.sureChat(q, question, c)) && !senseSure(question, c)
            }
            when {
                has("limpar conversa", "apagar conversa", "limpar chat", "apagar chat", "nova conversa", "comecar de novo") -> clearChat()
                VAULT_RX.matches(q) -> Reply("Abrindo as gavetas. Elas só abrem com a sua digital.", vault = true)
                KEYS_RX.matches(q) -> Reply(
                    "O teclado de senhas do Hélio escreve a senha direto no campo, sem copiar: no campo de senha, toque no botão de teclado e escolha \"Hélio · senhas\", confirme com a digital e escolha a senha. Ele não tem teclas e não lê o que você digita. Para ativar, abri a gaveta Senhas: toque em \"Ativar o teclado do Hélio\".",
                    vault = true, vaultDrawer = com.coffeelabs.monitor.store.VaultIndex.SENHAS,
                )
                BASE58_PW_RX.matches(q) -> Reply(
                    "Abrindo a gaveta Senhas. Toque em \"Nova senha\" e depois em \"Com símbolos\" até virar \"Base58 (Bitcoin)\": eu sorteio no alfabeto dos endereços de Bitcoin, sem 0, O, I e l, de 16 a 34 caracteres (22 por padrão, 128 bits). Senha nunca aparece aqui na conversa.",
                    vault = true, vaultDrawer = com.coffeelabs.monitor.store.VaultIndex.SENHAS,
                )
                WIFI_PW_RX.matches(q) -> Reply(
                    "Abrindo a gaveta Senhas. Toque em \"Senha do Wi-Fi\": eu sorteio uma senha forte, guardo cifrada e abro o app Deco para você colar. Todos os aparelhos da casa vão precisar da senha nova.",
                    vault = true, vaultDrawer = com.coffeelabs.monitor.store.VaultIndex.SENHAS,
                )
                SENHAS_RX.matches(q) -> Reply(
                    "Abrindo a gaveta Senhas. Ela abre com a sua digital, e cada senha pede a digital de novo para ver ou copiar. Senha nova: toque em \"Nova senha\" (eu sorteio uma forte ou você cola a sua). Senha nunca aparece aqui na conversa.",
                    vault = true, vaultDrawer = com.coffeelabs.monitor.store.VaultIndex.SENHAS,
                )
                NOTIFS_RX.matches(q) -> Reply("Abrindo as notificações das últimas 24 h. Códigos de verificação só aparecem com a sua digital.", notifs = true)
                learned != null -> learned!!
                // "fechou", "demorou", "pode crer" logo depois de uma sugestão do Hélio = "sim" (segue para a sugestão)
                slang != null && !(TalkSkill.isYes(q) && (c.offer.isNotEmpty() || c.lastActions.isNotEmpty())) -> slangReply(slang, q, c).let { if (slang == SlangSkill.Kind.HI || slang == SlangSkill.Kind.HOW) it else it.copy(light = true) }
                // defesa: link ou mensagem colada → "é golpe?"
                com.coffeelabs.monitor.data.SafeCheck.urls(question).isNotEmpty() || (SafeSkill.asksCheck(q) && question.length > 60) ||
                    com.coffeelabs.monitor.data.SafeCheck.looksLikeMessage(question) -> SafeSkill.analyze(question)
                // "por dentro", "por dentro do Instagram": o código do app instalado (1.28.1)
                inside != null -> inside!!
                appCheck != null -> appCheck!!
                // Radar Bluetooth: o que está por perto e rastreadores (antes da lista de conectados, que também fala "bluetooth")
                c.radar != null && RadarSkill.matches(q, c.lastTopic == RadarSkill.TOPIC) -> RadarSkill.answer(q, c.radar)
                // Bluetooth: quem está conectado e se é seguro (antes do "é seguro?" genérico e da rede de casa)
                c.bt != null && BtSkill.matches(q, c.lastTopic == BtSkill.TOPIC) -> BtSkill.answer(q, c.bt)
                AppCheckSkill.isGeneric(q) -> AppCheckSkill.explain()
                // "é seguro?" logo depois de falar do Wi-Fi ou da rede: a pergunta é sobre o Wi-Fi (mantém a linha do assunto)
                c.wifi != null && WifiSkill.isBareSafety(q) && WifiSkill.aboutNetwork(c.recentQuestions.lastOrNull()?.let { Understand.clean(normalize(it)) }) ->
                    WifiSkill.answer("esse wi-fi e seguro", c.wifi.invoke(), c.wifiHasLocation, c.wifiWatchOn, c.setWifiWatch)
                // "é seguro?" solto: pergunta do quê, em vez de mandar pesquisar na internet
                WifiSkill.isBareSafety(q) -> Reply(
                    "Seguro o quê? Eu confiro o Wi-Fi em que você está, um app instalado ou um link que você colar aqui.",
                    null,
                    listOf(ChatAction("Esse Wi-Fi é seguro?", ChatAction.Kind.ASK, query = "esse wi-fi é seguro?"), ChatAction("Tem algo suspeito?", ChatAction.Kind.ASK, query = "tem algo suspeito?")),
                )
                // "abrir ao desbloquear": antes da conversa, para "abre sozinho" não virar queixa de propaganda
                c.settings != null && UnlockSkill.matches(q) -> UnlockSkill.answer(q, c.settings, c.touchOn)
                SafeSkill.asksCheck(q) -> SafeSkill.explain()
                c.net != null && NetSkill.matches(q) -> NetSkill.answer(q, c.net)
                c.ramApps != null && RamSkill.matches(q) -> RamSkill.answer(c.ramApps)
                // backup das memórias no Drive (depois do portão: "ligar conector drive" é com ele)
                c.backup != null && BackupSkill.matches(q) -> BackupSkill.answer(q, c.backup)
                // login do dono (depois do backup: "google drive" é com o backup)
                c.login != null && LoginSkill.matches(q) -> LoginSkill.answer(q, c.login)
                // você pediu a fonte / o link do assunto atual ("outra fonte", "pesquisa isso", "manda o link")
                c.more.isNotEmpty() && FollowSkill.wantsSource(q) -> Reply(listOf("Aqui está:", "Claro:", "Pode conferir:").random(), null, c.more, subject = c.subject, more = c.more, confirm = true)
                SearchSkill.matches(q) -> SearchSkill.answer(q, question)
                c.web != null && QuoteSkill.matches(q, after = c.subject != null && c.lastTopic == QuoteSkill.TOPIC) -> QuoteSkill.answer(q, c.web)
                // programação: manual do Kotlin guardado no celular (não usa internet)
                CodeSkill.matches(q) -> CodeSkill.answer(q, question, c.kotlinDocs)
                has("mande o html", "manda o html", "mandar o html", "me manda o html", "mande o arquivo", "manda o arquivo", "me manda o arquivo", "envia o arquivo", "enviar o arquivo",
                    "envie o arquivo", "compartilhar o arquivo", "compartilha o arquivo", "compartilhe o arquivo", "exportar o arquivo", "mande o relatorio", "manda o relatorio",
                    "compartilhar analise", "compartilhar a analise", "mande o pdf", "manda o pdf", "mande a analise", "manda a analise") -> Reply(
                    "Quer salvar o último arquivo que conferi no seu Drive, para você baixar de lá? Responda \"sim\" que eu peço a sua digital e salvo. " +
                        "Ou compartilhe com o meu relatório, pelo app que você escolher. " +
                        "Atenção: manual de API e documentos de trabalho podem ser confidenciais ou ter chaves. Só envie para quem pode ver.",
                    null,
                    listOf(
                        ChatAction("Salvar no Drive", ChatAction.Kind.SAVE_DOC_DRIVE),
                        ChatAction("Compartilhar arquivo + relatório", ChatAction.Kind.SHARE_DOC),
                        ChatAction("Escolher outro arquivo", ChatAction.Kind.PICK_DOC),
                    ),
                    // você pediu o arquivo: a pergunta vale como "sim" para salvar; os botões também aparecem já
                    confirm = true,
                    onYes = DocSkill.SAVE_YES,
                )
                // navegação: "feito", "tenta de novo", "voltar", "menu"
                TalkSkill.isDone(q) -> TalkSkill.doneReply(c.recentQuestions.lastOrNull(), pending = c.lastActions.isNotEmpty()) { answer(it, c.withoutActions()) }
                TalkSkill.isRetry(q) -> TalkSkill.retryReply(c.recentQuestions.lastOrNull()) { answer(it, c.withoutActions()) }
                TalkSkill.isHome(q) -> greeting().let { it.copy(text = "Voltamos ao começo. Como posso ajudar?") }
                TalkSkill.isBack(q) -> TalkSkill.backReply(c.recentQuestions.dropLast(1).lastOrNull(), { answer(it, c.withoutActions()) }) { greeting() }
                // conversa: "sim"/"não" para a última sugestão, "por quê?", problemas descritos com suas palavras
                // linha de raciocínio no assunto do celular
                c.status != null && FollowSkill.wantsStatus(q) -> c.status.now().let { (t, x) ->
                    Reply(Persona.lateNightStatus("${t.substringAfter(": ").replaceFirstChar { it.uppercase() }}. $x", safe = t.startsWith("✓"), hour = hourOf(c)))
                }
                c.lastTopic != null && FollowSkill.wantsFix(q) -> FollowSkill.fix(c.lastTopic)?.let { answer(it, c.withoutActions()) }
                    ?: Reply("Sobre \"${c.lastTopic}\": me diz o que está incomodando que eu vejo o que dá para fazer.")
                c.lastTopic != null && FollowSkill.wantsMore(q) -> c.knowledge(normalize("o que e ${c.lastTopic}"))?.let { MemorySkill.explain(it) }
                    ?: answer(c.lastTopic, c.withoutActions())
                // comparação que ele sabe de cabeça: dados móveis x Wi-Fi
                has("dados moveis", "rede movel", "internet movel", "chip") && has("wi-fi") && has("segur", "melhor", "pior", "confiav", "risco", "perig") -> Reply(
                    "Em geral, sim: os dados móveis (4G/5G) são mais seguros que um Wi-Fi público. A conexão vai criptografada direto para a operadora e você não divide a rede com desconhecidos. " +
                        "Já o Wi-Fi de casa, com senha forte e WPA2 ou WPA3, é seguro também. Em qualquer um dos dois, golpe por link e site falso continuam valendo: aí o que protege é conferir o endereço.",
                )
                // "sim"/"não" para uma pergunta do Hélio ("quer que eu pesquise?")
                c.offer.isNotEmpty() && TalkSkill.isYes(q) -> Reply(listOf("Aqui está:", "Pronto, é só tocar:", "Claro:").random(), null, c.offer, confirm = true)
                c.offer.isNotEmpty() && TalkSkill.isNo(q) -> Reply(listOf("Combinado. 👍", "Tudo bem!", "Beleza, fico por aqui.").random())
                c.lastActions.isNotEmpty() && TalkSkill.isYes(q) -> TalkSkill.yesTo(c.lastActions) { answer(it, c.withoutActions()) }
                c.lastActions.isNotEmpty() && TalkSkill.isNo(q) -> TalkSkill.noReply()
                TalkSkill.isYes(q) -> Reply("Certo! Me diz o que você quer que eu faça.")
                TalkSkill.isNo(q) -> TalkSkill.noReply()
                TalkSkill.isAck(q) -> TalkSkill.ackReply().copy(light = true)
                c.lastTopic == null && TalkSkill.isWhy(q) -> Reply("Me conta o que ficou confuso que eu explico de outro jeito.")
                c.lastTopic != null && TalkSkill.isWhy(q) -> c.knowledge(normalize(c.lastTopic))?.let { MemorySkill.explain(it) }
                    ?: Reply("Sobre \"${c.lastTopic}\": me diz qual parte ficou confusa que eu explico de outro jeito.")
                // antes dos problemas: "me ajuda a escolher entre A ou B" é jogo, não pedido de socorro
                repertoire != null -> repertoire!!.let { l ->
                    Reply(l.text, null, l.asks.map { (label, ask) -> ChatAction(label, ChatAction.Kind.ASK, query = ask) }, light = l.asks.isEmpty())
                }
                problem != null -> TalkSkill.answer(problem!!) { answer(it, c.withoutActions()) }
                routine != null -> RoutineSkill.answer(routine!!, c)
                // persona: ri da piada, responde sobre poder, propósito e limites (direto, com o jeito dele)
                personaTalk != null -> personaTalk!!.let { t -> Reply(t, onYes = Persona.followYes(t), light = true) }
                small != null -> small!!.let { if (it.actions.isEmpty()) it.copy(light = true) else it }
                // reação solta ("nada", "aff", "sério?", "nossa"): frase curta, sem repetir as últimas
                reaction != null -> Reply(reaction!!, light = true)
                has("o que voce nao entendeu", "o que vc nao entendeu", "frases que voce nao entendeu", "o que nao entendeu", "que voce nao entende", "lista do que nao entendeu") ->
                    if (has("limpar", "limpa", "apagar", "apaga", "zerar")) Reply("Pronto, limpei a lista do que eu não entendi. ✓").also { c.memory.clearMisses() }
                    else c.memory.misses().let { m ->
                        if (m.isEmpty()) Reply("Nada pendente: entendi tudo o que você me pediu ultimamente. ✓")
                        else Reply(
                            "Estas frases eu não entendi. Mande um print desta lista para quem cuida de mim que eu aprendo na próxima versão. (Fica só no celular; não guardo frases com números.)",
                            ChatCard("Não entendi", m.map { it to "" }, Tone.NEUTRAL, limit = 10),
                            listOf(ChatAction("Limpar lista", ChatAction.Kind.ASK, query = "limpar lista do que não entendeu")),
                        )
                    }
                has("o que eu mais uso", "meus mais usados", "mais uso no helio", "meus atalhos", "meus favoritos", "o que mais te peco") -> myUses(c.memory)
                has("apagar meus atalhos", "zerar meus atalhos", "limpar meus atalhos", "esquecer meus atalhos", "zerar mais usados", "apagar mais usados") ->
                    Reply("Pronto, zerei seus mais usados. Eu volto a aprender a partir de agora. ✓").also { c.memory.clearUses() }
                has("o que voce lembra", "o que voce sabe sobre mim", "sua memoria", "o que voce guardou") ->
                    MemorySkill.aboutMe(c.memory, c.tempAlert, if (c.charge.enabled) c.charge.limit else null)
                c.status != null && has("status de seguranca", "status do helio", "status do aparelho", "aviso de status", "notificacao de status", "varredura de 30", "varredura a cada 30", "30 em 30") -> when {
                    has("deslig", "desativ", "parar", "pare ", "para de", "nao quero", "tira") -> { c.status.set(false); Reply("Desliguei o status de 30 em 30 minutos. Os alertas de risco continuam. Para voltar: \"ligar status de segurança\".") }
                    has("ligar", "liga ", "ativ", "volta") -> { c.status.set(true); Reply("Status de segurança ligado: a cada 30 minutos eu varro o aparelho e atualizo um aviso. Enquanto estiver tudo bem ele é silencioso; se piorar, vira pop-up com som. ✓") }
                    else -> c.status.now().let { (t, x) ->
                        Reply(
                            "$t. $x " + if (c.status.on) "Eu repito isso sozinho a cada 30 minutos." else "O status automático está desligado.",
                            null,
                            listOf(ChatAction(if (c.status.on) "Parar status" else "Ligar status", ChatAction.Kind.ASK, query = if (c.status.on) "parar status de segurança" else "ligar status de segurança")),
                        )
                    }
                }
                c.downloads != null && (has("vigia de download", "vigiar download", "vigiar os download", "vigiar meus download", "vigia dos arquivos", "vigiar arquivos", "arquivos recebidos", "arquivos baixados",
                    "conferir download", "confere os download", "verificar download", "verifica os download", "pasta download", "o que eu baixei", "o que baixei")) -> when {
                    has("deslig", "desativ", "parar", "pare ", "para de", "nao quero") -> { c.downloads.set(false); Reply("Parei de vigiar os arquivos recebidos. Para voltar: \"vigiar downloads\".") }
                    !c.downloads.allowed -> Reply(
                        "Para eu conferir sozinho os arquivos que chegam (Downloads e documentos do WhatsApp/Telegram), o Android pede o \"acesso a todos os arquivos\". Eu só leio APK, HTML e PDF novos; não apago nem movo nada. Libere e diga \"feito\".",
                        null, listOf(ChatAction("Liberar acesso", ChatAction.Kind.STORAGE)),
                    )
                    else -> {
                        if (!c.downloads.on) c.downloads.set(true)
                        val hits = c.downloads.scan()
                        Reply(
                            "Vigia de arquivos ligada ✓ Quando chegar um APK, HTML ou PDF em Downloads ou nos documentos do WhatsApp/Telegram, eu confiro e aviso antes de você abrir (perigo e atenção viram pop-up; APK eu sempre aviso). " +
                                (if (hits.isEmpty()) "Nenhum arquivo novo agora. " else "Achei ${hits.size} novo(s) agora. ") + c.downloads.summary(),
                            if (hits.isEmpty()) null else ChatCard("Arquivos novos", hits.map { (n, l, t) -> "${when (l) { 2 -> "🚨"; 1 -> "⚠️"; else -> "✓" }} $n: $t" to "" }, if (hits.any { it.second == 2 }) Tone.BAD else Tone.NEUTRAL, limit = 6),
                            listOf(ChatAction("Parar vigia", ChatAction.Kind.ASK, query = "parar de vigiar downloads")),
                        )
                    }
                }
                DocSkill.matches(q) -> DocSkill.explain()
                c.lan != null && NetHistorySkill.matches(q) -> NetHistorySkill.answer(q, c.lan)
                c.cams != null && CameraSkill.matches(q, c.lastTopic == CameraSkill.TOPIC) -> CameraSkill.answer(q, c.cams)
                c.lan != null && LanSkill.matches(q, question, c.lastTopic == LanSkill.TOPIC, c.lastTopic == WifiSkill.TOPIC) -> LanSkill.answer(q, question, c.lan, c.lastTopic == LanSkill.TOPIC)
                c.updateCheck != null && isUpdate(q) -> updateReply(q, c)
                c.updatesViaStore && isUpdate(q) -> storeUpdateReply(c)
                ApkSkill.matches(q) -> ApkSkill.ask()
                c.notify != null && NotifySkill.matches(q) -> NotifySkill.answer(q, c.notify)
                c.wifi != null && WifiSkill.matches(q) -> WifiSkill.answer(q, c.wifi.invoke(), c.wifiHasLocation, c.wifiWatchOn, c.setWifiWatch)
                c.device != null && ControlSkill.matches(q) -> ControlSkill.answer(q, c.device, c.touchOn)
                c.settings != null && SettingsSkill.matches(q) -> SettingsSkill.answer(q, c.settings)
                PanicSkill.matches(q) && !has("github", "repositorio") -> PanicSkill.answer(c.panicReady, c.touchOn, c.panicTotal, c.firewall?.ready == true)
                c.system != null && SystemSkill.matches(q) -> SystemSkill.answer(q, c.system.invoke())
                openApp != null -> OpenAppSkill.answer(openApp!!)
                c.trust != null && TrustSkill.matches(q) -> TrustSkill.answer(q, c.apps(), c.trust)
                c.github != null && GitHubSkill.isUsernameReply(q, question, c.lastTopic, c.github) -> GitHubSkill.answer(q, question, c.github, usernameOnly = true)
                c.github != null && GitHubSkill.matches(q, c.github.repoNames) -> GitHubSkill.answer(q, question, c.github, usernameOnly = false)
                c.weather != null && WeatherSkill.isCityReply(question, c.lastTopic, c.weather) -> WeatherSkill.answer(q, question, c.weather, cityOnly = true)
                c.weather != null && WeatherSkill.matches(q) -> try {
                    WeatherSkill.answer(q, question, c.weather)
                } catch (e: Exception) {
                    Reply("Não consegui ver o clima agora. Confira se a internet está ligada e tente de novo.")
                }
                MemorySkill.isListAlerts(q) -> MemorySkill.listAlerts(c.memory, c.tempAlert, c.charge.enabled, c.charge.limit)
                MemorySkill.isRemoveAlert(q) -> MemorySkill.removeAlert(q, c.memory)
                has("obrigad", "valeu", "vlw", "brigad", "agradec") -> thanks(c)
                word("tchau", "falou", "fui", "flw") || has("ate mais", "ate logo", "ate amanha") -> farewell()
                has("quem e voce", "quem e vc", "seu nome", "como voce se chama", "como vc se chama", "quem e o helio", "o que e o helio", "voce e quem") -> identity()
                CallSkill.matches(q, question) -> CallSkill.answer(q, question, c.calls())
                has("o que voce sabe", "o que vc sabe", "o que voce faz", "o que vc faz", "comandos", "como te uso") -> help()
                !chatty && has("resumo", "status geral", "visao geral", "check-up", "checkup", "como esta o celular", "como esta meu celular", "como ta o celular", "como ta meu celular", "como esta o aparelho", "tudo certo com o celular") -> summary(c)
                has("avise", "alerta", "notifi", "aviso") && has("temperatura", "quent", "esquent", "grau", "calor", "°") -> tempAlert(q, c)
                MemorySkill.isAlertRule(q) -> MemorySkill.alertRule(q, c.memory)
                !chatty && (DischargeSkill.isFollowUp(q, c.lastTopic) || DischargeSkill.matches(q)) -> DischargeSkill.answer(q, c)
                OptimizeSkill.isCharge(q) -> OptimizeSkill.charge(q, c.charge)
                !chatty && OptimizeSkill.isDrain(q) -> OptimizeSkill.drain(c.drainStatus(), c.hasUsage)
                !chatty && OptimizeSkill.isOptimize(q) -> OptimizeSkill.optimize(c.optimize())
                !chatty && topic != null -> MemorySkill.explain(topic!!)
                !chatty && ChartSkill.matches(q) -> ChartSkill.answer(q, c)
                !chatty && has("certificad", "protec", "bloqueio de tela", "depurac", "patch", "apps desconhecidos") -> protections(c)
                !chatty && has("suspeit", "seguran", "espiao", "espia", "virus", "malware", "hack", "invad", "perigo", "golpe") -> security(c)
                !chatty && has("duplicad", "arquivo", "antig", "limp", "lixo", "espaco", "armazen", "liberar", "memoria interna", "cheio") -> storage(c)
                !chatty && has("microfone", "camera", "localiza", "gps", "sms", "contato") -> permissions(q, c)
                !chatty && has("uso de dados", "consumo de dados", "mais dados", "dados moveis", "megas", "gigas", "franquia") -> dataUsage(c)
                !chatty && has("bateria", "carga", "autonomia", "energia", "descarreg", "acabando", "drenando") -> battery(q, c)
                !chatty && has("temperatura", "quente", "esquent", "calor", "aquecendo") -> temperature(c)
                !chatty && (word("ram") || has("memoria")) -> ram(c)
                !chatty && has("tempo de tela", "mais uso", "mais usad", "uso hoje", "vicio") -> screenTime(c)
                !chatty && has("instalad", "recente", "app novo", "apps novos") -> recent(c)
                !chatty && has("rede", "wifi", "wi-fi", "velocidade", "sinal", "internet") -> network(c)
                !chatty && has("cpu", "processador", "nucleo") -> cpu(c)
                has("que horas", "horario", "que dia", "data de hoje", "hoje e dia") -> clock()
                has("piada", "me faz rir", "algo engracado", "me alegra", "outra piada") ->
                    // nunca repete uma piada que saiu há pouco neste chat
                    Reply(com.coffeelabs.monitor.brain.ThreadLogic.fresh(Persona.jokes, c.memory.interactions, c.said), null, listOf(ChatAction("Outra piada", ChatAction.Kind.ASK, query = "outra piada")))
                has("tudo bem", "tudo bom", "como vai", "como voce esta", "como vc esta", "como vc ta", "como voce ta", "beleza") || word("e ai") -> howAreYou(c)
                has("te amo", "voce e demais", "voce e incrivel", "bom trabalho", "mandou bem") || word("top", "show") -> compliment()
                has("ajuda", "como usar") -> help()
                word("oi", "ola", "opa", "eae", "helio", "hey") || has("bom dia", "boa tarde", "boa noite") -> PerguntasSkill.withQuestion(greetBack(q, c), c)
                // continua no manual do Kotlin: "e uma lista?", "como faço um loop?"
                c.lastTopic == CodeSkill.TOPIC && CodeSkill.follows(question) -> CodeSkill.answer(q, question, c.kotlinDocs)
                // "de novo", "repete": refaz a última pergunta
                c.lastTopic != null && (word("repete", "repita", "atualiza", "atualizar") || has("de novo", "outra vez", "mais uma vez")) && q.split(' ').size <= 4 ->
                    answer(c.lastTopic, c)
                // "e amanhã?", "e a temperatura?": continua o assunto anterior
                c.lastTopic != null && q.startsWith("e ") && q.split(' ').size <= 5 ->
                    answer("${c.lastTopic} ${q.removePrefix("e ")}", c)
                else -> notUnderstood(q, c)
            }
        } catch (e: Exception) {
            report("regras", e)
            Reply("Tive um problema para ler esses dados agora. Tente de novo em alguns segundos.", failed = true)
        }
    }

    // ---------- conversa ----------

    private fun clearChat(): Reply = Reply("Conversa nova! Do que você precisa?", clear = true)

    private fun thanks(c: AssistantContext, said: String? = null): Reply {
        val b = c.live?.battery
        val tail = if (b != null && b.level <= 20 && !b.charging) " Ah, e coloca o celular para carregar: está em ${b.level}%." else ""
        val text = said ?: listOf("De nada! Estou sempre por aqui.", "Tamo junto! Estou sempre por aqui.", "Por nada! Sigo de olho.")[Math.floorMod(c.memory.interactions, 3)]
        return Reply("$text$tail")
    }

    private fun farewell(): Reply = Reply(
        listOf("Até mais! Continuo de olho no aparelho e te aviso se algo acontecer.", "Falou! Sigo de olho e te aviso se algo acontecer. 👊").random(),
    )

    private fun identity(): Reply = Reply(
        "Sou o Hélio, seu parceiro de vigia, feito pela CoffeeLabs. Moro no seu celular e cuido dele e dos seus dados. Tenho bastante acesso, e uso só pra te proteger. " +
            "Quer saber como eu tranco o que é seu? Pergunte: você é seguro?",
        ChatCard(
            "Sobre o Hélio",
            listOf(
                "Onde eu rodo" to "No seu celular",
                "Internet" to "Só pelos conectores que você liga",
                "Seus dados" to "Ficam no aparelho",
                "Cadeado" to "Chave no chip do celular",
                "Coisa séria" to "Só com a sua digital",
            ),
        ),
    )

    private fun help(): Reply = Reply(
        "Algumas coisas que você pode me pedir:",
        ChatCard(
            "Experimente dizer",
            listOf(
                "\"Resumo do celular\"" to "visão geral",
                "\"Como está a bateria?\"" to "bateria",
                "\"Tem algo suspeito?\"" to "segurança",
                "\"Abrir Instagram\"" to "abre qualquer app",
                "\"O Instagram é seguro?\"" to "raio-x de um app",
                "\"Abrir ao desbloquear\"" to "já apareço quando você desbloqueia",
                "\"Eu conheço o WhatsApp\"" to "só vigiar, sem alertas",
                "\"Modo trava\"" to "se estiver sendo invadido",
                "\"Sistema\"" to "raio-x do aparelho",
                "\"Vou instalar um app\"" to "analisa o APK antes",
                "\"Brilho 40%\"" to "brilho, volume, lanterna, não perturbe",
                "\"Esse Wi-Fi é seguro?\"" to "varredura da rede",
                "\"Guarda\"" to "o que eu vigio sozinho em redes e Bluetooth",
                "\"Cérebro do Hélio\"" to "entendo pelo sentido, no celular",
                "\"Conversa livre\"" to "converso de verdade, no celular (✨)",
                "\"Aula do Hélio\"" to "o Gemma me ensina as frases que eu não entendi (você aprova)",
                "\"Modo discreto\"" to "o que o celular mostra para fora",
                "\"Notificações do Hélio\"" to "Wi-Fi, Bluetooth, conexões, GitHub",
                "\"Varredura agora\"" to "varredura completa",
                "\"Configurações do Hélio\"" to "digital, guarda, varreduras",
                "\"Como está o clima?\"" to "previsão",
                "\"Liberar espaço\"" to "limpeza",
                "\"Quem usa o microfone?\"" to "permissões",
                "\"Me avise se passar de 42 °C\"" to "alertas",
                "\"Bloquear chamadas\"" to "ligações",
                "\"Uso da RAM nas últimas 6 horas\"" to "gráficos",
                "\"Velocidade de descarga\"" to "mA, W e % por segundo",
                "\"Monitorar meu GitHub\"" to "commits, builds e avisos",
                "\"O que é cache?\"" to "explicações",
                "\"Como criar uma lista em Kotlin?\"" to "manual de programação",
                "\"Me avise se a RAM passar de 90%\"" to "alertas seus",
                "\"Aprenda: pergunta = resposta\"" to "me ensinar",
                "\"Otimizar o celular\"" to "otimização",
                "\"Limpar conversa\"" to "recomeçar",
            ),
        ),
    )

    private fun howAreYou(c: AssistantContext, casual: String? = null): Reply {
        val s = c.live
        if (s == null) return Reply(if (casual != null) "$casual E contigo, tudo certo?" else "Tudo ótimo por aqui! E com você?")
        val issues = mutableListOf<String>()
        if (s.battery.level <= 20 && !s.battery.charging) issues.add("a bateria está em ${s.battery.level}%")
        if (s.battery.temperatureC >= 42) issues.add("o aparelho está quente")
        if (s.storage.usedFraction >= 0.9f) issues.add("o armazenamento está quase cheio")
        return if (issues.isEmpty()) {
            if (casual != null) Reply("$casual Bateria em ${s.battery.level}%, nada esquentando e tudo rodando liso. E contigo, tudo certo?")
            else Reply("Tudo ótimo! Bateria em ${s.battery.level}%, nada esquentando e tudo rodando liso. E com você?")
        } else {
            // problema de verdade: sem gíria, direto ao ponto
            Reply("Eu estou bem, mas reparei que ${issues.joinToString(" e ")}. Quer que eu te ajude com isso?", null, listOf(ChatAction("Ver resumo", ChatAction.Kind.TAB, tab = 0)))
        }
    }

    private fun compliment(): Reply = Reply(listOf("Valeu! Sigo de olho em tudo por aqui.", "Valeu! Tamo junto. 👊").random())

    private fun clock(): Reply {
        val now = Date()
        val br = Locale.forLanguageTag("pt-BR")
        val hora = SimpleDateFormat("HH:mm", br).format(now)
        val dia = SimpleDateFormat("EEEE, d 'de' MMMM", br).format(now)
        return Reply("Agora são $hora de $dia.")
    }

    /** Visão geral numa resposta só: bateria, memória, espaço e segurança. */
    private fun summary(c: AssistantContext): Reply {
        val s = c.live ?: return Reply("Ainda estou lendo os sensores. Tente de novo em um segundo.")
        val r = c.report()
        val rows = mutableListOf(
            "Bateria" to "${s.battery.level}% · ${Fmt.dec(s.battery.temperatureC)} °C",
            "Memória RAM" to "${(s.memory.usedFraction * 100).toInt()}% em uso",
            "Armazenamento" to "${Fmt.bytes(s.storage.freeBytes)} livres",
            "Rede" to s.network.type,
            "Segurança" to "${r.score}/100",
        )
        c.drainPerHour?.let { rows.add(1, "Consumo médio" to "${Fmt.dec(it)} %/h") }
        val highs = r.counts[Severity.HIGH] ?: 0
        val head = when {
            highs > 0 -> "Visão geral: tem $highs ${if (highs == 1) "alerta grave" else "alertas graves"} para ver."
            s.storage.usedFraction >= 0.9f -> "Visão geral: está tudo ok, mas o espaço está acabando."
            else -> "Visão geral: está tudo em ordem."
        }
        val actions = mutableListOf<ChatAction>()
        if (highs > 0) actions.add(ChatAction("Ver segurança", ChatAction.Kind.TAB, tab = 2))
        if (s.storage.usedFraction >= 0.75f) actions.add(ChatAction("Abrir Limpeza", ChatAction.Kind.CLEANER))
        return Reply(head, ChatCard("Resumo do celular", rows, if (highs > 0) Tone.BAD else Tone.GOOD), actions)
    }

    private fun userApps(c: AssistantContext): List<AppEntry> =
        c.apps().filter { !it.isSystem && it.packageName != c.selfPackage }

    private fun battery(q: String, c: AssistantContext): Reply {
        val b = c.live?.battery ?: return Reply("Ainda estou lendo a bateria. Tente de novo em um segundo.")
        val rows = mutableListOf(
            "Nível" to "${b.level}%",
            "Estado" to b.status,
            "Temperatura" to "${Fmt.dec(b.temperatureC)} °C",
            "Saúde" to b.health,
        )
        val drain = c.drainPerHour
        if (drain != null) rows.add("Consumo médio" to "${Fmt.dec(drain)} %/h")
        if (!b.charging && drain != null && drain > 0.05) {
            rows.add("Autonomia estimada" to Fmt.duration((b.level / drain * HOUR).toLong()))
        }
        val actions = listOf(ChatAction("Uso de bateria por app", ChatAction.Kind.BATTERY_USAGE))
        val asksWhy = listOf("por que", "porque", "rapido", "gastando", "acabando", "drenando").any { it in q }
        if (asksWhy && c.hasUsage) {
            val top = userApps(c).filter { it.foregroundMs24h > 0 }.sortedByDescending { it.foregroundMs24h }.take(4)
            if (top.isNotEmpty()) {
                return Reply(
                    "O Android não deixa um app ver a bateria gasta por outro, mas o tempo de tela mostra quem mais trabalhou nas últimas 24 h:",
                    ChatCard("Mais tempo de tela", top.map { it.label to Fmt.duration(it.foregroundMs24h) }),
                    actions,
                )
            }
        }
        val mood = when {
            b.temperatureC >= 42 -> "A bateria está quente; vale dar uma pausa."
            b.level <= 20 && !b.charging -> "Está acabando; bom momento para carregar."
            else -> "Tudo normal por aqui."
        }
        return Reply(mood, ChatCard("Bateria agora", rows, if (b.healthGood) Tone.NEUTRAL else Tone.BAD), actions)
    }

    private fun temperature(c: AssistantContext): Reply {
        val s = c.live ?: return Reply("Ainda estou lendo os sensores.")
        val hot = s.battery.temperatureC >= 42 || s.thermal.level >= 3
        return Reply(
            if (hot) "Está quente. Tire da capinha e pause jogos ou carregamento rápido." else "Temperatura tranquila. Se quiser, diga \"me avise se passar de 42 °C\" e eu crio um alerta.",
            ChatCard(
                "Temperatura",
                listOf(
                    "Bateria" to "${Fmt.dec(s.battery.temperatureC)} °C",
                    "Estado térmico" to s.thermal.status,
                    "Alerta atual" to "acima de ${c.tempAlert} °C",
                ),
                if (hot) Tone.BAD else Tone.NEUTRAL,
            ),
        )
    }

    private fun tempAlert(q: String, c: AssistantContext): Reply {
        val n = Regex("(\\d{2})").find(q)?.value?.toIntOrNull()?.takeIf { it in 30..60 } ?: 42
        c.setTempAlert(n)
        return Reply(
            "Combinado. Vou te notificar se a bateria passar de $n °C.",
            ChatCard(
                "Alerta criado",
                listOf("Quando" to "Bateria acima de $n °C", "Como" to "Notificação (checagem a cada ~15 min)"),
                Tone.GOOD,
            ),
        )
    }

    private fun ram(c: AssistantContext): Reply {
        val m = c.live?.memory ?: return Reply("Ainda estou lendo a memória.")
        return Reply(
            if (m.lowMemory) "A RAM está apertada; o Android está fechando apps em segundo plano." else "RAM tranquila.",
            ChatCard(
                "Memória RAM",
                listOf(
                    "Em uso" to "${(m.usedFraction * 100).toInt()}% · ${Fmt.bytes(m.usedBytes)}",
                    "Livre" to Fmt.bytes(m.availBytes),
                    "Total" to Fmt.bytes(m.totalBytes),
                ),
                if (m.lowMemory) Tone.BAD else Tone.NEUTRAL,
            ),
        )
    }

    private fun storage(c: AssistantContext): Reply {
        val st = c.live?.storage
        val rows = mutableListOf<Pair<String, String>>()
        val clean = c.clean
        if (clean != null) {
            rows.add("Duplicados" to Fmt.bytes(clean.dupBytes))
            rows.add("Sem alteração há 6+ meses" to Fmt.bytes(clean.oldBytes))
        } else {
            rows.add("Duplicados e antigos" to "toque em Abrir Limpeza")
        }
        if (c.hasUsage) {
            val now = System.currentTimeMillis()
            val unused = userApps(c).filter { a ->
                val last = a.lastUsed ?: 0L
                now - a.firstInstall > 30 * DAY && (last == 0L || now - last > 30 * DAY)
            }
            rows.add("Apps parados há 30+ dias" to "${unused.size} · ${Fmt.bytes(unused.sumOf { it.sizeBytes ?: 0L })}")
        }
        val head = if (st != null) "Você tem ${Fmt.bytes(st.freeBytes)} livres de ${Fmt.bytes(st.totalBytes)}." else "Vamos ver onde dá para liberar espaço."
        return Reply(
            head,
            ChatCard("Onde dá para liberar", rows),
            listOf(ChatAction("Abrir Limpeza", ChatAction.Kind.CLEANER), ChatAction("Apps parados", ChatAction.Kind.TAB, tab = 4)),
        )
    }

    private fun permissions(q: String, c: AssistantContext): Reply {
        val (label, perms) = when {
            "microfone" in q -> "microfone" to setOf(Manifest.permission.RECORD_AUDIO)
            "camera" in q -> "câmera" to setOf(Manifest.permission.CAMERA)
            "sms" in q -> "seus SMS" to setOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
            "contato" in q -> "seus contatos" to setOf(Manifest.permission.READ_CONTACTS)
            else -> "sua localização" to setOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            )
        }
        val list = userApps(c).filter { a -> a.granted.any { it in perms } }.sortedBy { it.label.lowercase() }
        if (list.isEmpty()) return Reply("Nenhum app instalado por você tem acesso a $label agora.")
        return Reply(
            "${list.size} ${if (list.size == 1) "app tem" else "apps têm"} acesso a $label agora:",
            ChatCard(
                "Acesso a $label",
                list.take(8).map { it.label to (if (it.sideloaded) "fora da loja" else Stores.name(it.installer)) },
                if (list.any { it.sideloaded || !it.hasLauncher }) Tone.BAD else Tone.NEUTRAL,
            ),
            listOf(ChatAction("Abrir Apps", ChatAction.Kind.TAB, tab = 1)),
        )
    }

    private fun dataUsage(c: AssistantContext): Reply {
        if (!c.hasUsage) return Reply("Para ver os dados por app, libere o \"Acesso ao uso\" para o Hélio.", null, listOf(ChatAction("Liberar acesso", ChatAction.Kind.FIX, fix = FixAction.USAGE_ACCESS)))
        val top = userApps(c).filter { (it.dataBytes7d ?: 0L) > 0L }.sortedByDescending { it.dataBytes7d ?: 0L }.take(5)
        if (top.isEmpty()) return Reply("Nenhum app seu usou dados nos últimos 7 dias.")
        return Reply(
            "Quem mais usou internet nos últimos 7 dias (Wi-Fi + móvel):",
            ChatCard("Dados em 7 dias", top.map { it.label to Fmt.bytes(it.dataBytes7d) }),
            listOf(ChatAction("Abrir Apps", ChatAction.Kind.TAB, tab = 1)),
        )
    }

    private fun screenTime(c: AssistantContext): Reply {
        if (!c.hasUsage) return Reply("Preciso do \"Acesso ao uso\" para medir o tempo de tela.")
        val top = userApps(c).filter { it.foregroundMs24h > 0 }.sortedByDescending { it.foregroundMs24h }.take(5)
        if (top.isEmpty()) return Reply("Ainda não há tempo de tela registrado hoje.")
        return Reply(
            "Seus apps mais usados nas últimas 24 h:",
            ChatCard("Tempo de tela", top.map { it.label to Fmt.duration(it.foregroundMs24h) }),
        )
    }

    private fun recent(c: AssistantContext): Reply {
        val now = System.currentTimeMillis()
        val list = userApps(c).filter { now - it.firstInstall < 7 * DAY }.sortedByDescending { it.firstInstall }
        if (list.isEmpty()) return Reply("Nenhum app novo nos últimos 7 dias.")
        return Reply(
            "Instalados nos últimos 7 dias:",
            ChatCard(
                "Apps novos",
                list.take(8).map { it.label to "${Fmt.date(it.firstInstall)} · ${Stores.name(it.installer)}" },
                if (list.any { it.sideloaded }) Tone.BAD else Tone.NEUTRAL,
            ),
            listOf(ChatAction("Ver segurança", ChatAction.Kind.TAB, tab = 2)),
        )
    }

    private fun network(c: AssistantContext): Reply {
        val s = c.live ?: return Reply("Ainda estou lendo a rede.")
        val n = s.network
        val rows = mutableListOf(
            "Conexão" to n.type,
            "Download agora" to Fmt.speed(s.rxBytesPerSec),
            "Upload agora" to Fmt.speed(s.txBytesPerSec),
            "VPN" to if (n.vpn) "Ativa" else "Inativa",
        )
        n.signalDbm?.let { rows.add("Sinal" to "$it dBm") }
        return Reply(if (n.connected) "Você está conectado por ${n.type}." else "Sem conexão agora.", ChatCard("Rede", rows))
    }

    private fun cpu(c: AssistantContext): Reply {
        val s = c.live ?: return Reply("Ainda estou lendo o processador.")
        return Reply(
            "Processador sob controle.",
            ChatCard(
                "Processador",
                listOf(
                    "Chip" to s.cpu.soc.ifBlank { "—" },
                    "Núcleos" to "${s.cpu.cores}",
                    "Estado térmico" to s.thermal.status,
                ),
            ),
        )
    }

    /** "Proteções do celular": bloqueio, patch, depuração, instaladores e certificados. */
    private fun protections(c: AssistantContext): Reply {
        val r = c.report()
        val bad = r.checks.filter { !it.ok }
        val head = when {
            r.checks.isEmpty() -> "Ainda não consegui checar as proteções. Peça \"tem algo suspeito?\" para eu fazer a varredura agora."
            bad.isEmpty() -> "Todas as ${r.checks.size} proteções básicas estão ok."
            else -> "${r.checks.size - bad.size} de ${r.checks.size} proteções ok. Vale ajustar: ${bad.joinToString { it.title.lowercase() }}."
        }
        val actions = mutableListOf(ChatAction("Ver segurança", ChatAction.Kind.TAB, tab = 2))
        bad.firstOrNull { it.action != FixAction.NONE }?.let {
            actions.add(ChatAction(it.action.label, ChatAction.Kind.FIX, fix = it.action, pkg = it.packageName))
        }
        val card = if (r.checks.isEmpty()) null else ChatCard(
            "Proteções do celular",
            r.checks.map { it.title to if (it.ok) "ok" else "atenção" },
            if (bad.any { it.id == "certs" || it.id == "lock" }) Tone.BAD else if (bad.isEmpty()) Tone.GOOD else Tone.NEUTRAL,
        )
        return Reply(head, card, actions)
    }

    private fun security(c: AssistantContext): Reply {
        val r = c.report()
        val relevant = r.findings.filter { it.severity != Severity.INFO }
        val head = when {
            r.score >= 80 -> "Tudo tranquilo. Pontuação ${r.score}/100."
            r.score >= 50 -> "Tem alguns pontos de atenção. Pontuação ${r.score}/100."
            else -> "Atenção: encontrei coisas sérias. Pontuação ${r.score}/100."
        }
        if (relevant.isEmpty()) return Reply(head, null, listOf(ChatAction("Ver segurança", ChatAction.Kind.TAB, tab = 2)))
        val actions = mutableListOf(ChatAction("Ver segurança", ChatAction.Kind.TAB, tab = 2))
        relevant.firstOrNull { it.severity == Severity.HIGH && it.action != FixAction.NONE }?.let { f ->
            actions.add(ChatAction(f.action.label, ChatAction.Kind.FIX, fix = f.action, pkg = f.packageName, danger = f.action == FixAction.UNINSTALL))
        }
        // pergunta se você conhece o primeiro app suspeito; se sim, ele vira "conhecido"
        val ask = TrustSkill.firstUnknown(r)
        val askText = ask?.let { f ->
            val label = c.apps().firstOrNull { it.packageName == f.packageName }?.label ?: f.packageName!!
            actions.add(0, ChatAction("Conheço o $label", ChatAction.Kind.TRUST, pkg = f.packageName))
            actions.add(1, ChatAction("Não conheço", ChatAction.Kind.DISTRUST, pkg = f.packageName, danger = true))
            " Você conhece o $label (${f.title.substringBefore(':').lowercase()})? Se for seu, eu paro de avisar e só fico vigiando."
        }.orEmpty()
        return Reply(
            head + askText,
            ChatCard(
                "Principais alertas",
                relevant.take(4).map { it.title to it.severity.label },
                if (relevant.any { it.severity == Severity.HIGH }) Tone.BAD else Tone.NEUTRAL,
            ),
            actions,
        )
    }
}
