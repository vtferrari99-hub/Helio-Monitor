package com.coffeelabs.monitor

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.coffeelabs.monitor.ui.foldFocus
import com.coffeelabs.monitor.data.StorageAccess
import com.coffeelabs.monitor.ui.Actions
import com.coffeelabs.monitor.ui.HubScreen
import com.coffeelabs.monitor.ui.theme.MonitorTheme

/** 1.91.0: guardado ao girar a tela, para a abertura não tocar nisso. */
private const val KEY_TURNED = "helio_girou_tela"

class MainActivity : ComponentActivity() {

    private val vm: MonitorViewModel by viewModels()

    /** Trava de abertura (digital ou PIN do celular). */
    private val locked = androidx.compose.runtime.mutableStateOf(false)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPermissions() }

    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshPermissions() }

    // Bloqueador de chamadas: pedir para ser o app de triagem e ler contatos.
    private val callScreeningRole =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.callSetupResult() }

    private val contactsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.callSetupResult() }

    // Volta da tela de permissão do Google (backup no Drive ou login do dono; quem sabe qual é o vm.pendingGoogle).
    private val driveConsent =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            val data = res.data
            if (data == null) {
                vm.googleResult(false, "você fechou a tela do Google")
            } else {
                val ok = runCatching {
                    com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data).accessToken != null
                }
                vm.googleResult(ok.getOrDefault(false), ok.exceptionOrNull()?.let { com.coffeelabs.monitor.brain.DriveBackup.explain(it) })
            }
        }

    /** 1.89.0: a abertura do buraco negro está tocando. */
    private val introOn = androidx.compose.runtime.mutableStateOf(false)
    /** 2.4.0: o dobrável acabou de abrir com o Hélio à vista: a abertura com blur está tocando. */
    private val foldOn = androidx.compose.runtime.mutableStateOf(false)
    /** 1.91.0: você saiu do Hélio (início ou recentes); ao voltar, a abertura toca. */
    private var userLeft = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 1.91.0: a tela do Hélio foi criada de novo (ao ligar, depois do voltar, ou o Android tirou ele da memória):
        // a abertura toca. Só girar a tela não conta.
        introOn.value = com.coffeelabs.monitor.ui.HoleIntroLogic.shouldPlay(
            com.coffeelabs.monitor.ui.kit.HoleLook.intro, fresh = savedInstanceState?.getBoolean(KEY_TURNED) != true, userLeft = false,
        )
        if (com.coffeelabs.monitor.ui.FoldMemory.opened(this, turned = savedInstanceState?.getBoolean(KEY_TURNED) == true)) {
            introOn.value = false
            foldOn.value = true
        }
        val transparent = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(transparent, transparent)
        helioBarMode()
        // 1.81.0: a tela do Hélio pede a taxa mais alta do celular (120 Hz no S25 FE); na economia de bateria o Android baixa sozinho
        highRefresh()
        if (savedInstanceState == null) {
            // Primeira abertura: grava amostra e cria a linha de base de segurança.
            MonitorApp.runNow(this)
            // Só o Hélio à mostra: não existe mais o botão do painel, então
            // pede a permissão de notificações (uma vez) para os avisos chegarem.
            if (com.coffeelabs.monitor.ui.AppMode.HELIO_ONLY && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                !getSharedPreferences("ui", MODE_PRIVATE).getBoolean("asked_notifications", false)
            ) requestNotifications()
        }
        if (!handleVaultShare(intent, fresh = savedInstanceState == null)) handleApk(intent)
        handleTouchExtra(intent)
        // trava do GitHub: o Hélio pede, a tela chama a digital/PIN do Android
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { vm.ghGate.collect { askGithub() } }
        }
        // 1.21.0: Raio-X do núcleo ao voltar para o Hélio e a cada 15 minutos com ele aberto
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                while (true) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.coffeelabs.monitor.guard.CoreCheck.run(applicationContext, quick = true) }
                    kotlinx.coroutines.delay(15 * 60_000L)
                }
            }
        }
        setContent {
            val dark by vm.dark.collectAsState()
            val dusk by vm.dusk.collectAsState()
            LaunchedEffect(dark) {
                // Ícones da barra de status claros em todos os visuais (1.53.0: de dia o alto do céu ficou azul escuro).
                val style = SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
                helioBarMode()
            }
            MonitorTheme(dark = dark, dusk = dusk) {
              androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
               val fold = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (foldOn.value) 0f else 1f) }
               androidx.compose.foundation.layout.Box(
                   if (foldOn.value) androidx.compose.ui.Modifier.fillMaxSize().foldFocus { fold.value } else androidx.compose.ui.Modifier.fillMaxSize(),
               ) {
                if (locked.value) {
                    com.coffeelabs.monitor.ui.LockScreen(onUnlock = ::unlock)
                } else {
                    HubScreen(
                        vm,
                        onRequestNotifications = ::requestNotifications,
                        onRequestStorage = ::requestStorage,
                        onRequestCallScreening = ::requestCallScreening,
                        onRequestContacts = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) },
                        onAppLock = ::setAppLock,
                        onTouch = ::approveTouch,
                        onUpdate = ::approveUpdate,
                        onMemUnlock = ::approveMemory,
                        onGhUnlock = ::approveGithubUnlock,
                        onFirewall = ::approveFirewall,
                        onNfc = ::startNfc,
                        onBackup = ::approveBackup,
                        onFiles = ::approveFiles,
                    )
                }
                // 1.63.0: a barra do Hélio no lugar da barra de cima do Android (hora à esquerda; firewall, rede e bateria à direita)
                com.coffeelabs.monitor.ui.HelioBar(showGuard = !locked.value)
               }
               if (foldOn.value) com.coffeelabs.monitor.ui.FoldIntro(fold) { foldOn.value = false }
                // 1.88.0: a abertura do buraco negro, por cima de tudo, só quando o Hélio abre do zero (um toque pula)
                // 1.91.0: toda vez que o Hélio abre (ver onCreate e onStart), 4,5 s
                if (introOn.value) {
                    // 2.0.0: a abertura da esfera (1,4 s); a longa do buraco negro continua nas Configurações
                    if (com.coffeelabs.monitor.ui.kit.Look2.on && !com.coffeelabs.monitor.ui.kit.Look2.longIntro) com.coffeelabs.monitor.ui.OrbIntro { introOn.value = false }
                    else com.coffeelabs.monitor.ui.HoleIntro { introOn.value = false }
                }
              }
            }
        }
    }

    /**
     * 1.63.0: com o Hélio aberto, a barra de cima do Android some e entra a barra do Hélio. Puxar de cima mostra a do
     * Android por um instante. A tela desenha também em volta da câmera, para não sobrar uma faixa preta.
     * Avisos de câmera e microfone em uso continuam do Android, por cima de tudo.
     */
    /** 1.81.0: o modo de tela com mais quadros por segundo, na mesma resolução de agora (120 Hz no S25 FE). */
    private fun highRefresh() {
        runCatching {
            val d = (if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay) ?: return
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            if (window.attributes.preferredDisplayModeId != best.modeId) {
                window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId }
            }
        }
    }

    private fun helioBarMode() {
        runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                window.attributes = window.attributes.also {
                    it.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            val c = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // volta da digital, de outra tela ou de uma janela do Android: esconde de novo
        if (hasFocus) helioBarMode()
    }

    override fun onStart() {
        super.onStart()
        // 1.91.0: voltou para o Hélio depois de sair pelo início ou pelos recentes: a abertura toca de novo
        if (userLeft) {
            userLeft = false
            if (!introOn.value && !foldOn.value) introOn.value = com.coffeelabs.monitor.ui.HoleIntroLogic.shouldPlay(
                com.coffeelabs.monitor.ui.kit.HoleLook.intro, fresh = false, userLeft = true,
            )
        }
        if (com.coffeelabs.monitor.guard.AppLock.needsUnlock(this)) locked.value = true
        com.coffeelabs.monitor.guard.HelioPopup.appVisible = true
        hideFromRecents()
        vm.setForeground(true)
        // veio do pop-up "Atualizar": pede a digital assim que a tela aparecer
        if (pendingUpdate && !locked.value) { pendingUpdate = false; window.decorView.post { approveUpdate() } }
    }

    private fun unlock() {
        com.coffeelabs.monitor.guard.AppLock.prompt(
            this, "Abrir o Hélio",
            onOk = { com.coffeelabs.monitor.guard.AppLock.markUnlocked(); locked.value = false },
            onFail = { },
        )
    }

    /** Abrir o GitHub: SEMPRE com a sua digital/PIN (o Android confere; o Hélio nunca vê). */
    private fun askGithub() {
        val lock = com.coffeelabs.monitor.guard.AppLock
        if (!lock.deviceSecure(this)) { vm.githubDenied(null, noScreenLock = true); return }
        lock.prompt(this, "Abrir o GitHub", onOk = { vm.githubUnlocked() }, onFail = { vm.githubDenied(it) })
    }

    /** Liga/desliga a digital do Hélio: sempre confirma com a digital/PIN antes. */
    private fun setAppLock(enable: Boolean) {
        val lock = com.coffeelabs.monitor.guard.AppLock
        if (!lock.deviceSecure(this)) { vm.appLockResult(enable, false); return }
        lock.prompt(
            this, if (enable) "Ativar a digital no Hélio" else "Tirar a trava do Hélio",
            onOk = {
                lock.setEnabled(this, enable)
                lock.markUnlocked()
                hideFromRecents()
                vm.appLockResult(enable, true)
            },
            onFail = { vm.appLockResult(enable, false) },
        )
    }

    /**
     * Hélio Toque: SEMPRE pede sua digital/PIN antes de tocar em qualquer ajuste.
     * Se o Android pedir PIN no meio (ex.: Bloqueador automático), ele aparece para você digitar.
     */
    private fun approveTouch(task: String) {
        val touch = com.coffeelabs.monitor.guard.HelioTouch
        val (t, args) = touch.parse(task) ?: return
        if (!touch.enabled(this)) { vm.touchUnavailable(task); return }
        // antes da digital: tudo no lugar? (app instalado, tela existe, Hélio Toque enxerga o app)
        touch.preflight(this, t, args)?.let { vm.touchBlocked(task, it); return }
        com.coffeelabs.monitor.guard.AppLock.prompt(
            this, "Aprovar: ${t.title}",
            onOk = { if (!touch.runApproved(this, t, args)) vm.touchBlocked(task, touch.preflight(this, t, args) ?: "não consegui começar") },
            onFail = { vm.authFailed(it) },
        )
    }

    /**
     * Leitor NFC: "read" lê a próxima tag encostada; "write:<comando>" grava uma tag do Hélio.
     * Enquanto espera (30 s), o Android entrega a tag só para o Hélio: nada dela é aberto.
     */
    private fun startNfc(what: String) {
        val reader = com.coffeelabs.monitor.guard.NfcReader
        if (what == "read") {
            reader.read(this, onTag = { tag -> runOnUiThread { vm.nfcRead(tag) } }, onFail = { why -> runOnUiThread { vm.nfcFailed(why) } })
            if (reader.state(this) == true) vm.nfcWaiting(null)
            return
        }
        val id = what.removePrefix("write:")
        val records = com.coffeelabs.monitor.data.NfcLogic.helioRecords(id, packageName) ?: return
        reader.write(this, records, onDone = { runOnUiThread { vm.nfcWritten(id) } }, onFail = { why -> runOnUiThread { vm.nfcFailed(why) } })
        if (reader.state(this) == true) vm.nfcWaiting(id)
    }

    /** Firewall: devolver internet a um app, encerrar o bloqueio geral ou desligar. Sempre com a sua digital/PIN antes. */
    private fun approveFirewall(what: String) {
        val lock = com.coffeelabs.monitor.guard.AppLock
        if (!lock.deviceSecure(this)) { vm.firewallDenied("este celular está sem PIN/digital"); return }
        val title = when {
            what == "off" -> "Desligar o firewall"
            what == "release" -> "Encerrar o bloqueio geral"
            what.startsWith("tobg:") -> "Internet do app só com ele na tela"
            what.startsWith("untrust:") -> "Tirar o app da rede confiável"
            what == "trustwifi" -> "Marcar este Wi-Fi como confiável"
            what == "trustrel" -> "Liberar os protegidos por 30 minutos"
            else -> "Devolver a internet do app"
        }
        lock.prompt(this, title, onOk = { vm.firewallApproved(what) }, onFail = { vm.firewallDenied(it) })
    }

    /** Destrancar o GitHub depois da trava de pânico: só com a digital (o PIN não vale). */
    private fun approveGithubUnlock() {
        com.coffeelabs.monitor.guard.AppLock.promptBiometric(
            this, "Destrancar o GitHub",
            onOk = { vm.githubPanicUnlocked() },
            onFail = { vm.githubPanicUnlockFailed(it) },
        )
    }

    /** Destrancar as memórias dos chats: sempre com a sua digital/PIN antes. */
    private fun approveMemory() {
        val lock = com.coffeelabs.monitor.guard.AppLock
        if (!lock.deviceSecure(this)) { vm.memoryUnlocked(noScreenLock = true); return }
        lock.prompt(
            this, "Destrancar as memórias do Hélio",
            onOk = { vm.memoryUnlocked() },
            onFail = { vm.memoryUnlockFailed(it) },
        )
    }

    /**
     * Backup no Drive: conectar, criar/trocar a senha, restaurar e apagar as cópias
     * sempre pedem a sua digital/PIN antes (com bloqueio de tela no celular).
     */
    private fun approveBackup(what: String) {
        fun go() {
            when (what) {
                "connect" -> askGoogle("drive")
                "login" -> askGoogle("login")
                "logout" -> vm.googleLogout()
                "pass" -> vm.askBackupPass()
                "restore" -> vm.askBackupRestore()
                "wipe" -> vm.wipeBackup()
                // salvar o arquivo conferido: a digital já foi confirmada; depois, a permissão do Google (só os arquivos do Hélio)
                "savedoc" -> if (vm.canSaveDoc()) askGoogle("drivefile")
            }
        }
        val lock = com.coffeelabs.monitor.guard.AppLock
        // apagar as cópias sem bloqueio de tela no celular: não dá para confirmar que é você
        if (!lock.deviceSecure(this)) {
            if (what == "wipe" || what == "logout" || what == "savedoc") vm.backupAuthFailed("este celular está sem PIN/digital") else go()
            return
        }
        val title = when (what) {
            "connect" -> "Conectar o backup no Drive"
            "pass" -> "Senha do backup do Hélio"
            "restore" -> "Restaurar as memórias do Drive"
            "login" -> "Entrar no Hélio com o Google"
            "logout" -> "Tirar o dono do Hélio"
            "savedoc" -> "Salvar o arquivo conferido no Drive"
            else -> "Apagar as cópias do Drive"
        }
        lock.prompt(this, title, onOk = { go() }, onFail = { vm.backupAuthFailed(it) })
    }

    /**
     * Abre o pedido ao Google. "drive": só a pasta do próprio Hélio no Drive. "login": só quem é a conta (e-mail).
     * Se precisar, o Google mostra a tela de permissão.
     */
    private fun askGoogle(what: String) {
        vm.pendingGoogle = what
        runCatching {
            com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this)
                .authorize(
                    when (what) {
                        "login" -> com.coffeelabs.monitor.brain.GoogleLogin.request()
                        "drivefile" -> com.coffeelabs.monitor.brain.DriveBackup.fileRequest()
                        else -> com.coffeelabs.monitor.brain.DriveBackup.request()
                    }
                )
                .addOnSuccessListener { r ->
                    val pi = r.pendingIntent
                    if (r.hasResolution() && pi != null) {
                        runCatching { driveConsent.launch(androidx.activity.result.IntentSenderRequest.Builder(pi.intentSender).build()) }
                            .onFailure { vm.googleResult(false, "não consegui abrir a tela do Google") }
                    } else {
                        vm.googleResult(r.accessToken != null, if (r.accessToken != null) null else "o Google não devolveu a autorização")
                    }
                }
                .addOnFailureListener { e -> vm.googleResult(false, com.coffeelabs.monitor.brain.DriveBackup.explain(e)) }
        }.onFailure { vm.googleResult(false, com.coffeelabs.monitor.brain.DriveBackup.explain(it)) }
    }

    /**
     * Arquivos: apagar (vai para a quarentena), restaurar e esvaziar a quarentena
     * sempre pedem a sua digital/PIN. O Storage usa a mesma confirmação para pausar a gravação e limpar. Sem bloqueio de tela no celular, não faz: não dá para confirmar que é você.
     */
    private fun approveFiles(what: String) {
        val lock = com.coffeelabs.monitor.guard.AppLock
        if (!lock.deviceSecure(this)) { vm.filesAuthFailed("este celular está sem PIN/digital", what); return }
        val title = when {
            what.startsWith("delete:") -> "Apagar arquivos"
            what.startsWith("restore:") -> "Restaurar arquivos"
            what == com.coffeelabs.monitor.assistant.StoreSkill.PAUSE -> "Pausar a gravação do Storage"
            what == com.coffeelabs.monitor.assistant.StoreSkill.CLEAR -> "Limpar o Storage"
            else -> "Esvaziar a quarentena"
        }
        lock.prompt(this, title, onOk = { vm.filesApproved(what) }, onFail = { vm.filesAuthFailed(it, what) })
    }

    /** Atualizar o Hélio: sempre com a sua digital/PIN antes. */
    private fun approveUpdate() {
        com.coffeelabs.monitor.guard.AppLock.prompt(
            this, "Atualizar o Hélio",
            onOk = { vm.runUpdate() },
            onFail = { vm.authFailed(it, update = true) },
        )
    }

    /** Com a trava ligada, a miniatura em "apps recentes" não mostra o chat. */
    private fun hideFromRecents() {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!com.coffeelabs.monitor.guard.AppLock.enabled(this))
    }

    override fun onResume() {
        super.onResume()
        highRefresh()
        vm.refreshPermissions()
        // 1.57.0: voltou do WhatsApp: apaga a cópia temporária do arquivo das gavetas
        vm.whatsBack()
        // Toque no aviso de visita (ou volta ao app): mostra o pop-up pendente.
        vm.refreshVisitPopup()
        // Desinstalação em fila: ao voltar de uma, abre a próxima.
        vm.nextUninstall()?.let { Actions.uninstall(this, it) }
        // 1.101.0: voltou de corrigir um risco pelo chat: confere e diz se resolveu
        vm.recheckAfterFix()
    }

    /**
     * "Compartilhar › Guardar nas Gavetas": abre as gavetas e os arquivos só entram depois da digital.
     * Só aceita arquivo de outro app (content://): nunca caminho de arquivo nem coisa do próprio Hélio.
     * true = era um envio para as gavetas (já tratado).
     */
    private fun handleVaultShare(i: Intent?, fresh: Boolean): Boolean {
        i ?: return false
        if (i.component?.className?.endsWith(".GuardarNasGavetas") != true) return false
        if (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE) return true
        val uris = LinkedHashSet<android.net.Uri>()
        if (i.action == Intent.ACTION_SEND) {
            (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))?.let { uris += it }
        } else {
            (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else @Suppress("DEPRECATION") i.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM))?.let { uris += it }
        }
        i.clipData?.let { c -> for (k in 0 until c.itemCount) c.getItemAt(k).uri?.let { uris += it } }
        i.action = null // não guardar de novo ao girar a tela
        if (!fresh) return true
        val ok = uris.filter { it.scheme == "content" && !(it.authority.orEmpty().startsWith(packageName)) }.take(50)
        window.decorView.post { vm.vaultShare(ok, uris.size) }
        return true
    }

    /** APK aberto pelo Arquivos ("Abrir com Hélio") ou compartilhado com o Hélio. */
    private fun handleApk(i: Intent?) {
        i ?: return
        if (i.action != Intent.ACTION_VIEW && i.action != Intent.ACTION_SEND) return
        val uri = i.data ?: if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        // texto ou link compartilhado (sem arquivo): "é golpe?"
        if (uri == null) {
            if (i.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.analyzeText(it); i.action = null }
            return
        }
        // página/manual (HTML) → confere se é seguro abrir; APK → analisa antes de instalar
        val type = (i.type ?: runCatching { contentResolver.getType(uri) }.getOrNull()).orEmpty().lowercase()
        val path = uri.lastPathSegment.orEmpty().lowercase()
        if ("html" in type || "pdf" in type || type.startsWith("text/") || path.endsWith(".html") || path.endsWith(".htm") || path.endsWith(".pdf") || path.endsWith(".txt")) vm.analyzeDoc(uri)
        else vm.analyzeApk(uri)
        i.action = null // não analisar de novo ao girar a tela
    }

    private var pendingUpdate = false

    private fun handleTouchExtra(i: Intent?) {
        if (i?.getBooleanExtra(com.coffeelabs.monitor.github.SelfUpdate.EXTRA, false) == true) {
            i.removeExtra(com.coffeelabs.monitor.github.SelfUpdate.EXTRA)
            pendingUpdate = true
        }
        // toque num aviso do Hélio: abre a aba Notificações com os dados dele. A intenção traz só o número;
        // o texto vem do registro do próprio Hélio (outro app não consegue forjar um "alerta").
        i?.getLongExtra(com.coffeelabs.monitor.guard.AlertLog.EXTRA, 0L)?.takeIf { it > 0 }?.let { id ->
            i.removeExtra(com.coffeelabs.monitor.guard.AlertLog.EXTRA)
            window.decorView.post { vm.openAlert(id) }
        }
        // toque no aviso de arquivo recebido: abre a análise completa
        i?.getStringExtra(com.coffeelabs.monitor.guard.DownloadWatch.EXTRA_SCAN)?.let { path ->
            i.removeExtra(com.coffeelabs.monitor.guard.DownloadWatch.EXTRA_SCAN)
            vm.analyzeFile(path)
        }
        // celular encostado numa tag do Hélio: só as consultas da lista fixa (uma tag forjada não dispara mais nada)
        com.coffeelabs.monitor.guard.NfcReader.commandFrom(i)?.let { q ->
            i?.removeExtra(android.nfc.NfcAdapter.EXTRA_NDEF_MESSAGES)
            window.decorView.post { vm.ask(q) }
        }
        // toque no aviso de arrumação: só aceita as perguntas fixas do Hélio (outro app não injeta pedido)
        i?.getStringExtra(com.coffeelabs.monitor.guard.HelioPopup.EXTRA_ASK)?.let { q ->
            i.removeExtra(com.coffeelabs.monitor.guard.HelioPopup.EXTRA_ASK)
            if (q in com.coffeelabs.monitor.guard.FileWatch.ASKS || q == com.coffeelabs.monitor.guard.HelioFirewall.ASK_OPEN ||
                q == com.coffeelabs.monitor.guard.BtGuard.ASK_RADAR || q == com.coffeelabs.monitor.guard.WifiWatch.ASK_CUT ||
                q == com.coffeelabs.monitor.guard.XRay.ASK_RESULT || q == com.coffeelabs.monitor.guard.BgScan.ASK_OPEN ||
                com.coffeelabs.monitor.guard.BtGuard.isHuntAsk(q)
            ) {
                window.decorView.post { vm.ask(q) }
            } else {
                // botões do aviso de internet em segundo plano: só para o app que gerou o aviso (vale 24 h)
                com.coffeelabs.monitor.guard.BgNetWatch.resolve(this, q)?.let { full -> window.decorView.post { vm.ask(full) } }
            }
        }
        val t = i?.getStringExtra(com.coffeelabs.monitor.guard.HelioPopup.EXTRA_TOUCH) ?: return
        val key = i.getStringExtra(com.coffeelabs.monitor.guard.HelioPopup.EXTRA_TOUCH_KEY)
        i.removeExtra(com.coffeelabs.monitor.guard.HelioPopup.EXTRA_TOUCH)
        i.removeExtra(com.coffeelabs.monitor.guard.HelioPopup.EXTRA_TOUCH_KEY)
        // 0.91.0: só aceita o Toque que veio de um aviso do próprio Hélio (com a chave dele). Pedido de outro app é recusado e avisado.
        if (!com.coffeelabs.monitor.guard.HelioTouch.keyMatches(key, com.coffeelabs.monitor.guard.HelioPopup.touchKey(this))) {
            window.decorView.post { vm.touchForeign(t) }
            return
        }
        vm.requestTouch(t)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTouchExtra(intent)
        if (!handleVaultShare(intent, fresh = true)) handleApk(intent)
        if (intent.hasExtra(com.coffeelabs.monitor.github.VisitGuard.EXTRA_VISIT) ||
            intent.hasExtra(com.coffeelabs.monitor.guard.Panic.EXTRA)
        ) vm.refreshVisitPopup()
    }

    /** Você saiu do Hélio pelo início ou pelos recentes (a digital e os pedidos de permissão não param a tela, não contam). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // o Android também avisa isto quando o próprio Hélio abre outra tela (o seletor de arquivos): essa não conta
        if (android.os.SystemClock.elapsedRealtime() - ownLaunchAt > 1500L) userLeft = true
    }

    /** Quando o Hélio abriu uma tela de outro app por conta própria (seletor de arquivos, links, ajustes). */
    private var ownLaunchAt = 0L

    @Deprecated("só marca a hora; o resto continua igual")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        ownLaunchAt = android.os.SystemClock.elapsedRealtime()
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // girar a tela recria a tela do Hélio: isso não é abrir de novo
        outState.putBoolean(KEY_TURNED, isChangingConfigurations)
    }

    override fun onStop() {
        com.coffeelabs.monitor.ui.FoldMemory.left()
        // saiu da tela: o leitor NFC fecha (a tag volta a ser do Android)
        com.coffeelabs.monitor.guard.NfcReader.cancel(this)
        // saiu do app (não é só a tela da digital por cima): o GitHub tranca de novo
        if (!isChangingConfigurations) vm.lockGithub()
        // as gavetas também trancam ao sair do app (menos quando é o seletor de arquivos por cima)
        if (!isChangingConfigurations) vm.vaultHidden()
        if (!isChangingConfigurations) vm.apisHidden()
        com.coffeelabs.monitor.guard.AppLock.onHidden()
        com.coffeelabs.monitor.guard.HelioPopup.appVisible = false
        vm.setForeground(false)
        super.onStop()
    }

    private fun requestNotifications() {
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked_notifications", false)) {
            prefs.edit().putBoolean("asked_notifications", true).apply()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            Actions.notificationSettings(this)
        }
    }

    private fun requestCallScreening() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && !rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
            callScreeningRole.launch(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
        } else {
            vm.callSetupResult()
        }
    }

    private fun requestStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            Actions.open(this, StorageAccess.settingsIntent(this), Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        } else {
            storagePermission.launch(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
            )
        }
    }
}
