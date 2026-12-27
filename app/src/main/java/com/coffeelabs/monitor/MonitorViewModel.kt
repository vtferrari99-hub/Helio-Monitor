package com.coffeelabs.monitor

import androidx.compose.ui.graphics.asImageBitmap
import com.coffeelabs.monitor.guard.HelioTouch.Task as TouchTask
import com.coffeelabs.monitor.data.FixAction as Fx
import android.content.Intent
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.assistant.Reply
import com.coffeelabs.monitor.assistant.PanicSkill
import com.coffeelabs.monitor.assistant.TrustSkill
import com.coffeelabs.monitor.assistant.TrustAccess
import com.coffeelabs.monitor.data.TrustStore
import com.coffeelabs.monitor.assistant.WeatherAccess
import com.coffeelabs.monitor.github.VisitGuard
import com.coffeelabs.monitor.github.VisitEvent
import com.coffeelabs.monitor.github.GitHubWatcher
import com.coffeelabs.monitor.github.GitHubStore
import com.coffeelabs.monitor.github.GitHubException
import com.coffeelabs.monitor.github.GitHubClient
import com.coffeelabs.monitor.assistant.GitHubAccess
import com.coffeelabs.monitor.assistant.ChatChart
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.data.dataByUid
import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.brain.Knowledge
import com.coffeelabs.monitor.assistant.ChargeAccess
import com.coffeelabs.monitor.optimize.Optimizer
import com.coffeelabs.monitor.optimize.OptReport
import com.coffeelabs.monitor.optimize.DrainWatch
import com.coffeelabs.monitor.optimize.ChargeGuard
import com.coffeelabs.monitor.assistant.ChatAction
import com.coffeelabs.monitor.calls.CallStore
import com.coffeelabs.monitor.assistant.CallsAccess
import android.app.Application
import android.content.Context
import android.net.TrafficStats
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.coffeelabs.monitor.assistant.Assistant
import com.coffeelabs.monitor.assistant.AssistantContext
import com.coffeelabs.monitor.assistant.ChatMessage
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.AppInventory
import com.coffeelabs.monitor.data.CleanScan
import com.coffeelabs.monitor.data.EventRow
import com.coffeelabs.monitor.data.FileCleaner
import com.coffeelabs.monitor.data.FileKind
import com.coffeelabs.monitor.data.HistoryDb
import com.coffeelabs.monitor.data.HistoryStats
import com.coffeelabs.monitor.data.LiveSnapshot
import com.coffeelabs.monitor.data.Perms
import com.coffeelabs.monitor.data.Sample
import com.coffeelabs.monitor.data.ScanProgress
import com.coffeelabs.monitor.data.SecurityReport
import com.coffeelabs.monitor.data.SecurityScanner
import com.coffeelabs.monitor.data.StorageAccess
import com.coffeelabs.monitor.data.SystemReader
import com.coffeelabs.monitor.data.TrashItem
import com.coffeelabs.monitor.util.HOUR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PermState(
    val usageAccess: Boolean = true,
    val notifications: Boolean = true,
    val batteryUnrestricted: Boolean = true,
    val storage: Boolean = true,
)

data class HistoryData(
    val rangeHours: Int,
    val samples: List<Sample>,
    val events: List<EventRow>,
    val drainPerHour: Double?,
    val estRemainingMs: Long?,
    val maxTemp: Double?,
    val avgRamPct: Double?,
)

/** Estado da limpeza de arquivos. */
data class CleanState(
    val scanning: Boolean = false,
    val progress: ScanProgress? = null,
    val result: CleanScan? = null,
    val dupSelected: Set<String> = emptySet(),
    val oldSelected: Set<String> = emptySet(),
    val trash: List<TrashItem> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
)

/** Um chat na lista da tela. */
data class RoomInfo(val id: String, val name: String, val about: String, val facts: Int, val lines: Int, val current: Boolean)

/** Aba GitHub, como a tela vê. [stale] = sem conexão: [data] é a última leitura guardada. */
/**
 * Gavetas (cofre de arquivos do Storage). [panic] = trancado pela trava de pânico; [unlocked] = você já passou a digital;
 * [drawer] = gaveta aberta (null = lista das gavetas); [busy] = trabalho em andamento; [note] = último recado.
 */
data class VaultUi(
    val panic: Boolean,
    val unlocked: Boolean = false,
    val index: com.coffeelabs.monitor.store.VaultIndex? = null,
    val drawer: Long? = null,
    val busy: String? = null,
    val note: String? = null,
    val free: Long = 0,
    /** Backup das Gavetas no Drive (null = ainda não leu). */
    val backup: com.coffeelabs.monitor.store.VaultBackup.State? = null,
    /** Arquivos do índice que ainda não estão no celular (restauração pela metade). */
    val missing: Int = 0,
    /** 1.57.0: arquivo indo para o WhatsApp (a animação está na tela). */
    val sending: VaultSending? = null,
    /** 1.107.0: a pergunta "de qual app?" de "Exportar imagens do aparelho" (null = fechada). */
    val pull: PhotoPullUi? = null,
    /** 1.107.0: o Hélio está trazendo as imagens de um app (a tela mostra o "Parar"). */
    val pulling: Boolean = false,
)

/**
 * "Exportar imagens do aparelho" (1.107.0): a lista de apps para escolher. [loading] = ainda lendo o aparelho;
 * [needAccess] = falta o acesso aos arquivos; [error] = não deu para listar.
 */
data class PhotoPullUi(
    val loading: Boolean = false,
    val sources: List<com.coffeelabs.monitor.data.PhotoSource> = emptyList(),
    val needAccess: Boolean = false,
    val error: String? = null,
)

/** Arquivo das Gavetas indo para o WhatsApp. [ready] = a cópia temporária já está pronta. */
data class VaultSending(val item: Long, val name: String, val photo: Boolean, val ready: Boolean = false)

/** Aba Notificações. [granted] = o Android já deixou o Hélio ver as notificações. [locked] = trancada pela trava de pânico. */
/** Barra de download de modelo: o que está fazendo, a % e o detalhe ("1,2 de 2,6 GB"). */
data class DownloadUi(val label: String, val percent: Int, val detail: String)

data class NotifUi(
    val granted: Boolean,
    val locked: Boolean,
    val book: com.coffeelabs.monitor.data.NotifBook,
    /** Avisos do próprio Hélio nas últimas 24 h (mais novo primeiro). */
    val alerts: List<com.coffeelabs.monitor.brain.HelioAlert> = emptyList(),
    /** Aviso em destaque (você tocou na notificação dele). */
    val focus: com.coffeelabs.monitor.brain.HelioAlert? = null,
)

data class GhPanelUi(
    val tab: com.coffeelabs.monitor.github.GhTab,
    val loading: Boolean,
    val data: com.coffeelabs.monitor.github.GhPanelData?,
    val error: String?,
    val repos: List<String>,
    val repo: String?,
    val stale: Boolean,
    /** Resposta do Hélio a algo que você falou com a aba aberta: aparece no balão da aba, sem sair dela. */
    val said: ChatMessage? = null,
)

/** O "não era isso" e os palpites esperam a sua resposta por até 10 minutos. */
private const val PENDING_TTL = 10 * 60_000L

/**
 * Tela de configurações (1.37.0). [name] = como o Hélio te chama; [owner] = e-mail do dono (login do Google), se houver.
 * [driveEmail] = a conta ativa do Drive, perguntada ao Google quando você toca em "Verificar conta" ([driveChecked] = já perguntou).
 */
data class SettingsState(
    val name: String?, val driveOn: Boolean, val driveLast: Long, val owner: String?,
    /** Fundo escolhido (id de [com.coffeelabs.monitor.ui.kit.Backdrop]). */
    val backdrop: String = com.coffeelabs.monitor.ui.kit.Backdrop.SPACE.id,
    val checking: Boolean = false, val driveChecked: Boolean = false, val driveEmail: String? = null, val driveError: String? = null,
)

/** Chats separados, como a tela vê. */
data class RoomsUi(
    val rooms: List<RoomInfo>, val name: String, val general: Boolean, val facts: List<String>, val locked: Boolean,
    /** 1.0.0: as últimas conversas do chat aberto (a mais nova primeiro). */
    val past: List<com.coffeelabs.monitor.brain.PastTalk> = emptyList(),
)

/** Nomes de fábrica das abas fixas (dá para mudar com a caneta). */
/** Aba Segundo plano. [scanning] = teste de portas em andamento (0–100). */
data class BgUi(
    val loading: Boolean = false,
    val usage: Boolean = true,
    val system: Boolean = false,
    val apps: List<Pair<com.coffeelabs.monitor.data.BgLogic.App, com.coffeelabs.monitor.data.BgLogic.Verdict>> = emptyList(),
    val report: String? = null,
    /** (porta, texto) do último teste de portas. */
    val ports: List<Pair<Int, String>> = emptyList(),
    val portsTime: Long = 0L,
    val scanning: Int? = null,
    val events: List<com.coffeelabs.monitor.data.CamMicLogic.Event> = emptyList(),
    val note: String? = null,
    val now: Long = 0L,
)

/** Aba APIs › Validar app. [results] = porta → "✓ funcionou" / "✗ motivo". */
data class ApiProbe(
    val query: String = "",
    val pkg: String? = null,
    val label: String? = null,
    val doors: List<String> = emptyList(),
    val callable: Set<String> = emptySet(),
    val results: Map<String, String> = emptyMap(),
    val note: String? = null,
    val busy: String? = null,
    /** Todas as portas abertas do app, com o risco (as que o Hélio não chama ficam só para ver). */
    val ports: List<com.coffeelabs.monitor.data.PortsLogic.Port> = emptyList(),
)

val TAB_DEFAULTS = linkedMapOf("notifs" to "Notificações", "vault" to "Gavetas", "apis" to "Conectores", "bg" to "Segundo plano")

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val reader = SystemReader(ctx)
    private val inventory = AppInventory(ctx)
    private val scanner = SecurityScanner(ctx)
    private val cleaner = FileCleaner(ctx)
    private val db = HistoryDb.get(ctx)
    private val uiPrefs = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val assistantPrefs = ctx.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    private val appsMutex = Mutex()

    // ---------- tema ----------
    private val _dark = MutableStateFlow(uiPrefs.getBoolean("dark", true))
    val dark: StateFlow<Boolean> = _dark

    /** 1.37.0: fundo do Hélio (original ou espaço), escolhido nas configurações. A cena lê de [com.coffeelabs.monitor.ui.kit.SceneStyle]. */
    private var backdrop = com.coffeelabs.monitor.ui.kit.Backdrop.of(uiPrefs.getString("fundo", null))
        // 2.10.0: a foto foi escolhida como fundo, mas a imagem não está mais no aparelho: volta para a noite
        .let { if (it == com.coffeelabs.monitor.ui.kit.Backdrop.PHOTO && !com.coffeelabs.monitor.ui.kit.PhotoBack.exists(ctx)) com.coffeelabs.monitor.ui.kit.Backdrop.ORIGINAL else it }
        .also {
            com.coffeelabs.monitor.ui.kit.SceneStyle.photo = it == com.coffeelabs.monitor.ui.kit.Backdrop.PHOTO
            com.coffeelabs.monitor.ui.kit.SceneStyle.space = it == com.coffeelabs.monitor.ui.kit.Backdrop.SPACE
            com.coffeelabs.monitor.ui.kit.SceneStyle.rain = it == com.coffeelabs.monitor.ui.kit.Backdrop.RAIN
            com.coffeelabs.monitor.ui.kit.SceneStyle.hole = it == com.coffeelabs.monitor.ui.kit.Backdrop.HOLE
        }


    /**
     * 1.47.0: velocidade do que o Hélio move quando o teclado abre e fecha (Configurações → Teclado). Fica só neste
     * celular, nas preferências do app.
     */
    private val _keyboardPace = MutableStateFlow(
        com.coffeelabs.monitor.ui.KeyboardPace.Pace(
            com.coffeelabs.monitor.ui.KeyboardPace.clamp(uiPrefs.getInt("teclado_abrir_ms", com.coffeelabs.monitor.ui.KeyboardPace.OPEN_DEFAULT)),
            com.coffeelabs.monitor.ui.KeyboardPace.clamp(uiPrefs.getInt("teclado_fechar_ms", com.coffeelabs.monitor.ui.KeyboardPace.CLOSE_DEFAULT)),
        ),
    )
    val keyboardPace: StateFlow<com.coffeelabs.monitor.ui.KeyboardPace.Pace> = _keyboardPace

    /** Muda a velocidade de abrir e de fechar (vale na hora e fica guardada). */
    fun settingsKeyboard(openMs: Int, closeMs: Int) {
        val p = com.coffeelabs.monitor.ui.KeyboardPace.Pace(com.coffeelabs.monitor.ui.KeyboardPace.clamp(openMs), com.coffeelabs.monitor.ui.KeyboardPace.clamp(closeMs))
        _keyboardPace.value = p
        uiPrefs.edit().putInt("teclado_abrir_ms", p.openMs).putInt("teclado_fechar_ms", p.closeMs).apply()
    }

    /** 1.36.0: anoitecer, a hora entre o dia e a noite (escuro por baixo, com o céu alaranjado). */
    private val _dusk = MutableStateFlow(uiPrefs.getBoolean("dark", true) && uiPrefs.getBoolean("dusk", false))
    val dusk: StateFlow<Boolean> = _dusk

    /**
     * 1.52.0: o seletor único anda sempre na mesma ordem: dia → anoitecer → noite → espaço → dia.
     * O fundo (original ou espaço) deixou as Configurações: o espaço é a parada depois da noite.
     */
    fun toggleTheme() {
        val now = com.coffeelabs.monitor.ui.theme.ThemeLook.of(
            com.coffeelabs.monitor.ui.theme.ThemePhase.of(_dark.value, _dusk.value),
            backdrop == com.coffeelabs.monitor.ui.kit.Backdrop.SPACE,
            backdrop == com.coffeelabs.monitor.ui.kit.Backdrop.RAIN,
            backdrop == com.coffeelabs.monitor.ui.kit.Backdrop.HOLE,
            backdrop == com.coffeelabs.monitor.ui.kit.Backdrop.PHOTO,
        )
        // 1.88.0: na ordem arrumada no chat Fundos (pulando os desligados)
        showLook(com.coffeelabs.monitor.ui.theme.LookOrder.next(now, com.coffeelabs.monitor.ui.theme.LookOrderNow.state))
    }

    /** 2.10.0: vai direto para um visual (o botão de visual anda um passo; escolher a foto leva direto para ela). */
    fun showLook(look: com.coffeelabs.monitor.ui.theme.ThemeLook) {
        backdrop = when {
            look.photo -> com.coffeelabs.monitor.ui.kit.Backdrop.PHOTO
            look.space -> com.coffeelabs.monitor.ui.kit.Backdrop.SPACE
            look.rain -> com.coffeelabs.monitor.ui.kit.Backdrop.RAIN
            look.hole -> com.coffeelabs.monitor.ui.kit.Backdrop.HOLE
            else -> com.coffeelabs.monitor.ui.kit.Backdrop.ORIGINAL
        }
        com.coffeelabs.monitor.ui.kit.SceneStyle.space = look.space
        com.coffeelabs.monitor.ui.kit.SceneStyle.rain = look.rain
        com.coffeelabs.monitor.ui.kit.SceneStyle.hole = look.hole
        com.coffeelabs.monitor.ui.kit.SceneStyle.photo = look.photo
        _dark.value = look.phase.dark
        _dusk.value = look.phase.dusk
        uiPrefs.edit().putBoolean("dark", look.phase.dark).putBoolean("dusk", look.phase.dusk).putString("fundo", backdrop.id).apply()
    }

    // ---------- ao vivo ----------
    private val _live = MutableStateFlow<LiveSnapshot?>(null)
    val live: StateFlow<LiveSnapshot?> = _live

    private val _perms = MutableStateFlow(PermState())
    val perms: StateFlow<PermState> = _perms

    // ---------- apps e segurança ----------
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps
    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading

    private val _report = MutableStateFlow<SecurityReport?>(null)
    val report: StateFlow<SecurityReport?> = _report
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    // ---------- histórico ----------
    private val _history = MutableStateFlow<HistoryData?>(null)
    val history: StateFlow<HistoryData?> = _history
    private var historyHours = 24
    private val _drain = MutableStateFlow<Double?>(null)
    val drain: StateFlow<Double?> = _drain

    // ---------- assistente ----------
    /** O Hélio acabou de perguntar como te chamar: a próxima fala pode ser o nome (só nesta sessão; a pergunta é uma vez). */
    @Volatile private var nameWaiting = false
    private val _chat = MutableStateFlow(openingReply().let { listOf(ChatMessage(0, false, it.text, it.card, it.actions)) })
    val chat: StateFlow<List<ChatMessage>> = _chat

    /**
     * Primeira fala do chat (1.36.0). Sem nome, na primeira vez o Hélio pergunta como te chamar (uma vez só);
     * depois disso cumprimenta pelo nome, com a hora do dia.
     */
    private fun openingReply(): Reply {
        val name = sealedGet("nome_usuario")
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        if (name == null && !assistantPrefs.getBoolean("nome_perguntado", false)) {
            assistantPrefs.edit().putBoolean("nome_perguntado", true).apply()
            nameWaiting = true
            return Reply(com.coffeelabs.monitor.assistant.Persona.opening(hour) + " Antes de começar: como você quer que eu te chame? Pode ser só o primeiro nome.")
        }
        nameWaiting = false // a pergunta não voltou a aparecer: não guarda espera de nome escondida
        return Assistant.greeting(hour, name)
    }

    /** Acesso ao nome guardado no celular. A espera só vale no chat Geral, onde a pergunta apareceu. */
    private fun nameAccess(inGeneral: Boolean) = com.coffeelabs.monitor.assistant.NameSkill.Access(
        name = sealedGet("nome_usuario"),
        waiting = nameWaiting && inGeneral,
        save = { n -> sealedPut("nome_usuario", n); nameWaiting = false },
        setWaiting = { w -> nameWaiting = w },
    )

    // ---------- o guia: Hélio (1.44.0) ----------
    // Só a contagem de quais chats e abas você abre e em que parte do dia; fica nas preferências privadas do app.
    private fun guiaState() = com.coffeelabs.monitor.brain.Guia.parse(sealedGet("guia_uso"))
    private fun guiaSave(s: com.coffeelabs.monitor.brain.Guia.State) { sealedPut("guia_uso", com.coffeelabs.monitor.brain.Guia.text(s)) }

    // ---------- preferências trancadas (1.50.0) ----------
    // O nome do dono e a contagem do Hélio passam a ficar trancados com uma chave do chip de segurança, como as
    // conversas. Ninguém lê o valor guardado, nem copiando o arquivo do app para outro aparelho.
    private val prefSealer by lazy { com.coffeelabs.monitor.data.KeystoreSealer("helio_prefs") }

    /** Lê um valor trancado. Se ainda estiver aberto (versão antiga), tranca na hora e apaga o aberto. */
    private fun sealedGet(key: String): String? {
        assistantPrefs.getString("$key.c", null)?.let { enc ->
            return runCatching {
                String(prefSealer.open(android.util.Base64.decode(enc, android.util.Base64.NO_WRAP), key.toByteArray()), Charsets.UTF_8)
            }.getOrNull()
        }
        val plain = assistantPrefs.getString(key, null) ?: return null
        sealedPut(key, plain)
        return plain
    }

    /** Grava trancado (null apaga). Se o chip não responder, não grava nada aberto. */
    private fun sealedPut(key: String, value: String?) {
        if (value == null) { assistantPrefs.edit().remove(key).remove("$key.c").apply(); return }
        val enc = runCatching {
            android.util.Base64.encodeToString(prefSealer.seal(value.toByteArray(Charsets.UTF_8), key.toByteArray()), android.util.Base64.NO_WRAP)
        }.getOrNull() ?: return
        assistantPrefs.edit().remove(key).putString("$key.c", enc).apply()
    }
    private fun guiaHour() = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    private fun guiaDay(): Int { val now = System.currentTimeMillis(); return ((now + java.util.TimeZone.getDefault().getOffset(now)) / 86_400_000L).toInt() }
    private fun guiaAccess() = com.coffeelabs.monitor.assistant.GuiaSkill.Access({ guiaState() }, { guiaSave(it) }, guiaHour(), guiaDay())

    /** Você abriu um chat ou uma aba: o Hélio anota (se estiver observando). Nunca quebra a abertura. */
    private fun guiaSeen(id: String) {
        runCatching {
            val s = guiaState()
            val next = com.coffeelabs.monitor.brain.Guia.record(s, id, guiaHour(), guiaDay())
            if (next !== s) guiaSave(next)
        }
    }

    /**
     * Ao abrir o Hélio: se você tem um costume nesta parte do dia, o Hélio sopra para o Hélio, que avisa no balão.
     * No máximo uma vez por parte do dia. Só a frase aparece; nada abre sozinho.
     */
    fun guiaHint() {
        runCatching {
            val s = guiaState()
            if (!s.on || !book.inGeneral) return
            val hour = guiaHour()
            val day = guiaDay()
            val period = com.coffeelabs.monitor.brain.Guia.Period.of(hour)
            val stamp = day.toString() + ":" + period.ordinal
            if (assistantPrefs.getString("guia_dica", null) == stamp) return
            val p = com.coffeelabs.monitor.brain.Guia.habit(s, hour, day) ?: return
            assistantPrefs.edit().putString("guia_dica", stamp).apply()
            com.coffeelabs.monitor.guard.HelioNotices.add(ctx, "guia", "", com.coffeelabs.monitor.brain.Guia.hint(p, period), 0)
        }
    }

    private val _thinking = MutableStateFlow(false)
    val thinking: StateFlow<Boolean> = _thinking

    /** Download de modelo em andamento (barra com a % embaixo do estado do Hélio). null = nada baixando. */
    private val _download = MutableStateFlow<DownloadUi?>(null)
    val download: StateFlow<DownloadUi?> = _download
    @Volatile private var downloadWatch: kotlinx.coroutines.Job? = null

    /** Acompanha o download dos modelos do cérebro, uma vez por segundo, até terminar. */
    private fun watchDownloads() {
        if (downloadWatch?.isActive == true) return
        downloadWatch = viewModelScope.launch {
            delay(300)
            while (true) {
                val t = com.coffeelabs.monitor.brain.TalkBrain
                val e = com.coffeelabs.monitor.brain.SenseBrain
                val ui = when {
                    t.installing -> DownloadUi(
                        when (t.phase) { "conferindo" -> "Conferindo a conversa livre"; "copiando" -> "Trazendo a conversa livre para o Hélio"; else -> "Baixando a conversa livre" },
                        t.progress.coerceIn(0, 100),
                        if (t.phase == "conferindo") "digital SHA-256" else "${com.coffeelabs.monitor.brain.TalkLogic.gb(t.bytes)} de ${com.coffeelabs.monitor.brain.TalkLogic.gb(com.coffeelabs.monitor.brain.TalkBrain.SIZE)} GB",
                    )
                    e.installing -> DownloadUi("Baixando o cérebro", e.progress.coerceIn(0, 100), "165 MB")
                    else -> null
                }
                _download.value = ui
                if (ui == null) break
                delay(1000)
            }
        }
    }
    private var msgId = 1L

    // ---------- chats separados (cada um com as próprias falas e lembranças) ----------
    private val bookLock = Any()
    @Volatile private var roomsLocked = runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false)
    @Volatile private var book: com.coffeelabs.monitor.brain.ChatBook =
        if (roomsLocked) com.coffeelabs.monitor.brain.ChatBook.fresh() else com.coffeelabs.monitor.brain.ChatVault.load(ctx)
    /** Falas com id até aqui já foram guardadas (ou não são para guardar). */
    private var savedUpTo = 0L
    private val toSave = MutableStateFlow<com.coffeelabs.monitor.brain.ChatBook?>(null)
    private fun roomsUi(): RoomsUi {
        val b = book
        return RoomsUi(
            b.rooms.map { RoomInfo(it.id, it.name, it.about, it.facts.size, it.log.size, it.id == b.room.id) },
            b.room.name, b.inGeneral, b.room.facts, roomsLocked,
            if (roomsLocked) emptyList() else b.room.past,
        )
    }
    private val _rooms = MutableStateFlow(roomsUi())
    val rooms: StateFlow<RoomsUi> = _rooms

    /** Troca o livro de chats; trancado, nada vai para o arquivo. Chame com o bookLock. */
    private fun setBook(b: com.coffeelabs.monitor.brain.ChatBook) {
        book = b
        if (!roomsLocked) toSave.value = b
        _rooms.value = roomsUi()
    }

    /** Caneta da lista de chats: muda o nome de um chat. Devolve o motivo se não mudou. */
    fun renameRoom(id: String, name: String): String? {
        if (roomsLocked) return "As memórias estão trancadas. Destranque para mudar o nome."
        val (next, why) = synchronized(bookLock) { book.rename(id, name) }
        if (next == null) return why ?: "Não consegui mudar o nome."
        applyRooms(next)
        return null
    }

    // ---------- nomes das abas (GitHub, Notificações, Gavetas): você escolhe ----------
    private val tabPrefs by lazy { ctx.getSharedPreferences("helio_abas", android.content.Context.MODE_PRIVATE) }
    private val _tabNames = MutableStateFlow(
        TAB_DEFAULTS.mapValues { (k, d) -> runCatching { ctx.getSharedPreferences("helio_abas", android.content.Context.MODE_PRIVATE).getString(k, null) }.getOrNull()?.takeIf { it.isNotBlank() } ?: d },
    )
    /** Nome de cada aba ("github", "notifs", "vault"). */
    val tabNames: StateFlow<Map<String, String>> = _tabNames

    /** Caneta numa aba: muda o nome dela. Nome vazio volta ao padrão. Devolve o motivo se não mudou. */
    fun renameTab(key: String, name: String): String? {
        val d = TAB_DEFAULTS[key] ?: return "Aba desconhecida."
        val n = name.replace(Regex("\\s+"), " ").filter { it >= ' ' }.trim().take(24)
        if (n.isNotEmpty() && n.length < 2) return "O nome precisa ter pelo menos 2 letras."
        val others = _tabNames.value.filterKeys { it != key }.values + book.rooms.map { it.name }
        if (n.isNotEmpty() && others.any { it.equals(n, ignoreCase = true) }) return "Já existe um chat ou aba com esse nome."
        runCatching { tabPrefs.edit().apply { if (n.isEmpty()) remove(key) else putString(key, n) }.apply() }
        _tabNames.value = _tabNames.value + (key to n.ifEmpty { d })
        return null
    }

    // ---------- ordem da lista de chats e abas (você arruma com ↑ ↓) ----------
    private val _listOrder = MutableStateFlow(runCatching { com.coffeelabs.monitor.brain.ListOrder.parse(ctx.getSharedPreferences("helio_abas", android.content.Context.MODE_PRIVATE).getString("ordem", null)) }.getOrDefault(emptyList()))
    val listOrder: StateFlow<List<String>> = _listOrder

    /** Sobe ou desce um item da lista. [keys] = o que está na lista agora (abas e chats). */
    fun moveEntry(keys: List<String>, key: String, delta: Int) {
        val L = com.coffeelabs.monitor.brain.ListOrder
        val next = L.moved(L.sorted(keys, _listOrder.value), key, delta)
        _listOrder.value = next
        runCatching { tabPrefs.edit().putString("ordem", L.join(next)).apply() }
    }

    /** Mudança vinda da conversa (lembrança, chat criado/apagado/renomeado): as falas continuam as que já estavam guardadas. */
    private fun applyRooms(next: com.coffeelabs.monitor.brain.ChatBook) = synchronized(bookLock) {
        val cur = book
        val merged = next.copy(
            rooms = next.rooms.map { r -> cur.rooms.firstOrNull { it.id == r.id }?.let { r.copy(log = it.log) } ?: r },
            current = if (next.rooms.any { it.id == cur.current }) cur.current else com.coffeelabs.monitor.brain.ChatBook.GERAL,
        )
        setBook(merged)
    }

    /** Guarda no chat atual as falas novas da tela (o Geral e o modo trancado não guardam nada). */
    private fun syncLog(list: List<ChatMessage>) {
        val fresh = list.filter { it.id > savedUpTo }
        if (fresh.isEmpty()) return
        savedUpTo = fresh.maxOf { it.id }
        synchronized(bookLock) {
            if (book.inGeneral || roomsLocked) return
            var b = book
            val now = System.currentTimeMillis()
            // token colado (aparece mascarado na tela) nunca vai para o arquivo do chat
            fresh.filterNot { it.fromUser && "••••" in it.text }.forEach { b = b.say(it.fromUser, it.text, now) }
            setBook(b)
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) { toSave.collect { b -> if (b != null) com.coffeelabs.monitor.brain.ChatVault.save(ctx, b) } }
        viewModelScope.launch { _chat.collect { syncLog(it) } }
        // firewall: se você deixou ligado e o Android derrubou o portão (reinício, app fechado à força), sobe de novo ao abrir o Hélio
        runCatching { com.coffeelabs.monitor.guard.HelioFirewall.apply(ctx) }
        // com o chat Firewall aberto, aviso novo aparece na hora
        com.coffeelabs.monitor.guard.HelioFirewall.listener = { pullFirewallNotes() }
    }

    // ---------- aba GitHub (painel fixo ao lado dos chats) ----------
    private val _github = MutableStateFlow<GhPanelUi?>(null)
    /** null = aba fechada (a tela mostra a conversa). */
    val github: StateFlow<GhPanelUi?> = _github
    private var ghJob: Job? = null

    // ---------- Gavetas: cofre de arquivos do Storage (só com a digital) ----------
    private val _vault = MutableStateFlow<VaultUi?>(null)
    /** null = gavetas fechadas. */
    val vault: StateFlow<VaultUi?> = _vault
    private val V get() = com.coffeelabs.monitor.store.HelioVault
    private val vaultThumbs = android.util.LruCache<Long, androidx.compose.ui.graphics.ImageBitmap>(160)
    /** O seletor de arquivos do Android está aberto por cima (sair do app nesse caso não tranca). */
    @Volatile private var vaultPicking = false

    fun openVault(drawer: Long? = null) {
        guiaSeen("storage")
        closeGithub()
        closeNotifs()
        closeApis()
        closeBg()
        _vault.value = VaultUi(panic = runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false), drawer = drawer)
    }

    /** Fecha as gavetas e tira a chave da memória. A próxima abertura pede a digital de novo. */
    fun closeVault() {
        vaultPending = emptyList()
        // envio pelo WhatsApp pela metade: a cópia temporária sai junto
        if (_vault.value?.sending != null) { whatsIntent = null; whatsWipe() }
        if (_vault.value == null) return
        _vault.value = null
        vaultIdleJob?.cancel()
        vaultThumbs.evictAll()
        V.lock()
    }

    fun vaultPicking(on: Boolean) { vaultPicking = on; vaultTouched() }

    // ---------- "Compartilhar › Guardar nas Gavetas" ----------
    /** Arquivos que chegaram pelo Compartilhar, esperando a digital. Nada é lido antes dela. */
    @Volatile private var vaultPending: List<android.net.Uri> = emptyList()

    /** [got] = quantos chegaram (os recusados por segurança não entram em [uris]). */
    fun vaultShare(uris: List<android.net.Uri>, got: Int = uris.size) {
        val refused = got - uris.size
        if (uris.isEmpty()) {
            if (_vault.value == null) openVault()
            vaultSet { it.copy(note = if (got == 0) "Não chegou nenhum arquivo pelo Compartilhar." else "Não guardei: só aceito arquivos de outros apps.") }
            return
        }
        val v = _vault.value
        // já abertas com a digital: guarda direto (ou pede para esperar o trabalho em andamento)
        if (v != null && v.unlocked) {
            if (v.busy == null) vaultImport(uris, null) else vaultSet { it.copy(note = "Ainda estou trabalhando nas gavetas. Compartilhe de novo quando terminar.") }
            return
        }
        if (v == null) openVault()
        vaultPending = uris
        val n = if (uris.size == 1) "1 arquivo" else "${uris.size} arquivos"
        vaultSet { it.copy(note = "$n para guardar. Passe a digital para continuar." + if (refused > 0) " ($refused recusado(s): não eram de outro app.)" else "") }
    }

    // ---------- tranca sozinha: 2 minutos sem tocar na tela, mesmo com o Hélio aberto ----------
    @Volatile private var vaultTouch = 0L
    private var vaultIdleJob: Job? = null

    /** Você mexeu nas gavetas (toque, digitação, vídeo tocando): o relógio da tranca recomeça. */
    fun vaultTouched() { vaultTouch = System.currentTimeMillis() }

    private fun watchVaultIdle() {
        vaultTouched()
        vaultIdleJob?.cancel()
        vaultIdleJob = viewModelScope.launch {
            while (true) {
                delay(10_000)
                val v = _vault.value ?: break
                if (!v.unlocked) break
                // o backup roda em segundo plano: a tela acompanha o andamento
                if (v.backup?.on == true) runCatching { com.coffeelabs.monitor.store.VaultBackup.state(ctx) }.getOrNull()?.let { b -> if (b != v.backup) vaultSet { it.copy(backup = b) } }
                if (com.coffeelabs.monitor.store.VaultIndex.idle(System.currentTimeMillis(), vaultTouch, v.busy != null, vaultPicking)) {
                    vaultThumbs.evictAll()
                    V.lock()
                    _vault.value = VaultUi(
                        panic = runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false),
                        note = "Tranquei as gavetas: 2 minutos sem uso. Abra de novo com a digital.",
                    )
                    break
                }
            }
        }
    }

    /** O app saiu da tela: tranca as gavetas (menos quando é só o seletor de arquivos por cima, ou um trabalho em andamento). */
    fun vaultHidden() {
        val v = _vault.value ?: return
        // 1.57.0: saiu para o WhatsApp: tranca, mas a aba fica com o recado (na volta é só passar a digital)
        if (whatsLeftAt > 0L && v.unlocked) {
            vaultIdleJob?.cancel()
            vaultThumbs.evictAll()
            V.lock()
            _vault.value = VaultUi(
                panic = runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false),
                note = "⚡ \"${whatsName.orEmpty()}\" foi para $outDest. Tranquei as gavetas enquanto você estava lá.",
            )
            return
        }
        // ainda sem a digital não há nada aberto na memória (e a própria tela da digital pode tirar o app da frente)
        if (v.unlocked && !vaultPicking && v.busy == null) closeVault()
    }

    private fun vaultSet(change: (VaultUi) -> VaultUi) { _vault.value?.let { _vault.value = change(it) } }

    private fun vaultReload(note: String? = null, keepNote: Boolean = false) {
        // fim de um trabalho conta como uso: o relógio da tranca recomeça daqui
        vaultTouched()
        val r = runCatching { V.index(ctx) }
        val bk = runCatching { com.coffeelabs.monitor.store.VaultBackup.state(ctx) }.getOrNull()
        val miss = r.getOrNull()?.let { v -> runCatching { V.missing(ctx, v) }.getOrDefault(0) } ?: 0
        vaultSet { it.copy(index = r.getOrNull() ?: it.index, busy = null, free = V.freeBytes(ctx), backup = bk ?: it.backup, missing = miss, note = r.exceptionOrNull()?.let { e -> "Não consegui abrir o índice das gavetas: ${e.message}. Não gravei nada por cima." } ?: note ?: if (keepNote) it.note else null) }
    }

    /** A digital passou: abre o índice. */
    fun vaultUnlocked() {
        if (_vault.value?.panic != false) return
        vaultSet { it.copy(unlocked = true, busy = "Abrindo…") }
        watchVaultIdle()
        viewModelScope.launch(Dispatchers.IO) {
            vaultReload()
            // chegou pelo Compartilhar: agora que a digital passou, guarda
            val p = vaultPending
            vaultPending = emptyList()
            if (p.isNotEmpty()) vaultImport(p, null)
        }
    }

    fun vaultDrawer(id: Long?) = vaultSet { it.copy(drawer = id, note = null) }

    private fun vaultEdit(fail: String, change: (com.coffeelabs.monitor.store.VaultIndex) -> com.coffeelabs.monitor.store.VaultIndex?) {
        if (_vault.value?.unlocked != true) return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { V.edit(ctx, change) }.getOrDefault(false)
            vaultReload(if (ok) null else fail)
        }
    }

    fun vaultNewDrawer(name: String) = vaultEdit("Não criei: nome vazio, repetido, ou já são ${com.coffeelabs.monitor.store.VaultIndex.MAX_DRAWERS} gavetas.") { it.withDrawer(name) }
    fun vaultRename(id: Long, name: String) = vaultEdit("Não renomeei: nome vazio ou repetido.") { it.renamed(id, name) }
    fun vaultRemoveDrawer(id: Long) {
        vaultEdit("Só dá para tirar uma gaveta que você criou e que esteja vazia.") { it.withoutDrawer(id) }
        vaultSet { it.copy(drawer = null) }
    }
    fun vaultMove(item: Long, to: Long) = vaultEdit("Não consegui mover.") { it.moved(item, to) }

    /** Guarda os arquivos escolhidos. Os originais ficam onde estavam (o Hélio não apaga nada fora das gavetas). */
    fun vaultImport(uris: List<android.net.Uri>, drawer: Long?) {
        vaultPicking = false
        vaultTouched()
        if (uris.isEmpty() || _vault.value?.unlocked != true || _vault.value?.busy != null) return
        vaultSet { it.copy(busy = "Guardando…", note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            var ok = 0
            val errors = ArrayList<String>()
            uris.forEachIndexed { i, uri ->
                var shown = -1
                val r = V.keep(ctx, uri, drawer) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else 0
                    if (pct != shown) { shown = pct; vaultSet { it.copy(busy = "Guardando ${i + 1} de ${uris.size}: $pct%") } }
                }
                if (r.isSuccess) ok++ else errors += (r.exceptionOrNull()?.message ?: "erro desconhecido")
                if (_vault.value == null) return@launch // gavetas fechadas no meio: para por aqui (o que já entrou, ficou inteiro)
            }
            val done = when (ok) { 0 -> ""; 1 -> "Guardei 1 arquivo, conferido."; else -> "Guardei $ok arquivos, conferidos." }
            val kept = if (ok > 0) " Os originais continuam onde estavam." else ""
            val bad = if (errors.isEmpty()) "" else " ${if (errors.size == 1) "1 não entrou" else "${errors.size} não entraram"}: ${errors.first()}."
            vaultReload((done + kept + bad).trim())
        }
    }

    // ---------- Gavetas › Fotos › Exportar imagens do aparelho (1.107.0) ----------
    private val PP get() = com.coffeelabs.monitor.store.PhotoPull
    private val PS get() = com.coffeelabs.monitor.data.PhotoSources
    /** As imagens da última leitura do aparelho (para não ler duas vezes entre a pergunta e a escolha). */
    @Volatile private var pullFound: List<com.coffeelabs.monitor.data.DevicePhoto> = emptyList()
    @Volatile private var pullStop = false

    /** Abre a pergunta "de qual app?": lê as imagens do aparelho (as mesmas da Galeria) e junta por app. */
    fun vaultPullOpen() {
        val v = _vault.value ?: return
        if (!v.unlocked || v.busy != null) return
        vaultTouched()
        if (!PP.allowed(ctx)) { vaultSet { it.copy(pull = PhotoPullUi(needAccess = true), note = null) }; return }
        vaultSet { it.copy(pull = PhotoPullUi(loading = true), note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val r = runCatching {
                val found = PP.find(ctx)
                pullFound = found
                PS.group(found, PP.marks(V.index(ctx))) { pkg -> PP.label(ctx, pkg) }
            }
            val err = r.exceptionOrNull()?.let { e -> "Não consegui listar as imagens: ${e.message ?: "erro desconhecido"}." }
            vaultSet { if (it.pull == null) it else it.copy(pull = PhotoPullUi(sources = r.getOrDefault(emptyList()), error = err)) }
        }
    }

    fun vaultPullClose() { pullFound = emptyList(); vaultSet { it.copy(pull = null) } }

    /** "Parar": termina a imagem que está entrando e para. O que já entrou fica inteiro. */
    fun vaultPullStop() { pullStop = true; vaultTouched() }

    /**
     * Traz para a gaveta Fotos as imagens do app escolhido: o arquivo original inteiro (sem recomprimir), cifrado e
     * conferido, um por um. Só o que ainda não está nas Gavetas. Os originais ficam onde estavam.
     */
    fun vaultPull(key: String) {
        val v = _vault.value ?: return
        val src = v.pull?.sources?.firstOrNull { it.key == key }
        if (!v.unlocked || v.busy != null || src == null) return
        vaultTouched()
        pullStop = false
        vaultSet { it.copy(pull = null, pulling = true, busy = "Preparando…", note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            var ok = 0
            var failed = 0
            var streak = 0
            var firstError: String? = null
            var stopped: String? = null
            val todo = runCatching { PS.todo(pullFound, key, PP.marks(V.index(ctx))) }.getOrDefault(emptyList())
            pullFound = emptyList()
            var i = 0
            while (i < todo.size) {
                // gavetas fechadas ou trancadas no meio: para por aqui (o que já entrou, ficou inteiro)
                if (_vault.value?.unlocked != true) return@launch
                if (pullStop) { stopped = "você pediu"; break }
                if (streak >= 8) { stopped = "muitas falhas seguidas"; break }
                val ph = todo[i]
                if (!PS.fits(V.freeBytes(ctx), com.coffeelabs.monitor.store.VaultCrypto.sealedSize(ph.size))) { stopped = "o celular está quase sem espaço"; break }
                val at = i
                vaultSet { it.copy(busy = PS.progress(at, todo.size, src.label)) }
                val r = V.keep(ctx, PP.uri(ph), com.coffeelabs.monitor.store.VaultIndex.PHOTOS)
                if (r.isSuccess) { ok++; streak = 0 } else { failed++; streak++; if (firstError == null) firstError = r.exceptionOrNull()?.message }
                i++
                // a gaveta vai enchendo na tela, e trabalho em andamento conta como uso
                if (r.isSuccess && ok % 20 == 0) {
                    vaultTouched()
                    runCatching { V.index(ctx) }.getOrNull()?.let { ix -> vaultSet { it.copy(index = ix, free = V.freeBytes(ctx)) } }
                }
            }
            if (_vault.value?.unlocked != true) return@launch
            vaultSet { it.copy(pulling = false) }
            vaultReload(PS.summary(src.label, ok, failed, todo.size - i, stopped, firstError))
        }
    }

    // ---------- senhas nas Gavetas (1.68.0) ----------
    /** Guarda uma senha nova na gaveta Senhas (as gavetas já estão abertas com a digital). */
    fun vaultSaveSecret(name: String, secret: String) {
        vaultTouched()
        if (_vault.value?.unlocked != true || _vault.value?.busy != null) return
        vaultSet { it.copy(busy = "Guardando a senha…", note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val r = V.keepSecret(ctx, name, secret)
            vaultReload(
                r.fold(
                    { "Senha \"${it.name}\" guardada e cifrada ✓ Para ver ou copiar, toque nela e confirme com a digital." },
                    { "Não guardei a senha: ${it.message}." },
                ),
            )
        }
    }

    /** Lê uma senha guardada (a tela já pediu a digital). */
    suspend fun vaultSecret(item: com.coffeelabs.monitor.store.VaultItem): String? =
        kotlinx.coroutines.withContext(Dispatchers.IO) { vaultTouched(); V.secretOf(ctx, item) }

    fun vaultDelete(item: Long) {
        if (_vault.value?.unlocked != true) return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = V.delete(ctx, item)
            vaultThumbs.remove(item)
            vaultReload(if (ok) "Apagado das gavetas." else "Não consegui apagar.")
        }
    }

    /** Tira uma cópia aberta para o lugar que você escolheu no seletor do Android. */
    fun vaultExport(item: Long, to: android.net.Uri?) {
        vaultPicking = false
        val it0 = _vault.value?.index?.item(item) ?: return
        if (to == null || _vault.value?.unlocked != true) return
        vaultSet { it.copy(busy = "Exportando…", note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            var shown = -1
            val r = V.export(ctx, it0, to) { done, total ->
                val pct = if (total > 0) (done * 100 / total).toInt() else 0
                if (pct != shown) { shown = pct; vaultSet { it.copy(busy = "Exportando: $pct%") } }
            }
            vaultReload(if (r.isSuccess) "Exportei \"${it0.name}\". Essa cópia fica aberta, fora das gavetas." else "Não exportei: ${r.exceptionOrNull()?.message ?: "erro desconhecido"}.")
        }
    }

    // ---------- Gavetas › Enviar pelo WhatsApp (1.57.0) ----------
    /** Pasta da cópia temporária (aberta só para o WhatsApp ler; apagada ao voltar ao Hélio e ao abrir o app). */
    private fun whatsDir() = java.io.File(ctx.cacheDir, "wa-send")
    @Volatile private var whatsIntent: android.content.Intent? = null
    @Volatile private var whatsLeftAt = 0L
    @Volatile private var whatsName: String? = null
    /** 1.107.0: para onde a cópia foi ("o WhatsApp", "o Instagram", "a tela de compartilhar"). */
    @Volatile private var outDest = "o WhatsApp"

    /** O WhatsApp deste celular (o comum antes do Business). null = não tem. */
    private fun whatsPackage(): String? = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)
    }

    /** Apaga a cópia temporária (nunca derruba o app). */
    private fun whatsWipe() { runCatching { whatsDir().deleteRecursively() } }

    // ao abrir o Hélio, nenhuma cópia temporária de uma vez anterior fica para trás
    init { viewModelScope.launch(Dispatchers.IO) { whatsWipe() } }

    /**
     * "Enviar pelo WhatsApp" (depois da sua digital): tira uma cópia do arquivo, conferida, na pasta temporária e
     * prepara o WhatsApp com ela anexada. A tela mostra a animação; [whatsLaunch] abre o WhatsApp quando ela acaba.
     * Você escolhe o contato e toca em enviar lá: o Hélio nunca envia sozinho.
     */
    fun vaultWhatsApp(item: Long) {
        val v = _vault.value ?: return
        if (!v.unlocked || v.busy != null || v.sending != null) return
        val it0 = v.index?.item(item) ?: return
        val pkg = whatsPackage() ?: run { vaultSet { it.copy(note = "Não achei o WhatsApp neste celular.") }; return }
        if (V.freeBytes(ctx) < it0.size + 64L * 1024 * 1024) {
            vaultSet { it.copy(note = "Falta espaço para a cópia temporária (${com.coffeelabs.monitor.store.VaultIndex.size(it0.size)}). Libere um pouco e tente de novo.") }
            return
        }
        vaultTouched()
        vaultSet { it.copy(sending = VaultSending(item, it0.name, it0.kind == com.coffeelabs.monitor.store.VaultKind.PHOTO), note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val r = runCatching {
                whatsWipe()
                val dir = whatsDir().apply { mkdirs() }
                val safe = it0.name.replace(Regex("[\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').ifEmpty { "arquivo" }.take(120)
                val f = java.io.File(dir, safe)
                V.export(ctx, it0, android.net.Uri.fromFile(f)).getOrThrow()
                // 1.107.0: a cópia que sai vai sem a localização da foto
                outCheck(it0, f)
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.apkcheck", f)
                android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType(it0.mime.ifBlank { "*/*" })
                    .setPackage(pkg)
                    .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    .also { it.clipData = android.content.ClipData.newRawUri(safe, uri) }
            }
            if (r.isFailure || _vault.value?.sending?.item != item) {
                whatsWipe()
                vaultSet { it.copy(sending = null, note = r.exceptionOrNull()?.let { e -> "Não preparei o envio: ${e.message ?: "erro desconhecido"}." } ?: it.note) }
                return@launch
            }
            whatsIntent = r.getOrNull()
            vaultSet { it.copy(sending = it.sending?.copy(ready = true)) }
        }
    }

    /** A animação acabou: abre o WhatsApp com o arquivo. */
    fun whatsLaunch() {
        val i = whatsIntent
        val s = _vault.value?.sending
        whatsIntent = null
        vaultSet { it.copy(sending = null) }
        if (i == null || s == null) { whatsWipe(); return }
        whatsName = s.name
        outDest = "o WhatsApp"
        whatsLeftAt = System.currentTimeMillis()
        runCatching { ctx.startActivity(i) }.onFailure { e ->
            whatsLeftAt = 0L
            whatsName = null
            whatsWipe()
            vaultSet { it.copy(note = "Não consegui abrir o WhatsApp: ${e.message ?: "erro desconhecido"}.") }
        }
    }

    /** De volta ao Hélio depois do WhatsApp: apaga a cópia temporária (com 3 s de folga para o WhatsApp terminar de ler). */
    fun whatsBack() {
        val left = whatsLeftAt
        if (left == 0L) return
        val wait = 3_000L - (System.currentTimeMillis() - left)
        if (wait > 0L) { viewModelScope.launch { delay(wait); whatsBack() }; return }
        whatsLeftAt = 0L
        val n = whatsName.orEmpty()
        whatsName = null
        viewModelScope.launch(Dispatchers.IO) { whatsWipe() }
        vaultSet { it.copy(note = "⚡ \"$n\" foi para $outDest. A cópia temporária já foi apagada; o arquivo continua cifrado aqui." + if (it.unlocked) "" else " Passe a digital para abrir as gavetas.") }
    }

    // ---------- Gavetas › foto em tela cheia › Compartilhar e Stories (1.107.0) ----------
    /** Foto saindo das Gavetas: tira a localização da cópia temporária. Se a foto tem localização e não dá para tirar, não sai. */
    private fun outCheck(item: com.coffeelabs.monitor.store.VaultItem, copy: java.io.File) {
        if (item.kind != com.coffeelabs.monitor.store.VaultKind.PHOTO) return
        if (com.coffeelabs.monitor.store.PhotoOut.stripLocation(copy) == com.coffeelabs.monitor.store.PhotoOut.Strip.STUCK) {
            error("esta foto tem a localização gravada e não consegui tirar neste formato. Se quiser mandar assim mesmo, use \"Exportar\"")
        }
    }

    /**
     * "Compartilhar" ou "Stories" (depois da sua digital): tira uma cópia temporária, conferida e sem a localização,
     * e abre a tela de compartilhar do Android ([story] = false) ou o Instagram ([story] = true) com ela anexada.
     * Quem escolhe para onde vai e publica é você: o Hélio nunca envia sozinho. A cópia some quando você volta ao Hélio.
     */
    fun vaultShareOut(item: Long, story: Boolean) {
        val v = _vault.value ?: return
        if (!v.unlocked || v.busy != null || v.sending != null) return
        val it0 = v.index?.item(item) ?: return
        if (story && !com.coffeelabs.monitor.store.PhotoOut.hasInstagram(ctx)) { vaultSet { it.copy(note = "Não achei o Instagram neste celular.") }; return }
        if (V.freeBytes(ctx) < it0.size + 64L * 1024 * 1024) {
            vaultSet { it.copy(note = "Falta espaço para a cópia temporária (${com.coffeelabs.monitor.store.VaultIndex.size(it0.size)}). Libere um pouco e tente de novo.") }
            return
        }
        vaultTouched()
        vaultSet { it.copy(busy = "Preparando a cópia…", note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val r = runCatching {
                whatsWipe()
                val dir = whatsDir().apply { mkdirs() }
                val safe = it0.name.replace(Regex("[\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').ifEmpty { "arquivo" }.take(120)
                val f = java.io.File(dir, safe)
                V.export(ctx, it0, android.net.Uri.fromFile(f)).getOrThrow()
                outCheck(it0, f)
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.apkcheck", f)
                if (story) com.coffeelabs.monitor.store.PhotoOut.story(ctx, uri, it0.mime, safe) else com.coffeelabs.monitor.store.PhotoOut.share(uri, it0.mime, safe)
            }
            val intent = r.getOrNull()
            if (intent == null || _vault.value?.unlocked != true) {
                whatsWipe()
                vaultSet { it.copy(busy = null, note = r.exceptionOrNull()?.let { e -> "Não preparei o envio: ${e.message ?: "erro desconhecido"}." } ?: it.note) }
                return@launch
            }
            withContext(Dispatchers.Main) {
                vaultTouched()
                vaultSet { it.copy(busy = null) }
                whatsName = it0.name
                outDest = if (story) "o Instagram" else "a tela de compartilhar"
                whatsLeftAt = System.currentTimeMillis()
                runCatching { ctx.startActivity(intent) }.onFailure { e ->
                    whatsLeftAt = 0L
                    whatsName = null
                    whatsWipe()
                    vaultSet { it.copy(note = "Não consegui abrir ${if (story) "o Instagram" else "a tela de compartilhar"}: ${e.message ?: "erro desconhecido"}.") }
                }
            }
        }
    }

    // ---------- backup das Gavetas no Drive ----------
    private val VB get() = com.coffeelabs.monitor.store.VaultBackup

    fun vaultBackupOn(on: Boolean) {
        if (_vault.value?.unlocked != true) return
        viewModelScope.launch(Dispatchers.IO) {
            if (on) VB.blocked(ctx, needOn = false)?.let { vaultReload("Não liguei: $it."); return@launch }
            VB.setOn(ctx, on)
            vaultReload(
                if (on) "Backup das gavetas ligado ✓ A primeira cópia começa no Wi-Fi; depois, uma vez por dia (Wi-Fi e carregando). Sobe tudo cifrado."
                else "Backup das gavetas desligado. O que já está no Drive fica lá, cifrado.",
            )
        }
    }

    fun vaultBackupNow() {
        if (_vault.value?.unlocked != true) return
        viewModelScope.launch(Dispatchers.IO) {
            VB.blocked(ctx)?.let { vaultReload("Não fiz: $it."); return@launch }
            VB.now(ctx)
            vaultReload("Na fila: o backup começa assim que houver Wi-Fi. Pode sair do Hélio.")
        }
    }

    fun vaultBackupWipe() {
        if (_vault.value?.unlocked != true || _vault.value?.busy != null) return
        vaultSet { it.copy(busy = "Apagando o backup das gavetas do Drive…", note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            // desliga antes: um envio em andamento para sozinho e libera o apagar
            VB.setOn(ctx, false)
            vaultReload(VB.wipe(ctx))
        }
    }

    /** Traz as gavetas do Drive (com a senha do backup, digitada na tela das gavetas). */
    fun vaultRestore(pass: CharArray) {
        if (_vault.value?.unlocked != true || _vault.value?.busy != null) { pass.fill('\u0000'); return }
        vaultSet { it.copy(busy = "Trazendo do Drive… deixe o Hélio aberto.", note = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val r = VB.restore(ctx, pass) { msg -> vaultSet { it.copy(busy = msg) } }
            vaultThumbs.evictAll()
            vaultReload(r.getOrElse { e -> "Não trouxe: ${e.message ?: "erro desconhecido"}." })
        }
    }

    suspend fun vaultThumb(item: com.coffeelabs.monitor.store.VaultItem): androidx.compose.ui.graphics.ImageBitmap? {
        vaultThumbs.get(item.id)?.let { return it }
        if (_vault.value?.unlocked != true) return null
        return withContext(Dispatchers.IO) { V.thumbOf(ctx, item)?.asImageBitmap()?.also { vaultThumbs.put(item.id, it) } }
    }

    suspend fun vaultPhoto(item: com.coffeelabs.monitor.store.VaultItem): androidx.compose.ui.graphics.ImageBitmap? {
        if (_vault.value?.unlocked != true) return null
        return withContext(Dispatchers.IO) { V.photoOf(ctx, item)?.asImageBitmap() }
    }

    /** 1.107.0: a foto para a tela cheia, na resolução inteira (até 4096 px no lado maior); se não der, a versão menor. */
    suspend fun vaultPhotoFull(item: com.coffeelabs.monitor.store.VaultItem): androidx.compose.ui.graphics.ImageBitmap? {
        if (_vault.value?.unlocked != true) return null
        return withContext(Dispatchers.IO) { vaultTouched(); (V.photoFull(ctx, item) ?: V.photoOf(ctx, item))?.asImageBitmap() }
    }

    /** Fonte para tocar o vídeo direto do arquivo cifrado (null = não abriu). Quem pede, fecha. */
    fun vaultVideo(item: com.coffeelabs.monitor.store.VaultItem): android.media.MediaDataSource? =
        if (_vault.value?.unlocked != true) null else runCatching { V.videoOf(ctx, item) }.getOrNull()

    // ---------- aba APIs: as chaves dos conectores de internet ----------
    private val _apis = MutableStateFlow<com.coffeelabs.monitor.assistant.ApisUi?>(null)
    /** null = aba fechada. */
    val apis: StateFlow<com.coffeelabs.monitor.assistant.ApisUi?> = _apis

    private fun apisUi(): com.coffeelabs.monitor.assistant.ApisUi {
        val G = com.coffeelabs.monitor.web.NetGate
        val offline = runCatching { G.offline() }.getOrDefault(true)
        // na vitrine o Hélio não se atualiza sozinho, então esse conector nem aparece
        val items = com.coffeelabs.monitor.web.NetGate.Conn.values().filter { it !in com.coffeelabs.monitor.web.NetGate.RETIRED && !(BuildConfig.VITRINE && it == com.coffeelabs.monitor.web.NetGate.Conn.ATUALIZACAO) }.map {
            com.coffeelabs.monitor.assistant.NetItem(
                it.name, it.label, G.enabled(it), it.what,
                when (it) { com.coffeelabs.monitor.web.NetGate.Conn.PESQUISA -> "DuckDuckGo, Wikipédia e os sites dos resultados"; com.coffeelabs.monitor.web.NetGate.Conn.APK -> "o site do link que você mandar"; com.coffeelabs.monitor.web.NetGate.Conn.SITES -> "o site que você pedir para verificar"; else -> it.hosts.joinToString(", ") },
            )
        }
        val log = runCatching { G.log().map { com.coffeelabs.monitor.assistant.NetLog(it.time, it.conn, it.host, it.blocked) } }.getOrDefault(emptyList())
        val AT = com.coffeelabs.monitor.assistant.ApiTools
        // trancada: a tela não recebe nada além do estado geral
        if (!apisUnlocked) return com.coffeelabs.monitor.assistant.ApisUi(offline, emptyList(), unlocked = false, note = apisNote)
        val (last, base) = runCatching { G.usage() }.getOrDefault(emptyMap<String, Long>() to emptyMap())
        val now = System.currentTimeMillis()
        return com.coffeelabs.monitor.assistant.ApisUi(
            offline, com.coffeelabs.monitor.assistant.ApiPanel.rows(items, offline, log) + glassesRow(), appApis(),
            unlocked = true,
            diary = AT.diary(log, doorCalls(now)),
            idle = AT.idle(items, last, base, now),
            note = apisNote,
        )
    }

    // ---------- aba APIs: digital para entrar, tranca com 2 min parada ou ao sair do Hélio ----------
    @Volatile private var apisUnlocked = false
    @Volatile private var apisTouch = 0L
    @Volatile private var apisLastCall = 0L
    @Volatile private var apisNote: String? = null
    private var apisIdleJob: Job? = null
    private val doorPrefs by lazy { ctx.getSharedPreferences("helio_diario_portas", android.content.Context.MODE_PRIVATE) }

    private fun doorCalls(now: Long) = runCatching { com.coffeelabs.monitor.assistant.ApiTools.decodeDoors(doorPrefs.getString("list", null), now) }.getOrDefault(emptyList())

    @Synchronized private fun noteDoor(app: String, door: String, why: String?) {
        val now = System.currentTimeMillis()
        apisLastCall = now
        val AT = com.coffeelabs.monitor.assistant.ApiTools
        runCatching { doorPrefs.edit().putString("list", AT.encodeDoors(AT.addDoor(doorCalls(now), com.coffeelabs.monitor.assistant.ApiTools.DoorCall(now, app, door, why == null, why)))).apply() }
    }

    fun openApis() {
        guiaSeen("apis")
        closeGithub()
        closeNotifs()
        closeVault()
        closeBg()
        if (_apis.value == null) { apisUnlocked = false; apisNote = null }
        _apis.value = apisUi()
    }

    fun closeApis() {
        apisIdleJob?.cancel()
        apisUnlocked = false
        apisNote = null
        _probe.value = null
        if (_apis.value != null) _apis.value = null
    }

    /** A tela chama depois da digital. */
    fun apisUnlock() {
        if (_apis.value == null) return
        apisUnlocked = true
        apisNote = null
        apisTouched()
        apisIdleJob?.cancel()
        apisIdleJob = viewModelScope.launch {
            while (apisUnlocked && _apis.value != null) {
                delay(10_000)
                if (com.coffeelabs.monitor.assistant.ApiTools.idleLock(System.currentTimeMillis(), apisTouch, _probe.value?.busy != null)) {
                    lockApis("Tranquei as APIs: 2 minutos sem uso. Abra de novo com a digital.")
                    break
                }
            }
        }
        refreshApis()
    }

    fun apisTouched() { apisTouch = System.currentTimeMillis() }

    private fun lockApis(note: String) {
        if (!apisUnlocked) return
        apisUnlocked = false
        apisIdleJob?.cancel()
        _probe.value = null
        apisNote = note
        if (_apis.value != null) _apis.value = apisUi()
    }

    /** Saiu do Hélio: tranca (menos logo depois de chamar a porta de um app, que abre o outro app). */
    fun apisHidden() {
        if (apisUnlocked && com.coffeelabs.monitor.assistant.ApiTools.lockOnLeave(System.currentTimeMillis(), apisLastCall)) lockApis("Tranquei as APIs quando você saiu do Hélio.")
    }

    /** Faxina: desliga os conectores parados há 30 dias (a tela pede confirmação antes). */
    fun apisCleanup(ids: List<String>) {
        if (!apisUnlocked) return
        val G = com.coffeelabs.monitor.web.NetGate
        val keep = com.coffeelabs.monitor.assistant.ApiTools.KEEP_ON
        val done = ids.mapNotNull { id -> runCatching { com.coffeelabs.monitor.web.NetGate.Conn.valueOf(id) }.getOrNull() }.filter { it.name !in keep }
        done.forEach { G.setEnabled(it, false) }
        apisNote = if (done.isEmpty()) null else "Faxina ✓ desliguei ${done.joinToString(", ") { it.label }}. Para ligar de novo, é só a chave (pede a digital)."
        refreshApis()
    }

    /** Atualiza a aba aberta (um download ligou um conector sozinho, a trava cortou a internet, o tempo passou). */
    fun refreshApis() {
        if (_apis.value == null) return
        val ui = apisUi()
        if (_apis.value != null && _apis.value != ui) _apis.value = ui
    }

    /** Chave de um conector. A tela só chama com on = true depois da digital. */
    fun setApi(id: String, on: Boolean) {
        // óculos: não é conector de internet (fala pelo Bluetooth), mas mora aqui para ligar com a digital como os outros
        if (id == GLASSES_API) { com.coffeelabs.monitor.guard.GlassesLink.setEnabled(ctx, on); refreshApis(); return }
        val c = runCatching { com.coffeelabs.monitor.web.NetGate.Conn.valueOf(id) }.getOrNull() ?: return
        if (BuildConfig.VITRINE && c == com.coffeelabs.monitor.web.NetGate.Conn.ATUALIZACAO) return
        com.coffeelabs.monitor.web.NetGate.setEnabled(c, on)
        refreshApis()
    }

    // ---------- aba APIs › Validar app: portas de um app, chamar as que você escolher ----------
    private val appApiPrefs by lazy { ctx.getSharedPreferences("helio_app_apis", android.content.Context.MODE_PRIVATE) }
    private fun appApis(): List<com.coffeelabs.monitor.data.AppApiBook.Entry> =
        runCatching { com.coffeelabs.monitor.data.AppApiBook.decode(appApiPrefs.getString("list", null)) }.getOrDefault(emptyList())
    private fun saveAppApis(l: List<com.coffeelabs.monitor.data.AppApiBook.Entry>) {
        appApiPrefs.edit().putString("list", com.coffeelabs.monitor.data.AppApiBook.encode(l)).apply()
    }

    private val _probe = MutableStateFlow<ApiProbe?>(null)
    /** Validar app em andamento (null = fechado). */
    val probe: StateFlow<ApiProbe?> = _probe

    fun probeOpen() { _probe.value = ApiProbe() }
    fun probeClose() { _probe.value = null }

    /** Acha o app pelo nome e lista as portas que o Hélio sabe chamar (comandos e portas abertas no celular). */
    fun probeFind(spoken: String) {
        val q = spoken.trim().take(40)
        if (q.isEmpty()) return
        _probe.value = ApiProbe(query = q, busy = "Procurando o $q…")
        viewModelScope.launch(Dispatchers.IO) {
            val app = runCatching { com.coffeelabs.monitor.assistant.OpenAppSkill.find("abrir $q", ensureApps()) }.getOrNull()
            if (app == null) { _probe.value = ApiProbe(query = q, note = "Não achei um app chamado \"$q\" no celular."); return@launch }
            val rep = runCatching { com.coffeelabs.monitor.data.AppPorts.read(ctx, app.packageName, app.label) }.getOrNull()
            val D = com.coffeelabs.monitor.data.AppDoors
            val installed = runCatching { ctx.packageManager.getInstalledApplications(0).map { it.packageName } }.getOrDefault(emptyList())
            val ports = com.coffeelabs.monitor.guard.LocalPorts.last(ctx).first
                .filter { com.coffeelabs.monitor.data.LocalPortsLogic.owner(it, installed) == app.packageName }.map { D.portDoor(it) }
            val doors = (rep?.doors.orEmpty() + ports).distinct()
            val callable = doors.filter { D.callable(ctx, app.packageName, it) }
            val open = rep?.open ?: -1
            _probe.value = ApiProbe(
                query = q, pkg = app.packageName, label = app.label, doors = doors, callable = callable.toSet(), ports = rep?.ports.orEmpty(),
                note = when {
                    doors.isEmpty() -> "O ${app.label} não tem porta de comando que eu conheça." + if (open > 0) " Tem $open componente(s) aberto(s) a outros apps, que eu não chamo (podem fazer o app agir sem você ver)." else ""
                    else -> "Escolha quais chamar. Comando abre o app com um pedido de exemplo (nada é enviado sozinho); porta do celular só bate e fecha." +
                        if (open > 0) " Fora isso, $open componente(s) aberto(s) que eu não chamo." else ""
                },
            )
        }
    }

    /** Chama as portas escolhidas. As que funcionarem entram em "APIs dos apps" na aba. */
    fun probeCall(doors: List<String>) {
        val pr = _probe.value ?: return
        val pkg = pr.pkg ?: return
        val pick = doors.filter { it in pr.callable }
        if (pick.isEmpty()) return
        _probe.value = pr.copy(busy = "Chamando ${pick.size}…")
        viewModelScope.launch(Dispatchers.IO) {
            val res = LinkedHashMap<String, String?>()
            pick.forEach { d ->
                apisLastCall = System.currentTimeMillis()
                res[d] = runCatching { com.coffeelabs.monitor.data.AppDoors.call(ctx, pkg, d) }.getOrElse { "erro (${it.javaClass.simpleName})" }
                noteDoor(pr.label ?: pkg, d, res[d])
            }
            val ok = res.filterValues { it == null }.keys
            if (ok.isNotEmpty()) {
                var l = appApis()
                val now = System.currentTimeMillis()
                ok.forEach { d -> l = com.coffeelabs.monitor.data.AppApiBook.add(l, com.coffeelabs.monitor.data.AppApiBook.Entry(pkg, pr.label ?: pkg, d, now)) }
                saveAppApis(l)
            }
            _probe.value = _probe.value?.copy(busy = null, results = pr.results + res.mapValues { (_, v) -> if (v == null) "✓ funcionou" else "✗ $v" })
            refreshApis()
        }
    }

    /** "APIs dos apps": chamar de novo ou tirar. */
    fun appApiCall(key: String) {
        val e = appApis().firstOrNull { it.key == key } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            apisLastCall = System.currentTimeMillis()
            val why = runCatching { com.coffeelabs.monitor.data.AppDoors.call(ctx, e.pkg, e.door) }.getOrElse { "erro" }
            noteDoor(e.label, e.door, why)
            if (why == null) saveAppApis(com.coffeelabs.monitor.data.AppApiBook.add(appApis(), e.copy(time = System.currentTimeMillis())))
            else say(Reply("Não consegui chamar ${e.label} · ${e.door}: $why.", failed = true))
            refreshApis()
        }
    }

    fun appApiRemove(key: String) {
        saveAppApis(com.coffeelabs.monitor.data.AppApiBook.remove(appApis(), key))
        refreshApis()
    }

    // ---------- aba Segundo plano: o que cada app faz fora da tela ----------
    private val _bg = MutableStateFlow<BgUi?>(null)
    /** null = aba fechada. */
    val bg: StateFlow<BgUi?> = _bg
    private var bgJob: Job? = null

    fun openBg(scanPorts: Boolean = false) {
        guiaSeen("segundo-plano")
        closeGithub()
        closeNotifs()
        closeVault()
        closeApis()
        if (_bg.value == null) _bg.value = BgUi(loading = true)
        refreshBg()
        if (scanPorts) bgScanPorts()
    }

    fun closeBg() {
        if (_bg.value != null) _bg.value = null
    }

    fun bgSystem(on: Boolean) {
        _bg.value = _bg.value?.copy(system = on, loading = true) ?: return
        refreshBg()
    }

    fun refreshBg() {
        val cur = _bg.value ?: return
        bgJob?.cancel()
        bgJob = viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val usage = com.coffeelabs.monitor.data.Perms.hasUsageAccess(ctx)
            val apps = runCatching { com.coffeelabs.monitor.guard.BgScan.collect(ctx, cur.system, now) }.getOrDefault(emptyList())
            val (ports, at) = com.coffeelabs.monitor.guard.LocalPorts.last(ctx)
            val installed = runCatching { ctx.packageManager.getInstalledApplications(0).map { it.packageName } }.getOrDefault(emptyList())
            val pm = ctx.packageManager
            val portRows = ports.map { p ->
                val owner = com.coffeelabs.monitor.data.LocalPortsLogic.owner(p, installed)?.let { pkg -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
                p to (com.coffeelabs.monitor.data.LocalPortsLogic.label(p) + (owner?.let { " · provável: $it" } ?: ""))
            }
            val ui = _bg.value ?: return@launch
            _bg.value = ui.copy(
                loading = false, usage = usage, apps = com.coffeelabs.monitor.data.BgLogic.sorted(apps, now),
                report = com.coffeelabs.monitor.guard.BgScan.lastReport(ctx)?.second,
                ports = portRows, portsTime = at,
                events = com.coffeelabs.monitor.guard.CamMicWatch.events(ctx, now).takeLast(20).reversed(),
                now = now,
            )
        }
    }

    fun bgScanPorts() {
        val cur = _bg.value ?: return
        if (cur.scanning != null || com.coffeelabs.monitor.guard.LocalPorts.running) return
        _bg.value = cur.copy(scanning = 0)
        viewModelScope.launch(Dispatchers.IO) {
            val found = runCatching { com.coffeelabs.monitor.guard.LocalPorts.scan(ctx) { pct -> _bg.value?.let { u -> _bg.value = u.copy(scanning = pct) } } }.getOrNull()
            _bg.value = _bg.value?.copy(scanning = null, note = when {
                found == null -> "Não consegui terminar o teste de portas."
                found.isEmpty() -> "Teste de portas ✓ nenhuma porta aberta no celular."
                else -> "Teste de portas: ${found.size} aberta(s) no celular."
            })
            refreshBg()
        }
    }

    /** Botão de um app na aba: vira o pedido de sempre na conversa (o mesmo caminho, com as mesmas travas). */
    fun bgCommand(text: String) {
        closeBg()
        ask(text)
    }

    /** Chave geral: [online] = false liga o modo offline (corta todas). A tela só religa depois da digital. */
    fun setApisOnline(online: Boolean) {
        com.coffeelabs.monitor.web.NetGate.setOffline(!online)
        refreshApis()
    }

    // ---------- aba Notificações (painel fixo ao lado dos chats) ----------
    private val _notifs = MutableStateFlow<NotifUi?>(null)
    /** null = aba fechada. */
    val notifs: StateFlow<NotifUi?> = _notifs

    private fun notifUi(): NotifUi {
        val locked = runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false)
        // trancada: nada é lido nem mostrado até a digital destrancar as memórias
        val book = if (locked) com.coffeelabs.monitor.data.NotifBook() else runCatching { com.coffeelabs.monitor.guard.NotifStore.load(ctx) }.getOrDefault(com.coffeelabs.monitor.data.NotifBook())
        val alerts = com.coffeelabs.monitor.guard.AlertLog.recent(ctx)
        val focus = alertFocus.takeIf { it > 0 }?.let { id -> alerts.firstOrNull { it.id == id } ?: com.coffeelabs.monitor.guard.AlertLog.find(ctx, id) }
        return NotifUi(runCatching { com.coffeelabs.monitor.guard.NotifStore.granted(ctx) }.getOrDefault(false), locked, book, alerts, focus)
    }

    /** Número do aviso em destaque na aba (0 = nenhum). */
    @Volatile private var alertFocus = 0L

    /** Toque numa notificação do Hélio: abre a aba Notificações com aquele aviso em destaque. Número desconhecido: abre a aba normal. */
    fun openAlert(id: Long) {
        alertFocus = id
        openNotifs()
    }

    /**
     * "Conversar" num aviso: fecha a aba, traz o aviso inteiro para a conversa (fica no histórico, então
     * "foi o whatsapp?" segue o assunto) e já roda o pedido citado no aviso ("o que mudou nos arquivos").
     */
    fun talkAlert(id: Long) {
        val a = runCatching { com.coffeelabs.monitor.guard.AlertLog.find(ctx, id) }.getOrNull()
        closeNotifs()
        if (a == null) return
        val hhmm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.forLanguageTag("pt-BR")).format(java.util.Date(a.time))
        val o = com.coffeelabs.monitor.brain.AlertTalk.opening(a, hhmm)
        say(Reply(o.text, null, o.buttons.map { (label, q) -> ChatAction(label, ChatAction.Kind.ASK, query = q) }))
        // 1.57.0: o aviso vira o assunto da conversa ("verifique", "não conheço" valem para ele)
        o.topic?.let { lastTopic = it; topicTurns = 0; lastCard = null }
        o.run?.let { ask(it) }
    }

    /** Toque num aviso da lista (ou fechar o destaque com 0). */
    fun focusAlert(id: Long) {
        alertFocus = id
        refreshNotifs()
    }

    fun openNotifs() {
        guiaSeen("notificacoes")
        closeGithub()
        closeVault()
        closeApis()
        closeBg()
        _notifs.value = notifUi()
        com.coffeelabs.monitor.guard.NotifStore.onChange = { refreshNotifs() }
    }

    fun closeNotifs() {
        alertFocus = 0L
        com.coffeelabs.monitor.guard.NotifStore.onChange = null
        if (_notifs.value != null) _notifs.value = null
    }

    /** Atualiza a aba aberta (chegou notificação, você voltou dos ajustes, o tempo passou). */
    fun refreshNotifs() {
        if (_notifs.value == null) return
        val ui = notifUi()
        if (_notifs.value != null && _notifs.value != ui) _notifs.value = ui
    }

    /** Apaga uma: sai do Hélio e, se ainda estiver na barra do celular, sai de lá também. */
    fun deleteNotif(n: com.coffeelabs.monitor.data.Notif) {
        viewModelScope.launch(Dispatchers.IO) {
            if (n.active && n.key.isNotEmpty()) runCatching { com.coffeelabs.monitor.guard.NotifService.dismiss(n.key) }
            runCatching { com.coffeelabs.monitor.guard.NotifStore.update(ctx) { it.removed(n.id) } }
            refreshNotifs()
        }
    }

    /** Apaga todas: limpa o histórico do Hélio e dispensa as que estão na barra. */
    fun clearNotifs() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { com.coffeelabs.monitor.guard.NotifService.dismissAll() }
            runCatching { com.coffeelabs.monitor.guard.NotifStore.update(ctx) { it.cleared() } }
            refreshNotifs()
        }
    }

    // ---------- trava do GitHub: digital (ou PIN) toda vez que abre ----------
    // Seus dados do GitHub (visitas, clones, commits, alertas) só aparecem depois da digital/PIN do celular.
    // Ao sair do app, a aba fecha, o que estava na tela some e a próxima abertura pede de novo.
    @Volatile private var ghUnlocked = false
    @Volatile private var ghHold = false
    private var ghPending: (() -> Unit)? = null
    /** ids das suas perguntas sobre o GitHub (as respostas delas somem quando trava) */
    private val ghAskIds = java.util.Collections.synchronizedSet(mutableSetOf<Long>())
    private val _ghGate = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** A tela pede a digital quando chega um aviso aqui. */
    val ghGate: kotlinx.coroutines.flow.SharedFlow<Unit> = _ghGate

    /** Trancado = GitHub conectado e ainda sem digital nesta abertura. */
    private fun ghLocked() = !ghUnlocked && (ghStore.user != null || ghStore.hasToken)

    /** Se estiver trancado, guarda o pedido e chama a digital. Devolve true quando precisou trancar. */
    private fun needGhUnlock(then: () -> Unit): Boolean {
        if (!ghLocked()) return false
        ghPending = then
        _ghGate.tryEmit(Unit)
        return true
    }

    /** A pergunta é sobre o GitHub? (mesmas regras que o Hélio usa para responder) */
    private fun isGithubAsk(text: String): Boolean = runCatching {
        val n = Assistant.normalize(text)
        val c = com.coffeelabs.monitor.assistant.Understand.clean(n, ghStore.repoNames.map { Assistant.normalize(it) }.toSet())
        com.coffeelabs.monitor.assistant.GitHubSkill.matches(n, ghStore.repoNames) || com.coffeelabs.monitor.assistant.GitHubSkill.matches(c, ghStore.repoNames)
    }.getOrDefault(false)

    /** Digital/PIN conferida pelo Android: libera e continua o que você pediu. */
    fun githubUnlocked() {
        ghUnlocked = true
        val p = ghPending
        ghPending = null
        p?.invoke()
    }

    /** Sem digital: nada do GitHub aparece. */
    fun githubDenied(why: String?, noScreenLock: Boolean = false) {
        ghPending = null
        say(
            Reply(
                when {
                    noScreenLock -> "O GitHub fica trancado com a digital ou o PIN do celular, e este celular está sem bloqueio de tela. Coloque um PIN em Configurações › Segurança e peça de novo."
                    why == com.coffeelabs.monitor.guard.AppLock.CANCELED -> "Tudo bem. O GitHub continua trancado."
                    else -> "Não consegui confirmar que é você${if (why.isNullOrBlank()) "" else " ($why)"}. O GitHub continua trancado."
                },
            ),
        )
    }

    // ---------- GitHub trancado pela trava de pânico: o token fica guardado, sem uso, até a digital ----------
    /** A digital foi conferida: o token volta a valer e a vigia de visitas volta como estava. */
    fun githubPanicUnlocked() {
        val visit = ghStore.visitWasOn
        ghStore.unlockFromPanic()
        if (visit) com.coffeelabs.monitor.github.VisitGuard.setEnabled(ctx, true)
        ghUnlocked = true // você acabou de se identificar: não peço a digital de novo nesta abertura
        val offline = runCatching { com.coffeelabs.monitor.web.NetGate.offline() }.getOrDefault(false)
        say(Reply(
            "GitHub destrancado ✓ O token voltou a valer, do jeito que estava." +
                if (offline) " A internet do próprio Hélio continua cortada pela trava: para eu consultar o GitHub de novo, peça \"ligar internet do Hélio\"." else "",
        ))
    }

    fun githubPanicUnlockFailed(why: String?) {
        say(Reply(
            (if (why == com.coffeelabs.monitor.guard.AppLock.CANCELED) "Tudo bem. O GitHub continua trancado."
            else "Não consegui confirmar a sua digital${if (why.isNullOrBlank()) "" else " ($why)"}. O GitHub continua trancado.") +
                " Sem digital cadastrada, o caminho é colar um token novo aqui no chat.",
            null, listOf(ChatAction("Destrancar GitHub", ChatAction.Kind.GH_UNLOCK)),
        ))
    }

    /** Vai abrir um seletor de arquivo pela aba GitHub: essa saída não tranca. */
    fun holdGithub() { ghHold = true }

    /** Saiu do app: tranca, fecha a aba e esconde as respostas do GitHub que estavam na conversa. */
    fun lockGithub() {
        if (ghHold) { ghHold = false; return }
        ghUnlocked = false
        closeGithub()
        if (ghAskIds.isEmpty()) return
        var inGh = false
        _chat.value = _chat.value.map { m ->
            if (m.fromUser) { inGh = m.id in ghAskIds; m }
            else if (inGh) ChatMessage(m.id, false, "🔒 Resposta do GitHub escondida. Peça de novo para ver (com a digital).")
            else m
        }
        ghAskIds.clear()
    }

    /** Abre a aba GitHub no bloco [tab]. [repo] null = o mesmo que já estava, ou o mexido por último. */
    fun openGithub(tab: com.coffeelabs.monitor.github.GhTab = com.coffeelabs.monitor.github.GhTab.RESUMO, repo: String? = null, force: Boolean = false) {
        guiaSeen("github")
        // trancado pela trava de pânico: nada do GitHub abre até a digital
        if (ghStore.panicLocked) { say(com.coffeelabs.monitor.assistant.PanicSkill.githubLocked()); return }
        if (needGhUnlock { openGithub(tab, repo, force) }) return
        closeNotifs()
        closeVault()
        closeApis()
        closeBg()
        val cur = _github.value
        val want = repo ?: cur?.repo
        val fresh = cur?.data != null && !cur.stale && System.currentTimeMillis() - cur.data.time < 60_000 && (repo == null || repo.equals(cur.repo, true))
        if (cur != null && fresh && !force) { _github.value = cur.copy(tab = tab, said = if (tab == cur.tab) cur.said else null); return }
        // já está buscando esse mesmo repositório: só troca o bloco (tocar de novo não recomeça a busca)
        if (cur != null && cur.loading && !force && want != null && want.equals(cur.repo, true)) { _github.value = cur.copy(tab = tab); return }
        val switching = cur != null && want != null && !want.equals(cur.repo, true)
        // trocou de repositório: o botão dele acende na hora e a tela mostra o que já estava guardado dele (ou "buscando")
        val shown = if (switching) runCatching { com.coffeelabs.monitor.github.GhPanelStore.load(ctx, want)?.let { com.coffeelabs.monitor.github.GhHistoryStore.decorate(ctx, it) } }.getOrNull() else cur?.data
        _github.value = (cur ?: GhPanelUi(tab, true, null, null, emptyList(), want, false))
            .copy(tab = tab, loading = true, error = null, repo = want, data = shown, stale = false, said = if (switching || tab != cur?.tab) null else cur?.said)
        ghJob?.cancel()
        ghJob = viewModelScope.launch(Dispatchers.IO) {
            val gh = GitHubWatcher.client(ghStore)
            val next: GhPanelUi = try {
                if (gh == null) throw GitHubException("Conecte o GitHub primeiro: diga \"monitorar meu github\".", -1)
                val repos = gh.repos().sortedByDescending { it.pushedAt }
                val pick = repos.firstOrNull { it.name.equals(want, true) } ?: repos.firstOrNull()
                    ?: throw GitHubException("Não achei repositórios na sua conta.", -1)
                val read = com.coffeelabs.monitor.github.GhPanelStore.save(ctx, gh.panel(pick.fullName))
                // memória da view: soma ao histórico do celular (e à cópia que você escolheu guardar fora dele)
                val data = runCatching { com.coffeelabs.monitor.github.GhHistoryStore.update(ctx, read, gh.assets(pick.fullName)) }.getOrDefault(read)
                GhPanelUi(tab, false, data, null, repos.map { it.name }.take(8), pick.name, false)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // sem internet, portão fechado ou erro do GitHub: mostra a última leitura guardada
                val saved = (if (gh == null) null else com.coffeelabs.monitor.github.GhPanelStore.load(ctx, want))
                    ?.let { s -> runCatching { com.coffeelabs.monitor.github.GhHistoryStore.decorate(ctx, s) }.getOrDefault(s) }
                val why = (e as? GitHubException)?.message ?: "Sem conexão com o GitHub agora."
                GhPanelUi(tab, false, saved, why, _github.value?.repos.orEmpty(), saved?.repo ?: want, saved != null)
            }
            withContext(Dispatchers.Main) {
                // se você trocou de bloco enquanto carregava, fica no bloco novo
                val now = _github.value
                if (now != null) _github.value = next.copy(tab = now.tab, said = now.said)
            }
        }
    }

    /** Você escolheu (pelo seletor do Android) onde guardar a cópia do histórico do GitHub. */
    fun setGithubCopy(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            com.coffeelabs.monitor.github.GhHistoryStore.setCopy(ctx, uri)
            refreshGithubKeep()
        }
    }

    fun stopGithubCopy() {
        viewModelScope.launch(Dispatchers.IO) {
            com.coffeelabs.monitor.github.GhHistoryStore.stopCopy(ctx)
            refreshGithubKeep()
        }
    }

    /** Junta uma cópia antiga do histórico (ex.: do Drive) ao que está no celular. */
    fun restoreGithubCopy(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val why = com.coffeelabs.monitor.github.GhHistoryStore.restore(ctx, uri)
            refreshGithubKeep()
            withContext(Dispatchers.Main) {
                say(Reply(if (why == null) "Juntei a cópia ao histórico do GitHub guardado aqui. ✓" else "Não usei esse arquivo: $why. Nada foi alterado."))
            }
        }
    }

    private suspend fun refreshGithubKeep() {
        val cur = _github.value ?: return
        val d = cur.data ?: return
        val next = runCatching { com.coffeelabs.monitor.github.GhHistoryStore.decorate(ctx, d) }.getOrDefault(d)
        // mantém o "+N nesta leitura" que já estava na tela
        val files = next.files.map { f -> d.files.firstOrNull { it.name == f.name }?.let { f.copy(added = it.added, first = it.first) } ?: f }
        withContext(Dispatchers.Main) { _github.value?.let { _github.value = it.copy(data = next.copy(files = files)) } }
    }

    fun closeGithub() {
        ghJob?.cancel()
        if (_github.value != null) _github.value = null
    }

    /** Entra em um chat. [note] = resposta do Hélio que abre a tela (quando a troca veio de um pedido na conversa). */
    fun openRoom(id: String, note: Reply? = null) {
        if (note == null && _notifs.value != null && !_thinking.value) closeNotifs() // tocou num chat com a aba Notificações aberta: volta para a conversa
        if (note == null && !_thinking.value) closeVault()
        if (note == null && !_thinking.value) closeApis()
        if (note == null && !_thinking.value) closeBg()
        // 2.1.0: tocou no chat em que já está: volta da conversa para a tela dele
        if (note == null && !_thinking.value && id == book.room.id) com.coffeelabs.monitor.ui.RoomBus.showChat.value = false
        if (note == null && (_thinking.value || id == book.room.id)) return
        if (roomsLocked && id != com.coffeelabs.monitor.brain.ChatBook.GERAL) {
            say(Reply(
                "As memórias dos chats estão trancadas. Nada foi apagado: elas só abrem com a sua digital ou o PIN do celular.",
                null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)),
            ))
            return
        }
        val b = synchronized(bookLock) {
            // o pedido "abrir chat X" não fica guardado no chat de onde você saiu
            setBook((if (note != null) book.dropDangling() else book).open(id))
            book
        }
        pendingOffer = emptyList(); lastSubject = null; lastMore = emptyList(); subjectTurns = 0
        // trocou de chat por conta própria: a pergunta pendente e o app citado ficam para trás
        if (note == null) { convoExpect = null; convoFocus = null }
        // 2.1.0: veio de um pedido com resposta de verdade (cartão ou botões): abre na conversa; senão, na tela do chat
        com.coffeelabs.monitor.ui.RoomBus.showChat.value = note != null &&
            (note.card != null || (note.actions.isNotEmpty() && id != com.coffeelabs.monitor.brain.ChatBook.MANUAL))
        guiaSeen(id) // 1.44.0: o Hélio repara em qual chat você abriu
        val r = b.room
        val restored = if (b.inGeneral || b.inManual) emptyList() else r.log.map { ChatMessage(msgId++, it.fromUser, it.text) }
        val hello = when {
            note != null -> ChatMessage(msgId++, false, note.text, note.card, note.actions, confirm = note.confirm)
            b.inGeneral -> openingReply().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Manual: sempre abre no índice (ele não guarda falas)
            b.inManual -> com.coffeelabs.monitor.assistant.ManualSkill.hello(manualBook()).let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Firewall vazio: para que serve o chat e como o firewall está
            r.id == com.coffeelabs.monitor.brain.ChatBook.FIREWALL && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.FirewallSkill.hello(firewallAccess()).let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Storage vazio: para que serve o chat e como o Storage está
            r.id == com.coffeelabs.monitor.brain.ChatBook.STORAGE && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.StoreSkill.hello(storeAccess()).let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Campo vazio: o que o detector faz (a tela do detector abre sozinha)
            r.id == com.coffeelabs.monitor.assistant.CampoSkill.ROOM && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.CampoSkill.hello().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Wallet vazia: o que ela faz nesta fase (a tela abre sozinha e pede a digital)
            r.id == com.coffeelabs.monitor.assistant.WalletSkill.ROOM && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.WalletSkill.hello().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Fundos vazio (1.88.0): para que serve (a ordem do botão de visual abre sozinha)
            r.id == com.coffeelabs.monitor.assistant.FundosSkill.ROOM && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.FundosSkill.hello().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Earth vazio (2.5.0): para que serve (a Terra abre sozinha)
            r.id == com.coffeelabs.monitor.assistant.EarthSkill.ROOM && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.EarthSkill.hello().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Alertas vazio (1.106.0): para que serve a chave (a lista abre sozinha)
            r.id == com.coffeelabs.monitor.assistant.AlertasSkill.ROOM && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.AlertasSkill.hello().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // USBc vazio (1.70.0): para que serve (a tela da porta abre sozinha)
            r.id == com.coffeelabs.monitor.assistant.UsbSkill.ROOM && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.UsbSkill.hello().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            // Storm vazio: ele explica o que faz ali
            r.id == com.coffeelabs.monitor.assistant.StormSkill.ROOM && r.log.isEmpty() ->
                com.coffeelabs.monitor.assistant.StormSkill.hello().let { ChatMessage(msgId++, false, it.text, it.card, it.actions) }
            r.log.isEmpty() -> ChatMessage(
                msgId++, false,
                "Chat ${r.name}. " + if (r.facts.isEmpty()) "Nada guardado ainda." else "Lembro de ${r.facts.size} coisa(s) aqui.",
            )
            else -> null
        }
        savedUpTo = msgId - 1 // o que voltou do arquivo (e o aviso de abertura) não é guardado de novo
        _chat.value = restored + listOfNotNull(hello)
        // entrou no chat Firewall: os avisos que chegaram enquanto você estava fora aparecem agora
        if (r.id == com.coffeelabs.monitor.brain.ChatBook.FIREWALL) pullFirewallNotes()
    }

    /** Lembranças do chat: abre uma conversa antiga na tela (a de agora vai para a lista). */
    fun openPast(index: Int) {
        if (roomsLocked || _thinking.value) return
        val b = synchronized(bookLock) { setBook(book.reopen(index)); book }
        pendingOffer = emptyList(); lastSubject = null; lastMore = emptyList(); subjectTurns = 0
        convoExpect = null; convoFocus = null
        val restored = b.room.log.map { ChatMessage(msgId++, it.fromUser, it.text) }
        savedUpTo = msgId - 1
        _chat.value = restored.ifEmpty { listOf(ChatMessage(msgId++, false, "Chat ${b.room.name}.")) }
    }

    /** Lembranças do chat: apaga uma conversa antiga. */
    fun dropPast(index: Int) {
        if (roomsLocked) return
        synchronized(bookLock) { setBook(book.dropPast(index)) }
    }

    /** "Voltar" do Android dentro de um chat: o chat fecha (a conversa vai para as lembranças) e a tela volta para o Geral. */
    fun leaveRoom() {
        if (_thinking.value || book.inGeneral) return
        openRoom(com.coffeelabs.monitor.brain.ChatBook.GERAL)
    }

    /** Tira uma lembrança do chat atual (botão X da tela). */
    fun forgetFact(index: Int) {
        synchronized(bookLock) { book.forget(index + 1).first?.let { setBook(it) } }
    }

    /** A digital/PIN não confirmou: as memórias continuam trancadas. */
    fun memoryUnlockFailed(why: String) {
        say(Reply(
            if (why == com.coffeelabs.monitor.guard.AppLock.CANCELED) "Tudo bem. As memórias continuam trancadas."
            else "Não consegui abrir a confirmação de digital/PIN ($why). As memórias continuam trancadas.",
            null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)),
        ))
    }

    /** Tranca as memórias agora (pedido seu). Nada é apagado. */
    private fun lockRooms() = synchronized(bookLock) {
        if (roomsLocked) return@synchronized
        com.coffeelabs.monitor.brain.ChatVault.save(ctx, book)
        com.coffeelabs.monitor.brain.ChatVault.setLocked(ctx, true)
        roomsLocked = true
        runCatching { com.coffeelabs.monitor.brain.SenseBrain.lockDown() }
        runCatching { com.coffeelabs.monitor.brain.TalkBrain.release() }
        book = com.coffeelabs.monitor.brain.ChatBook.fresh()
        convoExpect = null; convoFocus = null // o fio da conversa também sai da memória
        com.coffeelabs.monitor.assistant.StormSkill.forget() // a última revisão de código também sai da memória
        _rooms.value = roomsUi()
    }

    /** A trava de pânico trancou as memórias (aqui ou fora do app)? Sai do chat aberto e esconde tudo. */
    private fun refreshRoomsLock() {
        if (roomsLocked || !runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false)) return
        val wasInRoom = synchronized(bookLock) {
            val inRoom = !book.inGeneral
            roomsLocked = true
            book = com.coffeelabs.monitor.brain.ChatBook.fresh()
            com.coffeelabs.monitor.assistant.StormSkill.forget()
            _rooms.value = roomsUi()
            inRoom
        }
        if (wasInRoom) {
            savedUpTo = msgId
            _chat.value = listOf(ChatMessage(msgId++, false, "Memórias dos chats trancadas pela trava. Nada foi apagado."))
        }
    }

    /** Depois da digital/PIN: as memórias voltam. */
    fun memoryUnlocked(noScreenLock: Boolean = false) {
        synchronized(bookLock) {
            com.coffeelabs.monitor.brain.ChatVault.setLocked(ctx, false)
            roomsLocked = false
            book = com.coffeelabs.monitor.brain.ChatVault.load(ctx)
            _rooms.value = roomsUi()
        }
        say(Reply(
            "Memórias destrancadas. ✓ Seus chats estão de volta." +
                if (noScreenLock) " Atenção: este celular está sem PIN/digital, então não tive como confirmar que é você. Vale colocar um bloqueio de tela." else "",
            null, listOf(ChatAction("Ver chats", ChatAction.Kind.ASK, query = "chats")),
        ))
    }

    // ---------- backup das memórias no Google Drive (cópia cifrada; a memória continua no celular) ----------
    enum class BackupAsk { NEW_PASS, RESTORE }
    private val _backupAsk = MutableStateFlow<BackupAsk?>(null)
    /** Tela da senha do backup aberta? (a senha nunca passa pela conversa) */
    val backupAsk: StateFlow<BackupAsk?> = _backupAsk
    fun askBackupPass() { _backupAsk.value = BackupAsk.NEW_PASS }
    fun askBackupRestore() { _backupAsk.value = BackupAsk.RESTORE }
    fun cancelBackupAsk() { _backupAsk.value = null }

    private val connectDrive = ChatAction("Conectar Drive", ChatAction.Kind.DRIVE_CONNECT)

    /** A digital/PIN não confirmou um pedido do backup: nada muda. */
    fun backupAuthFailed(why: String) {
        say(Reply(
            if (why == com.coffeelabs.monitor.guard.AppLock.CANCELED) "Tudo bem. Não mexi em nada."
            else "Não consegui confirmar com a digital/PIN ($why). Não mexi em nada.",
        ))
    }

    /** Volta da tela do Google. Conectou: liga o conector do Drive e segue para a senha (ou para a cópia que já existe). */
    fun driveConnectResult(ok: Boolean, why: String?) {
        if (!ok) {
            say(Reply("Não conectei o Drive: ${why ?: "a permissão não foi dada"}. Nada saiu do celular.", null, listOf(connectDrive.copy(label = "Tentar de novo"))))
            return
        }
        val backup = com.coffeelabs.monitor.brain.DriveBackup
        backup.setConnected(ctx, true)
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO) {
            // com dono definido, o backup só conecta no Drive da conta do dono
            val owner = com.coffeelabs.monitor.brain.GoogleLogin.owner(ctx)
            val driveEmail = if (owner != null) backup.accountEmail(ctx) else Result.success(null)
            val reply = when {
                owner != null && (driveEmail.isFailure || !com.coffeelabs.monitor.brain.OwnerRules.driveMatches(owner, driveEmail.getOrNull())) -> {
                    backup.setConnected(ctx, false)
                    Reply(
                        if (driveEmail.isFailure) "Não conectei o Drive: não consegui conferir se a conta é a do dono (${backup.explain(driveEmail.exceptionOrNull()!!)}). Nada saiu do celular."
                        else "Não conectei: esse Drive é de outra conta. Este Hélio é de ${com.coffeelabs.monitor.brain.OwnerRules.mask(owner.email)}, e o backup só vai para o Drive dessa conta. Nada saiu do celular.",
                        null, listOf(connectDrive.copy(label = "Tentar de novo")),
                    )
                }
                backup.hasPass(ctx) -> Reply("Drive conectado. ✓ " + backup.backup(ctx, if (roomsLocked) null else book))
                else -> {
                    // já existe cópia lá (celular antigo ou reinstalação)? oferece restaurar antes de criar outra senha
                    val old = backup.newest(ctx).getOrNull()?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                    if (old != null) Reply(
                        "Drive conectado. ✓ Achei uma cópia das memórias de ${java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(old))}. " +
                            "Quer trazer essa cópia (precisa da senha dela) ou começar um backup novo com outra senha?",
                        null,
                        listOf(ChatAction("Restaurar do Drive", ChatAction.Kind.BACKUP_RESTORE, danger = true), ChatAction("Criar senha nova", ChatAction.Kind.BACKUP_PASS)),
                    ) else Reply(
                        "Drive conectado. ✓ Eu só enxergo uma pasta escondida que é minha, nenhum outro arquivo seu. " +
                            "Agora crie a senha do backup: é ela que fecha a cópia antes de sair do celular.",
                        null, listOf(ChatAction("Criar senha do backup", ChatAction.Kind.BACKUP_PASS)),
                    )
                }
            }
            withContext(Dispatchers.Main) { say(reply); _thinking.value = false }
        }
    }

    /** Senha criada/trocada na tela própria: guarda a chave e já envia a primeira cópia. */
    fun setBackupPass(pass: String) {
        _backupAsk.value = null
        if (com.coffeelabs.monitor.brain.BackupCrypto.passProblem(pass, com.coffeelabs.monitor.store.SeedVault.wordSet(ctx)) != null) return
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val backup = com.coffeelabs.monitor.brain.DriveBackup
            val text = runCatching {
                backup.setPassphrase(ctx, pass.toCharArray())
                "Senha do backup guardada. ✓ Eu não guardo a senha, só a chave dela, fechada no chip deste celular. " + backup.backup(ctx, if (roomsLocked) null else book)
            }.getOrElse { "Não consegui guardar a senha do backup (${backup.explain(it)}). Nada foi enviado." }
            withContext(Dispatchers.Main) { say(Reply(text)); _thinking.value = false }
        }
    }

    /** Traz a cópia mais nova do Drive e troca os chats deste celular por ela. */
    fun restoreBackup(pass: String) {
        _backupAsk.value = null
        if (roomsLocked) { say(Reply("As memórias estão trancadas. Destranque antes de restaurar.", null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)))); return }
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val backup = com.coffeelabs.monitor.brain.DriveBackup
            val got = backup.restore(ctx, pass.toCharArray())
            withContext(Dispatchers.Main) {
                val restored = got.getOrNull()
                if (restored == null || roomsLocked) {
                    say(Reply(
                        "Não restaurei: ${got.exceptionOrNull()?.let { backup.explain(it) } ?: "as memórias estão trancadas"}. Os chats deste celular continuam como estavam.",
                        null, listOf(ChatAction("Tentar de novo", ChatAction.Kind.BACKUP_RESTORE)),
                    ))
                } else {
                    synchronized(bookLock) { setBook(restored) }
                    pendingOffer = emptyList(); lastSubject = null; lastMore = emptyList(); subjectTurns = 0
                    val facts = restored.rooms.sumOf { it.facts.size }
                    // volta ao chat Geral com a tela limpa (o aviso não é guardado em chat nenhum)
                    savedUpTo = msgId
                    _chat.value = listOf(ChatMessage(
                        msgId++, false, "Backup restaurado. ✓ Voltaram ${restored.rooms.size} chat(s) e $facts lembrança(s).",
                        null, listOf(ChatAction("Ver chats", ChatAction.Kind.ASK, query = "chats")),
                    ))
                }
                _thinking.value = false
            }
        }
    }

    // ---------- login do dono (conta Google) ----------
    /** Para qual pedido a tela do Google foi aberta ("drive" ou "login"). Fica aqui para sobreviver ao girar da tela. */
    @Volatile var pendingGoogle = "drive"

    /** Ao abrir o app sem dono definido: convite do primeiro acesso, ou o lembrete do dia. Nunca trava nada. */
    private fun loginInvite() {
        viewModelScope.launch(Dispatchers.IO) {
            val n = runCatching { com.coffeelabs.monitor.brain.GoogleLogin.nudgeNow(ctx) }.getOrNull() ?: return@launch
            withContext(Dispatchers.Main) { say(com.coffeelabs.monitor.assistant.LoginSkill.invite(n == com.coffeelabs.monitor.brain.OwnerRules.Nudge.FIRST)) }
        }
    }

    /** Volta da tela do Google: encaminha para o backup, o login ou o salvar arquivo no Drive. */
    fun googleResult(ok: Boolean, why: String?) {
        when (pendingGoogle) {
            "login" -> googleLoginResult(ok, why)
            "drivefile" -> saveDocResult(ok, why)
            else -> driveConnectResult(ok, why)
        }
    }

    private fun googleLoginResult(ok: Boolean, why: String?) {
        val enter = ChatAction("Entrar com o Google", ChatAction.Kind.GOOGLE_LOGIN)
        if (!ok) {
            say(Reply("Não entrei: ${why ?: "a permissão não foi dada"}. Nada mudou.", null, listOf(enter.copy(label = "Tentar de novo"))))
            return
        }
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val out = com.coffeelabs.monitor.brain.GoogleLogin.signIn(ctx)
            withContext(Dispatchers.Main) {
                say(Reply(out.text, null, if (out.ok) listOf(ChatAction("Ver dono", ChatAction.Kind.ASK, query = "quem é o dono do hélio")) else listOf(enter.copy(label = "Tentar de novo"))))
                _thinking.value = false
            }
        }
    }

    /** Tira o dono (a digital/PIN já foi confirmada na MainActivity). */
    fun googleLogout() {
        val owner = com.coffeelabs.monitor.brain.GoogleLogin.owner(ctx)
        com.coffeelabs.monitor.brain.GoogleLogin.forget(ctx)
        say(Reply(
            if (owner == null) "Não havia nenhuma conta ligada ao Hélio."
            else "Pronto. ${com.coffeelabs.monitor.brain.OwnerRules.mask(owner.email)} não é mais o dono do Hélio, e o conector do login foi desligado. " +
                "Para tirar também a permissão do lado do Google, abra a sua Conta Google › Segurança › Apps de terceiros.",
        ))
    }

    /** Apaga as cópias do Drive (a digital/PIN já foi confirmada na MainActivity). */
    fun wipeBackup() {
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val text = com.coffeelabs.monitor.brain.DriveBackup.wipe(ctx)
            withContext(Dispatchers.Main) { say(Reply(text)); _thinking.value = false }
        }
    }

    // ---------- arquivos: monitor, busca e apagar com quarentena cifrada ----------
    /** Seleções esperando a digital (senha do botão → caminhos). Só as últimas ficam. */
    private val stagedFiles = java.util.LinkedHashMap<String, List<String>>()
    /** Última lista numerada mostrada no chat ("apagar 2"). Vale só nas próximas duas trocas de mensagem. */
    @Volatile private var fileList: List<String> = emptyList()
    @Volatile private var fileListAt = 0L

    private fun filesAccess() = com.coffeelabs.monitor.assistant.FilesAccess(
        allowed = com.coffeelabs.monitor.guard.FileWatch.allowed(ctx),
        on = com.coffeelabs.monitor.guard.FileWatch.enabled(ctx),
        setOn = { com.coffeelabs.monitor.guard.FileWatch.setEnabled(ctx, it) },
        scan = { com.coffeelabs.monitor.guard.FileWatch.report(ctx) },
        lastDiff = { com.coffeelabs.monitor.guard.FileWatch.lastDiff(ctx) },
        entries = { com.coffeelabs.monitor.guard.FileWatch.entries(ctx) },
        quarantine = { runCatching { com.coffeelabs.monitor.guard.FileWatch.quarantine(ctx).list() }.getOrDefault(emptyList()) },
        stage = { rels ->
            synchronized(stagedFiles) {
                val token = java.util.UUID.randomUUID().toString().take(8)
                stagedFiles[token] = rels
                while (stagedFiles.size > 5) stagedFiles.remove(stagedFiles.keys.first())
                token
            }
        },
        lastList = { if (msgId - fileListAt <= 5) fileList else emptyList() },
        setLastList = { fileList = it; fileListAt = msgId },
        locked = roomsLocked,
        tidyEvery = com.coffeelabs.monitor.guard.FileWatch.tidyEvery(ctx),
        setTidy = { com.coffeelabs.monitor.guard.FileWatch.setTidy(ctx, it) },
    )

    /** A digital/PIN não confirmou: nada foi apagado nem restaurado. */
    fun filesAuthFailed(why: String, what: String = "") {
        // pedido do Storage (pausar a gravação, limpar): a mesma confirmação, com a resposta certa
        val kept = if (what.startsWith("storage-")) "O Storage continua como estava." else "Não mexi em nenhum arquivo."
        say(Reply(
            if (why == com.coffeelabs.monitor.guard.AppLock.CANCELED) "Tudo bem. $kept"
            else "Não consegui confirmar com a digital/PIN ($why). $kept",
        ))
    }

    /** A digital foi confirmada na MainActivity: apaga (quarentena), restaura ou esvazia. */
    fun filesApproved(what: String) {
        val fw = com.coffeelabs.monitor.guard.FileWatch
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val reply: Reply = runCatching {
                when {
                    what.startsWith("delete:") -> {
                        val rels = synchronized(stagedFiles) { stagedFiles.remove(what.removePrefix("delete:")) }
                        if (rels == null) Reply("Esse pedido de apagar já foi usado ou expirou. Peça de novo que eu monto a lista.")
                        else {
                            val d = fw.delete(ctx, rels)
                            fileList = emptyList()
                            val head = when {
                                d.ok.isEmpty() -> "Não apaguei nada."
                                else -> "Pronto: ${d.ok.size} arquivo(s) (${com.coffeelabs.monitor.util.Fmt.bytes(d.bytes)}) foram para a quarentena cifrada. Ficam ${com.coffeelabs.monitor.data.Quarantine.DAYS} dias; para desfazer: \"quarentena\". ✓"
                            }
                            val why = if (d.noSpace) " Falta espaço no celular para guardar a cópia na quarentena, então esses ficaram onde estavam." else ""
                            Reply(
                                head + why,
                                if (d.failed.isEmpty()) null else com.coffeelabs.monitor.assistant.ChatCard("Não apaguei", d.failed.map { (r, e) -> r.substringAfterLast('/') to e }, com.coffeelabs.monitor.assistant.Tone.BAD, limit = 6),
                            )
                        }
                    }
                    what.startsWith("restore:") -> {
                        if (roomsLocked) Reply("A trava está ativa e as memórias estão trancadas. Destranque antes de restaurar arquivos.", null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)))
                        else {
                            val res = fw.restore(ctx, what.removePrefix("restore:").split(',').filter { it.isNotBlank() })
                            val ok = res.filter { it.second.isSuccess }
                            val bad = res.filter { it.second.isFailure }
                            Reply(
                                when {
                                    ok.isEmpty() -> "Não consegui restaurar."
                                    ok.size == 1 -> "Restaurei ${ok.single().second.getOrNull()?.name} em ${ok.single().second.getOrNull()?.parentFile?.name}. ✓"
                                    else -> "Restaurei ${ok.size} arquivo(s) para onde estavam. ✓"
                                },
                                if (bad.isEmpty()) null else com.coffeelabs.monitor.assistant.ChatCard("Não restaurei", bad.map { (n, r) -> n to (r.exceptionOrNull()?.message ?: "erro") }, com.coffeelabs.monitor.assistant.Tone.BAD),
                            )
                        }
                    }
                    what == "purge" -> {
                        val (n, b) = fw.quarantine(ctx).purge(null)
                        Reply(if (n == 0) "A quarentena já estava vazia." else "Quarentena esvaziada: $n arquivo(s) (${com.coffeelabs.monitor.util.Fmt.bytes(b)}) apagados de vez. ✓")
                    }
                    // Storage: pausar a gravação e limpar passam pela mesma confirmação (digital/PIN)
                    what == com.coffeelabs.monitor.assistant.StoreSkill.PAUSE -> {
                        helioStore.setOn(ctx, false)
                        Reply(
                            "Gravação do Storage pausada. O que já está guardado continua lá. Para voltar: \"retomar storage\".",
                            null, listOf(ChatAction("Retomar gravação", ChatAction.Kind.ASK, query = "retomar storage")),
                        )
                    }
                    what == com.coffeelabs.monitor.assistant.StoreSkill.CLEAR -> {
                        if (roomsLocked) Reply("A trava está ativa e as memórias estão trancadas. Destranque antes de limpar o Storage.", null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)))
                        else helioStore.clear().let { n -> Reply(if (n == 0) "O Storage já estava vazio." else "Storage limpo: $n registro(s) apagados de vez. ✓ A gravação automática continua.") }
                    }
                    else -> Reply("Não entendi o pedido de arquivos. Nada foi alterado.")
                }
            }.getOrElse {
                if (what.startsWith("storage-")) Reply("Deu erro ao mexer no Storage (${it.message}). Nada foi alterado.", failed = true)
                else Reply("Deu erro ao mexer nos arquivos (${it.message}). Nada foi apagado sem a cópia conferida.", failed = true)
            }
            withContext(Dispatchers.Main) { say(reply); _thinking.value = false }
        }
    }

    /** Volta da tela do Android (triagem de chamadas ou contatos): o Hélio conta como ficou. */
    fun callSetupResult() {
        val active = CallStore.roleHeld(ctx)
        val contacts = CallStore.contactsGranted(ctx)
        val text = when {
            !active -> "O bloqueador ainda não está ativo. Se quiser tentar de novo, peça \"ativar bloqueador\"."
            !contacts -> "Bloqueador ativo ✓. Números ocultos e sua lista já estão valendo. Para silenciar desconhecidos, permita o acesso aos contatos."
            else -> "Tudo pronto ✓. O bloqueador está ativo e seus contatos sempre vão tocar."
        }
        val actions = if (active && !contacts) listOf(ChatAction("Permitir contatos", ChatAction.Kind.CONTACTS)) else emptyList()
        _chat.value = _chat.value + ChatMessage(msgId++, false, text, null, actions)
    }

    // ---------- memória do Hélio ----------
    private val memory = HelioMemory.get(app)
    @Volatile private var lastTopic: String? = null
    /** 1.44.0: o último cartão da conversa (camada: "verifique", "está privado?"). */
    @Volatile private var lastCard: com.coffeelabs.monitor.assistant.ChatCard? = null
    @Volatile private var topicTurns = 0

    // ---------- "não era isso": o Hélio aprende com os erros ----------
    private val fixFile = java.io.File(java.io.File(app.filesDir, "helio").apply { mkdirs() }, "correcoes.json")
    @Volatile private var phraseFix: com.coffeelabs.monitor.brain.PhraseFix =
        runCatching { com.coffeelabs.monitor.brain.PhraseFix.fromJson(fixFile.readText()) }.getOrDefault(com.coffeelabs.monitor.brain.PhraseFix())
    private fun saveFixes(f: com.coffeelabs.monitor.brain.PhraseFix) {
        phraseFix = f
        runCatching {
            val tmp = java.io.File(fixFile.parentFile, "correcoes.tmp")
            tmp.writeText(f.toJson())
            if (!tmp.renameTo(fixFile)) { fixFile.writeText(f.toJson()); tmp.delete() }
        }
    }
    // ---------- dados de treino (frases → comandos, formato da Kimera) ----------
    private val trainFile = java.io.File(java.io.File(app.filesDir, "helio").apply { mkdirs() }, "treino.json")
    private val trainPrefs = app.getSharedPreferences("helio_treino", android.content.Context.MODE_PRIVATE)
    @Volatile private var trainBook: com.coffeelabs.monitor.brain.TrainBook =
        runCatching { com.coffeelabs.monitor.brain.TrainBook.fromJson(trainFile.readText()) }.getOrDefault(com.coffeelabs.monitor.brain.TrainBook())
    private fun trainCollecting() = trainPrefs.getBoolean("coletar", true)

    // ---------- cérebro do Hélio (EmbeddingGemma no celular, 0.69.0) ----------
    /** Palpites do cérebro mostrados na última resposta: (sua frase, pedidos oferecidos). Tocar num deles ensina. */
    @Volatile private var pendingSense: Pair<String, List<String>>? = null

    /** Exemplos de fábrica: cada pedido conhecido com as palavras dele, as sugestões e a ajuda. */
    private val senseBuiltIn: List<Pair<String, String>> by lazy {
        runCatching {
            com.coffeelabs.monitor.assistant.Understand.knownExamples.flatMap { (label, words) -> listOf(label to label, words to label) } +
                Assistant.suggestions.map { it to it } +
                // conversa do dia a dia: "boa noita" é "boa noite", não um comando parecido
                listOf("bom dia", "boa tarde", "boa noite", "oi", "tudo bem?", "obrigado", "valeu").map { it to it } +
                listOf("qual o alerta?" to "qual o alerta?", "por que você está atento?" to "qual o alerta?", "o que está acontecendo?" to "qual o alerta?")
        }.getOrDefault(emptyList())
    }

    // ---------- comando ou conversa (1.105.0) ----------

    /** O modelo deste aparelho: (chave das suas frases, modelo, medida). Montado em segundo plano; some com o app fechado. */
    @Volatile private var actBuilt: Triple<String, com.coffeelabs.monitor.brain.ActModel, com.coffeelabs.monitor.assistant.ActStatus>? = null
    private val actBuilding = java.util.concurrent.atomic.AtomicReference<String?>(null)
    // o modelo de fábrica é treinado ao abrir o app, fora da conversa (a primeira mensagem não espera por ele)
    init { viewModelScope.launch(Dispatchers.Default) { runCatching { com.coffeelabs.monitor.assistant.SpeechActSkill.factory } } }

    /** Monta (ou refaz) o modelo com o manual e as suas frases, fora da conversa. Uma montagem por vez. */
    private fun actWarm(key: String, mine: List<com.coffeelabs.monitor.brain.ActExample>) {
        if (actBuilt?.first == key || !actBuilding.compareAndSet(null, key)) return
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val says = runCatching {
                    manualBook()?.sections.orEmpty().filter { it.title != com.coffeelabs.monitor.brain.ManualLogic.NEWS }.flatMap { it.entries }.map { it.say }
                }.getOrDefault(emptyList())
                val (model, status) = com.coffeelabs.monitor.assistant.SpeechActSkill.build(says, mine)
                actBuilt = Triple(key, model, status)
            } catch (t: Throwable) {
                Assistant.report("comando ou conversa", t)
            } finally {
                actBuilding.set(null)
            }
        }
    }

    /**
     * O "comando ou conversa?" para a conversa. Trancado pela trava: nenhuma frase sua entra no modelo.
     * Enquanto o modelo deste aparelho não fica pronto (ou está sendo refeito depois de um 👍), vale o de fábrica.
     */
    private fun actAccess(locked: Boolean): com.coffeelabs.monitor.assistant.ActAccess {
        val mine = runCatching { com.coffeelabs.monitor.assistant.SpeechActSkill.mine(trainBook.pairs, phraseFix.fixes, locked) }.getOrDefault(emptyList())
        val key = "${mine.size}:" + mine.joinToString("\u0001") { "${it.act.ordinal}${it.text}" }.hashCode()
        actWarm(key, mine)
        return com.coffeelabs.monitor.assistant.ActAccess(
            // a chave diferente = modelo de outro conjunto de frases (ex.: de antes da trava): não vale para esta conversa
            read = { q -> (actBuilt?.takeIf { it.first == key }?.second ?: com.coffeelabs.monitor.assistant.SpeechActSkill.factory).read(q) },
            status = {
                actBuilt?.takeIf { it.first == key }?.third ?: com.coffeelabs.monitor.assistant.SpeechActSkill.build(emptyList(), mine).second
            },
            mark = { phrase, act ->
                val before = trainBook
                val now = System.currentTimeMillis()
                val label = if (act == com.coffeelabs.monitor.brain.Act.CHAT) com.coffeelabs.monitor.brain.TrainBook.CHAT else com.coffeelabs.monitor.brain.TrainBook.ASK
                train { it.add(phrase, null, label, now) }
                trainBook !== before
            },
        )
    }

    private fun senseExamples(locked: Boolean) =
        com.coffeelabs.monitor.brain.SenseLogic.examples(senseBuiltIn, phraseFix.fixes, trainBook.pairs, locked)

    /** Pesquisas guardadas como textos para comparar: (tema, tema + começo dos trechos). Trancadas: nenhuma. */
    private fun senseDocs(locked: Boolean): List<Pair<String, String>> = if (locked) emptyList() else runCatching {
        com.coffeelabs.monitor.guard.StudyVault.load(ctx).items.map { st -> st.topic to (st.topic + ". " + st.quotes.take(3).joinToString(" ") { it.text }).take(700) }
    }.getOrDefault(emptyList())

    private fun senseAccess(locked: Boolean): com.coffeelabs.monitor.assistant.SenseAccess {
        val b = com.coffeelabs.monitor.brain.SenseBrain
        return com.coffeelabs.monitor.assistant.SenseAccess(
            installed = b.installed(ctx),
            enabled = b.enabled(ctx),
            installing = b.installing,
            loaded = b.loaded,
            learned = { b.learned(ctx) },
            examples = { senseExamples(locked).size },
            lastMs = b.lastMs,
            lastError = b.lastError,
            inDownloads = b.inDownloads() != null,
            guess = { q -> if (b.installed(ctx) && b.enabled(ctx)) b.guess(ctx, q, senseExamples(locked)) else null },
            study = { q -> if (b.installed(ctx) && b.enabled(ctx)) b.study(ctx, q, senseDocs(locked)) else null },
            install = { installSense(locked) },
            remove = { b.remove(ctx) },
            setEnabled = { b.setEnabled(ctx, it) },
            passages = { q -> if (b.installed(ctx) && b.enabled(ctx)) b.passages(ctx, q, helioTrechos(locked)) else null },
        )
    }

    /** Raio-X por dentro (1.28.1): o APK que o Android guarda do app, lido pelo DexXray (guardado até o app atualizar). */
    private val insideCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, com.coffeelabs.monitor.data.DexXray.Result>>()
    private fun insideOf(pkg: String): com.coffeelabs.monitor.data.DexXray.Result? = runCatching {
        val pi = ctx.packageManager.getPackageInfo(pkg, 0)
        val r = insideCache[pkg]?.takeIf { it.first == pi.lastUpdateTime }?.second
            ?: pi.applicationInfo?.sourceDir?.let { com.coffeelabs.monitor.data.DexXray.scan(java.io.File(it), pkg) }
                ?.also { insideCache[pkg] = pi.lastUpdateTime to it }
        r?.also {
            val label = pi.applicationInfo?.loadLabel(ctx.packageManager)?.toString() ?: pkg
            lastXray = com.coffeelabs.monitor.data.DexReport.Doc(label, pkg, pi.versionName, "app instalado", null, it)
        }
    }.getOrNull()

    /** Com quem o app tentou falar e o firewall barrou (1.31.0). Só os nomes; nada do conteúdo. */
    private fun firewallTried(pkg: String): List<String> =
        runCatching { com.coffeelabs.monitor.guard.HelioFirewall.log(ctx).filter { it.pkg == pkg }.map { it.host } }.getOrDefault(emptyList())

    /**
     * Repositórios do GitHub que um app usa (1.32.0): só os dados do repositório, pela conexão GitHub, SEM o seu token
     * (a consulta não fica ligada à sua conta). O resultado vai para o relatório PDF do mesmo app.
     */
    private fun githubLook(pkg: String, refs: List<com.coffeelabs.monitor.data.GhRefs.Ref>): List<com.coffeelabs.monitor.data.GhRefs.Visto> {
        val client = com.coffeelabs.monitor.github.GitHubClient("", null)
        val out = refs.map { client.look(it) }
        lastXray?.takeIf { it.pkg == pkg }?.let { lastXray = it.copy(github = out) }
        return out
    }

    /** O último Raio-X por dentro (app instalado ou arquivo APK), para o relatório em PDF (1.29.0). */
    @Volatile private var lastXray: com.coffeelabs.monitor.data.DexReport.Doc? = null
    fun xrayFileName(): String? = lastXray?.let { com.coffeelabs.monitor.data.DexReport.fileName(it) }

    /** Grava o relatório do último Raio-X por dentro no arquivo que você escolheu. */
    fun writeXrayPdf(uri: android.net.Uri) {
        val d = lastXray ?: run { say(Reply("Não tenho um Raio-X por dentro para o relatório. Peça \"por dentro do\" e o nome do app.")); return }
        viewModelScope.launch(Dispatchers.IO) {
            val msg = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use {
                    com.coffeelabs.monitor.ui.SiteReportPdf.writeLines(it, com.coffeelabs.monitor.data.DexReport.lines(d.copy(tried = firewallTried(d.pkg))), "Raio-X por dentro de ${d.label}")
                } ?: error("o Android não abriu o arquivo")
                "📄 Relatório do ${d.label} salvo. Ele traz a impressão digital das chaves, nunca a chave."
            }.getOrElse { "Não consegui salvar o PDF: ${it.message}" }
            withContext(Dispatchers.Main) { say(Reply(msg)) }
        }
    }

    /** Cérebro em trechos (1.26.0): o manual do Hélio e, sem a trava, o que você ensinou nos chats. */
    private fun helioTrechos(locked: Boolean): List<String> = runCatching {
        com.coffeelabs.monitor.brain.Trechos.doManual(manualBook()) +
            com.coffeelabs.monitor.brain.Trechos.dosChats(book.rooms.map { it.name to it.facts }, locked || roomsLocked) +
            com.coffeelabs.monitor.brain.Trechos.doPerfil(memory.perfil(), locked || roomsLocked)
    }.getOrDefault(emptyList())

    /** O que deixa o Hélio atento/em alerta: achados da última varredura (sem os apps conhecidos) e proteções que falham. */
    private fun whyPoints(): List<com.coffeelabs.monitor.assistant.WhyPoint> {
        val report = _report.value ?: runCatching { scanner.scan(kotlinx.coroutines.runBlocking { ensureApps() }).also { _report.value = it } }.getOrNull() ?: return emptyList()
        val findings = runCatching { TrustStore.applyTo(ctx, report.findings) }.getOrDefault(report.findings)
        // 1.101.0: os riscos são os MESMOS que acenderam o vermelho na última conferência ([refreshDanger]); antes o chat
        // relia outra varredura e podia não achar nada com a esfera vermelha
        val risks = dangerHigh ?: findings.filter { it.severity == Severity.HIGH }
        return risks.map { com.coffeelabs.monitor.assistant.WhyPoint(it.title, it.detail, true, it.action, it.packageName, it.id) } +
            findings.filter { it.severity == Severity.MEDIUM }.map { com.coffeelabs.monitor.assistant.WhyPoint(it.title, it.detail, false, it.action, it.packageName, it.id) } +
            report.checks.filter { !it.ok }.map { com.coffeelabs.monitor.assistant.WhyPoint(it.title, it.detail, false, it.action, it.packageName, it.id) }
    }

    /** 1.101.0: desde quando o Hélio está vermelho e quando foi o último pânico (para o chat dizer o porquê). */
    private fun alarmInfo(): com.coffeelabs.monitor.assistant.AlarmInfo = com.coffeelabs.monitor.assistant.AlarmInfo(
        since = if (com.coffeelabs.monitor.ui.theme.Helio.alarm) alarmPrefs.getLong("since", 0L) else 0L,
        panicAt = ctx.getSharedPreferences("helio_panic", android.content.Context.MODE_PRIVATE).getLong("t", 0L),
    )

    // ---------- Gemma Professor (0.72.0) ----------
    private val profPrefs by lazy { ctx.getSharedPreferences("helio_professor", android.content.Context.MODE_PRIVATE) }
    /** Frases que não pedem mais aula: você recusou, ou o professor disse que eram conversa. */
    private fun profDone(): Set<String> = profPrefs.getStringSet("done", emptySet()).orEmpty()
    private fun profMarkDone(phrase: String) {
        val all = (profDone() + com.coffeelabs.monitor.brain.ChatBook.norm(phrase)).toList().takeLast(500).toSet()
        profPrefs.edit().putStringSet("done", all).apply()
    }
    private val lessons = java.util.ArrayDeque<com.coffeelabs.monitor.brain.Lesson>()
    @Volatile private var studying = false

    private fun professorAccess(locked: Boolean): com.coffeelabs.monitor.assistant.ProfessorAccess {
        val sense = com.coffeelabs.monitor.brain.SenseBrain.let { it.installed(ctx) && it.enabled(ctx) }
        val talk = com.coffeelabs.monitor.brain.TalkBrain.let { it.installed(ctx) && it.enabled(ctx) }
        return com.coffeelabs.monitor.assistant.ProfessorAccess(
            ready = sense && talk && !locked,
            missing = when {
                locked -> "das memórias destrancadas (a trava de pânico está ativa)"
                !sense -> "do cérebro ligado (\"instalar cérebro do Hélio\")"
                !talk -> "da conversa livre ligada (\"instalar conversa livre\")"
                else -> null
            },
            pending = com.coffeelabs.monitor.brain.TeachLogic.pending(trainBook.pairs, phraseFix.fixes, profDone()).size,
            studying = studying,
            current = { synchronized(lessons) { lessons.peekFirst()?.let { it to lessons.size - 1 } } },
            start = { startClass() },
            answer = { ok -> lessonAnswer(ok) },
            skip = { synchronized(lessons) { lessons.pollFirst() } },
            stop = { synchronized(lessons) { lessons.clear() } },
        )
    }

    /** O Gemma estuda as frases pendentes (em segundo plano) e a primeira sugestão chega no chat. */
    private fun startClass() {
        if (studying) return
        studying = true
        viewModelScope.launch(Dispatchers.IO) {
            val T = com.coffeelabs.monitor.brain.TeachLogic
            var none = 0
            var failed = false
            try {
                val phrases = T.pending(trainBook.pairs, phraseFix.fixes, profDone())
                val examples = senseExamples(false)
                // 1) o entendimento acha, para cada frase, os pedidos mais parecidos (a lista fechada do professor)
                val drafts = phrases.mapNotNull { ph ->
                    val g = com.coffeelabs.monitor.brain.SenseBrain.guess(ctx, ph, examples) ?: run { failed = true; return@mapNotNull null }
                    g.filter { it.score >= 0.35f }.take(T.OPTIONS).map { it.target }.takeIf { it.isNotEmpty() }?.let { com.coffeelabs.monitor.brain.LessonDraft(ph, it) }
                        ?: run { profMarkDone(ph); none++; null }
                }
                // 2) o Gemma escolhe um deles (ou "nenhum"), em lotes
                for (batch in drafts.chunked(T.BATCH)) {
                    val raw = com.coffeelabs.monitor.brain.TalkBrain.ask(ctx, T.SYSTEM, T.prompt(batch)) ?: run { failed = true; null } ?: break
                    T.parse(raw, batch).forEachIndexed { i, l ->
                        if (l == null) { profMarkDone(batch[i].phrase); none++ } else synchronized(lessons) { lessons.addLast(l) }
                    }
                }
            } finally { studying = false }
            val first = synchronized(lessons) { lessons.peekFirst()?.let { it to lessons.size - 1 } }
            withContext(Dispatchers.Main) {
                say(
                    when {
                        first != null -> com.coffeelabs.monitor.assistant.ProfessorSkill.show(first, "O Gemma revisou as frases." + if (none > 0) " $none eram conversa (sem comando)." else "")
                        failed -> Reply("O Gemma não conseguiu dar a aula agora (o motor não respondeu). Tente de novo em instantes.")
                        else -> Reply("O Gemma revisou e achou que todas eram conversa, sem comando. 🎓 Nada para aprovar desta vez.")
                    },
                )
            }
        }
    }

    /** 1.14.2: "sim", "não", "ok", "feito"… nunca viram correção nem treino (respondem à última pergunta do Hélio). */
    private fun metaWord(phrase: String): Boolean = com.coffeelabs.monitor.assistant.TalkSkill.isMeta(com.coffeelabs.monitor.brain.ChatBook.norm(phrase))

    /** Sua resposta à sugestão: certo vira correção (como o "não era isso"); não, o professor não pergunta mais. */
    private fun lessonAnswer(ok: Boolean) {
        val l = synchronized(lessons) { lessons.pollFirst() } ?: return
        if (!ok) { profMarkDone(l.phrase); return }
        val now = System.currentTimeMillis()
        if (metaWord(l.phrase)) { profMarkDone(l.phrase); return }
        phraseFix.add(l.phrase, l.target, now, ::metaWord).first?.let { next ->
            saveFixes(next)
            train { it.add(l.phrase, l.target, "correcao", now) }
            coachEdit { it.solved(l.phrase) }
            runCatching {
                com.coffeelabs.monitor.store.HelioStore.record(
                    com.coffeelabs.monitor.store.StoreLogic.APRENDIZADO, com.coffeelabs.monitor.store.StoreLogic.KIND_LEARN, 0,
                    "Aula: \"${l.phrase.take(60)}\"", mapOf("frase" to l.phrase, "quer dizer" to l.target, "professor" to "Gemma"),
                )
            }
        }
    }

    // ---------- conversa livre (Gemma 4 E2B no celular, 0.70.0) ----------
    private fun talkAccess(locked: Boolean, room: String): com.coffeelabs.monitor.assistant.TalkAccess {
        val t = com.coffeelabs.monitor.brain.TalkBrain
        return com.coffeelabs.monitor.assistant.TalkAccess(
            installed = t.installed(ctx),
            enabled = t.enabled(ctx),
            installing = t.installing,
            progress = t.progress,
            partial = t.partial(ctx),
            loaded = t.loaded,
            backend = t.backend(ctx),
            lastMs = t.lastMs,
            lastError = t.lastError,
            onWifi = t.onWifi(ctx),
            inDownloads = t.inDownloads() != null,
            reply = { q, library, lookup ->
                // no Storm (código colado) o modelo não entra; com as memórias trancadas, sem histórico
                if (room == "storm") null
                else {
                    val past = if (locked) emptyList() else _chat.value.let { all ->
                        // a sua pergunta já está na tela: o histórico é o que veio antes dela
                        (if (all.lastOrNull()?.fromUser == true) all.dropLast(1) else all).map { it.fromUser to it.text }
                    }
                    t.reply(ctx, q, past, library, lookup)
                }
            },
            install = { installTalk() },
            remove = { t.remove(ctx) },
            setEnabled = { t.setEnabled(ctx, it) },
            classify = { pedido -> t.ask(ctx, com.coffeelabs.monitor.brain.INSTRUCAO_CLASSIFICADOR, pedido, maxTokens = 48) },
        )
    }

    /** Instala a conversa livre em segundo plano (pasta Download, senão download no Wi-Fi) e avisa no chat quando terminar. */
    private fun installTalk() {
        val t = com.coffeelabs.monitor.brain.TalkBrain
        viewModelScope.launch(Dispatchers.Main) { watchDownloads() }
        viewModelScope.launch(Dispatchers.IO) {
            val local = t.inDownloads()
            val why = runCatching { if (local != null) t.installFrom(ctx, local, move = false) else t.download(ctx) }.getOrElse { it.message ?: "falhou" }
            withContext(Dispatchers.Main) {
                say(
                    if (why == null) Reply(
                        "Conversa livre instalada e conferida (SHA-256) ✓ Quando eu não tiver um comando para a sua frase, eu converso. " +
                            "O que o modelo escrever vem marcado com ✨. A primeira resposta demora um pouco (ele carrega na hora).",
                        null, listOf(ChatAction("Conversa livre", ChatAction.Kind.ASK, query = com.coffeelabs.monitor.assistant.ConversaSkill.ASK_STATUS)),
                    ) else Reply("Não instalei a conversa livre: $why."),
                )
            }
        }
    }

    /** Instala o cérebro em segundo plano (pasta Download, senão download) e avisa no chat quando terminar. */
    private fun installSense(locked: Boolean) {
        val b = com.coffeelabs.monitor.brain.SenseBrain
        viewModelScope.launch(Dispatchers.Main) { watchDownloads() }
        viewModelScope.launch(Dispatchers.IO) {
            val local = b.inDownloads()
            val why = runCatching { if (local != null) b.installFrom(ctx, local, move = false) else b.download(ctx) }.getOrElse { it.message ?: "falhou" }
            if (why == null) b.warm(ctx, senseExamples(locked), senseDocs(locked) + helioTrechos(locked).map { it to it })
            withContext(Dispatchers.Main) {
                say(
                    if (why == null) Reply(
                        "Cérebro instalado e conferido (SHA-256) ✓ Ele roda só no celular. Agora, quando eu não entender uma frase pelas regras, comparo pelo sentido. " +
                            "Estou aprendendo os exemplos em segundo plano.",
                        null, listOf(ChatAction("Cérebro do Hélio", ChatAction.Kind.ASK, query = com.coffeelabs.monitor.assistant.SenseSkill.ASK_STATUS)),
                    ) else Reply("Não instalei o cérebro: $why."),
                )
            }
        }
    }
    private fun saveTrain(b: com.coffeelabs.monitor.brain.TrainBook) {
        trainBook = b
        runCatching {
            val tmp = java.io.File(trainFile.parentFile, "treino.tmp")
            tmp.writeText(b.toJson())
            if (!tmp.renameTo(trainFile)) { trainFile.writeText(b.toJson()); tmp.delete() }
        }
    }
    /** Anota um par (só se a coleta estiver ligada). */
    private fun train(edit: (com.coffeelabs.monitor.brain.TrainBook) -> com.coffeelabs.monitor.brain.TrainBook) {
        if (!trainCollecting()) return
        runCatching {
            val old = trainBook
            val next = edit(old)
            if (next == old) return@runCatching
            saveTrain(next)
            // Storage: par novo, ou que mudou de comando ou de origem (👍, correção), vira registro. A mesma frase repetida não entra de novo.
            next.pairs.lastOrNull { p -> old.pairs.none { it.phrase == p.phrase && it.cmd == p.cmd && it.source == p.source } }?.let { p ->
                helioStore.record(
                    com.coffeelabs.monitor.store.StoreLogic.TREINO, com.coffeelabs.monitor.store.StoreLogic.KIND_TRAIN, 0,
                    com.coffeelabs.monitor.store.StoreLogic.trainTitle(p.phrase, p.cmd, p.source),
                    buildMap { put("frase", p.phrase); p.cmd?.let { put("comando", it) }; put("origem", p.source) },
                    p.time,
                )
            }
        }
    }
    private val _trainExport = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val trainExport: kotlinx.coroutines.flow.SharedFlow<Unit> = _trainExport
    fun requestTrainExport() { _trainExport.tryEmit(Unit) }

    /** Você escolheu onde salvar: grava o arquivo de treino ali (e só ali). */
    fun exportTraining(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val b = trainBook
            val ok = runCatching {
                val now = java.time.OffsetDateTime.now().withNano(0).toString()
                (ctx.contentResolver.openOutputStream(uri, "wt") ?: error("não abriu")).use { it.write(b.export(BuildConfig.VERSION_NAME, now).toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            withContext(Dispatchers.Main) {
                say(Reply(if (ok) "Salvei ${b.pairs.size} frases no arquivo que você escolheu, no mesmo formato da Kimera. Eu não envio para lugar nenhum." else "Não consegui gravar o arquivo nesse lugar. Tente escolher outra pasta."))
            }
        }
    }

    /** Última pergunta sua (a que o botão "não era isso" corrige). */
    @Volatile private var lastAsked: String? = null
    /** 1.105.0: a última resposta foi a uma conversa (o 👍 nela ensina "isso é conversa", não "isso é pedido"). */
    @Volatile private var lastChat = false
    /** 1.76.0: a pergunta do Hélio que esperava resposta quando você mandou [lastAsked] e a fala virou pedido ("resposta pergunta <tema>: %s"). */
    @Volatile private var lastAnswerFill: String? = null
    /** Depois do "não era isso": a sua próxima frase é o que você queria dizer. */
    @Volatile private var pendingFix: String? = null
    /** Quando o "não era isso" (ou a pergunta do treino) foi armado. Passou de [PENDING_TTL] ou você saiu do app: não vale mais. */
    @Volatile private var pendingFixAt = 0L
    @Volatile private var pendingSenseAt = 0L

    /** Saiu do app por pelo menos [com.coffeelabs.monitor.store.RecapLogic.AWAY_MIN]: o que ficou esperando resposta é esquecido. */
    private fun forgetPending() {
        pendingFix = null
        pendingSense = null
        pendingOffer = emptyList()
    }

    // ---------- resumo: quando você saiu do app ----------
    private val awayPrefs by lazy { ctx.getSharedPreferences("helio_resumo", android.content.Context.MODE_PRIVATE) }

    /** Quando você saiu do app da última vez (a saída que durou pelo menos 2 min). null = ainda não sei. */
    private fun lastLeft(): Long? = awayPrefs.getLong("saiu", 0L).takeIf { it > 0L }

    /** O app foi para segundo plano (true) ou voltou (false). Guarda a hora no disco: vale mesmo se o Android fechar o Hélio. */
    private fun markAway(hidden: Boolean) = runCatching {
        val now = System.currentTimeMillis()
        if (hidden) { awayPrefs.edit().putLong("oculto", now).apply(); return@runCatching }
        val since = awayPrefs.getLong("oculto", 0L)
        if (since > 0L && now - since >= com.coffeelabs.monitor.store.RecapLogic.AWAY_MIN) {
            awayPrefs.edit().putLong("saiu", since).putLong("oculto", 0L).apply()
            forgetPending()
        } else if (since > 0L) awayPrefs.edit().putLong("oculto", 0L).apply()
    }

    /** O manual do Hélio (assets/helio/manual.md), lido uma vez. */
    @Volatile private var manualCache: com.coffeelabs.monitor.brain.Manual? = null
    private fun manualBook(): com.coffeelabs.monitor.brain.Manual? = manualCache ?: runCatching {
        ctx.assets.open("helio/manual.md").bufferedReader().use { com.coffeelabs.monitor.brain.ManualLogic.parse(it.readText()) }
    }.getOrNull()?.also { manualCache = it }

    private fun recapAccess(locked: Boolean) = com.coffeelabs.monitor.assistant.RecapAccess(
        locked = locked,
        left = lastLeft(),
        events = { from, to -> helioStore.between(from, to, null, 400, routine = false) },
        samples = { from, to -> helioStore.between(from, to, com.coffeelabs.monitor.store.StoreLogic.SISTEMA, 2000, routine = true) },
    )

    // ---------- aprender com o que não entendeu ----------
    // A mesma frase ficou sem resposta 3 vezes: o Hélio pergunta o que você queria, e a resposta vira correção.
    private val coachPrefs by lazy { ctx.getSharedPreferences("helio_coach", android.content.Context.MODE_PRIVATE) }
    @Volatile private var coach: com.coffeelabs.monitor.brain.MissCoach =
        runCatching { com.coffeelabs.monitor.brain.MissCoach.fromJson(ctx.getSharedPreferences("helio_coach", android.content.Context.MODE_PRIVATE).getString("book", "[]") ?: "[]") }
            .getOrDefault(com.coffeelabs.monitor.brain.MissCoach())

    @Synchronized private fun coachEdit(change: (com.coffeelabs.monitor.brain.MissCoach) -> com.coffeelabs.monitor.brain.MissCoach) {
        val next = runCatching { change(coach) }.getOrDefault(coach)
        if (next == coach) return
        coach = next
        runCatching { coachPrefs.edit().putString("book", next.toJson()).apply() }
    }

    /**
     * Frase sem resposta: conta. Na 3ª vez devolve a pergunta do Hélio (com palpites, se algum comando parecer),
     * e a sua próxima mensagem vira a correção, pelo mesmo caminho do "não era isso".
     */
    private fun coachOnMiss(q: String): ChatMessage? {
        coachEdit { it.missed(q, System.currentTimeMillis()) }
        if (!coach.shouldAsk(q)) return null
        coachEdit { it.asked(q) }
        pendingFix = q
        pendingFixAt = System.currentTimeMillis()
        val known = runCatching { Assistant.suggestions + com.coffeelabs.monitor.assistant.Understand.knownLabels }.getOrDefault(emptyList())
        val guesses = com.coffeelabs.monitor.brain.MissCoach.guess(q, known)
        val opts = guesses.map { ChatAction(it, ChatAction.Kind.ASK, query = it) } + ChatAction("Deixa pra lá", ChatAction.Kind.ASK, query = "deixa pra lá")
        val hint = if (guesses.isEmpty()) "Me diz com outras palavras o que você queria" else "Era uma destas? Toque nela ou escreva do seu jeito"
        return ChatMessage(msgId++, false, "Já é a ${coach.count(q)}ª vez que você diz \"$q\" e eu não entendo. Quero aprender. $hint, que eu guardo para as próximas.", null, opts)
    }
    /** O que a última pergunta queria dizer (o 👍 confirma isso). null = ele não entendeu. */
    @Volatile private var lastMeant: String? = null
    /** Resposta que recebeu o seu 👍 (a tela mostra "anotado" no lugar dos botões). */
    private val _liked = MutableStateFlow<Long?>(null)
    val liked: StateFlow<Long?> = _liked
    /** A última resposta foi "não entendi"? (aí só aparece o "não era isso", sem 👍) */
    private val _lastMissed = MutableStateFlow(false)
    val lastMissed: StateFlow<Boolean> = _lastMissed

    /** O que o Hélio entendeu de fato na última pergunta, e se ela dependia do assunto (essas não travam). */
    @Volatile private var lastHeard: String? = null
    @Volatile private var lastFollowed = false

    /**
     * Você aprovou a resposta: a frase vira exemplo confirmado para o treino e o acerto fica travado
     * (se o Hélio precisou adivinhar — erro de digitação, enrolação, sinônimo —, a frase passa a ir direto para o que ele entendeu).
     * Perguntas que dependem do assunto ("quem mais usou?") não travam, senão valeriam sempre para o mesmo tema.
     */
    fun thumbsUp() {
        val id = _correctable.value ?: return
        val q = lastAsked ?: return
        val meant = lastMeant ?: q
        _correctable.value = null
        _liked.value = id
        com.coffeelabs.monitor.ui.theme.Helio.joy++
        val now = System.currentTimeMillis()
        if (metaWord(q)) return // "sim" com 👍 não vira treino: o "sim" depende da pergunta de antes
        // 1.105.0: 👍 numa resposta de conversa confirma que a frase era conversa (antes entrava como pedido e confundia o cérebro)
        if (lastChat) { train { it.add(q, null, com.coffeelabs.monitor.brain.TrainBook.CHAT, now) }; return }
        train { it.add(q, meant, "joinha", now) }
        val heard = lastHeard
        if (!lastFollowed && heard != null && phraseFix.resolve(q) == null &&
            com.coffeelabs.monitor.brain.ChatBook.norm(heard) != com.coffeelabs.monitor.brain.ChatBook.norm(q)
        ) phraseFix.add(q, heard, now, ::metaWord).first?.let { saveFixes(it) }
    }

    // ---------- voz do Hélio ----------
    private val voicePrefs = app.getSharedPreferences("helio_voz", android.content.Context.MODE_PRIVATE)
    private fun voiceOn() = voicePrefs.getBoolean("falar", true)
    /** A próxima pergunta veio do microfone (aí a resposta é falada). */
    @Volatile private var byVoice = false
    /** A voz (só liga na primeira vez que for usada). */
    private var mouthMade = false
    private val mouth: com.coffeelabs.monitor.voice.VoiceOutput by lazy {
        mouthMade = true
        com.coffeelabs.monitor.voice.VoiceOutput(ctx) { msg -> viewModelScope.launch(Dispatchers.Main) { voiceNotice(msg) } }
    }
    private fun speakNow(text: String) {
        mouth.speak(text.removePrefix(com.coffeelabs.monitor.brain.TalkLogic.MARK))
        viewModelScope.launch { delay(4000); mouth.checkAvailable() }
    }
    override fun onCleared() {
        com.coffeelabs.monitor.guard.NotifStore.onChange = null
        com.coffeelabs.monitor.guard.HelioFirewall.listener = null
        com.coffeelabs.monitor.voice.VoiceBridge.unregister(wakeHandler)
        runCatching { ctx.unregisterReceiver(pkgReceiver) }
        if (mouthMade) mouth.shutdown()
        super.onCleared()
    }

    /** Para de falar na hora (tocou no microfone, mandou outra mensagem, saiu do app). */
    fun stopSpeaking() { if (mouthMade) mouth.stop() }
    /** Pergunta falada no microfone: responde falando (se a voz estiver ligada). */
    fun askByVoice(text: String) {
        // pânico nunca por voz: só pelo botão (pedido do dono)
        val why = com.coffeelabs.monitor.voice.WakeText.refusal(text, background = false, panic = PanicSkill.matches(Assistant.normalize(text)))
        if (why != null) {
            refuseByVoice(text, Reply(why, null, listOf(ChatAction("🔒 Travar agora", ChatAction.Kind.PANIC, danger = true))), speak = voiceOn())
            return
        }
        byVoice = true; ask(text); byVoice = false // o ask lê a marca na hora, antes de responder
    }

    // ---------- escuta "Hélio, …" (0.54.0) ----------
    /** O pedido veio do chamado "Hélio" com o app fechado: a resposta é sempre falada. */
    @Volatile private var byWake = false
    /** Hélio "reserva": criado pela escuta porque o app estava fechado de vez (sem tela). */
    @Volatile private var spare = false
    private val wakeHandler: (String) -> Unit = { askFromWake(it) }
    // quem atende o chamado é este Hélio (o reserva, se houver, sai de cena); depois de wakeHandler existir
    init { com.coffeelabs.monitor.voice.VoiceBridge.register(wakeHandler, spare = false) }

    /** Recusa por voz: mostra a sua fala e a resposta na conversa e fala a resposta. */
    private fun refuseByVoice(text: String, reply: Reply, speak: Boolean) {
        _chat.value = _chat.value + ChatMessage(msgId++, true, text.trim())
        say(reply)
        if (speak) speakNow(reply.text)
    }

    /** Chamado pela escuta (thread principal) depois de ouvir "Hélio" e o pedido. */
    fun askFromWake(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        // app na tela: igual ao microfone do chat
        if (com.coffeelabs.monitor.guard.HelioPopup.appVisible && !spare) { askByVoice(q); return }
        val why = com.coffeelabs.monitor.voice.WakeText.refusal(
            q, background = true,
            panic = PanicSkill.matches(Assistant.normalize(q)),
            github = isGithubAsk(q),
            appLock = com.coffeelabs.monitor.guard.AppLock.enabled(ctx),
        )
        if (why != null) { refuseByVoice(q, Reply(why), speak = true); return }
        if (_thinking.value) { speakNow("Ainda estou terminando a resposta anterior."); return }
        viewModelScope.launch(Dispatchers.IO) {
            // com o app fechado a leitura de 2 em 2 s está parada: pega uma leitura nova antes de responder
            freshLive()
            withContext(Dispatchers.Main) { byWake = true; byVoice = true; ask(q); byVoice = false; byWake = false }
        }
    }

    /** Uma leitura do aparelho agora (bateria, RAM, espaço…), para responder com o app fechado. */
    private fun freshLive() = runCatching {
        _live.value = LiveSnapshot(
            timestamp = System.currentTimeMillis(),
            battery = reader.battery(),
            memory = reader.memory(),
            storage = reader.storage(),
            cpu = reader.cpu(),
            thermal = reader.thermal(),
            network = reader.network(),
            device = reader.device().copy(uptimeMs = SystemClock.elapsedRealtime()),
            rxBytesPerSec = 0L,
            txBytesPerSec = 0L,
        )
    }

    /** A escuta criou este Hélio porque o app estava fechado de vez: ele só responde, sem tela. */
    fun becomeSpare() {
        spare = true
        _visible.value = false
        com.coffeelabs.monitor.voice.VoiceBridge.register(wakeHandler, spare = true)
    }

    /** Cartão do diagnóstico da escuta ("escuta do hélio"). */
    private fun wakeDiag(): List<Pair<String, String>> {
        val d = com.coffeelabs.monitor.voice.WakeDiag
        val now = System.currentTimeMillis()
        return listOf(
            "Ouvindo desde" to d.ago(d.startedAt, now),
            "Fonte do microfone" to d.source.ifBlank { "abrindo…" },
            "Último som" to d.ago(d.lastSoundAt, now),
            "Último som com o app fechado" to d.ago(d.hiddenSoundAt, now),
            "Silenciado pelo Android" to (if (d.silencedNow) "sim, agora" else if (d.silencedSeen > 0) "${d.silencedSeen} vez(es)" else "não"),
            "Microfone reaberto" to "${d.reopens} vez(es)",
            "Último chamado ouvido" to d.ago(d.lastWakeAt, now),
            "Último pedido entregue" to d.ago(d.lastDeliverAt, now),
            "O que ele entendeu" to d.lastHeard.ifBlank { "nada ainda" },
            "Resultado" to d.lastOutcome.ifBlank { "nada ainda" },
            "Ouvido guiado" to (if (!d.guided) "não abriu (segue o ouvido livre)" else if (d.usedGuided) "ligado · valeu no último pedido" else "ligado"),
            "O que o guiado entendeu" to d.lastGuided.replace("[unk]", "…").ifBlank { "nada ainda" },
            "Bateria do Hélio" to (if (Perms.ignoringBatteryOptimizations(ctx)) "sem restrição" else "com restrição"),
        )
    }

    /** Ao abrir o app: religa a escuta que você deixou ligada (o Android não deixa religar sozinho). */
    private fun resumeWake() {
        if (spare || !com.coffeelabs.monitor.voice.WakePrefs.on(ctx)) return
        com.coffeelabs.monitor.voice.WakeService.problem?.let { p ->
            com.coffeelabs.monitor.voice.WakeService.problem = null
            say(Reply("A escuta do chamado \"Hélio\" parou: $p. Para tentar de novo: \"ligar escuta\"."))
            com.coffeelabs.monitor.voice.WakePrefs.setOn(ctx, false)
            return
        }
        if (!com.coffeelabs.monitor.voice.WakeService.running && com.coffeelabs.monitor.voice.WakeModel.installed(ctx) &&
            com.coffeelabs.monitor.voice.WakeService.micGranted(ctx)
        ) com.coffeelabs.monitor.voice.WakeService.start(ctx)
    }

    /** Qual resposta mostra o botão "não era isso" (só a última que respondeu uma pergunta sua). */
    private val _correctable = MutableStateFlow<Long?>(null)
    val correctable: StateFlow<Long?> = _correctable

    /** Você tocou em "não era isso": o Hélio pergunta o que você queria. */
    fun notThis() {
        val q = lastAsked ?: return
        if (_thinking.value) return
        _correctable.value = null
        // 1.76.0: a sua fala respondia à pergunta do Hélio e ele leu como pedido: era a resposta (anota só com o "sim").
        // Não vira correção de frase, para "fones" não passar a querer dizer outra coisa para sempre.
        lastAnswerFill?.let { fill ->
            lastAnswerFill = null
            com.coffeelabs.monitor.assistant.PerguntasSkill.eraResposta(fill, q, locked = roomsLocked)?.let { r ->
                say(r)
                convoExpect = r.onYes?.let { com.coffeelabs.monitor.brain.Expect(it, System.currentTimeMillis()) }
                return
            }
        }
        pendingFix = q
        pendingFixAt = System.currentTimeMillis()
        train { it.doubt(q, System.currentTimeMillis()) }
        val norm = com.coffeelabs.monitor.brain.ChatBook.norm(q)
        val opts = Assistant.suggestionsFor(memory).filter { com.coffeelabs.monitor.brain.ChatBook.norm(it) != norm }.take(4)
            .map { ChatAction(it, ChatAction.Kind.ASK, query = it) } + ChatAction("Deixa pra lá", ChatAction.Kind.ASK, query = "deixa pra lá")
        say(Reply("Entendi errado, então. O que você queria quando disse \"$q\"? Escreva do seu jeito ou toque numa opção.", null, opts))
    }
    private val weatherStore = com.coffeelabs.monitor.weather.WeatherStore(ctx)
    private val _suggestions = MutableStateFlow(Assistant.suggestionsFor(memory))
    val suggestions: StateFlow<List<String>> = _suggestions

    /** Internet por dia, do mais antigo para hoje (precisa do acesso ao uso). */
    private fun dataPerDay(days: Int): List<Pair<String, Long>> {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
        val todayStart = cal.timeInMillis
        val fmt = java.text.SimpleDateFormat("dd/MM", java.util.Locale("pt", "BR"))
        return (days - 1 downTo 0).map { back ->
            val start = todayStart - back * DAY
            val end = if (back == 0) System.currentTimeMillis() else start + DAY
            val label = if (back == 0) "hoje" else fmt.format(java.util.Date(start))
            label to dataByUid(ctx, start, end).values.sum()
        }
    }

    // ---------- GitHub ----------
    private val ghStore = GitHubStore(app)

    private fun saveGitHubToken(token: String): String {
        val user = ghStore.user
        return try {
            if (user != null) {
                val n = GitHubClient(user, token).repos().size
                ghStore.setToken(token)
                GitHubWatcher.check(ctx, notify = false)
                VisitGuard.check(ctx, notify = false) // só anota os números de hoje
                VisitGuard.schedule(ctx)
                "Token guardado, criptografado só aqui no celular. Agora acompanho $n repositórios, incluindo os privados. Apaguei o token da conversa."
            } else {
                ghStore.setToken(token)
                "Guardei o token (criptografado). Agora me diga seu usuário do GitHub, por exemplo: \"meu github é fulano\"."
            }
        } catch (e: GitHubException) {
            "Esse token não funcionou: ${e.message} Confira se copiou inteiro e se deu as permissões de leitura."
        } catch (e: Exception) {
            "Não consegui falar com o GitHub agora (sem internet?). Tente colar o token de novo daqui a pouco."
        }
    }

    private fun githubAccess(): GitHubAccess = GitHubAccess(
        user = ghStore.user,
        hasToken = ghStore.hasToken,
        lastCheck = ghStore.lastCheck,
        lastError = ghStore.lastError,
        connect = { u ->
            try {
                GitHubClient(u, ghStore.token()).repos()
                ghStore.user = u
                GitHubWatcher.check(ctx, notify = false) // anota como está, sem avisar coisas antigas
                GitHubWatcher.schedule(ctx)
                null
            } catch (e: GitHubException) {
                e.message
            } catch (e: Exception) {
                "sem conexão com a internet agora."
            }
        },
        disconnect = {
            ghStore.disconnect()
            ghStore.setToken(null)
            GitHubWatcher.cancel(ctx)
            VisitGuard.setEnabled(ctx, false)
            com.coffeelabs.monitor.github.GhPanelStore.clear(ctx)
        },
        recent = { GitHubWatcher.client(ghStore)?.events(null)?.first?.map { it.second } ?: emptyList() },
        repos = { (GitHubWatcher.client(ghStore)?.repos() ?: emptyList()).also { list -> if (list.isNotEmpty()) ghStore.repoNames = list.map { it.name }.toSet() } },
        builds = {
            val gh = GitHubWatcher.client(ghStore)
            gh?.repos()
                ?.filter { System.currentTimeMillis() - it.pushedAt < 30 * DAY }
                ?.take(6)
                ?.mapNotNull { r -> runCatching { gh.lastRun(r.fullName) }.getOrNull() }
                ?: emptyList()
        },
        isOn = { ghStore.isOn(it) },
        setOn = { k, v -> ghStore.setOn(k, v) },
        repoNames = ghStore.repoNames,
        detail = { name ->
            val gh = GitHubWatcher.client(ghStore)
            val owner = ghStore.user
            if (gh == null || owner == null) null else gh.repoDetail("$owner/$name")
        },
        search = { term -> GitHubWatcher.client(ghStore)?.search(term) ?: emptyList() },
        traffic = {
            val gh = GitHubWatcher.client(ghStore)
            gh?.repos()?.take(8)?.mapNotNull { r -> runCatching { gh.traffic(r.fullName) }.getOrNull() } ?: emptyList()
        },
        panel = false,
        cloneDays = {
            val gh = GitHubWatcher.client(ghStore)
            gh?.repos()?.take(6)?.mapNotNull { r ->
                val t = runCatching { gh.traffic(r.fullName) }.getOrNull() ?: return@mapNotNull null
                val days = t.cloneDays.filter { it.second > 0 }.takeLast(4)
                if (days.isEmpty()) null else r.name to days.map { (d, n) -> gh.cloneDay(r.fullName, d, n, n) }
            } ?: emptyList()
        },
        secrets = {
            val gh = GitHubWatcher.client(ghStore)
            gh?.repos()?.take(8)?.flatMap { r -> runCatching { gh.secrets(r.fullName) }.getOrDefault(emptyList()).map { r.name to it } } ?: emptyList()
        },
        stargazers = { full -> GitHubWatcher.client(ghStore)?.stargazers(full) ?: emptyList() },
        visitsOn = VisitGuard.enabled(ctx),
        setVisits = { on ->
            VisitGuard.setEnabled(ctx, on)
            if (on) { VisitGuard.unmute(ctx); VisitGuard.check(ctx, notify = false) }
        },
        muteVisits = { VisitGuard.muteFor(ctx, it) },
        visitHistory = { VisitGuard.history(ctx) },
        securityAlerts = { name ->
            val gh = GitHubWatcher.client(ghStore)
            val repos = runCatching { gh?.repos() }.getOrNull().orEmpty()
                .filter { name == null || it.name.equals(name, ignoreCase = true) }
            repos.map { r ->
                r.name to com.coffeelabs.monitor.github.SecurityWatch.KINDS.associateWith { k -> gh?.securityAlerts(r.fullName, k) }
            }
        },
    )

    // ---------- configurações (1.37.0) ----------
    private val _settings = MutableStateFlow<SettingsState?>(null)
    /** null = tela fechada. */
    val settings: StateFlow<SettingsState?> = _settings

    fun openSettings() {
        _settings.value = SettingsState(
            name = sealedGet("nome_usuario"),
            driveOn = com.coffeelabs.monitor.brain.DriveBackup.connected(ctx),
            driveLast = com.coffeelabs.monitor.brain.DriveBackup.last(ctx),
            owner = com.coffeelabs.monitor.brain.GoogleLogin.owner(ctx)?.email,
            backdrop = backdrop.id,
        )
    }

    fun closeSettings() { _settings.value = null }

    /** Salva como o Hélio te chama (vazio = tirar o nome). O nome fica só neste celular, trancado com a chave do chip. */
    fun settingsName(raw: String) {
        if (com.coffeelabs.monitor.ui.SettingsLogic.nameProblem(raw) != null) return
        val n = com.coffeelabs.monitor.ui.SettingsLogic.nameToSave(raw)
        // "nome_perguntado" fica marcado: tirar o nome não faz o Hélio perguntar de novo
        sealedPut("nome_usuario", n)
        assistantPrefs.edit().putBoolean("nome_perguntado", true).apply()
        nameWaiting = false
        _settings.value = _settings.value?.copy(name = n)
    }

    /** "Verificar conta": pergunta ao Google, pelo conector do Drive, qual é o e-mail da conta conectada. Só leitura. */
    fun settingsCheckDrive() {
        val s = _settings.value ?: return
        if (s.checking) return
        val backup = com.coffeelabs.monitor.brain.DriveBackup
        if (!backup.connected(ctx)) { _settings.value = s.copy(driveOn = false, driveEmail = null, driveError = null, driveChecked = false); return }
        _settings.value = s.copy(checking = true, driveError = null)
        viewModelScope.launch(Dispatchers.IO) {
            val r = backup.accountEmail(ctx)
            withContext(Dispatchers.Main) {
                // fechou a tela enquanto verificava: não reabre
                val now = _settings.value ?: return@withContext
                _settings.value = now.copy(
                    checking = false, driveChecked = r.isSuccess,
                    driveEmail = r.getOrNull(),
                    driveError = r.exceptionOrNull()?.let { backup.explain(it) },
                )
            }
        }
    }

    // ---------- cartão "Notificações do Hélio" (1.36.0; guardado até você apagar desde a 1.56.0) ----------
    /** O que o cartão mostra: trancado pela trava (nada à vista) ou os avisos, na ordem do cartão. */
    data class NoticesUi(val locked: Boolean = false, val items: List<com.coffeelabs.monitor.brain.HelioNotice> = emptyList())

    /**
     * Todos os avisos do Hélio, de [com.coffeelabs.monitor.guard.HelioNotices]: ficam no cartão até você apagar (o X de
     * cada um ou "Apagar todas"). Fechar o app, sair do chat inicial ou pôr no chat não apaga. A trava tranca a vista.
     */
    val notices: StateFlow<NoticesUi> = com.coffeelabs.monitor.guard.HelioNotices.version
        .map {
            val locked = runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false)
            if (locked) NoticesUi(locked = true)
            else NoticesUi(items = runCatching { com.coffeelabs.monitor.guard.HelioNotices.load(ctx).ordered() }.getOrDefault(emptyList()))
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, NoticesUi())

    private fun noticesOpen(): Boolean = !runCatching { com.coffeelabs.monitor.brain.ChatVault.locked(ctx) }.getOrDefault(false)

    /** "Pôr no chat": o aviso vira uma fala do Hélio na conversa e continua no cartão (sai só quando você apagar). */
    fun noticeToChat(id: Long) {
        if (!noticesOpen()) return
        viewModelScope.launch(Dispatchers.IO) {
            val n = com.coffeelabs.monitor.guard.HelioNotices.load(ctx).find(id) ?: return@launch
            com.coffeelabs.monitor.guard.HelioNotices.markSeen(ctx, setOf(id))
            withContext(Dispatchers.Main) { say(Reply(n.speech)) }
        }
    }

    /** O X do aviso: apaga só ele. */
    fun noticeDrop(id: Long) {
        if (!noticesOpen()) return
        viewModelScope.launch(Dispatchers.IO) { com.coffeelabs.monitor.guard.HelioNotices.remove(ctx, id) }
    }

    /** "Apagar todas as notificações" (confirmada com o segundo toque). O aviso do Android na barra continua lá. */
    fun noticesClear() {
        if (!noticesOpen()) return
        viewModelScope.launch(Dispatchers.IO) { com.coffeelabs.monitor.guard.HelioNotices.clear(ctx) }
    }

    /** Você viu esses avisos (abriu a lista ou fechou o cartão): o cartão não abre mais sozinho por causa deles. */
    fun noticesSeen(ids: Set<Long>) {
        if (ids.isEmpty() || !noticesOpen()) return
        viewModelScope.launch(Dispatchers.IO) { com.coffeelabs.monitor.guard.HelioNotices.markSeen(ctx, ids) }
    }

    /**
     * Fora do chat inicial não há cartão: o aviso novo também aparece na conversa, como era antes, e conta como visto.
     * Ele continua no cartão até você apagar.
     */
    fun noticesToChat() {
        if (!noticesOpen()) return
        // o mesmo aviso (número e hora) não é dito duas vezes enquanto o "visto" ainda está sendo gravado
        val fresh = notices.value.items.filter { !it.seen && spokenNotices.add(it.id to it.time) }
        if (fresh.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) { com.coffeelabs.monitor.guard.HelioNotices.markSeen(ctx, fresh.map { it.id }.toSet()) }
        fresh.sortedBy { it.time }.forEach { say(Reply(it.speech)) }
    }
    private val spokenNotices = java.util.Collections.synchronizedSet(mutableSetOf<Pair<Long, Long>>())

    // ---------- pop-up de visitas ----------
    private val _visitPopup = MutableStateFlow<VisitEvent?>(null)
    val visitPopup: StateFlow<VisitEvent?> = _visitPopup

    /** Procura visitas que ainda não viraram pop-up (chamado de tempos em tempos e ao abrir o app). */
    fun refreshVisitPopup() {
        viewModelScope.launch(Dispatchers.IO) {
            if (_visitPopup.value == null) _visitPopup.value = VisitGuard.pending(ctx).firstOrNull()
            // perguntas do Hélio ("você conhece o X?") e checklist da trava acionada fora do app
            val questions = TrustStore.takeQuestions(ctx)
            val panic = com.coffeelabs.monitor.guard.Panic.takePending(ctx)
            val installed = com.coffeelabs.monitor.guard.ApkCheck.takeReminder(ctx)
            val notes = com.coffeelabs.monitor.guard.ApkCheck.takeNotes(ctx)
            // 1.36.0: avisos (Wi-Fi conferido, aparelho novo, Bluetooth, instalação) não entram mais sozinhos na conversa:
            // ficam na fila do balão ao lado do Hélio. Fora do chat inicial a tela manda a fila para a conversa, como antes.
            // 1.56.0: recados guardados por uma versão anterior vão para o cartão (os novos já entram direto)
            notes.forEach { com.coffeelabs.monitor.guard.HelioNotices.note(ctx, "apk", it) }
            pullFirewallNotes()
            com.coffeelabs.monitor.guard.ApkCheck.takeUpdateFail(ctx)?.let { why ->
                withContext(Dispatchers.Main) {
                    say(Reply(
                        "A atualização não terminou ($why). O mais comum é o Bloqueador automático da Samsung barrar. Desligue ele por aqui, atualize e depois eu te lembro de religar.",
                        null,
                        listOf(
                            ChatAction("Desligar Bloqueador", ChatAction.Kind.TOUCH, query = "AUTO_BLOCKER_OFF"),
                            ChatAction("Tentar de novo", ChatAction.Kind.UPDATE),
                        ),
                    ))
                }
            }
            if (questions.isEmpty() && panic == null && installed == null) return@launch
            // já vai aparecer na conversa: tira os pop-ups correspondentes
            questions.forEach { com.coffeelabs.monitor.guard.HelioPopup.cancel(ctx, "ask:${it.pkg}") }
            if (panic != null) withContext(Dispatchers.Main) { refreshRoomsLock() }
            val panicReply = panic?.let { panicChecklist(it) }
            withContext(Dispatchers.Main) {
                questions.forEach { say(TrustSkill.question(it.pkg, it.label, it.reason, it.trusted)) }
                panicReply?.let { say(it) }
                installed?.let {
                    say(
                        Reply(
                            "✓ $it instalado. Se você desligou o Bloqueador automático, religue agora.",
                            null,
                            listOf(ChatAction("Religar Bloqueador", ChatAction.Kind.TOUCH, query = "AUTO_BLOCKER_ON")),
                        ),
                    )
                }
            }
        }
    }

    // ---------- abrir apps, apps conhecidos e trava ----------

    private fun say(r: Reply) {
        val m = ChatMessage(msgId++, false, r.text, r.card, r.actions, r.chart, confirm = r.confirm)
        _chat.value = _chat.value + m
        // com a aba GitHub aberta, a fala também aparece no balão dela
        _github.value?.let { _github.value = it.copy(said = m) }
    }

    private fun launchApp(pkg: String) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun openApp(pkg: String) = launchApp(pkg)

    private fun labelOf(pkg: String): String = runCatching {
        ctx.packageManager.getApplicationInfo(pkg, 0).loadLabel(ctx.packageManager).toString()
    }.getOrDefault(pkg)

    /** Marca como conhecido com tudo o que o Hélio acha nele agora. */
    private fun trustNow(pkg: String, label: String) {
        val apps = kotlinx.coroutines.runBlocking { ensureApps() }
        val ids = scanner.scan(apps).findings.filter { it.packageName == pkg }.map { it.id }.toSet()
        TrustStore.trust(ctx, pkg, label, ids)
        _report.value = scanner.scan(apps)
        // 1.101.0: o vermelho e o âmbar contam sem os conhecidos: confere de novo para a esfera mudar na hora
        refreshDanger()
    }

    // 1.106.0: "Conheço" no chat Alertas confia no app pelo mesmo caminho do chat (refaz o laudo e a cor da esfera)
    init { com.coffeelabs.monitor.guard.AlertasBus.trustHook = { pkg -> trustNow(pkg, labelOf(pkg)) } }

    private fun trustAccess() = TrustAccess(
        list = { TrustStore.all(ctx) },
        trust = { pkg, label -> trustNow(pkg, label) },
        untrust = { pkg -> TrustStore.untrust(ctx, pkg).also { _report.value = null; refreshDanger() } },
    )

    fun trustApp(pkg: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val label = labelOf(pkg)
            trustNow(pkg, label)
            withContext(Dispatchers.Main) { say(TrustSkill.trusted(label)) }
        }
    }

    fun distrustApp(pkg: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val label = labelOf(pkg)
            TrustStore.untrust(ctx, pkg)
            _report.value = null
            withContext(Dispatchers.Main) { say(TrustSkill.distrusted(label, pkg)) }
        }
    }

    private fun panicChecklist(r: com.coffeelabs.monitor.guard.Panic.Result): Reply {
        val apps = kotlinx.coroutines.runBlocking { ensureApps() }
        val report = scanner.scan(apps).also { _report.value = it }
        val suspects = report.findings
            .filter { it.packageName != null && (it.severity == Severity.HIGH || it.severity == Severity.MEDIUM) }
            .mapNotNull { f -> f.packageName?.let { labelOf(it) to it } }
            .distinctBy { it.second }
        return PanicSkill.checklist(r.locked, r.githubCut, suspects, r.radiosOff, r.total, r.netCut)
    }

    /** Botão "Travar agora": trava e mostra o checklist. */
    fun panic() {
        viewModelScope.launch(Dispatchers.IO) {
            val r = com.coffeelabs.monitor.guard.Panic.engage(ctx)
            com.coffeelabs.monitor.guard.Panic.takePending(ctx) // já vai aparecer aqui
            val reply = panicChecklist(r)
            withContext(Dispatchers.Main) { refreshRoomsLock(); say(reply) }
            refreshDanger()
        }
    }

    // ---------- atualização do Hélio ----------
    /** Depois da digital: procura, baixa, confere assinatura/SHA e instala. */
    fun runUpdate() {
        // 1.28.3: um toque a mais em "Atualizar" não começa outro download por cima do primeiro
        if (com.coffeelabs.monitor.github.SelfUpdate.busy()) { say(Reply("Já estou baixando a atualização. Espere terminar.")); return }
        viewModelScope.launch(Dispatchers.IO) {
            val U = com.coffeelabs.monitor.github.SelfUpdate
            val found = U.check(ctx)
            val info = found.getOrNull()
            if (info == null) {
                withContext(Dispatchers.Main) {
                    say(Reply(found.exceptionOrNull()?.let { "Não consegui procurar versão nova: ${com.coffeelabs.monitor.web.NetGate.explain(it)}." } ?: "Você já está na última versão de teste. ✓"))
                }
                return@launch
            }
            withContext(Dispatchers.Main) { say(Reply("Baixando o Hélio ${info.name}…")) }
            val file = U.download(ctx, info)
            val f = file.getOrNull()
            if (f == null) {
                withContext(Dispatchers.Main) { say(Reply("🚨 Não instalei: ${file.exceptionOrNull()?.message}.")) }
                return@launch
            }
            if (!com.coffeelabs.monitor.guard.ApkCheck.canInstall(ctx)) {
                withContext(Dispatchers.Main) {
                    say(Reply(
                        "Baixei e conferi o Hélio ${info.name}, mas o Android ainda não deixa o Hélio instalar apps. Libere uma vez (\"Permitir desta fonte\") e toque em Atualizar de novo.",
                        null,
                        listOf(ChatAction("Liberar (uma vez)", ChatAction.Kind.TOUCH, query = "INSTALL_FROM_HELIO"), ChatAction("Atualizar", ChatAction.Kind.UPDATE)),
                    ))
                }
                return@launch
            }
            com.coffeelabs.monitor.guard.ApkCheck.expect(ctx, ctx.packageName, "Hélio ${info.name}")
            val ok = com.coffeelabs.monitor.guard.ApkCheck.installInside(ctx, f, ctx.packageName, quiet = true)
            withContext(Dispatchers.Main) {
                say(
                    if (ok) Reply("✓ Assinatura e código conferidos. Instalando o Hélio ${info.name}… o Android vai pedir para você confirmar. Depois o Hélio reabre atualizado.")
                    else Reply(
                        "O Android não deixou instalar por dentro. Se o Bloqueador automático estiver ligado, desligue por aqui e tente de novo.",
                        null,
                        listOf(ChatAction("Desligar Bloqueador", ChatAction.Kind.TOUCH, query = "AUTO_BLOCKER_OFF"), ChatAction("Tentar de novo", ChatAction.Kind.UPDATE)),
                    )
                )
            }
        }
    }

    /** Vê se tem versão nova ao abrir o app (no máximo de hora em hora). */
    private fun checkUpdateQuietly() {
        if (BuildConfig.VITRINE) return
        viewModelScope.launch(Dispatchers.IO) {
            val p = ctx.getSharedPreferences("helio_update", android.content.Context.MODE_PRIVATE)
            if (System.currentTimeMillis() - p.getLong("lastCheck", 0L) < 3600_000L) return@launch
            val info = com.coffeelabs.monitor.github.SelfUpdate.check(ctx).getOrNull() ?: return@launch
            withContext(Dispatchers.Main) {
                say(Reply("Tem versão nova de teste do Hélio: ${info.name}. Quer atualizar?", null, listOf(ChatAction("Atualizar", ChatAction.Kind.UPDATE))))
            }
        }
    }

    // ---------- modo comprometido (Hélio vermelho) ----------
    /** Confere se o aparelho está em risco e pinta o Hélio de vermelho (ou volta ao dourado). */
    /** Última varredura achou ponto de atenção? */
    @Volatile private var attention = false

    /** Humor da esfera: risco > atenção (bateria baixa, quente, ponto de atenção) > madrugada > calmo. */
    private fun refreshMood(bat: com.coffeelabs.monitor.data.BatteryInfo) {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val m = com.coffeelabs.monitor.assistant.Persona.mood(com.coffeelabs.monitor.ui.theme.Helio.alarm, attention, bat.level, bat.charging, bat.temperatureC, hour, com.coffeelabs.monitor.control.BudsWatch.lowNote())
        viewModelScope.launch(Dispatchers.Main) { if (com.coffeelabs.monitor.ui.theme.Helio.mood != m) com.coffeelabs.monitor.ui.theme.Helio.mood = m }
    }

    // ---------- alerta vermelho na hora: app instalado, removido ou atualizado ----------
    @Volatile private var dangerForcedAt = 0L
    private var pkgJob: Job? = null
    private val pkgReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            // uma atualização manda vários avisos seguidos (removido + instalado + trocado): espera 1,5 s e confere uma vez só
            pkgJob?.cancel()
            pkgJob = viewModelScope.launch { delay(1_500); refreshDanger(force = true) }
        }
    }
    init {
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                ctx, pkgReceiver,
                android.content.IntentFilter().apply {
                    addAction(android.content.Intent.ACTION_PACKAGE_ADDED)
                    addAction(android.content.Intent.ACTION_PACKAGE_REMOVED)
                    addAction(android.content.Intent.ACTION_PACKAGE_REPLACED)
                    addDataScheme("package")
                },
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    /** 1.101.0: riscos (HIGH) da última conferência, os que acendem o vermelho. null = ainda não conferiu. */
    @Volatile private var dangerHigh: List<com.coffeelabs.monitor.data.Finding>? = null
    /** Guarda desde quando o Hélio está vermelho (sobrevive a fechar o app). */
    private val alarmPrefs by lazy { ctx.getSharedPreferences("helio_alarm", android.content.Context.MODE_PRIVATE) }

    /** 1.101.0: risco que você foi corrigir pelo botão do "qual o risco?" (id, título, quando). */
    @Volatile private var fixCheck: Triple<String, String, Long>? = null

    /** Tocou no botão de correção de um risco: ao voltar ao Hélio ([recheckAfterFix]) eu confiro se resolveu. */
    fun watchFix(id: String?) {
        val f = dangerHigh?.firstOrNull { it.id == id } ?: return
        fixCheck = Triple(f.id, f.title, System.currentTimeMillis())
    }

    /** Voltou dos ajustes depois de um botão de correção: varre de novo e diz se o risco sumiu e o que falta. */
    fun recheckAfterFix() {
        val (id, title, at) = fixCheck ?: return
        fixCheck = null
        // mais de 30 min fora: já não é a mesma conversa; o vermelho segue sendo conferido do jeito de sempre
        if (System.currentTimeMillis() - at > 30 * 60_000L) return
        viewModelScope.launch(Dispatchers.IO) {
            // desinstalar muda a lista de apps: lê de novo
            val apps = runCatching { ensureApps(true) }.getOrNull() ?: return@launch
            val report = runCatching { scanner.scan(apps) }.getOrNull() ?: return@launch
            _report.value = report
            val shown = runCatching { TrustStore.applyTo(ctx, report.findings) }.getOrDefault(report.findings)
            val high = shown.filter { it.severity == Severity.HIGH }
            val panicAt = ctx.getSharedPreferences("helio_panic", android.content.Context.MODE_PRIVATE).getLong("t", 0L)
            val panic = System.currentTimeMillis() - panicAt < com.coffeelabs.monitor.assistant.WhySkill.PANIC_HOURS * 3600_000L
            val fixed = shown.none { it.id == id }
            withContext(Dispatchers.Main) {
                say(com.coffeelabs.monitor.assistant.WhySkill.afterFix(title, fixed, high.map { it.title }, panic))
            }
            // a esfera acompanha; a frase de "voltei ao dourado" já foi dita acima
            refreshDanger(quiet = true)
        }
    }

    /** [force] = lê de novo a lista de apps (alguém instalou, tirou ou atualizou algo). [quiet] = não anuncia a volta ao dourado. */
    fun refreshDanger(force: Boolean = false, quiet: Boolean = false) {
        if (force) dangerForcedAt = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val apps = runCatching { ensureApps(force) }.getOrNull() ?: return@launch
            val report = runCatching { scanner.scan(apps) }.getOrNull() ?: return@launch
            // 1.101.0: o vermelho usa a mesma lista que o chat explica: sem o que você disse que conhece ("confio no X").
            // Antes o vermelho contava os apps conhecidos e o chat não, então a esfera ficava vermelha sem motivo para mostrar.
            // Se o app conhecido mudar (assinatura, origem, acesso novo), TrustStore.checkChanges tira dos conhecidos e ele volta.
            val shown = runCatching { TrustStore.applyTo(ctx, report.findings) }.getOrDefault(report.findings)
            val high = shown.filter { it.severity == Severity.HIGH }
            dangerHigh = high
            // pontos de atenção (sem os apps que você marcou como confiáveis): a esfera fica âmbar
            attention = shown.any { it.severity == Severity.MEDIUM }
            val panicAt = ctx.getSharedPreferences("helio_panic", android.content.Context.MODE_PRIVATE).getLong("t", 0L)
            val panicRecent = System.currentTimeMillis() - panicAt < com.coffeelabs.monitor.assistant.WhySkill.PANIC_HOURS * 3600_000L
            val danger = high.isNotEmpty() || panicRecent
            // desde quando: a primeira conferência vermelha; volta a zero quando resolve
            if (!danger) alarmPrefs.edit().remove("since").apply()
            else if (alarmPrefs.getLong("since", 0L) == 0L) alarmPrefs.edit().putLong("since", if (high.isEmpty() && panicAt > 0L) panicAt else System.currentTimeMillis()).apply()
            withContext(Dispatchers.Main) {
                val was = com.coffeelabs.monitor.ui.theme.Helio.alarm
                com.coffeelabs.monitor.ui.theme.Helio.alarm = danger
                if (danger && !was) say(
                    Reply(
                        (if (high.isEmpty()) "🚨 Fiquei vermelho porque a trava de pânico foi acionada. Fico assim por ${com.coffeelabs.monitor.assistant.WhySkill.PANIC_HOURS} horas."
                        else "🚨 Encontrei sinais de risco: " + high.take(2).joinToString("; ") { it.title } +
                            ". Se você não reconhece isso, aperte o botão de pânico agora (cadeado vermelho): eu desconecto o GitHub, desligo Wi-Fi e Bluetooth e bloqueio a tela. Enquanto não resolver, fico em alerta (vermelho).") +
                            " Pergunte \"qual o risco?\" que eu explico cada um e o que fazer.",
                        null,
                        listOf(ChatAction("🔒 Travar agora", ChatAction.Kind.PANIC, danger = true), ChatAction("Ver detalhes", ChatAction.Kind.ASK, query = com.coffeelabs.monitor.assistant.WhySkill.ASK)),
                    ),
                )
                if (!danger && was && !quiet) say(Reply("Tudo resolvido ✓ Voltei ao dourado."))
            }
        }
    }

    // ---------- Hélio Toque ----------
    /** Pedidos de ação do Hélio Toque: a tela pede a digital/PIN e só então executa. */
    private val _touchRequests = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val touchRequests: kotlinx.coroutines.flow.SharedFlow<String> = _touchRequests

    fun requestTouch(task: String) { _touchRequests.tryEmit(task) }

    // pedidos de backup/Drive vindos do chat (ex.: "savedoc"): a tela leva para a sua digital antes de salvar
    private val _backupRequests = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val backupRequests: kotlinx.coroutines.flow.SharedFlow<String> = _backupRequests

    // ---------- arquivos, links e mensagens recebidos ----------
    private var pendingDoc: java.io.File? = null
    private var pendingDocMime = "text/html"
    private var pendingDocReport = ""
    /** Nível do último arquivo conferido nesta conversa (null = veio de uma pasta, sem conferência agora). */
    private var pendingDocLevel: com.coffeelabs.monitor.data.DocCheck.Level? = null

    private fun docDir() = java.io.File(ctx.cacheDir, "doc-check").apply { mkdirs() }

    /** Lê o arquivo (HTML/texto ou PDF, até 12 MB) e diz se é seguro abrir. Nada é executado. */
    fun analyzeDoc(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val reply = runCatching {
                val cr = ctx.contentResolver
                val name = (runCatching {
                    cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "arquivo.html").take(60)
                val dir = docDir()
                dir.listFiles()?.forEach { it.delete() } // só guarda o último
                val tmp = java.io.File(dir, "recebido.tmp")
                val input = cr.openInputStream(uri) ?: error("o app que enviou não deixou ler o arquivo")
                var total = 0L
                input.use { i -> tmp.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = i.read(buf); if (n <= 0) break; total += n; if (total > 12L * 1024 * 1024) error("arquivo grande demais (mais de 12 MB)"); o.write(buf, 0, n) }
                } }
                if (total == 0L) error("o arquivo chegou vazio")
                val bytes = tmp.readBytes()
                val isPdf = bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "%PDF"
                val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.').ifBlank { "arquivo" }
                    .let { n -> if (isPdf && !n.lowercase().endsWith(".pdf")) "$n.pdf" else if (!isPdf && !n.contains('.')) "$n.html" else n }
                val out = java.io.File(dir, safe)
                tmp.renameTo(out)
                val report = if (isPdf) com.coffeelabs.monitor.data.SafeCheck.pdf(name, bytes, total)
                else com.coffeelabs.monitor.data.DocCheck.analyze(name, String(bytes, 0, minOf(bytes.size, 3_000_000), Charsets.UTF_8), total)
                pendingDoc = out
                pendingDocMime = if (isPdf) "application/pdf" else "text/html"
                pendingDocLevel = report.level
                pendingDocReport = com.coffeelabs.monitor.assistant.DocSkill.plain(report, com.coffeelabs.monitor.github.SelfUpdate.installedName(ctx))
                val card = com.coffeelabs.monitor.assistant.DocSkill.report(report)
                // depois da conferência o Hélio pergunta se salva no Drive; o "sim" salva (com a sua digital). Arquivo de perigo não é oferecido.
                if (report.level == com.coffeelabs.monitor.data.DocCheck.Level.BAD) card
                else card.copy(text = card.text + "\n\n" + com.coffeelabs.monitor.assistant.DocSkill.SAVE_ASK, onYes = com.coffeelabs.monitor.assistant.DocSkill.SAVE_YES)
            }.getOrElse { Reply("Não consegui ler o arquivo: ${it.message ?: "erro desconhecido"}.", null, listOf(ChatAction("Escolher arquivo", ChatAction.Kind.PICK_DOC))) }
            withContext(Dispatchers.Main) {
                say(reply)
                // a janela do "sim" é a mesma das outras perguntas do Hélio (2 min)
                reply.onYes?.let { convoExpect = com.coffeelabs.monitor.brain.Expect(it, System.currentTimeMillis()) }
            }
        }
    }

    /**
     * Arquivo escolhido pelo botão "Enviar arquivo" do chat (1.42.0). O Hélio só aceita o que sabe conferir: página ou
     * manual (HTML), PDF e texto vão para a conferência de documento; APK vai para a análise de APK. Depois ele segue
     * com as perguntas de sempre (salvar no Drive, abrir, mandar para alguém, instalar). Nada sai do celular aqui.
     */
    fun analyzeUpload(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val cr = ctx.contentResolver
            val type = runCatching { cr.getType(uri) }.getOrNull()
            val name = runCatching {
                cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
            when (com.coffeelabs.monitor.ui.UploadRoute.of(type, name)) {
                com.coffeelabs.monitor.ui.UploadRoute.To.DOC -> analyzeDoc(uri)
                com.coffeelabs.monitor.ui.UploadRoute.To.APK -> analyzeApk(uri)
                com.coffeelabs.monitor.ui.UploadRoute.To.API -> analyzeSpec(uri, name ?: "api.yaml")
                com.coffeelabs.monitor.ui.UploadRoute.To.NO -> withContext(Dispatchers.Main) { say(Reply(com.coffeelabs.monitor.ui.UploadRoute.refusal(name))) }
            }
        }
    }

    /**
     * Arquivo OpenAPI/Swagger (YAML ou JSON) enviado pelo chat (1.43.0): o Hélio lê só a descrição (não chama a API)
     * e dá o laudo de segurança.
     * O arquivo fica só como o último conferido (para salvar no Drive ou compartilhar), como os outros documentos.
     */
    private suspend fun analyzeSpec(uri: android.net.Uri, name0: String) {
        val name = name0.take(60)
        val reply = runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { s ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024); var total = 0
                while (true) { val n = s.read(buf); if (n <= 0) break; total += n; if (total > com.coffeelabs.monitor.data.OpenApiLogic.MAX_FILE) error("arquivo grande demais (mais de 2 MB)"); out.write(buf, 0, n) }
                out.toByteArray()
            } ?: error("o app que enviou não deixou ler o arquivo")
            if (bytes.isEmpty()) error("o arquivo chegou vazio")
            val text = String(bytes, Charsets.UTF_8)
            val report = com.coffeelabs.monitor.data.OpenApiCheck.analyze(name, text, bytes.size.toLong())
                ?: return@runCatching Reply("\"$name\" não é um OpenAPI/Swagger (falta \"openapi: 3…\" ou \"swagger: 2.0\"). Em YAML ou JSON eu só confiro descrição de API. Não guardei nada dele.")
            val dir = docDir()
            dir.listFiles()?.forEach { it.delete() } // só guarda o último
            val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.').ifBlank { "api.yaml" }
            val out = java.io.File(dir, safe)
            out.writeBytes(bytes)
            pendingDoc = out
            pendingDocMime = if (safe.lowercase().endsWith(".json")) "application/json" else "text/plain"
            pendingDocLevel = report.level
            pendingDocReport = com.coffeelabs.monitor.assistant.DocSkill.plain(report, com.coffeelabs.monitor.github.SelfUpdate.installedName(ctx))
            val card = com.coffeelabs.monitor.assistant.DocSkill.report(report)
            card
        }.getOrElse { Reply("Não consegui ler o arquivo: ${it.message ?: "erro desconhecido"}.") }
        withContext(Dispatchers.Main) { say(reply) }
    }

    /** O seletor de arquivos do Android não abriu. */
    fun uploadProblem() = say(Reply("Não consegui abrir o seletor de arquivos do Android. Outro jeito: no app Arquivos, toque no arquivo e escolha Abrir com → Hélio."))

    /** Arquivo das pastas vigiadas (veio do aviso de download): análise completa na conversa. */
    fun analyzeFile(path: String) {
        val f = com.coffeelabs.monitor.guard.DownloadWatch.safePath(path)
            ?: run { say(Reply("Não achei mais esse arquivo (pode ter sido movido ou apagado).")); return }
        val uri = android.net.Uri.fromFile(f)
        if (f.extension.equals("apk", true)) analyzeApk(uri) else analyzeDoc(uri)
    }

    /** Texto/link compartilhado com o Hélio por outro app: "é golpe?" */
    fun analyzeText(text: String) {
        val t = text.trim().take(6000)
        if (t.isBlank()) return
        // link de APK compartilhado com o Hélio: segue o caminho de baixar para análise (com a sua confirmação)
        if (com.coffeelabs.monitor.brain.ApkLink.wants(t)) { ask(t.take(700)); return }
        say(com.coffeelabs.monitor.assistant.SafeSkill.analyze(t))
    }

    private fun currentDoc(): java.io.File? = pendingDoc?.takeIf { it.exists() }
        ?: docDir().listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".tmp") }?.also {
            pendingDoc = it; pendingDocMime = if (it.name.lowercase().endsWith(".pdf")) "application/pdf" else "text/html"; pendingDocLevel = null
        }

    private fun noDoc() = say(Reply("Ainda não tenho um arquivo conferido. Me mande um (Abrir com → Hélio) ou escolha aqui.", null, listOf(ChatAction("Escolher arquivo", ChatAction.Kind.PICK_DOC))))

    /** Abre o arquivo já conferido em outro app (nunca no próprio Hélio). */
    fun openDoc() {
        val f = currentDoc() ?: run { noDoc(); return }
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.apkcheck", f)
            val view = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, pendingDocMime).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = android.content.Intent.createChooser(view, "Abrir com").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(android.content.Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(ctx, MainActivity::class.java)))
            ctx.startActivity(chooser)
        }.onFailure { say(Reply("Não achei um app para abrir o arquivo.")) }
    }

    /** Compartilha o arquivo conferido + o relatório do Hélio (você escolhe o app e o destinatário). */
    fun shareDoc() {
        val f = currentDoc() ?: run { noDoc(); return }
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.apkcheck", f)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType(pendingDocMime)
                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "Arquivo conferido pelo Hélio: ${f.name}")
                .putExtra(android.content.Intent.EXTRA_TEXT, pendingDocReport.ifBlank { "Arquivo conferido pelo Hélio: ${f.name}" })
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri(f.name, uri)
            val chooser = android.content.Intent.createChooser(send, "Enviar arquivo e relatório").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(android.content.Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(ctx, MainActivity::class.java)))
            ctx.startActivity(chooser)
        }.onFailure { say(Reply("Não consegui abrir o compartilhamento: ${it.message}.")) }
    }

    /** "Salvar no Drive": só com o arquivo conferido nesta conversa e sem sinal de perigo. Chamado depois da sua digital. */
    fun canSaveDoc(): Boolean {
        currentDoc() ?: run { noDoc(); return false }
        return when (pendingDocLevel) {
            null -> {
                say(Reply("Confiro esse arquivo antes de salvar no Drive. Me mande ele de novo.", null, listOf(ChatAction("Escolher arquivo", ChatAction.Kind.PICK_DOC))))
                false
            }
            com.coffeelabs.monitor.data.DocCheck.Level.BAD -> {
                say(Reply("Não salvo no Drive: achei sinal de perigo nesse arquivo. Se ele for oficial, confirme com quem enviou antes."))
                false
            }
            else -> true
        }
    }

    /** Há um arquivo já conferido que dá para salvar no Drive (sem olhar a pasta, sem sinal de perigo). */
    private fun docReadyToSave(): Boolean =
        pendingDoc?.exists() == true && pendingDocLevel != null && pendingDocLevel != com.coffeelabs.monitor.data.DocCheck.Level.BAD

    /** Volta da permissão do Google para salvar arquivo: sem permissão, não faz nada; com permissão, salva. */
    private fun saveDocResult(ok: Boolean, why: String?) {
        if (!ok) {
            say(Reply("Não salvei no Drive: ${why ?: "a permissão não foi dada"}. Nada mudou.", null, listOf(ChatAction("Tentar de novo", ChatAction.Kind.SAVE_DOC_DRIVE))))
            return
        }
        saveDocNow()
    }

    /** Manda o arquivo conferido para o seu Drive, em segundo plano. Chame só depois da digital e da permissão do Google. */
    fun saveDocNow() {
        val f = currentDoc() ?: run { noDoc(); return }
        val mime = pendingDocMime
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val text = runCatching { com.coffeelabs.monitor.brain.DriveBackup.saveFile(ctx, f.name, mime, f.readBytes()) }
                .getOrElse { "Não consegui salvar no Drive: ${it.message ?: "erro desconhecido"}." }
            withContext(Dispatchers.Main) {
                say(Reply(text))
                _thinking.value = false
            }
        }
    }

    // ---------- fio da conversa (sem modelo) ----------
    @Volatile private var convoExpect: com.coffeelabs.monitor.brain.Expect? = null
    @Volatile private var convoFocus: com.coffeelabs.monitor.brain.Focus? = null
    @Volatile private var sinceHook = 99

    private fun today() = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())

    /** Ganchos já usados hoje (um de cada tipo por dia). */
    private fun hooksToday(): Set<String> =
        if (assistantPrefs.getString("ganchos_dia", "") == today()) assistantPrefs.getStringSet("ganchos", emptySet()).orEmpty() else emptySet()

    /** Ganchos que você recusou com "não": quietos por 24 h. Guardado como "tipo:até quando". */
    private fun hooksMuted(now: Long = System.currentTimeMillis()): Set<String> =
        assistantPrefs.getStringSet("ganchos_mudos", emptySet()).orEmpty().mapNotNull { e ->
            e.substringBefore(':').takeIf { (e.substringAfter(':').toLongOrNull() ?: 0L) > now }
        }.toSet()

    private fun convoNow(quiet: Boolean) = com.coffeelabs.monitor.brain.Convo(
        expect = convoExpect,
        focus = convoFocus,
        recentReplies = _chat.value.filter { !it.fromUser }.map { it.text }.takeLast(com.coffeelabs.monitor.brain.ThreadLogic.NO_REPEAT),
        sinceHook = sinceHook,
        hooksToday = hooksToday(),
        muted = hooksMuted(),
        quiet = quiet,
    )

    /** Depois da resposta: guarda a pergunta do Hélio (se ele fez), o app citado e a conta dos ganchos. */
    private fun afterReply(reply: Reply, q: String) {
        val now = System.currentTimeMillis()
        convoExpect = reply.onYes?.let { com.coffeelabs.monitor.brain.Expect(it, now, reply.hook) }
            ?: reply.onFill?.let { com.coffeelabs.monitor.brain.Expect(null, now, fill = it) }
        convoFocus = when {
            reply.entity != null && !reply.missed -> com.coffeelabs.monitor.brain.Focus(reply.entity, reply.heard ?: q, now)
            else -> convoFocus?.let { it.copy(turns = it.turns + 1) }
        }
        if (reply.hook != null) {
            sinceHook = 0
            val used = hooksToday() + reply.hook
            assistantPrefs.edit().putString("ganchos_dia", today()).putStringSet("ganchos", used).apply()
        } else sinceHook++
        reply.muteHook?.let { kind ->
            val keep = assistantPrefs.getStringSet("ganchos_mudos", emptySet()).orEmpty().filter { (it.substringAfter(':').toLongOrNull() ?: 0L) > now && it.substringBefore(':') != kind }
            assistantPrefs.edit().putStringSet("ganchos_mudos", (keep + "$kind:${now + 24 * 3600_000L}").toSet()).apply()
        }
    }

    /** Botões que o Hélio só mostra se você disser "sim" (ex.: "quer consultar outra fonte?"). */
    @Volatile private var pendingOffer: List<ChatAction> = emptyList()
    @Volatile private var lastSubject: String? = null
    @Volatile private var lastMore: List<ChatAction> = emptyList()
    private var subjectTurns = 0

    // ---------- câmeras ----------
    private val _camView = MutableStateFlow<com.coffeelabs.monitor.ui.CamView?>(null)
    val camView: StateFlow<com.coffeelabs.monitor.ui.CamView?> = _camView
    /** Endereço pré-preenchido do cadastro ("" = em branco); null = fechado. */
    private val _camAdd = MutableStateFlow<String?>(null)
    val camAdd: StateFlow<String?> = _camAdd

    fun askAddCamera(ip: String?) { _camAdd.value = ip.orEmpty() }
    fun cancelAddCamera() { _camAdd.value = null }
    fun closeCamera() { _camView.value = null }

    fun showCamera(id: String) {
        val cams = com.coffeelabs.monitor.data.CamStore.list(ctx)
        val i = cams.indexOfFirst { it.id == id }
        if (i < 0) { say(Reply("Não achei essa câmera. Diga \"minhas câmeras\" para ver a lista.")); return }
        val c = cams[i]
        com.coffeelabs.monitor.data.CamStore.setLast(ctx, c.id)
        _camView.value = com.coffeelabs.monitor.ui.CamView(c.id, c.name, com.coffeelabs.monitor.data.CamLogic.url(c), i + 1, cams.size)
    }

    fun nextCamera(step: Int) {
        val cams = com.coffeelabs.monitor.data.CamStore.list(ctx)
        com.coffeelabs.monitor.data.CamLogic.next(cams, _camView.value?.id ?: com.coffeelabs.monitor.data.CamStore.last(ctx), step)?.let { showCamera(it.id) }
    }

    /** Testa a câmera (descobre o endereço do vídeo) e só então guarda. */
    fun addCamera(name: String, ip: String, user: String, pass: String) {
        _camAdd.value = null
        if (!com.coffeelabs.monitor.data.LanLogic.isPrivate(ip)) { say(Reply("\"$ip\" não é um endereço da rede de casa. Use o que aparece em \"quem está no meu Wi-Fi?\".")); return }
        say(Reply("Testando a câmera \"$name\" em $ip…"))
        viewModelScope.launch(Dispatchers.IO) {
            val r = com.coffeelabs.monitor.data.CamLogic.probe(ip, 554, user, pass)
            val reply = when (r) {
                is com.coffeelabs.monitor.data.CamLogic.Probe.Ok -> {
                    val cam = com.coffeelabs.monitor.data.CamLogic.Cam("c" + System.currentTimeMillis(), name.take(30), ip, 554, user, pass, r.path)
                    if (com.coffeelabs.monitor.data.CamStore.put(ctx, cam)) Reply(
                        "✓ Câmera \"${cam.name}\" conectada. Diga \"mostrar câmera ${cam.name}\" quando quiser.", null,
                        listOf(ChatAction("Ver ${cam.name}", ChatAction.Kind.CAM_VIEW, query = cam.id), ChatAction("Adicionar outra", ChatAction.Kind.ASK, query = "adicionar câmera")),
                    ) else Reply("A câmera respondeu, mas não consegui guardar (limite de 16 câmeras ou erro no cofre do celular).")
                }
                is com.coffeelabs.monitor.data.CamLogic.Probe.BadPassword -> Reply(
                    "A câmera recusou o usuário ou a senha. Parei na primeira recusa para ela não se bloquear. Confira no app da câmera qual é a senha do aparelho (às vezes é o código da etiqueta, ou uma \"conta da câmera\" que você cria lá).",
                    null, listOf(ChatAction("Tentar de novo", ChatAction.Kind.CAM_ADD, query = ip)),
                )
                is com.coffeelabs.monitor.data.CamLogic.Probe.NoVideo -> Reply(
                    "Não consegui o vídeo dessa câmera: ${r.why}. Em algumas marcas é preciso ligar \"RTSP\" ou \"ONVIF\" no app da câmera; outras só funcionam pelo app delas.",
                    null, listOf(ChatAction("Tentar de novo", ChatAction.Kind.CAM_ADD, query = ip)),
                )
            }
            withContext(Dispatchers.Main) { say(reply) }
        }
    }

    private fun fallbackFor(t: com.coffeelabs.monitor.guard.HelioTouch.Task): com.coffeelabs.monitor.data.FixAction {
        return when (t) {
            TouchTask.AUTO_BLOCKER_OFF, TouchTask.AUTO_BLOCKER_ON -> Fx.SECURITY
            TouchTask.INSTALL_FROM_HELIO -> Fx.INSTALL_FROM_HELIO
            TouchTask.WRITE_SETTINGS -> Fx.WRITE_SETTINGS
            TouchTask.WIFI_ON, TouchTask.WIFI_OFF -> Fx.WIFI_PANEL
            TouchTask.BT_ON, TouchTask.BT_OFF -> Fx.BLUETOOTH_SETTINGS
            TouchTask.NFC_ON, TouchTask.NFC_OFF -> Fx.NFC_PANEL
            TouchTask.AIRPLANE_ON -> Fx.AIRPLANE
            TouchTask.DISCREET -> Fx.BLUETOOTH_SETTINGS
            TouchTask.DECO_BLOCK -> Fx.WIFI_PANEL
            TouchTask.ADB_OFF -> Fx.DEVELOPER
            TouchTask.USB_LOCK, TouchTask.USB_UNLOCK -> Fx.SECURITY
        }
    }

    /** Hélio Toque desligado: explica como ligar e dá o caminho manual. */
    fun touchUnavailable(task: String) {
        val t = com.coffeelabs.monitor.guard.HelioTouch.parse(task)?.first ?: return
        val setup = com.coffeelabs.monitor.assistant.ControlSkill.touchSetup()
        say(Reply("Para eu ${t.title} por você, ligue o Hélio Toque (uma vez). Ou faça agora pelo botão \"Fazer eu mesmo\".", setup.card,
            setup.actions + manualFor(t)))
    }

    /** 0.91.0: outro app tentou pedir um Hélio Toque (sem a chave dos avisos do Hélio). Nada é feito; você fica sabendo. */
    fun touchForeign(task: String) {
        val what = com.coffeelabs.monitor.guard.HelioTouch.parse(task)?.first?.title ?: "uma ação"
        val text = "Um app de fora tentou pedir ao Hélio Toque para $what. Recusei: não pedi a digital e não toquei em nada."
        runCatching { com.coffeelabs.monitor.store.HelioStore.recordNotice("touch:fora", 2, "Pedido de Toque de fora recusado", text) }
        say(Reply("⚠️ $text Se não foi você, confira os apps instalados há pouco (\"apps novos\").", null))
    }

    /** A checagem antes de começar achou algo fora do lugar: não toca em nada. */
    fun touchBlocked(task: String, why: String) {
        val t = com.coffeelabs.monitor.guard.HelioTouch.parse(task)?.first ?: return
        say(Reply("Antes de ${t.title}, conferi se estava tudo no lugar e não estava: $why. Não toquei em nada.", null, listOf(manualFor(t))))
    }

    private fun manualFor(t: com.coffeelabs.monitor.guard.HelioTouch.Task): ChatAction =
        if (t == com.coffeelabs.monitor.guard.HelioTouch.Task.DECO_BLOCK) ChatAction("Abrir app Deco", ChatAction.Kind.OPEN_APP, pkg = com.coffeelabs.monitor.guard.HelioTouch.DECO)
        else ChatAction("Fazer eu mesmo", ChatAction.Kind.FIX, fix = fallbackFor(t))

    fun touchDenied() { say(Reply("Sem a sua digital/PIN eu não mexo em nada. 👍")) }

    /** Digital não confirmada: se foi você que fechou, tudo bem; se foi erro, mostra o motivo. */
    fun authFailed(why: String, update: Boolean = false) {
        if (why == com.coffeelabs.monitor.guard.AppLock.CANCELED) { touchDenied(); return }
        say(Reply(
            "Não consegui abrir a confirmação de digital/PIN ($why). Nada foi alterado." +
                if (update) " Você pode tentar de novo ou instalar pelo arquivo: diga \"Vou instalar um app\" e escolha o Helio.apk." else " Tente de novo.",
            null,
            if (update) listOf(ChatAction("Tentar de novo", ChatAction.Kind.UPDATE)) else emptyList(),
        ))
    }

    init {
        // resultado do Hélio Toque volta para a conversa
        com.coffeelabs.monitor.guard.HelioTouch.listener = { t, ok, msg ->
            viewModelScope.launch(Dispatchers.Main) {
                say(
                    if (ok) Reply("✓ Pronto: consegui ${t.title}." + if (msg != "feito") " ($msg)" else "")
                    else Reply(
                        "Não consegui ${t.title}: $msg" + if (t == com.coffeelabs.monitor.guard.HelioTouch.Task.DECO_BLOCK) " Deixei o app Deco aberto para você terminar." else " Faça pelo botão abaixo que eu te levo direto.",
                        null, listOf(manualFor(t)),
                    )
                )
            }
        }
    }

    // ---------- análise de APK ----------
    private var pendingApk: com.coffeelabs.monitor.data.ApkScanner.Report? = null
    private var pendingApkFile: java.io.File? = null

    /** Recebeu um APK (do Arquivos, compartilhado ou escolhido): analisa antes de instalar. */
    /** Baixa um APK por link (já confirmado por você) para a pasta privada do Hélio e analisa. Nunca instala. */
    private fun fetchApk(url: String) {
        viewModelScope.launch(Dispatchers.IO + askGuard) {
            val got = com.coffeelabs.monitor.data.ApkFetch.download(ctx, url) { done, total ->
                val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                _download.value = DownloadUi("Baixando APK para análise", pct, com.coffeelabs.monitor.brain.ApkLink.mb(done) + if (total > 0) " de " + com.coffeelabs.monitor.brain.ApkLink.mb(total) else "")
            }
            _download.value = null
            val g = got.getOrNull()
            withContext(Dispatchers.Main) {
                if (g == null) say(Reply("Não baixei o APK: ${got.exceptionOrNull()?.message?.removePrefix("Internet do Hélio: ")?.trimEnd('.') ?: "erro desconhecido"}. Nada ficou guardado.", failed = true))
                else say(Reply("Baixei ${g.name} de ${g.host} (${com.coffeelabs.monitor.brain.ApkLink.mb(g.bytes)}). Não instalei nada. Analisando…"))
            }
            if (g != null) analyzeApk(android.net.Uri.fromFile(g.file))
        }
    }

    fun analyzeApk(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val S = com.coffeelabs.monitor.data.ApkScanner
            val copied = S.copy(ctx, uri)
            val f = copied.getOrNull()
            val tried = f?.let { runCatching { S.analyze(ctx, it) } }
            val r = tried?.getOrNull()
            pendingApk = r
            pendingApkFile = f
            r?.xray?.let { x -> lastXray = com.coffeelabs.monitor.data.DexReport.Doc(r.label, r.pkg, r.version, "arquivo APK", r.sha256, x) }
            val reply = when {
                r != null -> com.coffeelabs.monitor.assistant.ApkSkill.report(r)
                f == null -> Reply(
                    "Não consegui abrir o arquivo: ${copied.exceptionOrNull()?.message ?: "erro desconhecido"}. Tente pelo botão Escolher APK.",
                    null, listOf(ChatAction("Escolher APK", ChatAction.Kind.PICK_APK)),
                )
                else -> Reply(
                    "⚠️ Não consegui analisar: " + (tried?.exceptionOrNull()?.let { "erro ao ler (${it.javaClass.simpleName}: ${it.message})" } ?: S.whyNotApk(f)) + ". Sem a análise eu não sei o que ele pede nem se a assinatura bate. Só instale se tiver certeza da origem.",
                    null,
                    listOf(
                        ChatAction("Desligar Bloqueador", ChatAction.Kind.TOUCH, query = "AUTO_BLOCKER_OFF"),
                        ChatAction("Instalar mesmo assim", ChatAction.Kind.INSTALL_APK, danger = true),
                    ),
                )
            }
            withContext(Dispatchers.Main) { say(reply) }
        }
    }

    /** Botão "Instalar": abre o instalador do Android com o APK analisado. */
    fun installPending() {
        val file = pendingApk?.file ?: pendingApkFile
            ?: run { say(Reply("Me mande o APK de novo que eu analiso antes.", null, listOf(ChatAction("Escolher APK", ChatAction.Kind.PICK_APK)))); return }
        val check = com.coffeelabs.monitor.guard.ApkCheck
        // primeira vez: o Android precisa liberar instalações pelo Hélio (vai direto no botão)
        if (!check.canInstall(ctx)) {
            say(Reply(
                "Primeiro, libere o Hélio para instalar apps (uma vez só). Toque abaixo, ligue \"Permitir desta fonte\", volte e toque em Instalar de novo.",
                null,
                listOf(ChatAction("Liberar (uma vez)", ChatAction.Kind.TOUCH, query = "INSTALL_FROM_HELIO"), ChatAction("Instalar", ChatAction.Kind.INSTALL_APK)),
            ))
            return
        }
        pendingApk?.let { check.expect(ctx, it.pkg, it.label) }
        if (check.installInside(ctx, file, pendingApk?.pkg)) {
            say(Reply("Instalando… o Android vai pedir para você confirmar aqui mesmo."))
            return
        }
        if (!check.install(ctx, file)) {
            say(Reply("O Android não abriu o instalador. Se o Bloqueador automático estiver ligado, desligue e tente de novo.", null, listOf(ChatAction("Desligar Bloqueador", ChatAction.Kind.TOUCH, query = "AUTO_BLOCKER_OFF"))))
        }
    }

    // ---------- firewall do celular (VPN local) ----------
    private val fw get() = com.coffeelabs.monitor.guard.HelioFirewall

    private fun firewallAccess() = com.coffeelabs.monitor.assistant.FirewallAccess(
        ready = fw.ready(ctx), on = fw.on(ctx), running = fw.running, total = fw.total(ctx),
        blocked = { fw.blocked(ctx).map { it to labelOf(it) }.sortedBy { it.second.lowercase() } },
        block = { pkg -> fw.setBlocked(ctx, pkg, true); fw.turnOn(ctx) },
        turnOn = { fw.turnOn(ctx) },
        cutAll = { fw.cutAll(ctx) },
        log = { fw.log(ctx) },
        error = fw.lastError,
        selfPackage = ctx.packageName,
        // tudo do firewall acontece no chat Firewall (com as memórias trancadas não dá para trocar de chat: responde onde está)
        room = if (book.room.id == com.coffeelabs.monitor.brain.ChatBook.FIREWALL || roomsLocked) null else com.coffeelabs.monitor.brain.ChatBook.FIREWALL,
        bgOnly = { fw.bgOnly(ctx).map { it to labelOf(it) }.sortedBy { it.second.lowercase() } },
        setBg = { pkg -> fw.setBgOnly(ctx, pkg, true) },
        countdown = { fw.countdown(ctx) },
        usage = Perms.hasUsageAccess(ctx),
        inRoom = book.room.id == com.coffeelabs.monitor.brain.ChatBook.FIREWALL,
        bgData = { com.coffeelabs.monitor.guard.BgNetWatch.today(ctx) },
        bgIgnored = { com.coffeelabs.monitor.guard.BgNetWatch.ignored(ctx) },
        setBgIgnored = { pkg, on -> com.coffeelabs.monitor.guard.BgNetWatch.setIgnored(ctx, pkg, on) },
        // 1.68.0: rede confiável (pôr corta na hora; tirar, marcar Wi-Fi e liberar 30 min pedem a digital)
        trusted = { fw.trustedOnly(ctx).map { it to labelOf(it) }.sortedBy { it.second.lowercase() } },
        addTrusted = { pkg -> fw.setTrustedOnly(ctx, pkg, true) },
        trust = { runCatching { fw.trustView(ctx) }.getOrNull() },
        forgetSpot = { ssid -> fw.forgetTrusted(ctx, ssid) },
    )

    // ---------- 1.98.0: quem usou a câmera escondida (suspeitos da hora do último uso) ----------
    private fun cameraAccess() = com.coffeelabs.monitor.assistant.CameraAccess(
        usage = Perms.hasUsageAccess(ctx),
        lastBad = { com.coffeelabs.monitor.guard.CamMicWatch.lastBadCamera(ctx) },
        suspects = { at -> com.coffeelabs.monitor.guard.CamMicWatch.suspects(ctx, at) },
    )

    // ---------- "valide o app X" e raio-X de rede ----------
    private fun validateAccess() = com.coffeelabs.monitor.assistant.ValidateAccess(
        scan = { pkg -> com.coffeelabs.monitor.guard.ApkApiScan.scan(ctx, pkg) },
        week = { pkg -> com.coffeelabs.monitor.guard.BgNetWatch.week(ctx, pkg) },
        bgOnly = { pkg -> pkg in fw.bgOnly(ctx) },
        findings = { pkg ->
            runCatching { (_report.value ?: scanner.scan(kotlinx.coroutines.runBlocking { ensureApps() }).also { _report.value = it }).findings }
                .getOrDefault(emptyList()).filter { it.packageName == pkg }
        },
        xray = { com.coffeelabs.monitor.guard.XRay.current(ctx) },
        startXray = { pkg, label ->
            when (val s = com.coffeelabs.monitor.guard.XRay.start(ctx, pkg, label)) {
                is com.coffeelabs.monitor.guard.XRay.Start.Ok -> com.coffeelabs.monitor.assistant.Reply(
                    "Raio-X do $label ligado por ${com.coffeelabs.monitor.data.XRayLogic.MINUTES} min. Na tela ele funciona normal; fora dela eu barro e anoto para onde ele tenta ir. " +
                        "Quando terminar, eu aviso e ele volta como estava." + if (Perms.hasUsageAccess(ctx)) "" else " ⚠️ Sem o acesso ao uso eu não sei quando ele está na tela: até o fim do raio-X ele fica sem internet.",
                    null, listOf(com.coffeelabs.monitor.assistant.ChatAction("Parar raio-X", com.coffeelabs.monitor.assistant.ChatAction.Kind.ASK, query = "parar raio-x de rede", danger = true)),
                )
                is com.coffeelabs.monitor.guard.XRay.Start.Busy -> com.coffeelabs.monitor.assistant.Reply(
                    "Já tem um raio-X rodando, do ${s.run.label}. É um por vez: espere terminar ou peça \"parar raio-x\".",
                    null, listOf(com.coffeelabs.monitor.assistant.ChatAction("Ver raio-X", com.coffeelabs.monitor.assistant.ChatAction.Kind.ASK, query = "resultado do raio-x de rede")),
                )
                com.coffeelabs.monitor.guard.XRay.Start.Blocked -> com.coffeelabs.monitor.assistant.Reply(
                    "O $label já está sem internet o tempo todo, então todas as tentativas dele já aparecem no registro do firewall.",
                    null, listOf(com.coffeelabs.monitor.assistant.ChatAction("O que o firewall bloqueou", com.coffeelabs.monitor.assistant.ChatAction.Kind.ASK, query = "o que o firewall bloqueou")),
                )
                com.coffeelabs.monitor.guard.XRay.Start.NotReady -> com.coffeelabs.monitor.assistant.Reply(
                    "O raio-X usa o firewall do Hélio para barrar e anotar. Falta o Android autorizar o Hélio como a VPN do celular (uma vez só).",
                    null, listOf(com.coffeelabs.monitor.assistant.FirewallSkill.onButton()),
                )
            }
        },
        stopXray = { com.coffeelabs.monitor.guard.XRay.stop(ctx) },
        hasUsage = Perms.hasUsageAccess(ctx),
    )

    // ---------- Storage (módulo de dados: tudo o que o Hélio registra) ----------
    private val helioStore get() = com.coffeelabs.monitor.store.HelioStore

    private fun storeAccess() = com.coffeelabs.monitor.assistant.StoreAccess(
        // com a trava ativa o Storage continua gravando, mas não mostra nada até a digital
        locked = roomsLocked,
        on = helioStore.on(ctx),
        resume = { helioStore.setOn(ctx, true) },
        stats = { helioStore.stats(ctx) },
        recent = { source, since, limit -> helioStore.recent(source, since, limit) },
        range = { from, to, limit -> helioStore.between(from, to - 1, null, limit, routine = false) },
        search = { term, limit -> helioStore.search(term, limit) },
        note = { text -> helioStore.note(ctx, text) },
        clusters = { since -> helioStore.clusters(since) },
        // tudo do Storage acontece no chat Storage (com as memórias trancadas não dá para trocar de chat: responde onde está)
        room = if (book.room.id == com.coffeelabs.monitor.brain.ChatBook.STORAGE || roomsLocked) null else com.coffeelabs.monitor.brain.ChatBook.STORAGE,
    )

    /** 1.0.0: apps sem internet pelo firewall (pacote, nome), para as plaquinhas atrás do Hélio no chat Firewall. */
    private val _fwApps = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val fwApps: StateFlow<List<Pair<String, String>>> = _fwApps

    fun refreshFwApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val list = runCatching { fw.blocked(ctx).filter { it != ctx.packageName }.map { it to labelOf(it) }.sortedBy { it.second.lowercase() } }.getOrDefault(emptyList())
            if (list != _fwApps.value) _fwApps.value = list
        }
    }

    /** Avisos do firewall (app barrado, portão derrubado): só aparecem no chat Firewall. Fora dele ficam guardados até você abrir. */
    private fun pullFirewallNotes() {
        if (book.room.id != com.coffeelabs.monitor.brain.ChatBook.FIREWALL || _github.value != null) return
        fw.takeNotes(ctx).forEach { say(Reply(it)) }
    }

    /** Voltou da tela do Android que autoriza o Hélio como VPN. */
    fun firewallConsent(granted: Boolean) {
        if (!granted) {
            say(Reply("Sem esse \"sim\" o Android não deixa o Hélio barrar a internet dos apps. Se mudar de ideia, peça \"ligar firewall\"."))
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            fw.turnOn(ctx)
            delay(900) // o portão leva um instante para subir
            say(com.coffeelabs.monitor.assistant.FirewallSkill.status(firewallAccess()))
        }
    }

    /** A digital/PIN foi conferida: devolver internet, encerrar o bloqueio geral ou desligar. */
    fun firewallApproved(what: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = when {
                what == "off" -> { fw.turnOff(ctx); "Firewall desligado. Todos os apps voltaram a ter internet. A lista de bloqueados fica guardada para a próxima vez." }
                what == "release" -> { fw.release(ctx); "Bloqueio geral encerrado. Os apps voltaram a ter internet" + (if (fw.blocked(ctx).isEmpty()) "." else ", menos os que você bloqueou um a um.") }
                // devolve na hora (o portão já de pé é refeito no próprio serviço) e só depois escreve a resposta
                what.startsWith("unblock:") -> what.removePrefix("unblock:").let { pkg -> fw.setBlocked(ctx, pkg, false); "${labelOf(pkg)} voltou a ter internet o tempo todo. ✓" }
                what.startsWith("tobg:") -> what.removePrefix("tobg:").let { pkg ->
                    fw.setBgOnly(ctx, pkg, true)
                    "${labelOf(pkg)} agora tem internet só com o app na tela. Saiu da tela, corto em 10 s. ✓"
                }
                // ---------- rede confiável (1.68.0) ----------
                what.startsWith("untrust:") -> what.removePrefix("untrust:").let { pkg ->
                    fw.setTrustedOnly(ctx, pkg, false)
                    "${labelOf(pkg)} saiu da rede confiável e volta a usar a internet em qualquer Wi-Fi."
                }
                what == "trustrel" -> {
                    fw.releaseTrusted(ctx)
                    "Liberado por 30 minutos ✓ Os protegidos usam a internet mesmo fora da rede confiável. Quando acabar, eu corto de novo e aviso aqui."
                }
                what == "trustwifi" -> {
                    // lê de novo na hora da confirmação (nome, ponto de acesso e senha), com a localização
                    val r = com.coffeelabs.monitor.data.WifiCheck.check(ctx)
                    when {
                        !r.connected -> "Você não está num Wi-Fi agora. Conecte no Wi-Fi de casa e peça de novo. Nada foi marcado."
                        r.strength in 0..1 -> "\"${r.ssid ?: "Este Wi-Fi"}\" é aberto ou tem senha fraca, então não pode ser confiável. Nada foi marcado."
                        r.level == com.coffeelabs.monitor.data.WifiCheck.Level.DANGER -> "A conferência deste Wi-Fi achou perigo (${r.risks.firstOrNull() ?: "veja \"esse wi-fi é seguro?\""}). Não marquei como confiável."
                        else -> {
                            val spot = fw.markTrusted(ctx, com.coffeelabs.monitor.data.TrustLogic.Now(com.coffeelabs.monitor.data.TrustLogic.Kind.WIFI, r.ssid, r.bssid, r.strength))
                            if (spot == null) "Não consegui ler o nome ou o ponto de acesso deste Wi-Fi (" + (com.coffeelabs.monitor.data.WifiCheck.nameBlocker(ctx) ?: "o Android escondeu agora") + "). Nada foi marcado."
                            else "\"${spot.ssid}\" agora é confiável ✓ (${spot.bssids.size} ponto(s) de acesso conhecido(s)). Se o seu roteador tiver outros pontos (o Deco tem), peça \"este wi-fi é confiável\" perto de cada um."
                        }
                    }
                }
                else -> return@launch
            }
            refreshFwApps() // as plaquinhas do chat Firewall mudam na hora
            say(Reply(text, null, listOf(ChatAction("Ver firewall", ChatAction.Kind.ASK, query = "firewall"))))
        }
    }

    fun firewallDenied(why: String?) {
        say(Reply(if (why == com.coffeelabs.monitor.guard.AppLock.CANCELED) "Tudo bem. O firewall continua como estava." else "Não consegui confirmar que é você${if (why.isNullOrBlank()) "" else " ($why)"}. O firewall continua como estava."))
    }

    // ---------- radar Bluetooth (chat Segurança) ----------
    private val _radar = MutableStateFlow<List<com.coffeelabs.monitor.data.RadarBlip>>(emptyList())
    /** Pontos fixos no radar do chat Segurança: um por aparelho encontrado. Vazio = os átomos giram normalmente. */
    val radar: StateFlow<List<com.coffeelabs.monitor.data.RadarBlip>> = _radar
    private var radarJob: kotlinx.coroutines.Job? = null

    private fun showRadar(hits: List<com.coffeelabs.monitor.data.RadarHit>) {
        // direção medida no giro ou na caça (chat Campo): o ponto fica no lado certo e gira com o celular
        _radar.value = com.coffeelabs.monitor.data.RadarLogic.blips(hits) { com.coffeelabs.monitor.data.BearingBook.get(it) }
    }

    /** Varre (uns 8 s): os pontos vão acendendo conforme os aparelhos aparecem e ficam fixos por 5 min. */
    private fun radarScan(): com.coffeelabs.monitor.data.RadarView {
        radarJob?.cancel()
        val v = com.coffeelabs.monitor.guard.BtRadar.scan(ctx) { showRadar(it) }
        showRadar(v.hits)
        // ponto velho engana: depois de 5 min sem varrer de novo, o radar se limpa sozinho
        radarJob = viewModelScope.launch {
            delay(com.coffeelabs.monitor.data.RadarLogic.KEEP_MS)
            _radar.value = emptyList()
        }
        return v
    }

    /** Redes Wi-Fi ao redor (uns 4 s): os pontos delas ficam fixos no radar por 5 min, como os do Bluetooth. */
    private fun radarWifiScan(): com.coffeelabs.monitor.data.WifiRadarView {
        radarJob?.cancel()
        val v = com.coffeelabs.monitor.guard.WifiRadar.scan(ctx)
        _radar.value = com.coffeelabs.monitor.data.WifiRadarLogic.blips(v.spots)
        radarJob = viewModelScope.launch {
            delay(com.coffeelabs.monitor.data.RadarLogic.KEEP_MS)
            _radar.value = emptyList()
        }
        return v
    }

    /** Qual radar pediu a permissão ("radar" ou "radar wifi"): é a pergunta refeita quando você libera. */
    private var radarWants = "radar"
    fun radarWant(q: String?) { radarWants = q?.takeIf { it == "radar wifi" || it == com.coffeelabs.monitor.assistant.NearSkill.ASK } ?: "radar" }

    // ---------- 1.65.0: perto de mim (Bluetooth + Wi-Fi de 2,4 GHz), localizar andando e torres ----------
    @Volatile private var nearLast: List<com.coffeelabs.monitor.data.NearItem> = emptyList()
    private var walkJob: kotlinx.coroutines.Job? = null

    private fun nearBlips(items: List<com.coffeelabs.monitor.data.NearItem>) {
        _radar.value = com.coffeelabs.monitor.data.NearLogic.blips(items) { com.coffeelabs.monitor.data.BearingBook.get(it) }
        radarJob?.cancel()
        radarJob = viewModelScope.launch {
            delay(com.coffeelabs.monitor.data.RadarLogic.KEEP_MS)
            _radar.value = emptyList()
        }
    }

    /** Bluetooth (uns 8 s) com o Wi-Fi e as torres lidos ao mesmo tempo. Os pontos acendem no radar do chat Segurança. */
    private fun nearScan(): com.coffeelabs.monitor.assistant.NearScan {
        radarJob?.cancel()
        val wifiF = java.util.concurrent.CompletableFuture.supplyAsync { com.coffeelabs.monitor.guard.WifiRadar.scan(ctx) }
        val cellF = java.util.concurrent.CompletableFuture.supplyAsync { com.coffeelabs.monitor.guard.CellRadar.read(ctx) }
        val bt = com.coffeelabs.monitor.guard.BtRadar.scan(ctx) { hits ->
            _radar.value = com.coffeelabs.monitor.data.NearLogic.blips(com.coffeelabs.monitor.data.NearLogic.merge(hits, emptyList()).first) { com.coffeelabs.monitor.data.BearingBook.get(it) }
        }
        val wifi = runCatching { wifiF.get(10, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull()
        val (cells, flips) = runCatching { cellF.get(8, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull()
            ?: (com.coffeelabs.monitor.data.CellView(com.coffeelabs.monitor.guard.CellRadar.allowed(ctx), true, emptyList()) to 0)
        val (items, out) = com.coffeelabs.monitor.data.NearLogic.merge(bt.hits, wifi?.spots.orEmpty())
        nearLast = items
        nearBlips(items)
        return com.coffeelabs.monitor.assistant.NearScan(
            com.coffeelabs.monitor.data.NearView(items, out, bt.enabled, wifi?.wifiOn == true, allowed = bt.allowed, locationOn = bt.locationOn),
            cells, flips,
        )
    }

    /** "Localizar andando": a caminhada roda em segundo plano (até 45 s) e o Hélio responde quando termina. */
    private fun nearWalk(addr: String, label: String): Boolean {
        if (!com.coffeelabs.monitor.guard.BtRadar.allowed(ctx)) return false
        walkJob?.cancel()
        walkJob = viewModelScope.launch(Dispatchers.Default) {
            val w = com.coffeelabs.monitor.guard.WalkRadar.run(ctx, addr)
            val reply = if (w == null) {
                Reply("Não consegui começar a caminhada: confira se o Bluetooth está ligado. O celular também precisa de bússola e acelerômetro.")
            } else {
                val (fix, miss) = com.coffeelabs.monitor.data.WalkLocate.locate(w.samples)
                if (fix != null) {
                    com.coffeelabs.monitor.data.BearingBook.put(
                        com.coffeelabs.monitor.data.Bearing(addr, fix.azimuth, fix.spread, fix.meters, "caminho", System.currentTimeMillis()),
                    )
                }
                com.coffeelabs.monitor.assistant.NearSkill.walkResult(addr, label, fix, miss, w.heard)
            }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                // a seta aparece no ponto do radar (se a lista ainda está na tela)
                if (nearLast.isNotEmpty()) nearBlips(nearLast)
                say(reply)
            }
        }
        return true
    }

    // ---------- óculos Ray-Ban Meta (0.99.0) ----------
    private val GLASSES_API = "OCULOS"

    /** Linha do conector Óculos na aba APIs: desligado de fábrica, ligar pede a digital como os outros. */
    private fun glassesRow(): com.coffeelabs.monitor.assistant.ApiRow {
        val on = com.coffeelabs.monitor.guard.GlassesLink.enabled(ctx)
        return com.coffeelabs.monitor.assistant.ApiRow(
            id = GLASSES_API, label = "Óculos Ray-Ban Meta", on = on, live = on,
            state = if (on) "ligada (só Bluetooth)" else "desligada",
            what = "foto para o Cofre, ler texto e QR, avisos no ouvido",
            hosts = "nenhum: fala com os óculos pelo Bluetooth, pelo kit oficial da Meta",
            note = "A câmera só liga quando você pede e desliga no fim. Telemetria do kit desligada. O registro no Meta AI usa a internet dele uma vez.",
            lastUse = null, calls24h = 0, lastBlocked = null,
        )
    }

    private fun glassesAccess() = com.coffeelabs.monitor.assistant.GlassesAccess(
        view = { com.coffeelabs.monitor.guard.GlassesLink.view(ctx) },
        photo = { s -> com.coffeelabs.monitor.guard.GlassesEyes.photo(ctx, s) },
        readText = { com.coffeelabs.monitor.guard.GlassesEyes.readText(ctx) },
        readQr = { com.coffeelabs.monitor.guard.GlassesEyes.readQr(ctx) },
        importMeta = { com.coffeelabs.monitor.guard.GlassesEyes.importMeta(ctx) },
        check = {
            kotlinx.coroutines.runBlocking {
                com.coffeelabs.monitor.guard.GlassesLink.withSession(ctx, camera = false) {
                    com.coffeelabs.monitor.data.GlassesResult.Ok(com.coffeelabs.monitor.guard.GlassesLink.view(ctx).name ?: "os óculos")
                }
            }
        },
        release = { com.coffeelabs.monitor.guard.GlassesLink.release() },
        quiet = com.coffeelabs.monitor.guard.GlassesLink.quiet(ctx),
        setQuiet = { com.coffeelabs.monitor.guard.GlassesLink.setQuiet(ctx, it) },
        guard = com.coffeelabs.monitor.guard.GlassesLink.guard(ctx),
        setGuard = { com.coffeelabs.monitor.guard.GlassesLink.setGuard(ctx, it) },
        nfc = nfcAccess(),
    )

    /** Pedido dos óculos para refazer quando você voltar da permissão (Bluetooth ou câmera dos óculos). */
    private var glassesRetry: String? = null
    fun glassesWant(retry: String?) { glassesRetry = retry?.takeIf { it.isNotBlank() } }

    /** Voltou do "Dispositivos próximos" pedido pelos óculos. */
    fun glassesBtResult(granted: Boolean) {
        val again = glassesRetry.also { glassesRetry = null }
        if (granted) ask(again ?: "óculos conectados?")
        else say(Reply("Sem “Dispositivos próximos” o Android não me deixa falar com os óculos. Se mudar de ideia, peça “óculos conectados?”."))
    }

    /** Voltou do Meta AI depois de liberar (ou não) a câmera dos óculos para o Hélio. */
    fun glassesPermissionResult(granted: Boolean) {
        val again = glassesRetry.also { glassesRetry = null }
        if (granted) {
            say(Reply("Câmera dos óculos liberada ✓ O LED deles acende sempre que ela liga."))
            again?.let { ask(it) }
        } else say(Reply("A câmera dos óculos ficou fechada para o Hélio. Sem ela, só os avisos no ouvido funcionam. Para liberar depois, peça “tirar foto” de novo."))
    }

    /** Abre o Meta AI para registrar o Hélio (uma vez só; no modo desenvolvedor). */
    fun glassesRegister(activity: android.app.Activity) {
        if (!com.coffeelabs.monitor.guard.GlassesLink.ensureInit(ctx)) {
            say(com.coffeelabs.monitor.assistant.GlassesSkill.answer("óculos conectados?", glassesAccess()) ?: Reply("Os óculos ainda não estão prontos."))
            return
        }
        say(Reply("Abrindo o Meta AI: confirme o Hélio lá e volte. Depois peça “óculos conectados?”."))
        runCatching { com.meta.wearable.dat.core.Wearables.startRegistration(activity) }
            .onFailure { say(Reply("O Meta AI não abriu para o registro: ${it.message ?: "erro desconhecido"}.")) }
    }

    /** Abre no Meta AI a atualização do app dos óculos para o kit. */
    fun glassesUpdate(activity: android.app.Activity) {
        if (!com.coffeelabs.monitor.guard.GlassesLink.ensureInit(ctx)) return
        runCatching { com.meta.wearable.dat.core.Wearables.openDATGlassesAppUpdate(activity) }
            .onFailure { say(Reply("Não consegui abrir a atualização no Meta AI. Abra o Meta AI › Dispositivos e veja se há atualização dos óculos.")) }
    }

    // ---------- leitor NFC ----------
    private fun nfcAccess() = com.coffeelabs.monitor.assistant.NfcAccess(
        state = com.coffeelabs.monitor.guard.NfcReader.state(ctx),
        appLabel = { pkg -> runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).loadLabel(ctx.packageManager).toString() }.getOrNull() },
    )

    /** O leitor abriu: o Hélio diz que pode encostar. [writeId] = comando que vai ser gravado (null = leitura). */
    fun nfcWaiting(writeId: String?) = say(com.coffeelabs.monitor.assistant.NfcSkill.waiting(writeId))
    fun nfcRead(tag: com.coffeelabs.monitor.data.NfcTag) = say(com.coffeelabs.monitor.assistant.NfcSkill.report(tag, nfcAccess()))
    fun nfcFailed(why: String) = say(com.coffeelabs.monitor.assistant.NfcSkill.failed(why))
    fun nfcWritten(id: String) = say(com.coffeelabs.monitor.assistant.NfcSkill.written(id))

    /** Voltou do pedido de permissões do radar. */
    fun radarResult(granted: Boolean) {
        if (granted) ask(radarWants)
        else say(Reply("Sem \"Dispositivos próximos\" e a localização precisa, o Android não me deixa ouvir os aparelhos por perto. Se mudar de ideia, peça \"radar\"."))
    }

    /** Voltou do pedido de "Dispositivos próximos" (Bluetooth). */
    fun bluetoothResult(granted: Boolean) {
        say(
            if (granted) Reply("Pronto ✓ Agora te aviso quando um aparelho Bluetooth novo conectar. Os que você já conhece ficam em silêncio.")
            else Reply("Sem essa permissão o Android não me conta quando um Bluetooth conecta. Se mudar de ideia, peça \"avisos de bluetooth\".")
        )
    }

    /** Voltou do pedido de localização (para ver o nome do Wi-Fi). */
    fun locationResult(granted: Boolean) {
        if (granted) ask("Esse Wi-Fi é seguro?")
        else say(Reply("Sem a localização eu continuo checando o Wi-Fi, só não vejo o nome da rede nem detecto rede clonada."))
    }

    /** Resultado de ligar/desligar a digital do Hélio. */
    fun appLockResult(enable: Boolean, ok: Boolean) {
        say(
            when {
                !ok -> Reply("Não confirmei a digital/PIN, então nada mudou.")
                enable -> Reply("Pronto ✓ Agora o Hélio só abre com a sua digital ou o PIN do celular, e pede de novo se ficar mais de 30 s fora da tela.")
                else -> Reply("Trava de abertura do Hélio desligada.")
            }
        )
    }

    /** Volta da tela de ativar o bloqueio de tela. */
    fun adminResult() {
        val ok = com.coffeelabs.monitor.guard.Panic.isAdmin(ctx)
        say(
            if (ok) Reply("Bloqueio de tela da trava ativado ✓. Agora \"Travar agora\" bloqueia a tela na hora.", null, listOf(ChatAction("🔒 Travar agora", ChatAction.Kind.PANIC, danger = true)))
            else Reply("O bloqueio de tela não foi ativado. A trava ainda desconecta o GitHub e mostra o checklist; para bloquear a tela, peça \"modo trava\" de novo.")
        )
    }

    fun dismissVisit() {
        val v = _visitPopup.value ?: return
        _visitPopup.value = null
        viewModelScope.launch(Dispatchers.IO) {
            VisitGuard.markShown(ctx, v.id)
            _visitPopup.value = VisitGuard.pending(ctx).firstOrNull()
        }
    }

    fun muteVisits24h() {
        VisitGuard.muteFor(ctx, 24 * 3600_000L)
        dismissVisit()
    }

    /** Mede a corrente da bateria 1 vez por segundo durante 30 s e o Hélio mostra o gráfico. */
    fun measureDischarge() {
        viewModelScope.launch(Dispatchers.IO) {
            _chat.value = _chat.value + ChatMessage(msgId++, false, "Medindo por 30 segundos… deixe o celular como está.", null, emptyList())
            val pts = ArrayList<Float>()
            var charging = false
            repeat(30) {
                val b = reader.battery()
                charging = charging || b.charging
                b.currentMa?.let { pts += kotlin.math.abs(it).toFloat() }
                kotlinx.coroutines.delay(1000)
            }
            val b = reader.battery()
            val text: String
            var chart: ChatChart? = null
            if (pts.size < 5) {
                text = "Este aparelho não informou a corrente durante a medição."
            } else {
                val avg = pts.average()
                val cap = b.estimatedCapacityMah?.toDouble() ?: b.chargeCounterMah?.takeIf { b.level > 0 }?.let { it * 100.0 / b.level }
                val pctH = cap?.let { avg / it * 100 }
                val br = java.util.Locale("pt", "BR")
                text = (if (charging) "Média de ${avg.toInt()} mA (estava na tomada em parte do tempo). " else "Média de ${avg.toInt()} mA saindo nos 30 s. ") +
                    "Mínimo ${pts.min().toInt()} mA, máximo ${pts.max().toInt()} mA. " +
                    "Por segundo: ${String.format(br, "%.3f", avg / 3600)} mAh" +
                    (pctH?.let { " (${String.format(br, "%.4f", it / 3600)}%). Nesse ritmo: ${String.format(br, "%.1f", it)} %/h." } ?: ".")
                chart = ChatChart("Corrente por segundo", pts, 0f, pts.max() * 1.15f + 1f, " mA", listOf("0 s", "15 s", "30 s"))
            }
            _chat.value = _chat.value + ChatMessage(msgId++, false, text, null, emptyList(), chart)
        }
    }

    // ---------- otimização ----------
    private val _opt = MutableStateFlow<OptReport?>(null)
    val opt: StateFlow<OptReport?> = _opt
    private val _optRunning = MutableStateFlow(false)
    val optRunning: StateFlow<Boolean> = _optRunning

    /** Passa por bateria, carga, apps parados, cache e arquivos. */
    fun runOptimize() {
        if (_optRunning.value) return
        _optRunning.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _opt.value = Optimizer.run(ctx, ensureApps(), _clean.value.result)
            } finally {
                _optRunning.value = false
            }
        }
    }

    fun setChargeAlert(on: Boolean) {
        ChargeGuard.setEnabled(ctx, on)
        runOptimize()
    }

    // ---------- limpeza ----------
    private val _clean = MutableStateFlow(CleanState())
    val clean: StateFlow<CleanState> = _clean
    private var scanJob: Job? = null

    // ---------- desinstalação em fila ----------
    private val uninstallQueue = ArrayDeque<String>()
    private var uninstallStarted = false

    private var liveJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _drain.value = HistoryStats.drainPerHour(db.samplesSince(System.currentTimeMillis() - 24 * HOUR))
            delay(1500)
            if (_report.value == null) scan()
        }
    }

    // ---------- voz ----------
    /** O app está na tela? (a voz desliga o microfone quando sai) */
    private val _visible = MutableStateFlow(true)
    val visible: StateFlow<Boolean> = _visible
    /** Pedidos para baixar o pacote de voz offline (o botão fica na conversa; quem baixa é a tela). */
    private val _voicePack = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val voicePack: kotlinx.coroutines.flow.SharedFlow<Unit> = _voicePack
    fun requestVoicePack() { _voicePack.tryEmit(Unit) }

    /** A voz não entendeu ou não pôde ouvir: o Hélio explica (e oferece o pacote offline quando é isso que falta). */
    fun voiceProblem(p: com.coffeelabs.monitor.voice.VoiceProblem) {
        byVoice = false
        if (p.text.isBlank()) return
        say(Reply(p.text, null, if (p.pack) listOf(ChatAction("Baixar voz offline", ChatAction.Kind.VOICE_PACK)) else emptyList()))
    }

    fun voicePackResult(started: Boolean) {
        say(Reply(
            if (started) "Pedi o pacote de português ao Android. Ele baixa em segundo plano; quando terminar, toque no microfone de novo."
            else "Não consegui pedir o download por aqui. Procure \"Reconhecimento de fala no dispositivo\" nas configurações do celular e baixe o português (Brasil).",
        ))
    }

    /** Aviso da voz de saída (ex.: sem voz offline em português). */
    fun voiceNotice(text: String) { say(Reply(text)) }

    fun setForeground(visible: Boolean) {
        _visible.value = visible
        markAway(!visible)
        if (!visible) stopSpeaking()
        if (visible) {
            resumeWake()
            refreshRoomsLock()
            // abriu o Hélio: confere o alerta na hora (lista de apps lida de novo se faz mais de 5 min)
            refreshDanger(force = System.currentTimeMillis() - dangerForcedAt > 5 * 60_000L)
            if (liveJob?.isActive != true) liveJob = viewModelScope.launch(Dispatchers.IO) { liveLoop() }
        } else {
            liveJob?.cancel()
            liveJob = null
        }
    }

    private suspend fun liveLoop() {
        var lastRx = TrafficStats.getTotalRxBytes()
        var lastTx = TrafficStats.getTotalTxBytes()
        var lastT = SystemClock.elapsedRealtime()
        var storage = reader.storage()
        var device = reader.device()
        var tick = 0
        var wasCharging = false
        while (true) {
            try {
                if (tick > 0 && tick % 15 == 0) {
                    storage = reader.storage()
                    device = reader.device()
                }
                val now = SystemClock.elapsedRealtime()
                val rx = TrafficStats.getTotalRxBytes()
                val tx = TrafficStats.getTotalTxBytes()
                val dt = (now - lastT).coerceAtLeast(1L)
                val rxSpeed = if (rx >= 0 && lastRx >= 0) (rx - lastRx).coerceAtLeast(0L) * 1000 / dt else 0L
                val txSpeed = if (tx >= 0 && lastTx >= 0) (tx - lastTx).coerceAtLeast(0L) * 1000 / dt else 0L
                lastRx = rx
                lastTx = tx
                lastT = now
                val bat = reader.battery()
                if (bat.charging && !wasCharging) ChargeGuard.start(ctx)
                wasCharging = bat.charging
                if (tick % 15 == 0) refreshVisitPopup()
                if (tick % 150 == 5) refreshDanger()
                if (tick % 5 == 0) refreshMood(bat)
                if (tick == 20) checkUpdateQuietly()
                if (tick == 6) loginInvite()
                _live.value = LiveSnapshot(
                    timestamp = System.currentTimeMillis(),
                    battery = bat,
                    memory = reader.memory(),
                    storage = storage,
                    cpu = reader.cpu(),
                    thermal = reader.thermal(),
                    network = reader.network(),
                    device = device.copy(uptimeMs = SystemClock.elapsedRealtime()),
                    rxBytesPerSec = rxSpeed,
                    txBytesPerSec = txSpeed,
                )
            } catch (e: Exception) {
                // Uma leitura falhou; tenta de novo no próximo ciclo.
            }
            tick++
            delay(2000)
        }
    }

    fun refreshPermissions() {
        _perms.value = PermState(
            usageAccess = Perms.hasUsageAccess(ctx),
            notifications = Perms.hasNotifications(ctx),
            batteryUnrestricted = Perms.ignoringBatteryOptimizations(ctx),
            storage = StorageAccess.granted(ctx),
        )
    }

    // ---------- apps ----------
    private suspend fun ensureApps(force: Boolean = false): List<AppEntry> = appsMutex.withLock {
        if (force || _apps.value.isEmpty()) {
            _appsLoading.value = true
            try {
                _apps.value = inventory.load()
            } finally {
                _appsLoading.value = false
            }
        }
        _apps.value
    }

    fun loadApps(force: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { ensureApps(force) }
    }

    fun scan() {
        if (_scanning.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _scanning.value = true
            try {
                val apps = ensureApps(force = true)
                _report.value = scanner.scan(apps)
            } finally {
                _scanning.value = false
            }
        }
    }

    /** Desinstala vários apps um depois do outro (o Android pede confirmação de cada). */
    fun queueUninstall(pkgs: List<String>) {
        uninstallQueue.clear()
        uninstallQueue.addAll(pkgs)
        uninstallStarted = true
    }

    /** Chamado quando a tela volta ao primeiro plano: devolve o próximo app da fila. */
    fun nextUninstall(): String? {
        val next = uninstallQueue.removeFirstOrNull()
        if (next == null && uninstallStarted) {
            uninstallStarted = false
            loadApps(force = true)
        }
        return next
    }

    // ---------- histórico ----------
    fun loadHistory(hours: Int = historyHours) {
        historyHours = hours
        viewModelScope.launch(Dispatchers.IO) {
            val samples = db.samplesSince(System.currentTimeMillis() - hours * HOUR)
            val events = db.events(150)
            val drain = HistoryStats.drainPerHour(samples)
            if (hours == 24) _drain.value = drain
            val battery = _live.value?.battery ?: reader.battery()
            val remaining = if (drain != null && drain > 0.05 && !battery.charging) {
                (battery.level / drain * HOUR).toLong()
            } else null
            _history.value = HistoryData(
                rangeHours = hours,
                samples = samples,
                events = events,
                drainPerHour = drain,
                estRemainingMs = remaining,
                maxTemp = samples.maxOfOrNull { it.tempC },
                avgRamPct = if (samples.isEmpty()) null else samples.map { it.ramPct.toDouble() }.average(),
            )
        }
    }

    fun sampleNow() {
        MonitorApp.runNow(ctx)
        viewModelScope.launch {
            delay(4000)
            loadHistory()
        }
    }

    // ---------- assistente ----------
    val tempAlert: Int get() = assistantPrefs.getInt("temp_alert", 45)

    /** Erro inesperado ao montar ou mostrar uma resposta: avisa na conversa e destrava o chat, em vez de fechar o app. */
    private val askGuard = kotlinx.coroutines.CoroutineExceptionHandler { _, _ ->
        viewModelScope.launch(Dispatchers.Main) {
            _thinking.value = false
            runCatching { say(Reply(Assistant.FAIL_TEXT, failed = true)) }
        }
    }

    private fun looksLikeSeed(q: String): Boolean = runCatching {
        com.coffeelabs.monitor.store.SeedVault.words(ctx)
        com.coffeelabs.monitor.data.WalletKeys.looksLikeMnemonic(q)
    }.getOrElse { com.coffeelabs.monitor.data.WalletLogic.looksLikeSeed(q) }

    fun ask(text: String) {
        val q = text.trim()
        if (q.isEmpty() || _thinking.value) return
        closeNotifs() // falou com o Hélio: a conversa volta para a frente
        closeVault()
        // token do GitHub: nunca aparece no chat nem vai para a memória
        if (GitHubStore.looksLikeToken(q)) {
            _chat.value = _chat.value + ChatMessage(msgId++, true, GitHubStore.mask(q))
            _thinking.value = true
            viewModelScope.launch(Dispatchers.IO + askGuard) {
                val reply = saveGitHubToken(q)
                _chat.value = _chat.value + ChatMessage(msgId++, false, reply)
                _thinking.value = false
            }
            return
        }
        // frase secreta de carteira (1.2.0): nunca aparece no chat nem vai para a memória
        // 1.56.0: número de cartão válido (bandeira + tamanho + Luhn): o Hélio esconde e não guarda
        com.coffeelabs.monitor.data.CardCheck.find(q).takeIf { it.isNotEmpty() }?.let { cards ->
            _chat.value = _chat.value + ChatMessage(msgId++, true, com.coffeelabs.monitor.assistant.CardSkill.hidden(cards))
            say(com.coffeelabs.monitor.assistant.CardSkill.valid(cards))
            return
        }
        if (looksLikeSeed(q)) {
            _chat.value = _chat.value + ChatMessage(msgId++, true, "•••• (frase secreta escondida)")
            say(Reply("Isso parece a frase secreta de uma carteira. Não mostrei nem guardei na conversa. Para importar, use a aba Receber da Wallet."))
            return
        }
        // pergunta sobre o GitHub com a trava fechada: primeiro a digital, depois a resposta
        val ghAsk = isGithubAsk(q)
        // GitHub trancado pela trava de pânico: qualquer pedido sobre ele (ou "destrancar github") só mostra o botão da digital
        if (ghStore.panicLocked && (ghAsk || com.coffeelabs.monitor.assistant.PanicSkill.asksGithubUnlock(Assistant.normalize(q)))) {
            _chat.value = _chat.value + ChatMessage(msgId++, true, q)
            say(com.coffeelabs.monitor.assistant.PanicSkill.githubLocked())
            return
        }
        if (ghAsk && needGhUnlock { ask(text) }) return
        _correctable.value = null
        _liked.value = null
        // 1.76.0: o Hélio esperava a resposta de uma pergunta dele? (para o "não era isso" saber que era resposta)
        val answerFill = com.coffeelabs.monitor.brain.ThreadLogic.live(convoExpect, System.currentTimeMillis())?.fill
            ?.takeIf { it.startsWith(com.coffeelabs.monitor.assistant.Grasp.ANSWER_PREFIX) }
        stopSpeaking() // nova mensagem: para de falar a resposta anterior
        val spoken = byVoice
        byVoice = false
        val woke = byWake
        byWake = false
        // resposta ao "não era isso": a frase vira correção (ou você desistiu)
        val fixFor = pendingFix?.takeIf { System.currentTimeMillis() - pendingFixAt < PENDING_TTL }
        pendingFix = null
        var fixNote: String? = null
        if (fixFor != null) {
            if (com.coffeelabs.monitor.brain.PhraseFix.isCancel(q)) {
                _chat.value = _chat.value + ChatMessage(msgId++, true, q)
                say(Reply("Tudo bem, deixei como estava."))
                return
            }
            val (next, why) = phraseFix.add(fixFor, q, System.currentTimeMillis(), ::metaWord)
            fixNote = if (next != null) {
                saveFixes(next)
                train { it.add(fixFor, q, "correcao", System.currentTimeMillis()) }
                coachEdit { it.solved(fixFor) } // aprendeu: sai da lista do que não entende
                // Storage (origem "Aprendizado"): a frase que você ensinou
                runCatching {
                    com.coffeelabs.monitor.store.HelioStore.record(
                        com.coffeelabs.monitor.store.StoreLogic.APRENDIZADO, com.coffeelabs.monitor.store.StoreLogic.KIND_LEARN, 0,
                        "Aprendi uma frase sua: \"${fixFor.take(60)}\"", mapOf("frase" to fixFor, "quer dizer" to q),
                    )
                }
                "Anotado: quando você disser \"$fixFor\", vou entender como \"$q\". Para desfazer: \"minhas correções\"."
            } else "Não guardei a correção: $why"
        }
        // você tocou num palpite do cérebro: a sua frase passa a querer dizer esse pedido (aprende na hora, como no "não era isso")
        val senseFor = pendingSense?.takeIf { System.currentTimeMillis() - pendingSenseAt < PENDING_TTL }
        pendingSense = null
        if (fixFor == null && senseFor != null && q in senseFor.second && phraseFix.resolve(senseFor.first) == null) {
            val now = System.currentTimeMillis()
            if (!metaWord(senseFor.first)) phraseFix.add(senseFor.first, q, now, ::metaWord).first?.let { next ->
                saveFixes(next)
                train { it.add(senseFor.first, q, "correcao", now) }
                coachEdit { it.solved(senseFor.first) }
                runCatching {
                    com.coffeelabs.monitor.store.HelioStore.record(
                        com.coffeelabs.monitor.store.StoreLogic.APRENDIZADO, com.coffeelabs.monitor.store.StoreLogic.KIND_LEARN, 0,
                        "Aprendi uma frase sua: \"${senseFor.first.take(60)}\"", mapOf("frase" to senseFor.first, "quer dizer" to q),
                    )
                }
            }
        }
        // Storm: o código colado não aparece na tela nem vai para a memória do chat (pode ter senha ou chave); fica só o resumo
        val shown = runCatching { com.coffeelabs.monitor.assistant.StormSkill.shownAs(q, book.room.id) }.getOrNull() ?: q
        if (ghAsk) ghAskIds += msgId
        _chat.value = _chat.value + ChatMessage(msgId++, true, shown)
        _thinking.value = true
        viewModelScope.launch(Dispatchers.IO + askGuard) {
            val started = SystemClock.elapsedRealtime()
            val context = AssistantContext(
                // fio da conversa: pergunta pendente, app citado, últimas falas e ganchos (fora do Storm)
                convo = if (book.room.id == com.coffeelabs.monitor.assistant.StormSkill.ROOM) null else convoNow(quiet = woke || roomsLocked),
                mood = com.coffeelabs.monitor.ui.theme.Helio.mood.let { if (com.coffeelabs.monitor.ui.theme.Helio.alarm) com.coffeelabs.monitor.assistant.Persona.MoodNow(com.coffeelabs.monitor.assistant.Persona.Mood.ALERT) else it },
                live = _live.value,
                drainPerHour = _drain.value,
                hasUsage = Perms.hasUsageAccess(ctx),
                selfPackage = ctx.packageName,
                apps = { kotlinx.coroutines.runBlocking { ensureApps() } },
                report = {
                    _report.value ?: scanner.scan(kotlinx.coroutines.runBlocking { ensureApps() }).also { _report.value = it }
                },
                clean = _clean.value.result,
                tempAlert = tempAlert,
                setTempAlert = { assistantPrefs.edit().putInt("temp_alert", it).apply() },
                optimize = { Optimizer.run(ctx, kotlinx.coroutines.runBlocking { ensureApps() }, _clean.value.result).also { _opt.value = it } },
                drainStatus = { DrainWatch.status(ctx, always = true) },
                charge = ChargeAccess(ChargeGuard.enabled(ctx), ChargeGuard.limit(ctx), { ChargeGuard.setLimit(ctx, it) }, { ChargeGuard.setEnabled(ctx, it) }),
                memory = memory,
                knowledge = { q -> Knowledge.find(ctx, q) },
                kotlinDocs = { com.coffeelabs.monitor.brain.KotlinDocsStore.get(ctx) },
                trust = trustAccess(),
                panicReady = com.coffeelabs.monitor.guard.Panic.isAdmin(ctx),
                panicTotal = com.coffeelabs.monitor.guard.Panic.total(ctx),
                setPanicTotal = { com.coffeelabs.monitor.guard.Panic.setTotal(ctx, it) },
                system = { com.coffeelabs.monitor.data.SystemProbe.collect(ctx) },
                device = com.coffeelabs.monitor.control.DeviceControl(ctx),
                wifi = { com.coffeelabs.monitor.data.WifiCheck.check(ctx, fresh = true) },
                wifiHasLocation = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                wifiWatchOn = com.coffeelabs.monitor.guard.WifiWatch.enabled(ctx),
                setWifiWatch = { com.coffeelabs.monitor.guard.WifiWatch.setEnabled(ctx, it) },
                touchOn = com.coffeelabs.monitor.guard.HelioTouch.enabled(ctx),
                version = com.coffeelabs.monitor.github.SelfUpdate.installedName(ctx),
                updateCheck = if (BuildConfig.VITRINE) null else ({ com.coffeelabs.monitor.github.SelfUpdate.check(ctx) }),
                updatesViaStore = BuildConfig.VITRINE,
                lastActions = _chat.value.lastOrNull { !it.fromUser }?.actions.orEmpty(),
                docReady = docReadyToSave(),
                name = nameAccess(book.inGeneral),
                guia = guiaAccess(),
                offer = pendingOffer,
                subject = lastSubject,
                more = lastMore,
                // pedidos anteriores (sem o atual e sem "feito"/"voltar"/"de novo"/"sim"): para "feito", "tenta de novo" e "voltar"
                media = com.coffeelabs.monitor.control.MediaControl(ctx).let { mc ->
                    com.coffeelabs.monitor.assistant.MediaAccess(
                        players = { mc.players() },
                        // com o app fechado o Android só deixa abrir outro app (a busca do Spotify) se o Hélio Toque estiver ligado;
                        // sem ele, o pedido sumiria calado, então ele avisa que não deu
                        play = { pkg, query ->
                            if (!com.coffeelabs.monitor.guard.HelioPopup.appVisible && !com.coffeelabs.monitor.guard.HelioTouch.enabled(ctx)) false
                            else mc.playSearch(pkg, query)
                        },
                        key = { mc.key(it) }, playing = { mc.playing() },
                        bar = { on -> com.coffeelabs.monitor.control.MusicBar.setOn(ctx, on); com.coffeelabs.monitor.guard.NotifStore.granted(ctx) },
                    )
                },
                files = filesAccess(),
                ports = com.coffeelabs.monitor.assistant.PortsAccess(
                    find = { spoken ->
                        com.coffeelabs.monitor.assistant.OpenAppSkill.find("abrir $spoken", kotlinx.coroutines.runBlocking { ensureApps() })?.let { it.packageName to it.label }
                    },
                    read = { pkg, label -> com.coffeelabs.monitor.data.AppPorts.read(ctx, pkg, label) },
                ),
                ramApps = reader.memory().let { mem ->
                    com.coffeelabs.monitor.assistant.RamAccess(
                        report = { com.coffeelabs.monitor.optimize.RamWatch.report(ctx) },
                        usedMb = (mem.usedBytes / 1_048_576L).toInt(),
                        totalMb = (mem.totalBytes / 1_048_576L).toInt(),
                        usageAccess = com.coffeelabs.monitor.data.Perms.hasUsageAccess(ctx),
                        label = { pkg -> runCatching { ctx.packageManager.let { pm -> pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg) },
                    )
                },
                rooms = com.coffeelabs.monitor.assistant.RoomsAccess(
                    book = { book },
                    apply = { applyRooms(it) },
                    locked = roomsLocked,
                    lock = { lockRooms() },
                ),
                login = com.coffeelabs.monitor.assistant.LoginAccess(
                    state = {
                        val g = com.coffeelabs.monitor.brain.GoogleLogin
                        val o = g.owner(ctx)
                        com.coffeelabs.monitor.assistant.LoginState(
                            o?.let { com.coffeelabs.monitor.brain.OwnerRules.mask(it.email) }, o?.since ?: 0L, g.lastOk(ctx), com.coffeelabs.monitor.web.NetGate.offline(),
                            !g.remindMuted(ctx),
                        )
                    },
                    setRemind = { on -> com.coffeelabs.monitor.brain.GoogleLogin.setRemindMuted(ctx, !on) },
                ),
                backup = com.coffeelabs.monitor.assistant.BackupAccess(
                    state = {
                        val b = com.coffeelabs.monitor.brain.DriveBackup
                        com.coffeelabs.monitor.assistant.BackupState(
                            b.connected(ctx), b.hasPass(ctx), b.last(ctx), b.lastError(ctx), roomsLocked,
                            com.coffeelabs.monitor.web.NetGate.offline(), com.coffeelabs.monitor.web.NetGate.enabled(com.coffeelabs.monitor.web.NetGate.Conn.DRIVE),
                        )
                    },
                    runNow = { com.coffeelabs.monitor.brain.DriveBackup.backup(ctx, if (roomsLocked) null else book) },
                    disconnect = { com.coffeelabs.monitor.brain.DriveBackup.disconnect(ctx) },
                ),
                apkFetch = com.coffeelabs.monitor.web.NetGate.Conn.APK.let { ac ->
                    com.coffeelabs.monitor.assistant.ApkFetchAccess(
                        enabled = { com.coffeelabs.monitor.web.NetGate.enabled(ac) },
                        offline = { com.coffeelabs.monitor.web.NetGate.offline() },
                        enable = { com.coffeelabs.monitor.web.NetGate.setEnabled(ac, true) },
                    )
                },
                // 1.21.0: Raio-X do núcleo (confere na hora; a atestação do chip fica guardada por 1 dia)
                core = com.coffeelabs.monitor.assistant.CoreAccess { com.coffeelabs.monitor.guard.CoreCheck.run(ctx) },
                // 1.70.0: chat USBc (a trava USB, o que está plugado e os aparelhos da porta)
                usb = com.coffeelabs.monitor.assistant.UsbAccess(
                    lock = { com.coffeelabs.monitor.guard.UsbGuard.lock(ctx) },
                    checks = { com.coffeelabs.monitor.guard.UsbGuard.checks(ctx) },
                    plugged = { com.coffeelabs.monitor.guard.UsbGuard.now(ctx).map { it.title to it.detail } },
                    seen = { com.coffeelabs.monitor.store.UsbStore.init(ctx); com.coffeelabs.monitor.store.UsbStore.seen() },
                    events = { com.coffeelabs.monitor.store.UsbStore.init(ctx); com.coffeelabs.monitor.store.UsbStore.events() },
                ),
                deep = com.coffeelabs.monitor.web.NetGate.Conn.PESQUISA.let { pc ->
                    com.coffeelabs.monitor.assistant.DeepAccess(
                        enabled = { com.coffeelabs.monitor.web.NetGate.enabled(pc) },
                        offline = { com.coffeelabs.monitor.web.NetGate.offline() },
                        enable = { com.coffeelabs.monitor.web.NetGate.setEnabled(pc, true) },
                        search = { topic -> com.coffeelabs.monitor.web.DeepSearch.run(topic) },
                        inResearch = book.room.id == com.coffeelabs.monitor.assistant.DeepSkill.ROOM || roomsLocked,
                        // biblioteca: consulta antes de ir à internet e guarda o que pesquisou (trancada: nem lê nem grava)
                        known = { topic -> if (roomsLocked) null else runCatching { com.coffeelabs.monitor.guard.StudyVault.load(ctx).find(topic) }.getOrNull() },
                        save = { report, topic ->
                            if (roomsLocked) -1 else {
                                var added = -1
                                runCatching { com.coffeelabs.monitor.guard.StudyVault.update(ctx) { b -> b.saved(report, System.currentTimeMillis(), topic).also { added = it.second }.first } }
                                added
                            }
                        },
                    )
                },
                habit = com.coffeelabs.monitor.assistant.HabitAccess(
                    book = { com.coffeelabs.monitor.guard.RoutineWatch.load(ctx) },
                    enabled = com.coffeelabs.monitor.guard.RoutineWatch.enabled(ctx),
                    setEnabled = { com.coffeelabs.monitor.guard.RoutineWatch.setEnabled(ctx, it) },
                    reset = { com.coffeelabs.monitor.guard.RoutineWatch.reset(ctx) },
                ),
                study = com.coffeelabs.monitor.assistant.StudyAccess(
                    book = { com.coffeelabs.monitor.guard.StudyVault.load(ctx) },
                    update = { change -> com.coffeelabs.monitor.guard.StudyVault.update(ctx, change) },
                    locked = roomsLocked,
                    canSearch = { com.coffeelabs.monitor.web.NetGate.enabled(com.coffeelabs.monitor.web.NetGate.Conn.PESQUISA) && !com.coffeelabs.monitor.web.NetGate.offline() },
                    schedule = { com.coffeelabs.monitor.guard.StudyWatch.schedule(ctx) },
                    runNow = { com.coffeelabs.monitor.guard.StudyWatch.runNow(ctx) },
                    leaks = { topic -> com.coffeelabs.monitor.web.NetGate.leak(com.coffeelabs.monitor.web.NetGate.Conn.PESQUISA, "https://html.duckduckgo.com/html/?q=" + java.net.URLEncoder.encode(topic, "UTF-8")) != null },
                ),
                sense = senseAccess(roomsLocked),
                talk = talkAccess(roomsLocked, book.room.id),
                act = actAccess(roomsLocked),
                why = com.coffeelabs.monitor.assistant.WhyAccess(alarm = { alarmInfo() }) { whyPoints() },
                professor = professorAccess(roomsLocked),
                recap = recapAccess(roomsLocked),
                manual = com.coffeelabs.monitor.assistant.ManualAccess(
                    manual = { manualBook() },
                    inRoom = book.inManual,
                    // com as memórias trancadas não dá para trocar de chat: responde onde está
                    room = if (roomsLocked) null else com.coffeelabs.monitor.brain.ChatBook.MANUAL,
                ),
                net = com.coffeelabs.monitor.assistant.NetAccess(
                    list = {
                        // na vitrine o Hélio não se atualiza sozinho, então esse conector nem aparece
                        com.coffeelabs.monitor.web.NetGate.Conn.values().filter { it !in com.coffeelabs.monitor.web.NetGate.RETIRED && !(BuildConfig.VITRINE && it == com.coffeelabs.monitor.web.NetGate.Conn.ATUALIZACAO) }.map {
                            com.coffeelabs.monitor.assistant.NetItem(it.name, it.label, com.coffeelabs.monitor.web.NetGate.enabled(it), it.what, if (it == com.coffeelabs.monitor.web.NetGate.Conn.PESQUISA) "DuckDuckGo, Wikipédia e os sites dos resultados" else if (it == com.coffeelabs.monitor.web.NetGate.Conn.APK) "o site do link que você mandar" else if (it == com.coffeelabs.monitor.web.NetGate.Conn.SITES) "o site que você pedir para verificar" else it.hosts.joinToString(", "))
                        }
                    },
                    set = { id, on -> runCatching { com.coffeelabs.monitor.web.NetGate.Conn.valueOf(id) }.getOrNull()?.let { com.coffeelabs.monitor.web.NetGate.setEnabled(it, on) } },
                    offline = com.coffeelabs.monitor.web.NetGate.offline(),
                    setOffline = { com.coffeelabs.monitor.web.NetGate.setOffline(it) },
                    log = { com.coffeelabs.monitor.web.NetGate.log().map { com.coffeelabs.monitor.assistant.NetLog(it.time, it.conn, it.host, it.blocked) } },
                    clearLog = { com.coffeelabs.monitor.web.NetGate.clearLog() },
                ),
                web = com.coffeelabs.monitor.assistant.WebAccess(
                    prices = { com.coffeelabs.monitor.web.WebClient.prices(it) },
                    wiki = { term ->
                        com.coffeelabs.monitor.web.WebClient.wiki(term)?.also { (title, text, link) ->
                            // aprendizado automático: a resposta rápida da Wikipédia também entra na biblioteca (se não estiver trancada)
                            if (!roomsLocked && text.length >= 60) runCatching {
                                val report = com.coffeelabs.monitor.brain.DeepReport(
                                    title, listOf(com.coffeelabs.monitor.brain.DeepQuote(if (text.length <= 280) text else text.take(280).substringBeforeLast(' ') + "…", 1)),
                                    listOf(com.coffeelabs.monitor.brain.DeepSource(1, "$title – Wikipédia", "pt.wikipedia.org", link)), 1,
                                )
                                // tema que já está na biblioteca fica como está (não mexe na data nem no estudo semanal dele)
                                com.coffeelabs.monitor.guard.StudyVault.update(ctx) { b ->
                                    if (b.find(title)?.let { com.coffeelabs.monitor.brain.StudyBook.key(it.topic) == com.coffeelabs.monitor.brain.StudyBook.key(title) } == true) b
                                    else b.saved(report, System.currentTimeMillis(), title).first
                                }
                            }
                        }
                    },
                ),
                downloads = com.coffeelabs.monitor.assistant.DownloadAccess(
                    on = com.coffeelabs.monitor.guard.DownloadWatch.enabled(ctx),
                    allowed = com.coffeelabs.monitor.guard.DownloadWatch.allowed(ctx),
                    set = { com.coffeelabs.monitor.guard.DownloadWatch.setEnabled(ctx, it) },
                    scan = { com.coffeelabs.monitor.guard.DownloadWatch.scan(ctx, notify = false).map { Triple(it.file.name, it.level, it.text) } },
                    summary = { com.coffeelabs.monitor.guard.DownloadWatch.summary(ctx) },
                ),
                status = com.coffeelabs.monitor.assistant.StatusAccess(
                    on = com.coffeelabs.monitor.guard.StatusWatch.enabled(ctx),
                    set = { com.coffeelabs.monitor.guard.StatusWatch.setEnabled(ctx, it) },
                    now = { com.coffeelabs.monitor.guard.StatusWatch.check(ctx).let { it.title to it.text } },
                ),
                cams = com.coffeelabs.monitor.assistant.CamAccess(
                    // a conversa nunca recebe a senha
                    list = { com.coffeelabs.monitor.data.CamStore.list(ctx).map { it.copy(pass = "", user = "") } },
                    found = {
                        val have = com.coffeelabs.monitor.data.CamStore.list(ctx).map { it.ip }.toSet()
                        com.coffeelabs.monitor.guard.LanWatch.lastItems(ctx).second
                            .filter { it.kind == com.coffeelabs.monitor.data.LanLogic.Kind.CAMERA && it.ip !in have }.map { it.ip to it.display }
                    },
                    remove = { com.coffeelabs.monitor.data.CamStore.remove(ctx, it) },
                    last = { com.coffeelabs.monitor.data.CamStore.last(ctx) },
                ),
                links = {
                    com.coffeelabs.monitor.assistant.LinksAccess(
                        isDefault = com.coffeelabs.monitor.guard.LinkOut.isDefault(ctx),
                        browser = com.coffeelabs.monitor.guard.LinkOut.real(ctx)?.let { com.coffeelabs.monitor.guard.LinkOut.label(ctx, it) },
                        mode = com.coffeelabs.monitor.guard.LinkOut.mode(ctx),
                        setMode = { com.coffeelabs.monitor.guard.LinkOut.setMode(ctx, it) },
                    )
                },
                lan = com.coffeelabs.monitor.assistant.LanAccess(
                    scan = { com.coffeelabs.monitor.guard.LanWatch.scanView(ctx) },
                    watch = { com.coffeelabs.monitor.guard.LanWatch.startWatching(ctx) },
                    stopWatch = { com.coffeelabs.monitor.guard.LanWatch.stopWatching(ctx) },
                    update = { r, n, k -> com.coffeelabs.monitor.guard.LanWatch.update(ctx, r, n, k) },
                    forget = { com.coffeelabs.monitor.guard.LanWatch.forget(ctx) },
                    hasLocation = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                    last = { com.coffeelabs.monitor.guard.LanWatch.lastItems(ctx).second },
                    router = { com.coffeelabs.monitor.guard.LanWatch.routerOf(ctx) },
                    appInstalled = { p -> runCatching { ctx.packageManager.getLaunchIntentForPackage(p) != null }.getOrDefault(false) },
                    history = { com.coffeelabs.monitor.guard.LanWatch.history(ctx) },
                    watching = { com.coffeelabs.monitor.guard.LanWatch.isWatching(ctx) },
                    mark = { com.coffeelabs.monitor.guard.LanWatch.mark(ctx, it) },
                    markAt = { com.coffeelabs.monitor.guard.LanWatch.markAt(ctx, it) },
                    nameBlocker = { com.coffeelabs.monitor.data.WifiCheck.nameBlocker(ctx) },
                    routerPorts = { com.coffeelabs.monitor.guard.LanWatch.routerPorts(ctx) },
                    myIp = { com.coffeelabs.monitor.web.MyIpCheck.check(ctx) },
                    netProfile = { com.coffeelabs.monitor.guard.LanWatch.profileState(ctx) },
                    setProfile = { com.coffeelabs.monitor.guard.LanWatch.setProfile(ctx, it) },
                    routerFile = { com.coffeelabs.monitor.guard.LanWatch.routerFile(ctx) },
                ),
                recentQuestions = _chat.value.filter { it.fromUser }.dropLast(1).map { it.text }
                    .filter { !it.contains('•') && !com.coffeelabs.monitor.assistant.TalkSkill.isMeta(com.coffeelabs.monitor.assistant.Understand.clean(com.coffeelabs.monitor.assistant.Assistant.normalize(it))) }
                    .takeLast(10),
                bt = com.coffeelabs.monitor.assistant.BtAccess(
                    view = { com.coffeelabs.monitor.guard.ConnWatch.btView(ctx) },
                    markKnown = { com.coffeelabs.monitor.guard.ConnWatch.markKnown(ctx, it) },
                    unmark = { com.coffeelabs.monitor.guard.ConnWatch.unmarkKnown(ctx, it) },
                ),
                firewall = firewallAccess(),
                camera = cameraAccess(),
                validate = validateAccess(),
                conn = com.coffeelabs.monitor.assistant.ConnAccess(
                    run = { pkg, label -> com.coffeelabs.monitor.guard.AppConnect.run(ctx, pkg, label) },
                    openLink = { pkg, link -> com.coffeelabs.monitor.data.AppDoors.call(ctx, pkg, com.coffeelabs.monitor.data.PortsLogic.LINK_OWN + link) },
                ),
                store = storeAccess(),
                radar = com.coffeelabs.monitor.assistant.RadarAccess(
                    scan = { radarScan() },
                    last = { com.coffeelabs.monitor.guard.BtRadar.last() },
                    markMine = { com.coffeelabs.monitor.guard.BtRadar.markMine(ctx, it); showRadar(com.coffeelabs.monitor.guard.BtRadar.last()) },
                    clear = { radarJob?.cancel(); _radar.value = emptyList() },
                    // com as memórias trancadas não dá para trocar de chat: o radar responde onde você está
                    inSecurity = book.room.id == com.coffeelabs.monitor.assistant.RadarSkill.ROOM || roomsLocked,
                    scanWifi = { radarWifiScan() },
                ),
                near = com.coffeelabs.monitor.assistant.NearAccess(
                    scan = { nearScan() },
                    cells = { com.coffeelabs.monitor.guard.CellRadar.read(ctx) },
                    last = { nearLast },
                    walk = { addr, label -> nearWalk(addr, label) },
                    radar = { com.coffeelabs.monitor.guard.BtRadar.last() },
                    inSecurity = book.room.id == com.coffeelabs.monitor.assistant.RadarSkill.ROOM || roomsLocked,
                ),
                nfc = nfcAccess(),
                glasses = glassesAccess(),
                inside = { pkg -> insideOf(pkg) },
                insideLast = { lastXray },
                fwTried = { pkg -> firewallTried(pkg) },
                ghLook = { pkg, refs -> githubLook(pkg, refs) },
                xray = com.coffeelabs.monitor.assistant.XrayAccess(
                    paired = { com.coffeelabs.monitor.guard.ConnWatch.btView(ctx).takeIf { it.allowed }?.items },
                    scan = { d -> com.coffeelabs.monitor.guard.BtXray.scan(ctx, d.addr, d.name) },
                ),
                // guarda de rede e Bluetooth: o que o Hélio vigia sozinho, tentativas e rastreadores com o app fechado
                sentry = com.coffeelabs.monitor.assistant.SentryAccess(
                    wifiOn = com.coffeelabs.monitor.guard.WifiWatch.enabled(ctx),
                    btOn = com.coffeelabs.monitor.guard.ConnWatch.btOn(ctx),
                    btAllowed = com.coffeelabs.monitor.guard.ConnWatch.btAllowed(ctx),
                    trackOn = com.coffeelabs.monitor.guard.BtGuard.trackOn(ctx),
                    trackReady = com.coffeelabs.monitor.guard.BtGuard.backgroundAllowed(ctx),
                    radarAllowed = com.coffeelabs.monitor.guard.BtRadar.allowed(ctx),
                    setTrack = { com.coffeelabs.monitor.guard.BtGuard.setTrackOn(ctx, it) },
                    lastSweep = com.coffeelabs.monitor.guard.BtGuard.lastSweep(ctx),
                    attempts = { com.coffeelabs.monitor.guard.BtGuard.attempts(ctx) },
                    clearAttempts = { com.coffeelabs.monitor.guard.BtGuard.clearAttempts(ctx) },
                ),
                // modo discreto: só lê o que o celular mostra para fora; desligar passa pelo Hélio Toque (digital)
                discreet = com.coffeelabs.monitor.assistant.DiscreetAccess(
                    state = { com.coffeelabs.monitor.guard.Discreet.state(ctx) },
                    touchOn = com.coffeelabs.monitor.guard.HelioTouch.enabled(ctx),
                ),
                notify = com.coffeelabs.monitor.assistant.NotifyAccess(
                    wifiOn = com.coffeelabs.monitor.guard.WifiWatch.enabled(ctx),
                    setWifi = { com.coffeelabs.monitor.guard.WifiWatch.setEnabled(ctx, it) },
                    btOn = com.coffeelabs.monitor.guard.ConnWatch.btOn(ctx),
                    btAllowed = com.coffeelabs.monitor.guard.ConnWatch.btAllowed(ctx),
                    setBt = { com.coffeelabs.monitor.guard.ConnWatch.setBt(ctx, it) },
                    connOn = com.coffeelabs.monitor.guard.ConnWatch.connOn(ctx),
                    setConn = { com.coffeelabs.monitor.guard.ConnWatch.setConn(ctx, it) },
                    githubOn = ghStore.user != null,
                    notificationsAllowed = com.coffeelabs.monitor.data.Perms.hasNotifications(ctx),
                ),
                settings = com.coffeelabs.monitor.assistant.SettingsAccess(
                    appLockOn = com.coffeelabs.monitor.guard.AppLock.enabled(ctx),
                    deviceSecure = com.coffeelabs.monitor.guard.AppLock.deviceSecure(ctx),
                    installGuardOn = com.coffeelabs.monitor.guard.InstallGuard.enabled(ctx),
                    setInstallGuard = { com.coffeelabs.monitor.guard.InstallGuard.setEnabled(ctx, it) },
                    spotOn = com.coffeelabs.monitor.guard.SpotCheck.enabled(ctx),
                    setSpot = { com.coffeelabs.monitor.guard.SpotCheck.setEnabled(ctx, it) },
                    lastSpot = { com.coffeelabs.monitor.guard.SpotCheck.last(ctx)?.let { Triple(it.time, it.summary, it.next) } },
                    spotNow = { com.coffeelabs.monitor.guard.SpotCheck.run(ctx, notify = false).also { _report.value = null } },
                    dark = _dark.value,
                    unlockOpenOn = com.coffeelabs.monitor.guard.UnlockOpen.enabled(ctx),
                    setUnlockOpen = { com.coffeelabs.monitor.guard.UnlockOpen.setEnabled(ctx, it) },
                ),
                history = { start, end -> db.samplesSince(start).filter { it.ts <= end } },
                dataPerDay = { days -> dataPerDay(days) },
                lastTopic = lastTopic,
                lastCard = lastCard,
                topicTurns = topicTurns,
                voice = com.coffeelabs.monitor.assistant.VoiceAccess(
                    on = voiceOn(),
                    set = { on -> voicePrefs.edit().putBoolean("falar", on).apply(); if (!on) stopSpeaking() },
                    voices = { mouth.choices() },
                    chosen = voicePrefs.getString("voz", null),
                    preview = { mouth.preview(it) },
                    choose = { mouth.choose(it) },
                    rate = voicePrefs.getFloat("velocidade", 1f),
                    setRate = { mouth.setRate(it); if (voiceOn()) mouth.speak("Assim está bom?") },
                    wake = com.coffeelabs.monitor.assistant.WakeAccess(
                        on = com.coffeelabs.monitor.voice.WakePrefs.on(ctx),
                        running = com.coffeelabs.monitor.voice.WakeService.running,
                        installed = com.coffeelabs.monitor.voice.WakeModel.installed(ctx),
                        inDownloads = com.coffeelabs.monitor.voice.WakeModel.inDownloads() != null,
                        mic = com.coffeelabs.monitor.voice.WakeService.micGranted(ctx),
                        appLock = com.coffeelabs.monitor.guard.AppLock.enabled(ctx),
                        problem = com.coffeelabs.monitor.voice.WakeService.problem,
                        start = {
                            com.coffeelabs.monitor.voice.WakeService.problem = null
                            com.coffeelabs.monitor.voice.WakeService.start(ctx).also { if (it == null) com.coffeelabs.monitor.voice.WakePrefs.setOn(ctx, true) }
                        },
                        stop = { com.coffeelabs.monitor.voice.WakePrefs.setOn(ctx, false); com.coffeelabs.monitor.voice.WakeService.stop(ctx) },
                        install = {
                            com.coffeelabs.monitor.voice.WakeModel.inDownloads()?.let { com.coffeelabs.monitor.voice.WakeModel.installFrom(ctx, it) }
                                ?: com.coffeelabs.monitor.voice.WakeModel.download(ctx)
                        },
                        remove = { com.coffeelabs.monitor.voice.WakeModel.remove(ctx) },
                        batteryFree = Perms.ignoringBatteryOptimizations(ctx),
                        diag = { wakeDiag() },
                    ),
                ),
                train = com.coffeelabs.monitor.assistant.TrainAccess(
                    confirmed = trainBook.count("correcao") + trainBook.count("joinha"),
                    likely = trainBook.count("entendeu") + trainBook.count("seguiu"),
                    missed = trainBook.count("sem_resposta"),
                    collecting = trainCollecting(),
                    setCollecting = { trainPrefs.edit().putBoolean("coletar", it).apply() },
                    clear = { saveTrain(com.coffeelabs.monitor.brain.TrainBook()) },
                ),
                fixes = com.coffeelabs.monitor.assistant.FixAccess(
                    resolve = { phraseFix.resolve(it) },
                    list = { phraseFix.fixes },
                    remove = { n -> phraseFix.remove(n)?.let { saveFixes(it); true } ?: false },
                    clear = { saveFixes(com.coffeelabs.monitor.brain.PhraseFix()) },
                ),
                github = githubAccess(),
                weather = WeatherAccess(
                    city = weatherStore.city,
                    setCity = { weatherStore.setCity(it) },
                    find = { com.coffeelabs.monitor.weather.WeatherClient.find(it) },
                    report = { weatherStore.report(it) },
                ),
                calls = {
                    CallsAccess(
                        active = CallStore.roleHeld(ctx),
                        contactsOk = CallStore.contactsGranted(ctx),
                        rules = CallStore.load(ctx),
                        log = CallStore.log(ctx),
                        save = { CallStore.save(ctx, it) },
                    )
                },
            )
            val reply = Assistant.answer(q, context)
            // Pequena pausa para a esfera "pensar" e a resposta não piscar.
            val elapsed = SystemClock.elapsedRealtime() - started
            if (elapsed < 650) delay(650 - elapsed)
            withContext(Dispatchers.Main) {
                val answer = ChatMessage(msgId++, false, reply.text, reply.card, reply.actions, reply.chart, reply.cards, confirm = reply.confirm)
                reply.launch?.let { launchApp(it) }
                reply.camera?.let { showCamera(it) }
                pendingOffer = reply.offer // vale só para a próxima resposta sua
                afterReply(reply, q)
                pendingSense = reply.senseFrom?.let { from -> from to reply.actions.mapNotNull { it.query } }
                pendingSenseAt = System.currentTimeMillis()
                // assunto desta resposta, uma vez só: vem do que o Hélio entendeu de fato (vazio se não entendeu ou se foi conversa)
                val topic = Assistant.topicFor(q, reply)
                // linha da conversa: guarda o assunto por até 4 respostas, ou até você mudar para um tema do celular
                if (reply.subject != null) { lastSubject = reply.subject; subjectTurns = 0; lastMore = reply.more }
                else if ((topic != null && topic != com.coffeelabs.monitor.assistant.QuoteSkill.TOPIC) || ++subjectTurns > 4) { lastSubject = null; lastMore = emptyList() }
                reply.autoFix?.let { com.coffeelabs.monitor.ui.Actions.forFix(ctx, it, null) }
                reply.autoTouch?.let { _touchRequests.tryEmit(it) }
                reply.autoBackup?.let { _backupRequests.tryEmit(it) }
                memory.bump(topic)
                // no Manual você só consulta: não conta como pedido usado nem como frase não entendida
                if (!book.inManual) {
                    Assistant.useLabel(q, reply)?.let { memory.recordUse(it) }
                    if (reply.missed) memory.recordMiss(q)
                }
                // não entendeu de novo a mesma frase: na 3ª vez ele pergunta (fora do Storm e fora de uma correção em andamento)
                val coachAsk = if (reply.missed && fixFor == null && book.room.id != "storm" && !book.inManual && reply.room == null && !reply.clear) runCatching { coachOnMiss(q) }.getOrNull() else null
                // dados de treino: o que esta frase queria dizer (nunca código do Storm, nem a resposta a uma correção)
                if (fixFor == null && book.room.id != "storm" && !book.inManual && !reply.clear && reply.room == null) {
                    val now = System.currentTimeMillis()
                    val followed = com.coffeelabs.monitor.brain.TopicFollow.resolve(q, lastTopic, topicTurns)
                    lastMeant = if (reply.missed) null else phraseFix.resolve(q) ?: followed ?: topic
                    lastHeard = if (reply.missed) null else reply.heard
                    lastFollowed = followed != null
                    lastChat = reply.chat
                    when {
                        phraseFix.resolve(q) != null -> Unit // já é uma correção sua
                        reply.missed -> train { it.add(q, null, "sem_resposta", now) }
                        // era conversa (a conversa livre respondeu a um papo, não a um pedido): não vai para a aula
                        reply.chat -> Unit
                        // a conversa livre respondeu, mas nenhum comando entendeu: fica para a aula do Gemma Professor
                        reply.text.startsWith(com.coffeelabs.monitor.brain.TalkLogic.MARK) -> train { it.add(q, null, "sem_resposta", now) }
                        followed != null -> train { it.add(q, followed, "seguiu", now) }
                        else -> topic?.let { tp -> train { it.add(q, tp, "entendeu", now) } }
                    }
                }
                // assunto da conversa: renova quando você fala dele; senão vai envelhecendo
                topic.let { tp -> if (tp != null) { lastTopic = tp; topicTurns = 0 } else topicTurns++ }
                // camada (1.44.0): o cartão desta resposta vira o da conversa; assunto novo sem cartão apaga o antigo
                if (reply.card != null) lastCard = reply.card else if (topic != null) lastCard = null
                _suggestions.value = Assistant.suggestionsFor(memory)
                if (reply.clear) synchronized(bookLock) { setBook(book.clearLog()) }
                // aba GitHub: abre no bloco pedido. Se ela já está aberta, você continua nela e a resposta
                // aparece no balão da aba (só trocar de chat é que sai dela).
                if (reply.notifs) openNotifs()
                if (reply.vault) openVault(reply.vaultDrawer)
                if (reply.apis) openApis()
                if (reply.bg) openBg(scanPorts = reply.bgPorts)
                reply.fetchApk?.let { fetchApk(it) }
                if (reply.room != null) openRoom(reply.room, reply)
                else _chat.value = if (reply.clear) listOf(answer) else _chat.value + answer
                fixNote?.let { _chat.value = _chat.value + ChatMessage(msgId++, false, it) }
                coachAsk?.let { _chat.value = _chat.value + it }
                // falou comigo pelo microfone: respondo falando
                // chamado "Hélio" com o app fechado: fala sempre (a tela não está à vista)
                if (spoken && (voiceOn() || woke)) speakNow(fixNote ?: reply.text)
                // "não era isso" só na resposta a uma pergunta comum (não em limpeza, troca de chat, aba GitHub ou correção)
                lastAsked = q
                // só quando a fala virou pedido; se ela já foi lida como resposta, o "não era isso" é o de sempre
                lastAnswerFill = answerFill?.takeIf { reply.heard?.startsWith(com.coffeelabs.monitor.assistant.Grasp.ANSWER_PREFIX) != true }
                _lastMissed.value = reply.missed
                _correctable.value = if (fixNote == null && coachAsk == null && !book.inManual && !reply.clear && reply.room == null && reply.github == null && q.length <= 120) answer.id else null
                _thinking.value = false
            }
        }
    }

    // ---------- limpeza ----------
    fun startCleanScan() {
        if (_clean.value.scanning) return
        scanJob = viewModelScope.launch {
            _clean.value = _clean.value.copy(scanning = true, progress = ScanProgress("Começando", 0, "", null), message = null)
            try {
                val result = cleaner.scan { prog -> _clean.value = _clean.value.copy(progress = prog) }
                val dupSel = result.duplicates.flatMap { g -> g.files.map { it.path }.filter { it != g.keep } }.toSet()
                val oldSel = result.old.filter { it.kind == FileKind.APK || it.kind == FileKind.ARCHIVE || it.folder == "Download" }
                    .map { it.path }.toSet()
                _clean.value = _clean.value.copy(scanning = false, progress = null, result = result, dupSelected = dupSel, oldSelected = oldSel)
            } catch (e: kotlinx.coroutines.CancellationException) {
                _clean.value = _clean.value.copy(scanning = false, progress = null)
                throw e
            } catch (e: Exception) {
                _clean.value = _clean.value.copy(scanning = false, progress = null, message = "Não consegui ler os arquivos. Confira a permissão de acesso.")
            }
        }
    }

    fun cancelCleanScan() {
        scanJob?.cancel()
    }

    fun toggleDup(path: String) {
        val s = _clean.value
        _clean.value = s.copy(dupSelected = if (path in s.dupSelected) s.dupSelected - path else s.dupSelected + path)
    }

    fun toggleOld(path: String) {
        val s = _clean.value
        _clean.value = s.copy(oldSelected = if (path in s.oldSelected) s.oldSelected - path else s.oldSelected + path)
    }

    fun setOldSelection(paths: Set<String>) {
        _clean.value = _clean.value.copy(oldSelected = paths)
    }

    fun setDupSelection(paths: Set<String>) {
        _clean.value = _clean.value.copy(dupSelected = paths)
    }

    /** Move os selecionados (duplicados e/ou antigos) para a lixeira do app. */
    fun moveSelectedToTrash(fromDuplicates: Boolean) {
        val s = _clean.value
        val paths = if (fromDuplicates) s.dupSelected else s.oldSelected
        if (paths.isEmpty() || s.busy) return
        viewModelScope.launch {
            _clean.value = _clean.value.copy(busy = true)
            val moved = cleaner.moveToTrash(paths)
            val gone = paths
            val r = _clean.value.result
            val newResult = r?.copy(
                duplicates = r.duplicates.map { g -> g.copy(files = g.files.filter { it.path !in gone }) }.filter { it.files.size > 1 },
                old = r.old.filter { it.path !in gone },
            )
            _clean.value = _clean.value.copy(
                busy = false,
                result = newResult,
                dupSelected = _clean.value.dupSelected - gone,
                oldSelected = _clean.value.oldSelected - gone,
                trash = withContext(Dispatchers.IO) { cleaner.trash() },
                message = "$moved ${if (moved == 1) "arquivo foi" else "arquivos foram"} para a lixeira. Ficam lá por 30 dias.",
            )
        }
    }

    fun loadTrash() {
        viewModelScope.launch(Dispatchers.IO) {
            _clean.value = _clean.value.copy(trash = cleaner.trash())
        }
    }

    fun restore(item: TrashItem) {
        viewModelScope.launch {
            val ok = cleaner.restore(item)
            _clean.value = _clean.value.copy(
                trash = withContext(Dispatchers.IO) { cleaner.trash() },
                message = if (ok) "\"${item.name}\" voltou para o lugar." else "O arquivo não estava mais na lixeira.",
            )
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            val freed = cleaner.purge()
            _clean.value = _clean.value.copy(
                trash = withContext(Dispatchers.IO) { cleaner.trash() },
                message = "Lixeira esvaziada: ${com.coffeelabs.monitor.util.Fmt.bytes(freed)} liberados.",
            )
        }
    }

    fun clearMessage() {
        _clean.value = _clean.value.copy(message = null)
    }
}
